// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converte i numeri scritti in lettere (come li restituisce Vosk) in cifre, su testo gia'
 * normalizzato da {@link Nlu#normalize}. Copre 0..999 nelle forme composte ("centoventuno",
 * "ventotto", "trentatre'") e separate ("cento uno", "novanta cinque"), piu' i decimali per
 * le frequenze ("cento uno punto cinque" -> "101.5").
 *
 * "una" e "un" restano parole (sono quasi sempre articoli).
 */
public final class ItNumbers {

    private ItNumbers() {}

    private static final String[] UNITS = {"zero", "uno", "due", "tre", "quattro", "cinque",
            "sei", "sette", "otto", "nove"};
    private static final String[] TEENS = {"dieci", "undici", "dodici", "tredici", "quattordici",
            "quindici", "sedici", "diciassette", "diciotto", "diciannove"};
    private static final String[] TENS = {null, null, "venti", "trenta", "quaranta", "cinquanta",
            "sessanta", "settanta", "ottanta", "novanta"};

    private static final Pattern DECIMAL =
            Pattern.compile("\\b(\\d{2,3}) (?:punto|virgola|e) (\\d)\\b");

    public static String numerize(String t) {
        String[] tok = t.split(" ");
        List<String> out = new ArrayList<>();
        int prev = -1; // valore del token precedente se era un numero "combinabile"
        for (String w : tok) {
            int v = parse(w.replace("'", ""));
            if (v < 0) { out.add(w); prev = -1; continue; }
            int last = out.size() - 1;
            if (prev >= 100 && prev % 100 == 0 && v < 100) {          // "cento" + "uno"
                v = prev + v; out.set(last, String.valueOf(v));
            } else if (prev >= 20 && prev % 10 == 0 && prev % 100 != 0 && v < 10 && v > 0) { // "novanta" + "cinque"
                v = prev + v; out.set(last, String.valueOf(v));
            } else if (prev >= 100 && prev % 100 != 0 && prev % 10 == 0 && v < 10 && v > 0) { // "centoventi" + "uno"
                v = prev + v; out.set(last, String.valueOf(v));
            } else {
                out.add(String.valueOf(v));
            }
            prev = v;
        }
        StringBuilder sb = new StringBuilder();
        for (String s : out) { if (sb.length() > 0) sb.append(' '); sb.append(s); }
        String r = sb.toString();
        Matcher m = DECIMAL.matcher(r);
        return m.replaceAll("$1.$2");
    }

    /** Valore di una singola parola numerica (0..999), oppure -1. */
    static int parse(String w) {
        if (w.isEmpty()) return -1;
        if (w.matches("\\d+")) return -1; // gia' cifre: lasciale com'e'
        // centinaia
        int idx = w.indexOf("cento");
        if (idx >= 0) {
            String head = w.substring(0, idx);
            String tail = w.substring(idx + 5);
            int h = head.isEmpty() ? 1 : unit(head);
            if (h < 1) return -1;
            if (tail.isEmpty()) return h * 100;
            int r = below100(tail);
            return r < 0 ? -1 : h * 100 + r;
        }
        return below100(w);
    }

    private static int below100(String w) {
        int u = unit(w);
        if (u >= 0) return u;
        for (int i = 0; i < TEENS.length; i++) if (TEENS[i].equals(w)) return 10 + i;
        for (int i = 2; i < TENS.length; i++) {
            String ten = TENS[i];
            if (w.equals(ten)) return i * 10;
            String stem = ten.substring(0, ten.length() - 1);   // "vent", "trent"...
            if (w.startsWith(ten)) {
                int r = unit(w.substring(ten.length()));
                if (r > 0) return i * 10 + r;
            }
            if (w.startsWith(stem)) {                           // elisione: ventuno, ventotto
                String rest = w.substring(stem.length());
                if (rest.equals("uno")) return i * 10 + 1;
                if (rest.equals("otto")) return i * 10 + 8;
            }
        }
        return -1;
    }

    private static int unit(String w) {
        for (int i = 0; i < UNITS.length; i++) if (UNITS[i].equals(w)) return i;
        if (w.equals("tre")) return 3;
        return -1;
    }
}
