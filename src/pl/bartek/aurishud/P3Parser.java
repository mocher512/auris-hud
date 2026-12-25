package pl.bartek.aurishud;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * ISO-TP multi-frame CAN reassembler & exact Toyota Auris TS / Prius Gen 3 HSD (_sequencer_p3)
 * byte-offset parser + standard OBD-II DTC (Mode 03/07/0A) decoder.
 */
public class P3Parser {

    /**
     * Parses raw ELM327/STN response (with ATH1 + ATS0) for a given ECU RX header (e.g. "7E8", "7EA")
     * and returns reassembled ISO-TP payload bytes (starting with positive response SID, e.g. 0x41 or 0x61).
     */
    public static int[] assembleIsoTp(String raw, String expectedHeader) {
        if (raw == null || raw.isEmpty()) return null;
        String clean = raw.replace("\r", "\n").replace(">", "").trim();
        if (clean.contains("NO DATA") || clean.contains("ERROR") || clean.contains("UNABLE")) {
            return null;
        }

        String[] lines = clean.split("\n");
        List<Integer> payload = new ArrayList<Integer>();
        int expectedLen = -1;

        for (String line : lines) {
            line = line.trim().replace(" ", "").toUpperCase();
            if (line.length() < 5) continue;
            if (!line.startsWith(expectedHeader)) continue;
            String dataHex = line.substring(3); // after 3-char 11-bit CAN ID
            if (dataHex.length() < 2) continue;

            int pci = hexByte(dataHex, 0);
            if (pci < 0) continue;
            int frameType = (pci >> 4) & 0x0F;

            if (frameType == 0) {
                // Single Frame: low nibble = length
                int sfLen = pci & 0x0F;
                payload.clear();
                for (int i = 0; i < sfLen && (2 + i * 2 + 2) <= dataHex.length(); i++) {
                    int b = hexByte(dataHex, 2 + i * 2);
                    if (b >= 0) payload.add(b);
                }
                expectedLen = sfLen;
                break;
            } else if (frameType == 1) {
                // First Frame: 12-bit length
                int lenLow = hexByte(dataHex, 2);
                if (lenLow < 0) continue;
                expectedLen = ((pci & 0x0F) << 8) | lenLow;
                payload.clear();
                for (int pos = 4; pos + 2 <= dataHex.length(); pos += 2) {
                    int b = hexByte(dataHex, pos);
                    if (b >= 0) payload.add(b);
                }
            } else if (frameType == 2) {
                // Consecutive Frame
                for (int pos = 2; pos + 2 <= dataHex.length(); pos += 2) {
                    if (expectedLen > 0 && payload.size() >= expectedLen) break;
                    int b = hexByte(dataHex, pos);
                    if (b >= 0) payload.add(b);
                }
            }
        }

        if (payload.isEmpty()) return null;
        int n = (expectedLen > 0 && expectedLen < payload.size()) ? expectedLen : payload.size();
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = payload.get(i);
        return out;
    }

    private static int hexByte(String s, int idx) {
        if (idx + 2 > s.length()) return -1;
        int hi = Character.digit(s.charAt(idx), 16);
        int lo = Character.digit(s.charAt(idx + 1), 16);
        if (hi < 0 || lo < 0) return -1;
        return (hi << 4) | lo;
    }

    /**
     * 7E0 -> 01040C0D0E10 2
     * Response payload: 41 04 [load] 0C [rpmH] [rpmL] 0D [spd] 0E [ign] 10 [mafH] [mafL]
     * Note: HA indexes 1-based after "41" -> iArr[1]=load, [3..4]=rpm, [6]=speed, [8]=ign, [10..11]=maf
     */
    public static void parse7E0Fast(int[] p, ObdData d) {
        if (p == null || p.length < 13 || p[0] != 0x41) return;
        // Walk Mode 01 multi-PID response safely by PID tag
        int i = 1;
        while (i < p.length) {
            int pid = p[i++];
            if (pid == 0x04 && i < p.length) {
                d.iceLoadPct = p[i] / 2.55f;
                i += 1;
            } else if (pid == 0x0C && i + 1 < p.length) {
                d.iceRpm = ((p[i] << 8) | p[i + 1]) / 4;
                i += 2;
            } else if (pid == 0x0D && i < p.length) {
                d.speedKmh = p[i];
                i += 1;
            } else if (pid == 0x0E && i < p.length) {
                d.ignTimingDeg = (p[i] / 2.0f) - 64.0f;
                i += 1;
            } else if (pid == 0x10 && i + 1 < p.length) {
                float maf = ((p[i] << 8) | p[i + 1]) / 100.0f;
                d.mafGs = maf;
                if (d.iceRpm < 100) {
                    d.instantFuelLh = 0f;
                    d.instantFuelL100 = 0f;
                } else {
                    // E10 petrol in EU: stoich AFR ~14.1, density ~0.745 kg/L -> 3600 / (14.1 * 745) = 0.3427
                    // Apply live STFT + LTFT fuel trims + cold-start open-loop enrichment (S1a/S1b)
                    float trimFactor = 1.0f + Math.max(-0.20f, Math.min(0.25f, (d.stftPct + d.ltftPct) / 100.0f));
                    float coldFactor = "S1a".equals(d.warmupStage) ? 1.12f : ("S1b".equals(d.warmupStage) ? 1.05f : 1.0f);
                    float lh = maf * 0.3427f * trimFactor * coldFactor;
                    d.instantFuelLh = lh;
                    d.instantFuelL100 = (d.speedKmh >= 3) ? Math.min(99.9f, (lh / d.speedKmh) * 100f) : 0f;
                }
                i += 2;
            } else if (pid == 0x11 && i < p.length) {
                // ICE Throttle butterfly position (0x11): keep separate from real accelerator pedal (7E2 2101)
                d.throttlePct = Math.max(0f, Math.min(100f, p[i] / 2.55f));
                i += 1;
            } else if (pid == 0x49 && i < p.length) {
                // Accelerator Pedal Position D (fallback if ECU supports 0149)
                float rawPct = p[i] / 2.55f;
                d.accelPedalPct = Math.max(0f, Math.min(100f, (rawPct - 15.5f) * 1.55f));
                i += 1;
            } else {
                break;
            }
        }
        d.updateIceEfficiency();
        d.updateWarmupStage();
    }

    /**
     * 7E0 -> 01050607 1
     * Response: 41 05 [coolant] 06 [stft] 07 [ltft]
     */
    public static void parse7E0Slow(int[] p, ObdData d) {
        if (p == null || p.length < 3 || p[0] != 0x41) return;
        int i = 1;
        while (i < p.length) {
            int pid = p[i++];
            if (pid == 0x05 && i < p.length) {
                d.iceTempC = p[i] - 40;
                i += 1;
            } else if (pid == 0x06 && i < p.length) {
                d.stftPct = (p[i] - 128) * (100.0f / 128.0f);
                i += 1;
            } else if (pid == 0x07 && i < p.length) {
                d.ltftPct = (p[i] - 128) * (100.0f / 128.0f);
                i += 1;
            } else {
                break;
            }
        }
        d.updateWarmupStage();
    }

    /**
     * 7E2 -> 2101 4 (SOC & Ambient Temp)
     * Response: 61 01 [b1..b22...] -> b[4]=amb+40, b[22]=soc*2.55
     */
    public static void parse7E2_2101(int[] p, ObdData d) {
        if (p == null || p.length < 24 || p[0] != 0x61 || p[1] != 0x01) return;
        // HA uses 1-based index after 61 01 -> payload[2] is A (real accelerator pedal 0..100%), payload[5] is ambient temp, payload[23] is SOC
        d.accelPedalPct = Math.max(0f, Math.min(100f, p[2] / 2.55f));
        int ambRaw = p[5];
        if (ambRaw < 200) {
            d.ambTempC = ambRaw - 40;
        }
        d.socPct = p[23] / 2.55f;
    }

    /**
     * 7E2 -> 2146 5 (Brake Regen Torque & Master Cylinder Brake Demand Torque)
     * Verified from real Auris TS log (auris_20261211_164806.csv):
     * p[0]=61, p[1]=46 -> p[17..18]=regen torque, p[19..20]=master cylinder torque!
     * (p[20] was 0x00 when not braking and 0x2C..0xFF when braking, confirming 1-byte shift!)
     */
    public static void parse7E2_2146(int[] p, ObdData d) {
        if (p == null || p.length < 21 || p[0] != 0x61 || p[1] != 0x46) return;
        int regenRaw = (p[17] << 8) | p[18];
        int mcylRaw = (p[19] << 8) | p[20];
        d.brakeRegenTrqNm = (regenRaw / 8.0f) - 4096.0f;
        d.brakeMastCylTrqNm = (mcylRaw / 8.0f) - 4096.0f;
        d.updateBraking();
    }

    /**
     * 7E2 -> 2161626768 4 (MG1/MG2 RPM, Torque, Temps)
     * Response: 61 61 [b1..] -> b[1]=mg1T+40, b[4..5]=mg1Rpm, b[7]=mg2T+40, b[10..11]=mg2Rpm, b[13..14]=mg1Trq, b[19..20]=mg2Trq
     */
    public static void parse7E2_2161(int[] p, ObdData d) {
        if (p == null || p.length < 22 || p[0] != 0x61 || p[1] != 0x61) return;
        d.mg1TempC = p[2] - 40;
        d.mg1Rpm = ((p[5] << 8) | p[6]) - 32768;
        d.mg2TempC = p[8] - 40;
        d.mg2Rpm = ((p[11] << 8) | p[12]) - 32768;
        d.mg1TrqNm = (((p[14] << 8) | p[15]) / 8.0f) - 4096.0f;
        d.mg2TrqNm = (((p[20] << 8) | p[21]) / 8.0f) - 4096.0f;
        d.updateIceEfficiency();
    }

    /**
     * 7E2 -> 217071 2 (Inverter Temps)
     */
    public static void parse7E2_2170(int[] p, ObdData d) {
        if (p == null || p.length < 8 || p[0] != 0x61 || p[1] != 0x70) return;
        int inv1 = p[2] - 40;
        int inv2 = p[7] - 40;
        d.invTempC = Math.max(inv1, inv2);
    }

    /**
     * 7E2 -> 2174 2 (HV Voltage)
     * b[6..7] / 2.0
     */
    public static void parse7E2_2174(int[] p, ObdData d) {
        if (p == null || p.length < 9 || p[0] != 0x61 || p[1] != 0x74) return;
        d.hvVoltageV = ((p[7] << 8) | p[8]) / 2.0f;
        d.hvPowerKw = (d.hvVoltageV * d.hvCurrentA) / 1000.0f;
    }

    /**
     * 7E2 -> 2198 2 (HV Current, CCL Charge/Regen Limit, DCL Discharge/EV Limit)
     * Verified from real Auris TS log (auris_20261211_164806.csv):
     * p[2..3]: HV_I = (raw/100) - 327.68
     * p[4]: CCL (kW, negative, e.g. -15.5..-25.0 kW) = (p[4]/2) - 64
     * p[5]: DCL (kW, positive, e.g. +14.0..+27.0 kW) = (p[5]/2) - 64
     */
    public static void parse7E2_2198(int[] p, ObdData d) {
        if (p == null || p.length < 6 || p[0] != 0x61 || p[1] != 0x98) return;
        d.hvCurrentA = (((p[2] << 8) | p[3]) / 100.0f) - 327.68f;
        d.cclKw = (p[4] / 2.0f) - 64.0f;
        d.dclKw = (p[5] / 2.0f) - 64.0f;
        if (d.hvVoltageV > 50f) {
            d.hvPowerKw = (d.hvVoltageV * d.hvCurrentA) / 1000.0f;
        }
    }

    /**
     * 7E2 -> 2187 3 (HV Battery Temperatures)
     * b[1]=intake+50, b[3]=T1+50, b[5]=T2+50, b[7]=T3+50
     */
    public static void parse7E2_2187(int[] p, ObdData d) {
        if (p == null || p.length < 9 || p[0] != 0x61 || p[1] != 0x87) return;
        d.hvIntakeTempC = p[2] - 50;
        int t1 = p[4] - 50;
        int t2 = p[6] - 50;
        int t3 = p[8] - 50;
        d.hvTempMinC = Math.min(t1, Math.min(t2, t3));
        d.hvTempMaxC = Math.max(t1, Math.max(t2, t3));
    }

    /**
     * 7E2 -> 219B 1 (HV Fan Speed 0..6)
     */
    public static void parse7E2_219B(int[] p, ObdData d) {
        if (p == null || p.length < 4 || p[0] != 0x61 || p[1] != 0x9B) return;
        d.hvFanSpeed = p[3];
    }

    /**
     * Standard OBD-II DTC decoder for Mode 03 (0x43), Mode 07 (0x47), Mode 0A (0x4A)
     */
    public static List<String> parseDtcs(String raw, String expectedHeader, int expectedSid, String ecuLabel) {
        List<String> result = new ArrayList<String>();
        int[] p = assembleIsoTp(raw, expectedHeader);
        if (p == null || p.length < 2 || p[0] != expectedSid) return result;
        int count = p[1];
        Set<String> seen = new LinkedHashSet<String>();
        for (int i = 2; i + 1 < p.length && seen.size() < Math.max(count, 20); i += 2) {
            int b1 = p[i];
            int b2 = p[i + 1];
            if (b1 == 0 && b2 == 0) continue;
            String code = decodeDtcPair(b1, b2);
            if (seen.add(code)) {
                result.add(code + " (" + ecuLabel + ")");
            }
        }
        return result;
    }

    /**
     * Toyota UDS Mode 19 02 (ReadDTCInformation -> 0x59 0x02 <mask> [b1 b2 ftb status]...)
     * Used on 7E2 (Hybrid), 7E3 (HV Battery), and 7B0 (ABS/VSC) for manufacturer-specific hybrid codes!
     */
    public static List<String> parseUdsDtcs(String raw, String expectedHeader, String ecuLabel) {
        List<String> result = new ArrayList<String>();
        int[] p = assembleIsoTp(raw, expectedHeader);
        if (p == null || p.length < 7 || p[0] != 0x59 || p[1] != 0x02) return result;
        Set<String> seen = new LinkedHashSet<String>();
        for (int i = 3; i + 3 < p.length; i += 4) {
            int b1 = p[i];
            int b2 = p[i + 1];
            int status = p[i + 3];
            if (b1 == 0 && b2 == 0) continue;
            // Include active/confirmed/pending codes (status bits 0x0D)
            if ((status & 0x0D) == 0) continue;
            String code = decodeDtcPair(b1, b2);
            if (seen.add(code)) {
                result.add(code + " (" + ecuLabel + ")");
            }
        }
        return result;
    }

    /**
     * 7E2 -> 2181: 14 HV battery block voltages (Gen 3 HSD).
     * Response: 61 81 [V1_hi V1_lo ... V14_hi V14_lo]
     * Formula: ((hi << 8) | lo) * 79.99 / 65535.0
     */
    public static boolean parse7E2_2181_Blocks(int[] p, ObdData d) {
        if (p == null || p.length < 30 || p[0] != 0x61 || p[1] != 0x81) return false;
        float minV = 999f, maxV = 0f;
        int minI = 0, maxI = 0;
        for (int i = 0; i < 14; i++) {
            int raw = (p[2 + i * 2] << 8) | p[3 + i * 2];
            float v = (raw * 79.99f) / 65535.0f;
            d.batBlockV[i] = v;
            if (v < minV) { minV = v; minI = i; }
            if (v > maxV) { maxV = v; maxI = i; }
        }
        d.batDeltaV = Math.max(0f, maxV - minV);
        d.batMinIdx = minI;
        d.batMaxIdx = maxI;
        return true;
    }

    /**
     * 7E2 -> 2195: 14 HV battery block internal resistances (mOhm, Gen 3 HSD).
     * Response: 61 95 [R1 ... R14] (each byte = mOhm, i.e. 0.001 Ohm)
     */
    public static boolean parse7E2_2195_Resistance(int[] p, ObdData d) {
        if (p == null || p.length < 16 || p[0] != 0x61 || p[1] != 0x95) return false;
        for (int i = 0; i < 14; i++) {
            d.batBlockMohm[i] = p[2 + i];
        }
        return true;
    }

    private static String decodeDtcPair(int b1, int b2) {
        char[] prefixes = {'P', 'C', 'B', 'U'};
        char c0 = prefixes[(b1 >> 6) & 0x03];
        int d1 = (b1 >> 4) & 0x03;
        int d2 = b1 & 0x0F;
        int d3 = (b2 >> 4) & 0x0F;
        int d4 = b2 & 0x0F;
        return String.format("%c%d%X%X%X", c0, d1, d2, d3, d4);
    }
}
