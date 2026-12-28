// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Frasi colloquiali (0.8.3): come si parla davvero in macchina, senza il comando esplicito.
 *  "fa un freddo cane" → alza la temperatura, "la musica è troppo alta" → abbassa il volume,
 *  "questa canzone fa schifo" → prossima canzone, "il vetro è appannato" → sbrinamento, "lascia perdere" → fine...
 * Si applica sul testo normalizzato PRIMA delle altre regole (anche prima della negazione, perché frasi come
 * "non si sente niente" o "non mi piace questa canzone" non sono un "non fare").
 * Restituisce la frase canonica da interpretare, oppure null se la frase non è colloquiale.
 */
final class Colloquial {

    private Colloquial() {}

    private static final String PERSONA =
            "(?:a |di |della |del |per |alla |al )?(?:mia |mio |la |il )?(?:moglie|marito|ragazza|ragazzo|fidanzat[oa]|compagn[oa]|amic[oa]|"
            + "mamma|papa'|madre|padre|figli[oa]|nonn[oa]|suocer[oa])";

    /** {regola, frase canonica}: in ordine, vince la prima. */
    private static final String[][] RULES = {
        // ---- fine / annulla
        {"^(?:(?:no|niente|ok|allora) )?(?:lascia (?:stare|perdere)|lascia|fa niente|non fa niente|non importa|dimentica|annulla|"
                + "non serve( piu')?|niente niente|tutto a posto|ho cambiato idea)$", "basta"},
        // ---- volante / sedili ("ho le mani fredde", "ho il sedere freddo")
        {"\\b(mani|dita) (?:sono )?(fredde|gelate|congelate|ghiacciate)\\b|\\bvolante (?:e' )?(freddo|gelato|ghiacciato)\\b", "scalda il volante"},
        {"\\b(?:sedere|schiena|culo|sedile|chiappe) (?:e' )?(fredd[oa]|gelat[oa]|ghiacciat[oa])\\b|\\bfreddo (?:al|alla|sul|sulla) (?:sedere|schiena)\\b",
                "scalda il sedile"},
        // ---- temperatura detta come sensazione
        {"\\b(?:fa|c'e'|che|si muore di|sto morendo di|muoio di|ho|abbiamo|sento|si sente|troppo|un) (?:un |troppo |un gran |molto |tanto |proprio )?"
                + "(?:caldo|calduccio|afa)\\b|\\bsi (?:soffoca|schiatta|scoppia)\\b|\\bsto (?:sudando|bollendo|cuocendo)\\b|\\bsiamo in un forno\\b",
                "!abbassa la temperatura"},
        {"\\b(?:fa|c'e'|che|si muore di|sto morendo di|muoio di|ho|abbiamo|sento|si sente|un) (?:un |troppo |un gran |molto |tanto |proprio )?"
                + "(?:freddo|freddino|gelo)\\b|\\bsto (?:congelando|gelando|morendo di freddo)\\b|\\bsi (?:gela|congela)\\b|\\b(?:congelo|gelo)\\b",
                "!alza la temperatura"},
        // ---- vetri appannati
        {"\\b(?:vetr[oi]|parabrezza|cristall[oi]) (?:e' |sono |si e' |si sono )?(?:tutt[oi] )?appannat|\\bsi (?:e' |sono )?appannat|"
                + "\\bnon (?:vedo|si vede) (?:niente|nulla|un tubo)(?: (?:dal|dai|fuori) .*)?$", "accendi lo sbrinamento"},
        // ---- ventola
        {"\\b(?:l'aria|la ventola|il vento) (?:e' )?troppo (?:forte|alta|fort)|\\btroppa aria\\b|\\btroppo vento\\b|\\bmi (?:arriva|spara) troppa aria\\b",
                "abbassa la ventola"},
        {"\\b(?:aria|ventola) (?:piu' )?(?:forte|alta)\\b|\\b(?:poca aria|non (?:arriva|esce) (?:aria|niente))\\b|\\bpiu' aria\\b|\\bpiu' vento\\b",
                "alza la ventola"},
        // ---- volume
        {"\\b(?:musica|radio|volume|audio|canzone) (?:e' |sta )?(?:troppo|un po' troppo|molto) (?:alt[oa]|fort[ei])\\b|\\btroppo (?:alt[oa]|forte)\\b|"
                + "\\bmi (?:spacca|rompe) i timpani\\b|\\bche casino\\b", "abbassa il volume"},
        {"\\bnon (?:si )?sent(?:e|o) (?:niente|nulla|bene|un tubo|la musica|la radio)?\\b|\\b(?:musica|radio|volume) (?:e' |sta )?troppo (?:bass[oa]|piano)\\b",
                "!alza il volume"},
        {"^(?:stai |state )?(?:zitt[oaie]|silenzio|muto|muta|shh+|sst+|basta (?:musica|radio))(?: (?:un attimo|un secondo|un momento|per favore|adesso))?$",
                "metti in muto"},
        {"\\b(?:rimetti|riattiva|ridammi|torna) (?:l'audio|il volume|la musica|il suono|la voce)\\b|\\btogli (?:il )?muto\\b", "togli il muto"},
        // ---- canzoni
        {"\\b(?:questa|sta|'sta) (?:canzone|musica|pezzo|brano|traccia) (?:fa schifo|non mi piace|e' (?:brutta|noiosa|orribile)|mi (?:annoia|stufa))\\b|"
                + "\\bnon mi piace (?:questa|sta) (?:canzone|musica|pezzo|brano)\\b|\\bcambia (?:canzone|brano|pezzo|traccia)\\b|\\bsalta (?:questa|la canzone|il brano)\\b|"
                + "\\b(?:un'altra|un altra) canzone\\b", "prossima canzone"},
        {"\\b(?:rimetti|torna a|torna alla|metti|ripeti) (?:la |il )?(?:canzone|brano|pezzo|traccia) (?:di prima|precedente)\\b|\\bquella di prima\\b|"
                + "\\btorna indietro\\b", "canzone precedente"},
        // ---- batteria e autonomia
        {"\\bce la (?:faccio|facciamo|fa) (?:ad|a) arrivare\\b|\\b(?:arrivo|arriviamo) (?:a casa|a destinazione)\\b|\\bquanta strada (?:posso|riesco|faccio)\\b|"
                + "\\bquanto (?:posso|riesco a) (?:andare|fare)\\b", "autonomia"},
        {"\\b(?:sono|siamo) (?:quasi )?scaric[hoia]\\b|\\ba quanto (?:sta|e'|siamo con) (?:la )?(?:batteria|carica)\\b|\\bquanto (?:ho|abbiamo) di (?:batteria|carica)\\b|"
                + "\\b(?:devo|dobbiamo) (?:ricaricare|caricare)\\b", "quanta batteria ho"},
        {"\\b(?:fammi|fa|fai|mi fai) vedere (?:lo stato (?:della |di )?)?(?:la )?(?:batteria|ricarica)\\b", "mostra la batteria"},
        // ---- schermo
        {"\\bschermo (?:e' )?(?:troppo )?(?:luminoso|chiaro|forte|accecante)\\b|\\b(?:mi )?(?:abbaglia|acceca)\\b", "abbassa la luminosita'"},
        {"\\bschermo (?:e' )?(?:troppo )?(?:scuro|buio)\\b|\\bnon (?:vedo|si vede) (?:bene )?lo schermo\\b", "alza la luminosita'"},
    };

    /** "!" davanti alla frase canonica: la regola vale solo se nella frase non c'e' gia' un comando esplicito. */
    private static final Pattern EXPLICIT = Pattern.compile(
            "\\b(alza|abbassa|metti|accendi|spegni|scalda|apri|chiudi|aumenta|diminuisci|massimo|minimo|sedile|volante|gradi|imposta)\\b");

    /** Coda esplicativa dopo un comando: "... che non si sente", "... perche' fa freddo", "... che e' troppo alta". */
    private static final Pattern TAIL = Pattern.compile(
            "\\s+(?:che|perche'|tanto|visto che|dato che) (?:non |e' |c'e' |fa |entra |questa |sta |mi |si |ho |sono |abbiamo ).*$");

    private static final Pattern[] COMPILED = new Pattern[RULES.length];
    static {
        for (int i = 0; i < RULES.length; i++) COMPILED[i] = Pattern.compile(RULES[i][0]);
    }

    /** Frase canonica o null. t = testo gia' normalizzato (Nlu.normalize). */
    static String rewrite(String t) {
        if (t == null || t.isEmpty()) return null;
        String base = Nlu.stripWake(t);
        String s = verbs(base);
        for (int i = 0; i < RULES.length; i++) {
            if (!COMPILED[i].matcher(s).find()) continue;
            String out = RULES[i][1];
            if (out.startsWith("!")) {
                if (EXPLICIT.matcher(s).find()) continue;
                out = out.substring(1);
            }
            return out;
        }
        // "alza la musica che non si sente", "chiudi il finestrino che entra freddo": il comando c'e' gia', la coda e' solo il motivo
        Matcher tail = TAIL.matcher(s);
        if (tail.find() && EXPLICIT.matcher(s.substring(0, tail.start())).find()) return s.substring(0, tail.start()).trim();
        String p = persons(s);
        return p.equals(base) ? null : p;
    }

    /** Forme del verbo come si dicono ("mi alzi", "mettimi", "puoi mettere") → imperativo, solo per il confronto. */
    private static String verbs(String s) {
        s = s.replaceAll("^(?:(?:ok|allora|senti|dai|ehi|ciao|per favore|scusa) )+", "");
        s = s.replaceAll("\\b(?:telefona|fai una telefonata|fai una chiamata|squilla|chiamami|chiamare) (?:a |al |alla |all')?", "chiama ");
        return s;
    }

    /** "il sedile di mia moglie", "il finestrino della mia ragazza", "di fianco" → del passeggero. */
    private static String persons(String s) {
        if (!s.matches(".*\\b(sedile|sedili|finestrino|finestrini|sedia)\\b.*")) return s;
        return s.replaceAll("\\b(sedile|finestrino) (?:anche )?" + PERSONA + "\\b", "$1 del passeggero")
                .replaceAll("\\b(sedile|finestrino) (?:anche )?(?:di fianco|accanto|a fianco|a destra|dell'altro|dall'altra parte|di la')\\b", "$1 del passeggero")
                .replaceAll("\\b(?:anche )?(?:il )?(sedile|finestrino) (?:anche )?(?:a |per )?(?:mia moglie|mio marito)", "il $1 del passeggero");
    }
}
