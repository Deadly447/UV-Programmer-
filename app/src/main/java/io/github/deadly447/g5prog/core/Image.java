package io.github.deadly447.g5prog.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/**
 * The radio's memory as CHIRP keeps it for the UV-5G Mini: three areas of the radio, one after the other.
 *
 * <pre>
 *   radio 0x0000, 0x8040 bytes  -> image 0x0000  channels 1-999 (32 bytes each), VFO A and B at image 0x8000
 *   radio 0x9000, 0x0040 bytes  -> image 0x8040  settings
 *   radio 0xA000, 0x01C0 bytes  -> image 0x8080  ANI, signal codes and names, up and down codes
 * </pre>
 *
 * A CHIRP .img file is these 0x8240 bytes, then CHIRP's marker and a base64 JSON note of the model. Files
 * saved here open in CHIRP as a UV-5G Mini, and CHIRP's files open here.
 */
public final class Image {
    public static final int[] STARTS = {0x0000, 0x9000, 0xA000};
    public static final int[] SIZES = {0x8040, 0x0040, 0x01C0};
    public static final int SIZE = 0x8240;

    public static final int CHANNELS = 999;
    public static final int CHANNEL_SIZE = 32;
    public static final int VFO_A = 0x8000, VFO_B = 0x8020;
    public static final int SETTINGS = 0x8040;

    static final byte[] MAGIC = {0x00, (byte) 0xFF, 'c', 'h', 'i', 'r', 'p', (byte) 0xEE, 'i', 'm', 'g', 0x00, 0x01};
    static final String META = "{\"rclass\": \"UV5GMini\", \"vendor\": \"Baofeng\", \"model\": \"UV-5G Mini\", "
            + "\"variant\": \"\", \"chirp_version\": \"py3dev\"}";

    public final byte[] data;

    public Image(byte[] data) {
        if (data.length != SIZE) throw new IllegalArgumentException("image is " + data.length + " bytes, not " + SIZE);
        this.data = data;
    }

    public Image copy() { return new Image(data.clone()); }

    /** Image offset of channel n (1-999). */
    public static int channelOffset(int n) {
        if (n < 1 || n > CHANNELS) throw new IllegalArgumentException("channel " + n);
        return (n - 1) * CHANNEL_SIZE;
    }

    /** The file CHIRP would save: the bytes, then its marker and model note. */
    public byte[] toImg() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(data, 0, data.length);
        o.write(MAGIC, 0, MAGIC.length);
        byte[] m = Base64.getEncoder().encode(META.getBytes(StandardCharsets.UTF_8));
        o.write(m, 0, m.length);
        return o.toByteArray();
    }

    /**
     * Reads a CHIRP .img (or a bare 0x8240-byte dump). A file with CHIRP's model note must name the UV-5G Mini:
     * images of other radios have other layouts and would scramble this one's memory if written to it.
     */
    public static Image fromImg(byte[] file) throws IOException {
        int at = indexOf(file, MAGIC);
        byte[] body = at < 0 ? file : Arrays.copyOf(file, at);
        if (at >= 0) {
            String meta;
            try {
                meta = new String(Base64.getDecoder().decode(
                        new String(Arrays.copyOfRange(file, at + MAGIC.length, file.length), StandardCharsets.US_ASCII).trim()),
                        StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                throw new IOException("The file's CHIRP note can't be read");
            }
            if (!meta.contains("\"UV-5G Mini\""))
                throw new IOException("This file is for another radio (" + model(meta) + "), not the UV-5G Mini");
        }
        if (body.length != SIZE)
            throw new IOException("This file is " + body.length + " bytes; a UV-5G Mini image is " + SIZE);
        return new Image(body);
    }

    static String model(String meta) {
        int i = meta.indexOf("\"model\"");
        if (i < 0) return "unknown model";
        int a = meta.indexOf('"', meta.indexOf(':', i) + 1), b = meta.indexOf('"', a + 1);
        return a > 0 && b > a ? meta.substring(a + 1, b) : "unknown model";
    }

    static int indexOf(byte[] h, byte[] n) {
        outer:
        for (int i = 0; i <= h.length - n.length; i++) {
            for (int j = 0; j < n.length; j++) if (h[i + j] != n[j]) continue outer;
            return i;
        }
        return -1;
    }

    /** Count of differing bytes, for a read-back check. */
    public int diff(Image o) {
        int n = 0;
        for (int i = 0; i < SIZE; i++) if (data[i] != o.data[i]) n++;
        return n;
    }
}
