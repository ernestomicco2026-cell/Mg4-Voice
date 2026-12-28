// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.0.0-beta.10: niente dati personali nei log (regola del progetto).
 *
 * Nei log della beta.9 c'erano nomi della rubrica ("chiama ...", "Chiamo ...", "rubrica: ...") e numeri di telefono
 * interi (phone_contacts_num=..., "numero da confermare: ..."). Ogni riga passa da qui prima di essere scritta
 * (Diag.event, Diag.error, Diag.put) e il log completo ci ripassa prima dell'invio (anche il logcat).
 *
 *  1) dopo un verbo di chiamata (it, fr, pl) quello che segue diventa "<contatto>" fino alle virgolette;
 *  2) call.name(...) e i campi numero=... diventano "<contatto>" / "<numero>";
 *  3) 7 o più cifre di fila (anche "3 4 7, 1 2 3") e 5 o più cifre dette a parole diventano "<numero>";
 *  4) i nomi trovati in rubrica in questa sessione (hide) diventano "<contatto>" ovunque.
 *
 * Solo Java puro (niente Android): si prova sul computer con la prova delle frasi della build.
 * Attenzione Android: solo i flag 2 (CASE_INSENSITIVE) e 64 (UNICODE_CASE), niente \b o \w (vedi LangRules).
 */
public final class Privacy {

    private Privacy() {}

    public static final String CONTACT = "<contatto>";
    public static final String NUMBER = "<numero>";

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String NL = "(?<![\\p{L}\\p{N}_])";   // inizio parola
    private static final String NR = "(?![\\p{L}\\p{N}_])";    // fine parola

    /** Verbi di chiamata; quello che segue fino alle virgolette (o a "→", "·", parentesi) e' il contatto o il numero. */
    private static final Pattern CALL = Pattern.compile(NL + "("
            + "chiama(?:re|mi)?|chiamo|richiama(?:re)?|telefona(?:re)?|componi|fai il numero|"
            + "vuoi chiamare|"
            + "appelle(?:r|z)?|j'appelle|t[ée]l[ée]phone(?:r|z)?|compose(?:r|z)?|"
            + "zadzwo[ńn]|dzwo[ńn]|dzwoni[ęe]|wybierz|po[łl][ąa]cz"
            + ")" + NR + "(\\s+)([^\"“”«»„→·()\\[\\]\\n]+)", CI);
    private static final Pattern CALL_ARG = Pattern.compile("(call\\.(?:name|maybe|num) ?\\()[^)]*(\\))", CI);
    private static final Pattern NUM_FIELD = Pattern.compile(NL + "((?:phone_contacts_num|number|numero|phone_num)=)[^,}\\s)]+", CI);
    /**
     * Numero di telefono: da 7 a 15 cifre attaccate, oppure cifre singole separate da uno spazio o da ", " (come le
     * legge l'assistente: "3 4 7, 1 2 3"). Non: decimali ("12600,00"), "banda 4, 194064 kHz", indirizzi di memoria
     * dei crash (16 cifre), codici dopo @ o #.
     */
    private static final Pattern DIGITS = Pattern.compile("(?<![\\p{L}\\p{N}_.,:/@#=-])\\+?(?:\\d{7,15}|\\d(?:,? \\d){6,14})" + NR);
    private static final String DW = "(?:zero|uno|due|tre|quattro|cinque|sei|sette|otto|nove|"
            + "z[ée]ro|un|deux|trois|quatre|cinq|six|sept|huit|neuf|"
            + "jeden|dwa|trzy|cztery|pi[ęe][ćc]|sze[śs][ćc]|siedem|osiem|dziewi[ęe][ćc])";
    /** 5+ cifre dette a parole di fila ("tre quattro sette uno due"). */
    private static final Pattern DIGIT_WORDS = Pattern.compile(NL + DW + "(?:[ ,]+" + DW + "){4,}" + NR, CI);

    /** Parole che non si nascondono anche se fanno parte di un nome in rubrica (servono per leggere i log). */
    private static final Set<String> KEEP = new HashSet<>(java.util.Arrays.asList(
            "radio", "clima", "musica", "volume", "sedile", "volante", "aria", "chiama", "numero", "telefono",
            "casa", "auto", "app", "mg4", "voce", "voice", "ehi", "ciao", "emmegi", "hey"));

    private static final Set<String> HIDDEN = new HashSet<>();
    private static volatile Pattern hiddenRx;

    /** Nomi da non scrivere mai nei log (nomi della rubrica, nome detto in una chiamata). Solo in memoria. */
    public static void hide(String name) {
        if (name == null) return;
        boolean changed = false;
        synchronized (HIDDEN) {
            for (String w : name.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}']+")) {
                if (w.length() < 3 || KEEP.contains(w) || HIDDEN.size() > 300) continue;
                if (HIDDEN.add(w)) changed = true;
            }
            if (!changed) return;
            StringBuilder sb = new StringBuilder();
            for (String w : HIDDEN) sb.append(sb.length() > 0 ? "|" : "").append(Pattern.quote(w));
            hiddenRx = Pattern.compile(NL + "(?:" + sb + ")" + NR, CI);
        }
    }

    /**
     * 1.0.0-beta.11 (log 10-17/11: 40 "non capito", quasi tutti conversazione o radio scambiate per comandi): nel log
     * una frase detta resta solo se sembra un comando (al massimo 8 parole e almeno una parola da comando, it/fr/pl).
     * Altrimenti diventa "<frase di N parole>". Per i comandi capiti la riga [nlu] la tiene comunque.
     */
    public static String utterance(String t) {
        if (t == null) return null;
        String x = t.trim();
        if (x.isEmpty()) return t;
        int n = x.split("\\s+").length;
        if (n <= 8 && COMMAND_WORD.matcher(x).find()) return t;
        return "<frase di " + n + (n == 1 ? " parola>" : " parole>");
    }

    /**
     * 1.0.0-beta.20 (scelta di Ernesto del 14/12, auto b3ca8306: 43 "non capito" in inglese tutti nascosti): nelle
     * lingue in beta (en, fr, pl) una frase NON capita resta in chiaro se ha al massimo 5 parole, per poter correggere
     * le regole. Più lunga, o in italiano, segue {@link #utterance}. Nomi e numeri li toglie comunque {@link #clean}.
     */
    public static String unknownUtterance(String t, String lang) {
        if (t == null) return null;
        String x = t.trim();
        if (x.isEmpty()) return t;
        boolean beta = "en".equals(lang) || "fr".equals(lang) || "pl".equals(lang);
        if (beta && x.split("\\s+").length <= 5) return t;
        return utterance(t);
    }

    /** Parole (o loro inizio) tipiche dei comandi: se una frase non ne ha, nel log non si scrive. */
    private static final Pattern COMMAND_WORD = Pattern.compile(NL + "("
            // italiano
            + "clima|aria|cald|fredd|temperatur|grad|ventol|ventila|sbrin|parabrezz|lunott|sedil|volant|riscald|raffresc|"
            + "radio|stazion|canal|frequenz|musica|canzon|brano|traccia|volume|alza|abbass|accend|spegn|apri|chiudi|"
            + "finestr|vetr|tettuccio|area|ricicl|circol|fresc|autonom|esterna|viso|piedi|addio|chiama|telefon|numero|rubrica|navig|portami|mappa|destinazion|che ore|"
            + "batteri|autonomia|ricarica|luci|abbagliant|fari|preferit|successiv|precedent|"
            + "pausa|riprendi|ricircol|modalit|grazie|emmegi|s[iì]|"
            + "va bene|basta|stop|annulla|ripeti|aiuto|comandi|impostazion|voce|lingua|"
            + "uno|due|tre|quattro|cinque|sei|sette|otto|nove|dieci|venti|trenta|massim|minim|"
            // francese
            + "clim|chauff|froid|chaud|degr|si[eè]ge|volant|fen[eê]tre|vitre|appel|t[ée]l[ée]phon|naviga|carte|"
            + "musique|station|baisse|monte|allume|[ée]teins|ouvre|ferme|merci|oui|"
            // polacco
            + "klimat|ogrzew|ch[łl]od|ciep[łl]|stopn|fotel|kierownic|okno|szyb|zadzwo[ńn]|telefon|nawig|muzyk|"
            + "g[łl]o[śs]n|g[łl]o[śs]niej|ciszej|w[łl][ąa]cz|wy[łl][ąa]cz|otw[oó]rz|zamknij|dzi[ęe]kuj|tak"
            + ")", CI);

    /** La riga senza dati personali. */
    public static String clean(String s) {
        if (s == null || s.isEmpty()) return s;
        try {
            String r = s;
            r = CALL_ARG.matcher(r).replaceAll("$1" + CONTACT + "$2");
            r = NUM_FIELD.matcher(r).replaceAll("$1" + NUMBER);
            r = replaceCall(r);
            r = DIGITS.matcher(r).replaceAll(NUMBER);
            r = DIGIT_WORDS.matcher(r).replaceAll(NUMBER);
            Pattern h = hiddenRx;
            if (h != null) r = h.matcher(r).replaceAll(CONTACT);
            return r;
        } catch (Throwable e) {
            return s;   // mai bloccare il log per questo
        }
    }

    /** "chiama alice" → "chiama <contatto>"; "Chiamo il numero." resta com'e'; un numero gia' coperto resta "<numero>". */
    private static String replaceCall(String s) {
        Matcher m = CALL.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String rest = m.group(3);
            String keep = rest.trim();
            String repl;
            if (keep.isEmpty() || keep.equals(CONTACT) || keep.equals(NUMBER) || keep.startsWith("<")
                    || keep.toLowerCase(Locale.ROOT).matches("(il|un|al|le|lo|la)? ?numero\\.?|in rubrica.*|le num[ée]ro\\.?|numer\\.?"
                        + "|(l'|il |le |la |lo )?(ultim[oa]|dernier|derni[eè]re|ostatni[a-z]*).*")) {
                repl = m.group(0);
            } else if (DIGIT_WORDS.matcher(keep).matches() || DIGITS.matcher(keep).matches()) {
                repl = m.group(1) + m.group(2) + NUMBER;
            } else {
                String tail = rest.endsWith(".") || rest.endsWith("?") || rest.endsWith("!") ? rest.substring(rest.length() - 1) : "";
                // "non trovo X in rubrica" → si tiene "in rubrica"
                int rub = keep.toLowerCase(Locale.ROOT).indexOf(" in rubrica");
                if (rub > 0) tail = keep.substring(rub);
                else if (keep.toLowerCase(Locale.ROOT).endsWith(". quale?")) tail = ". Quale?";
                repl = m.group(1) + m.group(2) + CONTACT + tail;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
