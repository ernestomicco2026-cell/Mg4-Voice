// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import com.mg4.voice.svc.Diag;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Apertura del microfono condivisa da "Ehi MG" e dall'ascolto dei comandi (0.8.4).
 * Log del 22/10 e del 24/10: a volte, dall'accensione, Android rifiuta il microfono (start() status -38) per
 * tutto il viaggio, perche' un'altra app lo tiene aperto. Qui:
 *  1) si prova MIC e, se occupato, le altre sorgenti (su Android 9 una sorgente con priorita' piu' alta, per esempio
 *     VOICE_RECOGNITION contro una parola di attivazione HOTWORD, puo' scavalcare chi lo tiene);
 *  2) si scrive nel log CHI lo sta usando (configurazioni di registrazione attive: pacchetto, uid, sorgente).
 */
public final class Mic {

    private Mic() {}

    public static final int RATE = 16000;
    private static final int[] SOURCES = {
            MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.CAMCORDER};

    private static volatile Context app;
    /** Sorgente che ha funzionato l'ultima volta (si riprova prima quella). */
    private static volatile int lastGood = MediaRecorder.AudioSource.MIC;
    private static volatile long lastWhoMs;
    /** 1.0.0-beta.13: ultima volta (ms) in cui nessuna sorgente si e' aperta; 0 = mai, o di nuovo libero dopo. */
    private static volatile long busySinceMs;

    /** true se l'ultima apertura del microfono e' fallita (qualcun altro lo tiene) da meno di maxAgeMs. */
    public static boolean busyRecently(long maxAgeMs) {
        long t = busySinceMs;
        return t > 0 && System.currentTimeMillis() - t < maxAgeMs;
    }

    public static void init(Context c) { app = c.getApplicationContext(); }

    /** 1.0.0-beta.4: avvisa il servizio quando il microfono e' occupato o di nuovo libero (riafferma il focus vocale). */
    public interface BusyListener {
        void onBusy(String who, String holders);
        void onFree(String who);
    }
    public static volatile BusyListener busyListener;

    /** Nome leggibile della sorgente. */
    public static String name(int s) {
        switch (s) {
            case MediaRecorder.AudioSource.MIC: return "MIC";
            case MediaRecorder.AudioSource.VOICE_RECOGNITION: return "VOICE_RECOGNITION";
            case MediaRecorder.AudioSource.VOICE_COMMUNICATION: return "VOICE_COMMUNICATION";
            case MediaRecorder.AudioSource.UNPROCESSED: return "UNPROCESSED";
            case MediaRecorder.AudioSource.CAMCORDER: return "CAMCORDER";
            case 1999: return "HOTWORD";
            default: return "sorgente " + s;
        }
    }

    /** Registratore gia' avviato, oppure null se tutte le sorgenti sono occupate. who = "wake" o "stt" per il log. */
    public static AudioRecord openStarted(int bufBytes, String who, boolean quietLog) {
        int[] order = new int[SOURCES.length];
        order[0] = lastGood;
        int k = 1;
        for (int s : SOURCES) if (s != lastGood) order[k++] = s;
        StringBuilder fails = new StringBuilder();
        for (int s : order) {
            AudioRecord r = null;
            try {
                r = new AudioRecord(s, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes);
                if (r.getState() != AudioRecord.STATE_INITIALIZED) { fails.append(name(s)).append(" non inizializza; "); r.release(); continue; }
                r.startRecording();
                if (r.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    if (s != lastGood || fails.length() > 0) {
                        Diag.event(who, "microfono aperto con " + name(s) + (fails.length() > 0 ? " (prima: " + fails + ")" : ""));
                    }
                    lastGood = s;
                    busySinceMs = 0;
                    if (updateHoldLogged) Diag.event(who, "microfono di nuovo libero dopo l'aggiornamento di sistema");
                    updateHold = false;
                    updateHoldLogged = false;
                    BusyListener bl = busyListener;
                    if (bl != null) try { bl.onFree(who); } catch (Throwable ignored) {}
                    return r;
                }
                fails.append(name(s)).append(" occupato; ");
                r.release();
            } catch (Throwable e) {
                fails.append(name(s)).append(" errore; ");
                if (r != null) try { r.release(); } catch (Throwable ignored) {}
            }
        }
        busySinceMs = System.currentTimeMillis();
        // 1.0.0-beta.15: tenuto da un aggiornamento di sistema (com.yfve.usbupdate): nel log una volta sola
        String h = holders();
        updateHold = isSystemUpdate(h);
        if (updateHold) {
            if (!updateHoldLogged) { updateHoldLogged = true; Diag.error(who, "microfono occupato da un aggiornamento di sistema: " + h + " · si riprova ogni 30 s, senza altre righe"); }
            return null;
        }
        if (!quietLog) logWho(who);
        BusyListener bl = busyListener;
        if (bl != null) try { bl.onBusy(who, holders()); } catch (Throwable ignored) {}
        return null;
    }

    /** 1.0.0-beta.15: l'ultima apertura fallita era per un aggiornamento di sistema che tiene il microfono. */
    public static volatile boolean updateHold;
    private static volatile boolean updateHoldLogged;
    /** Pacchetti di aggiornamento di sistema che usano il microfono (visto sulla ae42d437, 12/2026). */
    static final String[] SYSTEM_UPDATE = {"com.yfve.usbupdate"};

    /** Frase per l'utente quando il microfono non si apre (1.0.0-beta.15). */
    public static String busyText() {
        return updateHold ? "Il microfono è occupato da un aggiornamento di sistema. Riprovo da solo tra poco."
                : "Il microfono è usato da un'altra app, riprova tra poco";
    }

    /** Solo Java puro, provata nella build. */
    public static boolean isSystemUpdate(String holders) {
        if (holders == null) return false;
        for (String p : SYSTEM_UPDATE) if (holders.contains(p)) return true;
        return false;
    }

    /** Scrive nel log chi sta registrando adesso (al massimo una volta ogni 20 s). */
    public static void logWho(String who) {
        long now = System.currentTimeMillis();
        if (now - lastWhoMs < 20_000) return;
        lastWhoMs = now;
        Diag.error(who, "microfono occupato da: " + holders());
    }

    /** Elenco delle registrazioni attive: "pacchetto (uid, sorgente)", oppure il motivo per cui non si sa. */
    public static String holders() {
        Context c = app;
        if (c == null) return "sconosciuto (contesto mancante)";
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            List<?> l = am.getActiveRecordingConfigurations();
            if (l == null || l.isEmpty()) return "nessuna registrazione attiva visibile (forse una chiamata o un servizio di sistema)";
            StringBuilder sb = new StringBuilder();
            for (Object o : l) {
                if (sb.length() > 0) sb.append(" · ");
                String pkg = (String) call(o, "getClientPackageName");
                Object uid = call(o, "getClientUid");
                Object src = call(o, "getClientAudioSource");
                if (pkg != null && pkg.isEmpty()) pkg = null;   // Android 9 senza permesso: "" e uid -1
                if (pkg == null && uid instanceof Integer && (Integer) uid >= 0) {
                    String[] p = c.getPackageManager().getPackagesForUid((Integer) uid);
                    if (p != null && p.length > 0) pkg = p[0];
                }
                sb.append(pkg != null ? pkg : "?").append(" (uid ").append(uid).append(", ")
                        .append(src instanceof Integer ? name((Integer) src) : "?").append(')');
            }
            return sb.toString();
        } catch (Throwable e) {
            return "sconosciuto (" + e + ")";
        }
    }

    private static Object call(Object o, String m) {
        try { Method mm = o.getClass().getMethod(m); mm.setAccessible(true); return mm.invoke(o); }
        catch (Throwable e) { return null; }
    }
}
