package pl.bartek.aurishud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Custom Hybrid-Assistant-inspired cockpit HUD drawn with Canvas for razor-sharp rendering
 * on both high-DPI phones and 340x720 Android head unit Split-Screen.
 */
public class HudView extends View {
    public interface OnActionListener {
        void onBtButtonClick();
        void onOptionsButtonClick();
        void onDtcButtonClick();
        void onFanButtonClick();
        void onLogButtonClick();
        void onLogLongClick();
    }

    private OnActionListener listener;
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTextBold = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF topStatusRect = new RectF();
    private final RectF btnBt = new RectF();
    private final RectF btnDtc = new RectF();
    private final RectF btnFan = new RectF();
    private final RectF btnLog = new RectF();
    private final RectF rectTmp = new RectF();
    private final Path arrowPath = new Path();
    private boolean logPressActive = false;
    private boolean logLongFired = false;
    private final Runnable logLongRunnable = new Runnable() {
        @Override
        public void run() {
            if (logPressActive && listener != null) {
                logLongFired = true;
                logPressActive = false;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                listener.onLogLongClick();
            }
        }
    };

    public HudView(Context ctx) {
        super(ctx);
        pStroke.setStyle(Paint.Style.STROKE);
        pTextBold.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        pText.setTypeface(Typeface.SANS_SERIF);
    }

    public void setOnActionListener(OnActionListener l) {
        this.listener = l;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        ObdData d = ObdService.DATA;

        // Responsive scale factor: ~1.0 on 340x720 radio split-screen, ~3.0 on 1080x2400 phone
        float sc = Math.max(0.85f, Math.min(w / 340f, h / 680f));
        float pad = Math.max(5f * sc, w * 0.02f);

        // Background
        c.drawColor(0xFF0A0E14);

        // ==================== 1. TOP INTERFACE STATUS BAR ====================
        float statusH = Math.max(26f * sc, h * 0.044f);
        float topY = pad;
        topStatusRect.set(pad, topY, w - pad, topY + statusH);
        drawTopStatusBar(c, topStatusRect, d, sc);

        // ==================== 2. ECO COACH OR OVERHEAT ALERT BANNER ====================
        float ecoH = Math.max(52f * sc, h * 0.088f);
        float ecoY = topStatusRect.bottom + pad;
        if (d.iceTempC >= 95) {
            drawOverheatAlert(c, pad, ecoY, w - pad, ecoY + ecoH, d, sc);
        } else {
            drawEconomizer(c, pad, ecoY, w - pad, ecoY + ecoH, d, sc);
        }

        // ==================== 3. MAIN BODY (LEFT CARDS + RIGHT POWER BARS) ====================
        float bottomBarH = Math.max(46f * sc, h * 0.075f);
        float bodyTop = ecoY + ecoH + pad;
        float bodyBot = h - bottomBarH - pad * 1.6f;
        float bodyH = Math.max(100f, bodyBot - bodyTop);

        float leftW = (w - pad * 3f) * 0.50f;
        float rightX = pad * 2f + leftW;
        float rightW = w - rightX - pad;

        // -------- LEFT COLUMN --------
        float y = bodyTop;

        // 3a. Speed + Explicit Warm-up Badge + ICE RPM + BIG Instant Fuel Card (30% of bodyH)
        float speedH = bodyH * 0.30f;
        boolean highFuelBurn = d.iceRpm >= 100 && (d.instantFuelL100 >= 10.0f || d.icePowerKw >= 30f);
        int speedCardBg = highFuelBurn ? 0xFF331418 : 0xFF131B26;
        int speedCardBorder = highFuelBurn ? 0xFFFF5252 : 0xFF263547;
        drawCard(c, pad, y, pad + leftW, y + speedH, speedCardBg, speedCardBorder, sc);

        // Explicit Warm-up Stage badge (ZIMNY S1 / GRZEJE S2 / DOGRZ. S3 / ✓ DOGRZ. S4)
        int stgBg = stageBgColor(d.warmupStage);
        int stgFg = stageTextColor(d.warmupStage);
        String stgLabel = stageFriendlyLabel(d.warmupStage);
        float stgW = Math.max(58f * sc, leftW * 0.44f);
        float stgH = Math.max(17f * sc, speedH * 0.145f);
        pFill.setColor(stgBg);
        rectTmp.set(pad + leftW - stgW - 5f * sc, y + 5f * sc, pad + leftW - 5f * sc, y + 5f * sc + stgH);
        c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        pStroke.setColor(stgFg);
        pStroke.setStrokeWidth(1f * sc);
        c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pStroke);
        pTextBold.setColor(stgFg);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        float stgFont = Math.min(9.2f * sc, stgH * 0.64f);
        pTextBold.setTextSize(stgFont);
        c.drawText(stgLabel, rectTmp.centerX(), rectTmp.bottom - stgH * 0.24f, pTextBold);

        // Speed
        pTextBold.setColor(0xFFFFD600);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(Math.min(leftW * 0.29f, speedH * 0.30f));
        c.drawText(String.valueOf(d.speedKmh), pad + 8f * sc, y + speedH * 0.34f, pTextBold);

        pText.setColor(0xFF90A4AE);
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(Math.min(10.5f * sc, speedH * 0.10f));
        c.drawText("km/h", pad + 8f * sc + pTextBold.measureText(String.valueOf(d.speedKmh)) + 3f * sc, y + speedH * 0.33f, pText);

        // Prominent ICE RPM pill right below Speed (blue=too low, green=sweet spot, yellow->orange->red=too high/inefficient)
        float rpmPillTop = y + speedH * 0.39f;
        float rpmPillBot = y + speedH * 0.55f;
        int rpmBg = d.iceRpm < 100 ? 0xFF0E291A : 0xFF1A2430;
        int rpmCol = d.iceRpm < 100 ? 0xFF00E676 : rpmSweetSpotColor(d.iceRpm, d.instantFuelLkwh);
        pFill.setColor(rpmBg);
        rectTmp.set(pad + 6f * sc, rpmPillTop, pad + leftW - 6f * sc, rpmPillBot);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);
        pTextBold.setColor(rpmCol);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(Math.min(leftW * 0.12f, (rpmPillBot - rpmPillTop) * 0.68f));
        String rpmLabel = d.iceRpm < 100 ? "0 RPM · EV" : (d.iceRpm + " RPM");
        c.drawText(rpmLabel, pad + leftW * 0.5f, rpmPillBot - (rpmPillBot - rpmPillTop) * 0.24f, pTextBold);

        // BIG dedicated Instant Fuel readout (L/100km or L/h) — huge & unmistakable!
        float fuelY = y + speedH * 0.77f;
        String l100Str;
        int l100Col;
        if (d.iceRpm < 100) {
            l100Str = "0.0 L/100";
            l100Col = 0xFF00E676;
        } else if (d.speedKmh >= 3) {
            l100Str = String.format("%.1f L/100", d.instantFuelL100);
            l100Col = l100Color(d.instantFuelL100);
        } else {
            l100Str = String.format("%.2f L/h", d.instantFuelLh);
            l100Col = 0xFFFFAB40;
        }
        float fuelSize = Math.min(leftW * 0.145f, speedH * 0.18f);
        pTextBold.setTextSize(fuelSize);
        float maxFuelW = leftW - 14f * sc;
        float measuredFuelW = pTextBold.measureText(l100Str);
        if (measuredFuelW > maxFuelW && measuredFuelW > 1f) {
            fuelSize *= (maxFuelW / measuredFuelW);
            pTextBold.setTextSize(fuelSize);
        }
        pTextBold.setColor(l100Col);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        c.drawText(l100Str, pad + leftW * 0.5f, fuelY, pTextBold);

        pText.setColor(0xFFCFD8DC);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(Math.min(10.5f * sc, speedH * 0.105f));
        c.drawText(String.format("ŚR %.1f L/100 · EV %d%%", d.avgFuelL100, d.tripEvPct), pad + leftW * 0.5f, y + speedH * 0.93f, pText);

        y += speedH + pad;

        // 3b. Brake Coach Card (Regenerative vs Friction!) (18% of bodyH)
        float brakeH = bodyH * 0.18f;
        int brakeBorder = !d.isBraking ? 0xFF263547 : (d.isPureRegen ? 0xFF00E676 : 0xFFFF5252);
        int brakeBg = !d.isBraking ? 0xFF131B26 : (d.isPureRegen ? 0xFF0D2E1D : 0xFF331418);
        drawCard(c, pad, y, pad + leftW, y + brakeH, brakeBg, brakeBorder, sc);

        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(Math.min(leftW * 0.11f, brakeH * 0.17f));
        if (!d.isBraking) {
            pTextBold.setColor(0xFF78909C);
            c.drawText("HAMOWANIE", pad + leftW * 0.5f, y + brakeH * 0.28f, pTextBold);
            pText.setColor(0xFF546E7A);
            pText.setTextSize(Math.min(12f * sc, brakeH * 0.17f));
            c.drawText("Brak", pad + leftW * 0.5f, y + brakeH * 0.57f, pText);
        } else if (d.isPureRegen) {
            pTextBold.setColor(0xFF00E676);
            c.drawText("CZYSTA REKUP.", pad + leftW * 0.5f, y + brakeH * 0.28f, pTextBold);
            pTextBold.setTextSize(Math.min(leftW * 0.20f, brakeH * 0.30f));
            c.drawText("100%", pad + leftW * 0.5f, y + brakeH * 0.62f, pTextBold);
        } else {
            pTextBold.setColor(0xFFFF5252);
            c.drawText("HAM. CIERNY!", pad + leftW * 0.5f, y + brakeH * 0.28f, pTextBold);
            pTextBold.setTextSize(Math.min(leftW * 0.18f, brakeH * 0.27f));
            c.drawText("REG " + d.brakeRegenPct + "%", pad + leftW * 0.5f, y + brakeH * 0.62f, pTextBold);
        }

        // Regen vs Friction horizontal bar
        float bx1 = pad + 7f * sc, bx2 = pad + leftW - 7f * sc;
        float by1 = y + brakeH * 0.74f, by2 = y + brakeH * 0.89f;
        pFill.setColor(0xFF1F2A38);
        rectTmp.set(bx1, by1, bx2, by2);
        c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        if (d.isBraking) {
            float split = bx1 + (bx2 - bx1) * (d.brakeRegenPct / 100f);
            pFill.setColor(0xFF00E676);
            rectTmp.set(bx1, by1, split, by2);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
            if (!d.isPureRegen && split < bx2) {
                pFill.setColor(0xFFFF5252);
                rectTmp.set(split, by1, bx2, by2);
                c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
            }
        }

        y += brakeH + pad;

        // 3c. HV Battery SOC + Voltage/Current Card (21% of bodyH)
        float socH = bodyH * 0.21f;
        int socColor = d.socPct >= 55f ? 0xFF00E676 : (d.socPct >= 42f ? 0xFFFFD600 : 0xFFFF5252);
        drawCard(c, pad, y, pad + leftW, y + socH, 0xFF131B26, 0xFF263547, sc);

        pText.setColor(0xFF90A4AE);
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(Math.min(11f * sc, socH * 0.14f));
        c.drawText("BATERIA HV", pad + 7f * sc, y + socH * 0.20f, pText);

        pTextBold.setColor(socColor);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(Math.min(leftW * 0.26f, socH * 0.34f));
        c.drawText(String.format("%.0f%%", d.socPct), pad + leftW * 0.5f, y + socH * 0.54f, pTextBold);

        // SOC bar scaled to Toyota's real usable 35% .. 80% window!
        float sx1 = pad + 7f * sc, sx2 = pad + leftW - 7f * sc;
        float sy1 = y + socH * 0.58f, sy2 = y + socH * 0.71f;
        pFill.setColor(0xFF1F2A38);
        rectTmp.set(sx1, sy1, sx2, sy2);
        c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        float socFill = Math.max(0f, Math.min(1f, (d.socPct - 35f) / 45f));
        pFill.setColor(socColor);
        if (socFill > 0.01f) {
            rectTmp.set(sx1, sy1, sx1 + (sx2 - sx1) * socFill, sy2);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        }
        // Subtle 60% nominal target tick
        float tick60 = sx1 + (sx2 - sx1) * ((60f - 35f) / 45f);
        pStroke.setColor(0x88FFFFFF);
        pStroke.setStrokeWidth(1.5f * sc);
        c.drawLine(tick60, sy1 - 1f * sc, tick60, sy2 + 1f * sc, pStroke);

        // 35% .. 80% scale hints
        pText.setColor(0xFF607D8B);
        pText.setTextSize(Math.min(8.5f * sc, socH * 0.10f));
        pText.setTextAlign(Paint.Align.LEFT);
        c.drawText("35%", sx1, sy2 + 9.5f * sc, pText);
        pText.setTextAlign(Paint.Align.RIGHT);
        c.drawText("80%", sx2, sy2 + 9.5f * sc, pText);

        pText.setColor(0xFFB0BEC5);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(Math.min(11f * sc, socH * 0.135f));
        c.drawText(String.format("%.0fV  %+.0fA", d.hvVoltageV, d.hvCurrentA), pad + leftW * 0.5f, y + socH * 0.94f, pText);

        y += socH + pad;

        // 3d. Option C: Big 2x2 Color-Coded Temperature Tiles (remaining ~30% of bodyH!)
        float tempH = Math.max(56f * sc, bodyBot - y);
        drawTempTiles2x2(c, pad, y, pad + leftW, y + tempH, d, sc);

        // -------- RIGHT COLUMN: TWO VERTICAL POWER BARS --------
        float barGap = pad;
        float barW = (rightW - barGap) / 2f;
        float iceBarX = rightX;
        float evBarX = rightX + barW + barGap;

        drawIcePowerBar(c, iceBarX, bodyTop, iceBarX + barW, bodyBot, d, sc);
        drawEvRegenPowerBar(c, evBarX, bodyTop, evBarX + barW, bodyBot, d, sc);

        // ==================== 4. BOTTOM ACTION BAR (BT | DTC | FAN | LOG) ====================
        float bTop = h - bottomBarH - pad * 0.6f;
        float bBot = h - pad * 0.6f;
        float availW = w - pad * 5f;
        float btW = availW * 0.25f;
        float dtcW = availW * 0.25f;
        float fanW = availW * 0.25f;
        float logW = availW * 0.25f;

        btnBt.set(pad, bTop, pad + btW, bBot);
        btnDtc.set(btnBt.right + pad, bTop, btnBt.right + pad + dtcW, bBot);
        btnFan.set(btnDtc.right + pad, bTop, btnDtc.right + pad + fanW, bBot);
        btnLog.set(btnFan.right + pad, bTop, btnFan.right + pad + logW, bBot);

        float btnFont = Math.min(12f * sc, bottomBarH * 0.30f);

        // OPCJE button (Comfort settings, 14-block HV Battery test, A/C probe, Bluetooth)
        // Note: tapping the top status bar still opens ELM Bluetooth directly!
        drawCard(c, btnBt.left, btnBt.top, btnBt.right, btnBt.bottom, 0xFF1C2733, 0xFF80CBC4, sc);
        pTextBold.setColor(0xFFE0F2F1);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(btnFont);
        c.drawText("OPCJE", btnBt.centerX(), btnBt.centerY() + btnFont * 0.36f, pTextBold);

        // DTC button
        int dtcCount = d.getDtcCopy().size();
        int dtcCol = dtcCount > 0 ? 0xFF7F1D1D : 0xFF1C2733;
        int dtcStroke = dtcCount > 0 ? 0xFFFF5252 : 0xFF455A64;
        drawCard(c, btnDtc.left, btnDtc.top, btnDtc.right, btnDtc.bottom, dtcCol, dtcStroke, sc);
        pTextBold.setColor(dtcCount > 0 ? 0xFFFF8A80 : 0xFF80D8FF);
        pTextBold.setTextSize(btnFont);
        c.drawText(dtcCount > 0 ? ("DTC:" + dtcCount) : "DTC", btnDtc.centerX(), btnDtc.centerY() + btnFont * 0.36f, pTextBold);

        // FAN button (Auto / TEST / Manual 3, 5, 6)
        boolean fanTest = (d.hvFanManual == -2);
        int fanCol = (d.hvFanManual >= 0 || d.hvFanTestPulseActive) ? 0xFF0D47A1 : (fanTest ? 0xFF123548 : 0xFF1C2733);
        int fanStroke = (d.hvFanManual >= 0 || fanTest) ? 0xFF40C4FF : 0xFF455A64;
        drawCard(c, btnFan.left, btnFan.top, btnFan.right, btnFan.bottom, fanCol, fanStroke, sc);
        pTextBold.setColor(Color.WHITE);
        pTextBold.setTextSize(btnFont * 0.94f);
        String fanTxt;
        if (fanTest) {
            fanTxt = d.hvFanTestPulseActive ? ("TEST " + d.hvFanTestSecLeft + "s") : "FAN TEST";
        } else if (d.hvFanManual < 0) {
            fanTxt = "FAN A" + d.hvFanSpeed;
        } else {
            fanTxt = "FAN " + d.hvFanManual;
        }
        c.drawText(fanTxt, btnFan.centerX(), btnFan.centerY() + btnFont * 0.35f, pTextBold);

        // LOG CSV button (short tap = CSV toggle, long press = 8s passive CAN bus dump!)
        boolean sniff = d.canSniffBusy;
        boolean recActive = d.loggingEnabled && d.connected;
        int logCol = sniff ? 0xFF311B5C : (recActive ? 0xFF5C1515 : (d.loggingEnabled ? 0xFF2B2214 : 0xFF1C2733));
        int logStroke = sniff ? 0xFFB388FF : (recActive ? 0xFFFF5252 : (d.loggingEnabled ? 0xFFFFAB40 : 0xFF455A64));
        drawCard(c, btnLog.left, btnLog.top, btnLog.right, btnLog.bottom, logCol, logStroke, sc);
        pTextBold.setColor(sniff ? 0xFFE1BEE7 : (recActive ? 0xFFFF8A80 : (d.loggingEnabled ? 0xFFFFCC80 : 0xFF78909C)));
        pTextBold.setTextSize(btnFont * 0.92f);
        String logTxt = sniff
            ? ("CAN " + d.canSniffSecLeft + "s")
            : (!d.loggingEnabled ? "LOG OFF" : (d.logRows > 0 ? ("● " + d.logRows) : "● LOG"));
        c.drawText(logTxt, btnLog.centerX(), btnLog.centerY() + btnFont * 0.34f, pTextBold);
    }

    /**
     * Top Interface Status Bar: LED dot + adapter/protocol status + live Hz & PIDs/s refresh rate.
     */
    private void drawTopStatusBar(Canvas c, RectF r, ObdData d, float sc) {
        int bg = d.connected ? 0xFF0F2418 : (d.reconnecting ? 0xFF2B2112 : 0xFF261216);
        int border = d.connected ? 0xFF00E676 : (d.reconnecting ? 0xFFFFD600 : 0xFFFF5252);
        drawCard(c, r.left, r.top, r.right, r.bottom, bg, border, sc);

        float cy = r.centerY();
        float dotR = Math.min(5f * sc, r.height() * 0.24f);
        pFill.setColor(border);
        c.drawCircle(r.left + 11f * sc, cy, dotR, pFill);

        float fontSize = Math.min(11.5f * sc, r.height() * 0.50f);
        pTextBold.setColor(Color.WHITE);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(fontSize);

        String leftTxt;
        if (d.connected) {
            String proto = d.isStn ? "STN" : "ELM";
            String name = d.adapterName.isEmpty() ? "OBD" : shortStr(d.adapterName, 14);
            leftTxt = proto + " · " + name;
        } else {
            leftTxt = shortStr(d.statusText, 24);
        }
        c.drawText(leftTxt, r.left + 21f * sc, cy + fontSize * 0.35f, pTextBold);

        // Right: CAN Sniff live counter OR Refresh rate (Hz + PIDs/sec) or waiting for CAN
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        if (d.canSniffBusy) {
            pTextBold.setColor(0xFFB388FF);
            c.drawText("CAN " + d.canSniffUniqueIds + " ID · " + d.canSniffSecLeft + "s", r.right - 8f * sc, cy + fontSize * 0.35f, pTextBold);
        } else if (d.connected && d.canResponding) {
            int hzCol = d.refreshHz >= 2.0f ? 0xFF00E676 : (d.refreshHz >= 1.0f ? 0xFFFFD600 : 0xFFFFAB40);
            pTextBold.setColor(hzCol);
            c.drawText(String.format("%.1f Hz · %.0f/s", d.refreshHz, d.fps), r.right - 8f * sc, cy + fontSize * 0.35f, pTextBold);
        } else if (d.connected) {
            pTextBold.setColor(0xFFFFD600);
            c.drawText("Czekam na CAN", r.right - 8f * sc, cy + fontSize * 0.35f, pTextBold);
        } else {
            pTextBold.setColor(0xFF90A4AE);
            c.drawText("0.0 Hz", r.right - 8f * sc, cy + fontSize * 0.35f, pTextBold);
        }
    }

    /**
     * Efficiency & Glide Coach (centered target bar):
     * - In ICE mode: shows how close you are to peak Atkinson thermal efficiency (~38%),
     *   telling you whether to add throttle (+ DODAJ GAZU) or lift (- UJMIJ GAZU).
     * - In EV mode: shows Glide / EV electrical efficiency (I^2*R & regen losses),
     *   telling you whether to feather throttle (+ MUŚNIJ GAZ -> GLIDE) or lift (- UJMIJ GAZU).
     * Rule for your right foot is always the same: keep the white needle in the GREEN CENTER!
     */
    private void drawEconomizer(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        float h = y2 - y1;
        float padX = 8f * sc;

        String leftHint;
        String rightMetric;
        int accentCol;
        float normPos; // 0.0 (far left = add throttle) .. 0.5 (GREEN CENTER = OPTIMAL) .. 1.0 (far right = lift throttle)

        boolean iceOn = d.iceRpm >= 100;
        boolean engineBraking = iceOn && d.icePowerKw <= 0.6f && d.speedKmh >= 15
            && (d.instantFuelLh < 0.35f || d.accelPedalPct < 2.0f);
        boolean idleCharging = iceOn && d.speedKmh < 3 && d.hvPowerKw < -0.3f && d.instantFuelLh > 0.1f;

        if (!d.canResponding && !iceOn && d.speedKmh == 0) {
            leftHint = "ECO COACH · GOTOWY";
            rightMetric = "--";
            accentCol = 0xFF78909C;
            normPos = 0.5f;
        } else if (idleCharging) {
            // ===== STATIONARY ICE CHARGING HV BATTERY: fuel -> HV battery efficiency! =====
            // Petrol energy density ~8.89 kWh/L -> chargeEff = |hvPowerKw| / (instantFuelLh * 8.89) * 100%
            float chgEff = computeIdleChargeEffPct(d);
            normPos = Math.max(0.10f, Math.min(0.62f, 0.10f + (chgEff / 30f) * 0.48f));
            leftHint = "POSTÓJ · ŁADOWANIE HV";
            rightMetric = String.format("SPRAWN. ŁAD. %.0f%%", chgEff);
            accentCol = chgEff >= 24f ? 0xFF00E676 : (chgEff >= 17f ? 0xFF9CCC65 : (chgEff >= 11f ? 0xFFFFD600 : 0xFFFFAB40));
        } else if (engineBraking) {
            // ===== ENGINE BRAKING / >70 km/h PROTECTIVE FUEL-CUT SPIN =====
            normPos = 0.5f;
            leftHint = d.speedKmh >= 68 && d.iceRpm < 1350 ? "OBROTY OCHR. >70 (0.0 L)" : "HAM. SILNIKIEM (0.0 L)";
            rightMetric = d.iceRpm + " RPM";
            accentCol = 0xFF40C4FF;
        } else if (iceOn) {
            // ===== ICE MODE: Atkinson Sweet-Spot Coach (optimal ~13..24 kW, <= 0.32 L/kWh, 36-39% eff) =====
            float etaPct = (d.instantBsfcGkwh > 120f) ? Math.min(42f, (3600f / (d.instantBsfcGkwh * 43.0f)) * 100f) : 0f;
            float pwr = d.icePowerKw;

            if (pwr < 12f) {
                normPos = 0.08f + 0.28f * Math.max(0f, pwr / 12f);
                leftHint = "ICE · + DODAJ GAZU";
                accentCol = 0xFFFFD600;
            } else if (pwr <= 24f && d.iceRpm <= 2300) {
                normPos = 0.38f + 0.24f * ((pwr - 12f) / 12f);
                leftHint = "ICE · OPTYMALNIE";
                accentCol = 0xFF00E676;
            } else {
                normPos = 0.64f + 0.32f * Math.min(1f, (pwr - 24f) / 26f);
                leftHint = pwr > 30f ? "ICE · ZA DUŻE ZUŻYCIE!" : "ICE · - UJMIJ GAZU";
                accentCol = pwr > 30f ? 0xFFFF5252 : 0xFFFFAB40;
            }
            rightMetric = etaPct > 1f ? String.format("SPRAWN. %.0f%%", etaPct) : String.format("%.1f kW", pwr);
        } else if (d.isBraking) {
            // ===== BRAKING MODE =====
            normPos = 0.5f;
            leftHint = d.isPureRegen ? "HAMOWANIE · 100% REKUP." : ("HAMOWANIE · TARCZE (" + d.brakeRegenPct + "%)");
            accentCol = d.isPureRegen ? 0xFF00E676 : 0xFFFF5252;
            rightMetric = String.format("%.1f kW", d.hvPowerKw);
        } else {
            // ===== EV / GLIDE MODE: Minimize battery I^2*R & unwanted coasting regen =====
            float amps = d.hvCurrentA;
            int evEff = computeEvEfficiencyPct(d);
            if (d.speedKmh < 3) {
                normPos = 0.5f;
                leftHint = "TRYB EV · POSTÓJ";
                accentCol = 0xFF00E676;
                rightMetric = "EV 100%";
            } else if (amps < -3.0f) {
                normPos = Math.max(0.05f, 0.36f - Math.min(0.31f, (Math.abs(amps) - 3f) / 25f * 0.31f));
                leftHint = "EV · + MUŚNIJ GAZ (GLIDE)";
                accentCol = 0xFF40C4FF;
                rightMetric = "EV " + evEff + "%";
            } else if (amps <= 4.0f) {
                normPos = 0.44f + 0.12f * ((amps + 3f) / 7f);
                leftHint = "EV · GLIDE (IDEALNIE)";
                accentCol = 0xFF00E676;
                rightMetric = "GLIDE 100%";
            } else if (amps <= 24.0f) {
                normPos = 0.56f + 0.10f * ((amps - 4f) / 20f);
                leftHint = "EV · OSZCZĘDNIE";
                accentCol = 0xFF9CCC65;
                rightMetric = "EV " + evEff + "%";
            } else {
                normPos = 0.68f + 0.28f * Math.min(1f, (amps - 24f) / 40f);
                leftHint = amps > 38f ? "EV · ZA DUŻY POBÓR!" : "EV · - UJMIJ GAZU";
                accentCol = amps > 38f ? 0xFFFF5252 : 0xFFFFAB40;
                rightMetric = "EV " + evEff + "%";
            }
        }

        boolean inLeft = normPos < 0.36f;
        boolean inCenter = normPos >= 0.36f && normPos <= 0.64f;
        boolean inRight = normPos > 0.64f;

        // Dynamic FULL-CARD background & border glow (just like Brake card: red on high consumption, green in sweet spot, blue on regen/coast!)
        int cardBg = 0xFF131B26;
        int cardBorder = 0xFF263547;
        if (inRight) {
            boolean heavy = normPos >= 0.76f || (iceOn && d.icePowerKw > 30f) || (!iceOn && d.hvCurrentA > 38f);
            cardBg = heavy ? 0xFF561218 : 0xFF3A1C10;
            cardBorder = heavy ? 0xFFFF5252 : 0xFFFF9100;
        } else if (engineBraking || (inLeft && !iceOn)) {
            cardBg = 0xFF0D2336;
            cardBorder = 0xFF40C4FF;
        } else if (inCenter && (d.canResponding || iceOn || d.speedKmh > 0)) {
            cardBg = 0xFF0E291A;
            cardBorder = 0xFF00E676;
        }
        drawCard(c, x1, y1, x2, y2, cardBg, cardBorder, sc);

        // Top row: Action hint (left) + live efficiency % (right)
        float hdrSize = Math.min(11.5f * sc, h * 0.22f);
        pTextBold.setColor(accentCol);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(hdrSize);
        c.drawText(leftHint, x1 + padX, y1 + h * 0.26f, pTextBold);

        pTextBold.setColor(accentCol);
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        c.drawText(rightMetric, x2 - padX, y1 + h * 0.26f, pTextBold);

        // Full-height Centered Coach Track with zone labels INSIDE the bars!
        float bx1 = x1 + padX;
        float bx2 = x2 - padX;
        float bw = bx2 - bx1;
        float by1 = y1 + h * 0.35f;
        float by2 = y2 - 5f * sc;
        float barH = by2 - by1;
        float gap = 3f * sc;

        float zL = bx1 + bw * 0.36f;
        float zR = bx1 + bw * 0.64f;

        // Left zone (+ GAZ)
        pFill.setColor(inLeft ? (iceOn ? 0xFF5A4612 : 0xFF104F73) : 0xFF1B2430);
        rectTmp.set(bx1, by1, zL - gap, by2);
        c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);
        if (inLeft) {
            pStroke.setColor(iceOn ? 0xFFFFD600 : 0xFF40C4FF);
            pStroke.setStrokeWidth(1.6f * sc);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pStroke);
        }

        // Center SWEET SPOT / GLIDE zone
        pFill.setColor(inCenter ? 0xFF126134 : 0xFF12281D);
        rectTmp.set(zL + gap, by1, zR - gap, by2);
        c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);
        pStroke.setColor(inCenter ? 0xFF00E676 : 0xFF235237);
        pStroke.setStrokeWidth(inCenter ? 2.2f * sc : 1.2f * sc);
        c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pStroke);

        // Right zone (- GAZ) — glows BRIGHT RED when needle enters high-consumption zone!
        pFill.setColor(inRight ? (normPos >= 0.76f ? 0xFF9C1B26 : 0xFF732B14) : 0xFF1B2430);
        rectTmp.set(zR + gap, by1, bx2, by2);
        c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);
        if (inRight) {
            pStroke.setColor(normPos >= 0.76f ? 0xFFFF5252 : 0xFFFF9100);
            pStroke.setStrokeWidth(2f * sc);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pStroke);
        }

        // Zone labels INSIDE the expanded track
        float lblSize = Math.min(11.5f * sc, barH * 0.42f);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(lblSize);
        float lblY = (by1 + by2) * 0.5f + lblSize * 0.36f;

        pTextBold.setColor(inLeft ? Color.WHITE : 0xFF78909C);
        c.drawText(iceOn ? "+ DODAJ GAZU ▶" : "+ MUŚNIJ GAZ ▶", (bx1 + zL - gap) * 0.5f, lblY, pTextBold);
        pTextBold.setColor(inCenter ? Color.WHITE : 0xFF66BB6A);
        c.drawText(iceOn ? "SWEET SPOT" : "GLIDE", (zL + zR) * 0.5f, lblY, pTextBold);
        pTextBold.setColor(inRight ? Color.WHITE : 0xFF78909C);
        c.drawText("◀ - UJMIJ GAZU", (zR + gap + bx2) * 0.5f, lblY, pTextBold);

        // Active needle (high-contrast glowing white cursor with dark halo)
        float curX = bx1 + bw * Math.max(0.02f, Math.min(0.98f, normPos));
        pFill.setColor(0xBB000000);
        rectTmp.set(curX - 5f * sc, by1 - 2.5f * sc, curX + 5f * sc, by2 + 2.5f * sc);
        c.drawRoundRect(rectTmp, 3.5f * sc, 3.5f * sc, pFill);
        pFill.setColor(Color.WHITE);
        rectTmp.set(curX - 3.2f * sc, by1 - 1.5f * sc, curX + 3.2f * sc, by2 + 1.5f * sc);
        c.drawRoundRect(rectTmp, 2.5f * sc, 2.5f * sc, pFill);
    }

    /**
     * Left vertical bar: ICE Engine Power (0 .. 73 kW) + live RPM
     */
    private void drawIcePowerBar(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        drawCard(c, x1, y1, x2, y2, 0xFF131B26, 0xFF263547, sc);
        float cx = (x1 + x2) * 0.5f;
        float headerH = 38f * sc;
        float footerH = 44f * sc;
        float trackTop = y1 + headerH;
        float trackBot = y2 - footerH;
        float trackH = Math.max(20f, trackBot - trackTop);

        pTextBold.setColor(0xFFFFAB40);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(12f * sc);
        c.drawText("SILNIK", cx, y1 + 16f * sc, pTextBold);

        // Live available MAX power right now:
        // - Pure EV (ICE off) or S1a: only HV battery DCL is available immediately!
        // - ICE running (S1b..S4): system max = min(100 kW, 73 kW ICE + DCL)
        String maxHpLabel;
        int maxHpCol;
        if (d.iceRpm < 100) {
            int evMaxHp = Math.round(Math.max(0f, d.dclKw) * 1.35962f);
            maxHpLabel = "EV MAX " + evMaxHp + " KM";
            maxHpCol = evMaxHp >= 30 ? 0xFF00E676 : 0xFF40C4FF;
        } else if ("S1a".equals(d.warmupStage)) {
            int s1aHp = Math.round(Math.max(0f, d.dclKw) * 1.35962f);
            maxHpLabel = "S1a " + s1aHp + " KM";
            maxHpCol = 0xFF40C4FF;
        } else {
            float availKw = Math.min(100f, 73f + Math.max(0f, d.dclKw));
            int maxHpNow = Math.round(availKw * 1.35962f);
            maxHpLabel = "MAX " + maxHpNow + " KM";
            maxHpCol = maxHpNow >= 132 ? 0xFF00E676 : (maxHpNow >= 115 ? 0xFFFFD600 : 0xFF40C4FF);
        }
        pTextBold.setColor(maxHpCol);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(9.5f * sc);
        c.drawText(maxHpLabel, cx, y1 + 31f * sc, pTextBold);

        // Track background (leave a small left rail for the floating Accelerator Pedal arrow!)
        float tx1 = x1 + 12f * sc, tx2 = x2 - 6f * sc;
        pFill.setColor(0xFF0D131C);
        rectTmp.set(tx1, trackTop, tx2, trackBot);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);

        // Fill from bottom up (0 .. 73 kW), color driven by live engine efficiency (L/kWh / BSFC)!
        float pct = Math.max(0f, Math.min(1f, d.icePowerKw / 73f));
        if (pct > 0.01f) {
            float fy = trackBot - trackH * pct;
            int col = d.instantFuelLkwh > 0.05f
                ? efficiencyColor(d.instantFuelLkwh)
                : (pct > 0.75f ? 0xFFFF5252 : (pct > 0.40f ? 0xFFFF9100 : 0xFF9CCC65));
            pFill.setColor(col);
            rectTmp.set(tx1 + 2f * sc, fy, tx2 - 2f * sc, trackBot - 2f * sc);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        }

        // Floating Accelerator Pedal arrow (▶) along the LEFT side of the ICE bar (HA-style!)
        float accFrac = Math.max(0f, Math.min(1f, d.accelPedalPct / 100f));
        float ay = trackBot - trackH * accFrac;
        int accCol = d.accelPedalPct < 1f ? 0xFF546E7A : (d.accelPedalPct <= 40f ? 0xFF40C4FF : (d.accelPedalPct <= 70f ? 0xFFFFD600 : 0xFFFF5252));
        float arrowSize = 6.5f * sc;
        arrowPath.reset();
        arrowPath.moveTo(x1 + 2f * sc, ay - arrowSize);
        arrowPath.lineTo(tx1 + 2f * sc, ay);
        arrowPath.lineTo(x1 + 2f * sc, ay + arrowSize);
        arrowPath.close();
        pFill.setColor(accCol);
        c.drawPath(arrowPath, pFill);

        // Value centered on bar:
        // - In pure EV mode (ICE OFF): bold green "EV" badge + LIVE EV EFFICIENCY %!
        // - In ICE mode: BIG Efficiency % on top + kW + KM inside a dark high-contrast pill
        float barCx = (tx1 + tx2) * 0.5f;
        float valBaseY = trackTop + trackH * 0.43f;
        if (d.iceRpm < 100) {
            int evEff = computeEvEfficiencyPct(d);
            int evCol = evEff >= 92 ? 0xFF00E676 : (evEff >= 80 ? 0xFF9CCC65 : (evEff >= 68 ? 0xFFFFD600 : 0xFFFF5252));
            int evBg = evEff >= 80 ? 0xFF0E291A : (evEff >= 68 ? 0xFF2E260E : 0xFF3E1216);
            pFill.setColor(evBg);
            rectTmp.set(tx1 + 2.5f * sc, valBaseY - 26f * sc, tx2 - 2.5f * sc, valBaseY + 28f * sc);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);
            pStroke.setColor(evCol);
            pStroke.setStrokeWidth(1.6f * sc);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pStroke);

            pTextBold.setColor(evCol);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(22f * sc);
            c.drawText("EV", barCx, valBaseY - 2f * sc, pTextBold);
            pTextBold.setColor(Color.WHITE);
            pTextBold.setTextSize(14f * sc);
            c.drawText(evEff + "%", barCx, valBaseY + 15f * sc, pTextBold);
            pText.setColor(0xFFCFD8DC);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setTextSize(8f * sc);
            c.drawText(d.hvCurrentA >= -3f && d.hvCurrentA <= 4f && d.speedKmh >= 3 ? "GLIDE" : "SPRAWN.", barCx, valBaseY + 25f * sc, pText);
        } else {
            int iceHp = Math.round(d.icePowerKw * 1.35962f);
            float etaPct = (d.instantBsfcGkwh > 120f) ? Math.min(42f, (3600f / (d.instantBsfcGkwh * 43.0f)) * 100f) : 0f;
            boolean hasEta = etaPct > 1f;
            int etaCol = d.instantFuelLkwh > 0.05f ? efficiencyColor(d.instantFuelLkwh) : 0xFF90A4AE;

            pFill.setColor(0xD40A0E14);
            rectTmp.set(tx1 + 2f * sc, valBaseY - (hasEta ? 28f : 16f) * sc, tx2 - 2f * sc, valBaseY + 34f * sc);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);

            pTextBold.setTextAlign(Paint.Align.CENTER);
            if (hasEta) {
                pTextBold.setColor(etaCol);
                pTextBold.setTextSize(22f * sc);
                c.drawText(String.format("%.0f%%", etaPct), barCx, valBaseY - 6f * sc, pTextBold);
            }

            pTextBold.setColor(Color.WHITE);
            pTextBold.setTextSize(13.5f * sc);
            c.drawText(String.format("%.1f kW", d.icePowerKw), barCx, valBaseY + 12f * sc, pTextBold);

            pTextBold.setColor(0xFFFFE082);
            pTextBold.setTextSize(11f * sc);
            c.drawText(iceHp + " KM", barCx, valBaseY + 26.5f * sc, pTextBold);
        }
        if (d.accelPedalPct >= 1f) {
            pFill.setColor(0xD80A0E14);
            rectTmp.set(tx1 + 3f * sc, trackBot - 17f * sc, tx2 - 3f * sc, trackBot - 3f * sc);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
            pTextBold.setColor(Color.WHITE);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(9.5f * sc);
            c.drawText(String.format("GAZ %.0f%%", d.accelPedalPct), barCx, trackBot - 6.5f * sc, pTextBold);
        }

        // Footer: HUGE RPM number filling the entire footer space (no "RPM" label needed!),
        // color-coded: blue (<sweet spot), green (sweet spot), yellow -> orange -> red (above sweet spot / low eff)
        String rpmStr = String.valueOf(d.iceRpm);
        int rpmColor = d.iceRpm < 100 ? 0xFF546E7A : rpmSweetSpotColor(d.iceRpm, d.instantFuelLkwh);
        float rpmSize = 24f * sc;
        pTextBold.setTextSize(rpmSize);
        float maxRpmW = (x2 - x1) - 10f * sc;
        float measuredRpmW = pTextBold.measureText(rpmStr);
        if (measuredRpmW > maxRpmW && measuredRpmW > 1f) {
            rpmSize *= (maxRpmW / measuredRpmW);
            pTextBold.setTextSize(rpmSize);
        }
        pTextBold.setColor(rpmColor);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        float footerCy = (trackBot + y2) * 0.5f;
        c.drawText(rpmStr, cx, footerCy + rpmSize * 0.36f, pTextBold);
    }

    /**
     * Right vertical bar: Electric HV Power (+kW discharge up, -kW regen down)
     * with live horizontal DCL (electric limit) & CCL (regen limit) markers!
     */
    private void drawEvRegenPowerBar(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        drawCard(c, x1, y1, x2, y2, 0xFF131B26, 0xFF263547, sc);
        float cx = (x1 + x2) * 0.5f;
        float headerH = 38f * sc;
        float footerH = 44f * sc;
        float trackTop = y1 + headerH;
        float trackBot = y2 - footerH;
        float trackH = Math.max(20f, trackBot - trackTop);
        float midY = trackTop + trackH * 0.5f;
        float maxScale = 30f; // Auris Gen 3 HV battery max ~27 kW discharge / -25 kW regen

        pTextBold.setColor(0xFF00E676);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(11.5f * sc);
        c.drawText("EV / REK", cx, y1 + 16f * sc, pTextBold);

        // Compute live EV-only power ceiling before ICE fires up!
        float evThresholdKw = computeEvIceThresholdKw(d);
        boolean pureEv = d.iceRpm < 100;
        if (pureEv && evThresholdKw > 0.5f) {
            float headroom = Math.max(0f, evThresholdKw - Math.max(0f, d.hvPowerKw));
            pTextBold.setColor(headroom <= 2.5f ? 0xFFFF5252 : (headroom <= 5.0f ? 0xFFFFD600 : 0xFF69F0AE));
            pTextBold.setTextSize(9.5f * sc);
            c.drawText(String.format("+%.1fkW ICE", headroom), cx, y1 + 31f * sc, pTextBold);
        } else {
            pTextBold.setColor(0xFF69F0AE);
            pTextBold.setTextSize(10f * sc);
            c.drawText(String.format("DCL %.0fkW", d.dclKw), cx, y1 + 31f * sc, pTextBold);
        }

        // Full outer frame (darkened = restricted by battery temp/SOC!)
        float tx1 = x1 + 6f * sc, tx2 = x2 - 6f * sc;
        pFill.setColor(0xFF070A0F);
        rectTmp.set(tx1, trackTop, tx2, trackBot);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);

        // Dynamic usable window shrinks/grows directly with live DCL & CCL (battery temp/SOC)!
        float dclFrac = Math.max(0.05f, Math.min(1f, d.dclKw / maxScale));
        float dclY = midY - (trackH * 0.5f) * dclFrac;
        float cclFrac = Math.max(0.05f, Math.min(1f, Math.abs(d.cclKw) / maxScale));
        float cclY = midY + (trackH * 0.5f) * cclFrac;

        // Draw active/allowed EV track (dclY .. midY) and allowed Regen track (midY .. cclY)
        pFill.setColor(0xFF122320);
        rectTmp.set(tx1 + 1f * sc, dclY, tx2 - 1f * sc, midY);
        c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);

        pFill.setColor(0xFF102030);
        rectTmp.set(tx1 + 1f * sc, midY, tx2 - 1f * sc, cclY);
        c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);

        // Zero center line
        pStroke.setColor(0xFF546E7A);
        pStroke.setStrokeWidth(2f * sc);
        c.drawLine(tx1, midY, tx2, midY, pStroke);

        // Distinguish REAL kinetic REGEN vs ICE CHARGING the battery!
        boolean iceCharging = (d.iceRpm >= 100 && !d.isBraking && d.hvPowerKw < -0.5f);

        // Active power fill clamped nicely inside the dynamic usable bar!
        float pwr = d.hvPowerKw;
        if (pwr > 0.2f) {
            float frac = Math.min(1f, pwr / maxScale);
            float topY = Math.max(trackTop + 2f * sc, midY - (trackH * 0.5f) * frac);
            int evBarCol;
            if (pureEv && evThresholdKw > 0.5f && pwr >= evThresholdKw * 0.85f) {
                evBarCol = 0xFFFF5252; // About to wake ICE!
            } else if (pureEv && evThresholdKw > 0.5f && pwr >= evThresholdKw * 0.65f) {
                evBarCol = 0xFFFFD600; // Approaching ICE threshold
            } else {
                evBarCol = pwr >= d.dclKw * 0.90f ? 0xFFFFD600 : 0xFF00E676;
            }
            pFill.setColor(evBarCol);
            rectTmp.set(tx1 + 2f * sc, topY, tx2 - 2f * sc, midY);
            c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);
        } else if (pwr < -0.2f) {
            float frac = Math.min(1f, Math.abs(pwr) / maxScale);
            float botY = Math.min(trackBot - 2f * sc, midY + (trackH * 0.5f) * frac);
            int negCol = iceCharging
                ? 0xFF26A69A // Warm teal for ICE charging battery (NOT braking regen!)
                : (Math.abs(pwr) >= Math.abs(d.cclKw) * 0.90f ? 0xFFFFAB40 : 0xFF00B0FF);
            pFill.setColor(negCol);
            rectTmp.set(tx1 + 2f * sc, midY, tx2 - 2f * sc, botY);
            c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);
        }

        // Dynamic DCL (Electric Limit) cap line
        pStroke.setColor(0xFFFFD600);
        pStroke.setStrokeWidth(2.5f * sc);
        c.drawLine(tx1 - 1f * sc, dclY, tx2 + 1f * sc, dclY, pStroke);

        // EV-only ICE Kick-In Threshold line (when in EV mode!) so driver sees exact headroom before ICE starts!
        if (pureEv && evThresholdKw > 1f) {
            float thFrac = Math.min(dclFrac, evThresholdKw / maxScale);
            float thY = midY - (trackH * 0.5f) * thFrac;
            pStroke.setColor(0xFFFF6D00);
            pStroke.setStrokeWidth(2.2f * sc);
            c.drawLine(tx1 - 1f * sc, thY, tx2 + 1f * sc, thY, pStroke);
            pTextBold.setColor(0xFFFFAB40);
            pTextBold.setTextAlign(Paint.Align.RIGHT);
            pTextBold.setTextSize(8f * sc);
            c.drawText(String.format("ICE %.0fkW", evThresholdKw), tx2 - 2f * sc, thY - 2.5f * sc, pTextBold);
        }

        // Dynamic CCL (Regen Limit) cap line
        pStroke.setColor(0xFF40C4FF);
        pStroke.setStrokeWidth(2.5f * sc);
        c.drawLine(tx1 - 1f * sc, cclY, tx2 + 1f * sc, cclY, pStroke);

        // Live electric/regen/charging kW + KM readout inside a dark high-contrast pill
        int evHp = Math.round(Math.abs(pwr) * 1.35962f);
        pFill.setColor(0xCC0A0E14);
        rectTmp.set(tx1 + 2.5f * sc, midY - 19f * sc, tx2 - 2.5f * sc, midY + 18f * sc);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);

        pTextBold.setColor(Color.WHITE);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(15f * sc);
        c.drawText(String.format("%+.1f kW", pwr), cx, midY - 3f * sc, pTextBold);

        String subText;
        int subCol;
        if (iceCharging && d.speedKmh < 3 && d.instantFuelLh > 0.1f) {
            float chgEff = computeIdleChargeEffPct(d);
            subText = String.format("ŁAD %.0f%%", chgEff);
            subCol = chgEff >= 24f ? 0xFF00E676 : (chgEff >= 17f ? 0xFF9CCC65 : 0xFFFFD600);
        } else if (iceCharging) {
            subText = "ŁAD " + evHp + " KM";
            subCol = 0xFF80CBC4;
        } else if (pwr < -0.5f) {
            subText = "REK " + evHp + " KM";
            subCol = 0xFFB3E5FC;
        } else {
            subText = "EV " + evHp + " KM";
            subCol = 0xFFA7FFEB;
        }
        pTextBold.setColor(subCol);
        pTextBold.setTextSize(11.5f * sc);
        c.drawText(subText, cx, midY + 12.5f * sc, pTextBold);

        // Footer: CCL limit
        pTextBold.setColor(0xFF40C4FF);
        pTextBold.setTextSize(10f * sc);
        c.drawText(String.format("CCL %.0fkW", d.cclKw), cx, y2 - 22f * sc, pTextBold);
        pText.setColor(0xFF78909C);
        pText.setTextSize(9f * sc);
        c.drawText("LIM REKUP", cx, y2 - 8f * sc, pText);
    }

    /**
     * Pulsing red Overheat Alert banner when ICE >= 95 C!
     */
    private void drawOverheatAlert(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        boolean flash = ((System.currentTimeMillis() / 350L) % 2L) == 0L;
        int bg = flash ? 0xFF6B0F1A : 0xFF3E0A10;
        int border = flash ? 0xFFFF5252 : 0xFFFF1744;
        drawCard(c, x1, y1, x2, y2, bg, border, sc);
        float h = y2 - y1;
        pTextBold.setColor(0xFFFFCDD2);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(Math.min(12.5f * sc, h * 0.27f));
        c.drawText("⚠ WYSOKA TEMP. SILNIKA!", x1 + 10f * sc, y1 + h * 0.44f, pTextBold);
        pText.setColor(0xFFFF8A80);
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(Math.min(10f * sc, h * 0.21f));
        c.drawText("Sprawdź układ chłodzenia (≥95°C)", x1 + 10f * sc, y1 + h * 0.78f, pText);

        pTextBold.setColor(0xFFFF5252);
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        pTextBold.setTextSize(Math.min(22f * sc, h * 0.52f));
        c.drawText(d.iceTempC + "°C", x2 - 10f * sc, y1 + h * 0.68f, pTextBold);
    }

    /**
     * Option C: Big 2x2 color-coded temperature & fan tiles (BAT HV, SILNIK, INWERTER, WENTYLATOR).
     */
    private void drawTempTiles2x2(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        float gap = 4f * sc;
        float tw = (x2 - x1 - gap) * 0.5f;
        float th = (y2 - y1 - gap) * 0.5f;

        // 1. Top-Left: BATERIA HV (optimal 15..35 C green, <15 blue, 36..41 amber, >=42 red)
        int batFg, batBg, batStroke;
        String batSub;
        if (d.hvTempMaxC <= -90) {
            batFg = 0xFF546E7A; batBg = 0xFF131B26; batStroke = 0xFF263547; batSub = "brak";
        } else if (d.hvTempMaxC < 15) {
            batFg = 0xFF40C4FF; batBg = 0xFF0E2333; batStroke = 0xFF29B6F6; batSub = d.hvIntakeTempC > -90 ? ("wlot " + d.hvIntakeTempC + "°") : "zimna";
        } else if (d.hvTempMaxC <= 35) {
            batFg = 0xFF00E676; batBg = 0xFF0D2619; batStroke = 0xFF00C853; batSub = d.hvIntakeTempC > -90 ? ("wlot " + d.hvIntakeTempC + "°") : "optym.";
        } else if (d.hvTempMaxC <= 41) {
            batFg = 0xFFFFD600; batBg = 0xFF2E260E; batStroke = 0xFFFFAB00; batSub = "ciepła";
        } else {
            batFg = 0xFFFF5252; batBg = 0xFF3A1216; batStroke = 0xFFFF5252; batSub = "GORĄCA!";
        }
        String batVal = d.hvTempMaxC <= -90 ? "--" : (d.hvTempMaxC + "°");
        drawMiniTile(c, x1, y1, x1 + tw, y1 + th, "BAT HV", batVal, batSub, batFg, batBg, batStroke, sc);

        // 2. Top-Right: SILNIK ICE (optimal 70..94 C green, <50 blue, 50..69 amber, >=95 flashing red!)
        int iceFg, iceBg, iceStroke;
        String iceSub;
        if (d.iceTempC <= -90) {
            iceFg = 0xFF546E7A; iceBg = 0xFF131B26; iceStroke = 0xFF263547; iceSub = d.warmupStage;
        } else if (d.iceTempC >= 95) {
            boolean flash = ((System.currentTimeMillis() / 350L) % 2L) == 0L;
            iceFg = 0xFFFF5252; iceBg = flash ? 0xFF5C1018 : 0xFF360B10; iceStroke = 0xFFFF1744; iceSub = "ALARM!";
        } else if (d.iceTempC >= 70) {
            iceFg = 0xFF00E676; iceBg = 0xFF0D2619; iceStroke = 0xFF00C853; iceSub = "S4".equals(d.warmupStage) ? "DOGRZANY" : "DOGRZEWA";
        } else if (d.iceTempC >= 50) {
            iceFg = 0xFFFFAB40; iceBg = 0xFF2B2010; iceStroke = 0xFFFF9100; iceSub = "GRZEJE";
        } else {
            iceFg = 0xFF40C4FF; iceBg = 0xFF0E2333; iceStroke = 0xFF29B6F6; iceSub = "ZIMNY";
        }
        String iceVal = d.iceTempC <= -90 ? "--" : (d.iceTempC + "°");
        drawMiniTile(c, x1 + tw + gap, y1, x2, y1 + th, "SILNIK", iceVal, iceSub, iceFg, iceBg, iceStroke, sc);

        // 3. Bottom-Left: INWERTER + MG2
        int invFg = d.invTempC <= -90 ? 0xFF546E7A : (d.invTempC >= 70 ? 0xFFFF5252 : (d.invTempC >= 55 ? 0xFFFFD600 : 0xFFE0F2F1));
        String invVal = d.invTempC <= -90 ? "--" : (d.invTempC + "°");
        String invSub = d.mg2TempC > -90 ? ("MG2 " + d.mg2TempC + "°") : "norma";
        drawMiniTile(c, x1, y1 + th + gap, x1 + tw, y2, "INWERT.", invVal, invSub, invFg, 0xFF131B26, 0xFF263547, sc);

        // 4. Bottom-Right: WENTYLATOR (Auto / TEST pulse / Manual)
        boolean testMode = (d.hvFanManual == -2);
        int fanFg = (d.hvFanManual >= 0 || d.hvFanTestPulseActive) ? 0xFF40C4FF : (testMode ? 0xFF80D8FF : 0xFFE0F2F1);
        int fanBg = (d.hvFanManual >= 0 || d.hvFanTestPulseActive) ? 0xFF0E2338 : 0xFF131B26;
        int fanSt = (d.hvFanManual >= 0 || testMode) ? 0xFF40C4FF : 0xFF263547;
        String fanVal = d.hvFanSpeed + "/6";
        String fanSub = testMode
            ? (d.hvFanTestPulseActive ? ("TEST " + d.hvFanTestSecLeft + "s") : "test 10m")
            : (d.hvFanManual >= 0 ? "ręczny" : "auto");
        drawMiniTile(c, x1 + tw + gap, y1 + th + gap, x2, y2, "WENTYL.", fanVal, fanSub, fanFg, fanBg, fanSt, sc);
    }

    private void drawMiniTile(Canvas c, float x1, float y1, float x2, float y2,
                              String title, String val, String sub,
                              int fgCol, int bgCol, int strokeCol, float sc) {
        drawCard(c, x1, y1, x2, y2, bgCol, strokeCol, sc);
        float cx = (x1 + x2) * 0.5f;
        float h = y2 - y1;
        pTextBold.setColor(0xFFCFD8DC);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(Math.min(8.5f * sc, h * 0.21f));
        c.drawText(title, cx, y1 + h * 0.26f, pTextBold);

        pTextBold.setColor(fgCol);
        pTextBold.setTextSize(Math.min(16.5f * sc, h * 0.42f));
        c.drawText(val, cx, y1 + h * 0.68f, pTextBold);

        pText.setColor(0xFFE2E8F0);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(Math.min(8.2f * sc, h * 0.20f));
        c.drawText(sub, cx, y1 + h * 0.91f, pText);
    }

    private void drawCard(Canvas c, float x1, float y1, float x2, float y2, int fill, int stroke, float sc) {
        rectTmp.set(x1, y1, x2, y2);
        pFill.setColor(fill);
        c.drawRoundRect(rectTmp, 8f * sc, 8f * sc, pFill);
        pStroke.setColor(stroke);
        pStroke.setStrokeWidth(Math.max(1.5f, 1.5f * sc));
        c.drawRoundRect(rectTmp, 8f * sc, 8f * sc, pStroke);
    }

    private static int efficiencyColor(float lkwh) {
        // Calibrated to user's real Auris TS trip log (p10=232 g/kWh=0.311 L/kWh, med=251 g/kWh=0.337 L/kWh):
        // <= 0.32 L/kWh (~238 g/kWh) = Peak Atkinson Sweet Spot (Bright Green)
        // <= 0.36 L/kWh (~268 g/kWh) = Good (Lime)
        // <= 0.43 L/kWh (~320 g/kWh) = Moderate (Amber)
        // >  0.43 L/kWh              = Low Efficiency (Orange-Red)
        if (lkwh <= 0.05f) return 0xFF90A4AE;
        if (lkwh <= 0.32f) return 0xFF00E676;
        if (lkwh <= 0.36f) return 0xFF9CCC65;
        if (lkwh <= 0.43f) return 0xFFFFD600;
        return 0xFFFF5252;
    }

    /**
     * Smooth RPM + efficiency gradient for 2ZR-FXE Atkinson:
     * - Below sweet spot (<1450 RPM): blue -> cyan-green
     * - Sweet spot (1450..2250 RPM & good efficiency): green
     * - Moving away above sweet spot or low efficiency: yellow -> orange -> red
     */
    private static int rpmSweetSpotColor(int rpm, float lkwh) {
        if (rpm < 100) return 0xFF546E7A;
        // Too low RPM (idle / light warm-up below Atkinson sweet spot) -> blue
        if (rpm < 1450) {
            float t = Math.max(0f, Math.min(1f, (rpm - 1150f) / 300f));
            return lerpColor(0xFF40C4FF, 0xFF00E676, t * 0.45f);
        }
        // Compute normalized "distance from sweet spot" 0.0 (optimal) .. 1.0 (far/inefficient)
        float rpmStress = rpm <= 2200 ? 0f : Math.min(1f, (rpm - 2200f) / 1800f);
        float effStress = (lkwh <= 0.05f || lkwh <= 0.33f) ? 0f : Math.min(1f, (lkwh - 0.33f) / 0.16f);
        float stress = Math.max(rpmStress, effStress);
        if (stress <= 0.05f) return 0xFF00E676; // Peak green
        if (stress < 0.35f) return lerpColor(0xFF00E676, 0xFFFFD600, (stress - 0.05f) / 0.30f); // Green -> Yellow
        if (stress < 0.70f) return lerpColor(0xFFFFD600, 0xFFFF6D00, (stress - 0.35f) / 0.35f); // Yellow -> Orange
        return lerpColor(0xFFFF6D00, 0xFFFF1744, (stress - 0.70f) / 0.30f);                     // Orange -> Red
    }

    private static int lerpColor(int c1, int c2, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((c1 >> 16) & 0xFF) + (((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * t);
        int g = (int) (((c1 >> 8) & 0xFF) + (((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * t);
        int b = (int) ((c1 & 0xFF) + ((c2 & 0xFF) - (c1 & 0xFF)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int l100Color(float l100) {
        if (l100 <= 4.5f) return 0xFF00E676;
        if (l100 <= 6.5f) return 0xFF9CCC65;
        if (l100 <= 9.0f) return 0xFFFFD600;
        return 0xFFFF5252;
    }

    private static String stageFriendlyLabel(String s) {
        if ("S4".equals(s)) return "✓ DOGRZ. S4";
        if ("S3".equals(s)) return "DOGRZ. S3";
        if ("S2".equals(s)) return "GRZEJE S2";
        if ("S1a".equals(s)) return "ZIMNY S1a";
        if ("S1b".equals(s)) return "ZIMNY S1b";
        return "ZIMNY --";
    }

    /**
     * Estimates EV-only power threshold (kW) before Toyota Gen 3 HSD wakes up the ICE.
     * Above 70 km/h ICE must spin for MG1 protection; below 70 km/h depends on DCL, SOC and speed.
     */
    private static float computeEvIceThresholdKw(ObdData d) {
        if (d.speedKmh >= 70) return 0f;
        if ("S1a".equals(d.warmupStage)) return Math.min(8f, Math.max(0f, d.dclKw * 0.5f));
        float base = Math.min(15.0f, Math.max(5.0f, d.dclKw * 0.62f));
        if (d.socPct > 1f && d.socPct < 52f) {
            base *= Math.max(0.45f, (d.socPct - 38f) / 14f);
        }
        if (d.speedKmh > 55) {
            base *= 0.85f;
        }
        return Math.max(0f, Math.min(d.dclKw, base));
    }

    /**
     * Evaluates EV driving efficiency (55..100%) based on NiMH battery I^2*R heat losses
     * and unwanted coasting regeneration losses (Glide = 100%).
     */
    private static int computeEvEfficiencyPct(ObdData d) {
        if (d.speedKmh < 3) return 100;
        float amps = d.hvCurrentA;
        if (amps < -3.0f) {
            return Math.max(55, Math.round(90f - Math.abs(amps) * 0.8f));
        } else if (amps <= 4.0f) {
            return 100; // Pure Glide!
        } else if (amps <= 24.0f) {
            return Math.max(78, Math.round(96f - (amps - 4f) * 0.75f));
        } else {
            return Math.max(55, Math.round(80f - (amps - 24f) * 0.50f));
        }
    }

    /**
     * Stationary fuel-to-HV-battery charging efficiency (%):
     * Petrol LHV ~ 8.89 kWh/L -> fuelInputKw = instantFuelLh * 8.89
     * chargeEffPct = |hvPowerKw| / fuelInputKw * 100% (typically 18..28% on Toyota Gen 3 HSD).
     */
    private static float computeIdleChargeEffPct(ObdData d) {
        if (d.instantFuelLh <= 0.1f || d.hvPowerKw >= -0.2f) return 0f;
        float fuelKw = d.instantFuelLh * 8.89f;
        return Math.max(0f, Math.min(45f, (Math.abs(d.hvPowerKw) / fuelKw) * 100f));
    }

    private static int stageBgColor(String s) {
        if ("S4".equals(s)) return 0xFF0E331F;
        if ("S3".equals(s)) return 0xFF332D10;
        if ("S2".equals(s)) return 0xFF332210;
        if ("S1a".equals(s) || "S1b".equals(s)) return 0xFF102A3A;
        return 0xFF1F2A38;
    }

    private static int stageTextColor(String s) {
        if ("S4".equals(s)) return 0xFF00E676;
        if ("S3".equals(s)) return 0xFFFFD600;
        if ("S2".equals(s)) return 0xFFFFAB40;
        if ("S1a".equals(s) || "S1b".equals(s)) return 0xFF40C4FF;
        return 0xFF78909C;
    }

    private static String shortStr(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int act = e.getAction();
        float x = e.getX(), y = e.getY();
        if (act == MotionEvent.ACTION_DOWN) {
            logLongFired = false;
            if (btnLog.contains(x, y)) {
                logPressActive = true;
                removeCallbacks(logLongRunnable);
                postDelayed(logLongRunnable, 650L);
            } else {
                logPressActive = false;
            }
            return true;
        }
        if (act == MotionEvent.ACTION_MOVE) {
            if (logPressActive && !btnLog.contains(x, y)) {
                logPressActive = false;
                removeCallbacks(logLongRunnable);
            }
            return true;
        }
        if (act == MotionEvent.ACTION_CANCEL) {
            logPressActive = false;
            removeCallbacks(logLongRunnable);
            return true;
        }
        if (act == MotionEvent.ACTION_UP && listener != null) {
            removeCallbacks(logLongRunnable);
            boolean wasLong = logLongFired;
            logPressActive = false;
            logLongFired = false;
            if (wasLong) return true;

            if (topStatusRect.contains(x, y)) {
                listener.onBtButtonClick();
                return true;
            } else if (btnBt.contains(x, y)) {
                listener.onOptionsButtonClick();
                return true;
            } else if (btnDtc.contains(x, y)) {
                listener.onDtcButtonClick();
                return true;
            } else if (btnFan.contains(x, y)) {
                listener.onFanButtonClick();
                return true;
            } else if (btnLog.contains(x, y)) {
                listener.onLogButtonClick();
                return true;
            }
        }
        return true;
    }
}
