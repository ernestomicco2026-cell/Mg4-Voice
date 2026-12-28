// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

/**
 * Riconoscimento vocale (astratto).
 *  - {@link SystemStt}: usa lo SpeechRecognizer di Android in italiano (se presente sull'auto).
 *  - In futuro un motore Vosk offline (modello italiano ~50 MB) con la stessa interfaccia:
 *    vedi README, sezione "STT offline con Vosk".
 *
 * In ogni caso l'overlay offre anche l'inserimento a mano del comando, cosi' l'intera catena
 * (NLU -> azioni auto -> risposta vocale) e' verificabile anche senza riconoscitore.
 */
public interface SttEngine {

    interface Listener {
        void onReady();
        void onBeginningOfSpeech();
        /** Livello del parlato 0..1, per animare la sfera. */
        void onRms(float level);
        /** Risultato parziale (mentre si parla). */
        void onPartial(String text);
        /** Risultato finale. */
        void onFinal(String text);
        void onError(String message);
        void onEnd();
    }

    boolean isAvailable();

    void start(Listener listener);

    void stop();

    void cancel();

    String name();

    void shutdown();
}
