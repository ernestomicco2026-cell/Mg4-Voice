// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Allenamenti salvati (1.0): ogni procedura (configurazione iniziale, allenamento veloce, addestramento, prova
 * essenziale, frasi naturali...) produce un file JSON con tutte le frasi: cosa si chiedeva di dire, cosa ha
 * sentito il riconoscimento (libero e guidato), cosa ha capito l'interprete, se era giusto, al tentativo numero.
 * Con il consenso dell'utente il JSON e le registrazioni delle frasi interessanti (sbagliate, imparate, frasi
 * naturali; massimo {@value #MAX_WAV}) vanno nel repository degli allenamenti tramite il ponte:
 *   Allenamenti/&lt;codice installazione&gt;/&lt;aaaa-mm-gg&gt;/&lt;hhmmss&gt;-&lt;procedura&gt;.json (+ .wav)
 * Servono a costruire, con i dati di tutti, la versione stabile (regole e correzioni valide per tutti).
 * Anonimo: nessun numero di telaio, solo il codice casuale dell'installazione.
 */
public final class TrainingLog {

    private TrainingLog() {}

    public static final String FOLDER = "Allenamenti";
    private static final int MAX_WAV = 12;

    private static volatile Context app;
    private static JSONObject cur;
    private static JSONArray phrases, steps;
    private static final List<Object[]> wavs = new ArrayList<>();
    private static String stamp = "", proc = "";

    public static void init(Context c) { app = c.getApplicationContext(); }

    public static synchronized boolean active() { return cur != null; }

    /** Inizio di una procedura. */
    public static synchronized void begin(String procedure) {
        try {
            Context c = app;
            cur = new JSONObject();
            phrases = new JSONArray();
            steps = new JSONArray();
            wavs.clear();
            proc = procedure;
            Date now = new Date();
            stamp = new SimpleDateFormat("HHmmss", Locale.ROOT).format(now);
            cur.put("procedura", procedure);
            cur.put("inizio", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(now));
            if (c != null) {
                Prefs p = new Prefs(c);
                cur.put("lingua", p.lang());
                cur.put("voce", p.voice());
                try {
                    PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
                    cur.put("app", pi.versionName);
                } catch (Exception ignored) {}
            }
            cur.put("firmware", com.mg4.voice.car.Firmware.model());
            cur.put("microfono", c != null ? Training.summary(c) : "");
        } catch (Exception e) {
            Diag.error("allenamento", "inizio: " + e);
        }
    }

    /**
     * Una frase detta durante l'allenamento.
     * kind: "comando", "naturale", "essenziale", "attivazione"; prompt: cosa e' stato chiesto di dire;
     * expected: cosa doveva capire; ok: capita giusta; learned: imparata come correzione.
     */
    public static synchronized void phrase(String kind, String prompt, String expected, String free, String guided,
                                           String understood, boolean ok, int attempt, boolean learned) {
        if (cur == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("tipo", kind);
            o.put("chiesto", prompt);
            o.put("atteso", expected);
            o.put("libero", free == null ? "" : free);
            o.put("guidato", guided == null ? "" : guided);
            o.put("capito", understood == null ? "" : understood);
            o.put("ok", ok);
            o.put("tentativo", attempt);
            if (learned) o.put("imparata", true);
            // registrazione: solo le frasi che servono a migliorare (sbagliate, imparate, frasi naturali)
            byte[] wav = com.mg4.voice.audio.Recordings.lastWav;
            boolean fresh = System.currentTimeMillis() - com.mg4.voice.audio.Recordings.lastWavMs < 15_000;
            if (wav != null && fresh && wavs.size() < MAX_WAV && (!ok || learned || "naturale".equals(kind))) {
                String name = stamp + "-" + (phrases.length() + 1) + ".wav";
                o.put("audio", name);
                wavs.add(new Object[]{name, wav});
            }
            phrases.put(o);
        } catch (Exception e) {
            Diag.error("allenamento", "frase: " + e);
        }
    }

    /** L'ultima frase registrata e' stata imparata come correzione. */
    public static synchronized void markLearned() {
        if (cur == null || phrases.length() == 0) return;
        try { phrases.getJSONObject(phrases.length() - 1).put("imparata", true); } catch (Exception ignored) {}
    }

    /** Esito di un passo della procedura. */
    public static synchronized void step(String title, String status, String detail) {
        if (cur == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("passo", title);
            o.put("esito", status);
            o.put("dettaglio", detail);
            steps.put(o);
        } catch (Exception ignored) {}
    }

    /** Fine della procedura: salva in locale e, se c'e' il consenso, invia. */
    public static synchronized void end(boolean interrupted) {
        if (cur == null) return;
        Context c = app;
        try {
            cur.put("fine", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(new Date()));
            cur.put("interrotta", interrupted);
            cur.put("passi", steps);
            cur.put("frasi", phrases);
            if (phrases.length() == 0 && steps.length() == 0) { cur = null; return; }
            byte[] json = cur.toString(1).getBytes("UTF-8");
            String slug = proc.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            String name = stamp + "-" + (slug.isEmpty() ? "allenamento" : slug) + ".json";
            if (c != null) {
                File dir = new File(c.getFilesDir(), "allenamenti");
                Packs.write(new File(dir, new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()) + "-" + name), json);
                trim(dir);
            }
            int ok = 0;
            for (int i = 0; i < phrases.length(); i++) if (phrases.getJSONObject(i).optBoolean("ok")) ok++;
            Diag.event("allenamento", "\"" + proc + "\": " + ok + "/" + phrases.length() + " frasi giuste, "
                    + wavs.size() + " registrazioni");
            if (c != null && new Prefs(c).shareTraining()) {
                LogUploader.uploadTo(FOLDER, name, json);
                for (Object[] w : wavs) LogUploader.uploadTo(FOLDER, (String) w[0], (byte[]) w[1]);
            }
        } catch (Exception e) {
            Diag.error("allenamento", "fine: " + e);
        } finally {
            cur = null;
            wavs.clear();
        }
    }

    /** 1.0.0-beta.18 (issue #3): verifica.allenamento, ultimo allenamento completato o dove si e' fermato. */
    public static String check(Context c) {
        try {
            File[] fs = new File(c.getFilesDir(), "allenamenti").listFiles();
            if (fs == null || fs.length == 0) return "non disponibile: nessun allenamento fatto";
            java.util.Arrays.sort(fs, (a, b) -> a.getName().compareTo(b.getName()));
            File f = fs[fs.length - 1];
            JSONObject o;
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { o = new JSONObject(new String(Packs.readAll(in), "UTF-8")); }
            JSONArray ph = o.optJSONArray("frasi"), st = o.optJSONArray("passi");
            int ok = 0, n = ph == null ? 0 : ph.length();
            for (int i = 0; i < n; i++) if (ph.getJSONObject(i).optBoolean("ok")) ok++;
            String when = o.optString("inizio", "?");
            String what = "\"" + o.optString("procedura", "?") + "\" del " + when + " (" + o.optString("lingua", "?") + ") · " + ok + "/" + n + " frasi giuste";
            if (!o.optBoolean("interrotta")) return "✓ ultimo allenamento completato: " + what;
            String last = st != null && st.length() > 0 ? st.getJSONObject(st.length() - 1).optString("passo", "?") : "prima del primo passo";
            return "✗ ultimo allenamento fermato dopo \"" + last + "\": " + what;
        } catch (Throwable e) {
            return "non disponibile: " + e.getClass().getSimpleName();
        }
    }

    private static void trim(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= 100) return;
        java.util.Arrays.sort(fs, (a, b) -> a.getName().compareTo(b.getName()));
        for (int i = 0; i < fs.length - 100; i++) //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
    }
}
