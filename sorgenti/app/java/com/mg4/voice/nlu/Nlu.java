// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import android.content.Intent;

import com.mg4.voice.svc.Vr;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Comprensione in italiano a regole: mappa le frasi sulle azioni com.saicmotor.action.* del firmware.
 * Primo stadio (beta): pattern espliciti; e' facile estenderlo con sinonimi o, piu' avanti, un modello.
 *
 * drive_type = 0 (guidatore) per i comandi clima; ac_temp e' una String (es. "21") come vuole il servizio.
 */
public final class Nlu {

    private static final String A = Vr.ACTION;  // "com.saicmotor.action."
    private static final String E = Vr.EXTRA;   // "com.saicmotor.extra."

    private static Intent act(String shortName) {
        Intent i = new Intent(A + shortName);
        // 1.0.0-beta.3: il firmware va in NullPointerException se la radio si apre senza questi extra
        if ("radio.open".equals(shortName)) {
            i.putExtra(E + "radio_type", "radio_type.fm");
            i.putExtra(E + "voice_mode", "voice_mode.normal");
        }
        return i;
    }

    /** Comando "chiama" con il numero detto a voce (dopo "Dimmi il numero"). */
    public static VoiceCommand callNumber(String digits) {
        // 1.0.0-beta.8: il numero si ripete per conferma prima di chiamare
        return VoiceCommand.local("call.num", digits, null);
    }

    /**
     * Numero detto a voce: "tre tre otto 1..." → "3381...". Ignora le parole che non sono numeri ("e", "poi",
     * "allora"). 1.0.0-beta.8: anche i numeri composti ("trentotto", "centoventi"), "doppio tre" = 33 e
     * "piu' trentanove" all'inizio = +39.
     */
    public static String spokenDigits(String s) {
        StringBuilder b = new StringBuilder();
        if (s == null) return "";
        String[] toks = normalize(s).replace("'", "").split("[^a-z0-9]+");
        int repeat = 1;
        for (int i = 0; i < toks.length; i++) {
            String tok = toks[i];
            if (tok.isEmpty()) continue;
            if ((tok.equals("piu") || tok.equals("plus")) && b.length() == 0) { b.append('+'); continue; }
            if (tok.equals("doppio") || tok.equals("doppia")) { repeat = 2; continue; }
            if (tok.equals("triplo") || tok.equals("tripla")) { repeat = 3; continue; }
            String d = null;
            if (tok.matches("\\d+")) d = tok;
            else if (tok.equals("una")) d = "1";
            else {
                int v = ItNumbers.parse(tok);
                if (v >= 0) d = String.valueOf(v);
            }
            if (d == null) { repeat = 1; continue; }
            for (int k = 0; k < repeat; k++) b.append(d);
            repeat = 1;
        }
        return b.toString();
    }

    /** Il numero da ripetere a voce per la conferma: cifre separate, a gruppi di tre ("3 3 8, 1 2 3, ..."). */
    public static String digitsForSpeech(String digits) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (char c : digits.toCharArray()) {
            if (c == '+') { sb.append("più "); continue; }
            if (!Character.isDigit(c)) continue;
            if (n > 0) sb.append(n % 3 == 0 ? ", " : " ");
            sb.append(c);
            n++;
        }
        return sb.toString();
    }

    /** Parole di riempimento da togliere da nomi e numeri ("chiama Alice al telefono per favore"). */
    static String dropFillers(String t) {
        String p = " " + t + " ";
        String[] fill = {"al telefono", "sul telefono", "al cellulare", "sul cellulare", "sul fisso", "a casa",
                "per favore", "per piacere", "per cortesia", "subito", "adesso", "ora", "grazie", "un attimo", "per me"};
        for (String f : fill) p = p.replace(" " + f + " ", " ");
        return p.replaceAll("\\s+", " ").trim();
    }

    /** Parole che il riconoscimento capisce al posto di "chiama" (log 5-7/11: "ciao alice", "ma alice", "chiamo alice"). */
    private static final String CALL_LIKE = "(?:ciao|chiamo|chiami|chiamate|chiamami|chiamare|chiamala|chiamalo|ma|mi chiama)";

    // ---------------------------------------------------------------- correzioni dall'addestramento

    private static volatile java.util.Map<String, String> corrections = new java.util.HashMap<>();

    /** Correzioni imparate in auto: frase come la sente Vosk (normalizzata) → frase voluta. */
    public static void setCorrections(java.util.Map<String, String> m) {
        corrections = m == null ? new java.util.HashMap<>() : new java.util.HashMap<>(m);
    }

    /** Forma usata come chiave delle correzioni: minuscolo, senza accenti/punteggiatura, spazi singoli. */
    public static String normalizeForMatch(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s.toLowerCase(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    /** Correzione esatta imparata per questa frase, oppure null. */
    static String exactCorrection(String raw) {
        java.util.Map<String, String> m = corrections;
        if (raw == null || m.isEmpty()) return null;
        return m.get(normalizeForMatch(raw));
    }

    /** Correzione per una frase molto simile (almeno 80%) a una imparata, oppure null. */
    static String fuzzyCorrection(String raw) {
        java.util.Map<String, String> m = corrections;
        if (raw == null || m.isEmpty()) return null;
        String k = normalizeForMatch(raw);
        String best = null;
        double bestScore = 0.8;
        for (java.util.Map.Entry<String, String> e : m.entrySet()) {
            double sc = similarity(k, e.getKey());
            if (sc >= bestScore) { bestScore = sc; best = e.getValue(); }
        }
        return best;
    }

    public static double similarity(String a, String b) {
        int la = a.length(), lb = b.length();
        if (la == 0 || lb == 0) return 0;
        int[] prev = new int[lb + 1], cur = new int[lb + 1];
        for (int j = 0; j <= lb; j++) prev[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            for (int j = 1; j <= lb; j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return 1.0 - (double) prev[lb] / Math.max(la, lb);
    }

    /**
     * Interpreta una frase. Prima la correzione esatta imparata in addestramento; poi le regole; solo se
     * la frase non viene capita, la correzione per somiglianza (cosi' non puo' "rubare" comandi validi).
     */
    // ---------------------------------------------------------------- memoria della conversazione (0.8.1)

    /**
     * Contesto di una sessione: l'ultima cosa comandata ("finestrino", "volume"...) e l'azione rimasta in sospeso
     * dopo una domanda ("Cosa vuoi chiudere?"). Vale solo nella stessa sessione e per 60 secondi.
     * Dal log del 22/10: "abbassa il finestrino" → ok, poi "ti chiedo se adesso puoi chiudere" → non capito.
     */
    public static final class Context {
        public String target;        // es. "finestrino del passeggero"
        public String pendingOp;     // es. "close"
        /** 1.0.0-beta.13: target viene da una domanda appena fatta ("Vuoi aprire o chiudere il finestrino?"). */
        public boolean fromQuestion;
        public long ms;
        public boolean fresh() { return System.currentTimeMillis() - ms < 60_000; }
        public void clear() { target = null; pendingOp = null; fromQuestion = false; }
    }

    /** Ultima domanda fatta per un'azione senza oggetto (per non contarla come "non capito"). */
    public static volatile boolean lastWasQuestion;
    /**
     * 1.0.0-beta.13: la cosa su cui si e' appena fatta una domanda ("Vuoi aprire o chiudere il finestrino?"), cosi' la
     * risposta "apri" va al finestrino. Prima la domanda non lasciava niente nel contesto e contava come "non capito".
     */
    public static volatile String questionTarget;

    /** Interpreta con la memoria della conversazione: prima da sola, poi completando la frase col contesto. */
    public VoiceCommand parse(String raw, Context ctx) {
        lastWasQuestion = false;
        questionTarget = null;
        VoiceCommand v = parse(raw);
        // 1.0.0-beta.13: "chiudi" da solo chiude la conversazione, ma come risposta a "Vuoi aprire o chiudere il
        // finestrino?" vuol dire chiudere il finestrino (prima l'assistente salutava e non chiudeva niente)
        if (v.kind == VoiceCommand.Kind.END && ctx != null && raw != null && ctx.fromQuestion && ctx.target != null
                && ctx.fresh() && matches(normalize(raw), "^(chiudi|chiudilo|chiudila|chiudere)$")) {
            VoiceCommand c = parse("chiudi " + ctx.target);
            if (c.kind != VoiceCommand.Kind.UNKNOWN) { lastConcept = "chiudi " + ctx.target + " (risposta alla domanda)"; return c; }
        }
        if (v.kind != VoiceCommand.Kind.UNKNOWN || ctx == null || raw == null) return v;
        String t = polite(normalize(applySynonyms(raw)));
        if (t.isEmpty() || t.split("\\s+").length > 10) return v;
        Concepts.Parts p = Concepts.parts(t);
        boolean fresh = ctx.fresh();
        // 1) risposta a "Cosa vuoi chiudere?": c'e' la cosa ma non l'azione
        if (fresh && ctx.pendingOp != null && p.ops.isEmpty() && !p.targets.isEmpty()) {
            String verb = Concepts.verbOf(ctx.pendingOp);
            VoiceCommand c = verb == null ? null : parse(verb + " " + t);
            if (c != null && c.kind != VoiceCommand.Kind.UNKNOWN) { lastConcept = verb + " " + t + " (risposta alla domanda)"; return c; }
        }
        // 2) c'e' l'azione ma non la cosa: si usa l'ultima cosa comandata ("adesso puoi chiudere" → il finestrino)
        if (!p.ops.isEmpty()) {
            String op = p.ops.get(0);
            if (fresh && ctx.target != null) {
                String verb = Concepts.verbOf(op);
                String phrase = (verb != null ? verb : t) + " " + ctx.target;
                String viaConcept = Concepts.understand(normalize(phrase));   // "prossima radio" → "prossima stazione"
                if (viaConcept != null) phrase = viaConcept;
                VoiceCommand c = parse(phrase);
                if (c.kind != VoiceCommand.Kind.UNKNOWN) { lastConcept = phrase + " (dalla conversazione)"; return c; }
            }
            String q = Concepts.question(op);
            if (q != null && p.targets.isEmpty()) {
                lastWasQuestion = true;
                ctx.pendingOp = op;
                ctx.ms = System.currentTimeMillis();
                return VoiceCommand.unknown(q);
            }
        }
        return v;
    }

    /** Domanda su una cosa precisa: la cosa resta nel contesto per la risposta (1.0.0-beta.13). */
    private static VoiceCommand question(String target, String q) {
        lastWasQuestion = true;
        questionTarget = target;
        return VoiceCommand.unknown(q);
    }

    /** Cosa e' stato comandato, da ricordare per la frase dopo (null se niente da ricordare). */
    public static String contextOf(VoiceCommand c) {
        if (c == null) return null;
        if (c.kind == VoiceCommand.Kind.LOCAL && c.op != null) {
            switch (c.op) {
                case "seat.left": return "sedile";
                case "seat.right": return "sedile del passeggero";
                case "seat.both": return "sedili";
                case "wheel": return "volante";
                case "fog.front": return "fendinebbia";
                case "fog.rear": return "retronebbia";
                case "recirc": return "ricircolo";
                case "radio.freq": case "radio.name": case "radio.fav": case "radio.fav.next": case "radio.fav.prev": return "radio";
                case "media.next": case "media.prev": case "media.toggle": case "media.pause": return "musica";
                case "auto": return "clima";
                default: return null;
            }
        }
        if ((c.kind == VoiceCommand.Kind.ACTION || c.kind == VoiceCommand.Kind.QUERY) && c.intent != null && c.intent.getAction() != null) {
            String a = c.intent.getAction().replace(A, "");
            if (a.startsWith("window.sub")) return "finestrino del passeggero";
            if (a.startsWith("window.")) return "finestrino";
            if (a.startsWith("skylight")) return "tetto";
            if (a.startsWith("ac.temp") || a.equals("get.ac.cur.temp")) return "temperatura";
            if (a.startsWith("fan.") || a.startsWith("ac.wind")) return "ventola";
            if (a.startsWith("ac.") || a.startsWith("mode.blow")) return "clima";
            if (a.startsWith("defrost")) return "sbrinamento";
            if (a.startsWith("audio.")) return "volume";
            if (a.startsWith("screen.")) return "schermo";
            if (a.startsWith("music.")) return "musica";
            if (a.startsWith("radio.")) return "radio";
        }
        return null;
    }

    public VoiceCommand parse(String raw) {
        lastConcept = null;
        raw = applySynonyms(raw);
        String ex = exactCorrection(raw);
        if (ex != null) return parseRules(ex);
        VoiceCommand v = parseRules(raw);
        if (v.kind == VoiceCommand.Kind.UNKNOWN) {
            String fz = fuzzyCorrection(raw);
            if (fz != null) return parseRules(fz);
            // secondo livello: cosa + cosa fare, con sinonimi (vedi Concepts)
            String t = polite(normalize(raw));
            if (!t.isEmpty() && t.split("\\s+").length <= 10) {
                String c = Concepts.understand(t);
                if (c != null) {
                    VoiceCommand vc = parseRules(c);
                    if (vc.kind != VoiceCommand.Kind.UNKNOWN) { lastConcept = c; return vc; }
                }
            }
        }
        return v;
    }

    /** Frase canonica usata dal secondo livello nell'ultima interpretazione (per il log), oppure null. */
    public static volatile String lastConcept;

    // ---------------------------------------------------------------- sinonimi scelti da te

    private static volatile java.util.Map<String, String> userSynonyms = new java.util.LinkedHashMap<>();

    /** Sinonimi aggiunti dall'utente (impostazioni o "quando dico X intendo Y"): parola/frase → parola/frase. */
    public static void setUserSynonyms(java.util.Map<String, String> m) {
        userSynonyms = m == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(m);
    }

    /** Sostituisce i sinonimi dell'utente (parole intere, senza badare a maiuscole e accenti). */
    static String applySynonyms(String raw) {
        java.util.Map<String, String> m = userSynonyms;
        if (raw == null || m.isEmpty()) return raw;
        String t = " " + normalizeForMatch(raw) + " ";
        boolean changed = false;
        for (java.util.Map.Entry<String, String> e : m.entrySet()) {
            String k = " " + e.getKey() + " ";
            if (t.contains(k)) { t = t.replace(k, " " + e.getValue() + " "); changed = true; }
        }
        return changed ? t.trim() : raw;
    }

    private VoiceCommand parseRules(String raw) {
        if (raw == null) return VoiceCommand.unknown("Non ho capito.");
        String t = normalize(raw);
        if (t.isEmpty()) return VoiceCommand.unknown("Non ho capito.");
        // Vosk restituisce i numeri in lettere ("ventuno gradi", "cento uno punto cinque"):
        // n e' la stessa frase con i numeri convertiti in cifre, usata solo per estrarre i valori.
        // ---- 1.0.0-beta.8: "ciao alice", "chiamo alice", "ma alice": forse una chiamata (prima delle frasi
        // colloquiali, che tolgono il "ciao" iniziale). Il servizio cerca il nome in
        // rubrica e, se c'e', chiede "Vuoi chiamare Alice?"; se non c'e' la frase resta non capita.
        Matcher maybe = Pattern.compile("^" + CALL_LIKE + "\\s+([a-z' ]{2,30})$").matcher(dropFillers(t));
        if (maybe.find() && !matches(maybe.group(1), "^(a|al|alla|il|la|lo|le|i|gli|mg|emmegi|emme gi|tutti|come|che|ciao|grazie|ok|si|no|dai|va|bene|cosa|dove|quando|perche|scusa|e|non|sono|sei|ho|hai|perse|persa|ricevute|fatte|effettuate|recenti|in arrivo)\\b")
                && maybe.group(1).trim().split("\\s+").length <= 3) {
            return VoiceCommand.local("call.maybe", cap(maybe.group(1).trim()), null);
        }

        // ---- 1.0.0-beta.11: comandi non capiti nei log del 10-17/11 ----
        t = t.replaceAll("^a bassa\\b", "abbassa").replaceAll("^al za\\b", "alza");          // "a bassa finestrino lato guida"

        // ---- 1.0.0-beta.13: comandi non capiti nei log del 18-26/11 ----
        // "avere il finestrino destro", "mg avere il finestrino": Vosk sente "avere" al posto di "apri"
        t = t.replaceAll("^((mg|emmegi|emme gi) )?avere ((il |i |la |le )?(finestrin|vetr))", "apri $3");
        t = t.replaceAll("\\bpasseggino\\b", "passeggero");                                   // "chiudi finestrino passeggino"
        if (matches(t, "^(il )?volume$")) return question("volume", "Vuoi alzare o abbassare il volume?");

        // ---- 1.0.0-beta.15: dalle statistiche dei "non capito" del 27/11-06/12 (parole chiave, non frasi intere) ----
        // parole sentite male all'inizio: "arrendi" (accendi), "sbriga" (sbrina); "vetro anteriore" = parabrezza
        t = t.replaceAll("^arrendi\\b", "accendi").replaceAll("^sbriga\\b", "sbrina");
        t = t.replaceAll("\\bvetro anteriore\\b", "parabrezza").replaceAll("\\bvetro posteriore\\b", "lunotto");
        // una parolina in piu' davanti al verbo ("di alza il volume", "a apri il finestrino", "e spegni il clima")
        t = t.replaceAll("^(di|a|e|eh|ehm|ah|allora|dai) (?=(alza|abbassa|apri|chiudi|accendi|spegni|metti|aumenta|diminuisci)\\b)", "");
        // la cosa senza l'azione: domanda di chiarimento, la risposta ("apri", "accendi"...) va a quella cosa
        if (matches(t, "^(le |i )?(finestre|finestrini|tutti i finestrini|tutte le finestre)$"))
            return question("finestrini", "Vuoi aprire o chiudere le finestre?");
        if (matches(t, "^(la )?finestra$")) return question("finestrino", "Vuoi aprire o chiudere il finestrino?");
        if (matches(t, "^(il )?(clima|climatizzatore|condizionatore|aria condizionata)$"))
            return question("clima", "Vuoi accendere o spegnere il clima?");
        if (matches(t, "^(il )?(sedile|riscaldamento (del )?sedile|sedile riscaldato)( (del )?guidatore)?$"))
            return question("sedile", "Vuoi accendere o spegnere il sedile riscaldato?");
        if (matches(t, "^(il )?(sedile|riscaldamento (del )?sedile|sedile riscaldato) (del )?passeggero$"))
            return question("sedile del passeggero", "Vuoi accendere o spegnere il sedile riscaldato del passeggero?");
        if (matches(t, "^(il )?(volante|volante riscaldato|riscaldamento (del )?volante)$"))
            return question("volante", "Vuoi accendere o spegnere il volante riscaldato?");
        if (matches(t, "^(la )?(ventola|ventilazione|velocita' (della )?ventola)$"))
            return question("ventola", "Vuoi alzare o abbassare la ventola?");
        if (matches(t, "^(la )?temperatura$")) return question("temperatura", "Vuoi alzare o abbassare la temperatura?");
        if (matches(t, "\\bmodalita'? (di )?guida\\b|\\b(modalita'?|guida) (eco|sport|normale|comfort|confort)\\b"))
            return VoiceCommand.smalltalk("La modalità di guida si cambia dal menu dell'auto: io non posso farlo.");
        if (matches(t, "^((oh|ah|a|che|uh|mamma mia)\\s+)*(freddo|caldo)$"))                     // "freddo", "oh oh freddo"
            t = "ho " + t.replaceAll("^.*\\b(freddo|caldo)$", "$1");
        if (matches(t, "^(che ore sono|che ora e'|che ora è|che ora sono|mi dici l'ora|dimmi l'ora|sai che ore sono)$")) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            int h = cal.get(java.util.Calendar.HOUR_OF_DAY), m = cal.get(java.util.Calendar.MINUTE);
            String hs = String.valueOf(h), ms = String.valueOf(m);
            String r = h == 1 ? (m == 0 ? "È l'una in punto." : "È l'una e " + ms + ".")
                    : h == 0 ? (m == 0 ? "È mezzanotte." : "È mezzanotte e " + ms + ".")
                    : (m == 0 ? "Sono le " + hs + " in punto." : "Sono le " + hs + " e " + ms + ".");
            return VoiceCommand.smalltalk(r);
        }
        if (matches(t, "\\b(cambia(re)?|un'altra|altra|diversa) (la )?voce\\b|\\bvoce (di |maschile|da uomo)|\\b(sara|nicola|riccardo)\\b.*\\bvoce|\\bvoce\\b.*\\b(sara|nicola|riccardo)\\b"))
            return VoiceCommand.smalltalk("Per ora c'è una sola voce, Serena.");

        // frasi colloquiali ("fa un freddo cane", "la musica è troppo alta"): prima di tutto, anche della negazione
        String col = Colloquial.rewrite(t);
        if (col != null) { t = normalize(col); lastConcept = col + " (frase colloquiale)"; }
        String n = ItNumbers.numerize(t);

        // ---- fine conversazione ("grazie", "basta", "niente"): risponde e chiude ----
        String bare = t.replaceAll("^(ok|okay|va bene|allora|no|si'|perfetto)\\s+", "").trim();
        if (t.split("\\s+").length <= 4 && matches(bare,
                "^(grazie( mille| tante)?|basta( cosi')?( grazie)?|grazie basta|niente( altro)?|nient' ?altro|nulla|chiudi|esci|fine|stop|a posto( cosi')?|cosi' va bene|va bene cosi'|ciao ciao|arrivederci|addio|a dopo|ho finito)$")) {
            return VoiceCommand.end(matches(t, "grazie") ? "Di nulla!" : "A dopo.");
        }
        if (matches(t, "^(no|nient'?altro|niente)$")) return VoiceCommand.end("A dopo.");
        // "va benissimo così, mi piace tanto", "perfetto così": un commento finale, non un comando (log 22/10)
        if (t.split("\\s+").length <= 8 && (matches(t, "\\b(va (bene|benissimo)|perfetto|ottimo|benissimo|a posto) cosi'")
                || matches(t, "^(g |e |ok )?(perfetto|ottimo|benissimo|bravo|brava|mi piace( tanto| molto)?)( grazie)?$"))) {
            return VoiceCommand.end(matches(t, "grazie") ? "Di nulla!" : "Bene! A dopo.");
        }

        // ---- "quando dico X intendo Y": sinonimo a voce ----
        Matcher syn = Pattern.compile("^(?:quando|se) (?:dico|ti dico) (.{2,40}?) (?:intendo|voglio dire|vuol dire|significa) (.{2,60})$").matcher(t);
        if (syn.find()) return VoiceCommand.local("syn.add", syn.group(1).trim() + "|" + syn.group(2).trim(), null);

        // ---- "hai capito male": si dimentica l'ultima cosa imparata in automatico in questa sessione ----
        if (matches(t, "(sbagliato|hai capito male|non (e'|era) quello|non volevo (dire )?quello|ho detto un'altra cosa)")) {
            return VoiceCommand.local("learn.undo", null, "Scusa, ho capito male. Ripeti pure.");
        }

        // ---- negazioni: "non accendere il clima", "non ti ho detto di alzare..." -> non si esegue nulla ----
        if (matches(t, "\\bnon\\b") && !matches(t, "^(che|quanta|quanti|a che)\\b")) {
            return VoiceCommand.smalltalk("Va bene, non faccio niente.");
        }

        // ---- 1.0.0-beta.8: navigazione ("naviga verso...", "portami a...", "navigazione verso la bottega...") ----
        Matcher nav = Pattern.compile("^(?:(?:ehi |ciao )?(?:mg |emmegi )?)?(?:avvia (?:la )?)?(?:naviga(?:zione|tore)?|portami|guidami|"
                + "imposta (?:la )?(?:navigazione|destinazione)|calcola (?:il )?percorso)\\s+(?:verso|fino a|presso|alla|allo|alle|al|ai|a|in|da|per)?\\s*(.{2,80})$").matcher(t);
        if (nav.find()) {
            String dest = dropFillers(nav.group(1).replaceAll("^(il |lo |la |l'|i |gli |le )", "").trim());
            if (!dest.isEmpty() && !matches(dest, "^(casa|a casa)$|^(spegni|chiudi|annulla|stop)")) return VoiceCommand.local("nav", dest, null);
        }

        // ---- frasi lunghe: di solito e' una conversazione in auto, non un comando ----
        if (t.split("\\s+").length > 10 && !matches(t, "\\b(chiama|telefona|componi)\\b")) {
            return VoiceCommand.unknown("Era una frase lunga: dimmi solo il comando, per esempio: accendi il clima.");
        }

        // forme di cortesia e infiniti ("mi puoi accendere il clima" -> "accendi il clima")
        t = polite(t);
        n = ItNumbers.numerize(t);

        // ---- convenevoli ----
        if (matches(t, "\\b(ciao|salve|ehi mg|ehi emme gi|buongiorno|buonasera)\\b")
                && t.split("\\s+").length <= 3) {
            return VoiceCommand.smalltalk("Ciao! Dimmi pure.");
        }
        if (matches(t, "\\b(grazie)\\b")) return VoiceCommand.end("Di nulla!");
        if (matches(t, "come (stai|va)")) return VoiceCommand.smalltalk("Tutto bene, pronta a guidare con te.");

        // ================= LETTURE (get.*) =================
        if (matches(t, "(autonomia|quanti km|quanta strada|chilometri.*(riman|rest|mi rest)|quanto posso|quanti chilometri)")) {
            return VoiceCommand.query(act("get.mileage"), E + "mileage.num", Integer.class,
                    "Hai circa %s chilometri di autonomia.");
        }
        if (matches(t, "(mostra|apri|vedi).*(batteria|ricarica)") || matches(t, "stato (della )?(batteria|ricarica)"))
            return VoiceCommand.action(act("turn.battery_view"), "Ecco lo stato della batteria.");
        if (matches(t, "(batteria|carica|percentuale)") && !matches(t, "\\b(apri|mostra)\\b")) {
            return VoiceCommand.query(act("get.battery.percentage"), E + "battery_percentage", Integer.class,
                    "La batteria e' al %s per cento.");
        }
        if (matches(t, "(temperatura.*(interna|abitacolo)|che temperatura)")) {
            Intent i = act("get.ac.cur.temp"); i.putExtra(E + "drive_type", 0);
            // il firmware restituisce un int in decimi di grado (210 = 21,0)
            return VoiceCommand.query(i, E + "cur_temp", Float.class, "La temperatura impostata e' %s gradi.");
        }

        // ================= CLIMA =================
        // temperatura al massimo / minimo
        if (matches(t, "(temperatura|caldo|clima).*(massim|al max)") || matches(t, "(massimo|tutto il) caldo")) {
            Intent i = act("ac.temp.set.to.max"); i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Temperatura al massimo.");
        }
        if (matches(t, "(temperatura|clima).*(minim|al min)") || matches(t, "(massimo|tutto il) freddo")) {
            Intent i = act("ac.temp.set.to.min"); i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Temperatura al minimo.");
        }
        // flusso dell'aria (diffusione): viso, piedi, parabrezza e combinazioni
        if (matches(t, "(aria|flusso|diffusione|soffia|bocchette)") && matches(t, "(viso|faccia|piedi|parabrezza|automatic)")) {
            boolean face = matches(t, "(viso|faccia)"), foot = matches(t, "piedi"), win = matches(t, "parabrezza");
            String a; String r;
            if (matches(t, "automatic")) { a = "mode.blow.auto"; r = "Flusso d'aria automatico."; }
            else if (face && foot) { a = "mode.blow.face.foot"; r = "Aria al viso e ai piedi."; }
            else if (foot && win) { a = "mode.blow.foot.window"; r = "Aria ai piedi e al parabrezza."; }
            else if (win) { a = "mode.blow.window"; r = "Aria al parabrezza."; }
            else if (foot) { a = "mode.blow.foot"; r = "Aria ai piedi."; }
            else { a = "mode.blow.face"; r = "Aria al viso."; }
            return VoiceCommand.action(act(a), r);
        }
        // temperatura a un valore preciso
        Integer temp = findTemperature(n);
        if (temp != null && matches(t, "(grad|temperatura|clima|caldo|fredd)")) {
            Intent i = act("ac.temp.set.to");
            i.putExtra(E + "ac_temp", String.valueOf(temp));
            i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Imposto " + temp + " gradi.");
        }
        if (matches(t, "^(ho|o|sto|sento|fa|c'e'|che|e') (troppo |molto |un po' di |un po' )?(freddo)$") || matches(t, "^(ho|sento) freddo\\b")) {
            Intent i = act("ac.temp.up"); i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Alzo un po' la temperatura.");
        }
        if (matches(t, "^(ho|o|sto|sento|fa|c'e'|che|e') (troppo |molto |un po' di |un po' )?(caldo)$") || matches(t, "^(ho|sento) caldo\\b") || matches(t, "^che caldo$")) {
            Intent i = act("ac.temp.down"); i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Abbasso un po' la temperatura.");
        }
        if (!t.contains("sedil") && !t.contains("volante") && matches(t, "(piu' caldo|alza.*temperatura|aumenta.*temperatura|scalda)")) {
            Intent i = act("ac.temp.up"); i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Alzo la temperatura.");
        }
        if (matches(t, "(piu' fredd|abbassa.*temperatura|diminuisci.*temperatura|raffredda)")) {
            Intent i = act("ac.temp.down"); i.putExtra(E + "drive_type", 0);
            return VoiceCommand.action(i, "Abbasso la temperatura.");
        }
        if (matches(t, "(clima|climatizzatore|aria).*(automatic|auto\\b)") || matches(t, "automatico.*clima")) {
            boolean off = matches(t, "(spegni|disattiva|togli)");
            return VoiceCommand.local("auto", off ? "off" : "on", null);
        }
        if (matches(t, "(ricircolo|riciclo)")) {
            boolean off = matches(t, "(spegni|disattiva|togli)");
            return VoiceCommand.local("recirc", off ? "outside" : "inner", null);
        }
        if (matches(t, "aria (esterna|da fuori|dall'esterno)")) return VoiceCommand.local("recirc", "outside", null);
        // 1.0.0-beta.6 (log 29/10: "disattivare aria condizionata..." accendeva il clima, perche' "disattiva"
        // contiene "attiva"): le parole che spengono hanno la priorita' sul resto della frase
        if (matches(t, "\\b(spegni|disattiva|togli|ferma)\\b") && matches(t, "(clima|climatizzatore|\\baria\\b|condizionat)")) {
            return VoiceCommand.action(act("ac.close"), "Clima spento.");
        }
        if (matches(t, "\\b(accendi|attiva|avvia)\\b.*(clima|aria|condizionat)")
                || matches(t, "(clima|aria condizionat).*\\b(accendi|attiva|on)\\b")) {
            return VoiceCommand.action(act("ac.open"), "Clima acceso.");
        }
        if (matches(t, "(spegni|disattiva|ferma).*(clima|aria|condizionat)")
                || matches(t, "(clima|aria condizionat).*(spegni|off)")) {
            return VoiceCommand.action(act("ac.close"), "Clima spento.");
        }
        // ventola
        if (matches(t, "(ventola|ventilazione|\\baria\\b)") && !matches(t, "(temperatura|gradi|caldo)") && matches(t, "(massim|al max)"))
            return VoiceCommand.action(act("ac.wind.set.to.max"), "Ventola al massimo.");
        if (matches(t, "(ventola|ventilazione|\\baria\\b)") && !matches(t, "(temperatura|gradi|freddo)") && matches(t, "(minim|al min)"))
            return VoiceCommand.action(act("ac.wind.set.to.min"), "Ventola al minimo.");
        Integer fan = findLevel(n);
        if (fan != null && matches(t, "(ventola|ventilazione|aria)")) {
            Intent i = act("fan.level.set"); i.putExtra(E + "fan_level", fan);
            return VoiceCommand.action(i, "Ventola al livello " + fan + ".");
        }
        if (matches(t, "(alza|aumenta|piu').*(ventola|ventilazione|aria)")) {
            return VoiceCommand.action(act("fan.up"), "Aumento la ventola.");
        }
        if (matches(t, "(abbassa|riduci|meno).*(ventola|ventilazione|aria)")) {
            return VoiceCommand.action(act("fan.down"), "Riduco la ventola.");
        }
        // sbrinamento
        if (matches(t, "(sbrina|defrost|anti.?appann)")) {
            if (matches(t, "(spegni|disattiva|ferma|off)"))
                return VoiceCommand.action(act("defrost.close"), "Sbrinamento spento.");
            return VoiceCommand.action(act("defrost.open"), "Sbrinamento acceso.");
        }

        // ================= SEDILI RISCALDATI =================
        // (VrSpeechService non gestisce i sedili: si usa il servizio clima come il launcher)
        if (matches(t, "(sedile|sedili)") && matches(t, "(scald|riscald|caldo|spegni|disattiva|livello|massimo|minimo)")) {
            boolean off = matches(t, "(spegni|disattiva|ferma|off)");
            boolean passeggero = matches(t, "(passeggero|destr)");
            String arg = off ? "off" : "3";
            Matcher lv = Pattern.compile("\\b([1-3])\\b").matcher(n);
            if (!off && lv.find()) arg = lv.group(1);
            else if (!off && matches(t, "minimo")) arg = "1";
            if (matches(t, "(entrambi|tutti e due|sedili)") && !passeggero && !matches(t, "guidatore")) {
                return VoiceCommand.local("seat.both", arg, null);
            }
            return VoiceCommand.local(passeggero ? "seat.right" : "seat.left", arg, null);
        }
        if (matches(t, "volante")) {
            boolean off = matches(t, "(spegni|disattiva|ferma|off)");
            return VoiceCommand.local("wheel", off ? "off" : "on", null);
        }
        if (matches(t, "(retronebbia|fendinebbia posterior|nebbia dietro)")) {
            return VoiceCommand.local("fog.rear", matches(t, "(spegni|disattiva|off)") ? "off" : "on", null);
        }
        if (matches(t, "(fendinebbia|antinebbia|fari nebbia)")) {
            return VoiceCommand.local("fog.front", matches(t, "(spegni|disattiva|off)") ? "off" : "on", null);
        }

        // ================= FINESTRINI / TETTO =================
        if (matches(t, "(finestrin|vetr)")) {
            boolean close = matches(t, "\\b(chiud\\w*|alza|alzare|tira su|su)\\b");
            boolean open = matches(t, "\\b(apr\\w*|abbassa|abbassare|giu')\\b");
            // senza un verbo chiaro non si muove nulla: un finestrino aperto per errore e' peggio di una domanda
            if (close == open) return question(matches(t, "(passeggero|destr)") ? "finestrino del passeggero" : "finestrino",
                    "Vuoi aprire o chiudere il finestrino?");
            boolean sub = matches(t, "(passeggero|destr)");
            return VoiceCommand.action(act(sub ? (close ? "window.sub.close" : "window.sub.open")
                            : (close ? "window.main.close" : "window.main.open")),
                    (close ? "Chiudo il finestrino" : "Apro il finestrino") + (sub ? " del passeggero." : "."));
        }
        if (matches(t, "(tetto|tettuccio|skylight)")) {
            boolean close = matches(t, "(chiud|off)");
            if (!close && !matches(t, "\\bapr")) return VoiceCommand.unknown("Vuoi aprire o chiudere il tetto?");
            return VoiceCommand.action(act(close ? "skylight.close" : "skylight.open"),
                    close ? "Chiudo il tetto." : "Apro il tetto.");
        }

        // ================= AUDIO / VOLUME =================
        if (matches(t, "(muto|silenzia|zittisc)")) {
            boolean cancel = matches(t, "(togli|disattiva|riattiva|annulla)");
            return VoiceCommand.action(act(cancel ? "audio.mute.cancel" : "audio.mute"),
                    cancel ? "Tolgo il muto." : "Muto.");
        }
        if (matches(t, "volume.*(massimo|al max)")) return VoiceCommand.action(act("audio.volume.set.to.max"), "Volume al massimo.");
        if (matches(t, "volume.*(minimo|al min)")) return VoiceCommand.action(act("audio.volume.set.to.min"), "Volume al minimo.");
        if (matches(t, "(alza|aumenta|su).*(volume|audio)") || matches(t, "piu' (forte|alto)"))
            return VoiceCommand.action(act("audio.volume.up"), "Alzo il volume.");
        if (matches(t, "(abbassa|riduci|giu).*(volume|audio)") || matches(t, "piu' (piano|basso)"))
            return VoiceCommand.action(act("audio.volume.down"), "Abbasso il volume.");

        // ================= LUMINOSITA' =================
        if (matches(t, "(luminosit|schermo).*(massim|al max)")) return VoiceCommand.action(act("screen.brightness.set.to.max"), "Luminosita' al massimo.");
        if (matches(t, "(luminosit|schermo).*(minim|al min)")) return VoiceCommand.action(act("screen.brightness.set.to.min"), "Luminosita' al minimo.");
        if (matches(t, "(alza|aumenta|piu').*(luminosit|schermo)") && !matches(t, "(massim|minim)")) return VoiceCommand.action(act("screen.brightness.up"), "Aumento la luminosita'.");
        if (matches(t, "(abbassa|riduci|diminuisci|meno).*(luminosit|schermo)") && !matches(t, "(massim|minim)")) return VoiceCommand.action(act("screen.brightness.down"), "Riduco la luminosita'.");
        if (matches(t, "(luminosit|schermo).*(alza|aumenta|su|massim)")) return VoiceCommand.action(act("screen.brightness.up"), "Aumento la luminosita'.");
        if (matches(t, "(luminosit|schermo).*(abbassa|riduci|giu|minim)")) return VoiceCommand.action(act("screen.brightness.down"), "Riduco la luminosita'.");

        // ================= RADIO =================
        Double freq = findFrequency(n);
        // radio.play.specified/stop/next/prev in VrSpeechService partono solo alla chiusura dell'assistente
        // originale: si usa il servizio radio come il launcher
        if (freq != null && matches(t, "(radio|fm|frequenza|metti|sintonizz|stazione)")) {
            return VoiceCommand.local("radio.freq", String.valueOf(Math.round(freq * 1000)), null);
        }
        if (matches(t, "(\\bam\\b|onde medie)") && matches(t, "(metti|radio|passa|ascolta)")) {
            Intent i = act("radio.open"); i.putExtra(E + "radio_type", "radio_type.am"); i.putExtra(E + "voice_mode", "voice_mode.normal");
            return VoiceCommand.action(i, "Passo alla radio AM.");
        }
        // 1.0.0-beta.8 (log 5-7/11: "metti un'altra delle radio preferite" SALVAVA la stazione): si salva solo con
        // "salva"/"memorizza" o "aggiungi ai preferiti"; "un'altra preferita", "la prossima preferita" cambiano stazione
        boolean musicWord = matches(t, "(brano|canzone|traccia|pezzo|musica)");
        if (!musicWord && (matches(t, "\\b(salva|memorizza)\\b.*(stazione|radio|preferit)")
                || matches(t, "\\baggiungi\\b.*(preferit|stazione|radio)")))
            return VoiceCommand.action(act("radio.fav"), "Salvo la stazione nei preferiti.");
        if (matches(t, "(togli|rimuovi|elimina).*(stazione|radio).*preferit"))
            return VoiceCommand.action(act("radio.fav.cancel"), "Tolgo la stazione dai preferiti.");
        if (!musicWord && (matches(t, "(un'? ?altra|altra|prossima|successiva|seguente).*preferit")
                || matches(t, "preferit\\w* (dopo|successiv\\w*|seguente|prossim\\w*)")
                || matches(t, "^(cambia|passa).*preferit")))
            return VoiceCommand.local("radio.fav.next", null, null);
        if (!musicWord && matches(t, "preferit\\w* (precedente|prima)|(precedente|preferita prima).*preferit"))
            return VoiceCommand.local("radio.fav.prev", null, null);
        if (matches(t, "(stazion|radio).*preferit") || matches(t, "preferit.*(stazion|radio)"))
            return VoiceCommand.local("radio.fav", null, null);
        if (matches(t, "(prossima|successiva|avanti|cambia|altra).*stazione") || matches(t, "stazione (successiva|dopo)") || matches(t, "^cambia (la )?radio$"))
            return VoiceCommand.local("media.next", null, null);
        if (matches(t, "(stazione precedente|precedente stazione)")) return VoiceCommand.local("media.prev", null, null);
        if (matches(t, "\\bradio\\b")) {
            if (matches(t, "(spegni|ferma|off|stop)")) return VoiceCommand.local("media.pause", null, null);
            Matcher rn = Pattern.compile("(?:metti|ascolta|sintonizza|vai su|passa a)\\s+(?:la\\s+)?radio\\s+(.{2,30})$").matcher(t);
            if (rn.find()) return VoiceCommand.local("radio.name", rn.group(1).trim(), null);
            return VoiceCommand.action(act("radio.open"), "Accendo la radio.");
        }

        // ================= MUSICA =================
        if (matches(t, "(metti|suona|riproduci|ascolta).*(canzone|brano|musica di| di )")) {
            // "... di <artista>" -> dopo l'ultimo "di"; altrimenti dopo "canzone/brano"
            String q;
            Matcher mdi = Pattern.compile(".*\\bdi\\s+(.+)$").matcher(t);
            if (mdi.matches()) q = mdi.group(1).trim();
            else q = extractAfter(t, "(?:canzone|brano)\\s+");
            if (q != null && !q.isEmpty()) {
                // music.play.song / singer nel firmware non fanno nulla (nessuna ricerca, nessuna risposta)
                return VoiceCommand.smalltalk("Su questa radio non posso cercare un brano o un artista. "
                        + "Posso mettere la musica, andare avanti o indietro.");
            }
        }
        if (matches(t, "(metti|suona|riproduci|avvia|fai partire) (la |un po' di |della )?musica") || (matches(t, "\\bmusica\\b") && matches(t, "(play|avvia|parti)")))
            return VoiceCommand.action(act("music.play"), "Metto la musica.");
        if (matches(t, "(casuale|shuffle|a caso)")) return VoiceCommand.action(act("music.play.random"), "Riproduzione casuale.");
        if (matches(t, "ripeti") && matches(t, "(tutt|tutte|playlist|album)")) return VoiceCommand.action(act("music.play.cycle.all"), "Ripeto tutti i brani.");
        if (matches(t, "ripeti") && matches(t, "(brano|canzone|questa|traccia)")) return VoiceCommand.action(act("music.play.cycle.single"), "Ripeto questo brano.");
        if (matches(t, "(togli|rimuovi|elimina).*(brano|canzone).*preferit") || matches(t, "(togli|rimuovi).*preferit.*(brano|canzone)"))
            return VoiceCommand.action(act("music.fav.cancel"), "Tolgo il brano dai preferiti.");
        if (matches(t, "(aggiungi|salva|metti).*(brano|canzone|questa).*preferit") || matches(t, "mi piace (questa|questo)"))
            return VoiceCommand.action(act("music.fav"), "Aggiungo il brano ai preferiti.");
        if (matches(t, "(canzoni|brani|musica) preferit")) {
            Intent i = act("music.play.fav.list"); i.putExtra(E + "voice_mode", "voice_mode.normal");
            return VoiceCommand.action(i, "Metto i brani preferiti.");
        }
        if (matches(t, "(pausa|ferma la musica|stop musica)")) return VoiceCommand.action(act("music.pause"), "Metto in pausa.");
        if (matches(t, "(prossim|avanti|successiv).*(brano|canzone|traccia)") || matches(t, "(brano|canzone|traccia) (successiv|dopo|prossim)") || matches(t, "(salta|skip)"))
            return VoiceCommand.action(act("music.play.next"), "Prossimo brano.");
        if (matches(t, "(precedent|indietro).*(brano|canzone|traccia)") || matches(t, "(brano|canzone|traccia) precedent") || matches(t, "torna indietro"))
            return VoiceCommand.action(act("music.play.prev"), "Brano precedente.");

        // ================= TELEFONO =================
        if (matches(t, "(rispondi|accetta).*(chiamata|telefono)") || matches(t, "^rispondi$")
                || matches(t, "(riaggancia|chiudi.*chiamata|termina.*chiamata|rifiuta)"))
            return VoiceCommand.smalltalk("Rispondere e riagganciare a voce non è possibile su questa radio: usa il tasto del telefono al volante.");
        if (matches(t, "chiamat[ae] pers")) return VoiceCommand.action(act("phone.missed.call"), "Ecco le chiamate perse.");
        if (matches(t, "(richiama chi mi ha chiamato|chi mi ha chiamato|richiamalo|richiamala)"))
            return VoiceCommand.action(act("phone.call.back"), "Richiamo l'ultima chiamata ricevuta.");
        if (matches(t, "(mostra|apri|vedi).*(batteria|ricarica)") || matches(t, "stato (della )?(batteria|ricarica)"))
            return VoiceCommand.action(act("turn.battery_view"), "Ecco lo stato della batteria.");
        if (matches(t, "(richiama|ripeti.*chiamata)"))
            return VoiceCommand.action(act("phone.redial"), "Richiamo l'ultimo numero.");
        // 1.0.0-beta.8: il numero si ripete per conferma prima di chiamare (local "call.num"); le parole spurie
        // tra le cifre ("tre tre otto e poi uno due") si ignorano
        Matcher mCall = Pattern.compile("\\b(?:chiama|telefona a|telefona|componi)\\s+(.+)$").matcher(dropFillers(t));
        if (mCall.find()) {
            String rest = mCall.group(1).replaceAll("^(il |al )?(numero |num )?", "").trim();
            String person = rest.replaceAll("^(la |il |lo |l'|i |gli |le |a )", "").trim();
            String digits = spokenDigits(rest);
            if (digits.replace("+", "").length() >= 3 && digits.replace("+", "").length() * 2 >= rest.split("\\s+").length) {
                return VoiceCommand.local("call.num", digits, null);
            }
            if (person.matches("[a-z' ]{2,30}")) {
                String name = cap(person);
                // phone.call.name non e' gestito dal firmware: cerco il numero in rubrica e chiamo con Phone
                return VoiceCommand.local("call.name", name, "Chiamo " + name + ".");
            }
        }

        // ================= impostazioni =================
        if (matches(t, "(apri|mostra).*(impostazion|settaggi)"))
            return VoiceCommand.action(act("open.settings"), "Apro le impostazioni.");

        // "mettili toni preferite" = "metti le canzoni preferite" (addestramento 23/10): i preferiti non sono una stazione
        if (matches(t, "\\bpreferit") && !matches(t, "(stazion|radio)")) {
            Intent i = act("music.play.fav.list"); i.putExtra(E + "voice_mode", "voice_mode.normal");
            return VoiceCommand.action(i, "Metto i brani preferiti.");
        }
        Matcher st = Pattern.compile("^(?:metti|ascolta|sintonizza|vai su|passa a)\\s+(?:la\\s+)?(.{2,30})$").matcher(t);
        if (st.find()) return VoiceCommand.local("radio.name", st.group(1).trim(), null);

        return VoiceCommand.unknown("Non ho capito. Puoi ripetere?");
    }

    // ---------------------------------------------------------------- util

    /** Verbi di comando che il riconoscimento storpia spesso ("spegne", "spendi", "accenni", "alsa"). */
    private static final String[] VERBS = {"spegni", "accendi", "abbassa", "chiudi", "scalda", "togli", "riduci", "aumenta"};
    /** Parole vere da non toccare anche se somigliano a un verbo. */
    private static final java.util.Set<String> KEEP = new java.util.HashSet<>(java.util.Arrays.asList(
            "spegnere", "accendere", "abbassare", "chiudere", "scaldare", "togliere", "ridurre", "aumentare", "accenda",
            "spenta", "spento", "acceso", "accesa", "chiusa", "chiuso", "scalda", "aumento", "riduce", "abbassato", "spesa"));

    /** Porta al verbo giusto le parole molto simili (stessa iniziale, somiglianza >= 0,75, almeno 5 lettere). */
    static String fuzzyVerbs(String t) {
        String[] w = t.split(" ");
        StringBuilder sb = new StringBuilder();
        for (String x : w) {
            String y = x;
            if (x.length() >= 5 && !KEEP.contains(x)) {
                double best = 0.75;
                for (String v : VERBS) {
                    if (v.equals(x)) { best = 2; y = v; break; }
                    if (v.charAt(0) != x.charAt(0)) continue;   // "salta"/"caldo" non diventano "scalda"
                    double sc = similarity(x, v);
                    if (sc >= best) { best = sc; y = v; }
                }
            }
            if (sb.length() > 0) sb.append(' ');
            sb.append(y);
        }
        return sb.toString();
    }

    /** Toglie dall'inizio i resti della parola di attivazione ("emg", "mg", "emme gi"...): log 23/10. */
    public static String stripWake(String text) {
        if (text == null) return "";
        String t = text.toLowerCase(java.util.Locale.ROOT).trim();
        // 1.0.0-beta.11: anche "ciao e mg" (log SWI68 del 9/11: "Ciao MG" detto dopo il tasto) e le varianti "magi"
        t = t.replaceAll("^((ehi|hey|ei|e|ciao|hai)\\s+)?(e\\s+)?(emg|mg|meg|megi|magi|maggi|emegi|emmegi|emmeggi|emme gi|emme g|emme|m g|amg|gi)(?=\\s|$)\\s*", "");
        return t.trim();
    }

    /** 1.0.0-beta.11: la frase e' solo la parola di attivazione ("ciao e mg" detto dopo il tasto): si chiede il comando. */
    public static boolean onlyWake(String text) {
        if (text == null) return false;
        String t = text.toLowerCase(java.util.Locale.ROOT).trim();
        return !t.isEmpty() && stripWake(t).isEmpty() && !t.matches("^(ehi|hey|ei|e|ciao|hai)$");
    }

    /** Toglie le formule di cortesia iniziali e porta gli infiniti all'imperativo. */
    static String polite(String t) {
        String p = stripWake(t).isEmpty() ? t : stripWake(t);
        // "al volume" / "alla ventola" = "alza…" con la z persa (addestramento del 23/10)
        p = p.replaceAll("^(al|alla|all') ?(il |la )?(volume|ventola|temperatura|luminosita')\\b", "alza il $3");
        p = p.replaceAll("\\b(ri)?circolo\\b", "ricircolo");
        for (int k = 0; k < 3; k++) {
            String q = p.replaceAll("^(ok|okay|allora|senti|ascolta|ehi|ciao|per favore|per piacere|dai|facciamo che|fai che|"
                    + "mi puoi|mi potresti|puoi|potresti|riesci a|vorrei che|vorrei|voglio|me lo|me la|mi)\\s+", "");
            q = q.replaceAll("\\s+(per favore|per piacere|grazie)$", "");
            if (q.equals(p)) break;
            p = q;
        }
        // sinonimi fissi che le regole non conoscono (prima: "accendi il riscaldamento" alzava la temperatura)
        p = p.replaceAll("\\b(un po' di|un po di|un po'|un po|della|del) (musica|aria)\\b", "$2");
        p = p.replaceAll("\\b(riscaldamento|climatizzatore|condizionatore|aria condizionata|condizionata)\\b", "clima");
        p = p.replaceAll("\\b(disappannamento|antiappannamento|disappanna)\\b", "sbrinamento");
        p = p.replaceAll("\\b(seduta|seduto|poltrona)\\b", "sedile").replaceAll("\\bsterzo\\b", "volante");
        p = p.replaceAll("\\b(la )?(radio|musica) (piu' )?(alta|forte)\\b", "alza il volume");
        p = p.replaceAll("\\b(la )?(radio|musica) (piu' )?(bassa|piano)\\b", "abbassa il volume");
        p = p.replaceAll("\\bcambia (canzone|brano|pezzo|traccia)\\b", "prossima canzone");
        p = p.replaceAll("\\b(alza|aumenta) (la )?(musica|radio)\\b", "alza il volume");
        p = p.replaceAll("\\b(abbassa|riduci) (la )?(musica|radio)\\b", "abbassa il volume");
        p = p.replaceAll("\\barea\\b", "aria");
        // forme di cortesia del verbo: "mi alzi", "accenda", "mettimi", "accendimi" → imperativo (0.8.3)
        p = p.replaceAll("\\b(alz|abbass|scald|aument|attiv|disattiv|impost|lev|togl)(i|a)mi\\b", "$1$2");
        p = p.replaceAll("\\b(accend|spegn|apr|chiud|mett)imi\\b", "$1i");
        String[][] lei = {{"alzi", "alza"}, {"abbassi", "abbassa"}, {"scaldi", "scalda"}, {"aumenti", "aumenta"}, {"attivi", "attiva"},
                {"accenda", "accendi"}, {"spenga", "spegni"}, {"apra", "apri"}, {"chiuda", "chiudi"}, {"metta", "metti"}, {"tolga", "togli"}};
        for (String[] r : lei) p = p.replaceAll("^" + r[0] + "\\b", r[1]);
        p = fuzzyVerbs(p);
        String[][] inf = {{"accendere", "accendi"}, {"spegnere", "spegni"}, {"alzare", "alza"}, {"abbassare", "abbassa"},
                {"aprire", "apri"}, {"chiudere", "chiudi"}, {"mettere", "metti"}, {"scaldare", "scalda"},
                {"riscaldare", "scalda"}, {"aumentare", "aumenta"}, {"diminuire", "diminuisci"}, {"impostare", "imposta"},
                {"attivare", "attiva"}, {"disattivare", "disattiva"}, {"togliere", "togli"}, {"ridurre", "riduci"},
                {"chiamare", "chiama"}, {"riscalda", "scalda"}};
        // pronomi attaccati: "chiudilo", "chiuderlo", "accendila", "abbassalo" → il verbo (la cosa la da' il contesto)
        for (String[] r : inf) {
            p = p.replaceAll("\\b" + r[0].substring(0, r[0].length() - 1) + "(lo|la|li|le)\\b", r[1]);
            p = p.replaceAll("\\b" + r[1] + "(lo|la|li|le)\\b", r[1]);
        }
        for (String[] r : inf) p = p.replaceAll("\\b" + r[0] + "\\b", r[1]);
        p = p.replaceAll("^metti (il |l')?clima\\b", "accendi il clima");
        p = p.replaceAll("\\bmi\\s+(accendi|spegni|alza|abbassa|apri|chiudi|metti|scalda)\\b", "$1");
        return p.isEmpty() ? t : p;
    }

    /**
     * 1.0.0-beta.6 (log 29/10: "spegni il clima e chiudi finestrino" eseguiva solo il primo): divide la frase sulle
     * congiunzioni "e", "poi", "e poi", "dopo". Restituisce i pezzi (2 o 3) solo se ognuno e' un comando capito;
     * altrimenti null e la frase si interpreta intera (cosi' "aria al viso e ai piedi" resta un comando solo).
     */
    public java.util.List<VoiceCommand> parseCompound(String raw, java.util.List<String> partsOut) {
        if (raw == null) return null;
        String t = normalize(raw);
        if (!matches(t, " (e|ed|poi|e poi|dopo|e dopo) ")) return null;
        String[] parts = t.split(" (?:e poi|e dopo|poi|dopo|ed|e) ");
        if (parts.length < 2 || parts.length > 3) return null;
        java.util.List<VoiceCommand> out = new java.util.ArrayList<>();
        for (String p : parts) {
            p = p.trim();
            if (p.split("\\s+").length < 2) return null;   // "e ai piedi", "e poi" da soli non sono comandi
            VoiceCommand c = parse(p);
            if (c.kind != VoiceCommand.Kind.ACTION && c.kind != VoiceCommand.Kind.QUERY && c.kind != VoiceCommand.Kind.LOCAL) return null;
            // una domanda vale solo se e' una domanda vera ("alza il volume e la temperatura" non chiede la temperatura)
            if (c.kind == VoiceCommand.Kind.QUERY && !matches(p, "\\b(quant[aoie]|che|qual[ei]?|com'e'|dimmi|leggi)\\b")) return null;
            out.add(c);
            if (partsOut != null) partsOut.add(p);
        }
        return out;
    }

    private static boolean matches(String t, String regex) {
        return Pattern.compile(regex).matcher(t).find();
    }

    /** minuscolo, apostrofi normalizzati, accenti "é->e'" per i pattern. */
    static String normalize(String s) {
        String t = s.toLowerCase().trim();
        t = t.replace('’', '\'');                 // apostrofo tipografico
        t = t.replace("à", "a'").replace("è", "e'").replace("é", "e'")
             .replace("ì", "i'").replace("ò", "o'").replace("ù", "u'");
        t = t.replaceAll("[^a-z0-9'. ]", " ").replaceAll("\\s+", " ").trim();
        return t;
    }

    /** temperatura 16..30 da cifre o parole. */
    static Integer findTemperature(String t) {
        Matcher m = Pattern.compile("\\b(1[6-9]|2[0-9]|30)\\b").matcher(t);
        if (m.find()) return Integer.parseInt(m.group(1));
        return null;
    }

    /** livello 1..11 da cifre o parole (per la ventola). */
    static Integer findLevel(String t) {
        Matcher m = Pattern.compile("livello\\s+(\\d{1,2})").matcher(t);
        if (m.find()) return clamp(Integer.parseInt(m.group(1)), 1, 11);
        m = Pattern.compile("\\b(?:al|a|alla|su|velocita'?)\\s+(\\d{1,2})\\b").matcher(t);
        if (m.find()) return clamp(Integer.parseInt(m.group(1)), 1, 11);
        m = Pattern.compile("\\b([1-9]|1[01])\\b").matcher(t);
        if (m.find()) return Integer.parseInt(m.group(1));
        return null;
    }

    /** frequenza FM tipo "101.5" / "101 e 5" / " cento uno e cinque". */
    static Double findFrequency(String t) {
        Matcher m = Pattern.compile("\\b(\\d{2,3})[.,]?(\\d)?\\b").matcher(t);
        while (m.find()) {
            int whole = Integer.parseInt(m.group(1));
            if (whole >= 87 && whole <= 108) {
                double f = whole + (m.group(2) != null ? Integer.parseInt(m.group(2)) / 10.0 : 0);
                return f;
            }
        }
        return null;
    }

    private static String itFreq(double f) {
        return String.valueOf(f).replace('.', ' ').replace(" 0", "") + " megahertz";
    }

    private static String extractAfter(String t, String marker) {
        Matcher m = Pattern.compile(marker + "(.+)$").matcher(t);
        return m.find() ? m.group(1).trim() : null;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** Iniziali maiuscole (per nomi di contatto e titoli pronunciati). */
    private static String cap(String s) {
        String[] parts = s.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }
}
