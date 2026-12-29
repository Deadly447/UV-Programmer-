package io.github.deadly447.g5prog.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;

public class CloneTest {

    static byte[] res(String name) throws IOException {
        try (java.io.InputStream in = CloneTest.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) throw new IOException("missing test resource " + name);
            return in.readAllBytes();
        }
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    @Test public void cryptMatchesChirp() throws Exception {
        JSONObject e = new JSONObject(new String(res("chirp_expect.json")));
        assertArrayEquals(unhex(e.getString("crypt_out")), Crypt.apply(unhex(e.getString("crypt_in"))));
        byte[] x = unhex(e.getString("crypt_in"));
        assertArrayEquals(x, Crypt.apply(Crypt.apply(x)));
    }

    @Test public void readsTheWholeRadio() throws Exception {
        Image img = Image.fromImg(res("chirp_made.img"));
        FakeRadio r = FakeRadio.holding(img);
        Image got = new Clone(r, null).read(null);
        assertArrayEquals(img.data, got.data);
        assertEquals(Image.SIZE / Clone.READ_BLOCK, r.reads);
    }

    @Test public void writesTheWholeRadioIn128ByteBlocksLikeChirp() throws Exception {
        Image img = Image.fromImg(res("chirp_made.img"));
        FakeRadio r = new FakeRadio();
        new Clone(r, null).write(img, null);
        assertArrayEquals(img.data, r.image().data);
        // CHIRP UV5RMini._upload over BLE: 0x8040 -> 257 blocks, 0x40 -> 1, 0x1C0 -> 4
        assertEquals(257 + 1 + 4, r.writes);
        // a short last block is padded with FF on the radio's side (0x8040-0x807F of area 0)
        for (int a = 0x8040; a < 0x8080; a++) assertEquals((byte) 0xFF, r.mem[a]);
    }

    @Test public void readBackAfterWriteIsTheSame() throws Exception {
        Image img = Image.fromImg(res("chirp_made.img"));
        FakeRadio r = FakeRadio.holding(Image.fromImg(res("Baofeng_UV-5G_Mini.img")));
        new Clone(r, null).write(img, null);
        assertEquals(0, new Clone(r, null).read(null).diff(img));
    }

    @Test public void helloReportsInfoAndRefusesWritesToV01() throws Exception {
        FakeRadio r = new FakeRadio();
        Clone.Info i = new Clone(r, null).hello();
        assertTrue(i.gmrsV05);
        assertArrayEquals(r.f, i.f);
        assertArrayEquals(r.m, i.m);

        FakeRadio old = new FakeRadio();
        old.acceptHello = Clone.HELLO_V01;
        Clone c = new Clone(old, null);
        c.timeoutMs = 50;
        c.read(null);                                    // reading is fine
        try {
            c.write(Image.fromImg(res("chirp_made.img")), null);
            fail("wrote to a V0.01 radio");
        } catch (RadioException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("V0.05"));
        }
        assertEquals(0, old.writes);
    }

    @Test public void silentRadioSaysWhatToCheck() {
        FakeRadio r = new FakeRadio();
        r.acceptHello = new byte[16];
        Clone c = new Clone(r, null);
        c.timeoutMs = 20;
        try {
            c.read(null);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Wireless CPS"));
        }
    }

    @Test public void imgFilesRoundTripAndForeignModelsAreRefused() throws Exception {
        Image img = Image.fromImg(res("chirp_made.img"));
        assertArrayEquals(img.data, Image.fromImg(img.toImg()).data);
        byte[] other = img.toImg();
        String s = new String(other, java.nio.charset.StandardCharsets.ISO_8859_1).replace(
                java.util.Base64.getEncoder().encodeToString(Image.META.getBytes()),
                java.util.Base64.getEncoder().encodeToString(Image.META.replace("UV-5G Mini", "UV-5R Mini").getBytes()));
        try {
            Image.fromImg(s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            fail("took a UV-5R Mini image");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("UV-5R Mini"));
        }
        try {
            Image.fromImg(Arrays.copyOf(img.data, 100));
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("bytes"));
        }
    }
}
