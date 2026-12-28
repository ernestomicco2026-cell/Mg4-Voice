// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;

import com.mg4.voice.svc.Diag;

/**
 * Radio e musica piu' basse durante la conversazione (1.0.0-beta.4).
 *
 * Due livelli:
 *  1) focus audio "abbassa gli altri" (GAIN_TRANSIENT_MAY_DUCK, uso ASSISTANT) tenuto per tutta la sessione,
 *     non solo mentre parla la voce: le app che lo rispettano si abbassano da sole;
 *  2) se attiva nelle impostazioni: volume dell'auto al 40% del valore attuale, rimesso com'era
 *     a fine conversazione. Se nel frattempo il volume e' stato cambiato a mano, si lascia quello scelto.
 *
 * end() e' idempotente; AssistantService lo richiama anche dal controllo periodico, cosi' il volume
 * torna sempre su anche se la sessione si chiude in modo imprevisto.
 */
public final class Ducker {

    private Ducker() {}

    private static final int STREAM = AudioManager.STREAM_MUSIC;
    private static final float LEVEL = 0.35f;
    /**
     * Volume dell'auto durante la conversazione: 40% del volume ATTUALE e almeno 2 scatti sotto.
     * 1.0.0-beta.10 (SWI132 R25, log 7-8/11): prima era il 30% del MASSIMO (10 su 32) e con il volume tra 4 e 11
     * risultava "gia' basso": la musica non si abbassava mai (al massimo 11 → 10).
     */
    private static final float LEVEL_CAR = 0.40f;
    private static Context appCtx;
    /** Oltre questo tempo il volume si rimette comunque com'era. */
    public static final long MAX_MS = 3 * 60_000L;

    private static AudioFocusRequest req;
    private static volatile boolean active;
    private static volatile long sinceMs;
    private static int savedVol = -1, setVol = -1;
    /** 1.0.0-beta.7: volume tenuto dal servizio audio dell'auto (carapi); -1 = si usa Android. */
    private static int carGroup = -1;

    public static boolean isActive() { return active; }
    public static long activeForMs() { return active ? System.currentTimeMillis() - sinceMs : 0; }

    /** Inizio conversazione. lowerVolume = usa anche la riserva sul volume media. */
    public static synchronized void begin(Context c, boolean lowerVolume) { begin(c, lowerVolume, null); }

    /**
     * 1.0.0-beta.14: source = cosa sta suonando ("radio", "Android Auto", "Bluetooth"...), solo per il log.
     * Nel log ogni volta: sorgente, metodo (servizio usato) ed esito; lo stesso riassunto va nel valore audio.abbassa.
     */
    public static synchronized void begin(Context c, boolean lowerVolume, String source) {
        if (active) return;
        appCtx = c.getApplicationContext();
        AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        active = true;
        sinceMs = System.currentTimeMillis();
        String focusRes;
        try {
            req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(fc -> { })
                    .build();
            int r = am.requestAudioFocus(req);
            focusRes = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ? "concesso"
                    : r == AudioManager.AUDIOFOCUS_REQUEST_DELAYED ? "in attesa" : "rifiutato";
        } catch (Throwable e) {
            focusRes = "errore " + e;
        }
        String volRes = "riserva spenta";
        String src = source == null || source.isEmpty() ? "non nota" : source;
        if (lowerVolume) {
            com.mg4.voice.car.CarAudio ca = null;
            try { ca = com.mg4.voice.car.CarAudio.get(c); } catch (Throwable ignored) {}
            if (ca != null && !ca.ready()) {
                // 1.0.0-beta.14: subito dopo l'accensione il servizio del volume dell'auto non e' ancora collegato e il
                // volume di Android non abbassa niente sull'MG4: si aspetta il servizio (al massimo 2,5 s) in disparte
                volRes = "servizio del volume dell'auto non ancora pronto: aspetto";
                lowerLater(c, am, src, focusRes);
            } else {
                volRes = lower(c, am);
            }
        }
        report(src, focusRes, volRes, "");
    }

    /** Riga del log e valore audio.abbassa: sorgente, metodo, esito. */
    private static void report(String src, String focusRes, String volRes, String when) {
        String line = "sorgente " + src + " · focus " + focusRes + " · " + volRes;
        Diag.event("audio", "abbasso radio e musica" + when + " · " + line);
        Diag.putQuiet("audio.abbassa", line);
    }

    /** Attesa del servizio del volume dell'auto, poi abbassa (se la conversazione e' ancora aperta). */
    private static void lowerLater(final Context c, final AudioManager am, final String src, final String focusRes) {
        final long mySince = sinceMs;
        Thread t = new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                com.mg4.voice.car.CarAudio ca = com.mg4.voice.car.CarAudio.get(c);
                while (!ca.ready() && System.currentTimeMillis() - t0 < LATE_WAIT_MS) Thread.sleep(100);
            } catch (Throwable ignored) {}
            synchronized (Ducker.class) {
                if (!active || sinceMs != mySince || savedVol >= 0) return;   // conversazione gia' finita o nuova
                report(src, focusRes, lower(c, am), " (dopo " + (System.currentTimeMillis() - t0) + " ms)");
            }
        }, "ducker-late");
        t.setDaemon(true);
        t.start();
    }

    /** Attesa massima del servizio del volume dell'auto all'inizio di una conversazione (ms). */
    static final long LATE_WAIT_MS = 2500;

    /**
     * 1.0.0-beta.7 (log 30-31/10: "volume media 15 → 15", cioe' il volume di Android non cambia nulla sull'MG4):
     * si abbassa il volume vero dell'auto con il servizio audio SAIC (dalla beta.10: 40% del volume attuale, almeno
     * 2 scatti sotto; nel log il gruppo usato e, una volta per avvio, i gruppi di tutti gli usi in audio.gruppi).
     * Sulla SWI68 (niente servizio SAIC) dalla beta.11 si usa il CarAudioManager di Android Car (CarAudio.source()).
     * Se non c'e' nemmeno quello, si prova ancora con il volume media di Android.
     */
    private static String lower(Context c, AudioManager am) {
        StringBuilder why = new StringBuilder();
        try {
            com.mg4.voice.car.CarAudio ca = com.mg4.voice.car.CarAudio.get(c);
            if (ca.ready()) {
                int g = ca.groupForUsage(AudioAttributes.USAGE_MEDIA);
                int ga = ca.groupForUsage(AudioAttributes.USAGE_ASSISTANT);
                if (g < 0) g = com.mg4.voice.car.CarAudio.GROUP_DEFAULT;
                int v = ca.volume(g), mn = ca.min(g), mx = ca.max(g);
                int target = carTarget(v, mn);
                String grp = "gruppo " + g + " (uso media), voce " + ga + (g == ga ? " (stesso gruppo: si abbassa anche la voce)" : "");
                logGroups(ca);
                if (v > target) {
                    ca.setVolume(g, target);
                    int now = ca.volume(g);
                    savedVol = v; setVol = now; carGroup = g;
                    return "metodo " + ca.source() + " · volume auto " + v + " → " + now + " (max " + mx + ", " + grp + ")";
                }
                return "metodo " + ca.source() + " · volume auto al minimo, non si abbassa (" + v + "/" + mx + ", " + grp + ")";
            }
            why.append("servizio audio dell'auto non pronto; ");
        } catch (Throwable e) {
            why.append("volume auto non modificabile: ").append(e).append("; ");
        }
        try {
            int v = am.getStreamVolume(STREAM), max = am.getStreamMaxVolume(STREAM);
            int target = Math.max(1, Math.round(v * LEVEL));
            if (v > target) {
                am.setStreamVolume(STREAM, target, 0);
                savedVol = v;
                setVol = am.getStreamVolume(STREAM);
                return why + "metodo volume media Android (sull'MG4 di solito non cambia niente) · volume " + v + " → " + setVol + " (max " + max + ")";
            }
            return why + "volume media Android gia' basso (" + v + "/" + max + ")";
        } catch (Throwable e) {
            return why + "volume non modificabile: " + e;
        }
    }

    /** Volume durante la conversazione: 40% dell'attuale e almeno 2 scatti sotto, mai sotto il minimo (pure Java, provata nella build). */
    public static int carTarget(int v, int mn) {
        if (v <= mn) return v;
        int t = Math.min(Math.round(v * LEVEL_CAR), v - 2);
        return Math.max(mn, t);
    }

    private static boolean groupsLogged;

    /** Una volta per avvio: gruppo di volume per ogni uso e volume di ciascuno (per capire il gruppo giusto su ogni firmware). */
    private static void logGroups(com.mg4.voice.car.CarAudio ca) {
        if (groupsLogged) return;
        groupsLogged = true;
        try {
            int[] usages = {AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_ASSISTANT, AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                    AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_NOTIFICATION};
            String[] names = {"media", "voce", "navigatore", "telefono", "avvisi"};
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < usages.length; i++) {
                int g = ca.groupForUsage(usages[i]);
                String vol = "?";
                try { if (g >= 0) vol = ca.volume(g) + "/" + ca.max(g); } catch (Throwable ignored) {}
                sb.append(sb.length() > 0 ? ", " : "").append(names[i]).append(" → gruppo ").append(g).append(" (").append(vol).append(')');
            }
            Diag.put("audio.gruppi", sb.toString());
        } catch (Throwable e) {
            Diag.put("audio.gruppi", "non leggibili: " + e.getClass().getSimpleName());
        }
    }

    private static String restore(AudioManager am) {
        try {
            if (carGroup >= 0) {
                com.mg4.voice.car.CarAudio ca = com.mg4.voice.car.CarAudio.get(appCtx);
                int cur = ca.volume(carGroup);
                if (cur == setVol) {
                    ca.setVolume(carGroup, savedVol);
                    return " · volume auto " + cur + " → " + ca.volume(carGroup);
                }
                return " · volume auto cambiato a mano (" + setVol + " → " + cur + "): lo lascio";
            }
            if (am == null) return "";
            int cur = am.getStreamVolume(STREAM);
            if (cur == setVol) {
                am.setStreamVolume(STREAM, savedVol, 0);
                return " · volume media Android " + cur + " → " + am.getStreamVolume(STREAM);
            }
            return " · volume cambiato a mano (" + setVol + " → " + cur + "): lo lascio";
        } catch (Throwable e) {
            return " · ripristino volume fallito: " + e;
        }
    }

    /** Fine conversazione: rilascia il focus e rimette il volume com'era. */
    public static synchronized void end(Context c, String why) {
        if (!active) return;
        active = false;
        AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        String volRes = "";
        try {
            if (am != null && req != null) am.abandonAudioFocusRequest(req);
        } catch (Throwable ignored) {}
        req = null;
        if (savedVol >= 0) volRes = restore(am);
        savedVol = -1;
        setVol = -1;
        carGroup = -1;
        Diag.event("audio", "rialzo radio e musica (" + why + ", dopo "
                + (System.currentTimeMillis() - sinceMs) / 1000 + " s)" + volRes);
    }
}
