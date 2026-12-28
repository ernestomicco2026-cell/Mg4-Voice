// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1.0.0-beta.23 (Regola Tema dal launcher): giorno e notte di MG4 Voice, con i colori di Voice (fuori dalla palette MG4).
 * Fonti, in ordine:
 * <ol>
 *   <li>Settings.Global «mg4_tema» = «giorno» o «notte», scritta da MG4 Launcher: decide lui, seguita dal vivo;</li>
 *   <li>tema del sistema: SWI68/SWI133 {@code UiModeManager.getNightMode()}, SWI69/SWI132 Settings.System
 *       {@code SKIN_THEME_CONFIG} (0 = scuro, 1 = chiaro), come MG4 Radio;</li>
 *   <li>se il sistema non dice niente: notte, cioè l'aspetto di sempre di Voice ("scelta dell'app").</li>
 * </ol>
 * I colori sono scritti nel codice nella versione notte; {@link #c(int)} li porta nella versione giorno.
 * Settings.Global e Settings.System si leggono anche prima dello sblocco: niente preferenze normali qui.
 */
public final class VoiceTheme {
    public static final String KEY = "mg4_tema";
    static final String SKIN_KEY = "SKIN_THEME_CONFIG";

    private static volatile boolean night = true;
    private static volatile String source = "scelta dell'app";
    private static volatile boolean observing;
    private static volatile long keyChangedAt;
    private static Handler main;   // creato alla prima osservazione (le regole pure si provano sul banco senza Android)

    private static synchronized Handler main() {
        if (main == null) main = new Handler(Looper.getMainLooper());
        return main;
    }
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private VoiceTheme() {}

    // ------------------------------------------------------------------ regole senza Android (SmokeTest)

    /** Tema del launcher: TRUE = giorno, FALSE = notte, null = il launcher non decide (vuota o valore strano). */
    public static Boolean launcher(String valore) {
        if (valore == null) return null;
        String v = valore.trim();
        if ("giorno".equals(v)) return Boolean.TRUE;
        if ("notte".equals(v)) return Boolean.FALSE;
        return null;
    }

    /** Notte? chiave del launcher prima, poi il sistema (1 notte, 0 giorno, -1 non lo dice), poi notte. */
    public static boolean decideNight(String key, int systemNight) {
        Boolean l = launcher(key);
        if (l != null) return !l;
        if (systemNight == 0) return false;
        return true;
    }

    /** Fonte del tema per log e verifica: «launcher», «sistema» o «scelta dell'app». */
    public static String decideSource(String key, int systemNight) {
        if (launcher(key) != null) return "launcher";
        return systemNight == 0 || systemNight == 1 ? "sistema" : "scelta dell'app";
    }

    /**
     * Colore notte → colore giorno di Voice. Il bianco (testi, vetri) diventa inchiostro blu notte con la stessa
     * trasparenza, i fondi blu scuri diventano lavanda chiara, gli accenti della sfera si scuriscono quanto basta per
     * leggersi su fondo chiaro. I colori non in tabella restano uguali.
     */
    public static int day(int col) {
        int a = col >>> 24, rgb = col & 0xFFFFFF;
        switch (rgb) {
            case 0xFFFFFF: return (a << 24) | 0x161A33;   // testi e vetri
            case 0x000000: return ((a / 3) << 24);        // ombre e pannelli: più leggeri
            case 0x05070F: case 0x0B0E1A: case 0x050610: return (a << 24) | 0xF5F4FB;   // fondo
            case 0x0E1230: case 0x101634: return (a << 24) | 0xE6E8F7;
            case 0x1A1033: return (a << 24) | 0xEDE5F7;
            case 0x222842: return (a << 24) | 0xFFFFFF;   // riquadro delle Novità
            case 0x121528: return (a << 24) | 0xEEF0FA;
            case 0xB3F1FF: return (a << 24) | 0x00739E;   // azzurro chiaro dei testi → azzurro scuro
            case 0xE6FAFF: return (a << 24) | 0x10203F;
            case 0xFFC857: return (a << 24) | 0xA86400;   // giallo degli avvisi
            case 0x40C4FF: return (a << 24) | 0x0089C7;   // azzurro della sfera
            case 0xFF5CCD: return (a << 24) | 0xC2268E;   // magenta della sfera
            case 0xFF5470: return (a << 24) | 0xD12F4D;   // rosso di Disinstalla
            default: return col;
        }
    }

    /** Colore per il tema in uso (i colori nel codice sono quelli della notte). */
    public static int c(int nightColor) { return night ? nightColor : day(nightColor); }

    public static boolean isNight() { return night; }

    public static String source() { return source; }

    /** Stile delle finestre (conferme, elenchi) col tema in uso. */
    public static int dialog() {
        return night ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    // ------------------------------------------------------------------ Android

    static String keyValue(Context c) {
        try { return Settings.Global.getString(c.getContentResolver(), KEY); } catch (Throwable e) { return null; }
    }

    /** Tema del sistema: 1 = notte, 0 = giorno, -1 = non lo dice. */
    static int systemNight(Context c) {
        try {
            if (com.mg4.voice.car.Firmware.isEh32()) {   // SWI69 / SWI132
                int v = Settings.System.getInt(c.getContentResolver(), SKIN_KEY, -1);
                return v == 0 ? 1 : v == 1 ? 0 : -1;
            }
            android.app.UiModeManager um = (android.app.UiModeManager) c.getSystemService(Context.UI_MODE_SERVICE);
            int m = um == null ? -1 : um.getNightMode();
            return m == android.app.UiModeManager.MODE_NIGHT_YES ? 1 : m == android.app.UiModeManager.MODE_NIGHT_NO ? 0 : -1;
        } catch (Throwable e) {
            return -1;
        }
    }

    /** Il launcher decide (in Aspetto e lingua c'è la riga «Il tema segue MG4 Launcher»). */
    public static boolean fromLauncher() { return "launcher".equals(source); }

    /**
     * Rilegge le fonti; true se il tema è cambiato. La riga «tema.cambio» si scrive solo quando cambia; nel log va anche
     * quanto è passato dal cambio della chiave del launcher (quando la fonte è il launcher).
     */
    public static synchronized boolean refresh(Context c) {
        String key = keyValue(c);
        int sys = systemNight(c);
        boolean n = decideNight(key, sys);
        String src = decideSource(key, sys);
        boolean changed = n != night;
        night = n;
        source = src;
        if (changed) {
            long ms = keyChangedAt > 0 ? SystemClock.elapsedRealtime() - keyChangedAt : -1;
            com.mg4.voice.svc.Diag.put("tema.cambio", (n ? "notte" : "giorno") + " · fonte " + src
                    + ("launcher".equals(src) && ms >= 0 ? " · " + ms + " ms dopo il cambio della chiave" : ""));
        }
        return changed;
    }

    /** Osserva la chiave del launcher e quella del tema di sistema (una volta per processo). */
    public static synchronized void observe(Context c) {
        refresh(c);
        if (observing) return;
        Context app = c.getApplicationContext();
        ContentObserver o = new ContentObserver(main()) {
            @Override public void onChange(boolean self) {
                keyChangedAt = SystemClock.elapsedRealtime();
                if (refresh(app)) for (Runnable r : LISTENERS) main().post(r);
            }
        };
        try {
            app.getContentResolver().registerContentObserver(Settings.Global.getUriFor(KEY), false, o);
            app.getContentResolver().registerContentObserver(Settings.System.getUriFor(SKIN_KEY), false, o);
            observing = true;
        } catch (Throwable e) {
            com.mg4.voice.svc.Diag.put("tema.cambio", "chiave non osservabile (" + e.getClass().getSimpleName() + "): si legge all'apertura delle schermate");
        }
    }

    /** Il sistema ha cambiato uiMode (onConfigurationChanged): si rivaluta subito. */
    public static void onConfigurationChanged(Context c) {
        if (refresh(c)) for (Runnable r : LISTENERS) main().post(r);
    }

    public static void addListener(Runnable r) { if (!LISTENERS.contains(r)) LISTENERS.add(r); }

    public static void removeListener(Runnable r) { LISTENERS.remove(r); }

    public static boolean observing() { return observing; }

    /** verifica.tema */
    public static String verifyLine(Context c) {
        String key = keyValue(c);
        int sys = systemNight(c);
        String k = key == null ? "assente" : key.trim().isEmpty() ? "vuota" : key.trim();
        return "✓ mg4_tema = " + k + " · sistema " + (sys == 1 ? "notte" : sys == 0 ? "giorno" : "non lo dice")
                + " · in uso " + (night ? "notte" : "giorno") + " · fonte " + source
                + " · osservatore " + (observing ? "registrato" : "non registrato");
    }
}
