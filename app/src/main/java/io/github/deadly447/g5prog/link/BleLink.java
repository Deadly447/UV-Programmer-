package io.github.deadly447.g5prog.link;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;

import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import io.github.deadly447.g5prog.core.InputBuffer;
import io.github.deadly447.g5prog.core.Link;
import io.github.deadly447.g5prog.core.Trace;

/**
 * The UV-5G Mini's Bluetooth LE programming channel ("Wireless CPS" on in the radio's menu): service FFE0,
 * characteristic FFE1 for both directions (write, and notify for the radio's replies). Checked on a radio: it
 * answers the programming hello with 06 on FFE1, no pairing needed.
 *
 * Based on H9 OPS's BleLink (the TD-H9's AE30 channel): same connection handling, other UUIDs.
 */
@SuppressLint("MissingPermission")   // the activity asks for BLUETOOTH_CONNECT first
public final class BleLink implements Link {
    public static final UUID SERVICE = uuid16(0xFFE0), CHAR = uuid16(0xFFE1);
    static final UUID CCCD = uuid16(0x2902);

    private final InputBuffer buf = new InputBuffer();
    private volatile CountDownLatch ready = new CountDownLatch(1);
    private final Semaphore writeDone = new Semaphore(0);
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGattCharacteristic ch;
    private volatile String failure;
    private volatile int mtu = 23;
    private volatile boolean closed;
    private volatile boolean retryable;
    private final Trace trace;

    public static UUID uuid16(int u) {
        return UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", u));
    }

    private void note(String s) { trace.note(s); }

    public BleLink(Context ctx, BluetoothDevice dev, Trace trace) throws IOException {
        this.trace = trace == null ? Trace.NONE : trace;
        // Two tries: a first connect often fails on Android (status 133) and works straight after.
        for (int attempt = 1; attempt <= 2; attempt++) {
            failure = null;
            retryable = false;
            buf.reset();
            ready = new CountDownLatch(1);
            note("Bluetooth: connecting, try " + attempt);
            gatt = dev.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
            try {
                if (!ready.await(15, TimeUnit.SECONDS)) failure = "The radio didn't answer over Bluetooth";
            } catch (InterruptedException e) {
                failure = "Interrupted";
                break;
            }
            if (failure == null || attempt == 2 || !retryable) break;
            BluetoothGatt g = gatt;
            g.disconnect();
            g.close();
            try { Thread.sleep(600); } catch (InterruptedException e) { break; }
        }
        if (failure != null) {
            note("Bluetooth: " + failure);
            close();
            throw new IOException(failure);
        }
        note("Bluetooth: ready, MTU " + mtu);
    }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            note("Bluetooth: state " + state + ", status " + status);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                // a whole 132-byte write frame in one packet if the phone allows it; smaller works too
                // (CHIRP's ble-serial bridge sends 20-byte pieces). No callback if refused, so discover now.
                if (!g.requestMtu(247)) g.discoverServices();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (failure == null && !closed) {
                    failure = "Bluetooth disconnected (radio off, out of range, or another phone?)";
                    retryable = ready.getCount() > 0;
                }
                ready.countDown();
                writeDone.release();
                buf.wake();
            }
        }

        @Override public void onMtuChanged(BluetoothGatt g, int m, int status) {
            note("Bluetooth: MTU " + m + ", status " + status);
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = m;
            g.discoverServices();
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService s = g.getService(SERVICE);
            if (s == null || s.getCharacteristic(CHAR) == null) {
                failure = "This device has no FFE0/FFE1 programming channel (not a UV-5G Mini?)";
                ready.countDown();
                return;
            }
            ch = s.getCharacteristic(CHAR);
            g.setCharacteristicNotification(ch, true);
            BluetoothGattDescriptor d = ch.getDescriptor(CCCD);
            if (d == null) {
                failure = "The radio's FFE1 can't send replies";
                ready.countDown();
                return;
            }
            enable(g, d);
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS)
                failure = "The radio refused to send replies (FFE1 notifications, status " + status + ")";
            ready.countDown();
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) {
            got(c.getUuid(), v);
        }

        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < 33) got(c.getUuid(), c.getValue());
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                note("Bluetooth: write failed, status " + status);
                if (failure == null) failure = "Bluetooth write failed (status " + status + ")";
            }
            writeDone.release();
        }
    };

    private void got(UUID u, byte[] v) {
        if (v != null && CHAR.equals(u)) buf.add(v, 0, v.length);
    }

    @SuppressWarnings("deprecation")
    static void enable(BluetoothGatt g, BluetoothGattDescriptor d) {
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        } else {
            d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            g.writeDescriptor(d);
        }
    }

    @SuppressWarnings("deprecation")
    private void send(byte[] part) throws IOException {
        if (failure != null) throw new IOException(failure);
        writeDone.drainPermits();
        int type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;   // with response: each piece is confirmed
        boolean ok;
        if (Build.VERSION.SDK_INT >= 33) {
            ok = gatt.writeCharacteristic(ch, part, type) == android.bluetooth.BluetoothStatusCodes.SUCCESS;
        } else {
            ch.setWriteType(type);
            ch.setValue(part);
            ok = gatt.writeCharacteristic(ch);
        }
        if (!ok) throw new IOException(failure != null ? failure : "Bluetooth write failed");
        try {
            if (!writeDone.tryAcquire(3, TimeUnit.SECONDS)) throw new IOException("Bluetooth write timed out");
        } catch (InterruptedException e) {
            throw new java.io.InterruptedIOException();
        }
        if (failure != null) throw new IOException(failure);
    }

    @Override public void write(byte[] d) throws IOException {
        int chunk = Math.max(20, mtu - 3);
        for (int off = 0; off < d.length; off += chunk)
            send(Arrays.copyOfRange(d, off, Math.min(d.length, off + chunk)));
    }

    @Override public byte[] read(int n, int timeoutMs) throws IOException {
        if (failure != null) throw new IOException(failure);
        byte[] b = buf.read(n, timeoutMs);
        if (b.length < n && failure != null) throw new IOException(failure);
        return b;
    }

    @Override public void clearInput() { buf.clear(); }

    @Override public String kind() { return "Bluetooth"; }

    @Override public void close() {
        closed = true;
        BluetoothGatt g = gatt;
        if (g != null) {
            g.disconnect();
            g.close();
        }
    }
}
