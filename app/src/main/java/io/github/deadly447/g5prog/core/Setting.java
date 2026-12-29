package io.github.deadly447.g5prog.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One radio setting, from assets/settings.json (made from CHIRP's driver by tools/gen_settings.py), with how
 * to read and change it in an {@link Image}. A value the radio holds that CHIRP has no name for is shown as
 * "Unknown" and left alone until it is changed.
 */
public final class Setting {
    public String group, key, label, doc, kind;
    public int offset, len, max, lsb, bits = 8;
    public String[] options;
    public final Map<String, Integer> codes = new LinkedHashMap<>();

    public static final String DTMF = "0123456789ABCD*#";
    static final Charset GB2312 = Charset.forName("GB2312");

    public static List<Setting> load(String json) throws JSONException {
        JSONArray a = new JSONObject(json).getJSONArray("settings");
        List<Setting> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Setting s = new Setting();
            s.group = o.getString("group");
            s.key = o.getString("key");
            s.label = o.getString("label");
            s.doc = o.optString("doc", "");
            s.kind = o.getString("kind");
            s.offset = o.getInt("offset");
            s.len = o.optInt("len", 1);
            s.max = o.optInt("max", 0);
            s.lsb = o.optInt("lsb", 0);
            s.bits = o.optInt("bits", 8);
            JSONArray op = o.optJSONArray("options");
            if (op != null) {
                s.options = new String[op.length()];
                for (int j = 0; j < op.length(); j++) s.options[j] = op.getString(j);
            }
            JSONObject c = o.optJSONObject("codes");
            if (c != null) for (Iterator<String> it = c.keys(); it.hasNext(); ) {
                String k = it.next();
                s.codes.put(k, c.getInt(k));
            }
            out.add(s);
        }
        return out;
    }

    // ---- numbers: list, bool, skey ----

    public int raw(Image img) {
        int b = img.data[offset] & 0xFF;
        return (b >> lsb) & ((1 << bits) - 1);
    }

    public void setRaw(Image img, int v) {
        int mask = ((1 << bits) - 1) << lsb;
        int b = img.data[offset] & 0xFF;
        img.data[offset] = (byte) ((b & ~mask) | ((v << lsb) & mask));
    }

    /** For a list or side key: the choices offered. */
    public String[] choices() {
        if (kind.equals("list")) return options;
        if (kind.equals("skey")) return codes.keySet().toArray(new String[0]);
        if (kind.equals("bool")) return new String[]{"Off", "On"};
        return new String[0];
    }

    /** Index of the radio's value among {@link #choices()}, or -1 if CHIRP has no name for it. */
    public int choice(Image img) {
        int r = raw(img);
        switch (kind) {
            case "list": return r < options.length ? r : -1;
            case "bool": return r != 0 ? 1 : 0;
            case "skey":
                int i = 0;
                for (int c : codes.values()) {
                    if (c == r) return i;
                    i++;
                }
                return -1;
            default: return -1;
        }
    }

    public void choose(Image img, int i) {
        switch (kind) {
            case "list": setRaw(img, i); break;
            case "bool": setRaw(img, i != 0 ? 1 : 0); break;
            case "skey": setRaw(img, new ArrayList<>(codes.values()).get(i)); break;
            default: throw new IllegalStateException(key + " is not a choice");
        }
    }

    public boolean isText() {
        return kind.equals("dtmf") || kind.equals("name") || kind.equals("vfofreq") || kind.equals("vfooff");
    }

    // ---- text: dtmf, name, vfofreq, vfooff ----

    public String text(Image img) {
        byte[] d = Arrays.copyOfRange(img.data, offset, offset + len);
        switch (kind) {
            case "dtmf": {
                StringBuilder s = new StringBuilder();
                for (byte b : d) if ((b & 0xFF) < DTMF.length()) s.append(DTMF.charAt(b & 0xFF));
                return s.toString();
            }
            case "name": {
                int n = 0;
                while (n < d.length && d[n] != 0 && d[n] != (byte) 0xFF) n++;
                return new String(d, 0, n, GB2312).trim();
            }
            case "vfofreq": return digits(d) < 0 ? "" : Channel.mhz(digits(d) * 10);
            case "vfooff": return digits(d) < 0 ? "" : Channel.mhz(digits(d) * 1000);
            default: throw new IllegalStateException(key + " is not text");
        }
    }

    /** Sets the text; returns null, or why it can't be set. */
    public String setText(Image img, String t) {
        t = t.trim();
        byte[] d = new byte[len];
        switch (kind) {
            case "dtmf":
                t = t.toUpperCase(java.util.Locale.US);
                if (t.length() > max) return "At most " + max + " digits";
                Arrays.fill(d, (byte) 0xFF);
                for (int i = 0; i < t.length(); i++) {
                    int k = DTMF.indexOf(t.charAt(i));
                    if (k < 0) return "Only 0-9, A-D, * and #";
                    d[i] = (byte) k;
                }
                break;
            case "name": {
                byte[] b = t.getBytes(GB2312);
                if (b.length > max) return "At most " + max + " bytes (" + max + " letters, " + max / 2 + " Chinese)";
                Arrays.fill(d, (byte) 0xFF);
                System.arraycopy(b, 0, d, 0, b.length);
                break;
            }
            case "vfofreq": {
                long hz = Channel.parseMhz(t);
                if (hz < 0 || !Channel.inBand(hz)) return "Not a frequency in the radio's bands";
                if (hz % 10 != 0) return "Use 10 Hz steps";
                setDigits(d, hz / 10);
                break;
            }
            case "vfooff": {
                long hz = Channel.parseMhz(t);
                if (hz < 0 || hz > 999_999_000L) return "0 to 999.999 MHz";
                if (hz % 1000 != 0) return "Use 1 kHz steps";
                setDigits(d, hz / 1000);
                break;
            }
            default: throw new IllegalStateException(key + " is not text");
        }
        System.arraycopy(d, 0, img.data, offset, len);
        return null;
    }

    /** The value as one line, for the settings list. */
    public String show(Image img) {
        if (isText()) {
            String t = text(img);
            return t.isEmpty() ? "(none)" : t;
        }
        int c = choice(img);
        return c >= 0 ? choices()[c] : String.format(java.util.Locale.US, "Unknown (%d)", raw(img));
    }

    static long digits(byte[] d) {
        long v = 0;
        for (byte b : d) {
            if ((b & 0xFF) > 9) return -1;
            v = v * 10 + b;
        }
        return v;
    }

    static void setDigits(byte[] d, long v) {
        for (int i = d.length - 1; i >= 0; i--) {
            d[i] = (byte) (v % 10);
            v /= 10;
        }
    }
}
