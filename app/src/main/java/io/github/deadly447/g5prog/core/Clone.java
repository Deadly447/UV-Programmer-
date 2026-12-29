package io.github.deadly447.g5prog.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Reading and writing the UV-5G Mini's memory: a port of CHIRP's UV-5R Mini / UV-5G Mini clone code
 * (baofeng_uv17Pro.py: _do_ident, _download, UV5RMini._upload).
 *
 * <pre>
 *   hello   "PROGRAMGMRS5RMIU" (firmware V0.05)  -> 06      ("PROGRAMCOLORPROU" on V0.01, read only)
 *   then    "F" -> 16 bytes, "M" -> 15 bytes, "SEND!..." -> 1 byte   (the radio's band and model info)
 *   read    'R' addr16 len8                       -> 'R' addr16 len8 + len scrambled bytes   (64-byte blocks)
 *   write   'W' addr16 len8 + len scrambled bytes  -> 06   (128-byte blocks over Bluetooth, padded with FF)
 * </pre>
 */
public final class Clone {
    public static final byte[] HELLO_V05 = "PROGRAMGMRS5RMIU".getBytes(StandardCharsets.US_ASCII);
    public static final byte[] HELLO_V01 = "PROGRAMCOLORPROU".getBytes(StandardCharsets.US_ASCII);
    static final byte[] SEND = {'S', 'E', 'N', 'D', '!', 0x05, 0x0D, 0x01, 0x01, 0x01, 0x04, 0x11, 0x08, 0x05, 0x0D,
            0x0D, 0x01, 0x11, 0x0F, 0x09, 0x12, 0x09, 0x10, 0x04, 0x00};
    public static final int READ_BLOCK = 0x40;
    public static final int WRITE_BLOCK = 0x80;
    static final byte ACK = 0x06;

    public interface Progress { void at(int done, int total); }

    /** What the radio said about itself during the hello. */
    public static final class Info {
        public byte[] hello, f, m;
        /** The radio answered the V0.05 GMRS hello (writes are allowed only then). */
        public boolean gmrsV05;
    }

    private final Link link;
    private final Trace trace;
    public int timeoutMs = 2500;
    /** The radio's answers at the last hello. */
    public Info info;

    public Clone(Link link, Trace trace) {
        this.link = link;
        this.trace = trace == null ? Trace.NONE : trace;
    }

    private byte[] exact(int n, String what) throws IOException {
        byte[] b = link.read(n, timeoutMs);
        if (b.length != n)
            throw new RadioException(b.length == 0 ? "No answer from the radio (" + what + ")"
                    : "Short answer from the radio (" + what + ": " + b.length + " of " + n + " bytes)");
        return b;
    }

    /** Puts the radio in programming mode. Tries the V0.05 GMRS hello, then V0.01's, as CHIRP does. */
    public Info hello() throws IOException {
        Info info = new Info();
        boolean sawData = false;
        for (byte[] h : new byte[][]{HELLO_V05, HELLO_V01}) {
            link.clearInput();
            trace.note("hello " + new String(h, StandardCharsets.US_ASCII));
            link.write(h);
            byte[] a = link.read(1, timeoutMs);
            if (a.length == 0) continue;
            sawData = true;
            if (a[0] != ACK) {
                trace.note("hello answered " + Hex.of(a));
                continue;
            }
            info.hello = h;
            this.info = info;
            info.gmrsV05 = h == HELLO_V05;
            link.write(new byte[]{'F'});
            info.f = exact(16, "F");
            link.write(new byte[]{'M'});
            info.m = exact(15, "M");
            link.write(SEND);
            exact(1, "SEND");
            trace.note("F " + Hex.of(info.f) + " M " + Hex.of(info.m));
            return info;
        }
        throw new RadioException(sawData ? "The radio answered, but not as a UV-5G Mini"
                : "No answer from the radio. Is Wireless CPS (Bluetooth programming) on in its menu? "
                + "If the radio was just read or written, turn it off and on first.");
    }

    public Image read(Progress p) throws IOException {
        hello();
        byte[] out = new byte[Image.SIZE];
        int at = 0, total = Image.SIZE / READ_BLOCK;
        for (int r = 0; r < Image.STARTS.length; r++) {
            for (int addr = Image.STARTS[r]; addr < Image.STARTS[r] + Image.SIZES[r]; addr += READ_BLOCK) {
                link.write(frame('R', addr, READ_BLOCK, null));
                byte[] d = exact(4 + READ_BLOCK, String.format("block %04X", addr));
                if (d[0] != 'R' || (((d[1] & 0xFF) << 8) | (d[2] & 0xFF)) != addr || (d[3] & 0xFF) != READ_BLOCK)
                    throw new RadioException(String.format("The radio sent block %s for %04X", Hex.of(Arrays.copyOf(d, 4)), addr));
                System.arraycopy(Crypt.apply(Arrays.copyOfRange(d, 4, d.length)), 0, out, at, READ_BLOCK);
                at += READ_BLOCK;
                if (p != null) p.at(at / READ_BLOCK, total);
            }
        }
        return new Image(out);
    }

    /** Writes the whole image. Refuses unless the radio answers the UV-5G Mini V0.05 hello. */
    public void write(Image img, Progress p) throws IOException {
        Info info = hello();
        if (!info.gmrsV05)
            throw new RadioException("This radio answered the older V0.01 hello. Writing is only allowed to a "
                    + "UV-5G Mini on V0.05, the firmware this app was made for.");
        int total = 0;
        for (int s : Image.SIZES) total += (s + WRITE_BLOCK - 1) / WRITE_BLOCK;
        int done = 0, at = 0;
        for (int r = 0; r < Image.STARTS.length; r++) {
            int end = Image.STARTS[r] + Image.SIZES[r];
            for (int addr = Image.STARTS[r]; addr < end; addr += WRITE_BLOCK) {
                int n = Math.min(WRITE_BLOCK, end - addr);
                byte[] block = new byte[WRITE_BLOCK];
                Arrays.fill(block, (byte) 0xFF);                 // CHIRP pads a short last block with FF
                System.arraycopy(img.data, at, block, 0, n);
                at += n;
                link.write(frame('W', addr, WRITE_BLOCK, Crypt.apply(block)));
                byte[] a = exact(1, String.format("write %04X", addr));
                if (a[0] != ACK) throw new RadioException(String.format("The radio refused block %04X (%s)", addr, Hex.of(a)));
                if (p != null) p.at(++done, total);
            }
        }
    }

    static byte[] frame(char cmd, int addr, int len, byte[] data) {
        byte[] f = new byte[4 + (data == null ? 0 : data.length)];
        f[0] = (byte) cmd;
        f[1] = (byte) (addr >> 8);
        f[2] = (byte) addr;
        f[3] = (byte) len;
        if (data != null) System.arraycopy(data, 0, f, 4, data.length);
        return f;
    }
}
