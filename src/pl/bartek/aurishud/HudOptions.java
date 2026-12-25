package pl.bartek.aurishud;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Thematic 4-tab Options dialog (HUD | OBD | RADIO | AUTO) + BT Picker + HV Battery Test.
 * Works both inside MainActivity AND directly as a TYPE_APPLICATION_OVERLAY window over
 * Android Auto / ZLINK / Maps without ever bringing MainActivity to the foreground.
 */
public final class HudOptions {
    private static AlertDialog activeOptionsDlg;
    private static AlertDialog activeSubDlg;
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static Runnable activeSync;
    private static boolean showUnsupportedBody = false;

    private static final Runnable syncTicker = new Runnable() {
        @Override public void run() {
            if (activeOptionsDlg != null && activeOptionsDlg.isShowing() && activeSync != null) {
                try { activeSync.run(); } catch (Exception ignored) {}
                handler.postDelayed(this, 250);
            }
        }
    };

    private HudOptions() {}

    public static void dismissAll() {
        handler.removeCallbacks(syncTicker);
        activeSync = null;
        if (activeSubDlg != null) {
            try { activeSubDlg.dismiss(); } catch (Exception ignored) {}
            activeSubDlg = null;
        }
        if (activeOptionsDlg != null) {
            try { activeOptionsDlg.dismiss(); } catch (Exception ignored) {}
            activeOptionsDlg = null;
        }
    }

    private static void startSvc(Context ctx, Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.getApplicationContext().startForegroundService(i);
            else ctx.getApplicationContext().startService(i);
        } catch (Exception ignored) {}
    }

    private static void sendComfortSilent(Context ctx, String code) {
        Intent i = new Intent(ctx.getApplicationContext(), ObdService.class);
        i.setAction(ObdService.ACTION_CUSTOM_CMD);
        i.putExtra(ObdService.EXTRA_CUSTOM, code);
        startSvc(ctx, i);
    }

    private static void restoreFloatingIfOverlay(Context ctx) {
        if (!(ctx instanceof Activity) && HudSlots.floatingEnabled && HudOverlay.isActive()) {
            HudOverlay.setTemporarilyHidden(false);
        }
    }

    // ------------------------------------------------------------------ BT + USB Picker (overlay-safe)
    public static void showBtPicker(final Context ctx) {
        final Context dCtx = HudPopups.dialogContext(ctx);
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        final List<String> labels = new ArrayList<String>();
        final List<String> macs = new ArrayList<String>();
        final List<String> names = new ArrayList<String>();
        final List<android.hardware.usb.UsbDevice> usbDevs = new ArrayList<android.hardware.usb.UsbDevice>();

        labels.add("↻ Ponów połączenie teraz");
        macs.add("");
        names.add("");
        usbDevs.add(null);

        // Connected USB ELM327 adapters (FTDI / CH340 / CP210x / PL2303 / CDC-ACM)
        List<android.hardware.usb.UsbDevice> usbs = UsbElmTransport.listDevices(ctx);
        for (android.hardware.usb.UsbDevice ud : usbs) {
            String lbl = UsbElmTransport.deviceLabel(ud);
            String id = UsbElmTransport.deviceId(ud);
            labels.add("🔌 USB: " + lbl + " (" + id.substring(4) + ")");
            macs.add(id);
            names.add(lbl);
            usbDevs.add(ud);
        }

        if (bt != null) {
            try {
                Set<BluetoothDevice> bonded = bt.getBondedDevices();
                if (bonded != null) {
                    for (BluetoothDevice d : bonded) {
                        String n = d.getName();
                        if (n == null || n.isEmpty()) n = d.getAddress();
                        labels.add("ᛒ " + n + " (" + d.getAddress() + ")");
                        macs.add(d.getAddress());
                        names.add(n);
                        usbDevs.add(null);
                    }
                }
            } catch (Exception ignored) {}
        }

        final boolean en = HudSlots.isEn();
        final String MANUAL_MAC_SENTINEL = "__MANUAL_MAC__";
        labels.add(en ? "⌨ Enter Bluetooth MAC manually..." : "⌨ Wpisz adres MAC ręcznie...");
        macs.add(MANUAL_MAC_SENTINEL);
        names.add("Manual BT");
        usbDevs.add(null);

        AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(en ? "OBD-II Adapter (Bluetooth / USB)" : "Adapter OBD-II (Bluetooth / USB)")
            .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (MANUAL_MAC_SENTINEL.equals(macs.get(which))) {
                        openManualMacDialog(ctx);
                        return;
                    }
                    android.hardware.usb.UsbDevice ud = usbDevs.get(which);
                    if (ud != null) {
                        UsbElmTransport.requestPermission(ctx, ud);
                    }
                    Intent i = new Intent(ctx.getApplicationContext(), ObdService.class);
                    i.setAction(ObdService.ACTION_RECONNECT);
                    if (!macs.get(which).isEmpty()) {
                        i.putExtra(ObdService.EXTRA_MAC, macs.get(which));
                        i.putExtra(ObdService.EXTRA_NAME, names.get(which));
                    }
                    startSvc(ctx, i);
                }
            })
            .setNegativeButton(en ? "Close" : "Zamknij", null)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) {
                restoreFloatingIfOverlay(ctx);
            }
        });
        dlg.show();
    }

    /** Manual Bluetooth MAC input dialog for head units where bonded list is empty (e.g. gocsdk/FYT/TS10). */
    private static void openManualMacDialog(final Context ctx) {
        final Context dCtx = HudPopups.dialogContext(ctx);
        final boolean en = HudSlots.isEn();
        final float dp = dCtx.getResources().getDisplayMetrics().density;

        LinearLayout box = new LinearLayout(dCtx);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(16 * dp);
        box.setPadding(p, Math.round(10 * dp), p, Math.round(4 * dp));

        TextView hint = new TextView(dCtx);
        hint.setText(en
            ? "Enter OBD-II adapter MAC address (for radios that hide paired BT devices):"
            : "Wpisz adres MAC adaptera OBD-II (dla chińskich radii bez listy sparowanych BT):");
        hint.setTextColor(Color.parseColor("#CBD5E1"));
        hint.setTextSize(13f);
        hint.setPadding(0, 0, 0, Math.round(8 * dp));
        box.addView(hint);

        final android.widget.EditText etMac = new android.widget.EditText(dCtx);
        etMac.setHint("DC:0D:30:E6:15:7B");
        etMac.setSingleLine(true);
        etMac.setTextColor(Color.WHITE);
        etMac.setHintTextColor(Color.parseColor("#64748B"));
        etMac.setTextSize(16f);
        etMac.setTypeface(Typeface.MONOSPACE);
        String savedMac = ctx.getApplicationContext().getSharedPreferences("aurishud", Context.MODE_PRIVATE).getString("mac", "");
        if (savedMac != null && !savedMac.isEmpty() && !savedMac.startsWith("USB:")) {
            etMac.setText(savedMac);
            etMac.setSelection(savedMac.length());
        }
        box.addView(etMac);

        AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(en ? "⌨ Manual Bluetooth MAC" : "⌨ Ręczny adres MAC Bluetooth")
            .setView(box)
            .setPositiveButton(en ? "Connect" : "Połącz", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    String raw = etMac.getText().toString().trim().toUpperCase(java.util.Locale.US).replace("-", ":").replace(" ", "");
                    // Accept 12 raw hex chars without colons (e.g. DC0D30E6157B -> DC:0D:30:E6:15:7B)
                    if (raw.matches("^[0-9A-F]{12}$")) {
                        raw = raw.substring(0,2)+":"+raw.substring(2,4)+":"+raw.substring(4,6)+":"+raw.substring(6,8)+":"+raw.substring(8,10)+":"+raw.substring(10,12);
                    }
                    if (!raw.matches("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")) {
                        Toast.makeText(dCtx, en ? "Invalid MAC format (use XX:XX:XX:XX:XX:XX)" : "Błędny format MAC (użyj XX:XX:XX:XX:XX:XX)", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Intent i = new Intent(ctx.getApplicationContext(), ObdService.class);
                    i.setAction(ObdService.ACTION_RECONNECT);
                    i.putExtra(ObdService.EXTRA_MAC, raw);
                    i.putExtra(ObdService.EXTRA_NAME, "ELM (" + raw + ")");
                    startSvc(ctx, i);
                    Toast.makeText(dCtx, (en ? "Connecting to " : "Łączenie z ") + raw, Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton(en ? "Cancel" : "Anuluj", null)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        dlg.show();
    }

    // ------------------------------------------------------------------ 4-Tab Options Dialog
    public static void show(final Context ctx, final Runnable onRedraw) {
        show(ctx, onRedraw, 0);
    }

    public static void show(final Context ctx, final Runnable onRedraw, int initialTab) {
        dismissAll();
        final Context dCtx = HudPopups.dialogContext(ctx);
        final float dp = dCtx.getResources().getDisplayMetrics().density;
        final boolean isOverlay = !(ctx instanceof Activity);

        LinearLayout outer = new LinearLayout(dCtx);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Color.parseColor("#0D1520"));

        // ===== Header + 4 Thematic Tabs (HUD | OBD | RADIO | AUTO) =====
        LinearLayout tabBar = new LinearLayout(dCtx);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp), Math.round(8 * dp));
        tabBar.setBackgroundColor(Color.parseColor("#0A1018"));
        outer.addView(tabBar);

        ScrollView scroll = new ScrollView(dCtx);
        scroll.setBackgroundColor(Color.parseColor("#0D1520"));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(slp);
        outer.addView(scroll);

        int pad = Math.round(12 * dp);
        final LinearLayout tabHud = makeTabContainer(dCtx, pad);
        final LinearLayout tabObd = makeTabContainer(dCtx, pad);
        final LinearLayout tabRadio = makeTabContainer(dCtx, pad);
        final LinearLayout tabAuto = makeTabContainer(dCtx, pad);

        LinearLayout tabHost = new LinearLayout(dCtx);
        tabHost.setOrientation(LinearLayout.VERTICAL);
        tabHost.addView(tabHud);
        tabHost.addView(tabObd);
        tabHost.addView(tabRadio);
        tabHost.addView(tabAuto);
        scroll.addView(tabHost);

        final boolean en = HudSlots.isEn();
        final LinearLayout[] pages = {tabHud, tabObd, tabRadio, tabAuto};
        final String[] tabNames = en ? new String[] {"HUD", "OBD", "RADIO", "CAR"} : new String[] {"HUD", "OBD", "RADIO", "AUTO"};
        final TextView[] tabBtns = new TextView[4];
        final int[] curTab = { Math.max(0, Math.min(3, initialTab)) };

        final Runnable updateTabs = new Runnable() {
            @Override public void run() {
                ObdService.DATA.acLiveMonitorActive = (curTab[0] == 3);
                for (int i = 0; i < 4; i++) {
                    boolean sel = (i == curTab[0]);
                    pages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setCornerRadius(8 * dp);
                    gd.setColor(Color.parseColor(sel ? "#0E3B25" : "#152030"));
                    gd.setStroke(Math.max(1, Math.round(1.3f * dp)),
                        Color.parseColor(sel ? "#00E676" : "#263547"));
                    tabBtns[i].setBackground(gd);
                    tabBtns[i].setTextColor(sel ? Color.parseColor("#7CFFB2") : Color.parseColor("#94A3B8"));
                }
            }
        };

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView tb = new TextView(dCtx);
            tb.setText(tabNames[i]);
            tb.setTextSize(16f);
            tb.setTypeface(Typeface.DEFAULT_BOLD);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(0, Math.round(12 * dp), 0, Math.round(12 * dp));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) tlp.leftMargin = Math.round(6 * dp);
            tb.setLayoutParams(tlp);
            tb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    curTab[0] = idx;
                    updateTabs.run();
                }
            });
            tabBtns[i] = tb;
            tabBar.addView(tb);
        }

        // ==================================================================
        // TAB 1: HUD (Top Exit Button + Unified Green Floating Palette + OLED + CSV)
        // ==================================================================
        tabHud.addView(makeActionTile(dCtx,
            en ? "⏻  Close app & release ELM" : "⏻  Zamknij aplikację i zwolnij ELM",
            en ? "Closes Bluetooth and stops background service" : "Zamyka Bluetooth i zatrzymuje usługę w tle",
            "#3B1216", "#FF5252", "#FFCDD2", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    HudOverlay.hide();
                    HudPill.hide();
                    CamOverlay.hide("exit");
                    try {
                        Intent stop = new Intent(ctx.getApplicationContext(), ObdService.class);
                        stop.setAction(ObdService.ACTION_STOP);
                        ctx.getApplicationContext().startService(stop);
                    } catch (Exception ignored) {}
                    if (ctx instanceof Activity) ((Activity) ctx).finishAndRemoveTask();
                }
            }
        ));

        final boolean floatOn = HudOverlay.isActive() || HudSlots.floatingEnabled;
        final LinearLayout hudPalette = makeDarkCard(
            dCtx, floatOn ? "#0E2E1D" : "#162232", floatOn ? "#00E676" : "#64748B", dp);
        hudPalette.setPadding(Math.round(14 * dp), Math.round(12 * dp), Math.round(14 * dp), Math.round(12 * dp));

        // Top row inside palette: Toggle floating HUD ON/OFF
        LinearLayout floatHdr = new LinearLayout(dCtx);
        floatHdr.setOrientation(LinearLayout.VERTICAL);
        floatHdr.setClickable(true);
        final TextView tvFloatTitle = new TextView(dCtx);
        tvFloatTitle.setText(en
            ? (floatOn ? "🪟  Floating HUD window: ON" : "🪟  Floating HUD window: OFF")
            : (floatOn ? "🪟  Pływające okno HUD: WŁĄCZONE" : "🪟  Pływające okno HUD: WYŁĄCZONE"));
        tvFloatTitle.setTextSize(15f);
        tvFloatTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvFloatTitle.setTextColor(Color.WHITE);
        floatHdr.addView(tvFloatTitle);

        TextView tvFloatSub = new TextView(dCtx);
        tvFloatSub.setText(en
            ? "Tap here to toggle floating overlay over Android Auto / Maps"
            : "Kliknij tutaj, aby włączyć/wyłączyć okno nad Android Auto / mapami");
        tvFloatSub.setTextSize(11.5f);
        tvFloatSub.setTextColor(Color.parseColor(floatOn ? "#A7F3D0" : "#CBD5E1"));
        tvFloatSub.setPadding(0, Math.round(2 * dp), 0, Math.round(6 * dp));
        floatHdr.addView(tvFloatSub);
        floatHdr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (HudOverlay.isActive() || HudSlots.floatingEnabled) {
                    HudSlots.floatingEnabled = false;
                    HudSlots.save(dCtx);
                    HudOverlay.hide();
                    HudPill.syncSystemBarForMode(dCtx);
                    dismissAll();
                    Toast.makeText(dCtx, "Pływające okno wyłączone (tryb split-screen)", Toast.LENGTH_SHORT).show();
                    if (isOverlay) {
                        Intent mi = new Intent(ctx.getApplicationContext(), MainActivity.class);
                        mi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        try { ctx.getApplicationContext().startActivity(mi); } catch (Exception ignored) {}
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(dCtx)) {
                        Toast.makeText(dCtx, "Zezwól na wyświetlanie nad innymi aplikacjami", Toast.LENGTH_LONG).show();
                        Intent pi = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:" + dCtx.getPackageName()));
                        pi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try { dCtx.startActivity(pi); } catch (Exception ignored) {}
                        return;
                    }
                    HudSlots.floatingEnabled = true;
                    HudSlots.save(dCtx);
                    HudPill.syncSystemBarForMode(dCtx);
                    dismissAll();
                    if (HudOverlay.show(dCtx)) {
                        Toast.makeText(dCtx, "Pływające okno aktywne", Toast.LENGTH_SHORT).show();
                        if (ctx instanceof Activity) ((Activity) ctx).moveTaskToBack(true);
                    }
                }
            }
        });
        hudPalette.addView(floatHdr);
        hudPalette.addView(makeDivider(dCtx, dp));

        // Dual floating profile selector: Profile A <-> Profile B (also toggled by double-tap!)
        LinearLayout profRow = new LinearLayout(dCtx);
        profRow.setOrientation(LinearLayout.HORIZONTAL);
        profRow.setGravity(Gravity.CENTER_VERTICAL);
        profRow.setPadding(0, Math.round(4 * dp), 0, Math.round(6 * dp));
        TextView tvProf = new TextView(dCtx);
        tvProf.setText(en ? "Active profile (2× tap):" : "Profil (dwuklik):");
        tvProf.setTextColor(Color.parseColor("#E2F7EC"));
        tvProf.setTextSize(13.5f);
        tvProf.setTypeface(Typeface.DEFAULT_BOLD);
        tvProf.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        profRow.addView(tvProf);

        final TextView btnProfA = new TextView(dCtx);
        final TextView btnProfB = new TextView(dCtx);
        final TextView tvScale = new TextView(dCtx);
        final TextView btnPort = new TextView(dCtx);
        final TextView btnLand = new TextView(dCtx);
        final TextView btnBtnsShow = new TextView(dCtx);
        final TextView btnBtnsHide = new TextView(dCtx);
        final Runnable syncOrientBtns = new Runnable() {
            @Override public void run() {
                int ap = HudOverlay.getActiveProfile(dCtx);
                btnProfA.setText(en ? "Profile A" : "Profil A");
                btnProfA.setTextColor(ap == 0 ? Color.WHITE : Color.parseColor("#94A3B8"));
                btnProfA.setBackground(makeRoundedBg(ap == 0 ? "#00A854" : "#1A2937", ap == 0 ? "#69F0AE" : "#334155", 7 * dp, dp));
                btnProfB.setText(en ? "Profile B" : "Profil B");
                btnProfB.setTextColor(ap == 1 ? Color.WHITE : Color.parseColor("#94A3B8"));
                btnProfB.setBackground(makeRoundedBg(ap == 1 ? "#00A854" : "#1A2937", ap == 1 ? "#69F0AE" : "#334155", 7 * dp, dp));
                boolean land = HudSlots.floatingLandscape;
                btnPort.setText("↕ Pion");
                btnPort.setTextColor(land ? Color.parseColor("#94A3B8") : Color.WHITE);
                btnPort.setBackground(makeRoundedBg(land ? "#1A2937" : "#00A854", land ? "#334155" : "#69F0AE", 7 * dp, dp));
                btnLand.setText("↔ Poziom");
                btnLand.setTextColor(land ? Color.WHITE : Color.parseColor("#94A3B8"));
                btnLand.setBackground(makeRoundedBg(land ? "#00A854" : "#1A2937", land ? "#69F0AE" : "#334155", 7 * dp, dp));
                boolean noBtn = HudSlots.floatingHideButtons;
                btnBtnsShow.setText(en ? "Visible" : "Widoczne");
                btnBtnsShow.setTextColor(noBtn ? Color.parseColor("#94A3B8") : Color.WHITE);
                btnBtnsShow.setBackground(makeRoundedBg(noBtn ? "#1A2937" : "#00A854", noBtn ? "#334155" : "#69F0AE", 7 * dp, dp));
                btnBtnsHide.setText(en ? "Hidden" : "Ukryte");
                btnBtnsHide.setTextColor(noBtn ? Color.WHITE : Color.parseColor("#94A3B8"));
                btnBtnsHide.setBackground(makeRoundedBg(noBtn ? "#00A854" : "#1A2937", noBtn ? "#69F0AE" : "#334155", 7 * dp, dp));
                tvScale.setText("Rozmiar: " + HudOverlay.getScalePct(dCtx) + "%");
            }
        };
        btnProfA.setTextSize(13f);
        btnProfA.setTypeface(Typeface.DEFAULT_BOLD);
        btnProfA.setPadding(Math.round(12 * dp), Math.round(7 * dp), Math.round(12 * dp), Math.round(7 * dp));
        btnProfA.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setActiveProfile(dCtx, 0);
                syncOrientBtns.run();
            }
        });
        profRow.addView(btnProfA);
        btnProfB.setTextSize(13f);
        btnProfB.setTypeface(Typeface.DEFAULT_BOLD);
        btnProfB.setPadding(Math.round(12 * dp), Math.round(7 * dp), Math.round(12 * dp), Math.round(7 * dp));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pblp.leftMargin = Math.round(8 * dp);
        btnProfB.setLayoutParams(pblp);
        btnProfB.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setActiveProfile(dCtx, 1);
                syncOrientBtns.run();
            }
        });
        profRow.addView(btnProfB);
        hudPalette.addView(profRow);

        // Startup profile mode: Remember last | Always A | Always B
        LinearLayout startProfRow = new LinearLayout(dCtx);
        startProfRow.setOrientation(LinearLayout.HORIZONTAL);
        startProfRow.setGravity(Gravity.CENTER_VERTICAL);
        startProfRow.setPadding(0, Math.round(2 * dp), 0, Math.round(6 * dp));
        TextView tvStartProf = new TextView(dCtx);
        tvStartProf.setText(en ? "On startup:" : "Po starcie:");
        tvStartProf.setTextColor(Color.parseColor("#B9EBD0"));
        tvStartProf.setTextSize(12.5f);
        tvStartProf.setTypeface(Typeface.DEFAULT_BOLD);
        tvStartProf.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        startProfRow.addView(tvStartProf);

        final TextView[] spBtns = new TextView[3];
        String[] spLbls = en ? new String[] {"Last", "A", "B"} : new String[] {"Ostatni", "A", "B"};
        final Runnable syncSpBtns = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 3; i++) {
                    boolean sel = (HudSlots.floatStartMode == i);
                    spBtns[i].setTextColor(sel ? Color.WHITE : Color.parseColor("#94A3B8"));
                    spBtns[i].setBackground(makeRoundedBg(sel ? "#00A854" : "#1A2937", sel ? "#69F0AE" : "#334155", 7 * dp, dp));
                }
            }
        };
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView sb = new TextView(dCtx);
            sb.setText(spLbls[i]);
            sb.setTextSize(12f);
            sb.setTypeface(Typeface.DEFAULT_BOLD);
            sb.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) sblp.leftMargin = Math.round(6 * dp);
            sb.setLayoutParams(sblp);
            sb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.floatStartMode = mode;
                    HudSlots.save(dCtx);
                    syncSpBtns.run();
                }
            });
            spBtns[i] = sb;
            startProfRow.addView(sb);
        }
        syncSpBtns.run();
        hudPalette.addView(startProfRow);

        // Orientation row ABOVE size stepper (inside the same green palette!)
        LinearLayout orientRow = new LinearLayout(dCtx);
        orientRow.setOrientation(LinearLayout.HORIZONTAL);
        orientRow.setGravity(Gravity.CENTER_VERTICAL);
        orientRow.setPadding(0, Math.round(4 * dp), 0, Math.round(6 * dp));

        TextView tvOrient = new TextView(dCtx);
        tvOrient.setText("Układ okna:");
        tvOrient.setTextColor(Color.parseColor("#E2F7EC"));
        tvOrient.setTextSize(13.5f);
        tvOrient.setTypeface(Typeface.DEFAULT_BOLD);
        tvOrient.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        orientRow.addView(tvOrient);
        btnPort.setTextSize(13f);
        btnPort.setTypeface(Typeface.DEFAULT_BOLD);
        btnPort.setPadding(Math.round(12 * dp), Math.round(7 * dp), Math.round(12 * dp), Math.round(7 * dp));
        btnPort.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setLandscape(dCtx, false);
                syncOrientBtns.run();
            }
        });
        orientRow.addView(btnPort);

        btnLand.setTextSize(13f);
        btnLand.setTypeface(Typeface.DEFAULT_BOLD);
        btnLand.setPadding(Math.round(12 * dp), Math.round(7 * dp), Math.round(12 * dp), Math.round(7 * dp));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = Math.round(8 * dp);
        btnLand.setLayoutParams(llp);
        btnLand.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setLandscape(dCtx, true);
                syncOrientBtns.run();
            }
        });
        orientRow.addView(btnLand);
        hudPalette.addView(orientRow);

        // Per-profile Hide Buttons (OPCJE/DTC/LOG) toggle
        LinearLayout hideBtnRow = new LinearLayout(dCtx);
        hideBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        hideBtnRow.setGravity(Gravity.CENTER_VERTICAL);
        hideBtnRow.setPadding(0, Math.round(2 * dp), 0, Math.round(6 * dp));
        LinearLayout hbLblCol = new LinearLayout(dCtx);
        hbLblCol.setOrientation(LinearLayout.VERTICAL);
        hbLblCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvHb = new TextView(dCtx);
        tvHb.setText(en ? "Buttons (OPT/DTC/LOG):" : "Przyciski (OPCJE/DTC/LOG):");
        tvHb.setTextColor(Color.parseColor("#E2F7EC"));
        tvHb.setTextSize(13f);
        tvHb.setTypeface(Typeface.DEFAULT_BOLD);
        hbLblCol.addView(tvHb);
        TextView tvHbSub = new TextView(dCtx);
        tvHbSub.setText(en ? "When hidden: long-press speed to open Options" : "Gdy ukryte: przytrzymaj prędkość → OPCJE");
        tvHbSub.setTextColor(Color.parseColor("#94D8B8"));
        tvHbSub.setTextSize(10.5f);
        hbLblCol.addView(tvHbSub);
        hideBtnRow.addView(hbLblCol);

        btnBtnsShow.setTextSize(12.5f);
        btnBtnsShow.setTypeface(Typeface.DEFAULT_BOLD);
        btnBtnsShow.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnBtnsShow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setHideButtons(dCtx, false);
                syncOrientBtns.run();
            }
        });
        hideBtnRow.addView(btnBtnsShow);

        btnBtnsHide.setTextSize(12.5f);
        btnBtnsHide.setTypeface(Typeface.DEFAULT_BOLD);
        btnBtnsHide.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hblp.leftMargin = Math.round(6 * dp);
        btnBtnsHide.setLayoutParams(hblp);
        btnBtnsHide.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setHideButtons(dCtx, true);
                syncOrientBtns.run();
            }
        });
        hideBtnRow.addView(btnBtnsHide);
        hudPalette.addView(hideBtnRow);

        // Size stepper BELOW orientation (inside the same green palette!)
        LinearLayout scaleRow = new LinearLayout(dCtx);
        scaleRow.setOrientation(LinearLayout.HORIZONTAL);
        scaleRow.setGravity(Gravity.CENTER_VERTICAL);
        scaleRow.setPadding(0, Math.round(4 * dp), 0, Math.round(2 * dp));

        tvScale.setTextColor(Color.parseColor("#E2F7EC"));
        tvScale.setTextSize(13.5f);
        tvScale.setTypeface(Typeface.DEFAULT_BOLD);
        tvScale.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        scaleRow.addView(tvScale);

        TextView btnMinus = new TextView(dCtx);
        btnMinus.setText("  −  ");
        btnMinus.setTextColor(Color.WHITE);
        btnMinus.setTextSize(18f);
        btnMinus.setTypeface(Typeface.DEFAULT_BOLD);
        btnMinus.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        btnMinus.setPadding(Math.round(12 * dp), Math.round(5 * dp), Math.round(12 * dp), Math.round(5 * dp));
        btnMinus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setScalePct(dCtx, HudOverlay.getScalePct(dCtx) - 10);
                tvScale.setText("Rozmiar: " + HudOverlay.getScalePct(dCtx) + "%");
            }
        });
        scaleRow.addView(btnMinus);

        TextView btnPlus = new TextView(dCtx);
        btnPlus.setText("  +  ");
        btnPlus.setTextColor(Color.WHITE);
        btnPlus.setTextSize(18f);
        btnPlus.setTypeface(Typeface.DEFAULT_BOLD);
        btnPlus.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        btnPlus.setPadding(Math.round(12 * dp), Math.round(5 * dp), Math.round(12 * dp), Math.round(5 * dp));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Math.round(8 * dp);
        btnPlus.setLayoutParams(plp);
        btnPlus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudOverlay.setScalePct(dCtx, HudOverlay.getScalePct(dCtx) + 10);
                tvScale.setText("Rozmiar: " + HudOverlay.getScalePct(dCtx) + "%");
            }
        });
        scaleRow.addView(btnPlus);
        syncOrientBtns.run();
        hudPalette.addView(scaleRow);
        tabHud.addView(hudPalette);

        // OLED Protection + CSV Logger card
        LinearLayout dispCard = makeDarkCard(dCtx, "#12232B", "#264653", dp);
        dispCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        final TextView btnOled = makePillToggle(dCtx,
            en ? "🌑  OLED Burn-in Protection" : "🌑  Ochrona ekranu OLED",
            en ? "Pure black bg + gentle pixel shift + micro-dots" : "Czarne tło + mikro-przesuwanie + niewidoczna siatka anty-wypaleniowa",
            dp, dispCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.oledProtect = !HudSlots.oledProtect;
                    HudSlots.save(dCtx);
                    if (onRedraw != null) onRedraw.run();
                    HudOverlay.forceRedraw();
                    if (activeSync != null) activeSync.run();
                }
            });
        // Language / Coaching style row: PL | PL+ | EN | EN+
        dispCard.addView(makeDivider(dCtx, dp));
        LinearLayout langRow = new LinearLayout(dCtx);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        langRow.setPadding(0, Math.round(5 * dp), 0, Math.round(5 * dp));
        TextView tvLang = new TextView(dCtx);
        tvLang.setText(en ? "🌐  Language:" : "🌐  Język / styl:");
        tvLang.setTextColor(Color.WHITE);
        tvLang.setTextSize(13.5f);
        tvLang.setTypeface(Typeface.DEFAULT_BOLD);
        tvLang.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        langRow.addView(tvLang);

        final TextView[] langBtns = new TextView[4];
        final String[] langLbls = {"PL", "PL+", "EN", "EN+"};
        final Runnable syncLangBtns = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 4; i++) {
                    boolean sel = (HudSlots.hudLang == i);
                    langBtns[i].setTextColor(sel ? Color.WHITE : Color.parseColor("#94A3B8"));
                    langBtns[i].setBackground(makeRoundedBg(sel ? "#00A854" : "#1A2937", sel ? "#69F0AE" : "#334155", 7 * dp, dp));
                }
            }
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView lb = new TextView(dCtx);
            lb.setText(langLbls[i]);
            lb.setTextSize(12f);
            lb.setTypeface(Typeface.DEFAULT_BOLD);
            lb.setPadding(Math.round(9 * dp), Math.round(6 * dp), Math.round(9 * dp), Math.round(6 * dp));
            LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lbp.leftMargin = Math.round(5 * dp);
            lb.setLayoutParams(lbp);
            lb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.hudLang = idx;
                    HudSlots.save(dCtx);
                    if (onRedraw != null) onRedraw.run();
                    HudOverlay.forceRedraw();
                    show(ctx, onRedraw, curTab[0]);
                }
            });
            langBtns[i] = lb;
            langRow.addView(lb);
        }
        syncLangBtns.run();
        dispCard.addView(langRow);

        // Button position row: Bottom/Left vs Top/Right
        dispCard.addView(makeDivider(dCtx, dp));
        LinearLayout btnPosRow = new LinearLayout(dCtx);
        btnPosRow.setOrientation(LinearLayout.HORIZONTAL);
        btnPosRow.setGravity(Gravity.CENTER_VERTICAL);
        btnPosRow.setPadding(0, Math.round(5 * dp), 0, Math.round(5 * dp));
        TextView tvBtnPos = new TextView(dCtx);
        tvBtnPos.setText(en ? "🎛  Buttons:" : "🎛  Przyciski:");
        tvBtnPos.setTextColor(Color.WHITE);
        tvBtnPos.setTextSize(13.5f);
        tvBtnPos.setTypeface(Typeface.DEFAULT_BOLD);
        tvBtnPos.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        btnPosRow.addView(tvBtnPos);

        final TextView[] bpBtns = new TextView[2];
        String[] bpLbls = en ? new String[] {"Bottom / Left", "Top / Right"} : new String[] {"Dół / Lewo", "Góra / Prawo"};
        final Runnable syncBp = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 2; i++) {
                    boolean sel = (HudSlots.buttonsAltSide == (i == 1));
                    bpBtns[i].setTextColor(sel ? Color.WHITE : Color.parseColor("#94A3B8"));
                    bpBtns[i].setBackground(makeRoundedBg(sel ? "#00A854" : "#1A2937", sel ? "#69F0AE" : "#334155", 7 * dp, dp));
                }
            }
        };
        for (int i = 0; i < 2; i++) {
            final boolean alt = (i == 1);
            TextView bb = new TextView(dCtx);
            bb.setText(bpLbls[i]);
            bb.setTextSize(11.5f);
            bb.setTypeface(Typeface.DEFAULT_BOLD);
            bb.setPadding(Math.round(9 * dp), Math.round(6 * dp), Math.round(9 * dp), Math.round(6 * dp));
            LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) bblp.leftMargin = Math.round(5 * dp);
            bb.setLayoutParams(bblp);
            bb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.buttonsAltSide = alt;
                    HudSlots.save(dCtx);
                    syncBp.run();
                    if (onRedraw != null) onRedraw.run();
                    HudOverlay.forceRedraw();
                }
            });
            bpBtns[i] = bb;
            btnPosRow.addView(bb);
        }
        syncBp.run();
        dispCard.addView(btnPosRow);

        // Configurable Engine Overheat Alarm threshold (85..110°C, default 95°C)
        dispCard.addView(makeDivider(dCtx, dp));
        LinearLayout alarmRow = new LinearLayout(dCtx);
        alarmRow.setOrientation(LinearLayout.HORIZONTAL);
        alarmRow.setGravity(Gravity.CENTER_VERTICAL);
        alarmRow.setPadding(0, Math.round(5 * dp), 0, Math.round(5 * dp));

        final TextView tvAlarm = new TextView(dCtx);
        tvAlarm.setText((en ? "🌡  Engine overheat alarm: " : "🌡  Alarm temp. silnika: ") + HudSlots.iceAlarmTempC + "°C");
        tvAlarm.setTextColor(Color.WHITE);
        tvAlarm.setTextSize(13.5f);
        tvAlarm.setTypeface(Typeface.DEFAULT_BOLD);
        tvAlarm.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        alarmRow.addView(tvAlarm);

        TextView btnAlMinus = new TextView(dCtx);
        btnAlMinus.setText("  −  ");
        btnAlMinus.setTextColor(Color.WHITE);
        btnAlMinus.setTextSize(17f);
        btnAlMinus.setTypeface(Typeface.DEFAULT_BOLD);
        btnAlMinus.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        btnAlMinus.setPadding(Math.round(11 * dp), Math.round(4 * dp), Math.round(11 * dp), Math.round(4 * dp));
        btnAlMinus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.iceAlarmTempC = Math.max(85, HudSlots.iceAlarmTempC - 1);
                HudSlots.save(dCtx);
                tvAlarm.setText("🌡  Alarm temp. silnika: " + HudSlots.iceAlarmTempC + "°C");
                if (onRedraw != null) onRedraw.run();
                HudOverlay.forceRedraw();
            }
        });
        alarmRow.addView(btnAlMinus);

        TextView btnAlPlus = new TextView(dCtx);
        btnAlPlus.setText("  +  ");
        btnAlPlus.setTextColor(Color.WHITE);
        btnAlPlus.setTextSize(17f);
        btnAlPlus.setTypeface(Typeface.DEFAULT_BOLD);
        btnAlPlus.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        btnAlPlus.setPadding(Math.round(11 * dp), Math.round(4 * dp), Math.round(11 * dp), Math.round(4 * dp));
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        aplp.leftMargin = Math.round(8 * dp);
        btnAlPlus.setLayoutParams(aplp);
        btnAlPlus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.iceAlarmTempC = Math.min(110, HudSlots.iceAlarmTempC + 1);
                HudSlots.save(dCtx);
                tvAlarm.setText("🌡  Alarm temp. silnika: " + HudSlots.iceAlarmTempC + "°C");
                if (onRedraw != null) onRedraw.run();
                HudOverlay.forceRedraw();
            }
        });
        alarmRow.addView(btnAlPlus);
        dispCard.addView(alarmRow);

        dispCard.addView(makeDivider(dCtx, dp));
        final TextView btnDemo = makePillToggle(dCtx, "🎮  Tryb Demo (symulacja jazdy)",
            "Dynamiczne dane EV / ICE / rekuperacji bez połączenia z autem", dp, dispCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.demoMode = !HudSlots.demoMode;
                    HudSlots.save(dCtx);
                    if (onRedraw != null) onRedraw.run();
                    HudOverlay.forceRedraw();
                    if (activeSync != null) activeSync.run();
                }
            });
        dispCard.addView(makeDivider(dCtx, dp));
        final TextView btnCsvLog = makePillToggle(dCtx, "📝  Zapis logu CSV",
            "Zapamiętuje stan po restarcie aplikacji", dp, dispCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startSvc(ctx, new Intent(ctx.getApplicationContext(), ObdService.class).setAction(ObdService.ACTION_TOGGLE_LOG));
                    if (activeSync != null) activeSync.run();
                }
            });
        tabHud.addView(dispCard);

        // ==================================================================
        // TAB 2: OBD (Adapter Bluetooth + Reset BT + Battery Test + Probe)
        // ==================================================================
        String btSub = ObdService.DATA.connected
            ? ("Połączono: " + ObdService.DATA.statusText + " · kliknij, aby zmienić")
            : "Wybierz sparowany adapter lub ponów połączenie";
        tabObd.addView(makeActionTile(dCtx,
            "🔌  Adapter OBD-II (Bluetooth / USB)",
            btSub,
            "#162232", "#40C4FF", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    showBtPicker(ctx);
                }
            }
        ));

        tabObd.addView(makeActionTile(dCtx,
            "🔄  Reset stosu BT / ELM",
            "Restartuje proces gocsdk_8800 radia i łączy ELM od nowa (~15 s)",
            "#2B2112", "#FFD600", "#FFF59D", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    startSvc(ctx, new Intent(ctx.getApplicationContext(), ObdService.class).setAction(ObdService.ACTION_RESET_ELM));
                    restoreFloatingIfOverlay(ctx);
                }
            }
        ));

        tabObd.addView(makeActionTile(dCtx,
            "🔋  Test baterii HV (14 bloków)",
            "Napięcia wszystkich bloków, rozjazd ΔV i rezystancja mΩ",
            "#11281E", "#00E676", "#B9F6CA", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    showBatteryDialog(ctx);
                }
            }
        ));

        tabObd.addView(makeActionTile(dCtx,
            "🔍  Sonda odczytu ECU 750 + klima 7C4",
            "Bezpieczny skan tylko do odczytu → Pobrane/AurisHUD",
            "#142334", "#40C4FF", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    showCustomCmdDialog(ctx, "BODY_PROBE", "Sonda ECU 750 + A/C 7C4 (tylko odczyt)");
                }
            }
        ));

        // Configurable Bluetooth startup delay (waiting for Android Auto / ZLINK on radio)
        LinearLayout btDelayCard = makeDarkCard(dCtx, "#131C28", "#2B3D54", dp);
        btDelayCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        LinearLayout btDelayRow = new LinearLayout(dCtx);
        btDelayRow.setOrientation(LinearLayout.HORIZONTAL);
        btDelayRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout btDelayLblCol = new LinearLayout(dCtx);
        btDelayLblCol.setOrientation(LinearLayout.VERTICAL);
        btDelayLblCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView tvBtDelay = new TextView(dCtx);
        tvBtDelay.setText("⏱  Opóźnienie startu BT: " + HudSlots.btStartDelaySec + " s");
        tvBtDelay.setTextColor(Color.WHITE);
        tvBtDelay.setTextSize(14f);
        tvBtDelay.setTypeface(Typeface.DEFAULT_BOLD);
        btDelayLblCol.addView(tvBtDelay);
        TextView tvBtDelaySub = new TextView(dCtx);
        tvBtDelaySub.setText("Czas oczekiwania po starcie radia, żeby Android Auto zdążył się połączyć (0–60 s)");
        tvBtDelaySub.setTextColor(Color.parseColor("#90A4AE"));
        tvBtDelaySub.setTextSize(11f);
        btDelayLblCol.addView(tvBtDelaySub);
        btDelayRow.addView(btDelayLblCol);
        TextView btnBtMinus = new TextView(dCtx);
        btnBtMinus.setText(" −5 ");
        btnBtMinus.setTextColor(Color.WHITE);
        btnBtMinus.setTextSize(15f);
        btnBtMinus.setTypeface(Typeface.DEFAULT_BOLD);
        btnBtMinus.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnBtMinus.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        btnBtMinus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.btStartDelaySec = Math.max(0, HudSlots.btStartDelaySec - 5);
                HudSlots.save(ctx);
                tvBtDelay.setText("⏱  Opóźnienie startu BT: " + HudSlots.btStartDelaySec + " s");
            }
        });
        btDelayRow.addView(btnBtMinus);
        TextView btnBtPlus = new TextView(dCtx);
        btnBtPlus.setText(" +5 ");
        btnBtPlus.setTextColor(Color.WHITE);
        btnBtPlus.setTextSize(15f);
        btnBtPlus.setTypeface(Typeface.DEFAULT_BOLD);
        btnBtPlus.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnBtPlus.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        LinearLayout.LayoutParams btpLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btpLp.leftMargin = Math.round(6 * dp);
        btnBtPlus.setLayoutParams(btpLp);
        btnBtPlus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.btStartDelaySec = Math.min(60, HudSlots.btStartDelaySec + 5);
                HudSlots.save(ctx);
                tvBtDelay.setText("⏱  Opóźnienie startu BT: " + HudSlots.btStartDelaySec + " s");
            }
        });
        btDelayRow.addView(btnBtPlus);
        btDelayCard.addView(btDelayRow);

        // Configurable auto BT stack reset interval (0 = OFF, 1..15 min, default 1 min)
        btDelayCard.addView(makeDivider(dCtx, dp));
        LinearLayout btRstRow = new LinearLayout(dCtx);
        btRstRow.setOrientation(LinearLayout.HORIZONTAL);
        btRstRow.setGravity(Gravity.CENTER_VERTICAL);
        btRstRow.setPadding(0, Math.round(6 * dp), 0, 0);
        LinearLayout btRstLblCol = new LinearLayout(dCtx);
        btRstLblCol.setOrientation(LinearLayout.VERTICAL);
        btRstLblCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView tvBtRst = new TextView(dCtx);
        tvBtRst.setText("🔄  Auto-reset BT radia: " + (HudSlots.btResetCooldownSec == 0 ? "WYŁ" : ("co " + HudSlots.btResetCooldownSec + " s")));
        tvBtRst.setTextColor(Color.WHITE);
        tvBtRst.setTextSize(14f);
        tvBtRst.setTypeface(Typeface.DEFAULT_BOLD);
        btRstLblCol.addView(tvBtRst);
        TextView tvBtRstSub = new TextView(dCtx);
        tvBtRstSub.setText("Pełny restart gocsdk_8800, gdy ELM milczy (co 5 s, 0 = wył.)");
        tvBtRstSub.setTextColor(Color.parseColor("#90A4AE"));
        tvBtRstSub.setTextSize(11f);
        btRstLblCol.addView(tvBtRstSub);
        btRstRow.addView(btRstLblCol);
        TextView btnRstM = new TextView(dCtx);
        btnRstM.setText(" −5s ");
        btnRstM.setTextColor(Color.WHITE);
        btnRstM.setTextSize(14f);
        btnRstM.setTypeface(Typeface.DEFAULT_BOLD);
        btnRstM.setPadding(Math.round(9 * dp), Math.round(6 * dp), Math.round(9 * dp), Math.round(6 * dp));
        btnRstM.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        btnRstM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.btResetCooldownSec = HudSlots.btResetCooldownSec <= 15 ? 0 : (HudSlots.btResetCooldownSec - 5);
                HudSlots.save(ctx);
                tvBtRst.setText("🔄  Auto-reset BT radia: " + (HudSlots.btResetCooldownSec == 0 ? "WYŁ" : ("co " + HudSlots.btResetCooldownSec + " s")));
            }
        });
        btRstRow.addView(btnRstM);
        TextView btnRstP = new TextView(dCtx);
        btnRstP.setText(" +5s ");
        btnRstP.setTextColor(Color.WHITE);
        btnRstP.setTextSize(14f);
        btnRstP.setTypeface(Typeface.DEFAULT_BOLD);
        btnRstP.setPadding(Math.round(9 * dp), Math.round(6 * dp), Math.round(9 * dp), Math.round(6 * dp));
        btnRstP.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        LinearLayout.LayoutParams brpLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brpLp.leftMargin = Math.round(6 * dp);
        btnRstP.setLayoutParams(brpLp);
        btnRstP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.btResetCooldownSec = HudSlots.btResetCooldownSec == 0 ? 15 : Math.min(600, HudSlots.btResetCooldownSec + 5);
                HudSlots.save(ctx);
                tvBtRst.setText("🔄  Auto-reset BT radia: " + (HudSlots.btResetCooldownSec == 0 ? "WYŁ" : ("co " + HudSlots.btResetCooldownSec + " s")));
            }
        });
        btRstRow.addView(btnRstP);
        btDelayCard.addView(btRstRow);
        tabObd.addView(btDelayCard);

        // Fuel consumption calibration multiplier (0.85 .. 1.20)
        LinearLayout fcCard = makeDarkCard(dCtx, "#131C28", "#2B3D54", dp);
        fcCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        LinearLayout fcRow = new LinearLayout(dCtx);
        fcRow.setOrientation(LinearLayout.HORIZONTAL);
        fcRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout fcLblCol = new LinearLayout(dCtx);
        fcLblCol.setOrientation(LinearLayout.VERTICAL);
        fcLblCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView tvFc = new TextView(dCtx);
        tvFc.setText(String.format("⛽  Kalibracja spalania: %.2f×", HudSlots.fuelCalib));
        tvFc.setTextColor(Color.WHITE);
        tvFc.setTextSize(14f);
        tvFc.setTypeface(Typeface.DEFAULT_BOLD);
        fcLblCol.addView(tvFc);
        TextView tvFcSub = new TextView(dCtx);
        tvFcSub.setText("Mnożnik dopasowania do dystrybutora (0.85–1.20, dom. 1.00)");
        tvFcSub.setTextColor(Color.parseColor("#90A4AE"));
        tvFcSub.setTextSize(11f);
        fcLblCol.addView(tvFcSub);
        fcRow.addView(fcLblCol);
        TextView btnFcM = new TextView(dCtx);
        btnFcM.setText(" − "); btnFcM.setTextColor(Color.WHITE); btnFcM.setTextSize(15f); btnFcM.setTypeface(Typeface.DEFAULT_BOLD);
        btnFcM.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnFcM.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        btnFcM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.fuelCalib = Math.max(0.85f, Math.round((HudSlots.fuelCalib - 0.01f) * 100f) / 100f);
                HudSlots.save(ctx);
                tvFc.setText(String.format("⛽  Kalibracja spalania: %.2f×", HudSlots.fuelCalib));
            }
        });
        fcRow.addView(btnFcM);
        TextView btnFcP = new TextView(dCtx);
        btnFcP.setText(" + "); btnFcP.setTextColor(Color.WHITE); btnFcP.setTextSize(15f); btnFcP.setTypeface(Typeface.DEFAULT_BOLD);
        btnFcP.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnFcP.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        LinearLayout.LayoutParams fcpLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fcpLp.leftMargin = Math.round(6 * dp);
        btnFcP.setLayoutParams(fcpLp);
        btnFcP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.fuelCalib = Math.min(1.20f, Math.round((HudSlots.fuelCalib + 0.01f) * 100f) / 100f);
                HudSlots.save(ctx);
                tvFc.setText(String.format("⛽  Kalibracja spalania: %.2f×", HudSlots.fuelCalib));
            }
        });
        fcRow.addView(btnFcP);
        fcCard.addView(fcRow);
        tabObd.addView(fcCard);

        // Configurable Fuel Tank Capacity (30..70 L, default 45 L for Auris/Prius Gen 3)
        LinearLayout tcCard = makeDarkCard(dCtx, "#131C28", "#2B3D54", dp);
        tcCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        LinearLayout tcRow = new LinearLayout(dCtx);
        tcRow.setOrientation(LinearLayout.HORIZONTAL);
        tcRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tcLblCol = new LinearLayout(dCtx);
        tcLblCol.setOrientation(LinearLayout.VERTICAL);
        tcLblCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView tvTc = new TextView(dCtx);
        tvTc.setText("🛢  Pojemność baku: " + HudSlots.tankCapL + " L");
        tvTc.setTextColor(Color.WHITE);
        tvTc.setTextSize(14f);
        tvTc.setTypeface(Typeface.DEFAULT_BOLD);
        tcLblCol.addView(tvTc);
        TextView tvTcSub = new TextView(dCtx);
        tvTcSub.setText("Dla innych hybryd Toyoty (30–70 L, dom. 45 L Auris/Prius)");
        tvTcSub.setTextColor(Color.parseColor("#90A4AE"));
        tvTcSub.setTextSize(11f);
        tcLblCol.addView(tvTcSub);
        tcRow.addView(tcLblCol);
        TextView btnTcM = new TextView(dCtx);
        btnTcM.setText(" − "); btnTcM.setTextColor(Color.WHITE); btnTcM.setTextSize(15f); btnTcM.setTypeface(Typeface.DEFAULT_BOLD);
        btnTcM.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnTcM.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        btnTcM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.tankCapL = Math.max(30, HudSlots.tankCapL - 1);
                HudSlots.save(ctx);
                tvTc.setText("🛢  Pojemność baku: " + HudSlots.tankCapL + " L");
            }
        });
        tcRow.addView(btnTcM);
        TextView btnTcP = new TextView(dCtx);
        btnTcP.setText(" + "); btnTcP.setTextColor(Color.WHITE); btnTcP.setTextSize(15f); btnTcP.setTypeface(Typeface.DEFAULT_BOLD);
        btnTcP.setPadding(Math.round(10 * dp), Math.round(6 * dp), Math.round(10 * dp), Math.round(6 * dp));
        btnTcP.setBackground(makeRoundedBg("#1E293B", "#475569", 8 * dp, dp));
        LinearLayout.LayoutParams tcpLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tcpLp.leftMargin = Math.round(6 * dp);
        btnTcP.setLayoutParams(tcpLp);
        btnTcP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.tankCapL = Math.min(70, HudSlots.tankCapL + 1);
                HudSlots.save(ctx);
                tvTc.setText("🛢  Pojemność baku: " + HudSlots.tankCapL + " L");
            }
        });
        tcRow.addView(btnTcP);
        tcCard.addView(tcRow);
        tabObd.addView(tcCard);

        // ==================================================================
        // TAB 3: RADIO (Auto-start ZLINK5 + Split-screen width chips + Old HA)
        // ==================================================================
        LinearLayout zlinkCard = makeDarkCard(dCtx, "#12232B", "#264653", dp);
        zlinkCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        final TextView btnAutoZlink = makePillToggle(dCtx, "🚗  Auto-start ZLINK (Android Auto)",
            "Przy uruchomieniu w trybie pływającym od razu otwiera ZLINK na radiu", dp, zlinkCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.autoLaunchZlink = !HudSlots.autoLaunchZlink;
                    HudSlots.save(dCtx);
                    if (activeSync != null) activeSync.run();
                }
            });
        zlinkCard.addView(makeDivider(dCtx, dp));

        // Dedicated System Bar selector: Auto | Fabryczny | Nasz
        LinearLayout barRow = new LinearLayout(dCtx);
        barRow.setOrientation(LinearLayout.HORIZONTAL);
        barRow.setGravity(Gravity.CENTER_VERTICAL);
        barRow.setPadding(0, Math.round(5 * dp), 0, Math.round(4 * dp));
        TextView tvBar = new TextView(dCtx);
        tvBar.setText("📱  Pasek radia:");
        tvBar.setTextColor(Color.WHITE);
        tvBar.setTextSize(13.5f);
        tvBar.setTypeface(Typeface.DEFAULT_BOLD);
        tvBar.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        barRow.addView(tvBar);

        final TextView[] barBtns = new TextView[3];
        final String[] barLbls = {"Auto", "Fabryczny", "Nasz"};
        final Runnable syncBarBtns = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 3; i++) {
                    boolean sel = (HudSlots.systemBarMode == i);
                    barBtns[i].setTextColor(sel ? Color.WHITE : Color.parseColor("#94A3B8"));
                    barBtns[i].setBackground(makeRoundedBg(sel ? "#00A854" : "#1A2937", sel ? "#69F0AE" : "#334155", 7 * dp, dp));
                }
            }
        };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView bb = new TextView(dCtx);
            bb.setText(barLbls[i]);
            bb.setTextSize(11.5f);
            bb.setTypeface(Typeface.DEFAULT_BOLD);
            bb.setPadding(Math.round(9 * dp), Math.round(6 * dp), Math.round(9 * dp), Math.round(6 * dp));
            LinearLayout.LayoutParams bbp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) bbp.leftMargin = Math.round(5 * dp);
            bb.setLayoutParams(bbp);
            bb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.systemBarMode = idx;
                    HudSlots.save(dCtx);
                    syncBarBtns.run();
                    HudPill.syncSystemBarForMode(dCtx);
                }
            });
            barBtns[i] = bb;
            barRow.addView(bb);
        }
        syncBarBtns.run();
        zlinkCard.addView(barRow);
        tabRadio.addView(zlinkCard);

        // Auto vs Manual Day/Night brightness card (K2401 head unit)
        LinearLayout brightCard = makeDarkCard(dCtx, "#12232B", "#264653", dp);
        brightCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        final LinearLayout manualBrightBox = new LinearLayout(dCtx);
        manualBrightBox.setOrientation(LinearLayout.VERTICAL);

        final TextView btnAutoBright = makePillToggle(dCtx,
            en ? "💡  Auto-remember brightness" : "💡  Auto-zapamiętywanie jasności",
            en ? "ON = remembers slider per day/night · OFF = fixed Day / Night levels below"
               : "WŁ = pamięta suwak osobno dla dnia i nocy · WYŁ = ręczna jasność DZIEŃ / NOC poniżej",
            dp, brightCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.radioAutoBrightMem = !HudSlots.radioAutoBrightMem;
                    HudSlots.save(dCtx);
                    HudPill.syncBrightnessPrefs();
                    manualBrightBox.setVisibility(HudSlots.radioAutoBrightMem ? View.GONE : View.VISIBLE);
                    if (activeSync != null) activeSync.run();
                }
            });

        // Manual Day brightness row (60..255)
        manualBrightBox.addView(makeDivider(dCtx, dp));
        LinearLayout dayRow = new LinearLayout(dCtx);
        dayRow.setOrientation(LinearLayout.HORIZONTAL);
        dayRow.setGravity(Gravity.CENTER_VERTICAL);
        dayRow.setPadding(0, Math.round(5 * dp), 0, Math.round(5 * dp));
        final TextView tvDayB = new TextView(dCtx);
        tvDayB.setText((en ? "☀  Day brightness: " : "☀  Jasność DZIEŃ: ") + HudSlots.radioBrightDay + " (" + Math.round(HudSlots.radioBrightDay * 100f / 255f) + "%)");
        tvDayB.setTextColor(Color.WHITE); tvDayB.setTextSize(13f); tvDayB.setTypeface(Typeface.DEFAULT_BOLD);
        tvDayB.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        dayRow.addView(tvDayB);

        TextView bDayMin = new TextView(dCtx);
        bDayMin.setText("  −  "); bDayMin.setTextColor(Color.WHITE); bDayMin.setTextSize(17f); bDayMin.setTypeface(Typeface.DEFAULT_BOLD);
        bDayMin.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        bDayMin.setPadding(Math.round(11 * dp), Math.round(4 * dp), Math.round(11 * dp), Math.round(4 * dp));
        bDayMin.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.radioBrightDay = Math.max(60, HudSlots.radioBrightDay - 15);
                HudSlots.save(dCtx); HudPill.syncBrightnessPrefs();
                tvDayB.setText((en ? "☀  Day brightness: " : "☀  Jasność DZIEŃ: ") + HudSlots.radioBrightDay + " (" + Math.round(HudSlots.radioBrightDay * 100f / 255f) + "%)");
            }
        });
        dayRow.addView(bDayMin);

        TextView bDayPlus = new TextView(dCtx);
        bDayPlus.setText("  +  "); bDayPlus.setTextColor(Color.WHITE); bDayPlus.setTextSize(17f); bDayPlus.setTypeface(Typeface.DEFAULT_BOLD);
        bDayPlus.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        bDayPlus.setPadding(Math.round(11 * dp), Math.round(4 * dp), Math.round(11 * dp), Math.round(4 * dp));
        LinearLayout.LayoutParams bdpLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bdpLp.leftMargin = Math.round(6 * dp);
        bDayPlus.setLayoutParams(bdpLp);
        bDayPlus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.radioBrightDay = Math.min(255, HudSlots.radioBrightDay + 15);
                HudSlots.save(dCtx); HudPill.syncBrightnessPrefs();
                tvDayB.setText((en ? "☀  Day brightness: " : "☀  Jasność DZIEŃ: ") + HudSlots.radioBrightDay + " (" + Math.round(HudSlots.radioBrightDay * 100f / 255f) + "%)");
            }
        });
        dayRow.addView(bDayPlus);
        manualBrightBox.addView(dayRow);

        // Manual Night brightness row (60..255)
        manualBrightBox.addView(makeDivider(dCtx, dp));
        LinearLayout nightRow = new LinearLayout(dCtx);
        nightRow.setOrientation(LinearLayout.HORIZONTAL);
        nightRow.setGravity(Gravity.CENTER_VERTICAL);
        nightRow.setPadding(0, Math.round(5 * dp), 0, Math.round(5 * dp));
        final TextView tvNightB = new TextView(dCtx);
        tvNightB.setText((en ? "🌙  Night brightness: " : "🌙  Jasność NOC: ") + HudSlots.radioBrightNight + " (" + Math.round(HudSlots.radioBrightNight * 100f / 255f) + "%)");
        tvNightB.setTextColor(Color.WHITE); tvNightB.setTextSize(13f); tvNightB.setTypeface(Typeface.DEFAULT_BOLD);
        tvNightB.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        nightRow.addView(tvNightB);

        TextView bNightMin = new TextView(dCtx);
        bNightMin.setText("  −  "); bNightMin.setTextColor(Color.WHITE); bNightMin.setTextSize(17f); bNightMin.setTypeface(Typeface.DEFAULT_BOLD);
        bNightMin.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        bNightMin.setPadding(Math.round(11 * dp), Math.round(4 * dp), Math.round(11 * dp), Math.round(4 * dp));
        bNightMin.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.radioBrightNight = Math.max(60, HudSlots.radioBrightNight - 15);
                HudSlots.save(dCtx); HudPill.syncBrightnessPrefs();
                tvNightB.setText((en ? "🌙  Night brightness: " : "🌙  Jasność NOC: ") + HudSlots.radioBrightNight + " (" + Math.round(HudSlots.radioBrightNight * 100f / 255f) + "%)");
            }
        });
        nightRow.addView(bNightMin);

        TextView bNightPlus = new TextView(dCtx);
        bNightPlus.setText("  +  "); bNightPlus.setTextColor(Color.WHITE); bNightPlus.setTextSize(17f); bNightPlus.setTypeface(Typeface.DEFAULT_BOLD);
        bNightPlus.setBackground(makeRoundedBg("#1A2937", "#3B4F63", 7 * dp, dp));
        bNightPlus.setPadding(Math.round(11 * dp), Math.round(4 * dp), Math.round(11 * dp), Math.round(4 * dp));
        LinearLayout.LayoutParams bnpLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bnpLp.leftMargin = Math.round(6 * dp);
        bNightPlus.setLayoutParams(bnpLp);
        bNightPlus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.radioBrightNight = Math.min(255, HudSlots.radioBrightNight + 15);
                HudSlots.save(dCtx); HudPill.syncBrightnessPrefs();
                tvNightB.setText((en ? "🌙  Night brightness: " : "🌙  Jasność NOC: ") + HudSlots.radioBrightNight + " (" + Math.round(HudSlots.radioBrightNight * 100f / 255f) + "%)");
            }
        });
        nightRow.addView(bNightPlus);
        manualBrightBox.addView(nightRow);

        manualBrightBox.setVisibility(HudSlots.radioAutoBrightMem ? View.GONE : View.VISIBLE);
        brightCard.addView(manualBrightBox);
        tabRadio.addView(brightCard);

        LinearLayout widthCard = makeDarkCard(dCtx, "#132030", "#29B6F6", dp);
        widthCard.setPadding(Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp));
        TextView wTitle = new TextView(dCtx);
        wTitle.setText("Szerokość panelu split-screen na radiu (px):");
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
            LinearLayout wRow = new LinearLayout(dCtx);
            wRow.setOrientation(LinearLayout.HORIZONTAL);
            if (r > 0) {
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Math.round(6 * dp);
                wRow.setLayoutParams(rlp);
            }
            for (int idx = 0; idx < widthRows[r].length; idx++) {
                final int px = widthRows[r][idx];
                TextView chip = new TextView(dCtx);
                chip.setText(String.valueOf(px));
                chip.setTextSize(13f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setTextColor(Color.WHITE);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(0, Math.round(9 * dp), 0, Math.round(9 * dp));
                chip.setBackground(makeRoundedBg("#1D3550", "#40C4FF", 7 * dp, dp));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (idx > 0) clp.leftMargin = Math.round(5 * dp);
                chip.setLayoutParams(clp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        applyRadioSplitWidth(dCtx, px);
                    }
                });
                wRow.addView(chip);
            }
            widthCard.addView(wRow);
        }
        tabRadio.addView(widthCard);

        tabRadio.addView(makeActionTile(dCtx,
            "🛠  Opcje programisty (włącz ADB)",
            "Otwiera bezpośrednio ekran Opcji programisty Androida (1 klik do przełącznika ADB)",
            "#152434", "#40C4FF", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    try {
                        Intent di = new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
                        di.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.getApplicationContext().startActivity(di);
                    } catch (Exception e) {
                        Toast.makeText(dCtx, "Nie udało się otworzyć Opcji programisty", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        ));

        tabRadio.addView(makeActionTile(dCtx,
            "↩  Uruchom stary Auto + HA (Hybrid Assistant)",
            "Zwalnia ELM i uruchamia starego Hybrid Assistanta w split-screenie",
            "#1B2430", "#78909C", "#CFD8DC", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissAll();
                    switchToOldHybridAssistant(ctx);
                }
            }
        ));

        // ==================================================================
        // TAB 4: AUTO (Klima 7C4 / ESP 7E2 / Komfort 7C0 / Nadwozie 750)
        // ==================================================================
        tabAuto.addView(makeSectionHeader(dCtx, "KLIMATYZACJA SMART (ECU 7C4 → 7CC)", "#40C4FF", dp));

        // Live ECU 7C4 A/C Telemetry Card (polled every ~1.5s while AUTO tab is open)
        LinearLayout acLiveCard = makeDarkCard(dCtx, "#0E1C28", "#2B5678", dp);
        acLiveCard.setPadding(Math.round(12 * dp), Math.round(10 * dp), Math.round(12 * dp), Math.round(10 * dp));
        TextView tvAcLiveHdr = new TextView(dCtx);
        tvAcLiveHdr.setText("📡  BIEŻĄCY ODCZYT KLIMATYZACJI (NA ŻYWO · 7C4)");
        tvAcLiveHdr.setTextColor(Color.parseColor("#81D4FA"));
        tvAcLiveHdr.setTextSize(12.5f);
        tvAcLiveHdr.setTypeface(Typeface.DEFAULT_BOLD);
        tvAcLiveHdr.setPadding(0, 0, 0, Math.round(6 * dp));
        acLiveCard.addView(tvAcLiveHdr);

        LinearLayout acLiveRow = new LinearLayout(dCtx);
        acLiveRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView tvAcLiveBlower = new TextView(dCtx);
        final TextView tvAcLiveTemp = new TextView(dCtx);
        final TextView tvAcLiveDir = new TextView(dCtx);
        final TextView tvAcLiveComp = new TextView(dCtx);
        TextView[] acLiveCells = { tvAcLiveBlower, tvAcLiveTemp, tvAcLiveDir, tvAcLiveComp };
        for (int ci = 0; ci < acLiveCells.length; ci++) {
            TextView tv = acLiveCells[ci];
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(13f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(Math.round(6 * dp), Math.round(8 * dp), Math.round(6 * dp), Math.round(8 * dp));
            tv.setBackground(makeRoundedBg("#142636", "#254A66", 8 * dp, dp));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (ci > 0) clp.leftMargin = Math.round(6 * dp);
            tv.setLayoutParams(clp);
            acLiveRow.addView(tv);
        }
        acLiveCard.addView(acLiveRow);
        tabAuto.addView(acLiveCard);

        // Card 1: Eco-Pause Blower (< threshold ICE temp)
        LinearLayout acEcoCard = makeDarkCard(dCtx, "#10202C", "#254A66", dp);
        acEcoCard.setPadding(Math.round(12 * dp), Math.round(10 * dp), Math.round(12 * dp), Math.round(10 * dp));
        final android.widget.Switch swAcEco = new android.widget.Switch(dCtx);
        swAcEco.setText("❄  Eko-pauza dmuchawy (gasi ICE na postoju/żeglowaniu)");
        swAcEco.setTextColor(Color.WHITE);
        swAcEco.setTextSize(13.5f);
        swAcEco.setTypeface(Typeface.DEFAULT_BOLD);
        swAcEco.setChecked(HudSlots.acEcoEnabled);
        swAcEco.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                HudSlots.acEcoEnabled = on;
                HudSlots.save(ctx);
            }
        });
        acEcoCard.addView(swAcEco);

        TextView tvAcEcoDesc = new TextView(dCtx);
        tvAcEcoDesc.setText("Pauzuje TYLKO dmuchawę (30 02 00 00) przy <70 km/h bez gazu — nigdy nie ustawia LO (bezpieczne przy A/C ON) i zawsze chroni odparowanie szyby.");
        tvAcEcoDesc.setTextColor(Color.parseColor("#90A4AE"));
        tvAcEcoDesc.setTextSize(11f);
        tvAcEcoDesc.setPadding(0, Math.round(3 * dp), 0, Math.round(6 * dp));
        acEcoCard.addView(tvAcEcoDesc);

        // Threshold row: Max ICE temp
        LinearLayout ecoTempRow = new LinearLayout(dCtx);
        ecoTempRow.setOrientation(LinearLayout.HORIZONTAL);
        ecoTempRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView tvEcoTemp = new TextView(dCtx);
        tvEcoTemp.setText("Działaj poniżej temp. ICE: < " + HudSlots.acEcoMaxIceTempC + "°C");
        tvEcoTemp.setTextColor(Color.parseColor("#E2ECF4"));
        tvEcoTemp.setTextSize(12.5f);
        tvEcoTemp.setTypeface(Typeface.DEFAULT_BOLD);
        tvEcoTemp.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ecoTempRow.addView(tvEcoTemp);
        TextView btnEcoTm = new TextView(dCtx);
        btnEcoTm.setText(" − "); btnEcoTm.setTextColor(Color.WHITE); btnEcoTm.setTextSize(15f); btnEcoTm.setTypeface(Typeface.DEFAULT_BOLD);
        btnEcoTm.setPadding(Math.round(10 * dp), Math.round(4 * dp), Math.round(10 * dp), Math.round(4 * dp));
        btnEcoTm.setBackground(makeRoundedBg("#1E293B", "#475569", 7 * dp, dp));
        btnEcoTm.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.acEcoMaxIceTempC = Math.max(35, HudSlots.acEcoMaxIceTempC - 1);
                HudSlots.save(ctx);
                tvEcoTemp.setText("Działaj poniżej temp. ICE: < " + HudSlots.acEcoMaxIceTempC + "°C");
            }
        });
        ecoTempRow.addView(btnEcoTm);
        TextView btnEcoTp = new TextView(dCtx);
        btnEcoTp.setText(" + "); btnEcoTp.setTextColor(Color.WHITE); btnEcoTp.setTextSize(15f); btnEcoTp.setTypeface(Typeface.DEFAULT_BOLD);
        btnEcoTp.setPadding(Math.round(10 * dp), Math.round(4 * dp), Math.round(10 * dp), Math.round(4 * dp));
        btnEcoTp.setBackground(makeRoundedBg("#1E293B", "#475569", 7 * dp, dp));
        LinearLayout.LayoutParams etpLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        etpLp.leftMargin = Math.round(6 * dp);
        btnEcoTp.setLayoutParams(etpLp);
        btnEcoTp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.acEcoMaxIceTempC = Math.min(75, HudSlots.acEcoMaxIceTempC + 1);
                HudSlots.save(ctx);
                tvEcoTemp.setText("Działaj poniżej temp. ICE: < " + HudSlots.acEcoMaxIceTempC + "°C");
            }
        });
        ecoTempRow.addView(btnEcoTp);
        acEcoCard.addView(ecoTempRow);

        // Override row: Panel blower level >= N
        LinearLayout ecoOvrRow = new LinearLayout(dCtx);
        ecoOvrRow.setOrientation(LinearLayout.HORIZONTAL);
        ecoOvrRow.setGravity(Gravity.CENTER_VERTICAL);
        ecoOvrRow.setPadding(0, Math.round(6 * dp), 0, 0);
        final TextView tvEcoOvr = new TextView(dCtx);
        tvEcoOvr.setText("Nie wyłączaj przy biegu ≥: " + HudSlots.acEcoOverrideBlower + "/31");
        tvEcoOvr.setTextColor(Color.parseColor("#E2ECF4"));
        tvEcoOvr.setTextSize(12.5f);
        tvEcoOvr.setTypeface(Typeface.DEFAULT_BOLD);
        tvEcoOvr.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ecoOvrRow.addView(tvEcoOvr);
        TextView btnOvrM = new TextView(dCtx);
        btnOvrM.setText(" − "); btnOvrM.setTextColor(Color.WHITE); btnOvrM.setTextSize(15f); btnOvrM.setTypeface(Typeface.DEFAULT_BOLD);
        btnOvrM.setPadding(Math.round(10 * dp), Math.round(4 * dp), Math.round(10 * dp), Math.round(4 * dp));
        btnOvrM.setBackground(makeRoundedBg("#1E293B", "#475569", 7 * dp, dp));
        btnOvrM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.acEcoOverrideBlower = Math.max(10, HudSlots.acEcoOverrideBlower - 2);
                HudSlots.save(ctx);
                tvEcoOvr.setText("Nie wyłączaj przy biegu ≥: " + HudSlots.acEcoOverrideBlower + "/31");
            }
        });
        ecoOvrRow.addView(btnOvrM);
        TextView btnOvrP = new TextView(dCtx);
        btnOvrP.setText(" + "); btnOvrP.setTextColor(Color.WHITE); btnOvrP.setTextSize(15f); btnOvrP.setTypeface(Typeface.DEFAULT_BOLD);
        btnOvrP.setPadding(Math.round(10 * dp), Math.round(4 * dp), Math.round(10 * dp), Math.round(4 * dp));
        btnOvrP.setBackground(makeRoundedBg("#1E293B", "#475569", 7 * dp, dp));
        LinearLayout.LayoutParams ovpLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ovpLp.leftMargin = Math.round(6 * dp);
        btnOvrP.setLayoutParams(ovpLp);
        btnOvrP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.acEcoOverrideBlower = Math.min(31, HudSlots.acEcoOverrideBlower + 2);
                HudSlots.save(ctx);
                tvEcoOvr.setText("Nie wyłączaj przy biegu ≥: " + HudSlots.acEcoOverrideBlower + "/31");
            }
        });
        ecoOvrRow.addView(btnOvrP);
        acEcoCard.addView(ecoOvrRow);

        // Optional toggle: Protect front defrost (05)
        final android.widget.Switch swAcDef = new android.widget.Switch(dCtx);
        swAcDef.setText("Chroń odparowanie szyby (05) przed pauzą");
        swAcDef.setTextColor(Color.parseColor("#CFD8DC"));
        swAcDef.setTextSize(12f);
        swAcDef.setPadding(0, Math.round(6 * dp), 0, 0);
        swAcDef.setChecked(HudSlots.acEcoProtectDefrost);
        swAcDef.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                HudSlots.acEcoProtectDefrost = on;
                HudSlots.save(ctx);
            }
        });
        acEcoCard.addView(swAcDef);
        tabAuto.addView(acEcoCard);

        // Card 2: Emergency Overheat Cooling (MAX Heat) + 2 Test Buttons
        LinearLayout acOhCard = makeDarkCard(dCtx, "#241416", "#662830", dp);
        acOhCard.setPadding(Math.round(12 * dp), Math.round(10 * dp), Math.round(12 * dp), Math.round(10 * dp));
        final android.widget.Switch swAcOh = new android.widget.Switch(dCtx);
        swAcOh.setText("🔥  Awaryjne chłodzenie silnika (MAX grzanie)");
        swAcOh.setTextColor(Color.WHITE);
        swAcOh.setTextSize(13.5f);
        swAcOh.setTypeface(Typeface.DEFAULT_BOLD);
        swAcOh.setChecked(HudSlots.acOverheatEnabled);
        swAcOh.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                HudSlots.acOverheatEnabled = on;
                HudSlots.save(ctx);
            }
        });
        acOhCard.addView(swAcOh);

        LinearLayout ohRow = new LinearLayout(dCtx);
        ohRow.setOrientation(LinearLayout.HORIZONTAL);
        ohRow.setGravity(Gravity.CENTER_VERTICAL);
        ohRow.setPadding(0, Math.round(6 * dp), 0, Math.round(6 * dp));
        final TextView tvOhThr = new TextView(dCtx);
        tvOhThr.setText("Włącz ≥ " + HudSlots.acOverheatOnC + "°C  ·  Wyłącz ≤ " + HudSlots.acOverheatOffC + "°C");
        tvOhThr.setTextColor(Color.parseColor("#FFCDD2"));
        tvOhThr.setTextSize(12.5f);
        tvOhThr.setTypeface(Typeface.DEFAULT_BOLD);
        tvOhThr.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ohRow.addView(tvOhThr);
        TextView btnOhM = new TextView(dCtx);
        btnOhM.setText(" − "); btnOhM.setTextColor(Color.WHITE); btnOhM.setTextSize(15f); btnOhM.setTypeface(Typeface.DEFAULT_BOLD);
        btnOhM.setPadding(Math.round(10 * dp), Math.round(4 * dp), Math.round(10 * dp), Math.round(4 * dp));
        btnOhM.setBackground(makeRoundedBg("#2E181B", "#7F2F39", 7 * dp, dp));
        btnOhM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.acOverheatOnC = Math.max(88, HudSlots.acOverheatOnC - 1);
                HudSlots.acOverheatOffC = Math.max(80, HudSlots.acOverheatOnC - 7);
                HudSlots.save(ctx);
                tvOhThr.setText("Włącz ≥ " + HudSlots.acOverheatOnC + "°C  ·  Wyłącz ≤ " + HudSlots.acOverheatOffC + "°C");
            }
        });
        ohRow.addView(btnOhM);
        TextView btnOhP = new TextView(dCtx);
        btnOhP.setText(" + "); btnOhP.setTextColor(Color.WHITE); btnOhP.setTextSize(15f); btnOhP.setTypeface(Typeface.DEFAULT_BOLD);
        btnOhP.setPadding(Math.round(10 * dp), Math.round(4 * dp), Math.round(10 * dp), Math.round(4 * dp));
        btnOhP.setBackground(makeRoundedBg("#2E181B", "#7F2F39", 7 * dp, dp));
        LinearLayout.LayoutParams ohpLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ohpLp.leftMargin = Math.round(6 * dp);
        btnOhP.setLayoutParams(ohpLp);
        btnOhP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.acOverheatOnC = Math.min(108, HudSlots.acOverheatOnC + 1);
                HudSlots.acOverheatOffC = Math.max(80, HudSlots.acOverheatOnC - 7);
                HudSlots.save(ctx);
                tvOhThr.setText("Włącz ≥ " + HudSlots.acOverheatOnC + "°C  ·  Wyłącz ≤ " + HudSlots.acOverheatOffC + "°C");
            }
        });
        ohRow.addView(btnOhP);
        acOhCard.addView(ohRow);

        // 2 quick 5-second test buttons
        LinearLayout acTestRow = new LinearLayout(dCtx);
        acTestRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView tvAcStat = new TextView(dCtx);
        tvAcStat.setText(ObdService.DATA.acStatus.isEmpty() ? "Status 7C4: gotowy" : ("Status 7C4: " + ObdService.DATA.acStatus));
        tvAcStat.setTextColor(Color.parseColor("#81D4FA"));
        tvAcStat.setTextSize(11f);
        tvAcStat.setPadding(0, Math.round(5 * dp), 0, 0);

        TextView btnTest0 = new TextView(dCtx);
        btnTest0.setText("Test: dmuchawa 0 (5s)");
        btnTest0.setTextColor(Color.parseColor("#B3E5FC"));
        btnTest0.setTextSize(12f);
        btnTest0.setTypeface(Typeface.DEFAULT_BOLD);
        btnTest0.setGravity(Gravity.CENTER);
        btnTest0.setPadding(Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp));
        btnTest0.setBackground(makeRoundedBg("#142334", "#40C4FF", 8 * dp, dp));
        LinearLayout.LayoutParams t0Lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        t0Lp.rightMargin = Math.round(6 * dp);
        btnTest0.setLayoutParams(t0Lp);
        btnTest0.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sendComfortSilent(ctx, "AC_TEST_ZERO");
                tvAcStat.setText("Status 7C4: wysłano 5s test dmuchawy 0 (30 02 00 00)");
            }
        });
        acTestRow.addView(btnTest0);

        TextView btnTestH = new TextView(dCtx);
        btnTestH.setText("Test: MAX grzanie (5s)");
        btnTestH.setTextColor(Color.parseColor("#FFCCBC"));
        btnTestH.setTextSize(12f);
        btnTestH.setTypeface(Typeface.DEFAULT_BOLD);
        btnTestH.setGravity(Gravity.CENTER);
        btnTestH.setPadding(Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp));
        btnTestH.setBackground(makeRoundedBg("#2E181B", "#FF5252", 8 * dp, dp));
        btnTestH.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        btnTestH.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sendComfortSilent(ctx, "AC_TEST_HEAT");
                tvAcStat.setText("Status 7C4: wysłano 5s test MAX grzania (1F + 5D)");
            }
        });
        acTestRow.addView(btnTestH);
        acOhCard.addView(acTestRow);

        TextView btnTest3013 = new TextView(dCtx);
        btnTest3013.setText("Test: grzałka 0 / 30 13 (5s)");
        btnTest3013.setTextColor(Color.parseColor("#FFE082"));
        btnTest3013.setTextSize(12f);
        btnTest3013.setTypeface(Typeface.DEFAULT_BOLD);
        btnTest3013.setGravity(Gravity.CENTER);
        btnTest3013.setPadding(Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp));
        btnTest3013.setBackground(makeRoundedBg("#241F10", "#FFC400", 8 * dp, dp));
        LinearLayout.LayoutParams t13Lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        t13Lp.topMargin = Math.round(6 * dp);
        btnTest3013.setLayoutParams(t13Lp);
        btnTest3013.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sendComfortSilent(ctx, "AC_TEST_HEATER_ZERO");
                tvAcStat.setText("Status 7C4: wysłano 5s test grzałki 0 (30 13 00 00)");
            }
        });
        acOhCard.addView(btnTest3013);
        acOhCard.addView(tvAcStat);
        tabAuto.addView(acOhCard);

        tabAuto.addView(makeSectionHeader(dCtx, "NAPĘD I ESP (ECU 7E2 · WYMAGA IG-ON, NIE READY)", "#FFAB40", dp));
        tabAuto.addView(makeActionTile(dCtx,
            "⚠  Wyłącz ESP / kontrolę trakcji",
            "Wysyła 30610040 → 7E2 (włącz w IG-ON, potem Hamulec + POWER)",
            "#2A1F14", "#FF9100", "#FFCC80", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirmInline(ctx, "Wyłączyć ESP / kontrolę trakcji?",
                        "Wysyła 30610040 do 7E2.\nUWAGA: auto MUSI być w IG-ON (2× POWER bez hamulca), NIE w READY!",
                        "TRACTION_OFF");
                }
            }
        ));
        tabAuto.addView(makeActionTile(dCtx,
            "🔧  Tryb serwisowy (Maintenance Mode)",
            "Wysyła 30610080 → 7E2 (stała praca ICE · włącz w IG-ON)",
            "#241C14", "#FB8C00", "#FFE0B2", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirmInline(ctx, "Włączyć tryb serwisowy?",
                        "Wysyła 30610080 do 7E2 (wymusza ciągłą pracę silnika ICE).\nUWAGA: auto MUSI być w IG-ON, NIE w READY!",
                        "MAINT_MODE");
                }
            }
        ));
        final TextView tvDriveStatus = makeInlineStatusView(dCtx, dp);
        tabAuto.addView(tvDriveStatus);

        tabAuto.addView(makeSectionHeader(dCtx, "KOMFORT I KIERUNKOWSKAZY (ECU 7C0)", "#4FC3F7", dp));
        LinearLayout laneTile = makeActionTile(dCtx,
            "↔  Kierunkowskaz autostradowy (liczba mrugnięć)",
            "Kliknij, aby wybrać: OFF / 3 / 5 / 7",
            "#142530", "#29B6F6", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) { openLaneFlashPicker(ctx); }
            }
        );
        final TextView tvLaneFlashVal = (TextView) laneTile.getChildAt(1);
        tabAuto.addView(laneTile);

        LinearLayout lightTile = makeActionTile(dCtx,
            "💡  Czas wygaszania lampki wnętrza (2112)",
            "Odczytywanie...",
            "#142530", "#29B6F6", "#B3E5FC", dp,
            new View.OnClickListener() {
                @Override public void onClick(View v) { openLightTimePicker(ctx); }
            }
        );
        final TextView tvLightTimeVal = (TextView) lightTile.getChildAt(1);
        tabAuto.addView(lightTile);

        LinearLayout comfortCard = makeDarkCard(dCtx, "#152233", "#2A3F59", dp);
        comfortCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        final TextView tvComfortStatus = makeInlineStatusView(dCtx, dp);
        comfortCard.addView(tvComfortStatus);
        comfortCard.addView(makeDivider(dCtx, dp));

        final TextView btnRevSingle = makePillToggle(dCtx, "Wsteczny (R): tylko 1 pik", "WŁ = 1 krótki pik · WYŁ = ciągły pisk", dp, comfortCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!ObdService.DATA.connected) { Toast.makeText(dCtx, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show(); return; }
                    sendComfortSilent(ctx, ObdService.DATA.revSingleBeep != 1 ? "REV_SINGLE" : "REV_CONT");
                }
            });
        comfortCard.addView(makeDivider(dCtx, dp));
        final TextView btnSeatBelt = makePillToggle(dCtx, "Piszczenie pasów", "WŁ = fabryczne · WYŁ = wyciszone", dp, comfortCard,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!ObdService.DATA.connected) { Toast.makeText(dCtx, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show(); return; }
                    sendComfortSilent(ctx, ObdService.DATA.seatBeltBeep != 1 ? "BELT_ON" : "BELT_OFF");
                }
            });
        tabAuto.addView(comfortCard);

        tabAuto.addView(makeSectionHeader(dCtx, "SZYBY Z PILOTA I NADWOZIE (ECU 750/40)", "#00E676", dp));
        LinearLayout bodyCard = makeDarkCard(dCtx, "#12232B", "#264653", dp);
        bodyCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        final TextView tvBodyStatus = makeInlineStatusView(dCtx, dp);
        bodyCard.addView(tvBodyStatus);
        tvBodyStatus.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showUnsupportedBody = !showUnsupportedBody;
                if (activeSync != null) activeSync.run();
                return true;
            }
        });
        bodyCard.addView(makeDivider(dCtx, dp));

        final TextView btnPwUpRemote = makeBodyPillToggle(ctx, dCtx, "Domykanie szyb z pilota", "Przytrzymaj ZAMKNIJ (2113 bit 2)", "13", 0, "20", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnPwDownRemote = makeBodyPillToggle(ctx, dCtx, "Otwieranie szyb z pilota", "Przytrzymaj OTWÓRZ (2113 bit 3)", "13", 0, "10", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnPwUpKey = makeBodyPillToggle(ctx, dCtx, "Domykanie szyb z kluczyka", "Przekręć kluczyk w zamku (2113 bit 0)", "13", 0, "80", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnPwDownKey = makeBodyPillToggle(ctx, dCtx, "Otwieranie szyb z kluczyka", "Przekręć kluczyk w zamku (2113 bit 1)", "13", 0, "40", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnHazardAns = makeBodyPillToggle(ctx, dCtx, "Awaryjne przy zamykaniu z pilota", "Mrugnięcie kierunkami (2114 B0 bit 4)", "14", 0, "08", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnWirelessBuzz = makeBodyPillToggle(ctx, dCtx, "Pikanie przy zamykaniu z pilota", "Sygnał dźwiękowy zamka (2114 B0 bit 5)", "14", 0, "04", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnWirelessAutoLock = makeBodyPillToggle(ctx, dCtx, "Auto-ponowne zamknięcie z pilota", "Zamyka po 30-60s bez otwarcia drzwi (2114)", "14", 1, "04", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnAutoLockSpd = makeBodyPillToggle(ctx, dCtx, "Auto-ryglowanie od prędkości", "Ryglowanie po ruszeniu (2111 B1 bit 0)", "11", 1, "80", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnAutoLockShift = makeBodyPillToggle(ctx, dCtx, "Auto-ryglowanie przy wyjściu z P", "Ryglowanie po wrzuceniu D/R (2111 B1 bit 1)", "11", 1, "40", dp, bodyCard);
        bodyCard.addView(makeDivider(dCtx, dp));
        final TextView btnAutoUnlockShift = makeBodyPillToggle(ctx, dCtx, "Auto-odryglowanie przy P", "Odryglowanie po wrzuceniu P (2111 B1 bit 2)", "11", 1, "20", dp, bodyCard);
        tabAuto.addView(bodyCard);

        // Footer Close button
        LinearLayout foot = new LinearLayout(dCtx);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.RIGHT);
        foot.setPadding(Math.round(12 * dp), Math.round(8 * dp), Math.round(12 * dp), Math.round(10 * dp));
        foot.setBackgroundColor(Color.parseColor("#0A1018"));
        TextView btnClose = new TextView(dCtx);
        btnClose.setText("Zamknij");
        btnClose.setTextColor(Color.WHITE);
        btnClose.setTextSize(14f);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setPadding(Math.round(22 * dp), Math.round(9 * dp), Math.round(22 * dp), Math.round(9 * dp));
        btnClose.setBackground(makeRoundedBg("#1E293B", "#3B4D63", 8 * dp, dp));
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissAll(); }
        });
        foot.addView(btnClose);
        outer.addView(foot);

        activeSync = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                stylePill(btnOled, HudSlots.oledProtect ? 1 : 0, false, dp);
                stylePill(btnDemo, HudSlots.demoMode ? 1 : 0, false, dp);
                stylePill(btnCsvLog, d.loggingEnabled ? 1 : 0, false, dp);
                stylePill(btnAutoZlink, HudSlots.autoLaunchZlink ? 1 : 0, false, dp);
                stylePill(btnAutoBright, HudSlots.radioAutoBrightMem ? 1 : 0, false, dp);
                stylePill(btnRevSingle, d.revSingleBeep, d.customBusy || !d.connected, dp);
                stylePill(btnSeatBelt, d.seatBeltBeep, d.customBusy || !d.connected, dp);
                stylePill(btnPwUpRemote, d.bodyPwUpRemote, d.customBusy || !d.connected, dp);
                stylePill(btnPwDownRemote, d.bodyPwDownRemote, d.customBusy || !d.connected, dp);
                stylePill(btnPwUpKey, d.bodyPwUpKey, d.customBusy || !d.connected, dp);
                stylePill(btnPwDownKey, d.bodyPwDownKey, d.customBusy || !d.connected, dp);
                stylePill(btnAutoLockSpd, d.bodyAutoLockSpd, d.customBusy || !d.connected, dp);
                stylePill(btnAutoLockShift, d.bodyAutoLockShift, d.customBusy || !d.connected, dp);
                stylePill(btnAutoUnlockShift, d.bodyAutoUnlockShift, d.customBusy || !d.connected, dp);
                stylePill(btnHazardAns, d.bodyHazardAns, d.customBusy || !d.connected, dp);
                stylePill(btnWirelessBuzz, d.bodyWirelessBuzz, d.customBusy || !d.connected, dp);
                stylePill(btnWirelessAutoLock, d.bodyWirelessAutoLock, d.customBusy || !d.connected, dp);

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

                if (d.driveStatus.isEmpty()) {
                    tvDriveStatus.setText("Status 7E2: gotowe (dla ESP OFF i Maintenance auto musi być w IG-ON, nie READY).");
                    tvDriveStatus.setTextColor(Color.parseColor("#90A4AE"));
                } else {
                    tvDriveStatus.setText(d.driveStatus);
                    tvDriveStatus.setTextColor(d.driveStatus.startsWith("✓")
                        ? Color.parseColor("#00E676")
                        : (d.driveStatus.startsWith("✗") ? Color.parseColor("#FF5252") : Color.parseColor("#FFCC80")));
                }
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
                if (!d.connected) {
                    tvBodyStatus.setText("Połącz się z OBD-II, aby odczytać i zmieniać opcje 750/40.");
                    tvBodyStatus.setTextColor(Color.parseColor("#90A4AE"));
                } else if (bodyHidden > 0 && !d.bodyStatus.startsWith("Zapis") && !d.bodyStatus.startsWith("Odczyt")) {
                    tvBodyStatus.setText("Ukryto " + bodyHidden + " nieobsługiwanych funkcji. Przytrzymaj tutaj, aby pokazać.");
                    tvBodyStatus.setTextColor(Color.parseColor("#90A4AE"));
                } else if (!d.bodyStatus.isEmpty()) {
                    tvBodyStatus.setText(d.bodyStatus);
                    tvBodyStatus.setTextColor(d.bodyStatus.contains("✓") ? Color.parseColor("#00E676")
                        : (d.bodyStatus.startsWith("✗") ? Color.parseColor("#FF5252") : Color.parseColor("#80CBC4")));
                } else {
                    tvBodyStatus.setText("Gotowe (ECU 750/40).");
                    tvBodyStatus.setTextColor(Color.parseColor("#80CBC4"));
                }
                if (d.meterLaneFlashRaw >= 0) {
                    int c = (d.meterLaneFlashRaw >> 6) & 0x03;
                    String lbl = c == 0 ? "OFF" : (c == 1 ? "3 mrugnięcia" : (c == 2 ? "5 mrugnięć" : "7 mrugnięć"));
                    tvLaneFlashVal.setText("Ostatnio zapisane: " + lbl + " (kliknij, aby zmienić)");
                }
                if (d.bodyLightTime == -2) tvLightTimeVal.setText("Nieobsługiwane w tej wersji ECU (2112)");
                else if (d.bodyLightTime < 0) tvLightTimeVal.setText("Kliknij, aby wybrać: 7.5 s / 15 s / 30 s");
                else {
                    String ll = d.bodyLightTime == 0 ? "15 s" : (d.bodyLightTime == 1 ? "7.5 s" : "30 s");
                    tvLightTimeVal.setText("Aktualnie: " + ll + " (kliknij, aby zmienić)");
                }

                // Live ECU 7C4 A/C panel update
                tvAcStat.setText(d.acStatus.isEmpty() ? "Status 7C4: gotowy" : ("Status 7C4: " + d.acStatus));
                if (!d.connected) {
                    tvAcLiveBlower.setText("Dmuchawa\n--");
                    tvAcLiveTemp.setText("Temp.\n--");
                    tvAcLiveDir.setText("Nawiew\n--");
                    tvAcLiveComp.setText("A/C · Obieg\n--");
                } else {
                    String blwTxt = d.acBlowerLevel < 0 ? "--" : (d.acBlowerLevel == 0 ? "WYŁ (0)" : (d.acBlowerLevel + "/31"));
                    tvAcLiveBlower.setText("Dmuchawa\n" + blwTxt);
                    tvAcLiveBlower.setTextColor(d.acEcoPaused ? Color.parseColor("#40C4FF")
                        : (d.acBlowerLevel > 0 ? Color.parseColor("#7CFFB2") : Color.parseColor("#90A4AE")));

                    String tmpTxt;
                    if (d.acSetTempRaw < 0) tmpTxt = "--";
                    else if (d.acSetTempRaw == 0) tmpTxt = "LO";
                    else if (d.acSetTempRaw >= 0x1E) tmpTxt = "HI";
                    else tmpTxt = String.format("%.1f°C", 15.5f + d.acSetTempRaw * 0.5f);
                    tvAcLiveTemp.setText("Temp.\n" + tmpTxt);
                    tvAcLiveTemp.setTextColor(d.acOverheatActive ? Color.parseColor("#FF6B6B") : Color.WHITE);

                    String dirTxt;
                    switch (d.acOutletMode) {
                        case 0x05: dirTxt = "Szyba DEF"; break;
                        case 0x09: dirTxt = "Nogi+Szyba"; break;
                        case 0x11: dirTxt = "Nogi"; break;
                        case 0x25: dirTxt = "Twarz+Nogi"; break;
                        case 0x2F: dirTxt = "Twarz"; break;
                        default: dirTxt = d.acOutletMode < 0 ? "--" : String.format("0x%02X", d.acOutletMode); break;
                    }
                    tvAcLiveDir.setText("Nawiew\n" + dirTxt);
                    tvAcLiveDir.setTextColor(d.acOutletMode == 0x05 ? Color.parseColor("#FFCC80") : Color.WHITE);

                    String acOn = d.acCompRaw < 0 ? "?" : (d.acCompRaw > 0 ? "A/C WŁ" : "A/C WYŁ");
                    String inTxt = d.acIntakeMode == 0x13 ? "Wewn." : (d.acIntakeMode == 0x07 ? "Zewn." : "--");
                    tvAcLiveComp.setText(acOn + "\n" + inTxt);
                    tvAcLiveComp.setTextColor(d.acCompRaw > 0 ? Color.parseColor("#40C4FF") : Color.parseColor("#CFD8DC"));
                }
            }
        };

        updateTabs.run();
        if (ObdService.DATA.connected && !ObdService.DATA.customBusy) {
            sendComfortSilent(ctx, "READ_COMFORT");
        }
        activeSync.run();

        AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
            .setView(outer)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) {
                ObdService.DATA.acLiveMonitorActive = false;
                handler.removeCallbacks(syncTicker);
                activeSync = null;
                if (activeOptionsDlg == dlg) activeOptionsDlg = null;
                restoreFloatingIfOverlay(ctx);
                if (!isOverlay && !HudSlots.floatingEnabled) {
                    handler.postDelayed(new Runnable() {
                        @Override public void run() {
                            LocalAdb.runShellAsync("W=$(sed -n 's/^HUD_W=//p' /data/local/tmp/autoha.sh 2>/dev/null | head -n 1); [ -n \"$W\" ] && am stack resize-docked-stack 0 0 $W 720 0 0 $W 720", null);
                        }
                    }, 180);
                }
            }
        });
        final int[] bounds = HudPopups.computePopupBounds(ctx, isOverlay);
        final boolean hidFloating = (bounds[4] == 1);
        if (hidFloating) {
            HudOverlay.setTemporarilyHidden(true);
        }
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            WindowManager.LayoutParams wlp = w.getAttributes();
            if (isOverlay && HudSlots.floatingEnabled && HudOverlay.isActive() && !hidFloating) {
                // Dock cleanly BESIDE the floating HUD without hiding or dimming it!
                wlp.gravity = Gravity.TOP | Gravity.LEFT;
                wlp.x = bounds[0];
                wlp.y = bounds[1];
                wlp.width = bounds[2];
                wlp.height = bounds[3];
                wlp.dimAmount = 0.0f;
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            } else {
                int sw = dCtx.getResources().getDisplayMetrics().widthPixels;
                int sh = dCtx.getResources().getDisplayMetrics().heightPixels;
                wlp.width = Math.min(sw - Math.round(16 * dp), Math.round(920 * dp));
                wlp.height = sh - Math.round(24 * dp);
            }
            w.setAttributes(wlp);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF0D1520);
            bg.setCornerRadius(14 * dp);
            bg.setStroke(Math.round(1.8f * dp), 0xFF2B3A4E);
            w.setBackgroundDrawable(bg);
        }
        activeOptionsDlg = dlg;
        handler.postDelayed(syncTicker, 250);
    }

    // ------------------------------------------------------------------ Sub-dialogs (overlay-safe)
    private static void showBatteryDialog(final Context ctx) {
        if (ObdService.DATA.connected && !HudSlots.demoMode) {
            startSvc(ctx, new Intent(ctx.getApplicationContext(), ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
        }
        HudPopups.showBattery(ctx, new Runnable() {
            @Override public void run() {
                if (ObdService.DATA.connected && !HudSlots.demoMode) {
                    startSvc(ctx, new Intent(ctx.getApplicationContext(), ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
                }
            }
        });
    }

    private static String buildBatteryText() {
        ObdData d = ObdService.DATA;
        if (!d.connected) return "Brak połączenia z adapterem OBD-II.\nPołącz się z autem w trybie READY.";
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

    private static void showCustomCmdDialog(final Context ctx, String code, String title) {
        final Context dCtx = HudPopups.dialogContext(ctx);
        if (!ObdService.DATA.connected) {
            Toast.makeText(dCtx, "Brak połączenia z OBD-II (auto musi być w READY)", Toast.LENGTH_SHORT).show();
            restoreFloatingIfOverlay(ctx);
            return;
        }
        sendComfortSilent(ctx, code);
        final AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage("Wysyłanie polecenia...")
            .setNegativeButton("Zamknij", null)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (dlg.isShowing()) {
                    dlg.setMessage(ObdService.DATA.customResult);
                    handler.postDelayed(this, 300);
                }
            }
        };
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) {
                handler.removeCallbacks(tick);
                restoreFloatingIfOverlay(ctx);
            }
        });
        dlg.show();
        activeSubDlg = dlg;
        handler.postDelayed(tick, 300);
    }

    private static void confirmInline(final Context ctx, String title, String msg, final String code) {
        final Context dCtx = HudPopups.dialogContext(ctx);
        if (!ObdService.DATA.connected) {
            Toast.makeText(dCtx, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
            return;
        }
        AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Wyślij", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    sendComfortSilent(ctx, code);
                }
            })
            .setNegativeButton("Anuluj", null)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        dlg.show();
    }

    private static void openLaneFlashPicker(final Context ctx) {
        final Context dCtx = HudPopups.dialogContext(ctx);
        if (!ObdService.DATA.connected) { Toast.makeText(dCtx, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show(); return; }
        final String[] labels = {"Wyłączony (OFF)", "3 mrugnięcia", "5 mrugnięć", "7 mrugnięć"};
        final int[] blinks = {0, 3, 5, 7};
        AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Kierunkowskaz autostradowy")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    sendComfortSilent(ctx, "METER_LANE:" + blinks[w]);
                }
            })
            .setNegativeButton("Anuluj", null)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        dlg.show();
    }

    private static void openLightTimePicker(final Context ctx) {
        final Context dCtx = HudPopups.dialogContext(ctx);
        if (!ObdService.DATA.connected) { Toast.makeText(dCtx, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show(); return; }
        final String[] labels = {"7.5 sekundy", "15 sekund", "30 sekund"};
        final String[] vals = {"40", "00", "80"};
        AlertDialog dlg = new AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Czas wygaszania lampki wnętrza (750/40)")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    sendComfortSilent(ctx, "BODY_SET:12:0:C0:" + vals[w] + ":Lampka " + labels[w]);
                }
            })
            .setNegativeButton("Anuluj", null)
            .create();
        HudPopups.applyOverlayTypeIfNeeded(ctx, dlg);
        dlg.show();
    }

    private static void applyRadioSplitWidth(final Context dCtx, final int px) {
        Toast.makeText(dCtx, "Ustawiam szerokość " + px + " px...", Toast.LENGTH_SHORT).show();
        String cmd = "if [ -f /data/local/tmp/autoha.sh ]; then "
            + "sed -i 's/^HUD_W=.*/HUD_W=" + px + "/' /data/local/tmp/autoha.sh; "
            + "am stack resize-docked-stack 0 0 " + px + " 720 0 0 " + px + " 720; "
            + "fi";
        LocalAdb.runShellAsync(cmd, null);
    }

    private static void switchToOldHybridAssistant(final Context ctx) {
        HudOverlay.hide();
        try {
            Intent stop = new Intent(ctx.getApplicationContext(), ObdService.class);
            stop.setAction(ObdService.ACTION_STOP);
            ctx.getApplicationContext().startService(stop);
        } catch (Exception ignored) {}
        LocalAdb.runShellAsync("/system/bin/sh /data/local/tmp/autoha_ha.sh", null);
        if (ctx instanceof Activity) ((Activity) ctx).finishAndRemoveTask();
    }

    // ------------------------------------------------------------------ UI Builders
    private static LinearLayout makeTabContainer(Context c, int pad) {
        LinearLayout ll = new LinearLayout(c);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(pad, Math.round(pad * 0.7f), pad, pad);
        return ll;
    }

    private static GradientDrawable makeRoundedBg(String fillHex, String strokeHex, float radPx, float dp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(radPx);
        gd.setStroke(Math.max(1, Math.round(1.2f * dp)), Color.parseColor(strokeHex));
        return gd;
    }

    private static TextView makeSectionHeader(Context c, String title, String hexColor, float dp) {
        TextView tv = new TextView(c);
        tv.setText(title);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor(hexColor));
        tv.setPadding(Math.round(4 * dp), Math.round(8 * dp), 0, Math.round(5 * dp));
        return tv;
    }

    private static LinearLayout makeDarkCard(Context c, String bgHex, String strokeHex, float dp) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(makeRoundedBg(bgHex, strokeHex, 10 * dp, dp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Math.round(8 * dp);
        box.setLayoutParams(lp);
        return box;
    }

    private static View makeDivider(Context c, float dp) {
        View v = new View(c);
        v.setBackgroundColor(Color.parseColor("#24354A"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * dp)));
        lp.topMargin = Math.round(6 * dp);
        lp.bottomMargin = Math.round(6 * dp);
        v.setLayoutParams(lp);
        return v;
    }

    private static TextView makeInlineStatusView(Context c, float dp) {
        TextView tv = new TextView(c);
        tv.setTextSize(12f);
        tv.setTextColor(Color.parseColor("#80CBC4"));
        tv.setPadding(Math.round(4 * dp), Math.round(4 * dp), Math.round(4 * dp), Math.round(6 * dp));
        return tv;
    }

    private static LinearLayout makeActionTile(Context c, String title, String subtitle, String bgHex, String strokeHex, String subHex, float dp, View.OnClickListener listener) {
        LinearLayout tile = makeDarkCard(c, bgHex, strokeHex, dp);
        tile.setPadding(Math.round(14 * dp), Math.round(11 * dp), Math.round(14 * dp), Math.round(11 * dp));
        tile.setClickable(true);
        TextView t1 = new TextView(c);
        t1.setText(title);
        t1.setTextSize(17f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(Color.WHITE);
        tile.addView(t1);
        TextView t2 = new TextView(c);
        t2.setText(subtitle);
        t2.setTextSize(13.5f);
        t2.setTextColor(Color.parseColor(subHex));
        t2.setPadding(0, Math.round(2 * dp), 0, 0);
        tile.addView(t2);
        tile.setOnClickListener(listener);
        return tile;
    }

    private static TextView makePillToggle(Context c, String title, String subtitle, float dp, LinearLayout parent, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Math.round(4 * dp), 0, Math.round(4 * dp));
        row.setClickable(true);
        row.setOnClickListener(listener);

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = Math.round(8 * dp);
        texts.setLayoutParams(tlp);

        TextView t1 = new TextView(c);
        t1.setText(title);
        t1.setTextSize(16.5f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(Color.WHITE);
        texts.addView(t1);

        TextView t2 = new TextView(c);
        t2.setText(subtitle);
        t2.setTextSize(13f);
        t2.setTextColor(Color.parseColor("#90A4AE"));
        texts.addView(t2);
        row.addView(texts);

        TextView pill = new TextView(c);
        pill.setText("...");
        pill.setTextSize(14.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setGravity(Gravity.CENTER);
        pill.setMinWidth(Math.round(66 * dp));
        pill.setPadding(Math.round(12 * dp), Math.round(8 * dp), Math.round(12 * dp), Math.round(8 * dp));
        row.addView(pill);
        parent.addView(row);
        return pill;
    }

    private static TextView makeBodyPillToggle(final Context ctx, final Context dCtx, final String title, String subtitle,
                                               final String pidHex, final int byteIdx, final String maskHex,
                                               float dp, LinearLayout parent) {
        return makePillToggle(dCtx, title, subtitle, dp, parent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!ObdService.DATA.connected) {
                    Toast.makeText(dCtx, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
                    return;
                }
                int cur = readBodyFlag(pidHex, byteIdx, maskHex);
                String valHex = (cur == 1) ? "00" : maskHex;
                sendComfortSilent(ctx, "BODY_SET:" + pidHex + ":" + byteIdx + ":" + maskHex + ":" + valHex + ":" + title);
            }
        });
    }

    private static int readBodyFlag(String pid, int bIdx, String mask) {
        ObdData d = ObdService.DATA;
        if ("13".equals(pid)) {
            if ("20".equals(mask)) return d.bodyPwUpRemote;
            if ("10".equals(mask)) return d.bodyPwDownRemote;
            if ("80".equals(mask)) return d.bodyPwUpKey;
            if ("40".equals(mask)) return d.bodyPwDownKey;
        } else if ("14".equals(pid)) {
            if (bIdx == 0 && "08".equals(mask)) return d.bodyHazardAns;
            if (bIdx == 0 && "04".equals(mask)) return d.bodyWirelessBuzz;
            if (bIdx == 1 && "04".equals(mask)) return d.bodyWirelessAutoLock;
        } else if ("11".equals(pid)) {
            if ("80".equals(mask)) return d.bodyAutoLockSpd;
            if ("40".equals(mask)) return d.bodyAutoLockShift;
            if ("20".equals(mask)) return d.bodyAutoUnlockShift;
        }
        return -1;
    }

    private static int syncBodyRow(TextView pill, int state) {
        if (pill == null || !(pill.getParent() instanceof View)) return 0;
        boolean hide = !showUnsupportedBody && state == -2;
        ((View) pill.getParent()).setVisibility(hide ? View.GONE : View.VISIBLE);
        return hide ? 1 : 0;
    }

    private static void stylePill(TextView pill, int state, boolean busy, float dp) {
        if (pill == null) return;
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
}
