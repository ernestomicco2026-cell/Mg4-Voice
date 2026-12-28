// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import com.mg4.voice.nlu.Nlu;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Risultati dell'addestramento fatto in auto (procedura "Addestramento" nelle impostazioni), salvati sulla
 * radio e applicati subito:
 *  - calibrazione microfono: rumore di fondo e livello della voce → guadagno iniziale e soglia di silenzio;
 *  - correzioni: cosa sente Vosk con la TUA voce → cosa volevi dire ("comunale" → "che temperatura c'è");
 *  - varianti di "Ehi MG" / "Ciao MG" come le sente Vosk sulla tua voce;
 *  - riconoscimento guidato dall'elenco dei comandi (acceso/spento).
 */
public final class Training {

    private static final String FILE = "mg4voice_training";

    // valori in uso (letti da VoskStt e WakeWord)
    public static volatile int noisePeak;        // picco tipico del rumore (grezzo, 0 = non calibrato)
    public static volatile int speechPeak;       // picco tipico della voce (grezzo)
    public static volatile float startGain = 2f; // guadagno iniziale dell'AGC
    public static volatile boolean grammarOn = true;
    public static volatile List<String> wakeExtra = new ArrayList<>();
    /** Confidenza minima di ogni parola di "Ehi MG" nella grammatica (0,5: la decisione vera e' la verifica). */
    public static final float WAKE_CONF_DEFAULT = 0.5f;
    public static volatile float wakeConf = WAKE_CONF_DEFAULT;
    /** Soglia della verifica col riconoscimento completo (0,55 dal banco di prova, regolata dall'addestramento). */
    public static final float WAKE_VERIFY_DEFAULT = 0.50f;   // 0.8.1: 0,55 scartava un "Ehi MG" vero (log 22/10, 0,50)
    public static volatile float wakeVerify = WAKE_VERIFY_DEFAULT;
    /** Conversazione: dopo la risposta l'assistente continua ad ascoltare (impostazione, acceso di serie). */
    public static volatile boolean conversation = true;
    /** Impara da ogni sessione: frase non capita + ripetizione capita = correzione (acceso di serie). */
    public static volatile boolean autoLearn = true;

    private Training() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Carica tutto e lo applica (all'avvio del servizio e dopo ogni passo dell'addestramento). */
    public static void load(Context c) {
        SharedPreferences s = sp(c);
        noisePeak = s.getInt("noise", 0);
        speechPeak = s.getInt("speech", 0);
        startGain = s.getFloat("gain", 2f);
        grammarOn = s.getBoolean("grammar", true);
        wakeConf = s.getFloat("wakeConf2", WAKE_CONF_DEFAULT);   // chiave nuova: le soglie della 0.6.0 non valgono piu'
        wakeVerify = s.getFloat("wakeVerify2", WAKE_VERIFY_DEFAULT);
        conversation = s.getBoolean("conversation", true);
        autoLearn = s.getBoolean("autoLearn", true);
        com.mg4.voice.audio.Recordings.enabled = s.getBoolean("recordings", true);
        Nlu.setCorrections(corrections(c));
        Nlu.setUserSynonyms(synonyms(c));
        List<String> w = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s.getString("wake", "[]"));
            for (int i = 0; i < a.length(); i++) w.add(a.getString(i));
        } catch (Exception ignored) {}
        wakeExtra = w;
    }

    public static void saveMic(Context c, int noise, int speech) {
        float g = speech > 0 ? Math.max(1f, Math.min(8f, 12000f / speech)) : 2f;
        sp(c).edit().putInt("noise", noise).putInt("speech", speech).putFloat("gain", g).apply();
        load(c);
        Diag.event("addestramento", "microfono: rumore " + noise + ", voce " + speech + ", guadagno iniziale "
                + String.format(java.util.Locale.ROOT, "%.1f", g) + "x");
    }

    public static void setGrammar(Context c, boolean on) {
        sp(c).edit().putBoolean("grammar", on).apply();
        load(c);
    }

    public static void setWakeConf(Context c, float v) {
        float x = Math.max(0.35f, Math.min(0.95f, v));
        sp(c).edit().putFloat("wakeConf2", x).apply();
        load(c);
        Diag.event("addestramento", "soglia di attivazione " + String.format(java.util.Locale.ROOT, "%.2f", x));
    }

    public static void setWakeVerify(Context c, float v) {
        float x = Math.max(0.35f, Math.min(0.9f, v));
        sp(c).edit().putFloat("wakeVerify2", x).apply();
        load(c);
        Diag.event("addestramento", "soglia verifica attivazione " + String.format(java.util.Locale.ROOT, "%.2f", x));
    }

    // ---------------------------------------------------------------- addestramento automatico (in sottofondo)

    private static final List<Integer> speechObs = new ArrayList<>(), noiseObs = new ArrayList<>();
    private static volatile Context appCtx;
    public static void attach(Context c) { appCtx = c.getApplicationContext(); }

    /** Picco grezzo della voce in un comando capito: ogni 8 comandi si ricalcola il guadagno (mediana). */
    public static void observeSpeech(int rawPeak) {
        Context c = appCtx;
        if (c == null || !autoLearn || rawPeak < 300) return;
        Integer med = null;
        synchronized (speechObs) {
            speechObs.add(rawPeak);
            if (speechObs.size() >= 8) { med = median(speechObs); speechObs.clear(); }
        }
        if (med != null) {
            int noise = noisePeak;
            sp(c).edit().putInt("speech", med).putFloat("gain", Math.max(1f, Math.min(8f, 12000f / med))).apply();
            load(c);
            Diag.event("impara", "microfono: voce tipica " + med + " (rumore " + noise + "), guadagno iniziale "
                    + String.format(java.util.Locale.ROOT, "%.1f", startGain) + "x");
        }
    }

    /** Rumore di fondo misurato dalla parola di attivazione (picco grezzo minimo su 3 s): ogni 20 misure. */
    public static void observeNoise(int rawFloor) {
        Context c = appCtx;
        if (c == null || !autoLearn || rawFloor <= 0) return;
        Integer med = null;
        synchronized (noiseObs) {
            noiseObs.add(rawFloor);
            if (noiseObs.size() >= 20) { med = median(noiseObs); noiseObs.clear(); }
        }
        if (med != null && Math.abs(med - noisePeak) > noisePeak / 5 + 20) {
            sp(c).edit().putInt("noise", med).apply();
            load(c);
            Diag.event("impara", "rumore di fondo aggiornato: " + med);
        }
    }

    /** Regolazione automatica della verifica di "Ehi MG": delta < 0 = piu' facile, > 0 = piu' severa. */
    public static void nudgeWake(float delta, String why) {
        Context c = appCtx;
        if (c == null || !autoLearn) return;
        float nu = Math.max(0.40f, Math.min(0.75f, wakeVerify + delta));
        if (Math.abs(nu - wakeVerify) < 0.001f) return;
        sp(c).edit().putFloat("wakeVerify2", nu).apply();
        load(c);
        Diag.event("impara", "soglia \"Ehi MG\" " + String.format(java.util.Locale.ROOT, "%.2f", nu) + " (" + why + ")");
    }

    private static int median(List<Integer> l) {
        List<Integer> x = new ArrayList<>(l);
        java.util.Collections.sort(x);
        return x.get(x.size() / 2);
    }

    public static void setAutoLearn(Context c, boolean on) {
        sp(c).edit().putBoolean("autoLearn", on).apply();
        load(c);
    }

    public static void setRecordings(Context c, boolean on) {
        sp(c).edit().putBoolean("recordings", on).apply();
        load(c);
    }

    public static boolean recordings(Context c) { return sp(c).getBoolean("recordings", true); }

    public static void setConversation(Context c, boolean on) {
        sp(c).edit().putBoolean("conversation", on).apply();
        load(c);
    }

    // ---------------------------------------------------------------- correzioni

    public static Map<String, String> corrections(Context c) {
        Map<String, String> m = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(sp(c).getString("corr", "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) { String k = it.next(); m.put(k, o.getString(k)); }
        } catch (Exception ignored) {}
        return m;
    }

    // ---------------------------------------------------------------- sinonimi (scelti da te)

    public static Map<String, String> synonyms(Context c) {
        Map<String, String> m = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(sp(c).getString("syn", "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) { String k = it.next(); m.put(k, o.getString(k)); }
        } catch (Exception ignored) {}
        return m;
    }

    /** "quando dico <parola> intendo <frase>": si salvano in forma normalizzata (minuscolo, senza accenti). */
    public static void addSynonym(Context c, String said, String meant) {
        String k = Nlu.normalizeForMatch(said), v = meant == null ? "" : meant.toLowerCase(java.util.Locale.ROOT).trim();
        if (k.isEmpty() || v.isEmpty() || k.equals(v)) return;
        Map<String, String> m = synonyms(c);
        m.put(k, v);
        sp(c).edit().putString("syn", new JSONObject(m).toString()).apply();
        load(c);
        Diag.event("sinonimi", "\"" + k + "\" = \"" + v + "\"");
    }

    public static void removeSynonym(Context c, String said) {
        Map<String, String> m = synonyms(c);
        if (m.remove(Nlu.normalizeForMatch(said)) == null) return;
        sp(c).edit().putString("syn", new JSONObject(m).toString()).apply();
        load(c);
        Diag.event("sinonimi", "tolto \"" + said + "\"");
    }

    /** Toglie una correzione (es. imparata in automatico ma sbagliata: "no, hai capito male"). */
    public static void removeCorrection(Context c, String heard) {
        Map<String, String> m = corrections(c);
        if (m.remove(Nlu.normalizeForMatch(heard)) == null) return;
        sp(c).edit().putString("corr", new JSONObject(m).toString()).apply();
        load(c);
        Diag.event("addestramento", "dimenticato: \"" + heard + "\"");
    }

    /** 1.0.0-beta.8: cancella tutte le frasi imparate (le correzioni), non i sinonimi ne' la taratura. */
    public static void clearCorrections(Context c) {
        int n = corrections(c).size();
        sp(c).edit().putString("corr", "{}").apply();
        load(c);
        Diag.event("addestramento", "cancellate tutte le frasi imparate (" + n + ")");
    }

    public static void addCorrection(Context c, String heard, String meant) {
        Map<String, String> m = corrections(c);
        m.put(Nlu.normalizeForMatch(heard), meant);
        sp(c).edit().putString("corr", new JSONObject(m).toString()).apply();
        load(c);
        Diag.event("addestramento", "imparato: \"" + heard + "\" = \"" + meant + "\"");
    }

    // ---------------------------------------------------------------- parola di attivazione

    public static void addWake(Context c, String heard) {
        String h = heard.toLowerCase(java.util.Locale.ROOT).trim();
        int words = h.isEmpty() ? 0 : h.split("\\s+").length;
        // almeno 2 parole e 6 lettere: una parola isolata ("e", "mi") farebbe scattare l'assistente di continuo
        if (words < 2 || words > 4 || h.replace(" ", "").length() < 6) {
            Diag.event("addestramento", "variante di attivazione scartata (troppo corta o lunga): \"" + h + "\"");
            return;
        }
        List<String> w = new ArrayList<>(wakeExtra);
        if (w.contains(h)) return;
        w.add(h);
        sp(c).edit().putString("wake", new JSONArray(w).toString()).apply();
        load(c);
        Diag.event("addestramento", "variante di attivazione aggiunta: \"" + h + "\"");
    }

    public static void reset(Context c) {
        // si azzera cio' che e' stato imparato, non gli interruttori (conversazione, registrazioni...)
        SharedPreferences s = sp(c);
        boolean conv = s.getBoolean("conversation", true), al = s.getBoolean("autoLearn", true), rec = s.getBoolean("recordings", true);
        String syn = s.getString("syn", "{}");   // i sinonimi scelti da te restano
        s.edit().clear().putBoolean("conversation", conv).putBoolean("autoLearn", al).putBoolean("recordings", rec)
                .putString("syn", syn).apply();
        load(c);
        Diag.event("addestramento", "addestramento azzerato");
    }

    public static String summary(Context c) {
        return "rumore " + noisePeak + " · voce " + speechPeak + " · guadagno "
                + String.format(java.util.Locale.ROOT, "%.1f", startGain) + "x · correzioni " + corrections(c).size() + " · sinonimi " + synonyms(c).size()
                + " · soglia attivazione " + String.format(java.util.Locale.ROOT, "%.2f", wakeVerify) + " · elenco comandi " + (grammarOn ? "sì" : "no");
    }

    // ---------------------------------------------------------------- misura del microfono

    /**
     * 1.0.0-beta.7: il microfono registra davvero? Prova di 1 s; se arrivano solo zeri (o non si apre) si riafferma
     * il focus vocale, si aspetta e si riprova, fino a 3 volte. null = pronto, altrimenti il motivo.
     */
    public static String micReady() {
        for (int i = 0; i < 3; i++) {
            int[] m = measure(1000);
            if (m[1] > 0) return null;
            com.mg4.voice.svc.AssistantService.reassertFocusNow("configurazione: microfono a zero");
            Diag.event("configurazione", "microfono a zero (tentativo " + (i + 1) + " di 3): " + com.mg4.voice.audio.Mic.holders());
            try { Thread.sleep(2500); } catch (InterruptedException e) { return "interrotto"; }
        }
        return "microfono occupato (" + com.mg4.voice.audio.Mic.holders() + ")";
    }

    /** Registra per ms millisecondi (sorgente MIC): {mediana dei picchi ogni 100 ms, massimo, 90° percentile}. */
    public static int[] measure(long ms) {
        AudioRecord r = null;
        List<Integer> peaks = new ArrayList<>();
        int max = 0;
        try {
            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            // 1.0.0-beta.7: come l'ascolto vero, MIC e se occupato le altre sorgenti (prima solo MIC: con il microfono
            // tenuto dall'assistente originale la misura dava 0 e la configurazione segnava "voce 0, picco 0")
            r = com.mg4.voice.audio.Mic.openStarted(Math.max(min, 6400), "misura", true);
            if (r == null) return new int[]{0, 0, 0};
            short[] b = new short[1600];
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                int n = r.read(b, 0, b.length);
                int p = 0;
                for (int i = 0; i < n; i++) p = Math.max(p, Math.abs(b[i]));
                if (n > 0) { peaks.add(p); max = Math.max(max, p); }
            }
        } catch (Throwable e) {
            Diag.error("addestramento", "misura microfono", e);
        } finally {
            if (r != null) { try { r.stop(); } catch (Throwable ignored) {} r.release(); }
        }
        if (peaks.isEmpty()) return new int[]{0, 0, 0};
        java.util.Collections.sort(peaks);
        return new int[]{peaks.get(peaks.size() / 2), max, peaks.get(Math.min(peaks.size() - 1, peaks.size() * 9 / 10))};
    }
}
