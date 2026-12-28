// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Elenco delle frasi di comando per il "riconoscimento guidato": un secondo riconoscitore Vosk ascolta
 * con la grammatica ristretta a queste frasi (+ [unk]) e, se il riconoscimento libero non viene capito,
 * si usa questa versione. Tutte le parole sono in lettere (Vosk non conosce le cifre).
 *
 * Per altre lingue basta un elenco equivalente (vedi Nlu per le regole).
 */
public final class CommandPhrases {

    private CommandPhrases() {}

    static final String[] UNITS = {"", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci", "undici"};
    static final String[] TEMPS = {"sedici", "diciassette", "diciotto", "diciannove", "venti", "ventuno", "ventidue",
            "ventitré", "ventiquattro", "venticinque", "ventisei", "ventisette", "ventotto", "ventinove", "trenta"};

    private static final String[] FIXED = {
            "accendi il clima", "spegni il clima", "accendi l'aria condizionata", "spegni l'aria condizionata",
            "più caldo", "più freddo", "temperatura al massimo", "temperatura al minimo", "che temperatura c'è",
            "alza la ventola", "abbassa la ventola", "ventola al massimo", "ventola al minimo",
            "aria al viso", "aria ai piedi", "aria al parabrezza", "aria al viso e ai piedi", "aria ai piedi e al parabrezza",
            "sbrinamento", "accendi lo sbrinamento", "spegni lo sbrinamento", "attiva il ricircolo", "aria esterna",
            "clima automatico", "scalda il sedile", "scalda il sedile del passeggero", "spegni i sedili",
            "spegni il sedile", "accendi il volante riscaldato", "spegni il volante riscaldato",
            "accendi i fendinebbia", "spegni i fendinebbia",
            "alza il volume", "abbassa il volume", "volume al massimo", "volume al minimo", "muto", "togli il muto",
            "aumenta la luminosità", "riduci la luminosità", "luminosità al massimo", "luminosità al minimo",
            "metti la radio", "spegni la radio", "prossima stazione", "stazione precedente", "stazione preferita",
            "salva questa stazione", "metti la musica", "pausa", "prossima canzone", "canzone precedente",
            "riproduzione casuale", "ripeti questa canzone", "ripeti tutte le canzoni", "metti le canzoni preferite",
            "chiamate perse", "richiama l'ultimo numero", "apri il finestrino", "chiudi il finestrino",
            "apri il finestrino del passeggero", "chiudi il finestrino del passeggero",
            "quanta autonomia ho", "a che percentuale è la batteria", "mostra lo stato della batteria",
            "apri le impostazioni", "grazie", "ciao"};

    /** Tutte le frasi (con temperature e livelli ventola espansi in lettere). */
    public static List<String> all() {
        Set<String> s = new LinkedHashSet<>();
        for (String f : FIXED) s.add(f);
        for (String t : TEMPS) { s.add("metti " + t + " gradi"); s.add(t + " gradi"); s.add("imposta " + t + " gradi"); }
        for (int i = 1; i <= 11; i++) { s.add("ventola al " + UNITS[i]); s.add("ventola a " + UNITS[i]); }
        for (int i = 1; i <= 3; i++) { s.add("sedile al livello " + UNITS[i]); s.add("sedile del passeggero al livello " + UNITS[i]); }
        return new ArrayList<>(s);
    }

    private static volatile java.util.Set<String> normSet;

    /** Verbi che decidono il verso di un comando: nel guidato devono avere un "parente" nel libero. */
    private static final String[] KEY_VERBS = {"accendi", "spegni", "apri", "chiudi", "alza", "abbassa", "attiva",
            "aumenta", "riduci", "togli", "scalda", "salva", "richiama", "imposta"};   // "metti" non decide il verso

    /**
     * Il risultato del riconoscimento guidato e' credibile? Vosk con una grammatica di frasi puo' comporre
     * pezzi di frasi diverse ("clima canzone", "a scalda caldo"): si accetta solo se
     *  1) e' esattamente una frase dell'elenco;
     *  2) somiglia abbastanza a quello che ha sentito il riconoscimento libero;
     *  3) ogni verbo che decide il verso (accendi/spegni, apri/chiudi...) ha una parola simile nel libero,
     *     cosi' "quindi il clima" non diventa ne' "accendi" ne' "spegni" il clima.
     */
    public static boolean guidedPlausible(String free, String guided) {
        if (guided == null || guided.isEmpty() || free == null || free.isEmpty()) return false;
        java.util.Set<String> ns = normSet;
        if (ns == null) {
            ns = new java.util.HashSet<>();
            for (String p : all()) ns.add(Nlu.normalizeForMatch(p));
            normSet = ns;
        }
        String g = Nlu.normalizeForMatch(guided), f = Nlu.normalizeForMatch(free);
        if (!ns.contains(g)) return false;
        if (Nlu.similarity(f, g) < 0.55) return false;
        String[] fw = f.split(" ");
        for (String gw : g.split(" ")) {
            boolean key = false;
            for (String v : KEY_VERBS) if (v.equals(gw)) { key = true; break; }
            if (!key) continue;
            double best = 0;
            for (String w : fw) best = Math.max(best, Nlu.similarity(w, gw));
            if (best < 0.5) return false;
        }
        return true;
    }

    /** Frasi per "Addestramento comandi (tutti)": l'elenco fisso piu' alcuni esempi con i numeri. */
    public static List<String> trainingList() {
        List<String> l = new ArrayList<>();
        for (String f : FIXED) if (!f.equals("grazie") && !f.equals("ciao")) l.add(f);
        l.add("metti ventuno gradi"); l.add("metti ventitré gradi"); l.add("imposta diciotto gradi");
        l.add("ventola al tre"); l.add("ventola al sei"); l.add("sedile al livello due");
        return l;
    }

    /** Frase dell'elenco piu' vicina al guidato ("accendi clima" → "accendi il clima"), se molto simile; altrimenti null. */
    public static String closestPhrase(String guided) {
        if (guided == null || guided.isEmpty()) return null;
        String g = Nlu.normalizeForMatch(guided);
        String best = null;
        double bs = 0.85;
        for (String p : all()) {
            double sc = Nlu.similarity(g, Nlu.normalizeForMatch(p));
            if (sc >= bs) { bs = sc; best = p; }
        }
        return best;
    }

    /** Comandi in cui il riconoscimento libero porta informazioni che l'elenco non ha (nomi, numeri). */
    private static boolean freeCarriesData(VoiceCommand c) {
        if (c.kind == VoiceCommand.Kind.LOCAL && c.op != null)
            return c.op.equals("radio.name") || c.op.equals("call.name") || c.op.equals("radio.freq");
        return c.kind == VoiceCommand.Kind.ACTION && c.intent != null && c.intent.getAction() != null
                && c.intent.getAction().endsWith("phone.call.num");
    }

    /**
     * Sceglie tra riconoscimento libero e guidato (0.7.0, tarato sul banco di prova con voci sintetiche):
     *  - il guidato viene prima "agganciato" alla frase dell'elenco piu' vicina;
     *  - se il libero non e' capito → guidato, se plausibile;
     *  - se entrambi capiti ma diversi → guidato, se plausibile e il libero non porta nomi o numeri
     *    (prima vinceva sempre il libero: "spegne il volante" lo ACCENDEVA, il guidato diceva giusto "spegni").
     * Restituisce il testo da interpretare; reason (se non null) riceve il motivo per il log.
     */
    public static String choose(Nlu nlu, String free, String guided, StringBuilder reason) {
        if (guided == null || guided.isEmpty()) return free;
        String g = ns(guided);
        String snap = closestPhrase(g);
        if (snap != null) g = snap;
        if (g.equals(free) || free == null) return free == null ? g : free;
        VoiceCommand fc = nlu.parse(free), gc = nlu.parse(g);
        boolean fOk = fc.kind != VoiceCommand.Kind.UNKNOWN, gOk = gc.kind != VoiceCommand.Kind.UNKNOWN;
        if (!gOk) return free;
        boolean plausible = guidedPlausible(free, g);
        if (!fOk) {
            if (plausible) { if (reason != null) reason.append("guidato (libero non capito)"); return g; }
            if (reason != null) reason.append("guidato scartato: troppo diverso dal parlato");
            return free;
        }
        // il guidato vince solo se "copre" tutto il libero (non ne taglia un pezzo come "più forte") e, quando il
        // libero porta nomi o numeri, solo se e' quasi identico ("si chiama l'ultimo numero" → "richiama l'ultimo numero")
        String fn = Nlu.normalizeForMatch(free), gn = Nlu.normalizeForMatch(g);
        boolean covers = gn.length() >= fn.length() * 0.75;
        boolean data = freeCarriesData(fc) && Nlu.similarity(fn, gn) < 0.8;
        if (plausible && covers && !data && !same(fc, gc)) {
            if (reason != null) reason.append("guidato (diverso dal libero, piu' affidabile)");
            return g;
        }
        return free;
    }

    private static String ns(String s) { return s.replace("[unk]", "").replaceAll("\\s+", " ").trim(); }

    private static boolean same(VoiceCommand a, VoiceCommand b) {
        if (a.kind != b.kind) return false;
        if (a.kind == VoiceCommand.Kind.LOCAL) return String.valueOf(a.op).equals(b.op) && String.valueOf(a.arg).equals(String.valueOf(b.arg));
        if (a.intent != null && b.intent != null) return String.valueOf(a.intent.getAction()).equals(b.intent.getAction());
        return true;
    }

    /** Grammatica JSON per Vosk: tutte le frasi piu' [unk]. */
    public static String grammarJson() {
        StringBuilder g = new StringBuilder("[");
        for (String p : all()) g.append('"').append(p.replace("\"", "")).append("\",");
        g.append("\"[unk]\"]");
        return g.toString();
    }
}
