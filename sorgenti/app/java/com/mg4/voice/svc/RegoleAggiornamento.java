// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import java.util.Locale;

/**
 * 1.0.0-beta.23: regole comuni delle app MG4 sugli aggiornamenti. Classe pura (niente Android), provata dallo SmokeTest.
 * <ul>
 *   <li>«Salta questa versione» di MG4 Store: Settings.Global «mg4_salta_com.mg4.voice» = versione saltata (testo):
 *       quella versione non si installa da sola e non si propone;</li>
 *   <li>in Wi-Fi l'aggiornamento si installa da solo; con la connessione dati dell'auto prima si chiede l'ok dicendo i MB;</li>
 *   <li>in modalità officina niente aggiornamenti.</li>
 * </ul>
 */
public final class RegoleAggiornamento {
    public static final String SALTA = "mg4_salta_com.mg4.voice";
    public static final int NESSUNA_RETE = 0, WIFI = 1, DATI = 2;

    /** Cosa fare con una versione nuova trovata dal controllo automatico. */
    public enum Azione { INSTALLA, CHIEDI, SALTATA, OFFICINA, NIENTE }

    private RegoleAggiornamento() {}

    /** «v1.0.0-beta.23» e «1.0.0-beta.23» sono la stessa versione. */
    public static String pulita(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        return s;
    }

    /** Versione saltata nello Store? (chiave vuota, assente o diversa = no). Voice non ha versioni obbligatorie. */
    public static boolean saltata(String chiave, String nuova) {
        String k = pulita(chiave);
        return !k.isEmpty() && k.equals(pulita(nuova));
    }

    public static Azione azione(boolean nuova, boolean officina, String chiaveSalta, String versione, int rete) {
        if (!nuova) return Azione.NIENTE;
        if (officina) return Azione.OFFICINA;
        if (saltata(chiaveSalta, versione)) return Azione.SALTATA;
        if (rete == WIFI) return Azione.INSTALLA;
        if (rete == DATI) return Azione.CHIEDI;
        return Azione.NIENTE;
    }

    /** Peso in MB con una cifra decimale, punto o virgola come la lingua. */
    public static String mb(long bytes, Locale l) {
        return String.format(l == null ? Locale.US : l, "%.1f", Math.max(0.1, bytes / 1048576.0));
    }
}
