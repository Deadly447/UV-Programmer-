package io.github.deadly447.g5prog.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The app against CHIRP itself: images made and read by CHIRP's UV-5G Mini driver (tools/chirp_expect.py,
 * tools/chirp_make_test_image.py). Decoding must agree with CHIRP on every channel and setting, and the app
 * writing the same changes must give the same bytes CHIRP wrote.
 */
public class ChirpParityTest {

    static List<Setting> settings() throws Exception {
        String root = System.getProperty("user.dir");
        java.io.File f = new java.io.File(root, "src/main/assets/settings.json");
        if (!f.exists()) f = new java.io.File(root, "app/src/main/assets/settings.json");
        return Setting.load(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    @Test public void channelsDecodeLikeChirp() throws Exception {
        for (String[] p : new String[][]{{"Baofeng_UV-5G_Mini.img", "chirp_expect.json"},
                {"chirp_made.img", "chirp_made_expect.json"}}) {
            Image img = Image.fromImg(CloneTest.res(p[0]));
            JSONObject chans = new JSONObject(new String(CloneTest.res(p[1]))).getJSONObject("channels");
            int seen = 0;
            for (int n = 1; n <= Image.CHANNELS; n++) {
                Channel c = Channel.read(img, n);
                String k = String.valueOf(n);
                if (!chans.has(k)) {
                    assertTrue(p[0] + " ch " + n + " should be empty", c.empty);
                    continue;
                }
                seen++;
                JSONObject e = chans.getJSONObject(k);
                String at = p[0] + " ch " + n;
                assertFalse(at, c.empty);
                assertEquals(at, e.getLong("freq"), c.rxHz);
                assertEquals(at, e.getString("duplex"), c.duplex());
                long off = c.txHz < 0 ? 0 : c.duplex().equals("split") ? c.txHz : Math.abs(c.txHz - c.rxHz);
                assertEquals(at, e.getLong("offset"), off);
                assertEquals(at + " tx tone", e.getString("tx"), Tones.label(c.txTone));
                assertEquals(at + " rx tone", e.getString("rx"), Tones.label(c.rxTone));
                assertEquals(at, e.getString("mode"), c.mode());
                assertEquals(at, e.getString("power"), c.lowPower ? "Low" : "High");
                assertEquals(at, e.getString("name"), c.name);
                assertEquals(at, e.getString("skip"), c.scan ? "" : "S");
                JSONObject x = e.getJSONObject("extra");
                assertEquals(at, x.getString("bcl"), c.bcl ? "True" : "False");
                assertEquals(at, x.getString("pttid"), Channel.PTT_ID[c.pttId]);
                assertEquals(at, x.getString("scode"), String.valueOf(c.sCode + 1));
            }
            assertEquals(chans.length(), seen);
        }
    }

    @Test public void settingsDecodeLikeChirp() throws Exception {
        List<Setting> all = settings();
        assertEquals(98, all.size());
        for (String[] p : new String[][]{{"Baofeng_UV-5G_Mini.img", "chirp_expect.json"},
                {"chirp_made.img", "chirp_made_expect.json"}}) {
            Image img = Image.fromImg(CloneTest.res(p[0]));
            JSONObject want = new JSONObject(new String(CloneTest.res(p[1]))).getJSONObject("settings");
            for (Setting s : all) {
                String w = want.getString(s.key).trim(), at = p[0] + " " + s.key;
                switch (s.kind) {
                    case "bool": assertEquals(at, w, s.choice(img) == 1 ? "True" : "False"); break;
                    case "list": case "skey": assertEquals(at, w, s.show(img)); break;
                    case "vfofreq": case "vfooff":
                        assertEquals(at, 0, new BigDecimal(w).compareTo(new BigDecimal(s.text(img))));
                        break;
                    default: assertEquals(at, w, s.text(img));
                }
            }
        }
    }

    /** Same edits as tools/chirp_make_test_image.py, done by the app: the bytes must match CHIRP's. */
    @Test public void writingGivesChirpsBytes() throws Exception {
        Image img = Image.fromImg(CloneTest.res("Baofeng_UV-5G_Mini.img"));
        Image chirp = Image.fromImg(CloneTest.res("chirp_made.img"));
        JSONObject made = new JSONObject(new String(CloneTest.res("chirp_made_cases.json")));
        JSONObject exp = new JSONObject(new String(CloneTest.res("chirp_made_expect.json"))).getJSONObject("channels");
        JSONArray cases = made.getJSONArray("cases");
        for (int i = 0; i < cases.length(); i++) {
            JSONArray k = cases.getJSONArray(i);
            int n = k.getInt(0);
            JSONObject e = exp.getJSONObject(String.valueOf(n));
            Channel c = Channel.read(img, n);
            c.empty = false;
            c.rxHz = k.getLong(1);
            String dup = k.getString(2);
            long off = k.getLong(3);
            c.txHz = dup.equals("off") ? -1 : dup.equals("split") ? off : dup.equals("+") ? c.rxHz + off
                    : dup.equals("-") ? c.rxHz - off : c.rxHz;
            c.txTone = Tones.RAW[java.util.Arrays.asList(Tones.LABELS).indexOf(e.getString("tx"))];
            c.rxTone = Tones.RAW[java.util.Arrays.asList(Tones.LABELS).indexOf(e.getString("rx"))];
            c.narrow = k.getString(11).equals("NFM");
            c.lowPower = k.getInt(12) == 1;
            c.name = k.getString(13);
            c.scan = !k.getString(14).equals("S");
            c.bcl = k.getBoolean(15);
            c.pttId = java.util.Arrays.asList(Channel.PTT_ID).indexOf(k.getString(16));
            c.sCode = k.getInt(17);
            assertNull(c.check(null));
            c.write(img);
        }
        JSONObject want = made.getJSONObject("settings");
        for (Setting s : settings()) {
            if (!want.has(s.key)) continue;
            Object v = want.get(s.key);
            if (s.isText()) assertNull(s.key, s.setText(img, v.toString()));
            else if (v instanceof Boolean) s.choose(img, (Boolean) v ? 1 : 0);
            else s.choose(img, java.util.Arrays.asList(s.choices()).indexOf(v.toString()));
        }
        for (int i = 0; i < Image.SIZE; i++)
            assertEquals(String.format("byte %04X", i), chirp.data[i], img.data[i]);
    }

    @Test public void gmrsRulesHold() throws Exception {
        Image img = Image.fromImg(CloneTest.res("Baofeng_UV-5G_Mini.img"));
        Channel before = Channel.read(img, 9);
        Channel c = before.copy();
        c.rxHz = 146_520_000L;
        c.txHz = 146_520_000L;
        c.narrow = false;
        c.lowPower = false;
        assertNull(c.check(before));
        assertEquals(before.rxHz, c.rxHz);
        assertEquals(before.txHz, c.txHz);
        assertTrue(c.narrow);
        assertTrue(c.lowPower);

        Channel g = Channel.read(img, 20).copy();
        long rx = g.rxHz;
        g.rxHz = 440_000_000L;
        g.narrow = true;
        assertNull(g.check(Channel.read(img, 20)));
        assertEquals(rx, g.rxHz);
        assertTrue(g.narrow);                          // 15-30: only the frequency is fixed

        Channel free = Channel.read(img, 31);
        free.empty = false;
        free.rxHz = 600_000_000L;
        assertTrue(free.check(null).contains("outside"));
    }
}
