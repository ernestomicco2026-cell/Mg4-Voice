// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.HashMap;
import java.util.Map;

/**
 * 1.0.0-beta.8: numeri polacchi in cifre, anche nelle forme declinate ("dwadzieścia dwa" → 22,
 * "do dwudziestu dwóch stopni" → 22, "pięćset dwanaście" → 512). Un numero di telefono detto a gruppi
 * ("pięćset dwanaście trzysta czterdzieści pięć") resta diviso in pezzi ("512 345").
 */
public final class PlNumbers {

    private PlNumbers() {}

    private static final Map<String, Integer> W = new HashMap<>();
    private static void put(int v, String... ws) { for (String s : ws) W.put(s, v); }
    static {
        put(0, "zero");
        put(1, "jeden", "jedna", "jedno", "jednego", "jednej");
        put(2, "dwa", "dwie", "dwóch", "dwoch", "dwu", "dwóm");
        put(3, "trzy", "trzech", "trzem");
        put(4, "cztery", "czterech", "czterem");
        put(5, "pięć", "piec", "pięciu");
        put(6, "sześć", "szesc", "sześciu");
        put(7, "siedem", "siedmiu");
        put(8, "osiem", "ośmiu", "osmiu");
        put(9, "dziewięć", "dziewiec", "dziewięciu");
        put(10, "dziesięć", "dziesiec", "dziesięciu");
        put(11, "jedenaście", "jedenastu"); put(12, "dwanaście", "dwunastu"); put(13, "trzynaście", "trzynastu");
        put(14, "czternaście", "czternastu"); put(15, "piętnaście", "piętnastu"); put(16, "szesnaście", "szesnastu");
        put(17, "siedemnaście", "siedemnastu"); put(18, "osiemnaście", "osiemnastu"); put(19, "dziewiętnaście", "dziewiętnastu");
        put(20, "dwadzieścia", "dwudziestu"); put(30, "trzydzieści", "trzydziestu"); put(40, "czterdzieści", "czterdziestu");
        put(50, "pięćdziesiąt", "pięćdziesięciu"); put(60, "sześćdziesiąt", "sześćdziesięciu");
        put(70, "siedemdziesiąt", "siedemdziesięciu"); put(80, "osiemdziesiąt", "osiemdziesięciu");
        put(90, "dziewięćdziesiąt", "dziewięćdziesięciu");
        put(100, "sto", "stu"); put(200, "dwieście", "dwustu"); put(300, "trzysta", "trzystu"); put(400, "czterysta", "czterystu");
        put(500, "pięćset", "pięciuset"); put(600, "sześćset", "sześciuset"); put(700, "siedemset", "siedmiuset");
        put(800, "osiemset", "ośmiuset"); put(900, "dziewięćset", "dziewięciuset");
        put(1000, "tysiąc", "tysiąca", "tysięcy");
    }

    public static String numerize(String text) {
        String[] w = text.split(" ");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < w.length) {
            Integer v = W.get(w[i]);
            if (v == null) { out.append(out.length() > 0 ? " " : "").append(w[i]); i++; continue; }
            int value = 0, j = i, last = Integer.MAX_VALUE;
            // si sommano pezzi in ordine decrescente (setki, dziesiątki, jedności): "pięćset dwanaście" = 512
            while (j < w.length && W.containsKey(w[j])) {
                int x = W.get(w[j]);
                if (x == 1000) { value = (value == 0 ? 1 : value) * 1000; last = 1000; j++; continue; }
                int rank = x >= 100 ? 100 : x >= 20 ? 10 : x >= 10 ? 5 : x == 0 ? 0 : 1;
                int lastRank = last == Integer.MAX_VALUE || last == 1000 ? 1000 : last >= 100 ? 100 : last >= 20 ? 10 : last >= 10 ? 5 : last == 0 ? 0 : 1;
                if (x == 0 || rank >= lastRank || (lastRank == 5)) { if (j > i) break; }
                value += x; last = x; j++;
                if (x == 0) break;
            }
            out.append(out.length() > 0 ? " " : "").append(value);
            i = j;
        }
        return out.toString();
    }
}
