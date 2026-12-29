package io.github.deadly447.g5prog.core;

import java.util.ArrayList;
import java.util.List;

/**
 * CTCSS and DCS as the radio stores them (16 bits): 0 or FFFF off; 0x0258 and up a CTCSS tone in 0.1 Hz;
 * below that DCS, normal as index+1 into {@link #DCS}, inverted as index+0x6A. CHIRP decode_tone/encode_tone.
 */
public final class Tones {
    private Tones() { }

    public static final double[] CTCSS = {67.0, 69.3, 71.9, 74.4, 77.0, 79.7, 82.5, 85.4, 88.5, 91.5, 94.8, 97.4,
            100.0, 103.5, 107.2, 110.9, 114.8, 118.8, 123.0, 127.3, 131.8, 136.5, 141.3, 146.2, 151.4, 156.7, 159.8,
            162.2, 165.5, 167.9, 171.3, 173.8, 177.3, 179.9, 183.5, 186.2, 189.9, 192.8, 196.6, 199.5, 203.5, 206.5,
            210.7, 218.1, 225.7, 229.1, 233.6, 241.8, 250.3, 254.1};

    /** CHIRP's DTCS_CODES plus 645, sorted, as the driver uses them. */
    public static final int[] DCS = {23, 25, 26, 31, 32, 36, 43, 47, 51, 53, 54, 65, 71, 72, 73, 74, 114, 115, 116,
            122, 125, 131, 132, 134, 143, 145, 152, 155, 156, 162, 165, 172, 174, 205, 212, 223, 225, 226, 243, 244,
            245, 246, 251, 252, 255, 261, 263, 265, 266, 271, 274, 306, 311, 315, 325, 331, 332, 343, 346, 351, 356,
            364, 365, 371, 411, 412, 413, 423, 431, 432, 445, 446, 452, 454, 455, 462, 464, 465, 466, 503, 506, 516,
            523, 526, 532, 546, 565, 606, 612, 624, 627, 631, 632, 645, 654, 662, 664, 703, 712, 723, 731, 732, 734,
            743, 754};

    /** Every value a channel or VFO can hold, in menu order: Off, the CTCSS tones, DCS normal, DCS inverted. */
    public static final int[] RAW;
    public static final String[] LABELS;

    static {
        List<Integer> raw = new ArrayList<>();
        List<String> lab = new ArrayList<>();
        raw.add(0);
        lab.add("Off");
        for (double t : CTCSS) {
            raw.add((int) Math.round(t * 10));
            lab.add(String.format(java.util.Locale.US, "%.1f Hz", t));
        }
        for (int i = 0; i < DCS.length; i++) {
            raw.add(i + 1);
            lab.add(String.format(java.util.Locale.US, "D%03dN", DCS[i]));
        }
        for (int i = 0; i < DCS.length; i++) {
            raw.add(i + 0x6A);
            lab.add(String.format(java.util.Locale.US, "D%03dI", DCS[i]));
        }
        RAW = raw.stream().mapToInt(Integer::intValue).toArray();
        LABELS = lab.toArray(new String[0]);
    }

    public static String label(int raw) {
        if (raw == 0 || raw == 0xFFFF) return "Off";
        if (raw >= 0x258) return String.format(java.util.Locale.US, "%.1f Hz", raw / 10.0);
        if (raw > 0x69 && raw - 0x6A < DCS.length) return String.format(java.util.Locale.US, "D%03dI", DCS[raw - 0x6A]);
        if (raw >= 1 && raw - 1 < DCS.length) return String.format(java.util.Locale.US, "D%03dN", DCS[raw - 1]);
        return String.format("? %04X", raw);
    }

    /** Index in {@link #RAW} of a stored value, or -1 if the radio holds something CHIRP doesn't know. */
    public static int index(int raw) {
        if (raw == 0xFFFF) raw = 0;
        for (int i = 0; i < RAW.length; i++) if (RAW[i] == raw) return i;
        return -1;
    }
}
