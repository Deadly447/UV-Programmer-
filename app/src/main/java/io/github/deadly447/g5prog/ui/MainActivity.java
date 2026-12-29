package io.github.deadly447.g5prog.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.deadly447.g5prog.core.Channel;
import io.github.deadly447.g5prog.core.Clone;
import io.github.deadly447.g5prog.core.CsvImport;
import io.github.deadly447.g5prog.core.Tones;
import io.github.deadly447.g5prog.core.Hex;
import io.github.deadly447.g5prog.core.Image;
import io.github.deadly447.g5prog.link.BleLink;

/** Home: read and write the radio, open and save .img files, backups, radio info and the log. */
public final class MainActivity extends Activity {
    static final int OPEN = 1, SAVE = 2, PERMS = 3, EXPORT = 4, CSV = 5;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private AppState st;
    private TextView status;
    private Runnable afterPerms;
    private File exporting;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        st = AppState.get(this);
        LinearLayout l = Ui.column(this, 18);
        l.addView(Ui.title(this, "5G Mini Programmer"));
        l.addView(Ui.text(this, "Baofeng UV-5G Mini · Bluetooth programming · based on CHIRP's driver", 13, Ui.DIM));
        status = Ui.text(this, "", 15, Ui.TEXT);
        status.setPadding(0, Ui.dp(this, 12), 0, 0);
        l.addView(status);

        l.addView(Ui.label(this, "Radio"));
        l.addView(Ui.button(this, "Read from radio", v -> withPerms(this::read)));
        l.addView(Ui.button(this, "Write to radio", v -> withPerms(this::confirmWrite)));
        l.addView(Ui.button(this, "Radio info", v -> showInfo()));

        l.addView(Ui.label(this, "Edit"));
        l.addView(Ui.button(this, "Channels", v -> open(ChannelsActivity.class)));
        l.addView(Ui.button(this, "Settings", v -> open(SettingsActivity.class)));

        l.addView(Ui.label(this, "Files"));
        l.addView(Ui.button(this, "Open .img file (CHIRP)", v -> openFile()));
        l.addView(Ui.button(this, "Save .img file (CHIRP)", v -> saveFile()));
        l.addView(Ui.button(this, "Import channels from CSV", v -> importCsv()));
        l.addView(Ui.button(this, "Backups", v -> showBackups()));
        l.addView(Ui.button(this, "Log", v -> showLog()));

        TextView note = Ui.text(this, "\nOn the radio: Menu → Wireless CPS → On. Transmit limits are set by the "
                + "radio's firmware; no programming app can change them.", 12, Ui.DIM);
        l.addView(note);
        setContentView(Ui.scroll(l));
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onDestroy() {
        bg.shutdownNow();
        super.onDestroy();
    }

    private void open(Class<?> c) {
        if (!st.has()) {
            Ui.info(this, "Nothing loaded", "Read the radio or open a .img file first.");
            return;
        }
        startActivity(new Intent(this, c));
    }

    void refresh() {
        if (!st.has()) {
            status.setText("Nothing loaded yet. Read the radio to start.");
            return;
        }
        int ch = 0;
        for (int n = 1; n <= Image.CHANNELS; n++) if ((st.image.data[Image.channelOffset(n)] & 0xFF) != 0xFF) ch++;
        int c = st.changes();
        status.setText(st.source + "\n" + ch + " channels in use · "
                + (st.base == null ? "not read from a radio" : c == 0 ? "no changes" : c + " bytes changed, not written yet"));
    }

    // ---- permissions ----

    private void withPerms(Runnable r) {
        String[] need = Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        List<String> missing = new ArrayList<>();
        for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (missing.isEmpty()) {
            r.run();
            return;
        }
        afterPerms = r;
        requestPermissions(missing.toArray(new String[0]), PERMS);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (code != PERMS) return;
        for (int x : res) if (x != PackageManager.PERMISSION_GRANTED) {
            Ui.info(this, "Bluetooth permission needed", "The app needs Bluetooth permission to reach the radio.");
            return;
        }
        if (afterPerms != null) afterPerms.run();
    }

    // ---- read and write ----

    private interface Job { void run(Clone c, Object[] prog) throws Exception; }

    private void connect(String title, Job job, Runnable then) {
        RadioPicker.pick(this, dev -> run(dev, title, job, then));
    }

    private void run(BluetoothDevice dev, String title, Job job, Runnable then) {
        Object[] prog = Ui.progress(this, title);
        AlertDialog d = (AlertDialog) prog[0];
        TextView t = (TextView) prog[2];
        t.setText("Connecting to " + dev.getAddress() + "…");
        bg.execute(() -> {
            String err = null;
            try (BleLink link = new BleLink(this, dev, st.trace)) {
                Clone c = new Clone(link, st.trace);
                c.timeoutMs = 4000;          // Bluetooth plus the radio's flash writes; CHIRP's serial timeout is similar
                job.run(c, prog);
                if (c.info != null) st.info = c.info;
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
                st.trace.note("failed: " + err);
            }
            String fe = err;
            runOnUiThread(() -> {
                d.dismiss();
                refresh();
                if (fe != null) Ui.info(this, title + " failed", fe);
                else if (then != null) then.run();
            });
        });
    }

    private Clone.Progress bar(Object[] prog, String what) {
        ProgressBar p = (ProgressBar) prog[1];
        TextView t = (TextView) prog[2];
        return (done, total) -> runOnUiThread(() -> {
            p.setProgress(done * 100 / total);
            t.setText(what + " " + done + " of " + total + " blocks");
        });
    }

    private Image lastRead;
    private File lastBackup;

    private void read() {
        Runnable go = () -> connect("Reading the radio", (c, prog) -> {
            lastRead = c.read(bar(prog, "Reading"));
            lastBackup = st.backup(lastRead, "read");
        }, () -> {
            Image written = st.base != null && st.source.startsWith("Written") ? st.base : null;
            st.set(lastRead, lastRead.copy(), "Read from radio " + now());
            String check = written == null ? ""
                    : lastRead.diff(written) == 0 ? "\n\nIt matches what this app last wrote."
                    : "\n\n" + lastRead.diff(written) + " bytes differ from what this app last wrote.";
            refresh();
            Ui.info(this, "Read done", "Backup saved as " + lastBackup.getName() + "." + check
                    + "\n\nIf the radio's screen stays in programming mode, turn it off and on.");
        });
        if (st.has() && st.changes() > 0) {
            new AlertDialog.Builder(this).setTitle("Replace your changes?")
                    .setMessage("You have " + st.changes() + " bytes of changes that aren't written to the radio. "
                            + "Reading replaces them. Save a .img file first if you want to keep them.")
                    .setPositiveButton("Read anyway", (x, y) -> go.run())
                    .setNegativeButton("Cancel", null).show();
        } else go.run();
    }

    private void confirmWrite() {
        if (!st.has()) {
            Ui.info(this, "Nothing loaded", "Read the radio or open a .img file first.");
            return;
        }
        String backup = st.base == null
                ? "This image wasn't read from the radio, so there's no backup of what the radio holds now. "
                + "Read the radio first if you may want to go back.\n\n"
                : "";
        new AlertDialog.Builder(this).setTitle("Write to the radio?")
                .setMessage(backup + "The whole memory is written: all channels and all settings"
                        + (st.base == null ? "" : " (" + st.changes() + " bytes differ from the last read)")
                        + ". Keep the radio close and switched on until it's done.\n\n"
                        + "Only a UV-5G Mini on firmware V0.05 is written to; anything else is refused.")
                .setPositiveButton("Write", (x, y) -> write())
                .setNegativeButton("Cancel", null).show();
    }

    private void write() {
        Image img = st.image.copy();
        connect("Writing the radio", (c, prog) -> c.write(img, bar(prog, "Writing")), () -> {
            st.set(st.image, img, "Written to radio " + now());
            refresh();
            Ui.info(this, "Write done", "Turn the radio off and on so it loads the new memory.\n\n"
                    + "To check, read the radio again: the app tells you whether it matches what was written.");
        });
    }

    static String now() { return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()); }

    // ---- info, log ----

    private void showInfo() {
        Clone.Info i = st.info;
        String s = i == null ? "No radio contacted since the app started. Read the radio to see its answers."
                : "Hello answered: " + new String(i.hello) + (i.gmrsV05 ? " (UV-5G Mini V0.05)" : " (older V0.01)")
                + "\n\nBand info (F, 16 bytes, read only):\n" + Hex.of(i.f) + "\n" + Hex.ascii(i.f)
                + "\n\nModel info (M, 15 bytes):\n" + Hex.of(i.m) + "\n" + Hex.ascii(i.m)
                + "\n\nThe F reply is what the radio tells programming software about its bands. The radio itself "
                + "doesn't use it: its transmit range is fixed in its firmware.";
        Ui.info(this, "Radio info", s + "\n\nLoaded: " + (st.has() ? st.source : "nothing"));
    }

    private void showLog() {
        String s = String.join("\n", new ArrayList<>(st.log));
        new AlertDialog.Builder(this).setTitle("Log").setMessage(s.isEmpty() ? "(empty)" : s)
                .setPositiveButton("Close", null)
                .setNeutralButton("Copy", (d, w) -> {
                    ClipboardManager cm = getSystemService(ClipboardManager.class);
                    cm.setPrimaryClip(ClipData.newPlainText("5G Mini Programmer log", s));
                }).show();
    }

    // ---- files ----

    private void openFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i, OPEN);
    }

    private void saveFile() {
        if (!st.has()) {
            Ui.info(this, "Nothing loaded", "Read the radio or open a .img file first.");
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, "UV-5G Mini " + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".img");
        startActivityForResult(i, SAVE);
    }

    private void importCsv() {
        if (!st.has()) {
            Ui.info(this, "Nothing loaded", "Read the radio first: imported channels are added to what it holds.");
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "text/comma-separated-values",
                        "text/plain", "application/csv", "application/vnd.ms-excel", "application/octet-stream"});
        startActivityForResult(i, CSV);
    }

    /** Shows where every row would go, and what can't be imported, before anything changes. */
    private void previewCsv(String text, String fileName) {
        CsvImport.Parsed parsed = CsvImport.parse(text);
        CsvImport.Plan plan = CsvImport.plan(st.image, parsed);
        StringBuilder s = new StringBuilder();
        if (plan.placed.isEmpty()) s.append("Nothing in this file can be imported.\n");
        else s.append(plan.placed.size()).append(" channel").append(plan.placed.size() == 1 ? "" : "s")
                .append(" go into empty channels ").append(plan.placed.get(0).channel.number).append("-")
                .append(plan.placed.get(plan.placed.size() - 1).channel.number)
                .append(". Channels in use and the GMRS channels 1-30 aren't changed.\n\n");
        for (CsvImport.Placed p : plan.placed) {
            Channel c = p.channel;
            String d = c.duplex();
            String shift = d.equals("+") || d.equals("-") ? " " + d + Channel.mhz(Math.abs(c.txHz - c.rxHz))
                    : d.equals("split") ? " TX " + Channel.mhz(c.txHz) : d.equals("off") ? " TX off" : "";
            String tone = c.txTone == 0 && c.rxTone == 0 ? "" : " " + Tones.label(c.txTone)
                    + (c.rxTone != c.txTone ? "/" + Tones.label(c.rxTone) : "");
            s.append(String.format(Locale.US, "%03d  %s %s%s%s %s%n", c.number, Channel.mhz(c.rxHz), c.name, shift,
                    tone, c.lowPower ? "Low" : "High"));
        }
        List<CsvImport.Problem> skipped = new ArrayList<>(plan.refused);
        skipped.addAll(parsed.unreadable);
        skipped.addAll(parsed.replaced);
        if (!skipped.isEmpty()) {
            s.append("\nNot imported (").append(skipped.size()).append("):\n");
            for (CsvImport.Problem p : skipped) s.append("• ").append(p).append("\n");
        }
        TextView t = Ui.text(this, s.toString(), 12, Ui.TEXT);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        LinearLayout box = Ui.column(this, 16);
        box.addView(t);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Import " + fileName)
                .setView(Ui.scroll(box)).setNegativeButton("Cancel", null);
        if (!plan.placed.isEmpty()) b.setPositiveButton("Import " + plan.placed.size(), (d, w) -> {
            CsvImport.apply(st.image, plan);
            st.save();
            st.trace.note("imported " + plan.placed.size() + " channels from " + fileName);
            refresh();
            Ui.info(this, "Imported", plan.placed.size() + " channels added to the image on the phone. "
                    + "Check them under Channels, then Write to radio.");
        });
        b.show();
    }

    private void showBackups() {
        List<File> f = st.backupList();
        if (f.isEmpty()) {
            Ui.info(this, "Backups", "None yet. A backup is saved every time the radio is read.");
            return;
        }
        String[] names = new String[f.size()];
        for (int i = 0; i < names.length; i++) names[i] = f.get(i).getName();
        new AlertDialog.Builder(this).setTitle("Backups (newest first)")
                .setItems(names, (d, i) -> backupMenu(f.get(i)))
                .setNegativeButton("Close", null).show();
    }

    private void backupMenu(File file) {
        new AlertDialog.Builder(this).setTitle(file.getName())
                .setItems(new String[]{"Load into the editor", "Save a copy as a file", "Delete"}, (d, w) -> {
                    try {
                        if (w == 0) {
                            Image img = Image.fromImg(Files.readAllBytes(file.toPath()));
                            st.set(img, img.copy(), "Backup " + file.getName());
                            refresh();
                        } else if (w == 1) {
                            exporting = file;
                            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                    .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                                    .putExtra(Intent.EXTRA_TITLE, file.getName()), EXPORT);
                        } else {
                            new AlertDialog.Builder(this).setTitle("Delete " + file.getName() + "?")
                                    .setPositiveButton("Delete", (x, y) -> file.delete())
                                    .setNegativeButton("Cancel", null).show();
                        }
                    } catch (Exception e) {
                        Ui.info(this, "Backup", e.getMessage());
                    }
                }).show();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            if (req == OPEN) {
                byte[] b = AppState.readAll(getContentResolver().openInputStream(u));
                Image img = Image.fromImg(b);
                String name0 = u.getLastPathSegment() == null ? "file" : u.getLastPathSegment();
                String name = name0.substring(name0.lastIndexOf('/') + 1);
                Runnable load = () -> {
                    // edits are counted against the last read, if there was one
                    st.set(img, st.base, "Opened " + name);
                    refresh();
                };
                if (st.has() && st.changes() > 0) {
                    new AlertDialog.Builder(this).setTitle("Replace your changes?")
                            .setMessage("Opening the file replaces the image you're editing.")
                            .setPositiveButton("Open", (x, y) -> load.run()).setNegativeButton("Cancel", null).show();
                } else load.run();
            } else if (req == CSV) {
                String text = new String(AppState.readAll(getContentResolver().openInputStream(u)),
                        java.nio.charset.StandardCharsets.UTF_8);
                String name = u.getLastPathSegment() == null ? "CSV" : u.getLastPathSegment();
                int slash = name.lastIndexOf('/');
                previewCsv(text, slash >= 0 ? name.substring(slash + 1) : name);
            } else if (req == SAVE || req == EXPORT) {
                byte[] b = req == SAVE ? st.image.toImg() : Files.readAllBytes(exporting.toPath());
                try (OutputStream out = getContentResolver().openOutputStream(u, "wt")) {
                    out.write(b);
                }
                Ui.info(this, "Saved", "Saved as a CHIRP image. It opens in CHIRP as Baofeng UV-5G Mini.");
            }
        } catch (Exception e) {
            Ui.info(this, "File", e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }
}
