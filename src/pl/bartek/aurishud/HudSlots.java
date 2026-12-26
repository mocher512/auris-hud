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
    // Live Efficiency (η%) parameters — live in CAT_PWR (0..19) so they sit right in the NAPĘD matrix!
    public static final int PWR_ETA_SYS  = 16; // Whole-drivetrain η% (fuel + HV -> wheels)
    public static final int PWR_ETA_ICE  = 17; // Pure ICE thermal η% (fuel -> ICE crankshaft)
    public static final int PWR_ETA_EV   = 18; // Pure EV electric-path η% (HV battery -> wheels)
    public static final int PWR_ETA_AUTO = 19; // Smart Auto η% (ICE / EV / Regen)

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
    public static final int DIAG_THROTTLE = 70;

    /** Unified 4 left-hand slots (default: Wheel Nm, ICE kW, Avg L/100, ICE Temp). */
    public static final int[] leftSlots = {
        CAT_PWR + PWR_WHL_NM,
        CAT_PWR + PWR_ICE_KW,
        CAT_FUEL + FUEL_AVG,
        CAT_TEMP + TEMP_ICE
    };
    /** Unified 3 economizer bar slots (-1 = disabled; ANY parameter ID allowed, auto-maximizes remaining!). */
    public static final int[] ecoSlots = {
        CAT_PWR + PWR_VEH_HP,
        CAT_FUEL + FUEL_INST,
        CAT_PWR + PWR_ETA_AUTO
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
    public static volatile boolean floatingHideButtons = false;
    /** Floating overlay startup profile: 0 = remember last, 1 = always Profile A, 2 = always Profile B. */
    public static volatile int floatStartMode = 0;
    public static volatile boolean oledProtect = false;
    /** false = Bottom (portrait) / Left (landscape); true = Top (portrait) / Right (landscape). */
    public static volatile boolean buttonsAltSide = false;
    public static volatile boolean demoMode = false;
    /** 0 = PL (klasyczny), 1 = PL+ (DAJ MU / LŻEJ / PUŚĆ!), 2 = EN, 3 = EN+ (SEND IT / EASY / BACK OFF!) */
    public static volatile int hudLang = 0;

    public static boolean isEn() {
        return hudLang >= 2;
    }
    public static volatile int iceAlarmTempC = 95;
    public static volatile boolean autoLaunchZlink = true;
    /** true = auto brightness memory from headlights/slider; false = fixed manual Day/Night brightness below. */
    public static volatile boolean radioAutoBrightMem = true;
    public static volatile int radioBrightDay = 255;
    public static volatile int radioBrightNight = 75;
    /** 0 = Auto (floating->factory bar, split->custom grip), 1 = Factory bar, 2 = Custom grip (overscan -48) */
    public static volatile int systemBarMode = 0;
    /** Economizer bar overlay toggles (remaining enabled items auto-maximize with fixed non-jumping templates!). */
    public static volatile boolean ecoShowHp = true;
    public static volatile boolean ecoShowFuel = true;
    public static volatile boolean ecoShowEta = true;
    /** Seconds to wait before initiating BT OBD connection on startup (so Android Auto connects first). */
    public static volatile int btStartDelaySec = 15;
    /** Auto BT stack (gocsdk_8800) restart interval in seconds when ELM stays silent (0=off, 15..600, step 5s, default 60s). */
    public static volatile int btResetCooldownSec = 60;
    /** Fuel consumption calibration multiplier (0.85..1.20, default 1.00). */
    public static volatile float fuelCalib = 1.00f;
    /** Fuel tank capacity in liters (30..70 L, default 45 L for Auris/Prius Gen 3). */
    public static volatile int tankCapL = 45;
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
    public static volatile double tankGapKm = 0.0;
    public static volatile float lastFuelPct = -1f;
    public static volatile float lastCanTripBKm = -1f;
    public static volatile int lastEcuDistKm = -1;
    public static volatile long lastRefuelEpochMs = 0L;
    // Persisted HV Battery SOH & test history (semicolon-separated recent entries)
    public static volatile float savedPassiveCapAh = 0f;
    public static volatile float savedPassiveSohPct = 0f;
    public static volatile String batTestHistory = "";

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
        floatStartMode = sp.getInt("float_start_mode", 0);
        oledProtect = sp.getBoolean("oled_protect", false);
        buttonsAltSide = sp.getBoolean("btns_alt_side", false);
        demoMode = sp.getBoolean("demo_mode", false);
        hudLang = sp.getInt("hud_lang", 0);
        iceAlarmTempC = sp.getInt("ice_alarm_c", 95);
        autoLaunchZlink = sp.getBoolean("auto_zlink", true);
        radioAutoBrightMem = sp.getBoolean("radio_auto_bright", true);
        radioBrightDay = Math.max(60, Math.min(255, sp.getInt("radio_bright_day", 255)));
        radioBrightNight = Math.max(60, Math.min(255, sp.getInt("radio_bright_night", 75)));
        systemBarMode = sp.getInt("sys_bar_mode", 0);
        ecoShowHp = sp.getBoolean("eco_show_hp", true);
        ecoShowFuel = sp.getBoolean("eco_show_fuel", true);
        ecoShowEta = sp.getBoolean("eco_show_eta", true);
        ecoSlots[0] = sp.getInt("eco_slot0", ecoShowHp ? (CAT_PWR + PWR_VEH_HP) : -1);
        ecoSlots[1] = sp.getInt("eco_slot1", ecoShowFuel ? (CAT_FUEL + FUEL_INST) : -1);
        ecoSlots[2] = sp.getInt("eco_slot2", ecoShowEta ? (CAT_PWR + PWR_ETA_AUTO) : -1);
        btStartDelaySec = sp.getInt("bt_start_delay", 15);
        if (!sp.getBoolean("bt_delay_v2", false) && btStartDelaySec == 5) {
            // Migrate old 5s default to 15s (K2401 gocsdk_8800 + AA/HFP needs 12-15s to initialize)
            btStartDelaySec = 15;
            sp.edit().putInt("bt_start_delay", 15).putBoolean("bt_delay_v2", true).apply();
        }
        if (sp.contains("bt_reset_sec")) {
            btResetCooldownSec = Math.max(0, Math.min(600, sp.getInt("bt_reset_sec", 60)));
        } else {
            btResetCooldownSec = Math.max(0, Math.min(600, sp.getInt("bt_reset_min", 1) * 60));
        }
        fuelCalib = sp.getFloat("fuel_calib", 1.00f);
        tankCapL = Math.max(30, Math.min(70, sp.getInt("tank_cap_l", 45)));
        acEcoEnabled = sp.getBoolean("ac_eco_en", false);
        acEcoMaxIceTempC = sp.getInt("ac_eco_max_c", 55);
        acEcoOverrideBlower = sp.getInt("ac_eco_ovr_blw", 30);
        acEcoProtectDefrost = sp.getBoolean("ac_eco_prot_def", false);
        acOverheatEnabled = sp.getBoolean("ac_oh_en", false);
        acOverheatOnC = sp.getInt("ac_oh_on_c", 95);
        acOverheatOffC = sp.getInt("ac_oh_off_c", 88);
        tankDistKm = Double.longBitsToDouble(sp.getLong("tank_dist_bits", Double.doubleToRawLongBits(0.0)));
        tankFuelL = Double.longBitsToDouble(sp.getLong("tank_fuel_bits", Double.doubleToRawLongBits(0.0)));
        tankGapKm = Double.longBitsToDouble(sp.getLong("tank_gap_bits", Double.doubleToRawLongBits(0.0)));
        lastFuelPct = sp.getFloat("last_fuel_pct", -1f);
        lastCanTripBKm = sp.getFloat("last_can_tripb", -1f);
        lastEcuDistKm = sp.getInt("last_ecu_dist", -1);
        lastRefuelEpochMs = sp.getLong("last_refuel_ms", 0L);
        savedPassiveCapAh = sp.getFloat("bat_pass_ah", 0f);
        savedPassiveSohPct = sp.getFloat("bat_pass_soh", 0f);
        batTestHistory = sp.getString("bat_test_hist", "");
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
            .putInt("float_start_mode", floatStartMode)
            .putBoolean("oled_protect", oledProtect)
            .putBoolean("btns_alt_side", buttonsAltSide)
            .putBoolean("demo_mode", demoMode)
            .putInt("hud_lang", hudLang)
            .putInt("ice_alarm_c", iceAlarmTempC)
            .putBoolean("auto_zlink", autoLaunchZlink)
            .putBoolean("radio_auto_bright", radioAutoBrightMem)
            .putInt("radio_bright_day", radioBrightDay)
            .putInt("radio_bright_night", radioBrightNight)
            .putInt("sys_bar_mode", systemBarMode)
            .putBoolean("eco_show_hp", ecoShowHp)
            .putBoolean("eco_show_fuel", ecoShowFuel)
            .putBoolean("eco_show_eta", ecoShowEta)
            .putInt("eco_slot0", ecoSlots[0])
            .putInt("eco_slot1", ecoSlots[1])
            .putInt("eco_slot2", ecoSlots[2])
            .putInt("bt_start_delay", btStartDelaySec)
            .putInt("bt_reset_sec", btResetCooldownSec)
            .putFloat("fuel_calib", fuelCalib)
            .putInt("tank_cap_l", tankCapL)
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
            .putLong("tank_gap_bits", Double.doubleToRawLongBits(tankGapKm))
            .putFloat("last_fuel_pct", lastFuelPct)
            .putFloat("last_can_tripb", lastCanTripBKm)
            .putInt("last_ecu_dist", lastEcuDistKm)
            .putLong("last_refuel_ms", lastRefuelEpochMs)
            .apply();
    }

    public static void resetTank(Context ctx) {
        tankDistKm = 0.0;
        tankFuelL = 0.0;
        tankGapKm = 0.0;
        if (ObdService.DATA.canTripBKm >= 0f) lastCanTripBKm = ObdService.DATA.canTripBKm;
        if (ObdService.DATA.ecuDistKm >= 0) lastEcuDistKm = ObdService.DATA.ecuDistKm;
        lastRefuelEpochMs = System.currentTimeMillis();
        saveTank(ctx);
    }

    public static void addBatTestHistory(Context ctx, String entry) {
        if (entry == null || entry.isEmpty()) return;
        String cur = batTestHistory == null ? "" : batTestHistory;
        String[] parts = cur.isEmpty() ? new String[0] : cur.split(";");
        StringBuilder sb = new StringBuilder(entry);
        int keep = Math.min(4, parts.length);
        for (int i = 0; i < keep; i++) {
            if (!parts[i].isEmpty()) sb.append(";").append(parts[i]);
        }
        batTestHistory = sb.toString();
        if (ctx != null) {
            ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("bat_test_hist", batTestHistory)
                .putFloat("bat_pass_ah", savedPassiveCapAh)
                .putFloat("bat_pass_soh", savedPassiveSohPct)
                .apply();
        }
    }

    public static void savePassiveBatSoh(Context ctx, float capAh, float sohPct) {
        savedPassiveCapAh = capAh;
        savedPassiveSohPct = sohPct;
        if (ctx != null) {
            ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putFloat("bat_pass_ah", savedPassiveCapAh)
                .putFloat("bat_pass_soh", savedPassiveSohPct)
                .apply();
        }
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
        // Unified mechanical sign convention (same as MG2): + = motoring (adding torque/power), - = generating (absorbing power from ICE shaft)
        return (d.mg1TrqNm * d.mg1Rpm) / 9549.3f;
    }

    public static float mg2Kw(ObdData d) {
        return (d.mg2TrqNm * d.mg2Rpm) / 9549.3f;
    }

    public static float wheelKw(ObdData d) {
        return (wheelNm(d) * wheelRpm(d)) / 9549.3f;
    }

    /** Total drivetrain input power (ICE crankshaft + HV battery discharge/charge). */
    public static float sysKw(ObdData d) {
        return d.icePowerKw + d.hvPowerKw;
    }

    /** Live pure ICE thermal efficiency (%) from BSFC (fuel -> crankshaft). 0 when ICE is off/coasting. */
    public static int etaIceLivePct(ObdData d) {
        if (d.iceRpm < 100 || d.icePowerKw < 1.2f) return 0;
        if (d.instantBsfcGkwh > 120f) {
            return Math.max(10, Math.min(42, Math.round((3600f / (d.instantBsfcGkwh * 43.0f)) * 100f)));
        }
        if (d.instantFuelLh > 0.25f) {
            float fuelKw = d.instantFuelLh * 8.89f;
            return Math.max(10, Math.min(42, Math.round((d.icePowerKw / fuelKw) * 100f)));
        }
        return 0;
    }

    /** Live EV electric-path efficiency (%) = wheelKw / hvPowerKw (includes inverter, MG2, eCVT & A/C/12V draw). */
    public static int etaEvLivePct(ObdData d) {
        if (d.iceRpm >= 100 || d.speedKmh < 3 || d.hvPowerKw < 1.0f) return 0;
        float wKw = wheelKw(d);
        if (wKw <= 0.3f) return 0;
        return Math.max(25, Math.min(96, Math.round((wKw / d.hvPowerKw) * 100f)));
    }

    /** Live whole-drivetrain efficiency (%) from fuel + battery to wheels (or wheels+charge when charging HV). */
    public static int etaSysLivePct(ObdData d) {
        if (d.speedKmh < 3 && d.iceRpm < 100) return 0;
        if (d.iceRpm < 100) return etaEvLivePct(d);
        float fuelKw = d.instantFuelLh * 8.89f;
        if (fuelKw < 2.0f) return 0;
        float wKw = Math.max(0f, wheelKw(d));
        float inKw = fuelKw + Math.max(0f, d.hvPowerKw);
        float outKw = wKw + Math.max(0f, -d.hvPowerKw) * 0.90f;
        if (inKw < 2.0f || outKw < 0.5f) return 0;
        return Math.max(8, Math.min(45, Math.round((outKw / inKw) * 100f)));
    }

    public static String shortLabel(int id) {
        boolean en = isEn();
        if (id < 0) return en ? "OFF" : "WYŁ";
        switch (id) {
            case CAT_PWR + PWR_BAT_KW:  return en ? "Battery kW" : "Bateria kW";
            case CAT_PWR + PWR_VEH_KW:  return en ? "System kW" : "Układ kW";
            case CAT_PWR + PWR_VEH_NM:  return en ? "Wheels Nm" : "Koła Nm";
            case CAT_PWR + PWR_VEH_HP:  return en ? "System HP" : "Układ KM";
            case CAT_PWR + PWR_ICE_NM:  return "ICE Nm";
            case CAT_PWR + PWR_ICE_KW:  return "ICE kW";
            case CAT_PWR + PWR_ICE_HP:  return en ? "ICE HP" : "ICE KM";
            case CAT_PWR + PWR_MG1_NM:  return "MG1 Nm";
            case CAT_PWR + PWR_MG1_KW:  return "MG1 kW";
            case CAT_PWR + PWR_MG1_HP:  return en ? "MG1 HP" : "MG1 KM";
            case CAT_PWR + PWR_MG2_NM:  return "MG2 Nm";
            case CAT_PWR + PWR_MG2_KW:  return "MG2 kW";
            case CAT_PWR + PWR_MG2_HP:  return en ? "MG2 HP" : "MG2 KM";
            case CAT_PWR + PWR_WHL_NM:  return en ? "Wheels Nm" : "Koła Nm";
            case CAT_PWR + PWR_WHL_KW:  return en ? "Wheels kW" : "Koła kW";
            case CAT_PWR + PWR_WHL_HP:  return en ? "Wheels HP" : "Koła KM";
            case CAT_PWR + PWR_ETA_SYS: return en ? "η System" : "η Układu";
            case CAT_PWR + PWR_ETA_ICE: return en ? "η Engine" : "η Silnika";
            case CAT_PWR + PWR_ETA_EV:  return "η EV";
            case CAT_PWR + PWR_ETA_AUTO:return "η Auto";
            case CAT_FUEL + FUEL_INST:    return en ? "Inst. Fuel" : "Spal. chw.";
            case CAT_FUEL + FUEL_AVG:     return en ? "Trip Avg" : "Śr. trasy";
            case CAT_FUEL + FUEL_TANK_AVG:return en ? "Tank Avg" : "Śr. z baku";
            case CAT_FUEL + FUEL_TANK_L:  return en ? "Tank (L)" : "Bak (L)";
            case CAT_FUEL + FUEL_TANK_PCT:return en ? "Tank (%)" : "Bak (%)";
            case CAT_FUEL + FUEL_RANGE_KM:return en ? "Range km" : "Zasięg km";
            case CAT_FUEL + FUEL_BSFC:    return "BSFC";
            case CAT_FUEL + FUEL_ETA:     return en ? "Avg η%" : "Śr. η%";
            case CAT_FUEL + FUEL_EV_TIME: return en ? "EV Time%" : "Czas EV%";
            case CAT_TEMP + TEMP_ICE:     return en ? "ICE Temp" : "Temp. ICE";
            case CAT_TEMP + TEMP_BAT:     return en ? "HV Temp" : "Temp. HV";
            case CAT_TEMP + TEMP_INTAKE:  return en ? "Cabin °C" : "Kabina °C";
            case CAT_TEMP + TEMP_INV:     return en ? "Inverter" : "Inwerter";
            case CAT_TEMP + TEMP_MG1:     return "MG1 °C";
            case CAT_TEMP + TEMP_MG2:     return "MG2 °C";
            case CAT_TEMP + TEMP_AMB:     return en ? "Ambient" : "Zewn. °C";
            case CAT_TEMP + TEMP_CAT:     return en ? "Catalyst" : "Kataliz.";
            case DIAG_IGN:       return en ? "Ignition °" : "Zapłon °";
            case DIAG_AUX12V:    return en ? "12V Aux" : "Aku 12V";
            case DIAG_EGR:       return "EGR %";
            case DIAG_STFT:      return "STFT %";
            case DIAG_LTFT:      return "LTFT %";
            case DIAG_LOAD:      return en ? "Load %" : "Obciąż. %";
            case DIAG_PEDAL:     return en ? "Pedal %" : "Gaz %";
            case DIAG_THROTTLE:  return en ? "Throttle %" : "Przep. %";
            case DIAG_HV_AMP:    return en ? "HV Amp" : "Prąd HV";
            case DIAG_HV_VOLT:   return en ? "HV Volt" : "Napięcie";
            case DIAG_REGEN_PCT: return en ? "Regen %" : "Reku %";
            default: return en ? "Metric" : "Parametr";
        }
    }

    /** Detailed description for long-press info card (PL or EN depending on HudSlots.isEn()). */
    public static String[] describeParam(int id) {
        if (isEn()) return describeParamEn(id);
        switch (id) {
            case CAT_PWR + PWR_VEH_KW:
            case CAT_PWR + PWR_VEH_HP:
                return new String[] { "Moc układu napędowego (ICE + HV)",
                    "Łączna moc generowana przez silnik spalinowy i baterię HV (ICE + HV).\n\n"
                    + "• Uwzględnia: moc spalinówki na wale, pobór baterii HV (w tym klimę HV i 12V) oraz straty w eCVT/falowniku.\n"
                    + "• Nie uwzględnia: hamowania kompresyjnego silnika (tryb B).\n"
                    + "• Typowe wartości: 0–136 KM (0–100 kW); przy spokojnej jeździe 15–45 KM." };
            case CAT_PWR + PWR_WHL_NM:
            case CAT_PWR + PWR_VEH_NM:
            case CAT_PWR + PWR_WHL_KW:
            case CAT_PWR + PWR_WHL_HP:
                return new String[] { "Napęd na kołach (Koła Nm / kW / KM)",
                    "Czysta moc / moment mechaniczny wychodzący na półosie (obliczany z przekładni PSD i MG1/MG2).\n\n"
                    + "• Uwzględnia: faktyczne przyspieszanie oraz ujemną moc hamowania (zarówno rekuperację, jak i hamowanie silnikiem w trybie B!).\n"
                    + "• Nie uwzględnia: poboru klimy/12V ani strat falownika/przekładni (na postoju zawsze 0).\n"
                    + "• Typowe wartości: +10..+90 kW napęd; −5..−35 kW rekuperacja / tryb B." };
            case CAT_PWR + PWR_ICE_NM:
            case CAT_PWR + PWR_ICE_KW:
            case CAT_PWR + PWR_ICE_HP:
                return new String[] { "Silnik spalinowy 2ZR-FXE (ICE)",
                    "Moc / moment na wale korbowym silnika spalinowego, wyliczany ze sztywnego przełożenia przekładni planetarnej PSD (ICE_Nm = −3,6 × MG1_Nm).\n\n"
                    + "• Uwzględnia: czystą pracę mechaniczną spalinówki (niezależnie od strat falownika i baterii).\n"
                    + "• Typowe wartości: max 99 KM (73 kW), 142 Nm; optimum spalania to ok. 15–32 kW." };
            case CAT_PWR + PWR_MG1_NM:
            case CAT_PWR + PWR_MG1_KW:
            case CAT_PWR + PWR_MG1_HP:
                return new String[] { "Generator / Rozrusznik MG1",
                    "Maszyna elektryczna sprzężona z kołem słonecznym PSD. Odpala ICE, reguluje jego obroty (eCVT) i generuje prąd dla MG2/baterii.\n\n"
                    + "• Wartość ujemna (−) = odbiera moc z wału ICE i generuje prąd; dodatnia (+) = praca silnikowa (kręcenie ICE / overdrive).\n"
                    + "• Typowe wartości: 0..−25 kW podczas jazdy/ładowania na benzynie." };
            case CAT_PWR + PWR_MG2_NM:
            case CAT_PWR + PWR_MG2_KW:
            case CAT_PWR + PWR_MG2_HP:
                return new String[] { "Silnik trakcyjny MG2",
                    "Główny silnik elektryczny napędzający koła i odzyskujący energię przy hamowaniu.\n\n"
                    + "• Wartość dodatnia (+) = napęd; ujemna (−) = rekuperacja.\n"
                    + "• Typowe wartości: max 82 KM (60 kW) / 207 Nm; hamowanie reku do ok. −27 kW." };
            case CAT_PWR + PWR_BAT_KW:
                return new String[] { "Moc baterii trakcyjnej HV (kW)",
                    "Rzeczywista moc elektryczna na zaciskach baterii NiMH (V × I z czujnika 2198).\n\n"
                    + "• Znak: − = rozładowanie (jazda EV/wspomaganie), + = ładowanie (rekuperacja/ICE).\n"
                    + "• Uwzględnia: pobór klimatyzacji HV i przetwornicy 12V.\n"
                    + "• Typowe wartości: bezpieczne limity DCL/CCL to ok. −27..+25 kW." };
            case CAT_PWR + PWR_ETA_SYS:
                return new String[] { "Sprawność całego układu (η układu)",
                    "Realna sprawność „od baku i baterii do asfaltu”: moc mechaniczna na kołach ÷ (energia paliwa + moc z baterii).\n\n"
                    + "• Uwzględnia: WSZYSTKIE straty — cieplne ICE, przekładni eCVT, falownika, MG1/MG2 oraz pobór klimy i 12V.\n"
                    + "• Typowe wartości: 28–34% na benzynie (świetny wynik!), 75–88% w czystym EV." };
            case CAT_PWR + PWR_ETA_ICE:
                return new String[] { "Sprawność cieplna silnika ICE (η ICE)",
                    "Czysta sprawność zamiany energii chemicznej benzyny na pracę mechaniczną na wale korbowym (wyliczana z MAF+STFT/LTFT i momentu PSD).\n\n"
                    + "• Nie uwzględnia: strat falownika, baterii ani osprzętu elektrycznego (w EV znika).\n"
                    + "• Typowe wartości: 36–38,5% = dołek BSFC (zielone pole!); <30% = zbyt lekki gaz lub zimny silnik." };
            case CAT_PWR + PWR_ETA_EV:
                return new String[] { "Sprawność toru elektrycznego (η EV)",
                    "Stosunek mocy mechanicznej na kołach do mocy elektrycznej wychodzącej z baterii HV podczas jazdy EV.\n\n"
                    + "• Uwzględnia: straty falownika, MG2, przekładni oraz pobór klimy i 12V (widać od razu, jak mocno klima zbija sprawność EV!).\n"
                    + "• Typowe wartości: 80–90% przy spokojnej jeździe bez klimy; 60–75% przy małej mocy z włączoną klimą." };
            case CAT_PWR + PWR_ETA_AUTO:
                return new String[] { "Sprawność Auto (ICE / EV / Reku)",
                    "Inteligentny wskaźnik przełączający się automatycznie: przy ICE pokazuje sprawność cieplną silnika (~37%), w EV sprawność toru elektrycznego (~85%), a przy hamowaniu % rekuperacji." };
            case CAT_FUEL + FUEL_INST:
                return new String[] { "Spalanie chwilowe (L/100 lub L/h)",
                    "Liczone na bieżąco z przepływomierza MAF (0110) + korekt STFT/LTFT + mnożnika kalibracji (OPCJE → OBD).\n\n"
                    + "• Poniżej 3 km/h przełącza się automatycznie na L/h.\n"
                    + "• Typowe wartości: 0,0 w EV; 4–8 L/100 w mieście; ~1,0 L/h na postoju przy rozgrzewaniu." };
            case CAT_FUEL + FUEL_AVG:
                return new String[] { "Średnie spalanie z bieżącej trasy",
                    "Całkowite zużyte paliwo od uruchomienia aplikacji ÷ przebyty dystans.\n\n"
                    + "• Uwzględnia: kalibrację spalania z ustawień OBD.\n"
                    + "• Typowe wartości Auris Hybrid: 4,2–5,2 L/100 latem, 5,2–6,5 L/100 zimą." };
            case CAT_FUEL + FUEL_TANK_AVG:
                return new String[] { "Średnie spalanie od tankowania",
                    "Długoterminowy licznik zapisywany w pamięci między przejazdami — resetowany po potwierdzeniu tankowania.\n\n"
                    + "• Idealny do porównania z dystrybutorem i dostrojenia kalibracji paliwa." };
            case CAT_FUEL + FUEL_TANK_L:
            case CAT_FUEL + FUEL_TANK_PCT:
            case CAT_FUEL + FUEL_RANGE_KM:
                return new String[] { "Poziom paliwa / Zasięg (PID 012F)",
                    "Odczytywane co 20 s z czujnika pływaka w baku (pojemność Auris TS: 45 L). Zasięg wyliczany ze średniego spalania.\n\n"
                    + "• Uwaga: rezerwa zapala się przy ok. 15% (~6–7 L)." };
            case CAT_FUEL + FUEL_BSFC:
                return new String[] { "BSFC — jednostkowe zużycie paliwa (g/kWh)",
                    "Ile gramów benzyny silnik spala, aby wytworzyć 1 kWh pracy na wale (odwrotność sprawności η ICE).\n\n"
                    + "• Im NIŻEJ, tym lepiej!\n"
                    + "• Typowe wartości: 215–228 g/kWh = optimum (zielona strefa!); 250–280 = przeciętnie; >320 = nieekonomiczne muskanie gazu." };
            case CAT_FUEL + FUEL_ETA:
                return new String[] { "Średnia sprawność ICE z trasy (η%)",
                    "Ważona energią średnia sprawność silnika spalinowego z całej bieżącej jazdy.\n\n"
                    + "• Typowe wartości: >35% bardzo dobra jazda (Pulse & Glide), 32–34% normalna, <30% krótkie zimne odcinki." };
            case CAT_FUEL + FUEL_EV_TIME:
                return new String[] { "Udział czasu w trybie EV (%)",
                    "Procent czasu bieżącej trasy, w którym silnik spalinowy był wyłączony (RPM < 100).\n\n"
                    + "• Typowe wartości: 50–70% w mieście, 10–30% na trasie szybkiego ruchu." };
            case CAT_TEMP + TEMP_ICE:
                return new String[] { "Temperatura płynu chłodzącego (ICE)",
                    "Temperatura silnika spalinowego (PID 0105).\n\n"
                    + "• Progi HSD: <40°C faza S1a, 40–70°C rozgrzewanie, 70–92°C optimum (S4), ≥95°C alarm przegrzania." };
            case CAT_TEMP + TEMP_BAT:
                return new String[] { "Temperatura baterii HV (MAX)",
                    "Najwyższa z 3 czujników temperatury w pakiecie NiMH.\n\n"
                    + "• Typowe wartości: 20–34°C optimum; >36°C rośnie zużycie ogniw (Smart Auto-Fan przyspiesza); >42°C bateria ogranicza moc!" };
            case CAT_TEMP + TEMP_INTAKE:
                return new String[] { "Temperatura wlotu / kabiny",
                    "Czujnik temperatury powietrza zasysanego przez wentylator baterii HV (z wnętrza kabiny).\n\n"
                    + "• Im chłodniej w kabinie (np. 20–24°C z klimą), tym skuteczniej chłodzi się bateria HV." };
            case CAT_TEMP + TEMP_INV:
                return new String[] { "Temperatura falownika (Inverter)",
                    "Temperatura elektroniki mocy sterującej MG1 i MG2 (osobny obieg chłodzenia).\n\n"
                    + "• Typowe wartości: 30–55°C norma; >70°C wysokie obciążenie lub usterka pompy inwertera." };
            case CAT_TEMP + TEMP_MG1:
            case CAT_TEMP + TEMP_MG2:
                return new String[] { "Temperatura uzwojeń MG1 / MG2",
                    "Temperatura silników elektrycznych w skrzyni eCVT.\n\n"
                    + "• Typowe wartości: 35–70°C normalna jazda; >90°C intensywna jazda w górach / autostradowa." };
            case CAT_TEMP + TEMP_AMB:
                return new String[] { "Temperatura zewnętrzna",
                    "Odczyt z czujnika temperatury otoczenia pojazdu.\n\n"
                    + "• Poniżej 4°C podświetla się na niebiesko (ryzyko gołoledzi)." };
            case CAT_TEMP + TEMP_CAT:
                return new String[] { "Temperatura katalizatora (013C)",
                    "Odczyt co 20 s z czujnika Bank 1 Sensor 1.\n\n"
                    + "• Typowe wartości: <300°C zimny (S1a grzeje katalizator); 400–700°C norma pracy; >800°C bardzo duże obciążenie." };
            case DIAG_IGN:
                return new String[] { "Kąt wyprzedzenia zapłonu (010E)",
                    "Wyprzedzenie zapłonu przed GMP (°).\n\n"
                    + "• Ujemny (−10..0°) w fazie S1a to celowe grzanie katalizatora; 10–35° to normalna ekonomiczna praca." };
            case DIAG_AUX12V:
                return new String[] { "Napięcie akumulatora 12V (ATRV)",
                    "Napięcie instalacji pomocniczej mierzone co 20 s.\n\n"
                    + "• Typowe wartości: w trybie READY 13,8–14,4 V (przetwornica DC-DC); <12,2 V w IG-ON = słaby aku 12V." };
            case DIAG_EGR:
                return new String[] { "Otwarcie zaworu EGR (012C)",
                    "Recyrkulacja spalin obniżająca straty pompowania w 2ZR-FXE.\n\n"
                    + "• Typowe wartości: 0% na biegu jałowym i przy pełnym gazie; 15–55% w ekonomicznym zakresie średnich obciążeń." };
            case DIAG_STFT:
            case DIAG_LTFT:
                return new String[] { "Korekty paliwowe STFT / LTFT",
                    "Krótko- (STFT) i długoterminowa (LTFT) korekta dawki paliwa przez sondę lambda.\n\n"
                    + "• Typowe wartości: −5%..+5% idealnie; stale >±10% sugeruje nieszczelność dolotu, brudny MAF lub problem z paliwem." };
            case DIAG_LOAD:
                return new String[] { "Obciążenie silnika ICE (0104)",
                    "Procentowe wypełnienie cylindrów względem maksimum przy danych obrotach.\n\n"
                    + "• W 2ZR-FXE optimum BSFC przypada wysoko: ok. 70–85% obciążenia!" };
            case DIAG_PEDAL:
                return new String[] { "Pozycja pedału gazu (0149)",
                    "Wciśnięcie pedału przyspieszenia przez kierowcę (0–100%)." };
            case DIAG_HV_AMP:
                return new String[] { "Prąd baterii HV (A)",
                    "Natężenie prądu na wyjściu baterii trakcyjnej (+ ładowanie, − rozładowanie).\n\n"
                    + "• Typowe wartości: −120..+110 A w szczytach; 1–10 A przy spokojnym toczeniu." };
            case DIAG_HV_VOLT:
                return new String[] { "Napięcie baterii HV (V)",
                    "Łączne napięcie 28 modułów NiMH (14 bloków).\n\n"
                    + "• Typowe wartości: 205–230 V w spoczynku; 185–250 V pod obciążeniem / rekuperacją." };
            case DIAG_REGEN_PCT:
                return new String[] { "Skuteczność hamowania rekuperacyjnego",
                    "Procent hamowań w bieżącej sesji wykonanych w 100% elektrycznie (bez zużywania klocków).\n\n"
                    + "• Cel: ≥85% czystego reku." };
            default:
                return new String[] { shortLabel(id), "Parametr telemetryczny OBD-II." };
        }
    }

    private static String[] describeParamEn(int id) {
        switch (id) {
            case CAT_PWR + PWR_VEH_KW:
            case CAT_PWR + PWR_VEH_HP:
                return new String[] { "System Power (ICE + HV)",
                    "Combined input power from the petrol engine and HV battery (ICE + HV).\n\n"
                    + "• Includes: ICE crankshaft power, HV battery draw (incl. A/C compressor & 12V DC-DC), and eCVT/inverter losses.\n"
                    + "• Excludes: compression engine braking (B mode).\n"
                    + "• Typical values: 0–136 HP (0–100 kW); steady cruising 15–45 HP." };
            case CAT_PWR + PWR_WHL_NM:
            case CAT_PWR + PWR_VEH_NM:
            case CAT_PWR + PWR_WHL_KW:
            case CAT_PWR + PWR_WHL_HP:
                return new String[] { "Wheel Drive (Wheels Nm / kW / HP)",
                    "Pure mechanical power / torque delivered to the axles (calculated from PSD gearing and MG1/MG2).\n\n"
                    + "• Includes: actual propulsion AND negative braking power (both regen and B-mode engine braking!).\n"
                    + "• Excludes: A/C & 12V draw and inverter/gearbox losses (always 0 at standstill).\n"
                    + "• Typical values: +10..+90 kW drive; −5..−35 kW regen / B-mode." };
            case CAT_PWR + PWR_ICE_NM:
            case CAT_PWR + PWR_ICE_KW:
            case CAT_PWR + PWR_ICE_HP:
                return new String[] { "2ZR-FXE Petrol Engine (ICE)",
                    "Mechanical torque / power at the ICE crankshaft, derived from the fixed PSD planetary ratio (ICE_Nm = −3.6 × MG1_Nm).\n\n"
                    + "• Includes: pure mechanical engine output (independent of inverter/battery efficiency).\n"
                    + "• Typical values: max 99 HP (73 kW), 142 Nm; peak efficiency sweet spot is ~15–32 kW." };
            case CAT_PWR + PWR_MG1_NM:
            case CAT_PWR + PWR_MG1_KW:
            case CAT_PWR + PWR_MG1_HP:
                return new String[] { "Generator / Starter MG1",
                    "Electric machine coupled to the PSD sun gear. Starts ICE, controls engine RPM (eCVT), and generates power for MG2/HV battery.\n\n"
                    + "• Negative (−) = generating electricity (absorbing power from ICE); positive (+) = motoring (cranking ICE / overdrive).\n"
                    + "• Typical values: 0..−25 kW during petrol drive / charging." };
            case CAT_PWR + PWR_MG2_NM:
            case CAT_PWR + PWR_MG2_KW:
            case CAT_PWR + PWR_MG2_HP:
                return new String[] { "Traction Motor MG2",
                    "Main electric traction motor driving the wheels and recovering energy during braking.\n\n"
                    + "• Positive (+) = propulsion; negative (−) = regenerative braking.\n"
                    + "• Typical values: max 82 HP (60 kW) / 207 Nm; regen braking up to ~−27 kW." };
            case CAT_PWR + PWR_BAT_KW:
                return new String[] { "HV Traction Battery Power (kW)",
                    "Live electrical power at the NiMH battery terminals (V × I from sensor 2198).\n\n"
                    + "• Sign: − = discharging (EV drive/assist), + = charging (regen/ICE).\n"
                    + "• Includes: HV A/C compressor and 12V DC-DC converter load.\n"
                    + "• Typical values: DCL/CCL limits around −27..+25 kW." };
            case CAT_PWR + PWR_ETA_SYS:
                return new String[] { "Whole-Drivetrain Efficiency (η System)",
                    "Real tank-and-battery-to-wheel efficiency: mechanical wheel power ÷ (fuel chemical power + HV battery draw).\n\n"
                    + "• Includes: ALL losses — ICE thermal, eCVT gears, inverter, MG1/MG2, plus A/C and 12V load.\n"
                    + "• Typical values: 28–34% on petrol (excellent!), 75–88% in pure EV." };
            case CAT_PWR + PWR_ETA_ICE:
                return new String[] { "ICE Thermal Efficiency (η Engine)",
                    "Pure conversion efficiency from fuel chemical energy to mechanical work at the crankshaft (from MAF+STFT/LTFT and PSD torque).\n\n"
                    + "• Excludes: inverter, battery, and electrical accessory losses (blank in EV).\n"
                    + "• Typical values: 36–38.5% = BSFC sweet spot (green zone!); <30% = too light throttle or cold engine." };
            case CAT_PWR + PWR_ETA_EV:
                return new String[] { "EV Electric-Path Efficiency (η EV)",
                    "Ratio of mechanical wheel power to electrical power leaving the HV battery during EV driving.\n\n"
                    + "• Includes: inverter, MG2, gear losses, AND A/C + 12V draw (clearly shows A/C impact on EV efficiency!).\n"
                    + "• Typical values: 80–90% cruising without A/C; 60–75% at low load with A/C on." };
            case CAT_PWR + PWR_ETA_AUTO:
                return new String[] { "Smart Auto Efficiency (η Auto)",
                    "Automatically shows ICE thermal efficiency (~37%) when petrol engine is running, EV efficiency (~85%) in EV mode, and regen % when braking." };
            case CAT_FUEL + FUEL_INST:
                return new String[] { "Instant Fuel Consumption (L/100 or L/h)",
                    "Calculated live from MAF airflow (0110) + STFT/LTFT fuel trims + calibration multiplier (OPT → OBD).\n\n"
                    + "• Automatically switches to L/h below 3 km/h.\n"
                    + "• Typical values: 0.0 in EV; 4–8 L/100 in city; ~1.0 L/h idling during warm-up." };
            case CAT_FUEL + FUEL_AVG:
                return new String[] { "Trip Average Fuel Consumption",
                    "Total fuel burned since app launch ÷ trip distance.\n\n"
                    + "• Includes: fuel calibration multiplier from OBD settings.\n"
                    + "• Typical Auris Hybrid values: 4.2–5.2 L/100 in summer, 5.2–6.5 L/100 in winter." };
            case CAT_FUEL + FUEL_TANK_AVG:
                return new String[] { "Tank Average (Since Refuel)",
                    "Long-term counter persisted across drives — resets only after you confirm a refuel.\n\n"
                    + "• Ideal for comparing against the pump and tuning your fuel calibration factor." };
            case CAT_FUEL + FUEL_TANK_L:
            case CAT_FUEL + FUEL_TANK_PCT:
            case CAT_FUEL + FUEL_RANGE_KM:
                return new String[] { "Fuel Tank Level / Range (PID 012F)",
                    "Polled every 20 s from the fuel tank sender (Auris TS capacity: 45 L). Range is estimated from average consumption.\n\n"
                    + "• Low-fuel light triggers at ~15% (~6–7 L)." };
            case CAT_FUEL + FUEL_BSFC:
                return new String[] { "BSFC — Brake Specific Fuel Consumption (g/kWh)",
                    "Grams of petrol burned to produce 1 kWh of mechanical work at the crankshaft (inverse of η ICE).\n\n"
                    + "• LOWER is better!\n"
                    + "• Typical values: 215–228 g/kWh = sweet spot (green zone!); 250–280 = average; >320 = inefficient light throttle." };
            case CAT_FUEL + FUEL_ETA:
                return new String[] { "Trip Average ICE Efficiency (η%)",
                    "Energy-weighted average thermal efficiency of the petrol engine across the current trip.\n\n"
                    + "• Typical values: >35% great Pulse & Glide driving, 32–34% normal, <30% short cold trips." };
            case CAT_FUEL + FUEL_EV_TIME:
                return new String[] { "EV Time Share (%)",
                    "Percentage of trip time spent with the petrol engine completely off (RPM < 100).\n\n"
                    + "• Typical values: 50–70% in city traffic, 10–30% on highways." };
            case CAT_TEMP + TEMP_ICE:
                return new String[] { "Engine Coolant Temperature (ICE)",
                    "Petrol engine coolant temp (PID 0105).\n\n"
                    + "• HSD stages: <40°C S1a cat heat, 40–70°C warm-up, 70–92°C optimal (S4), ≥95°C overheat alarm." };
            case CAT_TEMP + TEMP_BAT:
                return new String[] { "HV Battery Temperature (MAX)",
                    "Highest of the 3 temperature sensors inside the NiMH pack.\n\n"
                    + "• Typical values: 20–34°C optimal; >36°C accelerated wear (Smart Auto-Fan ramps up); >42°C power limited!" };
            case CAT_TEMP + TEMP_INTAKE:
                return new String[] { "Battery Intake / Cabin Temperature",
                    "Temperature of cabin air drawn into the HV battery cooling fan.\n\n"
                    + "• Cooler cabin air (20–24°C with A/C) keeps the HV battery significantly healthier." };
            case CAT_TEMP + TEMP_INV:
                return new String[] { "Inverter Temperature",
                    "Power electronics controlling MG1 & MG2 (separate coolant loop).\n\n"
                    + "• Typical values: 30–55°C normal; >70°C heavy load or inverter coolant pump issue." };
            case CAT_TEMP + TEMP_MG1:
            case CAT_TEMP + TEMP_MG2:
                return new String[] { "MG1 / MG2 Stator Temperature",
                    "Electric motor winding temperatures inside the eCVT transaxle.\n\n"
                    + "• Typical values: 35–70°C normal; >90°C steep mountain climbs or sustained high speed." };
            case CAT_TEMP + TEMP_AMB:
                return new String[] { "Ambient (Outside) Temperature",
                    "Outside air temperature sensor reading.\n\n"
                    + "• Highlights blue below 4°C (icing risk)." };
            case CAT_TEMP + TEMP_CAT:
                return new String[] { "Catalyst Temperature (013C)",
                    "Polled every 20 s from Bank 1 Sensor 1.\n\n"
                    + "• Typical values: <300°C cold (S1a cat heating); 400–700°C normal; >800°C sustained high load." };
            case DIAG_IGN:
                return new String[] { "Ignition Timing Advance (010E)",
                    "Spark advance before TDC (°).\n\n"
                    + "• Negative (−10..0°) in S1a = intentional catalyst heating; 10–35° = normal economical cruise." };
            case DIAG_AUX12V:
                return new String[] { "12V Auxiliary Battery Voltage (ATRV)",
                    "Measured every 20 s via ELM ATRV.\n\n"
                    + "• Typical values: 13.8–14.4 V in READY (DC-DC active); <12.2 V in IG-ON = weak 12V battery." };
            case DIAG_EGR:
                return new String[] { "Commanded EGR Valve (012C)",
                    "Exhaust Gas Recirculation reducing pumping losses in the 2ZR-FXE.\n\n"
                    + "• Typical values: 0% at idle and WOT; 15–55% in the economical mid-load range." };
            case DIAG_STFT:
            case DIAG_LTFT:
                return new String[] { "Fuel Trims STFT / LTFT",
                    "Short-Term (STFT) and Long-Term (LTFT) closed-loop fuel correction from the O2 sensor.\n\n"
                    + "• Typical values: −5%..+5% healthy; persistently >±10% hints at intake leak, dirty MAF, or fuel issue." };
            case DIAG_LOAD:
                return new String[] { "Calculated Engine Load (0104)",
                    "Percentage of peak cylinder filling at current RPM.\n\n"
                    + "• On 2ZR-FXE, peak BSFC efficiency happens high up: around 70–85% load!" };
            case DIAG_PEDAL:
                return new String[] { "Accelerator Pedal Position (0149)",
                    "Driver throttle pedal input (0–100%)." };
            case DIAG_HV_AMP:
                return new String[] { "HV Battery Current (A)",
                    "Traction battery current (+ charging, − discharging).\n\n"
                    + "• Typical values: −120..+110 A peaks; 1–10 A gentle glide." };
            case DIAG_HV_VOLT:
                return new String[] { "HV Battery Voltage (V)",
                    "Total voltage across 28 NiMH modules (14 blocks).\n\n"
                    + "• Typical values: 205–230 V resting; 185–250 V under heavy load / regen." };
            case DIAG_REGEN_PCT:
                return new String[] { "Regen Braking Score (%)",
                    "Percentage of braking events this session completed with 100% electric regeneration (zero pad wear).\n\n"
                    + "• Target: ≥85% pure regen." };
            default:
                return new String[] { shortLabel(id), "OBD-II telemetry parameter." };
        }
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
