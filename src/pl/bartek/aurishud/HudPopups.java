package pl.bartek.aurishud;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Three compact, iconic, live-updating selector popups for the v4 HUD:
 *   1. Temperatures (HSD) -> tap any tile to pin it (+ icon) into the HUD temp slot
 *   2. Fuel & Trip stats  -> tap any tile (incl. Instant) to pin it (+ icon) into the HUD fuel slot
 *   3. eCVT Drive Matrix  -> tap RPM to pin into RPM slot; tap Nm / kW / KM to pin into Power slot
 */
public final class HudPopups {
    private static AlertDialog activeDialog;
    private static Runnable activeUpdater;
    private static Runnable onAnyDismiss;
    private static final Handler popupHandler = new Handler(Looper.getMainLooper());
    private static final Runnable popupTicker = new Runnable() {
        @Override public void run() {
            if (activeDialog != null && activeDialog.isShowing()) {
                refreshActive();
                popupHandler.postDelayed(this, 200);
            }
        }
    };

    private static void applyTnum(TextView tv) {
        if (Build.VERSION.SDK_INT >= 21) {
            tv.setFontFeatureSettings("tnum");
        }
    }

    /** Screen Y (px) of the bottom of the coach bar in fullscreen MainActivity so popups keep speed & bar visible! */
    public static volatile int fullscreenTopAnchorPx = 0;

    /**
     * Computes {x, y, width, height, hidFloating(0/1)} for a popup.
     * - In floating overlay mode: places popup in the largest free area BESIDE (or above/below) the floating HUD.
     * - In fullscreen Activity mode (portrait): places popup BELOW the coach bar so speed + economizer stay visible!
     */
    static int[] computePopupBounds(Context act, boolean isOverlay) {
        android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int sw = dm.widthPixels, sh = dm.heightPixels;
        int m = dp(act, 8);
        int gap = dp(act, 8);
        if (isOverlay && HudSlots.floatingEnabled && HudOverlay.isActive()) {
            int[] hb = HudOverlay.getBounds();
            if (hb != null && hb[2] > 0 && hb[3] > 0) {
                int hx = hb[0], hy = hb[1], hw = hb[2], hh = hb[3];
                int leftW = hx - m - gap;
                int rightW = sw - (hx + hw) - m - gap;
                int topH = hy - m - gap;
                int botH = sh - (hy + hh) - m - gap;
                int minSideW = dp(act, 290);
                int minVertH = dp(act, 260);
                if (leftW >= rightW && leftW >= minSideW) {
                    return new int[] { m, m, leftW, sh - 2 * m, 0 };
                }
                if (rightW >= minSideW) {
                    return new int[] { hx + hw + gap, m, rightW, sh - 2 * m, 0 };
                }
                if (topH >= botH && topH >= minVertH) {
                    return new int[] { m, m, sw - 2 * m, topH, 0 };
                }
                if (botH >= minVertH) {
                    return new int[] { m, hy + hh + gap, sw - 2 * m, botH, 0 };
                }
                return new int[] { m, m, sw - 2 * m, sh - 2 * m, 1 };
            }
        }
        // Fullscreen portrait mode: keep speed + economizer bar visible above the popup!
        if (!isOverlay && sh > sw && fullscreenTopAnchorPx > dp(act, 120)) {
            int topY = fullscreenTopAnchorPx + dp(act, 4);
            int availH = sh - topY - m;
            if (availH >= dp(act, 250)) {
                return new int[] { m, topY, sw - 2 * m, availH, 0 };
            }
        }
        return new int[] { m, m, sw - 2 * m, sh - 2 * m, 0 };
    }

    static Context dialogContext(Context ctx) {
        if (ctx instanceof Activity) return ctx;
        return new ContextThemeWrapper(ctx.getApplicationContext(),
            android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    static void applyOverlayTypeIfNeeded(Context ctx, AlertDialog dlg) {
        if (!(ctx instanceof Activity)) {
            Window w = dlg.getWindow();
            if (w != null) {
                w.setType(Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
            }
        }
    }

    private HudPopups() {}

    public static void setOnDismissListener(Runnable r) {
        onAnyDismiss = r;
    }

    public static void refreshActive() {
        if (activeDialog != null && activeDialog.isShowing() && activeUpdater != null) {
            try { activeUpdater.run(); } catch (Exception ignored) {}
        }
    }

    public static boolean isShowing() {
        return activeDialog != null && activeDialog.isShowing();
    }

    public static void dismissActive() {
        popupHandler.removeCallbacks(popupTicker);
        if (activeDialog != null) {
            try { activeDialog.dismiss(); } catch (Exception ignored) {}
            activeDialog = null;
            activeUpdater = null;
        }
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable box(int bg, int stroke, int radPx, int strokePx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(radPx);
        gd.setStroke(strokePx, stroke);
        return gd;
    }

    /** Crisp vector engine icon view (matches the HUD engine silhouette). */
    private static View makeEngineIconView(Context c, int sizeDp, final int color) {
        int sz = dp(c, sizeDp);
        View v = new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path = new Path();
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), h = getHeight();
                float sx = w / 24f, sy = h / 20f;
                path.reset();
                path.moveTo(6*sx, 2*sy); path.lineTo(16*sx, 2*sy); path.lineTo(16*sx, 5*sy);
                path.lineTo(13*sx, 5*sy); path.lineTo(13*sx, 7*sy); path.lineTo(18*sx, 7*sy);
                path.lineTo(20*sx, 9*sy); path.lineTo(23*sx, 9*sy); path.lineTo(23*sx, 17*sy);
                path.lineTo(20*sx, 17*sy); path.lineTo(18*sx, 19*sy); path.lineTo(6*sx, 19*sy);
                path.lineTo(4*sx, 16*sy); path.lineTo(1*sx, 16*sy); path.lineTo(1*sx, 9*sy);
                path.lineTo(4*sx, 9*sy); path.lineTo(6*sx, 7*sy); path.lineTo(10*sx, 7*sy);
                path.lineTo(10*sx, 5*sy); path.lineTo(6*sx, 5*sy); path.close();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2f, w * 0.08f));
                p.setColor(color);
                canvas.drawPath(path, p);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(sz, Math.round(sz * 0.85f)));
        return v;
    }

    /** Crisp vector electric motor icon view (stator + feet + shaft + "1"/"2") for MG1/MG2. */
    private static View makeMotorIconView(Context c, int sizeDp, final String tag, final int color) {
        int sz = dp(c, sizeDp);
        View v = new View(c) {
            final Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), h = getHeight();
                float cx = w * 0.45f, cy = h * 0.48f, r = Math.min(w, h) * 0.36f;
                ps.setStyle(Paint.Style.STROKE);
                ps.setStrokeWidth(Math.max(2f, w * 0.08f));
                ps.setColor(color);
                canvas.drawCircle(cx, cy, r, ps);
                canvas.drawLine(cx + r, cy, w * 0.96f, cy, ps);
                canvas.drawLine(cx - r * 0.85f, cy + r + w * 0.07f, cx + r * 0.85f, cy + r + w * 0.07f, ps);
                canvas.drawLine(cx - r * 0.35f, cy - r - w * 0.06f, cx + r * 0.35f, cy - r - w * 0.06f, ps);
                pt.setColor(color);
                pt.setTypeface(Typeface.DEFAULT_BOLD);
                pt.setTextAlign(Paint.Align.CENTER);
                pt.setTextSize(r * 1.35f);
                canvas.drawText(tag, cx, cy + r * 0.48f, pt);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return v;
    }

    /** Crisp vector 5-spoke wheel icon view (works on Android 10+ where 🛞 emoji is missing!). */
    private static View makeWheelIconView(Context c, int sizeDp, final int color) {
        int sz = dp(c, sizeDp);
        View v = new View(c) {
            final Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), h = getHeight(), cx = w * 0.5f, cy = h * 0.5f;
                float rOut = Math.min(w, h) * 0.44f, rIn = rOut * 0.66f;
                ps.setStyle(Paint.Style.STROKE);
                ps.setColor(color);
                ps.setStrokeWidth(Math.max(2f, w * 0.13f));
                canvas.drawCircle(cx, cy, rOut, ps);
                ps.setStrokeWidth(Math.max(1.2f, w * 0.07f));
                canvas.drawCircle(cx, cy, rIn, ps);
                for (int i = 0; i < 5; i++) {
                    double ang = Math.toRadians(-90 + i * 72);
                    canvas.drawLine(cx, cy, cx + (float) Math.cos(ang) * rIn, cy + (float) Math.sin(ang) * rIn, ps);
                }
                pf.setColor(color);
                canvas.drawCircle(cx, cy, w * 0.10f, pf);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return v;
    }

    /** Crisp vector spark plug icon view for ignition timing (matches HUD!). */
    private static View makeSparkPlugIconView(Context c, int sizeDp, final int color) {
        int sz = dp(c, sizeDp);
        View v = new View(c) {
            final Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), h = getHeight(), cx = w * 0.5f;
                ps.setStyle(Paint.Style.STROKE);
                ps.setStrokeWidth(Math.max(1.8f, w * 0.09f));
                ps.setStrokeCap(Paint.Cap.ROUND);
                ps.setColor(color);
                canvas.drawLine(cx, h * 0.05f, cx, h * 0.19f, ps);
                canvas.drawRect(cx - w * 0.18f, h * 0.19f, cx + w * 0.18f, h * 0.46f, ps);
                canvas.drawRect(cx - w * 0.30f, h * 0.46f, cx + w * 0.30f, h * 0.62f, ps);
                canvas.drawRect(cx - w * 0.17f, h * 0.62f, cx + w * 0.17f, h * 0.80f, ps);
                canvas.drawLine(cx, h * 0.80f, cx, h * 0.88f, ps);
                canvas.drawLine(cx + w * 0.17f, h * 0.80f, cx + w * 0.17f, h * 0.95f, ps);
                canvas.drawLine(cx + w * 0.17f, h * 0.95f, cx - w * 0.06f, h * 0.95f, ps);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return v;
    }

    /** Crisp vector passenger-seat icon view for cabin/intake temperature. */
    private static View makeCabinIconView(Context c, int sizeDp, final int color) {
        int sz = dp(c, sizeDp);
        View v = new View(c) {
            final Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), h = getHeight();
                pf.setColor(color);
                canvas.drawCircle(w * 0.34f, h * 0.22f, w * 0.12f, pf);
                ps.setStyle(Paint.Style.STROKE);
                ps.setStrokeWidth(Math.max(2f, w * 0.11f));
                ps.setStrokeCap(Paint.Cap.ROUND);
                ps.setColor(color);
                canvas.drawLine(w * 0.26f, h * 0.40f, w * 0.40f, h * 0.72f, ps);
                canvas.drawLine(w * 0.40f, h * 0.72f, w * 0.76f, h * 0.72f, ps);
                canvas.drawLine(w * 0.76f, h * 0.72f, w * 0.84f, h * 0.94f, ps);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return v;
    }

    private static void showCardDialog(final Context act, View content, Runnable updater) {
        showCardDialog(act, content, updater, false, null);
    }

    private static void showCardDialog(final Context act, View content, Runnable updater, boolean fullFill, int[] preBounds) {
        dismissActive();
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = (preBounds != null) ? preBounds : computePopupBounds(act, isOverlay);
        final boolean hidFloating = (b[4] == 1);
        if (hidFloating) {
            HudOverlay.setTemporarilyHidden(true);
        }
        Context dlgCtx = isOverlay
            ? new ContextThemeWrapper(act.getApplicationContext(), android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
            : act;
        final int maxH = Math.max(dp(act, 180), b[3]);
        ScrollView sv = new ScrollView(dlgCtx) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int clampedH = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, clampedH);
            }
        };
        sv.setBackgroundColor(0xFF0E141D);
        sv.setFillViewport(false);
        sv.addView(content, new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        final AlertDialog dlg = new AlertDialog.Builder(dlgCtx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
            .setView(sv)
            .create();
        applyOverlayTypeIfNeeded(act, dlg);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dialog) {
                popupHandler.removeCallbacks(popupTicker);
                if (activeDialog == dlg) {
                    activeDialog = null;
                    activeUpdater = null;
                }
                if (isOverlay && HudSlots.floatingEnabled && HudOverlay.isActive()) {
                    HudOverlay.setTemporarilyHidden(false);
                }
                if (onAnyDismiss != null) onAnyDismiss.run();
            }
        });
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(box(0xFF0E141D, 0xFF2B3A4E, dp(act, 14), dp(act, 2)));
            WindowManager.LayoutParams wlp = w.getAttributes();
            if (!isOverlay) {
                // Fullscreen app mode: always dock tightly to the bottom edge, never stretch or dim above!
                wlp.gravity = Gravity.BOTTOM | Gravity.LEFT;
                wlp.x = b[0];
                wlp.y = dp(act, 8);
            } else {
                wlp.gravity = Gravity.TOP | Gravity.LEFT;
                wlp.x = b[0];
                wlp.y = b[1];
            }
            wlp.width = b[2];
            wlp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            wlp.dimAmount = hidFloating ? 0.35f : 0.0f;
            if (!hidFloating) {
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            }
            w.setAttributes(wlp);
        }
        activeDialog = dlg;
        activeUpdater = updater;
        if (updater != null) updater.run();
        popupHandler.removeCallbacks(popupTicker);
        popupHandler.postDelayed(popupTicker, 200);
    }

    // =========================================================================
    // 1. TEMPERATURES POPUP (fullscreen / non-overlapping, square condensed tiles)
    // =========================================================================
    public static void showTemps(final Context act, final Runnable onChanged) {
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);
        boolean wide = b[2] > b[3] * 1.12f;
        int cols = wide ? 4 : 2;
        int rows = wide ? 2 : 4;
        float valSp = wide ? 34f : 32f;
        int icoDp = wide ? 30 : 28;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, 8);
        root.setPadding(p, p, p, p);

        TextView head = new TextView(act);
        head.setText("🌡️ Temperatury HSD — LIVE  (kliknij, aby przypiąć)");
        head.setTextColor(Color.WHITE);
        head.setTextSize(15f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(act, 4), 0, dp(act, 4), dp(act, 6));
        root.addView(head);

        final int[] srcs = {
            HudSlots.TEMP_ICE, HudSlots.TEMP_BAT, HudSlots.TEMP_INTAKE, HudSlots.TEMP_INV,
            HudSlots.TEMP_MG1, HudSlots.TEMP_MG2, HudSlots.TEMP_AMB, -1
        };
        final String[] icons = { null, "🔋", "🌬", "⚡", "⚡1", "⚡2", "🌤", "🌀" };
        final String[] names = { "Silnik", "Bateria HV", "Kabina", "Inwerter", "MG1", "MG2", "Zewnętrzna", "Wentylator" };

        final LinearLayout[] tiles = new LinearLayout[srcs.length];
        final TextView[] vals = new TextView[srcs.length];
        final TextView[] subs = new TextView[srcs.length];

        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            rlp.bottomMargin = dp(act, 6);
            row.setLayoutParams(rlp);

            for (int c = 0; c < cols; c++) {
                final int idx = r * cols + c;
                if (idx >= srcs.length) break;
                LinearLayout tile = new LinearLayout(act);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(dp(act, 8), dp(act, 7), dp(act, 8), dp(act, 7));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (c < cols - 1) tlp.rightMargin = dp(act, 6);
                tile.setLayoutParams(tlp);

                // Top row: BIG vector icon + bold title
                LinearLayout top = new LinearLayout(act);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                if (icons[idx] == null) {
                    top.addView(makeEngineIconView(act, icoDp, 0xFF7CFFB2));
                } else if ("🌬".equals(icons[idx])) {
                    top.addView(makeCabinIconView(act, icoDp, 0xFFFFD966));
                } else if ("⚡1".equals(icons[idx]) || "⚡2".equals(icons[idx])) {
                    String tag = "⚡1".equals(icons[idx]) ? "1" : "2";
                    top.addView(makeMotorIconView(act, icoDp, tag, "1".equals(tag) ? 0xFF8CCBFF : 0xFF7CFFB2));
                } else {
                    TextView ic = new TextView(act);
                    ic.setText(icons[idx]);
                    ic.setTextSize(22f);
                    ic.setTextColor(0xFFE8EEF2);
                    ic.setTypeface(Typeface.DEFAULT_BOLD);
                    top.addView(ic);
                }

                TextView nm = new TextView(act);
                nm.setText(" " + names[idx]);
                nm.setTextColor(0xFFE2ECF4);
                nm.setTextSize(13.5f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                nm.setSingleLine(true);
                top.addView(nm);
                tile.addView(top);

                // Center: HUGE live temperature value
                TextView vl = new TextView(act);
                vl.setTextColor(Color.WHITE);
                vl.setTextSize(valSp);
                vl.setTypeface(Typeface.DEFAULT_BOLD);
                vl.setGravity(Gravity.CENTER);
                applyTnum(vl);
                vl.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
                tile.addView(vl);
                vals[idx] = vl;

                // Bottom: crisp unit / status subtitle
                TextView sb = new TextView(act);
                sb.setTextColor(0xFFB0C4D4);
                sb.setTextSize(12f);
                sb.setTypeface(Typeface.DEFAULT_BOLD);
                sb.setGravity(Gravity.CENTER);
                tile.addView(sb);
                subs[idx] = sb;
                tiles[idx] = tile;

                if (srcs[idx] >= 0) {
                    tile.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            HudSlots.tempSource = srcs[idx];
                            HudSlots.save(act);
                            dismissActive();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                }
                row.addView(tile);
            }
            root.addView(row);
        }

        addCloseBtn(act, root, null, null);

        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                int[] tvals = { d.iceTempC, d.hvTempMaxC, d.hvIntakeTempC, d.invTempC, d.mg1TempC, d.mg2TempC, d.ambTempC, d.hvFanSpeed };
                for (int i = 0; i < srcs.length; i++) {
                    boolean sel = (srcs[i] >= 0 && srcs[i] == HudSlots.tempSource);
                    int bg = 0xFF141C27, bd = sel ? 0xFF38BDF8 : 0xFF243244, vc = 0xFFE8EEF2;
                    if (i == 7) {
                        vals[i].setText(d.hvFanSpeed + "/6");
                        subs[i].setText(d.hvFanManual == -2 ? "TEST" : (d.hvFanManual >= 0 ? "Ręczny M" + d.hvFanManual : "AUTO"));
                        vc = 0xFF38BDF8;
                    } else {
                        int t = tvals[i];
                        vals[i].setText(t > -90 ? (t + "°C") : "--");
                        if (i == 1 && d.hvTempMinC > -90) subs[i].setText((sel ? "✓ HUD · " : "") + "min " + d.hvTempMinC + "°C");
                        else subs[i].setText(sel ? "✓ NA HUD" : "°C");
                        if (t > -90) {
                            if ((i == 0 && t >= HudSlots.iceAlarmTempC) || (i == 1 && t >= 42) || (i >= 3 && i <= 5 && t >= 85)) {
                                bg = 0xFF2C1012; if (!sel) bd = 0xFFB83232; vc = 0xFFFF6B6B;
                            } else if ((i == 1 && t >= 36) || (i >= 3 && i <= 5 && t >= 60)) {
                                bg = 0xFF261E0C; if (!sel) bd = 0xFF8A6A12; vc = 0xFFFFD966;
                            } else if ((i == 0 && t < 55) || (i == 1 && t < 15) || (i == 6 && t < 4)) {
                                bg = 0xFF0E1D2E; if (!sel) bd = 0xFF255685; vc = 0xFF8CCBFF;
                            } else {
                                bg = 0xFF0F2119; if (!sel) bd = 0xFF1F5C3A; vc = 0xFF7CFFB2;
                            }
                        }
                    }
                    vals[i].setTextColor(vc);
                    tiles[i].setBackground(box(bg, bd, dp(act, 10), dp(act, sel ? 2 : 1)));
                }
            }
        };
        showCardDialog(act, root, updater, true, b);
    }

    // =========================================================================
    // 2. FUEL & EFFICIENCY POPUP (fullscreen / non-overlapping, square 2x3 or 3x2)
    // =========================================================================
    public static void showFuel(final Context act, final Runnable onResetTrip, final Runnable onChanged) {
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);
        boolean wide = b[2] > b[3] * 1.12f;
        int cols = wide ? 3 : 2;
        int rows = wide ? 2 : 3;
        float valSp = wide ? 34f : 30f;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, 8);
        root.setPadding(p, p, p, p);

        final TextView head = new TextView(act);
        head.setTextColor(Color.WHITE);
        head.setTextSize(15f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(act, 4), 0, dp(act, 4), dp(act, 6));
        root.addView(head);

        final int[] srcs = {
            HudSlots.FUEL_AVG, HudSlots.FUEL_INST, HudSlots.FUEL_LKWH,
            HudSlots.FUEL_ETA, HudSlots.FUEL_EV_TIME, -1
        };
        final String[] icons = { "📊", "⛽", "⚡", "📈", "🔋", "🛣" };
        final String[] names = { "Średnie", "Chwilowe", "Na kWh", "Śr. sprawność", "Jazda na EV", "Trasa" };
        final LinearLayout[] tiles = new LinearLayout[srcs.length];
        final TextView[] vals = new TextView[srcs.length];
        final TextView[] subs = new TextView[srcs.length];

        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            rlp.bottomMargin = dp(act, 6);
            row.setLayoutParams(rlp);

            for (int c = 0; c < cols; c++) {
                final int idx = r * cols + c;
                if (idx >= srcs.length) break;
                LinearLayout tile = new LinearLayout(act);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(dp(act, 8), dp(act, 7), dp(act, 8), dp(act, 7));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (c < cols - 1) tlp.rightMargin = dp(act, 6);
                tile.setLayoutParams(tlp);

                LinearLayout top = new LinearLayout(act);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                TextView ic = new TextView(act);
                ic.setText(icons[idx]);
                ic.setTextSize(22f);
                top.addView(ic);
                TextView nm = new TextView(act);
                nm.setText(" " + names[idx]);
                nm.setTextColor(0xFFE2ECF4);
                nm.setTextSize(13.5f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                nm.setSingleLine(true);
                top.addView(nm);
                tile.addView(top);

                TextView vl = new TextView(act);
                vl.setTextSize(valSp);
                vl.setTypeface(Typeface.DEFAULT_BOLD);
                vl.setGravity(Gravity.CENTER);
                applyTnum(vl);
                vl.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
                tile.addView(vl);
                vals[idx] = vl;

                TextView sb = new TextView(act);
                sb.setTextColor(0xFFB0C4D4);
                sb.setTextSize(12.5f);
                sb.setTypeface(Typeface.DEFAULT_BOLD);
                sb.setGravity(Gravity.CENTER);
                tile.addView(sb);
                subs[idx] = sb;
                tiles[idx] = tile;

                if (srcs[idx] >= 0) {
                    tile.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            HudSlots.fuelSource = srcs[idx];
                            HudSlots.save(act);
                            dismissActive();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                }
                row.addView(tile);
            }
            root.addView(row);
        }

        addCloseBtn(act, root, "Resetuj trasę", onResetTrip);

        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                int mins = (int) (d.tripTotalMs / 60000L);
                head.setText(String.format("⛽ Spalanie i trasa — LIVE  (%.1f km · %d min)", d.tripDistKm, mins));
                boolean iceOn = d.iceRpm >= 100;
                boolean perKm = d.speedKmh >= 3 || !iceOn;
                float inst = perKm ? (iceOn ? d.instantFuelL100 : 0f) : d.instantFuelLh;

                // 0: Avg L/100 (color-coded!)
                vals[0].setText(d.avgFuelL100 > 0.05f ? String.format("%.1f", d.avgFuelL100) : "--");
                int avgCol = d.avgFuelL100 <= 0.05f ? 0xFF8FA3B3
                    : (d.avgFuelL100 <= 4.5f ? 0xFF7CFFB2
                    : (d.avgFuelL100 <= 5.8f ? 0xFFE8EEF2
                    : (d.avgFuelL100 <= 7.2f ? 0xFFFFD966 : 0xFFFF6B6B)));
                vals[0].setTextColor(avgCol);
                subs[0].setText((HudSlots.fuelSource == srcs[0] ? "✓ HUD · " : "") + "L/100 km");

                // 1: Instant fuel
                vals[1].setText(String.format("%.1f", inst));
                vals[1].setTextColor(iceOn ? 0xFFE8EEF2 : 0xFF7CFFB2);
                subs[1].setText((HudSlots.fuelSource == srcs[1] ? "✓ HUD · " : "") + (perKm ? "L/100 km" : "L/h"));

                // 2: L/kWh
                vals[2].setText(d.avgFuelLkwh > 0.05f ? String.format("%.2f", d.avgFuelLkwh) : "--");
                vals[2].setTextColor(0xFFFFD966);
                subs[2].setText(d.avgFuelLkwh > 0.05f ? ("L/kWh · " + Math.round(d.avgFuelLkwh * 745f) + " g/kWh") : "L/kWh");

                // 3: Avg Eta %
                float eta = HudSlots.avgEtaPct(d);
                vals[3].setText(eta > 1f ? (Math.round(eta) + "%") : "--");
                vals[3].setTextColor(eta >= 34f ? 0xFF7CFFB2 : 0xFFFFD966);
                subs[3].setText((HudSlots.fuelSource == srcs[3] ? "✓ HUD · " : "") + "η silnika ICE");

                // 4: EV time %
                int evT = HudSlots.evTimePct(d);
                int evMins = (int) (d.tripEvMs / 60000L);
                vals[4].setText(evT + "%");
                vals[4].setTextColor(0xFF8CCBFF);
                subs[4].setText(evMins + " min (" + d.tripEvPct + "% km)");

                // 5: Trip distance + liters
                vals[5].setText(String.format("%.1f", d.tripDistKm));
                vals[5].setTextColor(0xFFE8EEF2);
                subs[5].setText(String.format("km · %.2f L", d.tripFuelL));

                for (int i = 0; i < srcs.length; i++) {
                    boolean sel = (srcs[i] >= 0 && HudSlots.fuelSource == srcs[i]);
                    tiles[i].setBackground(box(sel ? 0xFF102432 : 0xFF141C27, sel ? 0xFF38BDF8 : 0xFF243244, dp(act, 10), dp(act, sel ? 2 : 1)));
                }
            }
        };
        showCardDialog(act, root, updater, true, b);
    }

    // =========================================================================
    // 3. eCVT MATRIX POPUP (fullscreen / non-overlapping, huge live digits + big vector icons!)
    // =========================================================================
    public static void showEcvt(final Context act, final Runnable onChanged) {
        showEcvt(act, onChanged, 0);
    }

    public static void showEcvt(final Context act, final Runnable onChanged, final int targetSlot) {
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);
        boolean wide = b[2] >= dp(act, 480);
        float cellSp = wide ? 26f : 19f;
        int icoDp = wide ? 28 : 22;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, 8);
        root.setPadding(p, p, p, p);

        TextView head = new TextView(act);
        head.setText("⚙️ Napęd eCVT — LIVE  (RPM → obroty · Nm/kW/KM → moc)");
        head.setTextColor(Color.WHITE);
        head.setTextSize(14.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(act, 4), 0, dp(act, 4), dp(act, 4));
        root.addView(head);

        // Header row with BIGGER, clearer units
        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setPadding(dp(act, 4), 0, dp(act, 4), dp(act, 4));
        String[] hCols = { "", "RPM", "Nm", "kW", "KM" };
        float[] weights = wide ? new float[] { 1.15f, 1.05f, 0.95f, 0.95f, 0.85f }
                               : new float[] { 0.85f, 1.05f, 0.95f, 0.95f, 0.85f };
        for (int c = 0; c < 5; c++) {
            TextView tv = new TextView(act);
            tv.setText(hCols[c]);
            tv.setTextColor(0xFFB0C4D4);
            tv.setTextSize(13.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(c == 0 ? Gravity.LEFT : Gravity.CENTER);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weights[c]));
            hdr.addView(tv);
        }
        root.addView(hdr);

        final String[] rowNames = { "Pojazd", "Silnik", "MG1", "MG2" };
        final String[] rowIcons = { "🚗/🛞", null, "⚡1", "⚡2" };
        final int[] rpmIds = { HudSlots.RPM_WHEELS, HudSlots.RPM_ICE, HudSlots.RPM_MG1, HudSlots.RPM_MG2 };
        final int[][] pwrIds = {
            { HudSlots.PWR_VEH_NM, HudSlots.PWR_VEH_KW, HudSlots.PWR_VEH_HP },
            { HudSlots.PWR_ICE_NM, HudSlots.PWR_ICE_KW, HudSlots.PWR_ICE_HP },
            { HudSlots.PWR_MG1_NM, HudSlots.PWR_MG1_KW, HudSlots.PWR_MG1_HP },
            { HudSlots.PWR_MG2_NM, HudSlots.PWR_MG2_KW, HudSlots.PWR_MG2_HP }
        };

        final TextView[][] cells = new TextView[4][4];
        for (int r = 0; r < 4; r++) {
            final int rr = r;
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(act, 6), dp(act, 4), dp(act, 6), dp(act, 4));
            row.setBackground(box(0xFF141C27, 0xFF243244, dp(act, 10), dp(act, 1)));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            rlp.bottomMargin = dp(act, 5);
            row.setLayoutParams(rlp);

            // Element label + BIG vector icon (stacks vertically on narrow portrait screens)
            LinearLayout el = new LinearLayout(act);
            el.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            el.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
            el.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weights[0]));
            if (rowIcons[r] == null) {
                el.addView(makeEngineIconView(act, icoDp, 0xFF7CFFB2));
            } else if ("⚡1".equals(rowIcons[r]) || "⚡2".equals(rowIcons[r])) {
                String tag = "⚡1".equals(rowIcons[r]) ? "1" : "2";
                el.addView(makeMotorIconView(act, icoDp, tag, "1".equals(tag) ? 0xFF8CCBFF : 0xFF7CFFB2));
            } else {
                TextView ic = new TextView(act);
                ic.setText(rowIcons[r]);
                ic.setTextSize(wide ? 20f : 16f);
                ic.setTextColor(Color.WHITE);
                ic.setTypeface(Typeface.DEFAULT_BOLD);
                el.addView(ic);
            }
            TextView nm = new TextView(act);
            nm.setText(wide ? (" " + rowNames[r]) : rowNames[r]);
            nm.setTextColor(0xFFE2ECF4);
            nm.setTextSize(wide ? 14f : 11f);
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            nm.setSingleLine(true);
            el.addView(nm);
            row.addView(el);

            for (int c = 0; c < 4; c++) {
                final int cc = c;
                TextView cell = new TextView(act);
                cell.setGravity(Gravity.CENTER);
                cell.setTextSize(cellSp);
                cell.setTypeface(Typeface.DEFAULT_BOLD);
                cell.setSingleLine(true);
                applyTnum(cell);
                cell.setPadding(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, weights[c + 1]);
                clp.leftMargin = dp(act, 5);
                cell.setLayoutParams(clp);
                cells[r][c] = cell;

                if (c == 0 && rpmIds[r] >= 0) {
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            HudSlots.rpmSource = rpmIds[rr];
                            HudSlots.save(act);
                            dismissActive();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                } else if (c > 0) {
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (targetSlot == 1) HudSlots.pwrSource2 = pwrIds[rr][cc - 1];
                            else HudSlots.pwrSource = pwrIds[rr][cc - 1];
                            HudSlots.save(act);
                            dismissActive();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                }
                row.addView(cell);
            }
            root.addView(row);
        }

        // Bottom row: Battery HV kW button + Close
        final TextView batBtn = addCloseBtn(act, root, "🔋 Moc baterii HV (kW)", new Runnable() {
            @Override public void run() {
                if (targetSlot == 1) HudSlots.pwrSource2 = HudSlots.PWR_BAT_KW;
                else HudSlots.pwrSource = HudSlots.PWR_BAT_KW;
                HudSlots.save(act);
                dismissActive();
                if (onChanged != null) onChanged.run();
            }
        });

        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                int wRpm = HudSlots.wheelRpm(d);
                int wNm = HudSlots.wheelNm(d);
                float wKw = HudSlots.wheelKw(d);
                float iNm = HudSlots.iceNm(d);
                float m1Kw = HudSlots.mg1Kw(d);
                float m2Kw = HudSlots.mg2Kw(d);

                String[][] txt = {
                    { fmtInt(wRpm), fmtInt(wNm), fmtDec(wKw), fmtInt(Math.round(HudSlots.hp(wKw))) },
                    { String.valueOf(d.iceRpm), fmtInt(Math.round(iNm)), fmtDec(d.icePowerKw), fmtInt(Math.round(HudSlots.hp(d.icePowerKw))) },
                    { fmtInt(d.mg1Rpm), fmtInt(Math.round(d.mg1TrqNm)), fmtDec(m1Kw), fmtInt(Math.round(HudSlots.hp(m1Kw))) },
                    { fmtInt(d.mg2Rpm), fmtInt(Math.round(d.mg2TrqNm)), fmtDec(m2Kw), fmtInt(Math.round(HudSlots.hp(m2Kw))) }
                };

                int activePwr = (targetSlot == 1) ? HudSlots.pwrSource2 : HudSlots.pwrSource;
                for (int r = 0; r < 4; r++) {
                    for (int c = 0; c < 4; c++) {
                        cells[r][c].setText(txt[r][c]);
                        boolean sel = (c == 0)
                            ? (rpmIds[r] >= 0 && rpmIds[r] == HudSlots.rpmSource)
                            : (pwrIds[r][c - 1] == activePwr);
                        int bg = sel ? (c == 0 ? 0xFF1D1433 : 0xFF0D2B1C) : 0xFF0D141F;
                        int bd = sel ? (c == 0 ? 0xFFA78BFA : 0xFF00E676) : 0xFF28374E;
                        int tc = sel ? (c == 0 ? 0xFFC4B5FD : 0xFF7CFFB2)
                            : (r == 2 ? 0xFF8CCBFF : (r == 3 ? 0xFF7CFFB2 : 0xFFE8EEF2));
                        cells[r][c].setTextColor(tc);
                        cells[r][c].setBackground(box(bg, bd, dp(act, 8), dp(act, sel ? 2 : 1)));
                    }
                }
                if (batBtn != null) {
                    boolean batSel = (activePwr == HudSlots.PWR_BAT_KW);
                    float bkw = -d.hvPowerKw;
                    batBtn.setText("🔋 Bateria HV (" + fmtDec(bkw) + " kW)");
                    batBtn.setBackground(box(batSel ? 0xFF0D2B1C : 0xFF182230, batSel ? 0xFF00E676 : 0xFF334155, dp(act, 8), dp(act, batSel ? 2 : 1)));
                }
            }
        };
        showCardDialog(act, root, updater, true, b);
    }

    // =========================================================================
    // 3b. TRIP SUMMARY & FUEL TANK POPUP (opened by tapping Speed)
    // =========================================================================
    public static void showTripSummary(final Context act, final Runnable onResetTrip, final Runnable onResetTank) {
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);
        boolean wide = b[2] > b[3] * 1.05f;
        int cols = wide ? 4 : 2;
        int rows = wide ? 2 : 4;
        float valSp = wide ? 36f : 30f;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, wide ? 10 : 8);
        root.setPadding(p, p, p, p);

        final TextView head = new TextView(act);
        head.setTextColor(Color.WHITE);
        head.setTextSize(wide ? 18f : 15.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(act, 4), 0, dp(act, 4), dp(act, 8));
        root.addView(head);

        final boolean en = HudSlots.isEn();
        final String[] icons = { "⛽", "🛣", "🌿", "📈", "💧", "🧭", "🛢", "📍" };
        final String[] names = en
            ? new String[] { "Avg Fuel", "Trip", "EV Driving", "Eff. / Brake", "Fuel Level", "Real Range", "Tank Avg", "Tank Dist" }
            : new String[] { "Śr. spalanie", "Trasa", "Jazda na EV", "Sprawność", "Poziom paliwa", "Zasięg", "Spalanie baku", "Dystans baku" };
        final LinearLayout[] tiles = new LinearLayout[8];
        final TextView[] vals = new TextView[8];
        final TextView[] subs = new TextView[8];

        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(act, wide ? 8 : 6);
            row.setLayoutParams(rlp);

            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx >= 8) break;
                LinearLayout tile = new LinearLayout(act);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(dp(act, wide ? 12 : 8), dp(act, wide ? 14 : 9), dp(act, wide ? 12 : 8), dp(act, wide ? 14 : 9));
                tile.setBackground(box(0xFF141C27, 0xFF243244, dp(act, 12), dp(act, 1)));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (c < cols - 1) tlp.rightMargin = dp(act, wide ? 10 : 6);
                tile.setLayoutParams(tlp);

                LinearLayout top = new LinearLayout(act);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                TextView ic = new TextView(act);
                ic.setText(icons[idx]);
                ic.setTextSize(wide ? 24f : 20f);
                top.addView(ic);
                TextView nm = new TextView(act);
                nm.setText(" " + names[idx]);
                nm.setTextColor(0xFFE2ECF4);
                nm.setTextSize(wide ? 16.5f : 13.5f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                nm.setSingleLine(true);
                top.addView(nm);
                tile.addView(top);

                TextView vl = new TextView(act);
                vl.setTextSize(valSp);
                vl.setTypeface(Typeface.DEFAULT_BOLD);
                vl.setGravity(Gravity.CENTER);
                vl.setPadding(0, dp(act, wide ? 6 : 3), 0, dp(act, wide ? 6 : 3));
                applyTnum(vl);
                vl.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                tile.addView(vl);
                vals[idx] = vl;

                TextView sb = new TextView(act);
                sb.setTextColor(0xFFB0C4D4);
                sb.setTextSize(wide ? 15f : 12.5f);
                sb.setTypeface(Typeface.DEFAULT_BOLD);
                sb.setGravity(Gravity.CENTER);
                tile.addView(sb);
                subs[idx] = sb;
                tiles[idx] = tile;

                row.addView(tile);
            }
            root.addView(row);
        }

        // Footer: Reset trasy | Zatankowano
        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setPadding(0, dp(act, 4), 0, 0);
        TextView btnTrip = new TextView(act);
        btnTrip.setText(en ? "Reset trip" : "Reset trasy");
        btnTrip.setTextColor(0xFFFFAB91);
        btnTrip.setTextSize(wide ? 16f : 13.5f);
        btnTrip.setTypeface(Typeface.DEFAULT_BOLD);
        btnTrip.setGravity(Gravity.CENTER);
        btnTrip.setPadding(dp(act, 10), dp(act, wide ? 13 : 10), dp(act, 10), dp(act, wide ? 13 : 10));
        btnTrip.setBackground(box(0xFF261614, 0xFF7F3228, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = dp(act, 8);
        btnTrip.setLayoutParams(lp1);
        btnTrip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onResetTrip != null) onResetTrip.run(); }
        });
        foot.addView(btnTrip);

        TextView btnTank = new TextView(act);
        btnTank.setText(en ? "Refueled" : "Zatankowano");
        btnTank.setTextColor(0xFF81D4FA);
        btnTank.setTextSize(wide ? 16f : 13.5f);
        btnTank.setTypeface(Typeface.DEFAULT_BOLD);
        btnTank.setGravity(Gravity.CENTER);
        btnTank.setPadding(dp(act, 10), dp(act, wide ? 13 : 10), dp(act, 10), dp(act, wide ? 13 : 10));
        btnTank.setBackground(box(0xFF102230, 0xFF2A5B7C, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnTank.setLayoutParams(lp2);
        btnTank.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onResetTank != null) onResetTank.run(); }
        });
        foot.addView(btnTank);
        root.addView(foot);

        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                int mins = (int) (d.tripTotalMs / 60000L);
                head.setText(String.format(en ? "🚘 Trip Summary  (%d min · %.1f km)" : "🚘 Podsumowanie jazdy  (%d min · %.1f km)", mins, d.tripDistKm));

                vals[0].setText(d.avgFuelL100 > 0.05f ? HudV3.fmtFuel(d.avgFuelL100) : "--");
                int avgCol = d.avgFuelL100 <= 0.05f ? 0xFF8FA3B3
                    : (d.avgFuelL100 <= 4.5f ? 0xFF7CFFB2
                    : (d.avgFuelL100 <= 5.8f ? 0xFFE8EEF2
                    : (d.avgFuelL100 <= 7.2f ? 0xFFFFD966 : 0xFFFF6B6B)));
                vals[0].setTextColor(avgCol);
                subs[0].setText(String.format(en ? "L/100 · burned %.2f L" : "L/100 · zużyto %.2f L", d.tripFuelL));

                vals[1].setText(String.format("%.1f km", d.tripDistKm));
                vals[1].setTextColor(0xFFE8EEF2);
                float avgSpd = d.tripTotalMs > 5000L ? (float) (d.tripDistKm / (d.tripTotalMs / 3600000.0)) : 0f;
                String cluTime = d.canTripTimeMin >= 0
                    ? String.format(" · zeg %dh%02dm", d.canTripTimeMin / 60, d.canTripTimeMin % 60) : "";
                subs[1].setText(avgSpd > 0.5f
                    ? String.format(en ? "%.0f km/h · %d m%s" : "%.0f km/h · %d min%s", avgSpd, mins, cluTime)
                    : ((en ? "Time: " : "Czas: ") + mins + " min" + cluTime));

                int evT = HudSlots.evTimePct(d);
                int evMins = (int) (d.tripEvMs / 60000L);
                vals[2].setText(evT + "%");
                vals[2].setTextColor(0xFF7CFFB2);
                subs[2].setText(evMins + " min · " + d.tripEvPct + (en ? "% dist." : "% dyst."));

                float eta = HudSlots.avgEtaPct(d);
                vals[3].setText(eta > 1f ? ("η " + Math.round(eta) + "%") : "--");
                vals[3].setTextColor(eta >= 34f ? 0xFF7CFFB2 : 0xFFFFD966);
                if (d.sessionBrakesTotal > 0) {
                    int regPct = Math.round((d.sessionBrakesPure * 100f) / d.sessionBrakesTotal);
                    subs[3].setText((en ? "Regen: " : "Reku: ") + regPct + "% (" + d.sessionBrakesPure + "/" + d.sessionBrakesTotal + ")");
                } else {
                    subs[3].setText(en ? "ICE efficiency" : "Sprawność ICE");
                }

                // Tile 4: Poziom paliwa (direct liters BIG + CAN 0x612 % underneath)
                float liters = d.fuelLiters >= 0f ? d.fuelLiters : (d.fuelLevelPct >= 0f ? (d.fuelLevelPct / 100f) * HudSlots.tankCapL : -1f);
                if (liters >= 0f) {
                    vals[4].setText(String.format("%.1f L", liters));
                    vals[4].setTextColor(d.fuelLevelPct < 15f ? 0xFFFF6B6B : (d.fuelLevelPct < 28f ? 0xFFFFD966 : 0xFF8CCBFF));
                    String canPctTag = d.canFuelRaw >= 0
                        ? String.format(" · CAN %.0f%%", (d.canFuelRaw * 100f) / 255f) : "";
                    subs[4].setText(String.format("%.0f%% z %d L%s", d.fuelLevelPct, HudSlots.tankCapL, canPctTag));
                } else {
                    vals[4].setText("--");
                    vals[4].setTextColor(0xFF8FA3B3);
                    subs[4].setText(en ? "Waiting for 7C0 2129" : "Oczekiwanie na poziom");
                }

                // Tile 5: Zasięg (our own real range BIG + factory cluster range underneath)
                if (liters >= 0f) {
                    double tAvgForRng = HudSlots.tankDistKm > 2.0 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0
                        : (d.avgFuelL100 > 2.0f ? d.avgFuelL100 : (d.canClusterAvgL100 > 1.5f ? d.canClusterAvgL100 * HudSlots.fuelCalib : 5.5));
                    int realRangeKm = Math.round((float) ((liters / Math.max(2.5, tAvgForRng)) * 100.0));
                    vals[5].setText(String.format("~%d", realRangeKm));
                    vals[5].setTextColor(realRangeKm < 80 ? 0xFFFF6B6B : (realRangeKm < 160 ? 0xFFFFD966 : 0xFF7CFFB2));
                    subs[5].setText(d.canClusterRangeKm >= 0
                        ? String.format("km · zegary %d km", d.canClusterRangeKm)
                        : "km (realny)");
                } else {
                    vals[5].setText(d.canClusterRangeKm >= 0 ? String.valueOf(d.canClusterRangeKm) : "--");
                    vals[5].setTextColor(0xFF8FA3B3);
                    subs[5].setText(d.canClusterRangeKm >= 0 ? "km (zegary)" : "--");
                }

                // Tile 6: Spalanie baku (HUD MAF avg BIG with 2 decimals + cluster 0x61A underneath)
                String cluTag = d.canClusterAvgL100 > 0.5f ? String.format("zegary: %.1f", d.canClusterAvgL100) : "L/100";
                if (HudSlots.tankDistKm > 0.2) {
                    double tAvg = (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0;
                    vals[6].setText(HudV3.fmtFuel(tAvg));
                    vals[6].setTextColor(tAvg <= 4.8 ? 0xFF7CFFB2 : (tAvg <= 6.0 ? 0xFFE8EEF2 : 0xFFFFD966));
                    subs[6].setText(String.format("%.1f L · %s", HudSlots.tankFuelL, cluTag));
                } else {
                    vals[6].setText(d.canClusterAvgL100 > 0.5f ? HudV3.fmtFuel(d.canClusterAvgL100 * HudSlots.fuelCalib) : "--");
                    vals[6].setTextColor(0xFF8FA3B3);
                    subs[6].setText(cluTag);
                }

                // Tile 7: Dystans baku (HUD km BIG + Trip A in parentheses + gap if any)
                String tripATag = d.canTripAKm >= 0f ? String.format("Trip A: %.1f", d.canTripAKm) : "";
                String gapTag = HudSlots.tankGapKm >= 0.5 ? String.format(" (+%.0f)", HudSlots.tankGapKm) : "";
                vals[7].setText(String.format("%.0f km", HudSlots.tankDistKm));
                vals[7].setTextColor(0xFFE8EEF2);
                subs[7].setText(!tripATag.isEmpty() ? (tripATag + gapTag) : (HudSlots.formatLastRefuelDate().isEmpty() ? "od tankowania" : ("od " + HudSlots.formatLastRefuelDate())));
            }
        };
        showCardDialog(act, root, updater, true, b);
    }

    /** Automatic confirmation popup shown when OBD 012F detects a >= +10% fuel jump. Never resets without confirmation! */
    public static void showRefuelConfirm(final Context act, final Runnable onChanged) {
        final ObdData d = ObdService.DATA;
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, 12);
        root.setPadding(p, p, p, p);

        final boolean en = HudSlots.isEn();
        TextView head = new TextView(act);
        head.setText(en ? "⛽ Refuel detected!" : "⛽ Wykryto tankowanie!");
        head.setTextColor(0xFF7CFFB2);
        head.setTextSize(17f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(0, 0, 0, dp(act, 6));
        root.addView(head);

        TextView added = new TextView(act);
        added.setText(String.format(en ? "Added approx. +%.1f L  (%.0f%% → %.0f%%)" : "Zatankowano ok. +%.1f L  (%.0f%% → %.0f%%)",
            d.refuelAddedLiters, d.refuelOldPct, d.refuelNewPct));
        added.setTextColor(Color.WHITE);
        added.setTextSize(15f);
        added.setTypeface(Typeface.DEFAULT_BOLD);
        added.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
        added.setBackground(box(0xFF0E2F20, 0xFF00E676, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.bottomMargin = dp(act, 8);
        added.setLayoutParams(alp);
        root.addView(added);

        // Previous tank summary before resetting
        String prevDate = HudSlots.formatLastRefuelDate();
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "Previous tank" : "Poprzedni bak");
        if (!prevDate.isEmpty()) sb.append(en ? " (since " : " (od ").append(prevDate).append(")");
        sb.append(":\n");
        if (HudSlots.tankDistKm > 0.2) {
            double tAvg = (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0;
            sb.append(String.format(en ? "• Distance: %.1f km\n• Fuel used (OBD): %.1f L\n• Average: %.1f L/100"
                : "• Dystans: %.1f km\n• Zużyto (OBD): %.1f L\n• Średnie: %.1f L/100",
                HudSlots.tankDistKm, HudSlots.tankFuelL, tAvg));
        } else {
            sb.append(en ? "• No distance recorded for previous tank" : "• Brak zapisanego dystansu z poprzedniego baku");
        }
        TextView prev = new TextView(act);
        prev.setText(sb.toString());
        prev.setTextColor(0xFFCBD5E1);
        prev.setTextSize(13.5f);
        prev.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
        prev.setBackground(box(0xFF141C27, 0xFF263547, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.bottomMargin = dp(act, 10);
        prev.setLayoutParams(plp);
        root.addView(prev);

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        TextView btnCancel = new TextView(act);
        btnCancel.setText(en ? "✕ Don't reset" : "✕ Nie resetuj");
        btnCancel.setTextColor(0xFFCBD5E1);
        btnCancel.setTextSize(13.5f);
        btnCancel.setTypeface(Typeface.DEFAULT_BOLD);
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setPadding(dp(act, 8), dp(act, 11), dp(act, 8), dp(act, 11));
        btnCancel.setBackground(box(0xFF1E293B, 0xFF3B4D63, dp(act, 9), dp(act, 1)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = dp(act, 8);
        btnCancel.setLayoutParams(clp);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.lastFuelPct = d.refuelNewPct;
                HudSlots.saveTank(act);
                d.refuelPending = false;
                dismissActive();
                if (onChanged != null) onChanged.run();
            }
        });
        btns.addView(btnCancel);

        TextView btnOk = new TextView(act);
        btnOk.setText(en ? "✓ Confirm & reset" : "✓ Potwierdź i resetuj");
        btnOk.setTextColor(0xFF042214);
        btnOk.setTextSize(13.5f);
        btnOk.setTypeface(Typeface.DEFAULT_BOLD);
        btnOk.setGravity(Gravity.CENTER);
        btnOk.setPadding(dp(act, 8), dp(act, 11), dp(act, 8), dp(act, 11));
        btnOk.setBackground(box(0xFF00E676, 0xFF7CFFB2, dp(act, 9), dp(act, 1)));
        btnOk.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f));
        btnOk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HudSlots.lastFuelPct = d.refuelNewPct;
                HudSlots.resetTank(act);
                d.refuelPending = false;
                dismissActive();
                if (onChanged != null) onChanged.run();
            }
        });
        btns.addView(btnOk);
        root.addView(btns);

        showCardDialog(act, root, null, false, b);
        if (activeDialog != null) {
            activeDialog.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                @Override public void onCancel(android.content.DialogInterface dialog) {
                    // Tapping outside or pressing Back cancels WITHOUT resetting tank stats
                    if (d.refuelPending) {
                        HudSlots.lastFuelPct = d.refuelNewPct;
                        HudSlots.saveTank(act);
                        d.refuelPending = false;
                    }
                }
            });
        }
    }

    // =========================================================================
    // 3c. UNIVERSAL 4-TAB SLOT PICKER (NAPĘD | PALIWO | TEMP | DIAG)
    //     Any of the 4 left HUD slots can display ANY parameter!
    // =========================================================================
    public static void showUniversalSlotPicker(final Context act, final int slotIdx, final Runnable onChanged) {
        showUniversalSlotPicker(act, false, slotIdx, onChanged);
    }

    public static void showUniversalSlotPicker(final Context act, final boolean targetIsEco, final int slotIdx, final Runnable onChanged) {
        final boolean en = HudSlots.isEn();
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);
        final boolean wide = b[2] > b[3] * 1.12f;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, 8);
        root.setPadding(p, p, p, p);

        if (targetIsEco) {
            LinearLayout ecoHdr = new LinearLayout(act);
            ecoHdr.setOrientation(LinearLayout.HORIZONTAL);
            ecoHdr.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams ehlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ehlp.bottomMargin = dp(act, 6);
            ecoHdr.setLayoutParams(ehlp);

            TextView eTitle = new TextView(act);
            eTitle.setText((en ? "Economizer · Slot " : "Ekonomizer · Pozycja ") + (slotIdx + 1));
            eTitle.setTextColor(0xFFE2ECF4);
            eTitle.setTextSize(13.5f);
            eTitle.setTypeface(Typeface.DEFAULT_BOLD);
            eTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            ecoHdr.addView(eTitle);

            TextView btnOff = new TextView(act);
            btnOff.setText(en ? "✕ Disable slot" : "✕ Wyłącz ten slot");
            btnOff.setTextColor(0xFFFFAB91);
            btnOff.setTextSize(12f);
            btnOff.setTypeface(Typeface.DEFAULT_BOLD);
            btnOff.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
            btnOff.setBackground(box(0xFF2A1414, 0xFF7F3228, dp(act, 8), dp(act, 1)));
            btnOff.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    HudSlots.ecoSlots[slotIdx] = -1;
                    HudSlots.save(act);
                    dismissActive();
                    if (onChanged != null) onChanged.run();
                }
            });
            ecoHdr.addView(btnOff);
            root.addView(ecoHdr);
        }

        // Top 4-tab bar
        LinearLayout tabBar = new LinearLayout(act);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tblp.bottomMargin = dp(act, 6);
        tabBar.setLayoutParams(tblp);

        final String[] tabNames = en ? new String[] { "DRIVE", "FUEL", "TEMP", "DIAG" }
                                     : new String[] { "NAPĘD", "PALIWO", "TEMP", "DIAG" };
        final TextView[] tabBtns = new TextView[4];
        final LinearLayout[] pages = new LinearLayout[4];
        int initId = targetIsEco
            ? HudSlots.ecoSlots[Math.max(0, Math.min(2, slotIdx))]
            : HudSlots.leftSlots[Math.max(0, Math.min(3, slotIdx))];
        final int[] curTab = { initId >= 0 ? HudSlots.slotCategoryTab(initId) : 0 };

        final Runnable updateTabs = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 4; i++) {
                    boolean sel = (i == curTab[0]);
                    pages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
                    tabBtns[i].setBackground(box(sel ? 0xFF0E3B25 : 0xFF152030, sel ? 0xFF00E676 : 0xFF263547, dp(act, 8), dp(act, sel ? 2 : 1)));
                    tabBtns[i].setTextColor(sel ? 0xFF7CFFB2 : 0xFF94A3B8);
                }
            }
        };

        for (int i = 0; i < 4; i++) {
            final int ti = i;
            TextView tb = new TextView(act);
            tb.setText(tabNames[i]);
            tb.setTextSize(13f);
            tb.setTypeface(Typeface.DEFAULT_BOLD);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(dp(act, 4), dp(act, 8), dp(act, 4), dp(act, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(act, 5);
            tb.setLayoutParams(lp);
            tb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { curTab[0] = ti; updateTabs.run(); }
            });
            tabBtns[i] = tb;
            tabBar.addView(tb);
        }
        root.addView(tabBar);

        // Container holding the 4 switchable pages (wraps tightly to active tab's content!)
        android.widget.FrameLayout host = new android.widget.FrameLayout(act);
        host.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(host);

        for (int i = 0; i < 4; i++) {
            pages[i] = new LinearLayout(act);
            pages[i].setOrientation(LinearLayout.VERTICAL);
            pages[i].setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
            host.addView(pages[i]);
        }

        // ---- PAGE 0: NAPĘD (5-row eCVT matrix: Układ, Koła, Silnik, MG1, MG2 x RPM/Nm/kW/KM/η% + Bat kW / η Auto) ----
        boolean ecvtWide = b[2] >= dp(act, 460);
        float cellSp = ecvtWide ? 25f : 16f;
        int icoDp = ecvtWide ? 26 : 18;
        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setPadding(dp(act, 3), 0, dp(act, 3), dp(act, 3));
        String[] hCols = { "", "RPM", "Nm", "kW", en ? "HP" : "KM", "η%" };
        float[] wts = ecvtWide ? new float[] { 0.92f, 0.98f, 0.90f, 0.90f, 0.86f, 0.84f }
                               : new float[] { 0.66f, 0.96f, 0.88f, 0.88f, 0.84f, 0.82f };
        for (int c = 0; c < 6; c++) {
            TextView tv = new TextView(act);
            tv.setText(hCols[c]);
            tv.setTextColor(0xFFB0C4D4);
            tv.setTextSize(ecvtWide ? 14f : 12f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, wts[c]));
            hdr.addView(tv);
        }
        pages[0].addView(hdr);

        final String[] rNames = en ? new String[] { "System", "Wheels", "Engine", "MG1", "MG2" }
                                   : new String[] { "Układ", "Koła", "Silnik", "MG1", "MG2" };
        final String[] rIcons = { "🚗", "@WHL", null, "⚡1", "⚡2" };
        final int[] rRpmIds = { -1, HudSlots.RPM_WHEELS, HudSlots.RPM_ICE, HudSlots.RPM_MG1, HudSlots.RPM_MG2 };
        final int[][] rPwrIds = {
            { -1,                   HudSlots.PWR_VEH_KW, HudSlots.PWR_VEH_HP, HudSlots.PWR_ETA_SYS },
            { HudSlots.PWR_WHL_NM,  HudSlots.PWR_WHL_KW, HudSlots.PWR_WHL_HP, -1 },
            { HudSlots.PWR_ICE_NM,  HudSlots.PWR_ICE_KW, HudSlots.PWR_ICE_HP, HudSlots.PWR_ETA_ICE },
            { HudSlots.PWR_MG1_NM,  HudSlots.PWR_MG1_KW, HudSlots.PWR_MG1_HP, -1 },
            { HudSlots.PWR_MG2_NM,  HudSlots.PWR_MG2_KW, HudSlots.PWR_MG2_HP, HudSlots.PWR_ETA_EV }
        };
        final TextView[][] eCells = new TextView[5][5];
        for (int r = 0; r < 5; r++) {
            final int rr = r;
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(act, 3), dp(act, 3), dp(act, 3), dp(act, 3));
            row.setBackground(box(0xFF141C27, 0xFF243244, dp(act, 9), dp(act, 1)));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(act, ecvtWide ? 58 : 47));
            rlp.bottomMargin = dp(act, 4);
            row.setLayoutParams(rlp);

            LinearLayout el = new LinearLayout(act);
            el.setOrientation(ecvtWide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            el.setGravity(Gravity.CENTER);
            el.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, wts[0]));
            if (rIcons[r] == null) el.addView(makeEngineIconView(act, icoDp, 0xFF7CFFB2));
            else if ("@WHL".equals(rIcons[r])) el.addView(makeWheelIconView(act, icoDp, 0xFFE2ECF4));
            else if ("⚡1".equals(rIcons[r]) || "⚡2".equals(rIcons[r])) {
                String tag = "⚡1".equals(rIcons[r]) ? "1" : "2";
                el.addView(makeMotorIconView(act, icoDp, tag, "1".equals(tag) ? 0xFF8CCBFF : 0xFF7CFFB2));
            } else {
                TextView ic = new TextView(act); ic.setText(rIcons[r]); ic.setTextSize(ecvtWide ? 16f : 13.5f);
                ic.setGravity(Gravity.CENTER); ic.setTextColor(Color.WHITE); el.addView(ic);
            }
            TextView nm = new TextView(act);
            nm.setText(ecvtWide ? (" " + rNames[r]) : rNames[r]);
            nm.setTextColor(0xFFE2ECF4); nm.setTextSize(ecvtWide ? 12.5f : 9.5f); nm.setTypeface(Typeface.DEFAULT_BOLD);
            nm.setGravity(Gravity.CENTER); nm.setSingleLine(true); el.addView(nm);
            row.addView(el);

            for (int c = 0; c < 5; c++) {
                final int cc = c;
                final int pId = (c == 0) ? -1 : (rPwrIds[r][c - 1] >= 0 ? HudSlots.CAT_PWR + rPwrIds[r][c - 1] : -1);
                final boolean usable = (c == 0) ? (rRpmIds[r] >= 0 && !targetIsEco) : (pId >= 0);
                TextView cell = new TextView(act);
                cell.setGravity(Gravity.CENTER); cell.setTextSize(cellSp); cell.setTypeface(Typeface.DEFAULT_BOLD);
                cell.setMaxLines(2); cell.setLineSpacing(0f, 0.86f); applyTnum(cell);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, wts[c + 1]);
                clp.leftMargin = dp(act, 3);
                cell.setLayoutParams(clp);
                eCells[r][c] = cell;
                if (usable) {
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (cc == 0) {
                                HudSlots.rpmSource = rRpmIds[rr];
                            } else if (targetIsEco) {
                                HudSlots.ecoSlots[slotIdx] = pId;
                            } else {
                                HudSlots.leftSlots[slotIdx] = pId;
                            }
                            HudSlots.save(act);
                            dismissActive();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                    if (pId >= 0) {
                        cell.setOnLongClickListener(new View.OnLongClickListener() {
                            @Override public boolean onLongClick(View v) {
                                showParamInfo(act, pId);
                                return true;
                            }
                        });
                    }
                }
                row.addView(cell);
            }
            pages[0].addView(row);
        }

        LinearLayout pwrFoot = new LinearLayout(act);
        pwrFoot.setOrientation(LinearLayout.HORIZONTAL);
        final TextView batPwrTile = new TextView(act);
        batPwrTile.setTextColor(Color.WHITE); batPwrTile.setTextSize(12.5f); batPwrTile.setTypeface(Typeface.DEFAULT_BOLD);
        batPwrTile.setGravity(Gravity.CENTER); batPwrTile.setPadding(dp(act, 6), dp(act, 8), dp(act, 6), dp(act, 8));
        LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f);
        bplp.rightMargin = dp(act, 5);
        batPwrTile.setLayoutParams(bplp);
        batPwrTile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int id = HudSlots.CAT_PWR + HudSlots.PWR_BAT_KW;
                if (targetIsEco) HudSlots.ecoSlots[slotIdx] = id; else HudSlots.leftSlots[slotIdx] = id;
                HudSlots.save(act); dismissActive(); if (onChanged != null) onChanged.run();
            }
        });
        batPwrTile.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showParamInfo(act, HudSlots.CAT_PWR + HudSlots.PWR_BAT_KW);
                return true;
            }
        });
        pwrFoot.addView(batPwrTile);

        final TextView etaAutoTile = new TextView(act);
        etaAutoTile.setTextColor(Color.WHITE); etaAutoTile.setTextSize(12.5f); etaAutoTile.setTypeface(Typeface.DEFAULT_BOLD);
        etaAutoTile.setGravity(Gravity.CENTER); etaAutoTile.setPadding(dp(act, 6), dp(act, 8), dp(act, 6), dp(act, 8));
        etaAutoTile.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        etaAutoTile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int id = HudSlots.CAT_PWR + HudSlots.PWR_ETA_AUTO;
                if (targetIsEco) HudSlots.ecoSlots[slotIdx] = id; else HudSlots.leftSlots[slotIdx] = id;
                HudSlots.save(act); dismissActive(); if (onChanged != null) onChanged.run();
            }
        });
        etaAutoTile.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showParamInfo(act, HudSlots.CAT_PWR + HudSlots.PWR_ETA_AUTO);
                return true;
            }
        });
        pwrFoot.addView(etaAutoTile);
        pages[0].addView(pwrFoot);

        // ---- PAGE 1: PALIWO (9 tiles in 3x3 grid) ----
        final int[] fIds = {
            HudSlots.CAT_FUEL + HudSlots.FUEL_AVG, HudSlots.CAT_FUEL + HudSlots.FUEL_TANK_AVG, HudSlots.CAT_FUEL + HudSlots.FUEL_INST,
            HudSlots.CAT_FUEL + HudSlots.FUEL_TANK_L, HudSlots.CAT_FUEL + HudSlots.FUEL_TANK_PCT, HudSlots.CAT_FUEL + HudSlots.FUEL_RANGE_KM,
            HudSlots.CAT_FUEL + HudSlots.FUEL_BSFC, HudSlots.CAT_FUEL + HudSlots.FUEL_ETA, HudSlots.CAT_FUEL + HudSlots.FUEL_EV_TIME
        };
        final String[] fNames = en
            ? new String[] { "📊 Trip Avg", "🛢 Tank Avg", "⛽ Instant", "⛽ Tank (L)", "⛽ Tank (%)", "🛣 Range", "🔥 BSFC", "📈 Avg η%", "🔋 EV %" }
            : new String[] { "📊 Średnie", "🛢 Od tank.", "⛽ Chwilowe", "⛽ Bak (L)", "⛽ Bak (%)", "🛣 Zasięg", "🔥 BSFC", "📈 Śr. η%", "🔋 EV %" };
        final LinearLayout[] fTiles = new LinearLayout[fIds.length];
        final TextView[] fVals = new TextView[fIds.length];
        final TextView[] fSubs = new TextView[fIds.length];
        buildMetricGrid(act, pages[1], 3, fIds, fNames, fTiles, fVals, fSubs, wide ? 30f : 23f, targetIsEco, slotIdx, onChanged);

        // ---- PAGE 2: TEMP (always 4x2: Row 1 = MG1, MG2, Inwerter, Bateria; Row 2 = Silnik, Kataliz., Kabina, Zewn.) ----
        final int[] tIds = {
            HudSlots.CAT_TEMP + HudSlots.TEMP_MG1, HudSlots.CAT_TEMP + HudSlots.TEMP_MG2,
            HudSlots.CAT_TEMP + HudSlots.TEMP_INV, HudSlots.CAT_TEMP + HudSlots.TEMP_BAT,
            HudSlots.CAT_TEMP + HudSlots.TEMP_ICE, HudSlots.CAT_TEMP + HudSlots.TEMP_CAT,
            HudSlots.CAT_TEMP + HudSlots.TEMP_INTAKE, HudSlots.CAT_TEMP + HudSlots.TEMP_AMB
        };
        final String[] tNames = en
            ? new String[] { "@M1:MG1", "@M2:MG2", "⚡ Invert.", "🔋 Battery", "@ENG:Engine", "🔥 Catal.", "@CABIN:Cabin", "🌤 Amb." }
            : new String[] { "@M1:MG1", "@M2:MG2", "⚡ Inwert.", "🔋 Bateria", "@ENG:Silnik", "🔥 Kataliz.", "@CABIN:Kabina", "🌤 Zewn." };
        final LinearLayout[] tTiles = new LinearLayout[tIds.length];
        final TextView[] tVals = new TextView[tIds.length];
        final TextView[] tSubs = new TextView[tIds.length];
        buildMetricGrid(act, pages[2], 4, tIds, tNames, tTiles, tVals, tSubs, wide ? 30f : 23f, targetIsEco, slotIdx, onChanged);

        // ---- PAGE 3: DIAG (11 tiles: Gas Pedal + ICE Throttle separate!) ----
        final int[] dIds = {
            HudSlots.DIAG_IGN, HudSlots.DIAG_AUX12V, HudSlots.DIAG_EGR, HudSlots.DIAG_STFT, HudSlots.DIAG_LTFT,
            HudSlots.DIAG_LOAD, HudSlots.DIAG_PEDAL, HudSlots.DIAG_THROTTLE, HudSlots.DIAG_HV_AMP, HudSlots.DIAG_HV_VOLT, HudSlots.DIAG_REGEN_PCT
        };
        final String[] dNames = en
            ? new String[] { "@PLUG:Ignition", "🔋 12V Aux", "♻ EGR", "💧 STFT", "💧 LTFT", "⚙ Load", "🦶 Pedal", "🔧 Throttle", "🔋 HV Amp", "⚡ HV Volt", "♻ Regen" }
            : new String[] { "@PLUG:Zapłon", "🔋 12V Aux", "♻ EGR", "💧 STFT", "💧 LTFT", "⚙ Obciąż.", "🦶 Gaz", "🔧 Przepust.", "🔋 Prąd HV", "⚡ Napięcie", "♻ Ham.reku" };
        final LinearLayout[] dTiles = new LinearLayout[dIds.length];
        final TextView[] dVals = new TextView[dIds.length];
        final TextView[] dSubs = new TextView[dIds.length];
        buildMetricGrid(act, pages[3], wide ? 4 : 3, dIds, dNames, dTiles, dVals, dSubs, wide ? 27f : 21f, targetIsEco, slotIdx, onChanged);

        // Subtle long-press hint at the bottom
        TextView hint = new TextView(act);
        hint.setText(en ? "ℹ Hold any parameter for description & typical values"
                        : "ℹ Przytrzymaj dowolny parametr, aby zobaczyć opis i typowe wartości");
        hint.setTextColor(0xFF64748B);
        hint.setTextSize(10.5f);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(act, 6), 0, 0);
        root.addView(hint);

        updateTabs.run();

        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                int selId = targetIsEco ? HudSlots.ecoSlots[slotIdx] : HudSlots.leftSlots[slotIdx];

                // Update Page 0 (5-row eCVT matrix)
                int wRpm = HudSlots.wheelRpm(d), wNm = HudSlots.wheelNm(d);
                float sysKw = HudSlots.sysKw(d), wKw = HudSlots.wheelKw(d);
                float iNm = HudSlots.iceNm(d), m1Kw = HudSlots.mg1Kw(d), m2Kw = HudSlots.mg2Kw(d);
                int eSys = HudSlots.etaSysLivePct(d);
                int eIce = HudSlots.etaIceLivePct(d);
                int eEv  = HudSlots.etaEvLivePct(d);
                String[][] txt = {
                    { "—", "—", fmtDec(sysKw), fmtInt(Math.round(HudSlots.hp(sysKw))), eSys > 0 ? (eSys + "%") : "--" },
                    { fmtInt(wRpm), fmtInt(wNm), fmtDec(wKw), fmtInt(Math.round(HudSlots.hp(wKw))), "—" },
                    { String.valueOf(d.iceRpm), fmtInt(Math.round(iNm)), fmtDec(d.icePowerKw), fmtInt(Math.round(HudSlots.hp(d.icePowerKw))), eIce > 0 ? (eIce + "%") : "--" },
                    { fmtInt(d.mg1Rpm), fmtInt(Math.round(d.mg1TrqNm)), fmtDec(m1Kw), fmtInt(Math.round(HudSlots.hp(m1Kw))), "—" },
                    { fmtInt(d.mg2Rpm), fmtInt(Math.round(d.mg2TrqNm)), fmtDec(m2Kw), fmtInt(Math.round(HudSlots.hp(m2Kw))), eEv > 0 ? (eEv + "%") : "--" }
                };
                for (int r = 0; r < 5; r++) {
                    for (int c = 0; c < 5; c++) {
                        int pId = (c > 0 && rPwrIds[r][c - 1] >= 0) ? (HudSlots.CAT_PWR + rPwrIds[r][c - 1]) : -1;
                        boolean usable = (c == 0) ? (rRpmIds[r] >= 0 && !targetIsEco) : (pId >= 0);
                        boolean sel = usable && ((c == 0) ? (rRpmIds[r] == HudSlots.rpmSource) : (selId == pId));
                        String otherTag = (c > 0 && usable && !sel) ? usedElsewhereTag(pId, targetIsEco, slotIdx) : null;
                        String valTxt = txt[r][c];
                        if (c > 0 && usable && (sel || otherTag != null)) {
                            String tag = sel ? (targetIsEco ? "\n✓ EKO" : "\n✓ SLOT") : ("\n● " + otherTag);
                            android.text.SpannableString ss = new android.text.SpannableString(valTxt + tag);
                            ss.setSpan(new android.text.style.RelativeSizeSpan(0.46f), valTxt.length(), ss.length(),
                                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            eCells[r][c].setText(ss);
                        } else {
                            eCells[r][c].setText(valTxt);
                        }
                        if (!usable) {
                            eCells[r][c].setTextColor(0xFF3E4C5E);
                            eCells[r][c].setBackground(box(0xFF0A0F17, 0xFF192330, dp(act, 6), dp(act, 1)));
                        } else {
                            eCells[r][c].setTextColor(sel ? (c == 0 ? 0xFFC4B5FD : 0xFF7CFFB2)
                                : (otherTag != null ? 0xFFFFE066 : (r == 3 ? 0xFF8CCBFF : (r == 4 ? 0xFF7CFFB2 : 0xFFE8EEF2))));
                            int bg = sel ? (c == 0 ? 0xFF1D1433 : 0xFF0D2B1C) : (otherTag != null ? 0xFF2B220B : 0xFF0D141F);
                            int bd = sel ? (c == 0 ? 0xFFA78BFA : 0xFF00E676) : (otherTag != null ? 0xFFFFC400 : 0xFF28374E);
                            eCells[r][c].setBackground(box(bg, bd, dp(act, 6), dp(act, (sel || otherTag != null) ? 2 : 1)));
                        }
                    }
                }
                int batId = HudSlots.CAT_PWR + HudSlots.PWR_BAT_KW;
                boolean batSel = (selId == batId);
                String batOther = batSel ? null : usedElsewhereTag(batId, targetIsEco, slotIdx);
                batPwrTile.setText((en ? "🔋 HV Battery (" : "🔋 Bateria HV (") + fmtDec(-d.hvPowerKw) + " kW)"
                    + (batSel ? " · ✓" : (batOther != null ? (" · ● " + batOther) : "")));
                batPwrTile.setTextColor(batSel ? 0xFF7CFFB2 : (batOther != null ? 0xFFFFE066 : Color.WHITE));
                batPwrTile.setBackground(box(batSel ? 0xFF0D2B1C : (batOther != null ? 0xFF2B220B : 0xFF141C27),
                    batSel ? 0xFF00E676 : (batOther != null ? 0xFFFFC400 : 0xFF28374E), dp(act, 8), dp(act, (batSel || batOther != null) ? 2 : 1)));

                int eaId = HudSlots.CAT_PWR + HudSlots.PWR_ETA_AUTO;
                boolean eaSel = (selId == eaId);
                String eaOther = eaSel ? null : usedElsewhereTag(eaId, targetIsEco, slotIdx);
                int eAuto = eIce > 0 ? eIce : eEv;
                etaAutoTile.setText("📈 η Auto (" + (eAuto > 0 ? (eAuto + "%") : "--") + ")"
                    + (eaSel ? " · ✓" : (eaOther != null ? (" · ● " + eaOther) : "")));
                etaAutoTile.setTextColor(eaSel ? 0xFF7CFFB2 : (eaOther != null ? 0xFFFFE066 : Color.WHITE));
                etaAutoTile.setBackground(box(eaSel ? 0xFF0D2B1C : (eaOther != null ? 0xFF2B220B : 0xFF141C27),
                    eaSel ? 0xFF00E676 : (eaOther != null ? 0xFFFFC400 : 0xFF28374E), dp(act, 8), dp(act, (eaSel || eaOther != null) ? 2 : 1)));

                // Update Page 1 (Paliwo)
                boolean iceOn = d.iceRpm >= 100;
                boolean perKm = d.speedKmh >= 3 || !iceOn;
                float inst = (perKm ? (iceOn ? d.instantFuelL100 : 0f) : d.instantFuelLh) * HudSlots.fuelCalib;
                double tAvg = HudSlots.tankDistKm > 0.2 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0 : 0.0;
                float lit = d.fuelLiters >= 0f ? d.fuelLiters : (d.fuelLevelPct >= 0f ? (d.fuelLevelPct / 100f) * HudSlots.tankCapL : -1f);
                float refAvg = tAvg > 2.0 ? (float) tAvg : (d.avgFuelL100 > 2.0f ? d.avgFuelL100 : 5.5f);
                int rng = lit >= 0f ? Math.round((lit / Math.max(2.5f, refAvg)) * 100f) : -1;
                float eta = HudSlots.avgEtaPct(d);
                float pctCan = d.canFuelRaw >= 0 ? (d.canFuelRaw / 2.55f) : d.fuelLevelPct;

                fVals[0].setText(d.avgFuelL100 > 0.05f ? HudV3.fmtFuel(d.avgFuelL100) : "--"); fSubs[0].setText("L/100");
                fVals[1].setText(tAvg > 0.1 ? HudV3.fmtFuel(tAvg) : "--"); fSubs[1].setText(String.format("L/100 · %.0f km", HudSlots.tankDistKm));
                fVals[2].setText(HudV3.fmtFuel(inst)); fSubs[2].setText(perKm ? "L/100" : "L/h");
                fVals[3].setText(lit >= 0f ? String.format("%.1f L", lit) : "--"); fSubs[3].setText((en ? "of " : "z ") + HudSlots.tankCapL + " L");
                fVals[4].setText(pctCan >= 0f ? Math.round(pctCan) + "%" : "--"); fSubs[4].setText(d.canFuelRaw >= 0 ? "CAN 612" : "7C0 2129");
                fVals[5].setText(rng >= 0 ? (rng + " km") : "--"); fSubs[5].setText(en ? "real range" : "realny");
                fVals[6].setText(d.instantBsfcGkwh > 100f ? String.valueOf(Math.round(d.instantBsfcGkwh)) : "--"); fSubs[6].setText("g/kWh");
                fVals[7].setText(eta > 1f ? (Math.round(eta) + "%") : "--"); fSubs[7].setText(en ? "ICE efficiency" : "sprawność ICE");
                fVals[8].setText(HudSlots.evTimePct(d) + "%"); fSubs[8].setText((d.tripEvMs / 60000L) + " min EV");
                for (int i = 0; i < fIds.length; i++) {
                    String ot = (fIds[i] == selId) ? null : usedElsewhereTag(fIds[i], targetIsEco, slotIdx);
                    if (fIds[i] == selId) fSubs[i].setText(targetIsEco ? "✓ EKO" : "✓ SLOT");
                    else if (ot != null) fSubs[i].setText("● " + ot);
                    styleMetricTile(act, fTiles[i], fVals[i], fSubs[i], fIds[i] == selId, ot != null, 0xFF7CFFB2);
                }

                // Update Page 2 (Temp: Row 1 = MG1, MG2, Inwerter, Bateria; Row 2 = Silnik, Kataliz., Kabina, Zewn.)
                int[] tv = { d.mg1TempC, d.mg2TempC, d.invTempC, d.hvTempMaxC, d.iceTempC, d.catTempC, d.hvIntakeTempC, d.ambTempC };
                for (int i = 0; i < tIds.length; i++) {
                    String ot = (tIds[i] == selId) ? null : usedElsewhereTag(tIds[i], targetIsEco, slotIdx);
                    tVals[i].setText(tv[i] > -90 ? (tv[i] + "°") : "--");
                    tSubs[i].setText(tIds[i] == selId ? (targetIsEco ? "✓ EKO" : "✓ SLOT") : (ot != null ? ("● " + ot) : "°C"));
                    int vc = 0xFFE8EEF2;
                    if (tv[i] > -90) {
                        if ((i == 4 && tv[i] >= HudSlots.iceAlarmTempC) || (i == 3 && tv[i] >= 42)) vc = 0xFFFF6B6B;
                        else if ((i == 4 && tv[i] < 55) || (i == 3 && tv[i] < 15) || (i == 7 && tv[i] < 4)) vc = 0xFF8CCBFF;
                        else vc = 0xFF7CFFB2;
                    }
                    styleMetricTile(act, tTiles[i], tVals[i], tSubs[i], tIds[i] == selId, ot != null, vc);
                }

                // Update Page 3 (Diag)
                dVals[0].setText(d.iceRpm >= 100 ? (Math.round(d.ignTimingDeg) + "°") : "--"); dSubs[0].setText(en ? "advance" : "wyprzedzenie");
                dVals[1].setText(d.aux12vV > 5f ? String.format("%.1fV", d.aux12vV) : "--"); dSubs[1].setText(en ? "12V aux" : "aku 12V");
                dVals[2].setText(d.egrPct >= 0f ? (Math.round(d.egrPct) + "%") : "--"); dSubs[2].setText(en ? "valve 012C" : "zawór 012C");
                dVals[3].setText(String.format("%+.1f%%", d.stftPct)); dSubs[3].setText(en ? "short trim" : "krótka kor.");
                dVals[4].setText(String.format("%+.1f%%", d.ltftPct)); dSubs[4].setText(en ? "long trim" : "długa kor.");
                dVals[5].setText(Math.round(d.iceLoadPct) + "%"); dSubs[5].setText(en ? "ICE load" : "obciąż. ICE");
                dVals[6].setText(Math.round(d.accelPedalPct) + "%"); dSubs[6].setText(en ? "gas pedal" : "pedał gazu");
                dVals[7].setText(Math.round(d.throttlePct) + "%"); dSubs[7].setText(en ? "ICE throttle" : "przepustnica");
                dVals[8].setText(String.format("%+.0f A", -d.hvCurrentA)); dSubs[8].setText(en ? "HV current" : "prąd HV");
                dVals[9].setText(d.hvVoltageV > 50f ? (Math.round(d.hvVoltageV) + " V") : "--"); dSubs[9].setText(en ? "HV voltage" : "napięcie HV");
                int rp = d.sessionBrakesTotal > 0 ? Math.round((d.sessionBrakesPure * 100f) / d.sessionBrakesTotal) : -1;
                dVals[10].setText(rp >= 0 ? (rp + "%") : "--"); dSubs[10].setText(d.sessionBrakesTotal + (en ? " brakes" : " hamowań"));
                for (int i = 0; i < dIds.length; i++) {
                    String ot = (dIds[i] == selId) ? null : usedElsewhereTag(dIds[i], targetIsEco, slotIdx);
                    if (dIds[i] == selId) dSubs[i].setText(targetIsEco ? "✓ EKO" : "✓ SLOT");
                    else if (ot != null) dSubs[i].setText("● " + ot);
                    styleMetricTile(act, dTiles[i], dVals[i], dSubs[i], dIds[i] == selId, ot != null, 0xFF8CCBFF);
                }
            }
        };
        showCardDialog(act, root, updater, true, b);
    }

    /** Returns "SLOT 1..4" or "EKO 1..3" if parameter id is already used in another slot, else null. */
    private static String usedElsewhereTag(int id, boolean targetIsEco, int currentSlotIdx) {
        if (id < 0) return null;
        for (int k = 0; k < 4; k++) {
            if (!targetIsEco && k == currentSlotIdx) continue;
            if (HudSlots.leftSlots[k] == id) return "SLOT " + (k + 1);
        }
        for (int k = 0; k < 3; k++) {
            if (targetIsEco && k == currentSlotIdx) continue;
            if (HudSlots.ecoSlots[k] == id) return "EKO " + (k + 1);
        }
        return null;
    }

    /** Crisp info card shown on long-press of any parameter tile/cell. */
    private static void showParamInfo(Context act, int paramId) {
        String[] info = HudSlots.describeParam(paramId);
        Context dCtx = dialogContext(act);
        AlertDialog dlg = new AlertDialog.Builder(dCtx)
            .setTitle("ℹ " + info[0])
            .setMessage(info[1])
            .setPositiveButton("OK", null)
            .create();
        applyOverlayTypeIfNeeded(act, dlg);
        dlg.show();
    }

    private static void buildMetricGrid(final Context act, LinearLayout parent, int cols,
            final int[] ids, String[] names, LinearLayout[] tiles, TextView[] vals, TextView[] subs,
            float valSp, final boolean targetIsEco, final int slotIdx, final Runnable onChanged) {
        int rows = (ids.length + cols - 1) / cols;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (r < rows - 1) rlp.bottomMargin = dp(act, 5);
            row.setLayoutParams(rlp);
            for (int c = 0; c < cols; c++) {
                final int idx = r * cols + c;
                if (idx >= ids.length) {
                    View sp = new View(act);
                    sp.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
                    row.addView(sp);
                    continue;
                }
                LinearLayout tile = new LinearLayout(act);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(dp(act, 4), dp(act, 6), dp(act, 4), dp(act, 6));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (c < cols - 1) tlp.rightMargin = dp(act, 4);
                tile.setLayoutParams(tlp);

                // Header: render exact HUD vector icon when prefixed with @ENG:/@CABIN:/@M1:/@M2:
                String raw = names[idx];
                if (raw.startsWith("@")) {
                    int colon = raw.indexOf(':');
                    String tag = raw.substring(1, colon);
                    String lbl = raw.substring(colon + 1);
                    LinearLayout hdr = new LinearLayout(act);
                    hdr.setOrientation(LinearLayout.HORIZONTAL);
                    hdr.setGravity(Gravity.CENTER);
                    View icoV;
                    int icDp = cols >= 4 ? 14 : 16;
                    if ("ENG".equals(tag)) icoV = makeEngineIconView(act, icDp, 0xFF7CFFB2);
                    else if ("CABIN".equals(tag)) icoV = makeCabinIconView(act, icDp, 0xFFE2ECF4);
                    else if ("PLUG".equals(tag)) icoV = makeSparkPlugIconView(act, icDp, 0xFF8CCBFF);
                    else if ("M1".equals(tag)) icoV = makeMotorIconView(act, icDp, "1", 0xFF8CCBFF);
                    else icoV = makeMotorIconView(act, icDp, "2", 0xFF7CFFB2);
                    hdr.addView(icoV);
                    TextView nm = new TextView(act);
                    nm.setText(" " + lbl); nm.setTextColor(0xFFE2ECF4); nm.setTextSize(cols >= 4 ? 10.5f : 12f);
                    nm.setTypeface(Typeface.DEFAULT_BOLD); nm.setSingleLine(true);
                    hdr.addView(nm);
                    tile.addView(hdr);
                } else {
                    TextView nm = new TextView(act);
                    nm.setText(raw); nm.setTextColor(0xFFE2ECF4); nm.setTextSize(cols >= 4 ? 10.5f : 11.5f);
                    nm.setTypeface(Typeface.DEFAULT_BOLD); nm.setSingleLine(true);
                    tile.addView(nm);
                }

                TextView vl = new TextView(act);
                vl.setTextSize(valSp); vl.setTypeface(Typeface.DEFAULT_BOLD);
                vl.setGravity(Gravity.CENTER); vl.setSingleLine(true); applyTnum(vl);
                vl.setPadding(0, dp(act, 2), 0, dp(act, 1));
                tile.addView(vl);

                TextView sb = new TextView(act);
                sb.setTextColor(0xFF94A3B8); sb.setTextSize(9.5f); sb.setTypeface(Typeface.DEFAULT_BOLD);
                sb.setGravity(Gravity.CENTER); sb.setSingleLine(true);
                tile.addView(sb);

                tile.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (targetIsEco) HudSlots.ecoSlots[slotIdx] = ids[idx];
                        else HudSlots.leftSlots[slotIdx] = ids[idx];
                        HudSlots.save(act);
                        dismissActive();
                        if (onChanged != null) onChanged.run();
                    }
                });
                tile.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        showParamInfo(act, ids[idx]);
                        return true;
                    }
                });
                tiles[idx] = tile; vals[idx] = vl; subs[idx] = sb;
                row.addView(tile);
            }
            parent.addView(row);
        }
    }

    private static void styleMetricTile(Context act, LinearLayout tile, TextView val, TextView sub, boolean sel, boolean usedOther, int col) {
        val.setTextColor(col);
        if (sel) {
            sub.setTextColor(0xFF7CFFB2);
            tile.setBackground(box(0xFF0E2F20, 0xFF00E676, dp(act, 9), dp(act, 2)));
        } else if (usedOther) {
            sub.setTextColor(0xFFFFE066);
            tile.setBackground(box(0xFF2B220B, 0xFFFFC400, dp(act, 9), dp(act, 2)));
        } else {
            sub.setTextColor(0xFF94A3B8);
            tile.setBackground(box(0xFF141C27, 0xFF243244, dp(act, 9), dp(act, 1)));
        }
    }

    // =========================================================================
    // 3d. ECO-REPORT & ECONOMIZER BAR CONTENT POPUP (tapping Economizer bar!)
    // =========================================================================
    public static void showEcoReport(final Context act, final Runnable onChanged) {
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, 10);
        root.setPadding(p, p, p, p);

        final boolean en = HudSlots.isEn();
        TextView head = new TextView(act);
        head.setText(en ? "📊 Economizer & Braking Report" : "📊 Ekonomizer i Raport Hamowań");
        head.setTextColor(Color.WHITE);
        head.setTextSize(15f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(act, 2), 0, dp(act, 2), dp(act, 8));
        root.addView(head);

        // 3 customizable Economizer bar slot chips (tap to pick ANY parameter or turn off; long-press for description!)
        TextView subLbl = new TextView(act);
        subLbl.setText(en ? "Bar parameters (tap = change/off · hold = info):"
                          : "Parametry na pasku (klik = zmień/wyłącz · przytrzymaj = opis):");
        subLbl.setTextColor(0xFF94A3B8);
        subLbl.setTextSize(11.5f);
        subLbl.setPadding(dp(act, 2), 0, dp(act, 2), dp(act, 5));
        root.addView(subLbl);

        LinearLayout chipRow = new LinearLayout(act);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        crlp.bottomMargin = dp(act, 10);
        chipRow.setLayoutParams(crlp);

        final TextView[] chips = new TextView[3];
        final Runnable refreshChips = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 3; i++) {
                    int id = HudSlots.ecoSlots[i];
                    boolean on = (id >= 0);
                    chips[i].setText((on ? "✓ " : "○ ") + HudSlots.shortLabel(id));
                    chips[i].setTextColor(on ? 0xFF7CFFB2 : 0xFF94A3B8);
                    chips[i].setBackground(box(on ? 0xFF0E3B25 : 0xFF152030, on ? 0xFF00E676 : 0xFF2A3A4F, dp(act, 9), dp(act, on ? 2 : 1)));
                }
            }
        };
        for (int i = 0; i < 3; i++) {
            final int ci = i;
            TextView ch = new TextView(act);
            ch.setTextSize(12.5f);
            ch.setTypeface(Typeface.DEFAULT_BOLD);
            ch.setGravity(Gravity.CENTER);
            ch.setSingleLine(true);
            ch.setPadding(dp(act, 5), dp(act, 10), dp(act, 5), dp(act, 10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.leftMargin = dp(act, 5);
            ch.setLayoutParams(clp);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showUniversalSlotPicker(act, true, ci, onChanged);
                }
            });
            ch.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    int id = HudSlots.ecoSlots[ci];
                    if (id >= 0) showParamInfo(act, id);
                    return true;
                }
            });
            chips[i] = ch;
            chipRow.addView(ch);
        }
        refreshChips.run();
        root.addView(chipRow);

        // Session regen braking summary banner
        final TextView tvSummary = new TextView(act);
        tvSummary.setTextColor(0xFFE8EEF2);
        tvSummary.setTextSize(14f);
        tvSummary.setTypeface(Typeface.DEFAULT_BOLD);
        tvSummary.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
        tvSummary.setBackground(box(0xFF141C27, 0xFF263547, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(act, 8);
        tvSummary.setLayoutParams(slp);
        root.addView(tvSummary);

        // List of recent braking events (outer dialog ScrollView handles scrolling when list grows!)
        final LinearLayout listBox = new LinearLayout(act);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(listBox);

        Runnable updater = new Runnable() {
            int lastCount = -1;
            @Override public void run() {
                ObdData d = ObdService.DATA;
                float eta = HudSlots.avgEtaPct(d);
                if (d.sessionBrakesTotal > 0) {
                    int pct = Math.round((d.sessionBrakesPure * 100f) / d.sessionBrakesTotal);
                    tvSummary.setText(String.format(en ? "♻ Braking: %d/%d pure regen (%d%%)  ·  Avg η: %s"
                        : "♻ Hamowania: %d/%d czystym reku (%d%%)  ·  Śr. η: %s",
                        d.sessionBrakesPure, d.sessionBrakesTotal, pct, eta > 1f ? (Math.round(eta) + "%") : "--"));
                } else {
                    tvSummary.setText((en ? "♻ No braking events yet  ·  Avg η: " : "♻ Brak zarejestrowanych hamowań w tej sesji  ·  Śr. η: ")
                        + (eta > 1f ? (Math.round(eta) + "%") : "--"));
                }
                java.util.List<ObdData.BrakeEvent> list = d.getBrakeHistoryCopy();
                int sz = list.size();
                if (sz != lastCount) {
                    lastCount = sz;
                    listBox.removeAllViews();
                    if (sz == 0) {
                        TextView emp = new TextView(act);
                        emp.setText(en ? "Brake while driving to see your energy recovery score."
                                       : "Wykonaj hamowanie podczas jazdy, aby zobaczyć ocenę odzysku energii.");
                        emp.setTextColor(0xFF8FA3B3);
                        emp.setTextSize(12.5f);
                        emp.setPadding(dp(act, 4), dp(act, 8), dp(act, 4), dp(act, 8));
                        listBox.addView(emp);
                    } else {
                        for (int i = sz - 1; i >= Math.max(0, sz - 12); i--) {
                            ObdData.BrakeEvent ev = list.get(i);
                            TextView row = new TextView(act);
                            String badge = ev.pureRegen ? (en ? "✓ 100% REGEN" : "✓ 100% REKU")
                                : (ev.avgRegenPct + (en ? "% regen" : "% reku"));
                            row.setText(String.format("%d → %d km/h  ·  %.1f s  ·  %s",
                                ev.startSpeed, ev.endSpeed, ev.durationTenths / 10f, badge));
                            row.setTextColor(ev.pureRegen ? 0xFF7CFFB2 : (ev.avgRegenPct >= 75 ? 0xFFFFD966 : 0xFFFF8A8A));
                            row.setTextSize(13.5f);
                            row.setTypeface(Typeface.DEFAULT_BOLD);
                            row.setPadding(dp(act, 10), dp(act, 7), dp(act, 10), dp(act, 7));
                            row.setBackground(box(ev.pureRegen ? 0xFF0E261A : 0xFF231814,
                                ev.pureRegen ? 0xFF1F5C3A : 0xFF5C2820, dp(act, 8), dp(act, 1)));
                            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                            rlp.bottomMargin = dp(act, 5);
                            row.setLayoutParams(rlp);
                            listBox.addView(row);
                        }
                    }
                }
            }
        };
        showCardDialog(act, root, updater, true, b);
    }

    // =========================================================================
    // 4. CLEAN CARD-BASED DTC READER POPUP
    // =========================================================================
    public static void showDtc(final Context act, final Runnable onScan, final Runnable onClear) {
        final boolean isOverlay = !(act instanceof Activity);
        final int[] b = computePopupBounds(act, isOverlay);
        final boolean wide = b[2] > b[3] * 0.9f;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(act, wide ? 16 : 12);
        root.setPadding(p, p, p, p);

        final TextView head = new TextView(act);
        head.setText("🔍 Diagnostyka błędów (DTC)");
        head.setTextColor(Color.WHITE);
        head.setTextSize(wide ? 21f : 16f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(act, 2), 0, dp(act, 2), dp(act, wide ? 10 : 6));
        root.addView(head);

        final TextView statusBanner = new TextView(act);
        statusBanner.setTextSize(wide ? 16.5f : 13.5f);
        statusBanner.setTypeface(Typeface.DEFAULT_BOLD);
        statusBanner.setPadding(dp(act, wide ? 14 : 10), dp(act, wide ? 12 : 8), dp(act, wide ? 14 : 10), dp(act, wide ? 12 : 8));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sblp.bottomMargin = dp(act, wide ? 12 : 8);
        statusBanner.setLayoutParams(sblp);
        root.addView(statusBanner);

        final LinearLayout listBox = new LinearLayout(act);
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);

        // Action row: Scan + Clear + Close
        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(act, wide ? 12 : 8);
        btns.setLayoutParams(blp);

        TextView btnScan = new TextView(act);
        btnScan.setText("🔍 Skanuj");
        btnScan.setTextColor(0xFF8CCBFF);
        btnScan.setTextSize(wide ? 16.5f : 14f);
        btnScan.setTypeface(Typeface.DEFAULT_BOLD);
        btnScan.setGravity(Gravity.CENTER);
        btnScan.setPadding(dp(act, 10), dp(act, wide ? 14 : 10), dp(act, 10), dp(act, wide ? 14 : 10));
        btnScan.setBackground(box(0xFF0E2438, 0xFF38BDF8, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = dp(act, 8);
        btnScan.setLayoutParams(lp1);
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onScan != null) onScan.run(); }
        });
        btns.addView(btnScan);

        TextView btnClr = new TextView(act);
        btnClr.setText("🗑 Kasuj");
        btnClr.setTextColor(0xFFFF8A8A);
        btnClr.setTextSize(wide ? 16.5f : 14f);
        btnClr.setTypeface(Typeface.DEFAULT_BOLD);
        btnClr.setGravity(Gravity.CENTER);
        btnClr.setPadding(dp(act, 10), dp(act, wide ? 14 : 10), dp(act, 10), dp(act, wide ? 14 : 10));
        btnClr.setBackground(box(0xFF331114, 0xFFFF5252, dp(act, 10), dp(act, 1)));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.rightMargin = dp(act, 8);
        btnClr.setLayoutParams(lp2);
        btnClr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onClear != null) onClear.run(); }
        });
        btns.addView(btnClr);

        TextView btnClose = new TextView(act);
        btnClose.setText("Zamknij");
        btnClose.setTextColor(Color.WHITE);
        btnClose.setTextSize(wide ? 16.5f : 14f);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setGravity(Gravity.CENTER);
        btnClose.setPadding(dp(act, 14), dp(act, wide ? 14 : 10), dp(act, 14), dp(act, wide ? 14 : 10));
        btnClose.setBackground(box(0xFF1E293B, 0xFF3B4D63, dp(act, 10), dp(act, 1)));
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissActive(); }
        });
        btns.addView(btnClose);
        root.addView(btns);

        final int[] lastHash = { Integer.MIN_VALUE };
        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                java.util.List<String> codes = d.getDtcCopy();
                int h = (d.dtcBusy ? 1 : 0) + 31 * codes.hashCode() + 97 * (d.dtcStatus != null ? d.dtcStatus.hashCode() : 0);
                if (h == lastHash[0]) return;
                lastHash[0] = h;

                if (d.dtcBusy) {
                    statusBanner.setText("⏳ " + (d.dtcStatus != null ? d.dtcStatus : "Skanowanie ECU..."));
                    statusBanner.setTextColor(0xFFFFD966);
                    statusBanner.setBackground(box(0xFF2B210B, 0xFFFFC400, dp(act, 9), dp(act, 1)));
                } else if (!codes.isEmpty()) {
                    statusBanner.setText("⚠ Wykryto błędów: " + codes.size() + " (" + d.dtcStatus + ")");
                    statusBanner.setTextColor(0xFFFF8A8A);
                    statusBanner.setBackground(box(0xFF361013, 0xFFFF5252, dp(act, 9), dp(act, 1)));
                } else {
                    statusBanner.setText("✅ " + (d.dtcStatus != null && !d.dtcStatus.isEmpty() ? d.dtcStatus : "Brak błędów — kliknij Skanuj"));
                    statusBanner.setTextColor(0xFF7CFFB2);
                    statusBanner.setBackground(box(0xFF0E2B1B, 0xFF00E676, dp(act, 9), dp(act, 1)));
                }

                listBox.removeAllViews();
                for (String raw : codes) {
                    LinearLayout card = new LinearLayout(act);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
                    card.setBackground(box(0xFF261013, 0xFFB83232, dp(act, 9), dp(act, 1)));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    clp.bottomMargin = dp(act, 6);
                    card.setLayoutParams(clp);

                    String line = raw == null ? "" : raw.trim();
                    int sep = line.indexOf(" - ");
                    if (sep < 0) sep = line.indexOf(" — ");
                    if (sep < 0) sep = line.indexOf(' ');
                    String code = sep > 0 ? line.substring(0, sep).trim() : line;
                    String desc = sep > 0 ? line.substring(sep).replaceFirst("^[\\s\\-—:]+", "").trim() : "";

                    TextView tvCode = new TextView(act);
                    tvCode.setText(code);
                    tvCode.setTextColor(0xFFFF6B6B);
                    tvCode.setTextSize(wide ? 23f : 18f);
                    tvCode.setTypeface(Typeface.DEFAULT_BOLD);
                    card.addView(tvCode);

                    if (!desc.isEmpty()) {
                        TextView tvDesc = new TextView(act);
                        tvDesc.setText(desc);
                        tvDesc.setTextColor(0xFFE2ECF4);
                        tvDesc.setTextSize(wide ? 16f : 13.5f);
                        tvDesc.setPadding(0, dp(act, 3), 0, 0);
                        card.addView(tvDesc);
                    }
                    listBox.addView(card);
                }
            }
        };
        showCardDialog(act, root, updater, false, b);
    }

    // =========================================================================
    // 5. GRAPHICAL HV BATTERY HEALTH & TESTS POPUP (4 TABS: BLOCKS / SOH / LOAD / HISTORY)
    // =========================================================================
    public static void showBattery(final Context act, final Runnable onRefresh) {
        final Context dCtx = dialogContext(act);
        final boolean en = HudSlots.isEn();
        LinearLayout root = new LinearLayout(dCtx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10));

        // Header: universal title + live ΔV badge
        LinearLayout hdr = new LinearLayout(dCtx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(dCtx, 8);
        hdr.setLayoutParams(hlp);

        TextView title = new TextView(dCtx);
        title.setText(en ? "🔋 HV Battery" : "🔋 Bateria HV");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(title);

        final TextView badgeDelta = new TextView(dCtx);
        badgeDelta.setTextSize(14f);
        badgeDelta.setTypeface(Typeface.DEFAULT_BOLD);
        badgeDelta.setPadding(dp(dCtx, 10), dp(dCtx, 4), dp(dCtx, 10), dp(dCtx, 4));
        hdr.addView(badgeDelta);
        root.addView(hdr);

        // 4 top tabs right inside the main HV Battery window
        LinearLayout tabRow = new LinearLayout(dCtx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        trlp.bottomMargin = dp(dCtx, 8);
        tabRow.setLayoutParams(trlp);
        String[] tabNames = en
            ? new String[]{"🔋 14 Blocks", "🧪 Capacity", "⚡ Load 5s", "📊 History"}
            : new String[]{"🔋 14 bloków", "🧪 Pojemność", "⚡ Obciążenie", "📊 Historia"};
        final TextView[] tabBtns = new TextView[4];
        final LinearLayout[] pages = new LinearLayout[4];
        final int[] curTab = {0};

        for (int i = 0; i < 4; i++) {
            final int ti = i;
            TextView tb = new TextView(dCtx);
            tb.setText(tabNames[i]);
            tb.setTextSize(13f);
            tb.setTypeface(Typeface.DEFAULT_BOLD);
            tb.setGravity(Gravity.CENTER);
            tb.setSingleLine(true);
            tb.setPadding(dp(dCtx, 6), dp(dCtx, 9), dp(dCtx, 6), dp(dCtx, 9));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) blp.leftMargin = dp(dCtx, 5);
            tb.setLayoutParams(blp);
            tabBtns[i] = tb;
            tabRow.addView(tb);

            LinearLayout pg = new LinearLayout(dCtx);
            pg.setOrientation(LinearLayout.VERTICAL);
            pg.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            pages[i] = pg;
            tb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    curTab[0] = ti;
                    for (int k = 0; k < 4; k++) {
                        pages[k].setVisibility(k == ti ? View.VISIBLE : View.GONE);
                        tabBtns[k].setTextColor(k == ti ? 0xFFF8FAFC : 0xFF94A3B8);
                        tabBtns[k].setBackground(box(k == ti ? 0xFF1E3A5F : 0xFF141E2B,
                            k == ti ? 0xFF38BDF8 : 0xFF223042, dp(dCtx, 8), dp(dCtx, 1)));
                    }
                }
            });
        }
        for (int k = 0; k < 4; k++) {
            tabBtns[k].setTextColor(k == 0 ? 0xFFF8FAFC : 0xFF94A3B8);
            tabBtns[k].setBackground(box(k == 0 ? 0xFF1E3A5F : 0xFF141E2B,
                k == 0 ? 0xFF38BDF8 : 0xFF223042, dp(dCtx, 8), dp(dCtx, 1)));
        }
        root.addView(tabRow);
        for (int k = 0; k < 4; k++) root.addView(pages[k]);

        // ================= TAB 0: 14 BLOCKS =================
        LinearLayout kpiRow = new LinearLayout(dCtx);
        kpiRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        klp.bottomMargin = dp(dCtx, 8);
        kpiRow.setLayoutParams(klp);

        final TextView[] kpiVals = new TextView[4];
        String[] kpiLbls = en
            ? new String[]{"SOC", "VOLTAGE", "CURRENT", "TEMP / F"}
            : new String[]{"SOC", "NAPIĘCIE", "PRĄD", "TEMP / W"};
        for (int i = 0; i < 4; i++) {
            LinearLayout k = new LinearLayout(dCtx);
            k.setOrientation(LinearLayout.VERTICAL);
            k.setGravity(Gravity.CENTER);
            k.setPadding(dp(dCtx, 6), dp(dCtx, 7), dp(dCtx, 6), dp(dCtx, 7));
            k.setBackground(box(0xFF141E2B, 0xFF223042, dp(dCtx, 10), dp(dCtx, 1)));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) ilp.leftMargin = dp(dCtx, 6);
            k.setLayoutParams(ilp);

            TextView l = new TextView(dCtx);
            l.setText(kpiLbls[i]);
            l.setTextColor(0xFF94A3B8);
            l.setTextSize(12f);
            l.setTypeface(Typeface.DEFAULT_BOLD);
            k.addView(l);

            TextView v = new TextView(dCtx);
            v.setText("--");
            v.setTextColor(0xFFF1F5F9);
            v.setTextSize(23f);
            v.setTypeface(Typeface.DEFAULT_BOLD);
            k.addView(v);
            kpiVals[i] = v;
            kpiRow.addView(k);
        }
        pages[0].addView(kpiRow);

        final TextView tvPassiveBar = new TextView(dCtx);
        tvPassiveBar.setTextColor(0xFF7CFFB2);
        tvPassiveBar.setTextSize(13f);
        tvPassiveBar.setTypeface(Typeface.DEFAULT_BOLD);
        tvPassiveBar.setGravity(Gravity.CENTER);
        tvPassiveBar.setPadding(dp(dCtx, 8), dp(dCtx, 5), dp(dCtx, 8), dp(dCtx, 5));
        tvPassiveBar.setBackground(box(0xFF0E2233, 0xFF224563, dp(dCtx, 8), dp(dCtx, 1)));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pblp.bottomMargin = dp(dCtx, 6);
        tvPassiveBar.setLayoutParams(pblp);
        pages[0].addView(tvPassiveBar);

        final View barsView = new View(dCtx) {
            final Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            final android.graphics.RectF r = new android.graphics.RectF();

            @Override protected void onMeasure(int wSpec, int hSpec) {
                int w = MeasureSpec.getSize(wSpec);
                setMeasuredDimension(w, dp(dCtx, 285));
            }

            @Override protected void onDraw(Canvas c) {
                ObdData d = ObdService.DATA;
                float w = getWidth(), h = getHeight();
                float colGap = dp(dCtx, 14);
                float colW = (w - colGap) * 0.5f;
                float rowH = h / 7f;
                float barH = Math.min(dp(dCtx, 15), rowH * 0.48f);

                float minV = 99f, maxV = 0f;
                boolean hasBlocks = false;
                for (int i = 0; i < 14; i++) {
                    if (d.batBlockV[i] > 5f) {
                        hasBlocks = true;
                        if (d.batBlockV[i] < minV) minV = d.batBlockV[i];
                        if (d.batBlockV[i] > maxV) maxV = d.batBlockV[i];
                    }
                }
                if (!hasBlocks) {
                    pt.setColor(0xFF94A3B8);
                    pt.setTextSize(dp(dCtx, 16));
                    pt.setTextAlign(Paint.Align.CENTER);
                    pt.setTypeface(Typeface.DEFAULT_BOLD);
                    String msg = d.connected
                        ? (d.batCheckStatus.isEmpty() ? (en ? "Reading 14 blocks..." : "Odczyt 14 bloków...") : d.batCheckStatus)
                        : (en ? "Connect OBD-II (READY) to inspect blocks" : "Połącz OBD-II (READY), aby odczytać bloki");
                    c.drawText(msg, w * 0.5f, h * 0.5f, pt);
                    return;
                }

                float scaleMin = Math.max(10f, minV - 0.10f);
                float scaleSpan = Math.max(0.24f, (maxV - scaleMin) + 0.03f);

                for (int i = 0; i < 14; i++) {
                    int col = i / 7;
                    int row = i % 7;
                    float x0 = col * (colW + colGap);
                    float cy = (row + 0.5f) * rowH;

                    float bv = d.batBlockV[i];
                    int ir = d.batBlockMohm[i];
                    float drop = maxV - bv;
                    int barCol, txtCol;
                    if (i == d.batMinIdx && (maxV - minV) >= 0.06f) {
                        barCol = 0xFFFF5252; txtCol = 0xFFFF8A8A;
                    } else if (i == d.batMaxIdx) {
                        barCol = 0xFF38BDF8; txtCol = 0xFF7DD3FC;
                    } else if (drop >= 0.18f || ir >= 29) {
                        barCol = 0xFFFF5252; txtCol = 0xFFFF8A8A;
                    } else if (drop >= 0.09f || ir >= 25) {
                        barCol = 0xFFFFC400; txtCol = 0xFFFFD966;
                    } else {
                        barCol = 0xFF00E676; txtCol = 0xFFE2ECF4;
                    }

                    pt.setTypeface(Typeface.MONOSPACE);
                    pt.setTextSize(dp(dCtx, 14));
                    pt.setTextAlign(Paint.Align.LEFT);
                    pt.setColor(0xFF94A3B8);
                    c.drawText(String.format("B%02d", i + 1), x0, cy + dp(dCtx, 5), pt);

                    float irW = dp(dCtx, 42);
                    float vW = dp(dCtx, 56);
                    float trackX1 = x0 + dp(dCtx, 36);
                    float trackX2 = x0 + colW - vW - irW - dp(dCtx, 6);

                    if (trackX2 > trackX1 + dp(dCtx, 16)) {
                        r.set(trackX1, cy - barH * 0.5f, trackX2, cy + barH * 0.5f);
                        pf.setColor(0xFF16202C);
                        c.drawRoundRect(r, dp(dCtx, 4), dp(dCtx, 4), pf);

                        float frac = Math.max(0.12f, Math.min(1f, (bv - scaleMin) / scaleSpan));
                        r.set(trackX1, cy - barH * 0.5f, trackX1 + (trackX2 - trackX1) * frac, cy + barH * 0.5f);
                        pf.setColor(barCol);
                        c.drawRoundRect(r, dp(dCtx, 4), dp(dCtx, 4), pf);
                    }

                    pt.setTypeface(Typeface.DEFAULT_BOLD);
                    pt.setTextSize(dp(dCtx, 17));
                    pt.setTextAlign(Paint.Align.RIGHT);
                    pt.setColor(txtCol);
                    c.drawText(String.format("%.2f", bv), x0 + colW - irW - dp(dCtx, 4), cy + dp(dCtx, 6), pt);

                    pt.setTypeface(Typeface.DEFAULT_BOLD);
                    pt.setTextSize(dp(dCtx, 13));
                    pt.setColor(0xFF94A3B8);
                    c.drawText(ir > 0 ? (ir + "mΩ") : "--", x0 + colW, cy + dp(dCtx, 5), pt);
                }
            }
        };
        pages[0].addView(barsView);

        TextView legend = new TextView(dCtx);
        legend.setText(en
            ? "🔵 MAX   🟢 OK (≤0.09V)   🟡 Weaker   🔴 Weakest (MIN)"
            : "🔵 MAX   🟢 OK (≤0.09V)   🟡 Słabszy   🔴 Najsłabszy (MIN)");
        legend.setTextColor(0xFF94A3B8);
        legend.setTextSize(12f);
        legend.setGravity(Gravity.CENTER);
        legend.setPadding(0, dp(dCtx, 4), 0, dp(dCtx, 4));
        pages[0].addView(legend);
        addCloseBtn(dCtx, pages[0], en ? "↻ Refresh 14 blocks + IR" : "↻ Odśwież 14 bloków + mΩ", onRefresh);

        // ================= TAB 1: CAPACITY SOH TEST (52% -> 42%) =================
        final TextView[] capChecks = new TextView[5];
        LinearLayout chkGrid = new LinearLayout(dCtx);
        chkGrid.setOrientation(LinearLayout.VERTICAL);
        for (int rIdx = 0; rIdx < 2; rIdx++) {
            LinearLayout rRow = new LinearLayout(dCtx);
            rRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp2.bottomMargin = dp(dCtx, 5);
            rRow.setLayoutParams(rlp2);
            for (int cIdx = 0; cIdx < 2; cIdx++) {
                int idx = rIdx * 2 + cIdx;
                TextView tv = new TextView(dCtx);
                tv.setTextSize(13f);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setPadding(dp(dCtx, 8), dp(dCtx, 7), dp(dCtx, 8), dp(dCtx, 7));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (cIdx > 0) clp.leftMargin = dp(dCtx, 6);
                tv.setLayoutParams(clp);
                capChecks[idx] = tv;
                rRow.addView(tv);
            }
            chkGrid.addView(rRow);
        }
        TextView tvLoadChk = new TextView(dCtx);
        tvLoadChk.setTextSize(13.5f);
        tvLoadChk.setTypeface(Typeface.DEFAULT_BOLD);
        tvLoadChk.setPadding(dp(dCtx, 10), dp(dCtx, 8), dp(dCtx, 10), dp(dCtx, 8));
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lclp.bottomMargin = dp(dCtx, 8);
        tvLoadChk.setLayoutParams(lclp);
        capChecks[4] = tvLoadChk;
        chkGrid.addView(tvLoadChk);
        pages[1].addView(chkGrid);

        TextView capTip = new TextView(dCtx);
        capTip.setText(en
            ? "Tip: Turn on A/C at LO (min temp) + MAX blower + headlights + rear defogger (NO heat — avoids starting ICE!). Test auto-starts at ≥ 8 A and finishes at 42% SOC."
            : "Wskazówka: włącz klimę A/C na LO (min. temp.) + dmuchawę MAX + światła + ogrzewanie tylnej szyby (NIE grzanie — żeby nie odpalić ICE!). Test ruszy sam przy ≥ 8 A i zakończy się przy 42% SOC.");
        capTip.setTextColor(0xFFCBD5E1);
        capTip.setTextSize(12.5f);
        capTip.setPadding(dp(dCtx, 10), dp(dCtx, 8), dp(dCtx, 10), dp(dCtx, 8));
        capTip.setBackground(box(0xFF0E2233, 0xFF224563, dp(dCtx, 8), dp(dCtx, 1)));
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ctlp.bottomMargin = dp(dCtx, 8);
        capTip.setLayoutParams(ctlp);
        pages[1].addView(capTip);

        final TextView tvCapLive = new TextView(dCtx);
        tvCapLive.setTextColor(0xFFF8FAFC);
        tvCapLive.setTextSize(17f);
        tvCapLive.setTypeface(Typeface.DEFAULT_BOLD);
        tvCapLive.setGravity(Gravity.CENTER);
        tvCapLive.setPadding(dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12));
        tvCapLive.setBackground(box(0xFF141E2B, 0xFF2B3E56, dp(dCtx, 10), dp(dCtx, 1)));
        LinearLayout.LayoutParams clvlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clvlp.bottomMargin = dp(dCtx, 8);
        tvCapLive.setLayoutParams(clvlp);
        pages[1].addView(tvCapLive);

        LinearLayout capBtns = new LinearLayout(dCtx);
        capBtns.setOrientation(LinearLayout.HORIZONTAL);
        final TextView btnCapStart = new TextView(dCtx);
        btnCapStart.setText(en ? "▶ ARM / START SOH TEST" : "▶ UZBRÓJ / START TESTU SOH");
        btnCapStart.setTextColor(0xFF052E16);
        btnCapStart.setTextSize(14f);
        btnCapStart.setTypeface(Typeface.DEFAULT_BOLD);
        btnCapStart.setGravity(Gravity.CENTER);
        btnCapStart.setPadding(dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12));
        btnCapStart.setBackground(box(0xFF00E676, 0xFF7CFFB2, dp(dCtx, 9), dp(dCtx, 1)));
        btnCapStart.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f));
        btnCapStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ObdData d = ObdService.DATA;
                d.batTestMode = 1;
                d.capTestStatus = en ? "Armed — waiting for conditions (≥8 A)..." : "Uzbrojony — czekam na warunki (≥8 A)...";
            }
        });
        capBtns.addView(btnCapStart);

        TextView btnCapStop = new TextView(dCtx);
        btnCapStop.setText(en ? "✖ Stop" : "✖ Przerwij");
        btnCapStop.setTextColor(0xFFF8FAFC);
        btnCapStop.setTextSize(14f);
        btnCapStop.setTypeface(Typeface.DEFAULT_BOLD);
        btnCapStop.setGravity(Gravity.CENTER);
        btnCapStop.setPadding(dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12));
        btnCapStop.setBackground(box(0xFF1E293B, 0xFF475569, dp(dCtx, 9), dp(dCtx, 1)));
        LinearLayout.LayoutParams cslp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cslp.leftMargin = dp(dCtx, 8);
        btnCapStop.setLayoutParams(cslp);
        btnCapStop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ObdService.DATA.batTestMode = 0;
                ObdService.DATA.capTestStatus = en ? "Cancelled" : "Anulowano";
            }
        });
        capBtns.addView(btnCapStop);
        pages[1].addView(capBtns);

        // ================= TAB 2: 5s HIGH-LOAD WEAK BLOCK TEST =================
        TextView loadTip = new TextView(dCtx);
        loadTip.setText(en
            ? "5-second high-load test: arm the test, then draw ≥ 12 kW EV (smooth EV acceleration or D + brake + gas) for 5 s. Polls all 14 blocks at max rate to catch the weakest cell."
            : "5-sekundowy test obciążeniowy: uzbrój test i utrzymaj ≥ 12 kW na EV (płynne przyspieszenie EV lub D + hamulec + gaz) przez 5 s. Szybki odczyt 14 bloków wyłapie najsłabsze ogniwo.");
        loadTip.setTextColor(0xFFCBD5E1);
        loadTip.setTextSize(13f);
        loadTip.setPadding(dp(dCtx, 10), dp(dCtx, 9), dp(dCtx, 10), dp(dCtx, 9));
        loadTip.setBackground(box(0xFF0E2233, 0xFF224563, dp(dCtx, 8), dp(dCtx, 1)));
        LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ltlp.bottomMargin = dp(dCtx, 10);
        loadTip.setLayoutParams(ltlp);
        pages[2].addView(loadTip);

        final TextView tvLoadLive = new TextView(dCtx);
        tvLoadLive.setTextColor(0xFFF8FAFC);
        tvLoadLive.setTextSize(18f);
        tvLoadLive.setTypeface(Typeface.DEFAULT_BOLD);
        tvLoadLive.setGravity(Gravity.CENTER);
        tvLoadLive.setPadding(dp(dCtx, 12), dp(dCtx, 16), dp(dCtx, 12), dp(dCtx, 16));
        tvLoadLive.setBackground(box(0xFF141E2B, 0xFF2B3E56, dp(dCtx, 10), dp(dCtx, 1)));
        LinearLayout.LayoutParams llvlp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llvlp.bottomMargin = dp(dCtx, 10);
        tvLoadLive.setLayoutParams(llvlp);
        pages[2].addView(tvLoadLive);

        LinearLayout loadBtns = new LinearLayout(dCtx);
        loadBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView btnLoadStart = new TextView(dCtx);
        btnLoadStart.setText(en ? "⚡ ARM 5s LOAD TEST" : "⚡ UZBRÓJ TEST 5s");
        btnLoadStart.setTextColor(0xFF2B1A00);
        btnLoadStart.setTextSize(14f);
        btnLoadStart.setTypeface(Typeface.DEFAULT_BOLD);
        btnLoadStart.setGravity(Gravity.CENTER);
        btnLoadStart.setPadding(dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12));
        btnLoadStart.setBackground(box(0xFFFFC400, 0xFFFFE066, dp(dCtx, 9), dp(dCtx, 1)));
        btnLoadStart.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f));
        btnLoadStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ObdData d = ObdService.DATA;
                d.batTestMode = 4;
                d.loadTestPeakA = 0f;
                d.loadTestMaxDv = 0f;
                d.loadTestMinBlk = -1;
                d.loadTestStatus = en ? "Armed — draw ≥ 12 kW EV!" : "Uzbrojony — daj ≥ 12 kW na EV!";
            }
        });
        loadBtns.addView(btnLoadStart);

        TextView btnLoadStop = new TextView(dCtx);
        btnLoadStop.setText(en ? "✖ Stop" : "✖ Reset");
        btnLoadStop.setTextColor(0xFFF8FAFC);
        btnLoadStop.setTextSize(14f);
        btnLoadStop.setTypeface(Typeface.DEFAULT_BOLD);
        btnLoadStop.setGravity(Gravity.CENTER);
        btnLoadStop.setPadding(dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12));
        btnLoadStop.setBackground(box(0xFF1E293B, 0xFF475569, dp(dCtx, 9), dp(dCtx, 1)));
        LinearLayout.LayoutParams lslp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lslp.leftMargin = dp(dCtx, 8);
        btnLoadStop.setLayoutParams(lslp);
        btnLoadStop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ObdService.DATA.batTestMode = 0;
                ObdService.DATA.loadTestStatus = "";
            }
        });
        loadBtns.addView(btnLoadStop);
        pages[2].addView(loadBtns);

        // ================= TAB 3: HISTORY & SUMMARY =================
        final TextView tvHistSummary = new TextView(dCtx);
        tvHistSummary.setTextColor(0xFF7CFFB2);
        tvHistSummary.setTextSize(16f);
        tvHistSummary.setTypeface(Typeface.DEFAULT_BOLD);
        tvHistSummary.setGravity(Gravity.CENTER);
        tvHistSummary.setPadding(dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12));
        tvHistSummary.setBackground(box(0xFF0D2618, 0xFF00E676, dp(dCtx, 10), dp(dCtx, 1)));
        LinearLayout.LayoutParams hslp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hslp.bottomMargin = dp(dCtx, 8);
        tvHistSummary.setLayoutParams(hslp);
        pages[3].addView(tvHistSummary);

        final TextView tvHistList = new TextView(dCtx);
        tvHistList.setTextColor(0xFFE2ECF4);
        tvHistList.setTextSize(14f);
        tvHistList.setTypeface(Typeface.MONOSPACE);
        tvHistList.setPadding(dp(dCtx, 12), dp(dCtx, 10), dp(dCtx, 12), dp(dCtx, 10));
        tvHistList.setBackground(box(0xFF141E2B, 0xFF223042, dp(dCtx, 10), dp(dCtx, 1)));
        pages[3].addView(tvHistList);

        Runnable updater = new Runnable() {
            @Override public void run() {
                ObdData d = ObdService.DATA;
                boolean live = d.connected;
                kpiVals[0].setText(live && d.socPct > 0.5f ? Math.round(d.socPct) + "%" : "--");
                kpiVals[0].setTextColor(d.socPct < 45f ? 0xFFFF8A8A : (d.socPct <= 72f ? 0xFF7CFFB2 : 0xFF60A5FA));
                kpiVals[1].setText(live && d.hvVoltageV > 10f ? String.format("%.1fV", d.hvVoltageV) : "--");
                float cur = -d.hvCurrentA;
                kpiVals[2].setText(live ? String.format("%+.1fA", cur) : "--");
                kpiVals[2].setTextColor(cur > 0.5f ? 0xFF7DD3FC : (cur < -0.5f ? 0xFFFFD966 : 0xFFE2ECF4));
                kpiVals[3].setText(live && d.hvTempMaxC > -90 ? (d.hvTempMaxC + "° · " + d.hvFanSpeed) : "--");

                float showAh = d.passiveCapAh > 0.5f ? d.passiveCapAh : HudSlots.savedPassiveCapAh;
                float showSoh = d.passiveSohPct > 5f ? d.passiveSohPct : HudSlots.savedPassiveSohPct;
                String sohStr = showAh > 0.5f
                    ? String.format("SOH ~%.0f%% (%.2f Ah)", showSoh, showAh)
                    : (en ? "SOH: drive EV to estimate" : "SOH w tle: zbieram z jazdy EV");
                String loadStr = d.batMaxLoadDv > 0.01f
                    ? String.format(" · Max ΔV(obc): %.2fV (B%02d)", d.batMaxLoadDv, d.batMaxLoadMinBlk)
                    : "";
                tvPassiveBar.setText(sohStr + loadStr);

                float minV = 99f, maxV = 0f;
                for (int i = 0; i < 14; i++) {
                    if (d.batBlockV[i] > 5f) {
                        if (d.batBlockV[i] < minV) minV = d.batBlockV[i];
                        if (d.batBlockV[i] > maxV) maxV = d.batBlockV[i];
                    }
                }
                if (maxV > 5f) {
                    float dv = maxV - minV;
                    String state = dv <= 0.20f ? "OK" : (dv <= 0.35f ? "UWAGA" : "SŁABA");
                    if (en) state = dv <= 0.20f ? "OK" : (dv <= 0.35f ? "WARN" : "WEAK");
                    badgeDelta.setText(String.format("ΔV %.2f V · %s", dv, state));
                    if (dv <= 0.20f) {
                        badgeDelta.setTextColor(0xFF7CFFB2);
                        badgeDelta.setBackground(box(0xFF0D3520, 0xFF00E676, dp(dCtx, 99), dp(dCtx, 1)));
                    } else if (dv <= 0.35f) {
                        badgeDelta.setTextColor(0xFFFFD966);
                        badgeDelta.setBackground(box(0xFF33270A, 0xFFFFC400, dp(dCtx, 99), dp(dCtx, 1)));
                    } else {
                        badgeDelta.setTextColor(0xFFFF8A8A);
                        badgeDelta.setBackground(box(0xFF3A0D10, 0xFFFF5252, dp(dCtx, 99), dp(dCtx, 1)));
                    }
                } else {
                    badgeDelta.setText(en ? "No data" : "Brak danych");
                    badgeDelta.setTextColor(0xFF94A3B8);
                    badgeDelta.setBackground(box(0xFF151B22, 0xFF33414D, dp(dCtx, 99), dp(dCtx, 1)));
                }
                barsView.invalidate();

                // Update Tab 1: Capacity SOH Test checklist & live state
                boolean cSpd = live && d.speedKmh == 0;
                boolean cIce = live && d.iceRpm < 100;
                boolean cTmp = live && (d.hvTempMaxC <= -90 || (d.hvTempMaxC >= 10 && d.hvTempMaxC <= 42));
                boolean cSoc = live && d.socPct >= 52f;
                boolean cAmp = live && d.hvCurrentA >= 8.0f;
                String[] cTxt = {
                    (cSpd ? "✓ " : "✖ ") + (en ? "Stopped (0 km/h)" : "Auto stoi (0 km/h)"),
                    (cIce ? "✓ " : "✖ ") + (en ? "ICE OFF (0 RPM)" : "Silnik ICE zgaszony"),
                    (cTmp ? "✓ " : "! ") + "Temp. HV: " + (d.hvTempMaxC > -90 ? (d.hvTempMaxC + "°C") : "--"),
                    (cSoc ? "✓ " : "! ") + String.format("SOC: %.0f%% (≥52%%)", d.socPct),
                    (cAmp ? "✓ " : "⏳ ") + String.format(en ? "HV Load: %.1f A (target ≥ 8 A)" : "Obciążenie HV: %.1f A (cel ≥ 8 A)", Math.max(0f, d.hvCurrentA))
                };
                boolean[] cOk = {cSpd, cIce, cTmp, cSoc, cAmp};
                for (int i = 0; i < 5; i++) {
                    capChecks[i].setText(cTxt[i]);
                    capChecks[i].setTextColor(cOk[i] ? 0xFF7CFFB2 : 0xFFFFD966);
                    capChecks[i].setBackground(box(cOk[i] ? 0xFF0D2B1C : 0xFF2B220B,
                        cOk[i] ? 0xFF00E676 : 0xFFFFC400, dp(dCtx, 8), dp(dCtx, 1)));
                }
                if (d.batTestMode == 2) {
                    float dsoc = Math.max(0f, d.capTestStartSoc - d.socPct);
                    float goal = Math.max(1f, d.capTestStartSoc - 42f);
                    int pctDone = Math.min(100, Math.round((dsoc / goal) * 100f));
                    tvCapLive.setText(String.format("⏳ POMIAR %d%%  (%.0f%% → %.0f%% → 42%%)\nPrąd: %.1f A · Oddano: %.2f Ah · ΔV: %.2f V",
                        pctDone, d.capTestStartSoc, d.socPct, Math.max(0f, d.hvCurrentA), d.capTestAh, d.batDeltaV));
                    tvCapLive.setTextColor(0xFF7DD3FC);
                } else if (d.batTestMode == 3) {
                    float evKm = (d.capTestResultAh * 201.6f * 0.23f) / 105f;
                    tvCapLive.setText(String.format("✅ WYNIK: %.2f Ah · SOH %.0f%%\nZasięg EV ~%.1f km · Max ΔV: %.2f V (B%02d)",
                        d.capTestResultAh, d.capTestResultSoh, evKm, d.capTestMaxDv, Math.max(1, d.capTestMinBlk)));
                    tvCapLive.setTextColor(0xFF7CFFB2);
                } else {
                    String st = d.capTestStatus.isEmpty()
                        ? (cSoc ? (en ? "Press ARM, then turn on A/C LO + MAX + lights" : "Kliknij UZBRÓJ i włącz klimę LO + MAX + światła")
                                : (en ? "Charge to ≥52% SOC first (D + brake + light gas)" : "Podładuj najpierw do ≥52% SOC (D + hamulec + lekki gaz)"))
                        : d.capTestStatus;
                    tvCapLive.setText(st);
                    tvCapLive.setTextColor(0xFFE2ECF4);
                }

                // Update Tab 2: 5s Load Test
                if (d.batTestMode == 4) {
                    tvLoadLive.setText(String.format("⚡ CZEKAM NA MOC ≥ 12 kW\nTeraz: %.1f kW (%.0f A) · ΔV: %.2f V",
                        Math.max(0f, d.hvPowerKw), Math.max(0f, d.hvCurrentA), d.batDeltaV));
                    tvLoadLive.setTextColor(0xFFFFD966);
                } else if (d.batTestMode == 5) {
                    long left = Math.max(0L, 5000L - (System.currentTimeMillis() - d.loadTestStartMs));
                    tvLoadLive.setText(String.format("🔥 TRZYMAJ! Pozostało %.1f s\nSzczyt: %.0f A · Max ΔV: %.2f V (B%02d)",
                        left / 1000f, d.loadTestPeakA, d.loadTestMaxDv, Math.max(1, d.loadTestMinBlk)));
                    tvLoadLive.setTextColor(0xFFFF8A8A);
                } else if (d.batTestMode == 6) {
                    String blk = d.loadTestMinBlk > 0 ? String.format("B%02d", d.loadTestMinBlk) : "--";
                    tvLoadLive.setText(String.format("✅ %s\nNajsłabszy: %s · Śr. IR: %d mΩ",
                        d.loadTestStatus, blk, d.loadTestAvgMohm));
                    tvLoadLive.setTextColor(0xFF7CFFB2);
                } else {
                    tvLoadLive.setText(String.format("Moc EV: %.1f kW (%.0f A) · SOC: %.0f%%\nKliknij UZBRÓJ, aby rozpocząć 5s test",
                        Math.max(0f, d.hvPowerKw), Math.max(0f, d.hvCurrentA), d.socPct));
                    tvLoadLive.setTextColor(0xFFE2ECF4);
                }

                // Update Tab 3: History
                float bestAh = d.capTestResultAh > 0.5f ? d.capTestResultAh : showAh;
                float bestSoh = d.capTestResultSoh > 5f ? d.capTestResultSoh : showSoh;
                if (bestAh > 0.5f) {
                    float evKm = (bestAh * 201.6f * 0.23f) / 105f;
                    tvHistSummary.setText(String.format("Pojemność: %.2f Ah · SOH ~%.0f%%\nRealny zasięg EV (65→42%%): ~%.1f km",
                        bestAh, bestSoh, evKm));
                } else {
                    tvHistSummary.setText(en ? "Run Capacity test or drive EV to estimate SOH"
                                             : "Wykonaj test Pojemności lub pojeździj na EV");
                }
                String hist = HudSlots.batTestHistory == null ? "" : HudSlots.batTestHistory;
                if (hist.isEmpty()) {
                    tvHistList.setText(en ? "No saved tests yet." : "Brak zapisanych testów.\nWyniki testów SOH i 5s zapiszą się tu automatycznie.");
                } else {
                    String[] rowsH = hist.split(";");
                    StringBuilder sbH = new StringBuilder();
                    for (int i = 0; i < rowsH.length; i++) {
                        if (rowsH[i].isEmpty()) continue;
                        if (sbH.length() > 0) sbH.append("\n");
                        sbH.append("• ").append(rowsH[i].replace("|", " · "));
                    }
                    tvHistList.setText(sbH.toString());
                }
            }
        };
        showCardDialog(act, root, updater);
    }

    private static TextView addCloseBtn(Context act, LinearLayout root, String leftText, final Runnable leftAction) {
        // Outside-tap & Back button dismiss all popups — no redundant "Zamknij" button!
        if (leftText == null) return null;
        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(act, 6);
        foot.setLayoutParams(flp);

        TextView leftBtn = new TextView(act);
        leftBtn.setText(leftText);
        leftBtn.setTextColor(0xFF7CFFB2);
        leftBtn.setTextSize(12.5f);
        leftBtn.setTypeface(Typeface.DEFAULT_BOLD);
        leftBtn.setGravity(Gravity.CENTER);
        leftBtn.setPadding(dp(act, 10), dp(act, 9), dp(act, 10), dp(act, 9));
        leftBtn.setBackground(box(0xFF1E293B, 0xFF334155, dp(act, 8), dp(act, 1)));
        leftBtn.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        leftBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (leftAction != null) leftAction.run(); }
        });
        foot.addView(leftBtn);
        root.addView(foot);
        return leftBtn;
    }

    private static String fmtInt(int v) {
        return v < 0 ? ("−" + (-v)) : String.valueOf(v);
    }

    private static String fmtDec(float v) {
        String s = Math.abs(v) < 9.95f ? String.format("%.1f", Math.abs(v)) : String.valueOf(Math.round(Math.abs(v)));
        if (v < -0.05f) return "−" + s;
        if (v > 0.05f) return "+" + s;
        return "0";
    }
}
