// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Log automatico di MG4 Voce.
 *
 * Ogni evento (tasti al volante, frasi riconosciute, comandi inviati all'auto con esito e tempi,
 * motori vocali, focus vocale, errori, crash) viene:
 *  - scritto su logcat (tag MG4Voce);
 *  - aggiunto SUBITO al file del giorno: Android/data/com.mg4.voice/files/logs/mg4voce-AAAAMMGG.log
 *    (si tengono gli ultimi 14 giorni);
 *  - tenuto in memoria per la pagina Diagnostica.
 *
 * {@link #saveLog} crea un log completo (valori, eventi, crash, logcat) e lo copia su ogni memoria
 * disponibile, compresa la chiavetta USB. Alla chiavetta inserita la copia parte da sola.
 */
public final class Diag {

    public static final String TAG = "MG4Voce";
    private static final int MAX_EVENTS = 600;
    private static final int KEEP_DAYS = 14;

    private static final Map<String, String> VALUES = new TreeMap<>();
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static final ArrayDeque<String> ERRORS = new ArrayDeque<>();

    private static volatile Context app;
    private static Handler io;
    private static volatile Listener listener;

    /** La pagina Diagnostica si registra per vedere gli eventi in diretta. */
    public interface Listener { void onEvent(String line); }

    private Diag() {}

    public static synchronized void init(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        HandlerThread t = new HandlerThread("mg4voce-log");
        t.start();
        io = new Handler(t.getLooper());
        installCrashHandler();
        io.post(Diag::purgeOld);
        event("app", "avvio " + version(app) + " · Android " + Build.VERSION.RELEASE
                + " · " + Build.MANUFACTURER + " " + Build.MODEL + " · " + Build.DISPLAY);
    }

    public static void setListener(Listener l) { listener = l; }

    // ------------------------------------------------------------------ scrittura

    /** Evento con categoria (es. "tasto", "vr", "stt", "tts", "nlu", "focus", "test"). */
    public static void event(String cat, String msg) {
        msg = Privacy.clean(msg);   // 1.0.0-beta.10: niente nomi della rubrica ne' numeri di telefono
        String line = time() + "  [" + cat + "] " + msg;
        Log.i(TAG, "[" + cat + "] " + msg);
        synchronized (Diag.class) {
            EVENTS.addLast(line);
            while (EVENTS.size() > MAX_EVENTS) EVENTS.removeFirst();
        }
        append(line);
        Listener l = listener;
        if (l != null) l.onEvent(line);
    }

    public static void error(String cat, String msg) {
        msg = Privacy.clean(msg);
        String line = time() + "  [" + cat + "] ERRORE " + msg;
        Log.w(TAG, "[" + cat + "] " + msg);
        synchronized (Diag.class) {
            EVENTS.addLast(line);
            while (EVENTS.size() > MAX_EVENTS) EVENTS.removeFirst();
            ERRORS.addLast(line);
            while (ERRORS.size() > 60) ERRORS.removeFirst();
        }
        append(line);
        Listener l = listener;
        if (l != null) l.onEvent(line);
    }

    public static void error(String cat, String msg, Throwable t) { error(cat, msg + " → " + trace(t)); }

    /** Valore "attuale" (ultimo letto); viene registrato come evento solo se cambia. */
    public static void put(String key, Object value) {
        String v = Privacy.clean(String.valueOf(value));
        String old;
        synchronized (Diag.class) { old = VALUES.put(key, v); }
        if (!v.equals(old)) event("valore", key + " = " + v);
    }

    /**
     * 1.0.0-beta.15: errore di rete (auto senza internet) nei controlli in sottofondo (aggiornamenti, avviso,
     * catalogo dei pacchetti, invio dei log). Prima ogni controllo scriveva una riga: centinaia al giorno. Ora una
     * sola riga al giorno, alla prima volta, e il conteggio resta tra i VALORI ATTUALI (rete.oggi). Il controllo si
     * riprova da solo come prima. Restituisce false se l'errore non e' di rete (allora lo si scrive come sempre).
     */
    public static boolean netFail(String key, Throwable e) {
        if (!isNetwork(e)) return false;
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        boolean first;
        String summary;
        synchronized (NET) {
            if (!day.equals(netDay)) { NET.clear(); netDay = day; }
            first = NET.isEmpty();
            Integer n = NET.get(key);
            NET.put(key, n == null ? 1 : n + 1);
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, Integer> x : NET.entrySet())
                sb.append(sb.length() > 0 ? ", " : "").append(x.getKey()).append(' ').append(x.getValue());
            summary = sb.toString();
        }
        putQuiet(key, "senza rete (" + e.getClass().getSimpleName() + "), si riprova da solo");
        putQuiet("rete.oggi", "controlli non riusciti per la rete: " + summary);
        if (first) event("rete", "auto senza internet (" + key + ": " + e.getClass().getSimpleName()
                + "): i controlli si riprovano da soli; il conteggio di oggi è in rete.oggi");
        return true;
    }

    /** Errore di rete: timeout, nome non risolto, connessione rifiutata, SSL interrotto (anche come causa). */
    public static boolean isNetwork(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.SocketTimeoutException || t instanceof java.net.UnknownHostException
                    || t instanceof java.net.ConnectException || t instanceof java.net.NoRouteToHostException
                    || t instanceof javax.net.ssl.SSLException || t instanceof java.net.SocketException) return true;
            String m = String.valueOf(t.getMessage());
            if (m.contains("Unable to resolve host") || m.equals("timeout")) return true;
        }
        return false;
    }

    private static final java.util.LinkedHashMap<String, Integer> NET = new java.util.LinkedHashMap<>();
    private static String netDay = "";

    /** 1.0.0-beta.14: ultimo valore registrato con put/putQuiet, null se non c'e'. */
    public static synchronized String get(String key) { return VALUES.get(key); }

    /** Come put, ma senza registrare un evento (valori che cambiano di continuo). */
    public static void putQuiet(String key, Object value) {
        synchronized (Diag.class) { VALUES.put(key, Privacy.clean(String.valueOf(value))); }
    }

    private static void append(final String line) {
        final Context c = app;
        Handler h = io;
        if (c == null || h == null) return;
        h.post(() -> {
            File f = dayFile(c, new Date());
            if (f == null) return;
            try (OutputStream o = new FileOutputStream(f, true)) {
                o.write((line + "\n").getBytes("UTF-8"));
            } catch (Exception e) {
                Log.w(TAG, "scrittura log", e);
            }
        });
    }

    public static File logDir(Context c) {
        File base = null;
        try { base = c.getExternalFilesDir(null); } catch (Exception ignored) {}
        if (base == null) base = c.getFilesDir();
        File d = new File(base, "logs");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private static File dayFile(Context c, Date d) {
        File dir = logDir(c);
        return new File(dir, "mg4voce-" + new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(d) + ".log");
    }

    private static void purgeOld() {
        Context c = app;
        if (c == null) return;
        File[] files = logDir(c).listFiles();
        if (files == null) return;
        long limit = System.currentTimeMillis() - KEEP_DAYS * 24L * 3600_000L;
        for (File f : files) if (f.lastModified() < limit) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    private static void installCrashHandler() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            String line = time() + "  [crash] thread " + t.getName() + " → " + trace(e);
            Log.e(TAG, line);
            // scrittura sincrona: il processo sta per morire
            try {
                File f = dayFile(app, new Date());
                try (OutputStream o = new FileOutputStream(f, true)) { o.write((line + "\n").getBytes("UTF-8")); }
            } catch (Throwable ignored) {}
            Avvio.record(app, "crash java");   // 1.0.0-beta.18: storia per verifica.avvio
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    // ------------------------------------------------------------------ lettura

    public static synchronized String values() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : VALUES.entrySet())
            sb.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
        return sb.toString();
    }

    public static synchronized List<String> recentEvents(int max) {
        List<String> out = new ArrayList<>(EVENTS);
        return out.size() > max ? out.subList(out.size() - max, out.size()) : out;
    }

    public static synchronized String errors() {
        StringBuilder sb = new StringBuilder();
        for (String s : ERRORS) sb.append(s).append('\n');
        return sb.length() == 0 ? "nessuno\n" : sb.toString();
    }

    /** Log completo: intestazione, valori, errori, file del giorno, crash di sistema, logcat dell'app. */
    public static String buildLog(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("MG4 Voce ").append(version(c)).append('\n');
        sb.append(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ITALY).format(new Date())).append('\n');
        sb.append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
          .append(") · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
          .append(" · ").append(Build.DISPLAY).append(" · ABI ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append("\n\n");
        sb.append("===== MOTORI =====\n").append(AssistantService.engineStatus()).append('\n');
        sb.append("===== VALORI ATTUALI =====\n").append(values()).append('\n');
        sb.append("===== ERRORI RECENTI =====\n").append(errors()).append('\n');
        sb.append("===== LOG DI OGGI =====\n").append(readTail(dayFile(c, new Date()), 300_000)).append('\n');
        sb.append("===== CRASH RECENTI (tutte le app) =====\n")
          .append(exec(new String[]{"logcat", "-d", "-b", "crash", "-v", "time", "-t", "300"})).append('\n');
        sb.append("===== LOGCAT DI MG4 VOCE =====\n")
          .append(exec(new String[]{"logcat", "-d", "-v", "time", "-t", "2000", "--pid=" + android.os.Process.myPid()}));
        sb.append("\n===== LOGCAT SERVIZIO VOCE SAIC =====\n")
          .append(exec(new String[]{"logcat", "-d", "-v", "time", "-t", "400", "-s",
                  "VrSpeechService:*", "VoiceService:*", "SaicVoice:*", "VrReleatedState:*"}));
        // 1.0.0-beta.10: anche il logcat e le righe scritte dalle versioni precedenti passano dal filtro
        return Privacy.clean(sb.toString());
    }

    /** Risultato del salvataggio: percorsi scritti e se e' finito anche su chiavetta. */
    public static final class Saved {
        public final List<String> paths = new ArrayList<>();
        public boolean onUsb;
    }

    /**
     * Salva il log completo, piu' i file giornalieri, nella cartella MG4Voce-log di ogni memoria
     * disponibile (chiavetta USB compresa). Da chiamare fuori dal thread principale.
     */
    public static Saved saveLog(Context c) {
        Saved out = new Saved();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ITALY).format(new Date());
        byte[] full;
        try { full = buildLog(c).getBytes("UTF-8"); } catch (Exception e) { full = new byte[0]; }

        // file completo anche nella cartella dei log interni
        writeFile(new File(logDir(c), "mg4voce-completo-" + stamp + ".txt"), full);

        for (File root : candidateRoots(c)) {
            try {
                File dir = new File(root, "MG4Voce-log");
                if (!dir.isDirectory() && !dir.mkdirs()) continue;
                File f = new File(dir, "mg4voce-completo-" + stamp + ".txt");
                if (!writeFile(f, full)) continue;
                File[] days = logDir(c).listFiles();
                if (days != null) for (File d : days)
                    if (d.getName().endsWith(".log")) copy(d, new File(dir, d.getName()));
                out.paths.add(f.getAbsolutePath());
                if (isUsb(root)) out.onUsb = true;
            } catch (Exception e) {
                Log.w(TAG, "log non salvato in " + root + ": " + e);
            }
        }
        event("log", out.paths.isEmpty() ? "salvataggio: nessuna memoria scrivibile"
                : "salvato in " + out.paths + (out.onUsb ? " (anche su USB)" : ""));
        LogUploader.requestNow();
        return out;
    }

    /** Cartelle dove provare a scrivere: memorie dell'app (anche USB), radice /sdcard, volumi /storage/*. */
    private static List<File> candidateRoots(Context c) {
        List<File> roots = new ArrayList<>();
        try {
            File[] ext = c.getExternalFilesDirs(null);
            if (ext != null) for (File f : ext) if (f != null) roots.add(f);
        } catch (Exception ignored) {}
        try { roots.add(Environment.getExternalStorageDirectory()); } catch (Exception ignored) {}
        File[] vols = new File("/storage").listFiles();
        if (vols != null) for (File v : vols) {
            String n = v.getName();
            if (n.equals("emulated") || n.equals("self")) continue;
            if (v.isDirectory()) roots.add(v);           // chiavetta USB montata in /storage/XXXX-XXXX
        }
        File mnt = new File("/mnt/media_rw");
        File[] mv = mnt.listFiles();
        if (mv != null) for (File v : mv) if (v.isDirectory()) roots.add(v);
        // niente doppioni
        List<File> out = new ArrayList<>();
        for (File f : roots) {
            boolean dup = false;
            for (File o : out) if (o.getAbsolutePath().equals(f.getAbsolutePath())) dup = true;
            if (!dup) out.add(f);
        }
        return out;
    }

    private static boolean isUsb(File root) {
        String p = root.getAbsolutePath();
        try { if (Environment.isExternalStorageRemovable(root)) return true; } catch (Exception ignored) {}
        return (p.startsWith("/storage/") && !p.startsWith("/storage/emulated") && !p.startsWith("/storage/self"))
                || p.startsWith("/mnt/media_rw/");
    }

    // ------------------------------------------------------------------ util

    private static boolean writeFile(File f, byte[] data) {
        try (OutputStream o = new FileOutputStream(f)) { o.write(data); return true; }
        catch (Exception e) { return false; }
    }

    private static void copy(File src, File dst) {
        try (InputStream in = new FileInputStream(src); OutputStream o = new FileOutputStream(dst)) {
            byte[] b = new byte[32768];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
        } catch (Exception ignored) {}
    }

    private static String readTail(File f, int maxBytes) {
        if (f == null || !f.exists()) return "(vuoto)\n";
        try (InputStream in = new FileInputStream(f)) {
            long len = f.length();
            if (len > maxBytes) { long skip = len - maxBytes; while (skip > 0) skip -= in.skip(skip); }
            byte[] b = new byte[(int) Math.min(len, maxBytes)];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new String(b, 0, off, "UTF-8");
        } catch (Exception e) {
            return "(non leggibile: " + e + ")\n";
        }
    }

    private static String exec(String[] cmd) {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
                String l;
                while ((l = r.readLine()) != null) sb.append(l).append('\n');
            }
            p.waitFor();
        } catch (Exception e) {
            sb.append("non disponibile: ").append(e).append('\n');
        }
        return sb.length() == 0 ? "nessuna riga\n" : sb.toString();
    }

    public static String trace(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String[] lines = sw.toString().split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length && i < 14; i++) sb.append(i == 0 ? "" : "\n      ").append(lines[i].trim());
        return sb.toString();
    }

    private static String time() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.ITALY).format(new Date());
    }

    public static String version(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }
}
