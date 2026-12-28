// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.HashMap;
import java.util.Map;

/**
 * 1.0.0-beta.8: numeri francesi in cifre ("vingt deux" → 22, "soixante dix" → 70, "quatre vingt dix neuf" → 99,
 * "deux cent quarante" → 240). Un numero di telefono detto a coppie ("zéro six douze trente quatre") resta diviso
 * in pezzi ("0 6 12 34"), che poi si uniscono in Nlu.spokenDigits.
 */
public final class FrNumbers {

    private FrNumbers() {}

    private static final Map<String, Integer> UNITS = new HashMap<>();
    private static final Map<String, Integer> TEENS = new HashMap<>();
    private static final Map<String, Integer> TENS = new HashMap<>();
    static {
        String[] u = {"zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf"};
        for (int i = 0; i < u.length; i++) UNITS.put(u[i], i);
        UNITS.put("zero", 0); UNITS.put("une", 1);
        String[] t = {"dix", "onze", "douze", "treize", "quatorze", "quinze", "seize"};
        for (int i = 0; i < t.length; i++) TEENS.put(t[i], 10 + i);
        TENS.put("vingt", 20); TENS.put("vingts", 20); TENS.put("trente", 30); TENS.put("quarante", 40);
        TENS.put("cinquante", 50); TENS.put("soixante", 60);
    }

    public static String numerize(String text) {
        String[] w = text.split(" ");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < w.length) {
            int[] r = parse(w, i);
            if (r != null) {
                out.append(out.length() > 0 ? " " : "").append(r[0]);
                i = r[1];
            } else {
                out.append(out.length() > 0 ? " " : "").append(w[i]);
                i++;
            }
        }
        return out.toString();
    }

    /** {valore, indice dopo il numero} a partire da w[i], oppure null. */
    private static int[] parse(String[] w, int i) {
        if (i >= w.length) return null;
        // "un" e "une" da soli sono articoli ("un peu de musique"): numero solo se seguiti da un altro numero o da "degré"
        if (("un".equals(w[i]) || "une".equals(w[i])) && !(i + 1 < w.length && (isNum(w[i + 1]) || w[i + 1].startsWith("degr")))) return null;
        if ("zéro".equals(w[i]) || "zero".equals(w[i])) return new int[]{0, i + 1};
        int total = 0, cur = 0, j = i;
        boolean any = false;
        while (j < w.length) {
            String x = w[j];
            int below = cur % 100;
            if ("cent".equals(x) || "cents".equals(x)) { cur = (cur == 0 ? 1 : cur) * 100; any = true; j++; continue; }
            if ("mille".equals(x)) { total += (cur == 0 ? 1 : cur) * 1000; cur = 0; any = true; j++; continue; }
            if ("et".equals(x) && any && j + 1 < w.length && (UNITS.containsKey(w[j + 1]) || TEENS.containsKey(w[j + 1])) && below >= 20) { j++; continue; }
            if (TENS.containsKey(x)) {
                int v = TENS.get(x);
                if (v == 20 && below == 4 && any) { cur += 76; j++; continue; }   // quatre vingt = 80
                if (below != 0) break;
                cur += v; any = true; j++; continue;
            }
            if (TEENS.containsKey(x)) {
                int v = TEENS.get(x);
                if (below == 0 || below == 60 || below == 80) { cur += v; any = true; j++; break; }
                break;
            }
            if (UNITS.containsKey(x) && !"zéro".equals(x) && !"zero".equals(x)) {
                int v = UNITS.get(x);
                if (below % 10 != 0 || (below >= 10 && below < 20)) break;
                // "dix sept" (17), "soixante dix neuf" (79), "quatre vingt dix huit" (98)
                cur += v; any = true; j++;
                if (below == 0 && j < w.length && ("vingt".equals(w[j]) || "vingts".equals(w[j])) && v == 4) continue;
                if (below == 0 && j < w.length && ("cent".equals(w[j]) || "cents".equals(w[j]) || "mille".equals(w[j]))) continue;
                break;
            }
            if ("dix".equals(x)) break;
            break;
        }
        // "dix" seguito da sept/huit/neuf: 17, 18, 19 (e 77, 97...)
        if (!any) return null;
        int value = total + cur;
        // ultima unita' dopo "dix": "dix sept" e' gia' gestito sotto
        if (j < w.length && (value % 100 == 10 || value % 100 == 70 || value % 100 == 90) && UNITS.containsKey(w[j])) {
            int v = UNITS.get(w[j]);
            if (v >= 7) { value += v; j++; }
        }
        return new int[]{value, j};
    }

    private static boolean isNum(String x) {
        return UNITS.containsKey(x) || TEENS.containsKey(x) || TENS.containsKey(x) || "cent".equals(x) || "mille".equals(x);
    }
}
