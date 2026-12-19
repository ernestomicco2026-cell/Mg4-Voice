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
 */
public final class WakeWord {

    /** tail = audio dopo la frase (comando detto di fila) o silenzio; null se non disponibile. */
    public interface Listener { void onWake(String phrase, short[] tail); }

    private static final int RATE = 16000;
    private static final int RING = 16000 * 12;            // ultimi 12 s di audio (gia' con il guadagno)
    static final String[] PHRASES = {"ehi emmegi", "ciao emmegi"};
    /** Come suona la frase vera nel riconoscimento completo (senza spazi): per la verifica. */
    private static final String[] SOUNDS = {"ehiemmegi", "eiemmegi", "emmegi", "ciaoemmegi", "ciaomg", "eimg", "heiemmegi", "ehimg"};
    private static final String TOKENS = "(^| )(mg|meg|emmegi|emme|magi|magia|amg|emg|emmeg)( |$)";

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
            rz = new Recognizer(model, RATE, grammar());
            rz.setWords(true);
            if (stop.get()) return;
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            // 0.8.4: MIC e, se occupato, le altre sorgenti; nel log chi lo tiene (Mic)
            rec = Mic.openStarted(Math.max(min, RATE / 5 * 2), "wake", busyStreak % 20 != 0);
            if (rec == null) { busy("microfono occupato"); return; }
            if (busyStreak > 0) Diag.event("wake", "microfono di nuovo libero dopo " + busyStreak + " tentativi");
            busyStreak = 0;
            started = true;
            Diag.event("wake", "in ascolto di \"Ehi MG\" / \"Hey MG\" / \"Ciao MG\" (confidenza "
                    + f2(Training.wakeConf) + ", verifica " + f2(verifyThreshold()) + ")");
            short[] buf = new short[RATE / 10];
            short[] ring = new short[RING];
            int[] peaks = new int[30];   // picchi degli ultimi 3 s, per il livello del rumore
            int[] rawPeaks = new int[30];
            long lastNoiseObs = System.currentTimeMillis();
            long total = 0;              // campioni dati al riconoscitore dall'inizio
            Agc agc = new Agc();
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
                if (!rz.acceptWaveForm(buf, n)) continue;   // solo risultati finali
                Verdict v = judge(rz.getResult(), Training.wakeConf);
                if (v == null) continue;                     // solo [unk]: parlato qualsiasi, ignorato
                if (!v.ok) { Diag.event("wake", "scartata: " + v.why); continue; }
                if (System.currentTimeMillis() - lastTriggerMs < 2500) continue;

                // ---- verifica con il riconoscimento completo sul pezzo della frase
                long a = Math.max(total - RING + 1, (long) ((v.startSec - 0.15) * RATE));
                long b = Math.min(total, (long) ((v.endSec + 0.2) * RATE));
                String heard = b > a ? freeText(model, ring, a, b) : "";
                float score = soundScore(heard);
                float th = verifyThreshold();
                if (score < th) {
                    lastRejectMs = System.currentTimeMillis();
                    Diag.event("wake", "scartata dalla verifica: sentito \"" + heard + "\" · somiglianza " + f2(score)
                            + " sotto " + f2(th) + " (" + v.why + ")");
                    continue;
                }
                lastTriggerMs = System.currentTimeMillis();
                lastHitConf = v.minConf;
                lastHitScore = score;
                Diag.event("wake", "parola di attivazione: \"" + v.phrase + "\" (" + v.why + " · verifica \"" + heard
                        + "\" " + f2(score) + ")");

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

    private static float verifyThreshold() { return trainingMode ? 0.30f : Training.wakeVerify; }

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
    public static float soundScore(String heard) {
        String h = heard == null ? "" : heard.toLowerCase(Locale.ROOT).trim();
        if (h.isEmpty()) return 0f;
        if (java.util.regex.Pattern.compile(TOKENS).matcher(h).find()) return 1f;
        String s = h.replace(" ", "");
        float best = 0f;
        for (String t : SOUNDS) best = Math.max(best, (float) com.mg4.voice.nlu.Nlu.similarity(s, t));
        return best;
    }

    /** Microfono occupato: nel log solo la prima volta e poi ogni 20 tentativi (prima riempiva il log). */
    private void busy(String what) {
        busyStreak++;
        if (busyStreak == 1 || busyStreak % 20 == 0) Diag.error("wake", what + " (tentativo " + busyStreak + ", riprovo)");
        // 1.0.0-beta.3: dopo qualche tentativo, pausa crescente (fino a 3 s) invece di riprovare a raffica
        if (busyStreak > 10) {
            try { Thread.sleep(Math.min(3000L, busyStreak * 100L)); } catch (InterruptedException ignored) {}
        }
    }

    private static String f2(float x) { return String.format(Locale.ROOT, "%.2f", x); }

    // ---------------------------------------------------------------- decisione

    /** Esito di un risultato finale della grammatica. */
    public static final class Verdict {
        public boolean ok;
        public String phrase = "", why = "";
        public float minConf;
        /** Inizio della prima parola e fine dell'ultima parola della frase, in secondi dall'inizio dell'ascolto. */
        public double startSec, endSec;
    }

    /**
     * Decide se un risultato finale di Vosk (JSON con "result": [{word, conf, start, end}...] e "text") contiene
     * la frase di attivazione all'inizio e con confidenza >= soglia. null = solo parlato qualsiasi.
     */
    public static Verdict judge(String json, float threshold) {
        try {
            JSONObject o = new JSONObject(json);
            String text = o.optString("text", "").trim();
            if (text.isEmpty() || text.replace("[unk]", "").trim().isEmpty()) return null;
            JSONArray r = o.optJSONArray("result");
            if (r == null) return null;
            List<String> words = new ArrayList<>();
            for (int i = 0; i < r.length(); i++) words.add(r.getJSONObject(i).optString("word", ""));
            for (String p : PHRASES) {
                String[] pw = p.split(" ");
                int at = indexOf(words, pw);
                if (at < 0) continue;
                Verdict v = new Verdict();
                v.phrase = p;
                float mc = 1f;
                for (int k = 0; k < pw.length; k++) mc = Math.min(mc, (float) r.getJSONObject(at + k).optDouble("conf", 1.0));
                v.minConf = mc;
                v.startSec = r.getJSONObject(at).optDouble("start", 0);
                v.endSec = r.getJSONObject(at + pw.length - 1).optDouble("end", 0);
                String c = "confidenza " + f2(mc);
                if (at > 0) { v.why = "\"" + text + "\": c'era parlato prima della frase · " + c; return v; }
                if (mc < threshold) { v.why = "\"" + text + "\": " + c + " sotto " + f2(threshold); return v; }
                v.ok = true;
                v.why = c;
                return v;
            }
            Verdict none = new Verdict();
            none.why = "\"" + text + "\": pezzi di frase, non la frase intera";
            return none;
        } catch (Exception e) {
            return null;
        }
    }

    private static int indexOf(List<String> words, String[] p) {
        outer:
        for (int i = 0; i + p.length <= words.size(); i++) {
            for (int k = 0; k < p.length; k++) if (!p[k].equals(words.get(i + k))) continue outer;
            return i;
        }
        return -1;
    }
}
