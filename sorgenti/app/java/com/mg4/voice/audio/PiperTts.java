package com.mg4.voice.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Voce italiana offline: Piper (VITS) eseguito con sherpa-onnx.
 *
 * Negli assets, cartella {@value #ASSET_DIR}: il modello .onnx, tokens.txt ed espeak-ng-data/
 * (il pacchetto "vits-piper-it_IT-..." di sherpa-onnx). Il modello e tokens si leggono
 * direttamente dagli assets; espeak-ng-data viene copiata in memoria interna al primo avvio.
 *
 * La sintesi gira in un thread dedicato; l'audio esce con AudioTrack (uso "assistente") e,
 * mentre parla, chiede il focus audio transitorio con abbassamento della musica.
 */
public final class PiperTts implements TtsEngine {

    private static final String TAG = "MG4Voce.Piper";
    public static final String ASSET_DIR = "tts-it";

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final AtomicInteger generation = new AtomicInteger();

    private Listener listener;
    private volatile OfflineTts tts;
    private volatile AudioTrack track;
    private volatile boolean speaking;
    private volatile String error;
    private AudioFocusRequest focusReq;
    /** Voce pre-registrata (Kokoro Sara/Nicola); null = solo Piper. */
    private volatile ClipVoice clips;

    /** Sceglie la voce: "sara", "nicola" (registrate) o "riccardo" (Piper dal vivo). */
    public void setVoice(final String v) {
        exec.execute(() -> {
            ClipVoice c = v == null || v.isEmpty() || "piper".equals(v) || "riccardo".equals(v) ? null : ClipVoice.load(ctx, v);
            clips = c;
            com.mg4.voice.svc.Diag.put("voce.scelta", c != null ? c.name() + " (" + c.size() + " frasi registrate, riserva Piper)" : "solo Piper");
        });
    }

    public PiperTts(Context c) { this.ctx = c.getApplicationContext(); }

    /** true se la voce e' inclusa nell'APK. */
    public static boolean isBundled(Context c) {
        if (packModel(c) != null) return true;
        return findModel(c) != null && AssetFiles.exists(c, ASSET_DIR + "/tokens.txt");
    }

    /** 1.0: voce di riserva dal pacchetto della lingua (file .onnx), oppure null. */
    private static File packModel(Context c) {
        File d = com.mg4.voice.svc.Packs.piperDir(c, com.mg4.voice.svc.Packs.lang(c));
        if (d == null) return null;
        File[] l = d.listFiles();
        if (l != null) for (File f : l) if (f.getName().endsWith(".onnx")) return f;
        return null;
    }

    /** true se c'e' almeno una voce: registrata (pacchetto) o Piper. */
    public static boolean hasAnyVoice(Context c, String voiceId) {
        return isBundled(c) || com.mg4.voice.svc.Packs.voiceDir(c, voiceId) != null;
    }

    private static String findModel(Context c) {
        try {
            String[] list = c.getAssets().list(ASSET_DIR);
            if (list != null) for (String f : list) if (f.endsWith(".onnx")) return ASSET_DIR + "/" + f;
        } catch (Exception ignored) {}
        return null;
    }

    @Override
    public void init(final Listener l) {
        this.listener = l;
        exec.execute(() -> {
            long t0 = System.currentTimeMillis();
            try {
                File pm = packModel(ctx);
                String model, tokens, dataDir = "";
                if (pm != null) {
                    // 1.0: dal pacchetto lingua (file normali)
                    model = pm.getAbsolutePath();
                    tokens = new File(pm.getParentFile(), "tokens.txt").getAbsolutePath();
                    File esp = new File(pm.getParentFile(), "espeak-ng-data");
                    if (esp.isDirectory()) dataDir = esp.getAbsolutePath();
                } else {
                    model = findModel(ctx);
                    if (model == null) throw new IllegalStateException("voce Piper non installata");
                    tokens = ASSET_DIR + "/tokens.txt";
                    if (AssetFiles.exists(ctx, ASSET_DIR + "/espeak-ng-data")) {
                        File d = AssetFiles.sync(ctx, ASSET_DIR + "/espeak-ng-data");
                        dataDir = d.getAbsolutePath();
                    }
                }

                OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
                vits.setModel(model);
                vits.setTokens(tokens);
                vits.setDataDir(dataDir);
                vits.setLexicon("");
                vits.setDictDir("");
                vits.setNoiseScale(0.667f);
                vits.setNoiseScaleW(0.8f);
                vits.setLengthScale(1.0f);

                OfflineTtsModelConfig mc = new OfflineTtsModelConfig();
                mc.setVits(vits);
                mc.setNumThreads(2);
                mc.setDebug(false);
                mc.setProvider("cpu");

                OfflineTtsConfig cfg = new OfflineTtsConfig();
                cfg.setModel(mc);
                cfg.setMaxNumSentences(1);

                tts = new OfflineTts(pm != null ? null : ctx.getAssets(), cfg);
                Log.i(TAG, "voce pronta in " + (System.currentTimeMillis() - t0) + " ms, "
                        + tts.sampleRate() + " Hz");
                // riscaldamento: la prima inferenza e' sempre piu' lenta
                try { tts.generate("ok", 0, 1.0f); } catch (Throwable ignored) {}
                main.post(() -> { if (listener != null) listener.onReady(true); });
            } catch (Throwable e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
                Log.e(TAG, "init fallito", e);
                main.post(() -> { if (listener != null) listener.onError("Voce Piper: " + error); });
            }
        });
    }

    public String error() { return error; }

    @Override
    public void speak(final String text) {
        if ((tts == null && clips == null) || text == null || text.trim().isEmpty()) return;
        final int gen = generation.incrementAndGet();
        stopTrack();
        exec.execute(() -> {
            if (gen != generation.get()) return; // superato da una frase piu' recente
            ClipVoice cv = clips;
            if (cv != null) {
                try {
                    int[] rate = new int[1];
                    float[][] a = cv.render(text, rate);
                    if (gen != generation.get()) return;
                    if (a != null) { play(a[0], rate[0], gen); return; }
                } catch (Throwable e) { Log.e(TAG, "voce registrata", e); }
            }
            OfflineTts engine = tts;
            if (engine == null) return;
            try {
                GeneratedAudio audio = engine.generate(prepare(text), 0, 1.0f);
                if (gen != generation.get()) return;
                play(audio.getSamples(), audio.getSampleRate(), gen);
            } catch (Throwable e) {
                Log.e(TAG, "sintesi fallita", e);
                finish();
            }
        });
    }

    private void play(float[] samples, int rate, int gen) {
        if (samples == null || samples.length == 0) { finish(); return; }
        int minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(Math.max(minBuf, rate * 4 / 5))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track = t;
        requestFocus();
        speaking = true;
        main.post(() -> { if (listener != null) listener.onSpeakStart(); });
        try {
            t.play();
            int off = 0, chunk = rate / 10;
            while (off < samples.length && gen == generation.get()) {
                int n = Math.min(chunk, samples.length - off);
                int w = t.write(samples, off, n, AudioTrack.WRITE_BLOCKING);
                if (w <= 0) break;
                off += w;
            }
            if (gen == generation.get()) {
                // aspetta che il buffer finisca di suonare
                long waitMs = (long) (Math.max(minBuf, rate * 4 / 5) / 4.0 / rate * 1000) + 120;
                try { Thread.sleep(waitMs); } catch (InterruptedException ignored) {}
            }
        } finally {
            try { t.stop(); } catch (Throwable ignored) {}
            t.release();
            if (track == t) track = null;
            if (gen == generation.get()) finish();
        }
    }

    private void finish() {
        speaking = false;
        abandonFocus();
        main.post(() -> { if (listener != null) listener.onSpeakDone(); });
    }

    private void requestFocus() {
        abandonFocus();
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .build();
            am.requestAudioFocus(focusReq);
        } catch (Throwable ignored) {}
    }

    private void abandonFocus() {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && focusReq != null) am.abandonAudioFocusRequest(focusReq);
        } catch (Throwable ignored) {}
        focusReq = null;
    }

    private static final Pattern APOS_ACCENT = Pattern.compile("([aeiouAEIOU])'(?=[\\s.,;:!?]|$)");

    /** Le risposte usano "e'" al posto di "è": per la pronuncia rimetto gli accenti veri. */
    static String prepare(String s) {
        Matcher m = APOS_ACCENT.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String v = m.group(1);
            String r;
            switch (v) {
                case "a": r = "à"; break; case "e": r = "è"; break; case "i": r = "ì"; break;
                case "o": r = "ò"; break; case "u": r = "ù"; break;
                case "A": r = "À"; break; case "E": r = "È"; break; case "I": r = "Ì"; break;
                case "O": r = "Ò"; break; default: r = "Ù"; break;
            }
            m.appendReplacement(sb, r);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private void stopTrack() {
        AudioTrack t = track;
        if (t != null) try { t.pause(); t.flush(); } catch (Throwable ignored) {}
    }

    @Override
    public void stop() {
        generation.incrementAndGet();
        stopTrack();
        if (speaking) finish();
    }

    @Override public boolean isSpeaking() { return speaking; }
    @Override public boolean isItalianAvailable() { return tts != null; }
    @Override public String name() { ClipVoice c = clips; return c != null ? "Kokoro " + c.name() + " (registrata) + Piper" : "Piper offline (sherpa-onnx)"; }

    @Override
    public void shutdown() {
        stop();
        exec.execute(() -> {
            OfflineTts t = tts;
            tts = null;
            if (t != null) try { t.release(); } catch (Throwable ignored) {}
        });
        exec.shutdown();
    }
}
