// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * Disattiva / riattiva l'app dell'assistente originale SAIC (com.saicmotor.voicevui), 1.0.0-beta.5.
 *
 * MG4 Voice e' firmata con la stessa chiave del sistema, quindi ha il permesso CHANGE_COMPONENT_ENABLED_STATE.
 * Con l'app originale disattivata:
 *  - la sua finestra non si apre piu' con il tasto al volante;
 *  - la sua parola di attivazione non tiene piu' il microfono.
 * Il servizio di sistema com.saicmotor.voiceservice (le 162 azioni sull'auto) NON viene toccato.
 *
 * La disattivazione resta anche se MG4 Voice viene disinstallata: per questo, prima di disinstallare,
 * va spento l'interruttore "Blocca l'assistente originale" (che la riattiva).
 */
public final class OriginalAssistant {

    private OriginalAssistant() {}

    public static final String PKG = "com.saicmotor.voicevui";

    /** true se l'app originale e' installata su questa auto (SWI68/SWI133). */
    public static boolean installed(Context c) {
        try { c.getPackageManager().getApplicationInfo(PKG, PackageManager.GET_UNINSTALLED_PACKAGES); return true; }
        catch (Throwable e) { return false; }
    }

    /** true se l'app originale e' attiva (non disattivata). */
    public static boolean enabled(Context c) {
        try {
            int s = c.getPackageManager().getApplicationEnabledSetting(PKG);
            return s == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT || s == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (Throwable e) {
            return true;
        }
    }

    /** Porta l'app originale nello stato voluto; restituisce una riga per il log (null se non c'era niente da fare). */
    public static String apply(Context c, boolean wantEnabled) {
        if (!installed(c)) return null;
        boolean now = enabled(c);
        if (now == wantEnabled) return null;
        try {
            c.getPackageManager().setApplicationEnabledSetting(PKG,
                    wantEnabled ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
            boolean after = enabled(c);
            return (wantEnabled ? "assistente originale riattivato" : "assistente originale disattivato")
                    + (after == wantEnabled ? "" : " (NON riuscito: stato invariato)");
        } catch (SecurityException e) {
            return "assistente originale: permesso mancante (" + e.getMessage() + ")";
        } catch (Throwable e) {
            return "assistente originale: errore " + e;
        }
    }
}
