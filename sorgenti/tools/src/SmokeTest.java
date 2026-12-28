import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/**
 * 1.0.0-beta.9: prova veloce durante la compilazione (build.sh), sul computer.
 * Fa passare ogni frase di prova (italiano, francese, polacco) per LangRules e Nlu, come fa l'app dopo un comando.
 * Se una classe non si inizializza (come il crash della beta.8, 108) o un'eccezione esce, la compilazione si ferma.
 * Riga del file: lingua TAB frase.
 */
public class SmokeTest {
    public static void main(String[] a) throws Exception {
        List<String> lines = Files.readAllLines(Paths.get(a[0]), StandardCharsets.UTF_8);
        com.mg4.voice.nlu.Nlu nlu = new com.mg4.voice.nlu.Nlu();
        int n = 0, bad = 0;
        for (String l : lines) {
            String[] p = l.split("\t", 2);
            if (p.length < 2) continue;
            n++;
            try {
                String it = com.mg4.voice.nlu.LangRules.toItalian(p[1], p[0]);
                nlu.parse(it);
                com.mg4.voice.nlu.Nlu.spokenDigits(it);
            } catch (Throwable e) {
                if (isStub(e)) continue;   // classi Android finte di android.jar: sul computer non si possono usare
                bad++;
                Throwable c = e;
                while (c.getCause() != null) c = c.getCause();
                System.out.println("    ERRORE [" + p[0] + "] \"" + p[1] + "\": " + c);
                if (bad >= 5) break;
            }
        }
        System.out.println("    frasi provate: " + n + (bad == 0 ? ", nessun errore" : ", errori: " + bad));
        if (a.length > 1) bad += beta10(a[1]);
        if (bad > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ 1.0.0-beta.10

    private static int fails;

    private static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("    ERRORE " + what); }
    }

    /** Privacy (log senza dati personali), volume durante la conversazione, scritte gia' tradotte. app = cartella app/. */
    private static int beta10(String app) throws Exception {
        fails = 0;
        // ---- Privacy
        com.mg4.voice.svc.Privacy.hide("Alice Rossi");
        String[][] priv = {
            {"[nlu] \"chiama alice\" → local:call.name(Alice) · risposta \"Chiamo Alice.\"", "Alice|alice"},
            {"[nlu] \"chiama tre due sette tre uno uno due uno due zero\" → phone.call.num {phone_contacts_num=3273112120}", "3273112120|tre due sette"},
            {"[telefono] numero da confermare: 3496060 (7 cifre)", "3496060"},
            {"[risposta] \"Il numero è 3 4 7, 1 2 3, 4 5 6 7. Lo chiamo?\"", "3 4 7"},
            {"[nlu] \"appelle marie\" → local:call.name(Marie)", "marie|Marie"},
            {"[nlu] \"zadzwoń do anny\" → local:call.name(Anny)", "anny|Anny"},
            {"[risposta] \"Vuoi chiamare Alice Rossi?\"", "Alice|Rossi"},
        };
        for (String[] t : priv) {
            String c = com.mg4.voice.svc.Privacy.clean(t[0]);
            check(!java.util.regex.Pattern.compile(t[1]).matcher(c).find(), "privacy: resta un dato personale in \"" + c + "\"");
        }
        String[] same = {
            "[valore] radio.corrente = banda 4, 194064 kHz, M DUE O",
            "[nlu] \"richiama l'ultimo numero\" → phone.redial · risposta \"Richiamo l'ultimo numero.\"",
            "[wake] scartata: \"ciao emmegi\": confidenza 0,48 · pausa 0,69 s sotto 0,50",
            "log.invio = inviato alle 15:16 → MG4Voce/788d9391/2026-11-08/15-16-28.txt",
            "[app] avvio 1.0.0-beta.10 (110) · Android 9 · AUTUS SAIC · PPR1.181005.003",
            "java.lang.NumberFormatException: For input string: \"12600,00\"",
            "[audio] abbasso radio e musica · focus concesso · volume auto 11 → 4 (max 32, gruppo 0 (uso media), voce 2)",
        };
        for (String t : same) check(com.mg4.voice.svc.Privacy.clean(t).equals(t), "privacy: riga cambiata per errore \"" + com.mg4.voice.svc.Privacy.clean(t) + "\"");
        // ---- volume dell'auto durante la conversazione (log SWI132: 11, 8, 6, 5, 4 su 32)
        int[][] vol = {{11, 0, 4}, {8, 0, 3}, {6, 0, 2}, {5, 0, 2}, {4, 0, 2}, {2, 0, 0}, {1, 0, 0}, {0, 0, 0}, {20, 0, 8}, {32, 0, 13}};
        for (int[] v : vol) check(com.mg4.voice.audio.Ducker.carTarget(v[0], v[1]) == v[2],
                "volume " + v[0] + " → " + com.mg4.voice.audio.Ducker.carTarget(v[0], v[1]) + " (atteso " + v[2] + ")");
        // ---- scritte gia' in francese/polacco dalle risorse: non sono "mancanti" (log 99b9b2f8: 28 righe)
        String[] fr = {"Écoute en arrière-plan uniquement cette phrase, hors ligne.", "« Hé MG »", "Voix : Jessica", "Version 1.0.0-beta.8",
            "Türkçe  ·  bientôt disponible", "Refaire la configuration", "Prêt · Français · voix Jessica", "Polski", "Mises à jour automatiques",
            "MG4 Voice", "Langue : Français", "Français", "Entraînement", "Continuer", "Choisissez la langue", "Aider à l'entraînement",
            "Le bouton vocal du volant et « Hé MG » ouvrent MG4 Voice à la place de l'assistant d'origine. Désactivez-le avant de désinstaller pour retrouver l'original."};
        int done = 0;
        for (String l : new String[]{"fr", "pl"}) {
            try (java.io.Reader r = new java.io.InputStreamReader(new java.io.FileInputStream(app + "/assets/i18n/" + l + ".tsv"), StandardCharsets.UTF_8)) {
                com.mg4.voice.i18n.Tr.load(l, r);
            } catch (Throwable e) { if (isStub(e)) continue; throw e; }
            String xml = new String(Files.readAllBytes(Paths.get(app + "/res/values-" + l + "/strings.xml")), StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<string name=\"[^\"]+\">(.*?)</string>", java.util.regex.Pattern.DOTALL).matcher(xml);
            while (m.find()) com.mg4.voice.i18n.Tr.addOutput(m.group(1));
            if (l.equals("fr")) for (String t : fr) { check(com.mg4.voice.i18n.Tr.isOutput(t), "traduzione: \"" + t + "\" risulterebbe mancante"); done++; }
            check(!com.mg4.voice.i18n.Tr.isOutput("Accendi il clima"), "traduzione: una frase italiana risulta gia' tradotta (" + l + ")");
            check(!"È già al massimo.".equals(com.mg4.voice.i18n.Tr.t("È già al massimo.")), "traduzione " + l + ": manca \"È già al massimo.\"");
        }
        // ---- 1.0.0-beta.11: "Ciao MG" detto dopo il tasto (log SWI68 9/11)
        String[][] wk = {{"ciao e mg", "true"}, {"ciao emmegi", "true"}, {"ehi mg", "true"}, {"ciao", "false"},
            {"ciao e mg accendi il clima", "false"}, {"ciao giorgio", "false"}, {"accendi il clima", "false"}};
        for (String[] w : wk) check(String.valueOf(com.mg4.voice.nlu.Nlu.onlyWake(w[0])).equals(w[1]), "solo parola di attivazione: \"" + w[0] + "\" → " + com.mg4.voice.nlu.Nlu.onlyWake(w[0]));
        check("accendi il clima".equals(com.mg4.voice.nlu.Nlu.stripWake("ciao e mg accendi il clima")), "stripWake: \"" + com.mg4.voice.nlu.Nlu.stripWake("ciao e mg accendi il clima") + "\"");
        check(!"Dimmi.".equals(com.mg4.voice.i18n.Tr.t("Dimmi.")), "traduzione: manca \"Dimmi.\"");
        // ---- 1.0.0-beta.11: frasi non capite nel log solo se sembrano comandi
        String[][] ut = {{"a bassa finestrino lato guida", "tiene"}, {"abbagliante automatici", "tiene"}, {"che ore sono", "tiene"},
            {"ciao mauro ma dai banzai", "no"}, {"su tipo di danza", "no"}, {"mantova una pino", "no"}, {"area esterna", "tiene"}};
        for (String[] u : ut) {
            boolean kept = com.mg4.voice.svc.Privacy.utterance(u[0]).equals(u[0]);
            check(kept == u[1].equals("tiene"), "frase nel log: \"" + u[0] + "\" → " + com.mg4.voice.svc.Privacy.utterance(u[0]));
        }
        // ---- 1.0.0-beta.11: verifica rigorosa per "emmegi" da solo e per la seconda verifica (banco di prova 17/11)
        String[][] sm = {{"re magi", "true"}, {"e mg", "true"}, {"meg", "true"}, {"m g", "true"}, {"emmegi", "true"},
            {"impegni", "false"}, {"la magia", "false"}, {"sei mesi", "false"}, {"e nemmeno", "false"}, {"ahimè", "false"}, {"", "false"}};
        for (String[] x : sm) check(String.valueOf(com.mg4.voice.audio.WakeWord.strictMg(x[0])).equals(x[1]), "verifica rigorosa: \"" + x[0] + "\"");
        // ---- 1.0.0-beta.12: nel log solo che cosa e' il dispositivo CarPlay/Android Auto, mai il nome
        String[][] dk = {{"AiBox", "scatola AI"}, {"AutoKit-TBox Plus", "scatola AI"}, {"SmartBox_DD85", "scatola AI"},
            {"TBOX S", "scatola AI"}, {"Redmi 10C", "telefono"}, {"iPhone di Mario", "telefono"}, {"", "senza nome"}};
        for (String[] x : dk) check(com.mg4.voice.car.MediaApi.deviceKind(x[0]).equals(x[1]), "dispositivo \"" + x[0] + "\" → " + com.mg4.voice.car.MediaApi.deviceKind(x[0]));
        // ---- 1.0.0-beta.13: frasi non capite nei log del 18-26/11
        com.mg4.voice.nlu.Nlu nlu = new com.mg4.voice.nlu.Nlu();
        String[] acts = {"avere il finestrino destro", "mg avere il finestrino", "chiudi finestrino passeggino",
            "apri il finestrino", "alza il volume"};
        for (String x : acts) check(isAction(nlu, x, null), "comando non eseguito: \"" + x + "\"");
        String[] notActs = {"avere fame", "il volume", "finestrino"};
        for (String x : notActs) check(!isAction(nlu, x, null), "non doveva essere un comando: \"" + x + "\"");
        String[][] qs = {{"il volume", "volume", "alza"}, {"finestrino", "finestrino", "apri"}, {"finestrino del passeggero", "finestrino del passeggero", "chiudi"}};
        for (String[] q : qs) {
            com.mg4.voice.nlu.Nlu.Context ctx = new com.mg4.voice.nlu.Nlu.Context();
            com.mg4.voice.nlu.VoiceCommand v = nlu.parse(q[0], ctx);
            check(v.kind == com.mg4.voice.nlu.VoiceCommand.Kind.UNKNOWN && com.mg4.voice.nlu.Nlu.lastWasQuestion
                    && q[1].equals(com.mg4.voice.nlu.Nlu.questionTarget), "domanda per \"" + q[0] + "\": " + com.mg4.voice.nlu.Nlu.questionTarget);
            ctx.target = com.mg4.voice.nlu.Nlu.questionTarget;   // come AssistantService
            ctx.fromQuestion = true;
            ctx.ms = System.currentTimeMillis();
            check(isAction(nlu, q[2], ctx), "risposta \"" + q[2] + "\" dopo \"" + q[0] + "\" non eseguita");
        }
        // "chiudi" da solo, senza una domanda prima, chiude ancora la conversazione
        com.mg4.voice.nlu.Nlu.Context plain = new com.mg4.voice.nlu.Nlu.Context();
        plain.target = "finestrino"; plain.ms = System.currentTimeMillis();
        check(nlu.parse("chiudi", plain).kind == com.mg4.voice.nlu.VoiceCommand.Kind.END, "\"chiudi\" senza domanda");
        check(nlu.parse("imposta modalità guida eco").kind == com.mg4.voice.nlu.VoiceCommand.Kind.SMALLTALK, "modalità di guida");
        check("metti 23 gradi".equals(com.mg4.voice.nlu.LangRules.toItalian("la clim sur 23", "fr")),
                "fr \"la clim sur 23\" → " + com.mg4.voice.nlu.LangRules.toItalian("la clim sur 23", "fr"));
        check(com.mg4.voice.audio.ListenTiming.END_SILENCE_MS == 1200 && com.mg4.voice.audio.ListenTiming.END_SILENCE_NUMBER_MS == 2500,
                "tempi di fine frase");
        check(!com.mg4.voice.audio.Mic.busyRecently(60_000), "microfono: occupato senza motivo");
        // ---- 1.0.0-beta.16: tabelle del servizio radio SWI68 (verificate sugli APK)
        // ---- 1.0.0-beta.18 (issue #3)
        int f18 = fails;
        String[][] en18 = {{"set the temperature to twenty one", "metti 21 gradi"}, {"turn on the ac", "accendi il clima"},
                {"turn on the AC", "accendi il clima"}, {"climate on", "accendi il clima"}, {"climate off", "spegni il clima"},
                {"twenty one degrees", "metti 21 gradi"}, {"21 degrees", "metti 21 gradi"}, {"set the temperature to 21", "metti 21 gradi"},
                {"hey mg set the temperature to twenty one", "metti 21 gradi"}, {"set twenty one degrees", "metti 21 gradi"},
                {"said twenty one to be", "metti 21 gradi"}, {"det twenty one degrees", "metti 21 gradi"}, {"on the climate", "accendi il clima"},
                {"the climate on", "accendi il clima"}, {"ac on", "accendi il clima"}, {"ac off", "spegni il clima"}, {"warmer", "più caldo"},
                {"bummer", "più caldo"}, {"cooler", "più freddo"}, {"turn the ac on", "accendi il clima"}, {"fan to three", "ventola al 3"},
                {"fan speed three", "ventola al 3"}, {"play the radio", "metti la radio"}, {"next station", "prossima stazione"},
                {"call back", "richiama l'ultimo numero"}, {"missed calls", "chiamate perse"}, {"take me home", "portami a casa"},
                {"temperature twenty two", "metti 22 gradi"}, {"set eighteen degrees", "metti 18 gradi"}};
        for (String[] x : en18) {
            String it = com.mg4.voice.nlu.LangRules.toItalian(x[0], "en");
            check(x[1].equals(it), "inglese beta.18: \"" + x[0] + "\" → \"" + it + "\" (atteso \"" + x[1] + "\")");
        }
        String[] enAct = {"set the temperature to twenty one", "turn on the ac", "climate on", "twenty one degrees", "on the climate",
                "warmer", "fan to three", "play the radio", "missed calls"};
        for (String x : enAct) check(isAction(nlu, com.mg4.voice.nlu.LangRules.toItalian(x, "en"), null), "inglese beta.18: non eseguito \"" + x + "\"");
        check(com.mg4.voice.nlu.LangRules.broken == 0, "regole delle lingue saltate: " + com.mg4.voice.nlu.LangRules.brokenFirst);
        check(com.mg4.voice.nlu.LangRules.count("en") > 60 && com.mg4.voice.nlu.LangRules.count("fr") > 60 && com.mg4.voice.nlu.LangRules.count("pl") > 60,
                "regole caricate: en " + com.mg4.voice.nlu.LangRules.count("en") + ", fr " + com.mg4.voice.nlu.LangRules.count("fr") + ", pl " + com.mg4.voice.nlu.LangRules.count("pl"));
        // guidato inglese: {libero, guidato, atteso}
        // (sul computer i comandi per l'auto non si possono costruire: qui solo i casi che restano sul libero; la scelta del
        // guidato si prova con exactAndClose / shareContent e con gli audio veri, tabella nel resoconto)
        String[][] ch = {{"hello", "warmer", "hello"}, {"thank you", "warmer", "thank you"}, {"what a lovely day today", "warmer", "what a lovely day today"}};
        check(com.mg4.voice.nlu.CommandPhrasesEn.exactAndClose("the mood", "warmer", "warmer"), "guidato: \"the mood\" → warmer");
        check(com.mg4.voice.nlu.CommandPhrasesEn.exactAndClose("bummer", "warmer", "warmer"), "guidato: \"bummer\" → warmer");
        check(!com.mg4.voice.nlu.CommandPhrasesEn.exactAndClose("the mood", "[unk] warmer", "warmer"), "guidato: con [unk] non vale");
        check(!com.mg4.voice.nlu.CommandPhrasesEn.exactAndClose("what a lovely day", "warmer", "warmer"), "guidato: frase lunga non diventa un comando");
        check(!com.mg4.voice.nlu.CommandPhrasesEn.exactAndClose("hello there friend", "climate on", "climate on"), "guidato: tre parole non diventano \"climate on\"");
        check(!com.mg4.voice.nlu.CommandPhrasesEn.exactAndClose("the mood", "warmer degrees", "warmer degrees"), "guidato: frase non nell'elenco");
        check(com.mg4.voice.nlu.CommandPhrasesEn.shareContent("said twenty one to be", "set twenty one three"), "guidato: numero in comune");
        check(!com.mg4.voice.nlu.CommandPhrasesEn.shareContent("the mood", "warmer"), "guidato: nessuna parola in comune");
        for (String[] x : ch) {
            try {
                String got = com.mg4.voice.nlu.CommandPhrasesEn.choose(nlu, x[0], x[1], new StringBuilder());
                check(x[2].equals(got), "guidato inglese: libero \"" + x[0] + "\" guidato \"" + x[1] + "\" → \"" + got + "\" (atteso \"" + x[2] + "\")");
            } catch (Throwable e) { if (!isStub(e)) throw e; }
        }
        check(!com.mg4.voice.nlu.CommandPhrasesEn.all().contains("unmute"), "guidato inglese: \"unmute\" non e' nel modello");
        check(com.mg4.voice.nlu.CommandPhrasesEn.all().contains("set the temperature to twenty one"), "guidato inglese: manca la frase della temperatura");
        // avvio protetto
        check(!com.mg4.voice.svc.Avvio.step("prova", () -> { throw new IllegalStateException("x"); }), "avvio: errore non preso");
        check(com.mg4.voice.svc.Avvio.errors.contains("prova · IllegalStateException"), "avvio: riga avvio.errore senza punto e classe");
        com.mg4.voice.svc.Avvio.errors.clear();
        // pacchetto della lingua: mancante, a meta', rovinato, integro
        java.io.File pr = Files.createTempDirectory("packs").toFile();
        check("mancante".equals(com.mg4.voice.svc.Packs.checkDir(pr, "en")), "pacchetto: mancante");
        new java.io.File(pr, "lang-en.zip.part").createNewFile();
        check("a metà".equals(com.mg4.voice.svc.Packs.checkDir(pr, "en")), "pacchetto: a metà");
        java.io.File d = new java.io.File(pr, "lang-en");
        new java.io.File(d, "model/am").mkdirs(); new java.io.File(d, "model/conf").mkdirs(); new java.io.File(d, "model/graph").mkdirs();
        new java.io.File(d, ".ok").createNewFile();
        check(String.valueOf(com.mg4.voice.svc.Packs.checkDir(pr, "en")).startsWith("rovinato"), "pacchetto: rovinato non riconosciuto");
        Files.write(new java.io.File(d, "model/am/final.mdl").toPath(), new byte[]{1});
        Files.write(new java.io.File(d, "model/graph/HCLr.fst").toPath(), new byte[]{1});
        new java.io.File(d, "tts/espeak-ng-data").mkdirs();
        Files.write(new java.io.File(d, "tts/v.onnx").toPath(), new byte[]{1});
        check(String.valueOf(com.mg4.voice.svc.Packs.checkDir(pr, "en")).startsWith("rovinato: voce"), "pacchetto: voce senza tokens non riconosciuta");
        Files.write(new java.io.File(d, "tts/tokens.txt").toPath(), new byte[]{1});
        check(com.mg4.voice.svc.Packs.checkDir(pr, "en") == null, "pacchetto integro segnalato come rovinato: " + com.mg4.voice.svc.Packs.checkDir(pr, "en"));
        // testi inglesi: le frasi nuove dell'allenamento e dell'avvio sono tradotte
        try (java.io.Reader r = new java.io.InputStreamReader(new java.io.FileInputStream(app + "/assets/i18n/en.tsv"), StandardCharsets.UTF_8)) {
            com.mg4.voice.i18n.Tr.load("en", r);
            String[] must = {"Nessuna risposta", "Non ho sentito la frase. Vuoi riprovare? Con «No» questa frase si salta.",
                    "Resta in SILENZIO per 5 secondi (clima e ventola come li usi di solito)…", "(prova, non eseguito) ac.open",
                    "Dì:\n\n\"metti ventuno gradi\"", "Nuova voce disponibile"};
            for (String t : must) check(!t.equals(com.mg4.voice.i18n.Tr.t(t)), "inglese: manca la traduzione di \"" + t + "\"");
        } catch (Throwable e) { if (!isStub(e)) throw e; }
        System.out.println("    beta.18: " + (en18.length + enAct.length + 2 + ch.length + 8 + 2 + 2 + 6 + 6) + " prove (inglese, guidato, avvio protetto, pacchetto lingua, testi)"
                + (fails == f18 ? "" : ", errori: " + (fails - f18)));
        // ---- 1.0.0-beta.19: segni d'avvio senza falsi allarmi (auto 740844a3 del 08/12, auto spenta durante il caricamento)
        int f19 = fails;
        {
            String A = "8d1c2f3a-aaaa-bbbb-cccc-000000000001", B = "8d1c2f3a-aaaa-bbbb-cccc-000000000002";
            String mk = com.mg4.voice.svc.Avvio.markLine(1796738461000L, 15_000L, A, 100);
            check(com.mg4.voice.svc.Avvio.judge("1796738461617", A, 20_000L, 200) != null, "segni: segno della beta.18 (solo l'ora) contato come crash");
            check(com.mg4.voice.svc.Avvio.judge(mk, B, 20_000L, 200) != null, "segni: auto riavviata (boot diverso) contata come crash");
            check(com.mg4.voice.svc.Avvio.judge(mk, A, 20_000L, 200) == null, "segni: crash vero (stesso avvio, altro processo) non contato");
            check(com.mg4.voice.svc.Avvio.STILL_LOADING.equals(com.mg4.voice.svc.Avvio.judge(mk, A, 20_000L, 100)), "segni: caricamento in corso nello stesso processo contato come crash");
            String mk0 = com.mg4.voice.svc.Avvio.markLine(1L, 500_000L, "", 100);
            check(com.mg4.voice.svc.Avvio.judge(mk0, "", 40_000L, 200) != null, "segni senza boot_id: auto riaccesa (tempo dall'accensione piu' basso) contata come crash");
            check(com.mg4.voice.svc.Avvio.judge(mk0, "", 520_000L, 200) == null, "segni senza boot_id: crash vero non contato");
            check(com.mg4.voice.svc.Avvio.judge(mk0, "", 500_000L + 31 * 60_000L, 200) != null, "segni senza boot_id: segno di 31 minuti prima contato come crash");
            check(com.mg4.voice.svc.Avvio.judge("", A, 1L, 1) != null && com.mg4.voice.svc.Avvio.judge("v19 x y z w", A, 1L, 1) != null, "segni: segno vuoto o rotto contato come crash");
            check(com.mg4.voice.svc.Avvio.nextCount("", A, 5_000L) == 1, "segni: primo crash non vale 1");
            check(com.mg4.voice.svc.Avvio.nextCount("1 1000 " + A, A, 5_000L) == 2, "segni: secondo crash dello stesso avvio non vale 2");
            check(com.mg4.voice.svc.Avvio.nextCount("1 1000 " + A, B, 5_000L) == 1, "segni: crash di un avvio precedente sommato");
            check(com.mg4.voice.svc.Avvio.nextCount("1", A, 5_000L) == 1, "segni: conteggio della beta.18 sommato");
            // il pacchetto della lingua non si cancella piu' per i soli segni
            String svc = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/svc/AssistantService.java")), StandardCharsets.UTF_8);
            check(!svc.contains("rovinato: crash nel modello"), "segni: il pacchetto della lingua si cancella ancora per i soli segni");
            check(svc.contains("Packs.uninstall(this, \"lang-\" + lang)") && svc.contains("p.startsWith(\"rovinato\") || p.equals(\"a metà\")"),
                    "segni: sparita la cancellazione del pacchetto davvero rovinato (Packs.check)");
            // privacy: la frase iniziata dopo "Ehi MG" passa dal filtro delle frasi
            String vosk = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/audio/VoskStt.java")), StandardCharsets.UTF_8);
            check(!vosk.contains("iniziato: \\\"\" + p +") && !vosk.contains("già una frase: \\\"\" + finalText +"),
                    "privacy: frase dopo \"Ehi MG\" scritta nel log senza Privacy.utterance");
            check("<frase di 10 parole>".equals(com.mg4.voice.svc.Privacy.utterance("che cosa vedi della batteria no però jasper perché preferire")),
                    "privacy: frase lunga non nascosta");
        }
        System.out.println("    beta.19: 16 prove (segni d'avvio, privacy)" + (fails == f19 ? "" : ", errori: " + (fails - f19)));

        // ---- 1.0.0-beta.20: frasi corte non capite in chiaro nelle lingue beta; proposta del pacchetto italiano
        int f20 = fails;
        {
            check("the situation open".equals(com.mg4.voice.svc.Privacy.unknownUtterance("the situation open", "en")), "privacy b20: frase inglese corta non capita nascosta");
            check("allume la lumière du coffre".equals(com.mg4.voice.svc.Privacy.unknownUtterance("allume la lumière du coffre", "fr")), "privacy b20: frase francese di 5 parole nascosta");
            check("<frase di 6 parole>".equals(com.mg4.voice.svc.Privacy.unknownUtterance("so what are we doing tonight", "en")), "privacy b20: frase inglese di 6 parole in chiaro");
            check("<frase di 3 parole>".equals(com.mg4.voice.svc.Privacy.unknownUtterance("andiamo da mario", "it")), "privacy b20: in italiano la frase corta senza comando resta in chiaro");
            check("<frase di 2 parole>".equals(com.mg4.voice.svc.Privacy.unknownUtterance("hello jasper", "de")), "privacy b20: lingua non beta in chiaro");
            check(com.mg4.voice.svc.Privacy.clean("[nlu] \"call 3 4 7 1 2 3 4\" → non capito").contains("<numero>"), "privacy b20: numero non coperto da clean");
            String svc = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/svc/AssistantService.java")), StandardCharsets.UTF_8);
            check(svc.contains("Privacy.unknownUtterance(text, com.mg4.voice.i18n.Tr.lang())"), "privacy b20: riga [nlu] dei non capiti senza unknownUtterance");
            check(com.mg4.voice.svc.Packs.offerItalianPack("it", false, false), "pacchetto it b20: non proposto a chi usa il riconoscimento di sistema");
            check(!com.mg4.voice.svc.Packs.offerItalianPack("it", true, false) && !com.mg4.voice.svc.Packs.offerItalianPack("it", false, true),
                    "pacchetto it b20: proposto a chi ha gia' il modello");
            check(!com.mg4.voice.svc.Packs.offerItalianPack("en", false, false), "pacchetto it b20: proposto in un'altra lingua");
        }
        System.out.println("    beta.20: 10 prove (frasi non capite in chiaro, pacchetto italiano)" + (fails == f20 ? "" : ", errori: " + (fails - f20)));

        // ---- 1.0.0-beta.21: verifica.lingua vera per l'italiano, avviso quando è muta, "steering wheel"
        int f21 = fails;
        {
            String noPack = com.mg4.voice.svc.Packs.italianStatus(false, false, false);
            check(noPack.startsWith("!") && noPack.contains("voce di sistema") && noPack.contains("Ehi MG"), "verifica.lingua b21: italiano senza pacchetto → \"" + noPack + "\"");
            check(!noPack.contains("✗"), "verifica.lingua b21: il copione vuole niente ✗");
            check(com.mg4.voice.svc.Packs.italianStatus(true, true, true).startsWith("✓"), "verifica.lingua b21: pacchetto presente non ✓");
            check(com.mg4.voice.svc.Packs.italianStatus(false, true, true).contains("dell'APK"), "verifica.lingua b21: build con modello nell'APK");
            check(com.mg4.voice.svc.Packs.muteHint(true, true) == null, "muta b21: avviso con la voce pronta (o ancora in caricamento)");
            check(com.mg4.voice.svc.Packs.muteHint(false, true).contains("pacchetto italiano"), "muta b21: avviso senza il pacchetto italiano");
            check(com.mg4.voice.svc.Packs.muteHint(false, false).contains("cosa manca"), "muta b21: avviso generico");
            String[] hints = {com.mg4.voice.svc.Packs.muteHint(false, true), com.mg4.voice.svc.Packs.muteHint(false, false)};
            for (String l : new String[]{"en", "fr", "pl"}) for (String h : hints) {
                String tsv = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "assets/i18n/" + l + ".tsv")), StandardCharsets.UTF_8);
                check(tsv.contains(h + "\t"), "muta b21: avviso non tradotto in " + l);
            }
            String svc = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/svc/AssistantService.java")), StandardCharsets.UTF_8);
            check(svc.contains("Packs.muteHint(ttsItalian || !ttsSettled"), "muta b21: avviso anche mentre la voce carica");
            String[][] sw = {{"steering wheel it", "accendi il volante riscaldato"}, {"steering wheel he that", "accendi il volante riscaldato"},
                    {"steering wheel heat", "accendi il volante riscaldato"}, {"turn off the steering wheel", "spegni il volante riscaldato"},
                    {"steering wheel", "volante"}};
            for (String[] x : sw) {
                String it = com.mg4.voice.nlu.LangRules.toItalian(x[0], "en");
                check(x[1].equals(it), "inglese b21: \"" + x[0] + "\" → \"" + it + "\" (atteso \"" + x[1] + "\")");
            }
            check(isAction(nlu, com.mg4.voice.nlu.LangRules.toItalian("steering wheel he that", "en"), null), "inglese b21: \"steering wheel he that\" non eseguito");
            String home = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/ui/HomeActivity.java")), StandardCharsets.UTF_8);
            check(home.contains(".setCancelable(false)") && home.contains("finestra chiusa senza scelta"), "pacchetto it b21: proposta chiudibile toccando fuori o senza log");
            String lic = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "assets/licenze.txt")), StandardCharsets.UTF_8);
            for (String k : new String[]{"GNU General Public License", "eSpeak NG", "ed530aa113046142eb5115cf2fc9157854d0ffe1", "sherpa-onnx 1.13.6",
                    "Vosk", "JNA", "Kotlin", "ONNX Runtime", "Jenny (Dioco)", "committa", "CC BY-SA 4.0", "Kokoro-82M",
                    "GNU GENERAL PUBLIC LICENSE", "Version 3, 29 June 2007", "Apache License", "Version 2.0, January 2004", "MIT License", "LICENZE.md"})
                check(lic.contains(k), "licenze b21: manca \"" + k + "\" in assets/licenze.txt");
            check(home.contains("showLicenses()") && home.contains("R.string.h_licenses"), "licenze b21: pulsante Licenze assente");
            check(new java.io.File(app, "../LICENSE").exists(), "licenze b21: manca il file LICENSE (GPL-3.0) nei sorgenti");
        }
        System.out.println("    beta.21: 41 prove (verifica.lingua, avviso se muta, steering wheel, proposta, licenze)" + (fails == f21 ? "" : ", errori: " + (fails - f21)));

        // ---- 1.0.0-beta.22: avvio più rapido (regole delle lingue e allenamento in sottofondo), tempi di "pronto"
        int f22 = fails;
        {
            check(com.mg4.voice.svc.Packs.needsLangRules("en") && com.mg4.voice.svc.Packs.needsLangRules("fr")
                    && com.mg4.voice.svc.Packs.needsLangRules("pl"), "avvio b22: regole non caricate per en/fr/pl");
            check(!com.mg4.voice.svc.Packs.needsLangRules("it") && !com.mg4.voice.svc.Packs.needsLangRules("de"),
                    "avvio b22: regole caricate in italiano");
            String svc = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/svc/AssistantService.java")), StandardCharsets.UTF_8);
            int a18 = svc.indexOf("private void selfCheck18()"), b18 = svc.indexOf("private void backgroundChecks()");
            check(a18 > 0 && b18 > a18 && !svc.substring(a18, b18).contains("LangRules.") && !svc.substring(a18, b18).contains("TrainingLog.check"),
                    "avvio b22: selfCheck18 tocca ancora LangRules o TrainingLog sul thread principale");
            int a15 = svc.indexOf("private void selfCheck15()");
            int b15 = svc.indexOf("private void", a15 + 10);
            check(a15 > 0 && !svc.substring(a15, b15).contains("LangRules."), "avvio b22: selfCheck15 tocca ancora LangRules");
            int bg = svc.indexOf("private void backgroundChecks()");
            String bgs = svc.substring(bg, svc.indexOf("static volatile long appStartMs", bg));
            check(bgs.contains("Thread.MIN_PRIORITY") && bgs.contains("Thread.sleep(45_000)") && bgs.contains("Packs.needsLangRules(lang)"),
                    "avvio b22: controlli in sottofondo senza bassa priorità o attesa");
            check(svc.contains("final boolean rules = Packs.needsLangRules(prefs.lang());"), "avvio b22: i comandi in italiano caricano le regole");
            check(svc.contains("logReady(\"voce ") && svc.contains("logReady(\"\\\"Ehi MG\\\"\")") && svc.contains("appStartMs = android.os.SystemClock.elapsedRealtime()"),
                    "avvio b22: tempi di pronto (voce, Ehi MG) assenti");
            String vk = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/audio/VoskStt.java")), StandardCharsets.UTF_8);
            check(vk.contains("Diag.event(\"avvio\", \"riconoscimento: modello caricato in "), "avvio b22: tempo del riconoscimento assente dal log");
            String lic = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "assets/licenze.txt")), StandardCharsets.UTF_8);
            check(!lic.contains("sorgenti-v"), "licenze b22: licenze.txt cita ancora le etichette sorgenti-v");
        }
        System.out.println("    beta.22: 9 prove (avvio rapido, tempi di pronto, licenze)" + (fails == f22 ? "" : ", errori: " + (fails - f22)));
        // ---- 1.0.0-beta.23: officina comune, tema dal launcher, regole comuni (aggiornamenti, Novità, copyright)
        int f23 = fails;
        {
            long now = 1_767_000_000_000L;
            check(com.mg4.voice.svc.OfficinaStato.leggiComune(null) == 0 && com.mg4.voice.svc.OfficinaStato.leggiComune("") == 0
                    && com.mg4.voice.svc.OfficinaStato.leggiComune("  ") == 0, "officina b23: chiave vuota non spenta");
            check(com.mg4.voice.svc.OfficinaStato.leggiComune("0") == 0 && com.mg4.voice.svc.OfficinaStato.leggiComune("-5") == 0,
                    "officina b23: «0» o negativo non spento");
            check(com.mg4.voice.svc.OfficinaStato.leggiComune("domani") == 0 && com.mg4.voice.svc.OfficinaStato.leggiComune("12abc") == 0,
                    "officina b23: testo non numerico non spento");
            check(!com.mg4.voice.svc.OfficinaStato.attiva(com.mg4.voice.svc.OfficinaStato.leggiComune(String.valueOf(now - 1000)), now),
                    "officina b23: data passata considerata accesa");
            check(com.mg4.voice.svc.OfficinaStato.attiva(com.mg4.voice.svc.OfficinaStato.leggiComune(" " + (now + 60_000) + " "), now),
                    "officina b23: data futura non accesa");
            check(com.mg4.voice.svc.OfficinaStato.scadenza(now, 1) == now + 86_400_000L && com.mg4.voice.svc.OfficinaStato.scadenza(now, 7) == now + 7 * 86_400_000L
                    && com.mg4.voice.svc.OfficinaStato.scadenza(now, 5) == now + 3 * 86_400_000L, "officina b23: scadenza 1/3/7 giorni sbagliata");
            check(com.mg4.voice.svc.OfficinaStato.rigaDelGiorno("2026-12-27", "2026-12-28") && !com.mg4.voice.svc.OfficinaStato.rigaDelGiorno("2026-12-28", "2026-12-28"),
                    "officina b23: più di una riga al giorno");
            check(com.mg4.voice.svc.OfficinaStato.assistenteAttivo(true, false) && !com.mg4.voice.svc.OfficinaStato.assistenteAttivo(true, true)
                    && !com.mg4.voice.svc.OfficinaStato.assistenteAttivo(false, false), "officina b23: assistente acceso in officina o ripreso se spento");
            // migrazione: Voice non ha mai avuto un'officina sua: nessuna chiave vecchia da passare (vedi OfficinaStato)
            String man = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "AndroidManifest.xml")), StandardCharsets.UTF_8);
            check(man.contains("android:name=\"mg4.officina_comune\" android:value=\"1\"") && man.contains("android.permission.WRITE_SECURE_SETTINGS"),
                    "officina b23: meta-data mg4.officina_comune o permesso assente");
            check(!man.contains("directBootAware=\"true\""), "avvio b23: un componente parte prima dello sblocco (memoria normale non leggibile)");
            String svc = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/svc/AssistantService.java")), StandardCharsets.UTF_8);
            check(svc.contains("OriginalAssistant.apply(this, !(on() && prefs.suppressOriginal()))"),
                    "officina b23: l'assistente originale non torna in officina");
            check(svc.contains("if (officinaOn) return \"officina comune\";"), "officina b23: \"Ehi MG\" ascolta in officina");

            // tema: fonte e colori
            check(com.mg4.voice.ui.VoiceTheme.launcher("giorno") == Boolean.TRUE && com.mg4.voice.ui.VoiceTheme.launcher("notte") == Boolean.FALSE
                    && com.mg4.voice.ui.VoiceTheme.launcher("") == null && com.mg4.voice.ui.VoiceTheme.launcher(null) == null
                    && com.mg4.voice.ui.VoiceTheme.launcher("GIORNO") == null, "tema b23: valori della chiave del launcher");
            check(!com.mg4.voice.ui.VoiceTheme.decideNight("giorno", 1) && com.mg4.voice.ui.VoiceTheme.decideNight("notte", 0),
                    "tema b23: il launcher non vince sul sistema");
            check(!com.mg4.voice.ui.VoiceTheme.decideNight("", 0) && com.mg4.voice.ui.VoiceTheme.decideNight(null, 1)
                    && com.mg4.voice.ui.VoiceTheme.decideNight("boh", -1), "tema b23: senza launcher non segue il sistema (o la notte di sempre)");
            check("launcher".equals(com.mg4.voice.ui.VoiceTheme.decideSource("notte", 0)) && "sistema".equals(com.mg4.voice.ui.VoiceTheme.decideSource("", 0))
                    && "scelta dell'app".equals(com.mg4.voice.ui.VoiceTheme.decideSource(null, -1)), "tema b23: fonte sbagliata");
            check(com.mg4.voice.ui.VoiceTheme.day(0xFFFFFFFF) != 0xFFFFFFFF && com.mg4.voice.ui.VoiceTheme.day(0xB3FFFFFF) >>> 24 == 0xB3
                    && com.mg4.voice.ui.VoiceTheme.day(0xFF05070F) == 0xFFF5F4FB && com.mg4.voice.ui.VoiceTheme.day(0x12345678) == 0x12345678,
                    "tema b23: colori del giorno");
            String home = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "java/com/mg4/voice/ui/HomeActivity.java")), StandardCharsets.UTF_8);
            check(!java.util.regex.Pattern.compile("[^(]0x[0-9A-Fa-f]{8}").matcher(home.replace("VoiceTheme.c(0x", "").replace("ENG_HASH", "")).find()
                    || home.contains("VoiceTheme.c("), "tema b23: colori fissi nella schermata principale");
            check(home.contains("R.string.h_theme_launcher") && home.contains("VoiceTheme.addListener(themeChanged)"), "tema b23: riga «segue MG4 Launcher» o cambio dal vivo assenti");

            // regole comuni: aggiornamenti e Novità
            check(com.mg4.voice.svc.RegoleAggiornamento.saltata("1.0.0-beta.23", "v1.0.0-beta.23") && !com.mg4.voice.svc.RegoleAggiornamento.saltata("", "v1.0.0-beta.23")
                    && !com.mg4.voice.svc.RegoleAggiornamento.saltata(null, "v1") && !com.mg4.voice.svc.RegoleAggiornamento.saltata("1.0.0-beta.22", "v1.0.0-beta.23"),
                    "aggiornamenti b23: «Salta questa versione»");
            check(com.mg4.voice.svc.RegoleAggiornamento.azione(true, false, null, "v2", com.mg4.voice.svc.RegoleAggiornamento.WIFI) == com.mg4.voice.svc.RegoleAggiornamento.Azione.INSTALLA
                    && com.mg4.voice.svc.RegoleAggiornamento.azione(true, false, null, "v2", com.mg4.voice.svc.RegoleAggiornamento.DATI) == com.mg4.voice.svc.RegoleAggiornamento.Azione.CHIEDI
                    && com.mg4.voice.svc.RegoleAggiornamento.azione(true, true, null, "v2", com.mg4.voice.svc.RegoleAggiornamento.WIFI) == com.mg4.voice.svc.RegoleAggiornamento.Azione.OFFICINA
                    && com.mg4.voice.svc.RegoleAggiornamento.azione(true, false, "2", "v2", com.mg4.voice.svc.RegoleAggiornamento.WIFI) == com.mg4.voice.svc.RegoleAggiornamento.Azione.SALTATA
                    && com.mg4.voice.svc.RegoleAggiornamento.azione(false, false, null, "v2", com.mg4.voice.svc.RegoleAggiornamento.WIFI) == com.mg4.voice.svc.RegoleAggiornamento.Azione.NIENTE,
                    "aggiornamenti b23: Wi-Fi/dati/officina/saltata");
            check("18.0".equals(com.mg4.voice.svc.RegoleAggiornamento.mb(18L * 1048576, java.util.Locale.US))
                    && "18,0".equals(com.mg4.voice.svc.RegoleAggiornamento.mb(18L * 1048576, java.util.Locale.ITALY)), "aggiornamenti b23: MB");
            check(com.mg4.voice.svc.NovitaRegola.rimanda(false, true, false) == null && com.mg4.voice.svc.NovitaRegola.rimanda(true, true, false) != null
                    && com.mg4.voice.svc.NovitaRegola.rimanda(false, false, false) != null && com.mg4.voice.svc.NovitaRegola.rimanda(false, true, true) != null,
                    "novità b23: mostrata in marcia, in chiamata o in officina");
            check(com.mg4.voice.car.Veicolo.stopped(1, 0f) && com.mg4.voice.car.Veicolo.stopped(1, Float.NaN) && !com.mg4.voice.car.Veicolo.stopped(1, 5f)
                    && !com.mg4.voice.car.Veicolo.stopped(-1, 0f) && !com.mg4.voice.car.Veicolo.stopped(4, 0f), "novità b23: regola «ferma in P»");

            // copyright: mai nome e cognome (eccezione: link PayPal nei README)
            String lic = new String(Files.readAllBytes(java.nio.file.Paths.get(app, "assets/licenze.txt")), StandardCharsets.UTF_8);
            check(!lic.contains("Mic" + "co") && lic.contains("© 2026 ernestomicco2026-cell e gli autori dei contributi"), "copyright b23: licenze.txt");
            int noHeader = 0;
            try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(java.nio.file.Paths.get(app, "java"))) {
                for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) w.filter(x -> x.toString().endsWith(".java"))::iterator) {
                    String t = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                    if (!t.startsWith("// SPDX-License-Identifier: GPL-3.0-or-later") || t.contains("Mic" + "co")) noHeader++;
                }
            }
            check(noHeader == 0, "copyright b23: " + noHeader + " file senza intestazione GPL o col nome");
        }
        System.out.println("    beta.23: 25 prove (officina comune, tema dal launcher, aggiornamenti, novità, copyright)" + (fails == f23 ? "" : ", errori: " + (fails - f23)));
        int f16 = fails;
        String[][] rt = {
                {"RadioService.3A111 (1)", "-1,21,26,51", "3A111 (codici da 21 spostati di uno)"},
                {"RadioService.35301 (1)", "-1,21,26,-1", "35301 (codici da 21 spostati di uno, senza logo DAB)"},
                {"RadioService.44231 (1)", "21,22,27,52", "standard (verificata)"},
                {"RadioService.4C051 (1)", "21,22,27,52", "standard (verificata)"},
                {"RadioService.48071 (1)", "21,22,27,52", "standard (verificata)"},
                {"1.0.0_EH32_SOP_TUR_20241128_2501131436 (1)", "21,22,27,52", "standard (verificata)"},
                {"1.0.0_EH32_SOP_2502201114-radiofix2 (1)", "21,22,27,52", "standard (verificata)"},
                {"1.0.1_2401301922 (1)", "21,22,27,52", "MY24 (standard + 53-57, come SWI133)"},
                {"RadioService.9Z999 (1)", "-1,-1,-1,-1", "sconosciuta: elenco, play e logo DAB disattivati"},
                {"", "-1,-1,-1,-1", "sconosciuta: elenco, play e logo DAB disattivati"}};
        for (String[] x : rt) {
            int[] c = com.mg4.voice.car.MediaClient.radioCodes(x[0]);
            String got = c[0] + "," + c[1] + "," + c[2] + "," + c[3];
            check(x[1].equals(got), "radio " + x[0] + ": codici " + got + " (attesi " + x[1] + ")");
            check(x[2].equals(com.mg4.voice.car.MediaClient.radioTableName(x[0])), "radio " + x[0] + ": nome tabella");
            boolean old = x[0].startsWith("RadioService.");
            check(com.mg4.voice.car.MediaClient.radioCheck(x[0], c, old).startsWith("✓"), "radio " + x[0] + ": verifica");
            if (x[0].startsWith("RadioService.3A111") || x[0].startsWith("RadioService.35301"))
                for (int v : c) check(v != 22 && v != 23, "radio " + x[0] + ": usa 22/23 (orderProgram)");
        }
        check(com.mg4.voice.car.MediaClient.radioCheck("RadioService.35301", new int[]{21, 22, 27, 52}, true).startsWith("✗"), "verifica 35301 con i codici nuovi non segnalata");
        check(com.mg4.voice.car.MediaClient.radioCheck("RadioService.35301", new int[]{-1, 21, 26, 51}, true).startsWith("✗"), "verifica 35301 con il logo DAB non segnalata");
        check(com.mg4.voice.car.MediaClient.radioCheck("RadioService.9Z999", new int[]{21, 22, 27, 52}, true).startsWith("✗"), "verifica radio sconosciuta con codici non segnalata");
        System.out.println("    beta.16: " + (rt.length * 3 + 3) + " prove (tabelle radio 3A111, 35301, 48071, MY24, standard, sconosciuta)"
                + (fails == f16 ? "" : ", errori: " + (fails - f16)));
        // ---- 1.0.0-beta.15
        int f15 = fails;
        int[] t3 = com.mg4.voice.car.MediaClient.radioCodes("RadioService.3A111 (1)");
        check(t3[1] == 21 && t3[2] == 26 && t3[3] == 51 && t3[0] == -1, "radio 3A111: codici sbagliati");
        int[] t4 = com.mg4.voice.car.MediaClient.radioCodes("RadioService.44231");
        check(t4[1] == 22 && t4[2] == 27 && t4[3] == 52 && t4[0] == 21, "radio 44231: codici sbagliati");
        int[] tx = com.mg4.voice.car.MediaClient.radioCodes("RadioService.9Z999");
        check(tx[0] < 0 && tx[1] < 0 && tx[2] < 0 && tx[3] < 0, "radio sconosciuta: non deve usare codici");
        check(com.mg4.voice.car.MediaClient.radioCheck("RadioService.3A111", new int[]{21, 22, 27, 52}, true).startsWith("✗"),
                "controllo radio: 3A111 con i codici nuovi non segnalata");
        check(com.mg4.voice.car.MediaClient.radioCheck("RadioService.3A111", t3, true).startsWith("✓"), "controllo radio 3A111");
        check(com.mg4.voice.audio.Mic.isSystemUpdate("com.yfve.usbupdate (uid 1000)"), "microfono: aggiornamento non riconosciuto");
        check(!com.mg4.voice.audio.Mic.isSystemUpdate("com.saicmotor.voiceservice"), "microfono: voce SAIC scambiata per aggiornamento");
        check(com.mg4.voice.svc.Diag.isNetwork(new java.io.IOException("x", new java.net.UnknownHostException("Unable to resolve host"))), "rete: nome non risolto");
        check(com.mg4.voice.svc.Diag.isNetwork(new java.net.SocketTimeoutException("timeout")), "rete: timeout");
        check(!com.mg4.voice.svc.Diag.isNetwork(new java.io.IOException("HTTP 404")), "rete: 404 scambiato per rete assente");
        check("blow_mode.blow.face.foot.window".equals(com.mg4.voice.car.VehicleApi.blowName(5)) && com.mg4.voice.car.VehicleApi.blowName(9) == null, "direzione aria: nomi");
        String[][] num = {{"twenty one", "21"}, {"set it to twenty two degrees", "set it to 22 degrees"}, {"one hundred and one", "101"},
                {"three four seven", "3 4 7"}, {"turn on one window", "turn on one window"}, {"ninety eight point five", "98 point 5"},
                {"fan to one", "fan to 1"}, {"three oh seven", "3 0 7"}, {"three four seven one too", "3 4 7 1 2"}, {"me too", "me too"}};
        for (String[] x : num) check(x[1].equals(com.mg4.voice.nlu.EnNumbers.numerize(x[0])), "numeri inglesi: \"" + x[0] + "\" → " + com.mg4.voice.nlu.EnNumbers.numerize(x[0]));
        String[][] en = {{"hey mg set the temperature to twenty one", "metti 21 gradi"}, {"i'm cold", "più caldo"}, {"turn off the ac", "spegni il clima"},
                {"turn on the air conditioning", "accendi il clima"}, {"fan to three", "ventola al 3"}, {"heat my seat", "scalda il sedile"},
                {"open the window", "apri il finestrino"}, {"close the passenger window", "chiudi il finestrino del passeggero"},
                {"turn up the volume", "alza il volume"}, {"ninety eight point five", "metti la radio 98.5"}, {"next song", "prossima canzone"},
                {"call three four seven", "chiama 3 4 7"}, {"take me home", "portami a casa"}, {"navigate to london", "naviga verso london"},
                {"what time is it", "che ore sono"}, {"could you open the window please", "apri il finestrino"}, {"thank you", "grazie"},
                {"defrost the windscreen", "accendi lo sbrinamento"}, {"what's the range", "quanta autonomia ho"}};
        for (String[] x : en) {
            String it = com.mg4.voice.nlu.LangRules.toItalian(x[0], "en");
            check(x[1].equals(it), "inglese: \"" + x[0] + "\" → \"" + it + "\" (atteso \"" + x[1] + "\")");
        }
        try {
            java.lang.reflect.Method cf = com.mg4.voice.audio.WakeWord.class.getDeclaredMethod("configure", String.class);
            cf.setAccessible(true);
            cf.invoke(null, "en");
            check(com.mg4.voice.audio.WakeWord.phrases().contains("hey mg"), "Hey MG: manca nella grammatica");
            check(com.mg4.voice.audio.WakeWord.soundScore("hey mg") >= 0.99f && com.mg4.voice.audio.WakeWord.soundScore("okay mg") >= 0.99f, "Hey MG: verifica");
            check(com.mg4.voice.audio.WakeWord.soundScore("hello and she") < 0.7f, "Hey MG: falso positivo");
            cf.invoke(null, "it");
            check(com.mg4.voice.audio.WakeWord.phrases().contains("ehi emmegi"), "Ehi MG: italiano non ripristinato");
        } catch (Throwable e) { if (!isStub(e)) { fails++; System.out.println("    ERRORE Hey MG: " + e); } }
        String[] newIt = {"arrendi riscaldamento sedile", "sbriga il parabrezza", "di alza il volume", "eh spegni il clima", "sbrina il vetro anteriore"};
        for (String x : newIt) check(isAction(nlu, x, null), "frase nuova non capita: " + x);
        String[] newQ = {"le finestre", "sedile guidatore", "volante", "ventola"};
        for (String x : newQ) {
            try { nlu.parse(x); } catch (Throwable e) { if (!isStub(e)) throw e; }
            check(com.mg4.voice.nlu.Nlu.lastWasQuestion, "domanda di chiarimento mancante: " + x);
        }
        System.out.println("    beta.15: " + (12 + num.length + en.length + 4 + newIt.length + newQ.length) + " prove (radio, rete, microfono, aria, inglese, frasi nuove)"
                + (fails == f15 ? "" : ", errori: " + (fails - f15)));
        // ---- 1.0.0-beta.14
        check(com.mg4.voice.svc.VrCall.isNoStation("com.saicmotor.voiceservice.action.get.radio.is.saved",
                new NullPointerException("Attempt to invoke virtual method 'boolean com.saicmotor.sdk.radio.bean.RadioBean.isCollection()' on a null object reference")),
                "radio senza stazione: NPE non riconosciuta");
        check(!com.mg4.voice.svc.VrCall.isNoStation("com.saicmotor.voiceservice.action.get.radio.is.playing", new NullPointerException("RadioBean")),
                "radio: NPE di un'altra lettura scambiata per 'nessuna stazione'");
        check(!com.mg4.voice.svc.VrCall.isNoStation("x.get.radio.is.saved", new IllegalStateException("RadioBean")),
                "radio: eccezione diversa da NPE scambiata per 'nessuna stazione'");
        check(com.mg4.voice.ui.ProceduresProbe.cannotStart(false, "SpeechRecognizer di sistema", 70) != null, "allenamento senza Vosk: deve fermarsi");
        check(com.mg4.voice.ui.ProceduresProbe.cannotStart(true, "Vosk", 0) != null, "allenamento senza frasi: deve fermarsi");
        check(com.mg4.voice.ui.ProceduresProbe.cannotStart(true, "Vosk", 70) == null, "allenamento pronto: deve partire");
        check(com.mg4.voice.ui.ProceduresProbe.text("nessuna frase da leggere").startsWith("Non ci sono frasi"), "testo senza frasi");
        check(com.mg4.voice.ui.ProceduresProbe.MIC_WAIT_MS == 30_000, "attesa microfono 30 s");
        check(com.mg4.voice.nlu.CommandPhrases.trainingList().size() >= 50, "elenco 'Tutti i comandi' troppo corto: "
                + com.mg4.voice.nlu.CommandPhrases.trainingList().size());
        System.out.println("    beta.14: 9 prove (radio senza stazione, allenamento che non parte, elenco dei comandi)");
        System.out.println("    beta.13: " + (acts.length + notActs.length + qs.length * 2 + 5) + " prove su frasi e tempi");
        System.out.println("    beta.10: privacy " + (priv.length + same.length) + " righe, volume " + vol.length + " casi, scritte tradotte " + done
                + (fails == 0 ? ", nessun errore" : ", errori: " + fails));
        return fails;
    }

    /** true se la frase diventa un comando per l'auto (sul computer l'Intent finto di android.jar lancia "Stub!"). */
    private static boolean isAction(com.mg4.voice.nlu.Nlu nlu, String phrase, com.mg4.voice.nlu.Nlu.Context ctx) {
        try {
            com.mg4.voice.nlu.VoiceCommand v = ctx == null ? nlu.parse(phrase) : nlu.parse(phrase, ctx);
            return v.kind == com.mg4.voice.nlu.VoiceCommand.Kind.ACTION || v.kind == com.mg4.voice.nlu.VoiceCommand.Kind.LOCAL
                    || v.kind == com.mg4.voice.nlu.VoiceCommand.Kind.QUERY;
        } catch (Throwable e) {
            return isStub(e);
        }
    }

    private static boolean isStub(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof RuntimeException && "Stub!".equals(c.getMessage())) return true;
        return false;
    }
}
