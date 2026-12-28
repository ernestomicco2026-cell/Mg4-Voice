// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.HashMap;
import java.util.Map;

/**
 * 1.0.0-beta.15: numeri inglesi in cifre ("twenty one" → 21, "one hundred and one" → 101, "eighteen" → 18).
 * Un numero di telefono detto cifra per cifra ("three four seven one two") resta diviso in cifre ("3 4 7 1 2"), che
 * poi si uniscono in Nlu.spokenDigits. "oh" vale zero solo in mezzo ad altre cifre. "one" e "a" da soli (articoli,
 * "turn on one window") restano parole se non seguono o precedono un altro numero o "degree".
 */
public final class EnNumbers {

    private EnNumbers() {}

    private static final Map<String, Integer> UNITS = new HashMap<>();
    private static final Map<String, Integer> TEENS = new HashMap<>();
    private static final Map<String, Integer> TENS = new HashMap<>();
    static {
        String[] u = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"};
        for (int i = 0; i < u.length; i++) UNITS.put(u[i], i);
        String[] t = {"ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < t.length; i++) TEENS.put(t[i], 10 + i);
        String[] d = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        for (int i = 0; i < d.length; i++) TENS.put(d[i], 20 + 10 * i);
    }

    public static String numerize(String text) {
        if (text == null || text.isEmpty()) return text;
        String[] w = text.split(" ");
        // "too" dopo un'altra cifra e' "two" sentito male ("three four seven one too")
        for (int k = 1; k < w.length; k++) if ("too".equals(w[k]) && (isNum(w[k - 1]) || "two".equals(w[k - 1]))) w[k] = "two";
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
        String x0 = w[i];
        // "oh" = 0 solo tra cifre ("three oh seven")
        if ("oh".equals(x0)) {
            boolean prev = i > 0 && (isNum(w[i - 1]) || w[i - 1].matches("\\d+"));
            boolean next = i + 1 < w.length && isNum(w[i + 1]);
            return prev && next ? new int[]{0, i + 1} : null;
        }
        if (!isNum(x0)) return null;
        // "one" da solo e' spesso un articolo/pronome: numero solo se vicino a un altro numero o a "degree"/"level"
        if ("one".equals(x0)) {
            boolean near = (i + 1 < w.length && (isNum(w[i + 1]) || w[i + 1].startsWith("degree") || "hundred".equals(w[i + 1])))
                    || (i > 0 && (isNum(w[i - 1]) || w[i - 1].matches("\\d+") || "level".equals(w[i - 1]) || "to".equals(w[i - 1])
                    || "at".equals(w[i - 1]) || "fan".equals(w[i - 1])));
            if (!near) return null;
        }
        if ("zero".equals(x0)) return new int[]{0, i + 1};
        int total = 0, cur = 0, j = i;
        boolean any = false;
        while (j < w.length) {
            String x = w[j];
            int below = cur % 100;
            if ("hundred".equals(x) && any) { cur = (cur == 0 ? 1 : cur) * 100; j++; continue; }
            if ("thousand".equals(x) && any) { total += (cur == 0 ? 1 : cur) * 1000; cur = 0; j++; continue; }
            // "one hundred and one"
            if ("and".equals(x) && any && cur % 100 == 0 && cur >= 100 && j + 1 < w.length && isNum(w[j + 1])) { j++; continue; }
            if (TENS.containsKey(x)) {
                if (below != 0) break;
                cur += TENS.get(x); any = true; j++; continue;
            }
            if (TEENS.containsKey(x)) {
                if (below != 0) break;
                cur += TEENS.get(x); any = true; j++;
                if (j < w.length && ("hundred".equals(w[j]) || "thousand".equals(w[j]))) continue;
                break;
            }
            if (UNITS.containsKey(x) && !"zero".equals(x)) {
                if (below % 10 != 0 || (below >= 10 && below < 20)) break;
                cur += UNITS.get(x); any = true; j++;
                if (below == 0 && j < w.length && ("hundred".equals(w[j]) || "thousand".equals(w[j]))) continue;
                break;
            }
            break;
        }
        if (!any) return null;
        return new int[]{total + cur, j};
    }

    private static boolean isNum(String x) {
        return UNITS.containsKey(x) || TEENS.containsKey(x) || TENS.containsKey(x);
    }
}
