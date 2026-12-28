// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.database.Cursor;
import android.provider.ContactsContract;

import com.mg4.voice.nlu.Nlu;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.0.0-beta.8: ricerca del contatto per somiglianza (prima: CONTENT_FILTER_URI, solo nomi che iniziano uguale).
 * Si confronta il nome detto con il nome intero, il nome e il cognome di ogni contatto con un numero di telefono,
 * e si sceglie il piu' somigliante. La decisione (chiamare, chiedere conferma, chiedere quale) la prende chi chiama.
 */
public final class Contacts {

    private Contacts() {}

    public static final class Match {
        public final String name, number;
        public final double score;
        Match(String name, String number, double score) { this.name = name; this.number = number; this.score = score; }
    }

    /** Somiglianza minima per proporre un contatto. */
    public static final double MIN_SCORE = 0.62;
    /** Da qui in su si chiama senza chiedere conferma (se non c'e' un secondo contatto simile). */
    public static final double SURE_SCORE = 0.86;
    /** Due contatti entro questa distanza sono "simili": si chiede quale. */
    public static final double CLOSE_GAP = 0.08;

    /** Contatti ordinati per somiglianza (al massimo 3, solo sopra MIN_SCORE, un numero per nome). */
    public static List<Match> find(Context ctx, String spoken) {
        List<Match> out = new ArrayList<>();
        String q = Nlu.normalizeForMatch(spoken);
        if (q.isEmpty()) return out;
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            Perms.grantAll(ctx);
        Map<String, Match> best = new LinkedHashMap<>();
        int total = 0;
        try (Cursor c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, null)) {
            if (c != null) while (c.moveToNext()) {
                String name = c.getString(0), num = c.getString(1);
                if (name == null || num == null) continue;
                total++;
                double sc = score(q, Nlu.normalizeForMatch(name));
                if (sc < MIN_SCORE) continue;
                Match prev = best.get(name);
                if (prev == null || sc > prev.score) best.put(name, new Match(name, num, sc));
            }
        } catch (Throwable e) {
            Diag.error("telefono", "rubrica non leggibile: " + e);
            return out;
        }
        out.addAll(best.values());
        Collections.sort(out, (a, b) -> Double.compare(b.score, a.score));
        while (out.size() > 3) out.remove(out.size() - 1);
        // 1.0.0-beta.10: nel log niente nomi (regola del progetto): solo quanti e quanto simili
        for (Match m : out) Privacy.hide(m.name);
        StringBuilder d = new StringBuilder();
        for (Match m : out) d.append(d.length() > 0 ? ", " : "").append(String.format(java.util.Locale.ROOT, "%.2f", m.score));
        Diag.event("telefono", "rubrica: " + (out.isEmpty() ? "nessun contatto simile" : out.size() + " simili (" + d + ")") + " su " + total + " numeri");
        return out;
    }

    /** Somiglianza tra il nome detto e un contatto: il migliore tra nome intero, singole parole e coppie di parole. */
    static double score(String q, String name) {
        if (name.isEmpty()) return 0;
        if (q.equals(name)) return 1;
        double best = Nlu.similarity(q, name);
        String[] w = name.split(" ");
        String[] qw = q.split(" ");
        for (String x : w) {
            if (x.length() < 2) continue;
            // una parola sola detta ("alice") contro una parola del contatto ("Alice Rossi"): un po' meno del nome intero
            if (qw.length == 1) best = Math.max(best, Nlu.similarity(q, x) * 0.97);
        }
        if (w.length >= 2 && qw.length >= 2) {
            // "rossi alice" = "alice rossi"
            String rev = w[w.length - 1] + " " + w[0];
            best = Math.max(best, Nlu.similarity(q, rev) * 0.98);
        }
        return best;
    }
}
