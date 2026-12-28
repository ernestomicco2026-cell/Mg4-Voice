// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.mg4.voice.car.Car;
import com.mg4.voice.car.MediaApi;
import com.mg4.voice.car.MediaClient;
import com.mg4.voice.car.VehicleApi;
import com.mg4.voice.audio.VoskStt;
import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Training;
import com.mg4.voice.svc.Vr;
import com.mg4.voice.svc.VrCall;

import java.util.ArrayList;
import java.util.List;

/**
 * Procedure di prova per tutte le funzioni, comprese quelle dell'assistente originale (assets/api.txt di
 * SaicVoiceVui): ogni passo manda una FRASE all'interprete (la stessa strada dei comandi vocali), poi
 * controlla l'effetto leggendo lo stato dell'auto. Quando lo stato non si puo' leggere, chiede conferma.
 * Le procedure che cambiano qualcosa salvano lo stato iniziale e lo rimettono alla fine.
 */
final class Procedures {

    static final class Procedure {
        final String name, hint;
        final List<GuidedCheck.Step> steps = new ArrayList<>();
        Procedure(String name, String hint) { this.name = name; this.hint = hint; }
    }

    private final Context ctx;
    private final Vr vr;

    Procedures(Context c, Vr vr) { this.ctx = c; this.vr = vr; }

    // ================================================================== elenco

    List<Procedure> all(List<GuidedCheck.Step> base) {
        List<Procedure> l = new ArrayList<>();
        Procedure p0 = new Procedure("Base", "Permessi, servizi, voce, microfono, tasto al volante");
        p0.steps.addAll(base);
        l.add(essenziale());
        l.add(p0);
        l.add(addestramento());
        l.add(addestramentoComandi());
        l.add(frasiNaturali());
        l.add(clima());
        l.add(audio());
        l.add(media());
        l.add(telefono());
        l.add(finestrini());
        l.add(frasi());
        l.add(provaVoce());
        return l;
    }

    // ================================================================== addestramento

    /** Frasi da leggere: abbastanza varie da coprire i suoni dei comandi piu' usati. */
    private static final String[][] TRAIN = {
            {"che temperatura c'è", "get.ac.cur.temp"}, {"metti ventuno gradi", "ac_temp=21"}, {"più caldo", "ac.temp.up"},
            {"più freddo", "ac.temp.down"}, {"accendi il clima", "ac.open"}, {"spegni il clima", "ac.close"},
            {"ventola al tre", "fan_level=3"}, {"scalda il sedile", "local:seat.left"}, {"accendi il volante riscaldato", "local:wheel(on"},
            {"sbrinamento", "defrost.open"}, {"alza il volume", "audio.volume.up"}, {"abbassa il volume", "audio.volume.down"},
            {"metti la radio", "radio.open"}, {"prossima stazione", "local:media.next"}, {"metti la musica", "music.play"},
            {"prossima canzone", "music.play.next"}, {"quanta autonomia ho", "get.mileage"},
            {"a che percentuale è la batteria", "get.battery.percentage"}, {"chiamate perse", "phone.missed.call"},
            {"apri il finestrino", "window.main.open"}};

    private int noiseMeasured;

    private Procedure addestramento() {
        Procedure p = new Procedure("Addestramento", "Adatta l'assistente alla tua voce e all'auto. Fallo con l'auto ferma e i finestrini chiusi; si può rifare quando vuoi");
        p.steps.add(noiseStep());
        p.steps.add(voiceLevelStep());
        p.steps.add(wakeLearn(4));
        p.steps.add(wakeTest());
        p.steps.add(falseAlarms());
        for (int k = 0; k < TRAIN.length; k++) p.steps.add(trainPhrase(TRAIN[k][0], TRAIN[k][1], k + 1, TRAIN.length));
        p.steps.add(new GuidedCheck.Step("Riepilogo", "Cosa ha imparato", (s, h) -> {
            s.detail = Training.summary(ctx);
            return GuidedCheck.Status.OK;
        }));
        p.steps.add(new GuidedCheck.Step("Azzera addestramento", "Facoltativo: cancella tutto quello che ha imparato", (s, h) -> {
            Boolean go = h.ask("Azzera", "Vuoi cancellare calibrazione, correzioni, varianti e soglia di attivazione?");
            if (!Boolean.TRUE.equals(go)) { s.detail = "non azzerato"; return GuidedCheck.Status.SKIP; }
            Training.reset(ctx);
            s.detail = "azzerato · " + Training.summary(ctx);
            return GuidedCheck.Status.OK;
        }));
        return p;
    }

    /**
     * 1.0.0-beta.7 (log 29/10: "0/6 sentite" e "voce 0, picco 0" su tre auto): prima di un passo con il microfono si
     * controlla che registri davvero. Se resta occupato il passo si salta, con la spiegazione, invece di fallire.
     */
    private String micCheck(GuidedCheck.Host h) {
        // 1.0.0-beta.14 (issue #1, log cc6ff357 30/11): con il microfono tenuto da un altro programma dell'auto la
        // beta.13 aspettava fino a 2 minuti a OGNI passo, con la schermata senza frase. Ora si aspetta una volta sola
        // (30 s), poi si spiega cosa fare e si chiede se riprovare; con "No" l'allenamento si ferma.
        if (micBlockedRecently()) return "microfono occupato (già segnalato da poco)";
        h.prompt("Microfono", com.mg4.voice.i18n.Tr.t("Controllo il microfono…"));
        String r = Training.micReady();
        long t0 = System.currentTimeMillis();
        while (r != null && !h.cancelled()) {
            long waited = System.currentTimeMillis() - t0;
            if (waited >= MIC_WAIT_MS) {
                com.mg4.voice.svc.Diag.event("allenamento", "microfono occupato dopo " + waited / 1000 + " s di attesa: " + r);
                Boolean again = h.ask(com.mg4.voice.i18n.Tr.t("Microfono occupato"), com.mg4.voice.i18n.Tr.t(MIC_BUSY_TEXT)
                        + "\n\n" + com.mg4.voice.i18n.Tr.t("Vuoi riprovare adesso?"));
                if (!Boolean.TRUE.equals(again)) {
                    micBlockedMs = System.currentTimeMillis();
                    com.mg4.voice.svc.Diag.event("allenamento", "fermato: microfono occupato, l'utente non riprova");
                    h.abort();
                    break;
                }
                t0 = System.currentTimeMillis();
                waited = 0;
            }
            h.prompt("Microfono", com.mg4.voice.i18n.Tr.t("Il microfono è usato da un altro programma dell'auto. Aspetto che si liberi…")
                    + " (" + (MIC_WAIT_MS - waited) / 1000 + " s)");
            AssistantService.holdMic(20_000);   // "Ehi MG" resta fermo: altrimenti il microfono lo prende lui
            try { Thread.sleep(3000); } catch (InterruptedException e) { break; }
            r = Training.micReady();
        }
        h.hidePrompt();
        if (r == null && System.currentTimeMillis() - t0 > 1000)
            com.mg4.voice.svc.Diag.event("configurazione", "microfono libero dopo " + (System.currentTimeMillis() - t0) / 1000 + " s di attesa");
        return r == null ? null : r + " · passo saltato: rifallo più tardi dal pulsante Allenamenti";
    }

    /**
     * 1.0.0-beta.14: quando l'utente ha detto di non riprovare, per 60 s gli altri passi non aspettano di nuovo il
     * microfono (dopo si ricontrolla: magari nel frattempo si e' liberato).
     */
    private volatile long micBlockedMs;

    boolean micBlockedRecently() { return micBlockedMs > 0 && System.currentTimeMillis() - micBlockedMs < 60_000; }

    /** Attesa del microfono libero prima di chiedere all'utente (ms). Beta.13: 120 s a ogni passo. */
    static final long MIC_WAIT_MS = 30_000;

    static final String MIC_BUSY_TEXT = "Il microfono è tenuto da un altro programma dell'auto (di solito l'assistente "
            + "originale, nei primi tempi dopo l'installazione di MG4 Voice). Spegni l'auto, aspetta che lo schermo si spenga "
            + "del tutto, riaccendila e rifai l'allenamento.";

    /**
     * 1.0.0-beta.14: perche' un allenamento non puo' partire (null = puo' partire). Solo Java puro, provata nella build.
     * Con la schermata vuota non si capiva niente (issue #1).
     */
    static String cannotStart(boolean sttReady, String sttName, int steps) {
        if (!sttReady) return "riconoscimento offline non pronto (" + sttName + ")";
        if (steps <= 0) return "nessuna frase da leggere";
        return null;
    }

    /** Testo per l'utente, dal motivo di cannotStart. */
    static String cannotStartText(String why) {
        if (why != null && why.startsWith("nessuna frase"))
            return "Non ci sono frasi da leggere in questo allenamento. Riavvia l'app; se succede ancora, scrivilo nel gruppo.";
        return "Il riconoscimento vocale non è ancora pronto: serve il pacchetto della lingua, che si scarica da internet. "
                + "Collega l'auto a internet, aspetta qualche minuto e riprova.";
    }

    /** Rumore di fondo: 5 s di silenzio (anche nella configurazione iniziale). */
    GuidedCheck.Step noiseStep() {
        return new GuidedCheck.Step("Rumore di fondo", "5 secondi di silenzio", (s, h) -> {
            AssistantService.holdMic(9000);
            Thread.sleep(400);
            String busy = micCheck(h);
            if (busy != null) { s.detail = busy; return GuidedCheck.Status.SKIP; }
            h.prompt("Rumore di fondo", "Resta in SILENZIO per 5 secondi (clima e ventola come li usi di solito)…");
            int[] m = Training.measure(5000);
            h.hidePrompt();
            noiseMeasured = m[0];
            s.detail = "rumore tipico " + m[0] + " · massimo " + m[1];
            return m[1] > 0 ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    /** Livello della voce: 5 s di parlato, salva la calibrazione. */
    GuidedCheck.Step voiceLevelStep() {
        return new GuidedCheck.Step("Livello della tua voce", "5 secondi di parlato", (s, h) -> {
            AssistantService.holdMic(9000);
            Thread.sleep(400);
            String busy = micCheck(h);
            if (busy != null) { s.detail = busy; return GuidedCheck.Status.SKIP; }
            h.prompt("Livello della voce", "Leggi ad alta voce, con il tono che userai in auto:\n\n"
                    + "\"Ciao MG, metti ventuno gradi e alza il volume della radio\"");
            int[] m = Training.measure(5000);
            h.hidePrompt();
            Training.saveMic(ctx, noiseMeasured, m[2]);
            s.detail = "voce " + m[2] + " (picco " + m[1] + ") · rumore " + noiseMeasured + " · " + Training.summary(ctx);
            return m[2] > Math.max(300, noiseMeasured * 2) ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    /** Allenamento veloce della configurazione iniziale: le frasi piu' usate, una alla volta. */
    static final String[][] QUICK = {
            {"metti ventuno gradi", "ac_temp=21"}, {"più caldo", "ac.temp.up"}, {"accendi il clima", "ac.open"},
            {"ventola al tre", "fan_level=3"}, {"scalda il sedile", "local:seat.left"}, {"alza il volume", "audio.volume.up"},
            {"metti la radio", "radio.open"}, {"prossima canzone", "music.play.next"}, {"quanta autonomia ho", "get.mileage"},
            {"apri il finestrino", "window.main.open"}};

    List<GuidedCheck.Step> quickTraining() {
        List<GuidedCheck.Step> l = new ArrayList<>();
        for (int k = 0; k < QUICK.length; k++) l.add(trainPhrase(QUICK[k][0], QUICK[k][1], k + 1, QUICK.length));
        return l;
    }

    GuidedCheck.Step wakeQuick() { return wakeLearn(2); }

    /**
     * Addestramento di TUTTI i comandi dell'elenco (circa 70 frasi): ogni frase si legge una volta (due se non
     * viene capita) e le storpiature della tua voce diventano correzioni. Si puo' interrompere quando si vuole:
     * quello che ha imparato resta.
     */
    Procedure addestramentoComandi() {
        Procedure p = new Procedure("Addestramento comandi (tutti)", "Leggi tutti i comandi dell'elenco, uno alla volta (circa 10 minuti). Auto ferma; puoi fermarti quando vuoi");
        List<String> list = com.mg4.voice.nlu.CommandPhrases.trainingList();
        for (int k = 0; k < list.size(); k++) p.steps.add(trainPhrase(list.get(k), null, k + 1, list.size()));
        p.steps.add(new GuidedCheck.Step("Riepilogo", "Cosa ha imparato", (s, h) -> {
            s.detail = Training.summary(ctx);
            return GuidedCheck.Status.OK;
        }));
        return p;
    }

    /**
     * Una frase dell'addestramento: la leggi, e se viene capita male (o non capita) la riprovi una volta;
     * se anche la seconda va male, si impara la correzione "come la sento" → "cosa volevi dire".
     * expected = pezzo che deve comparire nella descrizione del comando; null = quello della frase stessa.
     */
    private GuidedCheck.Step trainPhrase(final String phrase, final String expected, final int idx, final int tot) {
        return new GuidedCheck.Step("Frase: \"" + phrase + "\"", "Leggila: se capisce male la riprovi, poi impara la correzione", (s, h) -> {
            // 1.0.0-beta.14: una riga per frase con indice ed esito (issue #1)
            GuidedCheck.Status st = GuidedCheck.Status.FAIL;
            try {
                st = trainPhraseRun(s, h, phrase, expected, idx == 1);
                return st;
            } finally {
                com.mg4.voice.svc.Diag.event("allenamento", "frase " + idx + "/" + tot + " \"" + phrase + "\" → " + st);
            }
        });
    }

    private GuidedCheck.Status trainPhraseRun(GuidedCheck.Step s, GuidedCheck.Host h, String phrase, String expected,
                                              boolean first) throws Exception {
        // 1.0.0-beta.13: se il microfono era occupato poco fa si aspetta che si liberi (prima: "non ho sentito nulla");
        // 1.0.0-beta.14: alla prima frase si controlla sempre (anche il microfono "a zero", che si apre ma non registra)
        if (first || micBlockedRecently() || com.mg4.voice.audio.Mic.busyRecently(60_000)) {
            AssistantService.holdMic(9000);
            Thread.sleep(400);
            String busy = micCheck(h);
            if (busy != null) { s.detail = busy; return GuidedCheck.Status.SKIP; }
        }
        String want = expected != null ? expected : AssistantService.runPhrase(phrase, false, false).what;
        String lastHeardFree = null;
        int noAnswer = 0;
        for (int attempt = 1; attempt <= 2 && !h.cancelled(); attempt++) {
            AssistantService.PhraseResult r = listenDry(h, (attempt == 1 ? "Dì:" : "Non ho capito bene. Ripeti:") + "\n\n\"" + phrase + "\"");
            // 1.0.0-beta.18 (issue #3, auto 3920b5d0): nessuna risposta entro il tempo massimo (ascolto non partito,
            // voce non sentita). Prima si usava il testo della frase precedente e il passo restava fermo: ora si dice
            // cosa e' successo e si chiede se riprovare o saltare la frase.
            if (r == null) {
                noAnswer++;
                com.mg4.voice.svc.Diag.event("allenamento", "nessuna risposta in " + LISTEN_MAX_MS / 1000 + " s (" + noAnswer + "ª volta)"
                        + " · riconoscimento " + (AssistantService.sttReady() ? "pronto" : "NON pronto"));
                Boolean again = noAnswer <= 2 ? h.ask(com.mg4.voice.i18n.Tr.t("Nessuna risposta"),
                        com.mg4.voice.i18n.Tr.t("Non ho sentito la frase. Vuoi riprovare? Con «No» questa frase si salta.")) : Boolean.FALSE;
                if (Boolean.TRUE.equals(again)) { attempt--; continue; }
                s.detail = "saltata: nessuna risposta";
                return GuidedCheck.Status.SKIP;
            }
            String free = VoskStt.lastFree == null ? "" : VoskStt.lastFree.trim();
            com.mg4.voice.svc.TrainingLog.phrase("comando", phrase, want, free, VoskStt.lastGrammar, r == null ? null : r.what,
                    r != null && r.what != null && want != null && r.what.contains(want), attempt, false);
            if (r != null && r.what != null && want != null && r.what.contains(want)) {
                s.detail = (attempt == 1 ? "capita" : "capita al 2° tentativo") + ": sentito \"" + free + "\""
                        + (VoskStt.lastGrammar.isEmpty() ? "" : " · guidato \"" + VoskStt.lastGrammar + "\"");
                return GuidedCheck.Status.OK;
            }
            if (!free.isEmpty()) lastHeardFree = free;
        }
        if (lastHeardFree == null) { s.detail = "non ho sentito nulla"; return GuidedCheck.Status.FAIL; }
        // si impara solo se quello che ha sentito non e' gia' un altro comando valido
        AssistantService.PhraseResult other = AssistantService.runPhrase(lastHeardFree, false, false);
        if (other.kind != com.mg4.voice.nlu.VoiceCommand.Kind.UNKNOWN
                && other.kind != com.mg4.voice.nlu.VoiceCommand.Kind.SMALLTALK) {
            s.detail = "confusa con un altro comando: sentito \"" + lastHeardFree + "\" → " + other.what + " (non imparata)";
            return GuidedCheck.Status.FAIL;
        }
        Training.addCorrection(ctx, lastHeardFree, phrase);
        com.mg4.voice.svc.TrainingLog.markLearned();
        s.detail = "imparato: \"" + lastHeardFree + "\" = \"" + phrase + "\"";
        return GuidedCheck.Status.OK;
    }

    /**
     * "Ehi MG", "Hey MG" e "Ciao MG", 4 volte ciascuna, con l'ascolto VERO ma la verifica permissiva: si misura
     * quanto la tua voce somiglia alla frase per il riconoscimento completo e si mette la soglia appena sotto il
     * tuo valore piu' basso (tra 0,40 e 0,60).
     */
    private GuidedCheck.Step wakeLearn(final int reps) {
        return new GuidedCheck.Step("Impara \"Ehi MG\" / \"Hey MG\" / \"Ciao MG\"", "Ognuna " + reps + " volte, quando te lo chiede", (s, h) -> {
            StringBuilder d = new StringBuilder();
            float minScore = 1f;
            int heard = 0, tot = 0;
            AssistantService.holdMic(9000);
            String busy = micCheck(h);
            if (busy != null) { s.detail = busy; return GuidedCheck.Status.SKIP; }
            com.mg4.voice.audio.WakeWord.trainingMode = true;
            try {
                AssistantService.holdMic(300);   // riavvia l'ascolto in modalita' addestramento
                GuidedCheck.waitFor(AssistantService::wakeRunning, 8000);
                for (String word : wakeWords()) {
                    for (int i = 1; i <= reps && !h.cancelled(); i++) {
                        tot++;
                        long t0 = System.currentTimeMillis();
                        h.prompt("Parola di attivazione", "Dì: \"" + word + "\"  (" + i + " di " + reps + ")\n\npoi resta in silenzio un attimo");
                        GuidedCheck.waitFor(() -> AssistantService.lastWakeMs > t0, 10000);
                        h.hidePrompt();
                        boolean hit = AssistantService.lastWakeMs > t0;
                        if (hit) {
                            heard++;
                            float sc = com.mg4.voice.audio.WakeWord.lastHitScore;
                            minScore = Math.min(minScore, sc);
                            d.append("· ").append(word).append(' ').append(String.format(java.util.Locale.ROOT, "%.2f", sc)).append(' ');
                        } else d.append("· ").append(word).append(": non sentita ");
                        Thread.sleep(1200);
                        AssistantService.closeOverlay();
                        Thread.sleep(2600);   // la parola di attivazione riparte
                    }
                }
            } finally {
                com.mg4.voice.audio.WakeWord.trainingMode = false;
                AssistantService.holdMic(300);
            }
            if (heard >= 3) Training.setWakeVerify(ctx, Math.max(0.40f, Math.min(0.60f, minScore - 0.05f)));
            s.detail = heard + "/" + tot + " sentite " + d.toString().trim() + " · " + Training.summary(ctx);
            return heard >= tot * 2 / 3 ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    /**
     * 1.0.0-beta.18 (issue #3, auto 3920b5d0): in inglese si allenano le frasi inglesi della parola di attivazione
     * (prima anche "Ehi MG" e "Ciao MG", che il modello inglese non conosce: "Ciao MG" non sentita). Le altre lingue
     * come prima.
     */
    static String[] wakeWords() {
        if ("en".equals(com.mg4.voice.i18n.Tr.lang())) return new String[]{"Hey MG", "Hi MG", "Okay MG"};
        return new String[]{"Ehi MG", "Hey MG", "Ciao MG"};
    }

    /** Prova vera: con l'ascolto normale, "Ehi MG", "Hey MG" e "Ciao MG" devono aprire l'assistente. */
    private GuidedCheck.Step wakeTest() {
        return new GuidedCheck.Step("Prova attivazione", "Dì \"Ehi MG\", \"Hey MG\" e \"Ciao MG\"", (s, h) -> {
            AssistantService.holdMic(300);   // riavvia l'ascolto con le varianti e la soglia nuove
            GuidedCheck.waitFor(AssistantService::wakeRunning, 8000);
            if (!AssistantService.wakeRunning()) { s.detail = "parola di attivazione non in ascolto"; return GuidedCheck.Status.FAIL; }
            int ok = 0;
            StringBuilder d = new StringBuilder();
            String[] words = wakeWords();
            for (String w : words) {
                long t0 = System.currentTimeMillis();
                h.prompt("Prova attivazione", "Dì: \"" + w + "\" e poi resta in silenzio (hai 12 secondi)");
                GuidedCheck.waitFor(() -> AssistantService.lastWakeMs > t0, 12000);
                h.hidePrompt();
                boolean hit = AssistantService.lastWakeMs > t0;
                if (hit) ok++;
                d.append(w).append(hit ? " sì" : " NO").append("  ");
                Thread.sleep(1500);
                AssistantService.closeOverlay();
                Thread.sleep(2500);
            }
            s.detail = d.toString().trim();
            return ok == words.length ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    /**
     * 60 secondi di conversazione o radio SENZA dire "Ehi MG". Se scatta per errore, la soglia sale appena sopra
     * la confidenza dell'attivazione sbagliata (ma mai sopra la tua voce vera, se e' gia' stata misurata).
     */
    private GuidedCheck.Step falseAlarms() {
        return new GuidedCheck.Step("Falsi allarmi (60 s)", "Parla normalmente o tieni la radio accesa, SENZA dire Ehi MG", (s, h) -> {
            AssistantService.holdMic(300);
            GuidedCheck.waitFor(AssistantService::wakeRunning, 8000);
            h.prompt("Falsi allarmi", "Per 60 secondi parla normalmente (anche con un passeggero) o lascia la radio accesa.\n"
                    + "NON dire \"Ehi MG\", \"Hey MG\" né \"Ciao MG\".");
            long end = System.currentTimeMillis() + 60000, last = AssistantService.lastWakeMs;
            int count = 0;
            float worst = 0f;
            while (System.currentTimeMillis() < end && !h.cancelled()) {
                if (AssistantService.lastWakeMs != last) {
                    last = AssistantService.lastWakeMs;
                    count++;
                    worst = Math.max(worst, com.mg4.voice.audio.WakeWord.lastHitScore);
                    Thread.sleep(800);
                    AssistantService.closeOverlay();
                }
                Thread.sleep(200);
            }
            h.hidePrompt();
            if (count == 0) { s.detail = "nessuna attivazione per errore · soglia " + String.format(java.util.Locale.ROOT, "%.2f", Training.wakeVerify); return GuidedCheck.Status.OK; }
            float nu = Math.min(0.9f, worst + 0.03f);
            Training.setWakeVerify(ctx, nu);
            AssistantService.holdMic(300);
            s.detail = count + " attivazioni per errore (confidenza fino a " + String.format(java.util.Locale.ROOT, "%.2f", worst)
                    + ") · soglia alzata a " + String.format(java.util.Locale.ROOT, "%.2f", Training.wakeVerify)
                    + " · rifai \"Prova attivazione\" per controllare che ti senta ancora";
            return GuidedCheck.Status.FAIL;
        });
    }

    /** Apre l'ascolto in prova (non esegue), mostra l'istruzione e restituisce cosa e' stato capito. */
    /** 1.0.0-beta.18: attesa massima di una frase dell'allenamento (ascolto + risposta). */
    static final long LISTEN_MAX_MS = 15_000;

    private AssistantService.PhraseResult listenDry(GuidedCheck.Host h, String instruction) throws InterruptedException {
        AssistantService.PhraseResult before = AssistantService.lastResult;
        // 1.0.0-beta.18: niente testo vecchio se l'ascolto non parte (VoskStt lo azzera anche a ogni ascolto)
        VoskStt.lastFree = "";
        VoskStt.lastGrammar = "";
        AssistantService.dryRunNext = true;
        h.prompt("Addestramento", instruction);
        Intent i = new Intent(ctx, AssistantService.class).setAction(AssistantService.ACTION_OPEN);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        GuidedCheck.waitFor(() -> AssistantService.lastResult != before, LISTEN_MAX_MS);
        h.hidePrompt();
        AssistantService.dryRunNext = false;
        AssistantService.PhraseResult r = AssistantService.lastResult;
        Thread.sleep(1200);
        AssistantService.closeOverlay();
        Thread.sleep(800);
        return r == before ? null : r;
    }

    // ================================================================== frasi naturali (0.9.0)

    /** {situazione, cosa deve capire, frase "da manuale" da imparare se non capisce}. */
    private static final String[][] NATURALI = {
            {"Hai FREDDO in macchina.", "ac.temp.up", "alza la temperatura"},
            {"Hai CALDO in macchina.", "ac.temp.down", "abbassa la temperatura"},
            {"Il vetro davanti è APPANNATO.", "defrost.open", "accendi lo sbrinamento"},
            {"C'è TROPPA ARIA dalle bocchette.", "fan.down", "abbassa la ventola"},
            {"Vuoi scaldarti il SEDILE.", "local:seat.left", "scalda il sedile"},
            {"Hai le MANI FREDDE sul volante.", "local:wheel(on", "accendi il volante riscaldato"},
            {"La musica è TROPPO ALTA.", "audio.volume.down", "abbassa il volume"},
            {"NON SENTI bene la musica.", "audio.volume.up", "alza il volume"},
            {"Vuoi SILENZIO un attimo.", "audio.mute", "muto"},
            {"La canzone NON TI PIACE.", "music.play.next", "prossima canzone"},
            {"Vuoi ascoltare la RADIO.", "radio.open", "metti la radio"},
            {"Vuoi sapere se ce la fai ad ARRIVARE.", "get.mileage", "quanta autonomia ho"},
            {"Vuoi sapere quanta BATTERIA hai.", "get.battery.percentage", "a che percentuale è la batteria"},
            {"Vuoi ABBASSARE il tuo finestrino.", "window.main.open", "apri il finestrino"}};

    /**
     * Il tuo modo di parlare: per ogni situazione dici la frase COME TI VIENE, poi in un altro modo. Non esegue
     * niente. Se non capisce, impara la tua frase (come la sente) = il comando giusto; le registrazioni vanno nei
     * log, cosi' le regole si allargano alle frasi che usi davvero.
     */
    Procedure frasiNaturali() {
        Procedure p = new Procedure("Addestramento frasi naturali",
                "Per ogni situazione dì la frase come ti viene, poi in un altro modo. Non esegue niente; impara il tuo modo di parlare");
        for (final String[] n : NATURALI) {
            p.steps.add(new GuidedCheck.Step(n[0], "Due modi di dirlo", (s, h) -> {
                StringBuilder d = new StringBuilder();
                int understood = 0;
                for (int round = 1; round <= 2 && !h.cancelled(); round++) {
                    String instr = n[0] + "\n\n" + (round == 1 ? "Dillo come ti viene, come parleresti a una persona."
                            : "Ora dillo in un ALTRO modo.");
                    AssistantService.PhraseResult r = listenDry(h, instr);
                    String free = VoskStt.lastFree == null ? "" : VoskStt.lastFree.trim();
                    if (r == null || free.isEmpty()) { d.append(round).append(") niente  "); continue; }
                    boolean ok = r.what != null && r.what.contains(n[1]);
                    com.mg4.voice.svc.TrainingLog.phrase("naturale", n[0], n[1], free, VoskStt.lastGrammar, r.what, ok, round, false);
                    if (ok) { understood++; d.append(round).append(") \"").append(free).append("\" capita  "); continue; }
                    AssistantService.PhraseResult other = AssistantService.runPhrase(free, false, false);
                    boolean isOther = other.kind != com.mg4.voice.nlu.VoiceCommand.Kind.UNKNOWN
                            && other.kind != com.mg4.voice.nlu.VoiceCommand.Kind.SMALLTALK
                            && other.kind != com.mg4.voice.nlu.VoiceCommand.Kind.END;
                    if (isOther) { d.append(round).append(") \"").append(free).append("\" → ").append(other.what).append(" (confusa, non imparata)  "); continue; }
                    Training.addCorrection(ctx, free, n[2]);
                    com.mg4.voice.svc.TrainingLog.markLearned();
                    understood++;
                    d.append(round).append(") \"").append(free).append("\" imparata  ");
                }
                com.mg4.voice.svc.Diag.event("naturale", n[0] + " " + d.toString().trim());
                s.detail = d.toString().trim();
                return understood == 2 ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
            }));
        }
        p.steps.add(new GuidedCheck.Step("Riepilogo", "Cosa ha imparato", (s, h) -> {
            s.detail = Training.summary(ctx);
            return GuidedCheck.Status.OK;
        }));
        return p;
    }

    // ================================================================== prova essenziale (0.9.0)

    /**
     * I comandi che devono funzionare SEMPRE (obiettivo 100%): si dicono a voce, si ESEGUONO davvero e, dove si
     * puo', si controlla l'effetto sull'auto. Due tentativi per frase. Alla fine il clima torna com'era e il
     * riepilogo dice la percentuale e cosa non e' andato.
     */
    private static final String[][] ESSENZIALI = {
            // {frase da dire, cosa deve capire, controllo sull'auto (null = basta capire)}
            {"accendi il clima", "ac.open", "clima.on"},
            {"metti ventuno gradi", "ac_temp=21", "temp.21"},
            {"più caldo", "ac.temp.up", "temp.22"},
            {"più freddo", "ac.temp.down", "temp.21"},
            {"ventola al tre", "fan_level=3", "fan.3"},
            {"alza la ventola", "fan.up", "fan.4"},
            {"sbrinamento", "defrost.open", "defrost.1"},
            {"spegni lo sbrinamento", "defrost.close", "defrost.0"},
            {"scalda il sedile", "local:seat.left", "seat.on"},
            {"spegni i sedili", "local:seat.both(off", "seat.off"},
            {"accendi il volante riscaldato", "local:wheel(on", "wheel.on"},
            {"spegni il volante", "local:wheel(off", "wheel.off"},
            {"alza il volume", "audio.volume.up", null},
            {"abbassa il volume", "audio.volume.down", null},
            {"metti la radio", "radio.open", null},
            {"prossima stazione", "local:media.next", null},
            {"quanta autonomia ho", "get.mileage", null},
            {"a che percentuale è la batteria", "get.battery.percentage", null},
            {"che temperatura c'è", "get.ac.cur.temp", null},
            {"chiamate perse", "phone.missed.call", null},
            // come si parla davvero
            {"fa un freddo cane", "ac.temp.up", null},
            {"si muore di caldo", "ac.temp.down", null},
            {"la musica è troppo alta", "audio.volume.down", null},
            {"il vetro è appannato", "defrost.open", null},
            {"spegni il clima", "ac.close", "clima.off"}};

    private int essOk, essTot;
    private final StringBuilder essBad = new StringBuilder();

    Procedure essenziale() {
        Procedure p = new Procedure("Prova essenziale (100%)",
                "I comandi più importanti, detti a voce ed ESEGUITI davvero (anche 4 frasi come si parla). Auto ferma; alla fine il clima torna com'era");
        p.steps.add(new GuidedCheck.Step("Stato iniziale", "Memorizza il clima com'è adesso", (s, h) -> {
            essOk = 0; essTot = 0; essBad.setLength(0);
            VehicleApi.State v = veh();
            t0 = v.acTemp; h0 = v.hvacPower; f0 = v.fanLevel; ac0 = v.acOn; auto0 = v.autoOn; def0 = v.defrostOn;
            loop0 = v.loopMode; sl0 = v.seatLeft; sr0 = v.seatRight; wh0 = v.wheelHeat;
            s.detail = climaState();
            return v.connected ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        }));
        p.steps.add(countWake(wakeTest()));
        for (final String[] e : ESSENZIALI) p.steps.add(essStep(e[0], e[1], e[2]));
        p.steps.add(new GuidedCheck.Step("Ripristino", "Rimette il clima com'era all'inizio", (s, h) -> {
            Car car = Car.get(ctx);
            VehicleApi v = car.vehicle;
            if (h0 == 1 && veh().hvacPower != 1) { v.setHvacPower(true); Thread.sleep(1500); }
            if (t0 >= 17) { v.setDriverTemp(t0); Thread.sleep(1200); }
            if (f0 > 0 && f0 < 15) { v.setFanLevel(f0); Thread.sleep(1200); }
            if (def0 >= 0 && veh().defrostOn >= 0 && veh().defrostOn != def0) { v.toggleFrontDefrost(); Thread.sleep(1200); }
            if (sl0 > 0) car.run("seat.left", String.valueOf(sl0));
            if (sr0 > 0) car.run("seat.right", String.valueOf(sr0));
            if (wh0 > 0 && veh().wheelHeat == 0) v.toggleWheelHeat();
            if (h0 == 0 && veh().hvacPower == 1) { Thread.sleep(1500); v.setHvacPower(false); }
            Thread.sleep(2500);
            s.detail = "ora: " + climaState();
            return GuidedCheck.Status.OK;
        }));
        p.steps.add(new GuidedCheck.Step("Risultato", "Obiettivo: 100%", (s, h) -> {
            int pct = essTot == 0 ? 0 : Math.round(essOk * 100f / essTot);
            s.detail = essOk + "/" + essTot + " = " + pct + "%" + (essBad.length() > 0 ? " · da sistemare: " + essBad : " · tutto ok!");
            return essOk == essTot ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        }));
        return p;
    }

    /** La prova di "Ehi MG" conta nel punteggio. */
    private GuidedCheck.Step countWake(final GuidedCheck.Step inner) {
        return new GuidedCheck.Step(inner.title, inner.hint, (s, h) -> {
            GuidedCheck.Status st = inner.run.run(s, h);
            essTot++;
            if (st == GuidedCheck.Status.OK) essOk++;
            else essBad.append(essBad.length() == 0 ? "" : " · ").append("attivazione (").append(s.detail).append(')');
            return st;
        });
    }

    /** Una frase essenziale: la dici, viene eseguita, si controlla l'auto. Fino a 2 tentativi. */
    private GuidedCheck.Step essStep(final String phrase, final String want, final String check) {
        return new GuidedCheck.Step("Dì: \"" + phrase + "\"", "Si esegue davvero" + (check != null ? " e si controlla l'auto" : ""), (s, h) -> {
            essTot++;
            String heard = "", what = "";
            for (int attempt = 1; attempt <= 2 && !h.cancelled(); attempt++) {
                AssistantService.PhraseResult r = listenRun(h, (attempt == 1 ? "Dì:" : "Non era giusto. Ripeti:") + "\n\n\"" + phrase + "\"");
                heard = r == null ? "(niente)" : r.text;
                what = r == null ? "-" : r.what;
                com.mg4.voice.svc.TrainingLog.phrase("essenziale", phrase, want, VoskStt.lastFree, VoskStt.lastGrammar,
                        r == null ? null : r.what, r != null && r.what != null && r.what.contains(want), attempt, false);
                if (r == null || r.what == null || !r.what.contains(want)) continue;
                boolean car = check == null || carIs(check);
                if (!car) { GuidedCheck.waitFor(() -> carIs(check), 4000); car = carIs(check); }
                s.detail = (attempt == 1 ? "ok" : "ok al 2° tentativo") + " · sentito \"" + heard + "\" → " + what
                        + (check != null ? " · auto: " + (car ? "fatto" : "NON cambiata") : "");
                if (car) { essOk++; return GuidedCheck.Status.OK; }
                essBad.append(essBad.length() == 0 ? "" : " · ").append('"').append(phrase).append("\" (capito ma l'auto non ha eseguito)");
                return GuidedCheck.Status.FAIL;
            }
            s.detail = "NON capita · sentito \"" + heard + "\" → " + what;
            essBad.append(essBad.length() == 0 ? "" : " · ").append('"').append(phrase).append("\" → sentito \"").append(heard).append('"');
            return GuidedCheck.Status.FAIL;
        });
    }

    private boolean carIs(String check) {
        VehicleApi.State v = veh();
        switch (check) {
            case "clima.on": return v.hvacPower == 1 || v.acOn == 1;
            case "clima.off": return v.hvacPower == 0;
            case "temp.21": return v.acTemp == 21;
            case "temp.22": return v.acTemp == 22;
            case "fan.3": return v.fanLevel == 3;
            case "fan.4": return v.fanLevel == 4;
            case "defrost.1": return v.defrostOn == 1;
            case "defrost.0": return v.defrostOn == 0;
            case "seat.on": return v.seatLeft > 0;
            case "seat.off": return v.seatLeft == 0 && v.seatRight == 0;
            case "wheel.on": return v.wheelHeat > 0;
            case "wheel.off": return v.wheelHeat == 0;
            default: return true;
        }
    }

    /** Apre l'ascolto VERO (esegue il comando), aspetta che finisca di rispondere e chiude. */
    private AssistantService.PhraseResult listenRun(GuidedCheck.Host h, String instruction) throws InterruptedException {
        AssistantService.PhraseResult before = AssistantService.lastResult;
        AssistantService.dryRunNext = false;
        h.prompt("Prova essenziale", instruction);
        Intent i = new Intent(ctx, AssistantService.class).setAction(AssistantService.ACTION_OPEN);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        GuidedCheck.waitFor(() -> AssistantService.lastResult != before, 15000);
        h.hidePrompt();
        AssistantService.PhraseResult r = AssistantService.lastResult;
        Thread.sleep(700);
        GuidedCheck.waitFor(() -> !AssistantService.speaking(), 6000);
        Thread.sleep(400);
        AssistantService.closeOverlay();
        Thread.sleep(900);
        return r == before ? null : r;
    }

    // ================================================================== clima

    private int t0 = -1, h0 = -1, f0 = -1, ac0 = -1, auto0 = -1, def0 = -1, loop0 = -1, sl0 = -1, sr0 = -1, wh0 = -1;

    private Procedure clima() {
        Procedure p = new Procedure("Clima", "Auto ferma. Ogni comando viene verificato leggendo il clima; alla fine torna tutto com'era");
        p.steps.add(new GuidedCheck.Step("Stato iniziale", "Memorizza il clima com'è adesso", (s, h) -> {
            VehicleApi.State v = veh();
            t0 = v.acTemp; h0 = v.hvacPower; f0 = v.fanLevel; ac0 = v.acOn; auto0 = v.autoOn; def0 = v.defrostOn;
            loop0 = v.loopMode; sl0 = v.seatLeft; sr0 = v.seatRight; wh0 = v.wheelHeat;
            s.detail = "clima " + onOff(h0) + " · " + t0 + "° · ventola " + f0 + " · A/C " + onOff(ac0) + " · AUTO " + onOff(auto0)
                    + " · sbrin. " + onOff(def0) + " · ricircolo " + loop0 + " · sedili " + sl0 + "/" + sr0 + " · volante " + wh0;
            return v.connected ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        }));
        p.steps.add(vstep("Accendi il clima", "accendi il clima", () -> veh().hvacPower == 1 || veh().acOn == 1, this::climaState));
        p.steps.add(vstep("Temperatura a 21°", "metti 21 gradi", () -> veh().acTemp == 21, this::climaState));
        p.steps.add(vstep("Più caldo", "più caldo", () -> veh().acTemp == 22, this::climaState));
        p.steps.add(vstep("Più freddo", "più freddo", () -> veh().acTemp == 21, this::climaState));
        p.steps.add(vstep("Temperatura al massimo", "temperatura al massimo", () -> veh().acTemp >= 31, this::climaState));
        p.steps.add(vstep("Temperatura al minimo", "temperatura al minimo", () -> veh().acTemp <= 17, this::climaState));
        p.steps.add(vstep("Ventola a 3", "ventola al tre", () -> veh().fanLevel == 3, this::climaState));
        p.steps.add(vstep("Alza la ventola", "alza la ventola", () -> veh().fanLevel == 4, this::climaState));
        p.steps.add(vstep("Abbassa la ventola", "abbassa la ventola", () -> veh().fanLevel == 3, this::climaState));
        p.steps.add(vstep("Ventola al massimo", "ventola al massimo", () -> veh().fanLevel == veh().fanMax, this::climaState));
        p.steps.add(vstep("Ventola al minimo", "ventola al minimo", () -> veh().fanLevel == veh().fanMin, this::climaState));
        p.steps.add(blowStep("Aria al viso", "aria al viso", "blow_mode.blow.face"));
        p.steps.add(blowStep("Aria ai piedi", "aria ai piedi", "blow_mode.blow.foot"));
        p.steps.add(blowStep("Viso e piedi", "aria al viso e ai piedi", "blow_mode.blow.face.foot"));
        p.steps.add(blowStep("Piedi e parabrezza", "aria ai piedi e al parabrezza", "blow_mode.blow.foot.window"));
        p.steps.add(blowStep("Aria al parabrezza", "aria al parabrezza", "blow_mode.blow.window"));
        p.steps.add(vstep("Sbrinamento acceso", "accendi lo sbrinamento", () -> veh().defrostOn == 1, this::climaState));
        p.steps.add(vstep("Sbrinamento spento", "spegni lo sbrinamento", () -> veh().defrostOn == 0, this::climaState));
        p.steps.add(vstep("Ricircolo interno", "attiva il ricircolo", () -> veh().loopMode == 0, this::climaState));
        p.steps.add(vstep("Aria esterna", "aria esterna", () -> veh().loopMode == 1, this::climaState));
        p.steps.add(vstep("Clima automatico", "clima automatico", () -> veh().autoOn == 1, this::climaState));
        p.steps.add(vstep("Sedile guidatore livello 2", "sedile al livello due", () -> veh().seatLeft == 2, this::climaState));
        p.steps.add(vstep("Sedile passeggero", "scalda il sedile del passeggero", () -> veh().seatRight == 3, this::climaState));
        p.steps.add(vstep("Spegni i sedili", "spegni i sedili", () -> veh().seatLeft == 0 && veh().seatRight == 0, this::climaState));
        p.steps.add(vstep("Volante riscaldato", "accendi il volante riscaldato", () -> veh().wheelHeat > 0, this::climaState));
        p.steps.add(vstep("Spegni il volante", "spegni il volante riscaldato", () -> veh().wheelHeat == 0, this::climaState));
        p.steps.add(new GuidedCheck.Step("Ripristino", "Rimette il clima com'era all'inizio", (s, h) -> {
            Car car = Car.get(ctx);
            VehicleApi v = car.vehicle;
            if (t0 >= 17) { v.setDriverTemp(t0); Thread.sleep(1200); }
            if (f0 > 0 && f0 < 15) { v.setFanLevel(f0); Thread.sleep(1200); }
            if (loop0 >= 0 && (veh().loopMode == 0) != (loop0 == 0)) { v.toggleRecirc(); Thread.sleep(1200); }
            if (def0 >= 0 && veh().defrostOn != def0) { v.toggleFrontDefrost(); Thread.sleep(1200); }
            if (auto0 >= 0 && veh().autoOn != auto0) { v.toggleAuto(); Thread.sleep(1200); }
            if (sl0 > 0) car.run("seat.left", String.valueOf(sl0));
            if (sr0 > 0) car.run("seat.right", String.valueOf(sr0));
            if (wh0 > 0 && veh().wheelHeat == 0) v.toggleWheelHeat();
            if (h0 == 0) { Thread.sleep(1500); v.setHvacPower(false); }
            Thread.sleep(3000);
            s.detail = "ora: " + climaState();
            return GuidedCheck.Status.OK;
        }));
        return p;
    }

    private GuidedCheck.Step blowStep(String title, String phrase, String expected) {
        return new GuidedCheck.Step(title, "\"" + phrase + "\"", (s, h) -> {
            AssistantService.PhraseResult r = AssistantService.runPhrase(phrase, true, true);
            Thread.sleep(2000);
            VrCall.Outcome o = VrCall.sync(vr, Vr.action("get.ac.blow.cur.mode"), "procedura");
            Object m = o.result != null && o.result.data != null ? o.result.data.get(Vr.EXTRA + "blow_mode") : null;
            s.detail = r.what + " · " + (r.ok ? "inviato" : "rifiutato: " + r.reply) + " · flusso letto: " + m;
            return String.valueOf(m).startsWith(expected) && !String.valueOf(m).startsWith(expected + ".")
                    ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;   // 1.0.0-beta.15: "(dal servizio clima)"
        });
    }

    private String climaState() {
        VehicleApi.State v = veh();
        return "clima " + onOff(v.hvacPower) + " · " + v.acTemp + "° · ventola " + v.fanLevel + " · A/C " + onOff(v.acOn)
                + " · AUTO " + onOff(v.autoOn) + " · sbrin. " + onOff(v.defrostOn) + " · ricircolo " + v.loopMode
                + " · sedili " + v.seatLeft + "/" + v.seatRight + " · volante " + v.wheelHeat;
    }

    // ================================================================== audio e schermo

    private Procedure audio() {
        Procedure p = new Procedure("Audio e schermo", "Volume, muto e luminosità (alla fine tornano come prima)");
        p.steps.add(qstep("Alza il volume", "alza il volume", "Il volume è salito?"));
        p.steps.add(qstep("Abbassa il volume", "abbassa il volume", "Il volume è sceso?"));
        // get.audio.is.mute risponde sempre "true" su SWI68 (log 20 e 21/10): si chiede a te
        p.steps.add(qstep("Muto", "muto", "L'audio si è silenziato?"));
        p.steps.add(qstep("Togli il muto", "togli il muto", "L'audio è tornato?"));
        p.steps.add(qstep("Aumenta la luminosità", "aumenta la luminosità", "Lo schermo è più luminoso?"));
        p.steps.add(qstep("Riduci la luminosità", "riduci la luminosità", "Lo schermo è meno luminoso?"));
        p.steps.add(readStep("Luminosità al massimo", "luminosità al massimo", "get.screen.is.brightest", "is_max", "true"));
        p.steps.add(qstep("Riduci la luminosità (ripristino)", "riduci la luminosità", "La luminosità va bene così? (se no regolala a mano)"));
        return p;
    }

    // ================================================================== radio e musica

    private int radioKhz0 = -1;

    private Procedure media() {
        Procedure p = new Procedure("Radio e musica", "Per la musica serve una chiavetta USB o il telefono in Bluetooth");
        p.steps.add(new GuidedCheck.Step("Stato iniziale", "Memorizza sorgente e stazione", (s, h) -> {
            MediaApi.State m = med();
            radioKhz0 = khz(m.radioFreq);
            s.detail = "sorgente " + MediaClient.sourceName(m.source) + " · " + m.radioFreq + " " + m.radioUnit + " · \"" + m.title + "\"";
            return GuidedCheck.Status.OK;
        }));
        p.steps.add(vstep("Metti la radio", "metti la radio", () -> med().source == MediaClient.SRC_RADIO, this::mediaState));
        p.steps.add(vstep("Sintonizza 101.5", "sintonizza cento uno punto cinque", () -> khz(med().radioFreq) == 101500, this::mediaState));
        p.steps.add(vstepChange("Stazione successiva", "prossima stazione"));
        p.steps.add(vstepChange("Stazione precedente", "stazione precedente"));
        p.steps.add(qstep("Stazione preferita", "metti la stazione preferita", "È partita la stazione preferita?"));
        p.steps.add(qstep("Stazione per nome", "metti radio deejay", "È partita Radio Deejay (se è tra le stazioni trovate)?"));
        p.steps.add(qstep("Metti la musica", "metti la musica", "È partita la musica (USB/Bluetooth)?"));
        p.steps.add(qstep("Pausa", "pausa", "La musica è in pausa?"));
        p.steps.add(qstep("Riprendi", "metti la musica", "È ripartita?"));
        p.steps.add(qstep("Brano successivo", "prossima canzone", "È passata al brano successivo?"));
        p.steps.add(qstep("Brano precedente", "canzone precedente", "È tornata al brano precedente?"));
        p.steps.add(qstep("Riproduzione casuale", "riproduzione casuale", "È attiva la riproduzione casuale?"));
        p.steps.add(qstep("Ripeti il brano", "ripeti questa canzone", "È attiva la ripetizione del brano?"));
        p.steps.add(qstep("Ripeti tutto", "ripeti tutte le canzoni", "È attiva la ripetizione di tutti i brani?"));
        p.steps.add(new GuidedCheck.Step("Ripristino", "Torna alla stazione di partenza", (s, h) -> {
            if (radioKhz0 > 0) Car.get(ctx).run("radio.freq", String.valueOf(radioKhz0));
            Thread.sleep(3000);
            s.detail = mediaState();
            return GuidedCheck.Status.OK;
        }));
        return p;
    }

    private String mediaState() {
        MediaApi.State m = med();
        return MediaClient.sourceName(m.source) + " · " + m.radioFreq + " " + m.radioUnit + " · \"" + m.title + "\" · "
                + (m.playing ? "in riproduzione" : "fermo");
    }

    private GuidedCheck.Step vstepChange(String title, String phrase) {
        return new GuidedCheck.Step(title, "\"" + phrase + "\"", (s, h) -> {
            String before = med().radioFreq + med().title;
            AssistantService.PhraseResult r = AssistantService.runPhrase(phrase, true, true);
            GuidedCheck.waitFor(() -> !(med().radioFreq + med().title).equals(before), 6000);
            s.detail = r.what + " · " + mediaState();
            return !(med().radioFreq + med().title).equals(before) ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    // ================================================================== telefono

    private Procedure telefono() {
        Procedure p = new Procedure("Telefono", "Telefono collegato in Bluetooth. Le chiamate partono solo se confermi");
        p.steps.add(readStep("Bluetooth collegato", null, "get.bt.connect.status", "bt_connect_status", "true"));
        p.steps.add(readStep("Stato del telefono", null, "get.phone.status", "phone_status", null));
        p.steps.add(readStep("Rubrica sincronizzata", null, "contacts.sync.status", "contacts_sync_status", null));
        p.steps.add(qstep("Chiamate perse", "chiamate perse", "Si è aperto l'elenco delle chiamate perse?"));
        p.steps.add(new GuidedCheck.Step("Richiama l'ultimo numero", "Solo se confermi: parte una chiamata vera", (s, h) -> {
            Boolean go = h.ask("Chiamata vera", "Vuoi richiamare davvero l'ultimo numero? (poi riaggancia dal volante)");
            if (!Boolean.TRUE.equals(go)) { s.detail = "non eseguita"; return GuidedCheck.Status.SKIP; }
            AssistantService.PhraseResult r = AssistantService.runPhrase("richiama l'ultimo numero", true, true);
            Thread.sleep(4000);
            Boolean ok = h.ask("Chiamata", "È partita la chiamata?");
            s.detail = r.what + " · " + r.reply;
            return Boolean.TRUE.equals(ok) ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        }));
        p.steps.add(qstep("Risposta su rispondi/riaggancia", "rispondi alla chiamata", "L'assistente ha spiegato di usare il tasto al volante?"));
        return p;
    }

    // ================================================================== finestrini

    private Procedure finestrini() {
        Procedure p = new Procedure("Finestrini", "Auto ferma e nessuno vicino ai finestrini. Chiede conferma prima di muoverli");
        p.steps.add(new GuidedCheck.Step("Conferma", "I finestrini si muoveranno", (s, h) -> {
            Boolean go = h.ask("Finestrini", "L'auto è ferma e posso aprire e chiudere i finestrini?");
            s.detail = Boolean.TRUE.equals(go) ? "confermato" : "annullato";
            return Boolean.TRUE.equals(go) ? GuidedCheck.Status.OK : GuidedCheck.Status.SKIP;
        }));
        p.steps.add(guarded(qstep("Apri finestrino guidatore", "apri il finestrino", "Il finestrino del guidatore si è abbassato?")));
        p.steps.add(guarded(qstep("Chiudi finestrino guidatore", "chiudi il finestrino", "Si è richiuso?")));
        p.steps.add(guarded(qstep("Apri finestrino passeggero", "apri il finestrino del passeggero", "Il finestrino del passeggero si è abbassato?")));
        p.steps.add(guarded(qstep("Chiudi finestrino passeggero", "chiudi il finestrino del passeggero", "Si è richiuso?")));
        return p;
    }

    private GuidedCheck.Step guarded(GuidedCheck.Step inner) {
        return new GuidedCheck.Step(inner.title, inner.hint, (s, h) -> {
            Boolean ok = h.ask(inner.title, "Procedo?");
            if (!Boolean.TRUE.equals(ok)) { s.detail = "saltato"; return GuidedCheck.Status.SKIP; }
            return inner.run.run(s, h);
        });
    }

    // ================================================================== comprensione delle frasi (automatica)

    private static final String[][][] FRASI = {
            {{"Clima"},
                    {"metti ventidue gradi", "ac.temp.set.to{ac_temp=22"}, {"imposta la temperatura a diciannove", "ac_temp=19"},
                    {"più caldo", "ac.temp.up"}, {"ho freddo", ""}, {"più freddo", "ac.temp.down"},
                    {"temperatura al massimo", "ac.temp.set.to.max"}, {"temperatura al minimo", "ac.temp.set.to.min"},
                    {"accendi il clima", "ac.open"}, {"spegni l'aria condizionata", "ac.close"},
                    {"ventola al quattro", "fan.level.set{fan_level=4"}, {"ventola al massimo", "ac.wind.set.to.max"},
                    {"alza la ventola", "fan.up"}, {"aria ai piedi", "mode.blow.foot"}, {"aria al parabrezza", "mode.blow.window"},
                    {"aria al viso e ai piedi", "mode.blow.face.foot"}, {"sbrinamento", "defrost.open"},
                    {"attiva il ricircolo", "local:recirc(inner"}, {"clima automatico", "local:auto(on"}},
            {{"Sedili e volante"},
                    {"scalda il sedile", "local:seat.left(3"}, {"sedile passeggero al livello uno", "local:seat.right(1"},
                    {"spegni i sedili", "local:seat.both(off"}, {"accendi il volante riscaldato", "local:wheel(on"},
                    {"spegni il volante", "local:wheel(off"}, {"accendi i fendinebbia", "local:fog.front(on"}},
            {{"Audio e schermo"},
                    {"alza il volume", "audio.volume.up"}, {"abbassa il volume", "audio.volume.down"}, {"muto", "audio.mute"},
                    {"togli il muto", "audio.mute.cancel"}, {"luminosità al massimo", "screen.brightness.set.to.max"},
                    {"riduci la luminosità", "screen.brightness.down"}},
            {{"Radio e musica"},
                    {"metti la radio", "radio.open"}, {"sintonizza novantacinque e due", "local:radio.freq(95200"},
                    {"metti radio deejay", "local:radio.name(deejay"}, {"prossima stazione", "local:media.next"},
                    {"stazione preferita", "local:radio.fav"}, {"salva questa stazione", "radio.fav"},
                    {"metti la musica", "music.play"}, {"pausa", "music.pause"}, {"prossima canzone", "music.play.next"},
                    {"riproduzione casuale", "music.play.random"}, {"ripeti questa canzone", "music.play.cycle.single"},
                    {"aggiungi questa canzone ai preferiti", "music.fav"}, {"metti le canzoni preferite", "music.play.fav.list"}},
            {{"Telefono e varie"},
                    {"chiama mario rossi", "local:call.name(Mario Rossi"}, {"chiama zero due uno due tre quattro", "local:call.num(021234"},
                    {"chiamate perse", "phone.missed.call"}, {"richiama l'ultimo numero", "phone.redial"},
                    {"apri il finestrino", "window.main.open"}, {"chiudi il finestrino del passeggero", "window.sub.close"},
                    {"apri le impostazioni", "open.settings"}, {"quanta autonomia ho", "get.mileage"},
                    {"a che percentuale è la batteria", "get.battery.percentage"}, {"che temperatura c'è", "get.ac.cur.temp"},
                    {"mostra lo stato della batteria", "turn.battery_view"}}};

    private Procedure frasi() {
        Procedure p = new Procedure("Comprensione frasi", "Automatica: controlla che l'interprete capisca le frasi italiane. Non tocca l'auto");
        for (final String[][] group : FRASI) {
            p.steps.add(new GuidedCheck.Step(group[0][0], (group.length - 1) + " frasi", (s, h) -> {
                int ok = 0, tot = 0;
                StringBuilder bad = new StringBuilder();
                for (int k = 1; k < group.length; k++) {
                    String expected = group[k][1];
                    if (expected.isEmpty()) continue;   // frase solo informativa
                    tot++;
                    AssistantService.PhraseResult r = AssistantService.runPhrase(group[k][0], false, false);
                    if (r.what != null && r.what.contains(expected)) ok++;
                    else bad.append(bad.length() == 0 ? "" : " · ").append('"').append(group[k][0]).append("\" → ").append(r.what);
                }
                s.detail = ok + "/" + tot + " capite" + (bad.length() > 0 ? " · NON capite: " + bad : "");
                return ok == tot ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
            }));
        }
        return p;
    }

    // ================================================================== prova voce (riconoscimento, senza eseguire)

    private static final String[][] VOCE = {
            {"metti ventuno gradi", "ac_temp=21"}, {"scalda il sedile", "local:seat.left"}, {"alza il volume", "audio.volume.up"},
            {"metti la radio", "radio.open"}, {"prossima canzone", "music.play.next"}, {"quanta autonomia ho", "get.mileage"},
            {"accendi il clima", "ac.open"}, {"ventola al massimo", "ac.wind.set.to.max"}};

    private Procedure provaVoce() {
        Procedure p = new Procedure("Prova voce", "Dici le frasi a voce: controlla cosa capisce, SENZA eseguire i comandi");
        for (final String[] v : VOCE) {
            p.steps.add(new GuidedCheck.Step("Dì: \"" + v[0] + "\"", "Riconoscimento + interpretazione", (s, h) -> {
                AssistantService.PhraseResult before = AssistantService.lastResult;
                AssistantService.dryRunNext = true;
                h.prompt("Prova voce", "Quando compare la sfera dì:\n\n\"" + v[0] + "\"");
                Intent i = new Intent(ctx, AssistantService.class).setAction(AssistantService.ACTION_OPEN);
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
                GuidedCheck.waitFor(() -> AssistantService.lastResult != before, 15000);
                h.hidePrompt();
                AssistantService.dryRunNext = false;
                AssistantService.PhraseResult r = AssistantService.lastResult;
                Thread.sleep(2000);
                AssistantService.closeOverlay();
                if (r == before || r == null) { s.detail = "nessuna frase riconosciuta"; return GuidedCheck.Status.FAIL; }
                boolean ok = r.what != null && r.what.contains(v[1]);
                s.detail = "sentito \"" + r.text + "\" → " + r.what;
                return ok ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
            }));
        }
        return p;
    }

    // ================================================================== mattoncini

    /** Frase eseguita; esito verificato leggendo lo stato dell'auto (attende fino a 6 s). */
    private GuidedCheck.Step vstep(String title, String phrase, GuidedCheck.Cond check, StateText state) {
        return new GuidedCheck.Step(title, "\"" + phrase + "\"", (s, h) -> {
            AssistantService.PhraseResult r = AssistantService.runPhrase(phrase, true, true);
            GuidedCheck.waitFor(check, 6000);
            boolean ok = check.ok();
            s.detail = r.what + " · " + (r.ok ? "" : "rifiutato (" + r.reply + ") · ") + "ora: " + state.text();
            return ok ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    /** Frase eseguita; l'effetto non si legge, si chiede all'utente. */
    private GuidedCheck.Step qstep(String title, String phrase, String question) {
        return new GuidedCheck.Step(title, "\"" + phrase + "\"", (s, h) -> {
            AssistantService.PhraseResult r = AssistantService.runPhrase(phrase, true, true);
            Thread.sleep(2500);
            Boolean ok = h.ask(title, question);
            s.detail = r.what + " · " + (r.ok ? "inviato" : "rifiutato") + " · \"" + r.reply + "\" · "
                    + (ok == null ? "nessuna risposta" : ok ? "confermato" : "NON avvenuto");
            return ok == null ? GuidedCheck.Status.SKIP : ok ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    /** Eventuale frase eseguita, poi lettura get.* e confronto con il valore atteso (null = basta leggere). */
    private GuidedCheck.Step readStep(String title, String phrase, String getAction, String key, String expected) {
        return new GuidedCheck.Step(title, phrase != null ? "\"" + phrase + "\"" : "lettura " + getAction, (s, h) -> {
            String what = "";
            if (phrase != null) { what = AssistantService.runPhrase(phrase, true, true).what + " · "; Thread.sleep(1500); }
            VrCall.Outcome o = VrCall.sync(vr, Vr.action(getAction), "procedura");
            Object v = o.result != null && o.result.data != null ? o.result.data.get(Vr.EXTRA + key) : null;
            s.detail = what + getAction + " = " + (v != null ? v : o.describe());
            if (v == null) return GuidedCheck.Status.FAIL;
            return expected == null || expected.equals(String.valueOf(v)) ? GuidedCheck.Status.OK : GuidedCheck.Status.FAIL;
        });
    }

    interface StateText { String text(); }

    private VehicleApi.State veh() { return Car.get(ctx).vehicle.last(); }
    private MediaApi.State med() { return Car.get(ctx).media.last(); }

    private static String onOff(int v) { return v == 1 ? "on" : v == 0 ? "off" : "?"; }

    /** "101,5" / "101.5" → 101500 kHz; -1 se non e' FM. */
    private static int khz(String f) {
        try {
            double d = Double.parseDouble(f.replace(',', '.').trim());
            return d >= 87 && d <= 108 ? (int) Math.round(d * 1000) : -1;
        } catch (Exception e) { return -1; }
    }
}
