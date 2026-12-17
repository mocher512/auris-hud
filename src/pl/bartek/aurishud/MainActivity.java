package pl.bartek.aurishud;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity implements HudView.OnActionListener {
    public static final String EXTRA_POPUP = "popup";
    private HudView hudView;
    private boolean openedFromFloating = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AlertDialog dtcDialog;
    private AlertDialog batDialog;
    private AlertDialog customDialog;
    private AlertDialog optionsDialog;
    private AlertDialog tempsDialog;
    private AlertDialog tripDialog;
    private TextView btnRevSingle;
    private TextView btnSeatBelt;
    private TextView tvComfortStatus;
    private TextView btnPwUpRemote;
    private TextView btnPwDownRemote;
    private TextView btnPwUpKey;
    private TextView btnPwDownKey;
    private TextView btnAutoLockSpd;
    private TextView btnAutoLockShift;
    private TextView btnAutoUnlockShift;
    private TextView btnHazardAns;
    private TextView btnWirelessBuzz;
    private TextView btnWirelessAutoLock;
    private TextView btnCsvLog;
    private TextView tvLaneFlashVal;
    private TextView tvLightTimeVal;
    private TextView tvBodyStatus;
    private boolean showUnsupportedBody = false;
    private TextView tvDriveStatus;
    private long lastOverheatBeepMs = 0L;
    private int lastHudSig = 0;
    private long lastHudDrawMs = 0L;

    static int hudSignature(ObdData d) {
        int h = d.speedKmh;
        h = 31 * h + d.iceRpm;
        h = 31 * h + Math.round(d.hvPowerKw * 10f);
        h = 31 * h + Math.round(d.icePowerKw * 10f);
        h = 31 * h + Math.round(d.socPct * 10f);
        h = 31 * h + d.iceTempC;
        h = 31 * h + d.hvTempMaxC;
        h = 31 * h + d.invTempC;
        h = 31 * h + d.mg2TempC;
        h = 31 * h + Math.round(d.instantFuelL100 * 10f);
        h = 31 * h + Math.round(d.avgFuelL100 * 10f);
        h = 31 * h + Math.round(d.refreshHz * 10f);
        h = 31 * h + (d.connected ? 1 : 0) + (d.canResponding ? 2 : 0) + (d.loggingEnabled ? 4 : 0);
        h = 31 * h + d.hvFanSpeed + d.hvFanManual * 8;
        h = 31 * h + (d.statusText != null ? d.statusText.hashCode() : 0);
        return h;
    }

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            if (hudView != null) {
                int sig = hudSignature(ObdService.DATA) ^ (HudSlots.oledProtect ? 1021 : 0);
                long minInterval = HudSlots.oledProtect ? 320L : 500L;
                if (sig != lastHudSig || (now - lastHudDrawMs) >= minInterval) {
                    lastHudSig = sig;
                    lastHudDrawMs = now;
                    hudView.invalidate();
                }
            }
            if (!HudSlots.demoMode && ObdService.DATA.iceTempC >= HudSlots.iceAlarmTempC) {
                if (now - lastOverheatBeepMs > 10000L) {
                    lastOverheatBeepMs = now;
                    playOverheatBeep();
                }
            }
            if (dtcDialog != null && dtcDialog.isShowing()) {
                updateDtcDialogMessage();
            }
            if (batDialog != null && batDialog.isShowing()) {
                batDialog.setMessage(buildBatteryText());
            }
            if (customDialog != null && customDialog.isShowing()) {
                customDialog.setMessage(ObdService.DATA.customResult);
            }
            if (optionsDialog != null && optionsDialog.isShowing()) {
                syncOptionsUi();
            }
            if (tempsDialog != null && tempsDialog.isShowing()) {
                tempsDialog.setMessage(buildTempsText());
            }
            if (tripDialog != null && tripDialog.isShowing()) {
                tripDialog.setMessage(buildTripText());
            }
            HudPopups.refreshActive();
            if (ObdService.DATA.refuelPending && !HudPopups.isShowing() && !isFinishing()) {
                HudPopups.showRefuelConfirm(MainActivity.this, new Runnable() {
                    @Override public void run() {
                        if (hudView != null) hudView.invalidate();
                        HudOverlay.forceRedraw();
                    }
                });
            }
            handler.postDelayed(this, 150); // ~6.7 Hz poll, redraws only on change or 2 Hz heartbeat
        }
    };

    private void playOverheatBeep() {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_ALARM, 85);
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 280);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try { tg.release(); } catch (Exception ignored) {}
                }
            }, 400);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        HudSlots.load(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            int barCol = HudSlots.oledProtect ? 0xFF000000 : 0xFF0A0E14;
            getWindow().setStatusBarColor(barCol);
            getWindow().setNavigationBarColor(barCol);
        }

        hudView = new HudView(this);
        hudView.setFitsSystemWindows(true);
        hudView.setOnActionListener(this);
        setContentView(hudView);
        HudPopups.setOnDismissListener(new Runnable() {
            @Override public void run() { finishFloatingPopupIfNeeded(); }
        });

        ensureRuntimePermissions();
        startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_START));
        String popup = getIntent() != null ? getIntent().getStringExtra(EXTRA_POPUP) : null;
        if (popup != null && !popup.isEmpty()) {
            handlePopupIntent(getIntent());
        } else if (HudSlots.floatingEnabled
                && (Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(this))) {
            // Default launch as floating window (over ZLINK on radio / maps on phone)
            if (HudOverlay.show(this)) {
                if (HudSlots.autoLaunchZlink && new java.io.File("/data/local/tmp/autoha.sh").exists()) {
                    try {
                        Intent zi = getPackageManager().getLaunchIntentForPackage("com.zjinnova.zlink");
                        if (zi != null) {
                            zi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(zi);
                        }
                    } catch (Exception ignored) {}
                }
                moveTaskToBack(true);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePopupIntent(intent);
    }

    private void handlePopupIntent(Intent intent) {
        if (intent == null) return;
        final String popup = intent.getStringExtra(EXTRA_POPUP);
        if (popup == null || popup.isEmpty()) return;
        intent.removeExtra(EXTRA_POPUP);
        openedFromFloating = HudSlots.floatingEnabled;
        HudOverlay.setTemporarilyHidden(true);
        handler.post(new Runnable() {
            @Override public void run() {
                if ("temps".equals(popup)) onTempsCardClick();
                else if ("fuel".equals(popup)) onSpeedCardClick();
                else if ("ecvt".equals(popup)) onEcvtClick();
                else if ("options".equals(popup)) onOptionsButtonClick();
                else if ("dtc".equals(popup)) onDtcButtonClick();
                else if ("bt".equals(popup)) onBtButtonClick();
            }
        });
    }

    private void finishFloatingPopupIfNeeded() {
        if (openedFromFloating && HudSlots.floatingEnabled) {
            openedFromFloating = false;
            HudOverlay.setTemporarilyHidden(false);
            moveTaskToBack(true);
        }
    }

    private void ensureRuntimePermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            List<String> needed = new ArrayList<String>();
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            if (!needed.isEmpty()) {
                requestPermissions(needed.toArray(new String[0]), 101);
            }
        }
    }

    private static long lastSplitStart = 0L;

    @Override
    protected void onResume() {
        super.onResume();
        if (HudOverlay.isActive()) {
            HudOverlay.setTemporarilyHidden(true);
        }
        // Radio only: opened fullscreen (ignition start, launcher icon) -> put the HUD and Android Auto
        // into the split right away. The radio starts this activity as its "navigation app" on ACC on.
        if (!HudSlots.floatingEnabled && !isInMultiWindowMode()
                && new java.io.File("/data/local/tmp/autoha.sh").exists()
                && System.currentTimeMillis() - lastSplitStart > 10000L) {
            lastSplitStart = System.currentTimeMillis();
            LocalAdb.runShellAsync("trap '' HUP; setsid /system/bin/sh /data/local/tmp/autoha.sh </dev/null >/dev/null 2>&1 & sleep 1", null);
        }
        handler.removeCallbacks(refreshTask);
        handler.post(refreshTask);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshTask);
        if (HudSlots.floatingEnabled && HudOverlay.isActive()) {
            HudOverlay.setTemporarilyHidden(false);
        }
    }

    private void startObdService(Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onBtButtonClick() {
        HudOptions.showBtPicker(this);
    }

    @Override
    public void onOptionsButtonClick() {
        HudOptions.show(this, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                if (Build.VERSION.SDK_INT >= 21) {
                    int barCol = HudSlots.oledProtect ? 0xFF000000 : 0xFF0A0E14;
                    getWindow().setStatusBarColor(barCol);
                    getWindow().setNavigationBarColor(barCol);
                }
            }
        });
    }

    @SuppressWarnings("unused")
    private void onOptionsButtonClickLegacy() {
        final float dp = getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * dp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0D1520"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(12 * dp), pad, Math.round(12 * dp));
        scroll.addView(root);

        // ===== 1. ZAMKNIJ APLIKACJĘ (SAM GÓRA) =====
        root.addView(makeActionTile(
            "⏻  Zamknij aplikację i zwolnij ELM",
            "Zamyka Bluetooth i zatrzymuje usługę w tle",
            "#3B1216", "#FF5252", "#FFCDD2", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    exitAndReleaseElm();
                }
            }
        ));

        // ===== 1b. PŁYWAJĄCE OKNO HUD (RADIO + TELEFON) + SKALOWANIE =====
        final boolean floatOn = HudOverlay.isActive() || HudSlots.floatingEnabled;
        root.addView(makeActionTile(
            floatOn ? "🪟  Pływające okno HUD: WŁĄCZONE" : "🪟  Pływające okno HUD: WYŁĄCZONE",
            "Przeciągane okno nad Android Auto / mapami (bez split-screena!)",
            floatOn ? "#0E2E1D" : "#162232", floatOn ? "#00E676" : "#64748B", floatOn ? "#A7F3D0" : "#CBD5E1", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    if (HudOverlay.isActive() || HudSlots.floatingEnabled) {
                        openedFromFloating = false;
                        HudSlots.floatingEnabled = false;
                        HudSlots.save(MainActivity.this);
                        HudOverlay.hide();
                        Toast.makeText(MainActivity.this, "Pływające okno wyłączone", Toast.LENGTH_SHORT).show();
                    } else {
                        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(MainActivity.this)) {
                            Toast.makeText(MainActivity.this, "Zezwól na wyświetlanie nad innymi aplikacjami", Toast.LENGTH_LONG).show();
                            Intent pi = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + getPackageName()));
                            try { startActivity(pi); } catch (Exception ignored) {}
                            return;
                        }
                        HudSlots.floatingEnabled = true;
                        HudSlots.save(MainActivity.this);
                        if (HudOverlay.show(MainActivity.this)) {
                            Toast.makeText(MainActivity.this, "Pływające okno aktywne (przeciągnij palcem)", Toast.LENGTH_SHORT).show();
                            moveTaskToBack(true);
                        }
                    }
                }
            }
        ));

        // Floating HUD scale stepper (- / 100% / +)
        LinearLayout scaleRow = new LinearLayout(this);
        scaleRow.setOrientation(LinearLayout.HORIZONTAL);
        scaleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srlp.bottomMargin = Math.round(10 * dp);
        scaleRow.setLayoutParams(srlp);

        final TextView tvScale = new TextView(this);
        tvScale.setText("Rozmiar pływającego HUD: " + HudOverlay.getScalePct(this) + "%");
        tvScale.setTextColor(Color.parseColor("#CBD5E1"));
        tvScale.setTextSize(13f);
        tvScale.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        scaleRow.addView(tvScale);

        TextView btnMinus = new TextView(this);
        btnMinus.setText("  −  ");
        btnMinus.setTextColor(Color.WHITE);
        btnMinus.setTextSize(18f);
        btnMinus.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        btnMinus.setBackgroundColor(Color.parseColor("#1E293B"));
        btnMinus.setPadding(Math.round(12 * dp), Math.round(6 * dp), Math.round(12 * dp), Math.round(6 * dp));
        btnMinus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int np = HudOverlay.getScalePct(MainActivity.this) - 10;
                HudOverlay.setScalePct(MainActivity.this, np);
                tvScale.setText("Rozmiar pływającego HUD: " + HudOverlay.getScalePct(MainActivity.this) + "%");
            }
        });
        scaleRow.addView(btnMinus);

        TextView btnPlus = new TextView(this);
        btnPlus.setText("  +  ");
        btnPlus.setTextColor(Color.WHITE);
        btnPlus.setTextSize(18f);
        btnPlus.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        btnPlus.setBackgroundColor(Color.parseColor("#1E293B"));
        btnPlus.setPadding(Math.round(12 * dp), Math.round(6 * dp), Math.round(12 * dp), Math.round(6 * dp));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Math.round(8 * dp);
        btnPlus.setLayoutParams(plp);
        btnPlus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int np = HudOverlay.getScalePct(MainActivity.this) + 10;
                HudOverlay.setScalePct(MainActivity.this, np);
                tvScale.setText("Rozmiar pływającego HUD: " + HudOverlay.getScalePct(MainActivity.this) + "%");
            }
        });
        scaleRow.addView(btnPlus);
        root.addView(scaleRow);

        // Floating HUD orientation toggle (Portrait / Landscape)
        LinearLayout orientRow = new LinearLayout(this);
        orientRow.setOrientation(LinearLayout.HORIZONTAL);
        orientRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams orlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        orlp.bottomMargin = Math.round(10 * dp);
        orientRow.setLayoutParams(orlp);

        TextView tvOrient = new TextView(this);
        tvOrient.setText("Układ pływającego HUD:");
        tvOrient.setTextColor(Color.parseColor("#CBD5E1"));
        tvOrient.setTextSize(13f);
        tvOrient.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        orientRow.addView(tvOrient);

        final TextView btnPort = new TextView(this);
        final TextView btnLand = new TextView(this);
        final Runnable syncOrientBtns = new Runnable() {
            @Override public void run() {
                boolean land = HudSlots.floatingLandscape;
                btnPort.setText("↕ Pion");
                btnPort.setTextColor(land ? Color.parseColor("#94A3B8") : Color.WHITE);
                btnPort.setBackgroundColor(Color.parseColor(land ? "#1E293B" : "#0E4D2F"));
                btnLand.setText("↔ Poziom");
                btnLand.setTextColor(land ? Color.WHITE : Color.parseColor("#94A3B8"));
                btnLand.setBackgroundColor(Color.parseColor(land ? "#0E4D2F" : "#1E293B"));
                tvScale.setText("Rozmiar pływającego HUD: " + HudOverlay.getScalePct(MainActivity.this) + "%");
            }
        };
        btnPort.setTextSize(13.5f);
        btnPort.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        btnPort.setPadding(Math.round(12 * dp), Math.round(7 * dp), Math.round(12 * dp), Math.round(7 * dp));
        btnPort.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setLandscape(MainActivity.this, false);
                syncOrientBtns.run();
            }
        });
        orientRow.addView(btnPort);

        btnLand.setTextSize(13.5f);
        btnLand.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        btnLand.setPadding(Math.round(12 * dp), Math.round(7 * dp), Math.round(12 * dp), Math.round(7 * dp));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = Math.round(8 * dp);
        btnLand.setLayoutParams(llp);
        btnLand.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setLandscape(MainActivity.this, true);
                syncOrientBtns.run();
            }
        });
        orientRow.addView(btnLand);
        syncOrientBtns.run();
        root.addView(orientRow);

        // ===== 2. ADAPTER OBD-II BLUETOOTH =====
        String btSub = ObdService.DATA.connected
            ? ("Połączono: " + ObdService.DATA.statusText + " · kliknij, aby zmienić")
            : "Wybierz sparowany adapter lub ponów połączenie";
        root.addView(makeActionTile(
            "🔌  Adapter OBD-II (Bluetooth)",
            btSub,
            "#162232", "#40C4FF", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    onBtButtonClick();
                }
            }
        ));

        // ===== 2b. RESET POŁĄCZENIA ELM / STOSU BT =====
        root.addView(makeActionTile(
            "🔄  Reset stosu BT / ELM",
            "Restartuje proces gocsdk_8800 radia i łączy ELM od nowa (~15 s)",
            "#2B2112", "#FFD600", "#FFF59D", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    Intent ri = new Intent(MainActivity.this, ObdService.class);
                    ri.setAction(ObdService.ACTION_RESET_ELM);
                    try { startService(ri); } catch (Exception ignored) {}
                }
            }
        ));

        // ===== 3. NAPĘD: ESP / VSC OFF & MAINTENANCE (ECU 7E2) =====
        root.addView(makeSectionHeader("NAPĘD I ESP (ECU 7E2 · WYMAGA IG-ON, NIE READY)", "#FFAB40", dp));

        root.addView(makeActionTile(
            "⚠  Wyłącz ESP / kontrolę trakcji",
            "Wysyła 30610040 → 7E2 (włącz w IG-ON, potem naciśnij Hamulec+POWER)",
            "#2A1F14", "#FF9100", "#FFCC80", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmAndSendInline(
                        "Wyłączyć ESP / kontrolę trakcji?",
                        "Wysyła 30610040 do 7E2.\nUWAGA: auto MUSI być w IG-ON (2× POWER bez hamulca), NIE w READY!\nPo potwierdzeniu 70 61 naciśnij Hamulec + POWER.",
                        "TRACTION_OFF"
                    );
                }
            }
        ));

        root.addView(makeActionTile(
            "🔧  Tryb serwisowy (Maintenance Mode)",
            "Wysyła 30610080 → 7E2 (stała praca ICE · włącz w IG-ON, NIE READY)",
            "#241C14", "#FB8C00", "#FFE0B2", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmAndSendInline(
                        "Włączyć tryb serwisowy?",
                        "Wysyła 30610080 do 7E2 (wymusza ciągłą pracę silnika ICE).\nUWAGA: auto MUSI być w IG-ON (2× POWER bez hamulca), NIE w READY!\nPo potwierdzeniu 70 61 naciśnij Hamulec + POWER.",
                        "MAINT_MODE"
                    );
                }
            }
        ));

        tvDriveStatus = makeInlineStatusView(dp);
        root.addView(tvDriveStatus);

        // ===== 4. RADIO SPLIT-SCREEN (SZEROKOŚĆ I HYBRID ASSISTANT) =====
        root.addView(makeSectionHeader("RADIO SPLIT-SCREEN (SZEROKOŚĆ I STARY HA)", "#40C4FF", dp));

        LinearLayout widthCard = makeDarkCard("#132030", "#29B6F6", dp);
        widthCard.setPadding(Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp));
        TextView wTitle = new TextView(this);
        wTitle.setText("Szerokość panelu Auris HUD (px · kliknij, aby zapisać):");
        wTitle.setTextSize(12.5f);
        wTitle.setTypeface(Typeface.DEFAULT_BOLD);
        wTitle.setTextColor(Color.WHITE);
        wTitle.setPadding(0, 0, 0, Math.round(8 * dp));
        widthCard.addView(wTitle);

        int[][] widthRows = {
            {175, 180, 185, 190, 195, 200},
            {205, 210, 215, 220, 225, 230},
            {235, 240, 245, 250, 270, 285},
            {300, 340}
        };
        for (int r = 0; r < widthRows.length; r++) {
            LinearLayout wRow = new LinearLayout(this);
            wRow.setOrientation(LinearLayout.HORIZONTAL);
            if (r > 0) {
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Math.round(6 * dp);
                wRow.setLayoutParams(rlp);
            }
            for (int idx = 0; idx < widthRows[r].length; idx++) {
                final int px = widthRows[r][idx];
                TextView chip = new TextView(this);
                chip.setText(String.valueOf(px));
                chip.setTextSize(13f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setTextColor(Color.WHITE);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(0, Math.round(9 * dp), 0, Math.round(9 * dp));
                GradientDrawable gd = new GradientDrawable();
                gd.setColor(Color.parseColor("#1D3550"));
                gd.setCornerRadius(7 * dp);
                gd.setStroke(Math.max(1, Math.round(1.2f * dp)), Color.parseColor("#40C4FF"));
                chip.setBackground(gd);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (idx > 0) clp.leftMargin = Math.round(5 * dp);
                chip.setLayoutParams(clp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyRadioSplitWidth(px);
                    }
                });
                wRow.addView(chip);
            }
            widthCard.addView(wRow);
        }
        root.addView(widthCard);

        root.addView(makeActionTile(
            "↩  Uruchom stary Auto + HA (Hybrid Assistant)",
            "Zwalnia ELM i uruchamia starego Hybrid Assistanta w split-screenie",
            "#1B2430", "#78909C", "#CFD8DC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    switchToOldHybridAssistant();
                }
            }
        ));

        // ===== 5. DIAGNOSTYKA I LOGGER CSV =====
        root.addView(makeSectionHeader("DIAGNOSTYKA I LOGGER CSV", "#00E676", dp));

        LinearLayout diagCard = makeDarkCard("#12232B", "#264653", dp);
        diagCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        btnCsvLog = makePillToggle("Zapis logu CSV", "Zapamiętuje stan po restarcie aplikacji", dp, diagCard,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onLogButtonClick();
                    syncOptionsUi();
                }
            });
        root.addView(diagCard);

        root.addView(makeActionTile(
            "🔋  Test baterii HV (14 bloków)",
            "Napięcia wszystkich bloków, rozjazd ΔV i rezystancja mΩ",
            "#11281E", "#00E676", "#B9F6CA", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    openBatteryDialog();
                }
            }
        ));

        root.addView(makeActionTile(
            "🔍  Sonda odczytu ECU 750 + klima 7C4",
            "Bezpieczny skan tylko do odczytu → Pobrane/AurisHUD",
            "#142334", "#40C4FF", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    sendCustomCmd("BODY_PROBE", "Sonda ECU 750 + A/C 7C4 (tylko odczyt)");
                }
            }
        ));

        // ===== 6. USTAWIENIA RZADKIE (TECHSTREAM · 7C0 i 750/40) — NA SAMYM DOLE =====
        root.addView(makeSectionHeader("RZADKIE: KOMFORT I KIERUNKOWSKAZY (ECU 7C0)", "#4FC3F7", dp));

        LinearLayout laneTile = makeActionTile(
            "↔  Kierunkowskaz autostradowy (liczba mrugnięć)",
            "Odczytywanie...",
            "#142530", "#29B6F6", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openLaneFlashPicker();
                }
            }
        );
        tvLaneFlashVal = (TextView) laneTile.getChildAt(1);
        root.addView(laneTile);

        LinearLayout lightTile = makeActionTile(
            "💡  Czas wygaszania lampki wnętrza (2112)",
            "Odczytywanie...",
            "#142530", "#29B6F6", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openLightTimePicker();
                }
            }
        );
        tvLightTimeVal = (TextView) lightTile.getChildAt(1);
        root.addView(lightTile);

        LinearLayout comfortCard = makeDarkCard("#152233", "#2A3F59", dp);
        comfortCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));

        tvComfortStatus = makeInlineStatusView(dp);
        comfortCard.addView(tvComfortStatus);
        comfortCard.addView(makeDivider(dp));

        btnRevSingle = makePillToggle("Wsteczny (R): tylko 1 pik", "WŁ = 1 krótki pik · WYŁ = ciągły pisk", dp, comfortCard,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!ObdService.DATA.connected) {
                        Toast.makeText(MainActivity.this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean nextOn = (ObdService.DATA.revSingleBeep != 1);
                    sendComfortCmdSilent(nextOn ? "REV_SINGLE" : "REV_CONT");
                }
            });
        comfortCard.addView(makeDivider(dp));
        btnSeatBelt = makePillToggle("Piszczenie pasów", "WŁ = fabryczne · WYŁ = wyciszone", dp, comfortCard,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!ObdService.DATA.connected) {
                        Toast.makeText(MainActivity.this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean nextOn = (ObdService.DATA.seatBeltBeep != 1);
                    sendComfortCmdSilent(nextOn ? "BELT_ON" : "BELT_OFF");
                }
            });
        root.addView(comfortCard);

        // ===== 7. NADWOZIE I SZYBY (ECU 750/40 · TECHSTREAM) =====
        root.addView(makeSectionHeader("RZADKIE: SZYBY Z PILOTA I NADWOZIE (ECU 750/40)", "#00E676", dp));

        LinearLayout bodyCard = makeDarkCard("#12232B", "#264653", dp);
        bodyCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));

        // Inline status at the TOP of the card so the result is visible immediately!
        tvBodyStatus = makeInlineStatusView(dp);
        bodyCard.addView(tvBodyStatus);
        tvBodyStatus.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showUnsupportedBody = !showUnsupportedBody;
                syncOptionsUi();
                return true;
            }
        });
        bodyCard.addView(makeDivider(dp));

        btnPwUpRemote = makeBodyPillToggle("Domykanie szyb z pilota", "Przytrzymaj ZAMKNIJ (2113 bit 2)", "13", 0, "20", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnPwDownRemote = makeBodyPillToggle("Otwieranie szyb z pilota", "Przytrzymaj OTWÓRZ (2113 bit 3)", "13", 0, "10", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnPwUpKey = makeBodyPillToggle("Domykanie szyb z kluczyka", "Przekręć kluczyk w zamku (2113 bit 0)", "13", 0, "80", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnPwDownKey = makeBodyPillToggle("Otwieranie szyb z kluczyka", "Przekręć kluczyk w zamku (2113 bit 1)", "13", 0, "40", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnHazardAns = makeBodyPillToggle("Awaryjne przy zamykaniu z pilota", "Mrugnięcie kierunkami (2114 B0 bit 4)", "14", 0, "08", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnWirelessBuzz = makeBodyPillToggle("Pikanie przy zamykaniu z pilota", "Sygnał dźwiękowy zamka (2114 B0 bit 5)", "14", 0, "04", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnWirelessAutoLock = makeBodyPillToggle("Auto-ponowne zamknięcie z pilota", "Zamyka po 30-60s bez otwarcia drzwi (2114)", "14", 1, "04", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnAutoLockSpd = makeBodyPillToggle("Auto-ryglowanie od prędkości", "Ryglowanie po ruszeniu (2111 B1 bit 0)", "11", 1, "80", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnAutoLockShift = makeBodyPillToggle("Auto-ryglowanie przy wyjściu z P", "Ryglowanie po wrzuceniu D/R (2111 B1 bit 1)", "11", 1, "40", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        btnAutoUnlockShift = makeBodyPillToggle("Auto-odryglowanie przy P", "Odryglowanie po wrzuceniu P (2111 B1 bit 2)", "11", 1, "20", dp, bodyCard);
        root.addView(bodyCard);

        if (ObdService.DATA.connected && !ObdService.DATA.customBusy) {
            sendComfortCmdSilent("READ_COMFORT");
        }
        syncOptionsUi();

        optionsDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Opcje — Auris HUD")
            .setView(scroll)
            .setNegativeButton("Zamknij", null)
            .create();
        optionsDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (openedFromFloating && HudSlots.floatingEnabled) {
                    finishFloatingPopupIfNeeded();
                    return;
                }
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        LocalAdb.runShellAsync("W=$(sed -n 's/^HUD_W=//p' /data/local/tmp/autoha.sh 2>/dev/null | head -n 1); [ -n \"$W\" ] && am stack resize-docked-stack 0 0 $W 720 0 0 $W 720", null);
                    }
                }, 180);
            }
        });
        optionsDialog.show();
    }

    private TextView makeSectionHeader(String title, String hexColor, float dp) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor(hexColor));
        tv.setPadding(Math.round(4 * dp), Math.round(10 * dp), 0, Math.round(6 * dp));
        return tv;
    }

    private LinearLayout makeDarkCard(String bgHex, String strokeHex, float dp) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgHex));
        gd.setCornerRadius(10 * dp);
        gd.setStroke(Math.max(1, Math.round(1.2f * dp)), Color.parseColor(strokeHex));
        box.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Math.round(8 * dp);
        box.setLayoutParams(lp);
        return box;
    }

    private View makeDivider(float dp) {
        View v = new View(this);
        v.setBackgroundColor(Color.parseColor("#24354A"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * dp)));
        lp.topMargin = Math.round(6 * dp);
        lp.bottomMargin = Math.round(6 * dp);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView makeInlineStatusView(float dp) {
        TextView tv = new TextView(this);
        tv.setTextSize(12f);
        tv.setTextColor(Color.parseColor("#80CBC4"));
        tv.setPadding(Math.round(4 * dp), Math.round(4 * dp), Math.round(4 * dp), Math.round(6 * dp));
        return tv;
    }

    private TextView makePillToggle(String title, String subtitle, float dp, LinearLayout parent, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Math.round(4 * dp), 0, Math.round(4 * dp));
        row.setClickable(true);
        row.setOnClickListener(listener);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = Math.round(8 * dp);
        texts.setLayoutParams(tlp);

        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextSize(14.5f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(Color.WHITE);
        texts.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText(subtitle);
        t2.setTextSize(11.2f);
        t2.setTextColor(Color.parseColor("#90A4AE"));
        texts.addView(t2);

        TextView pill = new TextView(this);
        pill.setText("...");
        pill.setTextSize(12.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setGravity(Gravity.CENTER);
        pill.setMinWidth(Math.round(58 * dp));
        pill.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        pill.setOnClickListener(listener);

        row.addView(texts);
        row.addView(pill);
        parent.addView(row);
        return pill;
    }

    private TextView makeBodyPillToggle(final String title, String subtitle, final String pidHex, final int byteIdx, final String maskHex, float dp, LinearLayout parent) {
        TextView bodyPill = makePillToggle(title, subtitle, dp, parent, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!ObdService.DATA.connected) {
                    Toast.makeText(MainActivity.this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
                    return;
                }
                int curState = getBodyStateByKey(pidHex, byteIdx, maskHex);
                if (curState == -2) {
                    ObdService.DATA.bodyStatus = "✗ " + title + ": nieobsługiwane przez to ECU (750/40)";
                    syncOptionsUi();
                    return;
                }
                boolean nextOn = (curState != 1);
                String valHex = nextOn ? maskHex : "00";
                ObdService.DATA.bodyStatus = "Zapisywanie: " + title + " → " + (nextOn ? "WŁ" : "WYŁ") + "...";
                syncOptionsUi();
                sendComfortCmdSilent("BODY_SET:" + pidHex + ":" + byteIdx + ":" + maskHex + ":" + valHex + ":" + title);
            }
        });
        bodyPill.setTag(pidHex);
        return bodyPill;
    }

    /** True when this car's body ECU refused a customize write for the PID (remembered per install). */
    private boolean bodyWriteBlocked(String pidHex) {
        return getSharedPreferences("aurishud", MODE_PRIVATE).getInt("body_wr_" + pidHex, -1) == 0;
    }

    /**
     * Hides a body option this car does not support (read refused or write refused) together with the
     * divider above it. The option stays in the app and shows up on cars that do support it.
     * Returns 1 when hidden.
     */
    private int syncBodyRow(TextView pill, int state) {
        if (pill == null || !(pill.getParent() instanceof View)) return 0;
        boolean hide = !showUnsupportedBody && (state == -2 || bodyWriteBlocked(String.valueOf(pill.getTag())));
        View row = (View) pill.getParent();
        row.setVisibility(hide ? View.GONE : View.VISIBLE);
        if (row.getParent() instanceof ViewGroup) {
            ViewGroup card = (ViewGroup) row.getParent();
            int idx = card.indexOfChild(row);
            if (idx > 0) card.getChildAt(idx - 1).setVisibility(hide ? View.GONE : View.VISIBLE);
        }
        return hide ? 1 : 0;
    }

    private int getBodyStateByKey(String pidHex, int byteIdx, String maskHex) {
        ObdData d = ObdService.DATA;
        if ("13".equals(pidHex) && "20".equals(maskHex)) return d.bodyPwUpRemote;
        if ("13".equals(pidHex) && "10".equals(maskHex)) return d.bodyPwDownRemote;
        if ("13".equals(pidHex) && "80".equals(maskHex)) return d.bodyPwUpKey;
        if ("13".equals(pidHex) && "40".equals(maskHex)) return d.bodyPwDownKey;
        if ("11".equals(pidHex) && "80".equals(maskHex)) return d.bodyAutoLockSpd;
        if ("11".equals(pidHex) && "40".equals(maskHex)) return d.bodyAutoLockShift;
        if ("11".equals(pidHex) && "20".equals(maskHex)) return d.bodyAutoUnlockShift;
        if ("14".equals(pidHex) && byteIdx == 0 && "08".equals(maskHex)) return d.bodyHazardAns;
        if ("14".equals(pidHex) && byteIdx == 0 && "04".equals(maskHex)) return d.bodyWirelessBuzz;
        if ("14".equals(pidHex) && byteIdx == 1 && "04".equals(maskHex)) return d.bodyWirelessAutoLock;
        return -1;
    }

    private void confirmAndSendInline(String title, String message, final String code) {
        if (!ObdService.DATA.connected) {
            ObdService.DATA.driveStatus = "✗ Brak połączenia z OBD-II (włącz zapłon IG-ON).";
            syncOptionsUi();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Wykonaj", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    ObdService.DATA.driveStatus = "Wysyłanie polecenia do 7E2...";
                    syncOptionsUi();
                    sendComfortCmdSilent(code);
                }
            })
            .setNegativeButton("Anuluj", null)
            .show();
    }

    private LinearLayout makeActionTile(String title, String subtitle, String bgHex, String strokeHex, String subHex, float dp, View.OnClickListener listener) {
        LinearLayout tile = makeDarkCard(bgHex, strokeHex, dp);
        tile.setPadding(Math.round(14 * dp), Math.round(12 * dp), Math.round(14 * dp), Math.round(12 * dp));
        tile.setClickable(true);
        tile.setFocusable(true);

        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextSize(15f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(Color.WHITE);
        tile.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText(subtitle);
        t2.setTextSize(12f);
        t2.setTextColor(Color.parseColor(subHex));
        t2.setPadding(0, Math.round(2 * dp), 0, 0);
        tile.addView(t2);

        tile.setOnClickListener(listener);
        return tile;
    }

    private void syncOptionsUi() {
        ObdData d = ObdService.DATA;
        stylePill(btnCsvLog, d.loggingEnabled ? 1 : 0, false);
        stylePill(btnRevSingle, d.revSingleBeep, d.customBusy || !d.connected);
        stylePill(btnSeatBelt, d.seatBeltBeep, d.customBusy || !d.connected);
        stylePill(btnPwUpRemote, d.bodyPwUpRemote, d.customBusy || !d.connected);
        stylePill(btnPwDownRemote, d.bodyPwDownRemote, d.customBusy || !d.connected);
        stylePill(btnPwUpKey, d.bodyPwUpKey, d.customBusy || !d.connected);
        stylePill(btnPwDownKey, d.bodyPwDownKey, d.customBusy || !d.connected);
        stylePill(btnAutoLockSpd, d.bodyAutoLockSpd, d.customBusy || !d.connected);
        stylePill(btnAutoLockShift, d.bodyAutoLockShift, d.customBusy || !d.connected);
        stylePill(btnAutoUnlockShift, d.bodyAutoUnlockShift, d.customBusy || !d.connected);
        stylePill(btnHazardAns, d.bodyHazardAns, d.customBusy || !d.connected);
        stylePill(btnWirelessBuzz, d.bodyWirelessBuzz, d.customBusy || !d.connected);
        stylePill(btnWirelessAutoLock, d.bodyWirelessAutoLock, d.customBusy || !d.connected);
        int bodyHidden = 0;
        bodyHidden += syncBodyRow(btnPwUpRemote, d.bodyPwUpRemote);
        bodyHidden += syncBodyRow(btnPwDownRemote, d.bodyPwDownRemote);
        bodyHidden += syncBodyRow(btnPwUpKey, d.bodyPwUpKey);
        bodyHidden += syncBodyRow(btnPwDownKey, d.bodyPwDownKey);
        bodyHidden += syncBodyRow(btnAutoLockSpd, d.bodyAutoLockSpd);
        bodyHidden += syncBodyRow(btnAutoLockShift, d.bodyAutoLockShift);
        bodyHidden += syncBodyRow(btnAutoUnlockShift, d.bodyAutoUnlockShift);
        bodyHidden += syncBodyRow(btnHazardAns, d.bodyHazardAns);
        bodyHidden += syncBodyRow(btnWirelessBuzz, d.bodyWirelessBuzz);
        bodyHidden += syncBodyRow(btnWirelessAutoLock, d.bodyWirelessAutoLock);
        if (tvLightTimeVal != null && tvLightTimeVal.getParent() instanceof View) {
            boolean hideLight = !showUnsupportedBody && (d.bodyLightTime == -2 || bodyWriteBlocked("12"));
            ((View) tvLightTimeVal.getParent()).setVisibility(hideLight ? View.GONE : View.VISIBLE);
            if (hideLight) bodyHidden++;
        }

        if (tvDriveStatus != null) {
            if (d.driveStatus.isEmpty()) {
                tvDriveStatus.setText("Status 7E2: gotowe (dla ESP OFF i Maintenance auto musi być w IG-ON, nie READY).");
                tvDriveStatus.setTextColor(Color.parseColor("#90A4AE"));
            } else {
                tvDriveStatus.setText(d.driveStatus);
                tvDriveStatus.setTextColor(d.driveStatus.startsWith("✓")
                    ? Color.parseColor("#00E676")
                    : (d.driveStatus.startsWith("✗") ? Color.parseColor("#FF5252") : Color.parseColor("#FFCC80")));
            }
        }
        if (tvComfortStatus != null) {
            if (!d.connected) {
                tvComfortStatus.setText("Połącz się z OBD-II, aby odczytać i zmieniać opcje 7C0.");
                tvComfortStatus.setTextColor(Color.parseColor("#90A4AE"));
            } else if (!d.comfortStatus.isEmpty()) {
                tvComfortStatus.setText(d.comfortStatus);
                tvComfortStatus.setTextColor(d.comfortStatus.contains("✓") ? Color.parseColor("#00E676") : Color.parseColor("#80CBC4"));
            } else {
                tvComfortStatus.setText("Gotowe (ECU 7C0).");
                tvComfortStatus.setTextColor(Color.parseColor("#80CBC4"));
            }
        }
        if (tvBodyStatus != null) {
            if (!d.connected) {
                tvBodyStatus.setText("Połącz się z OBD-II, aby odczytać i zmieniać opcje 750/40.");
                tvBodyStatus.setTextColor(Color.parseColor("#90A4AE"));
            } else if (bodyHidden > 0 && !d.bodyStatus.startsWith("Zapis") && !d.bodyStatus.startsWith("Odczyt")) {
                tvBodyStatus.setText("Ukryto " + bodyHidden + " funkcji, których ten samochód nie obsługuje. Przytrzymaj tutaj, aby je pokazać.");
                tvBodyStatus.setTextColor(Color.parseColor("#90A4AE"));
            } else if (!d.bodyStatus.isEmpty()) {
                tvBodyStatus.setText(d.bodyStatus);
                tvBodyStatus.setTextColor(d.bodyStatus.startsWith("✓") || d.bodyStatus.contains("✓")
                    ? Color.parseColor("#00E676")
                    : (d.bodyStatus.startsWith("✗") ? Color.parseColor("#FF5252") : Color.parseColor("#80CBC4")));
            } else {
                tvBodyStatus.setText("Gotowe (ECU 750/40).");
                tvBodyStatus.setTextColor(Color.parseColor("#80CBC4"));
            }
        }
        if (tvLaneFlashVal != null) {
            if (d.meterLaneFlashRaw >= 0) {
                tvLaneFlashVal.setText("Ostatnio zapisane: " + meterLaneLabel(d.meterLaneFlashRaw) + " (kliknij, aby zmienić)");
            } else {
                tvLaneFlashVal.setText("Kliknij, aby wybrać: OFF / 3 / 5 / 7 (auto nie pozwala odczytać)");
            }
        }
        if (tvLightTimeVal != null) {
            if (d.bodyLightTime == -2) tvLightTimeVal.setText("Nieobsługiwane w tej wersji ECU (2112)");
            else if (d.bodyLightTime < 0) tvLightTimeVal.setText("Kliknij, aby wybrać: 7.5 s / 15 s / 30 s");
            else tvLightTimeVal.setText("Aktualnie: " + lightTimeLabel(d.bodyLightTime) + " (kliknij, aby zmienić)");
        }
    }

    private void stylePill(TextView pill, int state, boolean busy) {
        if (pill == null) return;
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(14 * dp);
        if (state == -2) {
            gd.setColor(Color.parseColor("#182028"));
            gd.setStroke(Math.max(1, Math.round(1 * dp)), Color.parseColor("#37474F"));
            pill.setText("N/D");
            pill.setTextColor(Color.parseColor("#607D8B"));
            pill.setAlpha(0.55f);
        } else if (state == 1) {
            gd.setColor(Color.parseColor("#00C853"));
            gd.setStroke(Math.max(1, Math.round(1.2f * dp)), Color.parseColor("#69F0AE"));
            pill.setText("WŁ");
            pill.setTextColor(Color.parseColor("#061A0E"));
            pill.setAlpha(busy ? 0.6f : 1.0f);
        } else if (state == 0) {
            gd.setColor(Color.parseColor("#263238"));
            gd.setStroke(Math.max(1, Math.round(1.2f * dp)), Color.parseColor("#607D8B"));
            pill.setText("WYŁ");
            pill.setTextColor(Color.parseColor("#ECEFF1"));
            pill.setAlpha(busy ? 0.6f : 1.0f);
        } else {
            gd.setColor(Color.parseColor("#1B2836"));
            gd.setStroke(Math.max(1, Math.round(1 * dp)), Color.parseColor("#455A64"));
            pill.setText("...");
            pill.setTextColor(Color.parseColor("#90A4AE"));
            pill.setAlpha(0.75f);
        }
        pill.setBackground(gd);
    }

    private void openLaneFlashPicker() {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] labels = {"Wyłączony (OFF)", "3 mrugnięcia", "5 mrugnięć", "7 mrugnięć"};
        final int[] blinks = {0, 3, 5, 7};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Kierunkowskaz autostradowy (lekkie dotknięcie)")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    sendComfortCmdSilent("METER_LANE:" + blinks[w]);
                }
            })
            .setNegativeButton("Anuluj", null)
            .show();
    }

    private static String meterLaneLabel(int raw) {
        int c = (raw >> 6) & 0x03;
        if (c == 0) return "OFF";
        if (c == 1) return "3 mrugnięcia";
        if (c == 2) return "5 mrugnięć";
        return "7 mrugnięć";
    }

    private void openLightTimePicker() {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ObdService.DATA.bodyLightTime == -2) {
            Toast.makeText(this, "ECU 750/40 nie obsługuje PID 2112 w tej wersji", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] labels = {"7.5 sekundy", "15 sekund", "30 sekund"};
        final String[] vals = {"40", "00", "80"}; // bits 0..1 of byte 0 (1=7.5s, 0=15s, 2=30s shifted <<6)
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Czas wygaszania lampki wnętrza (750/40)")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    sendComfortCmdSilent("BODY_SET:12:0:C0:" + vals[w] + ":Lampka " + labels[w]);
                }
            })
            .setNegativeButton("Anuluj", null)
            .show();
    }

    private static String laneFlashLabel(int v) {
        if (v == 0) return "OFF";
        if (v == 8) return "3 mrugnięcia";
        if (v == 9) return "5 mrugnięć";
        if (v == 10) return "7 mrugnięć";
        if (v == 11) return "9 mrugnięć";
        return "kod " + v;
    }

    private static String lightTimeLabel(int v) {
        if (v == 1) return "7.5 s";
        if (v == 0 || v == 3) return "15 s";
        if (v == 2) return "30 s";
        return "kod " + v;
    }

    private void sendComfortCmdSilent(String code) {
        Intent i = new Intent(this, ObdService.class);
        i.setAction(ObdService.ACTION_CUSTOM_CMD);
        i.putExtra(ObdService.EXTRA_CUSTOM, code);
        startObdService(i);
    }

    private void openBatteryDialog() {
        if (ObdService.DATA.connected && !HudSlots.demoMode && !ObdService.DATA.batCheckBusy) {
            startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
        }
        HudPopups.showBattery(this, new Runnable() {
            @Override public void run() {
                if (ObdService.DATA.connected && !HudSlots.demoMode) {
                    startObdService(new Intent(MainActivity.this, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
                }
            }
        });
    }

    @SuppressWarnings("unused")
    private void openBatteryDialogLegacy() {
        batDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Kondycja baterii HV (14 bloków)")
            .setMessage(buildBatteryText())
            .setPositiveButton("Odśwież", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    startObdService(new Intent(MainActivity.this, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
                    openBatteryDialog();
                }
            })
            .setNegativeButton("Zamknij", null)
            .create();
        batDialog.show();
    }

    private String buildBatteryText() {
        ObdData d = ObdService.DATA;
        if (!d.connected) {
            return "Brak połączenia z adapterem OBD-II.\nPołącz się z autem w trybie READY.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(d.batCheckStatus.isEmpty() ? "Odczyt..." : d.batCheckStatus).append("\n");
        sb.append(String.format("SOC: %.1f%% · %.1f V · %+.1f A\n\n", d.socPct, d.hvVoltageV, -d.hvCurrentA));
        if (d.batMinIdx >= 0) {
            for (int i = 0; i < 14; i += 2) {
                String r1 = d.batBlockMohm[i] > 0 ? (" " + d.batBlockMohm[i] + "mΩ") : "";
                String r2 = d.batBlockMohm[i + 1] > 0 ? (" " + d.batBlockMohm[i + 1] + "mΩ") : "";
                String m1 = (i == d.batMinIdx) ? "▼" : ((i == d.batMaxIdx) ? "▲" : " ");
                String m2 = (i + 1 == d.batMinIdx) ? "▼" : ((i + 1 == d.batMaxIdx) ? "▲" : " ");
                sb.append(String.format("B%02d%s %.2fV%s   |   B%02d%s %.2fV%s\n",
                    i + 1, m1, d.batBlockV[i], r1,
                    i + 2, m2, d.batBlockV[i + 1], r2));
            }
            sb.append("\nNorma ΔV: ≤0.20 V (idealna), ≤0.35 V (ok).");
        }
        return sb.toString();
    }

    private void confirmAndSendCustom(String title, String message, final String code, final String resultTitle) {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Wykonaj", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    sendCustomCmd(code, resultTitle);
                }
            })
            .setNegativeButton("Anuluj", null)
            .show();
    }

    private void sendCustomCmd(String code, String title) {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Brak połączenia z OBD-II (auto musi być w READY)", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, ObdService.class);
        i.setAction(ObdService.ACTION_CUSTOM_CMD);
        i.putExtra(ObdService.EXTRA_CUSTOM, code);
        startObdService(i);
        customDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage("Wysyłanie polecenia...")
            .setNegativeButton("Zamknij", null)
            .create();
        customDialog.show();
    }

    @Override
    public void onDtcButtonClick() {
        if (ObdService.DATA.connected && !ObdService.DATA.dtcBusy) {
            startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_SCAN_DTC));
        }
        HudPopups.showDtc(this, new Runnable() {
            @Override public void run() {
                if (!ObdService.DATA.connected) {
                    Toast.makeText(MainActivity.this, "Brak połączenia z ELM327", Toast.LENGTH_SHORT).show();
                    return;
                }
                startObdService(new Intent(MainActivity.this, ObdService.class).setAction(ObdService.ACTION_SCAN_DTC));
            }
        }, new Runnable() {
            @Override public void run() {
                confirmClearDtc();
            }
        });
    }

    private void confirmClearDtc() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Wyczyścić błędy OBD-II?")
            .setMessage("Wyśle polecenie OBD Mode 04 do sterowników silnika (7E0) i układu hybrydowego (7E2).")
            .setPositiveButton("Tak, wyczyść", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    startObdService(new Intent(MainActivity.this, ObdService.class).setAction(ObdService.ACTION_CLEAR_DTC));
                    onDtcButtonClick();
                }
            })
            .setNegativeButton("Anuluj", null)
            .show();
    }

    private void updateDtcDialogMessage() {
        if (dtcDialog != null) {
            dtcDialog.setMessage(buildDtcText());
        }
    }

    private String buildDtcText() {
        ObdData d = ObdService.DATA;
        if (!d.connected) {
            return "Brak połączenia z adapterem ELM327.\nPołącz się z samochodem (READY), aby odczytać błędy.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(d.dtcStatus.isEmpty() ? "Gotowy do skanowania." : d.dtcStatus);
        List<String> list = d.getDtcCopy();
        if (!list.isEmpty()) {
            sb.append("\n\n");
            for (String code : list) {
                sb.append("• ").append(code).append("\n");
            }
        }
        return sb.toString();
    }

    @Override
    public void onFanButtonClick() {
        // Cycle HV Battery Fan: Auto (-1) -> TEST (-2: 15s pulse every 10m) -> 3 -> 5 -> 6 (MAX) -> Auto
        int cur = ObdService.DATA.hvFanManual;
        int next;
        String label;
        if (cur == -1) { next = -2; label = "Wentylator HV: TRYB TESTU (15s co 10 min)"; }
        else if (cur == -2) { next = 3; label = "Wentylator HV: Ręczny 3/6"; }
        else if (cur == 3) { next = 5; label = "Wentylator HV: Ręczny 5/6"; }
        else if (cur == 5) { next = 6; label = "Wentylator HV: MAX 6/6"; }
        else { next = -1; label = "Wentylator HV: AUTO"; }

        Intent i = new Intent(this, ObdService.class);
        i.setAction(ObdService.ACTION_SET_FAN);
        i.putExtra(ObdService.EXTRA_FAN, next);
        startObdService(i);
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onLogButtonClick() {
        final boolean enabled = ObdService.DATA.loggingEnabled;
        String[] items = {
            enabled ? ("⏹ Zatrzymaj logowanie CSV (" + ObdService.DATA.logRows + " wierszy)") : "● Włącz logowanie CSV",
            "📡 Zrzut pasywny ramek CAN (8 s)",
            "📤 Udostępnij / wyślij logi (Pobrane/AurisHUD)"
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Logi CSV → Pobrane/AurisHUD")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) {
                        Intent i = new Intent(MainActivity.this, ObdService.class);
                        i.setAction(ObdService.ACTION_TOGGLE_LOG);
                        startObdService(i);
                        String msg = !enabled
                            ? "Logowanie CSV: WŁĄCZONE → Pobrane/AurisHUD"
                            : ("Logowanie CSV: ZATRZYMANE (" + ObdService.DATA.logRows + " wierszy)");
                        Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                    } else if (which == 1) {
                        onLogLongClick();
                    } else if (which == 2) {
                        shareRecentLogs();
                    }
                }
            })
            .setNegativeButton("Zamknij", null)
            .show();
    }

    private void shareRecentLogs() {
        int migrated = LogStorage.exportLegacyLogsToDownloads(this);
        ArrayList<Uri> uris = LogStorage.listDownloadLogUris(this, 5);
        if (uris.isEmpty()) {
            Toast.makeText(this, "Brak plików CSV w Pobrane/AurisHUD", Toast.LENGTH_SHORT).show();
            return;
        }
        if (migrated > 0) {
            Toast.makeText(this, "Skopiowano starsze logi (" + migrated + ") do Pobrane/AurisHUD", Toast.LENGTH_SHORT).show();
        }
        Intent share;
        if (uris.size() == 1) {
            share = new Intent(Intent.ACTION_SEND);
            share.setType("text/csv");
            share.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            share = new Intent(Intent.ACTION_SEND_MULTIPLE);
            share.setType("text/csv");
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(share, "Wyślij logi Auris HUD (" + uris.size() + " pliki)"));
        } catch (Exception e) {
            Toast.makeText(this, "Pliki są gotowe w Pobrane/AurisHUD", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onLogLongClick() {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Połącz się z adapterem OBD, aby zrzucić ramki CAN", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ObdService.DATA.canSniffBusy) {
            Toast.makeText(this, "Zrzut CAN już trwa...", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, ObdService.class);
        i.setAction(ObdService.ACTION_CAN_SNIFF);
        startObdService(i);
        Toast.makeText(this, "Zrzut pasywny CAN (8s) → Pobrane/AurisHUD/can_summary_*.csv", Toast.LENGTH_LONG).show();
    }

    private void applyRadioSplitWidth(final int px) {
        if (optionsDialog != null && optionsDialog.isShowing()) {
            optionsDialog.dismiss();
        }
        Toast.makeText(this, "Ustawiam szerokość panelu: " + px + " px...", Toast.LENGTH_SHORT).show();
        final String cmd = "sed -i 's/HUD_W=.*/HUD_W=" + px + "/' /data/local/tmp/autoha.sh 2>/dev/null; "
            + "sleep 0.2; am stack resize-docked-stack 0 0 " + px + " 720 0 0 " + px + " 720";
        LocalAdb.runShellAsync(cmd, new Runnable() {
            @Override
            public void run() {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MainActivity.this, "Zapisano szerokość: " + px + " px ✓", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void switchToOldHybridAssistant() {
        // Release ELM327 first so Hybrid Assistant can immediately grab Bluetooth!
        try {
            Intent stopIntent = new Intent(this, ObdService.class);
            stopIntent.setAction(ObdService.ACTION_STOP);
            startService(stopIntent);
        } catch (Exception ignored) {}
        Toast.makeText(this, "Zwalniam ELM i uruchamiam Hybrid Assistant...", Toast.LENGTH_SHORT).show();
        LocalAdb.runShellAsync("/system/bin/sh /data/local/tmp/autoha_ha.sh", null);
    }

    private void exitAndReleaseElm() {
        try {
            Intent stopIntent = new Intent(this, ObdService.class);
            stopIntent.setAction(ObdService.ACTION_STOP);
            startService(stopIntent);
        } catch (Exception ignored) {
            try { stopService(new Intent(this, ObdService.class)); } catch (Exception ignored2) {}
        }
        Toast.makeText(this, "ELM327 zwolniony · zamykanie Auris HUD", Toast.LENGTH_SHORT).show();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (Build.VERSION.SDK_INT >= 21) {
                    finishAndRemoveTask();
                } else {
                    finish();
                }
            }
        }, 250);
    }

    @Override
    public void onSpeedCardClick() {
        HudPopups.showUniversalSlotPicker(this, 2, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                HudOverlay.forceRedraw();
            }
        });
    }

    @Override
    public void onTripSummaryClick() {
        HudPopups.showTripSummary(this, new Runnable() {
            @Override public void run() {
                ObdService.DATA.resetTrip();
                Toast.makeText(MainActivity.this, "Statystyki trasy wyzerowane", Toast.LENGTH_SHORT).show();
            }
        }, new Runnable() {
            @Override public void run() {
                HudSlots.resetTank(MainActivity.this);
                ObdService.DATA.refuelDetected = false;
                Toast.makeText(MainActivity.this, "Licznik od tankowania wyzerowany", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public void onCabinAcClick() {
        HudOptions.show(this, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                HudOverlay.forceRedraw();
            }
        }, 3); // Open directly on AUTO tab (Smart A/C 7C4 controls)
    }

    private String buildTripText() {
        ObdData d = ObdService.DATA;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Dystans całkowity: %.2f km\n", d.tripDistKm));
        sb.append(String.format("Jazda EV: %.2f km (%d%%)\n", d.tripEvDistKm, d.tripEvPct));
        sb.append(String.format("Zużyte paliwo: %.3f L\n", d.tripFuelL));
        sb.append(String.format("Średnie spalanie: %.2f L/100 km\n", d.avgFuelL100));
        if (d.avgFuelLkwh > 0.05f) {
            float avgEta = Math.min(42f, (3600f / (d.avgFuelLkwh * 745f * 43f)) * 100f);
            sb.append(String.format("Średnia sprawność ICE: %.0f%% (%.2f L/kWh)\n", avgEta, d.avgFuelLkwh));
        }
        if (d.sessionBrakesTotal > 0) {
            int pct = Math.round(100f * d.sessionBrakesPure / d.sessionBrakesTotal);
            sb.append(String.format("Hamowania czystą rekuperacją: %d / %d (%d%%)\n",
                d.sessionBrakesPure, d.sessionBrakesTotal, pct));
        }
        sb.append("\nEtap nagrzewania: ").append(d.warmupStage);
        if ("S3".equals(d.warmupStage)) {
            sb.append(" (czeka na IDLE CHECK)");
        }
        return sb.toString();
    }

    @Override
    public void onBrakeCardClick() {
        HudPopups.showEcoReport(this, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                HudOverlay.forceRedraw();
            }
        });
    }

    @SuppressWarnings("unused")
    private void legacyBrakeDialog() {
        ObdData d = ObdService.DATA;
        List<ObdData.BrakeEvent> list = d.getBrakeHistoryCopy();
        final float dp = getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * dp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0D1520"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(10 * dp), pad, Math.round(10 * dp));
        scroll.addView(root);

        int purePct = d.sessionBrakesTotal > 0 ? Math.round(100f * d.sessionBrakesPure / d.sessionBrakesTotal) : 0;
        String hdr = d.sessionBrakesTotal > 0
            ? String.format("WYNIK SESJI: %d%% CZYSTEJ REKUPERACJI (%d/%d)", purePct, d.sessionBrakesPure, d.sessionBrakesTotal)
            : "BRAK ZAREJESTROWANYCH HAMOWAŃ W TEJ TRASIE";
        root.addView(makeSectionHeader(hdr, purePct >= 80 ? "#00E676" : "#FFD600", dp));

        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Hamowania powyżej 10 km/h pojawią się tutaj automatycznie po zwolnieniu pedału hamulca.");
            empty.setTextColor(Color.parseColor("#90A4AE"));
            empty.setTextSize(13f);
            empty.setPadding(Math.round(4 * dp), Math.round(6 * dp), Math.round(4 * dp), Math.round(6 * dp));
            root.addView(empty);
        } else {
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);
            for (int idx = 0; idx < list.size(); idx++) {
                ObdData.BrakeEvent ev = list.get(idx);
                String bgHex = ev.pureRegen ? "#0F291C" : "#331418";
                String stHex = ev.pureRegen ? "#00E676" : "#FF5252";
                String subHex = ev.pureRegen ? "#B9F6CA" : "#FFCDD2";
                String title = String.format("%s  ·  %d → %d km/h  (%.1fs)",
                    sdf.format(new java.util.Date(ev.timeMs)), ev.startSpeed, ev.endSpeed, ev.durationTenths / 10f);
                String sub = ev.pureRegen
                    ? String.format("✓ CZYSTA REKUPERACJA (%d%%)", ev.avgRegenPct)
                    : String.format("⚠ UŻYTO TARCZ · REKUPERACJA %d%%", ev.avgRegenPct);
                LinearLayout tile = makeDarkCard(bgHex, stHex, dp);
                tile.setPadding(Math.round(12 * dp), Math.round(8 * dp), Math.round(12 * dp), Math.round(8 * dp));
                TextView t1 = new TextView(this);
                t1.setText(title);
                t1.setTextSize(14f);
                t1.setTypeface(Typeface.DEFAULT_BOLD);
                t1.setTextColor(Color.WHITE);
                tile.addView(t1);
                TextView t2 = new TextView(this);
                t2.setText(sub);
                t2.setTextSize(12f);
                t2.setTypeface(Typeface.DEFAULT_BOLD);
                t2.setTextColor(Color.parseColor(subHex));
                tile.addView(t2);
                root.addView(tile);
            }
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Historia hamowań (ostatnie 15)")
            .setView(scroll)
            .setNegativeButton("Zamknij", null)
            .show();
    }

    @Override
    public void onSocCardClick() {
        openBatteryDialog();
    }

    @Override
    public void onTempsCardClick() {
        HudPopups.showUniversalSlotPicker(this, 3, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                HudOverlay.forceRedraw();
            }
        });
    }

    @Override
    public void onEcvtClick() {
        HudPopups.showUniversalSlotPicker(this, 1, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                HudOverlay.forceRedraw();
            }
        });
    }

    @Override
    public void onEcvt2Click() {
        HudPopups.showUniversalSlotPicker(this, 0, new Runnable() {
            @Override public void run() {
                if (hudView != null) hudView.invalidate();
                HudOverlay.forceRedraw();
            }
        });
    }

    private String buildTempsText() {
        ObdData d = ObdService.DATA;
        StringBuilder sb = new StringBuilder();
        sb.append("Silnik (płyn ICE): ").append(fmtTemp(d.iceTempC)).append("  [").append(d.warmupStage).append("]\n");
        sb.append("Bateria HV (max): ").append(fmtTemp(d.hvTempMaxC)).append("\n");
        sb.append("Bateria HV (min): ").append(fmtTemp(d.hvTempMinC)).append("\n");
        sb.append("Powietrze wlotowe HV: ").append(fmtTemp(d.hvIntakeTempC)).append("\n");
        sb.append("Inwerter: ").append(fmtTemp(d.invTempC)).append("\n");
        sb.append("Silnik MG1: ").append(fmtTemp(d.mg1TempC)).append("\n");
        sb.append("Silnik MG2: ").append(fmtTemp(d.mg2TempC)).append("\n");
        sb.append("Zewnętrzna: ").append(fmtTemp(d.ambTempC)).append("\n");
        sb.append("Wentylator HV: ").append(d.hvFanSpeed).append("/6");
        return sb.toString();
    }

    private String fmtTemp(int c) {
        return c <= -90 ? "--" : (c + "°C");
    }
}
