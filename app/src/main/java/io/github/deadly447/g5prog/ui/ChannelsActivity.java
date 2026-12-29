package io.github.deadly447.g5prog.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.deadly447.g5prog.core.Channel;
import io.github.deadly447.g5prog.core.Image;
import io.github.deadly447.g5prog.core.Tones;

/** All 999 channels. Tap one to edit it; long-press to clear or copy it. */
public final class ChannelsActivity extends Activity {
    private AppState st;
    private final List<Integer> shown = new ArrayList<>();
    private boolean showEmpty;
    private BaseAdapter adapter;
    private TextView count;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        st = AppState.get(this);
        if (!st.has()) {
            finish();
            return;
        }
        LinearLayout l = Ui.column(this, 12);
        l.addView(Ui.title(this, "Channels"));
        count = Ui.text(this, "", 13, Ui.DIM);
        l.addView(count);
        CheckBox empty = new CheckBox(this);
        empty.setText("Show empty channels");
        empty.setOnCheckedChangeListener((v, on) -> {
            showEmpty = on;
            reload();
        });
        l.addView(Ui.row(this, empty, Ui.button(this, "Add channel", v -> addChannel())));
        ListView list = new ListView(this);
        list.setDividerHeight(1);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return shown.get(i); }
            @Override public View getView(int i, View v, ViewGroup p) { return row(shown.get(i), (TextView) v); }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> ChannelEditor.show(this, shown.get(i), this::changed));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            menu(shown.get(i));
            return true;
        });
        l.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(l);
        reload();
    }

    void changed() {
        st.save();
        reload();
    }

    private void reload() {
        shown.clear();
        int used = 0;
        for (int n = 1; n <= Image.CHANNELS; n++) {
            boolean e = (st.image.data[Image.channelOffset(n)] & 0xFF) == 0xFF;
            if (!e) used++;
            if (!e || showEmpty) shown.add(n);
        }
        count.setText(used + " of 999 in use · 1-30 are the GMRS channels (frequency fixed)");
        adapter.notifyDataSetChanged();
    }

    private TextView row(int n, TextView t) {
        if (t == null) {
            t = new TextView(this);
            t.setTypeface(Typeface.MONOSPACE);
            t.setTextSize(13);
            int p = Ui.dp(this, 8);
            t.setPadding(p, p, p, p);
        }
        Channel c = Channel.read(st.image, n);
        if (c.empty) {
            t.setText(String.format(Locale.US, "%03d  · empty ·", n));
            t.setTextColor(Ui.DIM);
            return t;
        }
        String dup = c.duplex();
        String shift = dup.equals("+") || dup.equals("-") ? dup + Channel.mhz(Math.abs(c.txHz - c.rxHz))
                : dup.equals("split") ? "TX " + Channel.mhz(c.txHz) : dup.equals("off") ? "TX off" : "";
        String tones = c.txTone == c.rxTone ? Tones.label(c.txTone)
                : Tones.label(c.txTone) + " / " + Tones.label(c.rxTone);
        t.setText(String.format(Locale.US, "%03d  %-11s %s%n     %s %s %s %s%s%s", n, Channel.mhz(c.rxHz), c.name,
                c.mode(), c.lowPower ? "Low" : "High", shift, tones.equals("Off") ? "" : tones,
                c.scan ? "" : "  no-scan", c.bcl ? "  BCL" : ""));
        t.setTextColor(Channel.fixedFrequency(n) ? Ui.AMBER : Ui.TEXT);
        return t;
    }

    private void addChannel() {
        for (int n = 31; n <= Image.CHANNELS; n++)
            if ((st.image.data[Image.channelOffset(n)] & 0xFF) == 0xFF) {
                ChannelEditor.show(this, n, this::changed);
                return;
            }
        Ui.info(this, "Full", "All channels 31-999 are in use.");
    }

    private void menu(int n) {
        Channel c = Channel.read(st.image, n);
        List<String> items = new ArrayList<>();
        items.add("Edit");
        if (!c.empty) items.add("Copy to channel…");
        if (!c.empty && !Channel.fixedFrequency(n)) items.add("Clear");
        new AlertDialog.Builder(this).setTitle("Channel " + n)
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    String it = items.get(w);
                    if (it.equals("Edit")) ChannelEditor.show(this, n, this::changed);
                    else if (it.equals("Clear")) {
                        new AlertDialog.Builder(this).setTitle("Clear channel " + n + "?")
                                .setPositiveButton("Clear", (x, y) -> {
                                    Channel e = Channel.read(st.image, n);
                                    e.empty = true;
                                    e.write(st.image);
                                    changed();
                                }).setNegativeButton("Cancel", null).show();
                    } else copyTo(n);
                }).show();
    }

    private void copyTo(int from) {
        EditText e = Ui.edit(this, "", InputType.TYPE_CLASS_NUMBER);
        e.setHint("31-999");
        new AlertDialog.Builder(this).setTitle("Copy channel " + from + " to")
                .setView(e)
                .setPositiveButton("Copy", (d, w) -> {
                    int to;
                    try {
                        to = Integer.parseInt(e.getText().toString().trim());
                    } catch (NumberFormatException x) {
                        return;
                    }
                    if (to < 31 || to > Image.CHANNELS) {
                        Ui.info(this, "Copy", "Copy to a channel from 31 to 999 (1-30 are the fixed GMRS channels).");
                        return;
                    }
                    int src = Image.channelOffset(from), dst = Image.channelOffset(to);
                    Runnable go = () -> {
                        System.arraycopy(st.image.data, src, st.image.data, dst, Image.CHANNEL_SIZE);
                        changed();
                    };
                    if ((st.image.data[dst] & 0xFF) != 0xFF) {
                        new AlertDialog.Builder(this).setTitle("Channel " + to + " is in use")
                                .setMessage("Replace it?").setPositiveButton("Replace", (x, y) -> go.run())
                                .setNegativeButton("Cancel", null).show();
                    } else go.run();
                }).setNegativeButton("Cancel", null).show();
    }
}
