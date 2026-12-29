package io.github.deadly447.g5prog.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** CSV import against CHIRP's own import into a UV-5G Mini (tools/chirp_csv_golden.py), byte for byte. */
public class CsvImportTest {

    static Image importFile(String name, CsvImport.Plan[] out) throws Exception {
        Image img = Image.fromImg(CloneTest.res("Baofeng_UV-5G_Mini.img"));
        CsvImport.Parsed p = CsvImport.parse(new String(CloneTest.res("csv/" + name + ".csv"), StandardCharsets.UTF_8));
        CsvImport.Plan plan = CsvImport.plan(img, p);
        CsvImport.apply(img, plan);
        if (out != null) out[0] = plan;
        return img;
    }

    @Test public void matchesChirpByteForByte() throws Exception {
        for (String name : new String[]{"edge", "minimal", "repeaterbook", "route"}) {
            CsvImport.Plan[] plan = new CsvImport.Plan[1];
            Image img = importFile(name, plan);
            byte[] want = CloneTest.res("csv/" + name + ".bin");
            for (int i = 0; i < Image.SIZE; i++)
                assertEquals(name + String.format(" byte %04X (channel %d)", i, i / 32 + 1), want[i], img.data[i]);

            JSONObject g = new JSONObject(new String(CloneTest.res("csv/" + name + ".json")));
            JSONArray placed = g.getJSONArray("placed");
            assertEquals(name + " placed", placed.length(), plan[0].placed.size());
            for (int i = 0; i < placed.length(); i++) {
                assertEquals(name, placed.getJSONObject(i).getInt("location"), plan[0].placed.get(i).row.location);
                assertEquals(name, placed.getJSONObject(i).getInt("channel"), plan[0].placed.get(i).channel.number);
            }
            assertEquals(name + " refused " + plan[0].refused, g.getJSONArray("refused").length(), plan[0].refused.size());
        }
    }

    @Test public void neverTouchesChannelsInUseOrGmrs() throws Exception {
        Image before = Image.fromImg(CloneTest.res("Baofeng_UV-5G_Mini.img"));
        Image after = importFile("route", null);
        for (int n = 1; n <= Image.CHANNELS; n++) {
            if (Channel.read(before, n).empty) continue;
            int o = Image.channelOffset(n);
            for (int i = o; i < o + Image.CHANNEL_SIZE; i++) assertEquals("channel " + n, before.data[i], after.data[i]);
        }
    }

    /** CHIRP puts every row of a file without Location at 0, keeping only the last; here all are imported. */
    @Test public void fileWithoutLocationImportsEveryRowInOrder() throws Exception {
        CsvImport.Plan[] plan = new CsvImport.Plan[1];
        Image img = importFile("nolocation", plan);
        List<String> names = new ArrayList<>();
        for (CsvImport.Placed p : plan[0].placed) names.add(p.channel.number + " " + p.channel.name);
        assertEquals("[31 NL1, 32 NL2, 33 NL3, 34 NL4]", names.toString());
        assertEquals(146_940_000L, Channel.read(img, 33).rxHz);
        assertEquals("-", Channel.read(img, 33).duplex());
    }

    @Test public void fullRadioRefusesTheRest() throws Exception {
        Image img = Image.fromImg(CloneTest.res("Baofeng_UV-5G_Mini.img"));
        for (int n = 31; n <= 998; n++) System.arraycopy(img.data, 0, img.data, Image.channelOffset(n), Image.CHANNEL_SIZE);
        CsvImport.Plan plan = CsvImport.plan(img, CsvImport.parse(new String(CloneTest.res("csv/minimal.csv"),
                StandardCharsets.UTF_8)));
        assertEquals(1, plan.placed.size());
        assertEquals(999, plan.placed.get(0).channel.number);
        assertTrue(plan.refused.get(0).reason.contains("no empty channel"));
    }
}
