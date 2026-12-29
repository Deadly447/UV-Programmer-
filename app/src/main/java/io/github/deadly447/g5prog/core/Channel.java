package io.github.deadly447.g5prog.core;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * One memory channel (32 bytes), as CHIRP's UV17Pro memory_obj describes it:
 *
 * <pre>
 *   0-3  RX frequency, little-endian BCD, 10 Hz      12  S-code (signal code 1-20 as 0-19)
 *   4-7  TX frequency, the same; FF FF FF FF = off    13  PTT-ID: Off, BOT, EOT, Both
 *   8-9  RX tone, 10-11 TX tone (see {@link Tones})   14  bits 1-0 power (0 High, 1 Low), bits 5-4 scramble
 *   15   bit 6 narrow, bits 5-4 RX DTMF, bit 3 busy lock, bit 2 scan, bit 0 FHSS
 *   20-31 name, 12 characters, FF fills
 * </pre>
 *
 * Editing changes only these fields; other bits and bytes of the record are kept as the radio had them.
 */
public final class Channel {
    public int number;
    public boolean empty;
    public long rxHz;
    /** -1 = transmit off. */
    public long txHz;
    public int rxTone, txTone;
    public boolean narrow, lowPower, scan = true, bcl;
    public int pttId, sCode;
    public String name = "";

    public static final String NAME_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz 1234567890!@#$%^&*()+-=[]:\";'<>?,./";
    public static final int NAME_LEN = 12;
    public static final String[] PTT_ID = {"Off", "BOT", "EOT", "Both"};

    /** CHIRP's VALID_BANDS for the UV-5R / 5G Mini, in Hz (upper bounds exclusive, as CHIRP checks them). */
    public static final long[][] BANDS = {{108_000_000L, 135_999_999L}, {136_000_000L, 174_000_000L},
            {350_000_000L, 390_000_000L}, {400_000_000L, 480_000_000L}, {480_000_000L, 520_000_000L}};

    // ---- GMRS rules (CHIRP UV5GMini.get_memory) ----

    /** Channels 1-30 are the GMRS channels: frequency and shift are fixed by the radio. */
    public static boolean fixedFrequency(int n) { return n >= 1 && n <= 30; }

    /** Channels 8-14 must be narrow FM at low power. */
    public static boolean fixedNarrowLow(int n) { return n >= 8 && n <= 14; }

    public static boolean inBand(long hz) {
        for (long[] b : BANDS) if (hz >= b[0] && hz < b[1]) return true;
        return false;
    }

    static int band(long hz) {
        for (int i = 0; i < BANDS.length; i++) if (hz >= BANDS[i][0] && hz < BANDS[i][1]) return i;
        return -1;
    }

    public boolean isAm() { return rxHz >= BANDS[0][0] && rxHz < BANDS[0][1]; }

    public String mode() { return isAm() ? "AM" : narrow ? "NFM" : "FM"; }

    /** "", "+", "-", "split" or "off", as CHIRP shows it. */
    public String duplex() {
        if (txHz < 0) return "off";
        if (txHz == rxHz) return "";
        if (band(txHz) != band(rxHz)) return "split";
        return txHz > rxHz ? "+" : "-";
    }

    // ---- bytes ----

    public static Channel read(Image img, int n) {
        byte[] d = img.data;
        int o = Image.channelOffset(n);
        Channel c = new Channel();
        c.number = n;
        if ((d[o] & 0xFF) == 0xFF) {
            c.empty = true;
            c.txHz = -1;
            return c;
        }
        c.rxHz = lbcd(d, o) * 10;
        boolean txOff = allBytes(d, o + 4, 4, 0xFF) || allBytes(d, o + 4, 4, 0x00);
        c.txHz = txOff ? -1 : lbcd(d, o + 4) * 10;
        c.rxTone = u16(d, o + 8);
        c.txTone = u16(d, o + 10);
        c.sCode = (d[o + 12] & 0xFF) % 20;
        c.pttId = d[o + 13] & 0xFF;
        c.lowPower = (d[o + 14] & 0x03) == 1;     // CHIRP: 0 High, 1 Low, anything else High
        int f = d[o + 15] & 0xFF;
        c.narrow = (f & 0x40) != 0;
        c.bcl = (f & 0x08) != 0;
        c.scan = (f & 0x04) != 0;
        c.name = name(d, o + 20, NAME_LEN);
        return c;
    }

    /** Writes this channel into the image, keeping the record's other bits. An empty channel is all FF. */
    public void write(Image img) {
        byte[] d = img.data;
        int o = Image.channelOffset(number);
        if (empty) {
            Arrays.fill(d, o, o + Image.CHANNEL_SIZE, (byte) 0xFF);
            return;
        }
        if ((d[o] & 0xFF) == 0xFF) {             // was empty: start from CHIRP's blank record
            Arrays.fill(d, o, o + 16, (byte) 0);
            Arrays.fill(d, o + 16, o + 32, (byte) 0xFF);
        }
        setLbcd(d, o, rxHz / 10);
        if (txHz < 0) Arrays.fill(d, o + 4, o + 8, (byte) 0xFF);
        else setLbcd(d, o + 4, txHz / 10);
        setU16(d, o + 8, rxTone);
        setU16(d, o + 10, txTone);
        d[o + 12] = (byte) sCode;
        d[o + 13] = (byte) pttId;
        d[o + 14] = (byte) ((d[o + 14] & ~0x03) | (lowPower ? 1 : 0));
        int f = d[o + 15] & 0xFF;
        f = narrow ? f | 0x40 : f & ~0x40;
        f = bcl ? f | 0x08 : f & ~0x08;
        f = scan ? f | 0x04 : f & ~0x04;
        d[o + 15] = (byte) f;
        byte[] nm = new byte[NAME_LEN];
        Arrays.fill(nm, (byte) 0xFF);
        byte[] s = name.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(s, 0, nm, 0, Math.min(s.length, NAME_LEN));
        System.arraycopy(nm, 0, d, o + 20, NAME_LEN);
    }

    /** Problems that stop this channel being saved, or null. Applies the GMRS rules to what is kept. */
    public String check(Channel before) {
        if (empty) return null;
        if (fixedFrequency(number) && before != null && !before.empty) {
            rxHz = before.rxHz;
            txHz = before.txHz;
        }
        if (fixedNarrowLow(number)) {
            narrow = true;
            lowPower = true;
        }
        if (!inBand(rxHz)) return "Receive frequency " + mhz(rxHz) + " is outside the radio's bands";
        if (rxHz % 10 != 0 || (txHz > 0 && txHz % 10 != 0)) return "Frequencies must be in 10 Hz steps";
        if (txHz >= 0 && !inBand(txHz)) return "Transmit frequency " + mhz(txHz) + " is outside the radio's bands";
        for (char ch : name.toCharArray())
            if (NAME_CHARS.indexOf(ch) < 0) return "The name can't contain '" + ch + "'";
        if (name.length() > NAME_LEN) return "The name is longer than " + NAME_LEN + " characters";
        return null;
    }

    public static String mhz(long hz) {
        java.math.BigDecimal m = java.math.BigDecimal.valueOf(hz).movePointLeft(6).stripTrailingZeros();
        if (m.scale() < 3) m = m.setScale(3);
        return m.toPlainString();
    }

    /** Parses "462.5625" (MHz) to Hz; -1 if it isn't a number. */
    public static long parseMhz(String s) {
        try {
            return new java.math.BigDecimal(s.trim()).movePointRight(6).setScale(0, java.math.RoundingMode.HALF_UP)
                    .longValueExact();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    static long lbcd(byte[] d, int o) {
        long v = 0;
        for (int i = 3; i >= 0; i--) {
            int b = d[o + i] & 0xFF;
            v = v * 100 + ((b >> 4) % 10) * 10 + (b & 0x0F) % 10;
        }
        return v;
    }

    static void setLbcd(byte[] d, int o, long v) {
        for (int i = 0; i < 4; i++) {
            int two = (int) (v % 100);
            d[o + i] = (byte) (((two / 10) << 4) | (two % 10));
            v /= 100;
        }
    }

    static int u16(byte[] d, int o) { return (d[o] & 0xFF) | ((d[o + 1] & 0xFF) << 8); }

    static void setU16(byte[] d, int o, int v) {
        d[o] = (byte) v;
        d[o + 1] = (byte) (v >> 8);
    }

    static boolean allBytes(byte[] d, int o, int n, int v) {
        for (int i = 0; i < n; i++) if ((d[o + i] & 0xFF) != v) return false;
        return true;
    }

    /** Name bytes to text the way CHIRP shows it: FF and 00 become spaces, then trailing spaces go. */
    static String name(byte[] d, int o, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int b = d[o + i] & 0xFF;
            s.append(b == 0xFF || b == 0 ? ' ' : (char) b);
        }
        return s.toString().replaceAll("\\s+$", "");
    }

    public Channel copy() {
        Channel c = new Channel();
        c.number = number; c.empty = empty; c.rxHz = rxHz; c.txHz = txHz; c.rxTone = rxTone; c.txTone = txTone;
        c.narrow = narrow; c.lowPower = lowPower; c.scan = scan; c.bcl = bcl; c.pttId = pttId; c.sCode = sCode;
        c.name = name;
        return c;
    }
}
