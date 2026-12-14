package pl.bartek.aurishud;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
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
 * Draggable, scalable floating compact v4 HUD overlay (TYPE_APPLICATION_OVERLAY).
 * Works on BOTH the K2401 car head unit (over fullscreen Android Auto, no split-screen/ADB needed!)
 * and on Android phones (over Google Maps / Waze / Yanosik).
 */
public final class HudOverlay extends View {
    private static final String TAG = "AurisFloat";
    private static final String PREFS = "hud_overlay_v4";

    private static HudOverlay instance;
    private static WindowManager wm;
    private static WindowManager.LayoutParams lp;

    private final HudV3 v3 = new HudV3();
    private final android.graphics.Paint gripPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SharedPreferences sp;
    private int lastSig = 0;
    private long lastDrawMs = 0L;

    private float downX, downY;
    private int startX, startY, startW, startH;
    private boolean moved, resizing;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (instance != HudOverlay.this) return;
            long now = System.currentTimeMillis();
            int sig = MainActivity.hudSignature(ObdService.DATA) ^ (HudSlots.rpmSource * 7)
                ^ (HudSlots.pwrSource * 31) ^ (HudSlots.fuelSource * 131) ^ (HudSlots.tempSource * 521);
            if (sig != lastSig || (now - lastDrawMs) >= 500L) {
                lastSig = sig;
                lastDrawMs = now;
                invalidate();
            }
            h.postDelayed(this, 180);
        }
    };

    private HudOverlay(Context c) {
        super(c);
        sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isActive() {
        return instance != null;
    }

    public static int getScalePct(Context ctx) {
        SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return Math.max(60, Math.min(180, p.getInt("scale_pct", 100)));
    }

    public static void setScalePct(Context ctx, int pct) {
        pct = Math.max(60, Math.min(180, pct));
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("scale_pct", pct).apply();
        if (instance != null && wm != null && lp != null) {
            int[] sz = computeSizePx(ctx, pct);
            lp.width = sz[0];
            lp.height = sz[1];
            try { wm.updateViewLayout(instance, lp); } catch (Exception ignored) {}
            instance.invalidate();
        }
    }

    private static int[] computeSizePx(Context ctx, int pct) {
        // On K2401 (1280x720, density ~1.0): 100% = 195x330 px.
        // On phones (high density): scale gently with density (~0.62 * density) so 100% is ~185dp wide.
        float d = ctx.getResources().getDisplayMetrics().density;
        float baseScale = d <= 1.25f ? 1.0f : (d * 0.62f);
        float f = baseScale * (pct / 100f);
        return new int[] {
            Math.round(HudV3.COMPACT_W * f),
            Math.round(HudV3.COMPACT_H * f)
        };
    }

    public static boolean show(Context ctx) {
        if (instance != null) return true;
        Context app = ctx.getApplicationContext();
        HudSlots.load(app);
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(app)) {
            Log.i(TAG, "no overlay permission");
            return false;
        }
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            HudOverlay v = new HudOverlay(app);
            int[] sz = computeSizePx(app, getScalePct(app));
            lp = new WindowManager.LayoutParams(
                sz[0], sz[1],
                Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = v.sp.getInt("x", 12);
            lp.y = v.sp.getInt("y", 40);
            wm.addView(v, lp);
            instance = v;
            v.h.post(v.ticker);
            Log.i(TAG, "floating HUD shown " + sz[0] + "x" + sz[1] + " at " + lp.x + "," + lp.y);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "floating HUD failed", e);
            instance = null;
            return false;
        }
    }

    public static void hide() {
        HudOverlay v = instance;
        instance = null;
        if (v != null) {
            v.h.removeCallbacks(v.ticker);
            try { if (wm != null) wm.removeView(v); } catch (Exception ignored) {}
            Log.i(TAG, "floating HUD hidden");
        }
    }

    public static void forceRedraw() {
        HudOverlay v = instance;
        if (v != null) v.postInvalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        v3.drawCompact(c, w, h, ObdService.DATA, true);
        // Subtle diagonal resize grip lines in the bottom-right corner
        gripPaint.setColor(resizing ? 0xFF38BDF8 : 0x8894A3B8);
        gripPaint.setStrokeWidth(Math.max(2f, w * 0.012f));
        gripPaint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        float g1 = Math.max(8f, w * 0.055f), g2 = Math.max(15f, w * 0.105f);
        c.drawLine(w - g1, h - 4f, w - 4f, h - g1, gripPaint);
        c.drawLine(w - g2, h - 4f, w - 4f, h - g2, gripPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX();
                downY = e.getRawY();
                startX = lp.x;
                startY = lp.y;
                startW = lp.width;
                startH = lp.height;
                moved = false;
                float corner = Math.max(28f, getWidth() * 0.18f);
                resizing = (e.getX() >= getWidth() - corner && e.getY() >= getHeight() - corner);
                if (resizing) invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                int dx = (int) (e.getRawX() - downX);
                int dy = (int) (e.getRawY() - downY);
                if (!moved && (Math.abs(dx) > 10 || Math.abs(dy) > 10)) moved = true;
                if (moved) {
                    if (resizing) {
                        int[] base = computeSizePx(getContext(), 100);
                        int newW = Math.max(Math.round(base[0] * 0.60f), Math.min(Math.round(base[0] * 1.80f), startW + dx));
                        int newH = Math.round(newW * (HudV3.COMPACT_H / HudV3.COMPACT_W));
                        lp.width = newW;
                        lp.height = newH;
                        try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
                        invalidate();
                    } else {
                        lp.x = startX + dx;
                        lp.y = startY + dy;
                        try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (resizing) {
                    resizing = false;
                    int[] base = computeSizePx(getContext(), 100);
                    int pct = Math.max(60, Math.min(180, Math.round(100f * lp.width / Math.max(1, base[0]))));
                    sp.edit().putInt("scale_pct", pct).apply();
                    invalidate();
                    return true;
                }
                if (moved) {
                    sp.edit().putInt("x", lp.x).putInt("y", lp.y).apply();
                    return true;
                }
                handleTap(e.getX(), e.getY());
                return true;
            default:
                return false;
        }
    }

    private void handleTap(float x, float y) {
        Context app = getContext().getApplicationContext();
        if (v3.hitLog.contains(x, y)) {
            Intent i = new Intent(app, ObdService.class);
            i.setAction(ObdService.ACTION_TOGGLE_LOG);
            try { app.startService(i); } catch (Exception ignored) {}
            postInvalidate();
            return;
        }
        if (v3.hitFan.contains(x, y)) {
            int cur = ObdService.DATA.hvFanManual;
            int next = (cur == -1) ? -2 : (cur == -2 ? 3 : (cur == 3 ? 6 : -1));
            Intent i = new Intent(app, ObdService.class);
            i.setAction(ObdService.ACTION_SET_FAN);
            i.putExtra(ObdService.EXTRA_FAN, next);
            try { app.startService(i); } catch (Exception ignored) {}
            postInvalidate();
            return;
        }
        String popup = null;
        if (v3.hitTemps.contains(x, y)) popup = "temps";
        else if (v3.hitFuel.contains(x, y)) popup = "fuel";
        else if (v3.hitRpm.contains(x, y) || v3.hitPower.contains(x, y)) popup = "ecvt";
        else if (v3.hitOpt.contains(x, y)) popup = "options";
        else if (v3.hitDtc.contains(x, y)) popup = "dtc";
        else if (v3.hitTop.contains(x, y)) popup = "bt";
        if (popup != null) {
            Intent mi = new Intent(app, MainActivity.class);
            mi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            mi.putExtra(MainActivity.EXTRA_POPUP, popup);
            try { app.startActivity(mi); } catch (Exception ignored) {}
        }
    }
}
