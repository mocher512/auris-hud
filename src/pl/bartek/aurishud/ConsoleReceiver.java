package pl.bartek.aurishud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * ADB-only diagnostic console. Protected by android.permission.DUMP (held by the adb shell,
 * not grantable to normal apps). Usage:
 *   adb shell am broadcast -n pl.bartek.aurishud/.ConsoleReceiver -a pl.bartek.aurishud.RAW --es cmd "ATI;0100"
 * Replies are logged to logcat with tag AurisRAW.
 */
public class ConsoleReceiver extends BroadcastReceiver {
    public static final String ACTION_RAW = "pl.bartek.aurishud.RAW";
    /** Offscreen HUD render: --ei w 285 --ei h 720 --ei state N (0 = live data, 1..8 = demo states). PNGs go to the app's external files dir. */
    public static final String ACTION_SNAP = "pl.bartek.aurishud.SNAP";

    private static void snap(Context context, Intent intent) {
        int w = intent.getIntExtra("w", 285), h = intent.getIntExtra("h", 720), state = intent.getIntExtra("state", 0);
        try {
            android.graphics.Bitmap bm = HudView.renderSnapshot(context.getApplicationContext(), w, h,
                state == 0 ? ObdService.DATA : HudV3.demo(state));
            java.io.File f = new java.io.File(context.getExternalFilesDir(null), "snap_" + state + "_" + w + "x" + h + ".png");
            java.io.FileOutputStream os = new java.io.FileOutputStream(f);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            os.close();
            Log.i("AurisSNAP", "saved " + f.getAbsolutePath());
        } catch (Exception e) {
            Log.e("AurisSNAP", "snapshot failed", e);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_SNAP.equals(intent.getAction())) {
            snap(context, intent);
            return;
        }
        if (intent != null && "pl.bartek.aurishud.PILL".equals(intent.getAction())) {
            HudPill.syncMode(intent.getStringExtra("mode"));
            return;
        }
        if (intent != null && "pl.bartek.aurishud.CAM".equals(intent.getAction())) {
            if (intent.getIntExtra("on", 1) == 0) CamOverlay.hide("console");
            else { CamOverlay.prefW = intent.getIntExtra("pw", 960); CamOverlay.prefH = intent.getIntExtra("ph", 240); }
            if (intent.getIntExtra("on", 1) != 0) CamOverlay.show(context, intent.getIntExtra("x", 216), intent.getIntExtra("y", 446),
                intent.getIntExtra("w", 521), intent.getIntExtra("h", 208), intent.getIntExtra("sec", 20));
            return;
        }
        if (intent == null || !ACTION_RAW.equals(intent.getAction())) return;
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null || cmd.trim().isEmpty()) return;
        ObdService.RAW_QUEUE.add(cmd.trim());
        Log.i("AurisRAW", "queued: " + cmd.trim() + (ObdService.DATA.connected ? "" : "  (ELM not connected yet - will run after connect)"));
    }
}
