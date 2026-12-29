package io.github.deadly447.g5prog.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.SharedPreferences;
import android.os.ParcelUuid;
import android.widget.ArrayAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import io.github.deadly447.g5prog.link.BleLink;

/**
 * Finds the radio over Bluetooth LE. The UV-5G Mini shows up as "WALKIE-TALKIE" while Wireless CPS is on; any
 * device offering the FFE0 service is listed too, radios first. The last radio used is offered straight away.
 */
@SuppressLint("MissingPermission")   // the caller checks permissions first
final class RadioPicker {
    private RadioPicker() { }

    static void pick(Activity a, Consumer<BluetoothDevice> done) {
        BluetoothManager bm = a.getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null || !ad.isEnabled()) {
            Ui.info(a, "Bluetooth is off", "Turn on Bluetooth on the phone, then try again.");
            return;
        }
        SharedPreferences sp = a.getSharedPreferences("radio", Activity.MODE_PRIVATE);
        String last = sp.getString("addr", null);
        BluetoothLeScanner sc = ad.getBluetoothLeScanner();
        List<BluetoothDevice> found = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        ArrayAdapter<String> list = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1, rows);
        ScanCallback cb = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String name = r.getScanRecord() != null && r.getScanRecord().getDeviceName() != null
                        ? r.getScanRecord().getDeviceName() : d.getName();
                boolean ffe0 = r.getScanRecord() != null && r.getScanRecord().getServiceUuids() != null
                        && r.getScanRecord().getServiceUuids().contains(new ParcelUuid(BleLink.SERVICE));
                boolean likely = "WALKIE-TALKIE".equalsIgnoreCase(name) || ffe0;
                if (!likely && name == null) return;
                a.runOnUiThread(() -> {
                    for (BluetoothDevice x : found) if (x.getAddress().equals(d.getAddress())) return;
                    String row = (name == null ? "(no name)" : name) + "  " + d.getAddress() + "  " + r.getRssi() + " dBm"
                            + (d.getAddress().equals(last) ? "  · last used" : "");
                    if (likely) {
                        found.add(0, d);
                        rows.add(0, row);
                    } else {
                        found.add(d);
                        rows.add(row);
                    }
                    list.notifyDataSetChanged();
                });
            }
        };
        AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("Choose the radio")
                .setAdapter(list, (d, i) -> {
                    sc.stopScan(cb);
                    BluetoothDevice dev = found.get(i);
                    sp.edit().putString("addr", dev.getAddress()).apply();
                    done.accept(dev);
                })
                .setNegativeButton("Cancel", (d, i) -> sc.stopScan(cb))
                .setOnCancelListener(d -> sc.stopScan(cb))
                .create();
        if (last != null && BluetoothAdapter.checkBluetoothAddress(last)) {
            dlg.setButton(AlertDialog.BUTTON_NEUTRAL, "Last radio", (d, i) -> {
                sc.stopScan(cb);
                done.accept(ad.getRemoteDevice(last));
            });
        }
        dlg.setMessage(null);
        dlg.show();
        sc.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb);
        // stop by itself after 20 s; what was found stays listed
        a.getWindow().getDecorView().postDelayed(() -> { try { sc.stopScan(cb); } catch (RuntimeException ignored) { } }, 20000);
    }
}
