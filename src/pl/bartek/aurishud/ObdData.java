package pl.bartek.aurishud;

import java.util.ArrayList;
import java.util.List;

public class ObdData {
    // Connection state
    public volatile boolean connected = false;
    public volatile boolean reconnecting = false;
    public volatile String statusText = "Rozłączony";
    public volatile String adapterName = "";
    public volatile String adapterAddress = "";
    public volatile boolean isStn = false;
    public volatile boolean canResponding = false;
    public volatile float fps = 0f;         // Valid OBD PID responses per second
    public volatile float refreshHz = 0f;   // Full telemetry cycles per second

    // Telemetry CSV logging & passive CAN bus sniff
    public volatile boolean loggingEnabled = true;
    public volatile int logRows = 0;
    public volatile String logFileName = "";
    public volatile boolean canSniffBusy = false;
    public volatile int canSniffSecLeft = 0;
    public volatile int canSniffUniqueIds = 0;
    public volatile int canSniffFrames = 0;

    // Speed & Engine (ICE)
    public volatile int speedKmh = 0;
    public volatile int iceRpm = 0;
    public volatile float iceLoadPct = 0f;
    public volatile float accelPedalPct = 0f; // Real accelerator pedal (7E2 2101 byte A, 0..100%)
    public volatile float throttlePct = 0f;   // ICE throttle butterfly position (7E0 0111, 0..100%)
    public volatile float ignTimingDeg = 0f;
    public volatile float mafGs = 0f;
    public volatile float icePowerKw = 0f;
    public volatile int iceTempC = -99;
    public volatile String warmupStage = "--";
    public volatile boolean s3IdleCheckActive = false;
    public volatile int s3IdleCheckSec = 0;
    private long s1aStartMs = 0L;
    private boolean s1aDone = false;
    private boolean s4Reached = false;
    private long s3IdleCheckStartMs = 0L;

    // Electric / HV Battery
    public volatile float hvVoltageV = 0f;
    public volatile float hvCurrentA = 0f;
    public volatile float hvPowerKw = 0f;   // + = discharge (EV drive), - = regeneration
    public volatile float socPct = 0f;
    public volatile float dclKw = 27.0f;    // Discharge (Electric) Power Limit (kW)
    public volatile float cclKw = -25.0f;   // Charge (Regen) Power Limit (kW, negative)

    // Temperatures & Fan
    public volatile int hvTempMinC = -99;
    public volatile int hvTempMaxC = -99;
    public volatile int hvIntakeTempC = -99;
    public volatile int invTempC = -99;
    public volatile int mg1TempC = -99;
    public volatile int mg2TempC = -99;
    public volatile int ambTempC = -99;
    public volatile int hvFanSpeed = 0;     // 0..6 actual
    public volatile int hvFanManual = -2;   // -2 = Smart Auto-Fan (default), -1 = Auto ECU, 0..6 = manual override
    public volatile boolean hvFanTestPulseActive = false;
    public volatile int hvFanTestSecLeft = 0;

    // Motors
    public volatile int mg1Rpm = 0;
    public volatile int mg2Rpm = 0;
    public volatile float mg1TrqNm = 0f;
    public volatile float mg2TrqNm = 0f;

    // Braking (Regen vs Friction) + Session Braking History
    public static class BrakeEvent {
        public final long timeMs;
        public final int startSpeed;
        public final int endSpeed;
        public final int durationTenths;
        public final int avgRegenPct;
        public final boolean pureRegen;

        public BrakeEvent(long timeMs, int startSpeed, int endSpeed, int durationTenths, int avgRegenPct, boolean pureRegen) {
            this.timeMs = timeMs;
            this.startSpeed = startSpeed;
            this.endSpeed = endSpeed;
            this.durationTenths = durationTenths;
            this.avgRegenPct = avgRegenPct;
            this.pureRegen = pureRegen;
        }
    }

    public volatile float brakeRegenTrqNm = 0f;
    public volatile float brakeMastCylTrqNm = 0f;
    public volatile boolean isBraking = false;
    public volatile boolean isPureRegen = false;
    public volatile int brakeRegenPct = 100;
    public volatile int brakeRegenLoadPct = 0; // 0..100% of available regen capacity utilized during pure regen!
    public volatile int sessionBrakesTotal = 0;
    public volatile int sessionBrakesPure = 0;
    private final List<BrakeEvent> brakeHistory = new ArrayList<BrakeEvent>();
    private boolean brkTrackActive = false;
    private long brkStartMs = 0L;
    private long brkLastMs = 0L;
    private int brkStartSpeed = 0;
    private int brkMinSpeed = 0;
    private int brkRegPctSum = 0;
    private int brkRegPctCnt = 0;
    private boolean brkHadFrictionHighSpd = false;
    private int brkSampleCnt = 0;

    // Fuel consumption, Efficiency (BSFC / L/kWh) & Trip
    public volatile float stftPct = 0f;          // Short Term Fuel Trim (0106)
    public volatile float ltftPct = 0f;          // Long Term Fuel Trim (0107)
    public volatile float instantFuelLh = 0f;
    public volatile float instantFuelL100 = 0f;
    public volatile float instantFuelLkwh = 0f;  // L/kWh (sweet spot <= 0.31, good <= 0.35, med <= 0.42)
    public volatile float instantBsfcGkwh = 0f;  // g/kWh (200..280 g/kWh in HA)
    public volatile float avgFuelL100 = 0f;
    public volatile float avgFuelLkwh = 0f;
    public volatile double tripDistKm = 0.0;
    public volatile double tripEvDistKm = 0.0;
    public volatile double tripFuelL = 0.0;
    private double tripIceEnergyKwh = 0.0;
    private double tripIceFuelL = 0.0;
    public volatile long tripTotalMs = 0;
    public volatile long tripEvMs = 0;
    public volatile int tripEvPct = 0;
    public volatile float fuelLevelPct = -1f;    // OBD/7C0 fuel level % (-1 unknown)
    public volatile float fuelLiters = -1f;      // Direct liters from 7C0 2129 (0.5 L steps, -1 unknown)
    // Live CAN cluster telemetry (verified on Auris Gen 3: 0x611 ODO, 0x614 Trip A, 0x615 Trip B, 0x61A Cluster Avg) + 7E0 0131
    public volatile int canOdoKm = -1;
    public volatile float canTripAKm = -1f;
    public volatile float canTripBKm = -1f;
    public volatile float canClusterAvgL100 = -1f;
    public volatile int canClusterRangeKm = -1;
    public volatile int canFuelRaw = -1;       // 0x612 byte 5 (candidate 0..255 fuel %)
    public volatile int canTripTimeMin = -1;   // 0x61C bytes 6..7 (elapsed ignition time in minutes)
    public volatile int ecuDistKm = -1;
    public volatile boolean refuelDetected = false;
    public volatile boolean refuelPending = false;      // waiting for user confirmation before resetting tank stats
    public volatile float refuelOldPct = 0f;
    public volatile float refuelNewPct = 0f;
    public volatile float refuelAddedLiters = 0f;
    public volatile float aux12vV = -1f;         // 12V auxiliary battery voltage (ATRV)
    public volatile int catTempC = -99;          // Catalyst temp Bank 1 Sensor 1 (013C)
    public volatile float egrPct = -1f;          // Commanded EGR % (012C)

    // DTC Diagnostics
    public volatile boolean dtcBusy = false;
    public volatile String dtcStatus = "";
    public final List<String> dtcCodes = new ArrayList<String>();

    // HV Battery 14-block health check (7E2 -> 2181 voltages + 2195 resistances)
    public volatile boolean batCheckBusy = false;
    public volatile String batCheckStatus = "";
    public final float[] batBlockV = new float[14];
    public final int[] batBlockMohm = new int[14];
    public volatile float batDeltaV = 0f;
    public volatile int batMinIdx = -1;
    public volatile int batMaxIdx = -1;

    // Comfort / Customization / A/C probe result
    public volatile boolean customBusy = false;
    public volatile String customResult = "";
    public volatile int revSingleBeep = -1;  // 7C0 21AC: -1 unknown, 0 continuous (stock), 1 single beep
    public volatile int seatBeltBeep = -1;   // 7C0 21A7: -1 unknown, 0 off, 1 on (stock)
    public volatile int meterLaneFlashRaw = -1; // 7C0 21AF raw byte (-1 unknown, -2 unsupported)
    public volatile int meterFlashVol = -1;     // 7C0 21B0 bits 0..1 (0=Med, 1=Small, 2=Large)
    public volatile String comfortStatus = "";

    // Main Body ECU (750/40, verified from Toyota Techstream EU v18 JBUnity_P4.ddb)
    // -1 = unknown / not read yet, -2 = not supported by this ECU, 0 = OFF, 1 = ON (or enum value)
    public volatile int bodyPwUpRemote = -1;     // 2113 bit 2 (0x20): P/W Up W/ Transmit (domykanie szyb z pilota)
    public volatile int bodyPwDownRemote = -1;   // 2113 bit 3 (0x10): P/W Down W/ Transmit (otwieranie szyb z pilota)
    public volatile int bodyPwUpKey = -1;        // 2113 bit 0 (0x80): Door Key P/W Up
    public volatile int bodyPwDownKey = -1;      // 2113 bit 1 (0x40): Door Key P/W Down
    public volatile int bodyAutoLockSpd = -1;    // 2111 byte 1 bit 0 (0x80): Auto Lock (od prędkości)
    public volatile int bodyAutoLockShift = -1;  // 2111 byte 1 bit 1 (0x40): Auto Lock/Shift (po wyjściu z P)
    public volatile int bodyAutoUnlockShift = -1;// 2111 byte 1 bit 2 (0x20): Auto Unlock/Shift (po wrzuceniu P)
    public volatile int bodyHazardAns = -1;      // 2114 byte 0 bit 4 (0x08): Hazard Answer Back (awaryjne z pilota)
    public volatile int bodyWirelessBuzz = -1;   // 2114 byte 0 bit 5 (0x04): Wireless Buzzer Resp
    public volatile int bodyWirelessAutoLock = -1;// 2114 byte 1 bit 5 (0x04): Wireless Auto Lock
    public volatile int bodyLaneFlash = -1;      // 2119 byte 2 bits 0..3 (0xF0): 0=OFF, 8=3x, 9=5x, 10=7x
    public volatile int bodyLightTime = -1;      // 2112 byte 0 bits 0..1 (0xC0): 1=7.5s, 0=15s, 2=30s
    public volatile int bodyAutoFoldMirror = -1; // 215F byte 2 bits 0..1 (0xC0): 1=ACC, 2=Door Lock, 3=OFF
    public volatile int bodyLane86Raw = -1;      // 750/40 2186 (Bodysub_P3.ddb: Lane CHG Flash CNT)
    public volatile String bodyStatus = "";
    public volatile String driveStatus = "";     // Inline status for ESP/VSC OFF & Maintenance Mode

    // Smart A/C (ECU 7C4) live status
    public volatile int acBlowerLevel = -1;      // 213C: 0..31 (-1 unknown)
    public volatile int acOutletMode = -1;       // 2143: 0x05=DEF, 0x09=foot+def, 0x11=foot, 0x25=face+foot, 0x2F=face
    public volatile int acSetTempRaw = -1;       // 2129: 0x00=LO, 0x1E=HI, 0x0D=22.0°C (15.5 + raw*0.5)
    public volatile int acIntakeMode = -1;       // 2144: 0x07=fresh, 0x13=recirc
    public volatile int acCompRaw = -1;          // 2149: >0 when A/C compressor active
    public volatile boolean acLiveMonitorActive = false; // true while OPCJE -> AUTO tab is visible
    public volatile boolean acEcoPaused = false;
    public volatile boolean acOverheatActive = false;
    public volatile String acStatus = "";

    /**
     * Full Toyota Gen 3 HSD warm-up stage state machine (S1a -> S1b -> S2 -> S3 -> S4).
     */
    public synchronized void updateWarmupStage() {
        if (iceTempC <= -90) {
            warmupStage = "--";
            return;
        }
        long now = System.currentTimeMillis();

        // Once S4 is reached, stay in S4 as long as coolant >= 60 C
        if (s4Reached) {
            if (iceTempC >= 60) {
                warmupStage = "S4";
                s3IdleCheckStartMs = 0L;
                s3IdleCheckActive = false;
                s3IdleCheckSec = 0;
                return;
            } else {
                s4Reached = false;
            }
        }

        if (iceTempC < 40) {
            s3IdleCheckStartMs = 0L;
            s3IdleCheckActive = false;
            s3IdleCheckSec = 0;
            if (iceRpm > 700 && s1aStartMs == 0L) {
                s1aStartMs = now;
            }
            // S1a: catalyst warm-up (~55s or retarded ignition < 5 deg)
            if (!s1aDone) {
                if (s1aStartMs > 0L && (now - s1aStartMs > 55000L) && ignTimingDeg >= 5f) {
                    s1aDone = true;
                } else {
                    warmupStage = "S1a";
                    return;
                }
            }
            warmupStage = "S1b";
        } else if (iceTempC < 70) {
            s1aDone = true;
            s3IdleCheckStartMs = 0L;
            s3IdleCheckActive = false;
            s3IdleCheckSec = 0;
            warmupStage = "S2";
        } else {
            // iceTempC >= 70 C: S3 until true Toyota Gen 3 Idle Check completes!
            // Real ECU Idle Check fingerprint verified in Auris logs (both standstill AND coasting 30-55 km/h):
            // rpm ~950-1150 (850..1250), ign ~6-12 deg (5.5..12.5), load < 60%, iceKw < 3.8, hvKw > -5.5 (allows coasting regen), speed <= 55
            s1aDone = true;
            boolean isIdleCheckNow = (iceRpm >= 850 && iceRpm <= 1250
                && speedKmh <= 55 && accelPedalPct < 6f
                && iceLoadPct < 60f && icePowerKw < 3.8f && hvPowerKw > -5.5f
                && ignTimingDeg >= 5.5f && ignTimingDeg <= 12.5f);
            if (isIdleCheckNow) {
                if (s3IdleCheckStartMs == 0L) s3IdleCheckStartMs = now;
                s3IdleCheckActive = true;
                s3IdleCheckSec = (int) ((now - s3IdleCheckStartMs) / 1000L);
                warmupStage = "S3";
            } else if (iceRpm < 100 && speedKmh <= 55) {
                if (s3IdleCheckStartMs > 0L && (now - s3IdleCheckStartMs) >= 5000L) {
                    s4Reached = true;
                    warmupStage = "S4";
                } else {
                    // Rolled to a stop / coasted with ICE already off (0 -> 0 RPM): Idle Check did NOT run yet -> stay S3!
                    warmupStage = "S3";
                }
                s3IdleCheckStartMs = 0L;
                s3IdleCheckActive = false;
                s3IdleCheckSec = 0;
            } else {
                // Interrupted by throttle / speed / forced battery charging -> reset Idle Check timer
                s3IdleCheckStartMs = 0L;
                s3IdleCheckActive = false;
                s3IdleCheckSec = 0;
                warmupStage = "S3";
            }
        }
    }

    /**
     * Updates real mechanical ICE kW (from MG1 planetary torque when available) and live L/kWh & BSFC.
     */
    public synchronized void updateIceEfficiency() {
        if (iceRpm < 100) {
            icePowerKw = 0f;
            instantFuelLh = 0f;
            instantFuelL100 = 0f;
            instantFuelLkwh = 0f;
            instantBsfcGkwh = 0f;
            return;
        }
        // Toyota Gen 3 PSD planetary ratio: ICE_torque = -3.6 * MG1_torque
        float psdIceTrq = -3.6f * mg1TrqNm;
        float mechKw = (psdIceTrq * iceRpm) / 9549.3f;
        if (mechKw >= 0.8f && mechKw <= 80f) {
            icePowerKw = mechKw;
        } else {
            // Fallback during initial frames before 2161 arrives
            icePowerKw = Math.min(73f, mafGs * 0.88f);
        }

        // Filter fuel-cut deceleration transients (maf < 1.5 g/s or fuel < 0.35 L/h) so L/kWh never shows false <0.18 spikes
        if (icePowerKw >= 2.5f && mafGs >= 1.5f && instantFuelLh >= 0.35f) {
            float lkwh = instantFuelLh / icePowerKw;
            if (lkwh >= 0.20f && lkwh <= 2.5f) {
                instantFuelLkwh = lkwh;
                instantBsfcGkwh = lkwh * 745.0f;
            } else {
                instantFuelLkwh = 0f;
                instantBsfcGkwh = 0f;
            }
        } else {
            instantFuelLkwh = 0f;
            instantBsfcGkwh = 0f;
        }
    }

    public synchronized void updateBraking() {
        long now = System.currentTimeMillis();
        // Verified from real Auris TS logs: both brk_reg_trq and brk_mcyl_trq are NEGATIVE when braking (0 when released).
        // Sanity check: ignore out-of-range values (>50 Nm or <-1500 Nm) and stopped vehicle (speed == 0).
        if (speedKmh == 0 || brakeMastCylTrqNm < -1500f || brakeMastCylTrqNm > 50f
                || brakeRegenTrqNm < -1500f || brakeRegenTrqNm > 50f) {
            isBraking = false;
            isPureRegen = false;
            brakeRegenPct = 100;
            brakeRegenLoadPct = 0;
            finishBrakeEventIfDue(now, true);
            return;
        }
        float regen = brakeRegenTrqNm < 0f ? -brakeRegenTrqNm : 0f;
        float demand = brakeMastCylTrqNm < 0f ? -brakeMastCylTrqNm : 0f;

        // Require actual brake pedal demand (>= 10 Nm) so ICE charging never falsely triggers braking regen!
        if (demand < 10f) {
            isBraking = false;
            isPureRegen = false;
            brakeRegenPct = 100;
            brakeRegenLoadPct = 0;
            finishBrakeEventIfDue(now, false);
            return;
        }

        isBraking = true;
        // Progressive regen capacity utilization (0..100%): combine live HV regen power vs CCL limit
        // AND MG2 regen torque vs ~220 Nm max regen torque (works smoothly at both high and low speeds!)
        float cclAbs = Math.max(8f, Math.abs(cclKw));
        float pwrRegenKw = hvPowerKw < 0f ? -hvPowerKw : 0f;
        float loadByPwr = pwrRegenKw / cclAbs;
        float loadByTrq = regen / 220f;
        brakeRegenLoadPct = Math.max(5, Math.min(100, Math.round(Math.max(loadByPwr, loadByTrq) * 100f)));

        float total = Math.max(regen, demand);
        float friction = Math.max(0f, demand - regen);
        if (friction <= 12f || regen >= demand * 0.92f) {
            isPureRegen = true;
            brakeRegenPct = 100;
        } else {
            isPureRegen = false;
            brakeRegenLoadPct = 100;
            brakeRegenPct = Math.max(0, Math.min(100, Math.round((regen / total) * 100f)));
        }

        // Track braking event for History dialog
        if (!brkTrackActive) {
            brkTrackActive = true;
            brkStartMs = now;
            brkStartSpeed = speedKmh;
            brkMinSpeed = speedKmh;
            brkRegPctSum = 0;
            brkRegPctCnt = 0;
            brkHadFrictionHighSpd = false;
            brkSampleCnt = 0;
        }
        brkLastMs = now;
        brkSampleCnt++;
        if (speedKmh < brkMinSpeed) brkMinSpeed = speedKmh;
        // Evaluate regen quality above 10 km/h (below ~10 km/h Toyota always blends hydraulic friction to stop)
        if (speedKmh >= 10) {
            brkRegPctSum += brakeRegenPct;
            brkRegPctCnt++;
            if (!isPureRegen) brkHadFrictionHighSpd = true;
        }
    }

    private void finishBrakeEventIfDue(long now, boolean stopped) {
        if (!brkTrackActive) return;
        if (!stopped && (now - brkLastMs) < 1200L) return;
        brkTrackActive = false;
        if (brkSampleCnt < 2 && (brkStartSpeed - brkMinSpeed) < 3) return;
        int endSpd = stopped ? 0 : brkMinSpeed;
        int durTenths = (int) Math.max(1L, Math.round((brkLastMs - brkStartMs) / 100.0));
        int avgReg = brkRegPctCnt > 0 ? Math.round((float) brkRegPctSum / brkRegPctCnt) : 100;
        boolean pure = !brkHadFrictionHighSpd && avgReg >= 95;
        sessionBrakesTotal++;
        if (pure) sessionBrakesPure++;
        brakeHistory.add(0, new BrakeEvent(brkStartMs, brkStartSpeed, endSpd, durTenths, avgReg, pure));
        while (brakeHistory.size() > 15) {
            brakeHistory.remove(brakeHistory.size() - 1);
        }
    }

    public synchronized List<BrakeEvent> getBrakeHistoryCopy() {
        return new ArrayList<BrakeEvent>(brakeHistory);
    }

    public synchronized void resetTrip() {
        tripDistKm = 0.0;
        tripEvDistKm = 0.0;
        tripFuelL = 0.0;
        tripIceEnergyKwh = 0.0;
        tripIceFuelL = 0.0;
        tripTotalMs = 0L;
        tripEvMs = 0L;
        tripEvPct = 0;
        avgFuelL100 = 0f;
        avgFuelLkwh = 0f;
        sessionBrakesTotal = 0;
        sessionBrakesPure = 0;
        brakeHistory.clear();
        brkTrackActive = false;
    }

    public synchronized void updateTrip(long dtMs) {
        if (dtMs <= 0 || dtMs > 5000) return;
        double dtHours = dtMs / 3600000.0;
        double dKm = speedKmh * dtHours;
        double dFuel = instantFuelLh * HudSlots.fuelCalib * dtHours;
        tripDistKm += dKm;
        tripFuelL += dFuel;
        if (!HudSlots.demoMode) {
            HudSlots.tankDistKm += dKm;
            HudSlots.tankFuelL += dFuel;
        }
        if (iceRpm >= 100 && icePowerKw >= 2.5f && instantFuelLh >= 0.35f) {
            tripIceEnergyKwh += icePowerKw * dtHours;
            tripIceFuelL += dFuel;
            if (tripIceEnergyKwh > 0.01) {
                avgFuelLkwh = (float) (tripIceFuelL / tripIceEnergyKwh);
            }
        }
        if (speedKmh > 0) {
            tripTotalMs += dtMs;
            if (iceRpm < 100) {
                tripEvMs += dtMs;
                tripEvDistKm += dKm;
            }
            tripEvPct = tripDistKm > 0.001
                ? Math.min(100, (int) Math.round((tripEvDistKm / tripDistKm) * 100.0))
                : 0;
        }
        if (tripDistKm > 0.05) {
            avgFuelL100 = (float) ((tripFuelL / tripDistKm) * 100.0);
        }
    }

    public synchronized void setDtcList(List<String> list, String status) {
        dtcCodes.clear();
        if (list != null) dtcCodes.addAll(list);
        dtcStatus = status;
        dtcBusy = false;
    }

    public synchronized List<String> getDtcCopy() {
        return new ArrayList<String>(dtcCodes);
    }
}
