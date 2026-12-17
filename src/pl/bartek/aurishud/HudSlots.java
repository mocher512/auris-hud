package pl.bartek.aurishud;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persisted user selection for the 4 customizable slots of the compact v4 HUD:
 *   - RPM slot (row 2 right): ICE / MG1 / MG2 / Wheels
 *   - Power/Torque slot (row 4 top-right): Battery kW, Vehicle kW/Nm/KM, ICE/MG1/MG2/Wheels kW/Nm/KM
 *   - Fuel/Trip slot (row 4 mid-right): Instant fuel, Avg L/100, Avg L/kWh, Avg Eta %, EV Time %
 *   - Temp slot (row 4 bot-right): ICE, HV Battery, Intake, Inverter, MG1, MG2, Ambient
 */
public final class HudSlots {
    private static final String PREFS = "hud_slots_v4";

    // RPM sources
    public static final int RPM_ICE = 0;
    public static final int RPM_MG1 = 1;
    public static final int RPM_MG2 = 2;
    public static final int RPM_WHEELS = 3;

    // Power / Torque sources
    public static final int PWR_BAT_KW = 0;
    public static final int PWR_VEH_KW = 1;
    public static final int PWR_VEH_NM = 2;
    public static final int PWR_VEH_HP = 3;
    public static final int PWR_ICE_NM = 4;
    public static final int PWR_ICE_KW = 5;
    public static final int PWR_ICE_HP = 6;
    public static final int PWR_MG1_NM = 7;
    public static final int PWR_MG1_KW = 8;
    public static final int PWR_MG1_HP = 9;
    public static final int PWR_MG2_NM = 10;
    public static final int PWR_MG2_KW = 11;
    public static final int PWR_MG2_HP = 12;
    public static final int PWR_WHL_NM = 13;
    public static final int PWR_WHL_KW = 14;
    public static final int PWR_WHL_HP = 15;

    // Fuel / Trip sources
    public static final int FUEL_INST = 0;
    public static final int FUEL_AVG = 1;
    public static final int FUEL_LKWH = 2;
    public static final int FUEL_ETA = 3;
    public static final int FUEL_EV_TIME = 4;

    // Temperature sources
    public static final int TEMP_ICE = 0;
    public static final int TEMP_BAT = 1;
    public static final int TEMP_INTAKE = 2;
    public static final int TEMP_INV = 3;
    public static final int TEMP_MG1 = 4;
    public static final int TEMP_MG2 = 5;
    public static final int TEMP_AMB = 6;

    // Unified Left-Slot Parameter IDs (any of the 4 left slots can display ANY parameter!)
    //   0..15  = PWR_* (Power / Torque)
    //  20..28  = FUEL_* (Fuel & Trip)
    //  40..47  = TEMP_* (Temperatures)
    //  60..69  = DIAG_* (Diagnostics & Electrical)
    public static final int FUEL_TANK_AVG = 5;
    public static final int FUEL_TANK_L = 6;
    public static final int FUEL_TANK_PCT = 7;
    public static final int FUEL_RANGE_KM = 8;
    public static final int FUEL_BSFC = 9;
    public static final int TEMP_CAT = 7;

    public static final int CAT_PWR = 0;
    public static final int CAT_FUEL = 20;
    public static final int CAT_TEMP = 40;
    public static final int CAT_DIAG = 60;

    public static final int DIAG_IGN = 60;
    public static final int DIAG_AUX12V = 61;
    public static final int DIAG_EGR = 62;
    public static final int DIAG_STFT = 63;
    public static final int DIAG_LTFT = 64;
    public static final int DIAG_LOAD = 65;
    public static final int DIAG_PEDAL = 66;
    public static final int DIAG_HV_AMP = 67;
    public static final int DIAG_HV_VOLT = 68;
    public static final int DIAG_REGEN_PCT = 69;

    /** Unified 4 left-hand slots (default: Vehicle Nm, ICE kW, Avg L/100, ICE Temp). */
    public static final int[] leftSlots = {
        CAT_PWR + PWR_VEH_NM,
        CAT_PWR + PWR_ICE_KW,
        CAT_FUEL + FUEL_AVG,
        CAT_TEMP + TEMP_ICE
    };

    public static int slotCategoryTab(int id) {
        if (id >= CAT_DIAG) return 3;
        if (id >= CAT_TEMP) return 2;
        if (id >= CAT_FUEL) return 1;
        return 0;
    }
    public static volatile int rpmSource = RPM_ICE;
    public static volatile int pwrSource = PWR_BAT_KW;
    public static volatile int pwrSource2 = PWR_VEH_NM;
    public static volatile int fuelSource = FUEL_AVG;
    public static volatile int tempSource = TEMP_ICE;
    public static volatile boolean floatingEnabled = true;
    public static volatile boolean floatingLandscape = false;
    public static volatile boolean oledProtect = false;
    public static volatile boolean demoMode = false;
    /** 0 = PL (klasyczny), 1 = PL+ (DAJ MU / LŻEJ / PUŚĆ!), 2 = EN */
    public static volatile int hudLang = 0;
    public static volatile int iceAlarmTempC = 95;
    public static volatile boolean autoLaunchZlink = true;
    /** 0 = Auto (floating->factory bar, split->custom grip), 1 = Factory bar, 2 = Custom grip (overscan -48) */
    public static volatile int systemBarMode = 0;
    /** Economizer bar overlay toggles (remaining enabled items auto-maximize with fixed non-jumping templates!). */
    public static volatile boolean ecoShowHp = true;
    public static volatile boolean ecoShowFuel = true;
    public static volatile boolean ecoShowEta = true;
    /** Seconds to wait before initiating BT OBD connection on startup (so Android Auto connects first). */
    public static volatile int btStartDelaySec = 15;
    /** Fuel consumption calibration multiplier (0.85..1.20, default 1.00). */
    public static volatile float fuelCalib = 1.00f;
    // Smart A/C (ECU 7C4) control
    public static volatile boolean acEcoEnabled = false;
    public static volatile int acEcoMaxIceTempC = 55;
    public static volatile int acEcoOverrideBlower = 30;
    public static volatile boolean acEcoProtectDefrost = false;
    public static volatile boolean acOverheatEnabled = false;
    public static volatile int acOverheatOnC = 95;
    public static volatile int acOverheatOffC = 88;
    // Persisted "Since last refuel" tracker
    public static volatile double tankDistKm = 0.0;
    public static volatile double tankFuelL = 0.0;
    public static volatile float lastFuelPct = -1f;
    public static volatile long lastRefuelEpochMs = 0L;

    private static volatile boolean loaded = false;

    private HudSlots() {}

    public static void load(Context ctx) {
        if (loaded || ctx == null) return;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        rpmSource = sp.getInt("rpm", RPM_ICE);
        pwrSource = sp.getInt("pwr", PWR_BAT_KW);
        pwrSource2 = sp.getInt("pwr2", PWR_VEH_NM);
        fuelSource = sp.getInt("fuel", FUEL_AVG);
        tempSource = sp.getInt("temp", TEMP_ICE);
        leftSlots[0] = sp.getInt("slot0", CAT_PWR + pwrSource2);
        leftSlots[1] = sp.getInt("slot1", CAT_PWR + pwrSource);
        leftSlots[2] = sp.getInt("slot2", CAT_FUEL + fuelSource);
        leftSlots[3] = sp.getInt("slot3", CAT_TEMP + tempSource);
        floatingEnabled = sp.getBoolean("floating", true);
        floatingLandscape = sp.getBoolean("floating_land", false);
        oledProtect = sp.getBoolean("oled_protect", false);
        demoMode = sp.getBoolean("demo_mode", false);
        hudLang = sp.getInt("hud_lang", 0);
        iceAlarmTempC = sp.getInt("ice_alarm_c", 95);
        autoLaunchZlink = sp.getBoolean("auto_zlink", true);
        systemBarMode = sp.getInt("sys_bar_mode", 0);
        ecoShowHp = sp.getBoolean("eco_show_hp", true);
        ecoShowFuel = sp.getBoolean("eco_show_fuel", true);
        ecoShowEta = sp.getBoolean("eco_show_eta", true);
        btStartDelaySec = sp.getInt("bt_start_delay", 15);
        fuelCalib = sp.getFloat("fuel_calib", 1.00f);
        acEcoEnabled = sp.getBoolean("ac_eco_en", false);
        acEcoMaxIceTempC = sp.getInt("ac_eco_max_c", 55);
        acEcoOverrideBlower = sp.getInt("ac_eco_ovr_blw", 30);
        acEcoProtectDefrost = sp.getBoolean("ac_eco_prot_def", false);
        acOverheatEnabled = sp.getBoolean("ac_oh_en", false);
        acOverheatOnC = sp.getInt("ac_oh_on_c", 95);
        acOverheatOffC = sp.getInt("ac_oh_off_c", 88);
        tankDistKm = Double.longBitsToDouble(sp.getLong("tank_dist_bits", Double.doubleToRawLongBits(0.0)));
        tankFuelL = Double.longBitsToDouble(sp.getLong("tank_fuel_bits", Double.doubleToRawLongBits(0.0)));
        lastFuelPct = sp.getFloat("last_fuel_pct", -1f);
        lastRefuelEpochMs = sp.getLong("last_refuel_ms", 0L);
        loaded = true;
    }

    public static void save(Context ctx) {
        if (ctx == null) return;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit()
            .putInt("rpm", rpmSource)
            .putInt("pwr", pwrSource)
            .putInt("pwr2", pwrSource2)
            .putInt("fuel", fuelSource)
            .putInt("temp", tempSource)
            .putInt("slot0", leftSlots[0])
            .putInt("slot1", leftSlots[1])
            .putInt("slot2", leftSlots[2])
            .putInt("slot3", leftSlots[3])
            .putBoolean("floating", floatingEnabled)
            .putBoolean("floating_land", floatingLandscape)
            .putBoolean("oled_protect", oledProtect)
            .putBoolean("demo_mode", demoMode)
            .putInt("hud_lang", hudLang)
            .putInt("ice_alarm_c", iceAlarmTempC)
            .putBoolean("auto_zlink", autoLaunchZlink)
            .putInt("sys_bar_mode", systemBarMode)
            .putBoolean("eco_show_hp", ecoShowHp)
            .putBoolean("eco_show_fuel", ecoShowFuel)
            .putBoolean("eco_show_eta", ecoShowEta)
            .putInt("bt_start_delay", btStartDelaySec)
            .putFloat("fuel_calib", fuelCalib)
            .putBoolean("ac_eco_en", acEcoEnabled)
            .putInt("ac_eco_max_c", acEcoMaxIceTempC)
            .putInt("ac_eco_ovr_blw", acEcoOverrideBlower)
            .putBoolean("ac_eco_prot_def", acEcoProtectDefrost)
            .putBoolean("ac_oh_en", acOverheatEnabled)
            .putInt("ac_oh_on_c", acOverheatOnC)
            .putInt("ac_oh_off_c", acOverheatOffC)
            .apply();
    }

    public static void saveTank(Context ctx) {
        if (ctx == null) return;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit()
            .putLong("tank_dist_bits", Double.doubleToRawLongBits(tankDistKm))
            .putLong("tank_fuel_bits", Double.doubleToRawLongBits(tankFuelL))
            .putFloat("last_fuel_pct", lastFuelPct)
            .putLong("last_refuel_ms", lastRefuelEpochMs)
            .apply();
    }

    public static void resetTank(Context ctx) {
        tankDistKm = 0.0;
        tankFuelL = 0.0;
        lastRefuelEpochMs = System.currentTimeMillis();
        saveTank(ctx);
    }

    public static String formatLastRefuelDate() {
        if (lastRefuelEpochMs <= 0L) return "";
        return new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.US)
            .format(new java.util.Date(lastRefuelEpochMs));
    }

    // ---- Shared eCVT physics calculations ----
    public static int wheelRpm(ObdData d) {
        if (Math.abs(d.mg2Rpm) > 5) return Math.round(d.mg2Rpm / 8.612f);
        return Math.round(d.speedKmh * 1000f / 60f / 1.99f);
    }

    public static int wheelNm(ObdData d) {
        return Math.round(2.636f * d.mg2TrqNm - 2.6f * d.mg1TrqNm);
    }

    public static float iceNm(ObdData d) {
        if (d.iceRpm < 100) return 0f;
        float psd = -3.6f * d.mg1TrqNm;
        if (Math.abs(psd) > 1f) return psd;
        return (d.icePowerKw * 9549.3f) / Math.max(100, d.iceRpm);
    }

    public static float mg1Kw(ObdData d) {
        // Mechanical/electrical shaft power: + = generating/charging, - = motoring
        return -(d.mg1TrqNm * d.mg1Rpm) / 9549.3f;
    }

    public static float mg2Kw(ObdData d) {
        return (d.mg2TrqNm * d.mg2Rpm) / 9549.3f;
    }

    public static float wheelKw(ObdData d) {
        return (wheelNm(d) * wheelRpm(d)) / 9549.3f;
    }

    public static float avgEtaPct(ObdData d) {
        if (d.avgFuelLkwh > 0.05f) {
            float bsfc = d.avgFuelLkwh * 745f;
            return Math.min(42f, (3600f / (bsfc * 43.0f)) * 100f);
        }
        return HudV3.etaPct(d);
    }

    public static int evTimePct(ObdData d) {
        if (d.tripTotalMs > 1000L) {
            return Math.min(100, (int) Math.round((d.tripEvMs * 100.0) / d.tripTotalMs));
        }
        return d.tripEvPct;
    }

    public static float hp(float kw) {
        return kw * 1.35962f;
    }
}
