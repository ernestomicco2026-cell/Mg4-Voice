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

import java.io.ByteArrayOutputStream;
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

    /** Scarica e installa (bloccante fino all'avvio dell'installazione). */
    public static void install(Context c, Release r, Status st) {
        if (busy || r == null || r.apkUrl == null) return;
        busy = true;
        try {
            st.update("Scarico " + r.tag + "…", true);
            HttpURLConnection con = Packs.open(r.apkUrl);
            int code = con.getResponseCode();
            if (code != 200) { con.disconnect(); throw new Exception("download HTTP " + code); }
            long total = con.getContentLengthLong() > 0 ? con.getContentLengthLong() : r.apkSize;
            ByteArrayOutputStream bo = new ByteArrayOutputStream(total > 0 ? (int) total : 1 << 20);
            try (InputStream in = con.getInputStream()) {
                byte[] b = new byte[64 * 1024];
                long done = 0, shown = 0;
                int n;
                while ((n = in.read(b)) > 0) {
                    bo.write(b, 0, n);
                    done += n;
                    if (total > 0 && done - shown > total / 20) { shown = done; st.update("Scarico " + r.tag + "… " + done * 100 / total + "%", true); }
                }
            } finally { con.disconnect(); }
            byte[] apk = bo.toByteArray();
            if (apk.length < 1024 || apk[0] != 'P' || apk[1] != 'K') throw new Exception("file non valido");
            // note della versione: compariranno nel popup "Novità" al primo avvio della nuova versione
            prefs(c).edit().putString("notes_tag", r.tag).putString("notes", r.notes).apply();
            st.update("Installo " + r.tag + "… (l'assistente si riavvia)", true);
            Diag.event("aggiornamenti", "installo " + r.tag + " (" + apk.length / 1024 + " kB)");
            installApk(c, apk, st);
        } catch (Exception e) {
            busy = false;
            Diag.error("aggiornamenti", e.toString());
            st.update("Aggiornamento non riuscito: " + e.getMessage(), false);
        }
    }

    private static void installApk(Context c, byte[] apk, Status st) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        p.setSize(apk.length);
        // memoria interna esplicita, come "adb install -r -f" (il firmware MG blocca la memoria "automatica")
        p.setInstallLocation(PackageInfo.INSTALL_LOCATION_INTERNAL_ONLY);
        try {
            java.lang.reflect.Field f = PackageInstaller.SessionParams.class.getField("installFlags");
            f.setInt(p, f.getInt(p) | 0x2 | 0x10);
        } catch (Throwable ignored) {}
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream os = s.openWrite("base.apk", 0, apk.length)) { os.write(apk); s.fsync(os); }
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
                Diag.put("aggiornamenti", "ultima " + r.tag + (r.newer ? " (nuova)" : " (installata)"));
                if (r.newer && idle.get()) install(c, r, (t, b) -> Diag.put("aggiornamenti", t));
            } catch (Exception e) {
                Diag.put("aggiornamenti", "controllo non riuscito (" + e.getClass().getSimpleName() + ")");
            }
        }, "aggiornamenti").start();
    }

    public interface BooleanSupplier { boolean get(); }

    public static boolean autoEnabled(Context c) { return prefs(c).getBoolean("auto", true); }
    public static void setAuto(Context c, boolean on) { prefs(c).edit().putBoolean("auto", on).apply(); }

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
