// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;

/**
 * Riconoscimento vocale offline con Vosk (modello vosk-model-small-it-0.22).
 *
 * Il modello e' negli assets (cartella {@value #ASSET_DIR}) e al primo avvio viene copiato nella
 * memoria interna (Vosk vuole un percorso vero). Il caricamento avviene in background con
 * {@link #prepare()}, chiamato all'avvio del servizio, cosi' alla prima pressione del tasto e' pronto.
 *
 * Audio: AudioRecord 16 kHz mono PCM16, sorgente VOICE_RECOGNITION (ripiego su MIC).
 * La frase finisce quando Vosk rileva il silenzio dopo il parlato, oppure per timeout.
 * Tutte le callback del Listener arrivano sul thread principale.
 */
public final class VoskStt implements SttEngine {

    private static final String TAG = "MG4Voce.Vosk";
    public static final String ASSET_DIR = "model-it";
    private static final int RATE = 16000;
    // 1.0.0-beta.8: i tempi stanno tutti in ListenTiming
    private static final long NO_SPEECH_TIMEOUT_MS = ListenTiming.NO_SPEECH_MS;

    /** Il prossimo ascolto e' "lungo" (numero in arrivo dopo "Dimmi il numero"): lo imposta il servizio. */
    public static volatile boolean nextLong;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile Model model;

    /** Ultimo ascolto: testo libero e testo del riconoscimento guidato dall'elenco comandi. */
    public static volatile String lastFree = "", lastGrammar = "";
    /** Picco grezzo dell'ultimo ascolto con parlato (per la calibrazione automatica, solo nell'uso vero). */
    public static volatile int lastRawPeak;
    private volatile String loadError;
    private volatile boolean loading;
    private volatile Thread worker;
    private volatile boolean stopRequested;
    private volatile boolean cancelRequested;

    public VoskStt(Context c) { this.ctx = c.getApplicationContext(); }

    /** true se il modello e' incluso nell'APK (anche se non ancora caricato). */
    public static boolean isBundled(Context c) {
        if (com.mg4.voice.svc.Packs.voskModel(c, com.mg4.voice.svc.Packs.lang(c)) != null) return true;   // 1.0: pacchetto lingua
        return AssetFiles.exists(c, ASSET_DIR + "/am") || AssetFiles.exists(c, ASSET_DIR + "/conf");
    }

    /** Copia e carica il modello in background (idempotente). */
    public synchronized void prepare() {
        if (model != null || loading) return;
        loading = true;
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            // 1.0.0-beta.18: segno sul disco durante il caricamento nativo (crash all'avvio, svc.Avvio)
            com.mg4.voice.svc.Avvio.mark(ctx, "riconoscimento");
            try {
                File dir = com.mg4.voice.svc.Packs.voskModel(ctx, com.mg4.voice.svc.Packs.lang(ctx));
                if (dir == null) dir = AssetFiles.sync(ctx, ASSET_DIR);   // versioni di sviluppo: modello nell'APK
                model = new Model(dir.getAbsolutePath());
                loadError = null;
                Log.i(TAG, "modello caricato in " + (System.currentTimeMillis() - t0) + " ms");
                com.mg4.voice.svc.Diag.event("avvio", "riconoscimento: modello caricato in " + (System.currentTimeMillis() - t0) + " ms");   // 1.0.0-beta.22
            } catch (Throwable e) {
                loadError = e.getClass().getSimpleName() + ": " + e.getMessage();
                Log.e(TAG, "caricamento modello fallito", e);
                com.mg4.voice.svc.Avvio.error("riconoscimento", e);
            } finally {
                com.mg4.voice.svc.Avvio.unmark(ctx, "riconoscimento");
                loading = false;
            }
        }, "vosk-load").start();
    }

    public boolean isLoaded() { return model != null; }
    /** Modello condiviso con la parola di attivazione (stesso modello, grammatica ristretta). */
    public Model model() { return model; }
    /** true mentre un ascolto comandi tiene il microfono. */
    public boolean isListening() { return worker != null; }
    public boolean isLoading() { return loading; }
    public String loadError() { return loadError; }

    @Override
    public boolean isAvailable() { return isBundled(ctx) && loadError == null; }

    @Override
    public void start(final Listener l) { start(l, NO_SPEECH_TIMEOUT_MS, null); }

    /** Come start(), con un tempo diverso per "nessuna parola" (piu' corto nella conversazione). */
    /** pre = audio gia' registrato da dare prima del microfono (comando detto di fila dopo "Ehi MG"), o null. */
    public void start(final Listener l, final long noSpeechMs, final short[] pre) {
        cancel();
        // 1.0.0-beta.18 (issue #3): si azzera a ogni ascolto. Prima, se l'ascolto non partiva, l'allenamento leggeva
        // la frase del passo precedente ("ventola al tre" confusa con "on the climate", auto 3920b5d0 del 06/12).
        lastFree = "";
        lastGrammar = "";
        if (model == null) {
            if (!loading && loadError == null) prepare();
            final String msg = loading || loadError == null
                    ? "Sto ancora preparando il riconoscimento vocale, riprova tra qualche secondo"
                    : "Riconoscimento vocale non disponibile (" + loadError + ")";
            post(() -> { if (l != null) { l.onError(msg); l.onEnd(); } });
            return;
        }
        stopRequested = false;
        cancelRequested = false;
        Thread t = new Thread(() -> runLoop(l, noSpeechMs, pre), "vosk-listen");
        worker = t;
        t.start();
    }

    private void runLoop(final Listener l, final long noSpeechMs, final short[] pre) {
        AudioRecord rec = null;
        Recognizer rz = null;
        Recognizer rg = null;   // riconoscimento guidato (grammatica = elenco comandi)
        try {
            int minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf, RATE / 5 * 2); // >= 200 ms
            // sull'MG4 la sorgente MIC arriva circa 3 volte piu' forte di VOICE_RECOGNITION (verifica del 20/10)
            // 0.8.4: MIC e, se occupato, le altre sorgenti; se anche "Ehi MG" lo sta ancora chiudendo si aspetta un attimo
            rec = Mic.openStarted(bufSize, "stt", true);
            // 1.0.0-beta.4 (log 29/10): microfono tenuto dall'assistente SAIC; il servizio riafferma il focus vocale
            // (Mic.busyListener) e qui si riprova per circa 1,5 s prima di arrendersi
            for (int i = 0; rec == null && i < 5; i++) {
                try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                rec = Mic.openStarted(bufSize, "stt", i < 4);
            }
            if (rec == null) {
                fail(l, Mic.busyText());
                com.mg4.voice.svc.Diag.error("stt", "AudioRecord non registra (microfono occupato)");
                return;
            }
            rz = new Recognizer(model, RATE);
            // il riconoscimento guidato usa l'elenco dei comandi: italiano e (1.0.0-beta.18) inglese; francese e
            // polacco solo il libero
            String gram = grammarFor(com.mg4.voice.i18n.Tr.lang());
            if (com.mg4.voice.svc.Training.grammarOn && gram != null) {
                try { rg = new Recognizer(model, RATE, gram); }
                catch (Throwable e) { com.mg4.voice.svc.Diag.error("stt", "grammatica comandi", e); }
            }
            String gText = "";
            // 1.0.0-beta.8: Vosk chiude un risultato a ogni piccola pausa (vosk-android 0.3.47 non permette di
            // allungarla): i pezzi si uniscono e si continua ad ascoltare finche' non passa il silenzio di fine frase.
            // Prima il primo pezzo chiudeva l'ascolto: un numero detto a voce era stato tagliato a 7 cifre.
            String heardSoFar = "";
            boolean longMode = nextLong;
            nextLong = false;
            // soglia di silenzio dalla calibrazione: sotto (rumore x 1,8) per 900 ms dopo il parlato = fine frase
            final int quiet = com.mg4.voice.svc.Training.noisePeak > 0 ? (int) (com.mg4.voice.svc.Training.noisePeak * 1.8f) : 0;
            long quietSince = 0;
            post(() -> { if (l != null) l.onReady(); });
            Agc agc = new Agc(com.mg4.voice.svc.Training.startGain);
            int rawPeak = 0;
            Recordings.Buffer raw = new Recordings.Buffer();

            short[] buf = new short[RATE / 10]; // 100 ms
            long start = System.currentTimeMillis();
            long lastChange = start;
            String lastPartial = "";
            boolean speechStarted = false;
            String finalText = null;
            // 1.0.0-beta.13: per misurare dove va il tempo (log 18-26/11: registrazione di circa 6 s per un comando breve)
            long speechAt = 0;
            String endWhy = "frase già completa";

            // comando detto di fila dopo "Ehi MG": prima l'audio gia' sentito, poi si continua col microfono
            if (pre != null && pre.length > 0) {
                raw.add(pre, pre.length);
                for (int off = 0; off < pre.length && finalText == null; off += buf.length) {
                    int n = Math.min(buf.length, pre.length - off);
                    short[] c = java.util.Arrays.copyOfRange(pre, off, off + n);
                    if (rg != null && rg.acceptWaveForm(c, n)) { String g = field(rg.getResult(), "text"); if (!g.isEmpty()) gText = join(gText, g); }
                    if (rz.acceptWaveForm(c, n)) { String txt = field(rz.getResult(), "text"); if (!txt.isEmpty()) heardSoFar = join(heardSoFar, txt); }
                }
                if (!heardSoFar.isEmpty()) finalText = heardSoFar;
                String p = field(rz.getPartialResult(), "partial");
                // solo un pezzo di "MG" (o niente): si riparte puliti e si ascolta il microfono come sempre
                String rest = com.mg4.voice.nlu.Nlu.stripWake(finalText != null ? finalText : p);
                if (rest.isEmpty()) {
                    rz.reset();
                    if (rg != null) rg.reset();
                    finalText = null;
                    heardSoFar = "";
                    gText = "";
                    p = "";
                }
                if (finalText == null && !p.isEmpty()) {
                    speechStarted = true;
                    speechAt = start;
                    lastPartial = p;
                    final String pp = p;
                    post(() -> { if (l != null) { l.onBeginningOfSpeech(); l.onPartial(pp); } });
                }
                // 1.0.0-beta.19: anche qui la frase passa da Privacy.utterance (log 08/12: conversazione di 10 parole in chiaro)
                com.mg4.voice.svc.Diag.event("stt", "audio dopo \"Ehi MG\": " + (pre.length * 1000 / RATE) + " ms"
                        + (finalText != null ? " · già una frase: \"" + com.mg4.voice.svc.Privacy.utterance(finalText) + "\""
                        : p.isEmpty() ? "" : " · iniziato: \"" + com.mg4.voice.svc.Privacy.utterance(p) + "\""));
                if (finalText != null) {
                    // la frase detta di fila puo' continuare: si ascolta ancora, a meno che non sia gia' un comando completo
                    speechStarted = true;
                    speechAt = start;
                    lastPartial = "";
                    if (!isComplete(finalText) || ListenTiming.startsLong(finalText)) finalText = null;
                }
            }

            int zeroChunks = 0, reopened = 0;
            String completeChecked = "";
            boolean complete = false;
            while (finalText == null && !cancelRequested) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                int chunkPeak = 0;
                for (int i = 0; i < n; i++) chunkPeak = Math.max(chunkPeak, Math.abs(buf[i]));
                rawPeak = Math.max(rawPeak, chunkPeak);
                // 0.8.4 (log 24/10, "picco grezzo 0" dopo "Ehi MG"): solo zeri per 0,8 s = audio zittito da Android;
                // si riapre il microfono (anche con un'altra sorgente) invece di ascoltare il nulla
                zeroChunks = chunkPeak == 0 ? zeroChunks + 1 : 0;
                if (zeroChunks == 8 && reopened < 2) {
                    reopened++;
                    com.mg4.voice.svc.Diag.error("stt", "audio a zero dal microfono: lo riapro (" + Mic.holders() + ")");
                    try { rec.stop(); } catch (Throwable ignored) {}
                    rec.release();
                    try { Thread.sleep(150); } catch (InterruptedException ignored) {}
                    rec = Mic.openStarted(bufSize, "stt", false);
                    if (rec == null) { fail(l, Mic.busyText()); return; }
                    zeroChunks = 0;
                    continue;
                }
                raw.add(buf, n);   // audio grezzo, prima del guadagno
                agc.process(buf, n);
                if (rg != null) {
                    if (rg.acceptWaveForm(buf, n)) { String g = field(rg.getResult(), "text"); if (!g.isEmpty()) gText = join(gText, g); }
                }
                final float level = rms(buf, n);
                post(() -> { if (l != null) l.onRms(level); });

                long now = System.currentTimeMillis();
                if (rz.acceptWaveForm(buf, n)) {
                    String txt = field(rz.getResult(), "text");
                    if (!txt.isEmpty()) {
                        heardSoFar = join(heardSoFar, txt);
                        lastPartial = "";
                        lastChange = now;
                        final String hs = heardSoFar;
                        post(() -> { if (l != null) l.onPartial(hs); });
                    }
                } else {
                    final String p = field(rz.getPartialResult(), "partial");
                    if (!p.equals(lastPartial)) {
                        lastPartial = p;
                        lastChange = now;
                        if (!p.isEmpty()) {
                            if (!speechStarted) {
                                speechStarted = true;
                                speechAt = now;
                                post(() -> { if (l != null) l.onBeginningOfSpeech(); });
                            }
                            final String shown = join(heardSoFar, p);
                            post(() -> { if (l != null) l.onPartial(shown); });
                        }
                    }
                }
                if (stopRequested) { endWhy = "fermato"; break; }
                if (!speechStarted && now - start > noSpeechMs) { endWhy = "nessuno ha parlato"; break; }
                String sofar = join(heardSoFar, lastPartial);
                if (!longMode && ListenTiming.startsLong(sofar)) {
                    longMode = true;
                    com.mg4.voice.svc.Diag.event("stt", "frase lunga (\"" + com.mg4.voice.svc.Privacy.utterance(sofar) + "\"): ascolto fino a "
                            + ListenTiming.MAX_UTTERANCE_LONG_MS / 1000 + " s");
                }
                // 0.9.0: se quello sentito finora e' gia' un comando completo, basta meno silenzio per chiudere
                // (risposta circa mezzo secondo prima); con un numero in fondo si aspetta (es. "ventuno... punto cinque").
                // 1.0.0-beta.8: non vale per le frasi lunghe (chiamate e numeri)
                if (!sofar.equals(completeChecked)) {
                    completeChecked = sofar;
                    complete = !longMode && isComplete(sofar);
                }
                boolean number = longMode && com.mg4.voice.nlu.Nlu.spokenDigits(sofar).length() >= 2;
                long endSilence = complete ? ListenTiming.END_SILENCE_COMPLETE_MS
                        : number ? ListenTiming.END_SILENCE_NUMBER_MS : ListenTiming.END_SILENCE_MS;
                long endQuiet = complete ? ListenTiming.END_QUIET_COMPLETE_MS : endSilence;
                String kind = complete ? "comando completo" : number ? "numero" : "frase";
                if (speechStarted && now - lastChange > endSilence) { endWhy = kind + ", testo fermo da " + endSilence + " ms"; break; }
                if (quiet > 0 && speechStarted) {
                    if (chunkPeak < quiet) {
                        if (quietSince == 0) quietSince = now;
                        else if (now - quietSince > endQuiet) { endWhy = kind + ", silenzio da " + endQuiet + " ms"; break; }
                    }
                    else quietSince = 0;
                }
                if (now - start > (longMode ? ListenTiming.MAX_UTTERANCE_LONG_MS : ListenTiming.MAX_UTTERANCE_MS)) {
                    com.mg4.voice.svc.Diag.event("stt", "tempo massimo della frase raggiunto");
                    endWhy = "tempo massimo";
                    break;
                }
            }

            com.mg4.voice.svc.Diag.event("stt", "audio: picco grezzo " + rawPeak + ", guadagno finale "
                    + String.format(java.util.Locale.ROOT, "%.1f", agc.gain()) + "x, durata "
                    + (System.currentTimeMillis() - start) + " ms"
                    + (speechAt > 0 ? ", voce dopo " + (speechAt - start) + " ms" : "") + ", fine: " + (cancelRequested ? "annullato" : endWhy));
            if (cancelRequested) return;
            if (finalText == null) finalText = join(heardSoFar, field(rz.getFinalResult(), "text"));
            if (rg != null) { String g = field(rg.getFinalResult(), "text"); if (!g.isEmpty()) gText = join(gText, g); }
            lastFree = finalText;
            lastGrammar = gText.replace("[unk]", "").trim();
            com.mg4.voice.svc.Diag.event("stt", "libero \"" + com.mg4.voice.svc.Privacy.utterance(finalText) + "\" · guidato \"" + com.mg4.voice.svc.Privacy.utterance(lastGrammar) + "\"");
            lastRawPeak = finalText.isEmpty() ? 0 : rawPeak;
            final String result = finalText;
            post(() -> {
                if (l == null) return;
                if (result.isEmpty()) l.onError("Non ho sentito nulla");
                else l.onFinal(result);
                l.onEnd();
            });
            // 0.9.0: il file WAV si scrive DOPO aver passato la frase (prima ritardava la risposta)
            if (!finalText.isEmpty() || rawPeak > 1500) Recordings.save(raw, finalText, lastGrammar);
        } catch (Throwable e) {
            Log.e(TAG, "errore durante l'ascolto", e);
            fail(l, "Errore del riconoscimento: " + e.getMessage());
        } finally {
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) {}
                rec.release();
            }
            if (rz != null) try { rz.close(); } catch (Throwable ignored) {}
            if (rg != null) try { rg.close(); } catch (Throwable ignored) {}
            if (worker == Thread.currentThread()) worker = null;
        }
    }

    /**
     * Ascolto con una grammatica data, per l'addestramento di "Ehi MG": restituisce il risultato finale in JSON
     * con le parole e la loro confidenza ("" se niente). Bloccante: da chiamare fuori dal thread principale.
     */
    public String listenGrammar(String grammarJson, long maxMs) {
        Model m = model;
        if (m == null) return "";
        AudioRecord rec = null;
        Recognizer rz = null;
        try {
            int bufSize = Math.max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT), RATE / 5 * 2);
            rec = openRecorder(MediaRecorder.AudioSource.MIC, bufSize);
            if (rec == null) return "";
            rz = new Recognizer(m, RATE, grammarJson);
            rz.setWords(true);
            rec.startRecording();
            Agc agc = new Agc(com.mg4.voice.svc.Training.startGain);
            short[] buf = new short[RATE / 10];
            long end = System.currentTimeMillis() + maxMs;
            while (System.currentTimeMillis() < end) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                agc.process(buf, n);
                if (rz.acceptWaveForm(buf, n)) {
                    String r = rz.getResult();
                    if (!field(r, "text").replace("[unk]", "").trim().isEmpty()) return r;
                }
            }
            String r = rz.getFinalResult();
            return field(r, "text").replace("[unk]", "").trim().isEmpty() ? "" : r;
        } catch (Throwable e) {
            com.mg4.voice.svc.Diag.error("stt", "ascolto con grammatica", e);
            return "";
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Throwable ignored) {} rec.release(); }
            if (rz != null) try { rz.close(); } catch (Throwable ignored) {}
        }
    }

    private static final com.mg4.voice.nlu.Nlu CHECK = new com.mg4.voice.nlu.Nlu();
    private static final java.util.regex.Pattern NUM_END = java.util.regex.Pattern.compile(
            "(?:^|\\s)(\\d+|uno|due|tre|quattro|cinque|sei|sette|otto|nove|dieci|undici|dodici|venti|ventuno|ventidue|ventitre|trenta|cento|punto|virgola|e|al|a|alla|di|del|della|dei|il|la|lo|le|i|gli|un|una|in|su|per)$");

    /** Frase gia' completa (un comando che si puo' eseguire), senza un numero o una preposizione in fondo. */
    static boolean isComplete(String partial) {
        String p = partial == null ? "" : partial.trim();
        if (p.isEmpty() || p.split("\\s+").length < 2 || NUM_END.matcher(p).find()) return false;
        try {
            com.mg4.voice.nlu.VoiceCommand v = CHECK.parse(p);
            return v.kind != com.mg4.voice.nlu.VoiceCommand.Kind.UNKNOWN && v.kind != com.mg4.voice.nlu.VoiceCommand.Kind.SMALLTALK;
        } catch (Throwable e) { return false; }
    }

    private static AudioRecord openRecorder(int source, int bufBytes) {
        try {
            AudioRecord r = new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufBytes);
            if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
            r.release();
        } catch (Throwable ignored) {}
        return null;
    }

    /** Livello 0..1 per animare la sfera (RMS in dBFS da -50 a -10). */
    private static float rms(short[] b, int n) {
        double sum = 0;
        for (int i = 0; i < n; i++) sum += (double) b[i] * b[i];
        double r = Math.sqrt(sum / Math.max(1, n)) / 32768.0;
        double db = 20 * Math.log10(Math.max(r, 1e-6));
        return (float) Math.max(0, Math.min(1, (db + 50) / 40));
    }

    private static String join(String a, String b) {
        if (a == null || a.isEmpty()) return b == null ? "" : b.trim();
        if (b == null || b.trim().isEmpty()) return a;
        return a + " " + b.trim();
    }

    private static String field(String json, String key) {
        try { return new JSONObject(json).optString(key, "").trim(); }
        catch (Exception e) { return ""; }
    }

    /** 1.0.0-beta.18: grammatica del riconoscimento guidato per la lingua (null = solo il libero). */
    static String grammarFor(String lang) {
        if ("it".equals(lang)) return com.mg4.voice.nlu.CommandPhrases.grammarJson();
        if ("en".equals(lang)) return com.mg4.voice.nlu.CommandPhrasesEn.grammarJson();
        return null;
    }

    private void fail(final Listener l, final String msg) {
        post(() -> { if (l != null) { l.onError(msg); l.onEnd(); } });
    }

    private void post(Runnable r) { main.post(r); }

    /** Termina l'ascolto e restituisce quanto capito finora. */
    @Override public void stop() { stopRequested = true; }

    /** Interrompe senza risultato. */
    @Override
    public void cancel() {
        Thread t = worker;
        if (t == null) return;
        cancelRequested = true;
        try { t.join(500); } catch (InterruptedException ignored) {}
    }

    @Override public String name() { return "Vosk offline (vosk-model-small-it-0.22)"; }

    @Override
    public void shutdown() {
        cancel();
        Model m = model;
        model = null;
        if (m != null) try { m.close(); } catch (Throwable ignored) {}
    }
}
