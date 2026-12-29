package io.github.deadly447.g5prog.core;

public final class Hex {
    private Hex() { }

    public static String of(byte[] b) {
        if (b == null) return "";
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            if (s.length() > 0) s.append(' ');
            s.append(String.format("%02X", x & 0xFF));
        }
        return s.toString();
    }

    /** Printable ASCII, other bytes as dots. */
    public static String ascii(byte[] b) {
        if (b == null) return "";
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(x >= 0x20 && x < 0x7F ? (char) x : '.');
        return s.toString();
    }
}
