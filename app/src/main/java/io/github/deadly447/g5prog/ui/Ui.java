package io.github.deadly447.g5prog.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

/** Small helpers: the app builds its screens in code (no layout files), like H9 OPS. */
final class Ui {
    private Ui() { }

    static final int AMBER = 0xFFFFB000, TEXT = 0xFFEDEDED, DIM = 0xFF9A9A9A, RED = 0xFFFF453A, LINE = 0xFF2A2A2A;

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static LinearLayout column(Context c, int padDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, padDp);
        l.setPadding(p, p, p, p);
        return l;
    }

    static ScrollView scroll(View v) {
        ScrollView s = new ScrollView(v.getContext());
        s.addView(v);
        return s;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = text(c, s, 22, TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static TextView label(Context c, String s) {
        TextView t = text(c, s.toUpperCase(java.util.Locale.US), 12, AMBER);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, dp(c, 14), 0, dp(c, 4));
        return t;
    }

    static Button button(Context c, String s, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, 6);
        b.setLayoutParams(p);
        return b;
    }

    static EditText edit(Context c, String value, int inputType) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setInputType(inputType);
        e.setSingleLine(true);
        return e;
    }

    static int decimal() { return InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL; }

    static Spinner spinner(Context c, String[] items, int selected) {
        Spinner s = new Spinner(c);
        ArrayAdapter<String> a = new ArrayAdapter<>(c, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        if (selected >= 0 && selected < items.length) s.setSelection(selected);
        return s;
    }

    static void info(Activity a, String title, String msg) {
        if (a.isFinishing()) return;
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    /** A dialog with a progress bar; returns it and its bar. */
    static Object[] progress(Activity a, String title) {
        LinearLayout l = column(a, 20);
        TextView t = text(a, "Starting…", 14, DIM);
        ProgressBar p = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(100);
        l.addView(t);
        l.addView(p);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(l).setCancelable(false).show();
        return new Object[]{d, p, t};
    }

    static LinearLayout row(Context c, View left, View right) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        left.setLayoutParams(lp);
        l.addView(left);
        if (right != null) {
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f);
            right.setLayoutParams(rp);
            l.addView(right);
        }
        return l;
    }
}
