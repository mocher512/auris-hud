package pl.bartek.aurishud;

/**
 * Dynamic live driving simulator for Hybrid HUD Demo Mode.
 * Plays an accelerated, realistic Auris Gen 3 HSD trip story (12 phases x 5 s = 60 s):
 *  0: S1a KATALIZATOR (cold start, ICE unloaded, EV drains cold battery down to 41%)
 *  1: S1b ROZGRZEWANIE (SOC drops below 42.5% -> low-SOC latch arms)
 *  2: S2 / NISKA BAT. (car stops in S2, ICE stays ON to charge 39% -> 50%)
 *  3: S3 IDLE CHECK (SOC > 50.5%, S3 -> S4 transition at standstill)
 *  4: Cold HV battery EV / GLIDE (6°C, DCL/CCL power limit + warm cabin fan)
 *  5: MAX EV (high electric load)
 *  6: OPTIMUM (green thumb, sweet-spot BSFC)
 *  7: DODAJ -> PUŚĆ! (low ICE load transitioning to hard overtake >100 km/h)
 *  8: REKUPERACJA (max pure electric regen braking)
 *  9: HAMUJ LŻEJ (regen limit reached, friction pads engaged) -> ODZYSK
 * 10: Hot HV battery (43°C, DCL/CCL power limit + fan speed 6)
 * 11: Engine overheat alarm (pulsing red warning)
 */
final class DemoSim {
    private static long startMs = 0L;

    private DemoSim() {}

    static void reset() {
        startMs = System.currentTimeMillis();
    }

    static void tick(ObdData d) {
        long now = System.currentTimeMillis();
        if (startMs == 0L) startMs = now;
        double t = ((now - startMs) / 1000.0) % 60.0; // 60 s realistic trip cycle (12 phases x 5.0 s)
        int phase = (int) (t / 5.0);
        float u = (float) ((t - phase * 5.0) / 5.0); // 0..1 within phase
        float wave = (float) Math.sin(u * Math.PI);

        d.connected = true;
        d.canResponding = true;
        d.reconnecting = false;
        d.isStn = true;
        d.adapterName = "DEMO";
        d.statusText = "Tryb Demo (przejazd)";
        d.refreshHz = 5.0f;
        d.fps = 5.0f;
        d.dclKw = 27f;
        d.cclKw = -25f;
        d.hvVoltageV = 214.5f + wave * 6f;
        d.ambTempC = phase <= 4 ? 3 : 16;
        d.hvIntakeTempC = phase <= 4 ? 19 : 24;
        d.hvTempMaxC = 26;
        d.invTempC = 44 + (int) (wave * 7);
        d.mg1TempC = 52 + (int) (wave * 6);
        d.mg2TempC = 58 + (int) (wave * 8);
        d.hvFanSpeed = 1;
        d.acBlowerLevel = phase <= 2 ? 12 : (phase == 10 ? 28 : 8);
        d.acSetTempRaw = 0x0D; // 22.0°C
        d.acOutletMode = phase == 0 ? 0x09 : (phase == 10 ? 0x2F : 0x25);
        d.acIntakeMode = phase == 10 ? 0x13 : 0x07;
        d.acCompRaw = phase >= 9 ? 18 : 0;
        d.fuelLevelPct = 64f;
        d.aux12vV = 14.1f;
        d.catTempC = 485 + (int) (wave * 60);
        d.stftPct = -1.5f + wave * 3.0f;
        d.ltftPct = 1.5f;

        d.isBraking = false;
        d.isPureRegen = false;
        d.brakeRegenPct = 100;
        d.brakeRegenLoadPct = 0;
        d.warmupStage = "S4";
        d.s3IdleCheckActive = false;
        d.s3IdleCheckSec = 0;
        d.ignTimingDeg = 18.0f;
        d.iceTempC = 86;
        d.accelPedalPct = 18f;
        d.instantFuelLkwh = 0f;
        d.instantFuelLh = 0f;

        switch (phase) {
            case 0: // S1a KATALIZATOR: cold start, ICE spins unloaded, driving drains cold HV battery!
                d.warmupStage = "S1a";
                d.iceTempC = Math.round(10 + u * 26f);
                d.hvTempMaxC = 4;
                d.hvIntakeTempC = 16;
                d.dclKw = 15f;
                d.cclKw = -12f;
                d.hvFanSpeed = 2;
                d.speedKmh = Math.round(u < 0.25f ? 0 : (u - 0.25f) * 38f);
                d.iceRpm = 1320 + Math.round(wave * 30);
                d.icePowerKw = 1.8f;
                d.hvPowerKw = u < 0.25f ? -0.9f : (9.5f + wave * 3.0f);
                d.instantFuelLh = 1.65f;
                d.instantFuelLkwh = 0.80f;
                d.instantFuelL100 = d.speedKmh >= 3 ? Math.min(25f, d.instantFuelLh * 100f / d.speedKmh) : 0f;
                d.socPct = 47.5f - u * 6.3f; // 47.5% -> 41.2% (crosses 42.5%!)
                d.accelPedalPct = u < 0.25f ? 0f : 22f;
                d.mg1Rpm = 4720; d.mg1TrqNm = -6f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = u < 0.25f ? 0f : 42f;
                break;

            case 1: // S1b ROZGRZEWANIE: ICE still warming, SOC dips to 39.2%
                d.warmupStage = "S1b";
                d.iceTempC = Math.round(37 + u * 15f);
                d.hvTempMaxC = 5;
                d.hvIntakeTempC = 18;
                d.dclKw = 16f;
                d.cclKw = -13f;
                d.hvFanSpeed = 2;
                d.speedKmh = Math.round(28 - u * 16f);
                d.iceRpm = 1360 + Math.round(wave * 50);
                d.icePowerKw = 5.4f;
                d.hvPowerKw = 2.8f - u * 5.0f;
                d.instantFuelLh = 1.95f;
                d.instantFuelLkwh = 0.36f;
                d.instantFuelL100 = d.speedKmh >= 3 ? Math.min(18f, d.instantFuelLh * 100f / d.speedKmh) : 0f;
                d.socPct = 41.2f - u * 2.0f; // 41.2% -> 39.2%
                d.accelPedalPct = 18f;
                d.mg1Rpm = 3850; d.mg1TrqNm = -12f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 18f;
                break;

            case 2: // S2 / NISKA BAT.: stopped in S2, ICE refuses to shut off -> forced charge 39% -> 50%!
                d.warmupStage = "S2";
                d.iceTempC = Math.round(54 + u * 8f);
                d.hvTempMaxC = 6;
                d.hvIntakeTempC = 19;
                d.dclKw = 16f;
                d.cclKw = -14f;
                d.hvFanSpeed = 3;
                d.speedKmh = 0;
                d.iceRpm = 1280 + Math.round(wave * 40);
                d.icePowerKw = 6.4f;
                d.hvPowerKw = -5.8f;
                d.instantFuelLh = 2.55f;
                d.instantFuelLkwh = 0.40f;
                d.instantFuelL100 = 0f;
                d.socPct = 39.2f + u * 10.6f; // 39.2% -> 49.8% (shows amber NISKA BAT. progress bar!)
                d.accelPedalPct = 0f;
                d.mg1Rpm = 4580; d.mg1TrqNm = -19f;
                d.mg2Rpm = 0; d.mg2TrqNm = 0f;
                break;

            case 3: // S3 IDLE CHECK (SOC reached >50%, true ECU Idle Check fingerprint + live 10s countdown!)
                d.warmupStage = "S3";
                d.s3IdleCheckActive = true;
                d.s3IdleCheckSec = Math.min(9, 1 + Math.round(u * 8f));
                d.ignTimingDeg = 10.0f;
                d.iceTempC = 76;
                d.hvTempMaxC = 7;
                d.hvIntakeTempC = 20;
                d.dclKw = 17f;
                d.cclKw = -14f;
                d.hvFanSpeed = 3;
                d.speedKmh = 0;
                d.iceRpm = 995 + Math.round(wave * 10);
                d.icePowerKw = 2.4f;
                d.hvPowerKw = 2.6f;
                d.instantFuelLh = 0.85f;
                d.instantFuelL100 = 0f;
                d.socPct = 50.2f;
                d.accelPedalPct = 0f;
                d.mg1Rpm = 3580; d.mg1TrqNm = -6f;
                d.mg2Rpm = 0; d.mg2TrqNm = 0f;
                break;

            case 4: // Cold HV battery EV / GLIDE (shows blue cold battery + DCL/CCL limit strip!)
                d.warmupStage = "S4";
                d.iceTempC = 82;
                d.hvTempMaxC = 6;
                d.hvIntakeTempC = 20;
                d.dclKw = 16f;
                d.cclKw = -14f;
                d.hvFanSpeed = 3;
                d.speedKmh = Math.round(34 + u * 12f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.hvPowerKw = 3.5f + wave * 3.8f;
                d.instantFuelL100 = 0f;
                d.socPct = 54.0f - u * 0.8f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 26f + wave * 12f;
                break;

            case 5: // MAX EV (amber, battery warmed up)
                d.hvTempMaxC = 19;
                d.dclKw = 24f;
                d.cclKw = -22f;
                d.hvFanSpeed = 1;
                d.speedKmh = Math.round(46 + u * 10f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.hvPowerKw = 13.5f + wave * 4.5f;
                d.instantFuelL100 = 0f;
                d.socPct = 56.5f - u * 1.2f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 52f + wave * 14f;
                break;

            case 6: // OPTIMUM (green thumb, sweet-spot BSFC)
                d.hvTempMaxC = 26;
                d.speedKmh = Math.round(64 + u * 18f);
                d.iceRpm = 1780 + Math.round(wave * 240);
                d.icePowerKw = 15.5f + wave * 5.0f;
                d.hvPowerKw = -1.8f + wave * 2.5f;
                d.instantFuelL100 = 4.3f + wave * 0.6f;
                d.instantFuelLkwh = 0.242f;
                d.socPct = 56.0f + u * 1.2f;
                d.mg1Rpm = 1850; d.mg1TrqNm = -26f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 32f;
                break;

            case 7: // DODAJ -> PUŚĆ! (low ICE load transitioning to high load overtake)
                d.hvTempMaxC = 29;
                if (u < 0.45f) {
                    d.speedKmh = Math.round(76 + u * 10f);
                    d.iceRpm = 1320 + Math.round(wave * 110);
                    d.icePowerKw = 8.4f;
                    d.hvPowerKw = -3.6f;
                    d.instantFuelL100 = 5.4f;
                    d.instantFuelLkwh = 0.305f;
                    d.socPct = 57.5f + u * 0.8f;
                    d.mg1Rpm = 1120; d.mg1TrqNm = -17f;
                    d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 18f;
                } else {
                    float u2 = (u - 0.45f) / 0.55f;
                    d.speedKmh = Math.round(96 + u2 * 18f);
                    d.iceRpm = 2850 + Math.round(u2 * 450);
                    d.icePowerKw = 31.0f + u2 * 8.0f;
                    d.hvPowerKw = 11.0f + u2 * 5.5f;
                    d.instantFuelL100 = 8.6f + u2 * 1.4f;
                    d.instantFuelLkwh = 0.285f;
                    d.socPct = 58.0f - u2 * 1.5f;
                    d.mg1Rpm = 3100; d.mg1TrqNm = -34f;
                    d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 55f;
                }
                break;

            case 8: // REKUPERACJA (max pure electric regen right up to CCL limit)
                d.hvTempMaxC = 32;
                d.hvFanSpeed = 3;
                d.speedKmh = Math.round(92 - u * 34f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.isBraking = true;
                d.isPureRegen = true;
                d.brakeRegenPct = 100;
                d.brakeRegenLoadPct = Math.round(68 + wave * 28f);
                d.hvPowerKw = -(17.5f + wave * 6.5f);
                d.instantFuelL100 = 0f;
                d.socPct = 56.8f + u * 2.4f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = -(52f + wave * 24f);
                break;

            case 9: // HAMUJ LŻEJ (regen limit exceeded -> friction brakes!) -> ODZYSK
                d.hvTempMaxC = 34;
                d.hvFanSpeed = 4;
                if (u < 0.65f) {
                    d.speedKmh = Math.round(58 - u * 30f);
                    d.iceRpm = 0;
                    d.icePowerKw = 0f;
                    d.isBraking = true;
                    d.isPureRegen = false;
                    d.brakeRegenPct = 62;
                    d.brakeRegenLoadPct = 100;
                    d.hvPowerKw = -24.5f;
                    d.socPct = 59.5f + u * 2.0f;
                } else {
                    d.speedKmh = Math.round(38 - (u - 0.65f) * 14f);
                    d.iceRpm = 0;
                    d.icePowerKw = 0f;
                    d.hvPowerKw = -4.2f; // ODZYSK (blue)
                    d.socPct = 61.5f;
                }
                d.instantFuelL100 = 0f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = -48f;
                break;

            case 10: // Hot HV battery (43°C -> DCL/CCL reduced, fan max 6, red HV warning strip!)
                d.hvTempMaxC = 43;
                d.hvIntakeTempC = 28;
                d.dclKw = 16f;
                d.cclKw = -14f;
                d.hvFanSpeed = 6;
                d.speedKmh = Math.round(58 + wave * 8f);
                d.iceRpm = 1680;
                d.icePowerKw = 14.5f;
                d.hvPowerKw = 2.0f;
                d.instantFuelL100 = 4.9f;
                d.instantFuelLkwh = 0.252f;
                d.socPct = 60.5f;
                d.mg1Rpm = 1750; d.mg1TrqNm = -22f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 24f;
                break;

            default: // Engine OVERHEAT ALARM (pulsing red warning!)
                d.hvTempMaxC = 36;
                d.hvFanSpeed = 5;
                d.speedKmh = 84;
                d.iceTempC = HudSlots.iceAlarmTempC + 3;
                d.iceRpm = 2450;
                d.icePowerKw = 22.0f;
                d.hvPowerKw = 2.5f;
                d.instantFuelL100 = 6.8f;
                d.socPct = 58.0f;
                d.mg1Rpm = 2200; d.mg1TrqNm = -24f;
                d.mg2Rpm = 6200; d.mg2TrqNm = 28f;
                break;
        }

        d.egrPct = d.iceRpm >= 100 ? (28f + wave * 18f) : 0f;
        d.iceLoadPct = d.iceRpm >= 100 ? (58f + wave * 20f) : 0f;

        // Keep instantFuelLh & instantBsfcGkwh consistent across ALL phases so η ICE, η System & BSFC work live in Demo!
        if (d.iceRpm < 100) {
            d.instantFuelLh = 0f;
            d.instantFuelLkwh = 0f;
            d.instantBsfcGkwh = 0f;
        } else {
            if (d.instantFuelLh <= 0.01f && d.instantFuelL100 > 0.1f && d.speedKmh >= 3) {
                d.instantFuelLh = (d.instantFuelL100 * d.speedKmh) / 100f;
            }
            if (d.instantFuelLkwh <= 0.05f && d.icePowerKw > 1.0f && d.instantFuelLh > 0.2f) {
                d.instantFuelLkwh = d.instantFuelLh / d.icePowerKw;
            }
            d.instantBsfcGkwh = d.instantFuelLkwh > 0.10f ? (d.instantFuelLkwh * 745f) : 0f;
        }

        d.hvCurrentA = d.hvVoltageV > 10f ? (d.hvPowerKw * 1000f / d.hvVoltageV) : 0f;
        d.avgFuelL100 = 4.4f;
        d.avgFuelLkwh = 0.248f;
        d.tripDistKm = 18.4f + (float) ((now - startMs) / 60000.0);
        d.tripEvDistKm = d.tripDistKm * 0.56f;
        d.tripEvPct = 56;
        d.tripFuelL = d.tripDistKm * d.avgFuelL100 / 100f;
        d.sessionBrakesTotal = 14;
        d.sessionBrakesPure = 12;

        // Realistic 14-block HV battery voltages
        d.batCheckStatus = "Demo · 14 bloków OK (ΔV 0.14 V)";
        d.batMinIdx = 6;
        d.batMaxIdx = 0;
        for (int i = 0; i < 14; i++) {
            float off = (i == 0) ? 0.05f : (i == 6 ? -0.09f : (i == 4 || i == 9 ? -0.05f : ((i % 3) - 1) * 0.015f));
            d.batBlockV[i] = 15.29f + off - d.hvPowerKw * 0.008f;
            d.batBlockMohm[i] = (i == 6) ? 29 : ((i == 4 || i == 9) ? 25 : (19 + (i % 3)));
        }
    }
}
