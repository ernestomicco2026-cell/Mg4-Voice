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
 *  2) riserva (se attiva nelle impostazioni): volume media di Android al 35% del valore attuale, rimesso com'era
 *     a fine conversazione. Se nel frattempo il volume e' stato cambiato a mano, si lascia quello scelto.
 *
 * end() e' idempotente; AssistantService lo richiama anche dal controllo periodico, cosi' il volume
 * torna sempre su anche se la sessione si chiude in modo imprevisto.
 */
public final class Ducker {

    private Ducker() {}

    private static final int STREAM = AudioManager.STREAM_MUSIC;
    private static final float LEVEL = 0.35f;
    /** Volume dell'auto durante la conversazione: 30% del massimo (se era piu' alto). */
    private static final float LEVEL_CAR = 0.30f;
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
    public static synchronized void begin(Context c, boolean lowerVolume) {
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
        if (lowerVolume) volRes = lower(c, am);
        Diag.event("audio", "abbasso radio e musica · focus " + focusRes + " · " + volRes);
    }

    /**
     * 1.0.0-beta.7 (log 30-31/10: "volume media 15 → 15", cioe' il volume di Android non cambia nulla sull'MG4):
     * si abbassa il volume vero dell'auto con il servizio audio SAIC, al 30% del massimo se era piu' alto.
     * Se non e' disponibile, si prova ancora con il volume media di Android.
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
                int target = Math.max(mn, Math.round(mx * LEVEL_CAR));
                String grp = "gruppo media " + g + ", voce " + ga + (g == ga ? " (stesso gruppo: si abbassa anche la voce)" : "");
                if (v > target) {
                    ca.setVolume(g, target);
                    int now = ca.volume(g);
                    savedVol = v; setVol = now; carGroup = g;
                    return "volume auto " + v + " → " + now + " (max " + mx + ", " + grp + ")";
                }
                return "volume auto gia' basso (" + v + "/" + mx + ", " + grp + ")";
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
                return why + "volume media Android " + v + " → " + setVol + " (max " + max + ")";
            }
            return why + "volume media Android gia' basso (" + v + "/" + max + ")";
        } catch (Throwable e) {
            return why + "volume non modificabile: " + e;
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
