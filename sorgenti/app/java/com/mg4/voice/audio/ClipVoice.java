// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import com.mg4.voice.svc.Diag;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Voce pre-registrata (0.9.0): le risposte dell'assistente sono quasi sempre le stesse, quindi sono state
 * registrate prima con Kokoro (voci Sara e Nicola), che dal vivo sarebbe troppo lento sull'autoradio.
 *
 * assets/voce/&lt;voce&gt;/index.txt: "chiave\tfile.ogg" per ogni frase (chiave = testo in minuscolo, senza
 * punteggiatura, con gli accenti veri). Una risposta si compone di una o piu' frasi registrate e numeri
 * ("La batteria è al 78 per cento." e' intera; "Hai circa 296 chilometri di autonomia." = 3 pezzi).
 * Se manca anche un solo pezzo (nomi di contatti, stazioni...) risponde null e parla la voce di riserva (Piper).
 */
public final class ClipVoice {

    public static final String[] VOICES = {"sara", "nicola"};
    private static final int GAP_MS = 70;

    private final Context ctx;
    private final String voice;
    private final Map<String, String> index = new HashMap<>();
    private int maxWords = 1;
    private final Set<String> missingLogged = new HashSet<>();

    /** Voce caricata, oppure null se non c'e' nell'APK. */
    public static ClipVoice load(Context c, String voice) {
        // 1.0: id del pacchetto ("voice-it-sara") in files/packs; per le prove anche assets/voce/<nome>
        java.io.File dir = com.mg4.voice.svc.Packs.voiceDir(c, voice);
        String asset = voice.startsWith("voice-") ? voice.substring(voice.lastIndexOf('-') + 1) : voice;
        ClipVoice v = new ClipVoice(c, asset, dir);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(dir != null
                ? new java.io.FileInputStream(new java.io.File(dir, "index.txt")) : c.getAssets().open("voce/" + asset + "/index.txt"), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String k = line.substring(0, tab);
                v.index.put(k, line.substring(tab + 1));
                v.maxWords = Math.max(v.maxWords, k.split(" ").length);
            }
        } catch (Exception e) {
            return null;
        }
        return v.index.isEmpty() ? null : v;
    }

    private final java.io.File dir;

    private ClipVoice(Context c, String voice, java.io.File dir) { this.ctx = c.getApplicationContext(); this.voice = voice; this.dir = dir; }

    public String name() { return voice; }
    public int size() { return index.size(); }

    /** Stessa normalizzazione usata per creare le registrazioni (tools/voce/build_list.py). */
    static String key(String s) {
        String t = PiperTts.prepare(s).toLowerCase(Locale.ROOT);
        t = t.replaceAll("(\\d)[.,](\\d)", "$1 virgola $2");
        t = t.replaceAll("[^a-zàèéìòù0-9' ]", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** I file da suonare in fila per dire il testo, oppure null se qualche pezzo non e' registrato. */
    List<String> plan(String text) {
        String k = key(text);
        if (k.isEmpty()) return null;
        String whole = index.get(k);
        if (whole != null) { List<String> l = new ArrayList<>(); l.add(whole); return l; }
        String[] w = k.split(" ");
        // la scomposizione con meno pezzi possibile (programmazione dinamica)
        int n = w.length;
        int[] best = new int[n + 1];
        int[] from = new int[n + 1];
        java.util.Arrays.fill(best, Integer.MAX_VALUE);
        best[0] = 0;
        for (int i = 0; i < n; i++) {
            if (best[i] == Integer.MAX_VALUE) continue;
            StringBuilder sb = new StringBuilder();
            for (int j = i; j < n && j - i < maxWords; j++) {
                if (j > i) sb.append(' ');
                sb.append(w[j]);
                if (index.containsKey(sb.toString()) && best[i] + 1 < best[j + 1]) { best[j + 1] = best[i] + 1; from[j + 1] = i; }
            }
        }
        if (best[n] == Integer.MAX_VALUE) {
            if (missingLogged.add(k) && missingLogged.size() < 200) Diag.event("voce", "frase non registrata, uso la voce di riserva: \"" + text + "\"");
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (int e = n; e > 0; e = from[e]) {
            StringBuilder sb = new StringBuilder();
            for (int j = from[e]; j < e; j++) { if (j > from[e]) sb.append(' '); sb.append(w[j]); }
            parts.add(0, index.get(sb.toString()));
        }
        return parts;
    }

    /**
     * 1.0.0-beta.6: frase quasi tutta registrata (per esempio "Chiamo Mamma."): i pezzi registrati con la voce
     * scelta e le parole mancanti (nomi di contatti, stazioni...) come testo da generare al momento con Piper.
     * Elementi: nome del file .ogg, oppure "piper:" + testo. null se mancano piu' di 3 parole o non c'e' nulla di registrato.
     */
    List<String> planMixed(String text) {
        String k = key(text);
        if (k.isEmpty()) return null;
        String[] w = k.split(" ");
        int n = w.length;
        final int MISS = 100;   // una parola mancante costa piu' di qualsiasi scomposizione registrata
        int[] best = new int[n + 1], from = new int[n + 1];
        boolean[] miss = new boolean[n + 1];
        java.util.Arrays.fill(best, Integer.MAX_VALUE);
        best[0] = 0;
        for (int i = 0; i < n; i++) {
            if (best[i] == Integer.MAX_VALUE) continue;
            if (best[i] + MISS < best[i + 1]) { best[i + 1] = best[i] + MISS; from[i + 1] = i; miss[i + 1] = true; }
            StringBuilder sb = new StringBuilder();
            for (int j = i; j < n && j - i < maxWords; j++) {
                if (j > i) sb.append(' ');
                sb.append(w[j]);
                if (index.containsKey(sb.toString()) && best[i] + 1 < best[j + 1]) { best[j + 1] = best[i] + 1; from[j + 1] = i; miss[j + 1] = false; }
            }
        }
        if (best[n] / MISS > 3 || best[n] % MISS == 0) return null;
        List<String> parts = new ArrayList<>();
        for (int e = n; e > 0; e = from[e]) {
            StringBuilder sb = new StringBuilder();
            for (int j = from[e]; j < e; j++) { if (j > from[e]) sb.append(' '); sb.append(w[j]); }
            if (miss[e]) {
                // parole mancanti vicine: un solo pezzo di Piper
                if (!parts.isEmpty() && parts.get(0).startsWith("piper:")) parts.set(0, "piper:" + sb + " " + parts.get(0).substring(6));
                else parts.add(0, "piper:" + sb);
            } else parts.add(0, index.get(sb.toString()));
        }
        return parts;
    }

    /** Decodifica un pezzo registrato (per la frase mista). */
    short[] decodePart(String file, int[] rateOut) { return decode(file, rateOut); }

    /** Audio pronto da suonare: campioni float e frequenza; null se non si puo' dire con le registrazioni. */
    public float[][] render(String text, int[] rateOut) {
        List<String> files = plan(text);
        if (files == null) return null;
        List<short[]> pcm = new ArrayList<>();
        int rate = 0, total = 0;
        for (String f : files) {
            int[] r = new int[1];
            short[] s = decode(f, r);
            if (s == null) return null;
            if (rate == 0) rate = r[0];
            if (r[0] != rate) return null;
            pcm.add(s);
            total += s.length;
        }
        int gap = rate * GAP_MS / 1000;
        float[] out = new float[total + gap * Math.max(0, pcm.size() - 1)];
        int off = 0;
        for (int i = 0; i < pcm.size(); i++) {
            short[] s = pcm.get(i);
            for (short v : s) out[off++] = v / 32768f;
            if (i < pcm.size() - 1) off += gap;
        }
        rateOut[0] = rate;
        return new float[][]{out};
    }

    /** Decodifica un .ogg degli assets (Vorbis) in PCM 16 bit mono. */
    private short[] decode(String file, int[] rateOut) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        String asset = "voce/" + voice + "/" + file;
        try {
            if (dir != null) ex.setDataSource(new java.io.File(dir, file).getAbsolutePath());
            else try (AssetFileDescriptor fd = ctx.getAssets().openFd(asset)) {
                ex.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            }
            MediaFormat fmt = ex.getTrackFormat(0);
            ex.selectTrack(0);
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();
            int rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            short[] buf = new short[rate * 4];
            int len = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false;
            long deadline = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < deadline) {
                if (!inDone) {
                    int ii = codec.dequeueInputBuffer(5000);
                    if (ii >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(ii);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { codec.queueInputBuffer(ii, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int oi = codec.dequeueOutputBuffer(info, 5000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (oi >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(oi);
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    ShortBuffer sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer();
                    int frames = sb.remaining() / channels;
                    if (len + frames > buf.length) buf = java.util.Arrays.copyOf(buf, Math.max(buf.length * 2, len + frames));
                    for (int i = 0; i < frames; i++) {
                        buf[len++] = sb.get(i * channels);   // primo canale
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            rateOut[0] = rate;
            return java.util.Arrays.copyOf(buf, len);
        } catch (Throwable e) {
            Diag.error("voce", "registrazione " + asset + ": " + e);
            return null;
        } finally {
            if (codec != null) try { codec.stop(); codec.release(); } catch (Throwable ignored) {}
            ex.release();
        }
    }
}
