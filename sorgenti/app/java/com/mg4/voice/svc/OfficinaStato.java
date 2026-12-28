// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

/**
 * 1.0.0-beta.23 (Regola Officina comune): regole dell'officina comune a tutte le app MG4, senza Android (provate nello
 * SmokeTest). Stesse regole di MG4 Radio 0.1.9.
 * Contratto: Settings.Global «mg4_officina_fino» = ora di fine in ms UTC come testo; vuota, «0», non numerica o passata
 * = officina spenta. «mg4_officina_da» = pacchetto che l'ha accesa (solo per i log). MG4 Voice non aveva un'officina
 * propria: non c'è niente da passare alla chiave comune.
 */
public final class OfficinaStato {
    private OfficinaStato() {}

    /** Valore testuale della chiave comune → ms; 0 se vuota, non numerica o non positiva. */
    public static long leggiComune(String v) {
        if (v == null) return 0;
        String t = v.trim();
        if (t.isEmpty()) return 0;
        try {
            long ms = Long.parseLong(t);
            return ms > 0 ? ms : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static boolean attiva(long comune, long adesso) {
        return comune > adesso;
    }

    /** Scadenza per un numero di giorni (1, 3 o 7; altri valori = 3). */
    public static long scadenza(long adesso, int giorni) {
        int g = giorni == 1 || giorni == 3 || giorni == 7 ? giorni : 3;
        return adesso + g * 24L * 3600_000L;
    }

    /** Nel log mentre è attiva: al più una riga al giorno (giorno = «yyyy-MM-dd»). */
    public static boolean rigaDelGiorno(String ultimoGiorno, String oggi) {
        return oggi != null && !oggi.equals(ultimoGiorno);
    }

    /** Assistente in funzione: acceso dall'utente e officina spenta. In officina si ferma senza toccare la scelta salvata. */
    public static boolean assistenteAttivo(boolean accesoDallUtente, boolean officina) {
        return accesoDallUtente && !officina;
    }
}
