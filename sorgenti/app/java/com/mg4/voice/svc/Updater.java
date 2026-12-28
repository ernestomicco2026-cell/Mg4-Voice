// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;

/**
 * Aggiornamento automatico (1.0), come MG4 Launcher: legge le Release del repository pubblico {@value #REPO}
 * (anche le beta, cioe' le "pre-release"), scarica l'APK allegato e lo installa con PackageInstaller senza
 * conferma (l'app e' firmata con la chiave di sistema). Le note della release si salvano prima di installare e
 * dopo il riavvio compaiono nel popup delle novita'.
 * Automatico: 2 minuti dopo l'avvio e poi ogni 6 ore, solo con la rete e mai durante una conversazione.
 */
public final class Updater {

    public static final String REPO = "ernestomicco2026-cell/mg4-voice";
    private static final String ACTION_RESULT = "com.mg4.voice.INSTALL_RESULT";

    public static final class Release {
        public String tag = "", notes = "", apkUrl, apkName = "";
        public long apkSize;
        /** 1.0.0-beta.12: id dell'allegato su GitHub (cambia se l'APK viene ricaricato con lo stesso tag). */
        public long apkId;
        public boolean newer;
    }

    public interface Status { void update(String text, boolean busy); }

    private Updater() {}

    private static volatile boolean busy;
    public static boolean busy() { return busy; }

    public static String currentVersion(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    /** Ultima release (comprese le beta), bloccante. */
    public static Release latest(Context c) throws Exception {
        HttpURLConnection con = Packs.open("https://api.github.com/repos/" + REPO + "/releases?per_page=10");
        con.setRequestProperty("Accept", "application/vnd.github+json");
        int code = con.getResponseCode();
        if (code != 200) { con.disconnect(); throw new Exception("GitHub HTTP " + code); }
        JSONArray arr = new JSONArray(new String(Packs.readAll(con.getInputStream()), "UTF-8"));
        con.disconnect();
        Release best = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (o.optBoolean("draft")) continue;
            Release r = new Release();
            r.tag = o.optString("tag_name");
            r.notes = o.optString("body");
            JSONArray as = o.optJSONArray("assets");
            for (int k = 0; as != null && k < as.length(); k++) {
                JSONObject a = as.getJSONObject(k);
                if (a.optString("name").toLowerCase().endsWith(".apk")) {
                    r.apkUrl = a.optString("browser_download_url");
                    r.apkName = a.optString("name");
                    r.apkSize = a.optLong("size");
                    r.apkId = a.optLong("id");
                    break;
                }
            }
            if (r.apkUrl == null) continue;
            if (best == null || compare(r.tag, best.tag) > 0) best = r;
        }
        if (best == null) throw new Exception("nessuna versione pubblicata");
        best.newer = compare(best.tag, currentVersion(c)) > 0;
        return best;
    }

    /** Tentativi di download per ogni controllo e attese tra un tentativo e l'altro (ms). */
    static final int ATTEMPTS = 3;
    static final long[] WAIT_MS = {15_000, 45_000};

    /**
     * Scarica e installa (bloccante fino all'avvio dell'installazione).
     *
     * 1.0.0-beta.10 (log: 2 auto ferme sulla beta.7 con "download HTTP 504", timeout e connessione interrotta; l'APK
     * e' passato da 13 a 18,5 MB): il file si scarica su disco (files/update/) e non in memoria; se la connessione
     * cade si riprende dal punto in cui era arrivato (Range), fino a 3 tentativi con attesa crescente. Se non basta,
     * il pezzo scaricato resta e il controllo successivo (all'accensione dopo, o tra 6 ore) riparte da li'.
     */
    public static void install(Context c, Release r, Status st) {
        if (busy || r == null || r.apkUrl == null) return;
        busy = true;
        try {
            File f = download(c, r, st);
            // note della versione: compariranno nel popup "Novità" al primo avvio della nuova versione
            prefs(c).edit().putString("notes_tag", r.tag).putString("notes", r.notes).apply();
            st.update("Installo " + r.tag + "… (l'assistente si riavvia)", true);
            Diag.event("aggiornamenti", "installo " + r.tag + " (" + f.length() / 1024 + " kB)");
            installApk(c, f, st);
        } catch (Exception e) {
            busy = false;
            Diag.error("aggiornamenti", e.toString());
            st.update("Aggiornamento non riuscito: " + e.getMessage(), false);
        }
    }

    private static File updateDir(Context c) {
        File d = new File(c.getFilesDir(), "update");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** Scarica r in files/update/&lt;tag&gt;.apk, riprendendo un download interrotto. */
    static File download(Context c, Release r, Status st) throws Exception {
        File dir = updateDir(c);
        // 1.0.0-beta.12: nel nome anche l'id dell'allegato. Se un APK viene ricaricato con lo stesso tag (beta.8: 107 → 108)
        // il pezzo vecchio non si riprende piu' attaccandolo al file nuovo (APK rotto con la dimensione giusta).
        String safe = (r.tag + "-" + r.apkId).replaceAll("[^A-Za-z0-9._-]", "_");
        File part = new File(dir, safe + ".apk.part");
        File done = new File(dir, safe + ".apk");
        File[] old = dir.listFiles();
        if (old != null) for (File o : old) if (!o.equals(part) && !o.equals(done)) o.delete();   // versioni precedenti
        if (done.isFile() && validApk(done, r.apkSize)) return done;
        done.delete();
        Exception last = null;
        for (int k = 1; k <= ATTEMPTS; k++) {
            long have = part.isFile() ? part.length() : 0;
            Diag.event("aggiornamenti", "download " + r.tag + ": tentativo " + k + "/" + ATTEMPTS
                    + (have > 0 ? " · riprendo da " + have / 1024 + " kB" : "") + (r.apkSize > 0 ? " su " + r.apkSize / 1024 + " kB" : ""));
            try {
                fetch(r, part, st);
                if (!validApk(part, r.apkSize)) {
                    long len = part.length();
                    part.delete();
                    throw new Exception("file non valido (" + len / 1024 + " kB)");
                }
                if (!part.renameTo(done)) throw new Exception("file non salvato");
                Diag.event("aggiornamenti", "download " + r.tag + " completato al tentativo " + k);
                return done;
            } catch (Exception e) {
                last = e;
                Diag.error("aggiornamenti", "tentativo " + k + " non riuscito: " + e
                        + " (scaricati " + (part.isFile() ? part.length() / 1024 : 0) + " kB)");
                if (k < ATTEMPTS) {
                    st.update("Download interrotto, riprovo…", true);
                    try { Thread.sleep(WAIT_MS[Math.min(k - 1, WAIT_MS.length - 1)]); } catch (InterruptedException ie) { break; }
                }
            }
        }
        Diag.event("aggiornamenti", "download non riuscito dopo " + ATTEMPTS + " tentativi: riprovo al prossimo controllo"
                + (part.isFile() ? " (tengo " + part.length() / 1024 + " kB)" : ""));
        throw last != null ? last : new Exception("download non riuscito");
    }

    /** Un giro di download: aggiunge al file part quello che manca (Range), seguendo a mano i redirect di GitHub. */
    private static void fetch(Release r, File part, Status st) throws Exception {
        long have = part.isFile() ? part.length() : 0;
        if (r.apkSize > 0 && have > r.apkSize) { part.delete(); have = 0; }
        if (r.apkSize > 0 && have == r.apkSize) return;
        String url = r.apkUrl;
        HttpURLConnection con = null;
        int code = -1;
        for (int hop = 0; hop < 6; hop++) {
            con = Packs.open(url);
            con.setInstanceFollowRedirects(false);   // il Range deve arrivare anche al server dopo il redirect
            if (have > 0) con.setRequestProperty("Range", "bytes=" + have + "-");
            code = con.getResponseCode();
            if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                url = new java.net.URL(new java.net.URL(url), con.getHeaderField("Location")).toString();
                con.disconnect();
                continue;
            }
            break;
        }
        if (code == 416 && have > 0) {   // gia' tutto scaricato (o pezzo non valido: si ricomincia)
            con.disconnect();
            if (r.apkSize <= 0 || have != r.apkSize) { part.delete(); throw new Exception("download HTTP 416"); }
            return;
        }
        if (code != 200 && code != 206) { con.disconnect(); throw new Exception("download HTTP " + code); }
        boolean append = code == 206 && have > 0;
        if (!append) have = 0;   // il server ha mandato il file intero: si riparte da zero
        long total = r.apkSize > 0 ? r.apkSize : (con.getContentLengthLong() > 0 ? have + con.getContentLengthLong() : -1);
        try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(part, append)) {
            byte[] b = new byte[64 * 1024];
            long doneB = have, shown = have;
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                doneB += n;
                if (total > 0 && doneB - shown > total / 20) { shown = doneB; st.update("Scarico " + r.tag + "… " + doneB * 100 / total + "%", true); }
            }
        } finally { con.disconnect(); }
        if (r.apkSize > 0 && part.length() < r.apkSize) throw new Exception("connessione chiusa a " + part.length() / 1024 + " kB su " + r.apkSize / 1024);
    }

    /** APK completo: dimensione giusta (se nota) e intestazione zip. */
    private static boolean validApk(File f, long size) {
        if (!f.isFile() || f.length() < 1024 || (size > 0 && f.length() != size)) return false;
        try (InputStream in = new FileInputStream(f)) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (Exception e) {
            return false;
        }
    }

    private static void installApk(Context c, File apk, Status st) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        p.setSize(apk.length());
        // memoria interna esplicita, come "adb install -r -f" (il firmware MG blocca la memoria "automatica")
        p.setInstallLocation(PackageInfo.INSTALL_LOCATION_INTERNAL_ONLY);
        try {
            java.lang.reflect.Field f = PackageInstaller.SessionParams.class.getField("installFlags");
            f.setInt(p, f.getInt(p) | 0x2 | 0x10);
        } catch (Throwable ignored) {}
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream os = s.openWrite("base.apk", 0, apk.length()); InputStream in = new FileInputStream(apk)) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = in.read(b)) > 0) os.write(b, 0, n);
                s.fsync(os);
            }
            Context app = c.getApplicationContext();
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context x, Intent i) {
                    int code = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                    if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                        if (confirm != null) x.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    }
                    try { app.unregisterReceiver(this); } catch (Exception ignored) {}
                    busy = false;
                    if (code != PackageInstaller.STATUS_SUCCESS) {
                        // 1.0.0-beta.12: un APK che non si installa si butta, cosi' il controllo dopo lo riscarica
                        // (prima restava "valido" per dimensione e si riprovava a installarlo per sempre)
                        apk.delete();
                        String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                        Diag.error("aggiornamenti", "installazione: stato " + code + " " + m);
                        st.update("Installazione non riuscita: " + m, false);
                    }
                }
            }, new IntentFilter(ACTION_RESULT));
            PendingIntent cb = PendingIntent.getBroadcast(c, id, new Intent(ACTION_RESULT).setPackage(c.getPackageName()),
                    PendingIntent.FLAG_UPDATE_CURRENT);
            s.commit(cb.getIntentSender());
        } catch (Exception e) {
            try { pi.abandonSession(id); } catch (Exception ignored) {}
            throw e;
        }
    }

    // ------------------------------------------------------------------ automatico

    /** Controllo automatico (in un thread): installa da solo se c'e' una versione nuova e l'assistente e' fermo. */
    public static void autoCheck(Context c, BooleanSupplier idle) {
        SharedPreferences sp = prefs(c);
        if (!sp.getBoolean("auto", true) || busy) return;
        new Thread(() -> {
            try {
                Release r = latest(c);
                sp.edit().putLong("last_check", System.currentTimeMillis()).putString("last_seen", r.tag).apply();
                // 1.0.0-beta.23: regole comuni (officina, «Salta questa versione» dello Store, Wi-Fi o connessione dati)
                int net = network(c);
                RegoleAggiornamento.Azione az = RegoleAggiornamento.azione(r.newer, Officina.active(c), skipKey(c), r.tag, net);
                String base = "ultima " + r.tag + (r.newer ? " (nuova)" : " (installata)");
                if (az == RegoleAggiornamento.Azione.INSTALLA) {
                    sp.edit().remove("ask_tag").remove("ask_size").apply();
                    Diag.put("aggiornamenti", base + " · Wi-Fi: si installa da sola");
                    if (idle.get()) install(c, r, (t, b) -> Diag.put("aggiornamenti", t));
                } else if (az == RegoleAggiornamento.Azione.CHIEDI) {
                    sp.edit().putString("ask_tag", r.tag).putLong("ask_size", r.apkSize).apply();
                    Diag.put("aggiornamenti", base + " · connessione dati: si chiede l'ok all'apertura di MG4 Voice ("
                            + RegoleAggiornamento.mb(r.apkSize, java.util.Locale.US) + " MB)");
                } else if (az == RegoleAggiornamento.Azione.SALTATA) {
                    sp.edit().remove("ask_tag").remove("ask_size").apply();
                    Diag.put("aggiornamenti", base + " · versione saltata in MG4 Store: niente installazione automatica né proposta");
                } else if (az == RegoleAggiornamento.Azione.OFFICINA) {
                    Diag.put("aggiornamenti", base + " · modalità officina: niente aggiornamenti");
                } else {
                    Diag.put("aggiornamenti", base);
                }
                if (!r.newer) {   // gia' aggiornata: via l'APK scaricato (18 MB)
                    File[] fs = updateDir(c).listFiles();
                    if (fs != null) for (File f : fs) f.delete();
                }
            } catch (Exception e) {
                if (!Diag.netFail("aggiornamenti", e)) Diag.put("aggiornamenti", "controllo non riuscito (" + e.getClass().getSimpleName() + ")");
            }
        }, "aggiornamenti").start();
    }

    public interface BooleanSupplier { boolean get(); }

    // ------------------------------------------------------------------ regole comuni (1.0.0-beta.23)

    /** Rete attiva: Wi-Fi (o Ethernet) non a consumo = WIFI, il resto = DATI (connessione dati dell'auto). */
    public static int network(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network n = cm == null ? null : cm.getActiveNetwork();
            android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null || !nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) return RegoleAggiornamento.NESSUNA_RETE;
            boolean wifi = nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET);
            return wifi && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ? RegoleAggiornamento.WIFI : RegoleAggiornamento.DATI;
        } catch (Throwable e) {
            return RegoleAggiornamento.NESSUNA_RETE;
        }
    }

    /** Settings.Global «mg4_salta_com.mg4.voice» (versione saltata in MG4 Store), null se assente. */
    public static String skipKey(Context c) {
        try { return android.provider.Settings.Global.getString(c.getContentResolver(), RegoleAggiornamento.SALTA); }
        catch (Throwable e) { return null; }
    }

    /**
     * Versione da proporre con la connessione dati (trovata dal controllo automatico): {tag, byte}, null se non c'è o
     * se nel frattempo è stata saltata nello Store, installata o se l'officina è accesa.
     */
    public static String[] pendingAsk(Context c) {
        SharedPreferences sp = prefs(c);
        String tag = sp.getString("ask_tag", "");
        if (tag.isEmpty()) return null;
        if (compare(tag, currentVersion(c)) <= 0 || RegoleAggiornamento.saltata(skipKey(c), tag) || Officina.active(c)) return null;
        if (network(c) == RegoleAggiornamento.WIFI) return null;   // in Wi-Fi la installa da sola il controllo automatico
        return new String[]{tag, String.valueOf(sp.getLong("ask_size", 0))};
    }

    public static boolean autoEnabled(Context c) { return prefs(c).getBoolean("auto", true); }
    public static void setAuto(Context c, boolean on) { prefs(c).edit().putBoolean("auto", on).apply(); }

    /** 1.0.0-beta.23: c'è una finestra Novità da mostrare (senza segnarla come vista). */
    public static boolean hasPendingNotes(Context c) {
        SharedPreferences sp = prefs(c);
        String cur = currentVersion(c), shown = sp.getString("notes_shown", "");
        if (shown.isEmpty()) { sp.edit().putString("notes_shown", cur).apply(); return false; }   // prima installazione
        return !cur.equals(shown);
    }

    /** Note da mostrare una volta dopo un aggiornamento (null se gia' viste o assenti). */
    public static String[] pendingNotes(Context c) {
        SharedPreferences sp = prefs(c);
        String cur = currentVersion(c), shown = sp.getString("notes_shown", "");
        if (cur.equals(shown)) return null;
        sp.edit().putString("notes_shown", cur).apply();
        if (shown.isEmpty()) return null;   // prima installazione: niente "novita'"
        String tag = sp.getString("notes_tag", ""), notes = sp.getString("notes", "");
        if (notes.isEmpty() || compare(tag, cur) != 0) return new String[]{cur, ""};
        return new String[]{cur, notes};
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("mg4voice_update", Context.MODE_PRIVATE); }

    // ------------------------------------------------------------------ versioni

    /** "1.0.0-beta.2" < "1.0.0-beta.10" < "1.0.0" < "1.0.1". */
    public static int compare(String a, String b) {
        long[] x = key(a), y = key(b);
        for (int i = 0; i < 4; i++) if (x[i] != y[i]) return x[i] < y[i] ? -1 : 1;
        return 0;
    }

    private static long[] key(String v) {
        String s = v == null ? "" : v.trim().replaceFirst("^[vV]", "");
        String main = s, pre = null;
        int dash = s.indexOf('-');
        if (dash >= 0) { main = s.substring(0, dash); pre = s.substring(dash + 1); }
        String[] p = main.split("\\.");
        long[] k = new long[4];
        for (int i = 0; i < 3; i++) k[i] = i < p.length ? num(p[i]) : 0;
        // senza suffisso = versione finale, piu' grande di qualsiasi beta dello stesso numero
        k[3] = pre == null ? Long.MAX_VALUE : num(pre.replaceAll("[^0-9]", " ").trim().replaceAll(".* ", ""));
        return k;
    }

    private static long num(String s) { try { return Long.parseLong(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; } }
}
