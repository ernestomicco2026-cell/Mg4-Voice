// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

/**
 * 1.0.0-beta.8: tutti i tempi di ascolto dei comandi in un solo punto, cosi' si ritoccano facilmente.
 *
 * Fino alla beta.7: frase massima 7 s, silenzio di fine frase 1,5 s, attesa 7 s, ascolto di seguito 6 s. Dai log del
 * 5-7/11 erano troppo corti: un numero detto a voce era stato tagliato a 7 cifre.
 * "Frase lunga" = dopo "chiama"/"telefona"/"componi", mentre si detta un numero o si aspetta il numero dopo
 * "Dimmi il numero".
 */
public final class ListenTiming {

    private ListenTiming() {}

    /** Durata massima di una frase normale (ms). */
    public static final long MAX_UTTERANCE_MS = 10_000;
    /** Durata massima dopo "chiama" o durante un numero (ms). */
    public static final long MAX_UTTERANCE_LONG_MS = 15_000;

    /**
     * Silenzio che chiude la frase (ms). 1.0.0-beta.13: da 2 s a 1,2 s. Nei log del 18-26/11 la registrazione di un
     * comando durava circa 6 s (mediana su 170): chi parla aspettava 2 s di silenzio a ogni frase che non sembrava
     * ancora completa. Le pause dentro un numero restano a 2,5 s (END_SILENCE_NUMBER_MS).
     */
    public static final long END_SILENCE_MS = 1_200;
    /** Silenzio che chiude la frase durante un numero (ms). */
    public static final long END_SILENCE_NUMBER_MS = 2_500;
    /**
     * Silenzio che chiude la frase quando quello sentito e' gia' un comando completo ("accendi il clima"): resta corto,
     * altrimenti ogni comando aspetterebbe 2 s in piu' prima della risposta. Non vale per le frasi lunghe.
     */
    public static final long END_SILENCE_COMPLETE_MS = 900;
    /** Come sopra, misurato sul livello del microfono (sotto il rumore di fondo calibrato). */
    public static final long END_QUIET_COMPLETE_MS = 450;

    /** Attesa iniziale: se nessuno parla entro questo tempo l'ascolto si chiude (ms). */
    public static final long NO_SPEECH_MS = 8_000;
    /** Ascolto di seguito dopo una risposta: se nessuno parla entro questo tempo la conversazione finisce (ms). */
    public static final long FOLLOW_UP_MS = 8_000;

    /** Parole che aprono una frase lunga. */
    public static boolean startsLong(String text) {
        if (text == null) return false;
        String t = text.toLowerCase(java.util.Locale.ROOT).trim();
        return t.matches("^((ehi|ciao|hey) )?((emme ?gi|mg|emmegi) )?(si |mi )?(chiama|chiamo|chiami|telefona|componi|il numero|numero)\\b.*");
    }
}
