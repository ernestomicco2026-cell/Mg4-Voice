// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.ArrayList;
import java.util.List;

/**
 * Secondo livello di comprensione (0.7.0): quando le regole di Nlu non riconoscono la frase, si cerca COSA vuoi
 * comandare (clima, ventola, sedile, musica, finestrino…) e COSA vuoi fare (accendere, spegnere, alzare,
 * abbassare, avanti, indietro…), ognuno con molti sinonimi e tollerando parole storpiate dal riconoscimento
 * ("climatizatore", "ventilazzione"). La coppia diventa una frase canonica ("accendi il clima") che passa di
 * nuovo dalle regole, cosi' ogni comando ha un solo punto in cui viene eseguito.
 *
 * Esempi: "fai partire l'aria" → accendi il clima · "stacca il riscaldamento" → spegni il clima ·
 * "più aria" → alza la ventola · "musica più forte" → alza il volume · "cambia pezzo" → prossima canzone ·
 * "vetro appannato" → sbrinamento · "quanta carica" → batteria.
 *
 * Prudenze: i finestrini richiedono sempre un verbo chiaro (apri/chiudi), i numeri vanno gia' gestiti dalle regole,
 * e se ci sono due cose da comandare diverse si preferisce non indovinare.
 */
final class Concepts {

    private Concepts() {}

    // ---- cosa (oggetto del comando) ----
    private static final String[][] TARGETS = {
            {"clima", "clima", "climatizzatore", "condizionatore", "condizionata", "condizionamento", "riscaldamento",
                    "riscaldatore", "termostato", "aria"},
            {"ventola", "ventola", "ventole", "ventilazione", "ventilatore", "soffio", "getto", "bocchette"},
            {"temperatura", "temperatura", "gradi", "tepore", "caldo", "freddo", "fresco"},
            {"sedile", "sedile", "sedili", "seduta", "poltrona", "schienale"},
            {"volante", "volante", "sterzo"},
            {"finestrino", "finestrino", "finestrini", "finestra", "finestre", "vetro", "vetri", "cristallo", "cristalli"},
            {"sbrinamento", "sbrinamento", "sbrinatore", "disappannamento", "appannamento", "appannato", "appannati",
                    "antiappannamento", "parabrezza", "brina", "condensa"},
            {"volume", "volume", "audio", "suono", "voce"},
            {"radio", "radio", "stazione", "emittente", "canale", "frequenza"},
            {"musica", "musica", "canzone", "canzoni", "brano", "brani", "pezzo", "traccia", "playlist", "album"},
            {"luminosita", "luminosita'", "schermo", "display", "monitor"},
            {"fendinebbia", "fendinebbia", "antinebbia", "nebbia"},
            {"ricircolo", "ricircolo", "riciclo", "ricircolazione"},
            {"batteria", "batteria", "carica", "percentuale", "accumulatore"},
            {"autonomia", "autonomia", "chilometri", "km", "strada", "percorrenza"},
    };

    // ---- cosa fare ----
    private static final String[][] OPS = {
            {"on", "accendi", "attiva", "avvia", "aziona", "parti", "partire", "inizia", "metti", "fai", "dammi", "voglio", "riattiva", "on"},
            {"off", "spegni", "disattiva", "ferma", "stacca", "togli", "stop", "spento", "off", "interrompi", "basta"},
            {"up", "alza", "aumenta", "sali", "incrementa", "piu'", "forte", "alto", "di piu'", "massimo"},
            {"down", "abbassa", "riduci", "diminuisci", "scendi", "meno", "piano", "basso", "minimo"},
            {"next", "prossima", "prossimo", "successiva", "successivo", "avanti", "cambia", "cambio", "salta", "altra", "altro", "dopo"},
            {"prev", "precedente", "indietro", "torna", "prima"},
            {"open", "apri", "aprire"},
            {"close", "chiudi", "chiudere"},
            {"pause", "pausa", "sospendi", "zitto", "silenzio"},
            {"ask", "quanta", "quanto", "quanti", "quale", "dimmi", "com'e'", "come"},
    };

    /** Frase canonica (capita dalle regole) oppure null. t = frase gia' normalizzata da Nlu. */
    /** Cose da comandare e azioni trovate in una frase (per la memoria della conversazione). */
    static final class Parts {
        final List<String> targets = new ArrayList<>(), ops = new ArrayList<>();
    }

    static Parts parts(String t) {
        Parts p = new Parts();
        String[] words = t.replace("'", "' ").split("\\s+");
        for (int i = 0; i < words.length; i++) {
            String w = words[i].trim();
            if (w.isEmpty()) continue;
            String two = i + 1 < words.length ? w + " " + words[i + 1].trim() : null;
            String tg = find(TARGETS, w, two);
            if (tg != null && !p.targets.contains(tg)) p.targets.add(tg);
            String op = findExact(OPS, w, two);   // i verbi solo esatti: "stendi" non deve diventare "scendi"
            if (op != null && !p.ops.contains(op)) p.ops.add(op);
        }
        return p;
    }

    /** Verbo da usare per un'azione rimasta in sospeso ("Cosa vuoi chiudere?" → "il finestrino"). */
    static String verbOf(String op) {
        switch (op) {
            case "on": return "accendi";
            case "off": return "spegni";
            case "up": return "alza";
            case "down": return "abbassa";
            case "open": return "apri";
            case "close": return "chiudi";
            case "next": return "prossima";
            case "prev": return "precedente";
            case "pause": return "spegni";
            default: return null;
        }
    }

    /** Domanda quando c'e' l'azione ma non la cosa ("puoi chiudere?" senza memoria). */
    static String question(String op) {
        switch (op) {
            // 1.0.0-beta.15: con gli esempi, cosi' si sa cosa rispondere
            case "on": return "Cosa vuoi accendere: clima, sedile o volante riscaldato?";
            case "off": return "Cosa vuoi spegnere: clima, sedile o volante riscaldato?";
            case "up": return "Cosa vuoi alzare: volume, temperatura o ventola?";
            case "down": return "Cosa vuoi abbassare: volume, temperatura, ventola o un finestrino?";
            case "open": return "Cosa vuoi aprire? Per esempio il finestrino.";
            case "close": return "Cosa vuoi chiudere? Per esempio il finestrino.";
            default: return null;
        }
    }

    static String understand(String t) {
        Parts pp = parts(t);
        List<String> targets = pp.targets, ops = pp.ops;
        String[] words = t.replace("'", "' ").split("\\s+");
        // "aria" insieme a un'altra cosa (ventola, volume...) e' solo un accessorio della frase
        if (targets.contains("sbrinamento")) targets.remove("finestrino");   // "vetro appannato"
        if (targets.size() > 1) targets.remove("clima");
        if (targets.size() > 1 && targets.contains("temperatura")) targets.remove("temperatura");
        if (targets.size() != 1) return null;   // niente o troppe cose: meglio chiedere che indovinare
        // senza un verbo si accetta solo una frase corta ("radio", "più aria"): in una chiacchierata non si indovina
        // ("stein il condizionatore" = "spegni" storpiato: con 3+ parole e nessun verbo riconosciuto non si indovina)
        boolean harmless = targets.size() == 1 && (targets.contains("sbrinamento") || targets.contains("batteria") || targets.contains("autonomia"));
        if (ops.isEmpty() && words.length > 2 && !harmless) return null;
        String tg = targets.get(0);
        boolean on = ops.contains("on"), off = ops.contains("off"), up = ops.contains("up"), down = ops.contains("down"),
                next = ops.contains("next"), prev = ops.contains("prev"), open = ops.contains("open"), close = ops.contains("close"),
                pause = ops.contains("pause"), ask = ops.contains("ask");
        if (on && off) return null;
        if (up && down) return null;
        switch (tg) {
            case "clima":
                if (off) return "spegni il clima";
                if (up) return "più caldo";
                if (down) return "più freddo";
                if (on || ops.isEmpty()) return "accendi il clima";
                return null;
            case "temperatura": {
                // "più fresco" = piu' freddo, "meno freddo" = piu' caldo
                boolean cold = t.contains("fredd") || t.contains("fresc"), warm = t.contains("cald") || t.contains("tepore");
                // "più fresco"/"voglio caldo" = come lo vuoi; "ho freddo"/"fa caldo" = come stai (si fa il contrario)
                boolean want = up || down || t.matches(".*\\b(voglio|metti|dammi|vorrei|fammi)\\b.*");
                boolean state = t.matches(".*\\b(ho|o|fa|sto|sento|c'e'|che|troppo|molto)\\b.*");
                if (cold && !warm) { if (want) return down ? "più caldo" : "più freddo"; if (state) return "più caldo"; return null; }
                if (warm && !cold) { if (want) return down ? "più freddo" : "più caldo"; if (state) return "più freddo"; return null; }
                if (up) return "più caldo";
                if (down) return "più freddo";
                if (ask || ops.isEmpty()) return "che temperatura c'è";
                return null;
            }
            case "ventola":
                if (off) return "spegni il clima";
                if (up) return t.contains("massim") ? "ventola al massimo" : "alza la ventola";
                if (down) return t.contains("minim") ? "ventola al minimo" : "abbassa la ventola";
                if (on) return "accendi il clima";
                return null;
            case "sedile":
                if (off) return t.contains("passegger") ? "spegni il sedile del passeggero" : "spegni il sedile";
                if (on || up || t.contains("cald") || t.contains("scald")) return t.contains("passegger") ? "scalda il sedile del passeggero" : "scalda il sedile";
                return null;
            case "volante":
                if (off) return "spegni il volante riscaldato";
                if (on || up || t.contains("cald") || t.contains("scald")) return "accendi il volante riscaldato";
                return null;
            case "finestrino":
                // mai indovinare il verso di un finestrino: serve apri/chiudi esplicito
                boolean pass = t.contains("passegger") || t.contains("destr");
                if (open && !close) return pass ? "apri il finestrino del passeggero" : "apri il finestrino";
                if (close && !open) return pass ? "chiudi il finestrino del passeggero" : "chiudi il finestrino";
                return null;
            case "sbrinamento":
                if (off) return "spegni lo sbrinamento";
                return "accendi lo sbrinamento";
            case "volume":
                if (up) return t.contains("massim") ? "volume al massimo" : "alza il volume";
                if (down) return t.contains("minim") ? "volume al minimo" : "abbassa il volume";
                if (off || pause) return "muto";
                if (on) return "togli il muto";
                return null;
            case "radio":
                if (up) return "alza il volume";
                if (down) return "abbassa il volume";
                if (next) return "prossima stazione";
                if (prev) return "stazione precedente";
                if (off || pause) return "spegni la radio";
                if (on || ops.isEmpty()) return "metti la radio";
                return null;
            case "musica":
                if (up) return "alza il volume";
                if (down) return "abbassa il volume";
                if (next) return "prossima canzone";
                if (prev) return "canzone precedente";
                if (off || pause) return "pausa";
                if (on || ops.isEmpty()) return "metti la musica";
                return null;
            case "luminosita":
                if (t.contains("scur")) return "riduci la luminosità";
                if (t.contains("chiar") || t.contains("luminos") && !down) return "aumenta la luminosità";
                if (up) return t.contains("massim") ? "luminosità al massimo" : "aumenta la luminosità";
                if (down) return t.contains("minim") ? "luminosità al minimo" : "riduci la luminosità";
                return null;
            case "fendinebbia":
                if (off) return "spegni i fendinebbia";
                if (on || ops.isEmpty()) return "accendi i fendinebbia";
                return null;
            case "ricircolo":
                if (off) return "aria esterna";
                return "attiva il ricircolo";
            case "batteria":
                return "a che percentuale è la batteria";
            case "autonomia":
                return "quanta autonomia ho";
            default:
                return null;
        }
    }

    private static String findExact(String[][] table, String w, String two) {
        for (String[] row : table)
            for (int k = 1; k < row.length; k++) {
                String s = row[k];
                if (s.contains(" ") ? s.equals(two) : s.equals(w)) return row[0];
            }
        return null;
    }

    /** Cerca la parola (o la coppia di parole) tra i sinonimi; tollera piccoli errori nelle parole lunghe. */
    private static String find(String[][] table, String w, String two) {
        for (String[] row : table) {
            for (int k = 1; k < row.length; k++) {
                String s = row[k];
                if (s.contains(" ")) { if (s.equals(two)) return row[0]; continue; }
                if (s.equals(w)) return row[0];
            }
        }
        if (w.length() < 6) return null;
        String best = null;
        double bestSc = 0.8;   // "climatizatore", "ventilazzione", "disappanamento"
        for (String[] row : table) {
            for (int k = 1; k < row.length; k++) {
                String s = row[k];
                if (s.length() < 6 || s.contains(" ")) continue;
                double sc = Nlu.similarity(w, s);
                if (sc >= bestSc) { bestSc = sc; best = row[0]; }
            }
        }
        return best;
    }
}
