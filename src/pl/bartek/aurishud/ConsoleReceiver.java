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

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_RAW.equals(intent.getAction())) return;
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null || cmd.trim().isEmpty()) return;
        ObdService.RAW_QUEUE.add(cmd.trim());
        Log.i("AurisRAW", "queued: " + cmd.trim() + (ObdService.DATA.connected ? "" : "  (ELM not connected yet - will run after connect)"));
    }
}
