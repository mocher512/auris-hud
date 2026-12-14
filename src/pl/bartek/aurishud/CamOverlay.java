package pl.bartek.aurishud;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;

/**
 * Small floating preview of the head unit's system camera (id 0 = the reverse camera input).
 * Test trigger (adb): am broadcast -n pl.bartek.aurishud/.ConsoleReceiver -a pl.bartek.aurishud.CAM
 *   --ei on 1 --ei x 216 --ei y 446 --ei w 521 --ei h 208 --ei sec 20   (defaults = the weather tile of Android Auto)
 * Tap closes it. It also closes itself when the system takes the camera away (reverse gear) or after "sec".
 */
@SuppressWarnings("deprecation")
public final class CamOverlay {
    private static final String TAG = "AurisCAM";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static TextureView view;
    private static Camera camera;
    private static WindowManager wm;
    private static WindowManager.LayoutParams camLp;
    private static boolean docked = false;
    private static final java.io.File BACKCAR_SYSFS = new java.io.File("/sys/kernel/pr2000/pr2000_backcar");
    private static final boolean HAS_BACKCAR_SYSFS = BACKCAR_SYSFS.exists();
    /** Requested camera preview size (test knob); the analog input may only deliver one of the listed sizes. */
    public static int prefW = 960, prefH = 240;
    private static final Runnable AUTO_HIDE = new Runnable() { @Override public void run() { hide("timeout"); } };
    private static final Runnable REVERSE_WATCH = new Runnable() {
        @Override public void run() {
            if (view == null) return;
            if (isReverseActive()) {
                Log.i(TAG, "reverse gear detected (pr2000_backcar=0) -> releasing camera immediately");
                hide("reverse");
                return;
            }
            MAIN.postDelayed(this, 40L);
        }
    };

    /** On K2401 head unit, /sys/kernel/pr2000/pr2000_backcar is '0' when Reverse (R) is engaged, '1' otherwise. */
    private static boolean isReverseActive() {
        if (!HAS_BACKCAR_SYSFS) return false;
        java.io.FileInputStream fis = null;
        try {
            fis = new java.io.FileInputStream(BACKCAR_SYSFS);
            int ch = fis.read();
            return ch == '0';
        } catch (Exception ignored) {
            return false;
        } finally {
            try { if (fis != null) fis.close(); } catch (Exception ignored) {}
        }
    }

    private CamOverlay() {}

    public static boolean isShown() { return view != null; }

    public static boolean isDocked() { return view != null && docked; }

    public static void showDocked(Context ctx, int x, int y, int w, int h) {
        docked = true;
        showInternal(ctx, x, y, w, h, 0, true);
    }

    public static void updateDockedBounds(int x, int y, int w, int h) {
        if (!docked || view == null || wm == null || camLp == null) return;
        camLp.x = x;
        camLp.y = y;
        camLp.width = Math.max(80, w);
        camLp.height = Math.max(60, h);
        try { wm.updateViewLayout(view, camLp); } catch (Exception ignored) {}
    }

    public static void setDockedVisibility(final boolean visible) {
        if (!docked || view == null) return;
        final TextureView tv = view;
        MAIN.post(new Runnable() {
            @Override public void run() {
                if (tv == view) tv.setVisibility(visible ? View.VISIBLE : View.GONE);
            }
        });
    }

    public static void show(Context ctx, final int x, final int y, final int w, final int h, int seconds) {
        showInternal(ctx, x, y, w, h, seconds, false);
    }

    private static void showInternal(Context ctx, final int x, final int y, final int w, final int h, int seconds, boolean isDocked) {
        if (isReverseActive()) {
            Log.i(TAG, "reverse active -> skipping camera overlay");
            return;
        }
        hide("reopen");
        docked = isDocked;
        final Context app = ctx.getApplicationContext();
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            final TextureView tv = new TextureView(app);
            tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int vw, int vh) { open(tv, st, vw, vh); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int vw, int vh) {}
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { release(); return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
            });
            tv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { hide("tap"); } });
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = x;
            lp.y = y;
            wm.addView(tv, lp);
            camLp = lp;
            view = tv;
            HudPill.refresh();
            Log.i(TAG, "overlay shown " + w + "x" + h + " at " + x + "," + y + (docked ? " (docked)" : ""));
            if (HAS_BACKCAR_SYSFS) MAIN.postDelayed(REVERSE_WATCH, 40L);
            if (seconds > 0) MAIN.postDelayed(AUTO_HIDE, seconds * 1000L);
        } catch (Exception e) {
            Log.e(TAG, "overlay failed", e);
            view = null;
            camLp = null;
            docked = false;
        }
    }

    private static void open(TextureView tv, SurfaceTexture st, int vw, int vh) {
        try {
            Log.i(TAG, "cameras: " + Camera.getNumberOfCameras());
            Camera c = Camera.open(0);
            camera = c;
            Camera.Parameters p = c.getParameters();
            StringBuilder sizes = new StringBuilder();
            Camera.Size best = null;
            for (Camera.Size s : p.getSupportedPreviewSizes()) {
                sizes.append(s.width).append('x').append(s.height).append(' ');
                if (s.width == prefW && s.height == prefH) best = s;
            }
            Log.i(TAG, "preview sizes: " + sizes);
            if (best != null) { p.setPreviewSize(best.width, best.height); c.setParameters(p); }
            Camera.Size ps = c.getParameters().getPreviewSize();
            // The whole frame is stretched over the window: nothing of the camera view is cut off.
            // (The analog input delivers 960x240 fields, 4:3 on screen - 1280x720 gives a green picture.)
            c.setErrorCallback(new Camera.ErrorCallback() {
                @Override public void onError(int error, Camera cam) {
                    Log.w(TAG, "camera error " + error + " - closing (2 = taken by the system, e.g. reverse gear)");
                    MAIN.post(new Runnable() { @Override public void run() { hide("camera error"); } });
                }
            });
            c.setPreviewTexture(st);
            c.startPreview();
            Log.i(TAG, "preview started " + ps.width + "x" + ps.height + " in " + vw + "x" + vh);
        } catch (Exception e) {
            Log.e(TAG, "camera open failed", e);
            MAIN.post(new Runnable() { @Override public void run() { hide("open failed"); } });
        }
    }

    private static void release() {
        Camera c = camera;
        camera = null;
        if (c != null) {
            try { c.stopPreview(); } catch (Exception ignored) {}
            try { c.release(); } catch (Exception ignored) {}
            Log.i(TAG, "camera released");
        }
    }

    public static void hide(String why) {
        MAIN.removeCallbacks(AUTO_HIDE);
        MAIN.removeCallbacks(REVERSE_WATCH);
        release();
        TextureView tv = view;
        view = null;
        camLp = null;
        docked = false;
        if (tv != null) {
            try { wm.removeView(tv); } catch (Exception ignored) {}
            Log.i(TAG, "overlay hidden (" + why + ")");
            HudPill.refresh();
        }
    }
}
