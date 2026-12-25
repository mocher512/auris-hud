package pl.bartek.aurishud;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Floating vertical pill for the head unit, drawn over every app:
 *   upper half "HUD"  - tap: restore the HUD + Android Auto split (autoha.sh),
 *                       hold: next display mode (AUTO -> DZIEN -> NOC), same files/commands as the old round bubble
 *   lower half camera - tap: open / close the reverse camera preview window
 * Drag it anywhere; the position is remembered.
 */
public final class HudPill extends View {
    private static final String TAG = "AurisPill";
    private static final int W = 78, H = 156;
    private static final String[] MODE_FILE = {"auto", "day", "night"};
    private static final String[] MODE_LABEL = {"AUTO", "DZIEŃ", "NOC"};
    private static final int[] MODE_COLOR = {0xFF3DEB7A, 0xFFFFC53D, 0xFF5AA9FF};
    private static final String ENSURE_LED_KEEP =
        "P=$(cat /data/local/tmp/led_keep.pid 2>/dev/null); "
        + "if [ -z \"$P\" ] || [ ! -d \"/proc/$P\" ]; then "
        + "nohup /system/bin/sh /data/local/tmp/led_keep.sh </dev/null >/dev/null 2>&1 & fi; ";

    private static final String[] MODE_CMD = {
        // rw.out.dark + OUT_DARK broadcasts switch Android Auto (ZLINK) day/night;
        // also apply screen_brightness immediately so day/night brightness works even if led_keep.sh wasn't running yet.
        // Never touch `cmd uimode night`: it does not darken AA and breaks K2401 com.android.settings (white-on-white).
        "echo auto > /data/local/tmp/display_mode; S=$(cat /sys/class/switch/ill_det_switch/state 2>/dev/null); "
            + "if [ \"$S\" = 1 ]; then am broadcast -a com.zjinnova.zlink.action.OUT_DARK_START >/dev/null; setprop rw.out.dark 1; "
            + "B=$(cat /data/local/tmp/bright_auto1 2>/dev/null); [ -z \"$B\" ] && B=75; "
            + "else am broadcast -a com.zjinnova.zlink.action.OUT_DARK_STOP >/dev/null; setprop rw.out.dark 0; "
            + "B=$(cat /data/local/tmp/bright_auto0 2>/dev/null); [ -z \"$B\" ] && B=255; fi; "
            + "settings put system screen_brightness \"$B\" 2>/dev/null; " + ENSURE_LED_KEEP,
        "echo day > /data/local/tmp/display_mode; am broadcast -a com.zjinnova.zlink.action.OUT_DARK_STOP >/dev/null; setprop rw.out.dark 0; "
            + "B=$(cat /data/local/tmp/bright_day 2>/dev/null); [ -z \"$B\" ] && B=255; "
            + "settings put system screen_brightness \"$B\" 2>/dev/null; " + ENSURE_LED_KEEP,
        "echo night > /data/local/tmp/display_mode; am broadcast -a com.zjinnova.zlink.action.OUT_DARK_START >/dev/null; setprop rw.out.dark 1; "
            + "B=$(cat /data/local/tmp/bright_night 2>/dev/null); [ -z \"$B\" ] && B=75; "
            + "settings put system screen_brightness \"$B\" 2>/dev/null; " + ENSURE_LED_KEEP};

    private static HudPill instance;
    private static View handle;
    private static WindowManager wm;
    private static WindowManager.LayoutParams lp;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SharedPreferences sp;
    private int mode;
    private float downX, downY;
    private int startX, startY;
    private boolean moved, longFired, downTop;
    private int flash;   // 1 = upper half pressed, 2 = lower half pressed
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            longFired = true;
            if (!downTop) {   // hold on the camera half: big preview over the whole right part of the screen
                Log.i(TAG, "hold camera - big preview");
                CamOverlay.show(getContext(), 205, 0, 1075, 720, 0);
                flash = 0;
                invalidate();
                return;
            }
            mode = (mode + 1) % 3;
            sp.edit().putInt("pill_mode", mode).apply();
            LocalAdb.runShellAsync(MODE_CMD[mode], null);
            Log.i(TAG, "display mode -> " + MODE_FILE[mode]);
            invalidate();
        }
    };

    private HudPill(Context c) {
        super(c);
        sp = c.getSharedPreferences("pill", Context.MODE_PRIVATE);
        mode = sp.getInt("pill_mode", 0);
    }

    /** Shows the pill on the K2401 head unit when overlay permission is granted. */
    public static void show(Context ctx) {
        if (instance != null) return;
        if (!new java.io.File("/data/local/tmp/autoha.sh").exists()) return;
        Context app = ctx.getApplicationContext();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(app)) {
            Log.i(TAG, "no overlay permission - pill not shown");
            return;
        }
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            HudPill v = new HudPill(app);
            lp = new WindowManager.LayoutParams(W, H,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = v.sp.getInt("pill_x", 1190);
            lp.y = v.sp.getInt("pill_y", 250);
            wm.addView(v, lp);
            instance = v;
            syncSystemBarForMode(app);
            // Ensure led_keep.sh (physical button LEDs + day/night brightness memory) is running even in floating mode
            LocalAdb.runShellAsync(ENSURE_LED_KEEP, null);
            // Read saved display_mode AND actively enforce it immediately + 6s later (after ZLINK boots)
            final String enforceSavedModeCmd =
                "M=$(cat /data/local/tmp/display_mode 2>/dev/null); "
                + "am broadcast -n pl.bartek.aurishud/.ConsoleReceiver -a pl.bartek.aurishud.PILL --es mode \"$M\" >/dev/null; "
                + "if [ \"$M\" = \"day\" ]; then am broadcast -a com.zjinnova.zlink.action.OUT_DARK_STOP >/dev/null; setprop rw.out.dark 0; "
                + "B=$(cat /data/local/tmp/bright_day 2>/dev/null); [ -z \"$B\" ] && B=255; "
                + "elif [ \"$M\" = \"night\" ]; then am broadcast -a com.zjinnova.zlink.action.OUT_DARK_START >/dev/null; setprop rw.out.dark 1; "
                + "B=$(cat /data/local/tmp/bright_night 2>/dev/null); [ -z \"$B\" ] && B=75; "
                + "else S=$(cat /sys/class/switch/ill_det_switch/state 2>/dev/null); "
                + "if [ \"$S\" = 1 ]; then am broadcast -a com.zjinnova.zlink.action.OUT_DARK_START >/dev/null; setprop rw.out.dark 1; "
                + "B=$(cat /data/local/tmp/bright_auto1 2>/dev/null); [ -z \"$B\" ] && B=75; "
                + "else am broadcast -a com.zjinnova.zlink.action.OUT_DARK_STOP >/dev/null; setprop rw.out.dark 0; "
                + "B=$(cat /data/local/tmp/bright_auto0 2>/dev/null); [ -z \"$B\" ] && B=255; fi; fi; "
                + "settings put system screen_brightness \"$B\" 2>/dev/null";
            LocalAdb.runShellAsync(enforceSavedModeCmd, null);
            syncBrightnessPrefs();
            v.postDelayed(new Runnable() {
                @Override public void run() {
                    if (instance != null) {
                        LocalAdb.runShellAsync(enforceSavedModeCmd, null);
                        syncBrightnessPrefs();
                    }
                }
            }, 6000L);
            Log.i(TAG, "pill shown at " + lp.x + "," + lp.y);
        } catch (Exception e) {
            Log.e(TAG, "pill failed", e);
            instance = null;
        }
    }

    /**
     * Ties the factory radio bar vs our custom top grip handle to the HUD mode:
     * - Floating mode: restores factory bar (wm overscan 0,0,0,0) and hides our custom grip handle.
     * - Split-screen mode: hides factory bar (wm overscan 0,0,-48,0) and shows our custom grip handle.
     */
    public static void syncSystemBarForMode(Context ctx) {
        if (!new java.io.File("/data/local/tmp/autoha.sh").exists()) return;
        Context app = ctx.getApplicationContext();
        boolean useFactory = (HudSlots.systemBarMode == 1)
            || (HudSlots.systemBarMode == 0 && HudSlots.floatingEnabled);
        if (useFactory) {
            if (handle != null && wm != null) {
                try { wm.removeView(handle); } catch (Exception ignored) {}
                handle = null;
            }
            LocalAdb.runShellAsync("wm overscan 0,0,0,0", null);
        } else {
            if (handle == null && wm != null) showHandle(app);
            LocalAdb.runShellAsync("wm overscan 0,0,-48,0", null);
        }
    }

    /**
     * Small grip at the top centre of the screen: touching it opens the quick settings / notifications
     * (the status bar itself is hidden on this radio). Replaces the strip of the old round bubble app.
     */
    private static void showHandle(Context app) {
        try {
            final long[] last = {0};
            View v = new View(app) {
                final Paint hp = new Paint(Paint.ANTI_ALIAS_FLAG);
                final RectF hr = new RectF();
                @Override protected void onDraw(Canvas c) {
                    hp.setColor(0x99B0B8C0);
                    hr.set(getWidth() / 2f - 36, 5, getWidth() / 2f + 36, 9);
                    c.drawRoundRect(hr, 2, 2, hp);
                }
                @Override public boolean onTouchEvent(MotionEvent e) {
                    long now = System.currentTimeMillis();
                    if (e.getAction() == MotionEvent.ACTION_DOWN && now - last[0] > 650) {
                        last[0] = now;
                        LocalAdb.runShellAsync("cmd statusbar expand-settings", null);
                    }
                    return true;
                }
            };
            WindowManager.LayoutParams hl = new WindowManager.LayoutParams(200, 20,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
            hl.gravity = Gravity.TOP | Gravity.LEFT;
            hl.x = 540;
            hl.y = 0;
            wm.addView(v, hl);
            handle = v;
        } catch (Exception e) {
            Log.e(TAG, "handle failed", e);
        }
    }

    public static void hide() {
        HudPill v = instance;
        instance = null;
        if (v != null) try { wm.removeView(v); } catch (Exception ignored) {}
        View hv = handle;
        handle = null;
        if (hv != null) try { wm.removeView(hv); } catch (Exception ignored) {}
    }

    /** Pushes auto/manual brightness memory mode & fixed Day/Night values to K2401 (/data/local/tmp/bright_*). */
    public static void syncBrightnessPrefs() {
        if (HudSlots.radioAutoBrightMem) {
            LocalAdb.runShellAsync("echo 0 > /data/local/tmp/bright_lock", null);
            return;
        }
        int d = Math.max(60, Math.min(255, HudSlots.radioBrightDay));
        int n = Math.max(60, Math.min(255, HudSlots.radioBrightNight));
        String cmd = "echo 1 > /data/local/tmp/bright_lock; "
            + "echo " + d + " > /data/local/tmp/bright_day; "
            + "echo " + d + " > /data/local/tmp/bright_auto0; "
            + "echo " + n + " > /data/local/tmp/bright_night; "
            + "echo " + n + " > /data/local/tmp/bright_auto1; "
            + "M=$(cat /data/local/tmp/display_mode 2>/dev/null); "
            + "S=$(cat /sys/class/switch/ill_det_switch/state 2>/dev/null); "
            + "if [ \"$M\" = \"night\" ] || { [ \"$M\" != \"day\" ] && [ \"$S\" = \"1\" ]; }; then "
            + "settings put system screen_brightness " + n + "; "
            + "else settings put system screen_brightness " + d + "; fi";
        LocalAdb.runShellAsync(cmd, null);
    }

    /** Called with the content of /data/local/tmp/display_mode. */
    public static void syncMode(String m) {
        HudPill v = instance;
        if (v == null || m == null) return;
        for (int i = 0; i < 3; i++) if (MODE_FILE[i].equals(m.trim())) { v.mode = i; v.invalidate(); }
    }

    public static void refresh() { if (instance != null) instance.postInvalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), ht = getHeight(), mid = ht / 2f;
        int col = MODE_COLOR[mode];
        // body
        r.set(3, 3, w - 3, ht - 3);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF0101418);
        c.drawRoundRect(r, w / 2f, w / 2f, p);
        if (flash != 0) {
            c.save();
            if (flash == 1) c.clipRect(0, 0, w, mid); else c.clipRect(0, mid, w, ht);
            p.setColor(0x33FFFFFF);
            c.drawRoundRect(r, w / 2f, w / 2f, p);
            c.restore();
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(col);
        c.drawRoundRect(r, w / 2f, w / 2f, p);
        p.setStrokeWidth(2);
        p.setColor(0x55FFFFFF);
        c.drawLine(14, mid, w - 14, mid, p);
        // upper half: HUD + mode
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setColor(0xFFFFFFFF);
        p.setTextSize(25);
        c.drawText("HUD", w / 2f, mid - 30, p);
        p.setColor(col);
        p.setTextSize(13);
        c.drawText(MODE_LABEL[mode], w / 2f, mid - 12, p);
        // lower half: camera pictogram (green while the preview is open)
        boolean on = CamOverlay.isShown();
        int cc = on ? 0xFF3DEB7A : 0xFFFFFFFF;
        float cx = w / 2f, cy = mid + 36;
        p.setColor(cc);
        r.set(cx - 21, cy - 13, cx + 21, cy + 15);
        c.drawRoundRect(r, 6, 6, p);
        r.set(cx - 9, cy - 19, cx + 9, cy - 11);
        c.drawRoundRect(r, 3, 3, p);
        p.setColor(0xFF101418);
        c.drawCircle(cx, cy + 1, 9.5f, p);
        p.setColor(cc);
        c.drawCircle(cx, cy + 1, 5f, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX(); downY = e.getRawY();
                startX = lp.x; startY = lp.y;
                moved = false; longFired = false;
                downTop = e.getY() < getHeight() / 2f;
                flash = downTop ? 1 : 2;
                h.postDelayed(longPress, 600);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                if (!moved && Math.abs(dx) < 14 && Math.abs(dy) < 14) return true;
                moved = true;
                h.removeCallbacks(longPress);
                lp.x = Math.max(0, Math.min(1280 - W, startX + (int) dx));
                lp.y = Math.max(0, Math.min(720 - H, startY + (int) dy));
                try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(longPress);
                flash = 0;
                if (moved) {
                    sp.edit().putInt("pill_x", lp.x).putInt("pill_y", lp.y).apply();
                } else if (!longFired && e.getAction() == MotionEvent.ACTION_UP) {
                    if (downTop) {
                        if (HudSlots.floatingEnabled) {
                            Log.i(TAG, "tap HUD - toggle floating HUD");
                            HudOverlay.toggleVisible(getContext());
                        } else {
                            Log.i(TAG, "tap HUD - restoring the split");
                            LocalAdb.runShellAsync("trap '' HUP; setsid /system/bin/sh /data/local/tmp/autoha.sh </dev/null >/dev/null 2>&1 & sleep 1", null);
                        }
                    } else if (CamOverlay.isShown()) {
                        CamOverlay.hide("pill");
                    } else if (HudSlots.floatingEnabled && HudOverlay.isActive()) {
                        HudOverlay.toggleDockedCamera(getContext());
                    } else {
                        CamOverlay.show(getContext(), 216, 446, 521, 208, 0);
                    }
                }
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }
}
