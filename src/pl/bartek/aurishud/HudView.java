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
 *
 * v2.4: Top Instrument Horizon (Speed | RPM | HV kW), flipped battery polarity (+ UP = charge/regen,
 * - DOWN = discharge/EV), vertical SOC bar, massive digits with 3-digit auto-fit, explicit IDLE CHECK,
 * and clickable HUD cards.
 */
public class HudView extends View {
    public interface OnActionListener {
        void onBtButtonClick();
        void onOptionsButtonClick();
        void onDtcButtonClick();
        void onFanButtonClick();
        void onLogButtonClick();
        void onLogLongClick();
        void onSpeedCardClick();
        void onBrakeCardClick();
        void onSocCardClick();
        void onTempsCardClick();
        void onEcvtClick();
        void onEcvt2Click();
        void onTripSummaryClick();
        void onCabinAcClick();
    }

    private OnActionListener listener;
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTextBold = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF topStatusRect = new RectF();
    private final RectF speedBigRect = new RectF();
    private final RectF cardSpeedRect = new RectF();
    private final RectF cardBrakeRect = new RectF();
    private final RectF cardSocRect = new RectF();
    private final RectF cardTempsRect = new RectF();
    private final RectF cardRpmRect = new RectF();
    private final RectF cardPowerRect = new RectF();
    private final RectF cardPower2Rect = new RectF();
    private final RectF btnBt = new RectF();
    private final RectF btnDtc = new RectF();
    private final RectF btnFan = new RectF();
    private final RectF btnCabin = new RectF();
    private final RectF btnLog = new RectF();
    private final RectF rectTmp = new RectF();
    private final Path arrowPath = new Path();
    private RectF pressedRect = null;
    private final HudV3 v3 = new HudV3();
    private ObdData dataOverride = null;

    /** Offscreen render of the HUD (demo state or live data) for layout checks over adb. */
    public static android.graphics.Bitmap renderSnapshot(Context ctx, int w, int h, ObdData data) {
        HudView v = new HudView(ctx);
        v.dataOverride = data;
        v.layout(0, 0, w, h);
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bm));
        return bm;
    }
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

        ObdData d = dataOverride != null ? dataOverride : ObdService.DATA;

        // v3.0: narrow column (radio split-screen, phones in portrait) uses the new layout
        if (HudV3.wants(w, h) || HudV3.wantsWide(w, h)) {
            v3.draw(c, w, h, d);
            topStatusRect.set(v3.hitTop);
            speedBigRect.set(v3.hitSpeed);
            cardBrakeRect.set(v3.hitCoach);
            cardSpeedRect.set(v3.hitFuel);
            cardSocRect.set(v3.hitSoc);
            cardTempsRect.set(v3.hitTemps);
            cardRpmRect.set(v3.hitRpm);
            cardPowerRect.set(v3.hitPower);
            cardPower2Rect.set(v3.hitPower2);
            btnBt.set(v3.hitOpt);
            btnDtc.set(v3.hitDtc);
            btnFan.set(v3.hitFan);
            btnCabin.set(v3.hitCabin);
            btnLog.set(v3.hitLog);
            if (v3.lastBarBotPx > 0f && dataOverride == null) {
                int[] loc = new int[2];
                getLocationOnScreen(loc);
                HudPopups.fullscreenTopAnchorPx = loc[1] + Math.round(v3.lastBarBotPx);
            }
            if (pressedRect != null) {
                float rr = 10f * v3.scale;
                pFill.setColor(0x28FFFFFF);
                c.drawRoundRect(pressedRect, rr, rr, pFill);
                pStroke.setColor(0xCCFFFFFF);
                pStroke.setStrokeWidth(2f * v3.scale);
                c.drawRoundRect(pressedRect, rr, rr, pStroke);
            }
            return;
        }

        // Responsive scale factor: ~0.65 on 220x720 narrow split-screen, ~1.0 on 340x720, ~3.0 on 1080x2400 phone
        float sc = Math.max(0.62f, Math.min(w / 340f, h / 680f));
        float pad = Math.max(3f * sc, w * 0.011f);
        float gap = Math.max(3f * sc, w * 0.010f);

        // Background
        c.drawColor(0xFF0A0E14);

        // ==================== 1. TOP INTERFACE STATUS BAR ====================
        float statusH = Math.max(24f * sc, h * 0.040f);
        float topY = pad;
        topStatusRect.set(pad, topY, w - pad, topY + statusH);
        drawTopStatusBar(c, topStatusRect, d, sc);

        // ==================== 2. ECO COACH OR OVERHEAT ALERT BANNER ====================
        float ecoH = Math.max(50f * sc, h * 0.082f);
        float ecoY = topStatusRect.bottom + gap;
        if (d.iceTempC >= 95) {
            drawOverheatAlert(c, pad, ecoY, w - pad, ecoY + ecoH, d, sc);
        } else {
            drawEconomizer(c, pad, ecoY, w - pad, ecoY + ecoH, d, sc);
        }

        // ==================== 3. MAIN BODY (LEFT CARDS + RIGHT WIDER POWER BARS) ====================
        float bottomBarH = Math.max(42f * sc, h * 0.068f);
        float bodyTop = ecoY + ecoH + gap;
        float bodyBot = h - bottomBarH - pad * 1.4f;
        float bodyH = Math.max(100f, bodyBot - bodyTop);

        float usableW = w - pad * 2f - gap;
        float leftW = usableW * 0.445f;
        float rightX = pad + leftW + gap;
        float rightW = w - rightX - pad;

        // -------- LEFT COLUMN --------
        float y = bodyTop;

        // 3a. Speed + BIG Warm-up/IDLE CHECK Badge + HUGE Instant Fuel + BIG Avg Fuel (30% of bodyH)
        float speedH = bodyH * 0.30f;
        cardSpeedRect.set(pad, y, pad + leftW, y + speedH);
        drawSpeedFuelCard(c, cardSpeedRect, d, sc);

        y += speedH + gap;

        // 3b. Progressive Brake Coach Card (0->100% green regen load, red from right on friction!) (16% of bodyH)
        float brakeH = bodyH * 0.16f;
        cardBrakeRect.set(pad, y, pad + leftW, y + brakeH);
        drawBrakeCard(c, cardBrakeRect, d, sc);

        y += brakeH + gap;

        // 3c. HV Battery SOC (HUGE digits, NO %, VERTICAL bar on right, flipped A sign!) (21% of bodyH)
        float socH = bodyH * 0.21f;
        cardSocRect.set(pad, y, pad + leftW, y + socH);
        drawSocCard(c, cardSocRect, d, sc);

        y += socH + gap;

        // 3d. 2x2 HUGE Color-Coded Temperature Tiles: BAT HV | SILNIK | INWERT. | MG2 (remaining ~33% of bodyH!)
        float tempH = Math.max(56f * sc, bodyBot - y);
        cardTempsRect.set(pad, y, pad + leftW, y + tempH);
        drawTempTiles2x2(c, cardTempsRect.left, cardTempsRect.top, cardTempsRect.right, cardTempsRect.bottom, d, sc);

        // -------- RIGHT COLUMN: TWO WIDER VERTICAL POWER BARS WITH TOP INSTRUMENT HORIZON --------
        float barW = (rightW - gap) * 0.5f;
        float iceBarX = rightX;
        float evBarX = rightX + barW + gap;
        float topHorizonH = Math.max(66f * sc, bodyH * 0.165f);

        drawIcePowerBar(c, iceBarX, bodyTop, iceBarX + barW, bodyBot, topHorizonH, d, sc);
        drawEvRegenPowerBar(c, evBarX, bodyTop, evBarX + barW, bodyBot, topHorizonH, d, sc);

        // ==================== 4. BOTTOM ACTION BAR (OPCJE | DTC | FAN | LOG) ====================
        float bTop = h - bottomBarH - pad * 0.4f;
        float bBot = h - pad * 0.4f;
        float availW = w - pad * 2f - gap * 3f;
        float btnW = availW * 0.25f;

        btnBt.set(pad, bTop, pad + btnW, bBot);
        btnDtc.set(btnBt.right + gap, bTop, btnBt.right + gap + btnW, bBot);
        btnFan.set(btnDtc.right + gap, bTop, btnDtc.right + gap + btnW, bBot);
        btnLog.set(btnFan.right + gap, bTop, btnFan.right + gap + btnW, bBot);

        float btnFont = Math.min(12f * sc, bottomBarH * 0.31f);

        // OPCJE button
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

        // FAN button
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

        // LOG CSV button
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

        // Visual touch feedback overlay on currently pressed card or button
        if (pressedRect != null) {
            pFill.setColor(0x28FFFFFF);
            c.drawRoundRect(pressedRect, 7f * sc, 7f * sc, pFill);
            pStroke.setColor(0xCCFFFFFF);
            pStroke.setStrokeWidth(2f * sc);
            c.drawRoundRect(pressedRect, 7f * sc, 7f * sc, pStroke);
        }
    }

    /**
     * 3a. Speed + BIG Warm-up / IDLE CHECK badge + HUGE Instant Fuel + BIG Avg Fuel & EV%
     * - No "km/h" clutter, no redundant RPM pill -> Speed and Instant Fuel both HUGE & 3-digit safe!
     */
    private void drawSpeedFuelCard(Canvas c, RectF r, ObdData d, float sc) {
        float w = r.width();
        float h = r.height();
        boolean highFuelBurn = d.iceRpm >= 100 && (d.instantFuelL100 >= 10.0f || d.icePowerKw >= 30f);
        int bg = highFuelBurn ? 0xFF331418 : 0xFF131B26;
        int border = highFuelBurn ? 0xFFFF5252 : 0xFF263547;
        drawCard(c, r.left, r.top, r.right, r.bottom, bg, border, sc);

        // Top-right: BIG 2-line Warm-up / IDLE CHECK badge
        boolean idleCheckActive = "S3".equals(d.warmupStage) && d.iceRpm >= 100 && d.speedKmh < 15;
        boolean flashIdle = idleCheckActive && (((System.currentTimeMillis() / 450L) % 2L) == 0L);
        int stgBg = flashIdle ? 0xFF4A3B08 : stageBgColor(d.warmupStage);
        int stgFg = stageTextColor(d.warmupStage);
        float stgW = Math.max(44f * sc, w * 0.34f);
        float stgH = Math.max(26f * sc, h * 0.25f);
        float stgLeft = r.right - stgW - 4f * sc;
        float stgTop = r.top + 4f * sc;
        rectTmp.set(stgLeft, stgTop, r.right - 4f * sc, stgTop + stgH);
        pFill.setColor(stgBg);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);
        pStroke.setColor(stgFg);
        pStroke.setStrokeWidth((flashIdle ? 2.2f : 1.4f) * sc);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pStroke);

        pTextBold.setColor(stgFg);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        String stgTopTxt = "S4".equals(d.warmupStage) ? "S4 ✓" : ("--".equals(d.warmupStage) ? "--" : d.warmupStage);
        String stgBotTxt = stageShortSub(d.warmupStage);
        float stgTopFont = fitTextSize(pTextBold, stgTopTxt, stgW - 4f * sc, Math.min(14.5f * sc, stgH * 0.48f));
        pTextBold.setTextSize(stgTopFont);
        c.drawText(stgTopTxt, rectTmp.centerX(), rectTmp.top + stgH * 0.50f, pTextBold);
        float stgBotFont = fitTextSize(pTextBold, stgBotTxt, stgW - 4f * sc, Math.min(8.2f * sc, stgH * 0.28f));
        pTextBold.setTextSize(stgBotFont);
        c.drawText(stgBotTxt, rectTmp.centerX(), rectTmp.bottom - stgH * 0.13f, pTextBold);

        // Top-left: MASSIVE Speed (NO "km/h", auto-fits 3-digit speeds like "134" cleanly!)
        String spdStr = String.valueOf(d.speedKmh);
        float maxSpdW = (stgLeft - r.left) - 7f * sc;
        float spdSize = fitTextSize(pTextBold, spdStr, maxSpdW, Math.min(w * 0.45f, h * 0.42f));
        pTextBold.setColor(0xFFFFD600);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(spdSize);
        c.drawText(spdStr, r.left + 5f * sc, r.top + h * 0.36f, pTextBold);

        // Middle: MASSIVE Instant Fuel NUMBER (fills almost full width/height!) + tiny unit
        String fuelNum;
        String fuelUnit;
        int fuelCol;
        if (d.iceRpm < 100) {
            fuelNum = "0.0";
            fuelUnit = "L/100";
            fuelCol = 0xFF00E676;
        } else if (d.speedKmh >= 3) {
            fuelNum = String.format("%.1f", d.instantFuelL100);
            fuelUnit = "L/100";
            fuelCol = l100Color(d.instantFuelL100);
        } else {
            fuelNum = String.format("%.2f", d.instantFuelLh);
            fuelUnit = "L/h";
            fuelCol = 0xFFFFAB40;
        }
        float unitSize = Math.min(8.5f * sc, h * 0.08f);
        pTextBold.setTextSize(unitSize);
        float unitW = pTextBold.measureText(fuelUnit);
        float maxFuelNumW = w - unitW - 10f * sc;
        float numSize = fitTextSize(pTextBold, fuelNum, maxFuelNumW, Math.min(w * 0.48f, h * 0.44f));
        pTextBold.setTextSize(numSize);
        float numW = pTextBold.measureText(fuelNum);
        float totalW = numW + 2f * sc + unitW;
        float startX = r.centerX() - totalW * 0.5f;
        float fuelBaseY = r.top + h * 0.71f;

        pTextBold.setColor(fuelCol);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(numSize);
        c.drawText(fuelNum, startX, fuelBaseY, pTextBold);

        pTextBold.setColor(0xFF90A4AE);
        pTextBold.setTextSize(unitSize);
        c.drawText(fuelUnit, startX + numW + 2f * sc, fuelBaseY - 1f * sc, pTextBold);

        // Bottom pill: EVEN BIGGER Average L/100 + EV%
        float avgTop = r.top + h * 0.74f;
        float avgBot = r.bottom - 2.5f * sc;
        float avgH = avgBot - avgTop;
        pFill.setColor(0xFF0C121B);
        rectTmp.set(r.left + 3f * sc, avgTop, r.right - 3f * sc, avgBot);
        c.drawRoundRect(rectTmp, 4.5f * sc, 4.5f * sc, pFill);

        float avgBaseY = avgBot - avgH * 0.14f;
        float lblSz = Math.min(8.5f * sc, avgH * 0.36f);
        float valSz = Math.min(22f * sc, avgH * 0.88f);

        // Left half: ŚR X.X
        String avgStr = String.format("%.1f", d.avgFuelL100);
        float halfW = (rectTmp.width() - 6f * sc) * 0.5f;
        pText.setTextSize(lblSz);
        float srLblW = pText.measureText("ŚR ");
        float avgValSz = fitTextSize(pTextBold, avgStr, halfW - srLblW, valSz);
        pTextBold.setTextSize(avgValSz);
        float avgTotW = srLblW + pTextBold.measureText(avgStr);
        float avgX = rectTmp.left + halfW * 0.5f - avgTotW * 0.5f + 2f * sc;
        pText.setColor(0xFF90A4AE);
        pText.setTextAlign(Paint.Align.LEFT);
        c.drawText("ŚR ", avgX, avgBaseY, pText);
        pTextBold.setColor(Color.WHITE);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        c.drawText(avgStr, avgX + srLblW, avgBaseY, pTextBold);

        // Right half: EV XX%
        String evStr = d.tripEvPct + "%";
        float evLblW = pText.measureText("EV ");
        float evValSz = fitTextSize(pTextBold, evStr, halfW - evLblW, valSz);
        pTextBold.setTextSize(evValSz);
        float evTotW = evLblW + pTextBold.measureText(evStr);
        float evX = rectTmp.centerX() + halfW * 0.5f - evTotW * 0.5f;
        pText.setColor(0xFF90A4AE);
        c.drawText("EV ", evX, avgBaseY, pText);
        pTextBold.setColor(0xFF69F0AE);
        c.drawText(evStr, evX + evLblW, avgBaseY, pTextBold);
    }

    /**
     * 3b. Progressive Brake Coach Card (clickable -> Braking History!):
     * - Pure regen: green card, green bar fills LEFT -> RIGHT proportional to regen capacity utilized (0..100%)
     * - Friction engaged: RED card, RED bar grows FROM THE RIGHT eating into green as regen % drops!
     */
    private void drawBrakeCard(Canvas c, RectF r, ObdData d, float sc) {
        float h = r.height();
        float w = r.width();
        int brakeBorder = !d.isBraking ? 0xFF263547 : (d.isPureRegen ? 0xFF00E676 : 0xFFFF5252);
        int brakeBg = !d.isBraking ? 0xFF131B26 : (d.isPureRegen ? 0xFF0D2E1D : 0xFF361217);
        drawCard(c, r.left, r.top, r.right, r.bottom, brakeBg, brakeBorder, sc);

        float padX = 5.5f * sc;
        float hdrY = r.top + h * 0.24f;
        float midY = r.top + h * 0.63f;

        if (!d.isBraking) {
            pTextBold.setColor(0xFF78909C);
            pTextBold.setTextAlign(Paint.Align.LEFT);
            pTextBold.setTextSize(Math.min(9.5f * sc, h * 0.18f));
            c.drawText("HAMOWANIE", r.left + padX, hdrY, pTextBold);

            pTextBold.setColor(0xFF546E7A);
            pTextBold.setTextAlign(Paint.Align.RIGHT);
            c.drawText("›", r.right - padX, hdrY, pTextBold);

            String idleBrk = d.sessionBrakesTotal > 0
                ? (Math.round(100f * d.sessionBrakesPure / d.sessionBrakesTotal) + "% REK (" + d.sessionBrakesTotal + ")")
                : "Brak";
            pTextBold.setColor(0xFF78909C);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(fitTextSize(pTextBold, idleBrk, w - padX * 2f, Math.min(15f * sc, h * 0.28f)));
            c.drawText(idleBrk, r.centerX(), midY, pTextBold);
        } else if (d.isPureRegen) {
            // Pure regen: show header + regen load %, big 100% + live +kW/+CCL
            pTextBold.setColor(0xFF00E676);
            pTextBold.setTextAlign(Paint.Align.LEFT);
            pTextBold.setTextSize(fitTextSize(pTextBold, "CZYSTA REKUP.", w * 0.60f, Math.min(9.5f * sc, h * 0.18f)));
            c.drawText("CZYSTA REKUP.", r.left + padX, hdrY, pTextBold);

            String loadTxt = "MOC " + d.brakeRegenLoadPct + "%";
            pTextBold.setColor(0xFF69F0AE);
            pTextBold.setTextAlign(Paint.Align.RIGHT);
            pTextBold.setTextSize(fitTextSize(pTextBold, loadTxt, w * 0.36f, Math.min(9.5f * sc, h * 0.18f)));
            c.drawText(loadTxt, r.right - padX, hdrY, pTextBold);

            pTextBold.setColor(0xFF00E676);
            pTextBold.setTextAlign(Paint.Align.LEFT);
            pTextBold.setTextSize(fitTextSize(pTextBold, "100%", w * 0.50f, Math.min(24f * sc, h * 0.38f)));
            c.drawText("100%", r.left + padX, midY, pTextBold);

            float regKw = d.hvPowerKw < 0f ? -d.hvPowerKw : 0f;
            String kwTxt = String.format("+%.0f/+%.0fkW", regKw, Math.abs(d.cclKw));
            pTextBold.setColor(0xFFB9F6CA);
            pTextBold.setTextAlign(Paint.Align.RIGHT);
            pTextBold.setTextSize(fitTextSize(pTextBold, kwTxt, w * 0.45f, Math.min(10.5f * sc, h * 0.19f)));
            c.drawText(kwTxt, r.right - padX, midY - 1f * sc, pTextBold);
        } else {
            // Friction engaged: RED card, REG XX% drops, TARCZE YY% rises!
            int fricPct = Math.max(0, 100 - d.brakeRegenPct);
            pTextBold.setColor(0xFFFF5252);
            pTextBold.setTextAlign(Paint.Align.LEFT);
            pTextBold.setTextSize(fitTextSize(pTextBold, "HAM. CIERNY!", w * 0.56f, Math.min(9.5f * sc, h * 0.18f)));
            c.drawText("HAM. CIERNY!", r.left + padX, hdrY, pTextBold);

            String fricTxt = "TARCZE " + fricPct + "%";
            pTextBold.setColor(0xFFFFCDD2);
            pTextBold.setTextAlign(Paint.Align.RIGHT);
            pTextBold.setTextSize(fitTextSize(pTextBold, fricTxt, w * 0.40f, Math.min(9.5f * sc, h * 0.18f)));
            c.drawText(fricTxt, r.right - padX, hdrY, pTextBold);

            String regTxt = "REG " + d.brakeRegenPct + "%";
            pTextBold.setColor(0xFFFF5252);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(fitTextSize(pTextBold, regTxt, w - padX * 2f, Math.min(23f * sc, h * 0.36f)));
            c.drawText(regTxt, r.centerX(), midY, pTextBold);
        }

        // Progressive Regen / Friction horizontal bar
        float bx1 = r.left + padX, bx2 = r.right - padX;
        float bw = bx2 - bx1;
        float by1 = r.top + h * 0.72f, by2 = r.bottom - 4f * sc;
        float rad = Math.min(4f * sc, (by2 - by1) * 0.45f);
        pFill.setColor(0xFF1B2533);
        rectTmp.set(bx1, by1, bx2, by2);
        c.drawRoundRect(rectTmp, rad, rad, pFill);

        if (d.isBraking) {
            if (d.isPureRegen) {
                // Green bar fills LEFT -> RIGHT according to regen capacity utilized (0..100%)
                float gW = Math.max(rad * 2f, bw * (d.brakeRegenLoadPct / 100f));
                pFill.setColor(0xFF00E676);
                rectTmp.set(bx1, by1, Math.min(bx2, bx1 + gW), by2);
                c.drawRoundRect(rectTmp, rad, rad, pFill);
            } else {
                // Friction engaged: GREEN on the left (brakeRegenPct%), RED grows FROM THE RIGHT (100 - brakeRegenPct%)!
                float split = bx1 + bw * (d.brakeRegenPct / 100f);
                if (d.brakeRegenPct >= 4) {
                    pFill.setColor(0xFF00E676);
                    rectTmp.set(bx1, by1, Math.max(bx1 + rad * 2f, split), by2);
                    c.drawRoundRect(rectTmp, rad, rad, pFill);
                }
                if (d.brakeRegenPct <= 96) {
                    pFill.setColor(0xFFFF1744);
                    rectTmp.set(Math.min(bx2 - rad * 2f, split), by1, bx2, by2);
                    c.drawRoundRect(rectTmp, rad, rad, pFill);
                }
            }
        }
    }

    /**
     * 3c. HV Battery SOC Card (clickable -> 14-block Battery Test!)
     * - VERTICAL battery gauge on the right side (35%..80% scale with 60% tick)
     * - MASSIVE SOC digits WITHOUT "%" symbol
     * - Flipped battery current sign (+A = charging/regen, -A = discharging/EV/idle draw)
     */
    private void drawSocCard(Canvas c, RectF r, ObdData d, float sc) {
        float h = r.height();
        int socColor = d.socPct >= 55f ? 0xFF00E676 : (d.socPct >= 42f ? 0xFFFFD600 : 0xFFFF5252);
        drawCard(c, r.left, r.top, r.right, r.bottom, 0xFF131B26, 0xFF263547, sc);

        // Right-side VERTICAL SOC bar (35%..80% usable Toyota NiMH window)
        float vBarW = Math.max(13f * sc, r.width() * 0.11f);
        float vx2 = r.right - 4.5f * sc;
        float vx1 = vx2 - vBarW;
        float vy1 = r.top + 5f * sc;
        float vy2 = r.bottom - 5f * sc;
        pFill.setColor(0xFF1B2533);
        rectTmp.set(vx1, vy1, vx2, vy2);
        c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        pStroke.setColor(0xFF2C3E52);
        pStroke.setStrokeWidth(1f * sc);
        c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pStroke);

        float socFill = Math.max(0f, Math.min(1f, (d.socPct - 35f) / 45f));
        if (socFill > 0.01f) {
            float fillTop = vy2 - (vy2 - vy1 - 2f * sc) * socFill;
            pFill.setColor(socColor);
            rectTmp.set(vx1 + 1.5f * sc, fillTop, vx2 - 1.5f * sc, vy2 - 1.5f * sc);
            c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);
        }
        // 60% nominal target tick
        float tickY = vy2 - (vy2 - vy1) * ((60f - 35f) / 45f);
        pStroke.setColor(0xAAFFFFFF);
        pStroke.setStrokeWidth(1.5f * sc);
        c.drawLine(vx1 - 1f * sc, tickY, vx2 + 1f * sc, tickY, pStroke);

        // Main left area (left .. vx1 - 4*sc)
        float mainX1 = r.left + 5f * sc;
        float mainX2 = vx1 - 4f * sc;
        float mainCx = (mainX1 + mainX2) * 0.5f;
        float mainW = mainX2 - mainX1;

        pTextBold.setColor(0xFF90A4AE);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(Math.min(8.5f * sc, h * 0.115f));
        c.drawText("BATERIA HV", mainX1, r.top + h * 0.145f, pTextBold);

        pTextBold.setColor(0xFF546E7A);
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        c.drawText("›", mainX2, r.top + h * 0.145f, pTextBold);

        // MASSIVE SOC integer (NO "%" symbol — fills the entire center of the card!)
        String socStr = String.format("%.0f", d.socPct);
        float socFont = fitTextSize(pTextBold, socStr, mainW - 2f * sc, Math.min(mainW * 0.78f, h * 0.72f));
        pTextBold.setColor(socColor);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(socFont);
        c.drawText(socStr, mainCx, r.top + h * 0.76f, pTextBold);

        // Voltage + FLIPPED Current (+A = charging, -A = discharging!)
        float dispA = -d.hvCurrentA;
        if (Math.abs(dispA) < 0.05f) dispA = 0f;
        String vStr = String.format("%.0fV ", d.hvVoltageV);
        String aStr = String.format("%+.0fA", dispA);
        float vaFont = fitTextSize(pTextBold, vStr + aStr, mainW, Math.min(14f * sc, h * 0.19f));
        pTextBold.setTextSize(vaFont);
        float vW = pTextBold.measureText(vStr);
        float aW = pTextBold.measureText(aStr);
        float vaStartX = mainCx - (vW + aW) * 0.5f;
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setColor(0xFFCFD8DC);
        c.drawText(vStr, vaStartX, r.bottom - 3.5f * sc, pTextBold);
        pTextBold.setColor(dispA > 0.5f ? 0xFF40C4FF : (dispA < -0.5f ? 0xFF00E676 : 0xFFCFD8DC));
        c.drawText(aStr, vaStartX + vW, r.bottom - 3.5f * sc, pTextBold);
    }

    /**
     * Top Interface Status Bar: LED dot + adapter/protocol status + live Hz & PIDs/s refresh rate.
     */
    private void drawTopStatusBar(Canvas c, RectF r, ObdData d, float sc) {
        int bg = d.connected ? 0xFF0F2418 : (d.reconnecting ? 0xFF2B2112 : 0xFF261216);
        int border = d.connected ? 0xFF00E676 : (d.reconnecting ? 0xFFFFD600 : 0xFFFF5252);
        drawCard(c, r.left, r.top, r.right, r.bottom, bg, border, sc);

        float cy = r.centerY();
        float dotR = Math.min(4.5f * sc, r.height() * 0.24f);
        pFill.setColor(border);
        c.drawCircle(r.left + 10f * sc, cy, dotR, pFill);

        float fontSize = Math.min(11f * sc, r.height() * 0.50f);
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
        c.drawText(leftTxt, r.left + 19f * sc, cy + fontSize * 0.35f, pTextBold);

        pTextBold.setTextAlign(Paint.Align.RIGHT);
        if (d.canSniffBusy) {
            pTextBold.setColor(0xFFB388FF);
            c.drawText("CAN " + d.canSniffUniqueIds + " ID · " + d.canSniffSecLeft + "s", r.right - 7f * sc, cy + fontSize * 0.35f, pTextBold);
        } else if (d.connected && d.canResponding) {
            int hzCol = d.refreshHz >= 2.0f ? 0xFF00E676 : (d.refreshHz >= 1.0f ? 0xFFFFD600 : 0xFFFFAB40);
            pTextBold.setColor(hzCol);
            c.drawText(String.format("%.1f Hz · %.0f/s", d.refreshHz, d.fps), r.right - 7f * sc, cy + fontSize * 0.35f, pTextBold);
        } else if (d.connected) {
            pTextBold.setColor(0xFFFFD600);
            c.drawText("Czekam na CAN", r.right - 7f * sc, cy + fontSize * 0.35f, pTextBold);
        } else {
            pTextBold.setColor(0xFF90A4AE);
            c.drawText("0.0 Hz", r.right - 7f * sc, cy + fontSize * 0.35f, pTextBold);
        }
    }

    /**
     * Efficiency & Glide Coach + explicit IDLE CHECK (S3 -> S4) alert!
     */
    private void drawEconomizer(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        float h = y2 - y1;
        float padX = 7f * sc;

        String leftHint;
        String rightMetric;
        int accentCol;
        float normPos;

        boolean iceOn = d.iceRpm >= 100;
        boolean idleCheckBanner = "S3".equals(d.warmupStage) && iceOn && d.speedKmh < 12;
        boolean engineBraking = iceOn && d.icePowerKw <= 0.6f && d.speedKmh >= 15
            && (d.instantFuelLh < 0.35f || d.accelPedalPct < 2.0f);
        boolean idleCharging = iceOn && d.speedKmh < 3 && d.hvPowerKw < -0.3f && d.instantFuelLh > 0.1f;

        if (idleCheckBanner) {
            // ===== EXPLICIT IDLE CHECK (S3 -> S4): driver sees immediately why ICE doesn't shut off! =====
            normPos = 0.5f;
            leftHint = "IDLE CHECK (S3→S4) · SILNIK NIE GAŚNIE";
            rightMetric = "CZEKAJ ~5-10s";
            accentCol = 0xFFFFD600;
        } else if (!d.canResponding && !iceOn && d.speedKmh == 0) {
            leftHint = "ECO COACH · GOTOWY";
            rightMetric = "--";
            accentCol = 0xFF78909C;
            normPos = 0.5f;
        } else if (idleCharging) {
            float chgEff = computeIdleChargeEffPct(d);
            normPos = Math.max(0.10f, Math.min(0.62f, 0.10f + (chgEff / 30f) * 0.48f));
            leftHint = "POSTÓJ · ŁADOWANIE HV";
            rightMetric = String.format("SPRAWN. ŁAD. %.0f%%", chgEff);
            accentCol = chgEff >= 24f ? 0xFF00E676 : (chgEff >= 17f ? 0xFF9CCC65 : (chgEff >= 11f ? 0xFFFFD600 : 0xFFFFAB40));
        } else if (engineBraking) {
            normPos = 0.5f;
            leftHint = d.speedKmh >= 68 && d.iceRpm < 1350 ? "OBROTY OCHR. >70 (0.0 L)" : "HAM. SILNIKIEM (0.0 L)";
            rightMetric = d.iceRpm + " RPM";
            accentCol = 0xFF40C4FF;
        } else if (iceOn) {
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
            if (etaPct > 1f && d.instantFuelLkwh > 0.1f) {
                rightMetric = String.format("%.0f%% · %.2f L/kWh", etaPct, d.instantFuelLkwh);
            } else if (etaPct > 1f) {
                rightMetric = String.format("SPRAWN. %.0f%%", etaPct);
            } else {
                rightMetric = String.format("%.1f kW", pwr);
            }
        } else if (d.isBraking) {
            normPos = 0.5f;
            leftHint = d.isPureRegen ? "HAMOWANIE · 100% REKUP." : ("HAMOWANIE · TARCZE (" + d.brakeRegenPct + "%)");
            accentCol = d.isPureRegen ? 0xFF00E676 : 0xFFFF5252;
            rightMetric = String.format("%+.1f kW", -d.hvPowerKw);
        } else {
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

        int cardBg = 0xFF131B26;
        int cardBorder = 0xFF263547;
        if (idleCheckBanner) {
            cardBg = 0xFF3A2E0A;
            cardBorder = 0xFFFFD600;
        } else if (inRight) {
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

        // Top header row (auto-fit 64% left / 34% right so long IDLE CHECK text never collides on 340px!)
        float availHdrW = (x2 - x1) - padX * 2f;
        float baseHdr = Math.min(10.8f * sc, h * 0.22f);
        pTextBold.setColor(accentCol);
        pTextBold.setTextAlign(Paint.Align.LEFT);
        pTextBold.setTextSize(fitTextSize(pTextBold, leftHint, availHdrW * 0.64f, baseHdr));
        c.drawText(leftHint, x1 + padX, y1 + h * 0.27f, pTextBold);

        pTextBold.setColor(accentCol);
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        pTextBold.setTextSize(fitTextSize(pTextBold, rightMetric, availHdrW * 0.34f, baseHdr));
        c.drawText(rightMetric, x2 - padX, y1 + h * 0.27f, pTextBold);

        // Full-height Centered Coach Track
        float bx1 = x1 + padX;
        float bx2 = x2 - padX;
        float bw = bx2 - bx1;
        float by1 = y1 + h * 0.37f;
        float by2 = y2 - 4.5f * sc;
        float barH = by2 - by1;
        float gap = 2.5f * sc;

        if (idleCheckBanner) {
            pFill.setColor(0xFF54430D);
            rectTmp.set(bx1, by1, bx2, by2);
            c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);
            pStroke.setColor(0xFFFFD600);
            pStroke.setStrokeWidth(1.6f * sc);
            c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pStroke);
            String idleMsg = "TEST BIEGU JAŁOWEGO · PUŚĆ GAZ NA POSTOJU";
            float sz = fitTextSize(pTextBold, idleMsg, bw - 8f * sc, Math.min(11f * sc, barH * 0.44f));
            pTextBold.setColor(Color.WHITE);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(sz);
            c.drawText(idleMsg, (bx1 + bx2) * 0.5f, (by1 + by2) * 0.5f + sz * 0.35f, pTextBold);
            return;
        }

        float zL = bx1 + bw * 0.36f;
        float zR = bx1 + bw * 0.64f;

        pFill.setColor(inLeft ? (iceOn ? 0xFF5A4612 : 0xFF104F73) : 0xFF1B2430);
        rectTmp.set(bx1, by1, zL - gap, by2);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);
        if (inLeft) {
            pStroke.setColor(iceOn ? 0xFFFFD600 : 0xFF40C4FF);
            pStroke.setStrokeWidth(1.5f * sc);
            c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pStroke);
        }

        pFill.setColor(inCenter ? 0xFF126134 : 0xFF12281D);
        rectTmp.set(zL + gap, by1, zR - gap, by2);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);
        pStroke.setColor(inCenter ? 0xFF00E676 : 0xFF235237);
        pStroke.setStrokeWidth(inCenter ? 2f * sc : 1.1f * sc);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pStroke);

        pFill.setColor(inRight ? (normPos >= 0.76f ? 0xFF9C1B26 : 0xFF732B14) : 0xFF1B2430);
        rectTmp.set(zR + gap, by1, bx2, by2);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);
        if (inRight) {
            pStroke.setColor(normPos >= 0.76f ? 0xFFFF5252 : 0xFFFF9100);
            pStroke.setStrokeWidth(1.8f * sc);
            c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pStroke);
        }

        float lblSize = Math.min(11f * sc, barH * 0.44f);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(lblSize);
        float lblY = (by1 + by2) * 0.5f + lblSize * 0.36f;

        pTextBold.setColor(inLeft ? Color.WHITE : 0xFF78909C);
        c.drawText(iceOn ? "+ DODAJ GAZU ▶" : "+ MUŚNIJ GAZ ▶", (bx1 + zL - gap) * 0.5f, lblY, pTextBold);
        pTextBold.setColor(inCenter ? Color.WHITE : 0xFF66BB6A);
        c.drawText(iceOn ? "SWEET SPOT" : "GLIDE", (zL + zR) * 0.5f, lblY, pTextBold);
        pTextBold.setColor(inRight ? Color.WHITE : 0xFF78909C);
        c.drawText("◀ - UJMIJ GAZU", (zR + gap + bx2) * 0.5f, lblY, pTextBold);

        // Top & bottom triangular pointers (NEVER cover SWEET SPOT / GLIDE text!)
        float curX = bx1 + bw * Math.max(0.03f, Math.min(0.97f, normPos));
        float triW = 6f * sc;
        float triH = 6.5f * sc;
        // Top downward triangle ▼
        arrowPath.reset();
        arrowPath.moveTo(curX - triW, by1 - 2.5f * sc);
        arrowPath.lineTo(curX + triW, by1 - 2.5f * sc);
        arrowPath.lineTo(curX, by1 + triH - 2.5f * sc);
        arrowPath.close();
        pFill.setColor(Color.WHITE);
        c.drawPath(arrowPath, pFill);
        pStroke.setColor(0xCC000000);
        pStroke.setStrokeWidth(1.2f * sc);
        c.drawPath(arrowPath, pStroke);

        // Bottom upward triangle ▲
        arrowPath.reset();
        arrowPath.moveTo(curX - triW, by2 + 2.5f * sc);
        arrowPath.lineTo(curX + triW, by2 + 2.5f * sc);
        arrowPath.lineTo(curX, by2 - triH + 2.5f * sc);
        arrowPath.close();
        pFill.setColor(Color.WHITE);
        c.drawPath(arrowPath, pFill);
        c.drawPath(arrowPath, pStroke);
    }

    /**
     * Left vertical bar: TOP INSTRUMENT HORIZON (HUGE kRPM + KM) + CLEAN ICE POWER BAR + HIGHER EFFICIENCY + BIG MAX FOOTER
     */
    private void drawIcePowerBar(Canvas c, float x1, float y1, float x2, float y2, float topHorizonH, ObdData d, float sc) {
        drawCard(c, x1, y1, x2, y2, 0xFF131B26, 0xFF263547, sc);
        float w = x2 - x1;
        float cx = (x1 + x2) * 0.5f;
        float footerH = 26f * sc;
        float trackTop = y1 + topHorizonH + 3f * sc;
        float trackBot = y2 - footerH;
        float trackH = Math.max(20f, trackBot - trackTop);

        boolean iceOn = d.iceRpm >= 100;

        // ===== TOP INSTRUMENT HORIZON (aligned with Speed!) =====
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setColor(iceOn ? 0xFFFFAB40 : 0xFF00E676);
        pTextBold.setTextSize(Math.min(9.5f * sc, topHorizonH * 0.14f));
        c.drawText(iceOn ? "SILNIK · RPM" : "TRYB EV", cx, y1 + topHorizonH * 0.17f, pTextBold);

        // HUGE kRPM (e.g. "1.8", NO "x1000"!) or HUGE "EV"
        String megaStr = iceOn ? String.format("%.1f", d.iceRpm / 1000f) : "EV";
        int megaCol = iceOn ? rpmSweetSpotColor(d.iceRpm, d.instantFuelLkwh) : 0xFF00E676;
        float megaSize = fitTextSize(pTextBold, megaStr, w - 6f * sc, Math.min(w * 0.58f, topHorizonH * 0.58f));
        pTextBold.setColor(megaCol);
        pTextBold.setTextSize(megaSize);
        c.drawText(megaStr, cx, y1 + topHorizonH * 0.72f, pTextBold);

        // Sub-line: BIG KM (auto-fit for 3-digit "136 KM") + kW
        String subStr;
        int subCol;
        if (iceOn) {
            int iceHp = Math.round(d.icePowerKw * 1.35962f);
            subStr = iceHp + " KM · " + String.format("%.0fkW", d.icePowerKw);
            subCol = 0xFFFFE082;
        } else {
            int evMaxHp = Math.round(Math.max(0f, d.dclKw) * 1.35962f);
            subStr = "EV MAX " + evMaxHp + " KM";
            subCol = 0xFF69F0AE;
        }
        float subSize = fitTextSize(pTextBold, subStr, w - 5f * sc, Math.min(13.5f * sc, topHorizonH * 0.21f));
        pTextBold.setColor(subCol);
        pTextBold.setTextSize(subSize);
        c.drawText(subStr, cx, y1 + topHorizonH * 0.95f, pTextBold);

        // Subtle divider line below horizon
        pStroke.setColor(0xFF1F2D3D);
        pStroke.setStrokeWidth(1f * sc);
        c.drawLine(x1 + 4f * sc, y1 + topHorizonH + 1f * sc, x2 - 4f * sc, y1 + topHorizonH + 1f * sc, pStroke);

        // ===== CLEAN VERTICAL BAR TRACK =====
        float tx1 = x1 + 8f * sc, tx2 = x2 - 3f * sc;
        pFill.setColor(0xFF0A0F17);
        rectTmp.set(tx1, trackTop, tx2, trackBot);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);

        // Fill from bottom up (0 .. 73 kW)
        float pct = Math.max(0f, Math.min(1f, d.icePowerKw / 73f));
        if (pct > 0.01f) {
            float fy = trackBot - trackH * pct;
            int col = d.instantFuelLkwh > 0.05f
                ? efficiencyColor(d.instantFuelLkwh)
                : (pct > 0.75f ? 0xFFFF5252 : (pct > 0.40f ? 0xFFFF9100 : 0xFF9CCC65));
            pFill.setColor(col);
            rectTmp.set(tx1 + 1.5f * sc, fy, tx2 - 1.5f * sc, trackBot - 1.5f * sc);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        }

        // Floating Throttle arrow on left rail
        float accFrac = Math.max(0f, Math.min(1f, d.accelPedalPct / 100f));
        float ay = trackBot - trackH * accFrac;
        int accCol = d.accelPedalPct < 1f ? 0xFF546E7A : (d.accelPedalPct <= 40f ? 0xFF40C4FF : (d.accelPedalPct <= 70f ? 0xFFFFD600 : 0xFFFF5252));
        float arrowSize = 5.5f * sc;
        arrowPath.reset();
        arrowPath.moveTo(x1 + 1.5f * sc, ay - arrowSize);
        arrowPath.lineTo(tx1 + 1.5f * sc, ay);
        arrowPath.lineTo(x1 + 1.5f * sc, ay + arrowSize);
        arrowPath.close();
        pFill.setColor(accCol);
        c.drawPath(arrowPath, pFill);

        // ===== HIGHER EFFICIENCY OVERLAY (top 26% of track -> unobstructed by rising bar!) =====
        float barCx = (tx1 + tx2) * 0.5f;
        float barInnerW = (tx2 - tx1) - 4f * sc;
        float effTopY = trackTop + trackH * 0.08f;

        if (!iceOn) {
            int evEff = computeEvEfficiencyPct(d);
            int evCol = evEff >= 92 ? 0xFF00E676 : (evEff >= 80 ? 0xFF9CCC65 : (evEff >= 68 ? 0xFFFFD600 : 0xFFFF5252));
            int evBg = evEff >= 80 ? 0xE00E291A : (evEff >= 68 ? 0xE02E260E : 0xE03E1216);
            float boxH = Math.min(72f * sc, trackH * 0.34f);
            pFill.setColor(evBg);
            rectTmp.set(tx1 + 2f * sc, effTopY, tx2 - 2f * sc, effTopY + boxH);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);
            pStroke.setColor(evCol);
            pStroke.setStrokeWidth(1.5f * sc);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pStroke);

            String effStr = evEff + "%";
            float effFont = fitTextSize(pTextBold, effStr, barInnerW - 2f * sc, Math.min(30f * sc, boxH * 0.54f));
            pTextBold.setColor(Color.WHITE);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(effFont);
            c.drawText(effStr, barCx, effTopY + boxH * 0.62f, pTextBold);

            pTextBold.setColor(evCol);
            pTextBold.setTextSize(Math.min(9.5f * sc, boxH * 0.18f));
            c.drawText(d.hvCurrentA >= -3f && d.hvCurrentA <= 4f && d.speedKmh >= 3 ? "GLIDE" : "SPRAWN. EV", barCx, effTopY + boxH * 0.88f, pTextBold);
        } else {
            float etaPct = (d.instantBsfcGkwh > 120f) ? Math.min(42f, (3600f / (d.instantBsfcGkwh * 43.0f)) * 100f) : 0f;
            boolean hasEta = etaPct > 1f;
            int etaCol = d.instantFuelLkwh > 0.05f ? efficiencyColor(d.instantFuelLkwh) : 0xFF90A4AE;
            float boxH = Math.min(82f * sc, trackH * 0.38f);

            pFill.setColor(0xD80A0E14);
            rectTmp.set(tx1 + 2f * sc, effTopY, tx2 - 2f * sc, effTopY + boxH);
            c.drawRoundRect(rectTmp, 6f * sc, 6f * sc, pFill);

            pTextBold.setTextAlign(Paint.Align.CENTER);
            if (hasEta) {
                String etaStr = String.format("%.0f%%", etaPct);
                float etaFont = fitTextSize(pTextBold, etaStr, barInnerW, Math.min(30f * sc, boxH * 0.44f));
                pTextBold.setColor(etaCol);
                pTextBold.setTextSize(etaFont);
                c.drawText(etaStr, barCx, effTopY + boxH * 0.44f, pTextBold);

                String lkStr = String.format("%.2f", d.instantFuelLkwh);
                float lkFont = fitTextSize(pTextBold, lkStr, barInnerW, Math.min(20f * sc, boxH * 0.28f));
                pTextBold.setColor(0xFF69F0AE);
                pTextBold.setTextSize(lkFont);
                c.drawText(lkStr, barCx, effTopY + boxH * 0.74f, pTextBold);

                pTextBold.setColor(0xFFA5D6A7);
                pTextBold.setTextSize(Math.min(8.5f * sc, boxH * 0.14f));
                c.drawText("L/kWh", barCx, effTopY + boxH * 0.92f, pTextBold);
            } else {
                String kwStr = String.format("%.1f kW", d.icePowerKw);
                float kwFont = fitTextSize(pTextBold, kwStr, barInnerW, Math.min(18f * sc, boxH * 0.34f));
                pTextBold.setColor(Color.WHITE);
                pTextBold.setTextSize(kwFont);
                c.drawText(kwStr, barCx, effTopY + boxH * 0.58f, pTextBold);
            }
        }

        // Throttle badge at bottom of track
        if (d.accelPedalPct >= 1f) {
            pFill.setColor(0xDC0A0E14);
            rectTmp.set(tx1 + 2.5f * sc, trackBot - 16f * sc, tx2 - 2.5f * sc, trackBot - 2.5f * sc);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
            pTextBold.setColor(Color.WHITE);
            pTextBold.setTextAlign(Paint.Align.CENTER);
            pTextBold.setTextSize(9.5f * sc);
            c.drawText(String.format("GAZ %.0f%%", d.accelPedalPct), barCx, trackBot - 5.5f * sc, pTextBold);
        }

        // ===== BIGGER FOOTER: MAX AVAILABLE HP (3-digit safe!) =====
        String maxFooter;
        int maxFooterCol;
        if (!iceOn) {
            maxFooter = "0 RPM";
            maxFooterCol = 0xFF607D8B;
        } else if ("S1a".equals(d.warmupStage)) {
            int s1aHp = Math.round(Math.max(0f, d.dclKw) * 1.35962f);
            maxFooter = "S1a " + s1aHp + " KM";
            maxFooterCol = 0xFF40C4FF;
        } else {
            float availKw = Math.min(100f, 73f + Math.max(0f, d.dclKw));
            int maxHpNow = Math.round(availKw * 1.35962f);
            maxFooter = "MAX " + maxHpNow + " KM";
            maxFooterCol = maxHpNow >= 132 ? 0xFF00E676 : (maxHpNow >= 115 ? 0xFFFFD600 : 0xFF40C4FF);
        }
        float fSize = fitTextSize(pTextBold, maxFooter, w - 6f * sc, Math.min(14f * sc, footerH * 0.62f));
        pTextBold.setColor(maxFooterCol);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(fSize);
        c.drawText(maxFooter, cx, trackBot + footerH * 0.72f, pTextBold);
    }

    /**
     * Right vertical bar: FLIPPED POLARITY!
     * - TOP INSTRUMENT HORIZON: HUGE +/-kW + KM (aligned with Speed & RPM!)
     * - UP (+kW) = CHARGING / REGENERATION (toward blue CCL cap line at TOP)
     * - DOWN (-kW) = DISCHARGING / EV DRIVE / IDLE DRAW (toward yellow DCL cap & orange ICE threshold at BOTTOM)
     * - 100% UNOBSTRUCTED bar track!
     */
    private void drawEvRegenPowerBar(Canvas c, float x1, float y1, float x2, float y2, float topHorizonH, ObdData d, float sc) {
        drawCard(c, x1, y1, x2, y2, 0xFF131B26, 0xFF263547, sc);
        float w = x2 - x1;
        float cx = (x1 + x2) * 0.5f;
        float footerH = 26f * sc;
        float trackTop = y1 + topHorizonH + 3f * sc;
        float trackBot = y2 - footerH;
        float trackH = Math.max(20f, trackBot - trackTop);
        float midY = trackTop + trackH * 0.5f;
        float maxScale = 30f;

        // Flip sign for display: +kW = charging/regen (UP), -kW = discharging/EV (DOWN)
        float dispKw = -d.hvPowerKw;
        if (Math.abs(dispKw) < 0.05f) dispKw = 0f;
        boolean pureEv = d.iceRpm < 100;
        boolean iceCharging = (d.iceRpm >= 100 && !d.isBraking && dispKw > 0.5f);
        float evThresholdKw = computeEvIceThresholdKw(d);
        int evHp = Math.round(Math.abs(dispKw) * 1.35962f);

        // ===== TOP INSTRUMENT HORIZON (aligned with Speed & RPM!) =====
        pTextBold.setTextAlign(Paint.Align.CENTER);
        int hdrCol = dispKw > 0.3f ? 0xFF40C4FF : 0xFF00E676;
        pTextBold.setColor(hdrCol);
        pTextBold.setTextSize(Math.min(9.5f * sc, topHorizonH * 0.14f));
        c.drawText("ŁAD / EV · kW", cx, y1 + topHorizonH * 0.17f, pTextBold);

        // HUGE +/-kW number
        String kwStr = String.format("%+.1f", dispKw);
        int kwCol;
        if (dispKw > 0.3f) {
            kwCol = iceCharging ? 0xFF4DD0E1 : 0xFF40C4FF;
        } else if (dispKw < -0.3f) {
            float drawKw = -dispKw;
            if (pureEv && evThresholdKw > 0.5f && drawKw >= evThresholdKw * 0.85f) {
                kwCol = 0xFFFF5252;
            } else if (pureEv && evThresholdKw > 0.5f && drawKw >= evThresholdKw * 0.65f) {
                kwCol = 0xFFFFD600;
            } else {
                kwCol = 0xFF00E676;
            }
        } else {
            kwCol = Color.WHITE;
        }
        float kwFont = fitTextSize(pTextBold, kwStr, w - 5f * sc, Math.min(w * 0.48f, topHorizonH * 0.54f));
        pTextBold.setColor(kwCol);
        pTextBold.setTextSize(kwFont);
        c.drawText(kwStr, cx, y1 + topHorizonH * 0.70f, pTextBold);

        // Sub-line: ŁAD / REK / EV KM (or stationary charge efficiency %)
        String subText;
        int subCol;
        if (iceCharging && d.speedKmh < 3 && d.instantFuelLh > 0.1f) {
            float chgEff = computeIdleChargeEffPct(d);
            subText = String.format("ŁAD %.0f%%", chgEff);
            subCol = chgEff >= 24f ? 0xFF00E676 : (chgEff >= 17f ? 0xFF9CCC65 : 0xFFFFD600);
        } else if (iceCharging) {
            subText = "ŁAD " + evHp + " KM";
            subCol = 0xFF80CBC4;
        } else if (dispKw > 0.5f) {
            subText = "REK " + evHp + " KM";
            subCol = 0xFFB3E5FC;
        } else {
            subText = "EV " + evHp + " KM";
            subCol = 0xFFA7FFEB;
        }
        float subFont = fitTextSize(pTextBold, subText, w - 5f * sc, Math.min(13.5f * sc, topHorizonH * 0.21f));
        pTextBold.setColor(subCol);
        pTextBold.setTextSize(subFont);
        c.drawText(subText, cx, y1 + topHorizonH * 0.95f, pTextBold);

        // Divider below horizon
        pStroke.setColor(0xFF1F2D3D);
        pStroke.setStrokeWidth(1f * sc);
        c.drawLine(x1 + 4f * sc, y1 + topHorizonH + 1f * sc, x2 - 4f * sc, y1 + topHorizonH + 1f * sc, pStroke);

        // ===== 100% UNOBSTRUCTED FLIPPED BAR TRACK =====
        float tx1 = x1 + 3.5f * sc, tx2 = x2 - 3.5f * sc;
        pFill.setColor(0xFF070A0F);
        rectTmp.set(tx1, trackTop, tx2, trackBot);
        c.drawRoundRect(rectTmp, 5f * sc, 5f * sc, pFill);

        // UP = CCL (Charge/Regen limit), DOWN = DCL (Discharge/EV limit)
        float cclFrac = Math.max(0.05f, Math.min(1f, Math.abs(d.cclKw) / maxScale));
        float cclY = midY - (trackH * 0.5f) * cclFrac;
        float dclFrac = Math.max(0.05f, Math.min(1f, d.dclKw / maxScale));
        float dclY = midY + (trackH * 0.5f) * dclFrac;

        // Allowed Charge zone (cclY .. midY)
        pFill.setColor(0xFF102030);
        rectTmp.set(tx1 + 1f * sc, cclY, tx2 - 1f * sc, midY);
        c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);

        // Allowed Discharge zone (midY .. dclY)
        pFill.setColor(0xFF122320);
        rectTmp.set(tx1 + 1f * sc, midY, tx2 - 1f * sc, dclY);
        c.drawRoundRect(rectTmp, 3f * sc, 3f * sc, pFill);

        // Active fill: +kW UP (charge/regen), -kW DOWN (discharge/EV)
        if (dispKw > 0.15f) {
            float frac = Math.min(1f, dispKw / maxScale);
            float topY = Math.max(trackTop + 2f * sc, midY - (trackH * 0.5f) * frac);
            int posCol = iceCharging
                ? 0xFF26A69A
                : (dispKw >= Math.abs(d.cclKw) * 0.90f ? 0xFFFFAB40 : 0xFF00B0FF);
            pFill.setColor(posCol);
            rectTmp.set(tx1 + 2f * sc, topY, tx2 - 2f * sc, midY);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        } else if (dispKw < -0.15f) {
            float drawKw = -dispKw;
            float frac = Math.min(1f, drawKw / maxScale);
            float botY = Math.min(trackBot - 2f * sc, midY + (trackH * 0.5f) * frac);
            int negCol;
            if (pureEv && evThresholdKw > 0.5f && drawKw >= evThresholdKw * 0.85f) {
                negCol = 0xFFFF5252;
            } else if (pureEv && evThresholdKw > 0.5f && drawKw >= evThresholdKw * 0.65f) {
                negCol = 0xFFFFD600;
            } else {
                negCol = drawKw >= d.dclKw * 0.90f ? 0xFFFFD600 : 0xFF00E676;
            }
            pFill.setColor(negCol);
            rectTmp.set(tx1 + 2f * sc, midY, tx2 - 2f * sc, botY);
            c.drawRoundRect(rectTmp, 4f * sc, 4f * sc, pFill);
        }

        // Zero center line
        pStroke.setColor(0xFF607D8B);
        pStroke.setStrokeWidth(2f * sc);
        c.drawLine(tx1, midY, tx2, midY, pStroke);

        // TOP blue CCL cap line (+kW max regen/charge)
        pStroke.setColor(0xFF40C4FF);
        pStroke.setStrokeWidth(2.4f * sc);
        c.drawLine(tx1 - 1f * sc, cclY, tx2 + 1f * sc, cclY, pStroke);
        pTextBold.setColor(0xFF40C4FF);
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        pTextBold.setTextSize(9.5f * sc);
        c.drawText(String.format("+%.0f", Math.abs(d.cclKw)), tx2 - 2.5f * sc, cclY - 3.5f * sc, pTextBold);

        // BOTTOM yellow DCL cap line (-kW max discharge)
        pStroke.setColor(0xFFFFD600);
        pStroke.setStrokeWidth(2.4f * sc);
        c.drawLine(tx1 - 1f * sc, dclY, tx2 + 1f * sc, dclY, pStroke);
        pTextBold.setColor(0xFFFFD600);
        pTextBold.setTextAlign(Paint.Align.RIGHT);
        pTextBold.setTextSize(9.5f * sc);
        c.drawText(String.format("-%.0f", d.dclKw), tx2 - 2.5f * sc, Math.min(trackBot - 3f * sc, dclY + 11f * sc), pTextBold);

        // EV-only ICE Kick-In Threshold line BELOW zero (avoid overlapping DCL label when close!)
        if (pureEv && evThresholdKw > 1f) {
            float thFrac = Math.min(dclFrac, evThresholdKw / maxScale);
            float thY = midY + (trackH * 0.5f) * thFrac;
            pStroke.setColor(0xFFFF6D00);
            pStroke.setStrokeWidth(2.2f * sc);
            c.drawLine(tx1 - 1f * sc, thY, tx2 + 1f * sc, thY, pStroke);
            if (Math.abs(dclY - thY) > 13f * sc) {
                pTextBold.setColor(0xFFFFAB40);
                pTextBold.setTextAlign(Paint.Align.RIGHT);
                pTextBold.setTextSize(9f * sc);
                c.drawText(String.format("ICE -%.0f", evThresholdKw), tx2 - 2.5f * sc, thY - 3f * sc, pTextBold);
            }
        }

        // ===== BIGGER FOOTER: EV headroom to ICE OR DCL/CCL limits =====
        String footTxt;
        int footCol;
        if (pureEv && evThresholdKw > 0.5f) {
            float headroom = Math.max(0f, evThresholdKw - Math.max(0f, d.hvPowerKw));
            footTxt = String.format("-%.1fkW ICE", headroom);
            footCol = headroom <= 2.5f ? 0xFFFF5252 : (headroom <= 5.0f ? 0xFFFFD600 : 0xFF69F0AE);
        } else {
            footTxt = String.format("-%d / +%d", Math.round(d.dclKw), Math.round(Math.abs(d.cclKw)));
            footCol = 0xFFFFD600;
        }
        float fSize = fitTextSize(pTextBold, footTxt, w - 6f * sc, Math.min(14f * sc, footerH * 0.62f));
        pTextBold.setColor(footCol);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(fSize);
        c.drawText(footTxt, cx, trackBot + footerH * 0.72f, pTextBold);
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
     * 3d. Big 2x2 Color-Coded Temperature Tiles (clickable -> Detailed Temps!)
     * - MASSIVE digits + tiny superscript "°"
     * - Engine temp tile color matched directly to Toyota warm-up stages (S1a/S1b/S2/S3 IDLE CHK/S4)!
     */
    private void drawTempTiles2x2(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float sc) {
        float gap = 2.5f * sc;
        float tw = (x2 - x1 - gap) * 0.5f;
        float th = (y2 - y1 - gap) * 0.5f;

        // 1. Top-Left: BATERIA HV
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
        String batVal = d.hvTempMaxC <= -90 ? "--" : String.valueOf(d.hvTempMaxC);
        drawMiniTile(c, x1, y1, x1 + tw, y1 + th, "BAT HV", batVal, d.hvTempMaxC > -90, batSub, batFg, batBg, batStroke, sc);

        // 2. Top-Right: SILNIK ICE (color-matched directly to S1a / S1b / S2 / S3 IDLE CHK / S4!)
        int iceFg, iceBg, iceStroke;
        String iceSub;
        if (d.iceTempC <= -90) {
            iceFg = 0xFF546E7A; iceBg = 0xFF131B26; iceStroke = 0xFF263547; iceSub = "--";
        } else if (d.iceTempC >= 95) {
            boolean flash = ((System.currentTimeMillis() / 350L) % 2L) == 0L;
            iceFg = 0xFFFF5252; iceBg = flash ? 0xFF5C1018 : 0xFF360B10; iceStroke = 0xFFFF1744; iceSub = "ALARM!";
        } else if ("S4".equals(d.warmupStage)) {
            iceFg = 0xFF00E676; iceBg = 0xFF0D2619; iceStroke = 0xFF00C853; iceSub = "DOGRZ. S4";
        } else if ("S3".equals(d.warmupStage)) {
            iceFg = 0xFFFFD600; iceBg = 0xFF332D10; iceStroke = 0xFFFFD600; iceSub = "IDLE CHK";
        } else if ("S2".equals(d.warmupStage) || d.iceTempC >= 40) {
            iceFg = 0xFFFFAB40; iceBg = 0xFF2B2010; iceStroke = 0xFFFF9100; iceSub = "GRZEJE S2";
        } else if ("S1b".equals(d.warmupStage)) {
            iceFg = 0xFF80D8FF; iceBg = 0xFF0E2536; iceStroke = 0xFF40C4FF; iceSub = "ZIMNY S1b";
        } else {
            iceFg = 0xFF40C4FF; iceBg = 0xFF0B1F33; iceStroke = 0xFF29B6F6; iceSub = "ZIMNY S1a";
        }
        String iceVal = d.iceTempC <= -90 ? "--" : String.valueOf(d.iceTempC);
        drawMiniTile(c, x1 + tw + gap, y1, x2, y1 + th, "SILNIK", iceVal, d.iceTempC > -90, iceSub, iceFg, iceBg, iceStroke, sc);

        // 3. Bottom-Left: INWERTER
        int invFg = d.invTempC <= -90 ? 0xFF546E7A : (d.invTempC >= 70 ? 0xFFFF5252 : (d.invTempC >= 55 ? 0xFFFFD600 : 0xFFE0F2F1));
        String invVal = d.invTempC <= -90 ? "--" : String.valueOf(d.invTempC);
        String invSub = d.invTempC >= 70 ? "GORĄCY!" : (d.invTempC >= 55 ? "ciepły" : "norma");
        drawMiniTile(c, x1, y1 + th + gap, x1 + tw, y2, "INWERT.", invVal, d.invTempC > -90, invSub, invFg, 0xFF131B26, 0xFF263547, sc);

        // 4. Bottom-Right: SILNIK ELEKTRYCZNY MG2 (replaces duplicate FAN tile — FAN is already on bottom button!)
        int mg2Fg = d.mg2TempC <= -90 ? 0xFF546E7A : (d.mg2TempC >= 110 ? 0xFFFF5252 : (d.mg2TempC >= 85 ? 0xFFFFD600 : 0xFFE0F2F1));
        String mg2Val = d.mg2TempC <= -90 ? "--" : String.valueOf(d.mg2TempC);
        String mg2Sub = d.mg1TempC > -90 ? ("MG1 " + d.mg1TempC + "°") : "napęd";
        drawMiniTile(c, x1 + tw + gap, y1 + th + gap, x2, y2, "MG2", mg2Val, d.mg2TempC > -90, mg2Sub, mg2Fg, 0xFF131B26, 0xFF263547, sc);
    }

    private void drawMiniTile(Canvas c, float x1, float y1, float x2, float y2,
                              String title, String val, boolean drawDegree, String sub,
                              int fgCol, int bgCol, int strokeCol, float sc) {
        drawCard(c, x1, y1, x2, y2, bgCol, strokeCol, sc);
        float w = x2 - x1;
        float h = y2 - y1;
        float cx = (x1 + x2) * 0.5f;

        pTextBold.setColor(0xFFCFD8DC);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(Math.min(7.5f * sc, h * 0.15f));
        c.drawText(title, cx, y1 + h * 0.17f, pTextBold);

        // MASSIVE temperature digits + tiny superscript "°"
        float maxValW = drawDegree ? (w - 9f * sc) : (w - 4f * sc);
        float valFont = fitTextSize(pTextBold, val, maxValW, Math.min(w * 0.76f, h * 0.74f));
        pTextBold.setColor(fgCol);
        pTextBold.setTextSize(valFont);
        float valW = pTextBold.measureText(val);
        float valBaseY = y1 + h * 0.77f;

        if (drawDegree) {
            float degFont = valFont * 0.34f;
            pTextBold.setTextSize(degFont);
            float degW = pTextBold.measureText("°");
            float startX = cx - (valW + degW) * 0.5f;
            pTextBold.setTextAlign(Paint.Align.LEFT);
            pTextBold.setTextSize(valFont);
            c.drawText(val, startX, valBaseY, pTextBold);
            pTextBold.setTextSize(degFont);
            c.drawText("°", startX + valW + 0.5f * sc, valBaseY - valFont * 0.46f, pTextBold);
        } else {
            pTextBold.setTextAlign(Paint.Align.CENTER);
            c.drawText(val, cx, valBaseY, pTextBold);
        }

        pTextBold.setColor(0xFFCBD5E1);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        pTextBold.setTextSize(fitTextSize(pTextBold, sub, w - 4f * sc, Math.min(7.5f * sc, h * 0.15f)));
        c.drawText(sub, cx, y2 - h * 0.045f, pTextBold);
    }

    private float fitTextSize(Paint p, String text, float maxW, float preferredSize) {
        if (text == null || text.isEmpty() || maxW <= 1f) return preferredSize;
        p.setTextSize(preferredSize);
        float measured = p.measureText(text);
        if (measured > maxW && measured > 1f) {
            return preferredSize * (maxW / measured);
        }
        return preferredSize;
    }

    private void drawCard(Canvas c, float x1, float y1, float x2, float y2, int fill, int stroke, float sc) {
        rectTmp.set(x1, y1, x2, y2);
        pFill.setColor(fill);
        c.drawRoundRect(rectTmp, 7f * sc, 7f * sc, pFill);
        pStroke.setColor(stroke);
        pStroke.setStrokeWidth(Math.max(1.4f, 1.4f * sc));
        c.drawRoundRect(rectTmp, 7f * sc, 7f * sc, pStroke);
    }

    private static int efficiencyColor(float lkwh) {
        if (lkwh <= 0.05f) return 0xFF90A4AE;
        if (lkwh <= 0.32f) return 0xFF00E676;
        if (lkwh <= 0.36f) return 0xFF9CCC65;
        if (lkwh <= 0.43f) return 0xFFFFD600;
        return 0xFFFF5252;
    }

    private static int rpmSweetSpotColor(int rpm, float lkwh) {
        if (rpm < 100) return 0xFF546E7A;
        if (rpm < 1450) {
            float t = Math.max(0f, Math.min(1f, (rpm - 1150f) / 300f));
            return lerpColor(0xFF40C4FF, 0xFF00E676, t * 0.45f);
        }
        float rpmStress = rpm <= 2200 ? 0f : Math.min(1f, (rpm - 2200f) / 1800f);
        float effStress = (lkwh <= 0.05f || lkwh <= 0.33f) ? 0f : Math.min(1f, (lkwh - 0.33f) / 0.16f);
        float stress = Math.max(rpmStress, effStress);
        if (stress <= 0.05f) return 0xFF00E676;
        if (stress < 0.35f) return lerpColor(0xFF00E676, 0xFFFFD600, (stress - 0.05f) / 0.30f);
        if (stress < 0.70f) return lerpColor(0xFFFFD600, 0xFFFF6D00, (stress - 0.35f) / 0.35f);
        return lerpColor(0xFFFF6D00, 0xFFFF1744, (stress - 0.70f) / 0.30f);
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

    private static String stageShortSub(String s) {
        if ("S4".equals(s)) return "DOGRZ.";
        if ("S3".equals(s)) return "IDLE CHK";
        if ("S2".equals(s)) return "GRZEJE";
        if ("S1b".equals(s)) return "ZIMNY";
        if ("S1a".equals(s)) return "KATAL.";
        return "ZIMNY";
    }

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

    private static int computeEvEfficiencyPct(ObdData d) {
        if (d.speedKmh < 3) return 100;
        float amps = d.hvCurrentA;
        if (amps < -3.0f) {
            return Math.max(55, Math.round(90f - Math.abs(amps) * 0.8f));
        } else if (amps <= 4.0f) {
            return 100;
        } else if (amps <= 24.0f) {
            return Math.max(78, Math.round(96f - (amps - 4f) * 0.75f));
        } else {
            return Math.max(55, Math.round(80f - (amps - 24f) * 0.50f));
        }
    }

    private static float computeIdleChargeEffPct(ObdData d) {
        if (d.instantFuelLh <= 0.1f || d.hvPowerKw >= -0.2f) return 0f;
        float fuelKw = d.instantFuelLh * 8.89f;
        return Math.max(0f, Math.min(45f, (Math.abs(d.hvPowerKw) / fuelKw) * 100f));
    }

    private static int stageBgColor(String s) {
        if ("S4".equals(s)) return 0xFF0E331F;
        if ("S3".equals(s)) return 0xFF332D10;
        if ("S2".equals(s)) return 0xFF332210;
        if ("S1b".equals(s)) return 0xFF0E2536;
        if ("S1a".equals(s)) return 0xFF0B1F33;
        return 0xFF1F2A38;
    }

    private static int stageTextColor(String s) {
        if ("S4".equals(s)) return 0xFF00E676;
        if ("S3".equals(s)) return 0xFFFFD600;
        if ("S2".equals(s)) return 0xFFFFAB40;
        if ("S1b".equals(s)) return 0xFF80D8FF;
        if ("S1a".equals(s)) return 0xFF40C4FF;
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
            pressedRect = findHitRect(x, y);
            if (pressedRect != null) invalidate();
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
            if (pressedRect != null && !pressedRect.contains(x, y)) {
                pressedRect = null;
                invalidate();
            }
            if (logPressActive && !btnLog.contains(x, y)) {
                logPressActive = false;
                removeCallbacks(logLongRunnable);
            }
            return true;
        }
        if (act == MotionEvent.ACTION_CANCEL) {
            pressedRect = null;
            invalidate();
            logPressActive = false;
            removeCallbacks(logLongRunnable);
            return true;
        }
        if (act == MotionEvent.ACTION_UP && listener != null) {
            pressedRect = null;
            invalidate();
            removeCallbacks(logLongRunnable);
            boolean wasLong = logLongFired;
            logPressActive = false;
            logLongFired = false;
            if (wasLong) return true;

            if (topStatusRect.contains(x, y)) {
                if (ObdService.DATA.connected || HudSlots.demoMode) {
                    listener.onTripSummaryClick();
                } else {
                    listener.onBtButtonClick();
                }
                return true;
            } else if (speedBigRect.contains(x, y)) {
                listener.onTripSummaryClick();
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
            } else if (btnCabin.contains(x, y)) {
                listener.onCabinAcClick();
                return true;
            } else if (btnLog.contains(x, y)) {
                listener.onLogButtonClick();
                return true;
            } else if (cardPower2Rect.contains(x, y)) {
                listener.onEcvt2Click();
                return true;
            } else if (cardRpmRect.contains(x, y) || cardPowerRect.contains(x, y)) {
                listener.onEcvtClick();
                return true;
            } else if (cardSpeedRect.contains(x, y)) {
                listener.onSpeedCardClick();
                return true;
            } else if (cardBrakeRect.contains(x, y)) {
                listener.onBrakeCardClick();
                return true;
            } else if (cardSocRect.contains(x, y)) {
                listener.onSocCardClick();
                return true;
            } else if (cardTempsRect.contains(x, y)) {
                listener.onTempsCardClick();
                return true;
            }
        }
        return true;
    }

    private RectF findHitRect(float x, float y) {
        if (btnBt.contains(x, y)) return btnBt;
        if (btnDtc.contains(x, y)) return btnDtc;
        if (btnFan.contains(x, y)) return btnFan;
        if (btnCabin.contains(x, y)) return btnCabin;
        if (btnLog.contains(x, y)) return btnLog;
        if (cardRpmRect.contains(x, y)) return cardRpmRect;
        if (cardPowerRect.contains(x, y)) return cardPowerRect;
        if (cardPower2Rect.contains(x, y)) return cardPower2Rect;
        if (cardSpeedRect.contains(x, y)) return cardSpeedRect;
        if (cardBrakeRect.contains(x, y)) return cardBrakeRect;
        if (cardSocRect.contains(x, y)) return cardSocRect;
        if (cardTempsRect.contains(x, y)) return cardTempsRect;
        if (topStatusRect.contains(x, y)) return topStatusRect;
        if (speedBigRect.contains(x, y)) return speedBigRect;
        return null;
    }
}
