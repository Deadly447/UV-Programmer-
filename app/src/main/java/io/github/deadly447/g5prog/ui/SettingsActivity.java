package io.github.deadly447.g5prog.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.deadly447.g5prog.core.Setting;

/**
 * Every setting CHIRP's driver offers for the UV-5G Mini, in CHIRP's groups and order, with CHIRP's help text.
 * Tap one to change it.
 */
public final class SettingsActivity extends Activity {
    private AppState st;
    /** A String is a group header, a Setting a row. */
    private final List<Object> rows = new ArrayList<>();
    private BaseAdapter adapter;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        st = AppState.get(this);
        if (!st.has()) {
            finish();
            return;
        }
        String g = null;
        for (Setting s : st.settings) {
            String group = s.key.startsWith("vfo.a.") ? "VFO A" : s.key.startsWith("vfo.b.") ? "VFO B" : s.group;
            if (!group.equals(g)) rows.add(g = group);
            rows.add(s);
        }
        LinearLayout l = Ui.column(this, 12);
        l.addView(Ui.title(this, "Settings"));
        l.addView(Ui.text(this, "Changes are kept on the phone until you write them to the radio.", 13, Ui.DIM));
        ListView list = new ListView(this);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }
            @Override public boolean isEnabled(int i) { return rows.get(i) instanceof Setting; }
            @Override public View getView(int i, View v, ViewGroup p) { return row(rows.get(i), v); }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            if (rows.get(i) instanceof Setting) edit((Setting) rows.get(i));
        });
        l.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(l);
    }

    private View row(Object o, View v) {
        if (o instanceof String) {
            TextView t = v instanceof TextView ? (TextView) v : Ui.label(this, "");
            t.setText(((String) o).toUpperCase(java.util.Locale.US));
            return t;
        }
        Setting s = (Setting) o;
        LinearLayout r;
        if (v instanceof LinearLayout) r = (LinearLayout) v;
        else {
            r = Ui.column(this, 8);
            TextView a = Ui.text(this, "", 15, Ui.TEXT);
            TextView b = Ui.text(this, "", 13, Ui.AMBER);
            b.setTypeface(Typeface.MONOSPACE);
            r.addView(a);
            r.addView(b);
        }
        ((TextView) r.getChildAt(0)).setText(s.label);
        ((TextView) r.getChildAt(1)).setText(s.show(st.image));
        return r;
    }

    private void edit(Setting s) {
        LinearLayout l = Ui.column(this, 16);
        if (!s.doc.isEmpty()) l.addView(Ui.text(this, s.doc, 14, Ui.DIM));
        if (s.isText()) {
            String hint = s.kind.equals("dtmf") ? "0-9, A-D, *, # (up to " + s.max + ")"
                    : s.kind.equals("name") ? "up to " + s.max + " letters"
                    : s.kind.equals("vfofreq") ? "MHz, e.g. 146.520" : "MHz, e.g. 0.600";
            EditText e = Ui.edit(this, s.text(st.image), s.kind.startsWith("vfo") ? Ui.decimal()
                    : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            e.setHint(hint);
            l.addView(e);
            AlertDialog d = new AlertDialog.Builder(this).setTitle(s.label).setView(Ui.scroll(l))
                    .setPositiveButton("OK", null).setNegativeButton("Cancel", null).show();
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> {
                String err = s.setText(st.image, e.getText().toString());
                if (err != null) {
                    e.setError(err);
                    return;
                }
                done(d);
            });
            return;
        }
        String[] ch = s.choices();
        int cur = s.choice(st.image);
        if (cur < 0) l.addView(Ui.text(this, "\nThe radio holds a value CHIRP has no name for (" + s.raw(st.image)
                + "). It stays as it is unless you pick one below.", 13, Ui.AMBER));
        if (s.kind.equals("skey")) l.addView(Ui.text(this, "\nOnly the functions with known codes are offered. "
                + "If you set another one on the radio itself, it is kept.", 13, Ui.DIM));
        ListView choices = new ListView(this);
        choices.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        choices.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, ch));
        if (cur >= 0) choices.setItemChecked(cur, true);
        LinearLayout outer = Ui.column(this, 0);
        outer.addView(Ui.scroll(l), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        outer.addView(choices, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                Math.min(Ui.dp(this, 52) * ch.length, Ui.dp(this, 320))));
        AlertDialog d = new AlertDialog.Builder(this).setTitle(s.label).setView(outer)
                .setNegativeButton("Cancel", null).show();
        choices.setOnItemClickListener((p, v, i, id) -> {
            s.choose(st.image, i);
            done(d);
        });
    }

    private void done(AlertDialog d) {
        d.dismiss();
        st.save();
        adapter.notifyDataSetChanged();
    }
}
