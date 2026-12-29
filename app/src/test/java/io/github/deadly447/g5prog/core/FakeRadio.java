package io.github.deadly447.g5prog.core;

import java.util.Arrays;

/**
 * A UV-5G Mini on the other end of a {@link Link}, made from CHIRP's clone code: it answers the hello, F, M and
 * SEND, reads ('R') and writes ('W'), scrambling block data as the radio does. Each write() is one message, as
 * {@link Clone} sends them.
 */
final class FakeRadio implements Link {
    final byte[] mem = new byte[0x10000];
    byte[] acceptHello = Clone.HELLO_V05;
    final byte[] f = "F-BANDLIMITS-16B".getBytes();
    final byte[] m = "M-MODEL-15BYTE!".getBytes();
    int writes, reads;
    private byte[] out = new byte[0];
    private boolean programming;

    FakeRadio() { Arrays.fill(mem, (byte) 0xFF); }

    static FakeRadio holding(Image img) {
        FakeRadio r = new FakeRadio();
        int at = 0;
        for (int i = 0; i < Image.STARTS.length; i++) {
            System.arraycopy(img.data, at, r.mem, Image.STARTS[i], Image.SIZES[i]);
            at += Image.SIZES[i];
        }
        return r;
    }

    Image image() {
        byte[] d = new byte[Image.SIZE];
        int at = 0;
        for (int i = 0; i < Image.STARTS.length; i++) {
            System.arraycopy(mem, Image.STARTS[i], d, at, Image.SIZES[i]);
            at += Image.SIZES[i];
        }
        return new Image(d);
    }

    private void reply(byte[] b) {
        byte[] n = Arrays.copyOf(out, out.length + b.length);
        System.arraycopy(b, 0, n, out.length, b.length);
        out = n;
    }

    @Override public void write(byte[] d) {
        if (d.length == 16 && d[0] == 'P') {
            if (Arrays.equals(d, acceptHello)) {
                programming = true;
                reply(new byte[]{0x06});
            }
            return;                                    // a wrong hello: silence, as a radio would
        }
        if (!programming) return;
        if (d.length == 1 && d[0] == 'F') reply(f);
        else if (d.length == 1 && d[0] == 'M') reply(m);
        else if (d.length == Clone.SEND.length && d[0] == 'S') reply(new byte[]{0x06});
        else if (d[0] == 'R' && d.length == 4) {
            int a = ((d[1] & 0xFF) << 8) | (d[2] & 0xFF), n = d[3] & 0xFF;
            reads++;
            reply(Arrays.copyOf(d, 4));
            reply(Crypt.apply(Arrays.copyOfRange(mem, a, a + n)));
        } else if (d[0] == 'W') {
            int a = ((d[1] & 0xFF) << 8) | (d[2] & 0xFF), n = d[3] & 0xFF;
            if (d.length != 4 + n) throw new AssertionError("write frame of " + d.length + " bytes for " + n);
            writes++;
            System.arraycopy(Crypt.apply(Arrays.copyOfRange(d, 4, 4 + n)), 0, mem, a, n);
            reply(new byte[]{0x06});
        } else throw new AssertionError("unexpected " + Hex.of(d));
    }

    @Override public byte[] read(int n, int timeoutMs) {
        int k = Math.min(n, out.length);
        byte[] r = Arrays.copyOf(out, k);
        out = Arrays.copyOfRange(out, k, out.length);
        return r;
    }

    @Override public void clearInput() { out = new byte[0]; }

    @Override public String kind() { return "fake"; }

    @Override public void close() { }
}
