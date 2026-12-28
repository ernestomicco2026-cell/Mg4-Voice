// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 1.0.0-beta.18 (issue #3): frasi inglesi per il riconoscimento guidato, come {@link CommandPhrases} per l'italiano.
 * Un secondo riconoscitore Vosk ascolta con la grammatica ristretta a queste frasi (+ [unk]); se il libero non viene
 * capito si prova il guidato, solo se ha almeno una parola "di contenuto" in comune con il libero (Vosk con una
 * grammatica tende a forzare qualunque rumore in una frase dell'elenco). Numeri in lettere (Vosk non conosce le
 * cifre). Ogni frase passa da {@link LangRules} come quelle dette liberamente.
 */
public final class CommandPhrasesEn {

    private CommandPhrasesEn() {}

    static final String[] UNITS = {"", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven"};
    static final String[] TEMPS = {"sixteen", "seventeen", "eighteen", "nineteen", "twenty", "twenty one", "twenty two",
            "twenty three", "twenty four", "twenty five", "twenty six", "twenty seven", "twenty eight", "twenty nine", "thirty"};

    private static final String[] FIXED = {
            "turn on the air conditioning", "turn off the air conditioning", "turn on the climate", "turn off the climate",
            "turn on the ac", "turn off the ac", "climate on", "climate off", "ac on", "ac off",
            "warmer", "cooler", "i'm cold", "i'm hot", "make it warmer", "make it cooler",
            "temperature to the max", "temperature to the minimum", "what's the temperature",
            "turn up the fan", "turn down the fan", "fan to the max", "fan to the minimum",
            "air to the face", "air to the feet", "air to the windscreen", "air to the face and feet",
            "defrost", "turn on the defrost", "turn off the defrost", "recirculation", "fresh air", "climate auto",
            "heat my seat", "heat the passenger seat", "turn off the seat heating", "heated steering wheel",
            "turn off the steering wheel", "turn on the fog lights", "turn off the fog lights",
            "turn up the volume", "turn down the volume", "volume to the max", "volume to the minimum", "mute",
            "increase the brightness", "decrease the brightness",
            "play the radio", "turn off the radio", "next station", "previous station", "my favourite station",
            "save this station", "play music", "pause", "next song", "previous song", "shuffle",
            "missed calls", "call back", "open the window", "close the window", "open the passenger window",
            "close the passenger window", "what's the range", "battery level", "show the battery", "open the settings",
            "take me home", "what time is it", "thank you", "yes", "no", "hey mg"};

    /** Tutte le frasi (temperature e livelli della ventola espansi in lettere). */
    public static List<String> all() {
        Set<String> s = new LinkedHashSet<>();
        for (String f : FIXED) s.add(f);
        for (String t : TEMPS) {
            s.add(t + " degrees");
            s.add("set " + t + " degrees");
            s.add("set the temperature to " + t);
            s.add("set the temperature to " + t + " degrees");
            s.add("temperature " + t);
        }
        for (int i = 1; i <= 11; i++) { s.add("fan to " + UNITS[i]); s.add("fan speed " + UNITS[i]); }
        for (int i = 1; i <= 3; i++) { s.add("seat to level " + UNITS[i]); s.add("passenger seat to level " + UNITS[i]); }
        return new ArrayList<>(s);
    }

    /** Grammatica JSON per Vosk: tutte le frasi più [unk]. */
    public static String grammarJson() {
        StringBuilder g = new StringBuilder("[");
        for (String p : all()) g.append('"').append(p.replace("\"", "")).append("\",");
        g.append("\"[unk]\"]");
        return g.toString();
    }

    private static final Set<String> STOP = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "a", "an", "to", "on", "off", "my", "it", "is", "of", "and", "i'm", "what's", "turn", "set", "make", "please"));

    /**
     * Sceglie il testo da interpretare (inglese): il libero se {@link LangRules} + Nlu lo capiscono, altrimenti il
     * guidato se è capito e ha almeno una parola di contenuto in comune con il libero (o il libero è vuoto), oppure
     * se è una frase intera dell'elenco con quasi le stesse parole ({@link #exactAndClose}).
     * why = motivo della scelta (per il log, senza la frase).
     */
    public static String choose(Nlu nlu, String free, String guided, StringBuilder why) {
        String f = free == null ? "" : free.trim();
        String g = guided == null ? "" : guided.replace("[unk]", "").replaceAll("\\s+", " ").trim();
        if (understood(nlu, f) || chat(nlu, f)) return f;   // capito, oppure saluto/chiacchiera: vale il libero
        if (g.isEmpty() || g.equals(f) || !understood(nlu, g)) return f;
        if (!f.isEmpty() && !shareContent(f, g) && !exactAndClose(f, guided, g)) {
            why.append("guidato scartato (nessuna parola in comune)");
            return f;
        }
        why.append("libero non capito, uso il guidato");
        return g;
    }

    private static boolean understood(Nlu nlu, String en) {
        if (en.isEmpty()) return false;
        try {
            VoiceCommand c = nlu.parse(LangRules.toItalian(en, "en"));
            return c.kind != VoiceCommand.Kind.UNKNOWN && c.kind != VoiceCommand.Kind.SMALLTALK;
        } catch (Throwable e) {
            return false;
        }
    }

    private static volatile Set<String> ALL;

    /**
     * Il guidato e' una frase intera dell'elenco (senza [unk]), corta, e ha quasi lo stesso numero di parole del
     * libero (al massimo una di differenza): "the mood" / "bummer" → "warmer" (auto 3920b5d0, inizio parola tagliato).
     */
    public static boolean exactAndClose(String free, String guidedRaw, String g) {
        if (guidedRaw == null || guidedRaw.contains("[unk]")) return false;
        Set<String> a = ALL;
        if (a == null) ALL = a = new java.util.HashSet<>(all());
        if (!a.contains(g)) return false;
        int nf = free.split("\\s+").length, ng = g.split("\\s+").length;
        // solo frasi corte (al massimo 2 parole): una frase lunga non capita non diventa mai un comando a caso
        return nf <= 2 && ng <= 2 && Math.abs(nf - ng) <= 1;
    }

    private static boolean chat(Nlu nlu, String en) {
        if (en.isEmpty()) return false;
        try { return nlu.parse(LangRules.toItalian(en, "en")).kind == VoiceCommand.Kind.SMALLTALK; }
        catch (Throwable e) { return false; }
    }

    public static boolean shareContent(String a, String b) {
        Set<String> wa = new java.util.HashSet<>();
        for (String w : EnNumbers.numerize(a).split(" ")) if (!w.isEmpty() && !STOP.contains(w)) wa.add(w);
        for (String w : EnNumbers.numerize(b).split(" ")) if (wa.contains(w)) return true;
        return false;
    }
}
