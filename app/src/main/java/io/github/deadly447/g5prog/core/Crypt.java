package io.github.deadly447.g5prog.core;

/**
 * The scrambling the radio uses on block data in both directions. A port of {@code _crypt} in CHIRP's
 * baofeng_uv17Pro.py: each byte is XORed with a 4-byte key ("CO 7", CHIRP's symbol 1 for this radio), except
 * where the key byte is a space and where the data byte is 0x00, 0xFF, the key byte or its complement. The same
 * call scrambles and unscrambles.
 */
public final class Crypt {
    private Crypt() { }

    static final byte[] KEY = {'C', 'O', ' ', '7'};

    public static byte[] apply(byte[] in) {
        byte[] out = new byte[in.length];
        for (int i = 0; i < in.length; i++) {
            int k = KEY[i % 4] & 0xFF;
            int b = in[i] & 0xFF;
            boolean x = k != 0x20 && b != 0 && b != 0xFF && b != k && b != (k ^ 0xFF);
            out[i] = (byte) (x ? b ^ k : b);
        }
        return out;
    }
}
