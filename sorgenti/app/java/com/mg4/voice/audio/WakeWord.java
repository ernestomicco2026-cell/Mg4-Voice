// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import com.mg4.voice.svc.Diag;
import com.mg4.voice.svc.Training;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Parola di attivazione "Ehi MG" / "Hey MG" / "Ciao MG" (0.7.0), progettata e provata su un banco di prova con lo
 * stesso modello Vosk e voci sintetiche (168 frasi di conversazione, 48 attivazioni vere):
 *
 * 1) GRAMMATICA con UNA sola scrittura per suono: "ehi emmegi", "ciao emmegi". Con ehi/hey/hei/ei insieme Vosk
 *    divideva la confidenza tra le quattro scritture (0,33 ciascuna) e scartava proprio "Ehi MG" e "Hey MG".
 * 2) Solo risultati FINALI, frase all'INIZIO di quello che si e' detto, confidenza minima (Training.wakeConf).
 * 3) VERIFICA: il pezzo di audio della frase viene riascoltato dal riconoscimento COMPLETO; se sente parole vere
 *    ("e poi mi ha detto", "Emiliano", "Sicilia con gli amici") invece di qualcosa di simile a "ehi emme gi",
 *    si scarta. Falsi allarmi sul banco di prova: da 33 a 4 su 168.
 * 4) Comando detto di FILA ("Ciao MG accendi il clima"): si continua a registrare finche' non smetti di parlare e
 *    quell'audio passa al riconoscimento del comando.
 *
 * Ogni thread ha il suo flag di stop (correzione del thread "orfano" del 21/10).
 *
 * 1.0.0-beta.6 (log 29-30/10): parlando davvero tra "ciao" ed "MG" c'e' una piccola pausa, Vosk chiude il risultato
 * e la frase arriva divisa ("ciao" | "emmegi"); prima era scartata come "pezzi di frase". Ora:
 *  a) i pezzi si uniscono con i tempi delle parole: "ciao"/"ehi" seguito da "emmegi" entro 1,2 s = frase intera;
 *  b) si guardano anche i risultati parziali (con i tempi delle parole), cosi' la frase si riconosce prima che
 *     Vosk la divida (vosk-android 0.3.47 non permette di allungare il silenzio che chiude un risultato);
 *  c) davanti alla frase puo' esserci un altro pezzo della frase stessa ("emmegi ciao emmegi", "ciao ciao emmegi")
 *     oppure una pausa di almeno 0,6 s: non e' piu' "parlato prima";
 *  d) nel log, per ogni frase scartata, la sequenza dei risultati con i tempi delle parole.
 * La verifica con il riconoscimento completo resta uguale.
 *
 * 1.0.0-beta.10 (SWI132, 8/11: 0 attivazioni e ~45 scarti "pezzi di frase"): riascoltate 2.422 registrazioni di 6 auto.
 * I pezzi scartati erano radio, podcast e navigatore, non "Ciao MG" diviso. L'unione dei pezzi (a) c'era gia'; ora
 * il log dice quante frasi arrivano unite ("unita da 2 risultati", wake.taratura "frasi unite N (accettate M)").
 * Abbassare la confidenza del primo pezzo (0,35 con "emmegi" >= 0,70) non dava nessuna attivazione vera in piu':
 * soglie invariate. L'audio degli scarti si invia solo se c'era la frase intera (mai i pezzi di conversazione).
 */
public final class WakeWord {

    /** tail = audio dopo la frase (comando detto di fila) o silenzio; null se non disponibile. */
    public interface Listener {
        void onWake(String phrase, short[] tail);
        /**
         * 1.0.0-beta.11 (log SWI68 del 9/11, "apertura lenta"): la frase e' appena stata riconosciuta. Arriva subito,
         * prima dei 0,7-4 s in cui si registra un eventuale comando detto di fila; onWake arriva dopo.
         */
        default void onDetected(String phrase) {}
    }

    private static final int RATE = 16000;
    private static final int RING = 16000 * 12;            // ultimi 12 s di audio (gia' con il guadagno)
    /*
     * 1.0.0-beta.8: frasi, pezzi e verifica per lingua. In francese e polacco "MG" si dice in due parole del
     * vocabolario di Vosk ("m g", "m gi") o con una parola che suona uguale ("angie"): i pezzi si uniscono in
     * un'unica parola "emmegi" (words()), cosi' la decisione resta quella italiana. Prove con voci sintetiche
     * (7/11): francese "hé m g" / "salut m g" riconosciute con confidenza 0,8-1,0; polacco "hej angie" / "cześć angie".
     */
    static String[] PHRASES = {"ehi emmegi", "ciao emmegi"};
    /** Come suona la frase vera nel riconoscimento completo (senza spazi): per la verifica. */
    private static String[] SOUNDS = {"ehiemmegi", "eiemmegi", "emmegi", "ciaoemmegi", "ciaomg", "eimg", "heiemmegi", "ehimg"};
    private static String TOKENS = "(^| )(mg|meg|emmegi|emme|magi|magia|amg|emg|emmeg)( |$)";
    /** Sequenze di parole che valgono "MG" (francese, polacco). */
    private static String[][] MG_SEQS = {};

    /** Imposta frasi e pezzi per la lingua scelta (all'avvio dell'ascolto). */
    static void configure(String lang) {
        if ("fr".equals(lang)) {
            PHRASES = new String[]{"hé m g", "salut m g", "hey m g"};
            PREFIXES = new String[]{"hé", "hey", "salut"};
            MG_SEQS = new String[][]{{"m", "g"}};
            SOUNDS = new String[]{"hémg", "hemg", "heymg", "salutmg", "etmg", "emg", "etjaimeg"};
            TOKENS = "(^| )(m g|mg|aime g|j'aime g|l'aime|homme g|gamme g|mjc|m j|j m g)( |$)";
        } else if ("pl".equals(lang)) {
            PHRASES = new String[]{"hej angie", "cześć angie", "hej m gi", "cześć m gi", "hej em gi"};
            PREFIXES = new String[]{"hej", "hey", "cześć"};
            MG_SEQS = new String[][]{{"angie"}, {"m", "gi"}, {"em", "gi"}};
            SOUNDS = new String[]{"hejangie", "cześćangie", "hejemgi", "angie", "emgi", "nemgie"};
            TOKENS = "(^| )(angie|m gi|em gi|m g|mg|em gie|emgie)( |$)";
        } else if ("en".equals(lang)) {
            // 1.0.0-beta.15: inglese (issue #2). Prove con voci sintetiche (6/12): grammatica "hey mg" / "hi mg" /
            // "hello mg" / "okay mg" riconosciute; il modello libero sente "hey mg", "hey angie" (M.G. scandito), "okay mg".
            PHRASES = new String[]{"hey mg", "hi mg", "hello mg", "okay mg"};
            PREFIXES = new String[]{"hey", "hi", "hello", "okay"};
            MG_SEQS = new String[][]{{"mg"}, {"m", "g"}};
            SOUNDS = new String[]{"heymg", "himg", "hellomg", "okaymg", "heyangie", "hiangie"};
            TOKENS = "(^| )(mg|m g|angie|em gee)( |$)";
        } else {
            PHRASES = new String[]{"ehi emmegi", "ciao emmegi"};
            PREFIXES = new String[]{"ehi", "ciao"};
            MG_SEQS = new String[][]{};
            SOUNDS = new String[]{"ehiemmegi", "eiemmegi", "emmegi", "ciaoemmegi", "ciaomg", "eimg", "heiemmegi", "ehimg"};
            TOKENS = "(^| )(mg|meg|emmegi|emme|magi|magia|amg|emg|emmeg)( |$)";
        }
    }

    /** Il risultato parziale contiene la parte "MG" (per decidere sul parziale). */
    private static boolean partialHasMg(String pj) {
        if (pj.contains(MG)) return true;
        for (String[] q : MG_SEQS) if (pj.contains(String.join(" ", q))) return true;
        return false;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Thread worker;
    private volatile AtomicBoolean stopFlag;
    private volatile long lastTriggerMs;
    private volatile int busyStreak;

    /** Ultima attivazione accettata: confidenza e punteggio della verifica (per l'addestramento). */
    public static volatile float lastHitConf = 1f, lastHitScore = 1f;
    /** Ultima frase scartata dalla verifica (per l'addestramento automatico: tasto premuto subito dopo). */
    public static volatile long lastRejectMs;
    /** Addestramento: verifica permissiva (0,30) per misurare il punteggio della TUA voce. */
    public static volatile boolean trainingMode;

    public static List<String> phrases() {
        List<String> l = new ArrayList<>();
        for (String p : PHRASES) l.add(p);
        return l;
    }

    private static String grammar() {
        StringBuilder g = new StringBuilder("[");
        for (String p : PHRASES) g.append('"').append(p).append("\",");
        g.append("\"[unk]\"]");
        return g.toString();
    }

    public boolean isRunning() { Thread t = worker; return t != null && t.isAlive(); }

    public synchronized void start(final Model model, final Listener l) {
        if (isRunning() || model == null) return;
        final AtomicBoolean flag = new AtomicBoolean(false);
        stopFlag = flag;
        Thread t = new Thread(() -> loop(model, l, flag), "wake-word");
        worker = t;
        t.start();
    }

    /** Ferma e libera il microfono (attende la fine del thread, al massimo 1,5 s). */
    public synchronized void stop() {
        Thread t = worker;
        AtomicBoolean f = stopFlag;
        if (f != null) f.set(true);
        if (t == null) return;
        if (t != Thread.currentThread()) {
            try { t.join(1500); } catch (InterruptedException ignored) {}
        }
        // se il thread e' ancora vivo resta registrato: isRunning() = true e non se ne avvia un altro
        if (!t.isAlive()) worker = null;
    }

    private void loop(Model model, Listener l, AtomicBoolean stop) {
        AudioRecord rec = null;
        Recognizer rz = null;
        boolean started = false;
        try {
            configure(com.mg4.voice.i18n.Tr.lang());   // 1.0.0-beta.8: frasi della lingua scelta
            rz = new Recognizer(model, RATE, grammar());
            rz.setWords(true);
            rz.setPartialWords(true);   // 1.0.0-beta.6: tempi delle parole anche nei risultati parziali
            if (stop.get()) return;
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            // 0.8.4: MIC e, se occupato, le altre sorgenti; nel log chi lo tiene (Mic)
            rec = Mic.openStarted(Math.max(min, RATE / 5 * 2), "wake", busyStreak % 20 != 0);
            if (rec == null) { busy("microfono occupato"); return; }
            if (busyStreak > 0) Diag.event("wake", "microfono di nuovo libero dopo " + busyStreak + " tentativi");
            busyStreak = 0;
            started = true;
            publishStats("Vosk (grammatica)");
            Diag.event("wake", "in ascolto di \"Ehi MG\" / \"Hey MG\" / \"Ciao MG\" (confidenza "
                    + f2(Training.wakeConf) + ", verifica " + f2(verifyThreshold()) + ")");
            short[] buf = new short[RATE / 10];
            short[] ring = new short[RING];
            int[] peaks = new int[30];   // picchi degli ultimi 3 s, per il livello del rumore
            int[] rawPeaks = new int[30];
            long lastNoiseObs = System.currentTimeMillis();
            long total = 0;              // campioni dati al riconoscitore dall'inizio
            Agc agc = new Agc();
            List<W> hist = new ArrayList<>();   // parole dei risultati finali degli ultimi secondi
            int seq = 0;                         // numero del risultato finale (per contare le frasi unite)
            String lastPartial = "";
            while (!stop.get()) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                int rawPk = 0;
                for (int i = 0; i < n; i++) rawPk = Math.max(rawPk, Math.abs(buf[i]));
                rawPeaks[(int) ((total / buf.length) % rawPeaks.length)] = rawPk;
                if (System.currentTimeMillis() - lastNoiseObs > 60_000) {   // una misura del rumore al minuto
                    lastNoiseObs = System.currentTimeMillis();
                    int fl = Integer.MAX_VALUE;
                    for (int p : rawPeaks) if (p > 0) fl = Math.min(fl, p);
                    if (fl != Integer.MAX_VALUE) Training.observeNoise(fl);
                }
                agc.process(buf, n);
                int pk = 0;
                for (int i = 0; i < n; i++) { ring[(int) ((total + i) % RING)] = buf[i]; pk = Math.max(pk, Math.abs(buf[i])); }
                peaks[(int) ((total / buf.length) % peaks.length)] = pk;
                total += n;
                double nowSec = (double) total / RATE;
                Verdict v;
                if (rz.acceptWaveForm(buf, n)) {
                    // risultato finale: si aggiunge alla storia e si decide sulla storia intera
                    List<W> fin = words(rz.getResult(), "result", ++seq);
                    lastPartial = "";
                    if (fin.isEmpty()) continue;
                    trim(hist, nowSec);
                    hist.addAll(fin);
                    v = decide(hist, Training.wakeConf, false);
                    if (v == null) continue;                  // solo [unk]: parlato qualsiasi, ignorato
                    if (!v.ok) {
                        if (hasPiece(fin)) {
                            count(v.why);
                            if (v.joined) countJoined(false);
                            if (v.single) countSingle(false);
                            Diag.event("wake", "scartata: " + v.why + " · risultati: " + describe(hist));
                            // 1.0.0-beta.10: l'audio solo se c'era la frase intera ("ciao" + "emmegi"); i pezzi da soli
                            // sono quasi sempre conversazione, radio o navigatore (banco di prova 8/11)
                            // 1.0.0-beta.11: "emmegi" da solo scartato (parole vicino o confidenza bassa): niente audio
                            if (!v.phrase.isEmpty() && !v.single) saveClip(ring, total, hist, "scartata");
                            // 1.0.0-beta.12: un "emmegi" da solo scartato non si rivaluta ai risultati dopo (log 17/11:
                            // stessa riga due volte e contatori doppi)
                            if (v.single) { final double e = v.endSec; hist.removeIf(x -> x.e <= e + 0.01); }
                        }
                        continue;
                    }
                } else {
                    // risultato parziale: conta solo una frase intera e valida (si scarta dopo, sul finale)
                    String pj = rz.getPartialResult();
                    if (pj == null || pj.equals(lastPartial) || !partialHasMg(pj)) continue;
                    lastPartial = pj;
                    List<W> part = words(pj, "partial_result", -1);
                    if (part.isEmpty()) continue;
                    trim(hist, nowSec);
                    List<W> all = new ArrayList<>(hist);
                    all.addAll(part);
                    v = decide(all, Training.wakeConf, true);
                    if (v == null || !v.ok) continue;
                    // 1.0.0-beta.12: "emmegi" da solo mai dal risultato parziale: quello che si dice subito dopo non e'
                    // ancora arrivato e la regola "nessuna parola fino a 0,5 s dopo" non si puo' controllare
                    if (v.single) continue;
                    v.why += " · dal risultato parziale";
                    v.fromPartial = true;
                }
                if (System.currentTimeMillis() - lastTriggerMs < 2500) continue;

                // ---- verifica con il riconoscimento completo sul pezzo della frase
                long a = Math.max(total - RING + 1, (long) ((v.startSec - 0.15) * RATE));
                long b = Math.min(total, (long) ((v.endSec + 0.2) * RATE));
                String heard = b > a ? freeText(model, ring, a, b) : "";
                float score = v.single ? (strictMg(heard) ? 1f : 0f) : soundScore(heard);
                float th = verifyThreshold();
                if (score < th && v.fromPartial) continue;   // si decide sul risultato finale
                // 1.0.0-beta.11 (log 14-17/11: "ciao" | pausa 0,2-1,5 s | "emmegi" bocciati dalla verifica, che sentiva
                // "senti", "c'e'", "come"): con la pausa o il saluto mangiato, il pezzo intero si capisce male. Seconda
                // verifica sul solo "emmegi": il saluto lo ha gia' trovato la grammatica (banco di prova 17/11).
                if (score < th && v.mgStart >= 0 && v.mgStart > v.startSec + 0.05) {
                    long a2 = Math.max(total - RING + 1, (long) ((v.mgStart - 0.15) * RATE));
                    long b2 = Math.min(total, (long) ((v.mgEnd + 0.2) * RATE));
                    String heard2 = b2 > a2 ? freeText(model, ring, a2, b2) : "";
                    // solo "MG" preciso: con la somiglianza passavano "sei mesi", "la magia" (banco di prova 17/11)
                    float score2 = strictMg(heard2) ? 1f : 0f;
                    if (score2 >= th) {
                        v.why += " · verificato su \"emmegi\" (\"" + heardForLog(heard) + "\" " + f2(score) + " → \"" + heardForLog(heard2) + "\" " + f2(score2) + ")";
                        heard = heard2;
                        score = score2;
                        mgOnlyOk++;
                    }
                }
                if (score < th) {
                    lastRejectMs = System.currentTimeMillis();
                    count("verifica");
                    if (v.joined) countJoined(false);
                    if (v.single) countSingle(false);
                    Diag.event("wake", "scartata dalla verifica: sentito \"" + heardForLog(heard) + "\" · somiglianza " + f2(score)
                            + " sotto " + f2(th) + " (" + v.why + ") · risultati: " + describe(hist));
                    saveClip(ring, total, hist, "verifica");
                    hist.clear();
                    continue;
                }
                lastTriggerMs = System.currentTimeMillis();
                count(null);
                if (v.joined) countJoined(true);
                if (v.single) countSingle(true);
                lastHitConf = v.minConf;
                lastHitScore = score;
                Diag.event("wake", "parola di attivazione: \"" + v.phrase + "\" (" + v.why + " · verifica \"" + heard
                        + "\" " + f2(score) + ") · risultati: " + describe(hist));
                saveClip(ring, total, hist, "ok");
                hist.clear();

                // 1.0.0-beta.11: la sfera si apre adesso, non alla fine della registrazione del comando
                final String detected = v.phrase;
                main.post(() -> { if (l != null && !stop.get()) l.onDetected(detected); });

                // ---- comando detto di fila: si registra finche' non smetti di parlare (0,7 s di quiete, max 4 s)
                int floor = Integer.MAX_VALUE;
                for (int p : peaks) if (p > 0) floor = Math.min(floor, p);
                if (floor == Integer.MAX_VALUE) floor = 500;
                int quietMax = floor * 5 / 2 + 300;
                int quiet = 0;
                long until = total + RATE * 4L;
                while (!stop.get() && total < until && quiet < 7) {
                    int m = rec.read(buf, 0, buf.length);
                    if (m <= 0) continue;
                    agc.process(buf, m);
                    int p2 = 0;
                    for (int i = 0; i < m; i++) { ring[(int) ((total + i) % RING)] = buf[i]; p2 = Math.max(p2, Math.abs(buf[i])); }
                    total += m;
                    quiet = p2 < quietMax ? quiet + 1 : 0;
                }
                // +0,10 s: con la voce vera la fine di "emmegi" arriva dopo il tempo segnato (log 23/10: il comando iniziava con "emg")
                long from = Math.max(total - RING + 1, (long) ((v.endSec + 0.10) * RATE));
                short[] tail = null;
                if (from < total) {
                    tail = new short[(int) (total - from)];
                    for (int i = 0; i < tail.length; i++) tail[i] = ring[(int) ((from + i) % RING)];
                }
                final String h = v.phrase;
                final short[] t = tail;
                main.post(() -> { if (l != null && !stop.get()) l.onWake(h, t); });
            }
        } catch (Throwable e) {
            Diag.error("wake", "ascolto interrotto", e);
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Throwable ignored) {} rec.release(); }
            if (rz != null) try { rz.close(); } catch (Throwable ignored) {}
            if (started) Diag.event("wake", "ascolto parola di attivazione fermo");
            if (worker == Thread.currentThread()) worker = null;
        }
    }

    // ---- 1.0.0-beta.6: audio dei tentativi di attivazione per il banco di prova (solo con "Contribuisci")
    private static final int MAX_CLIPS_PER_DAY = 30;
    private static String clipDay = "";
    private static int clipsToday;

    /**
     * Invia in Allenamenti/ l'audio (dopo il guadagno, come lo sente Vosk) dal primo pezzo della frase meno 0,6 s
     * fino ad adesso, al massimo 4 s: wake-HHmmss-esito.wav. Al massimo 30 al giorno.
     */
    private static void saveClip(short[] ring, long total, List<W> hist, String esito) {
        try {
            String day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date());
            if (!day.equals(clipDay)) { clipDay = day; clipsToday = 0; }
            if (clipsToday >= MAX_CLIPS_PER_DAY) return;
            double first = -1;
            for (W x : hist) if (isPiece(x.w)) { first = x.s; break; }
            if (first < 0) return;
            long from = Math.max(Math.max(0, total - RING + 1), Math.max(total - RATE * 5L, (long) ((first - 0.6) * RATE)));
            int len = (int) (total - from);
            if (len < RATE / 4) return;
            byte[] pcm = new byte[len * 2];
            for (int i = 0; i < len; i++) {
                short v = ring[(int) ((from + i) % RING)];
                pcm[2 * i] = (byte) v; pcm[2 * i + 1] = (byte) (v >> 8);
            }
            clipsToday++;
            String name = "wake-" + new java.text.SimpleDateFormat("HHmmss", Locale.ROOT).format(new java.util.Date()) + "-" + esito + ".wav";
            com.mg4.voice.svc.LogUploader.uploadTo(com.mg4.voice.svc.TrainingLog.FOLDER, name, Recordings.wav(pcm));
        } catch (Throwable ignored) {}
    }

    private static float verifyThreshold() { return trainingMode ? 0.30f : Training.wakeVerify; }

    // ---- 1.0.0-beta.8: diagnostica wake.taratura (metodo, soglie, attivazioni e scarti per motivo, da questo avvio)
    private static final java.util.Map<String, Integer> STATS = new java.util.LinkedHashMap<>();
    private static int hits;
    /** 1.0.0-beta.10: frasi unite da due risultati di Vosk e quante di queste accettate. */
    private static int joinedAll, joinedOk;
    /** 1.0.0-beta.11: attivazioni salvate dalla seconda verifica sul solo "emmegi". */
    private static int mgOnlyOk;
    /** 1.0.0-beta.11: "emmegi" da solo accettati / scartati. */
    private static int singleOk, singleNo;

    static synchronized void countSingle(boolean ok) {
        if (ok) singleOk++; else singleNo++;
    }

    static synchronized void countJoined(boolean ok) {
        joinedAll++;
        if (ok) joinedOk++;
        publishStats("Vosk (grammatica)");
    }

    static synchronized void count(String why) {
        if (why == null) { hits++; }
        else {
            String k = why.contains("pezzi di frase") ? "pezzi di frase" : why.contains("parlato prima") ? "parlato prima"
                    : why.contains("sotto") && why.contains("confidenza") ? "confidenza bassa" : why.contains("verifica") ? "verifica" : "altro";
            STATS.put(k, (STATS.containsKey(k) ? STATS.get(k) : 0) + 1);
        }
        publishStats("Vosk (grammatica)");
    }

    static synchronized void publishStats(String method) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : STATS.entrySet()) sb.append(sb.length() > 0 ? ", " : "").append(e.getKey()).append(' ').append(e.getValue());
        String v = "metodo " + method + " · confidenza " + f2(Training.wakeConf) + " · verifica " + f2(verifyThreshold())
                + " · pausa max " + String.format(Locale.ROOT, "%.1f", MAX_GAP) + " s · attivazioni " + hits
                + " · frasi unite " + joinedAll + " (accettate " + joinedOk + ") · verificate su \"emmegi\" " + mgOnlyOk
                + " · \"emmegi\" da solo " + (singleWord ? "accettati " + singleOk + ", scartati " + singleNo : "spento")
                + " · scarti " + (sb.length() == 0 ? "0" : sb.toString());
        // 1.0.0-beta.13: la riga si ripeteva a ogni scarto ed era il 20% del log (log 18-26/11). Ora va nel log solo
        // quando cambiano le attivazioni o ogni 10 minuti; il valore aggiornato resta comunque tra i VALORI ATTUALI.
        long now = System.currentTimeMillis();
        if (hits != statsHitsLogged || now - statsLoggedMs >= STATS_EVERY_MS) {
            statsHitsLogged = hits;
            statsLoggedMs = now;
            Diag.put("wake.taratura", v);
        } else {
            Diag.putQuiet("wake.taratura", v);
        }
    }

    static final long STATS_EVERY_MS = 10 * 60_000L;
    private static int statsHitsLogged = -1;
    private static long statsLoggedMs;

    /** Riascolta un pezzo di audio con il riconoscimento completo (vocabolario intero). */
    private static String freeText(Model model, short[] ring, long a, long b) {
        Recognizer f = null;
        try {
            f = new Recognizer(model, RATE);
            int len = (int) (b - a);
            short[] seg = new short[len];
            for (int i = 0; i < len; i++) seg[i] = ring[(int) ((a + i) % RING)];
            f.acceptWaveForm(seg, len);
            return new JSONObject(f.getFinalResult()).optString("text", "").trim();
        } catch (Throwable e) {
            return "";
        } finally {
            if (f != null) try { f.close(); } catch (Throwable ignored) {}
        }
    }

    /** Quanto quello che ha sentito il riconoscimento completo somiglia a "ehi emme gi" / "ciao emme gi" (0..1). */
    /** 1.0.0-beta.11: "emmegi" da solo (opzione "Parola sola", predefinita attiva) e confidenza minima. */
    public static volatile boolean singleWord = true;
    static final float SINGLE_CONF = 0.80f;
    private static final java.util.regex.Pattern STRICT_MG =
            java.util.regex.Pattern.compile("(^| )(mg|meg|emmegi|emme|magi|emg|emmeg|amg|m g)( |$)");

    /** 1.0.0-beta.11: la verifica ha sentito proprio "MG" (niente somiglianze: "impegni", "la magia", "sei mesi" no). */
    public static boolean strictMg(String heard) {
        return heard != null && STRICT_MG.matcher(heard.toLowerCase(Locale.ROOT).trim()).find();
    }

    public static float soundScore(String heard) {
        String h = heard == null ? "" : heard.toLowerCase(Locale.ROOT).trim();
        if (h.isEmpty()) return 0f;
        if (java.util.regex.Pattern.compile(TOKENS).matcher(h).find()) return 1f;
        String s = h.replace(" ", "");
        // 1.0.0-beta.6: senza una "m" o una "g" manca proprio la parte "MG" (banco di prova: "ehi" da solo dava 0,60)
        if (s.indexOf('m') < 0 && s.indexOf('g') < 0) return 0f;
        float best = 0f;
        for (String t : SOUNDS) best = Math.max(best, (float) com.mg4.voice.nlu.Nlu.similarity(s, t));
        return best;
    }

    static final long UPDATE_RETRY_MS = 30_000;

    /** Microfono occupato: nel log solo la prima volta e poi ogni 20 tentativi (prima riempiva il log). */
    private void busy(String what) {
        busyStreak++;
        // 1.0.0-beta.15: aggiornamento di sistema (com.yfve.usbupdate): si riprova ogni 30 s, in silenzio (Mic scrive
        // una riga sola). Prima si riprovava ogni 3 s con righe nel log e richieste di focus inutili.
        if (Mic.updateHold) {
            try { Thread.sleep(UPDATE_RETRY_MS); } catch (InterruptedException ignored) {}
            return;
        }
        if (busyStreak == 1 || busyStreak % 20 == 0) Diag.error("wake", what + " (tentativo " + busyStreak + ", riprovo)");
        // 1.0.0-beta.3: dopo qualche tentativo, pausa crescente (fino a 3 s) invece di riprovare a raffica
        if (busyStreak > 10) {
            try { Thread.sleep(Math.min(3000L, busyStreak * 100L)); } catch (InterruptedException ignored) {}
        }
    }

    /**
     * 1.0.0-beta.11: cio' che ha sentito la verifica finisce nel log solo se e' corto (3 parole al massimo). Spesso e'
     * radio o conversazione: niente frasi dette fuori dai comandi.
     */
    static String heardForLog(String h) {
        if (h == null || h.trim().isEmpty()) return "";
        int n = h.trim().split("\\s+").length;
        return n <= 3 ? h : "<" + n + " parole>";
    }

    private static String f2(float x) { return String.format(Locale.ROOT, "%.2f", x); }

    // ---------------------------------------------------------------- decisione

    /** Esito di un risultato finale della grammatica. */
    public static final class Verdict {
        public boolean ok;
        public String phrase = "", why = "";
        public float minConf;
        /** Trovata in un risultato parziale (i tempi della fine possono ancora cambiare). */
        public boolean fromPartial;
        /** 1.0.0-beta.10: "ciao"/"ehi" e "emmegi" arrivati in due risultati diversi di Vosk e uniti. */
        public boolean joined;
        /** Inizio della prima parola e fine dell'ultima parola della frase, in secondi dall'inizio dell'ascolto. */
        public double startSec, endSec;
        /** 1.0.0-beta.11: tempi del solo "emmegi" (per la seconda verifica); -1 se non c'e'. */
        public double mgStart = -1, mgEnd = -1;
        /** 1.0.0-beta.11: "emmegi" detto da solo (verifica rigorosa: deve sentire proprio "MG"). */
        public boolean single;
    }

    /** Una parola di Vosk con i suoi tempi (secondi dall'inizio dell'ascolto) e la confidenza. */
    static final class W {
        final String w; final double s, e; final float c;
        /** 1.0.0-beta.10: numero del risultato di Vosk da cui viene la parola (-1 = risultato parziale in corso). */
        final int r;
        W(String w, double s, double e, float c) { this(w, s, e, c, 0); }
        W(String w, double s, double e, float c, int r) { this.w = w; this.s = s; this.e = e; this.c = c; this.r = r; }
    }

    static String[] PREFIXES = {"ehi", "ciao"};
    static final String MG = "emmegi";
    /**
     * Pausa massima tra "ciao"/"ehi" ed "emmegi" (s). 1.0.0-beta.8: da 1,2 a 3 s (log SWI68: "ehi" ... 1,35-2 s ...
     * "emmegi" scartati come pezzi di frase). Tra i due pezzi non deve esserci altro parlato (longUnkBetween).
     */
    static final double MAX_GAP = 3.0;
    /** Pausa che separa la frase da un parlato precedente (s). */
    static final double PAUSE_BEFORE = 0.6;

    private static boolean isPrefix(String w) { for (String p : PREFIXES) if (p.equals(w)) return true; return false; }
    private static boolean isPiece(String w) { return isPrefix(w) || MG.equals(w); }

    private static boolean hasPiece(List<W> l) { for (W x : l) if (isPiece(x.w)) return true; return false; }

    /** Tiene solo le parole degli ultimi 5 secondi (1.0.0-beta.8: erano 4, con la pausa fino a 3 s non bastavano). */
    private static void trim(List<W> h, double nowSec) {
        while (!h.isEmpty() && h.get(0).e < nowSec - 5.0) h.remove(0);
    }

    static List<W> words(String json, String key) { return words(json, key, 0); }

    static List<W> words(String json, String key, int seq) {
        List<W> l = new ArrayList<>();
        try {
            JSONArray r = new JSONObject(json).optJSONArray(key);
            if (r == null) return l;
            for (int i = 0; i < r.length(); i++) {
                JSONObject o = r.getJSONObject(i);
                l.add(new W(o.optString("word", ""), o.optDouble("start", 0), o.optDouble("end", 0), (float) o.optDouble("conf", 1.0), seq));
            }
        } catch (Exception ignored) {}
        return mergeMg(l);
    }

    /** 1.0.0-beta.8: "m" + "g" (francese), "angie" / "m" + "gi" (polacco) diventano un'unica parola "emmegi". */
    private static List<W> mergeMg(List<W> l) {
        if (MG_SEQS.length == 0 || l.isEmpty()) return l;
        List<W> out = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            boolean merged = false;
            for (String[] q : MG_SEQS) {
                if (i + q.length > l.size()) continue;
                boolean ok = true;
                for (int k = 0; k < q.length; k++) if (!q[k].equals(l.get(i + k).w)) { ok = false; break; }
                // le parole devono essere attaccate (pausa < 0,4 s)
                for (int k = 1; ok && k < q.length; k++) if (l.get(i + k).s - l.get(i + k - 1).e > 0.4) ok = false;
                if (!ok) continue;
                float c = 1f;
                for (int k = 0; k < q.length; k++) c = Math.min(c, l.get(i + k).c);
                out.add(new W(MG, l.get(i).s, l.get(i + q.length - 1).e, c, l.get(i).r));
                i += q.length - 1;
                merged = true;
                break;
            }
            if (!merged) out.add(l.get(i));
        }
        return out;
    }

    /** "[ciao 0,51–0,90 c1,00] [emmegi 1,89–2,94 c1,00] (pausa 0,99 s)" per il log. */
    static String describe(List<W> h) {
        StringBuilder sb = new StringBuilder();
        W prev = null;
        for (W x : h) {
            if (prev != null && x.s - prev.e >= 0.15) sb.append(String.format(Locale.ROOT, "(pausa %.2f s) ", x.s - prev.e));
            sb.append(String.format(Locale.ROOT, "[%s %.2f-%.2f c%.2f] ", x.w, x.s, x.e, x.c));
            prev = x;
        }
        return sb.toString().trim();
    }

    /**
     * Decide sulle parole recenti (risultati finali uniti e, se c'e', il parziale in corso).
     * null = solo parlato qualsiasi ([unk]); ok = frase trovata e valida; altrimenti why spiega lo scarto.
     */
    static Verdict decide(List<W> h, float threshold, boolean partial) {
        List<W> real = new ArrayList<>();
        for (W x : h) if (!"[unk]".equals(x.w)) real.add(x);
        if (real.isEmpty()) return null;
        String text = text(h);
        Verdict best = null;
        // 1) "ciao"/"ehi" + "emmegi", anche in due risultati diversi
        for (int i = 0; i + 1 < real.size(); i++) {
            W a = real.get(i), b = real.get(i + 1);
            if (!isPrefix(a.w) || !MG.equals(b.w)) continue;
            double gap = b.s - a.e;
            if (gap > MAX_GAP || gap < -0.05) continue;
            if (longUnkBetween(h, a.e, b.s)) continue;   // tra i due pezzi c'e' altro parlato
            Verdict v = new Verdict();
            v.phrase = a.w + " " + MG;
            v.joined = a.r != b.r;
            v.minConf = Math.min(a.c, b.c);
            v.startSec = a.s;
            v.endSec = b.e;
            v.mgStart = b.s;
            v.mgEnd = b.e;
            String c = "confidenza " + f2(v.minConf) + (gap >= 0.15 ? String.format(Locale.ROOT, " · pausa %.2f s", gap) : "")
                    + (v.joined ? " · unita da 2 risultati" : "");
            if (v.minConf < threshold) { v.why = "\"" + text + "\": " + c + " sotto " + f2(threshold); best = v; continue; }
            if (spokenBefore(h, a.s)) { v.why = "\"" + text + "\": c'era parlato prima della frase · " + c; best = v; continue; }
            v.ok = true;
            v.why = c;
            return v;
        }
        // "emmegi" da solo: fino alla beta.10 non valeva (banco di prova 30/10: "spegni" diventava "emmegi" con
        // confidenza 1,0 e la verifica sentiva "impegni", somiglianza 0,57).
        // 1.0.0-beta.11 (banco di prova 17/11, 3.072 registrazioni): vale se e' isolato (nessun'altra parola, neanche
        // [unk], da 1 s prima a 0,5 s dopo), con confidenza >= 0,80, e se la verifica sente proprio "MG" (strictMg, niente
        // somiglianze: "impegni" non passa). Su 699 "emmegi" da solo: 6 accettati, tutti "e mg"/"meg"/"m g" veri.
        if (best == null && singleWord) {
            W mg = null;
            for (W x : real) if (MG.equals(x.w)) mg = x;
            if (mg != null) {
                boolean near = false;
                for (W x : h) if (x != mg && x.e > mg.s - 1.0 && x.s < mg.e + 0.5) near = true;
                Verdict v = new Verdict();
                v.phrase = MG;
                v.single = true;
                v.minConf = mg.c;
                v.startSec = mg.s;
                v.endSec = mg.e;
                if (near) { v.why = "\"emmegi\" da solo: altre parole vicino"; return v; }
                if (Math.round(mg.c * 100) < Math.round(SINGLE_CONF * 100)) { v.why = "\"emmegi\" da solo: confidenza " + f2(mg.c) + " sotto " + f2(SINGLE_CONF); return v; }
                v.ok = true;
                v.why = "\"emmegi\" da solo · confidenza " + f2(mg.c);
                return v;
            }
        }
        if (best != null) return best;
        Verdict none = new Verdict();
        none.why = "\"" + text + "\": pezzi di frase, non la frase intera";
        return none;
    }

    private static String text(List<W> h) {
        StringBuilder sb = new StringBuilder();
        for (W x : h) { if (sb.length() > 0) sb.append(' '); sb.append(x.w); }
        return sb.toString();
    }

    /** Un [unk] lungo (> 0,4 s) tra due istanti: altro parlato in mezzo. */
    private static boolean longUnkBetween(List<W> h, double from, double to) {
        for (W x : h) if ("[unk]".equals(x.w) && x.s >= from - 0.01 && x.e <= to + 0.01 && x.e - x.s > 0.4) return true;
        return false;
    }

    /**
     * Parlato prima della frase che non sia un pezzo della frase stessa e non separato da una pausa di 0,6 s.
     * Un [unk] breve e attaccato (<= 0,8 s) davanti a "emmegi" da solo conta come parlato: lo esclude il chiamante.
     */
    private static boolean spokenBefore(List<W> h, double start) {
        double last = -1;
        for (W x : h) {
            if (x.e > start + 0.01) break;
            if (isPiece(x.w)) continue;
            last = Math.max(last, x.e);
        }
        return last >= 0 && start - last < PAUSE_BEFORE;
    }
}
