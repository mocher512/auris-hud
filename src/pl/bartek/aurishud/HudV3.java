package pl.bartek.aurishud;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;

/**
 * v3.0 narrow HUD layout (approved mockup docs/hud_v3_mockup.html).
 * Everything is drawn in a logical 285 x 720 coordinate space and scaled uniformly,
 * so the split-screen column on the K2401 (HUD_W ~285 px) is 1:1 and phones scale up.
 *
 * Top band = speed + ELM status, state word + RPM (or EV badge), one thick coach bar and big numbers.
 * Body = fuel card, battery card, BAT HV / SILNIK tiles, ICE kW column (hidden in EV) and EV kW column.
 */
final class HudV3 {
    static final float BASE_W = 285f;
    static final float BASE_H = 720f;
    static final float COMPACT_W = 195f;
    static final float COMPACT_H = 330f;

    // Palette {bg, border, text}
    private static final int[] GREEN = {0xFF0D3520, 0xFF00E676, 0xFF7CFFB2};
    private static final int[] AMBER = {0xFF33270A, 0xFFFFC400, 0xFFFFD966};
    private static final int[] BLUE = {0xFF0B2338, 0xFF40A9FF, 0xFF8CCBFF};
    private static final int[] RED = {0xFF3A0D10, 0xFFFF5252, 0xFFFF8A8A};
    private static final int[] RED_STILL = {0xFF2E0E11, 0xFFFF5252, 0xFFFF8A8A};
    private static final int[] GREY = {0xFF151B22, 0xFF33414D, 0xFF9FB2C0};

    private static final int TXT = 0xFFE8EEF2;
    private static final int LBL = 0xFF8FA3B3;
    private static final int SUB = 0xFFC9D6DF;
    private static final int CARD = 0xFF111821;
    private static final int CARD_BD = 0xFF1D2833;

    private static final int K_HEADROOM = 1, K_METER = 2, K_BRAKE_OK = 3, K_BRAKE_HARD = 4, K_TEXT = 5, K_REGEN = 6;
    private static final android.graphics.ColorFilter THUMB_TINT =
        new android.graphics.PorterDuffColorFilter(0xFF3DEB7A, android.graphics.PorterDuff.Mode.SRC_IN);

    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface tfBlack;
    private final Typeface tfBold;
    private final RectF tmp = new RectF();

    // Hit areas in SCREEN pixels (filled on every draw)
    final RectF hitTop = new RectF();
    final RectF hitSpeed = new RectF();
    final RectF hitWord = new RectF();
    final RectF hitCoach = new RectF();
    final RectF hitRpm = new RectF();
    final RectF hitPower = new RectF();
    final RectF hitPower2 = new RectF();
    final RectF hitFuel = new RectF();
    final RectF hitSoc = new RectF();
    final RectF hitTemps = new RectF();
    final RectF hitOpt = new RectF();
    final RectF hitDtc = new RectF();
    final RectF hitFan = new RectF();
    final RectF hitCabin = new RectF();
    final RectF hitLog = new RectF();
    float scale = 1f;
    float ox = 0f, oy = 0f;
    float lastBarBotPx = 0f;
    private final android.graphics.Path engPath = new android.graphics.Path();
    private final android.graphics.Path barClipPath = new android.graphics.Path();
    private float smoothEta = 0f;

    HudV3() {
        pStroke.setStyle(Paint.Style.STROKE);
        tfBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
        tfBlack = Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.SANS_SERIF, 900, false) : tfBold;
        if (Build.VERSION.SDK_INT >= 21) {
            pText.setFontFeatureSettings("tnum");
        }
    }

    /** Always use the compact v4 layout on all screen ratios (floating overlay, split, portrait, landscape). */
    static boolean wants(int w, int h) {
        return w > 0 && h > 0;
    }

    static boolean wantsWide(int w, int h) {
        return false;
    }

    // ------------------------------------------------------------------ band state
    private static final class Band {
        int[] pal = GREEN;
        boolean pulse;
        String word = "";
        boolean evBadge;
        String rpm = null;
        int kind = K_TEXT;
        float barFrac;        // 0..1 fill (headroom / brake / regen) or needle position (meter)
        int barCol;
        String lblRight = "";
        int lblRightCol;
        String lblLeft = "";
        int lblLeftCol;
        String big = "";
        int bigCol;
        String small = "";
        String line1 = "", line2 = "";
        String overheatBanner = null;
    }

    // Instant standstill when speed hits 0 km/h (zero "PŁYNNIE" flash between HAMULEC and POSTÓJ!).
    // Keeps a tiny release threshold (speed >= 3 km/h) so 1-2 km/h creep doesn't flicker.
    private boolean wasStanding = true;

    private boolean isStanding(ObdData d) {
        if (d.speedKmh <= 0) {
            wasStanding = true;
            return true;
        }
        if (d.speedKmh >= 3) {
            wasStanding = false;
            return false;
        }
        return wasStanding;
    }

    private Band computeBand(ObdData d) {
        Band b = computeBandInner(d);
        boolean live = d.connected && d.canResponding;
        if (live && d.iceTempC >= HudSlots.iceAlarmTempC) {
            boolean en = HudSlots.isEn();
            b.pal = RED;
            b.pulse = true;
            b.word = (en ? "ENGINE " : "SILNIK ") + d.iceTempC + "°";
            b.overheatBanner = en ? "⚠ EASE LOAD · CHECK COOLANT" : "⚠ ODCIĄŻ SILNIK · SPRAWDŹ PŁYN";
        }
        return b;
    }

    private Band computeBandInner(ObdData d) {
        Band b = new Band();
        boolean standing = isStanding(d);
        boolean live = d.connected && d.canResponding;
        boolean iceOn = d.iceRpm >= 100;
        int lang = HudSlots.hudLang;
        boolean en = (lang >= 2);
        boolean enFun = (lang == 3);
        boolean fun = (lang == 1);
        if (!live) {
            b.pal = GREY;
            b.word = d.connected ? (en ? "WAIT READY" : "CZEKAM NA READY") : (en ? "NO ELM" : "BRAK ELM");
            b.kind = K_TEXT;
            b.line1 = shortStr(d.statusText, 34);
            b.line2 = d.connected ? (en ? "Switch car to READY" : "Dane ruszą po włączeniu READY") : (en ? "Connecting OBD…" : "Łączę z adapterem OBD…");
            return b;
        }
        if (iceOn) b.rpm = String.valueOf(Math.round(d.iceRpm / 10f) * 10);
        else b.evBadge = true;

        if (d.isBraking && d.speedKmh > 0) {
            float regenKw = Math.max(0f, -d.hvPowerKw);
            if (d.isPureRegen) {
                b.pal = GREEN;
                b.word = enFun ? "JUICE!" : (en ? "REGEN" : (fun ? "ZBIERAM" : "REKUPERACJA"));
                b.kind = K_BRAKE_OK;
                b.barFrac = d.brakeRegenLoadPct / 100f;
                b.barCol = d.brakeRegenLoadPct >= 90 ? 0xFFFFC400 : 0xFF00C853;
                b.big = "+" + fmtKw(regenKw) + " kW";
                b.bigCol = GREEN[2];
            } else {
                if (d.speedKmh < 10) {
                    b.pal = GREEN;
                    b.word = en ? "BRAKE" : "HAMULEC";
                    b.kind = K_BRAKE_OK;
                    b.barFrac = d.brakeRegenLoadPct / 100f;
                    b.barCol = 0xFF00C853;
                    b.big = (regenKw > 0.05f ? "+" : "") + fmtKw(regenKw) + " kW";
                    b.bigCol = GREEN[2];
                    return b;
                }
                b.pal = RED_STILL;
                b.word = enFun ? "PADS!" : (en ? "BRAKE SOFT" : (fun ? "KLOCKI!" : "HAMUJ LŻEJ"));
                b.kind = K_BRAKE_HARD;
                b.barFrac = d.brakeRegenPct / 100f;
                b.big = (100 - d.brakeRegenPct) + (en ? "% friction" : "% w klocki");
                b.bigCol = 0xFFFF6B6B;
            }
            return b;
        }

        if (iceOn) {
            updateLowSocLatch(d);
            boolean lowSoc = isLowSocForcedCharge(d);
            boolean idleCheck = d.s3IdleCheckActive;
            boolean engineBraking = d.icePowerKw <= 0.6f && d.speedKmh >= 15
                && (d.instantFuelLh < 0.35f || d.accelPedalPct < 2.0f);
            if (idleCheck) {
                int leftSec = Math.max(1, 10 - d.s3IdleCheckSec);
                b.pal = AMBER;
                b.word = "CHECK";
                b.kind = K_METER;
                b.barFrac = clamp01(d.s3IdleCheckSec / 10f);
                b.barCol = 0xFFFFC400;
                b.line1 = "S3→S4 (~" + leftSec + " s)";
                b.line2 = en ? "No gas · <=12 km/h" : "Bez gazu · ≤12 km/h";
                return b;
            }
            if (lowSoc) {
                b.pal = AMBER;
                b.word = en ? "LOW SOC" : "NISKA BAT.";
                b.kind = K_METER;
                b.barFrac = 0.25f;
                b.barCol = 0xFFFF9100;
                b.big = "+" + fmtKw(Math.max(0f, -d.hvPowerKw)) + " kW";
                b.bigCol = AMBER[2];
                return b;
            }
            if (standing) {
                boolean charging = d.hvPowerKw < -0.3f;
                boolean warm = isWarmup(d.warmupStage);
                boolean isS1a = "S1a".equalsIgnoreCase(d.warmupStage);
                b.pal = isS1a ? AMBER : BLUE;
                b.word = isS1a
                    ? (en ? "CAT HEAT" : "KATALIZATOR")
                    : (warm ? (en ? "WARM UP" : "ROZGRZEWANIE") : (charging ? (en ? "CHARGING" : "ŁADUJE") : (en ? "READY" : "POSTÓJ")));
                if (warm && d.iceTempC > -90) {
                    b.kind = K_METER;
                    b.barFrac = 0.30f * clamp01(Math.max(0f, d.icePowerKw) / 12f);
                    b.barCol = isS1a ? 0xFFFF9100 : 0xFF40A9FF;
                } else {
                    b.kind = K_TEXT;
                    b.line1 = (d.iceTempC > -90 ? ((en ? "Engine " : "Silnik ") + d.iceTempC + "°C · ") : "")
                        + String.format("%.1f L/h", d.instantFuelLh);
                    b.line2 = "";
                }
                b.big = charging
                    ? ("+" + fmtKw(-d.hvPowerKw) + " kW")
                    : (fmtKw(Math.max(0f, d.icePowerKw)) + " kW");
                b.bigCol = b.pal[2];
                return b;
            }
            if (engineBraking) {
                b.pal = BLUE;
                b.word = en ? "ENG BRAKE" : "HAM. SILNIKIEM";
                b.kind = K_TEXT;
                b.line1 = en ? "0.0 L · fuel cut" : "0.0 L · bez paliwa";
                b.line2 = d.speedKmh >= 68 ? (en ? "MG1 guard >70" : "Ochrona >70 km/h") : "";
                return b;
            }
            float pwr = d.icePowerKw;
            float liveEta = etaPct(d);
            float pos;
            boolean inPeakSweetSpot = (pwr >= 13f && pwr <= 25f && d.iceRpm <= 2350)
                || (pwr > 25f && pwr <= 29f && d.iceRpm <= 2550 && liveEta >= 36f && d.hvPowerKw < 6f);
            if (pwr < 13f) {
                pos = 0.30f * Math.max(0f, pwr / 13f);
                if (d.hvPowerKw > 12f) {
                    b.pal = GREEN;
                    b.word = "ICE";
                } else {
                    b.pal = AMBER;
                    b.word = enFun ? "SEND IT" : (en ? "PUSH" : (fun ? "DAJ MU" : "DODAJ"));
                }
            } else if (inPeakSweetSpot) {
                pos = 0.30f + 0.40f * clamp01((pwr - 13f) / 14f);
                b.pal = GREEN;
                b.word = enFun ? "SWEET!" : "OPTIMUM";
            } else {
                pos = 0.70f + 0.30f * Math.min(1f, Math.max(0f, (pwr - 25f) / 25f));
                if (pwr <= 25f) pos = 0.72f;
                b.pal = AMBER;
                if (pwr > 32f) {
                    b.word = enFun ? "BACK OFF!" : (en ? "LIFT!" : (fun ? "PUŚĆ!" : "ODPUŚĆ!"));
                } else {
                    b.word = enFun ? "EASY" : (en ? "EASE" : (fun ? "LŻEJ" : "UJMIJ"));
                }
            }
            b.kind = K_METER;
            b.barFrac = pos;
            b.big = fmtKw(pwr) + " kW";
            b.bigCol = b.pal[2];
            b.small = d.instantFuelLkwh > 0.1f ? String.format("%.2f L/kWh", d.instantFuelLkwh) : "";
            return b;
        }

        // ===== EV (engine off) =====
        if (d.hvPowerKw < -0.5f && d.speedKmh >= 3) {
            float regenKw = -d.hvPowerKw;
            float lim = Math.max(5f, Math.abs(d.cclKw));
            b.pal = BLUE;
            b.word = en ? "COAST" : "ODZYSK";
            b.kind = K_REGEN;
            b.barFrac = Math.min(1f, regenKw / lim);
            b.barCol = 0xFF2F8CFF;
            b.big = "+" + fmtKw(regenKw) + " kW";
            b.bigCol = BLUE[2];
            return b;
        }
        float used = Math.max(0f, d.hvPowerKw);
        float thr = evThreshold(d);
        float ratio = thr > 0.5f ? used / thr : 0f;
        b.kind = K_HEADROOM;
        b.barFrac = Math.min(1f, ratio);
        if (ratio >= 0.7f) {
            b.pal = AMBER;
            b.word = "MAX EV";
            b.barCol = 0xFFFFC400;
            b.bigCol = AMBER[2];
        } else {
            b.pal = GREEN;
            b.word = standing ? (en ? "READY" : "POSTÓJ")
                : (used <= 3f ? (fun ? "PŁYNĘ" : "GLIDE") : (en ? "EV DRIVE" : "JAZDA EV"));
            b.barCol = 0xFF00C853;
            b.bigCol = GREEN[2];
        }
        b.big = (used > 0.05f ? "−" : "") + fmtKw(used) + " kW";
        return b;
    }

    // ------------------------------------------------------------------ draw (compact v4)
    void draw(Canvas c, int w, int h, ObdData d) {
        if (w >= h * 1.25f) {
            drawCompactLandscape(c, w, h, d, false);
        } else {
            drawCompact(c, w, h, d, false);
        }
    }

    /**
     * Landscape v4 cockpit (when window is a horizontal rectangle, w >= h * 1.25):
     * Far-left: vertical OPCJE / DTC / LOG buttons.
     * Middle-left: colored coaching frame (speed, ELM/S4, state, RPM/EV, thick coach bar).
     * Right: battery icon (SOC%, temp, fan) + 3 clickable telemetry slots (power, fuel, temp).
     */
    void drawCompactLandscape(Canvas c, int w, int h, ObdData d, boolean transparentOuter) {
        final boolean hideBtns = transparentOuter && HudSlots.floatingHideButtons;
        final float baseH = 175f;
        float aspect = (float) w / (float) h;
        final float landW = Math.max(hideBtns ? 336f : 380f, Math.min(460f, baseH * aspect));
        float s = Math.min(w / landW, h / baseH);
        final float landH = transparentOuter ? baseH : Math.max(baseH, Math.min(280f, h / s));
        scale = s;
        float drawW = landW * s;
        float drawH = landH * s;
        ox = (w - drawW) * 0.5f;
        oy = (h - drawH) * 0.5f;
        long now = System.currentTimeMillis();
        boolean flash = ((now / 500L) % 2L) == 0L;

        if (!transparentOuter) {
            c.drawColor(HudSlots.oledProtect ? 0xFF000000 : 0xFF0A0E14);
        }
        float shiftX = HudSlots.oledProtect ? (float) (Math.sin(now / 19000.0) * 2.2) : 0f;
        float shiftY = HudSlots.oledProtect ? (float) (Math.cos(now / 23000.0) * 2.2) : 0f;
        c.save();
        c.translate(ox + shiftX * s, oy + shiftY * s);
        c.scale(s, s);

        if (transparentOuter) {
            int outerBg = HudSlots.oledProtect ? 0xF4000000 : 0xEE0A0E14;
            roundBox(c, 0.5f, 0.5f, landW - 0.5f, landH - 0.5f, 14f, outerBg, 0xFF2B3A4D, 1.5f);
        }

        float pad = 5f, gap = 5f;
        float topY = pad, botY = landH - pad;

        // 1. Vertical control buttons: OPCJE / DTC / LOG (optional in floating profile!)
        float remX1, remX2;
        if (hideBtns) {
            remX1 = pad; remX2 = landW - pad;
            hitOpt.setEmpty(); hitDtc.setEmpty(); hitLog.setEmpty();
        } else {
            float btnW = 48f;
            float btnX1, btnX2;
            if (HudSlots.buttonsAltSide) {
                btnX1 = landW - pad - btnW; btnX2 = landW - pad;
                remX1 = pad; remX2 = btnX1 - gap;
            } else {
                btnX1 = pad; btnX2 = pad + btnW;
                remX1 = btnX2 + gap; remX2 = landW - pad;
            }
            drawButtons3Vertical(c, btnX1, topY, btnX2, botY, d);
        }

        // Split remaining width: 50% colored coaching frame (left), 50% telemetry panel (right)
        float remW = remX2 - remX1 - gap;
        float frameW = remW * 0.50f;
        float frameX1 = remX1, frameX2 = frameX1 + frameW;
        float rightX1 = frameX2 + gap, rightX2 = remX2;

        Band b = computeBand(d);
        boolean live = d.connected && d.canResponding;

        // 2. Middle-left colored coaching frame
        int bd = b.pal[1];
        if (b.pulse && !flash) bd = 0xFF8A1C22;
        roundBox(c, frameX1, topY, frameX2, botY, 12f, b.pal[0], bd, 2f);
        if (b.pulse && flash) {
            pStroke.setColor(0x66FF5252);
            pStroke.setStrokeWidth(5f);
            tmp.set(frameX1 - 2f, topY - 2f, frameX2 + 2f, botY + 2f);
            c.drawRoundRect(tmp, 14f, 14f, pStroke);
        }

        float ix1 = frameX1 + 8f, ix2 = frameX2 - 8f;
        computeConn(d, live);
        text(c, connTxt, ix2, topY + 13f, 11f, connDot == 0xFF00E676 ? 0xFF7CFFB2 : connDot, Paint.Align.RIGHT, tfBold);
        float connW = pText.measureText(connTxt);
        pFill.setColor(connDot);
        c.drawCircle(ix2 - connW - 7f, topY + 9.5f, 3.8f, pFill);

        String stage = d.warmupStage;
        if (live && stage != null && !stage.isEmpty() && !"--".equals(stage)) {
            boolean s4 = "S4".equals(stage);
            int[] spal = s4 ? GREEN : ("S3".equals(stage) ? AMBER : BLUE);
            pText.setTypeface(tfBlack);
            pText.setTextSize(14f);
            float sw = pText.measureText(stage) + 12f, sh = 20f;
            float sy1 = topY + 19f;
            roundBox(c, ix2 - sw, sy1, ix2, sy1 + sh, 5f, spal[0], spal[1], 1.6f);
            text(c, stage, ix2 - sw / 2f, sy1 + 15f, 14f, spal[2], Paint.Align.CENTER, tfBlack);
        }

        String spd = live ? String.valueOf(d.speedKmh) : "--";
        float spdBase = topY + 58f;
        float spdSize = fit("888", (ix2 - ix1) - 24f, 66f, tfBlack);
        text(c, spd, ix1 - 2f, spdBase, spdSize, 0xFFFFFFFF, Paint.Align.LEFT, tfBlack);
        float spdW = pText.measureText(spd);
        text(c, "km/h", Math.min(ix1 + spdW + 1f, ix2 - 26f), spdBase, 11f, 0xFF9FB2C0, Paint.Align.LEFT, tfBold);
        float splitXL = ix2 - 58f;
        setHitC(hitTop, splitXL, topY, frameX2, topY + 48f);
        setHitC(hitSpeed, frameX1, topY, splitXL, topY + 62f);

        // Row 2: State word | Clickable RPM/EV
        float r2Top = topY + 67f, r2Bot = r2Top + 36f;
        float r2Cy = (r2Top + r2Bot) * 0.5f;
        float rightW = 0f;
        int rpmSrc = HudSlots.rpmSource;
        if (live) {
            if (rpmSrc == HudSlots.RPM_ICE && b.rpm == null && b.evBadge) {
                pText.setTypeface(tfBlack);
                pText.setTextSize(20f);
                float bw = pText.measureText("EV") + 20f, bh = 28f;
                roundBox(c, ix2 - bw, r2Cy - bh / 2f, ix2, r2Cy + bh / 2f, 7f, GREEN[0], GREEN[1], 2f);
                text(c, "EV", ix2 - bw / 2f, r2Cy + 7.5f, 20f, GREEN[2], Paint.Align.CENTER, tfBlack);
                rightW = bw;
            } else {
                int rVal, rCol;
                String rPref = "";
                String mTag = null;
                if (rpmSrc == HudSlots.RPM_MG1) {
                    rVal = d.mg1Rpm; rCol = BLUE[2]; mTag = "1";
                } else if (rpmSrc == HudSlots.RPM_MG2) {
                    rVal = d.mg2Rpm; rCol = GREEN[2]; mTag = "2";
                } else if (rpmSrc == HudSlots.RPM_WHEELS) {
                    rVal = HudSlots.wheelRpm(d); rCol = TXT; rPref = "◎ ";
                } else {
                    rVal = d.iceRpm;
                    rCol = d.iceRpm < RPM_LOW ? 0xFF5AA9FF : (d.iceRpm > RPM_HIGH ? 0xFFFFA726 : 0xFFFFFFFF);
                }
                String rTxt = (rVal < 0 ? "−" + (-rVal) : String.valueOf(rVal));
                float rpmSize = fit("8888", (ix2 - ix1) * 0.46f, 32f, tfBlack);
                text(c, rTxt, ix2, r2Cy + rpmSize * 0.36f, rpmSize, rCol, Paint.Align.RIGHT, tfBlack);
                rightW = pText.measureText(rTxt);
                if (mTag != null) {
                    drawMotorIcon(c, ix2 - rightW - 18f, r2Cy - 7f, 15f, 14f, mTag, rCol);
                    rightW += 19f;
                } else if (!rPref.isEmpty()) {
                    text(c, rPref, ix2 - rightW - 2f, r2Cy + 4f, 11f, rCol, Paint.Align.RIGHT, tfBold);
                    rightW += pText.measureText(rPref) + 2f;
                }
            }
        }
        setHitC(hitRpm, ix2 - Math.max(rightW + 8f, 62f), r2Top - 2f, frameX2, r2Bot + 2f);

        float wordMax = (ix2 - ix1) - rightW - 6f;
        if ("OPTIMUM".equals(b.word)) {
            pText.setColorFilter(THUMB_TINT);
            float ts = fit("\uD83D\uDC4D", wordMax, 32f, Typeface.DEFAULT);
            text(c, "\uD83D\uDC4D", ix1, r2Cy + ts * 0.36f, ts, 0xFF3DEB7A, Paint.Align.LEFT, Typeface.DEFAULT);
            pText.setColorFilter(null);
        } else {
            boolean isS1a = "S1a".equalsIgnoreCase(d.warmupStage);
            String wStr = (isWarmup(d.warmupStage) && d.speedKmh < 3 && d.iceRpm >= 100 && !isLowSocForcedCharge(d))
                ? (isS1a ? (HudSlots.isEn() ? "CAT HEAT" : "KATALIZATOR")
                         : (HudSlots.isEn() ? "WARM UP" : "ROZGRZEWANIE"))
                : b.word;
            float wordSize = fit(wStr, wordMax, b.pal == GREY ? 18f : 22f, tfBlack);
            text(c, wStr, ix1, r2Cy + wordSize * 0.36f, wordSize, b.pal[2], Paint.Align.LEFT, tfBlack);
        }
        setHitC(hitWord, frameX1, r2Top, ix2 - Math.max(rightW + 8f, 62f), r2Bot);

        // Row 3: Thick Coach Bar filling bottom of frame (keeps economizer visible during warm-up & overheat!)
        float barTop = r2Bot + 8f, barBot = botY - 10f;
        drawCoachArea(c, ix1, ix2, barTop, barBot, d, b, live);
        setHitC(hitCoach, frameX1, barTop, frameX2, barBot);

        // 3. Right telemetry panel (4 clickable numerical slots on LEFT + 85px Battery with Mini-Economizer on RIGHT)
        roundBox(c, rightX1, topY, rightX2, botY, 12f, CARD, CARD_BD, 1.5f);
        float rxIn1 = rightX1 + 6f, rxIn2 = rightX2 - 6f;
        float ryIn1 = topY + 6f, ryIn2 = botY - 6f;
        float batW = Math.min(85f, (rxIn2 - rxIn1) * 0.49f);
        float sx1 = rxIn1, sx2 = rxIn2 - batW - 4f;
        float bx1 = rxIn2 - batW, bx2 = rxIn2;

        float slotH = (ryIn2 - ryIn1) / 4f;
        drawAnySlot(c, sx1, ryIn1, sx2, ryIn1 + slotH, d, live, HudSlots.leftSlots[0]);
        setHitC(hitPower2, sx1, ryIn1, sx2, ryIn1 + slotH);
        drawAnySlot(c, sx1, ryIn1 + slotH, sx2, ryIn1 + 2f * slotH, d, live, HudSlots.leftSlots[1]);
        setHitC(hitPower, sx1, ryIn1 + slotH, sx2, ryIn1 + 2f * slotH);
        drawAnySlot(c, sx1, ryIn1 + 2f * slotH, sx2, ryIn1 + 3f * slotH, d, live, HudSlots.leftSlots[2]);
        setHitC(hitFuel, sx1, ryIn1 + 2f * slotH, sx2, ryIn1 + 3f * slotH);
        drawAnySlot(c, sx1, ryIn1 + 3f * slotH, sx2, ryIn2, d, live, HudSlots.leftSlots[3]);
        setHitC(hitTemps, sx1, ryIn1 + 3f * slotH, sx2, ryIn2 + 4f);

        drawBatteryPanel(c, bx1, ryIn1, bx2, ryIn2, d, live);

        if (HudSlots.oledProtect) {
            drawOledDots(c, landW, landH, now);
        }
        c.restore();
    }

    /** Compact v4 cockpit (logical 195 x 330+, stretches coach bar to fill full screen height in normal mode). */
    void drawCompact(Canvas c, int w, int h, ObdData d, boolean transparentOuter) {
        final boolean hideBtns = transparentOuter && HudSlots.floatingHideButtons;
        final float baseCompactH = hideBtns ? (COMPACT_H - 48f) : COMPACT_H;
        float s = Math.min(w / COMPACT_W, h / baseCompactH);
        float effH = transparentOuter ? baseCompactH : Math.max(baseCompactH, Math.min(540f, h / s));
        scale = s;
        float drawW = COMPACT_W * s;
        float drawH = effH * s;
        ox = (w - drawW) * 0.5f;
        oy = (h - drawH) * 0.5f;
        long now = System.currentTimeMillis();
        boolean flash = ((now / 500L) % 2L) == 0L;

        if (!transparentOuter) {
            c.drawColor(HudSlots.oledProtect ? 0xFF000000 : 0xFF0A0E14);
        }
        float shiftX = HudSlots.oledProtect ? (float) (Math.sin(now / 19000.0) * 2.2) : 0f;
        float shiftY = HudSlots.oledProtect ? (float) (Math.cos(now / 23000.0) * 2.2) : 0f;
        c.save();
        c.translate(ox + shiftX * s, oy + shiftY * s);
        c.scale(s, s);

        // Rounded outer frame for floating overlay crispness
        if (transparentOuter) {
            int outerBg = HudSlots.oledProtect ? 0xF4000000 : 0xEE0A0E14;
            roundBox(c, 0.5f, 0.5f, COMPACT_W - 0.5f, effH - 0.5f, 14f, outerBg, 0xFF2B3A4D, 1.5f);
        }

        float pad = 5f, gap = 5f, btnH = 43f;
        Band b = computeBand(d);
        if (hideBtns) {
            hitOpt.setEmpty(); hitDtc.setEmpty(); hitLog.setEmpty();
            drawBandCompact(c, pad, pad, COMPACT_W - pad, effH - pad, d, b, flash);
        } else {
            float bandTop, bandBot, botTop, botBot;
            if (HudSlots.buttonsAltSide) {
                botTop = pad; botBot = pad + btnH;
                bandTop = botBot + gap; bandBot = effH - pad;
            } else {
                bandTop = pad; bandBot = effH - pad - gap - btnH;
                botTop = bandBot + gap; botBot = effH - pad;
            }
            drawBandCompact(c, pad, bandTop, COMPACT_W - pad, bandBot, d, b, flash);
            drawButtons3(c, pad, botTop, COMPACT_W - pad, botBot, d);
        }
        if (HudSlots.oledProtect) {
            drawOledDots(c, COMPACT_W, effH, now);
        }
        c.restore();
    }

    /**
     * OLED burn-in protection: gentle 12% dim + tiny ~1.5 physical-pixel drifting micro-dots
     * so bright elements stay crisp and comfortable to look at while subpixels rest continuously.
     */
    private void drawOledDots(Canvas c, float w, float h, long now) {
        // Subtle uniform dim layer
        pFill.setColor(0x1C000000);
        c.drawRect(0f, 0f, w, h, pFill);

        // Ultra-fine ~1.5 physical-pixel dots (never giant polka dots on high-DPI phones!)
        final float step = 14f;
        final float r = Math.max(0.25f, 0.85f / Math.max(1f, scale));
        float dx = (float) ((now / 360.0) % step);
        float dy = (float) ((now / 580.0) % step);
        pFill.setColor(0x58000000);
        int row = 0;
        for (float y = dy - step; y < h + step; y += step, row++) {
            float xOff = (row & 1) == 0 ? 0f : (step * 0.5f);
            for (float x = dx + xOff - step; x < w + step; x += step) {
                c.drawCircle(x, y, r, pFill);
            }
        }
    }

    private void setHitC(RectF dst, float x1, float y1, float x2, float y2) {
        dst.set(ox + x1 * scale, oy + y1 * scale, ox + x2 * scale, oy + y2 * scale);
    }

    private void drawBandCompact(Canvas c, float x1, float y1, float x2, float y2, ObdData d, Band b, boolean flash) {
        int bd = b.pal[1];
        if (b.pulse && !flash) bd = 0xFF8A1C22;
        roundBox(c, x1, y1, x2, y2, 12f, b.pal[0], bd, 2f);
        if (b.pulse && flash) {
            pStroke.setColor(0x66FF5252);
            pStroke.setStrokeWidth(5f);
            tmp.set(x1 - 2f, y1 - 2f, x2 + 2f, y2 + 2f);
            c.drawRoundRect(tmp, 14f, 14f, pStroke);
        }
        float ix1 = x1 + 8f, ix2 = x2 - 8f;
        boolean live = d.connected && d.canResponding;

        // ===== ROW 1: HUGE 74px Speed (never shrinks on 3 digits!) | ELM + S1..S4 top-right =====
        computeConn(d, live);
        text(c, connTxt, ix2, y1 + 13f, 11f, connDot == 0xFF00E676 ? 0xFF7CFFB2 : connDot, Paint.Align.RIGHT, tfBold);
        float connW = pText.measureText(connTxt);
        pFill.setColor(connDot);
        c.drawCircle(ix2 - connW - 7f, y1 + 9.5f, 3.8f, pFill);

        // Warm-up stage badge (S1a / S1b / S2 / S3 / S4) directly under ELM rate
        String stage = d.warmupStage;
        if (live && stage != null && !stage.isEmpty() && !"--".equals(stage)) {
            boolean s4 = "S4".equals(stage);
            int[] spal = s4 ? GREEN : ("S3".equals(stage) ? AMBER : BLUE);
            pText.setTypeface(tfBlack);
            pText.setTextSize(14f);
            float sw = pText.measureText(stage) + 12f, sh = 20f;
            float sy1 = y1 + 19f;
            roundBox(c, ix2 - sw, sy1, ix2, sy1 + sh, 5f, spal[0], spal[1], 1.6f);
            text(c, stage, ix2 - sw / 2f, sy1 + 15f, 14f, spal[2], Paint.Align.CENTER, tfBlack);
        }

        // Speed: nudged higher to eliminate dead top margin and give more room to the coach bar!
        String spd = live ? String.valueOf(d.speedKmh) : "--";
        float spdBase = y1 + 52f;
        float spdSize = fit("888", (ix2 - ix1) - 24f, 68f, tfBlack);
        text(c, spd, ix1 - 2f, spdBase, spdSize, 0xFFFFFFFF, Paint.Align.LEFT, tfBlack);
        float spdW = pText.measureText(spd);
        text(c, "km/h", Math.min(ix1 + spdW + 1f, ix2 - 26f), spdBase, 11f, 0xFF9FB2C0, Paint.Align.LEFT, tfBold);
        // Split top row: right corner (ELM Hz + S4) = BT/USB picker, speed digits = Trip Summary!
        float splitX = ix2 - 58f;
        setHitC(hitTop, splitX, y1, x2, y1 + 44f);
        setHitC(hitSpeed, x1, y1, splitX, y1 + 54f);

        // ===== ROW 2: State word | Clickable RPM slot (tighter vertical packing!) =====
        float r2Top = y1 + 54f, r2Bot = r2Top + 30f;
        float r2Cy = (r2Top + r2Bot) * 0.5f;
        float rightW = 0f;
        int rpmSrc = HudSlots.rpmSource;
        if (live) {
            if (rpmSrc == HudSlots.RPM_ICE && b.rpm == null && b.evBadge) {
                pText.setTypeface(tfBlack);
                pText.setTextSize(20f);
                float bw = pText.measureText("EV") + 20f, bh = 28f;
                roundBox(c, ix2 - bw, r2Cy - bh / 2f, ix2, r2Cy + bh / 2f, 7f, GREEN[0], GREEN[1], 2f);
                text(c, "EV", ix2 - bw / 2f, r2Cy + 7.5f, 20f, GREEN[2], Paint.Align.CENTER, tfBlack);
                rightW = bw;
            } else {
                int rVal;
                int rCol;
                String rPref = "";
                String mTag = null;
                if (rpmSrc == HudSlots.RPM_MG1) {
                    rVal = d.mg1Rpm; rCol = BLUE[2]; mTag = "1";
                } else if (rpmSrc == HudSlots.RPM_MG2) {
                    rVal = d.mg2Rpm; rCol = GREEN[2]; mTag = "2";
                } else if (rpmSrc == HudSlots.RPM_WHEELS) {
                    rVal = HudSlots.wheelRpm(d); rCol = TXT; rPref = "◎ ";
                } else {
                    rVal = d.iceRpm;
                    rCol = d.iceRpm < RPM_LOW ? 0xFF5AA9FF : (d.iceRpm > RPM_HIGH ? 0xFFFFA726 : 0xFFFFFFFF);
                }
                String rTxt = (rVal < 0 ? "−" + (-rVal) : String.valueOf(rVal));
                float rpmSize = fit("8888", (ix2 - ix1) * 0.46f, 32f, tfBlack);
                text(c, rTxt, ix2, r2Cy + rpmSize * 0.36f, rpmSize, rCol, Paint.Align.RIGHT, tfBlack);
                rightW = pText.measureText(rTxt);
                if (mTag != null) {
                    drawMotorIcon(c, ix2 - rightW - 18f, r2Cy - 7f, 15f, 14f, mTag, rCol);
                    rightW += 19f;
                } else if (!rPref.isEmpty()) {
                    text(c, rPref, ix2 - rightW - 2f, r2Cy + 4f, 11f, rCol, Paint.Align.RIGHT, tfBold);
                    rightW += pText.measureText(rPref) + 2f;
                }
            }
        }
        setHitC(hitRpm, ix2 - Math.max(rightW + 8f, 64f), r2Top - 2f, x2, r2Bot + 2f);

        float wordMax = (ix2 - ix1) - rightW - 6f;
        if ("OPTIMUM".equals(b.word)) {
            pText.setColorFilter(THUMB_TINT);
            float ts = fit("\uD83D\uDC4D", wordMax, 32f, Typeface.DEFAULT);
            text(c, "\uD83D\uDC4D", ix1, r2Cy + ts * 0.36f, ts, 0xFF3DEB7A, Paint.Align.LEFT, Typeface.DEFAULT);
            pText.setColorFilter(null);
        } else {
            boolean isS1a = "S1a".equalsIgnoreCase(d.warmupStage);
            String wStr = (isWarmup(d.warmupStage) && d.speedKmh < 3 && d.iceRpm >= 100 && !isLowSocForcedCharge(d))
                ? (isS1a ? (HudSlots.isEn() ? "CAT HEAT" : "KATALIZATOR")
                         : (HudSlots.isEn() ? "WARM UP" : "ROZGRZEWANIE"))
                : b.word;
            float wordSize = fit(wStr, wordMax, b.pal == GREY ? 19f : 23f, tfBlack);
            text(c, wStr, ix1, r2Cy + wordSize * 0.36f, wordSize, b.pal[2], Paint.Align.LEFT, tfBlack);
        }
        setHitC(hitWord, x1, r2Top, ix2 - Math.max(rightW + 8f, 64f), r2Bot);

        // ===== ROW 3: Exact 50/50 split of 272px band (136px upper / 136px lower) with original 43px buttons! =====
        float extraH = Math.max(0f, (y2 - y1) - 272f);
        float barTop = r2Bot + 3f, barBot = y1 + 131f + extraH;
        lastBarBotPx = oy + barBot * scale;
        drawCoachArea(c, x1 + 5f, x2 - 5f, barTop, barBot, d, b, live);
        setHitC(hitCoach, x1, barTop, x2, barBot);

        // ===== ROW 4 (exact 50% height): Left = 4 Big Universal Slots | Right = 85px Battery + Mini-Economizer =====
        float r4Top = barBot + 3f;
        float r4Bot = y2 - 4f;

        float bx1 = ix2 - 84f, bx2 = ix2;
        float rx1 = x1 + 5f, rx2 = bx1 - 4f;
        float slotH = (r4Bot - r4Top) / 4f;

        drawAnySlot(c, rx1, r4Top, rx2, r4Top + slotH, d, live, HudSlots.leftSlots[0]);
        setHitC(hitPower2, rx1, r4Top, rx2, r4Top + slotH);

        drawAnySlot(c, rx1, r4Top + slotH, rx2, r4Top + 2f * slotH, d, live, HudSlots.leftSlots[1]);
        setHitC(hitPower, rx1, r4Top + slotH, rx2, r4Top + 2f * slotH);

        drawAnySlot(c, rx1, r4Top + 2f * slotH, rx2, r4Top + 3f * slotH, d, live, HudSlots.leftSlots[2]);
        setHitC(hitFuel, rx1, r4Top + 2f * slotH, rx2, r4Top + 3f * slotH);

        drawAnySlot(c, rx1, r4Top + 3f * slotH, rx2, r4Bot, d, live, HudSlots.leftSlots[3]);
        setHitC(hitTemps, rx1, r4Top + 3f * slotH, rx2, r4Bot + 4f);

        drawBatteryPanel(c, bx1, r4Top, bx2, r4Bot, d, live);
    }

    /**
     * Shared HV Battery Icon panel (used identically in Portrait & Landscape!):
     *   - Top: SOC %
     *   - Upper-mid: Mini-Economizer pill (DCL <- 0 -> CCL gradient + sliding white needle + centered +/-kW!)
     *   - Lower-mid: Battery Temp + 6-blade Turbine Fan (grey=factory, cyan S=Smart Auto, M=Manual)
     *   - Bottom: Ambient + Cabin/Intake Temp (tapping cabin opens AUTO A/C options!)
     */
    private void drawBatteryPanel(Canvas c, float bx1, float r4Top, float bx2, float r4Bot, ObdData d, boolean live) {
        float capW = 26f, capH = 6f;
        float bBodyTop = r4Top + capH;
        int socCol = !live ? LBL : (d.socPct < 45f ? 0xFFFF6B6B
            : (d.socPct < 50f ? AMBER[2]
            : (d.socPct <= 72f ? GREEN[2]
            : (d.socPct <= 76f ? AMBER[2] : 0xFF60A5FA))));
        int socBorder = !live ? 0xFF3A4958 : (d.socPct < 45f ? 0xFFFF5252
            : (d.socPct < 50f ? 0xFFFFC400
            : (d.socPct <= 72f ? 0xFF00E676
            : (d.socPct <= 76f ? 0xFFFFC400 : 0xFF60A5FA))));

        // Top terminal cap + body shell
        float capX = (bx1 + bx2 - capW) * 0.5f;
        tmp.set(capX, r4Top, capX + capW, bBodyTop + 1f);
        pFill.setColor(socBorder);
        c.drawRoundRect(tmp, 3f, 3f, pFill);
        roundBox(c, bx1, bBodyTop, bx2, r4Bot, 9f, 0x48000000, socBorder, 2.2f);

        float bBodyH = r4Bot - bBodyTop;
        // Tight top gap under SOC% and low Temp/Fan right above divY2 -> MUCH taller & bigger +/-kW mini-economizer pill!
        float divY2 = r4Bot - 18.5f;
        float btCy = divY2 - 15.5f;
        float pillTop = bBodyTop + bBodyH * 0.265f;
        float pillBot = Math.max(pillTop + 26f, btCy - 17.5f);

        // 1. Big SOC %
        String socNum = (live && d.socPct > 0.5f) ? String.valueOf(Math.round(d.socPct)) : "--";
        float socSize = fit(socNum, (bx2 - bx1) - 16f, Math.min(39f, (pillTop - bBodyTop) * 1.08f), tfBlack);
        pText.setTypeface(tfBlack);
        pText.setTextSize(socSize);
        float snW = pText.measureText(socNum);
        float pctW = (live && d.socPct > 0.5f) ? 10.5f : 0f;
        float sx = (bx1 + bx2 - (snW + pctW)) * 0.5f;
        float socBase = (bBodyTop + pillTop) * 0.5f + socSize * 0.35f;
        text(c, socNum, sx, socBase, socSize, socCol, Paint.Align.LEFT, tfBlack);
        if (live && d.socPct > 0.5f) {
            text(c, "%", sx + snW + 0.5f, socBase, 12f, socCol, Paint.Align.LEFT, tfBlack);
        }

        // 2. Bigger Mini-Economizer pill (wider bx1+3..bx2-3, taller ~30px -> bigger +/-kW digits!)
        float px1 = bx1 + 3f, px2 = bx2 - 3f;
        float pw = px2 - px1;
        barClipPath.reset();
        tmp.set(px1, pillTop, px2, pillBot);
        barClipPath.addRoundRect(tmp, 7f, 7f, android.graphics.Path.Direction.CW);
        c.save();
        c.clipPath(barClipPath);
        pFill.setShader(new android.graphics.LinearGradient(
            px1, 0f, px2, 0f,
            new int[] { 0xFFB45309, 0xFF15803D, 0xFF0F3D24, 0xFF0C3B5E, 0xFF0284C7, 0xFFB45309 },
            new float[] { 0f, 0.15f, 0.47f, 0.53f, 0.85f, 1f },
            android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(px1, pillTop, px2, pillBot, pFill);
        pFill.setShader(null);
        // Center 0 kW tick
        float midX = (px1 + px2) * 0.5f;
        pFill.setColor(0x55FFFFFF);
        c.drawRect(midX - 0.5f, pillTop, midX + 0.5f, pillBot, pFill);
        c.restore();

        float batKw = live ? -d.hvPowerKw : 0f; // + = charging (right), - = discharging (left)
        int pillBd = !live ? 0x66475569 : (batKw > 0.2f ? 0xAA8CCBFF : (batKw < -0.2f ? 0xAA7CFFB2 : 0x7794A3B8));
        pStroke.setStrokeWidth(1.2f);
        pStroke.setColor(pillBd);
        c.drawRoundRect(tmp, 7f, 7f, pStroke);

        // Sliding white needle vs real DCL / CCL limits!
        if (live) {
            float dcl = Math.max(8f, d.dclKw);
            float ccl = Math.max(8f, Math.abs(d.cclKw));
            float norm = (batKw >= 0f) ? clamp01(batKw / ccl) : -clamp01((-batKw) / dcl);
            float nx = midX + norm * (pw * 0.46f);
            tmp.set(nx - 2.0f, pillTop - 2.0f, nx + 2.0f, pillBot + 2.0f);
            pFill.setColor(0xBB000000);
            c.drawRoundRect(tmp.left - 1f, tmp.top - 0.8f, tmp.right + 1f, tmp.bottom + 0.8f, 2.5f, 2.5f, pFill);
            pFill.setColor(0xFFFFFFFF);
            c.drawRoundRect(tmp, 2f, 2f, pFill);
        }

        // MUCH BIGGER +/-kW value INSIDE the mini-economizer pill (color shifts white -> amber -> red near DCL/CCL!)
        String bkwSign = !live ? "" : (batKw > 0.05f ? "+" : (batKw < -0.05f ? "−" : ""));
        String bkwNum = !live ? "--" : (bkwSign + fmtKw(Math.abs(batKw)));
        float limitFrac = 0f;
        if (live) {
            float dcl = Math.max(8f, d.dclKw);
            float ccl = Math.max(8f, Math.abs(d.cclKw));
            limitFrac = (batKw >= 0f) ? clamp01(batKw / ccl) : clamp01((-batKw) / dcl);
        }
        int bkwTxtCol = !live ? LBL : (limitFrac >= 0.88f ? 0xFFFF6B6B : (limitFrac >= 0.65f ? 0xFFFFE066 : 0xFFFFFFFF));
        float bkwSz = fit("+9,9", pw - 11f, Math.min(34f, (pillBot - pillTop) * 0.88f), tfBlack);
        float kwUnitSz = bkwSz * 0.34f;
        pText.setTypeface(tfBlack);
        pText.setTextSize(bkwSz);
        float bkwW = pText.measureText(bkwNum);
        pText.setTextSize(kwUnitSz);
        float kwW = pText.measureText("kW");
        float bkwStart = midX - (bkwW + kwW + 0.8f) * 0.5f;
        float bkwBase = (pillTop + pillBot) * 0.5f + bkwSz * 0.36f;
        drawOutlinedTextCol(c, bkwNum, bkwStart, bkwBase, bkwSz, Paint.Align.LEFT, bkwTxtCol);
        drawOutlinedTextCol(c, "kW", bkwStart + bkwW + 0.8f, bkwBase, kwUnitSz, Paint.Align.LEFT, 0xFFCFD8DC);

        // 3. Lower-mid: Battery Temp + Swept 6-blade Turbine Fan (tucked right above divY2!)
        String btStr = (live && d.hvTempMaxC > -90) ? String.valueOf(d.hvTempMaxC) : "--";
        int btCol = !live ? LBL : (d.hvTempMaxC >= 42 ? 0xFFFF6B6B
            : (d.hvTempMaxC >= 36 ? AMBER[2] : (d.hvTempMaxC < 15 ? BLUE[2] : GREEN[2])));
        float btSz = fit(btStr, 34f, 24f, tfBlack);
        text(c, btStr, bx1 + 5f, btCy + btSz * 0.36f, btSz, btCol, Paint.Align.LEFT, tfBlack);
        float btW = pText.measureText(btStr);
        if (live && d.hvTempMaxC > -90) {
            text(c, "°", bx1 + 5f + btW, btCy - btSz * 0.14f, 11f, LBL, Paint.Align.LEFT, tfBlack);
        }
        drawTurbineFan(c, bx2 - 18f, btCy, 14.5f, d);

        // 4. Bottom strip: Ambient + Eco A/C crossed-out fan indicator + Cabin/Intake Temp
        pFill.setColor(0x20FFFFFF);
        c.drawRect(bx1 + 5f, divY2, bx2 - 5f, divY2 + 1f, pFill);
        float ambCy = (divY2 + r4Bot) * 0.5f + 4.0f;
        String ambTxt = (live && d.ambTempC > -90) ? ("🌤" + d.ambTempC + "°") : "🌤--";
        String inVal = (live && d.hvIntakeTempC > -90) ? (d.hvIntakeTempC + "°") : "--";
        int inCol = (live && d.hvIntakeTempC >= 35) ? AMBER[2] : SUB;
        text(c, ambTxt, bx1 + 3.5f, ambCy, 11.5f, (live && d.ambTempC < 4) ? BLUE[2] : SUB, Paint.Align.LEFT, tfBold);
        // Center crossed-out 3-blade fan icon showing 3 Eco A/C states (hold strip to toggle ON/OFF!):
        //   Active override (acEcoPaused) = amber fan + red slash
        //   Enabled / armed (acEcoEnabled) = green fan + green slash
        //   Disabled = dim grey crossed-out fan
        float fanCx = (bx1 + bx2) * 0.5f - 2f;
        float fanCy = (divY2 + r4Bot) * 0.5f;
        int ecoFanCol = d.acEcoPaused ? 0xFFFFB74D : (HudSlots.acEcoEnabled ? 0xFF7CFFB2 : 0x5564748B);
        int ecoSlashCol = d.acEcoPaused ? 0xFFFF5252 : (HudSlots.acEcoEnabled ? 0xFF7CFFB2 : 0x5564748B);
        pFill.setColor(ecoFanCol);
        c.drawCircle(fanCx, fanCy, 1.4f, pFill);
        for (int bi = 0; bi < 3; bi++) {
            double ang = Math.toRadians(bi * 120 - 30);
            float bx = fanCx + (float) Math.cos(ang) * 3.2f;
            float by = fanCy + (float) Math.sin(ang) * 3.2f;
            c.drawCircle(bx, by, 2.0f, pFill);
        }
        pStroke.setStrokeWidth(1.5f);
        pStroke.setColor(ecoSlashCol);
        c.drawLine(fanCx - 5.2f, fanCy + 5.2f, fanCx + 5.2f, fanCy - 5.2f, pStroke);
        text(c, inVal, bx2 - 3.5f, ambCy, 11.5f, inCol, Paint.Align.RIGHT, tfBold);
        float inW = pText.measureText(inVal);
        drawCabinIcon(c, bx2 - 3.5f - inW - 13f, ambCy - 10f, 12.5f, 10f, inCol);

        setHitC(hitSoc, bx1, r4Top, bx2, pillBot);
        setHitC(hitFan, bx1, pillBot, bx2, divY2);
        setHitC(hitCabin, bx1, divY2, bx2, r4Bot + 4f);
    }

    private void drawCoachArea(Canvas c, float ix1, float ix2, float barTop, float barBot, ObdData d, Band b, boolean live) {
        float availH = barBot - barTop;
        float ecoTop = barTop;

        if (b.overheatBanner != null) {
            // Compact pulsing red warning strip on top + live economizer right below it!
            float stripH = Math.min(16f, availH * 0.36f);
            tmp.set(ix1, barTop, ix2, barTop + stripH);
            pFill.setColor(0xFF6B1218);
            c.drawRoundRect(tmp, 5f, 5f, pFill);
            float bSz = fit(b.overheatBanner, (ix2 - ix1) - 8f, 10.5f, tfBlack);
            text(c, b.overheatBanner, (ix1 + ix2) * 0.5f, barTop + stripH * 0.5f + bSz * 0.35f,
                bSz, 0xFFFFCDD2, Paint.Align.CENTER, tfBlack);
            ecoTop = barTop + stripH + 4f;
        } else if (live && d.s3IdleCheckActive) {
            int leftSec = Math.max(1, 10 - d.s3IdleCheckSec);
            float frac = clamp01(d.s3IdleCheckSec / 10f);
            String chkLbl = (HudSlots.isEn() ? "⏳ IDLE CHECK ~" : "⏳ CHECK S3→S4 ~") + leftSec
                + (HudSlots.isEn() ? "s · no gas" : "s · bez gazu");
            if (availH >= 38f) {
                float stripH = Math.min(18f, availH * 0.36f);
                tmp.set(ix1, barTop, ix2, barTop + stripH);
                pFill.setColor(0xFF282008);
                c.drawRoundRect(tmp, 6f, 6f, pFill);
                float fw = (ix2 - ix1) * frac;
                if (fw > 2f) {
                    tmp.set(ix1, barTop, ix1 + Math.max(fw, 14f), barTop + stripH);
                    pFill.setColor(0xFFFFC400);
                    c.drawRoundRect(tmp, 6f, 6f, pFill);
                }
                float wSz = fit(chkLbl, (ix2 - ix1) - 8f, 11.5f, tfBlack);
                drawBarCenterTextSized(c, ix1, ix2, barTop, barTop + stripH, chkLbl, wSz);
                ecoTop = barTop + stripH + 4f;
            } else {
                tmp.set(ix1, barTop, ix2, barBot);
                pFill.setColor(0xFF282008);
                c.drawRoundRect(tmp, 8f, 8f, pFill);
                float fw = (ix2 - ix1) * frac;
                if (fw > 2f) {
                    tmp.set(ix1, barTop, ix1 + Math.max(fw, 16f), barBot);
                    pFill.setColor(0xFFFFC400);
                    c.drawRoundRect(tmp, 8f, 8f, pFill);
                }
                drawBarCenterText(c, ix1, ix2, barTop, barBot, chkLbl);
                return;
            }
        } else if (live && isLowSocForcedCharge(d)) {
            int socInt = Math.round(d.socPct);
            float frac = clamp01((d.socPct - 37f) / 13f);
            String socLbl = (HudSlots.isEn() ? "🔋 LOW SOC " : "🔋 NISKA BAT. ") + socInt + "% → 50%";
            if (availH >= 38f) {
                float stripH = Math.min(18f, availH * 0.36f);
                tmp.set(ix1, barTop, ix2, barTop + stripH);
                pFill.setColor(0xFF281A08);
                c.drawRoundRect(tmp, 6f, 6f, pFill);
                float fw = (ix2 - ix1) * frac;
                if (fw > 2f) {
                    tmp.set(ix1, barTop, ix1 + Math.max(fw, 14f), barTop + stripH);
                    pFill.setColor(0xFFFF9100);
                    c.drawRoundRect(tmp, 6f, 6f, pFill);
                }
                float wSz = fit(socLbl, (ix2 - ix1) - 8f, 11.5f, tfBlack);
                drawBarCenterTextSized(c, ix1, ix2, barTop, barTop + stripH, socLbl, wSz);
                ecoTop = barTop + stripH + 4f;
            } else if (d.speedKmh < 3) {
                tmp.set(ix1, barTop, ix2, barBot);
                pFill.setColor(0xFF281A08);
                c.drawRoundRect(tmp, 8f, 8f, pFill);
                float fw = (ix2 - ix1) * frac;
                if (fw > 2f) {
                    tmp.set(ix1, barTop, ix1 + Math.max(fw, 16f), barBot);
                    pFill.setColor(0xFFFF9100);
                    c.drawRoundRect(tmp, 8f, 8f, pFill);
                }
                drawBarCenterText(c, ix1, ix2, barTop, barBot, socLbl);
                return;
            }
        } else if (live && d.iceRpm >= 100 && isWarmup(d.warmupStage) && d.iceTempC > -90) {
            boolean isS1a = "S1a".equalsIgnoreCase(d.warmupStage);
            int targetC = d.iceTempC < 40 ? 40 : 70;
            float frac = d.iceTempC < 40 ? clamp01((d.iceTempC - 5f) / 35f) : clamp01((d.iceTempC - 40f) / 30f);
            if (availH >= 38f) {
                // Slim warm-up progress strip on top + live economizer right below it!
                float stripH = Math.min(18f, availH * 0.36f);
                tmp.set(ix1, barTop, ix2, barTop + stripH);
                pFill.setColor(isS1a ? 0xFF281A08 : 0xFF10202E);
                c.drawRoundRect(tmp, 6f, 6f, pFill);
                float fw = (ix2 - ix1) * frac;
                if (fw > 2f) {
                    tmp.set(ix1, barTop, ix1 + Math.max(fw, 14f), barTop + stripH);
                    pFill.setColor(isS1a ? 0xFFFF9100 : 0xFF40A9FF);
                    c.drawRoundRect(tmp, 6f, 6f, pFill);
                }
                String wLbl = (isS1a ? "S1a " : "") + d.iceTempC + "° → " + targetC + "°";
                float wSz = fit(wLbl, (ix2 - ix1) - 8f, 11.5f, tfBlack);
                drawBarCenterTextSized(c, ix1, ix2, barTop, barTop + stripH, wLbl, wSz);
                ecoTop = barTop + stripH + 4f;
            } else if (d.speedKmh < 3) {
                // Ultra-compact floating window at standstill: show warm-up bar + efficiency
                tmp.set(ix1, barTop, ix2, barBot);
                pFill.setColor(isS1a ? 0xFF281A08 : 0xFF10202E);
                c.drawRoundRect(tmp, 8f, 8f, pFill);
                float fw = (ix2 - ix1) * frac;
                if (fw > 2f) {
                    tmp.set(ix1, barTop, ix1 + Math.max(fw, 16f), barBot);
                    pFill.setColor(isS1a ? 0xFFFF9100 : 0xFF40A9FF);
                    c.drawRoundRect(tmp, 8f, 8f, pFill);
                }
                int etaW = computeWarmupEtaPct(d, isS1a);
                drawBarCenterText(c, ix1, ix2, barTop, barBot, d.iceTempC + "° → " + targetC + "° · η " + etaW + "%");
                return;
            }
        } else if (live && d.hvTempMaxC >= 40 && availH >= 38f) {
            boolean hotCrit = d.hvTempMaxC >= 42;
            boolean limited = d.dclKw < 22f || Math.abs(d.cclKw) < 20f;
            float stripH = Math.min(18f, availH * 0.36f);
            tmp.set(ix1, barTop, ix2, barTop + stripH);
            pFill.setColor(hotCrit ? 0xFF5A1418 : 0xFF3A2208);
            c.drawRoundRect(tmp, 6f, 6f, pFill);
            String hvLbl;
            if (limited) {
                hvLbl = HudSlots.isEn()
                    ? ("🔥 HV BAT " + d.hvTempMaxC + "° · LIMIT DCL " + Math.round(d.dclKw) + " / CCL " + Math.round(Math.abs(d.cclKw)) + " kW")
                    : ("🔥 BAT. HV " + d.hvTempMaxC + "° · LIMIT EV " + Math.round(d.dclKw) + " / ODZ " + Math.round(Math.abs(d.cclKw)) + " kW");
            } else {
                hvLbl = HudSlots.isEn()
                    ? ("🔥 HV BAT " + d.hvTempMaxC + "° · COOL CABIN")
                    : ("🔥 BAT. HV " + d.hvTempMaxC + "° · CHŁODŹ KABINĘ");
            }
            float hSz = fit(hvLbl, (ix2 - ix1) - 8f, 11.0f, tfBlack);
            text(c, hvLbl, (ix1 + ix2) * 0.5f, barTop + stripH * 0.5f + hSz * 0.35f,
                hSz, hotCrit ? 0xFFFFCDD2 : 0xFFFFE0B2, Paint.Align.CENTER, tfBlack);
            ecoTop = barTop + stripH + 4f;
        } else if (live && d.hvTempMaxC > -90 && d.hvTempMaxC <= 10 && availH >= 38f) {
            boolean limited = d.dclKw < 22f || Math.abs(d.cclKw) < 20f;
            boolean cabinWarm = d.hvIntakeTempC > -90 && d.hvIntakeTempC >= d.hvTempMaxC + 4;
            float stripH = Math.min(18f, availH * 0.36f);
            tmp.set(ix1, barTop, ix2, barTop + stripH);
            pFill.setColor(0xFF0E2438);
            c.drawRoundRect(tmp, 6f, 6f, pFill);
            String hvLbl;
            if (limited) {
                hvLbl = HudSlots.isEn()
                    ? ("❄ HV BAT " + d.hvTempMaxC + "° · LIMIT DCL " + Math.round(d.dclKw) + " / CCL " + Math.round(Math.abs(d.cclKw)) + " kW")
                    : ("❄ BAT. HV " + d.hvTempMaxC + "° · LIMIT EV " + Math.round(d.dclKw) + " / ODZ " + Math.round(Math.abs(d.cclKw)) + " kW");
            } else if (cabinWarm) {
                hvLbl = HudSlots.isEn()
                    ? ("❄ HV BAT " + d.hvTempMaxC + "° · CABIN WARMING FAN")
                    : ("❄ BAT. HV " + d.hvTempMaxC + "° · GRZANIE Z KABINY");
            } else {
                hvLbl = HudSlots.isEn()
                    ? ("❄ HV BAT " + d.hvTempMaxC + "° · COLD BATTERY")
                    : ("❄ BAT. HV " + d.hvTempMaxC + "° · ZIMNA BATERIA");
            }
            float cSz = fit(hvLbl, (ix2 - ix1) - 8f, 11.0f, tfBlack);
            text(c, hvLbl, (ix1 + ix2) * 0.5f, barTop + stripH * 0.5f + cSz * 0.35f,
                cSz, 0xFFB3E5FC, Paint.Align.CENTER, tfBlack);
            ecoTop = barTop + stripH + 4f;
        }

        drawCoach(c, ix1, ix2, ecoTop, barBot, barBot + 10f, 13f, b);
        if (b.kind == K_BRAKE_HARD) {
            String brkTxt = (100 - d.brakeRegenPct) + (HudSlots.isEn() ? "% friction" : "% w klocki");
            float brkSz = fit(brkTxt, (ix2 - ix1) - 10f, Math.min(22f, (barBot - ecoTop) * 0.72f), tfBlack);
            drawBarCenterTextSized(c, ix1, ix2, ecoTop, barBot, brkTxt, brkSz);
        } else if (live) {
            drawCoachBarFixed3Cols(c, ix1, ix2, ecoTop, barBot, d, b);
        }
    }

    /**
     * Draws up to 3 customizable, FIXED-POSITION columns on the coach bar (ZERO horizontal jumping!).
     * Any parameter ID from NAPĘD / PALIWO / TEMP / DIAG can be assigned to HudSlots.ecoSlots[0..2] (-1 = off).
     * Remaining enabled items automatically maximize to fill the bar based on their worst-case templates!
     */
    private void drawCoachBarFixed3Cols(Canvas c, float x1, float x2, float y1, float y2, ObdData d, Band b) {
        int[] activeIds = new int[3];
        int cnt = 0;
        for (int i = 0; i < 3; i++) {
            if (HudSlots.ecoSlots[i] >= 0) activeIds[cnt++] = HudSlots.ecoSlots[i];
        }
        if (cnt == 0) return;

        // Format each active slot: [0]=prefix, [1]=liveVal, [2]=unit, [3]=worstValTemplate, [4]=worstUnitTemplate
        String[][] cells = new String[cnt][5];
        for (int i = 0; i < cnt; i++) {
            formatEcoCell(activeIds[i], d, b, cells[i]);
        }

        float bw = x2 - x1;
        float bh = y2 - y1;
        float refSz = 20f;
        float[] preW = new float[cnt];
        float[] valW = new float[cnt];
        float[] unitW = new float[cnt];
        float[] slotRef = new float[cnt];
        float totalRef = 0f;

        pText.setTypeface(tfBlack);
        for (int i = 0; i < cnt; i++) {
            String pre = cells[i][0];
            String wVal = cells[i][3];
            String wUnit = cells[i][4];
            if (!pre.isEmpty()) {
                pText.setTextSize(refSz * 0.48f);
                preW[i] = pText.measureText(pre) + 1.0f;
            }
            pText.setTextSize(refSz);
            valW[i] = pText.measureText(wVal);
            if (!wUnit.isEmpty()) {
                float uScale = wUnit.length() >= 4 ? 0.38f : 0.42f;
                pText.setTextSize(refSz * uScale);
                unitW[i] = pText.measureText(wUnit) + 1.2f;
            }
            slotRef[i] = preW[i] + valW[i] + unitW[i];
            totalRef += slotRef[i];
        }

        float padX = (cnt == 1) ? 10f : 8f;
        float minGap = (cnt == 1) ? 0f : ((cnt == 2) ? 10f : 5f);
        float availW = Math.max(20f, bw - padX - minGap * (cnt - 1));
        float maxByW = refSz * (availW / Math.max(1f, totalRef));
        float maxByH = (cnt == 1) ? (bh * 0.86f)
            : ((cnt == 2) ? (bh * 0.76f) : Math.min(20.5f, bh * 0.64f));
        float numSz = Math.min(maxByW, maxByH);
        float scale = numSz / refSz;
        float baseY = (y1 + y2) * 0.5f + numSz * 0.36f;

        float usedW = totalRef * scale;
        float curX;
        float gap;
        if (cnt == 1) {
            curX = x1 + (bw - usedW) * 0.5f;
            gap = 0f;
        } else {
            float margin = Math.max(4f, (bw - usedW) / (cnt + 1f));
            gap = margin;
            curX = x1 + margin;
        }

        for (int i = 0; i < cnt; i++) {
            String pre = cells[i][0];
            String val = cells[i][1];
            String unit = cells[i][2];
            String wUnit = cells[i][4];
            float sw = slotRef[i] * scale;
            if (!val.isEmpty()) {
                float valRightX = curX + (preW[i] + valW[i]) * scale;
                drawOutlinedText(c, val, valRightX, baseY, numSz, Paint.Align.RIGHT);
                if (!pre.isEmpty()) {
                    pText.setTypeface(tfBlack);
                    pText.setTextSize(numSz);
                    float actualValW = pText.measureText(val);
                    drawOutlinedText(c, pre, valRightX - actualValW - 1.0f * scale, baseY, numSz * 0.48f, Paint.Align.RIGHT);
                }
                if (!unit.isEmpty()) {
                    float uScale = wUnit.length() >= 4 ? 0.38f : 0.42f;
                    drawOutlinedText(c, unit, valRightX + 1.1f * scale, baseY, numSz * uScale, Paint.Align.LEFT);
                }
            }
            curX += sw + gap;
        }
    }

    /** Formats ANY parameter ID for the Economizer bar: out = {prefix, liveVal, unit, worstValTpl, worstUnitTpl}. */
    private void formatEcoCell(int id, ObdData d, Band b, String[] out) {
        out[0] = ""; out[1] = ""; out[2] = ""; out[3] = "888"; out[4] = "";
        String hpUnit = HudSlots.isEn() ? "HP" : "KM";
        boolean iceOn = d.iceRpm >= 100;

        if (id >= HudSlots.CAT_DIAG) {
            switch (id) {
                case HudSlots.DIAG_IGN:
                    out[1] = iceOn ? String.valueOf(Math.round(d.ignTimingDeg)) : "--";
                    out[2] = "°"; out[3] = "-18"; out[4] = "°"; break;
                case HudSlots.DIAG_AUX12V:
                    out[1] = d.aux12vV > 5f ? String.format("%.1f", d.aux12vV) : "--";
                    out[2] = "V"; out[3] = "14,4"; out[4] = "V"; break;
                case HudSlots.DIAG_EGR:
                    out[0] = "EGR"; out[1] = d.egrPct >= 0f ? String.valueOf(Math.round(d.egrPct)) : "--";
                    out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
                case HudSlots.DIAG_STFT:
                    out[0] = "ST"; out[1] = String.format("%+.1f", d.stftPct);
                    out[2] = "%"; out[3] = "+9,9"; out[4] = "%"; break;
                case HudSlots.DIAG_LTFT:
                    out[0] = "LT"; out[1] = String.format("%+.1f", d.ltftPct);
                    out[2] = "%"; out[3] = "+9,9"; out[4] = "%"; break;
                case HudSlots.DIAG_LOAD:
                    out[0] = "L"; out[1] = String.valueOf(Math.round(d.iceLoadPct));
                    out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
                case HudSlots.DIAG_PEDAL:
                    out[0] = "G"; out[1] = String.valueOf(Math.round(d.accelPedalPct));
                    out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
                case HudSlots.DIAG_THROTTLE:
                    out[0] = "P"; out[1] = String.valueOf(Math.round(d.throttlePct));
                    out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
                case HudSlots.DIAG_HV_AMP:
                    float a = -d.hvCurrentA;
                    out[1] = (a > 0.5f ? "+" : (a < -0.5f ? "−" : "")) + Math.round(Math.abs(a));
                    out[2] = "A"; out[3] = "+120"; out[4] = "A"; break;
                case HudSlots.DIAG_HV_VOLT:
                    out[1] = d.hvVoltageV > 50f ? String.valueOf(Math.round(d.hvVoltageV)) : "--";
                    out[2] = "V"; out[3] = "240"; out[4] = "V"; break;
                case HudSlots.DIAG_REGEN_PCT:
                    int rp = d.sessionBrakesTotal > 0 ? Math.round((d.sessionBrakesPure * 100f) / d.sessionBrakesTotal) : -1;
                    out[0] = "♻"; out[1] = rp >= 0 ? String.valueOf(rp) : "--";
                    out[2] = "%"; out[3] = "100"; out[4] = "%"; break;
            }
            return;
        }
        if (id >= HudSlots.CAT_TEMP) {
            int t = -99;
            switch (id - HudSlots.CAT_TEMP) {
                case HudSlots.TEMP_ICE:    t = d.iceTempC; out[0] = "ICE"; break;
                case HudSlots.TEMP_BAT:    t = d.hvTempMaxC; out[0] = "HV"; break;
                case HudSlots.TEMP_INTAKE: t = d.hvIntakeTempC; out[0] = "IN"; break;
                case HudSlots.TEMP_INV:    t = d.invTempC; out[0] = "INV"; break;
                case HudSlots.TEMP_MG1:    t = d.mg1TempC; out[0] = "M1"; break;
                case HudSlots.TEMP_MG2:    t = d.mg2TempC; out[0] = "M2"; break;
                case HudSlots.TEMP_AMB:    t = d.ambTempC; out[0] = "OUT"; break;
                case HudSlots.TEMP_CAT:    t = d.catTempC; out[0] = "CAT"; out[3] = "888"; break;
            }
            out[1] = t > -90 ? String.valueOf(t) : "--";
            out[2] = "°C";
            if (id != HudSlots.CAT_TEMP + HudSlots.TEMP_CAT) out[3] = "99";
            out[4] = "°C";
            return;
        }
        if (id >= HudSlots.CAT_FUEL) {
            switch (id - HudSlots.CAT_FUEL) {
                case HudSlots.FUEL_INST: {
                    float fv = !iceOn ? 0f : (d.speedKmh < 3 ? d.instantFuelLh : d.instantFuelL100) * HudSlots.fuelCalib;
                    out[1] = fmtFuel(fv);
                    out[2] = (iceOn && d.speedKmh < 3) ? "L/h" : "L/100";
                    out[3] = "99,9"; out[4] = "L/100"; break;
                }
                case HudSlots.FUEL_AVG:
                    out[1] = d.avgFuelL100 > 0.05f ? fmtFuel(d.avgFuelL100) : "--";
                    out[2] = "L/100"; out[3] = "19,9"; out[4] = "L/100"; break;
                case HudSlots.FUEL_TANK_AVG: {
                    double tAvg = HudSlots.tankDistKm > 0.2 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0 : 0.0;
                    out[1] = tAvg > 0.1 ? fmtFuel(tAvg) : "--";
                    out[2] = "BAK"; out[3] = "19,9"; out[4] = "BAK"; break;
                }
                case HudSlots.FUEL_TANK_L: {
                    float lit = d.fuelLiters >= 0f ? d.fuelLiters : (d.fuelLevelPct >= 0f ? (d.fuelLevelPct / 100f) * HudSlots.tankCapL : -1f);
                    out[1] = lit >= 0f ? String.format("%.1f", lit) : "--";
                    out[2] = "L"; out[3] = "45,0"; out[4] = "L"; break;
                }
                case HudSlots.FUEL_TANK_PCT: {
                    float pctVal = d.canFuelRaw >= 0 ? (d.canFuelRaw / 2.55f) : d.fuelLevelPct;
                    out[1] = pctVal >= 0f ? String.valueOf(Math.round(pctVal)) : "--";
                    out[2] = "%"; out[3] = "100"; out[4] = "%"; break;
                }
                case HudSlots.FUEL_RANGE_KM: {
                    float lit = d.fuelLiters >= 0f ? d.fuelLiters : (d.fuelLevelPct >= 0f ? (d.fuelLevelPct / 100f) * HudSlots.tankCapL : -1f);
                    if (lit >= 0f) {
                        double tAvg = HudSlots.tankDistKm > 2.0 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0 : 0.0;
                        float refAvg = tAvg > 2.0 ? (float) tAvg : (d.avgFuelL100 > 2.0f ? d.avgFuelL100 : 5.5f);
                        out[1] = String.valueOf(Math.round((lit / Math.max(2.5f, refAvg)) * 100f));
                    } else out[1] = "--";
                    out[2] = "km"; out[3] = "888"; out[4] = "km"; break;
                }
                case HudSlots.FUEL_BSFC:
                    out[1] = d.instantBsfcGkwh > 100f ? String.valueOf(Math.round(d.instantBsfcGkwh)) : "--";
                    out[2] = "g/kW"; out[3] = "399"; out[4] = "g/kW"; break;
                case HudSlots.FUEL_ETA: {
                    float eta = HudSlots.avgEtaPct(d);
                    out[0] = "η̄"; out[1] = eta > 1f ? String.valueOf(Math.round(eta)) : "--";
                    out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
                }
                case HudSlots.FUEL_EV_TIME:
                    out[0] = "EV"; out[1] = String.valueOf(HudSlots.evTimePct(d));
                    out[2] = "%"; out[3] = "100"; out[4] = "%"; break;
            }
            return;
        }
        // CAT_PWR (0..19)
        switch (id) {
            case HudSlots.PWR_VEH_HP: {
                if (d.speedKmh == 0) {
                    // At standstill, show live HV auxiliary draw / charge in kW instead of flickering "1 KM"
                    float kw = d.hvPowerKw;
                    out[1] = (kw < -0.1f ? "+" : "") + String.format("%.1f", Math.abs(kw));
                    out[2] = "kW"; out[3] = "+9.9"; out[4] = "kW"; break;
                }
                int hpVal = 0; String sg = "";
                if (b.kind == K_METER) hpVal = Math.round(Math.max(0f, HudSlots.sysKw(d)) * 1.35962f);
                else if (b.kind == K_HEADROOM) hpVal = Math.round(Math.max(0f, d.hvPowerKw) * 1.35962f);
                else if (b.kind == K_REGEN || b.kind == K_BRAKE_OK) {
                    hpVal = Math.round(Math.max(0f, -d.hvPowerKw) * 1.35962f);
                    if (hpVal > 0) sg = "+";
                }
                out[1] = hpVal > 0 ? (sg + hpVal) : "";
                out[2] = hpUnit; out[3] = "136"; out[4] = hpUnit; break;
            }
            case HudSlots.PWR_VEH_KW: {
                float kw = HudSlots.sysKw(d);
                if (b.kind == K_REGEN || b.kind == K_BRAKE_OK) kw = -d.hvPowerKw;
                out[1] = (kw > 0.05f ? "+" : (kw < -0.05f ? "−" : "")) + fmtKw(Math.abs(kw));
                out[2] = "kW"; out[3] = "+99"; out[4] = "kW"; break;
            }
            case HudSlots.PWR_WHL_HP: {
                int wHp = Math.round(HudSlots.hp(HudSlots.wheelKw(d)));
                out[1] = (wHp > 0 ? "+" : (wHp < 0 ? "−" : "")) + Math.abs(wHp);
                out[2] = hpUnit; out[3] = "−136"; out[4] = hpUnit; break;
            }
            case HudSlots.PWR_WHL_KW: {
                float wKw = HudSlots.wheelKw(d);
                out[1] = (wKw > 0.05f ? "+" : (wKw < -0.05f ? "−" : "")) + fmtKw(Math.abs(wKw));
                out[2] = "kW"; out[3] = "−99"; out[4] = "kW"; break;
            }
            case HudSlots.PWR_WHL_NM:
            case HudSlots.PWR_VEH_NM: {
                int nm = HudSlots.wheelNm(d);
                out[1] = (nm > 0 ? "+" : (nm < 0 ? "−" : "")) + Math.abs(nm);
                out[2] = "Nm"; out[3] = "+399"; out[4] = "Nm"; break;
            }
            case HudSlots.PWR_ICE_HP:
                out[1] = String.valueOf(Math.round(HudSlots.hp(d.icePowerKw)));
                out[2] = hpUnit; out[3] = "99"; out[4] = hpUnit; break;
            case HudSlots.PWR_ICE_KW:
                out[1] = fmtKw(d.icePowerKw);
                out[2] = "kW"; out[3] = "73"; out[4] = "kW"; break;
            case HudSlots.PWR_ICE_NM:
                out[1] = String.valueOf(Math.round(HudSlots.iceNm(d)));
                out[2] = "Nm"; out[3] = "142"; out[4] = "Nm"; break;
            case HudSlots.PWR_MG1_KW: {
                float k = HudSlots.mg1Kw(d);
                out[1] = (k > 0.05f ? "+" : (k < -0.05f ? "−" : "")) + fmtKw(Math.abs(k));
                out[2] = "kW"; out[3] = "+35"; out[4] = "kW"; break;
            }
            case HudSlots.PWR_MG1_HP: {
                int h = Math.round(HudSlots.hp(HudSlots.mg1Kw(d)));
                out[1] = (h > 0 ? "+" : (h < 0 ? "−" : "")) + Math.abs(h);
                out[2] = hpUnit; out[3] = "+50"; out[4] = hpUnit; break;
            }
            case HudSlots.PWR_MG1_NM: {
                int n = Math.round(d.mg1TrqNm);
                out[1] = (n > 0 ? "+" : (n < 0 ? "−" : "")) + Math.abs(n);
                out[2] = "Nm"; out[3] = "−60"; out[4] = "Nm"; break;
            }
            case HudSlots.PWR_MG2_KW: {
                float k = HudSlots.mg2Kw(d);
                out[1] = (k > 0.05f ? "+" : (k < -0.05f ? "−" : "")) + fmtKw(Math.abs(k));
                out[2] = "kW"; out[3] = "+60"; out[4] = "kW"; break;
            }
            case HudSlots.PWR_MG2_HP: {
                int h = Math.round(HudSlots.hp(HudSlots.mg2Kw(d)));
                out[1] = (h > 0 ? "+" : (h < 0 ? "−" : "")) + Math.abs(h);
                out[2] = hpUnit; out[3] = "+82"; out[4] = hpUnit; break;
            }
            case HudSlots.PWR_MG2_NM: {
                int n = Math.round(d.mg2TrqNm);
                out[1] = (n > 0 ? "+" : (n < 0 ? "−" : "")) + Math.abs(n);
                out[2] = "Nm"; out[3] = "+207"; out[4] = "Nm"; break;
            }
            case HudSlots.PWR_BAT_KW: {
                float bk = -d.hvPowerKw;
                out[1] = (bk > 0.05f ? "+" : (bk < -0.05f ? "−" : "")) + fmtKw(Math.abs(bk));
                out[2] = "kW"; out[3] = "+27"; out[4] = "kW"; break;
            }
            case HudSlots.PWR_ETA_AUTO: {
                int rawEta = computeLiveEtaPct(d, b);
                int dispEta = 0;
                if (rawEta > 0) {
                    smoothEta = (smoothEta <= 1f) ? rawEta : (smoothEta * 0.65f + rawEta * 0.35f);
                    dispEta = Math.round(smoothEta);
                } else {
                    smoothEta = 0f;
                }
                out[0] = "η"; out[1] = dispEta > 0 ? String.valueOf(dispEta) : "";
                out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
            }
            case HudSlots.PWR_ETA_ICE: {
                int e = HudSlots.etaIceLivePct(d);
                out[0] = "η"; out[1] = e > 0 ? String.valueOf(e) : "--";
                out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
            }
            case HudSlots.PWR_ETA_EV: {
                int e = HudSlots.etaEvLivePct(d);
                out[0] = "ηEV"; out[1] = e > 0 ? String.valueOf(e) : "--";
                out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
            }
            case HudSlots.PWR_ETA_SYS: {
                int e = HudSlots.etaSysLivePct(d);
                out[0] = "ηΣ"; out[1] = e > 0 ? String.valueOf(e) : "--";
                out[2] = "%"; out[3] = "99"; out[4] = "%"; break;
            }
        }
    }

    private void drawOutlinedText(Canvas c, String txt, float x, float y, float sz, Paint.Align align) {
        drawOutlinedTextCol(c, txt, x, y, sz, align, 0xFFFFFFFF);
    }

    private void drawOutlinedTextCol(Canvas c, String txt, float x, float y, float sz, Paint.Align align, int fillCol) {
        pText.setTypeface(tfBlack);
        pText.setTextSize(sz);
        pText.setTextAlign(align);
        pText.setStyle(Paint.Style.STROKE);
        pText.setStrokeWidth(3.0f);
        pText.setColor(0xDD000000);
        c.drawText(txt, x, y, pText);
        pText.setStyle(Paint.Style.FILL);
        pText.setColor(fillCol);
        c.drawText(txt, x, y, pText);
    }

    private void drawBarCenterText(Canvas c, float x1, float x2, float y1, float y2, String txt) {
        float sz = fit(txt, (x2 - x1) - 12f, Math.min(17f, (y2 - y1) * 0.62f), tfBlack);
        drawBarCenterTextSized(c, x1, x2, y1, y2, txt, sz);
    }

    private void drawBarCenterTextSized(Canvas c, float x1, float x2, float y1, float y2, String txt, float sz) {
        float cx = (x1 + x2) * 0.5f;
        float cy = (y1 + y2) * 0.5f + sz * 0.36f;
        pText.setTypeface(tfBlack);
        pText.setTextSize(sz);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setStyle(Paint.Style.STROKE);
        pText.setStrokeWidth(3.5f);
        pText.setColor(0xDD000000);
        c.drawText(txt, cx, cy, pText);
        pText.setStyle(Paint.Style.FILL);
        pText.setColor(0xFFFFFFFF);
        c.drawText(txt, cx, cy, pText);
    }

    /** Universal dispatcher: ANY of the 4 left slots can render ANY parameter (Power / Fuel / Temp / Diag)! */
    private void drawAnySlot(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean live, int id) {
        if (id >= HudSlots.CAT_DIAG) {
            drawDiagSlot(c, x1, y1, x2, y2, d, live, id);
        } else if (id >= HudSlots.CAT_TEMP) {
            drawTempSlot(c, x1, y1, x2, y2, d, live, id - HudSlots.CAT_TEMP);
        } else if (id >= HudSlots.CAT_FUEL) {
            drawFuelSlot(c, x1, y1, x2, y2, d, live, id - HudSlots.CAT_FUEL);
        } else {
            drawPowerSlot(c, x1, y1, x2, y2, d, live, id);
        }
    }

    private void drawDiagSlot(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean live, int id) {
        String ico = "⚙";
        String unit = "";
        String valStr = "--";
        String sign = "";
        int col = TXT;
        boolean useSparkPlug = false;
        boolean useTextTag = false;
        switch (id) {
            case HudSlots.DIAG_IGN:
                useSparkPlug = true; unit = "°";
                if (live && d.iceRpm >= 100) {
                    float v = d.ignTimingDeg;
                    sign = v < -0.2f ? "−" : "";
                    valStr = String.valueOf(Math.round(Math.abs(v)));
                    col = v < 5f ? AMBER[2] : GREEN[2];
                }
                break;
            case HudSlots.DIAG_AUX12V:
                ico = "🔋"; unit = "12V";
                if (live && d.aux12vV > 5f) {
                    valStr = String.format("%.1f", d.aux12vV);
                    col = d.aux12vV < 12.2f ? 0xFFFF6B6B : (d.aux12vV < 13.0f ? AMBER[2] : GREEN[2]);
                }
                break;
            case HudSlots.DIAG_EGR:
                ico = "♻"; unit = "EGR";
                if (live && d.egrPct >= 0f) {
                    int ev = Math.round(d.egrPct);
                    valStr = ev >= 100 ? "MAX" : (ev + "%");
                    col = d.egrPct >= 15f ? GREEN[2] : TXT;
                }
                break;
            case HudSlots.DIAG_STFT:
                ico = "STFT"; useTextTag = true; unit = "%";
                if (live) {
                    sign = d.stftPct > 0.2f ? "+" : (d.stftPct < -0.2f ? "−" : "");
                    valStr = String.format("%.1f", Math.abs(d.stftPct));
                    col = Math.abs(d.stftPct) > 8f ? AMBER[2] : TXT;
                }
                break;
            case HudSlots.DIAG_LTFT:
                ico = "LTFT"; useTextTag = true; unit = "%";
                if (live) {
                    sign = d.ltftPct > 0.2f ? "+" : (d.ltftPct < -0.2f ? "−" : "");
                    valStr = String.format("%.1f", Math.abs(d.ltftPct));
                    col = Math.abs(d.ltftPct) > 8f ? AMBER[2] : TXT;
                }
                break;
            case HudSlots.DIAG_LOAD:
                ico = "⚙"; unit = "LOAD";
                if (live) {
                    int lv = Math.round(d.iceLoadPct);
                    valStr = lv >= 100 ? "MAX" : (lv + "%");
                    col = d.iceLoadPct >= 85f ? AMBER[2] : (d.iceLoadPct >= 55f ? GREEN[2] : TXT);
                }
                break;
            case HudSlots.DIAG_PEDAL:
                ico = "🦶"; unit = "GAZ";
                if (live) {
                    int pv = Math.round(d.accelPedalPct);
                    valStr = pv >= 100 ? "MAX" : (pv + "%");
                    col = d.accelPedalPct >= 60f ? AMBER[2] : TXT;
                }
                break;
            case HudSlots.DIAG_THROTTLE:
                ico = "🔧"; unit = "PRZEP";
                if (live) {
                    int tv = Math.round(d.throttlePct);
                    valStr = tv >= 100 ? "MAX" : (tv + "%");
                    col = d.throttlePct >= 60f ? AMBER[2] : TXT;
                }
                break;
            case HudSlots.DIAG_HV_AMP:
                ico = "🔋"; unit = "A";
                if (live) {
                    float a = -d.hvCurrentA;
                    sign = a > 0.5f ? "+" : (a < -0.5f ? "−" : "");
                    valStr = String.valueOf(Math.round(Math.abs(a)));
                    col = a > 0.5f ? BLUE[2] : (a < -0.5f ? GREEN[2] : TXT);
                }
                break;
            case HudSlots.DIAG_HV_VOLT:
                ico = "⚡"; unit = "V";
                if (live && d.hvVoltageV > 50f) {
                    valStr = String.valueOf(Math.round(d.hvVoltageV));
                    col = TXT;
                }
                break;
            case HudSlots.DIAG_REGEN_PCT:
                ico = "♻"; unit = "REKU";
                if (live && d.sessionBrakesTotal > 0) {
                    int rp = Math.round((d.sessionBrakesPure * 100f) / d.sessionBrakesTotal);
                    valStr = rp >= 100 ? "MAX" : (rp + "%");
                    col = rp >= 85 ? GREEN[2] : (rp >= 65 ? AMBER[2] : 0xFFFF6B6B);
                }
                break;
        }
        float metaCx = x1 + 9.5f;
        int icoCol = live ? col : LBL;
        if (useSparkPlug) {
            drawSparkPlugIcon(c, x1 + 1.5f, y1 + 0.5f, 16f, 15.5f, icoCol);
        } else if (useTextTag) {
            float tSz = fit(ico, 22f, 9.2f, tfBlack);
            text(c, ico, metaCx, y1 + 12.5f, tSz, icoCol, Paint.Align.CENTER, tfBlack);
        } else {
            text(c, ico, metaCx, y1 + 13.5f, 13.5f, icoCol, Paint.Align.CENTER, tfBold);
        }
        float uSz = fit(unit, 23f, 8.8f, tfBlack);
        text(c, unit, metaCx, y2 - 1.5f, uSz, live ? 0xFFF1F5F9 : LBL, Paint.Align.CENTER, tfBlack);
        float maxSz = Math.min(33f, (y2 - y1) * 0.94f);
        float numSz = fit(valStr.length() >= 4 ? valStr : "888", (x2 - x1) - 16f, maxSz, tfBlack);
        float baseY = (y1 + y2) * 0.5f + numSz * 0.36f;
        text(c, valStr, x2, baseY, numSz, live ? col : LBL, Paint.Align.RIGHT, tfBlack);
        if (!sign.isEmpty()) {
            pText.setTypeface(tfBlack);
            pText.setTextSize(numSz);
            float numW = pText.measureText(valStr);
            float signSz = numSz * 0.66f;
            text(c, sign, x2 - numW - 0.4f, (y1 + y2) * 0.5f + signSz * 0.36f, signSz, live ? col : LBL, Paint.Align.RIGHT, tfBlack);
        }
    }

    private void drawPowerSlot(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean live, int src) {
        float val = 0f;
        String ico = "🔋";
        String unit = "kW";
        boolean isDec = true;
        int col = GREEN[2];
        boolean useEngSvg = false;
        boolean useWheelSvg = false;
        String motorTag = null;

        switch (src) {
            case HudSlots.PWR_VEH_KW:
                ico = "🚗"; unit = "kW";
                if (live) { val = HudSlots.sysKw(d); col = val < -0.2f ? BLUE[2] : GREEN[2]; } break;
            case HudSlots.PWR_VEH_NM:
                useWheelSvg = true; unit = "Nm"; isDec = false;
                if (live) { val = HudSlots.wheelNm(d); col = val < 0f ? BLUE[2] : GREEN[2]; } break;
            case HudSlots.PWR_VEH_HP:
                ico = "🚗"; unit = "KM"; isDec = false;
                if (live) { val = HudSlots.hp(HudSlots.sysKw(d)); col = val < 0f ? BLUE[2] : GREEN[2]; } break;
            case HudSlots.PWR_ETA_SYS:
                ico = "🚗"; unit = "ηΣ%"; isDec = false;
                if (live) { val = HudSlots.etaSysLivePct(d); col = val >= 30f ? GREEN[2] : (val >= 20f ? AMBER[2] : TXT); } break;
            case HudSlots.PWR_ETA_ICE:
                useEngSvg = true; unit = "η%"; isDec = false;
                if (live) { val = HudSlots.etaIceLivePct(d); col = val >= 35f ? GREEN[2] : (val >= 28f ? AMBER[2] : TXT); } break;
            case HudSlots.PWR_ETA_EV:
                motorTag = "2"; unit = "ηEV%"; isDec = false;
                if (live) { val = HudSlots.etaEvLivePct(d); col = val >= 80f ? GREEN[2] : (val >= 65f ? AMBER[2] : BLUE[2]); } break;
            case HudSlots.PWR_ETA_AUTO:
                ico = "📈"; unit = "η%"; isDec = false;
                if (live) { val = HudSlots.etaIceLivePct(d) > 0 ? HudSlots.etaIceLivePct(d) : HudSlots.etaEvLivePct(d); col = GREEN[2]; } break;
            case HudSlots.PWR_ICE_NM:
                useEngSvg = true; unit = "Nm"; isDec = false; col = AMBER[2];
                if (live) val = HudSlots.iceNm(d); break;
            case HudSlots.PWR_ICE_KW:
                useEngSvg = true; unit = "kW"; col = AMBER[2];
                if (live) val = d.icePowerKw; break;
            case HudSlots.PWR_ICE_HP:
                useEngSvg = true; unit = "KM"; isDec = false; col = AMBER[2];
                if (live) val = HudSlots.hp(d.icePowerKw); break;
            case HudSlots.PWR_MG1_NM:
                motorTag = "1"; unit = "Nm"; isDec = false; col = BLUE[2];
                if (live) val = d.mg1TrqNm; break;
            case HudSlots.PWR_MG1_KW:
                motorTag = "1"; unit = "kW"; col = BLUE[2];
                if (live) val = HudSlots.mg1Kw(d); break;
            case HudSlots.PWR_MG1_HP:
                motorTag = "1"; unit = "KM"; isDec = false; col = BLUE[2];
                if (live) val = HudSlots.hp(HudSlots.mg1Kw(d)); break;
            case HudSlots.PWR_MG2_NM:
                motorTag = "2"; unit = "Nm"; isDec = false;
                if (live) { val = d.mg2TrqNm; col = val < 0f ? BLUE[2] : GREEN[2]; } break;
            case HudSlots.PWR_MG2_KW:
                motorTag = "2"; unit = "kW";
                if (live) { val = HudSlots.mg2Kw(d); col = val < 0f ? BLUE[2] : GREEN[2]; } break;
            case HudSlots.PWR_MG2_HP:
                motorTag = "2"; unit = "KM"; isDec = false;
                if (live) { val = HudSlots.hp(HudSlots.mg2Kw(d)); col = val < 0f ? BLUE[2] : GREEN[2]; } break;
            case HudSlots.PWR_WHL_NM:
                useWheelSvg = true; unit = "Nm"; isDec = false; col = TXT;
                if (live) { val = HudSlots.wheelNm(d); col = val < 0f ? BLUE[2] : TXT; } break;
            case HudSlots.PWR_WHL_KW:
                useWheelSvg = true; unit = "kW"; col = TXT;
                if (live) { val = HudSlots.wheelKw(d); col = val < 0f ? BLUE[2] : TXT; } break;
            case HudSlots.PWR_WHL_HP:
                useWheelSvg = true; unit = "KM"; isDec = false; col = TXT;
                if (live) { val = HudSlots.hp(HudSlots.wheelKw(d)); col = val < 0f ? BLUE[2] : TXT; } break;
            default: // PWR_BAT_KW: + = charging, - = discharging
                ico = "🔋"; unit = "kW";
                if (live) { val = -d.hvPowerKw; col = val > 0.05f ? BLUE[2] : (val < -0.05f ? GREEN[2] : TXT); }
                break;
        }
        String sign = !live ? "" : (val > 0.05f ? "+" : (val < -0.05f ? "−" : ""));
        String numStr = !live ? "--" : (isDec ? fmtKw(Math.abs(val)) : String.valueOf(Math.round(Math.abs(val))));
        boolean is3Digit = live && Math.abs(val) >= 99.5f;

        // Left mini-column: icon slightly higher + unit directly underneath.
        // Only for 3-digit numbers does +/- tuck smoothly between the icon and unit!
        float metaCx = x1 + 9.5f;
        int icoCol = live ? col : LBL;
        if (useEngSvg) {
            drawEngineIcon(c, x1 + 0.5f, y1 + 1f, 17.5f, 13f, icoCol);
        } else if (useWheelSvg) {
            drawWheelIcon(c, x1 + 2f, y1 + 0.5f, 15f, icoCol);
        } else if (motorTag != null) {
            drawMotorIcon(c, x1 + 0.5f, y1 + 0.5f, 16.5f, 14f, motorTag, icoCol);
        } else {
            text(c, ico, metaCx, y1 + 13.5f, 13.5f, icoCol, Paint.Align.CENTER, tfBold);
        }
        text(c, unit, metaCx, y2 - 1.5f, 9.2f, live ? 0xFFF1F5F9 : LBL, Paint.Align.CENTER, tfBlack);

        // Match full 33px height of temp slot; +/- sign sits cleanly next to digits with its left edge in the icon/unit gap!
        float slotH = y2 - y1;
        float maxSz = Math.min(33f, slotH * 0.94f);
        float numSz = fit(numStr.length() >= 4 ? numStr : "888", (x2 - x1) - 16f, maxSz, tfBlack);
        float baseY = (y1 + y2) * 0.5f + numSz * 0.36f;
        text(c, numStr, x2, baseY, numSz, live ? col : LBL, Paint.Align.RIGHT, tfBlack);
        if (!sign.isEmpty()) {
            pText.setTypeface(tfBlack);
            pText.setTextSize(numSz);
            float numW = pText.measureText(numStr);
            float signSz = numSz * 0.66f;
            text(c, sign, x2 - numW - 0.4f, (y1 + y2) * 0.5f + signSz * 0.36f, signSz, live ? col : LBL, Paint.Align.RIGHT, tfBlack);
        }
    }

    private void drawFuelSlot(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean live, int src) {
        String ico = "⛽";
        String unit = "L/100";
        String valStr = "--";
        int col = TXT;
        boolean iceOn = d.iceRpm >= 100;
        switch (src) {
            case HudSlots.FUEL_AVG:
                ico = "📊"; unit = "L/100";
                if (live && d.avgFuelL100 > 0.05f) {
                    valStr = fmtFuel(d.avgFuelL100);
                    col = d.avgFuelL100 <= 4.5f ? GREEN[2]
                        : (d.avgFuelL100 <= 5.8f ? TXT
                        : (d.avgFuelL100 <= 7.2f ? AMBER[2] : 0xFFFF6B6B));
                } else {
                    col = LBL;
                }
                break;
            case HudSlots.FUEL_TANK_AVG:
                ico = "🛢"; unit = "BAK";
                if (HudSlots.tankDistKm > 0.2) {
                    double tAvg = (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0;
                    valStr = fmtFuel(tAvg);
                    col = tAvg <= 4.8 ? GREEN[2] : (tAvg <= 6.0 ? TXT : AMBER[2]);
                } else { col = LBL; }
                break;
            case HudSlots.FUEL_TANK_L:
                ico = "⛽"; unit = "L";
                if (live) {
                    float lit = d.fuelLiters >= 0f ? d.fuelLiters : (d.fuelLevelPct >= 0f ? (d.fuelLevelPct / 100f) * HudSlots.tankCapL : -1f);
                    if (lit >= 0f) {
                        valStr = String.format("%.1f", lit);
                        col = d.fuelLevelPct < 15f ? 0xFFFF6B6B : (d.fuelLevelPct < 28f ? AMBER[2] : BLUE[2]);
                    } else { col = LBL; }
                } else { col = LBL; }
                break;
            case HudSlots.FUEL_TANK_PCT:
                ico = "⛽"; unit = "BAK%";
                if (live) {
                    float pctVal = d.canFuelRaw >= 0 ? (d.canFuelRaw / 2.55f) : d.fuelLevelPct;
                    if (pctVal >= 0f) {
                        valStr = Math.round(pctVal) + "%";
                        col = pctVal < 15f ? 0xFFFF6B6B : (pctVal < 28f ? AMBER[2] : BLUE[2]);
                    } else { col = LBL; }
                } else { col = LBL; }
                break;
            case HudSlots.FUEL_RANGE_KM:
                ico = "🛣"; unit = "km";
                if (live) {
                    float lit = d.fuelLiters >= 0f ? d.fuelLiters : (d.fuelLevelPct >= 0f ? (d.fuelLevelPct / 100f) * HudSlots.tankCapL : -1f);
                    if (lit >= 0f) {
                        double tAvg = HudSlots.tankDistKm > 2.0 ? (HudSlots.tankFuelL / HudSlots.tankDistKm) * 100.0 : 0.0;
                        float refAvg = tAvg > 2.0 ? (float) tAvg : (d.avgFuelL100 > 2.0f ? d.avgFuelL100 : 5.5f);
                        int rng = Math.round((lit / Math.max(2.5f, refAvg)) * 100f);
                        valStr = String.valueOf(rng);
                        col = rng < 80 ? 0xFFFF6B6B : (rng < 160 ? AMBER[2] : TXT);
                    } else { col = LBL; }
                } else { col = LBL; }
                break;
            case HudSlots.FUEL_BSFC:
                ico = "🔥"; unit = "g/kW";
                if (live && d.instantBsfcGkwh > 100f) {
                    valStr = String.valueOf(Math.round(d.instantBsfcGkwh));
                    col = d.instantBsfcGkwh <= 235f ? GREEN[2] : (d.instantBsfcGkwh <= 265f ? AMBER[2] : 0xFFFF6B6B);
                } else { col = LBL; }
                break;
            case HudSlots.FUEL_LKWH:
                ico = "⚡"; unit = "L/kWh"; col = AMBER[2];
                if (live) valStr = d.avgFuelLkwh > 0.05f ? String.format("%.2f", d.avgFuelLkwh) : "--";
                break;
            case HudSlots.FUEL_ETA:
                ico = "📈"; unit = "η%"; col = GREEN[2];
                if (live) {
                    float eta = HudSlots.avgEtaPct(d);
                    valStr = eta > 1f ? (Math.round(eta) + "%") : "--";
                    col = eta >= 34f ? GREEN[2] : AMBER[2];
                }
                break;
            case HudSlots.FUEL_EV_TIME:
                ico = "🔋"; unit = "EV%"; col = BLUE[2];
                if (live) valStr = HudSlots.evTimePct(d) + "%";
                break;
            default: // FUEL_INST
                ico = "⛽";
                boolean perKm = !live || d.speedKmh >= 3 || !iceOn;
                unit = perKm ? "L/100" : "L/h";
                if (live) {
                    float f = (perKm ? (iceOn ? d.instantFuelL100 : 0f) : d.instantFuelLh) * HudSlots.fuelCalib;
                    valStr = fmtFuel(f);
                    col = iceOn ? TXT : GREEN[2];
                }
                break;
        }
        float metaCx = x1 + 9.5f;
        text(c, ico, metaCx, y1 + 13.5f, 13.5f, live ? col : LBL, Paint.Align.CENTER, tfBold);
        float uSz = fit(unit, 23f, 8.8f, tfBlack);
        text(c, unit, metaCx, y2 - 1.5f, uSz, live ? 0xFFF1F5F9 : LBL, Paint.Align.CENTER, tfBlack);
        float numSz = fit(valStr.length() >= 4 ? valStr : "888", (x2 - x1) - 16f, Math.min(33f, (y2 - y1) * 0.94f), tfBlack);
        text(c, valStr, x2, (y1 + y2) * 0.5f + numSz * 0.36f, numSz, live ? col : LBL, Paint.Align.RIGHT, tfBlack);
    }

    private void drawTempSlot(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean live, int src) {
        int t = -99;
        String ico = null;
        int col = TXT;
        switch (src) {
            case HudSlots.TEMP_CAT:
                ico = "🔥";
                if (live) { t = d.catTempC; col = t >= 750 ? 0xFFFF6B6B : (t >= 300 ? GREEN[2] : BLUE[2]); } break;
            case HudSlots.TEMP_BAT:
                ico = "🔋";
                if (live) { t = d.hvTempMaxC; col = t >= 42 ? 0xFFFF6B6B : (t >= 36 ? AMBER[2] : (t < 15 ? BLUE[2] : GREEN[2])); } break;
            case HudSlots.TEMP_INTAKE:
                ico = "CABIN";
                if (live) { t = d.hvIntakeTempC; col = t >= 35 ? AMBER[2] : (t < 10 ? BLUE[2] : TXT); } break;
            case HudSlots.TEMP_INV:
                ico = "⚡";
                if (live) { t = d.invTempC; col = t >= 70 ? 0xFFFF6B6B : (t >= 55 ? AMBER[2] : TXT); } break;
            case HudSlots.TEMP_MG1:
                ico = "M1";
                if (live) { t = d.mg1TempC; col = t >= 90 ? 0xFFFF6B6B : (t >= 70 ? AMBER[2] : TXT); } break;
            case HudSlots.TEMP_MG2:
                ico = "M2";
                if (live) { t = d.mg2TempC; col = t >= 90 ? 0xFFFF6B6B : (t >= 70 ? AMBER[2] : TXT); } break;
            case HudSlots.TEMP_AMB:
                ico = "🌤";
                if (live) { t = d.ambTempC; col = t < 4 ? BLUE[2] : TXT; } break;
            default: // TEMP_ICE -> vector engine silhouette, color-coded: <55 cold blue, 55..70 white, 71..alarm-1 green, >=alarm red
                ico = null;
                if (live) {
                    t = d.iceTempC;
                    col = t >= HudSlots.iceAlarmTempC ? 0xFFFF6B6B
                        : (t < 55 ? BLUE[2]
                        : (t >= 70 ? GREEN[2] : TXT));
                }
                break;
        }
        float metaCx = x1 + 9.5f;
        int icoCol = (live && t > -90) ? col : LBL;
        if (ico == null) {
            drawEngineIcon(c, x1 + 0.5f, y1 + 1.5f, 18f, 13.5f, icoCol);
        } else if ("CABIN".equals(ico)) {
            drawCabinIcon(c, x1 + 0.5f, y1 + 1.5f, 18f, 13.5f, icoCol);
        } else if ("M1".equals(ico) || "M2".equals(ico)) {
            drawMotorIcon(c, x1 + 1f, y1 + 0.5f, 16.5f, 14f, ico.substring(1), icoCol);
        } else {
            text(c, ico, metaCx, y1 + 13.5f, 13.5f, icoCol, Paint.Align.CENTER, tfBold);
        }
        text(c, "°C", metaCx, y2 - 1.5f, 9.2f, live ? 0xFFF1F5F9 : LBL, Paint.Align.CENTER, tfBlack);
        String tStr = (live && t > -90) ? String.valueOf(t) : "--";
        float cy = (y1 + y2) * 0.5f;
        float numSz = fit("888", (x2 - x1) - 19f, Math.min(33f, (y2 - y1) * 0.94f), tfBlack);
        text(c, tStr, x2, cy + numSz * 0.36f, numSz, icoCol, Paint.Align.RIGHT, tfBlack);
    }

    /** Crisp vector 5-spoke wheel icon (works on Android 10+ where 🛞 emoji is missing!). */
    private void drawWheelIcon(Canvas c, float x, float y, float sz, int color) {
        float cx = x + sz * 0.5f, cy = y + sz * 0.5f;
        float rOut = sz * 0.46f, rIn = sz * 0.30f;
        pStroke.setColor(color);
        pStroke.setStrokeWidth(2.0f);
        c.drawCircle(cx, cy, rOut, pStroke);
        pStroke.setStrokeWidth(1.1f);
        c.drawCircle(cx, cy, rIn, pStroke);
        for (int i = 0; i < 5; i++) {
            double ang = Math.toRadians(-90 + i * 72);
            c.drawLine(cx, cy, cx + (float) Math.cos(ang) * rIn, cy + (float) Math.sin(ang) * rIn, pStroke);
        }
        pFill.setColor(color);
        c.drawCircle(cx, cy, 1.8f, pFill);
    }

    /** Crisp vector spark plug icon for ignition timing (matches picker!). */
    private void drawSparkPlugIcon(Canvas c, float x, float y, float w, float h, int color) {
        float cx = x + w * 0.5f;
        pStroke.setColor(color);
        pStroke.setStrokeWidth(1.4f);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        // Top terminal pin
        c.drawLine(cx, y + h * 0.04f, cx, y + h * 0.18f, pStroke);
        // Ceramic insulator body
        tmp.set(cx - w * 0.18f, y + h * 0.18f, cx + w * 0.18f, y + h * 0.46f);
        c.drawRect(tmp, pStroke);
        // Hex nut flange (wider)
        tmp.set(cx - w * 0.30f, y + h * 0.46f, cx + w * 0.30f, y + h * 0.62f);
        c.drawRect(tmp, pStroke);
        // Threaded barrel
        tmp.set(cx - w * 0.17f, y + h * 0.62f, cx + w * 0.17f, y + h * 0.80f);
        c.drawRect(tmp, pStroke);
        // Center electrode + L-shaped ground electrode hook
        c.drawLine(cx, y + h * 0.80f, cx, y + h * 0.88f, pStroke);
        c.drawLine(cx + w * 0.17f, y + h * 0.80f, cx + w * 0.17f, y + h * 0.95f, pStroke);
        c.drawLine(cx + w * 0.17f, y + h * 0.95f, cx - w * 0.06f, y + h * 0.95f, pStroke);
    }

    /** Crisp vector engine silhouette shared between HUD and popups. */
    private void drawEngineIcon(Canvas c, float x, float y, float w, float h, int color) {
        engPath.reset();
        float sx = w / 24f, sy = h / 20f;
        // Engine block silhouette
        engPath.moveTo(x + 6 * sx, y + 2 * sy);
        engPath.lineTo(x + 16 * sx, y + 2 * sy);
        engPath.lineTo(x + 16 * sx, y + 5 * sy);
        engPath.lineTo(x + 13 * sx, y + 5 * sy);
        engPath.lineTo(x + 13 * sx, y + 7 * sy);
        engPath.lineTo(x + 18 * sx, y + 7 * sy);
        engPath.lineTo(x + 20 * sx, y + 9 * sy);
        engPath.lineTo(x + 23 * sx, y + 9 * sy);
        engPath.lineTo(x + 23 * sx, y + 17 * sy);
        engPath.lineTo(x + 20 * sx, y + 17 * sy);
        engPath.lineTo(x + 18 * sx, y + 19 * sy);
        engPath.lineTo(x + 6 * sx, y + 19 * sy);
        engPath.lineTo(x + 4 * sx, y + 16 * sy);
        engPath.lineTo(x + 1 * sx, y + 16 * sy);
        engPath.lineTo(x + 1 * sx, y + 9 * sy);
        engPath.lineTo(x + 4 * sx, y + 9 * sy);
        engPath.lineTo(x + 6 * sx, y + 7 * sy);
        engPath.lineTo(x + 10 * sx, y + 7 * sy);
        engPath.lineTo(x + 10 * sx, y + 5 * sy);
        engPath.lineTo(x + 6 * sx, y + 5 * sy);
        engPath.close();
        pStroke.setColor(color);
        pStroke.setStrokeWidth(1.6f);
        c.drawPath(engPath, pStroke);
    }

    /** Crisp vector electric motor silhouette (round stator + mounting feet + shaft + "1"/"2") for MG1/MG2. */
    private void drawMotorIcon(Canvas c, float x, float y, float w, float h, String tag, int color) {
        float cx = x + w * 0.46f;
        float cy = y + h * 0.48f;
        float r = Math.min(w, h) * 0.38f;
        pStroke.setColor(color);
        pStroke.setStrokeWidth(1.5f);
        c.drawCircle(cx, cy, r, pStroke);
        // Output shaft on the right
        c.drawLine(cx + r, cy, x + w, cy, pStroke);
        // Mounting base feet at bottom
        c.drawLine(cx - r * 0.85f, cy + r + 1.5f, cx + r * 0.85f, cy + r + 1.5f, pStroke);
        // Terminal box on top
        c.drawLine(cx - r * 0.35f, cy - r - 1.2f, cx + r * 0.35f, cy - r - 1.2f, pStroke);
        // Motor number ("1" or "2") centered inside stator
        if (tag != null && !tag.isEmpty()) {
            text(c, tag, cx, cy + r * 0.48f, r * 1.35f, color, Paint.Align.CENTER, tfBlack);
        }
    }

    /** Crisp vector passenger-seat icon (like car A/C button) for cabin / HV battery intake temperature. */
    private void drawCabinIcon(Canvas c, float x, float y, float w, float h, int color) {
        int cCol = color == SUB ? 0xFFFFD966 : color;
        pFill.setColor(cCol);
        c.drawCircle(x + w * 0.34f, y + h * 0.20f, Math.max(1.3f, w * 0.13f), pFill);
        pStroke.setColor(cCol);
        pStroke.setStrokeWidth(Math.max(1.3f, w * 0.12f));
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        // Backrest + seat pan + leg
        c.drawLine(x + w * 0.26f, y + h * 0.38f, x + w * 0.40f, y + h * 0.72f, pStroke);
        c.drawLine(x + w * 0.40f, y + h * 0.72f, x + w * 0.76f, y + h * 0.72f, pStroke);
        c.drawLine(x + w * 0.76f, y + h * 0.72f, x + w * 0.84f, y + h * 0.94f, pStroke);
    }

    /**
     * Swept 6-blade turbine fan icon: blades are pitched ellipses (propeller look, not a flower),
     * and the number of lit blades equals the active fan speed (0..6). Hub displays A0..A6 / M3 / M6 / T.
     */
    private void drawTurbineFan(Canvas c, float cx, float cy, float r, ObdData d) {
        int speed;
        String hubTxt;
        int litCol, hubBd, hubTxtCol;
        if (d.hvFanManual == -2) {
            speed = Math.max(d.hvFanTestPulseActive ? 4 : 0, d.hvFanSpeed);
            hubTxt = "S" + speed;
            litCol = 0xFF40A9FF; hubBd = 0xFF40A9FF; hubTxtCol = 0xFFFFFFFF;
        } else if (d.hvFanManual >= 0) {
            speed = d.hvFanManual;
            hubTxt = "M" + d.hvFanManual;
            litCol = d.hvFanManual >= 5 ? 0xFFFFC400 : 0xFF38BDF8;
            hubBd = litCol;
            hubTxtCol = d.hvFanManual >= 5 ? 0xFFFFE57F : 0xFFFFFFFF;
        } else {
            // Factory Toyota AUTO: grey muted turbine (app is NOT controlling it) + plain digit 0..6 (no "A")
            speed = Math.max(0, Math.min(6, d.hvFanSpeed));
            hubTxt = String.valueOf(speed);
            litCol = 0xFF64748B;
            hubBd = 0xFF475569;
            hubTxtCol = 0xFFCBD5E1;
        }
        int dimCol = 0xFF1F2E40;

        // Draw 6 pitched elliptical propeller blades around the hub
        for (int k = 0; k < 6; k++) {
            boolean lit = (k < speed);
            c.save();
            c.translate(cx, cy);
            c.rotate(k * 60f - 90f);
            // Pitch the ellipse by +24° so it looks like an angled fan blade, not a symmetrical flower petal
            c.translate(r * 0.54f, 0f);
            c.rotate(24f);
            tmp.set(-r * 0.44f, -r * 0.19f, r * 0.44f, r * 0.19f);
            pFill.setColor(lit ? litCol : dimCol);
            c.drawOval(tmp, pFill);
            c.restore();
        }

        // Center hub with crisp mode+speed label (A0..A6 / M3 / M6 / T)
        float hubR = r * 0.56f;
        pFill.setColor(0xEE09121C);
        c.drawCircle(cx, cy, hubR, pFill);
        pStroke.setColor(hubBd);
        pStroke.setStrokeWidth(1.3f);
        c.drawCircle(cx, cy, hubR, pStroke);
        float hubTxtSz = Math.max(8.8f, r * 0.62f);
        text(c, hubTxt, cx, cy + hubTxtSz * 0.36f, hubTxtSz, hubTxtCol, Paint.Align.CENTER, tfBlack);
    }

    private static int computeWarmupEtaPct(ObdData d, boolean isS1a) {
        if (d.instantFuelLkwh > 0.1f) {
            float eta = (3600f / (d.instantFuelLkwh * 745f * 43f)) * 100f;
            return Math.round(Math.max(8f, Math.min(40f, eta)));
        }
        return isS1a ? 12 : (d.iceTempC < 40 ? 24 : 31);
    }

    /** Computes live physical efficiency (%) for the active coach bar (ICE BSFC / EV I²R / Regen I²R). */
    private static int computeLiveEtaPct(ObdData d, Band b) {
        if (b.kind == K_METER) {
            if (d.instantFuelLkwh > 0.1f) {
                float eta = (3600f / (d.instantFuelLkwh * 745f * 43f)) * 100f;
                return Math.round(Math.max(12f, Math.min(39f, eta)));
            }
            float p = Math.max(0f, d.icePowerKw);
            if (p < 1f) return 0;
            float est = p < 12f ? (22f + p) : (p <= 24f ? 37f : Math.max(26f, 37f - (p - 24f) * 0.35f));
            return Math.round(est);
        }
        if (b.kind == K_HEADROOM) {
            float p = Math.max(0f, d.hvPowerKw);
            if (p < 0.3f) return 0;
            float v = d.hvVoltageV > 120f ? d.hvVoltageV : 210f;
            float i = (p * 1000f) / v;
            float etaBat = Math.max(0.55f, 1f - (i * i * 0.28f) / (p * 1000f));
            float etaDrv = p < 2.0f ? 0.86f : (p < 12f ? 0.92f : 0.89f);
            return Math.round(Math.max(50f, Math.min(94f, etaBat * etaDrv * 100f)));
        }
        if (b.kind == K_REGEN || b.kind == K_BRAKE_OK) {
            float p = Math.max(0f, -d.hvPowerKw);
            if (p < 0.3f) return 0;
            float v = d.hvVoltageV > 120f ? d.hvVoltageV : 215f;
            float i = (p * 1000f) / v;
            float etaBat = Math.max(0.55f, 1f - (i * i * 0.32f) / (p * 1000f));
            float etaGen = p < 2.0f ? 0.82f : (p < 14f ? 0.90f : 0.86f);
            return Math.round(Math.max(50f, Math.min(92f, etaBat * etaGen * 100f)));
        }
        return 0;
    }

    /** Three wider bottom buttons: OPCJE | DTC | LOG (WENT. is now the fan icon inside battery!). */
    private void drawButtons3(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        float g = 5f;
        float bw = (x2 - x1 - 2 * g) / 3f;
        RectF[] hits = {hitOpt, hitDtc, hitLog};
        for (int i = 0; i < 3; i++) {
            float bx1 = x1 + i * (bw + g), bx2 = bx1 + bw;
            setHitC(hits[i], bx1, y1, bx2, y2);
            int bg = 0xFF141C26, bd = 0xFF26323F, tc = 0xFFCFDAE2;
            String l1;
            boolean redDot = false;
            if (i == 0) {
                l1 = HudSlots.isEn() ? "OPT" : "OPCJE";
            } else if (i == 1) {
                int n = d.getDtcCopy().size();
                l1 = n > 0 ? "DTC " + n : "DTC";
                if (n > 0) { bg = 0xFF3A0D10; bd = 0xFFFF5252; tc = 0xFFFF8A8A; }
            } else {
                l1 = d.loggingEnabled ? "LOG" : "LOG OFF";
                if (d.loggingEnabled) redDot = true;
                else tc = 0xFF6B7E8F;
            }
            roundBox(c, bx1, y1, bx2, y2, 8f, bg, bd, 1.2f);
            float cx = (bx1 + bx2) * 0.5f, cy = (y1 + y2) * 0.5f;
            float sz = fit(l1, bw - (redDot ? 16f : 8f), 13f, tfBold);
            text(c, l1, cx - (redDot ? 4f : 0f), cy + sz * 0.36f, sz, tc, Paint.Align.CENTER, tfBold);
            if (redDot) {
                float tw = pText.measureText(l1);
                pFill.setColor(0xFFFF5252);
                c.drawCircle(cx - 4f + tw * 0.5f + 6f, cy, 3.2f, pFill);
            }
        }
    }

    /** Vertical left-column buttons for landscape mode: OPCJE / DTC / LOG. */
    private void drawButtons3Vertical(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        float g = 5f;
        float bh = (y2 - y1 - 2 * g) / 3f;
        float bw = x2 - x1;
        RectF[] hits = {hitOpt, hitDtc, hitLog};
        for (int i = 0; i < 3; i++) {
            float by1 = y1 + i * (bh + g), by2 = by1 + bh;
            setHitC(hits[i], x1, by1, x2, by2);
            int bg = 0xFF141C26, bd = 0xFF26323F, tc = 0xFFCFDAE2;
            String l1;
            boolean redDot = false;
            if (i == 0) {
                l1 = HudSlots.isEn() ? "OPT" : "OPCJE";
            } else if (i == 1) {
                int n = d.getDtcCopy().size();
                l1 = n > 0 ? "DTC " + n : "DTC";
                if (n > 0) { bg = 0xFF3A0D10; bd = 0xFFFF5252; tc = 0xFFFF8A8A; }
            } else {
                l1 = d.loggingEnabled ? "LOG" : "OFF";
                if (d.loggingEnabled) redDot = true;
                else tc = 0xFF6B7E8F;
            }
            roundBox(c, x1, by1, x2, by2, 8f, bg, bd, 1.2f);
            float cx = (x1 + x2) * 0.5f, cy = (by1 + by2) * 0.5f;
            float sz = fit(l1, bw - 8f, 11.5f, tfBold);
            if (redDot) {
                text(c, l1, cx, cy - 1f, sz, tc, Paint.Align.CENTER, tfBold);
                pFill.setColor(0xFFFF5252);
                c.drawCircle(cx, cy + 11f, 3.5f, pFill);
            } else if (i == 2 && !d.loggingEnabled) {
                text(c, "LOG", cx, cy - 1f, 10.5f, tc, Paint.Align.CENTER, tfBold);
                text(c, "OFF", cx, cy + 11f, 9.5f, tc, Paint.Align.CENTER, tfBold);
            } else {
                text(c, l1, cx, cy + sz * 0.36f, sz, tc, Paint.Align.CENTER, tfBold);
            }
        }
    }

    private void drawBand(Canvas c, float x1, float y1, float x2, float y2, ObdData d, Band b, boolean flash) {
        int bd = b.pal[1];
        if (b.pulse && !flash) bd = 0xFF8A1C22;
        roundBox(c, x1, y1, x2, y2, 12f, b.pal[0], bd, 2f);
        if (b.pulse && flash) {
            pStroke.setColor(0x66FF5252);
            pStroke.setStrokeWidth(6f);
            tmp.set(x1 - 2f, y1 - 2f, x2 + 2f, y2 + 2f);
            c.drawRoundRect(tmp, 14f, 14f, pStroke);
        }
        float ix1 = x1 + 12f, ix2 = x2 - 12f;
        boolean live = d.connected && d.canResponding;

        // Row 1: speed + km/h | adapter dot + refresh rate + warmup stage badge (S1..S4) underneath
        computeConn(d, live);
        String conn = connTxt;
        int dotCol = connDot;
        float connSize = 13f;
        text(c, conn, ix2, y1 + 6f + 16f, connSize, dotCol == 0xFF00E676 ? 0xFF7CFFB2 : dotCol, Paint.Align.RIGHT, tfBold);
        float connW = pText.measureText(conn);
        pFill.setColor(dotCol);
        c.drawCircle(ix2 - connW - 9f, y1 + 6f + 11.5f, 4.5f, pFill);

        // Warm-up stage badge (S1a / S2 / S3 / S4) right under the ELM rate, above EV/RPM
        float stageRightW = 0f;
        String stage = d.warmupStage;
        if (live && stage != null && !stage.isEmpty() && !"--".equals(stage)) {
            boolean s4 = "S4".equals(stage);
            int[] spal = s4 ? GREEN : ("S3".equals(stage) ? AMBER : BLUE);
            pText.setTypeface(tfBlack);
            pText.setTextSize(17f);
            float sw = pText.measureText(stage) + 14f, sh = 24f;
            float sy1 = y1 + 28f;
            roundBox(c, ix2 - sw, sy1, ix2, sy1 + sh, 6f, spal[0], spal[1], 1.8f);
            text(c, stage, ix2 - sw / 2f, sy1 + 18f, 17f, spal[2], Paint.Align.CENTER, tfBlack);
            stageRightW = sw + 6f;
        }

        // Speed is the biggest number on the screen
        String spd = live ? String.valueOf(d.speedKmh) : "--";
        pText.setTypeface(tfBold);
        pText.setTextSize(13f);
        float kmhW = pText.measureText("km/h");
        float spdBase = y1 + 6f + 58f;
        float rightGuard = Math.max(connW + 18f, stageRightW + kmhW + 4f);
        float spdSize = fit(spd, (ix2 - ix1) - rightGuard, 84f, tfBlack);
        text(c, spd, ix1 - 2f, spdBase, spdSize, 0xFFFFFFFF, Paint.Align.LEFT, tfBlack);
        float spdW = pText.measureText(spd);
        text(c, "km/h", ix1 + spdW + 2f, spdBase, 13f, 0xFF9FB2C0, Paint.Align.LEFT, tfBold);

        // Row 2: state word | RPM or EV badge
        float r2Top = y1 + 68f, r2Bot = r2Top + 42f;
        float r2Cy = (r2Top + r2Bot) * 0.5f;
        float rightW = 0f;
        if (live && b.rpm != null) {
            float rpmSize = fit(b.rpm, (ix2 - ix1) * 0.48f, 48f, tfBlack);
            int rpmCol = d.iceRpm < RPM_LOW ? 0xFF5AA9FF : (d.iceRpm > RPM_HIGH ? 0xFFFFA726 : 0xFFFFFFFF);
            text(c, b.rpm, ix2, r2Cy + rpmSize * 0.36f, rpmSize, rpmCol, Paint.Align.RIGHT, tfBlack);
            rightW = pText.measureText(b.rpm);
        } else if (live && b.evBadge) {
            pText.setTypeface(tfBlack);
            pText.setTextSize(24f);
            float tw = pText.measureText("EV");
            float bw = tw + 24f, bh = 34f;
            roundBox(c, ix2 - bw, r2Cy - bh / 2f, ix2, r2Cy + bh / 2f, 8f, GREEN[0], GREEN[1], 2f);
            text(c, "EV", ix2 - bw / 2f, r2Cy + 24f * 0.36f, 24f, GREEN[2], Paint.Align.CENTER, tfBlack);
            rightW = bw;
        }
        float wordMax = (ix2 - ix1) - rightW - 8f;
        if ("OPTIMUM".equals(b.word)) {
            pText.setColorFilter(THUMB_TINT);
            float ts = fit("\uD83D\uDC4D", wordMax, 40f, Typeface.DEFAULT);
            text(c, "\uD83D\uDC4D", ix1, r2Cy + ts * 0.36f, ts, 0xFF3DEB7A, Paint.Align.LEFT, Typeface.DEFAULT);
            pText.setColorFilter(null);
        } else {
            float wordSize = fit(b.word, wordMax, b.pal == GREY ? 22f : 28f, tfBlack);
            text(c, b.word, ix1, r2Cy + wordSize * 0.36f, wordSize, b.pal[2], Paint.Align.LEFT, tfBlack);
        }

        // Row 3: coach bar (compact vertical spacing so bottom row has full ~72 px for 60 px SOC + big kW + engine temp!)
        float barTop = r2Bot + 4f, barBot = barTop + 36f;
        float lblBase = barBot + 14f;
        float bigBase = y2 - 8f;
        drawCoach(c, ix1, ix2, barTop, barBot, lblBase, 15f, b);
        if (!b.big.isEmpty()) {
            float fullW = ix2 - ix1;
            if (b.kind == K_BRAKE_HARD) {
                // Hard braking warning stays bold and full-width ("27% w klocki")
                int sp = b.big.indexOf(' ');
                String num = sp > 0 ? b.big.substring(0, sp) : b.big;
                String unit = sp > 0 ? b.big.substring(sp) : "";
                float us = unit.isEmpty() ? 0f : fit(unit, fullW * 0.44f, 22f, tfBold);
                float uw = unit.isEmpty() ? 0f : pText.measureText(unit);
                float bs = fit(num, fullW - uw, 64f, tfBlack);
                text(c, num, ix1, bigBase, bs, b.bigCol, Paint.Align.LEFT, tfBlack);
                float nw = pText.measureText(num);
                if (!unit.isEmpty()) text(c, unit, ix1 + nw, bigBase, us, b.bigCol, Paint.Align.LEFT, tfBold);
            } else {
                // Left: FULL 60 px HV battery SOC% (same size as the battery card!), small "%" (~1/3 size)
                String socNum = (live && d.socPct > 0.5f) ? String.valueOf(Math.round(d.socPct)) : "--";
                int socCol = !live ? TXT : (d.socPct < 42f ? 0xFFFF6B6B : (d.socPct < 48f || d.socPct > 76f ? AMBER[2] : GREEN[2]));
                float socSize = fit(socNum, fullW * 0.44f, 60f, tfBlack);
                text(c, socNum, ix1 - 1f, bigBase, socSize, socCol, Paint.Align.LEFT, tfBlack);
                float snW = pText.measureText(socNum);
                float pctSize = Math.max(14f, socSize * 0.30f);
                float pctW = 0f;
                if (live && d.socPct > 0.5f) {
                    text(c, "%", ix1 + snW, bigBase, pctSize, socCol, Paint.Align.LEFT, tfBold);
                    pctW = pText.measureText("%");
                }

                // Right stack: BIG kW value (unit "kW" at ~1/3 size) on top + Engine temperature below
                float rightRoom = fullW - (snW + pctW) - 4f;
                int sp = b.big.indexOf(' ');
                String kwNum = sp > 0 ? b.big.substring(0, sp) : b.big;
                String kwUnit = sp > 0 ? b.big.substring(sp + 1) : "";
                float kwBase = barBot + 36f;
                float uSize = 12f;
                pText.setTypeface(tfBold);
                pText.setTextSize(uSize);
                float uW = kwUnit.isEmpty() ? 0f : (pText.measureText(kwUnit) + 2f);
                float kwSize = fit(kwNum, rightRoom - uW, 40f, tfBlack);
                uSize = Math.max(10f, kwSize * 0.32f);
                pText.setTypeface(tfBold);
                pText.setTextSize(uSize);
                uW = kwUnit.isEmpty() ? 0f : (pText.measureText(kwUnit) + 2f);
                kwSize = fit(kwNum, rightRoom - uW, 40f, tfBlack);
                if (!kwUnit.isEmpty()) {
                    text(c, kwUnit, ix2, kwBase, uSize, b.bigCol, Paint.Align.RIGHT, tfBold);
                }
                text(c, kwNum, ix2 - uW, kwBase, kwSize, b.bigCol, Paint.Align.RIGHT, tfBlack);

                // Engine coolant temperature right under kW
                String engT = (live && d.iceTempC > -90) ? (d.iceTempC + "°C") : "--°C";
                int engCol = !live ? LBL : (d.iceTempC >= 95 ? 0xFFFF6B6B : (d.iceTempC < 40 ? BLUE[2] : TXT));
                float engSize = fit(engT, rightRoom, 24f, tfBlack);
                text(c, engT, ix2, bigBase, engSize, engCol, Paint.Align.RIGHT, tfBlack);
            }
        }
    }

    private String connTxt = "";
    private int connDot;

    private void computeConn(ObdData d, boolean live) {
        String conn;
        int dotCol;
        if (d.canSniffBusy) {
            conn = "CAN " + d.canSniffSecLeft + "s";
            dotCol = 0xFFB388FF;
        } else if (live) {
            conn = String.format("%s %.1f", d.isStn ? "S" : "E", d.refreshHz);
            dotCol = d.refreshHz >= 2f ? 0xFF00E676 : (d.refreshHz >= 1f ? 0xFFFFD600 : 0xFFFFAB40);
        } else if (d.connected) {
            conn = "ELM czeka";
            dotCol = 0xFFFFD600;
        } else {
            conn = d.reconnecting ? "ELM łączy…" : "ELM brak";
            dotCol = 0xFFFF5252;
        }
        connTxt = conn;
        connDot = dotCol;
    }

    private static int wheelNm(ObdData d) {
        return Math.round(2.636f * d.mg2TrqNm - 2.6f * d.mg1TrqNm);
    }

    /** Coach bar (smooth clipped gradient, zero hard internal corners). */
    private void drawCoach(Canvas c, float ix1, float ix2, float barTop, float barBot, float lblBase, float ls, Band b) {
        barClipPath.reset();
        tmp.set(ix1, barTop, ix2, barBot);
        barClipPath.addRoundRect(tmp, 9f, 9f, android.graphics.Path.Direction.CW);

        switch (b.kind) {
            case K_HEADROOM:
            case K_BRAKE_OK:
            case K_REGEN: {
                int track = b.kind == K_BRAKE_OK ? 0xFF102218 : (b.kind == K_REGEN ? 0xFF0D1D2C : 0xFF13221B);
                int cStart = b.kind == K_REGEN ? 0xFF1565C0 : 0xFF1B5E20;
                int cEnd = b.barCol;
                int bdCol = b.kind == K_HEADROOM ? 0x6600E676 : (b.kind == K_REGEN ? 0x6640A9FF : 0x6600E676);
                c.save();
                c.clipPath(barClipPath);
                pFill.setColor(track);
                c.drawRect(ix1, barTop, ix2, barBot, pFill);
                float fw = (ix2 - ix1) * clamp01(b.barFrac);
                if (fw > 1f) {
                    pFill.setShader(new android.graphics.LinearGradient(
                        ix1, 0f, ix1 + Math.max(fw, 24f), 0f, cStart, cEnd, android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(ix1, barTop, ix1 + fw, barBot, pFill);
                    pFill.setShader(null);
                }
                c.restore();
                pStroke.setStrokeWidth(1.4f);
                pStroke.setColor(bdCol);
                c.drawRoundRect(tmp, 9f, 9f, pStroke);
                break;
            }
            case K_BRAKE_HARD: {
                float split = ix1 + (ix2 - ix1) * clamp01(b.barFrac);
                c.save();
                c.clipPath(barClipPath);
                pFill.setColor(0xFFD32F2F);
                c.drawRect(ix1, barTop, ix2, barBot, pFill);
                if (split > ix1 + 1f) {
                    pFill.setShader(new android.graphics.LinearGradient(
                        ix1, 0f, split, 0f, 0xFF1565C0, 0xFF29B6F6, android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(ix1, barTop, split, barBot, pFill);
                    pFill.setShader(null);
                }
                c.restore();
                pStroke.setStrokeWidth(1.5f);
                pStroke.setColor(0x99FF5252);
                c.drawRoundRect(tmp, 9f, 9f, pStroke);
                break;
            }
            case K_METER: {
                float bw = ix2 - ix1;
                float a = ix1 + bw * 0.30f, z = ix1 + bw * 0.70f;
                int activeZone = b.barFrac < 0.30f ? 0 : (b.barFrac <= 0.70f ? 1 : 2);
                int c0 = activeZone == 0 ? 0xFF1D4ED8 : 0xFF172230;
                int c1 = activeZone == 1 ? 0xFF00B84D : 0xFF122C1D;
                int c2 = activeZone == 2 ? 0xFFD97706 : 0xFF2E2209;
                c.save();
                c.clipPath(barClipPath);
                // Smooth horizontal gradient across the 3 zones (no hard square jumps!)
                pFill.setShader(new android.graphics.LinearGradient(
                    ix1, 0f, ix2, 0f,
                    new int[] { c0, c0, c1, c1, c2, c2 },
                    new float[] { 0f, 0.26f, 0.34f, 0.66f, 0.74f, 1f },
                    android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(ix1, barTop, ix2, barBot, pFill);
                pFill.setShader(null);
                // Subtle zone divider ticks
                pFill.setColor(0x44FFFFFF);
                c.drawRect(a - 0.6f, barTop, a + 0.6f, barBot, pFill);
                c.drawRect(z - 0.6f, barTop, z + 0.6f, barBot, pFill);
                c.restore();

                // Unified sleek outer border colored by active zone
                pStroke.setStrokeWidth(1.6f);
                pStroke.setColor(activeZone == 0 ? 0x9960A5FA : (activeZone == 1 ? 0xAA69F0AE : 0xAAFFE57F));
                c.drawRoundRect(tmp, 9f, 9f, pStroke);

                float nx = ix1 + bw * Math.max(0.02f, Math.min(0.98f, b.barFrac));
                tmp.set(nx - 3.5f, barTop - 4f, nx + 3.5f, barBot + 4f);
                pFill.setColor(0xAA000000);
                c.drawRoundRect(tmp.left - 1.5f, tmp.top - 1f, tmp.right + 1.5f, tmp.bottom + 1f, 4f, 4f, pFill);
                pFill.setColor(0xFFFFFFFF);
                c.drawRoundRect(tmp, 3f, 3f, pFill);
                break;
            }
            default: {
                float l1 = fit(b.line1, ix2 - ix1, 16f, tfBold);
                text(c, b.line1, ix1, barTop + 14f, l1, b.pal == GREY ? 0xFFB8C7D2 : lighten(b.pal), Paint.Align.LEFT, tfBold);
                if (!b.line2.isEmpty()) {
                    float l2 = fit(b.line2, ix2 - ix1, 16f, tfBold);
                    text(c, b.line2, ix1, barTop + 14f + 21f, l2, b.pal == GREY ? 0xFF8FA3B3 : lighten(b.pal), Paint.Align.LEFT, tfBold);
                }
                break;
            }
        }
    }

    private void drawFuel(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        roundBox(c, x1, y1, x2, y2, 10f, CARD, CARD_BD, 1f);
        boolean iceOn = d.iceRpm >= 100;
        boolean perKm = d.speedKmh >= 3 || !iceOn;
        String flbl = perKm ? "SPALANIE L/100" : "SPALANIE L/h";
        text(c, flbl, x1 + 9f, y1 + 6f + 11f, fit(flbl, (x2 - x1) - 16f, 13f, tfBold), LBL, Paint.Align.LEFT, tfBold);
        float fuel = perKm ? (iceOn ? d.instantFuelL100 : 0f) : d.instantFuelLh;
        String fs = String.format("%.1f", fuel);
        float fsz = fit(fs, (x2 - x1) - 18f, 46f, tfBlack);
        text(c, fs, x1 + 9f, y1 + 27f + 34f, fsz, iceOn ? TXT : GREEN[2], Paint.Align.LEFT, tfBlack);

        // Bottom row: trip average (left) + BIG live engine efficiency (right)
        float r3 = y2 - 19f;
        String avg = d.avgFuelL100 > 0.05f ? String.format("%.1f", d.avgFuelL100) : "--";
        float iw = (x2 - x1) - 17f;
        text(c, avg, x1 + 9f, r3, fit(avg, iw * 0.40f, 29f, tfBlack), TXT, Paint.Align.LEFT, tfBlack);
        text(c, "średnio", x1 + 9f, y2 - 6f, fit("średnio", iw * 0.40f, 12f, tfBold), LBL, Paint.Align.LEFT, tfBold);
        String ef;
        int efCol;
        if (!iceOn) {
            // Electric drive: estimated efficiency of the electric path (drops with battery current),
            // same model as the legacy dashboard. Motivates easing off the pedal in EV.
            if (d.speedKmh < 3) {
                ef = "--"; efCol = 0xFF9FB2C0;
            } else {
                int ee = evEffPct(d.hvCurrentA);
                ef = ee + "%"; efCol = ee >= 90 ? GREEN[2] : (ee >= 78 ? AMBER[2] : 0xFFFF8A8A);
            }
        } else {
            float eta = etaPct(d);
            if (eta > 1f) { ef = Math.round(eta) + "%"; efCol = eta >= 34f ? GREEN[2] : AMBER[2]; }
            else { ef = "--"; efCol = 0xFF9FB2C0; }
        }
        float efs = fit(ef, iw * 0.55f, 40f, tfBlack);
        text(c, ef, x2 - 8f, r3, efs, efCol, Paint.Align.RIGHT, tfBlack);
        String efl = iceOn ? "sprawność" : "sprawn. EV";
        text(c, efl, x2 - 8f, y2 - 6f, fit(efl, iw * 0.55f, 12f, tfBold), LBL, Paint.Align.RIGHT, tfBold);
    }

    /** Estimated efficiency of the electric path vs battery current (A, + = discharge). Heuristic, not measured. */
    static int evEffPct(float amps) {
        if (amps < -3.0f) return Math.max(55, Math.round(90f - Math.abs(amps) * 0.8f));
        if (amps <= 4.0f) return 100;
        if (amps <= 24.0f) return Math.max(78, Math.round(96f - (amps - 4f) * 0.75f));
        return Math.max(55, Math.round(80f - (amps - 24f) * 0.50f));
    }

    static float etaPct(ObdData d) {
        return (d.instantBsfcGkwh > 120f) ? Math.min(42f, (3600f / (d.instantBsfcGkwh * 43.0f)) * 100f) : 0f;
    }

    private void drawSoc(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        roundBox(c, x1, y1, x2, y2, 10f, CARD, CARD_BD, 1f);
        // The SOC number always keeps its full 60 px size. In a narrow window the "%" sign shrinks first,
        // then the level bar gets thinner - never the number.
        float lx = x1 + 9f;
        boolean has = d.socPct > 0.5f;
        String soc = has ? String.valueOf(Math.round(d.socPct)) : "--";
        float socSize = 60f;
        pText.setTypeface(tfBlack);
        pText.setTextSize(socSize);
        float sw = pText.measureText(soc);
        float room = (x2 - 7f) - (lx + sw + 2f);
        float pctSize = 22f;
        pText.setTextSize(pctSize);
        float pctW = pText.measureText("%");
        if (room < pctW + 4f + 18f) {
            pctSize = 14f;
            pText.setTextSize(pctSize);
            pctW = pText.measureText("%");
        }
        float barW = Math.max(5f, Math.min(18f, room - pctW - 4f));
        float bx2 = x2 - 7f, bx1 = bx2 - barW;
        float by1 = y1 + 6f, by2 = y2 - 6f;
        tmp.set(bx1, by1, bx2, by2);
        pFill.setColor(0xFF1E2933);
        c.drawRoundRect(tmp, 6f, 6f, pFill);
        float frac = clamp01((d.socPct - 35f) / 45f);
        if (frac > 0.01f) {
            tmp.set(bx1, by2 - (by2 - by1) * frac, bx2, by2);
            pFill.setColor(d.socPct < 42f ? 0xFFFFC400 : 0xFF00E676);
            c.drawRoundRect(tmp, 6f, 6f, pFill);
        }
        float tickY = by2 - (by2 - by1) * 0.555f;
        pFill.setColor(0xCCE8EEF2);
        c.drawRect(bx1 - 2f, tickY - 1f, bx2 + 2f, tickY + 1f, pFill);

        text(c, "BATERIA HV", lx, y1 + 6f + 11f, 13f, LBL, Paint.Align.LEFT, tfBold);
        float base = y1 + 21f + 46f;
        text(c, soc, lx - 1f, base, socSize, TXT, Paint.Align.LEFT, tfBlack);
        if (has) text(c, "%", lx + sw + 1f, base, pctSize, TXT, Paint.Align.LEFT, tfBlack);

        float yb = y2 - 8f;
        float colW = (bx1 - 6f) - lx;
        String inv = "INW " + tempStr(d.invTempC);
        String mg2 = "MG2 " + tempStr(d.mg2TempC);
        float ts = Math.min(fit(inv + "  " + mg2, colW, 13f, tfBold), 13f);
        drawLabelVal(c, "INW ", tempStr(d.invTempC), lx, yb, ts);
        pText.setTextSize(ts);
        pText.setTypeface(tfBold);
        float mw = pText.measureText(mg2);
        drawLabelVal(c, "MG2 ", tempStr(d.mg2TempC), lx + colW - mw, yb, ts);
    }

    private void drawLabelVal(Canvas c, String lbl, String val, float x, float y, float size) {
        text(c, lbl, x, y, size, LBL, Paint.Align.LEFT, tfBold);
        float lw = pText.measureText(lbl);
        text(c, val, x + lw, y, size, SUB, Paint.Align.LEFT, tfBold);
    }

    /** Engine speed range treated as efficient (white RPM); below = blue, above = orange. */
    private static final float RPM_LOW = 1300f, RPM_HIGH = 2300f;

    private static final float[] TILE_NARROW = {13f, 42f, 55f, 30f, 88f, 13f, 103f};
    private static final float[] TILE_WIDE = {12f, 47f, 59f, 28f, 87f, 11f, 100f};

    private void drawTiles(Canvas c, float x1, float yTop, float x2, float yBot, ObdData d, boolean flash) {
        drawTiles(c, x1, yTop, x2, yBot, d, flash, false);
    }

    private void drawTiles(Canvas c, float x1, float yTop, float x2, float yBot, ObdData d, boolean flash, boolean wide) {
        float tg = wide ? 8f : 6f;
        float[] tm = wide ? TILE_WIDE : TILE_NARROW;
        float tw = (x2 - x1 - tg) / 2f;
        // Bottom strip: wheel-side torque as one big number (negative while regenerating), no label or unit
        float nmTop = wide ? yBot : yBot - 58f;
        float y1 = yTop, y2 = wide ? yBot : nmTop - 6f;
        // BAT HV
        int[] bs = null;
        if (d.hvTempMaxC > -90) {
            if (d.hvTempMaxC >= 42) bs = RED;
            else if (d.hvTempMaxC >= 36) bs = AMBER;
            else if (d.hvTempMaxC < 10) bs = BLUE;
        }
        float kw = d.hvPowerKw;
        String bv;
        int bc;
        String bu;
        if (Math.abs(kw) < 0.05f) {
            bv = "0.0"; bc = TXT; bu = "kW";
        } else if (kw > 0f) {
            // Uniform sign convention: - = discharging battery, + = charging battery
            bv = "−" + fmtKw(kw); bc = GREEN[2]; bu = "kW oddaje";
        } else {
            bv = "+" + fmtKw(-kw); bc = BLUE[2]; bu = "kW ładuje";
        }
        drawTile(c, x1 + tw + tg, y1, x2, y2, "BAT HV", tempNum(d.hvTempMaxC), bs, bv, bc, bu, null, 0, null, false, flash, tm);

        // SILNIK
        int[] es = null;
        boolean hot = d.iceTempC >= 95;
        if (d.iceTempC > -90) {
            if (hot) es = RED;
            else if (d.iceTempC < 40) es = BLUE;
        }
        // Efficiency lives in the fuel card now; this slot shows the share of the trip driven on electricity
        String ev = d.tripEvPct + "%";
        int ec = GREEN[2];
        String eu = "trasy na EV";
        int nm = wheelNm(d);
        String nms = nm < 0 ? "−" + (-nm) : String.valueOf(nm);
        drawTile(c, x1, y1, x1 + tw, y2, "SILNIK", tempNum(d.iceTempC), es, ev, ec, eu,
            null, 0, null, hot, flash, tm);
        if (wide) return;
        roundBox(c, x1, nmTop, x2, yBot, 10f, CARD, CARD_BD, 1f);
        float nmSize = fit(nms, (x2 - x1) - 12f, 62f, tfBlack);
        text(c, nms, (x1 + x2) / 2f, (nmTop + yBot) / 2f + nmSize * 0.36f, nmSize,
            nm < 0 ? BLUE[2] : TXT, Paint.Align.CENTER, tfBlack);
    }

    private void drawTile(Canvas c, float x1, float y1, float x2, float y2, String name, String temp, int[] st,
                          String v2, int v2Col, String u2, String bottom, int bottomCol, String bottomU,
                          boolean pulse, boolean flash, float[] m) {
        int bg = st == null ? CARD : st[0];
        int bd = st == null ? CARD_BD : st[1];
        if (pulse && !flash) bd = 0xFF8A1C22;
        roundBox(c, x1, y1, x2, y2, 10f, bg, bd, 2f);
        float lx = x1 + 6f, maxW = (x2 - x1) - 10f;
        text(c, name, lx, y1 + 6f + 11f, fit(name, maxW, m[0], tfBold), pulse ? RED[2] : LBL, Paint.Align.LEFT, tfBold);
        String t = temp + "°";
        float ts = fit(t, maxW, m[1], tfBlack);
        text(c, t, lx - 1f, y1 + m[2], ts, st == null ? TXT : st[2], Paint.Align.LEFT, tfBlack);
        float vs = fit(v2, maxW, m[3], tfBlack);
        text(c, v2, lx, y1 + m[4], vs, v2Col, Paint.Align.LEFT, tfBlack);
        float us = fit(u2, maxW, m[5], tfBold);
        text(c, u2, lx, y1 + m[6], us, v2Col, Paint.Align.LEFT, tfBold);
        if (bottom != null) {
            float bs = fit(bottom, maxW, 28f, tfBlack);
            text(c, bottom, lx, y2 - 6f - 15f, bs, bottomCol, Paint.Align.LEFT, tfBlack);
            text(c, bottomU, lx, y2 - 7f, 13f, LBL, Paint.Align.LEFT, tfBold);
        }
    }

    /** Column header: name, value and unit. Wide = big value with the unit on the same line. Returns the bar top. */
    private float colHead(Canvas c, float x1, float y1, float x2, String name, String v, int col, boolean wide) {
        float cx = (x1 + x2) * 0.5f;
        text(c, name, cx, y1 + 8f + 11f, fit(name, x2 - x1 - 6f, 13f, tfBold), LBL, Paint.Align.CENTER, tfBold);
        if (!wide) {
            text(c, v, cx, y1 + 23f + 20f, fit(v, x2 - x1 - 6f, 22f, tfBlack), col, Paint.Align.CENTER, tfBlack);
            text(c, "kW", cx, y1 + 23f + 20f + 14f, 12f, LBL, Paint.Align.CENTER, tfBold);
            return y1 + 70f;
        }
        float vs = 42f, us = 18f;
        pText.setTypeface(tfBlack);
        pText.setTextSize(vs);
        float vw = pText.measureText(v);
        pText.setTypeface(tfBold);
        pText.setTextSize(us);
        float uw = pText.measureText("kW");
        float room = x2 - x1 - 12f;
        if (vw + 4f + uw > room) {
            float k = room / (vw + 4f + uw);
            vs *= k; us *= k; vw *= k; uw *= k;
        }
        float sx = cx - (vw + 4f + uw) / 2f;
        text(c, v, sx, y1 + 61f, vs, col, Paint.Align.LEFT, tfBlack);
        text(c, "kW", sx + vw + 4f, y1 + 61f, us, col, Paint.Align.LEFT, tfBold);
        return y1 + 72f;
    }

    private void drawIceCol(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        drawIceCol(c, x1, y1, x2, y2, d, false);
    }

    private void drawIceCol(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean wide) {
        roundBox(c, x1, y1, x2, y2, 10f, CARD, CARD_BD, 1f);
        float cx = (x1 + x2) * 0.5f;
        String v = String.valueOf(Math.round(d.icePowerKw));
        float tTop = colHead(c, x1, y1, x2, "SILNIK", v, wide ? AMBER[2] : TXT, wide), tBot = y2 - 8f;
        float hw = wide ? (x2 - x1) * 0.34f : 15f;
        float tx1 = cx - hw, tx2 = cx + hw;
        tmp.set(tx1, tTop, tx2, tBot);
        pFill.setColor(0xFF1A232D);
        c.drawRoundRect(tmp, 8f, 8f, pFill);
        float frac = clamp01(d.icePowerKw / 73f);
        if (frac > 0.005f) {
            c.save();
            c.clipRect(tx1, tTop, tx2, tBot);
            tmp.set(tx1, tBot - (tBot - tTop) * frac, tx2, tBot);
            pFill.setColor(d.icePowerKw > 30f || d.iceTempC >= 95 ? 0xFFFFC400 : 0xFF00E676);
            c.drawRect(tmp, pFill);
            c.restore();
        }
    }

    private void drawEvCol(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean evMode) {
        drawEvCol(c, x1, y1, x2, y2, d, evMode, false);
    }

    private void drawEvCol(Canvas c, float x1, float y1, float x2, float y2, ObdData d, boolean evMode, boolean wide) {
        float ev = d.hvPowerKw; // + = discharge (drive), - = charge/regen
        float thr = evThreshold(d);
        float lim = ev < 0f ? Math.abs(d.cclKw) : (evMode && thr > 0.5f ? thr : d.dclKw);
        float r = lim > 0.5f ? Math.abs(ev) / lim : 0f;
        int fill = ev < 0f ? 0xFF2F8CFF : 0xFF00C853;
        int txt = ev < 0f ? BLUE[2] : GREEN[2];
        int bg = CARD, bd = CARD_BD;
        float bw = 1f;
        if (r >= 0.95f) { fill = 0xFFE53935; txt = 0xFFFF8A8A; bd = 0xFFFF5252; bg = 0xFF2E0E11; bw = 2f; }
        else if (r >= 0.7f) { fill = 0xFFFFC400; txt = 0xFFFFD966; bd = 0xFFFFC400; bg = 0xFF2A220C; bw = 2f; }
        roundBox(c, x1, y1, x2, y2, 10f, bg, bd, bw);
        float cx = (x1 + x2) * 0.5f;
        // Uniform sign convention: + = charging battery, - = discharging battery
        String v = (ev > 0.05f ? "−" : (ev < -0.05f ? "+" : "")) + fmtKw(Math.abs(ev));
        float tx1 = x1 + 4f, tx2 = x2 - 4f;
        float tTop = colHead(c, x1, y1, x2, "EV", v, txt, wide), tBot = y2 - 8f;
        float th = tBot - tTop;
        c.save();
        tmp.set(tx1, tTop, tx2, tBot);
        pFill.setColor(0xFF1A232D);
        c.drawRoundRect(tmp, 8f, 8f, pFill);
        c.clipRect(tx1, tTop, tx2, tBot);
        float midY = tTop + th * 0.5f;
        float hFrac = Math.min(0.5f, Math.abs(ev) / 30f * 0.5f);
        pFill.setColor(fill);
        if (ev >= 0f) c.drawRect(tx1, midY - th * hFrac, tx2, midY, pFill);
        else c.drawRect(tx1, midY, tx2, midY + th * hFrac, pFill);
        pFill.setColor(0xFF9FB2C0);
        c.drawRect(tx1, midY - 1f, tx2, midY + 1f, pFill);
        mark(c, tx1, tx2, tTop, th, d.dclKw, 0xFFB0BEC5, "−" + Math.round(d.dclKw));
        if (evMode && thr > 0.5f) {
            mark(c, tx1, tx2, tTop, th, thr, 0xFFFFC400, "⚙" + Math.round(thr));
        }
        mark(c, tx1, tx2, tTop, th, d.cclKw, 0xFF40A9FF, "+" + Math.round(Math.abs(d.cclKw)));
        c.restore();
    }

    private void mark(Canvas c, float tx1, float tx2, float tTop, float th, float kw, int col, String label) {
        float frac = 0.5f - Math.max(-30f, Math.min(30f, kw)) / 30f * 0.5f;
        float y = tTop + th * frac;
        pFill.setColor(col);
        c.drawRect(tx1, y - 1.5f, tx2, y + 1.5f, pFill);
        float ms = fit(label, (tx2 - tx1) - 4f, 13f, tfBlack);
        float ly = kw >= 0f ? y - 5f : y + ms + 3f;
        pText.setTypeface(tfBlack);
        pText.setTextSize(ms);
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setColor(0xFF000000);
        pText.setStyle(Paint.Style.STROKE);
        pText.setStrokeWidth(3f);
        c.drawText(label, tx1 + 2f, ly, pText);
        pText.setStyle(Paint.Style.FILL);
        pText.setColor(col);
        c.drawText(label, tx1 + 2f, ly, pText);
    }

    private void drawButtons(Canvas c, float x1, float y1, float x2, float y2, ObdData d, float s) {
        float g = 6f;
        float bw = (x2 - x1 - 3 * g) / 4f;
        RectF[] hits = {hitOpt, hitDtc, hitFan, hitLog};
        for (int i = 0; i < 4; i++) {
            float bx1 = x1 + i * (bw + g), bx2 = bx1 + bw;
            setHit(hits[i], bx1, y1, bx2, y2, s);
            int bg = 0xFF141C26, bd = 0xFF26323F, tc = 0xFFCFDAE2;
            String l1, l2 = null;
            String dot = null;
            if (i == 0) {
                l1 = HudSlots.isEn() ? "OPT" : "OPCJE";
            } else if (i == 1) {
                int n = d.getDtcCopy().size();
                l1 = n > 0 ? "DTC " + n : "DTC";
                if (n > 0) { bg = 0xFF3A0D10; bd = 0xFFFF5252; tc = 0xFFFF8A8A; }
            } else if (i == 2) {
                l1 = "WENT.";
                if (d.hvFanManual == -2) {
                    l2 = d.hvFanTestPulseActive ? ("TEST " + d.hvFanTestSecLeft + "s") : "TEST";
                    bd = 0xFF40A9FF;
                } else if (d.hvFanManual >= 0) {
                    l2 = "BIEG " + d.hvFanManual;
                    bg = 0xFF0B2338; bd = 0xFF40A9FF;
                } else {
                    l2 = d.hvFanSpeed > 0 ? ("AUTO " + d.hvFanSpeed) : "AUTO";
                }
            } else {
                if (d.canSniffBusy) {
                    l1 = "CAN " + d.canSniffSecLeft + "s";
                    bd = 0xFFB388FF;
                } else if (!d.loggingEnabled) {
                    l1 = "LOG OFF";
                    tc = 0xFF56636E;
                } else {
                    l1 = "LOG";
                    dot = d.connected ? "●" : "○";
                }
            }
            roundBox(c, bx1, y1, bx2, y2, 10f, bg, bd, 1f);
            float cx = (bx1 + bx2) * 0.5f, cy = (y1 + y2) * 0.5f;
            if (l2 == null) {
                if (dot != null) {
                    pText.setTypeface(tfBold);
                    pText.setTextSize(13f);
                    float w1 = pText.measureText(l1 + " ");
                    float w2 = pText.measureText(dot);
                    float sx = cx - (w1 + w2) / 2f;
                    text(c, l1 + " ", sx, cy + 13f * 0.36f, 13f, tc, Paint.Align.LEFT, tfBold);
                    text(c, dot, sx + w1, cy + 13f * 0.36f, 13f, 0xFFFF5252, Paint.Align.LEFT, tfBold);
                } else {
                    text(c, l1, cx, cy + 13f * 0.36f, fit(l1, bw - 6f, 13f, tfBold), tc, Paint.Align.CENTER, tfBold);
                }
            } else {
                text(c, l1, cx, cy - 2f, 13f, tc, Paint.Align.CENTER, tfBold);
                text(c, l2, cx, cy + 13f, fit(l2, bw - 6f, 13f, tfBold), tc, Paint.Align.CENTER, tfBold);
            }
        }
    }

    // ------------------------------------------------------------------ wide layout (docs/hud_v3_wide_mockup.html)
    /** Three columns: band | fuel, battery, tiles | power columns; buttons under the first two. Logical height 360. */
    private void drawWide(Canvas c, int w, int h, ObdData d) {
        float s = Math.min(h / 360f, w / 560f);
        scale = s;
        float W = w / s, H = h / s;
        boolean flash = ((System.currentTimeMillis() / 500L) % 2L) == 0L;
        c.drawColor(0xFF0A0E14);
        c.save();
        c.scale(s, s);

        float pad = 8f, gap = 8f, btnH = 58f;
        float total = W - 2 * pad - 2 * gap;
        float ax1 = pad, ax2 = ax1 + total * 0.36f;
        float bx1 = ax2 + gap, bx2 = bx1 + total * 0.27f;
        float cx1 = bx2 + gap, cx2 = W - pad;
        float top = pad, rowBot = H - pad - btnH - gap;

        Band b = computeBand(d);
        drawBandWide(c, ax1, top, ax2, rowBot, d, b, flash);
        setHit(hitTop, ax1, top, ax2, top + 98f, s);
        setHit(hitCoach, ax1, top + 98f, ax2, rowBot, s);

        float mh = rowBot - top - 2 * gap;
        float fuelBot = top + mh * 0.30f;
        float socTop = fuelBot + gap, socBot = socTop + mh * 0.30f;
        float tTop = socBot + gap;
        drawFuelWide(c, bx1, top, bx2, fuelBot, d);
        setHit(hitFuel, bx1, top, bx2, fuelBot, s);
        drawSocWide(c, bx1, socTop, bx2, socBot, d);
        setHit(hitSoc, bx1, socTop, bx2, socBot, s);
        drawTiles(c, bx1, tTop, bx2, rowBot, d, flash, true);
        setHit(hitTemps, bx1, tTop, bx2, rowBot, s);

        if (d.iceRpm >= 100) {
            float mid = (cx1 + cx2) * 0.5f;
            drawIceCol(c, cx1, top, mid - gap / 2f, H - pad, d, true);
            drawEvCol(c, mid + gap / 2f, top, cx2, H - pad, d, false, true);
        } else {
            drawEvCol(c, cx1, top, cx2, H - pad, d, true, true);
        }
        drawButtons(c, ax1, rowBot + gap, bx2, H - pad, d, s);
        c.restore();
    }

    private void drawBandWide(Canvas c, float x1, float y1, float x2, float y2, ObdData d, Band b, boolean flash) {
        int bd = b.pal[1];
        if (b.pulse && !flash) bd = 0xFF8A1C22;
        roundBox(c, x1, y1, x2, y2, 13f, b.pal[0], bd, 2.5f);
        if (b.pulse && flash) {
            pStroke.setColor(0x66FF5252);
            pStroke.setStrokeWidth(6f);
            tmp.set(x1 - 2f, y1 - 2f, x2 + 2f, y2 + 2f);
            c.drawRoundRect(tmp, 15f, 15f, pStroke);
        }
        float ix1 = x1 + 13f, ix2 = x2 - 13f, iw = ix2 - ix1;
        boolean live = d.connected && d.canResponding;

        // Adapter status in the top-right corner, so the speed can use the whole row
        computeConn(d, live);
        text(c, connTxt, ix2, y1 + 25f, 17f, connDot == 0xFF00E676 ? 0xFF7CFFB2 : connDot, Paint.Align.RIGHT, tfBold);
        float connW = pText.measureText(connTxt);
        pFill.setColor(connDot);
        c.drawCircle(ix2 - connW - 10f, y1 + 19f, 5f, pFill);

        String spd = live ? String.valueOf(d.speedKmh) : "--";
        pText.setTypeface(tfBold);
        pText.setTextSize(22f);
        float kmhW = pText.measureText("km/h");
        float spdBase = y1 + 92f;
        float spdSize = fit(spd, iw - Math.max(connW + 24f, kmhW + 6f), 107f, tfBlack);
        text(c, spd, ix1 - 3f, spdBase, spdSize, 0xFFFFFFFF, Paint.Align.LEFT, tfBlack);
        float spdW = pText.measureText(spd);
        text(c, "km/h", ix1 + spdW + 3f, spdBase, 22f, 0xFF9FB2C0, Paint.Align.LEFT, tfBold);

        // State word | RPM or EV badge
        float r2Cy = y1 + 125f;
        float rightW = 0f;
        if (live && b.rpm != null) {
            float rpmSize = fit(b.rpm, iw * 0.58f, 56f, tfBlack);
            int rpmCol = d.iceRpm < RPM_LOW ? 0xFF5AA9FF : (d.iceRpm > RPM_HIGH ? 0xFFFFA726 : 0xFFFFFFFF);
            text(c, b.rpm, ix2, r2Cy + rpmSize * 0.36f, rpmSize, rpmCol, Paint.Align.RIGHT, tfBlack);
            rightW = pText.measureText(b.rpm);
        } else if (live && b.evBadge) {
            pText.setTypeface(tfBlack);
            pText.setTextSize(24f);
            float bw = pText.measureText("EV") + 22f, bh = 36f;
            roundBox(c, ix2 - bw, r2Cy - bh / 2f, ix2, r2Cy + bh / 2f, 8f, GREEN[0], GREEN[1], 2f);
            text(c, "EV", ix2 - bw / 2f, r2Cy + 24f * 0.36f, 24f, GREEN[2], Paint.Align.CENTER, tfBlack);
            rightW = bw;
        }
        float wordMax = iw - rightW - 8f;
        if ("OPTIMUM".equals(b.word)) {
            pText.setColorFilter(THUMB_TINT);
            float ts = fit("👍", wordMax, 44f, Typeface.DEFAULT);
            text(c, "👍", ix1, r2Cy + ts * 0.36f, ts, 0xFF3DEB7A, Paint.Align.LEFT, Typeface.DEFAULT);
            pText.setColorFilter(null);
        } else {
            float wordSize = fit(b.word, wordMax, b.pal == GREY ? 26f : 30f, tfBlack);
            text(c, b.word, ix1, r2Cy + wordSize * 0.36f, wordSize, b.pal[2], Paint.Align.LEFT, tfBlack);
        }

        float barTop = y1 + 157f, barBot = barTop + 30f;
        drawCoach(c, ix1, ix2, barTop, barBot, barBot + 15f, 14f, b);

        // Bottom row: big power figure, horsepower and wheel torque stacked on the right
        float bigBase = y2 - 15f;
        float used = 0f;
        String hp = null;
        if (!b.big.isEmpty()) {
            int sp = b.big.indexOf(' ');
            String num = sp > 0 ? b.big.substring(0, sp) : b.big;
            String unit = sp > 0 ? b.big.substring(sp) : "";
            boolean kwUnit = " kW".equals(unit);
            float us = unit.isEmpty() ? 0f : fit(unit, iw * 0.42f, 26f, tfBold);
            float uw = unit.isEmpty() ? 0f : pText.measureText(unit);
            float bs = fit(num, (kwUnit ? iw * 0.62f : iw) - uw, 69f, tfBlack);
            text(c, num, ix1 - 2f, bigBase, bs, b.bigCol, Paint.Align.LEFT, tfBlack);
            float nw = pText.measureText(num);
            if (!unit.isEmpty()) text(c, unit, ix1 - 2f + nw, bigBase, us, b.bigCol, Paint.Align.LEFT, tfBold);
            used = nw + uw + 8f;
            if (kwUnit) {
                try {
                    float kwv = Float.parseFloat(num.replace('−', '-').replace(',', '.'));
                    hp = (kwv < 0f ? "−" : "") + Math.round(Math.abs(kwv) * 1.35962f) + " KM";
                } catch (NumberFormatException ignored) { }
            }
        }
        if (live && b.kind != K_TEXT) {
            int nm = wheelNm(d);
            String nms = (nm < 0 ? "−" + (-nm) : String.valueOf(nm)) + " Nm";
            float rest = iw - used;
            int col = b.big.isEmpty() ? b.pal[2] : b.bigCol;
            if (rest > 40f) {
                text(c, nms, ix2, bigBase, fit(nms, rest, 30f, tfBlack), col, Paint.Align.RIGHT, tfBlack);
                if (hp != null) text(c, hp, ix2, bigBase - 30f, fit(hp, rest, 30f, tfBlack), col, Paint.Align.RIGHT, tfBlack);
            }
        }
    }

    /** Two right-aligned "value + small label" lines sharing one label column. Returns the block width. */
    private float sidePair(Canvas c, float xr, float baseA, float baseB, String vA, int cA, String lA,
                           String vB, int cB, String lB, float maxW, float size) {
        pText.setTypeface(tfBold);
        pText.setTextSize(10f);
        float lw = Math.max(pText.measureText(lA), pText.measureText(lB));
        float room = maxW - lw - 4f;
        float sa = fit(vA, room, size, tfBlack);
        float wa = pText.measureText(vA);
        float sb = fit(vB, room, size, tfBlack);
        float wb = pText.measureText(vB);
        float vx = xr - lw - 4f;
        text(c, vA, vx, baseA, sa, cA, Paint.Align.RIGHT, tfBlack);
        text(c, vB, vx, baseB, sb, cB, Paint.Align.RIGHT, tfBlack);
        text(c, lA, vx + 4f, baseA, 10f, LBL, Paint.Align.LEFT, tfBold);
        text(c, lB, vx + 4f, baseB, 10f, LBL, Paint.Align.LEFT, tfBold);
        return Math.max(wa, wb) + lw + 4f;
    }

    private void drawFuelWide(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        roundBox(c, x1, y1, x2, y2, 10f, CARD, CARD_BD, 1f);
        boolean iceOn = d.iceRpm >= 100;
        boolean perKm = d.speedKmh >= 3 || !iceOn;
        String flbl = perKm ? "SPALANIE" : "SPAL. L/h";
        float lx = x1 + 9f, rx = x2 - 9f, iw = rx - lx;
        text(c, flbl, lx, y1 + 16f, 10f, LBL, Paint.Align.LEFT, tfBold);
        float lblW = pText.measureText(flbl);
        String stage = d.warmupStage;
        if (stage != null && !stage.isEmpty() && !"--".equals(stage)) {
            int[] pal = "S4".equals(stage) ? GREEN : BLUE;
            pText.setTypeface(tfBlack);
            pText.setTextSize(15f);
            float bw = pText.measureText(stage) + 10f;
            float bx = lx + lblW + 6f;
            roundBox(c, bx, y1 + 4f, bx + bw, y1 + 4f + 19f, 6f, pal[0], pal[1], 1.5f);
            text(c, stage, bx + bw / 2f, y1 + 4f + 14.5f, 15f, pal[2], Paint.Align.CENTER, tfBlack);
        }
        String avg = d.avgFuelL100 > 0.05f ? String.format("%.1f", d.avgFuelL100) : "--";
        String ef;
        int efCol;
        if (!iceOn) {
            if (d.speedKmh < 3) {
                ef = "--"; efCol = 0xFF9FB2C0;
            } else {
                int ee = evEffPct(d.hvCurrentA);
                ef = ee + "%"; efCol = ee >= 90 ? GREEN[2] : (ee >= 78 ? AMBER[2] : 0xFFFF8A8A);
            }
        } else {
            float eta = etaPct(d);
            if (eta > 1f) { ef = Math.round(eta) + "%"; efCol = eta >= 34f ? GREEN[2] : AMBER[2]; }
            else { ef = "--"; efCol = 0xFF9FB2C0; }
        }
        float hh = y2 - y1;
        float sideW = sidePair(c, rx, y1 + hh * 0.46f, y2 - 9f, avg, TXT, "średnio", ef, efCol,
            iceOn ? "sprawn." : "spr. EV", iw * 0.52f, 29f);
        float fuel = perKm ? (iceOn ? d.instantFuelL100 : 0f) : d.instantFuelLh;
        String fs = String.format("%.1f", fuel);
        text(c, fs, lx - 1f, y2 - 9f, fit(fs, iw - sideW - 8f, 50f, tfBlack), iceOn ? TXT : GREEN[2], Paint.Align.LEFT, tfBlack);
    }

    private void drawSocWide(Canvas c, float x1, float y1, float x2, float y2, ObdData d) {
        roundBox(c, x1, y1, x2, y2, 10f, CARD, CARD_BD, 1f);
        float lx = x1 + 9f, rx = x2 - 9f, iw = rx - lx;
        text(c, "BATERIA HV", lx, y1 + 16f, 10f, LBL, Paint.Align.LEFT, tfBold);
        float hh = y2 - y1;
        float sideW = sidePair(c, rx, y1 + hh * 0.46f, y2 - 9f, tempStr(d.invTempC), TXT, "INW",
            tempStr(d.mg2TempC), TXT, "MG2", iw * 0.50f, 29f);
        boolean has = d.socPct > 0.5f;
        String soc = has ? String.valueOf(Math.round(d.socPct)) : "--";
        pText.setTypeface(tfBlack);
        pText.setTextSize(21f);
        float pw = has ? pText.measureText("%") : 0f;
        float ss = fit(soc, iw - sideW - 8f - pw, 50f, tfBlack);
        int col = has && d.socPct < 42f ? AMBER[2] : TXT;
        text(c, soc, lx - 1f, y2 - 9f, ss, col, Paint.Align.LEFT, tfBlack);
        float sw = pText.measureText(soc);
        if (has) text(c, "%", lx + sw, y2 - 9f, 21f, col, Paint.Align.LEFT, tfBlack);
    }

    // ------------------------------------------------------------------ helpers
    static String fmtFuel(double v) {
        return v < 10.0 ? String.format("%.2f", v) : String.format("%.1f", v);
    }

    static float evThreshold(ObdData d) {
        if (d.speedKmh >= 70) return 0f;
        if ("S1a".equals(d.warmupStage)) return Math.min(7.5f, Math.max(0f, d.dclKw * 0.45f));
        // Calibrated to real Auris Gen 3 logs: at DCL 18-19 kW, ICE starts ~11 kW @ >=58% SOC,
        // ~8.5-9.0 kW @ 52-54% SOC, and ~7.5-8.0 kW @ 48-50% SOC.
        float base = Math.min(13.5f, Math.max(5.0f, d.dclKw * 0.58f));
        if (d.socPct > 1f && d.socPct < 58f) {
            float f = (d.socPct - 40f) / 18f;
            base *= Math.max(0.55f, Math.min(1f, 0.45f + 0.55f * f));
        }
        if (d.speedKmh > 55) base *= 0.85f;
        return Math.max(0f, Math.min(d.dclKw, base));
    }

    // Latched Low-SOC forced-charge state verified from 11 real Auris episodes (<=40.0% hard latch -> ~50.0%)
    private boolean lowSocLatch = false;

    private void updateLowSocLatch(ObdData d) {
        if (d.iceRpm < 100 || d.socPct <= 0.5f || d.socPct >= 50.0f) {
            lowSocLatch = false;
        } else if (d.socPct <= 40.0f) {
            lowSocLatch = true;
        }
    }

    private boolean isLowSocForcedCharge(ObdData d) {
        if (!lowSocLatch || d.iceRpm < 100 || "S1a".equalsIgnoreCase(d.warmupStage)) return false;
        return isStanding(d) || (d.hvPowerKw < -1.0f && d.icePowerKw < 13.0f && d.accelPedalPct < 15f);
    }

    private static boolean isWarmup(String s) {
        return "S1a".equals(s) || "S1b".equals(s) || "S2".equals(s);
    }

    private static int lighten(int[] pal) {
        if (pal == RED || pal == RED_STILL) return 0xFFFFC2C2;
        return pal[2];
    }

    private static String fmtKw(float kw) {
        float a = Math.abs(kw);
        return a >= 9.95f ? String.valueOf(Math.round(a)) : String.format("%.1f", a);
    }

    private static String tempNum(int t) {
        return t <= -90 ? "--" : String.valueOf(t);
    }

    private static String tempStr(int t) {
        return t <= -90 ? "--" : (t + "°");
    }

    private static String shortStr(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static void setHit(RectF r, float x1, float y1, float x2, float y2, float s) {
        r.set(x1 * s, y1 * s, x2 * s, y2 * s);
    }

    private void roundBox(Canvas c, float x1, float y1, float x2, float y2, float rad, int fill, int stroke, float sw) {
        tmp.set(x1, y1, x2, y2);
        pFill.setColor(fill);
        c.drawRoundRect(tmp, rad, rad, pFill);
        pStroke.setColor(stroke);
        pStroke.setStrokeWidth(sw);
        tmp.set(x1 + sw / 2f, y1 + sw / 2f, x2 - sw / 2f, y2 - sw / 2f);
        c.drawRoundRect(tmp, rad, rad, pStroke);
    }

    private void text(Canvas c, String s, float x, float y, float size, int col, Paint.Align al, Typeface tf) {
        pText.setTypeface(tf);
        pText.setTextSize(size);
        pText.setColor(col);
        pText.setTextAlign(al);
        pText.setStyle(Paint.Style.FILL);
        c.drawText(s, x, y, pText);
    }

    private float fit(String s, float maxW, float size, Typeface tf) {
        pText.setTypeface(tf);
        pText.setTextSize(size);
        float w = pText.measureText(s);
        float out = (w > maxW && w > 1f) ? size * (maxW / w) : size;
        pText.setTextSize(out);
        return out;
    }

    // ------------------------------------------------------------------ demo data for offscreen checks
    static ObdData demo(int i) {
        ObdData d = new ObdData();
        d.connected = true;
        d.canResponding = true;
        d.refreshHz = 2.9f;
        d.adapterName = "vLinker FD-Android";
        d.dclKw = 24f;
        d.cclKw = -25f;
        d.loggingEnabled = true;
        d.avgFuelL100 = 4.3f;
        d.tripEvPct = 48;
        d.warmupStage = "S4";
        d.hvTempMaxC = 27; d.iceTempC = 84; d.invTempC = 41; d.mg2TempC = 38; d.mg1TempC = 35;
        switch (i) {
            case 1: // GLIDE
                d.speedKmh = 52; d.hvPowerKw = 1.8f; d.socPct = 62f; d.mg2TrqNm = 22.8f;
                break;
            case 2: // MAX EV
                d.speedKmh = 38; d.hvPowerKw = 11.5f; d.socPct = 60f; d.mg2TrqNm = 62f; d.tripEvPct = 49;
                break;
            case 3: // OPTIMUM
                d.speedKmh = 78; d.iceRpm = 1900; d.icePowerKw = 18f; d.instantFuelL100 = 5.1f;
                d.instantFuelLh = 4.0f; d.instantFuelLkwh = 0.33f; d.instantBsfcGkwh = 0.33f * 745f;
                d.hvPowerKw = -3f; d.socPct = 58f; d.mg2TrqNm = 20f; d.mg1TrqNm = -33.6f;
                d.hvTempMaxC = 29; d.iceTempC = 89; d.invTempC = 44; d.mg2TempC = 47; d.avgFuelL100 = 4.4f; d.tripEvPct = 46;
                break;
            case 4: // braking within regen limit
                d.speedKmh = 41; d.isBraking = true; d.isPureRegen = true; d.brakeRegenLoadPct = 68;
                d.hvPowerKw = -17f; d.socPct = 64f; d.mg2TrqNm = -80f; d.warmupStage = "S2"; d.iceTempC = 58;
                d.hvTempMaxC = 30; d.invTempC = 39; d.mg2TempC = 41;
                break;
            case 5: // braking too hard
                d.speedKmh = 63; d.isBraking = true; d.isPureRegen = false; d.brakeRegenPct = 73;
                d.hvPowerKw = -25f; d.socPct = 66f; d.mg2TrqNm = -100f; d.iceTempC = 86; d.hvTempMaxC = 31;
                break;
            case 6: // overheat
                d.speedKmh = 92; d.iceRpm = 2400; d.icePowerKw = 24f; d.instantFuelL100 = 6.2f; d.instantFuelLh = 5.7f;
                d.instantFuelLkwh = 0.35f; d.instantBsfcGkwh = 0.35f * 745f; d.hvPowerKw = 1f; d.socPct = 57f;
                d.iceTempC = 106; d.hvTempMaxC = 37; d.invTempC = 52; d.mg2TempC = 61; d.mg2TrqNm = 20f; d.mg1TrqNm = -30f;
                break;
            case 7: // waiting for READY
                d.canResponding = false; d.statusText = "Czekam na ELM (auto w READY?)"; d.socPct = 0f;
                d.hvTempMaxC = -99; d.iceTempC = -99; d.invTempC = -99; d.mg2TempC = -99; d.warmupStage = "--";
                break;
            case 8: // standstill, cold engine warming up and charging (real case seen on 2026-12-12)
                d.speedKmh = 0; d.iceRpm = 1300; d.icePowerKw = 3f; d.instantFuelLh = 1.03f; d.hvPowerKw = -2.5f;
                d.socPct = 67f; d.iceTempC = 51; d.warmupStage = "S2"; d.hvTempMaxC = 8; d.invTempC = 16; d.mg2TempC = 1;
                d.avgFuelL100 = 0f; d.tripEvPct = 0;
                break;
            case 9: // hard braking on friction brakes with the engine running, 3-digit speed
                d.speedKmh = 124; d.isBraking = true; d.isPureRegen = false; d.brakeRegenPct = 38;
                d.iceRpm = 1450; d.icePowerKw = 0f; d.instantFuelL100 = 0f; d.instantBsfcGkwh = 0f;
                d.hvPowerKw = -25f; d.socPct = 71f; d.mg2TrqNm = -160f; d.mg1TrqNm = 12f; d.iceTempC = 91; d.hvTempMaxC = 38;
                d.invTempC = 58; d.mg2TempC = 72; d.avgFuelL100 = 10.4f;
                break;
            default:
                break;
        }
        return d;
    }
}
