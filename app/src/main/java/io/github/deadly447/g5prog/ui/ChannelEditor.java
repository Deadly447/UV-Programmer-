package io.github.deadly447.g5prog.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Arrays;

import io.github.deadly447.g5prog.core.Channel;
import io.github.deadly447.g5prog.core.Tones;

/** Edits one channel, with the GMRS rules: 1-30 keep their frequencies, 8-14 stay narrow and low power. */
final class ChannelEditor {
    private ChannelEditor() { }

    static final String[] DUPLEX = {"None (simplex)", "+ (TX above RX)", "− (TX below RX)", "Split (own TX frequency)", "TX off"};
    static final String[] DUPLEX_CODE = {"", "+", "-", "split", "off"};

    static void show(Activity a, int n, Runnable saved) {
        AppState st = AppState.get(a);
        Channel before = Channel.read(st.image, n);
        Channel c = before.copy();
        boolean fixedF = Channel.fixedFrequency(n), fixedNL = Channel.fixedNarrowLow(n);
        if (c.empty) {          // a new channel: CHIRP's defaults
            c.rxHz = 0;
            c.txHz = 0;
            c.scan = true;
        }

        LinearLayout l = Ui.column(a, 16);
        if (fixedF) l.addView(Ui.text(a, "GMRS channel " + n + ": the radio fixes its frequency and shift"
                + (fixedNL ? ", and it must be narrow FM at low power." : "."), 13, Ui.AMBER));

        l.addView(Ui.label(a, "Name (up to 12)"));
        EditText name = Ui.edit(a, c.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Channel.NAME_LEN)});
        l.addView(name);

        l.addView(Ui.label(a, "Receive frequency (MHz)"));
        EditText rx = Ui.edit(a, c.empty ? "" : Channel.mhz(c.rxHz), Ui.decimal());
        rx.setHint("e.g. 146.520");
        l.addView(rx);

        l.addView(Ui.label(a, "Transmit"));
        int di = c.empty ? 0 : Arrays.asList(DUPLEX_CODE).indexOf(c.duplex());
        Spinner dup = Ui.spinner(a, DUPLEX, di);
        l.addView(dup);
        TextView offLabel = Ui.label(a, "Offset (MHz)");
        l.addView(offLabel);
        EditText off = Ui.edit(a, "", Ui.decimal());
        l.addView(off);
        Runnable dupChanged = () -> {
            int d = dup.getSelectedItemPosition();
            boolean show = d >= 1 && d <= 3;
            offLabel.setVisibility(show ? TextView.VISIBLE : TextView.GONE);
            off.setVisibility(show ? TextView.VISIBLE : TextView.GONE);
            offLabel.setText(d == 3 ? "TRANSMIT FREQUENCY (MHZ)" : "OFFSET (MHZ)");
        };
        String dc = c.empty ? "" : c.duplex();
        off.setText(dc.equals("+") || dc.equals("-") ? Channel.mhz(Math.abs(c.txHz - c.rxHz))
                : dc.equals("split") ? Channel.mhz(c.txHz) : "");
        dup.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, android.view.View v, int i, long id) { dupChanged.run(); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        dupChanged.run();
        if (fixedF && !c.empty) {
            rx.setEnabled(false);
            dup.setEnabled(false);
            off.setEnabled(false);
        }

        l.addView(Ui.label(a, "Tones (CTCSS / DCS)"));
        Spinner txTone = toneSpinner(a, c.txTone);
        Spinner rxTone = toneSpinner(a, c.rxTone);
        l.addView(Ui.row(a, Ui.text(a, "TX tone", 15, Ui.TEXT), txTone));
        l.addView(Ui.row(a, Ui.text(a, "RX tone", 15, Ui.TEXT), rxTone));

        l.addView(Ui.label(a, "Signal"));
        Spinner bw = Ui.spinner(a, new String[]{"Wide (FM)", "Narrow (NFM)"}, c.narrow ? 1 : 0);
        Spinner pw = Ui.spinner(a, new String[]{"High", "Low"}, c.lowPower ? 1 : 0);
        l.addView(Ui.row(a, Ui.text(a, "Bandwidth", 15, Ui.TEXT), bw));
        l.addView(Ui.row(a, Ui.text(a, "Power", 15, Ui.TEXT), pw));
        if (fixedNL) {
            bw.setSelection(1);
            pw.setSelection(1);
            bw.setEnabled(false);
            pw.setEnabled(false);
        }
        l.addView(Ui.text(a, "108-136 MHz is received in AM by itself.", 12, Ui.DIM));

        l.addView(Ui.label(a, "Options"));
        CheckBox scan = new CheckBox(a);
        scan.setText("Include in scan");
        scan.setChecked(c.scan);
        l.addView(scan);
        CheckBox bcl = new CheckBox(a);
        bcl.setText("Busy channel lockout (no TX on a busy channel)");
        bcl.setChecked(c.bcl);
        l.addView(bcl);
        Spinner ptt = Ui.spinner(a, Channel.PTT_ID, Math.min(c.pttId, 3));
        l.addView(Ui.row(a, Ui.text(a, "PTT-ID", 15, Ui.TEXT), ptt));
        String[] codes = new String[20];
        for (int i = 0; i < 20; i++) codes[i] = String.valueOf(i + 1);
        Spinner sc = Ui.spinner(a, codes, c.sCode);
        l.addView(Ui.row(a, Ui.text(a, "Signal code", 15, Ui.TEXT), sc));

        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle((before.empty ? "New channel " : "Channel ") + n)
                .setView(Ui.scroll(l))
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null);
        if (!before.empty && !fixedF) b.setNeutralButton("Clear", (d, w) -> {
            c.empty = true;
            c.write(st.image);
            saved.run();
        });
        AlertDialog dlg = b.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            c.empty = false;
            c.name = name.getText().toString().trim().replaceAll("\\s+$", "");
            if (!(fixedF && !before.empty)) {
                long r = Channel.parseMhz(rx.getText().toString());
                if (r <= 0) {
                    rx.setError("Enter a frequency in MHz");
                    return;
                }
                c.rxHz = r;
                int d = dup.getSelectedItemPosition();
                long o = d >= 1 && d <= 3 ? Channel.parseMhz(off.getText().toString()) : 0;
                if (d >= 1 && d <= 3 && o < 0) {
                    off.setError("Enter MHz");
                    return;
                }
                c.txHz = d == 0 ? r : d == 1 ? r + o : d == 2 ? r - o : d == 3 ? o : -1;
            }
            c.txTone = toneValue(txTone, c.txTone);
            c.rxTone = toneValue(rxTone, c.rxTone);
            c.narrow = bw.getSelectedItemPosition() == 1;
            c.lowPower = pw.getSelectedItemPosition() == 1;
            c.scan = scan.isChecked();
            c.bcl = bcl.isChecked();
            c.pttId = ptt.getSelectedItemPosition();
            c.sCode = sc.getSelectedItemPosition();
            String err = c.check(before.empty ? null : before);
            if (err != null) {
                Ui.info(a, "Can't save", err);
                return;
            }
            c.write(st.image);
            dlg.dismiss();
            saved.run();
        });
    }

    /** All tones; a value CHIRP doesn't know is kept as an extra last item. */
    static Spinner toneSpinner(Activity a, int raw) {
        int i = Tones.index(raw);
        if (i >= 0) return Ui.spinner(a, Tones.LABELS, i);
        String[] items = Arrays.copyOf(Tones.LABELS, Tones.LABELS.length + 1);
        items[items.length - 1] = "Keep " + Tones.label(raw);
        return Ui.spinner(a, items, items.length - 1);
    }

    static int toneValue(Spinner s, int old) {
        int i = s.getSelectedItemPosition();
        return i < Tones.RAW.length ? Tones.RAW[i] : old;
    }
}
