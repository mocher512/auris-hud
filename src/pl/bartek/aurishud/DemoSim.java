package pl.bartek.aurishud;

/**
 * Dynamic live driving simulator for Hybrid HUD Demo Mode.
 * Smoothly cycles through all Auris Gen 3 HSD states so every HUD widget and popup
 * (Temperatures, Fuel/Trip, eCVT 5x4 matrix, 14-block HV battery) can be previewed live.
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
        double t = ((now - startMs) / 1000.0) % 36.0; // 36 s smooth cycle (8 phases x 4.5 s)
        int phase = (int) (t / 4.5);
        float u = (float) ((t - phase * 4.5) / 4.5); // 0..1 within phase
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
        d.hvTempMaxC = 31 + (phase >= 4 ? 2 : 0);
        d.invTempC = 44 + (int) (wave * 7);
        d.mg1TempC = 52 + (int) (wave * 6);
        d.mg2TempC = 58 + (int) (wave * 8);
        d.hvFanSpeed = d.hvTempMaxC >= 33 ? 2 : 1;

        d.isBraking = false;
        d.isPureRegen = false;
        d.brakeRegenPct = 100;
        d.brakeRegenLoadPct = 0;
        d.warmupStage = "S4";
        d.iceTempC = 86;
        d.accelPedalPct = 18f;

        switch (phase) {
            case 0: // WARM UP (S1b -> S2)
                d.warmupStage = u < 0.5f ? "S1b" : "S2";
                d.speedKmh = 0;
                d.iceTempC = Math.round(33 + u * 11f);
                d.iceRpm = 1310 + Math.round(wave * 30);
                d.icePowerKw = 3.2f;
                d.hvPowerKw = -2.4f; // charging battery (+2.4 kW displayed)
                d.instantFuelLh = 1.4f;
                d.instantFuelL100 = 0f;
                d.socPct = 53.5f + u * 1.2f;
                d.mg1Rpm = 4720; d.mg1TrqNm = -8f;
                d.mg2Rpm = 0; d.mg2TrqNm = 0f;
                break;
            case 1: // JAZDA EV / GLIDE
                d.speedKmh = Math.round(32 + u * 14f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.hvPowerKw = 3.5f + wave * 4.5f; // discharging (-3.5..-8 kW)
                d.instantFuelL100 = 0f;
                d.instantFuelLh = 0f;
                d.socPct = 61.0f - u * 0.6f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 26f + wave * 14f;
                break;
            case 2: // MAX EV (amber)
                d.speedKmh = Math.round(46 + u * 10f);
                d.iceRpm = 0;
                d.icePowerKw = 0f;
                d.hvPowerKw = 12.2f + wave * 3.0f;
                d.instantFuelL100 = 0f;
                d.socPct = 58.2f - u * 1.0f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 48f + wave * 12f;
                break;
            case 3: // OPTIMUM (green thumb!)
                d.speedKmh = Math.round(64 + u * 18f);
                d.iceRpm = 1780 + Math.round(wave * 240);
                d.icePowerKw = 15.5f + wave * 5.0f;
                d.hvPowerKw = -1.8f + wave * 2.5f;
                d.instantFuelL100 = 4.3f + wave * 0.6f;
                d.instantFuelLkwh = 0.24f;
                d.socPct = 59.0f + u * 0.8f;
                d.mg1Rpm = 1850; d.mg1TrqNm = -26f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 32f;
                break;
            case 4: // + GAZU (low ICE load)
                d.speedKmh = Math.round(78 + u * 8f);
                d.iceRpm = 1320 + Math.round(wave * 110);
                d.icePowerKw = 8.4f + wave * 2.2f;
                d.hvPowerKw = -3.6f;
                d.instantFuelL100 = 5.4f;
                d.instantFuelLkwh = 0.29f;
                d.socPct = 60.2f + u * 0.6f;
                d.mg1Rpm = 1120; d.mg1TrqNm = -17f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 18f;
                break;
            case 5: // - GAZU (high load / overtaking, 3-digit speed!)
                d.speedKmh = Math.round(98 + u * 16f);
                d.iceRpm = 2780 + Math.round(wave * 420);
                d.icePowerKw = 29.0f + wave * 9.0f;
                d.hvPowerKw = 9.5f + wave * 6.0f;
                d.instantFuelL100 = 8.2f + wave * 1.4f;
                d.instantFuelLkwh = 0.28f;
                d.socPct = 57.5f - u * 1.4f;
                d.mg1Rpm = 3100; d.mg1TrqNm = -34f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = 55f;
                break;
            case 6: // REKUPERACJA (green pure regen braking)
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
            default: // HAMUJ LŻEJ (red friction blend -> ODZYSK)
                if (u < 0.65f) {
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
                    d.speedKmh = Math.round(40 - (u - 0.65f) * 14f);
                    d.iceRpm = 0;
                    d.icePowerKw = 0f;
                    d.hvPowerKw = -3.4f; // ODZYSK (blue)
                    d.socPct = 63.5f;
                }
                d.instantFuelL100 = 0f;
                d.mg1Rpm = -Math.round(d.speedKmh * 34f); d.mg1TrqNm = 0f;
                d.mg2Rpm = Math.round(d.speedKmh * 74f); d.mg2TrqNm = -42f;
                break;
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
        d.batCheckStatus = "Demo · 14 bloków OK (ΔV 0.08 V)";
        d.batMinIdx = 6;
        d.batMaxIdx = 1;
        for (int i = 0; i < 14; i++) {
            float base = 15.32f + (i == 1 ? 0.04f : (i == 6 ? -0.04f : ((i % 3) - 1) * 0.015f));
            d.batBlockV[i] = base - d.hvPowerKw * 0.012f;
            d.batBlockMohm[i] = 19 + (i % 4);
        }
    }
}
