package io.github.deadly447.g5prog.ui;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.deadly447.g5prog.core.Clone;
import io.github.deadly447.g5prog.core.Image;
import io.github.deadly447.g5prog.core.Setting;
import io.github.deadly447.g5prog.core.Trace;

/**
 * The image being edited, kept on the phone between runs (files/current.img), with where it came from, the
 * radio's own answers from the last connection, the settings table and a log for when something goes wrong.
 * Backups (files/backups) are written after every read and before every write.
 */
final class AppState {
    private static AppState inst;

    Image image;
    /** What the radio held at the last read or write: the edits are counted against it. */
    Image base;
    String source = "";
    Clone.Info info;
    final List<Setting> settings;
    final List<String> log = Collections.synchronizedList(new ArrayList<>());
    final Trace trace = t -> {
        log.add(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + t);
        while (log.size() > 400) log.remove(0);
    };
    private final File dir;

    static synchronized AppState get(Context c) {
        if (inst == null) inst = new AppState(c.getApplicationContext());
        return inst;
    }

    private AppState(Context c) {
        dir = c.getFilesDir();
        try {
            settings = Setting.load(new String(readAll(c.getAssets().open("settings.json")), StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("settings.json: " + e);
        }
        try {
            image = Image.fromImg(Files.readAllBytes(new File(dir, "current.img").toPath()));
            File b = new File(dir, "base.img");
            if (b.exists()) base = Image.fromImg(Files.readAllBytes(b.toPath()));
            File s = new File(dir, "source.txt");
            if (s.exists()) source = new String(Files.readAllBytes(s.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            image = null;
        }
    }

    static byte[] readAll(java.io.InputStream in) throws IOException {
        // InputStream.readAllBytes() is Android 13+; the app runs on 8+
        try (in) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    boolean has() { return image != null; }

    int changes() { return image == null || base == null ? 0 : image.diff(base); }

    /** Saves the working image (after every edit). */
    void save() {
        if (image == null) return;
        try {
            Files.write(new File(dir, "current.img").toPath(), image.toImg());
            if (base != null) Files.write(new File(dir, "base.img").toPath(), base.toImg());
            else new File(dir, "base.img").delete();
            Files.write(new File(dir, "source.txt").toPath(), source.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            trace.note("saving the working copy failed: " + e.getMessage());
        }
    }

    void set(Image img, Image radioHas, String from) {
        image = img;
        base = radioHas;
        source = from;
        save();
    }

    File backups() {
        File b = new File(dir, "backups");
        b.mkdirs();
        return b;
    }

    /** Keeps a copy of what a radio held; returns the file. */
    File backup(Image img, String why) throws IOException {
        String n = why + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".img";
        File f = new File(backups(), n);
        Files.write(f.toPath(), img.toImg());
        return f;
    }

    List<File> backupList() {
        File[] f = backups().listFiles((d, n) -> n.endsWith(".img"));
        if (f == null) return new ArrayList<>();
        Arrays.sort(f, (a, b) -> b.getName().compareTo(a.getName()));
        return new ArrayList<>(Arrays.asList(f));
    }
}
