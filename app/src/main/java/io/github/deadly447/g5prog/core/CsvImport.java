package io.github.deadly447.g5prog.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Channels from a CHIRP CSV file (CHIRP's own export, RepeaterBook's CHIRP export, or any file with CHIRP's
 * column names), imported the way CHIRP imports a CSV into the UV-5G Mini: its generic CSV reader,
 * import_logic.import_mem, the radio's validate_memory and the driver's set_memory. Each row goes into the next
 * empty channel from 31 up; channels in use and the GMRS channels 1-30 are never changed. The tests check every
 * byte against CHIRP itself (tools/chirp_csv_golden.py).
 *
 * Adapted from H9 OPS's CsvImport (the TD-H9 version of the same thing).
 *
 * One difference from CHIRP: a file without a Location column. CHIRP's reader gives every row location 0, so
 * only the last row survives; here every row is imported, in file order.
 *
 * Nothing reaches the radio here: {@link #apply} changes an image, and the app writes it when asked.
 */
public final class CsvImport {
    private CsvImport() { }

    public static final int FIRST = 31;

    static final double[] TONES = Tones.CTCSS;
    static final List<String> CHIRP_CROSS = Arrays.asList("Tone->Tone", "DTCS->", "->DTCS",
            "Tone->DTCS", "DTCS->Tone", "->Tone", "DTCS->DTCS", "Tone->");
    /** The radio's valid_cross_modes (CHIRP's list without "Tone->"). */
    static final List<String> RADIO_CROSS = CHIRP_CROSS.subList(0, 7);
    static final List<String> TMODES = Arrays.asList("", "Tone", "TSQL", "DTCS", "Cross");
    static final List<String> MODES = Arrays.asList("NFM", "FM", "AM");
    static final List<String> POLS = Arrays.asList("NN", "RN", "NR", "RR");
    static final List<String> CHIRP_TMODES = Arrays.asList("", "Tone", "TSQL", "DTCS", "DTCS-R",
            "TSQL-R", "Cross");
    static final List<String> CHIRP_MODES = Arrays.asList("WFM", "FM", "NFM", "AM", "NAM", "DV",
            "USB", "LSB", "CW", "RTTY", "DIG", "PKT", "NCW", "NCWR", "CWR", "P25", "Auto", "RTTYR",
            "FSK", "FSKR", "DMR", "DN", "NXDN");
    static final List<String> CHIRP_DUPLEXES = Arrays.asList("", "+", "-", "split", "off");
    static final List<String> SKIPS = Arrays.asList("", "S", "P");
    /** The driver's STEPS (valid_tuning_steps). */
    static final double[] STEPS = {2.5, 5.0, 6.25, 8.33, 10.0, 12.5, 20.0, 25.0, 50.0};
    static final double DEFAULT_WATTS = 50;                // generic_csv DEFAULT_POWER_LEVEL
    /** POWER_LEVELS: High 5 W, Low 1 W (index = the channel's power bit). */
    static final double[] LEVEL_WATTS = {5, 1};

    /** A row as CHIRP's Memory holds it after the CSV reader. */
    public static final class Mem {
        public long freq, offset = 600_000;
        public String name = "", duplex = "", tmode = "", pol = "NN", cross = "Tone->Tone",
                mode = "FM", skip = "", comment = "";
        public double rtone = 88.5, ctone = 88.5, tstep = 5.0, watts = DEFAULT_WATTS;
        public int dtcs = 23, rxDtcs = 23;
    }

    /** A row of the file that holds a channel. */
    public static final class Row {
        /** File line it starts on. */
        public final int line;
        /** The CSV's Location (or the row's place in the file when it has no Location). */
        public final int location;
        public final Mem mem;
        Row(int line, int location, Mem mem) {
            this.line = line; this.location = location; this.mem = mem;
        }
    }

    /** A line that couldn't be read, or a row that wasn't imported. */
    public static final class Problem {
        public final int line;
        public final String name, reason;
        Problem(int line, String name, String reason) {
            this.line = line; this.name = name; this.reason = reason;
        }
        @Override public String toString() {
            return "Line " + line + (name == null || name.isEmpty() ? "" : " (" + name + ")") + ": " + reason;
        }
    }

    public static final class Parsed {
        /** In CHIRP's order: by Location (a later row with the same Location wins). */
        public final List<Row> rows = new ArrayList<>();
        public final List<Problem> unreadable = new ArrayList<>();
        /** Rows dropped because a later row has the same Location. */
        public final List<Problem> replaced = new ArrayList<>();
        public boolean numbered = true;
    }

    public static final class Placed {
        public final Row row;
        public final Channel channel;
        Placed(Row row, Channel channel) { this.row = row; this.channel = channel; }
    }

    public static final class Plan {
        public final List<Placed> placed = new ArrayList<>();
        public final List<Problem> refused = new ArrayList<>();
    }

    /** The radio can't hold a row (CHIRP's DestNotCompatible). */
    static final class Refused extends Exception {
        Refused(String why) { super(why); }
    }

    // ---- reading ----

    public static Parsed parse(String text) {
        Parsed p = new Parsed();
        List<String> header = null;
        TreeMap<Integer, Row> byLocation = new TreeMap<>();
        boolean hasR = false, hasC = false;
        int place = 0;
        for (Csv.Record rec : Csv.read(text)) {
            List<String> f = rec.fields;
            if (!f.isEmpty() && f.get(0).startsWith("#")) continue;
            if (header == null) {
                header = f;
                hasR = header.contains("rToneFreq");
                hasC = header.contains("cToneFreq");
                p.numbered = header.contains("Location");
                continue;
            }
            if (rec.blank()) continue;
            String rowName = header.contains("Name") && header.indexOf("Name") < f.size() ? f.get(header.indexOf("Name")) : "";
            if (f.size() < header.size()) {
                p.unreadable.add(new Problem(rec.line, rowName, "it has " + f.size()
                        + " columns, the header has " + header.size()));
                continue;
            }
            Mem m = new Mem();
            Integer loc = null;
            boolean locGiven = false;
            String bad = null;
            for (String col : header) {
                String v = f.get(header.indexOf(col));
                try {
                    // Memory.__setattr__ checks these while CHIRP reads the file
                    switch (col) {
                        case "Location": locGiven = true; loc = pyIntOrNull(v); break;
                        case "Name": m.name = v; break;
                        case "Frequency": m.freq = parseFreq(v); break;
                        case "Duplex": m.duplex = oneOf(v, CHIRP_DUPLEXES, "duplex"); break;
                        case "Offset": m.offset = parseFreq(v); break;
                        case "Tone": m.tmode = oneOf(v, CHIRP_TMODES, "tone mode"); break;
                        case "rToneFreq": m.rtone = tone(v); break;
                        case "cToneFreq": m.ctone = tone(v); break;
                        case "DtcsCode": m.dtcs = dcs(v); break;
                        case "DtcsPolarity": m.pol = oneOf(v, POLS, "DCS polarity"); break;
                        case "RxDtcsCode": m.rxDtcs = dcs(v); break;
                        case "CrossMode": m.cross = oneOf(v, CHIRP_CROSS, "cross mode"); break;
                        case "Mode": m.mode = oneOf(v, CHIRP_MODES, "mode"); break;
                        case "TStep": m.tstep = pyFloat(v); break;
                        case "Skip": m.skip = oneOf(v, SKIPS, "skip"); break;
                        case "Power": m.watts = parsePower(v); break;
                        case "Comment": m.comment = v; break;
                        default: break;
                    }
                } catch (IllegalArgumentException e) {
                    bad = col + ": " + (e.getMessage() == null ? "can't read \"" + v + "\"" : e.getMessage());
                    break;
                }
            }
            if (bad != null) {
                p.unreadable.add(new Problem(rec.line, rowName, bad));
                continue;
            }
            if (truncDbm(m.watts) == 0) m.watts = DEFAULT_WATTS;   // "if not mem.power"
            if (hasR && !hasC) m.ctone = m.rtone;                   // _clean_tmode
            else if (hasC && !hasR) m.rtone = m.ctone;
            if (m.freq == 0) continue;                              // CHIRP skips these
            if (!p.numbered) loc = place++;                         // file order (see the class note)
            else if (loc == null) {
                p.unreadable.add(new Problem(rec.line, rowName, locGiven ? "Location is empty" : "no Location"));
                continue;
            }
            Row row = new Row(rec.line, loc, m);
            Row old = byLocation.put(loc, row);
            if (old != null) p.replaced.add(new Problem(old.line, old.mem.name,
                    "line " + rec.line + " has the same Location (" + loc + ") and is used instead"));
        }
        p.rows.addAll(byLocation.values());
        return p;
    }

    // ---- placing ----

    /** Each row into the next channel from 31 up that was empty; a refused row takes none. */
    public static Plan plan(Image img, Parsed parsed) {
        Plan plan = new Plan();
        List<Integer> empties = new ArrayList<>();
        for (int n = FIRST; n <= Image.CHANNELS; n++) if (Channel.read(img, n).empty) empties.add(n);
        for (Row row : parsed.rows) {
            if (empties.isEmpty()) {
                plan.refused.add(new Problem(row.line, row.mem.name, "no empty channel left (31-999 are full)"));
                continue;
            }
            try {
                plan.placed.add(new Placed(row, toChannel(row.mem, empties.get(0))));
                empties.remove(0);
            } catch (Refused e) {
                plan.refused.add(new Problem(row.line, row.mem.name, e.getMessage()));
            }
        }
        return plan;
    }

    /** Writes the planned channels into the image, as CHIRP's import writes them. */
    public static void apply(Image img, Plan plan) {
        for (Placed p : plan.placed) p.channel.write(img);
    }

    // ---- one row ----

    /** import_logic.import_mem + the radio's validate_memory and the driver's set_memory. */
    static Channel toChannel(Mem src, int number) throws Refused {
        // _import_freq
        if (!inBandInclusive(src.freq)) throw new Refused(Channel.mhz(src.freq) + " MHz is outside the radio's bands");
        // _import_mode
        String mode = src.mode;
        if (mode.equals("Auto")) mode = src.freq > 0 && src.freq <= 136_000_000L ? "AM" : "FM";
        if (mode.equals("DV")) throw new Refused("D-STAR (DV) channels can't go on this radio");
        // validate_memory, in CHIRP's order
        if (!MODES.contains(mode)) throw new Refused("mode " + mode + " isn't one the radio has");
        if (!TMODES.contains(src.tmode)) throw new Refused("tone mode \"" + src.tmode + "\" isn't one the radio has");
        if (src.tmode.equals("Cross") && !RADIO_CROSS.contains(src.cross))
            throw new Refused("cross mode " + src.cross + " isn't one the radio has");
        for (double t : new double[]{src.rtone, src.ctone})
            if (indexOf(TONES, t) < 0) throw new Refused("tone " + fmt(t) + " isn't a standard CTCSS tone");
        for (int d : new int[]{src.dtcs, src.rxDtcs})
            if (!isDcs(d)) throw new Refused(String.format(Locale.US, "DCS code %03d isn't one the radio has", d));
        if (indexOf(STEPS, src.tstep) < 0) throw new Refused("tuning step " + fmt(src.tstep) + " kHz isn't one the radio has");
        if (!Channel.inBand(src.freq)) throw new Refused(Channel.mhz(src.freq) + " MHz is outside the radio's bands");
        Long tx = null;
        switch (src.duplex) {
            case "": tx = src.freq; break;
            case "split": tx = src.offset; break;
            case "+": tx = src.freq + src.offset; break;
            case "-": tx = src.freq - src.offset; break;
            default: break;   // off
        }
        if (!src.duplex.isEmpty() && tx != null && !Channel.inBand(tx))
            throw new Refused("transmit " + Channel.mhz(tx) + " MHz is outside the radio's bands");
        if (!onStep(src.freq)) throw new Refused(Channel.mhz(src.freq) + " MHz isn't on a step the radio has");
        if (src.freq >= 108_000_000L && src.freq <= 137_000_000L && src.freq % 25_000 == 20_000)
            throw new Refused(Channel.mhz(src.freq) + " MHz isn't a 25 or 8.33 kHz aircraft channel");
        if (tx != null && tx % 10 != 0) throw new Refused("transmit " + Channel.mhz(tx) + " MHz isn't in 10 Hz steps");
        // set_memory: a fresh record, then the fields; no extras in a CSV, so CHIRP's defaults for them
        Channel c = new Channel();
        c.number = number;
        c.empty = false;
        c.rxHz = src.freq;
        c.txHz = tx == null ? -1 : tx;
        c.name = filterName(src.name);
        int[] t = splitTones(src);
        c.txTone = t[0];
        c.rxTone = t[1];
        c.narrow = mode.equals("NFM");
        c.lowPower = closestPower(src.watts) == 1;
        c.scan = !src.skip.equals("S");
        return c;
    }

    static boolean inBandInclusive(long hz) {
        for (long[] b : Channel.BANDS) if (hz >= b[0] && hz <= b[1]) return true;
        return false;
    }

    /** chirp_common.required_step with the driver's STEPS. */
    static boolean onStep(long f) {
        for (int s : new int[]{2500, 5000, 6250, 10000, 12500, 20000, 25000, 50000}) if (f % s == 0) return true;
        long r = f % 25000;
        return r == 8330 || r == 8333 || r == 16660 || r == 16666;
    }

    /** chirp_common.split_tone_encode, as the radio's raw values: {transmit, receive}. */
    static int[] splitTones(Mem m) {
        String txMode = "", rxMode = "";
        double txT = 0, rxT = 0;
        int txD = 0, rxD = 0;
        switch (m.tmode) {
            case "Tone": txMode = "Tone"; txT = m.rtone; break;
            case "TSQL": txMode = rxMode = "Tone"; txT = rxT = m.ctone; break;
            case "DTCS": txMode = rxMode = "DTCS"; txD = rxD = m.dtcs; break;
            case "Cross": {
                String[] parts = m.cross.split("->", -1);
                txMode = parts[0];
                rxMode = parts[1];
                txT = m.rtone; txD = m.dtcs;
                rxT = m.ctone; rxD = m.rxDtcs;
                break;
            }
            default: break;
        }
        return new int[]{raw(txMode, txT, txD, m.pol.charAt(0)), raw(rxMode, rxT, rxD, m.pol.charAt(1))};
    }

    /** encode_tone. */
    static int raw(String mode, double t, int d, char pol) {
        if (mode.equals("Tone")) return (int) (t * 10);
        if (mode.equals("DTCS")) {
            int i = 0;
            while (Tones.DCS[i] != d) i++;
            return pol == 'R' ? i + 1 + 0x69 : i + 1;
        }
        return 0;
    }

    /** filter_name: the first 12 characters, less any the radio can't show. */
    static String filterName(String name) {
        String s = name.length() > Channel.NAME_LEN ? name.substring(0, Channel.NAME_LEN) : name;
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) if (Channel.NAME_CHARS.indexOf(ch) >= 0) b.append(ch);
        return b.toString();
    }

    /** import_logic.find_closest_power, on dBm cut to whole numbers as CHIRP does. Returns 0 High, 1 Low. */
    static int closestPower(double watts) {
        double needle = roundedWatts(truncDbm(watts));
        int best = 0;
        double bestDelta = Double.MAX_VALUE;
        for (int i = 0; i < LEVEL_WATTS.length; i++) {
            double d = Math.abs(needle - roundedWatts(truncDbm(LEVEL_WATTS[i])));
            if (d < bestDelta) { bestDelta = d; best = i; }
        }
        return best;
    }

    static int truncDbm(double watts) { return (int) (10 * Math.log10(watts) + 30); }

    static double roundedWatts(int dbm) {
        return new java.math.BigDecimal(Math.pow(10, dbm / 10.0) / 1000)
                .setScale(1, java.math.RoundingMode.HALF_EVEN).doubleValue();
    }

    // ---- Python's conversions, as CHIRP's reader uses them ----

    /** chirp_common.parse_freq. */
    static long parseFreq(String s) {
        s = s.trim();
        if (s.isEmpty()) return 0;
        if (s.endsWith(" MHz")) return parseFreq(s.split(" ")[0]);
        if (s.endsWith(" kHz")) return pyInt(s.split(" ")[0]) * 1000;
        if (s.contains(".")) {
            String[] p = s.split("\\.", -1);
            if (p.length != 2) throw new IllegalArgumentException("can't read frequency \"" + s + "\"");
            String mhz = p[0].isEmpty() ? "0" : p[0];
            String khz = p[1];
            while (khz.length() < 6) khz += "0";
            if (khz.length() > 6) throw new IllegalArgumentException("frequency \"" + s + "\" has more than 6 decimals");
            return pyInt(mhz) * 1_000_000L + pyInt(khz);
        }
        return pyInt(s) * 1_000_000L;
    }

    /** chirp_common.parse_power: watts. */
    static double parsePower(String s) {
        if (!s.isEmpty() && s.chars().allMatch(Character::isDigit)) return check(Long.parseLong(s), s);
        Matcher m = Pattern.compile("^\\s*([0-9.]+)\\s*([Ww]?)\\s*$").matcher(s);
        if (!m.matches()) throw new IllegalArgumentException("can't read power \"" + s + "\"");
        return check(pyFloat(m.group(1)), s);
    }

    private static double check(double w, String s) {
        if (!(w > 0)) throw new IllegalArgumentException("power \"" + s + "\" must be more than 0");
        return w;
    }

    private static final Pattern INT = Pattern.compile("^\\s*[+-]?\\d+\\s*$");
    private static final Pattern FLOAT = Pattern.compile("^\\s*[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?\\s*$");

    static long pyInt(String s) {
        if (!INT.matcher(s).matches()) throw new IllegalArgumentException("can't read number \"" + s + "\"");
        return Long.parseLong(s.trim().replace("+", ""));
    }

    static Integer pyIntOrNull(String s) { return s.isEmpty() ? null : (int) pyInt(s); }

    static double pyFloat(String s) {
        String t = s.trim().toLowerCase(Locale.US);
        if (t.matches("[+-]?(inf|infinity)")) return t.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        if (t.matches("[+-]?nan")) return Double.NaN;
        if (!FLOAT.matcher(s).matches()) throw new IllegalArgumentException("can't read number \"" + s + "\"");
        return Double.parseDouble(s.trim());
    }

    static String oneOf(String v, List<String> valid, String what) {
        if (!valid.contains(v)) throw new IllegalArgumentException(what + " \"" + v + "\" isn't one CHIRP knows");
        return v;
    }

    /** VALIDTONE: a number between 50 and 300. */
    static double tone(String v) {
        double t = pyFloat(v);
        if (!(t > 50 && t < 300)) throw new IllegalArgumentException("tone " + v + " isn't between 50 and 300");
        return t;
    }

    /** ALL_DTCS_CODES: three octal digits. */
    static int dcs(String v) {
        Integer d = pyIntOrNull(v);
        if (d == null || d < 0 || d > 777 || d % 10 > 7 || d / 10 % 10 > 7)
            throw new IllegalArgumentException("DCS code \"" + v + "\" isn't three octal digits");
        return d;
    }

    static int indexOf(double[] a, double v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return -1;
    }

    static boolean isDcs(int d) {
        for (int c : Tones.DCS) if (c == d) return true;
        return false;
    }

    static String fmt(double v) {
        return v == Math.rint(v) ? String.format(Locale.US, "%.1f", v) : String.valueOf(v);
    }
}
