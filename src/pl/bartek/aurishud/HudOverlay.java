package pl.bartek.aurishud;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Draggable, full-range scalable floating compact v4 HUD overlay (TYPE_APPLICATION_OVERLAY).
 * Features:
 *   - Drag anywhere to move (saved in SharedPreferences)
 *   - Drag bottom-right corner grip to resize freely from compact up to full screen height/width
 *   - Double-tap on the upper band/coach area to toggle instant full-height <-> user-saved size
 *   - Automatically hides while a popup/options dialog is open in MainActivity, then reappears
 */
public final class HudOverlay extends View {
    private static final String TAG = "AurisFloat";
    private static final String PREFS = "hud_overlay_v4";

    private static HudOverlay instance;
    private static WindowManager wm;
    private static WindowManager.LayoutParams lp;

    private final HudV3 v3 = new HudV3();
    private final Paint gripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SharedPreferences sp;
    private int lastSig = 0;
    private long lastDrawMs = 0L;

    private float downX, downY;
    private int startX, startY, startW, startH;
    private boolean moved, resizing;

    // Dual independent floating profiles (0 = Profile A, 1 = Profile B), toggled by double-tap
    private int activeProfile = 0;
    private long lastTapMs = 0L;
    private float lastTapX = 0f, lastTapY = 0f;
    private Runnable pendingSingleTap = null;
    private boolean longPressFired = false;
    private boolean longPressCabin = false;
    private final Runnable longPressRunnable = new Runnable() {
        @Override public void run() {
            if (moved || resizing) return;
            longPressFired = true;
            if (pendingSingleTap != null) {
                h.removeCallbacks(pendingSingleTap);
                pendingSingleTap = null;
            }
            Context app = getContext().getApplicationContext();
            if (longPressCabin) {
                HudSlots.acEcoEnabled = !HudSlots.acEcoEnabled;
                HudSlots.save(app);
                android.widget.Toast.makeText(app,
                    HudSlots.acEcoEnabled ? "Eco A/C: WŁĄCZONE" : "Eco A/C: WYŁĄCZONE",
                    android.widget.Toast.LENGTH_SHORT).show();
                postInvalidate();
                return;
            }
            HudOptions.show(app, new Runnable() {
                @Override public void run() { postInvalidate(); }
            });
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (instance != HudOverlay.this) return;
            if (getVisibility() == View.VISIBLE) {
                long now = System.currentTimeMillis();
                int sig = MainActivity.hudSignature(ObdService.DATA) ^ (HudSlots.rpmSource * 7)
                    ^ (HudSlots.pwrSource * 31) ^ (HudSlots.fuelSource * 131) ^ (HudSlots.tempSource * 521)
                    ^ (HudSlots.oledProtect ? 1021 : 0);
                long minInterval = HudSlots.oledProtect ? 320L : 500L;
                if (sig != lastSig || (now - lastDrawMs) >= minInterval) {
                    lastSig = sig;
                    lastDrawMs = now;
                    invalidate();
                }
                if (ObdService.DATA.refuelPending && !HudPopups.isShowing()) {
                    HudPopups.showRefuelConfirm(getContext().getApplicationContext(), new Runnable() {
                        @Override public void run() { postInvalidate(); }
                    });
                }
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

    public static boolean isVisibleNow() {
        return instance != null && instance.getVisibility() == View.VISIBLE;
    }

    /** Returns {x, y, width, height} of the floating HUD overlay in screen pixels, or null if inactive. */
    public static int[] getBounds() {
        if (instance == null || lp == null) return null;
        return new int[] { lp.x, lp.y, lp.width, lp.height };
    }

    /** Temporarily hides/restores the floating window while MainActivity popups/options are open. */
    public static void setTemporarilyHidden(boolean hidden) {
        final HudOverlay v = instance;
        if (v == null) return;
        v.h.post(new Runnable() {
            @Override public void run() {
                v.setVisibility(hidden ? View.GONE : View.VISIBLE);
                CamOverlay.setDockedVisibility(!hidden);
                if (!hidden) v.invalidate();
            }
        });
    }

    /** Computes the 4:3 docked camera rectangle beside (portrait) or below (landscape) the floating HUD. */
    private static int[] computeDockedCamRect(Context ctx) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int gap = Math.max(4, Math.round(6 * dm.density));
        int cw, ch, cx, cy;
        if (HudSlots.floatingLandscape) {
            cw = lp.width;
            ch = Math.round(cw * 0.75f);
            if (ch > dm.heightPixels - lp.height - gap) {
                ch = Math.max(90, dm.heightPixels - lp.height - gap);
                cw = Math.round(ch * (4f / 3f));
            }
            cx = lp.x + (lp.width - cw) / 2;
            cy = lp.y + lp.height + gap;
            if (cy + ch > dm.heightPixels && lp.y - ch - gap >= 0) {
                cy = lp.y - ch - gap;
            }
        } else {
            ch = lp.height;
            cw = Math.round(ch * (4f / 3f));
            if (cw > dm.widthPixels - lp.width - gap) {
                cw = Math.max(120, dm.widthPixels - lp.width - gap);
                ch = Math.round(cw * 0.75f);
            }
            cx = lp.x + lp.width + gap;
            cy = lp.y + (lp.height - ch) / 2;
            if (cx + cw > dm.widthPixels && lp.x - cw - gap >= 0) {
                cx = lp.x - cw - gap;
            }
        }
        cx = Math.max(0, Math.min(cx, Math.max(0, dm.widthPixels - cw)));
        cy = Math.max(0, Math.min(cy, Math.max(0, dm.heightPixels - ch)));
        return new int[]{cx, cy, cw, ch};
    }

    public static void toggleDockedCamera(Context ctx) {
        if (CamOverlay.isShown()) {
            CamOverlay.hide("toggle");
            return;
        }
        if (instance == null || lp == null) {
            CamOverlay.show(ctx, 216, 446, 521, 208, 0);
            return;
        }
        int[] r = computeDockedCamRect(ctx.getApplicationContext());
        CamOverlay.showDocked(ctx, r[0], r[1], r[2], r[3]);
    }

    private static void syncDockedCamera(Context ctx) {
        if (!CamOverlay.isDocked() || instance == null || lp == null) return;
        int[] r = computeDockedCamRect(ctx.getApplicationContext());
        CamOverlay.updateDockedBounds(r[0], r[1], r[2], r[3]);
    }

    /** Toggles visibility (minimize / restore on top in last position & size). */
    public static void toggleVisible(Context ctx) {
        if (instance == null) {
            show(ctx);
        } else {
            boolean showNow = (instance.getVisibility() != View.VISIBLE);
            setTemporarilyHidden(!showNow);
        }
    }

    private static float aspectRatioFor(boolean landscape, boolean hideBtns) {
        if (landscape) {
            return hideBtns ? (336f / 175f) : (390f / 175f);
        }
        return hideBtns ? (HudV3.COMPACT_W / (HudV3.COMPACT_H - 48f)) : (HudV3.COMPACT_W / HudV3.COMPACT_H);
    }

    private static float aspectRatioFor(boolean landscape) {
        return aspectRatioFor(landscape, HudSlots.floatingHideButtons);
    }

    private static float aspectRatio() {
        return aspectRatioFor(HudSlots.floatingLandscape);
    }

    private static int maxWidthPxFor(Context ctx, boolean landscape) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int maxByW = dm.widthPixels;
        int maxByH = Math.round(dm.heightPixels * aspectRatioFor(landscape));
        return Math.max(160, Math.min(maxByW, maxByH));
    }

    private static int maxWidthPx(Context ctx) {
        return maxWidthPxFor(ctx, HudSlots.floatingLandscape);
    }

    private static int minWidthPxFor(Context ctx, boolean landscape) {
        float d = ctx.getResources().getDisplayMetrics().density;
        if (landscape) {
            return Math.max(220, Math.round(210f * Math.min(d, 2.0f)));
        }
        return Math.max(120, Math.round(115f * Math.min(d, 2.0f)));
    }

    private static int minWidthPx(Context ctx) {
        return minWidthPxFor(ctx, HudSlots.floatingLandscape);
    }

    private static int defaultWidthPxFor(Context ctx, boolean landscape) {
        float d = ctx.getResources().getDisplayMetrics().density;
        if (landscape) {
            float baseScale = d <= 1.25f ? 1.0f : (d * 0.55f);
            return Math.min(maxWidthPxFor(ctx, true), Math.round(390f * baseScale));
        }
        float baseScale = d <= 1.25f ? 1.0f : (d * 0.65f);
        return Math.min(maxWidthPxFor(ctx, false), Math.round(HudV3.COMPACT_W * baseScale));
    }

    private static int defaultWidthPx(Context ctx) {
        return defaultWidthPxFor(ctx, HudSlots.floatingLandscape);
    }

    private static String pKey(int prof, String field) {
        return "p" + prof + "_" + field;
    }

    private static boolean loadProfileLand(SharedPreferences p, int prof) {
        if (p.contains(pKey(prof, "land"))) {
            return p.getBoolean(pKey(prof, "land"), prof == 0 && HudSlots.floatingLandscape);
        }
        return prof == 0 && HudSlots.floatingLandscape;
    }

    private static boolean loadProfileNoBtn(SharedPreferences p, int prof) {
        return p.getBoolean(pKey(prof, "nobtn"), false);
    }

    private static int loadProfileW(Context ctx, SharedPreferences p, int prof, boolean land) {
        int defW;
        if (prof == 1 && !p.contains(pKey(1, "w"))) {
            // Profile B defaults to full-height portrait for instant big view!
            defW = maxWidthPxFor(ctx, land);
        } else {
            int legacyW = p.getInt(land ? "w_px_land" : "w_px", defaultWidthPxFor(ctx, land));
            defW = (prof == 0) ? legacyW : defaultWidthPxFor(ctx, land);
        }
        int w = p.getInt(pKey(prof, "w"), defW);
        return Math.max(minWidthPxFor(ctx, land), Math.min(maxWidthPxFor(ctx, land), w));
    }

    private static int loadProfileX(Context ctx, SharedPreferences p, int prof, int w) {
        if (p.contains(pKey(prof, "x"))) return p.getInt(pKey(prof, "x"), 10);
        if (prof == 0) return p.getInt("x", 10);
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.widthPixels > dm.heightPixels ? 0 : Math.max(0, (dm.widthPixels - w) / 2);
    }

    private static int loadProfileY(Context ctx, SharedPreferences p, int prof, int hPx) {
        if (p.contains(pKey(prof, "y"))) return p.getInt(pKey(prof, "y"), 24);
        if (prof == 0) return p.getInt("y", 24);
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return Math.max(0, (dm.heightPixels - hPx) / 2);
    }

    public static int getActiveProfile(Context ctx) {
        if (instance != null) return instance.activeProfile;
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("active_profile", 0);
    }

    public static void setActiveProfile(Context ctx, int prof) {
        int target = (prof == 1) ? 1 : 0;
        Context app = ctx.getApplicationContext();
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putInt("active_profile", target).apply();
        if (instance != null && wm != null && lp != null) {
            instance.applyProfile(app, target);
        } else {
            HudSlots.floatingLandscape = loadProfileLand(p, target);
            HudSlots.save(app);
        }
    }

    private void saveCurrentProfile() {
        if (lp == null) return;
        sp.edit()
            .putInt("active_profile", activeProfile)
            .putBoolean(pKey(activeProfile, "land"), HudSlots.floatingLandscape)
            .putBoolean(pKey(activeProfile, "nobtn"), HudSlots.floatingHideButtons)
            .putInt(pKey(activeProfile, "w"), lp.width)
            .putInt(pKey(activeProfile, "x"), lp.x)
            .putInt(pKey(activeProfile, "y"), lp.y)
            .apply();
    }

    private static int clampX(int x, int w, int sw) {
        int keep = Math.min(w, 120);
        return Math.max(-(w - keep), Math.min(x, sw - keep));
    }

    private static int clampY(int y, int h, int sh) {
        int keep = Math.min(h, 90);
        return Math.max(-(h - keep), Math.min(y, sh - keep));
    }

    private void applyProfile(Context app, int prof) {
        activeProfile = (prof == 1) ? 1 : 0;
        boolean land = loadProfileLand(sp, activeProfile);
        boolean noBtn = loadProfileNoBtn(sp, activeProfile);
        HudSlots.floatingLandscape = land;
        HudSlots.floatingHideButtons = noBtn;
        HudSlots.save(app);
        int w = loadProfileW(app, sp, activeProfile, land);
        int hPx = Math.round(w / aspectRatioFor(land, noBtn));
        DisplayMetrics dm = app.getResources().getDisplayMetrics();
        int px = clampX(loadProfileX(app, sp, activeProfile, w), w, dm.widthPixels);
        int py = clampY(loadProfileY(app, sp, activeProfile, hPx), hPx, dm.heightPixels);
        lp.width = w;
        lp.height = hPx;
        lp.x = px;
        lp.y = py;
        sp.edit().putInt("active_profile", activeProfile).apply();
        try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
        syncDockedCamera(app);
        invalidate();
    }

    public static void setHideButtons(Context ctx, boolean hide) {
        Context app = ctx.getApplicationContext();
        int prof = getActiveProfile(app);
        HudSlots.floatingHideButtons = hide;
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putBoolean(pKey(prof, "nobtn"), hide).apply();
        if (instance != null && wm != null && lp != null) {
            boolean land = HudSlots.floatingLandscape;
            DisplayMetrics dm = app.getResources().getDisplayMetrics();
            int w = Math.max(minWidthPxFor(app, land), Math.min(maxWidthPxFor(app, land), lp.width));
            int hPx = Math.round(w / aspectRatioFor(land, hide));
            lp.width = w;
            lp.height = hPx;
            lp.x = clampX(lp.x, w, dm.widthPixels);
            lp.y = clampY(lp.y, hPx, dm.heightPixels);
            instance.saveCurrentProfile();
            try { wm.updateViewLayout(instance, lp); } catch (Exception ignored) {}
            syncDockedCamera(instance.getContext());
            instance.invalidate();
        }
    }

    public static void setLandscape(Context ctx, boolean landscape) {
        Context app = ctx.getApplicationContext();
        int prof = getActiveProfile(app);
        HudSlots.floatingLandscape = landscape;
        HudSlots.save(app);
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int w = p.getInt(pKey(prof, landscape ? "w_land" : "w_port"), defaultWidthPxFor(app, landscape));
        w = Math.max(minWidthPxFor(app, landscape), Math.min(maxWidthPxFor(app, landscape), w));
        p.edit()
            .putBoolean(pKey(prof, "land"), landscape)
            .putInt(pKey(prof, "w"), w)
            .apply();
        if (instance != null && wm != null && lp != null) {
            DisplayMetrics dm = app.getResources().getDisplayMetrics();
            int hPx = Math.round(w / aspectRatioFor(landscape));
            lp.width = w;
            lp.height = hPx;
            lp.x = clampX(lp.x, w, dm.widthPixels);
            lp.y = clampY(lp.y, hPx, dm.heightPixels);
            instance.saveCurrentProfile();
            try { wm.updateViewLayout(instance, lp); } catch (Exception ignored) {}
            syncDockedCamera(instance.getContext());
            instance.invalidate();
        }
    }

    public static int getScalePct(Context ctx) {
        Context app = ctx.getApplicationContext();
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int prof = getActiveProfile(app);
        boolean land = loadProfileLand(p, prof);
        int defW = defaultWidthPxFor(app, land);
        int w = loadProfileW(app, p, prof, land);
        return Math.max(50, Math.round(100f * w / Math.max(1, defW)));
    }

    public static void setScalePct(Context ctx, int pct) {
        int defW = defaultWidthPx(ctx);
        int targetW = Math.round(defW * (pct / 100f));
        setWidthPx(ctx, targetW);
    }

    public static void setWidthPx(Context ctx, int targetW) {
        Context app = ctx.getApplicationContext();
        int prof = getActiveProfile(app);
        boolean land = HudSlots.floatingLandscape;
        int minW = minWidthPxFor(app, land);
        int maxW = maxWidthPxFor(app, land);
        int w = Math.max(minW, Math.min(maxW, targetW));
        int hPx = Math.round(w / aspectRatioFor(land));
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(pKey(prof, "w"), w)
            .putInt(pKey(prof, land ? "w_land" : "w_port"), w)
            .apply();
        if (instance != null && wm != null && lp != null) {
            lp.width = w;
            lp.height = hPx;
            try { wm.updateViewLayout(instance, lp); } catch (Exception ignored) {}
            syncDockedCamera(instance.getContext());
            instance.invalidate();
        }
    }

    public static boolean show(Context ctx) {
        if (instance != null) {
            setTemporarilyHidden(false);
            return true;
        }
        Context app = ctx.getApplicationContext();
        HudSlots.load(app);
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(app)) {
            Log.i(TAG, "no overlay permission");
            return false;
        }
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            HudOverlay v = new HudOverlay(app);
            int startProf;
            if (HudSlots.floatStartMode == 1) startProf = 0;
            else if (HudSlots.floatStartMode == 2) startProf = 1;
            else startProf = v.sp.getInt("active_profile", 0);
            v.activeProfile = (startProf == 1) ? 1 : 0;
            boolean land = loadProfileLand(v.sp, v.activeProfile);
            boolean noBtn = loadProfileNoBtn(v.sp, v.activeProfile);
            HudSlots.floatingLandscape = land;
            HudSlots.floatingHideButtons = noBtn;
            int w = loadProfileW(app, v.sp, v.activeProfile, land);
            int hPx = Math.round(w / aspectRatioFor(land, noBtn));
            lp = new WindowManager.LayoutParams(
                w, hPx,
                Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            DisplayMetrics dm = app.getResources().getDisplayMetrics();
            lp.x = clampX(loadProfileX(app, v.sp, v.activeProfile, w), w, dm.widthPixels);
            lp.y = clampY(loadProfileY(app, v.sp, v.activeProfile, hPx), hPx, dm.heightPixels);
            wm.addView(v, lp);
            instance = v;
            v.h.post(v.ticker);
            Log.i(TAG, "floating HUD shown P" + v.activeProfile + " " + w + "x" + hPx + " at " + lp.x + "," + lp.y);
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
        if (CamOverlay.isDocked()) CamOverlay.hide("hud_hide");
        if (v != null) {
            v.h.removeCallbacks(v.ticker);
            if (v.pendingSingleTap != null) v.h.removeCallbacks(v.pendingSingleTap);
            try { if (wm != null) wm.removeView(v); } catch (Exception ignored) {}
            Log.i(TAG, "floating HUD hidden");
        }
    }

    public static void forceRedraw() {
        HudOverlay v = instance;
        if (v != null) v.postInvalidate();
    }

    private void toggleMaximize() {
        saveCurrentProfile();
        applyProfile(getContext().getApplicationContext(), activeProfile == 0 ? 1 : 0);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (HudSlots.floatingLandscape) {
            v3.drawCompactLandscape(c, w, h, ObdService.DATA, true);
        } else {
            v3.drawCompact(c, w, h, ObdService.DATA, true);
        }
        // Diagonal resize grip lines in the bottom-right corner
        float minDim = Math.min(w, h);
        gripPaint.setColor(resizing ? 0xFF38BDF8 : 0xAA94A3B8);
        gripPaint.setStrokeWidth(Math.max(2f, minDim * 0.012f));
        gripPaint.setStrokeCap(Paint.Cap.ROUND);
        float g1 = Math.max(9f, minDim * 0.06f), g2 = Math.max(17f, minDim * 0.115f);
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
                float corner = Math.max(32f, Math.min(getWidth(), getHeight()) * 0.24f);
                resizing = (e.getX() >= getWidth() - corner && e.getY() >= getHeight() - corner);
                longPressFired = false;
                longPressCabin = false;
                h.removeCallbacks(longPressRunnable);
                if (!resizing && v3.hitCabin.contains(e.getX(), e.getY())) {
                    longPressCabin = true;
                    h.postDelayed(longPressRunnable, 550L);
                } else if (!resizing && (v3.hitSpeed.contains(e.getX(), e.getY()) || v3.hitWord.contains(e.getX(), e.getY()) || v3.hitTop.contains(e.getX(), e.getY()))) {
                    h.postDelayed(longPressRunnable, 550L);
                }
                if (resizing) invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                int dx = (int) (e.getRawX() - downX);
                int dy = (int) (e.getRawY() - downY);
                if (!moved && (Math.abs(dx) > 10 || Math.abs(dy) > 10)) {
                    moved = true;
                    h.removeCallbacks(longPressRunnable);
                }
                if (moved) {
                    if (resizing) {
                        int minW = minWidthPx(getContext());
                        int maxW = maxWidthPx(getContext());
                        // Use whichever drag axis is larger so diagonal/vertical drags feel natural
                        float ar = aspectRatio();
                        int delta = Math.abs(dx) >= Math.abs(dy) ? dx : Math.round(dy * ar);
                        int newW = Math.max(minW, Math.min(maxW, startW + delta));
                        int newH = Math.round(newW / ar);
                        lp.width = newW;
                        lp.height = newH;
                        try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
                        syncDockedCamera(getContext());
                        invalidate();
                    } else {
                        lp.x = startX + dx;
                        lp.y = startY + dy;
                        try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
                        syncDockedCamera(getContext());
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(longPressRunnable);
                if (longPressFired) {
                    longPressFired = false;
                    return true;
                }
                if (resizing) {
                    resizing = false;
                    saveCurrentProfile();
                    sp.edit().putInt(pKey(activeProfile, HudSlots.floatingLandscape ? "w_land" : "w_port"), lp.width).apply();
                    invalidate();
                    return true;
                }
                if (moved) {
                    saveCurrentProfile();
                    return true;
                }
                handleTapOrDoubleTap(e.getX(), e.getY());
                return true;
            default:
                return false;
        }
    }

    private void handleTapOrDoubleTap(final float x, final float y) {
        // Double-tap on top status, speed, state word, or coach bar toggles Profile A <-> Profile B!
        boolean isZoomZone = v3.hitTop.contains(x, y) || v3.hitSpeed.contains(x, y)
            || v3.hitWord.contains(x, y) || v3.hitCoach.contains(x, y);
        long now = System.currentTimeMillis();
        if (isZoomZone && (now - lastTapMs) < 450L
                && Math.hypot(x - lastTapX, y - lastTapY) < 120f) {
            if (pendingSingleTap != null) {
                h.removeCallbacks(pendingSingleTap);
                pendingSingleTap = null;
            }
            lastTapMs = 0L;
            toggleMaximize();
            return;
        }
        if (isZoomZone) {
            lastTapMs = now;
            lastTapX = x;
            lastTapY = y;
            pendingSingleTap = new Runnable() {
                @Override public void run() {
                    pendingSingleTap = null;
                    handleTap(x, y);
                }
            };
            h.postDelayed(pendingSingleTap, 340L);
        } else {
            handleTap(x, y);
        }
    }

    private void handleTap(float x, float y) {
        final Context app = getContext().getApplicationContext();
        final Runnable redraw = new Runnable() {
            @Override public void run() { postInvalidate(); }
        };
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
        // Open ALL popups & options directly as TYPE_APPLICATION_OVERLAY windows over Android Auto / Maps
        // without EVER launching MainActivity!
        if (v3.hitTemps.contains(x, y)) {
            HudPopups.showUniversalSlotPicker(app, 3, redraw);
        } else if (v3.hitFuel.contains(x, y)) {
            HudPopups.showUniversalSlotPicker(app, 2, redraw);
        } else if (v3.hitPower2.contains(x, y)) {
            HudPopups.showUniversalSlotPicker(app, 0, redraw);
        } else if (v3.hitPower.contains(x, y)) {
            HudPopups.showUniversalSlotPicker(app, 1, redraw);
        } else if (v3.hitRpm.contains(x, y)) {
            HudPopups.showUniversalSlotPicker(app, 0, redraw);
        } else if (v3.hitCoach.contains(x, y)) {
            HudPopups.showEcoReport(app, redraw);
        } else if (v3.hitSoc.contains(x, y)) {
            if (ObdService.DATA.connected && !HudSlots.demoMode) {
                try { app.startService(new Intent(app, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK)); } catch (Exception ignored) {}
            }
            HudPopups.showBattery(app, new Runnable() {
                @Override public void run() {
                    if (ObdService.DATA.connected && !HudSlots.demoMode) {
                        try { app.startService(new Intent(app, ObdService.class).setAction(ObdService.ACTION_BAT_CHECK)); } catch (Exception ignored) {}
                    }
                }
            });
        } else if (v3.hitCabin.contains(x, y)) {
            HudOptions.show(app, redraw, 3); // Direct shortcut to AUTO tab (Smart A/C 7C4) beside floating HUD
        } else if (v3.hitOpt.contains(x, y)) {
            HudOptions.show(app, redraw); // Opens beside floating HUD without hiding it
        } else if (v3.hitDtc.contains(x, y)) {
            if (ObdService.DATA.connected && !ObdService.DATA.dtcBusy) {
                try { app.startService(new Intent(app, ObdService.class).setAction(ObdService.ACTION_SCAN_DTC)); } catch (Exception ignored) {}
            }
            HudPopups.showDtc(app, new Runnable() {
                @Override public void run() {
                    if (!ObdService.DATA.connected) {
                        android.widget.Toast.makeText(app, "Brak połączenia z ELM327", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try { app.startService(new Intent(app, ObdService.class).setAction(ObdService.ACTION_SCAN_DTC)); } catch (Exception ignored) {}
                }
            }, new Runnable() {
                @Override public void run() {
                    Context dCtx = HudPopups.dialogContext(app);
                    android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(dCtx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Wyczyścić błędy OBD-II?")
                        .setMessage("Wyśle polecenie OBD Mode 04 do sterowników silnika (7E0) i układu hybrydowego (7E2).")
                        .setPositiveButton("Tak, wyczyść", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int w) {
                                try { app.startService(new Intent(app, ObdService.class).setAction(ObdService.ACTION_CLEAR_DTC)); } catch (Exception ignored) {}
                            }
                        })
                        .setNegativeButton("Anuluj", null)
                        .create();
                    HudPopups.applyOverlayTypeIfNeeded(app, dlg);
                    dlg.show();
                }
            });
        } else if (v3.hitSpeed.contains(x, y) || v3.hitWord.contains(x, y)
                || (v3.hitTop.contains(x, y) && (ObdService.DATA.connected || HudSlots.demoMode))) {
            HudPopups.showTripSummary(app, new Runnable() {
                @Override public void run() {
                    ObdService.DATA.resetTrip();
                    android.widget.Toast.makeText(app, "Statystyki trasy wyzerowane", android.widget.Toast.LENGTH_SHORT).show();
                }
            }, new Runnable() {
                @Override public void run() {
                    HudSlots.resetTank(app);
                    ObdService.DATA.refuelDetected = false;
                    android.widget.Toast.makeText(app, "Licznik od tankowania wyzerowany", android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        } else if (v3.hitTop.contains(x, y)) {
            HudOptions.showBtPicker(app);
        }
    }
}
