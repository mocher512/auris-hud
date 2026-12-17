package pl.bartek.aurishud;

/**
 * Dynamic live driving simulator for Hybrid HUD Demo Mode.
 * Smoothly cycles through all Auris Gen 3 HSD states (including IDLE CHECK and Engine Overheat)
 * so every HUD widget and popup can be previewed live.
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
        double t = ((now - startMs) / 1000.0) % 40.0; // 40 s smooth cycle (10 phases x 4.0 s)
        int phase = (int) (t / 4.0);
        float u = (float) ((t - phase * 4.0) / 4.0); // 0..1 within phase
        float wave = (float) Math.sin(u * Math.PI);

        d.connected = true;
        d.canResponding = true;
        d.reconnecting = false;
        d.isStn = true;
        d.adapterName = "DEMO";
        d.statusText = "Tryb Demo (symulacja)";
        d.refreshHz = 5.0f;
        d.fps = 5.0f;
        d.cclKw = -25f;
        d.hvVoltageV = 214.5f + wave * 6f;
        d.ambTempC = 14;
        d.hvIntakeTempC = 22;
        d.hvTempMaxC = 31 + (phase >= 5 ? 2 : 0);
        d.invTempC = 44 + (int) (wave * 7);
        d.mg1TempC = 52 + (int) (wave * 6);
        d.mg2TempC = 58 + (int) (wave * 8);
        d.hvFanSpeed = d.hvTempMaxC >= 33 ? 2 : 1;
        d.fuelLevelPct = 64f;
        d.aux12vV = 14.1f;
        d.catTempC = 485 + (int) (wave * 60);
        d.egrPct = d.iceRpm >= 100 ? (28f + wave * 18f) : 0f;
        d.stftPct = -1.5f + wave * 3.0f;
        d.ltftPct = 1.8f;
        d.iceLoadPct = d.iceRpm >= 100 ? (58f + wave * 20f) : 0f;

        d.isBraking = false;
        d.isPureRegen = false;
        d.brakeRegenPct = 100;
        d.brakeRegenLoadPct = 0;
        d.warmupStage = "S4";
        d.iceTempC = 86;
        d.accelPedalPct = 18f;
        d.instantFuelLkwh = 0f;

        switch (phase) {
            case 0: // S1a KATALIZATOR -> S1b ROZGRZEWANIE
                boolean s1a = u < 0.5f;
                d.warmupStage = s1a ? "S1a" : "S1b";
                d.speedKmh = 0;
                d.iceTempC = Math.round(30 + u * 9f);
                d.iceRpm = 1310 + Math.round(wave * 30);
                d.icePowerKw = s1a ? 1.8f : 3.4f;
                d.hvPowerKw = s1a ? -0.9f : -2.6f;
                d.instantFuelLh = s1a ? 1.6f : 1.3f;
                d.instantFuelLkwh = s1a ? 0.78f : 0.36f;
                d.instantFuelL100 = 0f;
                d.socPct = 53.5f + u * 1.2f;
                d.mg1Rpm = 4720; d.mg1TrqNm = -8f;
                d.mg2Rpm = 0; d.mg2TrqNm = 0f;
                break;
            case 1: // IDLE CHECK (S3 -> S4)
                d.warmupStage = "S3";
                d.speedKmh = 0;
                d.iceTempC = 71;
                d.iceRpm = 980 + Math.round(wave * 20);
                d.icePowerKw = 1.4f;
                d.hvPowerKw = -0.6f;
                d.instantFuelLh = 0.8f;
                d.instantFuelL100 = 0f;
                d.socPct = 56.0f;
                d.mg1Rpm = 3520; d.mg1TrqNm = -4f;
                d.mg2Rpm = 0; d.mg2TrqNm = 0f;
                break;
            case 2: // JAZDA EV / GLIDE
                d.speedKmh = Math.round(32 + u * 14f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.hvPowerKw = 3.2f + wave * 4.2f;
                d.instantFuelL100 = 0f;
                d.instantFuelLh = 0f;
                d.socPct = 61.0f - u * 0.6f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 26f + wave * 14f;
                break;
            case 3: // MAX EV (amber)
                d.speedKmh = Math.round(46 + u * 10f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.hvPowerKw = 13.5f + wave * 4.5f;
                d.instantFuelL100 = 0f;
                d.socPct = 58.2f - u * 1.0f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 52f + wave * 14f;
                break;
            case 4: // OPTIMUM (green thumb!)
                d.speedKmh = Math.round(64 + u * 18f);
                d.iceRpm = 1780 + Math.round(wave * 240);
                d.icePowerKw = 15.5f + wave * 5.0f;
                d.hvPowerKw = -1.8f + wave * 2.5f;
                d.instantFuelL100 = 4.3f + wave * 0.6f;
                d.instantFuelLkwh = 0.242f;
                d.socPct = 59.0f + u * 0.8f;
                d.mg1Rpm = 1850; d.mg1TrqNm = -26f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 32f;
                break;
            case 5: // DODAJ / DAJ MU (low ICE load)
                d.speedKmh = Math.round(78 + u * 8f);
                d.iceRpm = 1320 + Math.round(wave * 110);
                d.icePowerKw = 8.4f + wave * 2.2f;
                d.hvPowerKw = -3.6f;
                d.instantFuelL100 = 5.4f;
                d.instantFuelLkwh = 0.305f;
                d.socPct = 60.2f + u * 0.6f;
                d.mg1Rpm = 1120; d.mg1TrqNm = -17f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 18f;
                break;
            case 6: // UJMIJ / PUŚĆ! (high load, 3-digit speed)
                d.speedKmh = Math.round(98 + u * 16f);
                d.iceRpm = 2780 + Math.round(wave * 420);
                d.icePowerKw = 29.0f + wave * 9.0f;
                d.hvPowerKw = 9.5f + wave * 6.0f;
                d.instantFuelL100 = 8.2f + wave * 1.4f;
                d.instantFuelLkwh = 0.285f;
                d.socPct = 57.5f - u * 1.4f;
                d.mg1Rpm = 3100; d.mg1TrqNm = -34f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 55f;
                break;
            case 7: // REKUPERACJA (green pure regen braking)
                d.speedKmh = Math.round(76 - u * 34f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.isBraking = true;
                d.isPureRegen = true;
                d.brakeRegenPct = 100;
                d.brakeRegenLoadPct = Math.round(45 + wave * 38f);
                d.hvPowerKw = -(11.0f + wave * 8.5f);
                d.instantFuelL100 = 0f;
                d.socPct = 56.5f + u * 1.8f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = -(35f + wave * 20f);
                break;
            case 8: // HAMUJ LŻEJ -> ODZYSK
                if (u < 0.55f) {
                    d.speedKmh = Math.round(58 - u * 28f);
                    d.iceRpm = 0;
                    d.icePowerKw = 0f;
                    d.isBraking = true;
                    d.isPureRegen = false;
                    d.brakeRegenPct = 72;
                    d.brakeRegenLoadPct = 100;
                    d.hvPowerKw = -18.5f;
                    d.socPct = 62.0f + u * 1.5f;
                } else {
                    d.speedKmh = Math.round(42 - (u - 0.55f) * 14f);
                    d.iceRpm = 0;
                    d.icePowerKw = 0f;
                    d.hvPowerKw = -4.2f; // ODZYSK (blue)
                    d.socPct = 63.5f;
                }
                d.instantFuelL100 = 0f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = -42f;
                break;
            default: // OVERHEAT ALARM (pulsing red warning!)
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
