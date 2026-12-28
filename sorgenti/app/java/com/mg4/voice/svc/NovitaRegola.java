// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

/**
 * 1.0.0-beta.23: regola comune della finestra Novità (e della configurazione iniziale), senza Android (SmokeTest).
 * Una volta per versione, mai alla prima installazione (Updater.pendingNotes); mai in marcia, sopra la telecamera o
 * una chiamata, né in modalità officina: in quei casi si rimanda e si riprova.
 */
public final class NovitaRegola {
    private NovitaRegola() {}

    /** Motivo per rimandare (null = si può mostrare adesso). */
    public static String rimanda(boolean officina, boolean fermaInP, boolean chiamata) {
        if (officina) return "modalità officina";
        if (chiamata) return "chiamata in corso";
        if (!fermaInP) return "auto non ferma in P (marcia, telecamera o movimento)";
        return null;
    }
}
