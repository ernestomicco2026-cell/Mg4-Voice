// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotterResult;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;
import com.mg4.voice.svc.Diag;

import org.vosk.Model;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 1.0.0-beta.8, IN PROVA: parola di attivazione con la ricerca di parole chiave di sherpa-onnx (KeywordSpotter),
 * attivabile nelle impostazioni ("Metodo di attivazione"); di default resta WakeWord (Vosk con grammatica).
 *
 * Modello: sherpa-onnx-kws-zipformer-gigaspeech-3.3M (inglese, BPE, Apache 2.0, circa 5 MB in int8) negli assets
 * (cartella "kws"). Le parole chiave sono "Ehi MG" / "Ciao MG" scritte come si pronunciano ("HEY EM GEE",
 * "CHAO EM GEE"...), nel file assets/kws/keywords.txt.
 * Dopo un'attivazione si fa la stessa verifica di WakeWord: il riconoscimento completo di Vosk deve sentire qualcosa
 * di simile a "ehi emme gi" (WakeWord.soundScore), cosi' i falsi allarmi restano bassi.
 */
public final class KwsWake {

    private static final int RATE = 16000;
    private static final int RING = RATE * 6;
    public static final String ASSET_DIR = "kws";
    /** Soglia della ricerca: piu' bassa = piu' attivazioni (e piu' falsi allarmi). Scelta sul banco di prova. */
    public static volatile float threshold = 0.02f;
    public static volatile float boost = 4.0f;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Thread worker;
    private volatile AtomicBoolean stopFlag;
    private volatile long lastTriggerMs;
    private static KeywordSpotter spotter;
    private static String loadError;
    private static int hits, rejected;

    public static boolean available(Context c) { return AssetFiles.exists(c, ASSET_DIR + "/tokens.txt"); }

    public boolean isRunning() { Thread t = worker; return t != null && t.isAlive(); }

    public synchronized void start(final Context ctx, final Model verifyModel, final WakeWord.Listener l) {
        if (isRunning()) return;
        final AtomicBoolean flag = new AtomicBoolean(false);
        stopFlag = flag;
        Thread t = new Thread(() -> loop(ctx, verifyModel, l, flag), "wake-kws");
        worker = t;
        t.start();
    }

    public synchronized void stop() {
        Thread t = worker;
        AtomicBoolean f = stopFlag;
        if (f != null) f.set(true);
        if (t == null) return;
        if (t != Thread.currentThread()) { try { t.join(1500); } catch (InterruptedException ignored) {} }
        if (!t.isAlive()) worker = null;
    }

    private static synchronized KeywordSpotter spotter(Context ctx) {
        if (spotter != null) return spotter;
        try {
            File d = AssetFiles.sync(ctx, ASSET_DIR);
            OnlineTransducerModelConfig tr = new OnlineTransducerModelConfig();
            tr.setEncoder(new File(d, "encoder.int8.onnx").getAbsolutePath());
            tr.setDecoder(new File(d, "decoder.int8.onnx").getAbsolutePath());
            tr.setJoiner(new File(d, "joiner.int8.onnx").getAbsolutePath());
            OnlineModelConfig mc = new OnlineModelConfig();
            mc.setTransducer(tr);
            mc.setTokens(new File(d, "tokens.txt").getAbsolutePath());
            mc.setNumThreads(1);
            mc.setProvider("cpu");
            FeatureConfig fc = new FeatureConfig();
            fc.setSampleRate(RATE);
            fc.setFeatureDim(80);
            KeywordSpotterConfig cfg = new KeywordSpotterConfig();
            cfg.setFeatConfig(fc);
            cfg.setModelConfig(mc);
            cfg.setMaxActivePaths(8);
            cfg.setKeywordsFile(new File(d, "keywords.txt").getAbsolutePath());
            cfg.setKeywordsScore(boost);
            cfg.setKeywordsThreshold(threshold);
            cfg.setNumTrailingBlanks(1);
            spotter = new KeywordSpotter(null, cfg);
            loadError = null;
        } catch (Throwable e) {
            loadError = e.getClass().getSimpleName() + ": " + e.getMessage();
            Diag.error("wake", "parole chiave sherpa-onnx non caricate: " + loadError);
        }
        return spotter;
    }

    private void loop(Context ctx, Model verifyModel, WakeWord.Listener l, AtomicBoolean stop) {
        AudioRecord rec = null;
        OnlineStream st = null;
        boolean started = false;
        try {
            KeywordSpotter ks = spotter(ctx);
            if (ks == null || stop.get()) return;
            st = ks.createStream("");
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = Mic.openStarted(Math.max(min, RATE / 5 * 2), "wake-kws", true);
            if (rec == null) { try { Thread.sleep(1000); } catch (InterruptedException ignored) {} return; }
            started = true;
            publish();
            Diag.event("wake", "in ascolto (sherpa-onnx, in prova) di \"Ehi MG\" / \"Ciao MG\" · soglia "
                    + String.format(Locale.ROOT, "%.2f", threshold));
            short[] buf = new short[RATE / 10];
            short[] ring = new short[RING];
            float[] f = new float[buf.length];
            long total = 0;
            Agc agc = new Agc();
            while (!stop.get()) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                agc.process(buf, n);
                for (int i = 0; i < n; i++) { ring[(int) ((total + i) % RING)] = buf[i]; f[i] = buf[i] / 32768f; }
                total += n;
                st.acceptWaveform(n == f.length ? f : java.util.Arrays.copyOf(f, n), RATE);
                String kw = null;
                while (ks.isReady(st)) {
                    ks.decode(st);
                    KeywordSpotterResult r = ks.getResult(st);
                    if (r != null && r.getKeyword() != null && !r.getKeyword().isEmpty()) { kw = r.getKeyword(); ks.reset(st); }
                }
                if (kw == null || System.currentTimeMillis() - lastTriggerMs < 2500) continue;
                // verifica con il riconoscimento completo di Vosk sugli ultimi 1,8 s
                long a = Math.max(total - RING + 1, total - (long) (RATE * 1.8));
                String heard = verifyModel != null ? freeText(verifyModel, ring, a, total) : "";
                float score = verifyModel != null ? WakeWord.soundScore(heard) : 1f;
                float th = com.mg4.voice.svc.Training.wakeVerify;
                if (score < th) {
                    rejected++;
                    publish();
                    Diag.event("wake", "sherpa-onnx \"" + kw + "\" scartata dalla verifica: sentito \"" + heard + "\" · "
                            + String.format(Locale.ROOT, "%.2f", score));
                    continue;
                }
                hits++;
                publish();
                lastTriggerMs = System.currentTimeMillis();
                Diag.event("wake", "parola di attivazione (sherpa-onnx): \"" + kw + "\" · verifica \"" + heard + "\" "
                        + String.format(Locale.ROOT, "%.2f", score));
                final String h = kw;
                main.post(() -> { if (l != null && !stop.get()) l.onWake(h, null); });
            }
        } catch (Throwable e) {
            Diag.error("wake", "ascolto sherpa-onnx interrotto", e);
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Throwable ignored) {} rec.release(); }
            if (st != null) try { st.release(); } catch (Throwable ignored) {}
            if (started) Diag.event("wake", "ascolto sherpa-onnx fermo");
            if (worker == Thread.currentThread()) worker = null;
        }
    }

    private static void publish() {
        Diag.put("wake.taratura", "metodo sherpa-onnx (in prova) · soglia " + String.format(Locale.ROOT, "%.2f", threshold)
                + " · verifica " + String.format(Locale.ROOT, "%.2f", com.mg4.voice.svc.Training.wakeVerify)
                + " · attivazioni " + hits + " · scarti verifica " + rejected + (loadError != null ? " · errore " + loadError : ""));
    }

    private static String freeText(Model model, short[] ring, long a, long b) {
        org.vosk.Recognizer f = null;
        try {
            f = new org.vosk.Recognizer(model, RATE);
            int len = (int) (b - a);
            short[] seg = new short[len];
            for (int i = 0; i < len; i++) seg[i] = ring[(int) ((a + i) % RING)];
            f.acceptWaveForm(seg, len);
            return new org.json.JSONObject(f.getFinalResult()).optString("text", "").trim();
        } catch (Throwable e) {
            return "";
        } finally {
            if (f != null) try { f.close(); } catch (Throwable ignored) {}
        }
    }
}
