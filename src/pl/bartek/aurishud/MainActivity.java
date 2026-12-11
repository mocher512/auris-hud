package pl.bartek.aurishud;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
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

        new AlertDialog.Builder(this)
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
        String[] items = {
            "🔋 Test baterii HV (14 bloków, ΔV, mΩ)",
            "🔊 Wsteczny (R): 1 krótki pik (7C0)",
            "🔊 Wsteczny (R): Ciągły pisk — fabryczny",
            "🔕 Pasy: wyłącz piszczyk (7C0)",
            "🔔 Pasy: włącz piszczyk — fabryczny",
            "❄ Test odczytu klimy A/C (7C4)",
            "🔌 Adapter OBD-II (Bluetooth)"
        };
        new AlertDialog.Builder(this)
            .setTitle("Opcje i komfort (Toyota Auris)")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) {
                        openBatteryDialog();
                    } else if (which == 1) {
                        sendCustomCmd("REV_SINGLE", "Bieg wsteczny (R) → 1 pik");
                    } else if (which == 2) {
                        sendCustomCmd("REV_CONT", "Bieg wsteczny (R) → ciągły pisk");
                    } else if (which == 3) {
                        sendCustomCmd("BELT_OFF", "Piszczyk pasów → WYŁ");
                    } else if (which == 4) {
                        sendCustomCmd("BELT_ON", "Piszczyk pasów → WŁ");
                    } else if (which == 5) {
                        sendCustomCmd("AC_PROBE", "Sonda klimatyzacji (7C4)");
                    } else if (which == 6) {
                        onBtButtonClick();
                    }
                }
            })
            .setNegativeButton("Zamknij", null)
            .show();
    }

    private void openBatteryDialog() {
        if (ObdService.DATA.connected && !ObdService.DATA.batCheckBusy) {
            startObdService(new Intent(this, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK));
        }
        batDialog = new AlertDialog.Builder(this)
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
        sb.append(String.format("SOC: %.1f%% · %.1f V · %+.1f A\n\n", d.socPct, d.hvVoltageV, d.hvCurrentA));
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

    private void sendCustomCmd(String code, String title) {
        if (!ObdService.DATA.connected) {
            Toast.makeText(this, "Brak połączenia z OBD-II (auto musi być w READY)", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, ObdService.class);
        i.setAction(ObdService.ACTION_CUSTOM_CMD);
        i.putExtra(ObdService.EXTRA_CUSTOM, code);
        startObdService(i);
        customDialog = new AlertDialog.Builder(this)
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

        dtcDialog = new AlertDialog.Builder(this)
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
        new AlertDialog.Builder(this)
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
        new AlertDialog.Builder(this)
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
}
