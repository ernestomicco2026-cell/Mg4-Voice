// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 1.0.0-beta.23 (Regola Officina comune): una sola officina per tutte le app MG4.
 * Settings.Global «mg4_officina_fino» (ms UTC come testo) e «mg4_officina_da» (pacchetto, solo per i log): qualunque app
 * MG4 e lo Store la accendono e la spengono. Si legge all'avvio, si segue con un ContentObserver e con un allarme alla
 * scadenza (Settings.Global si legge anche prima dello sblocco; la riga "del giorno" sta nella memoria protetta).
 * In officina MG4 Voice smette di ascoltare, libera il microfono e ridà l'assistente originale; alla fine riprende
 * solo se l'utente l'aveva acceso (la scelta salvata non si tocca).
 */
public final class Officina {
    public static final String KEY_COMUNE = "mg4_officina_fino", KEY_DA = "mg4_officina_da";
    static final String ACTION_SCADENZA = "com.mg4.voice.OFFICINA_SCADENZA";
    private static final String P_GIORNO = "officina_riga_giorno";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Boolean lastActive;
    private static volatile long lastUntil;
    private static volatile boolean observing;
    private static volatile String fatto = "niente da fare";
    private static Runnable expiry;

    /** Chi deve sapere che l'officina è cambiata (il servizio). */
    public interface Listener { void onOfficina(boolean active); }
    private static volatile Listener listener;

    private Officina() {}

    /** Memoria protetta (leggibile anche prima dello sblocco): solo il giorno dell'ultima riga di log. */
    private static SharedPreferences sp(Context c) {
        Context d = c.getApplicationContext();
        try { d = d.createDeviceProtectedStorageContext(); } catch (Throwable ignored) {}
        return d.getSharedPreferences("officina", Context.MODE_PRIVATE);
    }

    static String comuneRaw(Context c) {
        try { return Settings.Global.getString(c.getContentResolver(), KEY_COMUNE); }
        catch (Throwable e) { return null; }
    }

    static String da(Context c) {
        try {
            String s = Settings.Global.getString(c.getContentResolver(), KEY_DA);
            return s == null || s.trim().isEmpty() ? "?" : s.trim();
        } catch (Throwable e) {
            return "?";
        }
    }

    public static boolean active(Context c) {
        return OfficinaStato.attiva(OfficinaStato.leggiComune(comuneRaw(c)), System.currentTimeMillis());
    }

    /** Fine dell'officina in ms, 0 se spenta. */
    public static long until(Context c) {
        long k = OfficinaStato.leggiComune(comuneRaw(c));
        return k > System.currentTimeMillis() ? k : 0;
    }

    /** Si può scrivere la chiave comune (WRITE_SECURE_SETTINGS concesso alla firma platform). */
    public static boolean canWrite(Context c) {
        try {
            return c.checkCallingOrSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Data per l'utente (gg/mm), come le altre app MG4. */
    public static String date(long ms) { return new SimpleDateFormat("dd/MM", Locale.US).format(new Date(ms)); }

    /** Ora per l'utente (HH:mm). */
    public static String time(long ms) { return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms)); }

    private static String when(long ms) { return new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(new Date(ms)); }

    private static String day(long ms) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(ms)); }

    private static boolean write(Context c, String fino, String why) {
        try {
            Settings.Global.putString(c.getContentResolver(), KEY_COMUNE, fino);
            Settings.Global.putString(c.getContentResolver(), KEY_DA, c.getPackageName());
            return true;
        } catch (Throwable e) {
            Diag.put("officina.stato", "chiave non scritta (" + why + "): " + e.getClass().getSimpleName() + " · resta «Apri MG4 Store»");
            return false;
        }
    }

    /** Attiva per tutte le app MG4 (1, 3 o 7 giorni). false se la chiave non si scrive. */
    public static boolean start(Context c, int days) {
        long until = OfficinaStato.scadenza(System.currentTimeMillis(), days);
        if (!write(c, String.valueOf(until), "attiva")) return false;
        check(c, "attivata da MG4 Voice per " + days + " giorni");
        return true;
    }

    /** «Termina»: scrive «0» per tutte le app MG4. */
    public static boolean stop(Context c) {
        if (!write(c, "0", "Termina")) return false;
        check(c, "Termina");
        return true;
    }

    /** All'avvio del servizio: lettura della chiave e osservazione dei suoi cambi. */
    public static synchronized void observe(Context c, Listener l) {
        Context app = c.getApplicationContext();
        listener = l;
        if (!observing) {
            try {
                app.getContentResolver().registerContentObserver(Settings.Global.getUriFor(KEY_COMUNE), false,
                        new ContentObserver(MAIN) {
                            @Override public void onChange(boolean self) { check(app, "chiave comune cambiata"); }
                        });
                observing = true;
            } catch (Throwable e) {
                Diag.put("officina.stato", "chiave non osservabile (" + e.getClass().getSimpleName() + "), si legge a ogni controllo");
            }
        }
        check(app, "avvio");
    }

    public static boolean observing() { return observing; }

    /** Cosa ha fatto MG4 Voice all'ultimo cambio (per verifica.officina). */
    static void setFatto(String s) { fatto = s; }

    /** Ricontrolla lo stato: riga di log al cambio (o una al giorno mentre è attiva), avviso al servizio, scadenza. */
    public static synchronized void check(Context c, String why) {
        Context app = c.getApplicationContext();
        long now = System.currentTimeMillis(), k = OfficinaStato.leggiComune(comuneRaw(app));
        boolean on = OfficinaStato.attiva(k, now);
        SharedPreferences sp = sp(app);
        if (lastActive == null || lastActive != on) {
            if (on) Diag.put("officina.stato", "accesa da " + da(app) + " fino al " + when(k) + " · " + why);
            else if (lastActive != null) Diag.put("officina.stato", "spenta (" + (k > 0 ? "scaduta" : "Termina da " + da(app)) + ")");
            boolean first = lastActive == null;
            lastActive = on;
            try { sp.edit().putString(P_GIORNO, day(now)).apply(); } catch (Throwable ignored) {}
            Listener l = listener;
            if (l != null && (on || !first)) MAIN.post(() -> l.onOfficina(on));
        } else if (on && k != lastUntil) {   // prolungata o accorciata da un'altra app: si dice nel log
            Diag.put("officina.stato", "accesa da " + da(app) + " fino al " + when(k) + " (fine cambiata) · " + why);
        } else if (on && OfficinaStato.rigaDelGiorno(sp.getString(P_GIORNO, ""), day(now))) {
            try { sp.edit().putString(P_GIORNO, day(now)).apply(); } catch (Throwable ignored) {}
            Diag.put("officina.stato", "accesa fino al " + when(k) + " (riga del giorno)");
        }
        lastUntil = on ? k : 0;
        if (expiry != null) MAIN.removeCallbacks(expiry);
        expiry = null;
        if (on) {
            long wait = Math.max(1000, k - now + 1000);
            if (wait < 8L * 24 * 3600_000L) {
                expiry = () -> check(app, "scadenza");
                MAIN.postDelayed(expiry, wait);
            }
            alarm(app, k + 1000);   // anche se il processo si ferma, il servizio si riprende alla scadenza
        }
    }

    /** Allarme alla scadenza: riavvia il servizio, che ricontrolla e riprende (se l'assistente era acceso). */
    private static void alarm(Context app, long at) {
        try {
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(app, AssistantService.class).setAction(ACTION_SCADENZA);
            // servizio in primo piano: da Android 8 un servizio normale non può partire da un allarme con l'app ferma
            PendingIntent pi = PendingIntent.getForegroundService(app, 7301, i, PendingIntent.FLAG_UPDATE_CURRENT);
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Throwable e) {
            Diag.put("officina.stato", "allarme di fine non impostato (" + e.getClass().getSimpleName() + "), resta il controllo all'avvio");
        }
    }

    private static String show(String raw) {
        return raw == null ? "assente" : raw.trim().isEmpty() ? "vuota" : raw.trim();
    }

    /** verifica.officina */
    public static String line(Context c) {
        long now = System.currentTimeMillis(), k = OfficinaStato.leggiComune(comuneRaw(c));
        String base = "chiave " + KEY_COMUNE + " = " + show(comuneRaw(c)) + " · scrivere: " + (canWrite(c) ? "sì" : "no")
                + " · osservatore " + (observing ? "registrato" : "non registrato");
        if (!OfficinaStato.attiva(k, now)) return "✓ spenta · " + base + " · fatto: " + fatto;
        return "✓ accesa da " + da(c) + " fino al " + when(k) + " · " + base + " · fatto: " + fatto;
    }
}
