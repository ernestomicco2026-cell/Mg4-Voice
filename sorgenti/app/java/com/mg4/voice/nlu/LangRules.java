// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.0.0-beta.8: comandi in francese e in polacco. 1.0.0-beta.15: anche in inglese (pacchetto inglese, issue #2).
 *
 * L'interprete (Nlu) conosce i comandi italiani; qui la frase francese o polacca si riscrive nel comando italiano
 * equivalente ("allume la clim" → "accendi il clima", "włącz klimę" → "accendi il clima"), poi l'interprete
 * italiano fa il resto (azioni, risposte, contesto). Ci sono anche i modi di dire di tutti i giorni
 * ("il fait un froid de canard", "ale zimno") e i numeri detti alla francese e alla polacca, trasformati in cifre.
 * Le regole sono in ordine: vince la prima che corrisponde. Una frase che non corrisponde a nessuna regola passa
 * com'e' (un comando gia' in italiano funziona lo stesso).
 *
 * Le frasi le ha scritte Claude: vanno controllate da un madrelingua (documento "frasi da controllare").
 */
public final class LangRules {

    private LangRules() {}

    private static final class Rule {
        final Pattern p;
        final String it;
        // Android non accetta Pattern.UNICODE_CHARACTER_CLASS (crash "Unsupported flags: 256" nella beta.8, 108):
        // \b e \w si riscrivono a mano con le classi Unicode, cosi' "ç", "ł", "ó" contano come lettere ovunque.
        Rule(String re, String it) { this.p = Pattern.compile(unicode(re), Pattern.UNICODE_CASE | Pattern.CASE_INSENSITIVE); this.it = it; }
    }

    private static final String W = "[\\p{L}\\p{N}_]";
    private static final String B = "(?:(?<=" + W + ")(?!" + W + ")|(?<!" + W + ")(?=" + W + "))";

    static String unicode(String re) {
        StringBuilder o = new StringBuilder(re.length() + 32);
        boolean inClass = false;
        for (int i = 0; i < re.length(); i++) {
            char c = re.charAt(i);
            if (c == '\\' && i + 1 < re.length()) {
                char n = re.charAt(++i);
                if (n == 'b' && !inClass) o.append(B);
                else if (n == 'w') o.append(inClass ? "\\p{L}\\p{N}_" : W);
                else o.append(c).append(n);
                continue;
            }
            if (c == '[' && !inClass) inClass = true;
            else if (c == ']' && inClass) inClass = false;
            o.append(c);
        }
        return o.toString();
    }

    private static final List<Rule> FR = new ArrayList<>();
    private static final List<Rule> PL = new ArrayList<>();
    private static final List<Rule> EN = new ArrayList<>();

    /** Ultima riscrittura (per il log): "frase originale → comando italiano", o null. */
    public static volatile String last;
    /** Destinazione della navigazione con le lettere originali (l'interprete italiano toglie "ó", "ł", "ç"...). */
    public static volatile String lastDestination;

    /** La frase riscritta in italiano; per l'italiano (o una lingua senza regole) resta com'e'. */
    public static String toItalian(String raw, String lang) {
        last = null;
        lastDestination = null;
        if (raw == null || lang == null) return raw;
        List<Rule> rules = "fr".equals(lang) ? FR : "pl".equals(lang) ? PL : "en".equals(lang) ? EN : null;
        if (rules == null) return raw;
        String t = clean(raw);
        t = "fr".equals(lang) ? FrNumbers.numerize(t) : "en".equals(lang) ? EnNumbers.numerize(t) : PlNumbers.numerize(t);
        t = stripPolite(t, lang);
        if (t.isEmpty()) return raw;
        for (Rule r : rules) {
            Matcher m = r.p.matcher(t);
            if (!m.find()) continue;
            String out = r.it;
            for (int g = 1; g <= m.groupCount() && g <= 9; g++) {
                String v = m.group(g);
                out = out.replace("$" + g, v == null ? "" : v.trim());
            }
            out = out.replaceAll("\\s+", " ").trim();
            if (out.startsWith("naviga verso ")) lastDestination = out.substring(13);
            last = raw + " → " + out;
            return out;
        }
        return t;
    }

    static String clean(String s) {
        String t = s.toLowerCase(Locale.ROOT).replace('’', '\'').replace('-', ' ');
        t = t.replaceAll("[^\\p{L}\\p{N}' .,]", " ").replaceAll("(?<=\\D)[.,]|[.,](?=\\D)|[.,]$", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    private static String stripPolite(String t, String lang) {
        String s = t;
        if ("fr".equals(lang)) {
            s = s.replaceAll("^((hé|hey|eh|salut|ok) )?(m g|mg|aime j'ai|ème gé)\\b ?", "");
            s = s.replaceAll("^(alors|bon|dis|dis moi|écoute|s'il te plaît|s'il vous plaît|stp|svp|est ce que tu peux|est ce que vous pouvez|"
                    + "tu peux|tu pourrais|peux tu|pourrais tu|vous pouvez|pouvez vous|je voudrais que tu|je veux que tu|j'aimerais que tu|"
                    + "il faut|faut) ", "");
            s = s.replaceAll(" (s'il te plaît|s'il vous plaît|stp|svp|merci|maintenant|tout de suite|vite)$", "");
        } else if ("en".equals(lang)) {
            s = s.replaceAll("^((hey|hi|hello|okay|ok) )?(m g|mg|angie|em gee|m gee)\\b ?", "");
            s = s.replaceAll("^(please|can you|could you|would you|will you|can you please|could you please|i want you to|"
                    + "i'd like you to|i would like you to|i need you to|just|now|so|okay so|ok so|right|alright|hey) ", "");
            s = s.replaceAll("^(please|can you|could you|would you|just) ", "");
            s = s.replaceAll(" (please|thanks|thank you|now|right now|for me)$", "");
        } else {
            s = s.replaceAll("^((hej|hey|cześć|ok) )?(m g|mg|angie|em gi|m gi)\\b ?", "");
            s = s.replaceAll("^(proszę|prosze|czy możesz|czy mozesz|możesz|mozesz|czy mógłbyś|czy mogłabyś|chcę żebyś|chciałbym żebyś|"
                    + "chciałabym żebyś|no to|dobra|słuchaj|a teraz) ", "");
            s = s.replaceAll(" (proszę|prosze|dziękuję|dzięki|teraz|szybko)$", "");
        }
        return s.trim();
    }

    /**
     * 1.0.0-beta.18 (issue #3, crash all'avvio): ogni regola si compila da sola; una regola che Android non accetta
     * si salta (e si conta per verifica.lingua) invece di far chiudere l'app come nella beta.8.
     */
    public static volatile int broken;
    public static volatile String brokenFirst;

    private static void add(List<Rule> l, String lang, String re, String it) {
        try { l.add(new Rule(re, it)); }
        catch (Throwable e) {
            broken++;
            if (brokenFirst == null) brokenFirst = lang + " " + l.size() + " · " + e.getClass().getSimpleName();
        }
    }

    private static void fr(String re, String it) { add(FR, "fr", re, it); }
    private static void pl(String re, String it) { add(PL, "pl", re, it); }
    private static void en(String re, String it) { add(EN, "en", re, it); }

    /** Numero di regole caricate per lingua (per verifica.lingua). */
    public static int count(String lang) {
        return "fr".equals(lang) ? FR.size() : "pl".equals(lang) ? PL.size() : "en".equals(lang) ? EN.size() : 0;
    }

    static {
        // ============================== FRANÇAIS ==============================
        // risposte brevi (conferme, scelte)
        fr("^(oui|ouais|ouai|d'accord|ok|okay|vas y|allez y|bien sûr|exactement|c'est ça|c'est bon|parfait|appelle le|appelle la)$", "sì");
        fr("^(non|non merci|pas du tout|annule|laisse tomber|surtout pas)$", "no");
        fr("^(le|la) (premier|première|premiere)$", "il primo");
        fr("^(le|la) (deuxième|deuxieme|second|seconde)$", "il secondo");
        fr("^(le|la) (troisième|troisieme)$", "il terzo");
        // fine conversazione
        fr("^(merci|merci beaucoup|merci bien|super merci|c'est gentil)$", "grazie");
        fr("^(quelle heure est il|quelle heure il est|il est quelle heure|tu as l'heure)$", "che ore sono");   // 1.0.0-beta.11
        fr("^(au revoir|à plus|a plus|salut|bye|c'est tout|rien|plus rien|ça ira|ca ira|c'est bon merci|fini|terminé|stop|arrête|tais toi)$", "basta");

        // telefono (prima di "mets ...")
        fr("\\b(appels? manqués?|appels? en absence|qui m'a appelé)\\b", "chiamate perse");
        fr("^(rappelle|recompose|rappeler)( le dernier numéro| le dernier appel)?$", "richiama l'ultimo numero");
        fr("^(appelle|appeler|appel|appelez|téléphone à|téléphone|compose|passe un coup de fil à|passe un coup de téléphone à|fais le|fais)( le)?( numéro)? ([\\d ]{3,})$", "chiama $4");
        fr("^(appelle|appeler|appel|appelez|appelé|téléphone à|passe un coup de fil à|passe un coup de téléphone à|contacte) (.+)$", "chiama $2");
        fr("^(allô|allo|bonjour) ([\\p{L}' ]{2,30})$", "ciao $2");

        // navigazione
        fr("^(navigue|navigation|navigation vers|guide moi|emmène moi|emmene moi|amène moi|amene moi|conduis moi|mène moi|"
                + "itinéraire|itinéraire vers|on va|allons|je veux aller|je voudrais aller|va|direction|calcule l'itinéraire)"
                + " (vers |jusqu'à |jusqu'au |à la |à l'|au |aux |à |a |chez |pour )?(.{2,80})$", "naviga verso $3");

        // sedili e volante
        fr("\\b(siège|siege) (du )?passager (au |à |sur )?niveau (\\d)\\b", "sedile del passeggero al livello $4");
        fr("\\b(siège|siege) (au |à |sur )?niveau (\\d)\\b", "sedile al livello $3");
        fr("^(éteins|coupe|arrête) (le )?(chauffage du )?(siège|siege)( chauffant)?$", "spegni il sedile");
        fr("^(éteins|coupe|arrête) (le |les )?(chauffage des )?(sièges?|sieges?)( chauffants?)?", "spegni i sedili");
        fr("\\b(chauffe|réchauffe|allume|active) (le |mon )?(chauffage du )?(siège|siege) (du |de )?passager\\b|siège passager chauffant", "scalda il sedile del passeggero");
        fr("\\b(chauffe|réchauffe|allume|active) (le |mon )?(chauffage du )?(siège|siege)|siège chauffant|j'ai froid aux fesses", "scalda il sedile");
        fr("^(éteins|coupe|arrête|désactive) (le )?(volant chauffant|chauffage du volant)", "spegni il volante riscaldato");
        fr("\\b(volant chauffant|chauffage du volant|chauffe le volant|réchauffe le volant|j'ai froid aux mains)\\b", "accendi il volante riscaldato");
        fr("^(éteins|coupe) (les )?(antibrouillards?|feux antibrouillard)", "spegni i fendinebbia");
        fr("\\b(antibrouillards?|feux antibrouillard)\\b", "accendi i fendinebbia");
        // clima: temperatura
        fr("\\b(\\d{2})( degrés| degré)( et demi)?\\b", "metti $1 gradi");
        fr("^(mets|règle|régle|passe|monte|baisse) (la température |le chauffage |la clim )?(à |a |sur )?(\\d{2})$", "metti $4 gradi");
        // 1.0.0-beta.13 (log del 25/11): "la clim sur 23", senza verbo
        fr("^(la |le )?(clim|climatisation|température|temperature|chauffage) (à |a |sur )(\\d{2})( degrés| degres)?$", "metti $4 gradi");
        fr("\\btempérature (au )?(max|maximum)\\b|chauffage (à fond|au max)", "temperatura al massimo");
        fr("\\btempérature (au )?(min|minimum)\\b|clim (à fond|au max)", "temperatura al minimo");
        fr("^(quelle (est la )?température|il fait combien|quelle température fait il|combien de degrés)", "che temperatura c'è");
        // modi di dire: freddo / caldo
        fr("\\b(froid de canard|ça caille|ca caille|on gèle|on se gèle|je gèle|je me gèle|j'ai froid|il fait froid|il fait trop froid|"
                + "on se les gèle|trop froid|plus chaud|réchauffe|réchauffer|monte la température|augmente la température)\\b", "più caldo");
        fr("\\b(j'ai chaud|trop chaud|il fait chaud|il fait trop chaud|on étouffe|on crève de chaud|on cuit|c'est une fournaise|plus frais|plus froid|"
                + "rafraîchis|rafraichis|baisse la température|diminue la température)\\b", "più freddo");
        // clima: acceso/spento
        fr("^(allume|mets|met|active|démarre|lance|branche) (la |le |l')?(clim|climatisation|air conditionné|chauffage|clime)\\b", "accendi il clima");
        fr("^(éteins|eteins|coupe|arrête|arrete|désactive|stoppe) (la |le |l')?(clim|climatisation|air conditionné|chauffage|clime)\\b", "spegni il clima");
        fr("\\b(clim|climatisation) (en )?(auto|automatique)\\b|mode auto", "clima automatico");
        // ventola
        fr("\\b(ventilation|soufflerie|ventilateur|ventilo|ventil) (à |au |sur |niveau )?(\\d)\\b", "ventola al $3");
        fr("\\b(ventilation|soufflerie|ventilateur|ventilo) (au )?(max|maximum|à fond)\\b", "ventola al massimo");
        fr("\\b(ventilation|soufflerie|ventilateur|ventilo) (au )?(min|minimum)\\b", "ventola al minimo");
        fr("^(monte|augmente|plus de|accélère) (la |le )?(ventilation|soufflerie|ventilateur|ventilo)|souffle plus fort", "alza la ventola");
        fr("^(baisse|diminue|réduis|moins de|ralentis) (la |le )?(ventilation|soufflerie|ventilateur|ventilo)|souffle moins fort", "abbassa la ventola");
        // direzione dell'aria
        fr("\\b(air|ventilation) (sur |vers |au )?(le )?visage et (aux |les )?pieds\\b", "aria al viso e ai piedi");
        fr("\\b(air|ventilation) (sur |vers |aux )?(les )?pieds et (le )?pare brise\\b", "aria ai piedi e al parabrezza");
        fr("\\b(air|ventilation) (sur |vers |au )?(le )?visage\\b", "aria al viso");
        fr("\\b(air|ventilation) (sur |vers |aux )?(les )?pieds\\b", "aria ai piedi");
        fr("\\b(air|ventilation) (sur |vers |au )?(le )?pare brise\\b", "aria al parabrezza");
        fr("^(éteins|coupe|arrête) (le )?(dégivrage|désembuage)", "spegni lo sbrinamento");
        fr("\\b(dégivrage|désembuage|dégivre|désembue|pare brise embué|on ne voit rien)\\b", "accendi lo sbrinamento");
        fr("\\b(recyclage|recirculation|air intérieur|circuit fermé)\\b", "attiva il ricircolo");
        fr("\\b(air extérieur|air frais|circuit ouvert)\\b", "aria esterna");
        // finestrini
        fr("^(ouvre|baisse|descends) (la |ma )?(fenêtre|fenetre|vitre) (du |côté )?passager", "apri il finestrino del passeggero");
        fr("^(ferme|monte|remonte) (la |ma )?(fenêtre|fenetre|vitre) (du |côté )?passager", "chiudi il finestrino del passeggero");
        fr("^(ouvre|baisse|descends) (la |ma )?(fenêtre|fenetre|vitre)", "apri il finestrino");
        fr("^(ferme|monte|remonte) (la |ma )?(fenêtre|fenetre|vitre)", "chiudi il finestrino");
        // volume e luminosita'
        fr("\\b(volume|son) (au )?(max|maximum|à fond)\\b|mets le son à fond", "volume al massimo");
        fr("\\b(volume|son) (au )?(min|minimum)\\b", "volume al minimo");
        fr("^(coupe le son|mode silencieux|muet|silence|chut|mets en sourdine|sourdine)$", "muto");
        fr("^(remets le son|réactive le son|enlève la sourdine|retire le muet)", "togli il muto");
        fr("^(monte|augmente) (le son|le volume)|^plus fort$|^(on|j'ai du mal à) n'entend rien|^je n'entends rien", "alza il volume");
        fr("^(baisse|diminue|réduis) (le son|le volume)|^moins fort$|^plus bas$|c'est trop fort", "abbassa il volume");
        fr("\\bluminosité (au )?(max|maximum)\\b", "luminosità al massimo");
        fr("\\bluminosité (au )?(min|minimum)\\b", "luminosità al minimo");
        fr("^(augmente|monte) la luminosité|écran plus clair", "aumenta la luminosità");
        fr("^(baisse|diminue|réduis) la luminosité|écran plus sombre", "riduci la luminosità");
        // radio
        fr("\\b(\\d{2,3}) virgule (\\d)\\b", "metti la radio $1.$2");
        fr("^(éteins|coupe|arrête) la radio", "spegni la radio");
        fr("^(une autre|l'autre|la prochaine|la suivante) (station |radio )?(favorite|préférée)|(favorite|préférée) suivante|change de favorite", "un'altra preferita");
        fr("\\b(favorite|préférée) précédente\\b", "la preferita precedente");
        fr("^(enregistre|sauvegarde|mémorise|garde) (cette |la )?(station|radio)|ajoute (la station |la radio )?aux favoris|mets en favori", "salva questa stazione");
        fr("\\b(ma |mes |la )?(station|radio) (favorite|préférée)s?\\b|mes favoris", "stazione preferita");
        fr("^(station|radio) suivante|^change de (station|radio)|^autre station", "prossima stazione");
        fr("^(station|radio) précédente", "stazione precedente");
        fr("^(allume|mets|met|lance|écoute) (la )?radio$|^la radio$", "metti la radio");
        // musica
        fr("\\b(mes chansons (préférées|favorites)|mes favoris musique|ma playlist)\\b", "metti le canzoni preferite");
        fr("^(mets|met|lance|joue) (moi )?(un peu de |de la )?musique|^musique$|envoie la musique", "metti la musica");
        fr("^(pause|mets en pause|stop la musique|arrête la musique|coupe la musique)$", "pausa");
        fr("^(reprends|reprendre|continue|lecture|remets la musique)$", "metti la musica");
        fr("^(chanson|morceau|titre|piste) suivante?|^suivante?$|^passe (à la suivante|cette chanson)|^change de chanson", "prossima canzone");
        fr("^(chanson|morceau|titre|piste) précédente?|^précédente?$", "canzone precedente");
        fr("\\b(aléatoire|lecture aléatoire|mélange)\\b", "riproduzione casuale");
        fr("^(répète|repete) (cette chanson|ce morceau|le titre)", "ripeti questa canzone");
        fr("^(répète|repete) (tout|toutes les chansons)", "ripeti tutte le canzoni");
        // radio per nome ("mets radio nova", "mets nrj") dopo musica e preferite
        fr("^(mets|met|lance|écoute|passe sur|mets moi) (la radio |la station |radio )?(.{2,40})$", "metti $3");
        // domande sull'auto
        fr("\\b(autonomie|combien de (kilomètres|km)( il me reste| je peux faire)?|jusqu'où je peux aller)\\b", "quanta autonomia ho");
        fr("^(affiche|montre|ouvre) (l'état de |la page )?(la )?batterie", "mostra lo stato della batteria");
        fr("\\b(pourcentage|niveau|état|charge) (de la |de |du )?(batterie)\\b|\\bcombien de batterie\\b|\\bbatterie\\b", "a che percentuale è la batteria");
        fr("^(ouvre|affiche) (les )?(réglages|paramètres)", "apri le impostazioni");

        // ============================== POLSKI ==============================
        // ---------------------------------------------------------------- inglese (1.0.0-beta.15)
        en("^(yes|yeah|yep|yup|sure|of course|ok|okay|alright|all right|go ahead|do it|correct|that's right|exactly|call them|call him|call her)$", "sì");
        en("^(no|nope|no thanks|no thank you|cancel|never mind|nevermind|forget it|don't)$", "no");
        en("^(the )?(first|first one|number one)$", "il primo");
        en("^(the )?(second|second one|number two)$", "il secondo");
        en("^(the )?(third|third one|number three)$", "il terzo");
        en("^(thanks|thank you|thank you very much|thanks a lot|cheers|great thanks|perfect thanks)$", "grazie");
        en("^(what time is it|what's the time|what is the time|tell me the time|do you have the time)$", "che ore sono");
        en("^(goodbye|bye|bye bye|see you|that's all|that is all|nothing|nothing else|stop|that's it|done|i'm done|shut up|be quiet|close)$", "basta");

        en("\\b(missed calls?|who called me|who called)\\b", "chiamate perse");
        en("^(call back|redial|call the last number|call the last person)( the last number| the last call)?$", "richiama l'ultimo numero");
        en("^(call|dial|ring|phone|all|cool|col|paul)( the)?( number)? ([\\d ]{3,})$", "chiama $4");   // "all"/"cool": "call" sentito male
        en("^(call|ring|phone|give a call to|make a call to|get me) (.+)$", "chiama $2");

        en("^(take me|drive me|navigate|go|let's go|bring me|get me) (back )?home$|^(i want to|i'd like to) go home$", "portami a casa");
        en("^(navigate|navigation|take me|drive me|drive|directions|get me|go|route|guide me|let's go|i want to go|i'd like to go|find a route)"
                + " (to |towards |home to )?(.{2,80})$", "naviga verso $3");

        en("\\b(passenger'?s? seat|passenger seat heating) (to |at |on )?level (\\d)\\b", "sedile del passeggero al livello $3");
        en("\\b(seat|seat heating|heated seat) (to |at |on )?level (\\d)\\b", "sedile al livello $3");
        en("^(turn|switch|shut) off (the |my )?(passenger'?s? )?(seat|seats|seat heating|heated seats?)$|^(turn|switch) (the |my )?(seat|seats|seat heating|heated seats?) off$", "spegni i sedili");
        en("\\b(heat|warm( up)?|turn on|switch on) (the )?passenger'?s? seat\\b|\\bpassenger seat heating\\b", "scalda il sedile del passeggero");
        en("\\b(heat|warm( up)?) (up )?(my |the )?seat\\b|\\b(turn|switch) on (the |my )?(seat heating|heated seat|seat)\\b|\\bmy (butt|bum|back) is cold\\b", "scalda il sedile");
        en("^(turn|switch) off (the )?(heated steering wheel|steering wheel heating|steering wheel)$|^(turn|switch) (the )?(heated )?steering wheel( heating)? off$", "spegni il volante riscaldato");
        en("\\b(heated steering wheel|steering wheel heating|heat the steering wheel|warm the steering wheel|my hands are cold)\\b", "accendi il volante riscaldato");
        // 1.0.0-beta.21 (b3ca8306, 17/12): "steering wheel heat/heater" capito come "steering wheel it" / "steering wheel he that"
        en("^(the )?steering wheel( (heat|heater|heating|hit|it|he|eat|eater|that|hot|warm|on))+$", "accendi il volante riscaldato");
        en("^(turn|switch) off (the )?(front )?fog ?lights?$|^(turn|switch) (the )?fog ?lights? off$", "spegni i fendinebbia");
        en("\\bfog ?lights?\\b", "accendi i fendinebbia");

        // 1.0.0-beta.18 (issue #3, audio 3920b5d0): l'inizio della frase viene tagliato ("set" → "said", "det") e
        // "degrees" diventa "to be" / "three"; "turn on the climate" → "on the climate"; "climate on" senza "turn".
        en("^(said|det|set|sit|sat|that|seth|sets|says|so) (the )?(temperature |temp )?(to |at )?(\\d{2})( degrees?| to be| be| 3| 2| to| please)?$", "metti $5 gradi");
        en("^(on|turned on|turning on|done) (the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating)$"
                + "|^(the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating) on$", "accendi il clima");
        en("^(off|turned off) (the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating)$"
                + "|^(the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating) off$", "spegni il clima");
        en("^(warmer|a warmer|the warmer|bummer|walmer|war more)$", "più caldo");
        en("^(the )?(temperature|temp) (\\d{2})( degrees?)?$", "metti $3 gradi");
        en("\\b(\\d{2})( degrees| degree| °)( and a half)?\\b", "metti $1 gradi");
        en("^(set|put|change|make it|turn|raise|lower) (the )?(temperature |temp |climate |ac |a c |heating |heat )?(to |at )?(\\d{2})$", "metti $5 gradi");
        en("^(the )?(temperature|temp|climate|ac|heating) (to |at )(\\d{2})$", "metti $4 gradi");
        en("\\b(temperature|temp|heating) (to |at )?(the )?(max|maximum|full|highest)\\b|\\bfull heat\\b", "temperatura al massimo");
        en("\\b(temperature|temp) (to |at )?(the )?(min|minimum|lowest)\\b|\\b(full cold|max cooling|maximum cooling)\\b", "temperatura al minimo");
        en("^(what's|what is|whats) the (temperature|temp)|^how (warm|hot|cold) is it|^what('s| is) the temperature set to", "che temperatura c'è");
        en("\\b(i'm cold|i am cold|i'm freezing|i am freezing|it's cold|it is cold|it's freezing|too cold|so cold|warmer|"
                + "make it warmer|warm it up|warm up|turn up the heat|turn the heat up|more heat|raise the temperature|increase the temperature)\\b", "più caldo");
        en("\\b(i'm hot|i am hot|i'm boiling|it's hot|it is hot|too hot|so hot|cooler|colder|make it cooler|cool it down|cool down|"
                + "lower the temperature|decrease the temperature|reduce the temperature)\\b", "più freddo");
        en("^(turn|switch|shut) off (the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating|heater|air)$"
                + "|^(turn|switch) (the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating|heater) off$"
                + "|^(stop|disable) (the )?(ac|a c|air conditioning|aircon|air con|climate|heating)$", "spegni il clima");
        en("^(turn|switch|put) on (the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating|heater|air)$"
                + "|^(turn|switch|put) (the )?(ac|a c|air conditioning|air conditioner|aircon|air con|climate|climate control|heating|heater) on$"
                + "|^(start|enable) (the )?(ac|a c|air conditioning|aircon|air con|climate|heating)$", "accendi il clima");
        en("\\b(climate|ac|a c|air conditioning) (on |to )?(auto|automatic)\\b|\\bauto (mode|climate)\\b", "clima automatico");

        en("\\b(fan|fan speed|blower|ventilation) (to |at |on |speed |level |to level |at level )*(\\d{1,2})\\b", "ventola al $3");
        en("^(fans?|than|then|fun|van) (to |2 )?(\\d{1,2})$", "ventola al $3");   // voci sintetiche: "fan to three" → "than two three"
        en("\\b(fan|blower|ventilation) (to |at |on )?(the )?(max|maximum|full|highest)\\b|\\bfull blast\\b", "ventola al massimo");
        en("\\b(fan|blower|ventilation) (to |at |on )?(the )?(min|minimum|lowest)\\b", "ventola al minimo");
        en("^(turn up|increase|raise|more) (the )?(fan|blower|ventilation|air)|^(fan|blower) up$|^more air$|^turn the fan up$", "alza la ventola");
        en("^(turn down|decrease|reduce|lower|less) (the )?(fan|blower|ventilation|air)|^(fan|blower) down$|^less air$|^turn the fan down$", "abbassa la ventola");

        en("\\bair (to |on |at )?(the |my )?face and (the |my )?feet\\b", "aria al viso e ai piedi");
        en("\\bair (to |on |at )?(the |my )?feet and (the )?(windscreen|windshield)\\b", "aria ai piedi e al parabrezza");
        en("\\bair (to |on |at )?(the |my )?(face|head|body)\\b", "aria al viso");
        en("\\bair (to |on |at )?(the |my )?(feet|floor)\\b", "aria ai piedi");
        en("\\bair (to |on |at )?(the )?(windscreen|windshield)\\b", "aria al parabrezza");

        en("^(turn|switch) off (the )?(defrost|defroster|demist|demister|defog|defogger)$|^(turn|switch) (the )?(defrost|defroster|demist|demister|defog|defogger) off$", "spegni lo sbrinamento");
        en("\\b(defrost|de frost|the frost|defroster|demist|demister|defog|defogger|fogged up|misted up|i can't see)\\b", "accendi lo sbrinamento");
        en("\\b(recirculat\\w*|recirc|inside air|recycle (the )?air)\\b", "attiva il ricircolo");
        en("\\b(outside air|fresh air|outdoor air)\\b", "aria esterna");

        en("^(open|lower|roll down|wind down|put down) (the |my )?passenger'?s? (side )?window\\b", "apri il finestrino del passeggero");
        en("^(close|raise|roll up|wind up|put up) (the |my )?passenger'?s? (side )?window\\b", "chiudi il finestrino del passeggero");
        en("^(open|lower|roll down|wind down|put down) (the |my |a )?(driver'?s? )?(side )?(window|windows)\\b|^(window|windows) down$", "apri il finestrino");
        en("^(close|raise|roll up|wind up|put up) (the |my |a )?(driver'?s? )?(side )?(window|windows)\\b|^(window|windows) up$", "chiudi il finestrino");
        en("^(the )?(window|windows)$", "finestrino");

        en("\\b(volume) (to |at )?(the )?(max|maximum|full|highest)\\b|\\bfull volume\\b", "volume al massimo");
        en("\\b(volume) (to |at )?(the )?(min|minimum|lowest)\\b", "volume al minimo");
        en("^(mute|mute it|mute the sound|silence|be silent|quiet|sound off)$", "muto");
        en("^(unmute|unmute it|sound on|turn the sound back on)$", "togli il muto");
        en("^(turn up|increase|raise) (the )?(volume|sound|music)|^(turn it up|louder|volume up|a bit louder)$|^i can't hear( anything)?$", "alza il volume");
        en("^(turn down|decrease|lower|reduce) (the )?(volume|sound|music)|^(turn it down|quieter|volume down|a bit quieter|too loud)$", "abbassa il volume");
        en("\\bvolume$", "volume");

        en("\\bbrightness (to |at )?(the )?(max|maximum|full)\\b", "luminosità al massimo");
        en("\\bbrightness (to |at )?(the )?(min|minimum)\\b", "luminosità al minimo");
        en("^(increase|raise|turn up) (the )?(screen )?brightness|^brightness up$|^brighter( screen)?$", "aumenta la luminosità");
        en("^(decrease|lower|reduce|turn down|dim) (the )?(screen )?(brightness)?|^brightness down$|^darker( screen)?$", "riduci la luminosità");

        en("\\b(\\d{2,3}) point (\\d)\\b", "metti la radio $1.$2");
        en("^(turn|switch) off (the )?radio$|^(turn|switch) (the )?radio off$|^stop the radio$", "spegni la radio");
        en("^(another|the next|next) (favourite|favorite)( station)?$|^change (the )?(favourite|favorite)$", "un'altra preferita");
        en("^(the )?previous (favourite|favorite)( station)?$", "la preferita precedente");
        en("^(save|store|remember|add) (this |the )?(station|radio)( to (my )?(favourites|favorites))?$", "salva questa stazione");
        en("\\b(my |the )?(favourite|favorite) (station|radio)s?\\b", "stazione preferita");
        en("^(next|change( the)?|skip( the)?|another) (station|radio station|channel)$|^change station$", "prossima stazione");
        en("^(previous|last|go back a) (station|radio station|channel)$", "stazione precedente");
        en("^(turn on|switch on|play|put on|start) (the )?radio$|^(the )?radio$", "metti la radio");
        en("\\b(my favourite songs|my favorite songs|my favourites|my favorites|my playlist)\\b", "metti le canzoni preferite");
        en("^(play|put on|start) (some |the )?music$|^music$|^music please$", "metti la musica");
        en("^(pause|pause the music|pause it|stop the music|stop music|stop playing)$", "pausa");
        en("^(resume|continue|play|carry on|keep playing|unpause)( the music| playing)?$", "metti la musica");
        en("^next (some|son|sung|so)$", "prossima canzone");   // "next song" sentito male
        en("^(next|skip)( song| track| one)?$|^(play )?(the )?next (song|track)$|^skip (this|the) (song|track)$", "prossima canzone");
        en("^(previous|last|go back)( song| track)?$|^(play )?(the )?previous (song|track)$", "canzone precedente");
        en("\\b(shuffle|random order|random play)\\b", "riproduzione casuale");
        en("^(repeat|loop) (this|the) (song|track)$", "ripeti questa canzone");
        en("^(repeat|loop) (all|everything|all songs|all tracks)$", "ripeti tutte le canzoni");
        en("^(play|put on|tune to|tune in to|switch to) (the )?(radio |station |radio station )?(.{2,40})$", "metti $4");

        en("\\b(range|how far can i (go|drive)|how many (kilometres|kilometers|miles|km)( do i have| are left| left| can i do)?)\\b", "quanta autonomia ho");
        en("^(show|open|display) (me )?(the )?battery( status| page| screen)?$", "mostra lo stato della batteria");
        en("\\b(battery (level|percentage|charge|status)|how much battery|state of charge|charge level)\\b|^battery$", "a che percentuale è la batteria");
        en("^(open|show) (the )?settings$", "apri le impostazioni");
        en("^(the )?(climate|ac|air conditioning)$", "clima");
        en("^(the |my )?(seat|seats|seat heating)$", "sedile");
        en("^(the )?(steering wheel|heated steering wheel)$", "volante");
        en("^(the )?(fan|blower)$", "ventola");
        en("^(the )?temperature$", "temperatura");
        en("^(turn|switch) on$|^on$", "accendi");
        en("^(turn|switch) off$|^off$", "spegni");
        en("^(turn up|up|raise|increase)$", "alza");
        en("^(turn down|down|lower|decrease)$", "abbassa");
        en("^open( it)?$", "apri");
        en("^close( it)?$", "chiudi");

        pl("^(tak|no tak|jasne|oczywiście|dobrze|dobra|ok|okej|zgadza się|zgoda|zadzwoń|dzwoń)$", "sì");
        pl("^(nie|nie dziękuję|anuluj|zostaw|nieważne)$", "no");
        pl("^(pierwszy|pierwsza|pierwszego|pierwszą)$", "il primo");
        pl("^(drugi|druga|drugiego|drugą)$", "il secondo");
        pl("^(trzeci|trzecia|trzeciego|trzecią)$", "il terzo");
        pl("^(dziękuję|dzięki|dziękuje|wielkie dzięki|dziekuje)$", "grazie");
        pl("^(która godzina|ktora godzina|która jest godzina|jaka jest godzina)$", "che ore sono");   // 1.0.0-beta.11
        pl("^(do widzenia|na razie|cześć|to wszystko|nic|koniec|stop|wystarczy|już nic|zamknij|cicho bądź)$", "basta");

        // telefon
        pl("\\b(nieodebrane połączenia|nieodebrane|kto dzwonił)\\b", "chiamate perse");
        pl("^(oddzwoń|zadzwoń ponownie|wybierz ponownie|ponów połączenie)", "richiama l'ultimo numero");
        pl("^(zadzwoń|dzwoń|wybierz|wykręć)( pod)?( numer)? ([\\d ]{3,})$", "chiama $4");
        pl("^(zadzwoń|dzwoń|połącz mnie|połącz się|zatelefonuj|zadzwon) (do |z )?(.+)$", "chiama $3");

        // nawigacja
        pl("^(nawiguj|nawigacja|prowadź mnie|prowadź|zawieź mnie|zabierz mnie|zawieź|wyznacz trasę|jedziemy|jedź|chcę jechać|chcę pojechać|trasa)"
                + " (do |na |pod |nad )?(.{2,80})$", "naviga verso $3");

        // fotele i kierownica
        pl("\\bfotel\\w* pasażera (na )?poziom (\\d)\\b", "sedile del passeggero al livello $2");
        pl("\\bfotel\\w* (na )?poziom (\\d)\\b", "sedile al livello $2");
        pl("^(wyłącz) (podgrzewanie )?(fotela|fotel|siedzenia)$", "spegni il sedile");
        pl("^(wyłącz) (podgrzewanie )?(fotel\\w*|siedze\\w*)", "spegni i sedili");
        pl("\\b(podgrzej|podgrzewanie|ogrzej|ogrzewanie|grzanie) (fotel\\w*|siedze\\w*) pasażera\\b", "scalda il sedile del passeggero");
        pl("\\b(podgrzej|podgrzewanie|ogrzej|ogrzewanie|grzanie) (fotel\\w*|siedze\\w*)|zimno mi w tyłek", "scalda il sedile");
        pl("^(wyłącz) (podgrzewanie |ogrzewanie )?kierownic\\w*", "spegni il volante riscaldato");
        pl("\\b(podgrzewanie kierownic\\w*|podgrzej kierownicę|ogrzewanie kierownic\\w*|zimne ręce|zimno mi w ręce)\\b", "accendi il volante riscaldato");
        pl("^(wyłącz) (światła )?przeciwmgieln\\w*", "spegni i fendinebbia");
        pl("\\b(światła przeciwmgielne|przeciwmgielne|halogeny)\\b", "accendi i fendinebbia");
        // klimatyzacja: temperatura
        pl("\\b(\\d{2})( stopni| stopnie| stopień| stopniach)\\b", "metti $1 gradi");
        pl("^(ustaw|zmień|daj) (temperaturę )?(na )?(\\d{2})$", "metti $4 gradi");
        pl("\\btemperatur\\w* (na )?(max|maks|maksimum|maksymaln\\w*)\\b|grzej na maksa", "temperatura al massimo");
        pl("\\btemperatur\\w* (na )?(min|minimum|minimaln\\w*)\\b", "temperatura al minimo");
        pl("^(jaka (jest )?temperatura|ile (jest )?stopni|jak (jest )?ciepło)", "che temperatura c'è");
        pl("\\b(zimno|ale zimno|jest zimno|zimno mi|marznę|zamarzam|zmarzłem|zmarzłam|cieplej|podgrzej|zrób cieplej|podnieś temperaturę|zwiększ temperaturę)\\b", "più caldo");
        pl("\\b(gorąco|ale gorąco|jest gorąco|gorąco mi|duszno|ukrop|chłodniej|zrób chłodniej|ochłodź|schłodź|obniż temperaturę|zmniejsz temperaturę)\\b", "più freddo");
        pl("^(włącz|uruchom|odpal|załącz|wlacz) (klimatyzacj\\w*|klim\\w*|ogrzewanie|nagrzewanie)", "accendi il clima");
        pl("^(wyłącz|zatrzymaj|wylacz|zgaś) (klimatyzacj\\w*|klim\\w*|ogrzewanie|nagrzewanie)", "spegni il clima");
        pl("\\b(klimatyzacj\\w*|klim\\w*) (automatyczn\\w*|auto)\\b|tryb auto", "clima automatico");
        // nawiew
        pl("\\b(nawiew|wentylator|dmuchaw\\w*|wentylacj\\w*) (na )?(poziom )?(\\d)\\b", "ventola al $4");
        pl("\\b(nawiew|wentylator|dmuchaw\\w*) (na )?(max|maks|maksa|maksimum)\\b", "ventola al massimo");
        pl("\\b(nawiew|wentylator|dmuchaw\\w*) (na )?(min|minimum)\\b", "ventola al minimo");
        pl("^(zwiększ|podkręć|mocniej|silniej) (nawiew|wentylator|dmuchaw\\w*)|^mocniejszy nawiew|mocniej dmuchaj", "alza la ventola");
        pl("^(zmniejsz|słabiej|ścisz|zwolnij) (nawiew|wentylator|dmuchaw\\w*)|^słabszy nawiew|słabiej dmuchaj", "abbassa la ventola");
        pl("\\b(nawiew|powietrze) na twarz i (na )?nogi\\b", "aria al viso e ai piedi");
        pl("\\b(nawiew|powietrze) na nogi i (na )?szybę\\b", "aria ai piedi e al parabrezza");
        pl("\\b(nawiew|powietrze) na twarz\\b", "aria al viso");
        pl("\\b(nawiew|powietrze) na nogi\\b", "aria ai piedi");
        pl("\\b(nawiew|powietrze) na (przednią )?szybę\\b", "aria al parabrezza");
        pl("^(wyłącz) (odmrażanie|odparowywanie|ogrzewanie szyby)", "spegni lo sbrinamento");
        pl("\\b(odmrażanie|odparowywanie|odparuj szybę|parują szyby|zaparowana szyba|nic nie widać)\\b", "accendi lo sbrinamento");
        pl("\\b(recyrkulacj\\w*|obieg wewnętrzny|zamknięty obieg)\\b", "attiva il ricircolo");
        pl("\\b(powietrze z zewnątrz|obieg zewnętrzny|świeże powietrze)\\b", "aria esterna");
        // okna
        pl("^(otwórz|opuść|otworz) (okno|szybę) pasażera", "apri il finestrino del passeggero");
        pl("^(zamknij|podnieś|zamknij) (okno|szybę) pasażera", "chiudi il finestrino del passeggero");
        pl("^(otwórz|opuść|otworz) (okno|szybę)", "apri il finestrino");
        pl("^(zamknij|podnieś) (okno|szybę)", "chiudi il finestrino");
        // głośność, jasność
        pl("\\bgłośność (na )?(max|maks|maksa|maksimum)\\b|na cały regulator", "volume al massimo");
        pl("\\bgłośność (na )?(min|minimum)\\b", "volume al minimo");
        pl("^(wycisz|wyciszenie|bez dźwięku|cisza)$", "muto");
        pl("^(włącz dźwięk|przywróć dźwięk|wyłącz wyciszenie)", "togli il muto");
        pl("^(głośniej|podgłośnij|pogłośnij|zrób głośniej|zwiększ głośność|nic nie słychać)", "alza il volume");
        pl("^(ciszej|ścisz|przycisz|zrób ciszej|zmniejsz głośność|za głośno)", "abbassa il volume");
        pl("\\bjasność (na )?(max|maks|maksimum)\\b", "luminosità al massimo");
        pl("\\bjasność (na )?(min|minimum)\\b", "luminosità al minimo");
        pl("^(zwiększ|podnieś) jasność|jaśniej", "aumenta la luminosità");
        pl("^(zmniejsz|obniż) jasność|ciemniej", "riduci la luminosità");
        // radio
        pl("\\b(\\d{2,3}) (przecinek|kropka) (\\d)\\b", "metti la radio $1.$3");
        pl("^(wyłącz|zatrzymaj) radio", "spegni la radio");
        pl("^(inna|następna|kolejna) ulubion\\w*( stacj\\w*)?|^zmień ulubion\\w*", "un'altra preferita");
        pl("\\bpoprzedni\\w* ulubion\\w*", "la preferita precedente");
        pl("^(zapisz|zapamiętaj|dodaj) (tę |to |stację |radio )?(stacj\\w*|radio)?\\s*(do ulubionych)?$|^dodaj do ulubionych", "salva questa stazione");
        pl("\\bulubion\\w* (stacj\\w*|radio)\\b|\\bmoje ulubione stacje\\b", "stazione preferita");
        pl("^(następna|kolejna|inna) stacj\\w*|^zmień stacj\\w*", "prossima stazione");
        pl("^(poprzednia) stacj\\w*", "stazione precedente");
        pl("^(włącz|puść|odpal|wlacz) radio$|^radio$", "metti la radio");
        // muzyka
        pl("\\b(moje ulubione piosenki|ulubione piosenki|ulubiona muzyka|moja playlista)\\b", "metti le canzoni preferite");
        pl("^(włącz|puść|zagraj|odpal|wlacz) (jakąś |trochę )?muzyk\\w*|^zagraj coś|^muzyka$", "metti la musica");
        pl("^(pauza|zatrzymaj muzykę|zatrzymaj|wstrzymaj|stop muzyka)$", "pausa");
        pl("^(wznów|graj dalej|odtwarzaj)$", "metti la musica");
        pl("^(następna|kolejna) (piosenka|utwór|ścieżka)|^następny utwór|^dalej$|^przewiń", "prossima canzone");
        pl("^(poprzednia) (piosenka|ścieżka)|^poprzedni utwór|^wstecz$", "canzone precedente");
        pl("\\b(losowo|odtwarzanie losowe|wymieszaj)\\b", "riproduzione casuale");
        pl("^(powtórz|powtarzaj) (tę piosenkę|ten utwór)", "ripeti questa canzone");
        pl("^(powtórz|powtarzaj) (wszystko|wszystkie)", "ripeti tutte le canzoni");
        pl("^(włącz|puść|odpal|wlacz) (radio |stację )?(.{2,40})$", "metti $3");
        // pytania o auto
        pl("\\b(zasięg\\w*|ile (kilometrów|km) (mi )?(zostało|przejadę)|jak daleko dojadę)\\b", "quanta autonomia ho");
        pl("^(pokaż|otwórz) (stan )?(bateri\\w*|akumulator\\w*)", "mostra lo stato della batteria");
        pl("\\b(bateri\\w*|akumulator\\w*|naładowani\\w*|ile procent)\\b", "a che percentuale è la batteria");
        pl("^(otwórz|pokaż) ustawienia", "apri le impostazioni");
    }
}
