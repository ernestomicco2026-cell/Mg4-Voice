// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;

import com.mg4.voice.svc.Diag;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Registrazioni dei comandi (0.7.0): l'audio GREZZO del microfono di ogni comando viene salvato in WAV
 * (16 kHz mono) nella cartella dei log, con quello che e' stato capito nel nome del file. Servono a capire se il
 * problema e' il microfono (livello, rumore, distorsione) e a riprovare il riconoscimento fuori dall'auto.
 * Si tengono le ultime {@value #KEEP}; vengono inviate con i log (massimo {@value #MAX_UPLOAD_PER_DAY} al giorno).
 * Interruttore nelle impostazioni ("Salva le registrazioni dei comandi").
 */
public final class Recordings {

    private Recordings() {}

    private static final int KEEP = 60;
    private static final int MAX_UPLOAD_PER_DAY = 40;
    public static volatile boolean enabled = true;
    private static volatile Context app;
    private static String uploadDay = "";
    private static int uploadedToday;

    public static void init(Context c) { app = c.getApplicationContext(); }

    /** Contenitore dell'audio di un ascolto (massimo 10 s). */
    public static final class Buffer {
        private final ByteArrayOutputStream pcm = new ByteArrayOutputStream(32000 * 6);
        public void add(short[] b, int n) {
            if (pcm.size() > 32000 * 10) return;
            byte[] x = new byte[n * 2];
            for (int i = 0; i < n; i++) { x[2 * i] = (byte) b[i]; x[2 * i + 1] = (byte) (b[i] >> 8); }
            pcm.write(x, 0, x.length);
        }
        public int bytes() { return pcm.size(); }
    }

    /** Ultimo ascolto in WAV (sempre in memoria, anche con il salvataggio spento): per gli allenamenti (1.0). */
    public static volatile byte[] lastWav;
    public static volatile long lastWavMs;

    /** Salva in WAV (in background) e lo mette in coda per l'invio con i log. */
    public static void save(final Buffer b, final String free, final String guided) {
        final Context c = app;
        if (b != null && b.bytes() >= 3200) { lastWav = wav(b.pcm.toByteArray()); lastWavMs = System.currentTimeMillis(); }
        if (!enabled || c == null || b == null || b.bytes() < 3200) return;
        new Thread(() -> {
            try {
                File dir = new File(Diag.logDir(c), "audio");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                String time = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
                String name = time + "_" + slug(free) + (guided == null || guided.isEmpty() ? "" : "__g_" + slug(guided)) + ".wav";
                byte[] wav = wav(b.pcm.toByteArray());
                File f = new File(dir, name);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(wav); }
                trim(dir);
                String day = time.substring(0, 8);
                synchronized (Recordings.class) {
                    if (!day.equals(uploadDay)) { uploadDay = day; uploadedToday = 0; }
                    if (uploadedToday < MAX_UPLOAD_PER_DAY) {
                        uploadedToday++;
                        com.mg4.voice.svc.LogUploader.uploadFile("audio/" + name, wav);
                    }
                }
            } catch (Throwable e) {
                Diag.error("audio", "registrazione non salvata", e);
            }
        }, "salva-audio").start();
    }

    private static String slug(String s) {
        if (s == null || s.isEmpty()) return "vuoto";
        String t = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return t.length() > 50 ? t.substring(0, 50) : (t.isEmpty() ? "vuoto" : t);
    }

    private static void trim(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= KEEP) return;
        Arrays.sort(fs, (a, b) -> a.getName().compareTo(b.getName()));
        for (int i = 0; i < fs.length - KEEP; i++) //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
    }

    static byte[] wav(byte[] pcm) {
        int rate = 16000, len = pcm.length;
        byte[] h = new byte[44];
        put(h, 0, "RIFF"); le(h, 4, 36 + len); put(h, 8, "WAVE"); put(h, 12, "fmt ");
        le(h, 16, 16); h[20] = 1; h[22] = 1; le(h, 24, rate); le(h, 28, rate * 2); h[32] = 2; h[34] = 16;
        put(h, 36, "data"); le(h, 40, len);
        byte[] out = new byte[44 + len];
        System.arraycopy(h, 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, len);
        return out;
    }

    private static void put(byte[] b, int at, String s) { for (int i = 0; i < 4; i++) b[at + i] = (byte) s.charAt(i); }
    private static void le(byte[] b, int at, int v) { for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >> (8 * i)); }
}
