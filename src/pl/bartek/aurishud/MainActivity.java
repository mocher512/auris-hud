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
    private HudView hudView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AlertDialog dtcDialog;
    private AlertDialog batDialog;
    private AlertDialog customDialog;
    private AlertDialog optionsDialog;
    private AlertDialog tempsDialog;
    private AlertDialog tripDialog;
    private Switch swRevSingle;
    private Switch swSeatBelt;
    private TextView tvComfortStatus;
    private Switch swPwUpRemote;
    private Switch swPwDownRemote;
    private Switch swPwUpKey;
    private Switch swPwDownKey;
    private Switch swAutoLockSpd;
    private Switch swAutoLockShift;
    private Switch swAutoUnlockShift;
    private Switch swHazardAns;
    private Switch swWirelessBuzz;
    private Switch swWirelessAutoLock;
    private TextView tvLaneFlashVal;
    private TextView tvLightTimeVal;
    private TextView tvBodyStatus;
    private boolean suppressSwitchEvents = false;
    private long lastOverheatBeepMs = 0L;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            if (hudView != null) {
                hudView.invalidate();
            }
            if (ObdService.DATA.iceTempC >= 95) {
                long now = System.currentTimeMillis();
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
            handler.postDelayed(this, 100); // 10 Hz smooth UI redraw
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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        hudView = new HudView(this);
        hudView.setOnActionListener(this);
        setContentView(hudView);

        ensureRuntimePermissions();
        startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_START));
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

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refreshTask);
        handler.post(refreshTask);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshTask);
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
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        final List<String> labels = new ArrayList<String>();
        final List<String> macs = new ArrayList<String>();
        final List<String> names = new ArrayList<String>();

        labels.add("↻ Ponów połączenie teraz");
        macs.add("");
        names.add("");

        if (bt != null) {
            try {
                Set<BluetoothDevice> bonded = bt.getBondedDevices();
                if (bonded != null) {
                    for (BluetoothDevice d : bonded) {
                        String n = d.getName();
                        if (n == null || n.isEmpty()) n = d.getAddress();
                        labels.add(n + " (" + d.getAddress() + ")");
                        macs.add(d.getAddress());
                        names.add(n);
                    }
                }
            } catch (Exception ignored) {}
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Adapter OBD-II (Bluetooth)")
            .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    Intent i = new Intent(MainActivity.this, ObdService.class);
                    i.setAction(ObdService.ACTION_RECONNECT);
                    if (!macs.get(which).isEmpty()) {
                        i.putExtra(ObdService.EXTRA_MAC, macs.get(which));
                        i.putExtra(ObdService.EXTRA_NAME, names.get(which));
                    }
                    startObdService(i);
                }
            })
            .setNegativeButton("Zamknij", null)
            .show();
    }

    @Override
    public void onOptionsButtonClick() {
        final float dp = getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * dp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0D1520"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(12 * dp), pad, Math.round(12 * dp));
        scroll.addView(root);

        // ===== SECTION 1: KOMFORT (ECU 7C0) =====
        root.addView(makeSectionHeader("KOMFORT (ECU 7C0)", "#4FC3F7", dp));

        LinearLayout comfortCard = makeDarkCard("#152233", "#2A3F59", dp);
        comfortCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));

        swRevSingle = makeDarkSwitch("Wsteczny (R): tylko 1 pik", "WŁ = 1 krótki pik · WYŁ = ciągły pisk", dp, comfortCard);
        comfortCard.addView(makeDivider(dp));
        swSeatBelt = makeDarkSwitch("Piszczenie pasów", "WŁ = fabryczne · WYŁ = wyciszone", dp, comfortCard);

        tvComfortStatus = new TextView(this);
        tvComfortStatus.setTextSize(12f);
        tvComfortStatus.setTextColor(Color.parseColor("#80CBC4"));
        tvComfortStatus.setPadding(0, Math.round(8 * dp), 0, Math.round(2 * dp));
        comfortCard.addView(tvComfortStatus);
        root.addView(comfortCard);

        swRevSingle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton btn, boolean isChecked) {
                if (suppressSwitchEvents) return;
                if (!ObdService.DATA.connected) {
                    suppressSwitchEvents = true;
                    btn.setChecked(!isChecked);
                    suppressSwitchEvents = false;
                    Toast.makeText(MainActivity.this, "Brak połączenia z OBD-II (auto w READY)", Toast.LENGTH_SHORT).show();
                    return;
                }
                sendComfortCmdSilent(isChecked ? "REV_SINGLE" : "REV_CONT");
            }
        });

        swSeatBelt.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton btn, boolean isChecked) {
                if (suppressSwitchEvents) return;
                if (!ObdService.DATA.connected) {
                    suppressSwitchEvents = true;
                    btn.setChecked(!isChecked);
                    suppressSwitchEvents = false;
                    Toast.makeText(MainActivity.this, "Brak połączenia z OBD-II (auto w READY)", Toast.LENGTH_SHORT).show();
                    return;
                }
                sendComfortCmdSilent(isChecked ? "BELT_ON" : "BELT_OFF");
            }
        });

        // ===== SECTION 2: NADWOZIE I SZYBY (ECU 750/40 · TECHSTREAM EU v18) =====
        root.addView(makeSectionHeader("NADWOZIE I SZYBY (ECU 750/40 · TECHSTREAM)", "#00E676", dp));

        LinearLayout bodyCard = makeDarkCard("#12232B", "#264653", dp);
        bodyCard.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));

        swPwUpRemote = makeDarkSwitch("Domykanie szyb z pilota", "Przytrzymaj ZAMKNIJ (2113 bit 2)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swPwDownRemote = makeDarkSwitch("Otwieranie szyb z pilota", "Przytrzymaj OTWÓRZ (2113 bit 3)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swPwUpKey = makeDarkSwitch("Domykanie szyb z kluczyka", "Przekręć kluczyk w zamku (2113 bit 0)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swPwDownKey = makeDarkSwitch("Otwieranie szyb z kluczyka", "Przekręć kluczyk w zamku (2113 bit 1)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swAutoLockSpd = makeDarkSwitch("Auto-ryglowanie od prędkości", "Ryglowanie po ruszeniu (2111 B1 bit 0)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swAutoLockShift = makeDarkSwitch("Auto-ryglowanie przy wyjściu z P", "Ryglowanie po wrzuceniu D/R (2111 B1 bit 1)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swAutoUnlockShift = makeDarkSwitch("Auto-odryglowanie przy P", "Odryglowanie po wrzuceniu P (2111 B1 bit 2)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swHazardAns = makeDarkSwitch("Awaryjne przy zamykaniu z pilota", "Mrugnięcie kierunkami (2114 B0 bit 4)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swWirelessBuzz = makeDarkSwitch("Pikanie przy zamykaniu z pilota", "Sygnał dźwiękowy zamka (2114 B0 bit 5)", dp, bodyCard);
        bodyCard.addView(makeDivider(dp));
        swWirelessAutoLock = makeDarkSwitch("Auto-ponowne zamknięcie z pilota", "Zamyka po 30-60s bez otwarcia drzwi (2114)", dp, bodyCard);

        tvBodyStatus = new TextView(this);
        tvBodyStatus.setTextSize(12f);
        tvBodyStatus.setTextColor(Color.parseColor("#80CBC4"));
        tvBodyStatus.setPadding(0, Math.round(8 * dp), 0, Math.round(2 * dp));
        bodyCard.addView(tvBodyStatus);
        root.addView(bodyCard);

        bindBodySwitch(swPwUpRemote, "13", 0, "20", "Domykanie szyb z pilota");
        bindBodySwitch(swPwDownRemote, "13", 0, "10", "Otwieranie szyb z pilota");
        bindBodySwitch(swPwUpKey, "13", 0, "80", "Domykanie szyb z kluczyka");
        bindBodySwitch(swPwDownKey, "13", 0, "40", "Otwieranie szyb z kluczyka");
        bindBodySwitch(swAutoLockSpd, "11", 1, "80", "Auto-ryglowanie od prędkości");
        bindBodySwitch(swAutoLockShift, "11", 1, "40", "Auto-ryglowanie przy wyjściu z P");
        bindBodySwitch(swAutoUnlockShift, "11", 1, "20", "Auto-odryglowanie przy P");
        bindBodySwitch(swHazardAns, "14", 0, "08", "Awaryjne przy zamykaniu z pilota");
        bindBodySwitch(swWirelessBuzz, "14", 0, "04", "Pikanie przy zamykaniu z pilota");
        bindBodySwitch(swWirelessAutoLock, "14", 1, "04", "Auto-ponowne zamknięcie z pilota");

        // Multi-choice tiles (Lane change flashes on 7C0 21AF / fallback 750/40 2119, and Interior light time 2112)
        LinearLayout laneTile = makeActionTile(
            "↔  Kierunkowskaz autostradowy (7C0 / 750)",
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

        // ===== SECTION 3: NAPĘD I ESP (ECU 7E2) =====
        root.addView(makeSectionHeader("NAPĘD I ESP (ECU 7E2 · DR. PRIUS)", "#FFAB40", dp));

        root.addView(makeActionTile(
            "⚠  Wyłącz ESP / kontrolę trakcji",
            "TRC OFF do ponownego uruchomienia auta",
            "#2A1F14", "#FF9100", "#FFCC80", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    confirmAndSendCustom(
                        "Wyłączyć ESP / kontrolę trakcji?",
                        "Wysyła 30610040 do 7E2 (identycznie jak Dr. Prius).\nKontrola trakcji zostanie wyłączona do ponownego uruchomienia auta.",
                        "TRACTION_OFF",
                        "ESP / Kontrola trakcji (7E2)"
                    );
                }
            }
        ));

        root.addView(makeActionTile(
            "🔧  Tryb serwisowy (Maintenance Mode)",
            "Stała praca silnika ICE · włącz w IG-ON (nie READY)",
            "#241C14", "#FB8C00", "#FFE0B2", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    confirmAndSendCustom(
                        "Włączyć tryb serwisowy?",
                        "Wysyła 30610080 do 7E2 (jak Dr. Prius). Wymusza ciągłą pracę silnika ICE.\nUWAGA: auto musi być w IG-ON (NIE w READY)!",
                        "MAINT_MODE",
                        "Tryb serwisowy (7E2)"
                    );
                }
            }
        ));

        // ===== SECTION 4: RADIO SPLIT-SCREEN (K2401) =====
        root.addView(makeSectionHeader("RADIO SPLIT-SCREEN (SZEROKOŚĆ I HYBRID ASSISTANT)", "#40C4FF", dp));

        LinearLayout widthCard = makeDarkCard("#132030", "#29B6F6", dp);
        widthCard.setPadding(Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp), Math.round(10 * dp));
        TextView wTitle = new TextView(this);
        wTitle.setText("Szerokość panelu Auris HUD (kliknij, aby ustawić i zapisać):");
        wTitle.setTextSize(12.5f);
        wTitle.setTypeface(Typeface.DEFAULT_BOLD);
        wTitle.setTextColor(Color.WHITE);
        wTitle.setPadding(0, 0, 0, Math.round(8 * dp));
        widthCard.addView(wTitle);

        LinearLayout wRow = new LinearLayout(this);
        wRow.setOrientation(LinearLayout.HORIZONTAL);
        final int[] widths = {220, 250, 270, 300, 340};
        for (int idx = 0; idx < widths.length; idx++) {
            final int px = widths[idx];
            TextView chip = new TextView(this);
            chip.setText(String.valueOf(px));
            chip.setTextSize(13.5f);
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
        root.addView(widthCard);

        root.addView(makeActionTile(
            "↩  Uruchom stary Auto + HA (Hybrid Assistant)",
            "Przełącza lewy panel split-screena na starego Hybrid Assistanta",
            "#1B2430", "#78909C", "#CFD8DC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    switchToOldHybridAssistant();
                }
            }
        ));

        // ===== SECTION 5: DIAGNOSTYKA I POŁĄCZENIE =====
        root.addView(makeSectionHeader("DIAGNOSTYKA I POŁĄCZENIE", "#4FC3F7", dp));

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

        root.addView(makeActionTile(
            "🔌  Adapter OBD-II (Bluetooth)",
            "Wybierz sparowany adapter lub ponów połączenie",
            "#162232", "#455A64", "#CFD8DC", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    onBtButtonClick();
                }
            }
        ));

        root.addView(makeActionTile(
            "⏻  Zamknij aplikację i zwolnij ELM",
            "Zamyka połączenie Bluetooth i zatrzymuje usługę w tle",
            "#3B1216", "#FF5252", "#FFCDD2", dp,
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (optionsDialog != null) optionsDialog.dismiss();
                    exitAndReleaseElm();
                }
            }
        ));

        if (ObdService.DATA.connected && !ObdService.DATA.customBusy) {
            sendComfortCmdSilent("READ_COMFORT");
        }
        syncOptionsUi();

        optionsDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Opcje — Auris HUD")
            .setView(scroll)
            .setNegativeButton("Zamknij", null)
            .create();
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

    private Switch makeDarkSwitch(String title, String subtitle, float dp, LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Math.round(4 * dp), 0, Math.round(4 * dp));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = Math.round(8 * dp);
        texts.setLayoutParams(tlp);

        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextSize(15f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(Color.WHITE);
        texts.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText(subtitle);
        t2.setTextSize(11.5f);
        t2.setTextColor(Color.parseColor("#90A4AE"));
        texts.addView(t2);

        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setTextColor(Color.WHITE);
        row.addView(texts);
        row.addView(sw);
        parent.addView(row);
        return sw;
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
        suppressSwitchEvents = true;
        if (swRevSingle != null) {
            if (d.revSingleBeep >= 0) {
                swRevSingle.setChecked(d.revSingleBeep == 1);
            }
            swRevSingle.setEnabled(!d.customBusy);
        }
        if (swSeatBelt != null) {
            if (d.seatBeltBeep >= 0) {
                swSeatBelt.setChecked(d.seatBeltBeep == 1);
            }
            swSeatBelt.setEnabled(!d.customBusy);
        }
        syncBodySwitch(swPwUpRemote, d.bodyPwUpRemote, d.customBusy);
        syncBodySwitch(swPwDownRemote, d.bodyPwDownRemote, d.customBusy);
        syncBodySwitch(swPwUpKey, d.bodyPwUpKey, d.customBusy);
        syncBodySwitch(swPwDownKey, d.bodyPwDownKey, d.customBusy);
        syncBodySwitch(swAutoLockSpd, d.bodyAutoLockSpd, d.customBusy);
        syncBodySwitch(swAutoLockShift, d.bodyAutoLockShift, d.customBusy);
        syncBodySwitch(swAutoUnlockShift, d.bodyAutoUnlockShift, d.customBusy);
        syncBodySwitch(swHazardAns, d.bodyHazardAns, d.customBusy);
        syncBodySwitch(swWirelessBuzz, d.bodyWirelessBuzz, d.customBusy);
        syncBodySwitch(swWirelessAutoLock, d.bodyWirelessAutoLock, d.customBusy);
        suppressSwitchEvents = false;
        if (tvComfortStatus != null) {
            if (!d.connected) {
                tvComfortStatus.setText("Połącz się z OBD-II (auto w READY), aby odczytać i zmieniać przełączniki.");
            } else if (!d.comfortStatus.isEmpty()) {
                tvComfortStatus.setText(d.comfortStatus);
            } else {
                tvComfortStatus.setText("Gotowe (ECU 7C0).");
            }
        }
        if (tvBodyStatus != null) {
            if (!d.connected) {
                tvBodyStatus.setText("Połącz się z OBD-II (auto w READY).");
            } else if (!d.bodyStatus.isEmpty()) {
                tvBodyStatus.setText(d.bodyStatus);
            } else {
                tvBodyStatus.setText("Gotowe (ECU 750/40).");
            }
        }
        if (tvLaneFlashVal != null) {
            if (d.meterLaneFlashRaw >= 0) {
                tvLaneFlashVal.setText("7C0 21AF: " + meterLaneLabel(d.meterLaneFlashRaw) + " (kliknij, aby zmienić)");
            } else if (d.bodyLaneFlash >= 0) {
                tvLaneFlashVal.setText("750/40 2119: " + laneFlashLabel(d.bodyLaneFlash) + " (kliknij, aby zmienić)");
            } else if (d.meterLaneFlashRaw == -2 && d.bodyLaneFlash == -2) {
                tvLaneFlashVal.setText("Nieobsługiwane (7C0 21AF / 750 2119)");
            } else {
                tvLaneFlashVal.setText("Kliknij, aby wybrać: OFF / 3 / 5 / 7 mrugnięć");
            }
        }
        if (tvLightTimeVal != null) {
            if (d.bodyLightTime == -2) tvLightTimeVal.setText("Nieobsługiwane w tej wersji ECU (2112)");
            else if (d.bodyLightTime < 0) tvLightTimeVal.setText("Kliknij, aby wybrać: 7.5 s / 15 s / 30 s");
            else tvLightTimeVal.setText("Aktualnie: " + lightTimeLabel(d.bodyLightTime) + " (kliknij, aby zmienić)");
        }
    }

    private void syncBodySwitch(Switch sw, int state, boolean busy) {
        if (sw == null) return;
        if (state == -2) {
            sw.setEnabled(false);
            sw.setAlpha(0.38f);
        } else {
            sw.setAlpha(1.0f);
            if (state >= 0) sw.setChecked(state == 1);
            sw.setEnabled(!busy && ObdService.DATA.connected);
        }
    }

    private void bindBodySwitch(final Switch sw, final String pidHex, final int byteIdx, final String maskHex, final String label) {
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton btn, boolean isChecked) {
                if (suppressSwitchEvents) return;
                if (!ObdService.DATA.connected) {
                    suppressSwitchEvents = true;
                    btn.setChecked(!isChecked);
                    suppressSwitchEvents = false;
                    Toast.makeText(MainActivity.this, "Brak połączenia z OBD-II (auto w READY)", Toast.LENGTH_SHORT).show();
                    return;
                }
                String valHex = isChecked ? maskHex : "00";
                sendComfortCmdSilent("BODY_SET:" + pidHex + ":" + byteIdx + ":" + maskHex + ":" + valHex + ":" + label);
            }
        });
    }

    private void openLaneFlashPicker() {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Brak połączenia z OBD-II", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean use7c0 = ObdService.DATA.meterLaneFlashRaw >= 0;
        final boolean use750 = !use7c0 && ObdService.DATA.bodyLaneFlash >= 0;
        if (!use7c0 && !use750 && ObdService.DATA.meterLaneFlashRaw == -2 && ObdService.DATA.bodyLaneFlash == -2) {
            Toast.makeText(this, "Brak obsługi kierunkowskazu w 7C0 21AF i 750 2119", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] labels = {"Wyłączony (OFF)", "3 mrugnięcia", "5 mrugnięć", "7 mrugnięć"};
        final int[] blinks = {0, 3, 5, 7};
        final String[] vals750 = {"00", "80", "90", "A0"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(use7c0 ? "Kierunkowskaz autostradowy (7C0 21AF)" : "Kierunkowskaz autostradowy (750/40)")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    if (use7c0 || !use750) {
                        sendComfortCmdSilent("METER_LANE:" + blinks[w]);
                    } else {
                        sendComfortCmdSilent("BODY_SET:19:2:F0:" + vals750[w] + ":Kierunkowskaz " + labels[w]);
                    }
                }
            })
            .setNegativeButton("Anuluj", null)
            .show();
    }

    private static String meterLaneLabel(int raw) {
        if ((raw & 0x38) != 0 && (raw & 0xC0) == 0) {
            int c = (raw >> 3) & 0x07;
            if (c == 0) return "OFF";
            if (c == 1) return "3 mrugnięcia";
            if (c == 2) return "4 mrugnięcia";
            if (c == 3) return "5 mrugnięć";
            if (c == 4) return "6 mrugnięć";
            if (c == 5) return "7 mrugnięć";
            return String.format("0x%02X", raw);
        }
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
        if (ObdService.DATA.connected && !ObdService.DATA.batCheckBusy) {
            startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
        }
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
        // Trigger immediate scan when opening DTC dialog
        if (ObdService.DATA.connected && !ObdService.DATA.dtcBusy) {
            startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_SCAN_DTC));
        }

        dtcDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Diagnostyka OBD-II (DTC)")
            .setMessage(buildDtcText())
            .setPositiveButton("Skanuj ponownie", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    startObdService(new Intent(MainActivity.this, ObdService.class).setAction(ObdService.ACTION_SCAN_DTC));
                    onDtcButtonClick();
                }
            })
            .setNeutralButton("WYCZYŚĆ BŁĘDY", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    confirmClearDtc();
                }
            })
            .setNegativeButton("Zamknij", null)
            .create();
        dtcDialog.show();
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
        Toast.makeText(this, "Ustawiam szerokość panelu: " + px + " px...", Toast.LENGTH_SHORT).show();
        String cmd = "sed -i 's/HUD_W=.*/HUD_W=" + px + "/' /data/local/tmp/autoha.sh 2>/dev/null; "
            + "am stack resize-docked-stack 0 0 " + px + " 720 0 0 " + px + " 720";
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
        tripDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Podsumowanie trasy")
            .setMessage(buildTripText())
            .setNeutralButton("Zeruj trasę", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    ObdService.DATA.resetTrip();
                    Toast.makeText(MainActivity.this, "Statystyki trasy wyzerowane", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Zamknij", null)
            .create();
        tripDialog.show();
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
        tempsDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Szczegółowe temperatury")
            .setMessage(buildTempsText())
            .setNegativeButton("Zamknij", null)
            .create();
        tempsDialog.show();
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
