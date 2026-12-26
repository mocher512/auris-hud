package pl.bartek.aurishud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class ObdService extends Service {
    public static final String ACTION_START = "pl.bartek.aurishud.START";
    public static final String ACTION_STOP = "pl.bartek.aurishud.STOP";
    public static final String ACTION_RECONNECT = "pl.bartek.aurishud.RECONNECT";
    public static final String ACTION_SCAN_DTC = "pl.bartek.aurishud.SCAN_DTC";
    public static final String ACTION_CLEAR_DTC = "pl.bartek.aurishud.CLEAR_DTC";
    public static final String ACTION_SET_FAN = "pl.bartek.aurishud.SET_FAN";
    public static final String ACTION_TOGGLE_LOG = "pl.bartek.aurishud.TOGGLE_LOG";
    public static final String ACTION_CAN_SNIFF = "pl.bartek.aurishud.CAN_SNIFF";
    public static final String ACTION_BAT_CHECK = "pl.bartek.aurishud.BAT_CHECK";
    public static final String ACTION_CUSTOM_CMD = "pl.bartek.aurishud.CUSTOM_CMD";
    public static final String ACTION_RESET_ELM = "pl.bartek.aurishud.RESET_ELM";

    /** Raw ELM command batches from the ADB-only diagnostic console (ConsoleReceiver). */
    public static final java.util.concurrent.ConcurrentLinkedQueue<String> RAW_QUEUE =
        new java.util.concurrent.ConcurrentLinkedQueue<String>();
    private static final String TAG_ELM = "AurisELM";
    private static final long AUTO_STACK_RESET_COOLDOWN_MS = 180000L;
    public static final String EXTRA_MAC = "mac";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_FAN = "fan";
    public static final String EXTRA_CUSTOM = "custom";

    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final String PREFS = "aurishud_prefs";
    private static final String CHANNEL_ID = "aurishud_obd";

    public static final ObdData DATA = new ObdData();

    private volatile boolean running = false;
    private volatile boolean forceReconnect = false;
    private volatile boolean pendingDtcScan = false;
    private volatile boolean pendingDtcClear = false;
    private volatile boolean pendingCanSniff = false;
    private volatile boolean pendingBatCheck = false;
    private volatile String pendingCustomCmd = "";
    private volatile String targetMac = "";
    private volatile String targetName = "";

    private Thread workerThread;
    private Thread readerThread;
    private final LinkedBlockingQueue<Integer> rxQueue = new LinkedBlockingQueue<Integer>(8192);
    private volatile boolean readerEof = false;
    private volatile int readerGen = 0;
    private volatile boolean pendingStackReset = false;
    private long lastStackResetMs = 0L;
    private int connectFailStreak = 0;
    private int initFailStreak = 0;
    private BufferedWriter elmLogWriter = null;
    private BluetoothSocket activeSocket;
    private UsbElmTransport activeUsb;
    private InputStream inStream;
    private OutputStream outStream;
    private String currentHeader = "";
    private String currentFilter = "";
    private BufferedWriter logWriter = null;
    private int logUnflushed = 0;
    private long fanTestPulseStartMs = 0L;
    private long fanTestLastCycleMs = 0L;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        HudSlots.load(this);
        startForegroundNotification();
        HudPill.show(this);
        if (HudSlots.floatingEnabled) HudOverlay.show(this);
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        targetMac = sp.getString("mac", "");
        targetName = sp.getString("name", "");
        DATA.loggingEnabled = sp.getBoolean("log_enabled", true);
        DATA.hvFanManual = sp.getInt("hv_fan_mode", -2);
        if (DATA.hvFanManual == -2) {
            fanTestLastCycleMs = System.currentTimeMillis();
            fanTestPulseStartMs = 0L;
        }
        LogStorage.exportLegacyLogsToDownloads(this);
        startWorker();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String act = intent.getAction();
            if (ACTION_STOP.equals(act)) {
                running = false;
                HudPill.hide();
                HudOverlay.hide();
                CamOverlay.hide("stop");
                DATA.connected = false;
                DATA.reconnecting = false;
                DATA.canResponding = false;
                DATA.statusText = "Zamknięto · ELM zwolniony";
                closeSocketQuietly();
                closeLogQuietly();
                if (workerThread != null) {
                    try { workerThread.interrupt(); } catch (Exception ignored) {}
                }
                try { stopForeground(true); } catch (Exception ignored) {}
                stopSelf();
                return START_NOT_STICKY;
            } else if (ACTION_RECONNECT.equals(act)) {
                String mac = intent.getStringExtra(EXTRA_MAC);
                String name = intent.getStringExtra(EXTRA_NAME);
                if (mac != null && !mac.isEmpty()) {
                    targetMac = mac;
                    targetName = (name != null) ? name : mac;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("mac", targetMac)
                        .putString("name", targetName)
                        .apply();
                }
                forceReconnect = true;
                closeSocketQuietly();
            } else if (ACTION_SCAN_DTC.equals(act)) {
                DATA.dtcBusy = true;
                DATA.dtcStatus = "Skanowanie błędów OBD...";
                pendingDtcScan = true;
            } else if (ACTION_CLEAR_DTC.equals(act)) {
                DATA.dtcBusy = true;
                DATA.dtcStatus = "Kasowanie błędów OBD...";
                pendingDtcClear = true;
            } else if (ACTION_SET_FAN.equals(act)) {
                int fan = intent.getIntExtra(EXTRA_FAN, -2);
                DATA.hvFanManual = fan;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putInt("hv_fan_mode", fan)
                    .apply();
                if (fan == -2) {
                    // Start an immediate 15-second fan equalization pulse!
                    long now = System.currentTimeMillis();
                    fanTestPulseStartMs = now;
                    fanTestLastCycleMs = now;
                    DATA.hvFanTestPulseActive = true;
                    DATA.hvFanTestSecLeft = 15;
                } else {
                    DATA.hvFanTestPulseActive = false;
                    DATA.hvFanTestSecLeft = 0;
                }
            } else if (ACTION_TOGGLE_LOG.equals(act)) {
                DATA.loggingEnabled = !DATA.loggingEnabled;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean("log_enabled", DATA.loggingEnabled)
                    .apply();
                if (!DATA.loggingEnabled) {
                    closeLogQuietly();
                }
            } else if (ACTION_CAN_SNIFF.equals(act)) {
                if (DATA.connected && !DATA.canSniffBusy) {
                    DATA.canSniffBusy = true;
                    DATA.canSniffSecLeft = 8;
                    DATA.canSniffUniqueIds = 0;
                    DATA.canSniffFrames = 0;
                    pendingCanSniff = true;
                }
            } else if (ACTION_BAT_CHECK.equals(act)) {
                if (DATA.connected) {
                    DATA.batCheckBusy = true;
                    DATA.batCheckStatus = "Odczyt 14 bloków baterii HV (7E2)...";
                    pendingBatCheck = true;
                }
            } else if (ACTION_RESET_ELM.equals(act)) {
                elmLog("Ręczny reset połączenia ELM (OPCJE)");
                DATA.statusText = "Reset połączenia ELM...";
                pendingStackReset = true;
                forceReconnect = true;
                closeSocketQuietly();
            } else if (ACTION_CUSTOM_CMD.equals(act)) {
                String cmd = intent.getStringExtra(EXTRA_CUSTOM);
                if (DATA.connected && cmd != null && !cmd.isEmpty()) {
                    DATA.customBusy = true;
                    DATA.customResult = "Wysyłanie komendy (" + cmd + ")...";
                    pendingCustomCmd = cmd;
                }
            }
        }
        startWorker();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        HudPill.hide();
        HudOverlay.hide();
        CamOverlay.hide("stop");
        closeSocketQuietly();
        closeLogQuietly();
        if (elmLogWriter != null) {
            try { elmLogWriter.close(); } catch (Exception ignored) {}
            elmLogWriter = null;
        }
        super.onDestroy();
    }

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Hybrid HUD OBD", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
            Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Hybrid HUD")
                .setContentText("Połączenie OBD-II w tle")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .build();
            startForeground(101, n);
        }
    }

    private synchronized void startWorker() {
        if (running && workerThread != null && workerThread.isAlive()) return;
        running = true;
        workerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                mainLoop();
            }
        }, "AurisHUD-OBD");
        workerThread.start();
    }

    private void mainLoop() {
        boolean isRadio = new java.io.File("/data/local/tmp/autoha.sh").exists();
        int btDelaySec = Math.max(0, Math.min(60, HudSlots.btStartDelaySec));
        if (isRadio && android.os.SystemClock.elapsedRealtime() < 45000L && btDelaySec < 15) {
            btDelaySec = 15; // Cold-boot guard: gocsdk_8800 + AA/HFP handshake takes ~12-15s on K2401
        }
        if (isRadio && btDelaySec > 0 && !pendingStackReset && !forceReconnect) {
            // Give gocsdk_8800 time after wake/start to finish phone HFP/AA setup before opening OBD SPP.
            DATA.reconnecting = true;
            elmLog("Start na radiu: pauza " + btDelaySec + "s dla stabilizacji BT/AA");
            int steps = btDelaySec * 2;
            for (int i = 0; i < steps && running && !pendingStackReset && !forceReconnect; i++) {
                int secLeft = (steps - i + 1) / 2;
                DATA.statusText = "BT/AA za " + secLeft + "s...";
                sleepMs(500);
            }
        }
        while (running) {
            if (HudSlots.demoMode) {
                closeSocketQuietly();
                DemoSim.reset();
                while (running && HudSlots.demoMode) {
                    DemoSim.tick(DATA);
                    sleepMs(200);
                }
                DATA.connected = false;
                DATA.canResponding = false;
                DATA.fps = 0f;
                DATA.refreshHz = 0f;
                DATA.statusText = "Tryb Demo wyłączony";
                continue;
            }
            forceReconnect = false;
            DATA.connected = false;
            DATA.fps = 0f;

            // Check USB ELM327 first if explicitly chosen ("USB:...") or if no BT device is paired
            android.hardware.usb.UsbDevice usbDev = resolveTargetUsbDevice();
            if (usbDev != null) {
                DATA.adapterName = UsbElmTransport.deviceLabel(usbDev);
                DATA.adapterAddress = UsbElmTransport.deviceId(usbDev);
                DATA.reconnecting = true;
                DATA.statusText = "USB: " + DATA.adapterName + "...";
                if (!connectUsbAndInit(usbDev)) {
                    DATA.statusText = "Czekam na USB ELM (" + DATA.adapterName + ")...";
                    sleepMs(2000);
                    continue;
                }
                DATA.connected = true;
                DATA.reconnecting = false;
                DATA.statusText = "USB: " + DATA.adapterName + (DATA.isStn ? " (STN)" : "");
                pollingLoop();
                closeSocketQuietly();
                closeLogQuietly();
                DATA.connected = false;
                DATA.canResponding = false;
                DATA.fps = 0f;
                DATA.refreshHz = 0f;
                if (running) sleepMs(1200);
                continue;
            }

            BluetoothDevice dev = resolveTargetDevice();
            if (dev == null) {
                DATA.reconnecting = true;
                DATA.statusText = "Brak adaptera ELM (BT/USB)";
                sleepMs(2500);
                continue;
            }

            if (pendingStackReset) {
                pendingStackReset = false;
                restartBtStack("ręczny reset");
                if (!running) break;
            }

            DATA.adapterName = safeName(dev);
            DATA.adapterAddress = dev.getAddress();
            DATA.reconnecting = true;
            DATA.statusText = "Łączenie: " + DATA.adapterName + "...";

            if (!connectBluetooth(dev)) {
                // Socket could not be opened: usually the ELM simply has no power
                // (car in IG-ON / OFF). That is NOT a stack failure -> just wait, no escalation.
                connectFailStreak++;
                if (connectFailStreak == 1 || connectFailStreak % 10 == 0) {
                    elmLog("Brak połączenia z gniazdem SPP (próba " + connectFailStreak + ")");
                }
                DATA.statusText = connectFailStreak >= 2
                    ? "Czekam na ELM (auto w READY?)"
                    : "Ponawiam (" + DATA.adapterName + ")...";
                sleepMs(connectFailStreak < 5 ? 2000 : 3500);
                continue;
            }
            if (connectFailStreak > 0) elmLog("Gniazdo SPP otwarte po " + connectFailStreak + " nieudanych próbach");
            connectFailStreak = 0;

            DATA.statusText = "Inicjalizacja ELM...";
            if (!initElm()) {
                closeSocketQuietly();
                // Socket opened but ELM is silent: typical hung gocsdk SPP channel on K2401.
                initFailStreak++;
                elmLog("ELM milczy po otwarciu gniazda (" + initFailStreak + "×)");
                // After ~45-55 s (4×) of continuous silence on the radio, gocsdk_8800 is stuck in
                // "spp Connected / spp 5 not connected". Auto-restart full gocsdk_8800 with user-configurable cooldown.
                long nowMs = System.currentTimeMillis();
                long cdMs = HudSlots.btResetCooldownSec * 1000L;
                if (isRadio && HudSlots.btResetCooldownSec > 0 && initFailStreak >= 4 && (nowMs - lastStackResetMs) >= cdMs) {
                    initFailStreak = 0;
                    restartBtStack("auto: ELM milczy 4× (co " + HudSlots.btResetCooldownSec + " s)");
                    continue;
                }
                DATA.statusText = "Łączę z ELM... (" + initFailStreak + ")";
                sleepMs(initFailStreak < 10 ? 1800 : 4000);
                continue;
            }
            elmLog("ELM gotowy: " + DATA.adapterName + (DATA.isStn ? " (STN)" : ""));
            initFailStreak = 0;

            DATA.connected = true;
            DATA.reconnecting = false;
            DATA.statusText = DATA.adapterName + (DATA.isStn ? " (STN)" : "");
            pollingLoop();

            // Disconnected or timed out -> clean close and auto-reconnect!
            closeSocketQuietly();
            closeLogQuietly();
            DATA.connected = false;
            DATA.canResponding = false;
            DATA.fps = 0f;
            DATA.refreshHz = 0f;
            if (running) {
                DATA.reconnecting = true;
                DATA.statusText = "Utracono ELM — ponawiam...";
                sleepMs(1500);
            }
        }
    }

    private android.hardware.usb.UsbDevice resolveTargetUsbDevice() {
        List<android.hardware.usb.UsbDevice> list = UsbElmTransport.listDevices(this);
        if (list.isEmpty()) return null;
        if (targetMac != null && targetMac.startsWith("USB:")) {
            for (android.hardware.usb.UsbDevice d : list) {
                if (targetMac.equals(UsbElmTransport.deviceId(d))) return d;
            }
            return list.get(0);
        }
        // Auto-use USB ELM if no Bluetooth adapter is paired/configured
        if (resolveTargetDevice() == null) return list.get(0);
        return null;
    }

    private boolean connectUsbAndInit(android.hardware.usb.UsbDevice dev) {
        android.hardware.usb.UsbManager um = (android.hardware.usb.UsbManager) getSystemService(USB_SERVICE);
        if (um == null) return false;
        if (!um.hasPermission(dev)) {
            UsbElmTransport.requestPermission(this, dev);
            DATA.statusText = "Zezwól na dostęp do USB ELM...";
            return false;
        }
        int[] bauds = {115200, 38400, 500000};
        for (int baud : bauds) {
            if (!running || forceReconnect || HudSlots.demoMode) return false;
            closeSocketQuietly();
            UsbElmTransport t = UsbElmTransport.open(this, dev, baud);
            if (t == null) continue;
            activeUsb = t;
            inStream = t.getInputStream();
            outStream = t.getOutputStream();
            startReaderThread(inStream);
            sleepMs(250);
            if (initElm()) {
                elmLog("USB ELM gotowy @ " + baud + " baud: " + UsbElmTransport.deviceLabel(dev));
                return true;
            }
            closeSocketQuietly();
        }
        return false;
    }

    private BluetoothDevice resolveTargetDevice() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return null;
        if (targetMac != null && targetMac.length() == 17) {
            try {
                return bt.getRemoteDevice(targetMac);
            } catch (Exception ignored) {}
        }
        Set<BluetoothDevice> bonded;
        try {
            bonded = bt.getBondedDevices();
        } catch (Exception e) {
            return null;
        }
        if (bonded == null || bonded.isEmpty()) return null;

        BluetoothDevice bestVlinker = null;
        BluetoothDevice bestVlink = null;
        BluetoothDevice bestObd = null;
        for (BluetoothDevice d : bonded) {
            String n = safeName(d).toUpperCase();
            if (n.contains("VLINKER") || n.contains("FD+") || n.contains("OBDLINK")) {
                bestVlinker = d;
            } else if (n.contains("V-LINK") || n.contains("VLINK") || n.contains("VGATE") || n.contains("ICAR")) {
                bestVlink = d;
            } else if (n.contains("OBD") || n.contains("ELM")) {
                bestObd = d;
            }
        }
        BluetoothDevice chosen = bestVlinker != null ? bestVlinker : (bestVlink != null ? bestVlink : bestObd);
        if (chosen != null) {
            targetMac = chosen.getAddress();
            targetName = safeName(chosen);
        }
        return chosen;
    }

    private boolean connectBluetooth(BluetoothDevice dev) {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        try { if (bt != null) bt.cancelDiscovery(); } catch (Exception ignored) {}

        // Try 3 RFCOMM methods (Method 1: Insecure SPP works best on gocsdk head units)
        for (int method = 0; method < 3 && running && !forceReconnect; method++) {
            BluetoothSocket sock = null;
            try {
                if (method == 0) {
                    sock = dev.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
                } else if (method == 1) {
                    sock = dev.createRfcommSocketToServiceRecord(SPP_UUID);
                } else {
                    Method m = dev.getClass().getMethod("createInsecureRfcommSocket", int.class);
                    sock = (BluetoothSocket) m.invoke(dev, 1);
                }
                if (sock == null) continue;
                sock.connect();
                activeSocket = sock;
                inStream = sock.getInputStream();
                outStream = sock.getOutputStream();
                startReaderThread(inStream);
                sleepMs(300);
                return true;
            } catch (Exception e) {
                try { if (sock != null) sock.close(); } catch (Exception ignored) {}
            }
        }
        return false;
    }

    private boolean initElm() {
        currentHeader = "";
        currentFilter = "";
        DATA.isStn = false;

        // Probe the adapter several times instead of trusting a fixed post-connect delay:
        // gocsdk on K2401 may need a few hundred ms before SPP data really flows.
        String r = null;
        for (int attempt = 1; attempt <= 3 && r == null && running && !forceReconnect; attempt++) {
            sendCmd("", 300); // wake / flush stray prompt
            r = sendCmd("ATWS", 1500);
            if (r == null) r = sendCmd("ATZ", 2000);
            if (r == null) {
                elmLog("Init próba " + attempt + ": brak odpowiedzi ELM");
                sleepMs(250);
            }
        }
        if (r == null) return false;
        if (sendCmd("ATE0", 1200) == null) return false;
        sendCmd("ATL0", 800);
        sendCmd("ATS0", 800);
        sendCmd("ATH1", 800);
        sendCmd("ATSP6", 800);
        sendCmd("ATAT1", 800);
        sendCmd("ATCAF1", 800);
        sendCmd("ATAL", 800);

        // Auto-detect STN / vLinker FD+ and enable CAN segmentation
        String sti = sendCmd("STI", 800);
        if (sti != null && (sti.toUpperCase().contains("STN") || sti.toUpperCase().contains("VLINKER"))) {
            DATA.isStn = true;
            sendCmd("STCSEGT 1", 800);
        }
        return true;
    }

    private void pollingLoop() {
        long lastSlow7E0 = 0;
        long lastFuelLvl = 0;
        long lastTankSave = 0;
        long lastSoc2101 = 0;
        long lastTemp2187 = 0;
        long lastBlocks2181 = 0;
        long lastInv2170 = 0;
        long lastFan219B = 0;
        long lastFanSet = 0;
        long lastClusterCanProbe = 0;
        long standingSinceMs = 0;
        int smartFanTarget = 0;
        long lastTripTick = System.currentTimeMillis();
        long fpsWindowStart = System.currentTimeMillis();
        int framesInWindow = 0;
        int cyclesInWindow = 0;
        int cycleCounter = 0;
        int consecutiveErrors = 0;

        while (running && !forceReconnect && !HudSlots.demoMode) {
            cycleCounter++;
            long cycleStart = System.currentTimeMillis();
            long now = cycleStart;
            long t7e0 = 0, t2174 = 0, t2198 = 0, t2146 = 0, t2161 = 0;

            // Handle on-demand OBD-II DTC Scan / Clear
            if (pendingDtcScan) {
                pendingDtcScan = false;
                runDtcScan();
                continue;
            }
            if (pendingDtcClear) {
                pendingDtcClear = false;
                runDtcClear();
                continue;
            }
            if (pendingCanSniff) {
                pendingCanSniff = false;
                runCanSniff(8000L);
                continue;
            }
            if (pendingBatCheck) {
                pendingBatCheck = false;
                runBatteryCheck();
                continue;
            }
            if (!RAW_QUEUE.isEmpty()) {
                runRawConsole();
                continue;
            }
            if (!pendingCustomCmd.isEmpty()) {
                String cmd = pendingCustomCmd;
                pendingCustomCmd = "";
                runCustomCommand(cmd);
                continue;
            }

            int validInCycle = 0;

            // 1. FAST: 7E0 -> 01040C0D0E1011 3 (Load, RPM, Speed, Ign, MAF/Fuel, Throttle)
            long q0 = System.currentTimeMillis();
            if (setEcu("7E0", "7E8")) {
                String resp = sendCmd("01040C0D0E1011 3", 1200);
                t7e0 = System.currentTimeMillis() - q0;
                if (resp == null) {
                    if (++consecutiveErrors >= 4) return; // trigger auto-reconnect!
                } else {
                    consecutiveErrors = 0;
                    int[] p = P3Parser.assembleIsoTp(resp, "7E8");
                    if (p != null) {
                        P3Parser.parse7E0Fast(p, DATA);
                        framesInWindow++;
                        validInCycle++;
                    }
                }
                // Slow 7E0 (every 3s): Coolant temp + fuel trims
                if (now - lastSlow7E0 > 3000) {
                    lastSlow7E0 = now;
                    String rSlow = sendCmd("01050607 1", 1000);
                    if (rSlow != null) {
                        int[] ps = P3Parser.assembleIsoTp(rSlow, "7E8");
                        if (ps != null) {
                            P3Parser.parse7E0Slow(ps, DATA);
                            framesInWindow++;
                            validInCycle++;
                        }
                    }
                }
                // Rare slow 7E0 + 7C0 + ATRV (every 20s): Fuel level (7C0 2129, fallback 7E0 012F), Catalyst temp (013C), EGR (012C), 0131, 12V Aux (ATRV)
                if (now - lastFuelLvl > 20000L) {
                    lastFuelLvl = now;
                    float pct = -1f;
                    // On Auris Gen 3, 7E0 012F returns NO DATA; real fuel level is on Combination Meter 7C0 -> 2129 (A * 0.5 L)
                    if (setEcu("7C0", "7C8")) {
                        int fl7c0 = parseAcSingleByte(sendCmd("2129 1", 800), "6129");
                        if (fl7c0 >= 0 && fl7c0 <= 140) {
                            float liters = fl7c0 * 0.5f;
                            DATA.fuelLiters = liters;
                            pct = Math.max(0f, Math.min(100f, (liters / Math.max(20f, (float) HudSlots.tankCapL)) * 100f));
                        }
                    }
                    setEcu("7E0", "7E8");
                    if (pct < 0f) {
                        int flByte = parseAcSingleByte(sendCmd("012F 1", 700), "412F");
                        if (flByte >= 0 && flByte <= 255) {
                            pct = (flByte * 100f) / 255f;
                            DATA.fuelLiters = (pct / 100f) * HudSlots.tankCapL;
                        }
                    }
                    if (pct >= 0f) {
                        DATA.fuelLevelPct = pct;
                        if (!DATA.refuelPending && HudSlots.lastFuelPct >= 0f && pct >= HudSlots.lastFuelPct + 10f) {
                            DATA.refuelOldPct = HudSlots.lastFuelPct;
                            DATA.refuelNewPct = pct;
                            DATA.refuelAddedLiters = Math.max(0f, ((pct - HudSlots.lastFuelPct) / 100f) * HudSlots.tankCapL);
                            DATA.refuelPending = true;
                            DATA.refuelDetected = true;
                        } else if (!DATA.refuelPending && (HudSlots.lastFuelPct < 0f || DATA.speedKmh < 5 || Math.abs(pct - HudSlots.lastFuelPct) < 8f)) {
                            HudSlots.lastFuelPct = pct;
                            HudSlots.saveTank(this);
                        }
                        lastTankSave = now;
                    }
                    // Catalyst temp (013C): 2 bytes (A*256+B)/10 - 40
                    String rCat = sendCmd("013C 1", 800);
                    if (rCat != null) {
                        String cClean = rCat.replace("\r", "").replace("\n", "").replace(">", "").replace(" ", "").toUpperCase(Locale.US);
                        int ci = cClean.indexOf("413C");
                        if (ci >= 0 && ci + 8 <= cClean.length()) {
                            try {
                                int a = Integer.parseInt(cClean.substring(ci + 4, ci + 6), 16);
                                int b = Integer.parseInt(cClean.substring(ci + 6, ci + 8), 16);
                                DATA.catTempC = Math.round(((a * 256 + b) / 10f) - 40f);
                            } catch (Exception ignored) {}
                        }
                    }
                    // Commanded EGR % (012C): A * 100 / 255
                    int egrB = parseAcSingleByte(sendCmd("012C 1", 700), "412C");
                    if (egrB >= 0 && egrB <= 255) DATA.egrPct = (egrB * 100f) / 255f;
                    // Distance since DTC cleared (0131): 2 bytes (A*256+B) in 1 km resolution (fast 58ms gap-fill fallback)
                    String rDist = sendCmd("0131 1", 700);
                    if (rDist != null) {
                        String dClean = rDist.replace("\r", "").replace("\n", "").replace(">", "").replace(" ", "").toUpperCase(Locale.US);
                        int di = dClean.indexOf("4131");
                        if (di >= 0 && di + 8 <= dClean.length()) {
                            try {
                                int a = Integer.parseInt(dClean.substring(di + 4, di + 6), 16);
                                int b = Integer.parseInt(dClean.substring(di + 6, di + 8), 16);
                                int km = a * 256 + b;
                                if (km >= 0 && km < 65535) {
                                    DATA.ecuDistKm = km;
                                    reconcileTankGapFromEcu(km);
                                }
                            } catch (Exception ignored) {}
                        }
                    }
                    // 12V Aux Battery voltage via ATRV (e.g. "14.1V")
                    String r12 = sendCmd("ATRV", 600);
                    if (r12 != null) {
                        String vStr = r12.replaceAll("[^0-9.]", "");
                        if (!vStr.isEmpty()) {
                            try {
                                float v12 = Float.parseFloat(vStr);
                                if (v12 >= 8f && v12 <= 17f) DATA.aux12vV = v12;
                            } catch (Exception ignored) {}
                        }
                    }
                }
                // Passive CAN cluster probe (0x611 ODO, 0x614 Trip A, 0x615 Trip B, 0x61A Cluster Avg) on STN when parked:
                // aborts in 25 ms on any wheel movement (0x0B4), so zero HUD lag while driving!
                if (DATA.speedKmh == 0) {
                    if (standingSinceMs == 0) standingSinceMs = now;
                } else {
                    standingSinceMs = 0;
                }
                if (DATA.isStn && DATA.speedKmh == 0 && !DATA.acEcoPaused && DATA.batTestMode == 0
                        && standingSinceMs > 0 && (now - standingSinceMs) >= 1500L
                        && (lastClusterCanProbe == 0 || (now - lastClusterCanProbe) >= 180000L)) {
                    lastClusterCanProbe = now;
                    probeClusterCan();
                }
                if (now - lastTankSave > 30000L) {
                    lastTankSave = now;
                    HudSlots.saveTank(this);
                }
            } else {
                if (++consecutiveErrors >= 4) return;
            }

            if (!running || forceReconnect) break;

            // 2. FAST: 7E2 -> Hybrid Control ECU (HV Voltage, Current/DCL/CCL, Braking, MG1/MG2)
            if (setEcu("7E2", "7EA")) {
                // 2174: HV Voltage (changes slowly -> poll every 2nd cycle or until valid to boost Hz!)
                if (DATA.hvVoltageV < 50f || (cycleCounter % 2) == 1) {
                    long q1 = System.currentTimeMillis();
                    String r74 = sendCmd("2174 2", 1200);
                    t2174 = System.currentTimeMillis() - q1;
                    if (r74 == null) {
                        if (++consecutiveErrors >= 4) return;
                    } else {
                        consecutiveErrors = 0;
                        int[] p74 = P3Parser.assembleIsoTp(r74, "7EA");
                        if (p74 != null) {
                            P3Parser.parse7E2_2174(p74, DATA);
                            framesInWindow++;
                            validInCycle++;
                        }
                    }
                }

                // 2198: HV Current + DCL (Electric limit) + CCL (Regen limit) — ALWAYS every cycle!
                long q2 = System.currentTimeMillis();
                String r98 = sendCmd("2198 2", 1200);
                t2198 = System.currentTimeMillis() - q2;
                if (r98 != null) {
                    int[] p98 = P3Parser.assembleIsoTp(r98, "7EA");
                    if (p98 != null) {
                        P3Parser.parse7E2_2198(p98, DATA);
                        framesInWindow++;
                        validInCycle++;
                    }
                }

                // 2146: Braking Regen vs Friction torque — ALWAYS every cycle!
                long q3 = System.currentTimeMillis();
                String r46 = sendCmd("2146 5", 1400);
                t2146 = System.currentTimeMillis() - q3;
                if (r46 != null) {
                    int[] p46 = P3Parser.assembleIsoTp(r46, "7EA");
                    if (p46 != null) {
                        P3Parser.parse7E2_2146(p46, DATA);
                        framesInWindow++;
                        validInCycle++;
                    }
                }

                // 2161626768: MG1/MG2 RPM, Torque, Temps — every cycle when ICE is ON, every 6th cycle in EV (for MG2 temp)
                if (DATA.iceRpm >= 100 || (cycleCounter % 6) == 0) {
                    long q4 = System.currentTimeMillis();
                    String r61 = sendCmd("2161626768 4", 1400);
                    t2161 = System.currentTimeMillis() - q4;
                    if (r61 != null) {
                        int[] p61 = P3Parser.assembleIsoTp(r61, "7EA");
                        if (p61 != null) {
                            P3Parser.parse7E2_2161(p61, DATA);
                            framesInWindow++;
                            validInCycle++;
                        }
                    }
                }

                // Slow 7E2: SOC (every 2.5s normally, every 1.0s during active Capacity SOH test)
                long socInterval = (DATA.batTestMode == 1 || DATA.batTestMode == 2) ? 1000L : 2500L;
                if (now - lastSoc2101 > socInterval) {
                    lastSoc2101 = now;
                    String r01 = sendCmd("2101 4", 1400);
                    if (r01 != null) {
                        P3Parser.parse7E2_2101(P3Parser.assembleIsoTp(r01, "7EA"), DATA);
                        framesInWindow++;
                    }
                }

                // Background 14-block HV voltages (2181, ~45ms on already-selected 7E2):
                // 250ms in 5s Load Test, 1.5s in Capacity SOH Test, 1.0s under heavy load (>=10kW), 5s normal cruise
                long blkInterval = DATA.batTestMode == 5 ? 250L
                    : (DATA.batTestMode == 2 ? 1500L
                    : (Math.abs(DATA.hvPowerKw) >= 10f ? 1000L : 5000L));
                if (now - lastBlocks2181 > blkInterval) {
                    lastBlocks2181 = now;
                    String r81 = sendCmd("2181 5", 1000);
                    if (r81 != null && P3Parser.parse7E2_2181_Blocks(P3Parser.assembleIsoTp(r81, "7EA"), DATA)) {
                        DATA.updateBlockStats();
                        framesInWindow++;
                    }
                }

                // Persist completed active battery test or updated passive SOH
                if (DATA.pendingBatHistoryEntry != null) {
                    String entry = DATA.pendingBatHistoryEntry;
                    DATA.pendingBatHistoryEntry = null;
                    HudSlots.addBatTestHistory(this, entry);
                }
                if (DATA.passiveSohDirty) {
                    DATA.passiveSohDirty = false;
                    HudSlots.savePassiveBatSoh(this, DATA.passiveCapAh, DATA.passiveSohPct);
                }

                // Slow 7E2: HV Battery Temps (every 5s)
                if (now - lastTemp2187 > 5000) {
                    lastTemp2187 = now;
                    String r87 = sendCmd("2187 3", 1200);
                    if (r87 != null) {
                        P3Parser.parse7E2_2187(P3Parser.assembleIsoTp(r87, "7EA"), DATA);
                        framesInWindow++;
                    }
                }

                // Slow 7E2: Inverter Temps (every 5s)
                if (now - lastInv2170 > 5000) {
                    lastInv2170 = now;
                    String r70 = sendCmd("217071 2", 1200);
                    if (r70 != null) {
                        P3Parser.parse7E2_2170(P3Parser.assembleIsoTp(r70, "7EA"), DATA);
                        framesInWindow++;
                    }
                }

                // Slow 7E2: Fan speed read (every 4s)
                if (now - lastFan219B > 4000) {
                    lastFan219B = now;
                    String r9B = sendCmd("219B 1", 1000);
                    if (r9B != null) {
                        P3Parser.parse7E2_219B(P3Parser.assembleIsoTp(r9B, "7EA"), DATA);
                        framesInWindow++;
                    }
                }

                // Manual HV Fan override OR Smart Auto-Fan (-2: 15s equalization pulse every 10m + proactive NiMH cooling!)
                if (DATA.hvFanManual == -2) {
                    long elapsedPulse = now - fanTestPulseStartMs;
                    // Proactive NiMH curve (optimum 20-30C; cool aggressively from 34C+ to protect cells!)
                    int tMax = DATA.hvTempMaxC;
                    int desired = smartFanTarget;
                    if (tMax > -90) {
                        if (tMax >= 38) desired = 6;
                        else if (tMax >= 36) desired = (desired == 6 && tMax >= 37) ? 6 : 5;
                        else if (tMax >= 34) desired = (desired >= 5 && tMax >= 35) ? 5 : 4;
                        else if (tMax >= 32) desired = (desired >= 4 && tMax >= 33) ? 4 : 3;
                        else if (tMax >= 30) desired = (desired >= 3 && tMax >= 31) ? 3 : 2;
                        else if (tMax <= 14 && DATA.hvIntakeTempC > -90 && DATA.hvIntakeTempC >= tMax + 4) {
                            // Proactive winter warming: pull warm cabin air through cold NiMH battery!
                            desired = (DATA.hvIntakeTempC >= tMax + 8) ? 3 : 2;
                        } else if (tMax <= 28 && (tMax >= 16 || DATA.hvIntakeTempC <= -90 || DATA.hvIntakeTempC < tMax + 2)) {
                            desired = 0;
                        }
                    } else {
                        desired = 0;
                    }
                    smartFanTarget = desired;

                    if (elapsedPulse < 15000L) {
                        // Quiet equalization pulse (15s: speed 2 at standstill/city <30 km/h, speed 3 while driving >=30 km/h)
                        DATA.hvFanTestPulseActive = true;
                        DATA.hvFanTestSecLeft = (int) Math.max(1, (15000L - elapsedPulse + 999L) / 1000L);
                        int basePulse = (DATA.speedKmh >= 30) ? 3 : 2;
                        int pulseSpd = Math.max(basePulse, smartFanTarget);
                        if (now - lastFanSet > 3500) {
                            lastFanSet = now;
                            sendCmd("3081060" + pulseSpd + " 1", 1000);
                        }
                    } else {
                        if (DATA.hvFanTestPulseActive) {
                            DATA.hvFanTestPulseActive = false;
                            DATA.hvFanTestSecLeft = 0;
                            lastFanSet = now;
                            sendCmd("3081060" + smartFanTarget + " 1", 1000);
                        } else if (smartFanTarget > 0 && (now - lastFanSet > 4000)) {
                            // Continuously hold temperature-adapted fan speed
                            lastFanSet = now;
                            sendCmd("3081060" + smartFanTarget + " 1", 1000);
                        }
                        // Trigger next 15s quiet equalization pulse every 10 minutes if fan is idle
                        if (smartFanTarget == 0 && now - fanTestLastCycleMs >= 600000L) {
                            fanTestPulseStartMs = now;
                            fanTestLastCycleMs = now;
                            DATA.hvFanTestPulseActive = true;
                            DATA.hvFanTestSecLeft = 15;
                            lastFanSet = now;
                            int basePulse = (DATA.speedKmh >= 30) ? 3 : 2;
                            sendCmd("3081060" + basePulse + " 1", 1000);
                        }
                    }
                } else if (DATA.hvFanManual >= 0 && DATA.hvFanManual <= 6 && (now - lastFanSet > 4000)) {
                    smartFanTarget = 0;
                    lastFanSet = now;
                    sendCmd("3081060" + DATA.hvFanManual + " 1", 1000);
                } else {
                    smartFanTarget = 0;
                }
            }

            // Smart A/C (ECU 7C4): Eco-pause blower (< threshold), Overheat MAX heat, or 5s Test
            tickSmartAc(now);

            // Update trip, refresh Hz & CSV log
            long tNow = System.currentTimeMillis();
            long cycleMs = tNow - cycleStart;
            DATA.canResponding = (validInCycle > 0);
            if (validInCycle > 0) {
                cyclesInWindow++;
            }
            DATA.updateTrip(tNow - lastTripTick);
            lastTripTick = tNow;
            if (tNow - fpsWindowStart >= 1500) {
                float elapsed = (tNow - fpsWindowStart) / 1000.0f;
                DATA.fps = framesInWindow / elapsed;
                DATA.refreshHz = cyclesInWindow / elapsed;
                framesInWindow = 0;
                cyclesInWindow = 0;
                fpsWindowStart = tNow;
            }
            if (DATA.loggingEnabled) {
                appendLogRow(tNow, cycleMs, t7e0, t2174, t2198, t2146, t2161);
            }
        }
    }

    private synchronized void appendLogRow(long ts, long cycleMs, long t7e0, long t2174, long t2198, long t2146, long t2161) {
        try {
            if (logWriter == null) {
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(ts));
                String fileName = "auris_" + stamp + ".csv";
                logWriter = LogStorage.openCsvWriter(this, fileName);
                DATA.logFileName = fileName;
                DATA.logRows = 0;
                logWriter.write("ts_ms,cycle_ms,hz,pids_s,t_7e0,t_2174,t_2198,t_2146,t_2161,"
                    + "speed,ice_rpm,ice_load,accel_pct,ign_deg,maf,ice_kw,mg1_trq,lkwh,bsfc_gkwh,stage,"
                    + "hv_v,hv_a,hv_kw,soc,dcl_kw,ccl_kw,"
                    + "brk_reg_nm,brk_fric_nm,pure_reg,brk_pct,l100,lh,ice_c,hv_c,inv_c,fan,can_odo,can_tripa,can_avg,can_fuel_raw,can_time_min,bat_min_v,bat_max_v,bat_dv,bat_min_blk\n");
            }
            ObdData d = DATA;
            logWriter.write(String.format(Locale.US,
                "%d,%d,%.2f,%.1f,%d,%d,%d,%d,%d,%d,%d,%.1f,%.0f,%.1f,%.2f,%.2f,%.1f,%.3f,%.0f,%s,%.1f,%.2f,%.2f,%.1f,%.1f,%.1f,%.1f,%.1f,%d,%d,%.2f,%.2f,%d,%d,%d,%d,%d,%.1f,%.1f,%d,%d,%.2f,%.2f,%.2f,%d\n",
                ts, cycleMs, d.refreshHz, d.fps, t7e0, t2174, t2198, t2146, t2161,
                d.speedKmh, d.iceRpm, d.iceLoadPct, d.accelPedalPct, d.ignTimingDeg, d.mafGs, d.icePowerKw, d.mg1TrqNm,
                d.instantFuelLkwh, d.instantBsfcGkwh, d.warmupStage,
                d.hvVoltageV, d.hvCurrentA, d.hvPowerKw, d.socPct, d.dclKw, d.cclKw,
                d.brakeRegenTrqNm, d.brakeMastCylTrqNm, d.isPureRegen ? 1 : 0, d.brakeRegenPct,
                d.instantFuelL100, d.instantFuelLh, d.iceTempC, d.hvTempMaxC, d.invTempC, d.hvFanSpeed,
                d.canOdoKm, d.canTripAKm, d.canClusterAvgL100, d.canFuelRaw, d.canTripTimeMin,
                d.batMinV, d.batMaxV, d.batDeltaV, d.batMinIdx >= 0 ? (d.batMinIdx + 1) : 0));
            DATA.logRows++;
            if (++logUnflushed >= 10) {
                logWriter.flush();
                logUnflushed = 0;
            }
        } catch (Exception ignored) {}
    }

    private synchronized void closeLogQuietly() {
        if (logWriter != null) {
            try { logWriter.flush(); } catch (Exception ignored) {}
            try { logWriter.close(); } catch (Exception ignored) {}
            logWriter = null;
            logUnflushed = 0;
        }
    }

    private double lastSyncedTankDistKm = -1.0;

    /** Reconciles unlogged driving gaps using 0.1 km CAN Trip B (0x615) — never reset by user. */
    private void reconcileTankGapFromTripB(float tripBKm) {
        if (HudSlots.demoMode || tripBKm < 0f) return;
        if (HudSlots.lastCanTripBKm < 0f) {
            HudSlots.lastCanTripBKm = tripBKm;
            lastSyncedTankDistKm = HudSlots.tankDistKm;
            HudSlots.saveTank(this);
            return;
        }
        double realDelta = tripBKm - HudSlots.lastCanTripBKm;
        if (realDelta < 0.0 || realDelta > 500.0) {
            // Trip B was manually reset or wrapped -> re-anchor without bogus gap
            HudSlots.lastCanTripBKm = tripBKm;
            lastSyncedTankDistKm = HudSlots.tankDistKm;
            HudSlots.saveTank(this);
            return;
        }
        double integratedDelta = (lastSyncedTankDistKm >= 0.0) ? Math.max(0.0, HudSlots.tankDistKm - lastSyncedTankDistKm) : 0.0;
        double gapKm = realDelta - integratedDelta;
        if (gapKm >= 0.4) {
            double refAvg = DATA.canClusterAvgL100 > 1.0f ? (DATA.canClusterAvgL100 * HudSlots.fuelCalib)
                : (HudSlots.tankDistKm > 2.0 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0 : 5.5);
            HudSlots.tankDistKm += gapKm;
            HudSlots.tankFuelL += gapKm * (refAvg / 100.0);
            HudSlots.tankGapKm += gapKm;
            elmLog(String.format(Locale.US, "Luka dystansu (CAN Trip B): +%.1f km @ %.1f L/100", gapKm, refAvg));
        }
        HudSlots.lastCanTripBKm = tripBKm;
        lastSyncedTankDistKm = HudSlots.tankDistKm;
        HudSlots.saveTank(this);
    }

    /** Fallback 1 km gap-fill from 7E0 0131 when CAN Trip B wasn't read yet. */
    private void reconcileTankGapFromEcu(int ecuKm) {
        if (HudSlots.demoMode || ecuKm < 0) return;
        if (DATA.canTripBKm >= 0f) {
            // CAN Trip B (0.1 km) is active and more precise; just keep ECU anchor updated
            HudSlots.lastEcuDistKm = ecuKm;
            return;
        }
        if (HudSlots.lastEcuDistKm < 0) {
            HudSlots.lastEcuDistKm = ecuKm;
            lastSyncedTankDistKm = HudSlots.tankDistKm;
            HudSlots.saveTank(this);
            return;
        }
        double realDelta = ecuKm - HudSlots.lastEcuDistKm;
        if (realDelta < 0.0 || realDelta > 500.0) {
            HudSlots.lastEcuDistKm = ecuKm;
            lastSyncedTankDistKm = HudSlots.tankDistKm;
            HudSlots.saveTank(this);
            return;
        }
        double integratedDelta = (lastSyncedTankDistKm >= 0.0) ? Math.max(0.0, HudSlots.tankDistKm - lastSyncedTankDistKm) : 0.0;
        double gapKm = realDelta - integratedDelta;
        if (gapKm >= 1.5) {
            double refAvg = DATA.canClusterAvgL100 > 1.0f ? (DATA.canClusterAvgL100 * HudSlots.fuelCalib)
                : (HudSlots.tankDistKm > 2.0 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0 : 5.5);
            HudSlots.tankDistKm += gapKm;
            HudSlots.tankFuelL += gapKm * (refAvg / 100.0);
            HudSlots.tankGapKm += gapKm;
            elmLog(String.format(Locale.US, "Luka dystansu (ECU 0131): +%.1f km @ %.1f L/100", gapKm, refAvg));
            HudSlots.lastEcuDistKm = ecuKm;
            lastSyncedTankDistKm = HudSlots.tankDistKm;
            HudSlots.saveTank(this);
        }
    }

    /**
     * Quick STN passive CAN probe when parked: captures 0x611 (ODO), 0x614 (Trip A), 0x615 (Trip B), 0x61A (Cluster Avg).
     * Includes 0x0B4 (wheel speed) pass filter to abort in <=25 ms the instant the car starts moving!
     */
    private void probeClusterCan() {
        if (outStream == null || inStream == null || !DATA.isStn) return;
        try {
            sendCmd("ATCRA", 400);
            sendCmd("ATCAF0", 400);
            sendCmd("ATH1", 400);
            sendCmd("ATS0", 400);
            sendCmd("STFCP", 400);
            sendCmd("STFPA 611,7FF", 400);
            sendCmd("STFPA 612,7FF", 400);
            sendCmd("STFPA 614,7FF", 400);
            sendCmd("STFPA 615,7FF", 400);
            sendCmd("STFPA 619,7FF", 400);
            sendCmd("STFPA 61A,7FF", 400);
            sendCmd("STFPA 61C,7FF", 400);
            sendCmd("STFPA 0B4,7FF", 400);
            currentHeader = "";
            currentFilter = "";
            rxQueue.clear();
            outStream.write("STM\r".getBytes("US-ASCII"));
            outStream.flush();

            long endMs = System.currentTimeMillis() + 11200L;
            StringBuilder line = new StringBuilder(40);
            boolean got611 = false, got612 = false, got614 = false, got615 = false, got619 = false, got61A = false, got61C = false;
            while (System.currentTimeMillis() < endMs && running && !forceReconnect && !readerEof) {
                Integer bObj = rxQueue.poll(150, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (bObj == null) continue;
                int ch = bObj.intValue();
                if (ch == '>') break;
                if (ch == '\r' || ch == '\n') {
                    if (line.length() >= 19) {
                        String raw = line.toString().trim().toUpperCase(Locale.US);
                        if (raw.startsWith("0B4") && raw.length() >= 17) {
                            // Bytes 5..6 (indices 13..17) != 0000 means wheels are moving -> abort immediately!
                            if (!"0000".equals(raw.substring(13, 17))) break;
                        } else if (raw.startsWith("611") && raw.length() >= 19) {
                            try {
                                DATA.canOdoKm = Integer.parseInt(raw.substring(13, 19), 16);
                                got611 = true;
                            } catch (Exception ignored) {}
                        } else if (raw.startsWith("612") && raw.length() >= 15) {
                            try {
                                DATA.canFuelRaw = Integer.parseInt(raw.substring(13, 15), 16);
                                got612 = true;
                            } catch (Exception ignored) {}
                        } else if (raw.startsWith("614") && raw.length() >= 19) {
                            try {
                                DATA.canTripAKm = Integer.parseInt(raw.substring(13, 19), 16) / 10f;
                                got614 = true;
                            } catch (Exception ignored) {}
                        } else if (raw.startsWith("615") && raw.length() >= 19) {
                            try {
                                float tb = Integer.parseInt(raw.substring(13, 19), 16) / 10f;
                                DATA.canTripBKm = tb;
                                got615 = true;
                                reconcileTankGapFromTripB(tb);
                            } catch (Exception ignored) {}
                        } else if (raw.startsWith("619") && raw.length() >= 17) {
                            try {
                                int rng = Integer.parseInt(raw.substring(13, 17), 16);
                                if (rng >= 0 && rng < 2000) {
                                    DATA.canClusterRangeKm = rng;
                                    got619 = true;
                                }
                            } catch (Exception ignored) {}
                        } else if (raw.startsWith("61A") && raw.length() >= 17) {
                            try {
                                float avg = Integer.parseInt(raw.substring(13, 17), 16) / 10f;
                                if (avg > 0.5f && avg < 35f) {
                                    DATA.canClusterAvgL100 = avg;
                                    got61A = true;
                                }
                            } catch (Exception ignored) {}
                        } else if (raw.startsWith("61C") && raw.length() >= 19) {
                            try {
                                int mins = Integer.parseInt(raw.substring(15, 19), 16);
                                if (mins >= 0 && mins < 10000) {
                                    DATA.canTripTimeMin = mins;
                                    got61C = true;
                                }
                            } catch (Exception ignored) {}
                        }
                        if (got611 && got612 && got614 && got615 && got619 && got61A && got61C) break;
                    }
                    line.setLength(0);
                } else if (ch >= 32 && ch < 127 && line.length() < 40) {
                    line.append((char) ch);
                }
            }
            // Stop STM and restore normal OBD polling state
            try {
                outStream.write("\r".getBytes("US-ASCII"));
                outStream.flush();
                sleepMs(180);
                rxQueue.clear();
            } catch (Exception ignored) {}
            sendCmd("STFCP", 400);
            sendCmd("ATCAF1", 500);
            sendCmd("ATH1", 500);
            sendCmd("ATS0", 500);
            currentHeader = "";
            currentFilter = "";
            if (got611 || got614 || got615 || got61A) {
                elmLog(String.format(Locale.US, "CAN zegary: ODO=%d km, TripA=%.1f, TripB=%.1f, Avg=%.1f L/100",
                    DATA.canOdoKm, DATA.canTripAKm, DATA.canTripBKm, DATA.canClusterAvgL100));
            }
        } catch (Exception ignored) {}
    }

    private static final class CanIdStat {
        int count = 0;
        String firstHex = "";
        String lastHex = "";
        boolean changed = false;
    }

    /**
     * Passive CAN bus monitor (STMA on STN / ATMA on ELM327) for durationMs.
     * Captures all broadcast CAN frames into can_summary_*.csv + can_raw_*.csv
     * so we can inspect exact IDs, frequencies, and optimize active polling!
     */
    private void runCanSniff(long durationMs) {
        DATA.canSniffBusy = true;
        DATA.canSniffSecLeft = (int) (durationMs / 1000L);
        DATA.canSniffUniqueIds = 0;
        DATA.canSniffFrames = 0;

        TreeMap<String, CanIdStat> stats = new TreeMap<String, CanIdStat>();
        BufferedWriter rawWriter = null;
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());

        long startMs = System.currentTimeMillis();
        try {
            // Prepare raw passive CAN listening (headers ON, auto-formatting OFF, no filter)
            sendCmd("ATCRA", 800);
            sendCmd("ATCAF0", 800);
            sendCmd("ATH1", 800);
            sendCmd("ATS0", 800);
            currentHeader = "";
            currentFilter = "";

            rawWriter = LogStorage.openCsvWriter(this, "can_raw_" + stamp + ".csv");
            rawWriter.write("t_ms,can_id,hex\n");

            if (outStream == null || inStream == null) return;
            rxQueue.clear();
            String cmd = DATA.isStn ? "STMA\r" : "ATMA\r";
            outStream.write(cmd.getBytes("US-ASCII"));
            outStream.flush();

            startMs = System.currentTimeMillis();
            long endMs = startMs + durationMs;
            StringBuilder line = new StringBuilder(64);
            int totalFrames = 0;

            while (System.currentTimeMillis() < endMs && running && !forceReconnect && !readerEof) {
                long now = System.currentTimeMillis();
                DATA.canSniffSecLeft = Math.max(1, (int) ((endMs - now + 999L) / 1000L));

                Integer bi = rxQueue.poll(10, TimeUnit.MILLISECONDS);
                if (bi != null) {
                    int bVal = bi.intValue();
                    if (bVal < 0) break;
                    while (true) {
                        char ch = (char) (bVal & 0xFF);
                        if (ch == '\r' || ch == '\n') {
                            if (line.length() >= 5) {
                                String s = line.toString().trim().toUpperCase(Locale.US);
                                // Valid 11-bit CAN frame with ATS0+ATH1: 3 hex ID + even hex payload (e.g. 03B0102030405)
                                if (isHexOnly(s) && s.length() >= 5 && s.length() <= 19) {
                                    String id = s.substring(0, 3);
                                    String payload = s.substring(3);
                                    CanIdStat st = stats.get(id);
                                    if (st == null) {
                                        st = new CanIdStat();
                                        st.firstHex = payload;
                                        st.lastHex = payload;
                                        stats.put(id, st);
                                    } else {
                                        if (!payload.equals(st.lastHex)) {
                                            st.changed = true;
                                            st.lastHex = payload;
                                        }
                                    }
                                    st.count++;
                                    totalFrames++;
                                    DATA.canSniffFrames = totalFrames;
                                    DATA.canSniffUniqueIds = stats.size();
                                    if (totalFrames <= 25000) {
                                        rawWriter.write((now - startMs) + "," + id + "," + payload + "\n");
                                    }
                                }
                            }
                            line.setLength(0);
                        } else if (ch == '>') {
                            // Adapter stopped (e.g. BUFFER FULL on ELM327) -> restart monitor if time remains
                            if (!DATA.isStn && System.currentTimeMillis() + 400 < endMs) {
                                outStream.write("ATMA\r".getBytes("US-ASCII"));
                                outStream.flush();
                            }
                            line.setLength(0);
                        } else if (ch >= 32 && ch < 127) {
                            if (line.length() < 48) line.append(ch);
                        }
                        Integer nextBi = rxQueue.poll();
                        if (nextBi == null || nextBi.intValue() < 0) break;
                        bVal = nextBi.intValue();
                    }
                }
            }

            // Stop STMA / ATMA cleanly by sending CR and waiting for prompt '>'
            outStream.write("\r".getBytes("US-ASCII"));
            outStream.flush();
            long stopDeadline = System.currentTimeMillis() + 800;
            while (System.currentTimeMillis() < stopDeadline) {
                Integer b = rxQueue.poll(15, TimeUnit.MILLISECONDS);
                if (b != null && b.intValue() == '>') break;
            }
        } catch (Exception ignored) {
        } finally {
            if (rawWriter != null) {
                try { rawWriter.flush(); } catch (Exception ignored) {}
                try { rawWriter.close(); } catch (Exception ignored) {}
            }
            // Write summary CSV sorted by CAN ID directly into public Download/AurisHUD/
            double elapsedSec = Math.max(0.5, (System.currentTimeMillis() - startMs) / 1000.0);
            BufferedWriter sumWriter = null;
            try {
                sumWriter = LogStorage.openCsvWriter(this, "can_summary_" + stamp + ".csv");
                sumWriter.write("can_id,frames,hz,bytes,changed,first_hex,last_hex\n");
                for (Map.Entry<String, CanIdStat> e : stats.entrySet()) {
                    CanIdStat st = e.getValue();
                    sumWriter.write(String.format(Locale.US, "%s,%d,%.1f,%d,%d,%s,%s\n",
                        e.getKey(), st.count, st.count / elapsedSec, st.lastHex.length() / 2,
                        st.changed ? 1 : 0, st.firstHex, st.lastHex));
                }
            } catch (Exception ignored) {
            } finally {
                if (sumWriter != null) {
                    try { sumWriter.flush(); } catch (Exception ignored) {}
                    try { sumWriter.close(); } catch (Exception ignored) {}
                }
            }
            // Restore ISO-TP formatting for normal OBD polling
            sendCmd("ATCAF1", 800);
            currentHeader = "";
            currentFilter = "";
            DATA.canSniffBusy = false;
            DATA.canSniffSecLeft = 0;
        }
    }

    private static boolean isHexOnly(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    private void runBatteryCheck() {
        boolean gotV = false;
        boolean gotR = false;
        // Try 7E2 -> 7EA first (Gen 3 Hybrid ECU), fallback to 7E3 -> 7EB
        if (setEcu("7E2", "7EA")) {
            String r81 = sendCmd("2181", 1800);
            if (r81 != null) {
                gotV = P3Parser.parse7E2_2181_Blocks(P3Parser.assembleIsoTp(r81, "7EA"), DATA);
            }
            String r95 = sendCmd("2195", 1600);
            if (r95 != null) {
                gotR = P3Parser.parse7E2_2195_Resistance(P3Parser.assembleIsoTp(r95, "7EA"), DATA);
            }
        }
        if (!gotV && setEcu("7E3", "7EB")) {
            String r81 = sendCmd("2181", 1800);
            if (r81 != null) {
                gotV = P3Parser.parse7E2_2181_Blocks(P3Parser.assembleIsoTp(r81, "7EB"), DATA);
            }
            String r95 = sendCmd("2195", 1600);
            if (r95 != null) {
                gotR = P3Parser.parse7E2_2195_Resistance(P3Parser.assembleIsoTp(r95, "7EB"), DATA);
            }
        }
        if (gotV) {
            String verdict = DATA.batDeltaV <= 0.20f ? "BARDZO DOBRA"
                : (DATA.batDeltaV <= 0.35f ? "DOBRA / NORMA" : "UWAGA — DUŻY ROZJAZD!");
            DATA.batCheckStatus = String.format(Locale.US, "Stan: %s · ΔV = %.2f V%s",
                verdict, DATA.batDeltaV, gotR ? " · z rezystancją mΩ" : "");
        } else {
            DATA.batCheckStatus = "Brak odpowiedzi 2181 (upewnij się, że auto jest w READY).";
        }
        DATA.batCheckBusy = false;
    }

    private void runCustomCommand(String cmd) {
        StringBuilder out = new StringBuilder();
        if ("READ_COMFORT".equals(cmd)) {
            DATA.comfortStatus = "Odczytywanie stanu z ECU 7C0 i 750/40...";
            if (setEcu("7C0", "7C8")) {
                String rAc = sendCmd("21AC", 1500);
                int[] pAc = P3Parser.assembleIsoTp(rAc, "7C8");
                if (pAc != null && pAc.length >= 3 && pAc[0] == 0x61 && pAc[1] == 0xAC) {
                    DATA.revSingleBeep = (pAc[2] == 0x40) ? 1 : 0;
                }
                String rA7 = sendCmd("21A7", 1500);
                int[] pA7 = P3Parser.assembleIsoTp(rA7, "7C8");
                if (pA7 != null && pA7.length >= 3 && pA7[0] == 0x61 && pA7[1] == 0xA7) {
                    DATA.seatBeltBeep = (pA7[2] == 0x00) ? 0 : 1;
                }
                // Lane-change flashes (7C0 PID AF) are WRITE-ONLY on this car (21AF -> 7F 21 12, verified 2026-12-12),
                // so show the value this app wrote last. 21B0 (flasher volume) is not supported either.
                DATA.meterLaneFlashRaw = getSharedPreferences("aurishud", MODE_PRIVATE).getInt("lane_flash_last", -1);
                DATA.meterFlashVol = -2;
                if (DATA.revSingleBeep >= 0 || DATA.seatBeltBeep >= 0) {
                    DATA.comfortStatus = "Odczytano 7C0 ✓";
                } else {
                    DATA.comfortStatus = "Brak odpowiedzi z 7C0 (auto musi być w READY).";
                }
            } else {
                DATA.comfortStatus = "Błąd komunikacji z 7C0.";
            }
            // Also read Main Body ECU 750/40 (Techstream JBUnity_P4.ddb verified PIDs)
            readAllBody750();
            out.append(DATA.comfortStatus);
        } else if (cmd.startsWith("METER_LANE:")) {
            // 7C0 customize PID AF "Lane Change Flashing Times Setting" (Techstream record 2152), write-only:
            // OFF=00, 3=40, 5=80, 7=C0. Car-verified 2026-12-12: 3BAFC0 -> 7B AF, driver counted 7 flashes.
            int blinks = 3;
            try { blinks = Integer.parseInt(cmd.substring("METER_LANE:".length())); } catch (Exception ignored) {}
            int val = blinks == 0 ? 0x00 : (blinks == 3 ? 0x40 : (blinks == 5 ? 0x80 : 0xC0));
            DATA.comfortStatus = "Zapisywanie kierunkowskazu (" + blinks + "×) do 7C0...";
            if (setEcu("7C0", "7C8")) {
                String w = String.format(Locale.US, "3BAF%02X", val);
                int[] pr = P3Parser.assembleIsoTp(sendCmd(w, 1500), "7C8");
                if (pr != null && pr.length >= 2 && pr[0] == 0x7B && pr[1] == 0xAF) {
                    DATA.meterLaneFlashRaw = val;
                    getSharedPreferences("aurishud", MODE_PRIVATE).edit().putInt("lane_flash_last", val).apply();
                    out.append(blinks == 0 ? "✓ Kierunkowskaz autostradowy: wyłączony (ECU potwierdził)"
                        : String.format(Locale.US, "✓ Kierunkowskaz autostradowy: %d mrugnięć (ECU potwierdził)", blinks));
                } else {
                    out.append("✗ ECU 7C0 nie potwierdził zapisu ").append(w).append(" (auto musi być w READY).");
                }
            } else {
                out.append("✗ Błąd komunikacji z 7C0.");
            }
            DATA.comfortStatus = out.toString();
        } else if (cmd.startsWith("METER_FVOL:")) {
            // 7C0 21B0 / 3BB0 bits 0..1: 0=Medium, 1=Small, 2=Large
            int code = 0;
            try { code = Integer.parseInt(cmd.substring("METER_FVOL:".length())); } catch (Exception ignored) {}
            if (setEcu("7C0", "7C8")) {
                int[] p0 = P3Parser.assembleIsoTp(sendCmd("21B0", 1500), "7C8");
                if (p0 != null && p0.length >= 3 && p0[0] == 0x61 && p0[1] == 0xB0) {
                    int next = (p0[2] & ~0xC0) | ((code & 0x03) << 6);
                    sendCmd(String.format(Locale.US, "3BB0%02X", next), 1500);
                    int[] p1 = P3Parser.assembleIsoTp(sendCmd("21B0", 1500), "7C8");
                    if (p1 != null && p1.length >= 3 && p1[0] == 0x61 && p1[1] == 0xB0) {
                        DATA.meterFlashVol = (p1[2] >> 6) & 0x03;
                        out.append("Głośność kierunkowskazu (7C0): zapisano ✓");
                    }
                } else {
                    out.append("ECU 7C0 nie obsługuje 21B0.");
                }
            }
            DATA.comfortStatus = out.toString();
        } else if (cmd.startsWith("BODY_SET:")) {
            // Format: BODY_SET:<pidHex>:<byteIdx>:<maskHex>:<valHex>:<label>
            String[] parts = cmd.split(":", 6);
            if (parts.length >= 6) {
                try {
                    int pid = Integer.parseInt(parts[1], 16);
                    int byteIdx = Integer.parseInt(parts[2]);
                    int mask = Integer.parseInt(parts[3], 16);
                    int val = Integer.parseInt(parts[4], 16);
                    String label = parts[5];
                    String res = writeBody750Bit(pid, byteIdx, mask, val, label);
                    DATA.bodyStatus = res;
                    out.append(res);
                } catch (Exception e) {
                    DATA.bodyStatus = "Błąd parametrów zapisu 750/40.";
                    out.append(DATA.bodyStatus);
                }
            }
        } else if ("REV_SINGLE".equals(cmd) || "REV_CONT".equals(cmd)) {
            DATA.comfortStatus = "Zapisywanie ustawienia wstecznego...";
            if (setEcu("7C0", "7C8")) {
                String w = "REV_SINGLE".equals(cmd) ? "3BAC40" : "3BAC00";
                String rw = sendCmd(w, 1500);
                String rr = sendCmd("21AC", 1500);
                int[] p = P3Parser.assembleIsoTp(rr, "7C8");
                if (p != null && p.length >= 3 && p[0] == 0x61 && p[1] == 0xAC) {
                    DATA.revSingleBeep = (p[2] == 0x40) ? 1 : 0;
                    out.append("Wsteczny (7C0): ")
                       .append(p[2] == 0x40 ? "1 KRÓTKI PIK ✓" : (p[2] == 0x00 ? "CIĄGŁY PISK (fabryczny) ✓" : ("kod 0x" + Integer.toHexString(p[2]))));
                } else {
                    out.append("Wysłano ").append(w).append(" (odp: ").append(rw == null ? "timeout" : rw.replace("\r", " ").trim()).append(")");
                }
            } else {
                out.append("Błąd ustawienia nagłówka 7C0.");
            }
            DATA.comfortStatus = out.toString();
        } else if ("BELT_OFF".equals(cmd) || "BELT_ON".equals(cmd)) {
            DATA.comfortStatus = "Zapisywanie ustawienia pasów...";
            if (setEcu("7C0", "7C8")) {
                String w = "BELT_OFF".equals(cmd) ? "3BA700" : "3BA7C0";
                String rw = sendCmd(w, 1500);
                String rr = sendCmd("21A7", 1500);
                int[] p = P3Parser.assembleIsoTp(rr, "7C8");
                if (p != null && p.length >= 3 && p[0] == 0x61 && p[1] == 0xA7) {
                    DATA.seatBeltBeep = (p[2] == 0x00) ? 0 : 1;
                    out.append("Piszczyk pasów (7C0): ")
                       .append(p[2] == 0x00 ? "WYŁĄCZONY ✓" : (p[2] == 0xC0 ? "WŁĄCZONY (fabryczny) ✓" : ("maska 0x" + Integer.toHexString(p[2]))));
                } else {
                    out.append("Wysłano ").append(w).append(" (odp: ").append(rw == null ? "timeout" : rw.replace("\r", " ").trim()).append(")");
                }
            } else {
                out.append("Błąd ustawienia nagłówka 7C0.");
            }
            DATA.comfortStatus = out.toString();
        } else if ("AC_TEST_ZERO".equals(cmd)) {
            acTestMode = 1;
            acTestStartMs = System.currentTimeMillis();
            acLastSendMs = 0;
            DATA.acStatus = "TEST: Dmuchawa 0 (5s)...";
            out.append("Uruchomiono 5s test dmuchawy 0 (7C4: 30 02 00 00)");
        } else if ("AC_TEST_HEAT".equals(cmd)) {
            acTestMode = 2;
            acTestStartMs = System.currentTimeMillis();
            acLastSendMs = 0;
            DATA.acStatus = "TEST: MAX grzanie (5s)...";
            out.append("Uruchomiono 5s test MAX grzania (7C4: 30 02 00 1F + 30 21 00 5D)");
        } else if ("AC_TEST_HEATER_ZERO".equals(cmd)) {
            acTestMode = 3;
            acTestStartMs = System.currentTimeMillis();
            acLastSendMs = 0;
            DATA.acStatus = "TEST: Grzałka 0 / 30 13 (5s)...";
            out.append("Uruchomiono 5s test Heater Active Level 0 (7C4: 30 13 00 00)");
        } else if ("TRACTION_OFF".equals(cmd)) {
            // Exact Gen 3 command from Dr. Prius: ATSH 7E2 -> 30610040 (requires IG-ON, NOT READY!)
            DATA.driveStatus = "Wysyłanie 30610040 do 7E2...";
            if (setEcu("7E2", "7EA")) {
                String r = sendCmd("30610040", 1800);
                String clean = r == null ? "timeout" : r.replace("\r", " ").replace("\n", " ").replace(">", "").trim();
                String compact = clean.replace(" ", "").toUpperCase(Locale.US);
                boolean ok = compact.contains("7061");
                if (ok) {
                    out.append("✓ ESP / TRC OFF (7E2: 70 61) — teraz naciśnij HAMULEC + POWER (READY). Kontrolka VSC/TRC zaświeci się po starcie.");
                } else if (compact.contains("7F3022")) {
                    out.append("✗ ECU 7E2 odrzuciło (7F 30 22: złe warunki). Auto MUSI być w IG-ON (2× POWER bez hamulca), NIE w READY!");
                } else if (compact.contains("7F3011") || compact.contains("7F3012") || compact.contains("7F3031")) {
                    out.append("✗ ECU 7E2 nie obsługuje 30610040 (" + clean + ").");
                } else {
                    out.append("✗ Brak potwierdzenia 7061 z 7E2 (odp: " + (clean.isEmpty() ? "pusta" : clean) + "). Upewnij się, że auto jest w IG-ON (nie READY).");
                }
            } else {
                out.append("✗ Błąd ustawienia nagłówka 7E2.");
            }
            DATA.driveStatus = out.toString();
        } else if ("MAINT_MODE".equals(cmd)) {
            // Exact Gen 3 command from Dr. Prius: ATSH 7E2 -> 30610080 (must be IG-ON, NOT READY)
            DATA.driveStatus = "Wysyłanie 30610080 do 7E2...";
            if (setEcu("7E2", "7EA")) {
                String r = sendCmd("30610080", 1800);
                String clean = r == null ? "timeout" : r.replace("\r", " ").replace("\n", " ").replace(">", "").trim();
                String compact = clean.replace(" ", "").toUpperCase(Locale.US);
                boolean ok = compact.contains("7061");
                if (ok) {
                    out.append("✓ Tryb serwisowy AKTYWNY (7E2: 70 61) — teraz naciśnij HAMULEC + POWER (READY), silnik ICE będzie pracował stale.");
                } else if (compact.contains("7F3022")) {
                    out.append("✗ ECU 7E2 odrzuciło (7F 30 22: złe warunki). Auto MUSI być w IG-ON (2× POWER bez hamulca), NIE w READY!");
                } else {
                    out.append("✗ Brak potwierdzenia 7061 z 7E2 (odp: " + (clean.isEmpty() ? "pusta" : clean) + "). Auto musi być w IG-ON (nie READY)!");
                }
            } else {
                out.append("✗ Błąd ustawienia nagłówka 7E2.");
            }
            DATA.driveStatus = out.toString();
        } else if ("BODY_PROBE".equals(cmd) || "AC_PROBE".equals(cmd)) {
            // Safe READ-ONLY probe of A/C ECU (7C4) + Main Body ECU (750 sub-address 40) + Cluster (7C0)
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String fname = "ecu_probe_" + stamp + ".csv";
            BufferedWriter pw = null;
            int found750 = 0;
            try {
                pw = LogStorage.openCsvWriter(this, fname);
                if (pw != null) pw.write("ecu,req,resp\n");

                // 1. Cluster 7C0 (current comfort bytes)
                if (setEcu("7C0", "7C8")) {
                    String[] q7c0 = {"21AC", "21A7"};
                    for (String q : q7c0) {
                        String r = sendCmd(q, 1000);
                        String cl = r == null ? "timeout" : r.replace("\r", " ").replace("\n", " ").trim();
                        if (pw != null) pw.write("7C0," + q + ",\"" + cl + "\"\n");
                    }
                }

                // 2. A/C ECU 7C4
                out.append("Sonda A/C (7C4):\n");
                if (setEcu("7C4", "7CC")) {
                    String[] qAc = {"2121", "2122", "2123", "2124", "2125"};
                    for (String q : qAc) {
                        String r = sendCmd(q, 1000);
                        String cl = r == null ? "timeout" : r.replace("\r", " ").replace("\n", " ").trim();
                        if (pw != null) pw.write("7C4," + q + ",\"" + cl + "\"\n");
                        if (q.equals("2121") || q.equals("2122") || q.equals("2123")) {
                            out.append("  ").append(q).append(": ").append(cl).append("\n");
                        }
                    }
                }

                // 3. Main Body ECU 750 (sub-address 40, READ-ONLY 21 XX via ATCAF0)
                out.append("\nSonda Main Body (750/40):\n");
                sendCmd("ATCAF0", 600);
                sendCmd("ATSH750", 600);
                sendCmd("ATCRA758", 600);
                int[] pids = {
                    0x01, 0x02, 0x05, 0x10, 0x11, 0x12, 0x13, 0x14,
                    0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26,
                    0x80, 0x81, 0x82, 0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0xA6, 0xA7, 0xA8, 0xA9, 0xAA, 0xAB, 0xAC,
                    0xB0, 0xB1, 0xB2, 0xB3, 0xB4, 0xB5,
                    0xC0, 0xC1, 0xC2, 0xC3, 0xC4, 0xC5, 0xC6, 0xC7,
                    0xD0, 0xD1, 0xD2, 0xD3, 0xD4, 0xD5
                };
                for (int pid : pids) {
                    String hexPid = String.format(Locale.US, "%02X", pid);
                    String frame = "400221" + hexPid + "00000000";
                    String r = sendCmd(frame, 450);
                    String cl = r == null ? "timeout" : r.replace("\r", " ").replace("\n", " ").trim();
                    boolean valid = !cl.contains("NO DATA") && !cl.contains("7F21") && !cl.contains("7F 21") && !cl.equals("timeout") && !cl.isEmpty();
                    if (valid) {
                        found750++;
                        if (pw != null) pw.write("750_40,21" + hexPid + ",\"" + cl + "\"\n");
                        if (found750 <= 8) {
                            out.append("  21").append(hexPid).append(": ").append(cl).append("\n");
                        }
                    }
                }
                out.append("Znaleziono odpowiedzi 750/40: ").append(found750).append("\n");
                out.append("Zapisano: Pobrane/AurisHUD/").append(fname);
            } catch (Exception e) {
                out.append("\nBłąd sondy: ").append(e.getMessage());
            } finally {
                if (pw != null) {
                    try { pw.flush(); } catch (Exception ignored) {}
                    try { pw.close(); } catch (Exception ignored) {}
                }
                sendCmd("ATCAF1", 600);
                currentHeader = "";
                currentFilter = "";
            }
        }
        DATA.customResult = out.toString();
        DATA.customBusy = false;
    }

    /**
     * Reads Toyota Main Body ECU (750 sub-address 40) Customize PIDs verified from Techstream EU v18 JBUnity_P4.ddb.
     * Always restores ATCAF1 in finally!
     */
    private void readAllBody750() {
        DATA.bodyStatus = "Odczytywanie ECU nadwozia 750/40...";
        int okCnt = 0;
        try {
            sendCmd("ATCAF0", 600);
            sendCmd("ATSH750", 600);
            sendCmd("ATCRA758", 600);
            okCnt += parseBody750Pid(0x13, read750Raw(0x13)) ? 1 : 0;
            okCnt += parseBody750Pid(0x11, read750Raw(0x11)) ? 1 : 0;
            okCnt += parseBody750Pid(0x14, read750Raw(0x14)) ? 1 : 0;
            okCnt += parseBody750Pid(0x19, read750Raw(0x19)) ? 1 : 0;
            okCnt += parseBody750Pid(0x86, read750Raw(0x86)) ? 1 : 0;
            okCnt += parseBody750Pid(0x12, read750Raw(0x12)) ? 1 : 0;
            okCnt += parseBody750Pid(0x5F, read750Raw(0x5F)) ? 1 : 0;
            // One-time check per PID: does this car accept customize writes at all? The current value is
            // written back unchanged, so nothing changes in the car; a refusal hides the option in OPCJE.
            int[] probePids = {0x13, 0x14, 0x12, 0x11};
            for (int pp : probePids) probeBodyWrite(pp);
            DATA.bodyStatus = okCnt > 0
                ? ("Odczytano 750/40 (" + okCnt + " grup aktywnych) ✓")
                : "Brak odpowiedzi z 750/40 (auto musi być w READY).";
        } catch (Exception e) {
            DATA.bodyStatus = "Błąd odczytu 750/40: " + e.getMessage();
        } finally {
            sendCmd("ATCAF1", 800);
            currentHeader = "";
            currentFilter = "";
        }
    }

    /**
     * Safe Read-Modify-Write on Main Body ECU 750/40:
     * 1. Reads current PID bytes via 21XX
     * 2. Verifies ECU supports PID and byteIdx is in range
     * 3. Modifies ONLY target bitmask, preserves every other bit untouched
     * 4. Writes 3BXX with exact byte length and re-reads 21XX to confirm!
     */
    private String writeBody750Bit(int pid, int byteIdx, int mask, int shiftedVal, String label) {
        try {
            sendCmd("ATCAF0", 600);
            sendCmd("ATSH750", 600);
            sendCmd("ATCRA758", 600);

            int[] cur = read750Raw(pid);
            if (cur == null || byteIdx < 0 || byteIdx >= cur.length || cur.length > 5) {
                return label + ": nieobsługiwane przez to ECU (750/40 PID 21" + String.format(Locale.US, "%02X", pid) + ")";
            }
            cur[byteIdx] = (cur[byteIdx] & ~mask) | (shiftedVal & mask);

            StringBuilder frame = new StringBuilder();
            frame.append(String.format(Locale.US, "40%02X3B%02X", cur.length + 2, pid));
            for (int i = 0; i < cur.length; i++) {
                frame.append(String.format(Locale.US, "%02X", cur[i] & 0xFF));
            }
            while (frame.length() < 16) frame.append("00");

            String rw = sendCmd(frame.toString(), 1500);
            String rwClean = rw == null ? "timeout" : rw.replace("\r", " ").replace("\n", " ").replace(">", "").trim();
            String rwCompact = rwClean.replace(" ", "").toUpperCase(Locale.US);
            try { Thread.sleep(180); } catch (InterruptedException ignored) {}
            int[] after = read750Raw(pid);
            if (after != null && byteIdx < after.length) {
                parseBody750Pid(pid, after);
                boolean matched = ((after[byteIdx] & mask) == (shiftedVal & mask));
                if (matched) {
                    setBodyWriteState(pid, true);
                    return "✓ " + label + ": zapisano";
                }
                if (rwCompact.contains("7F3B22")) {
                    return "✗ " + label + ": ECU odrzuciło (7F 3B 22 — zamknij drzwi lub włącz IG-ON)";
                } else if (rwCompact.contains("7F3B11") || rwCompact.contains("7F3B12") || rwCompact.contains("7F3B31")) {
                    setBodyWriteState(pid, false);
                    return "✗ " + label + ": funkcja nieobsługiwana w tym ECU (" + rwClean + ")";
                } else if (rwCompact.contains("7F3B33")) {
                    return "✗ " + label + ": wymaga dostępu bezpieczeństwa (7F 3B 33)";
                }
                return "✗ " + label + ": ECU odrzuciło (odp: " + rwClean + ")";
            }
            return label + ": wysłano " + frame.toString() + " (odp: " + rwClean + ")";
        } catch (Exception e) {
            return label + ": błąd (" + e.getMessage() + ")";
        } finally {
            sendCmd("ATCAF1", 800);
            currentHeader = "";
            currentFilter = "";
        }
    }

    /** Prefs "body_wr_XX": 1 = ECU accepted a 3B write for this PID, 0 = refused (option gets hidden). */
    private void setBodyWriteState(int pid, boolean ok) {
        getSharedPreferences("aurishud", MODE_PRIVATE).edit()
            .putInt(String.format(Locale.US, "body_wr_%02X", pid), ok ? 1 : 0).apply();
    }

    private void probeBodyWrite(int pid) {
        String key = String.format(Locale.US, "body_wr_%02X", pid);
        if (getSharedPreferences("aurishud", MODE_PRIVATE).contains(key)) return;
        int[] cur = read750Raw(pid);
        if (cur == null || cur.length < 1 || cur.length > 5) return;
        StringBuilder frame = new StringBuilder();
        frame.append(String.format(Locale.US, "40%02X3B%02X", cur.length + 2, pid));
        for (int i = 0; i < cur.length; i++) frame.append(String.format(Locale.US, "%02X", cur[i] & 0xFF));
        while (frame.length() < 16) frame.append("00");
        String rw = sendCmd(frame.toString(), 1500);
        if (rw == null) return;
        String c = rw.replace("\r", "").replace("\n", "").replace(" ", "").replace(">", "").toUpperCase(Locale.US);
        if (c.contains("7F3B11") || c.contains("7F3B12") || c.contains("7F3B31")) {
            setBodyWriteState(pid, false);
        } else if (c.contains(String.format(Locale.US, "7B%02X", pid))) {
            setBodyWriteState(pid, true);
        }
    }

    private int[] read750Raw(int pid) {
        String req = String.format(Locale.US, "400221%02X00000000", pid);
        String raw = sendCmd(req, 1100);
        if (raw == null) return null;
        String[] lines = raw.replace("\r", "\n").replace(">", "").split("\n");
        for (String line : lines) {
            String s = line.trim().replace(" ", "").toUpperCase(Locale.US);
            // Expect: 758 40 <pci> ...
            if (!s.startsWith("75840") || s.length() < 12) continue;
            int pci = hexByte2(s, 5);
            if (pci < 0) continue;
            int frameType = (pci >> 4) & 0x0F;
            if (frameType == 0) {
                // Single Frame: 758 40 <0L> 61 <pid> <data...>
                int len = pci & 0x0F;
                if (len < 3) continue;
                int sid = hexByte2(s, 7);
                int rpid = hexByte2(s, 9);
                if (sid == 0x61 && rpid == pid) {
                    int dataLen = len - 2;
                    int[] data = new int[dataLen];
                    for (int i = 0; i < dataLen; i++) {
                        int b = hexByte2(s, 11 + i * 2);
                        if (b < 0) return null;
                        data[i] = b;
                    }
                    return data;
                }
            } else if (frameType == 1 && s.length() >= 14) {
                // Multi-Frame First Frame: 758 40 <1H> <LL> 61 <pid> <d0..d2>
                int totalLen = ((pci & 0x0F) << 8) | hexByte2(s, 7);
                int sid = hexByte2(s, 9);
                int rpid = hexByte2(s, 11);
                if (sid == 0x61 && rpid == pid && totalLen >= 3 && totalLen <= 32) {
                    int dataLen = totalLen - 2;
                    int[] data = new int[dataLen];
                    int pos = 0;
                    for (int off = 13; off + 2 <= s.length() && pos < dataLen; off += 2) {
                        int b = hexByte2(s, off);
                        if (b < 0) break;
                        data[pos++] = b;
                    }
                    // Send ISO-TP Flow Control (extended addr 40, CTS 30, BS 00, STmin 00)
                    String cfRaw = sendCmd("4030000000000000", 1100);
                    if (cfRaw != null) {
                        String[] cfLines = cfRaw.replace("\r", "\n").replace(">", "").split("\n");
                        for (String cfl : cfLines) {
                            String cs = cfl.trim().replace(" ", "").toUpperCase(Locale.US);
                            if (!cs.startsWith("75840") || cs.length() < 9) continue;
                            int cpci = hexByte2(cs, 5);
                            if (((cpci >> 4) & 0x0F) == 2) {
                                for (int off = 7; off + 2 <= cs.length() && pos < dataLen; off += 2) {
                                    int b = hexByte2(cs, off);
                                    if (b < 0) break;
                                    data[pos++] = b;
                                }
                            }
                        }
                    }
                    return pos >= dataLen ? data : null;
                }
            }
        }
        return null;
    }

    private static int hexByte2(String s, int idx) {
        if (idx + 2 > s.length()) return -1;
        int hi = Character.digit(s.charAt(idx), 16);
        int lo = Character.digit(s.charAt(idx + 1), 16);
        if (hi < 0 || lo < 0) return -1;
        return (hi << 4) | lo;
    }

    private boolean parseBody750Pid(int pid, int[] d) {
        if (pid == 0x13) {
            if (d == null || d.length < 1) {
                DATA.bodyPwUpRemote = -2; DATA.bodyPwDownRemote = -2;
                DATA.bodyPwUpKey = -2; DATA.bodyPwDownKey = -2;
                return false;
            }
            DATA.bodyPwUpKey = (d[0] & 0x80) != 0 ? 1 : 0;
            DATA.bodyPwDownKey = (d[0] & 0x40) != 0 ? 1 : 0;
            DATA.bodyPwUpRemote = (d[0] & 0x20) != 0 ? 1 : 0;
            DATA.bodyPwDownRemote = (d[0] & 0x10) != 0 ? 1 : 0;
            return true;
        } else if (pid == 0x11) {
            if (d == null || d.length < 2) {
                DATA.bodyAutoLockSpd = -2; DATA.bodyAutoLockShift = -2; DATA.bodyAutoUnlockShift = -2;
                return false;
            }
            DATA.bodyAutoLockSpd = (d[1] & 0x80) != 0 ? 1 : 0;
            DATA.bodyAutoLockShift = (d[1] & 0x40) != 0 ? 1 : 0;
            DATA.bodyAutoUnlockShift = (d[1] & 0x20) != 0 ? 1 : 0;
            return true;
        } else if (pid == 0x14) {
            if (d == null || d.length < 2) {
                DATA.bodyHazardAns = -2; DATA.bodyWirelessBuzz = -2; DATA.bodyWirelessAutoLock = -2;
                return false;
            }
            DATA.bodyHazardAns = (d[0] & 0x08) != 0 ? 1 : 0;
            DATA.bodyWirelessBuzz = (d[0] & 0x04) != 0 ? 1 : 0;
            DATA.bodyWirelessAutoLock = (d[1] & 0x04) != 0 ? 1 : 0;
            return true;
        } else if (pid == 0x19) {
            if (d == null || d.length < 3) {
                DATA.bodyLaneFlash = -2;
                return false;
            }
            DATA.bodyLaneFlash = (d[2] >> 4) & 0x0F;
            return true;
        } else if (pid == 0x86) {
            if (d == null || d.length < 1) {
                DATA.bodyLane86Raw = -2;
                return false;
            }
            DATA.bodyLane86Raw = d[0] & 0xFF;
            return true;
        } else if (pid == 0x12) {
            if (d == null || d.length < 1) {
                DATA.bodyLightTime = -2;
                return false;
            }
            DATA.bodyLightTime = (d[0] >> 6) & 0x03;
            return true;
        } else if (pid == 0x5F) {
            if (d == null || d.length < 3) {
                DATA.bodyAutoFoldMirror = -2;
                return false;
            }
            DATA.bodyAutoFoldMirror = (d[2] >> 6) & 0x03;
            return true;
        }
        return false;
    }

    private void runDtcScan() {
        List<String> all = new ArrayList<String>();
        String[][] obdEcus = {
            {"7E0", "7E8", "Silnik"},
            {"7E2", "7EA", "Hybryda"},
            {"7E3", "7EB", "Bateria HV"}
        };
        for (String[] ecu : obdEcus) {
            if (!setEcu(ecu[0], ecu[1])) continue;
            String r03 = sendCmd("03", 1800);
            if (r03 != null) addUnique(all, P3Parser.parseDtcs(r03, ecu[1], 0x43, ecu[2]));
            String r07 = sendCmd("07", 1800);
            if (r07 != null) addUnique(all, P3Parser.parseDtcs(r07, ecu[1], 0x47, ecu[2] + " oczek."));
            String r0A = sendCmd("0A", 1800);
            if (r0A != null) addUnique(all, P3Parser.parseDtcs(r0A, ecu[1], 0x4A, ecu[2] + " stały"));
            // Also query Toyota UDS Mode 19 02 0F for manufacturer-specific hybrid/battery codes!
            String r19 = sendCmd("19020F", 1800);
            if (r19 != null) addUnique(all, P3Parser.parseUdsDtcs(r19, ecu[1], ecu[2] + " UDS"));
        }
        // Dr. Prius inspired: also scan ABS / VSC / Brake Control ECU (7B0 -> 7B8)!
        if (setEcu("7B0", "7B8")) {
            String rAbs = sendCmd("19020F", 1800);
            if (rAbs != null) addUnique(all, P3Parser.parseUdsDtcs(rAbs, "7B8", "ABS/VSC"));
        }
        String msg = all.isEmpty() ? "Brak błędów (7E0/7E2/7E3/7B0)" : ("Znaleziono błędów: " + all.size());
        DATA.setDtcList(all, msg);
    }

    private static void addUnique(List<String> target, List<String> src) {
        for (String s : src) {
            if (!target.contains(s)) target.add(s);
        }
    }

    private void runDtcClear() {
        // Clear via standard OBD-II Mode 04 on functional broadcast (7DF) + Engine (7E0) + Hybrid (7E2)
        sendCmd("ATCRA", 800);
        currentFilter = "";
        sendCmd("ATSH 7DF", 800);
        currentHeader = "7DF";
        sendCmd("04", 2000);
        setEcu("7E0", "7E8");
        sendCmd("04", 1800);
        setEcu("7E2", "7EA");
        sendCmd("04", 1800);
        sleepMs(500);
        // Re-scan automatically to confirm clear!
        runDtcScan();
        if (DATA.getDtcCopy().isEmpty()) {
            DATA.dtcStatus = "Błędy wykasowane! Brak kodów.";
        }
    }

    private boolean setEcu(String txHeader, String rxFilter) {
        if (!txHeader.equals(currentHeader)) {
            if (sendCmd("ATSH " + txHeader, 800) == null) return false;
            currentHeader = txHeader;
        }
        if (!rxFilter.equals(currentFilter)) {
            if (sendCmd("ATCRA " + rxFilter, 800) == null) return false;
            currentFilter = rxFilter;
        }
        return true;
    }

    private void startReaderThread(final InputStream is) {
        final int gen = ++readerGen;
        rxQueue.clear();
        readerEof = false;
        Thread prev = readerThread;
        if (prev != null) {
            try { prev.interrupt(); } catch (Exception ignored) {}
        }
        readerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[256];
                try {
                    while (running && !forceReconnect && is == inStream && gen == readerGen) {
                        int r = is.read(buf);
                        if (r < 0) break;
                        if (gen != readerGen) break; // stale reader of a closed socket
                        for (int i = 0; i < r; i++) {
                            if (!rxQueue.offer(buf[i] & 0xFF)) {
                                rxQueue.poll();
                                rxQueue.offer(buf[i] & 0xFF);
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    // Only the CURRENT reader may signal EOF; a late-dying reader of an old socket
                    // must not poison the freshly opened connection (caused endless "Inicjalizacja ELM").
                    if (gen == readerGen) {
                        readerEof = true;
                        rxQueue.offer(-1);
                    }
                }
            }
        }, "AurisHUD-RX");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private String sendCmd(String cmd, int timeoutMs) {
        if (outStream == null || inStream == null || readerEof) return null;
        try {
            // Drain any stale bytes before sending
            rxQueue.clear();
            outStream.write((cmd + "\r").getBytes("US-ASCII"));
            outStream.flush();

            StringBuilder sb = new StringBuilder();
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline && running && !forceReconnect) {
                long rem = deadline - System.currentTimeMillis();
                if (rem <= 0) break;
                Integer bi = rxQueue.poll(Math.min(rem, 15L), TimeUnit.MILLISECONDS);
                if (bi == null) {
                    if (readerEof) return null;
                    continue;
                }
                int bVal = bi.intValue();
                if (bVal < 0) return null;
                char c = (char) (bVal & 0xFF);
                sb.append(c);
                if (c == '>') {
                    return sb.toString();
                }
                // Drain any immediately queued bytes without extra poll overhead
                while (true) {
                    Integer nb = rxQueue.poll();
                    if (nb == null) break;
                    int nv = nb.intValue();
                    if (nv < 0) return null;
                    char nc = (char) (nv & 0xFF);
                    sb.append(nc);
                    if (nc == '>') {
                        return sb.toString();
                    }
                }
            }
            return null; // timeout
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            return null;
        }
    }

    private void closeSocketQuietly() {
        readerGen++;
        readerEof = true;
        try { if (inStream != null) inStream.close(); } catch (Exception ignored) {}
        try { if (outStream != null) outStream.close(); } catch (Exception ignored) {}
        try { if (activeSocket != null) activeSocket.close(); } catch (Exception ignored) {}
        try { if (activeUsb != null) activeUsb.close(); } catch (Exception ignored) {}
        if (readerThread != null) {
            try { readerThread.interrupt(); } catch (Exception ignored) {}
            readerThread = null;
        }
        rxQueue.clear();
        inStream = null;
        outStream = null;
        activeSocket = null;
        activeUsb = null;
        currentHeader = "";
        currentFilter = "";
    }

    /** Executes queued raw console batches ("CMD1;CMD2;WAIT500;CMD3") and logs replies to logcat (tag AurisRAW). */
    private void runRawConsole() {
        String batch;
        while ((batch = RAW_QUEUE.poll()) != null && running && !forceReconnect) {
            String[] parts = batch.split(";");
            for (String part : parts) {
                String c = part.trim();
                if (c.isEmpty()) continue;
                if (c.toUpperCase(Locale.US).startsWith("WAIT")) {
                    int ms = 500;
                    try { ms = Integer.parseInt(c.substring(4).trim()); } catch (Exception ignored) {}
                    sleepMs(Math.max(0, Math.min(ms, 60000)));
                    continue;
                }
                String resp = sendCmd(c, 3000);
                String out = resp == null ? "<TIMEOUT>" : resp.replace("\r", "|").replace("\n", "|");
                android.util.Log.i("AurisRAW", "> " + c + "  < " + out);
                elmLog("RAW > " + c + "  < " + out);
            }
        }
        // Restore the adapter state expected by the normal polling loop
        sendCmd("ATCEA", 800);
        sendCmd("ATCAF1", 800);
        sendCmd("ATH1", 800);
        sendCmd("ATS0", 800);
        sendCmd("ATST32", 800);
        currentHeader = "";
        currentFilter = "";
        android.util.Log.i("AurisRAW", "--- batch done, adapter restored ---");
    }

    /** Restarts the K2401 Bluetooth stack (both parent + child gocsdk_8800 so init respawns it cleanly). No-op on phones. */
    private void restartBtStack(String reason) {
        lastStackResetMs = System.currentTimeMillis();
        DATA.statusText = "Reset stosu BT radia...";
        elmLog("Restart stosu BT (" + reason + ")");
        boolean ok = LocalAdb.runShell(
            "pkill -9 gocsdk_8800 2>/dev/null || killall -9 gocsdk_8800 2>/dev/null || "
            + "for p in $(pidof gocsdk_8800); do kill -9 $p; done");
        elmLog(ok ? "Restart gocsdk_8800 wysłany (czekam 15s)" : "Brak lokalnego ADB (telefon?) — pomijam restart stosu");
        sleepMs(ok ? 15000 : 1500);
    }

    private void elmLog(String msg) {
        android.util.Log.i(TAG_ELM, msg);
        try {
            if (elmLogWriter == null) {
                String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
                elmLogWriter = LogStorage.openCsvWriter(this, "elm_log_" + stamp + ".txt");
            }
            String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
            elmLogWriter.write(ts + "  " + msg + "\n");
            elmLogWriter.flush();
        } catch (Exception ignored) {
        }
    }

    private static String safeName(BluetoothDevice d) {
        try {
            String n = d.getName();
            return (n != null && !n.isEmpty()) ? n : d.getAddress();
        } catch (Exception e) {
            return d.getAddress();
        }
    }

    // Smart A/C (ECU 7C4) runtime state
    private volatile int acTestMode = 0; // 0=none, 1=blower 0 (5s), 2=max heat (5s)
    private volatile long acTestStartMs = 0;
    private long acLastReadMs = 0;
    private long acLastSendMs = 0;

    private static int parseAcSingleByte(String resp, String expectedPrefix) {
        if (resp == null) return -1;
        String clean = resp.replace("\r", " ").replace("\n", " ").replace(">", " ").trim().toUpperCase(Locale.US);
        String compact = clean.replace(" ", "");
        int idx = compact.indexOf(expectedPrefix);
        if (idx < 0 || idx + expectedPrefix.length() + 2 > compact.length()) return -1;
        try {
            return Integer.parseInt(compact.substring(idx + expectedPrefix.length(), idx + expectedPrefix.length() + 2), 16);
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Smart A/C controller (ECU 7C4 -> 7CC):
     * - 5-second manual tests (Blower 0 or MAX Heat)
     * - Emergency Overheat Cooling: ICE >= acOverheatOnC -> hold Blower MAX (30 02 00 1F) + Mix HI (30 21 00 5D) until <= acOverheatOffC
     * - Eco-Pause Blower: ICE < acEcoMaxIceTempC AND speed < 70 AND gliding/stopped -> hold Blower 0 (30 02 00 00)
     *   NEVER sets LO temp (safe when A/C compressor is ON). Respects panel override (Defrost 0x05 or blower >= acEcoOverrideBlower).
     */
    private void tickSmartAc(long now) {
        // Live A/C status monitor when OPCJE -> AUTO tab is open (polls 7C4 every ~1.5s without hurting normal driving Hz)
        if (DATA.acLiveMonitorActive && (now - acLastReadMs >= 1500L)) {
            acLastReadMs = now;
            if (setEcu("7C4", "7CC")) {
                int blw = parseAcSingleByte(sendCmd("213C", 550), "613C");
                if (blw >= 0) DATA.acBlowerLevel = blw;
                int tmp = parseAcSingleByte(sendCmd("2129", 550), "6129");
                if (tmp >= 0) DATA.acSetTempRaw = tmp;
                int out = parseAcSingleByte(sendCmd("2143", 550), "6143");
                if (out >= 0) DATA.acOutletMode = out;
                int inM = parseAcSingleByte(sendCmd("2144", 550), "6144");
                if (inM >= 0) DATA.acIntakeMode = inM;
                int cmp = parseAcSingleByte(sendCmd("2149", 550), "6149");
                if (cmp >= 0) DATA.acCompRaw = cmp;
            }
        }

        if (acTestMode == 0 && !HudSlots.acEcoEnabled && !HudSlots.acOverheatEnabled) {
            DATA.acEcoPaused = false;
            DATA.acOverheatActive = false;
            return;
        }

        // 1. Manual 5-second test modes (highest priority)
        if (acTestMode != 0) {
            long el = now - acTestStartMs;
            if (el >= 5000L) {
                acTestMode = 0;
                DATA.acStatus = "Test zakończony (powrót do panelu)";
                return;
            }
            long interval = (acTestMode == 2) ? 1200L : 1800L;
            if (now - acLastSendMs >= interval) {
                acLastSendMs = now;
                if (setEcu("7C4", "7CC")) {
                    if (acTestMode == 1) {
                        sendCmd("30020000", 700);
                        DATA.acStatus = "TEST: Dmuchawa 0 (" + Math.max(1, (5000L - el + 999L) / 1000L) + "s)";
                    } else if (acTestMode == 2) {
                        sendCmd("3002001F", 700);
                        sendCmd("3021005D", 700);
                        DATA.acStatus = "TEST: MAX grzanie (" + Math.max(1, (5000L - el + 999L) / 1000L) + "s)";
                    } else {
                        String rh = sendCmd("30130000", 700);
                        String cl = rh == null ? "timeout" : rh.replace("\r", " ").replace("\n", " ").replace(">", "").trim();
                        DATA.acStatus = "TEST 30 13 (" + Math.max(1, (5000L - el + 999L) / 1000L) + "s): " + cl;
                    }
                }
            }
            return;
        }

        // 2. Emergency Overheat MAX Heat
        if (HudSlots.acOverheatEnabled && DATA.iceTempC > -90) {
            if (!DATA.acOverheatActive && DATA.iceTempC >= HudSlots.acOverheatOnC) {
                DATA.acOverheatActive = true;
                acLastSendMs = 0;
            } else if (DATA.acOverheatActive && DATA.iceTempC <= HudSlots.acOverheatOffC) {
                DATA.acOverheatActive = false;
                DATA.acStatus = "Chłodzenie zakończone (" + DATA.iceTempC + "°C)";
            }
        } else {
            DATA.acOverheatActive = false;
        }

        if (DATA.acOverheatActive) {
            DATA.acEcoPaused = false;
            if (now - acLastSendMs >= 1200L) {
                acLastSendMs = now;
                if (setEcu("7C4", "7CC")) {
                    sendCmd("3002001F", 700);
                    sendCmd("3021005D", 700);
                    DATA.acStatus = "AWARYJNE MAX GRZANIE (" + DATA.iceTempC + "°C)";
                }
            }
            return;
        }

        // 3. Eco-Pause Blower (below configurable ICE temp, e.g. < 55C)
        if (!HudSlots.acEcoEnabled || DATA.iceTempC <= -90) {
            DATA.acEcoPaused = false;
            return;
        }

        int maxT = HudSlots.acEcoMaxIceTempC;
        boolean tempCold = DATA.acEcoPaused ? (DATA.iceTempC < maxT + 2) : (DATA.iceTempC < maxT);
        boolean lowSpd = DATA.speedKmh < 70;
        boolean gliding = DATA.acEcoPaused
            ? (DATA.accelPedalPct < 14f && DATA.icePowerKw < 6.0f)
            : (DATA.accelPedalPct < 10f && DATA.icePowerKw < 4.0f);
        boolean wantPause = tempCold && lowSpd && gliding;

        // Periodically read panel blower (213C) & outlet direction (2143):
        // always poll 2143 (front defrost) even while paused so pressing Defrost cancels Eco-Pause immediately!
        if (now - acLastReadMs >= 3500L) {
            acLastReadMs = now;
            if (setEcu("7C4", "7CC")) {
                if (!DATA.acEcoPaused) {
                    int blw = parseAcSingleByte(sendCmd("213C", 600), "613C");
                    if (blw >= 0) DATA.acBlowerLevel = blw;
                }
                int out = parseAcSingleByte(sendCmd("2143", 600), "6143");
                if (out >= 0) DATA.acOutletMode = out;
            }
        }

        if (!wantPause) {
            if (DATA.acEcoPaused) {
                DATA.acEcoPaused = false;
                DATA.acStatus = "Przywrócono nawiew (obciążenie / ≥70 / ciepły)";
            }
            return;
        }

        // Respect panel overrides: optional front defrost (0x05) or high manual blower (>= override threshold)
        if (HudSlots.acEcoProtectDefrost && DATA.acOutletMode == 0x05) {
            DATA.acEcoPaused = false;
            DATA.acStatus = "Nadpisanie: odparowanie szyby (05)";
            return;
        }
        if (DATA.acBlowerLevel >= HudSlots.acEcoOverrideBlower) {
            DATA.acEcoPaused = false;
            DATA.acStatus = "Nadpisanie: bieg dmuchawy " + DATA.acBlowerLevel + "/31";
            return;
        }
        if (DATA.acBlowerLevel == 0) {
            DATA.acEcoPaused = false;
            return;
        }

        // Enter or maintain blower pause (30 02 00 00 every ~1.8s; never touches LO temp!)
        if (!DATA.acEcoPaused || (now - acLastSendMs >= 1800L)) {
            DATA.acEcoPaused = true;
            acLastSendMs = now;
            if (setEcu("7C4", "7CC")) {
                sendCmd("30020000", 700);
                DATA.acStatus = "Eko-pauza dmuchawy (ICE " + DATA.iceTempC + "°C)";
            }
        }
    }

    private static void sleepMs(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
