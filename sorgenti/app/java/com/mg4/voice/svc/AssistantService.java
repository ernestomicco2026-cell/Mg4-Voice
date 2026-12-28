// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;


import com.mg4.voice.audio.PiperTts;
import com.mg4.voice.audio.SttEngine;
import com.mg4.voice.audio.SystemStt;
import com.mg4.voice.audio.VoskStt;
import com.mg4.voice.audio.SystemTts;
import com.mg4.voice.audio.TtsEngine;
import com.mg4.voice.nlu.Nlu;
import com.mg4.voice.nlu.VoiceCommand;
import com.mg4.voice.ui.OverlayController;
import com.mg4.voice.ui.SphereView;

/**
 * Cuore dell'assistente. Gira in foreground: ascolta il tasto al volante (287), mostra l'overlay
 * con la sfera, riconosce/accetta il comando, lo interpreta (Nlu) e lo esegue su VrSpeechService,
 * poi risponde a voce in italiano. L'interruttore delle impostazioni richiede/rilascia il focus
 * vocale per bloccare o riattivare l'assistente originale.
 */
public final class AssistantService extends Service implements OverlayController.Callback {

    /** 1.0.0-beta.8: risorse e risposte nella lingua scelta per l'assistente. */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    public static final String ACTION_OPEN = "com.mg4.voice.OPEN";          // apri sessione (dal tasto / da settings)
    public static final String ACTION_APPLY_PREFS = "com.mg4.voice.APPLY";  // rileggi interruttori
    public static final String ACTION_SPEAK = "com.mg4.voice.SPEAK";        // prova voce (extra "text")
    public static final String ACTION_SNAPSHOT = "com.mg4.voice.SNAPSHOT";  // leggi tutti i valori get.*
    private static final long SNAPSHOT_DELAY_MS = 60_000;                     // lettura automatica dopo l'avvio
    private static final String HARDKEY = "com.saic.keyevent.hardkey.report";
    private static final int VOICE_KEYCODE = 287;

    private static final String CH_ID = "mg4voice";
    private static final int NOTIF_ID = 42;

    private final Handler main = new Handler(Looper.getMainLooper());

    private Prefs prefs;
    private Vr vr;
    private VoiceFocus focus;
    private TtsEngine tts;
    private SttEngine stt;
    private Nlu nlu;
    private OverlayController overlay;

    private boolean sessionOpen;
    /** Conversazione: dopo la risposta si riascolta, finche' non dici "grazie"/"basta" o resti in silenzio. */
    private boolean conversing;
    private boolean followUp;          // l'ascolto in corso e' un seguito della conversazione
    private boolean retryListen;       // 1.0.0-beta.8: l'ascolto in corso e' una risposta o una ripetizione chiesta
    private boolean closeAfterSpeak;   // dopo questa risposta si chiude
    private int misses;                // frasi non capite di fila
    // impara da ogni sessione: ultima frase non capita e ultima correzione imparata in automatico
    private String lastUnknownText;
    private long lastUnknownMs;
    private String lastAutoLearned;
    /** Memoria della conversazione: ultima cosa comandata, azione in sospeso (0.8.1). */
    private final com.mg4.voice.nlu.Nlu.Context convCtx = new com.mg4.voice.nlu.Nlu.Context();
    // 1.0.0-beta.8: tempi di ascolto in com.mg4.voice.audio.ListenTiming

    /**
     * 1.0.0-beta.8: domanda in sospeso nella conversazione: conferma di una chiamata ("Vuoi chiamare Alice?"),
     * scelta tra contatti simili ("Quale?") o tra stazioni simili ("Intendi Radio Italia?"). Vale 30 s.
     */
    private static final class Pending {
        String kind;                                     // "call", "choice", "station"
        final java.util.List<String[]> options = new java.util.ArrayList<>();   // {nome, numero o indice}
        long until;
        int unclear;
    }
    private volatile Pending pending;
    /** Il prossimo ascolto e' una risposta a una domanda o una ripetizione chiesta: non si chiude in silenzio. */
    private volatile boolean answerNext;
    /** Audio detto subito dopo "Ehi MG" (stessa frase): passato al primo ascolto. */
    private short[] pendingTail;
    private boolean sessionFromWake, sessionFromWakeNext;
    private volatile long lastSnapshotMs;
    private boolean ttsItalian;
    private String lastTtsError;
    private com.mg4.voice.car.Car car;
    private static volatile AssistantService instance;

    // ---- informazioni per la verifica guidata (Impostazioni)
    public static volatile long lastVoiceKeyMs;      // ultimo tasto vocale (287) ricevuto
    public static volatile String lastHeard = "";    // ultima frase riconosciuta
    public static volatile long lastHeardMs;
    public static volatile String lastFocusMsg = "";

    public static boolean running() { return instance != null; }
    public static boolean overlayShowing() { AssistantService s = instance; return s != null && s.overlay != null && s.overlay.isShowing(); }
    private volatile boolean ttsSettled;   // 1.0.0-beta.21: la voce ha finito di provare (pronta o fallita)
    public static boolean ttsReady() { AssistantService s = instance; return s != null && s.ttsItalian; }
    public static String ttsName() { AssistantService s = instance; return s != null && s.tts != null ? s.tts.name() : "-"; }
    public static boolean sttReady() {
        AssistantService s = instance;
        if (s == null || s.stt == null) return false;
        if (s.stt instanceof VoskStt) return ((VoskStt) s.stt).isLoaded();
        return s.stt.isAvailable();
    }
    /** 1.0.0-beta.14: gli allenamenti servono il riconoscimento offline (Vosk) caricato, non quello di sistema. */
    public static boolean trainingReady() {
        AssistantService s = instance;
        return s != null && s.stt instanceof VoskStt && ((VoskStt) s.stt).isLoaded();
    }
    public static String sttName() { AssistantService s = instance; return s != null && s.stt != null ? s.stt.name() : "-"; }
    public static boolean focusOwned() { AssistantService s = instance; return s != null && s.focus != null && s.focus.isOwning(); }
    public static boolean focusConnected() { AssistantService s = instance; return s != null && s.focus != null && s.focus.isConnected(); }
    /** La voce sta parlando adesso (per le prove: si aspetta la fine della risposta). */
    public static boolean speaking() { AssistantService s = instance; return s != null && s.tts != null && s.tts.isSpeaking(); }
    /** Cambia voce subito e la fa sentire. */
    public static void applyVoice(String v, boolean sample) {
        AssistantService s = instance;
        if (s == null || !(s.tts instanceof PiperTts)) return;
        ((PiperTts) s.tts).setVoice(v);
        if (sample) s.main.postDelayed(() -> s.tts.speak("Ciao, sono il tuo assistente MG. Mi senti bene?"), 300);
    }
    /** 1.0.0-beta.7: dalla configurazione, prima di usare il microfono. */
    public static void reassertFocusNow(String why) {
        AssistantService s = instance;
        if (s != null) s.main.post(() -> s.reassertFocus(why, true));
    }
    public static void closeOverlay() { AssistantService s = instance; if (s != null) s.closeSession(); }

    // ---- parola di attivazione
    public static volatile long lastWakeMs;
    private static volatile long micHoldUntil;
    /** Libera il microfono per un po' (prove del microfono nella verifica guidata o nella diagnostica). */
    public static void holdMic(long ms) {
        micHoldUntil = System.currentTimeMillis() + ms;
        AssistantService s = instance;
        if (s != null) { s.wake.stop(); s.kwsWake.stop(); }
    }
    /** Addestramento di "Ehi MG": ascolta con la grammatica data e restituisce il JSON del risultato. */
    public static String listenGrammar(String grammarJson, long ms) {
        AssistantService s = instance;
        if (s == null || !(s.stt instanceof VoskStt)) return "";
        return ((VoskStt) s.stt).listenGrammar(grammarJson, ms);
    }
    public static boolean wakeRunning() { AssistantService s = instance; return s != null && (s.wake.isRunning() || s.kwsWake.isRunning()); }
    private final com.mg4.voice.audio.WakeWord wake = new com.mg4.voice.audio.WakeWord();
    private final com.mg4.voice.audio.KwsWake kwsWake = new com.mg4.voice.audio.KwsWake();
    private String wakeBlock = "";
    /** 1.0.0-beta.11: quando la sfera e' stata aperta subito dopo "Ehi MG" (prima di onWake). */
    private volatile long earlyShowMs;
    /** 1.0.0-beta.14: dopo la sfera aperta da "Ehi MG", per quanto l'ascolto della parola non va fermato (ms). */
    static final long WAKE_FINISH_MS = 6000;
    /** 1.0.0-beta.14: nei primi ms dopo Ducker.begin la sessione si sta ancora aprendo: il volume non si rialza. */
    static final long OPEN_GRACE_MS = 5000;
    /** 1.0.0-beta.10: Android Auto / CarPlay attivo e in pausa per lui ("Android Auto", "CarPlay"), altrimenti null. */
    private volatile String projectionPaused;

    /**
     * 1.0.0-beta.14: cosa sta suonando, per il log del volume (issue #1: "a volte la musica non si abbassa").
     * Android Auto / CarPlay se attivi, altrimenti l'ultima sorgente dell'app Media dell'auto; in piu' se Android
     * vede musica in riproduzione (la radio FM puo' non risultare: passa dall'amplificatore dell'auto).
     */
    private String playingSource() {
        try {
            String p = projection();
            String m = Diag.get("media.attiva");
            String s = p != null ? p + (m != null ? " (Media: " + m + ")" : "") : m != null ? m : "non nota";
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) s += am.isMusicActive() ? " · Android: musica in riproduzione" : " · Android: nessuna musica";
            return s;
        } catch (Throwable e) {
            return "non nota";
        }
    }

    /** "Android Auto" / "CarPlay" se c'e' una sessione attiva (stato di Allgo letto ogni secondo da MediaClient), altrimenti null. */
    private String projection() {
        try {
            if (car == null || car.media == null) return null;
            com.mg4.voice.car.MediaApi.State st = car.media.last();
            if (st == null) return null;
            return st.deviceType == 2 ? "Android Auto" : st.deviceType == 1 ? "CarPlay" : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Controllo a ogni giro di wakeWatch: entra ed esce dalla pausa per Android Auto / CarPlay. */
    private void checkProjection() {
        String p = projection();
        // 1.0.0-beta.12: Android Auto con il suo interruttore (acceso), CarPlay e scatole AI con il loro (spento)
        if ("Android Auto".equals(p) && !prefs.pauseForProjection()) p = null;
        if ("CarPlay".equals(p) && !prefs.pauseForCarPlay()) p = null;
        String was = projectionPaused;
        if (p == null ? was == null : p.equals(was)) return;
        projectionPaused = p;
        boolean saic = com.mg4.voice.car.Firmware.hasVrService();
        if (p != null) {
            Diag.event("wake", "in pausa per " + p + ": microfono e tasto al volante lasciati al suo assistente");
            if (saic && focus != null && prefs.suppressOriginal()) {
                focus.abandon();
                Diag.event("focus", "rilascio il focus vocale durante " + p);
            }
        } else {
            Diag.event("wake", "ripreso: " + was + " non e' piu' attivo");
            if (saic) reassertFocus("fine " + was, true);
        }
    }
    private volatile long sessionStartMs;

    /** Ogni 1,5 s: la parola di attivazione ascolta solo quando il microfono e' libero e non si telefona. */
    private final Runnable wakeWatch = new Runnable() {
        @Override public void run() {
            com.mg4.voice.audio.WakeWord.singleWord = prefs.wakeSingleWord();
            checkProjection();
            String block = wakeBlockReason();
            boolean want = block == null;
            // 1.0.0-beta.8: metodo in prova (sherpa-onnx) scelto nelle impostazioni; si cambia al volo
            boolean kws = prefs.wakeKws() && com.mg4.voice.audio.KwsWake.available(AssistantService.this);
            if (kws && wake.isRunning()) wake.stop();
            if (!kws && kwsWake.isRunning()) kwsWake.stop();
            com.mg4.voice.audio.WakeWord.Listener onWake = new com.mg4.voice.audio.WakeWord.Listener() {
                @Override public void onWake(String phrase, short[] tail) {
                    lastWakeMs = System.currentTimeMillis();
                    wake.stop();
                    kwsWake.stop();
                    pendingTail = tail;   // "Ciao MG accendi l'aria" detto di fila
                    sessionFromWakeNext = true;
                    openSession(true);
                }

                /** 1.0.0-beta.11: sfera subito, mentre si registra l'eventuale comando detto di fila. */
                @Override public void onDetected(String phrase) {
                    if (sessionOpen || !on()) return;
                    earlyShowMs = System.currentTimeMillis();
                    overlay.show();
                    overlay.setState(SphereView.State.LISTENING);
                    main.postDelayed(() -> {   // se l'ascolto si ferma prima di onWake, la sfera non resta aperta
                        if (!sessionOpen && System.currentTimeMillis() - earlyShowMs >= 5900) overlay.hide();
                    }, 6000);
                }
            };
            boolean startWake = want && (kws ? !kwsWake.isRunning() : !wake.isRunning());
            if (want && kws && !kwsWake.isRunning()) kwsWake.start(AssistantService.this, ((VoskStt) stt).model(), onWake);
            else if (want && !kws && !wake.isRunning()) wake.start(((VoskStt) stt).model(), onWake);
            if (startWake && !wakeReadyLogged) { wakeReadyLogged = true; logReady("\"Ehi MG\""); }   // 1.0.0-beta.22
            // 1.0.0-beta.14 (log 18/11-01/12: 43 "Ehi MG" su 111 senza ascolto del comando): dalla beta.11 la sfera si
            // apre appena la parola e' riconosciuta, ma l'ascolto parte solo 1,4-1,7 s dopo, a fine registrazione della
            // coda. In mezzo questo controllo vedeva "assistente aperto" e fermava l'ascolto: niente comando, la sfera
            // restava vuota per 6 s. Ora, finche' l'avvio e' in corso, l'ascolto non si tocca.
            long early = earlyShowMs;
            boolean wakeFinishing = early > 0 && !sessionOpen && System.currentTimeMillis() - early < WAKE_FINISH_MS
                    && ("assistente aperto".equals(block) || "assistente in apertura".equals(block));
            if (!want && !wakeFinishing) { if (wake.isRunning()) wake.stop(); if (kwsWake.isRunning()) kwsWake.stop(); }
            // 1.0.0-beta.4: il volume torna su anche se la scheda si e' chiusa da sola o qualcosa e' andato storto
            if (com.mg4.voice.audio.Ducker.isActive()) {
                boolean idle = !sessionOpen || overlay == null || !overlay.isShowing();
                // 1.0.0-beta.14 (log 18/11-01/12: 31 volte su 163): la sessione si apre in due tempi (Ducker.begin, poi
                // sessionOpen e sfera sul thread principale); se il controllo cadeva in mezzo, il volume tornava su
                // subito ("scheda chiusa, dopo 0 s") e la musica restava alta per tutto l'ascolto
                boolean opening = com.mg4.voice.audio.Ducker.activeForMs() < OPEN_GRACE_MS;
                if ((idle && !opening && !(tts != null && tts.isSpeaking())) || "telefonata".equals(block)
                        || com.mg4.voice.audio.Ducker.activeForMs() > com.mg4.voice.audio.Ducker.MAX_MS) {
                    com.mg4.voice.audio.Ducker.end(AssistantService.this, "telefonata".equals(block) ? "telefonata"
                            : idle ? "scheda chiusa" : "tempo massimo");
                }
            }
            String b = block == null ? "" : block;
            if (!b.equals(wakeBlock)) { wakeBlock = b; Diag.put("wake.stato", b.isEmpty() ? "in ascolto" : "fermo: " + b); }
            main.postDelayed(this, 1500);
        }
    };

    private String wakeBlockReason() {
        if (officinaOn) return "officina comune";   // 1.0.0-beta.23
        if (!prefs.enabled()) return "assistente spento";
        if (!prefs.wakeWord()) return "disattivata nelle impostazioni";
        if (projectionPaused != null) return "in pausa per " + projectionPaused;
        if (!(stt instanceof VoskStt) || ((VoskStt) stt).model() == null) return "modello non pronto";
        if (((VoskStt) stt).isListening()) return "ascolto comandi in corso";
        if (overlay != null && overlay.isShowing()) return "assistente aperto";
        // finestra tra apertura e avvio dell'ascolto: senza, la parola di attivazione ripartiva e rubava
        // il microfono al comando (log 20/10, AudioRecord start() -38)
        if (System.currentTimeMillis() - sessionStartMs < 4000) return "assistente in apertura";
        if (tts != null && tts.isSpeaking()) return "voce in corso";
        if (System.currentTimeMillis() < micHoldUntil) return "microfono riservato a una prova";
        if (Phone.inCall(this)) return "telefonata";   // 1.0.0-beta.8: anche chiamata in uscita (TelecomManager)
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            int mode = am != null ? am.getMode() : 0;
            if (mode == android.media.AudioManager.MODE_IN_CALL || mode == android.media.AudioManager.MODE_IN_COMMUNICATION
                    || mode == android.media.AudioManager.MODE_RINGTONE) return "telefonata";
        } catch (Throwable ignored) {}
        return null;
    }

    private final BroadcastReceiver keyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!HARDKEY.equals(i.getAction())) return;
            int keycode = i.getIntExtra("android.intent.extra.hardkey.keycode", -1);
            boolean down = i.getBooleanExtra("android.intent.extra.hardkey.down", false);
            boolean longp = i.getBooleanExtra("android.intent.extra.hardkey.longpress", false);
            // 1.0.0-beta.13: niente righe per i tasti del volume (24, 25, 164): erano il 3% del log, senza utilità
            if (keycode != 24 && keycode != 25 && keycode != 164) Diag.event("tasto", "keycode=" + keycode + " down=" + down + " longpress=" + longp
                    + (keycode == VOICE_KEYCODE ? " (tasto vocale)" : ""));
            if (keycode != VOICE_KEYCODE) return;
            if (!down) lastVoiceKeyMs = System.currentTimeMillis();
            if (!down && !longp && !sessionOpen
                    && System.currentTimeMillis() - com.mg4.voice.audio.WakeWord.lastRejectMs < 8000)
                Training.nudgeWake(-0.03f, "\"Ehi MG\" scartato e subito dopo tasto al volante");
            if (projectionPaused != null && !sessionOpen) {
                // 1.0.0-beta.10: con Android Auto / CarPlay attivo il tasto va al loro assistente
                if (!down && !longp) Diag.event("tasto", "tasto vocale lasciato a " + projectionPaused);
                return;
            }
            if (!down && !longp) {                         // rilascio pressione breve
                if (sessionOpen) closeSession();           // seconda pressione = chiudi
                else openSession(true);
            }
            else if (longp && sessionOpen) closeSession(); // pressione lunga = chiudi
        }
    };

    /** Chiavetta USB inserita: copia automatica dei log. */
    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Diag.event("usb", "memoria montata: " + i.getData());
            main.postDelayed(() -> new Thread(() -> Diag.saveLog(AssistantService.this), "log-usb").start(), 4000);
        }
    };

    /**
     * 1.0.0-beta.15: controlli automatici dei punti della beta.15, con esito nel log (verifica.*): ✓ / ✗ / "non
     * disponibile". La radio (verifica.radio) la scrive MediaClient; la direzione dell'aria si completa dopo 20 s,
     * quando il servizio clima ha risposto. Solo Java e servizi gia' usati: nessun comando all'auto.
     */
    /**
     * 1.0.0-beta.17: controllo dell'icona nuova (modello comune delle app MG4, 96 dp come MG4 Energia). Legge solo
     * l'icona dell'app dal PackageManager: nessun comando all'auto.
     */
    private void selfCheck17() {
        try {
            android.graphics.drawable.Drawable d = getPackageManager().getApplicationIcon(getPackageName());
            int dp = Math.round(d.getIntrinsicWidth() / getResources().getDisplayMetrics().density);
            Diag.put("verifica.icona", dp == 96 && d instanceof android.graphics.drawable.VectorDrawable
                    ? "✓ icona MG4 (riquadro scuro 96 dp, microfono e riga verdi)"
                    : "✗ icona inattesa: " + dp + " dp, " + d.getClass().getSimpleName());
        } catch (Throwable e) {
            Diag.put("verifica.icona", "non disponibile: " + e.getClass().getSimpleName());
        }
    }

    private void selfCheck15() {
        try {
            Diag.put("verifica.rete", Diag.isNetwork(new java.io.IOException(new java.net.UnknownHostException("x")))
                    && !Diag.isNetwork(new java.io.IOException("HTTP 404")) ? "✓ errori di rete riconosciuti (una riga al giorno)" : "✗ errori di rete non riconosciuti");
            Diag.put("verifica.microfono", com.mg4.voice.audio.Mic.isSystemUpdate("com.yfve.usbupdate")
                    ? "✓ aggiornamento di sistema riconosciuto (riprova ogni 30 s)" : "✗ aggiornamento di sistema non riconosciuto");
            boolean q = false;
            try { new Nlu().parse("le finestre"); q = Nlu.lastWasQuestion; } catch (Throwable ignored) {}
            Diag.put("verifica.frasi", q ? "✓ domande di chiarimento attive" : "✗ \"le finestre\" senza domanda");
            Diag.put("verifica.officina", Officina.line(this));
            Diag.put("verifica.tema", com.mg4.voice.ui.VoiceTheme.verifyLine(this));   // 1.0.0-beta.23
            String lang = prefs.lang();
            if (!"en".equals(lang)) Diag.put("verifica.inglese", "non disponibile (lingua " + lang + ")");   // 1.0.0-beta.22: in inglese la fa backgroundChecks
            Diag.put("verifica.impostazioni", "✓ " + getSharedPreferences("mg4voice", MODE_PRIVATE).getAll().size() + " valori conservati");
            main.postDelayed(() -> {
                int m = -1;
                try { m = car.vehicle.last().blowerMode; } catch (Throwable ignored) {}
                Diag.put("verifica.aria", m >= 0 ? "✓ direzione dal servizio clima: " + com.mg4.voice.car.VehicleApi.blowName(m)
                        : "non disponibile (il servizio clima non ha risposto: risposta chiara a voce)");
            }, 20_000);
        } catch (Throwable e) {
            Diag.error("verifica", "controlli beta.15: " + e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        appStartMs = android.os.SystemClock.elapsedRealtime();   // 1.0.0-beta.22: tempi di "pronto"
        wakeReadyLogged = false;
        // 1.0.0-beta.18 (issue #3): ogni passo dell'avvio e' protetto (svc.Avvio): un errore scrive avvio.errore
        // (punto · classe) e il servizio parte comunque con quello che c'e', come nella beta.17 quando tutto va bene.
        Avvio.step("log", () -> Diag.init(this));
        Avvio.step("home", () -> {
            // 1.0.0-beta.11: righe di HomeRescue (home MG riaccesa se MG4 Launcher viene tolto) nel log di Voice
            com.mg4.homerescue.HomeRescue.sink = (k, v) -> Diag.event("home", v);
            String hr = com.mg4.homerescue.HomeRescue.last(this);
            if (hr != null) Diag.put("homeRescue.ultimo", hr);
        });
        Avvio.step("allenamento", () -> Training.load(this));   // calibrazione, correzioni e varianti di attivazione imparate in auto
        Avvio.step("registrazioni", () -> com.mg4.voice.audio.Recordings.init(this));
        Avvio.step("allenamento.attach", () -> Training.attach(this));
        Avvio.step("firmware", () -> com.mg4.voice.car.Firmware.init(this));
        Avvio.step("microfono", () -> com.mg4.voice.audio.Mic.init(this));
        Avvio.step("permessi", () -> Perms.grantAll(this));
        Avvio.step("audio auto", () -> com.mg4.voice.car.CarAudio.get(this));   // 1.0.0-beta.7: collega subito il servizio audio dell'auto   // 1.0.0-beta.6: rubrica, microfono, chiamate senza finestre di richiesta
        Avvio.step("log allenamenti", () -> TrainingLog.init(this));
        Avvio.step("firmware.log", () -> Diag.put("firmware", com.mg4.voice.car.Firmware.version() + " · " + (com.mg4.voice.car.Firmware.hasVrService()
                ? "con assistente SAIC (SWI68/SWI133)" : "senza assistente SAIC (SWI69/SWI132)")));
        Avvio.step("invio log", () -> new LogUploader(this).start());
        // 1.0.0-beta.18: la notifica (startForeground) va data subito: se il servizio si fermasse prima, Android 9
        // chiuderebbe l'app ("startForegroundService() did not then call startForeground()")
        Avvio.step("notifica", this::startForegroundNotif);
        // impostazioni e interprete servono a tutto il resto: se non si leggono (auto non ancora sbloccata) il servizio
        // si ferma senza chiudere l'app e ripartira' all'accensione completa (BOOT_COMPLETED) o dall'app
        if (!Avvio.step("impostazioni", () -> { prefs = new Prefs(this); prefs.lang(); })
                || !Avvio.step("interprete", () -> nlu = new Nlu())) {
            Avvio.record(this, "errori " + Avvio.errors.size());
            stopSelf();
            return;
        }
        Avvio.step("vr", () -> {
            vr = new Vr(this);
            if (com.mg4.voice.car.Firmware.hasVrService()) {
                // 1.0.0-beta.5 (log 29/10, auto b10e6cee): il servizio SAIC si era riavviato dopo un crash e non sapeva del
                // nostro focus, quindi il tasto apriva l'assistente originale. A ogni (ri)collegamento si riafferma il focus.
                vr.setConnListener(again -> {
                    main.postDelayed(() -> reassertFocus(again ? "servizio SAIC riavviato" : "servizio SAIC pronto", true), 3000);
                    main.postDelayed(() -> reassertFocus("servizio SAIC, secondo controllo", true), 10_000);
                });
                vr.bind();
            }   // SWI69/SWI132: l'assistente SAIC non c'e'
        });
        Avvio.step("focus", () -> {
            focus = new VoiceFocus(this, msg -> { lastFocusMsg = msg; Diag.event("focus", msg); });
            focus.connect();
        });
        // 1.0.0-beta.4 (log 29/10): se il focus arriva prima che il servizio SAIC sia pronto, SAIC non lo sa e la
        // sua parola di attivazione tiene il microfono. Si riafferma il focus dopo l'avvio e quando il microfono e' occupato.
        com.mg4.voice.audio.Mic.busyListener = new com.mg4.voice.audio.Mic.BusyListener() {
            @Override public void onBusy(String who, String holders) {
                if (com.mg4.voice.audio.Mic.isSystemUpdate(holders)) return;   // 1.0.0-beta.15: il focus non serve
                main.post(() -> reassertFocus("microfono occupato (" + who + ": " + holders + ")"));
            }
            @Override public void onFree(String who) { reassertStreak = 0; }
        };
        main.postDelayed(() -> reassertFocus("controllo 20 s dopo l'avvio"), 20_000);
        main.postDelayed(() -> reassertFocus("controllo 60 s dopo l'avvio"), 60_000);
        Avvio.step("sovraimpressione", () -> overlay = new OverlayController(this, this));

        Avvio.step("pacchetto lingua", this::checkLanguagePack);
        if (!Avvio.step("voce", this::initTts)) Avvio.step("voce di riserva", this::useSystemTts);
        if (!Avvio.step("riconoscimento", this::initStt)) Avvio.step("riconoscimento di riserva", () -> stt = new SystemStt(this));
        Avvio.step("servizi auto", () -> {
            car = com.mg4.voice.car.Car.get(this);   // sedili, volante, fendinebbia, radio (servizi del launcher)
            // 1.0.0-beta.15: direzione dell'aria dal servizio clima quando il servizio vocale non sa nominarla
            VrCall.blowerMode = () -> car.vehicle.last().blowerMode;
        });
        Avvio.step("verifiche", () -> { selfCheck15(); selfCheck17(); selfCheck18(); });

        Avvio.step("ricevitori", () -> {
            IntentFilter f = new IntentFilter(HARDKEY);
            registerReceiver(keyReceiver, f);
            IntentFilter fu = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
            fu.addDataScheme("file");
            registerReceiver(usbReceiver, fu);
        });

        main.postDelayed(wakeWatch, 3000);

        // lettura automatica di tutti i valori dell'auto, quando i servizi SAIC sono pronti
        main.postDelayed(this::snapshot, SNAPSHOT_DELAY_MS);

        // 1.0.0-beta.23: officina comune letta prima di applicare gli interruttori (Settings.Global, anche prima dello sblocco)
        Avvio.step("tema", () -> com.mg4.voice.ui.VoiceTheme.observe(this));   // 1.0.0-beta.23: tema dal launcher
        Avvio.step("officina", () -> { officinaOn = Officina.active(this); Officina.observe(this, this::onOfficina); });
        Avvio.step("preferenze", this::applyPrefs);

        // 1.0: configurazione iniziale, novita' dopo un aggiornamento, aggiornamento automatico
        main.postDelayed(this::firstRunOrNews, 5000);
        main.postDelayed(updateCheck, 120_000);
        Avvio.record(this, Avvio.errors.isEmpty() ? "ok" : "errori " + Avvio.errors.size());
        Avvio.step("verifica.avvio", () -> Diag.put("verifica.avvio", Avvio.check(this)));
    }

    // ---------------------------------------------------------------- 1.0.0-beta.18: pacchetto della lingua

    /** La voce Piper si salta dopo due crash nativi di fila durante il suo avvio. */
    private boolean skipPiper;
    /** Pacchetto della lingua in riscaricamento (rovinato, su Wi-Fi). */
    public static volatile boolean packRedownloading;

    /**
     * Pacchetto della lingua mancante, a meta' o rovinato: l'app parte comunque (riconoscimento e voce di riserva) e la
     * schermata principale dice cosa manca. Rovinato: si cancella e, su Wi-Fi, si riscarica da solo; con i dati si
     * chiede nella schermata principale (pulsante per scaricarlo).
     */
    private void checkLanguagePack() {
        final String lang = prefs.lang();
        int sttDeaths = Avvio.deaths(this, "riconoscimento");
        skipPiper = Avvio.deaths(this, "voce") >= 2;
        if (skipPiper) Diag.event("avvio.errore", "voce · saltata dopo due crash di fila: uso il TTS di sistema");
        String p = Packs.check(this, lang);
        // 1.0.0-beta.19: il pacchetto si cancella SOLO se Packs.check trova davvero file mancanti o rovinati, mai per i
        // soli segni d'avvio (auto 740844a3 del 08/12: falso allarme dopo un'auto spenta durante il caricamento)
        if (p == null && sttDeaths >= 2) Diag.event("avvio.errore", "riconoscimento · " + sttDeaths + " crash di fila nel caricamento, pacchetto " + lang + " integro: non lo cancello");
        if (p != null && (p.startsWith("rovinato") || p.equals("a metà"))) {
            Diag.event("avvio.errore", "pacchetto lingua · " + lang + " " + p + ": lo cancello");
            Packs.uninstall(this, "lang-" + lang);
            Avvio.unmark(this, "riconoscimento");
            redownload(lang);
        } else if (p != null) {
            Diag.event("pacchetti", "pacchetto " + lang + " " + p + ": riconoscimento e voce di riserva, la schermata principale propone di scaricarlo");
        }
        Diag.put("verifica.lingua", Packs.verify(this, lang));
    }

    /** Riscarica il pacchetto della lingua: da solo solo su Wi-Fi (rete senza limiti); con i dati lo chiede l'utente. */
    private void redownload(final String lang) {
        if (!Packs.unmetered(this)) {
            Diag.event("pacchetti", "pacchetto " + lang + " da riscaricare: rete a consumo o assente, lo propone la schermata principale");
            return;
        }
        packRedownloading = true;
        new Thread(() -> {
            try {
                Packs.Catalog c = Packs.fetchCatalog(this);
                Packs.Pack pk = c == null ? null : c.langPack(lang);
                if (pk == null) throw new java.io.IOException("catalogo non raggiungibile");
                Packs.install(this, pk, (pct, what) -> {});
                Diag.put("verifica.lingua", Packs.verify(this, lang));
                main.post(() -> restartWhenIdle("pacchetto " + lang + " riscaricato"));
            } catch (Throwable e) {
                Avvio.error("pacchetto lingua.download", e);
            } finally {
                packRedownloading = false;
            }
        }, "riscarica-lingua").start();
    }

    /** Riavvia il servizio (motori nuovi) quando l'assistente e' fermo. */
    private void restartWhenIdle(final String why) {
        if (overlayShowing() || speaking()) { main.postDelayed(() -> restartWhenIdle(why), 30_000); return; }
        Diag.event("app", "riavvio del servizio: " + why);
        final android.content.Context app = getApplicationContext();
        new Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            try {
                Intent i = new Intent(app, AssistantService.class);
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
            } catch (Throwable e) { Diag.error("app", "riavvio del servizio: " + e.getClass().getSimpleName()); }
        }, 1500);
        stopSelf();
    }

    /** verifica.disinstalla: la richiesta di disinstallazione di Android c'e' (e il permesso per aprirla). */
    private void selfCheck18() {
        try {
            Intent del = new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + getPackageName()));
            boolean ui = getPackageManager().resolveActivity(del, 0) != null;
            boolean perm = checkSelfPermission("android.permission.REQUEST_DELETE_PACKAGES") == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean settings = getPackageManager().resolveActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())), 0) != null;
            Diag.put("verifica.disinstalla", ui && perm ? "✓ richiesta di Android disponibile" + (settings ? " · ripiego impostazioni disponibile" : "")
                    : (settings ? "✗ richiesta di Android " + (ui ? "senza permesso" : "assente") + " · si usa il ripiego (impostazioni dell'app)"
                    : "non disponibile: né richiesta né impostazioni dell'app"));
            // 1.0.0-beta.22: le regole delle lingue e l'allenamento si controllano in sottofondo (backgroundChecks):
            // qui, sul thread principale all'avvio, bloccavano l'app in media 16 s (fino a 65 s) dalla beta.18
            backgroundChecks();
        } catch (Throwable e) {
            Diag.put("verifica.disinstalla", "non disponibile: " + e.getClass().getSimpleName());
        }
    }

    /**
     * 1.0.0-beta.22 (pagella del 19/12): controlli che toccano le regole delle lingue (LangRules, centinaia di espressioni
     * regolari) e il registro degli allenamenti. Prima giravano sul thread principale durante l'avvio, mentre Vosk e
     * Piper caricano i modelli: 715 avvii beta.18/20 con il thread principale fermo in media 16 s, "Ehi MG" pronto dopo
     * 23 s invece di 6-8 s. Ora girano in un thread a bassa priorità, 45 s dopo l'avvio; in italiano le regole non si caricano.
     */
    private void backgroundChecks() {
        final String lang = prefs.lang();
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(45_000);
                if (Packs.needsLangRules(lang)) {
                    String lr = com.mg4.voice.nlu.LangRules.broken == 0 ? "tutte le regole caricate"
                            : com.mg4.voice.nlu.LangRules.broken + " regole saltate (" + com.mg4.voice.nlu.LangRules.brokenFirst + ")";
                    Diag.put("lingua.regole", "en " + com.mg4.voice.nlu.LangRules.count("en") + " · fr " + com.mg4.voice.nlu.LangRules.count("fr")
                            + " · pl " + com.mg4.voice.nlu.LangRules.count("pl") + " · " + lr);
                    if ("en".equals(lang)) {
                        boolean rules = "accendi il clima".equals(com.mg4.voice.nlu.LangRules.toItalian("turn on the air conditioning", "en"));
                        boolean tr = !"Fatto.".equals(com.mg4.voice.i18n.Tr.t("Fatto."));
                        Diag.put("verifica.inglese", rules && tr ? "✓ regole e traduzioni inglesi caricate"
                                : "✗ inglese: regole " + (rules ? "ok" : "KO") + ", traduzioni " + (tr ? "ok" : "KO"));
                    }
                } else Diag.put("lingua.regole", "non usate (lingua " + lang + ")");
                Diag.put("verifica.allenamento", TrainingLog.check(AssistantService.this));
            } catch (Throwable e) {
                Diag.put("lingua.regole", "controllo non riuscito: " + e.getClass().getSimpleName());
            }
        }, "controlli-sottofondo");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    /** 1.0.0-beta.22: avvio del servizio (per i tempi di "pronto" nel log). */
    static volatile long appStartMs;
    private static volatile boolean wakeReadyLogged;

    /** 1.0.0-beta.22: riga "[avvio] … pronto dopo N ms" (una volta per avvio), letta dalla pagella. */
    static void logReady(String what) {
        long t0 = appStartMs;
        if (t0 > 0) Diag.event("avvio", what + " pronto dopo " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms dall'avvio");
    }

    private static boolean setupShownThisRun;

    // ---------------------------------------------------------------- officina comune (1.0.0-beta.23)

    /** Officina comune accesa (Settings.Global mg4_officina_fino): l'assistente si ferma senza toccare la scelta salvata. */
    private volatile boolean officinaOn;

    /** Assistente in funzione: acceso dall'utente e officina spenta. */
    private boolean on() { return OfficinaStato.assistenteAttivo(prefs.enabled(), officinaOn); }

    /** Officina accesa o spenta (dall'osservatore, dall'allarme o all'avvio). */
    private void onOfficina(boolean active) {
        officinaOn = active;
        if (active) {
            boolean wasOpen = sessionOpen;
            if (sessionOpen) closeSession();
            wake.stop();
            kwsWake.stop();
            try { if (stt != null) stt.cancel(); } catch (Throwable ignored) {}
            try { com.mg4.voice.audio.Ducker.end(this, "officina"); } catch (Throwable ignored) {}
            applyPrefs();   // focus vocale lasciato e assistente originale ridato (on() = false)
            Officina.setFatto("ascolto fermo, microfono libero" + (wasOpen ? ", sessione chiusa" : "")
                    + (OriginalAssistant.installed(this) ? ", assistente originale ridato" : "") + ", aggiornamenti e avvisi fermi");
        } else {
            applyPrefs();
            Officina.setFatto(prefs.enabled() ? "ripreso: assistente acceso come prima" : "assistente spento dall'utente: resta spento");
        }
        Diag.put("verifica.officina", Officina.line(this));
    }

    /** 1.0.0-beta.23: motivo dell'ultimo rinvio della finestra (una riga nel log per motivo). */
    private String newsWhy;

    /**
     * 1.0.0-beta.23 (regola comune): configurazione iniziale e Novità solo ad auto ferma in P, senza chiamate e con
     * l'officina spenta. Altrimenti si riprova ogni minuto (la marcia si legge in un thread di lavoro).
     */
    private void firstRunOrNews() {
        boolean something;
        try { something = com.mg4.voice.ui.SetupActivity.needed(this) || Updater.hasPendingNotes(this); }
        catch (Throwable e) { something = false; }
        if (!something) return;
        new Thread(() -> {
            String why;
            try { why = NovitaRegola.rimanda(officinaOn, com.mg4.voice.car.Veicolo.get(this).parked(), Phone.inCall(this)); }
            catch (Throwable e) { why = "marcia non leggibile (" + e.getClass().getSimpleName() + ")"; }
            final String w = why;
            main.post(() -> {
                if (w != null) {
                    if (!w.equals(newsWhy)) Diag.event("novità", "finestra rimandata: " + w);
                    newsWhy = w;
                    main.postDelayed(this::firstRunOrNews, 60_000);
                    return;
                }
                newsWhy = null;
                showFirstRunOrNews();
            });
        }, "novita").start();
    }

    private void showFirstRunOrNews() {
        try {
            if (com.mg4.voice.ui.SetupActivity.needed(this)) {
                if (setupShownThisRun) return;
                // al massimo una volta al giorno: se esci a metà, non ricompare a ogni accensione
                String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(new java.util.Date());
                android.content.SharedPreferences sdp = getSharedPreferences("mg4voice", MODE_PRIVATE);
                if (today.equals(sdp.getString("setup_day", ""))) return;
                sdp.edit().putString("setup_day", today).apply();
                setupShownThisRun = true;
                startActivity(new Intent(this, com.mg4.voice.ui.SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            String[] news = Updater.pendingNotes(this);
            if (news != null) startActivity(new Intent(this, com.mg4.voice.ui.WhatsNewActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("version", news[0]).putExtra("notes", news[1]));
        } catch (Throwable e) {
            Diag.error("avvio", "configurazione/novità: " + e);
        }
    }

    /** Ogni 6 ore: aggiornamento silenzioso se c'e' una versione nuova e l'assistente e' fermo. */
    private final Runnable updateCheck = new Runnable() {
        @Override public void run() {
            if (officinaOn) Diag.put("aggiornamenti", "controllo rimandato: officina comune accesa");   // 1.0.0-beta.23
            else {
                Updater.autoCheck(AssistantService.this, () -> !overlayShowing() && !speaking() && !Updater.busy());
                Notice.check(AssistantService.this, () -> !overlayShowing() && !speaking() && !Updater.busy());   // 1.0.0-beta.9
            }
            main.postDelayed(this, 6 * 3600_000L);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (prefs == null || nlu == null) {   // 1.0.0-beta.18: avvio non riuscito (impostazioni non leggibili)
            stopSelf();
            return START_NOT_STICKY;
        }
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_OPEN.equals(a)) {
            boolean conv = intent.getBooleanExtra("conv", false);
            Diag.event("sessione", "aperta da " + (conv ? "app" : "impostazioni/diagnostica"));
            openSession(conv);
        }
        else if (ACTION_APPLY_PREFS.equals(a)) applyPrefs();
        else if (Officina.ACTION_SCADENZA.equals(a)) Officina.check(this, "allarme di fine");   // 1.0.0-beta.23
        else if (ACTION_SNAPSHOT.equals(a)) snapshot();
        else if (ACTION_SPEAK.equals(a)) {
            String text = intent.getStringExtra("text");
            if (text == null) text = "Prova della voce italiana. La temperatura è di ventuno gradi.";
            Diag.event("tts", "prova voce con " + (tts != null ? tts.name() : "-") + ": \"" + text + "\"");
            if (tts != null && ttsItalian) tts.speak(text);
            else Diag.error("tts", "nessuna voce italiana pronta");
        }
        return START_STICKY;
    }

    /** Legge tutti i valori get.* e li registra nel log. */
    private void snapshot() {
        if (!com.mg4.voice.car.Firmware.hasVrService()) return;   // letture get.* solo con VrSpeechService
        long now = System.currentTimeMillis();
        if (now - lastSnapshotMs < 30_000) return;   // 0.6.0 la faceva due volte di fila all'avvio
        lastSnapshotMs = now;
        new Thread(() -> {
            Diag.event("auto", "lettura automatica di tutti i valori (get.*)");
            int ok = 0, ko = 0;
            for (Actions.Item it : Actions.reads()) {
                VrCall.Outcome o = VrCall.sync(vr, it.build(null, null), "auto");
                if (o.ok()) ok++; else ko++;
                if (o.error != null && o.error.contains("non collegato")) {
                    Diag.error("auto", "VrSpeechService non raggiungibile: letture interrotte");
                    break;
                }
            }
            Diag.event("auto", "letture finite: " + ok + " ok, " + ko + " fallite");
        }, "vr-snapshot").start();
    }

    // ------------------------------------------------------------ motori voce

    /** Voce: Piper offline se inclusa nell'APK, altrimenti (o se fallisce) il TTS di sistema. */
    private void initTts() {
        ttsSettled = false;   // 1.0.0-beta.21: niente avviso di voce assente mentre la voce carica
        if (PiperTts.isBundled(this) && !skipPiper) {
            Diag.event("tts", "avvio voce Piper (sherpa-onnx)");
            Avvio.mark(this, "voce");   // 1.0.0-beta.18: tolto in onReady/onError (svc.Avvio)
            PiperTts p = new PiperTts(this);
            tts = p;
            p.setVoice(new Prefs(this).voice());
            tts.init(ttsListener(true));
        } else {
            useSystemTts();
        }
    }

    private void useSystemTts() {
        if (tts != null) tts.shutdown();
        Diag.event("tts", "uso il TTS di sistema");
        tts = new SystemTts(this);
        tts.init(ttsListener(false));
    }

    private TtsEngine.Listener ttsListener(final boolean piper) {
        return new TtsEngine.Listener() {
            @Override public void onReady(boolean italianAvailable) {
                Avvio.unmark(AssistantService.this, "voce");
                ttsItalian = italianAvailable;
                ttsSettled = true;
                logReady("voce " + (piper ? "Piper" : "di sistema") + (italianAvailable ? "" : " (italiano assente)"));
                Diag.put("motore.voce", tts.name() + (italianAvailable ? " (italiano ok)" : " (italiano ASSENTE)"));
            }
            @Override public void onSpeakStart() { overlay.setState(SphereView.State.SPEAKING); }
            @Override public void onSpeakDone() { main.post(() -> afterReply()); }
            @Override public void onError(String m) {
                Avvio.unmark(AssistantService.this, "voce");
                lastTtsError = m;
                Diag.error("tts", m);
                if (piper) useSystemTts();   // ripiego sul TTS di sistema
                else ttsSettled = true;      // 1.0.0-beta.21: anche il ripiego ha fallito: la voce non c'è
            }
        };
    }

    /** Riconoscimento: Vosk offline se il modello e' nell'APK, altrimenti lo SpeechRecognizer di sistema. */
    private void initStt() {
        if (VoskStt.isBundled(this)) {
            VoskStt v = new VoskStt(this);
            v.prepare();               // copia + caricamento modello in background
            stt = v;
        } else {
            stt = new SystemStt(this);
        }
        Diag.put("motore.riconoscimento", stt.name());
    }

    /** Riepilogo leggibile per la pagina Stato delle impostazioni. */
    public static String engineStatus() {
        AssistantService s = instance;
        if (s == null) return "servizio non avviato";
        StringBuilder sb = new StringBuilder();
        sb.append("• voce: ").append(s.tts != null ? s.tts.name() : "-")
          .append(s.ttsItalian ? " (pronta)" : " (non pronta)").append("\n");
        if (s.lastTtsError != null) sb.append("  errore Piper: ").append(s.lastTtsError).append("\n");
        sb.append("• riconoscimento: ").append(s.stt != null ? s.stt.name() : "-");
        if (s.stt instanceof VoskStt) {
            VoskStt v = (VoskStt) s.stt;
            sb.append(v.isLoaded() ? " (pronto)" : v.isLoading() ? " (caricamento modello...)"
                    : " (errore: " + v.loadError() + ")");
        }
        sb.append("\n");
        return sb.toString();
    }

    private long lastReassertMs;
    private int reassertStreak;

    /**
     * Rilascia e richiede di nuovo il focus vocale, cosi' VrSpeechService riceve l'avviso e ferma la sua parola di
     * attivazione (che tiene il microfono). Solo con l'assistente SAIC (SWI68/SWI133) e l'interruttore acceso.
     * Al massimo ogni 15 s; dopo 3 tentativi senza che il microfono si liberi, ogni 2 minuti.
     */
    private void reassertFocus(String why) { reassertFocus(why, false); }

    /** force = il servizio SAIC si e' appena (ri)collegato: si riafferma comunque (al massimo ogni 2 s). */
    private void reassertFocus(String why, boolean force) {
        if (focus == null || !on() || !prefs.suppressOriginal()) return;
        if (!com.mg4.voice.car.Firmware.hasVrService()) return;
        if (projectionPaused != null) return;   // 1.0.0-beta.10: il focus resta ad Android Auto / CarPlay
        if (!focus.isConnected()) {   // CarService non ancora pronto: si riprova tra poco
            if (force) main.postDelayed(() -> reassertFocus(why, true), 2000);
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long gap = force ? 2_000 : reassertStreak < 3 ? 15_000 : 120_000;
        if (lastReassertMs != 0 && now - lastReassertMs < gap) return;
        lastReassertMs = now;
        reassertStreak++;
        Diag.event("focus", "riaffermo il focus vocale (" + reassertStreak + "): " + why);
        focus.abandon();
        main.postDelayed(() -> { if (on() && prefs.suppressOriginal()) focus.request(); }, 400);
    }

    /** Applica l'interruttore: con l'assistente attivo richiede il focus vocale (blocca l'originale). */
    private void applyPrefs() {
        main.post(() -> {
            // 1.0.0-beta.5: con l'assistente attivo e "Blocca l'originale" acceso, l'app originale viene disattivata
            // (non si apre piu' e non tiene il microfono); spegnendo uno dei due interruttori torna com'era
            // 1.0.0-beta.23: in officina comune l'assistente originale torna sempre (on() = false)
            String orig = OriginalAssistant.apply(this, !(on() && prefs.suppressOriginal()));
            if (orig != null) Diag.event("originale", orig);
            Diag.put("originale.stato", !OriginalAssistant.installed(this) ? "non presente su questa auto"
                    : OriginalAssistant.enabled(this) ? "attivo" : "disattivato");
            if (on() && prefs.suppressOriginal() && projectionPaused != null) {
                Diag.event("focus", "focus vocale non richiesto: " + projectionPaused + " attivo");
            } else if (on() && prefs.suppressOriginal()) {
                if (focus.isConnected()) focus.request();
                else main.postDelayed(() -> focus.request(), 1500);
            } else {
                focus.abandon();
            }
        });
    }

    // ---------------------------------------------------------------- sessione

    /** conv = conversazione (tasto, "Ehi MG", sfera); le prove delle impostazioni aprono senza conversazione. */
    private void openSession(boolean conv) {
        if (!prefs.enabled()) return;
        if (officinaOn) { Diag.event("officina", "sessione non aperta: officina comune accesa"); return; }   // 1.0.0-beta.23
        sessionStartMs = System.currentTimeMillis();
        if (earlyShowMs > 0 && sessionStartMs - earlyShowMs < 6000)
            Diag.event("wake", "sfera aperta " + (sessionStartMs - earlyShowMs) + " ms prima dell'ascolto del comando");
        earlyShowMs = 0;
        wake.stop();   // libera il microfono per l'ascolto del comando
        kwsWake.stop();
        com.mg4.voice.audio.Ducker.begin(this, prefs.duckVolume(), playingSource());   // 1.0.0-beta.4: radio e musica piu' basse
        main.post(() -> {
            sessionOpen = true;
            conversing = conv && Training.conversation && !dryRunNext;
            sessionFromWake = sessionFromWakeNext;
            sessionFromWakeNext = false;
            followUp = false;
            closeAfterSpeak = false;
            misses = 0;
            pending = null;
            answerNext = false;
            lastUnknownText = null;
            lastAutoLearned = null;
            convCtx.clear();
            overlay.cancelAutoClose();
            overlay.show();
            overlay.setHeard("");
            overlay.setReply("");
            overlay.setHint(conversing ? "Parla pure · di' \"grazie\" o \"basta\" per chiudere" : null);
            // 1.0.0-beta.21: se nessuna voce funziona (7 auto su 19 il 19/12: TTS di sistema che non parte) la scheda
            // lo scrive invece di restare muta; nessuna finestra e nessun comando all'auto, solo il testo nella scheda
            String mute = Packs.muteHint(ttsItalian || !ttsSettled, Packs.offerItalianPack(prefs.lang(), Packs.installed(this, "lang-" + prefs.lang()), VoskStt.isBundled(this)));
            if (mute != null) {
                overlay.setHint(mute);
                Diag.event("tts", "nessuna voce disponibile: avviso nella scheda" + (lastTtsError != null ? " (" + lastTtsError + ")" : ""));
            }
            startListening();
        });
    }


    /** Dopo la risposta: in conversazione si riascolta, altrimenti la scheda si chiude da sola. */
    private void afterReply() {
        if (!sessionOpen) return;
        if (closeAfterSpeak || !conversing) { overlay.autoCloseAfter(closeAfterSpeak ? 1200 : 2200); return; }
        overlay.cancelAutoClose();
        final boolean answer = answerNext;
        answerNext = false;
        main.postDelayed(() -> {
            if (!sessionOpen) return;
            // 1.0.0-beta.8: dopo una domanda o "puoi ripetere?" non e' un ascolto di seguito qualsiasi
            followUp = !answer;
            retryListen = answer;
            startListening();
        }, 350);
    }

    private void closeSession() {
        main.post(() -> {
            pendingTail = null;
            sessionOpen = false;
            conversing = false;
            followUp = false;
            retryListen = false;
            pending = null;
            if (stt != null) stt.cancel();
            if (tts != null) tts.stop();
            overlay.hide();
            com.mg4.voice.audio.Ducker.end(this, "fine conversazione");
        });
    }

    private void startListening() {
        if (tts != null) tts.stop();
        if (stt != null && stt.isAvailable()) {
            final long t0 = System.currentTimeMillis();
            final boolean follow = followUp;
            final boolean retry = retryListen;
            retryListen = false;
            Diag.event("stt", (follow ? "continuo ad ascoltare" : "ascolto") + " con " + stt.name());
            overlay.cancelAutoClose();
            overlay.setState(SphereView.State.LISTENING);
            overlay.setHeard(com.mg4.voice.i18n.Tr.t(follow ? "Ti ascolto..." : "In ascolto..."));
            SttEngine.Listener sl = new SttEngine.Listener() {
                @Override public void onReady() {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRms(float level) { overlay.setLevel(level); }
                @Override public void onPartial(String text) { overlay.setHeard(text); }
                @Override public void onFinal(String textIn) {
                    // 1.0.0-beta.6: dopo "Dimmi il numero" le cifre vanno lette dal riconoscimento libero, prima di
                    // tutto il resto (il guidato, fatto per i comandi, le tagliava: "quattro quattro", log 29/10)
                    boolean awaitingNumber = pendingNumberUntil > System.currentTimeMillis()
                            && com.mg4.voice.nlu.Nlu.spokenDigits(textIn).length() >= 3;
                    String text = awaitingNumber ? textIn : chooseText(textIn);
                    if (awaitingNumber) Diag.event("telefono", "attesa del numero: uso il riconoscimento libero \"" + textIn + "\"");
                    Diag.event("stt", "capito \"" + Privacy.utterance(text) + "\" in " + (System.currentTimeMillis() - t0) + " ms");
                    lastHeard = text;
                    lastHeardMs = System.currentTimeMillis();
                    // calibrazione automatica solo nell'uso vero: nell'addestramento si parla piu' forte (log 23/10)
                    if (conversing) Training.observeSpeech(VoskStt.lastRawPeak);
                    overlay.setHeard(text);
                    // 1.0.0-beta.9: un errore nell'interpretazione non deve mai chiudere l'app (crash della beta.8, 108)
                    try { handle(text); }
                    catch (Throwable e) {
                        Diag.error("comando", "errore nell'interpretazione di \"" + text + "\"", e);
                        try { respond("Non ho capito, puoi ripetere?"); } catch (Throwable ignored) {}
                    }
                }
                @Override public void onError(String message) {
                    if (!follow && sessionFromWake) {
                        // aperto da "Ehi MG" e poi nessuno parla: probabile falso allarme
                        Training.nudgeWake(+0.02f, "attivato da \"Ehi MG\" ma nessuno ha parlato");
                    }
                    if (follow || retry) {
                        // silenzio dopo una risposta: la conversazione e' finita, si chiude senza dire nulla
                        Diag.event("sessione", "fine conversazione (silenzio)");
                        closeSession();
                        return;
                    }
                    Diag.error("stt", message + " dopo " + (System.currentTimeMillis() - t0) + " ms");
                    overlay.setState(SphereView.State.IDLE);
                    overlay.setHeard(com.mg4.voice.i18n.Tr.t("Tocca la sfera per parlare"));
                    overlay.setReply(message);
                    overlay.autoCloseAfter(6000);
                }
                @Override public void onEnd() {}
            };
            short[] pre = pendingTail;
            pendingTail = null;
            // 1.0.0-beta.8: dopo "Dimmi il numero" l'ascolto e' lungo (15 s, 2,5 s di silenzio)
            VoskStt.nextLong = pendingNumberUntil > System.currentTimeMillis();
            if (stt instanceof VoskStt) ((VoskStt) stt).start(sl, follow ? com.mg4.voice.audio.ListenTiming.FOLLOW_UP_MS
                    : com.mg4.voice.audio.ListenTiming.NO_SPEECH_MS, follow ? null : pre);
            else stt.start(sl);
        } else {
            // nessun riconoscitore: si usa l'input a mano nell'overlay
            overlay.setState(SphereView.State.IDLE);
            overlay.setHeard(com.mg4.voice.i18n.Tr.t("Tocca un comando rapido"));
            overlay.setReply("(riconoscitore vocale non disponibile su questa radio)");
            Diag.error("stt", "nessun riconoscitore disponibile");
        }
    }

    // ------------------------------------------------------------ interpretazione ed esecuzione

    /** Esito di una frase: cosa ha capito l'interprete, cosa e' successo sull'auto e la risposta. */
    public static final class PhraseResult {
        public String text, what, reply, detail = "";
        public boolean ok;
        public VoiceCommand.Kind kind;
        /** 1.0.0-beta.8: nessun comando vero (per l'ascolto di seguito discreto). */
        public boolean noCommand;
        /** 1.0.0-beta.8: risposta solo scritta (chiamata partita: la voce non deve parlare sopra la telefonata). */
        public boolean silent;
    }

    /** Per la prova voce: la prossima frase riconosciuta viene solo interpretata, non eseguita. */
    public static volatile boolean dryRunNext;
    public static volatile PhraseResult lastResult;

    /** Descrizione breve di cosa farebbe un comando ("ac.temp.set.to{ac_temp=21}", "local:seat.left(3)"). */
    public static String describe(VoiceCommand c) {
        switch (c.kind) {
            case ACTION: case QUERY: return VrCall.describe(c.intent);
            case LOCAL: return "local:" + c.op + "(" + (c.arg == null ? "" : c.arg) + ")";
            case SMALLTALK: return "risposta";
            case END: return "fine conversazione";
            default: return "non capito";
        }
    }

    /**
     * Interpreta una frase e, se richiesto, la esegue in modo SINCRONO (da usare fuori dal thread principale).
     * Serve alle procedure di prova, che cosi' passano dalla stessa strada dei comandi vocali.
     */
    public static PhraseResult runPhrase(String text, boolean execute, boolean speak) {
        AssistantService s = instance;
        PhraseResult r = new PhraseResult();
        r.text = text;
        if (s == null) { r.reply = "assistente non avviato"; return r; }
        VoiceCommand cmd = s.nlu.parse(text);
        r.kind = cmd.kind;
        r.what = describe(cmd);
        if (!execute) {
            r.ok = cmd.kind != VoiceCommand.Kind.UNKNOWN;
            r.reply = cmd.reply;
        } else {
            s.executeInto(cmd, r);
            if (speak && r.reply != null && s.ttsItalian) s.main.post(() -> s.tts.speak(r.reply));
        }
        Diag.event("prova", "\"" + text + "\" → " + r.what + (execute ? " · " + (r.ok ? "ok" : "NO") + " · " + r.detail : "")
                + " · \"" + r.reply + "\"");
        lastResult = r;
        return r;
    }

    /** Esegue il comando e scrive esito e risposta in r (bloccante). */
    private void executeInto(VoiceCommand cmd, PhraseResult r) {
        // 1.0.0-beta.4: prima di un comando sul volume si rimette il volume com'era, altrimenti il ripristino
        // a fine conversazione annullerebbe la scelta dell'utente
        String act = cmd.intent != null ? cmd.intent.getAction() : null;
        if (act != null && (act.contains("audio.volume") || act.contains("audio.mute"))) {
            com.mg4.voice.audio.Ducker.end(this, "comando sul volume");
        }
        switch (cmd.kind) {
            case ACTION: case QUERY: {
                if ("phone.call.num".equals(act == null ? "" : act.replace(Vr.ACTION, ""))) {
                    dialInto("il numero", cmd.intent.getStringExtra(Vr.EXTRA + "phone_contacts_num"), r);
                    break;
                }
                if (!com.mg4.voice.car.Firmware.hasVrService()) {
                    // SWI69/SWI132: niente VrSpeechService, si esegue con i client dell'auto e con Android
                    LocalActions.Result lr = LocalActions.run(this, cmd.intent, cmd.reply);
                    r.detail = lr.detail;
                    r.ok = lr.ok;
                    r.reply = cmd.kind == VoiceCommand.Kind.QUERY && lr.ok && lr.value != null ? String.format(cmd.reply, lr.value) : lr.reply;
                    break;
                }
                if (cmd.kind == VoiceCommand.Kind.QUERY) {
                    VrCall.Outcome o = VrCall.sync(vr, cmd.intent, "voce");
                    r.detail = o.describe();
                    String value = (o.result != null && o.result.data != null) ? readValue(o.result, cmd) : null;
                    r.ok = value != null;
                    r.reply = value != null ? String.format(cmd.reply, value) : "Non riesco a leggere il dato ora.";
                    break;
                }
                // callback al massimo 1 s: alcune azioni non la chiamano subito, si conferma comunque
                VrCall.Outcome o = VrCall.action(vr, cmd.intent, "voce", 1000);
                r.detail = o.describe();
                if (o.result != null && !o.result.success) {
                    r.ok = false;
                    r.reply = errorPhrase(o.result.errorCode, cmd.reply);
                    // 1.0.0-beta.15: direzione dell'aria che il servizio vocale di questa auto non sa cambiare
                    String blowAct = cmd.intent.getAction();
                    if (o.result.errorCode == 1 && blowAct != null && blowAct.contains("mode.blow"))
                        r.reply = "Su questa auto la direzione dell'aria non si cambia a voce adesso: usa i comandi del clima.";
                }
                else if (o.result == null && o.error != null && !o.error.startsWith("nessuna callback")) {
                    r.ok = false; r.reply = "Non riesco a eseguire il comando ora.";
                } else { r.ok = true; r.reply = cmd.reply; }
                break;
            }
            case LOCAL: {
                if ("syn.add".equals(cmd.op)) {
                    String[] kv = cmd.arg.split("\\|", 2);
                    VoiceCommand target = nlu.parse(kv[1]);
                    if (target.kind == VoiceCommand.Kind.UNKNOWN || target.kind == VoiceCommand.Kind.LOCAL && "syn.add".equals(target.op)) {
                        r.ok = false; r.reply = "Non conosco il comando \"" + kv[1] + "\", quindi non posso collegarlo.";
                    } else {
                        Training.addSynonym(this, kv[0], kv[1]);
                        r.ok = true; r.reply = "D'accordo: quando dici " + kv[0] + " intendo " + kv[1] + ".";
                    }
                    break;
                }
                if ("learn.undo".equals(cmd.op)) {
                    if (lastAutoLearned != null) { Training.removeCorrection(this, lastAutoLearned); lastAutoLearned = null; }
                    r.ok = true; r.reply = cmd.reply;
                    break;
                }
                // 1.0.0-beta.8: chiamate con conferma, navigazione, stazione scelta tra quelle proposte
                if ("call.name".equals(cmd.op) || "call.maybe".equals(cmd.op)) { callByName(cmd.arg, "call.maybe".equals(cmd.op), r); break; }
                if ("call.num".equals(cmd.op)) { callNumberAsk(cmd.arg, r); break; }
                if ("nav".equals(cmd.op)) {
                    // in francese e polacco la destinazione con le lettere originali (es. "Mokotów", "Châtelet")
                    String dest = Packs.needsLangRules(prefs.lang()) && com.mg4.voice.nlu.LangRules.lastDestination != null ? com.mg4.voice.nlu.LangRules.lastDestination : cmd.arg;
                    String app = Nav.open(this, dest);
                    r.ok = app != null;
                    r.detail = app == null ? "nessun navigatore" : "navigatore " + app;
                    r.reply = app != null ? "Cerco " + dest + " sul navigatore." : "La navigazione non è disponibile su questa auto.";
                    if (app != null) closeAfterSpeak = true;
                    break;
                }
                try {
                    if ((cmd.op.startsWith("seat") || cmd.op.startsWith("wheel")) && !com.mg4.voice.car.Firmware.seatsHeated()) {
                        r.ok = false; r.reply = "Su questa auto i sedili e il volante riscaldati non ci sono.";
                        break;
                    }
                    String res = car.run(cmd.op, cmd.arg);
                    r.ok = true;
                    r.reply = res != null ? res : (cmd.reply != null ? cmd.reply : "Fatto.");
                    // 1.0.0-beta.8: stazione non trovata ma ce ne sono di simili: "Intendi ...?" e si aspetta la risposta
                    if ("radio.name".equals(cmd.op) && res != null && res.startsWith("Non trovo") && !car.lastSuggestions.isEmpty()) {
                        Pending p = new Pending();
                        p.kind = "station";
                        for (int k = 0; k < car.lastSuggestions.size(); k++)
                            p.options.add(new String[]{car.lastSuggestions.get(k).label(), String.valueOf(k)});
                        p.until = System.currentTimeMillis() + 30_000;
                        pending = p;
                        answerNext = true;
                        r.ok = false;
                    }
                } catch (Throwable e) {
                    Diag.error("auto", "comando " + cmd.op, e);
                    r.ok = false; r.reply = "Non riesco a eseguire il comando ora.";
                }
                break;
            }
            case SMALLTALK: case END: r.ok = true; r.reply = cmd.reply; break;
            default: r.ok = false; r.reply = cmd.reply; break;
        }
    }

    // ------------------------------------------------------------ 1.0.0-beta.8: chiamate

    /** 1.0.0-beta.11: senza telefono collegato non si cerca in rubrica e non si chiede il numero. */
    private boolean noPhone(PhraseResult r) {
        if (!Boolean.FALSE.equals(Phone.connected(this))) return false;
        Diag.event("telefono", "nessun telefono collegato in Bluetooth: chiamata non possibile");
        r.ok = false;
        r.reply = "Non c'è nessun telefono collegato in Bluetooth. Collegalo e riprova.";
        return true;
    }

    /** Chiamata per nome: contatto piu' somigliante; conferma se non e' sicuro, scelta se ce ne sono due simili. */
    private void callByName(String spoken, boolean maybe, PhraseResult r) {
        if (!maybe && noPhone(r)) return;
        // 1.0.0-beta.12: il nome detto si nasconde nel log solo se era davvero una chiamata ("chiama …"). Con "ciao …"
        // (forse una chiamata) si nascondevano anche parole comuni ("dai", "come") in tutto il resto del log.
        if (!maybe) Privacy.hide(spoken);
        java.util.List<Contacts.Match> m = Contacts.find(this, spoken);
        if (m.isEmpty()) {
            if (maybe) {   // "ciao giorgio" senza Giorgio in rubrica: non era una chiamata
                r.ok = false; r.noCommand = true; r.kind = VoiceCommand.Kind.UNKNOWN;
                r.reply = "Non ho capito. Puoi ripetere?";
                return;
            }
            pendingNumberUntil = System.currentTimeMillis() + 60_000;
            answerNext = true;
            r.ok = false; r.reply = "Non trovo " + spoken + " in rubrica. Dimmi il numero.";
            return;
        }
        Contacts.Match a = m.get(0);
        if (maybe && a.score < 0.8) {   // "ma ..." o "ciao ..." con un nome poco simile: non era una chiamata
            r.ok = false; r.noCommand = true; r.kind = VoiceCommand.Kind.UNKNOWN;
            r.reply = "Non ho capito. Puoi ripetere?";
            return;
        }
        boolean twoClose = m.size() > 1 && m.get(1).score >= a.score - Contacts.CLOSE_GAP;
        Pending p = new Pending();
        p.until = System.currentTimeMillis() + 30_000;
        if (twoClose) {
            p.kind = "choice";
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < m.size(); i++) {
                if (m.get(i).score < a.score - Contacts.CLOSE_GAP) break;
                p.options.add(new String[]{m.get(i).name, m.get(i).number});
                if (i > 0) names.append(i == m.size() - 1 || m.get(Math.min(i + 1, m.size() - 1)).score < a.score - Contacts.CLOSE_GAP ? com.mg4.voice.i18n.Tr.and() : ", ");
                names.append(m.get(i).name);
            }
            pending = p;
            answerNext = true;
            r.ok = true; r.reply = "Ho trovato " + names + ". Quale?";
            Diag.event("telefono", "contatti simili, chiedo quale: " + names);
            return;
        }
        if (maybe || a.score < Contacts.SURE_SCORE) {
            p.kind = "call";
            p.options.add(new String[]{a.name, a.number});
            pending = p;
            answerNext = true;
            r.ok = true; r.reply = "Vuoi chiamare " + a.name + "?";
            return;
        }
        dialInto(a.name, a.number, r);
    }

    /** Numero detto a voce: si ripete per conferma prima di chiamare. */
    private void callNumberAsk(String digits, PhraseResult r) {
        if (noPhone(r)) return;
        String d = digits == null ? "" : digits;
        int len = d.replace("+", "").length();
        if (len < 6 || len > 15) {
            Diag.event("telefono", "numero non valido: " + len + " cifre (" + d + ")");
            pendingNumberUntil = System.currentTimeMillis() + 60_000;
            answerNext = true;
            r.ok = false; r.reply = "Non ho capito il numero. Ripetilo, cifra per cifra.";
            return;
        }
        Pending p = new Pending();
        p.kind = "call";
        p.options.add(new String[]{"il numero", d});
        p.until = System.currentTimeMillis() + 30_000;
        pending = p;
        answerNext = true;
        Diag.event("telefono", "numero da confermare: " + d + " (" + len + " cifre)");
        r.ok = true; r.reply = "Il numero è " + com.mg4.voice.nlu.Nlu.digitsForSpeech(d) + ". Lo chiamo?";
    }

    /** Chiama davvero e risponde "Chiamo ..." solo se la chiamata e' partita (bloccante). */
    private void dialInto(String label, String number, PhraseResult r) {
        Phone.Outcome o = Phone.dial(this, number);
        if (!o.started && com.mg4.voice.car.Firmware.hasVrService() && o.why.indexOf("già una chiamata") < 0) {
            // SWI68/SWI133: ultimo tentativo con il servizio vocale SAIC
            try {
                android.content.Intent i = Vr.action("phone.call.num");
                i.putExtra(Vr.EXTRA + "phone_contacts_num", number.replaceAll("[^0-9+]", ""));
                VrCall.Outcome vo = VrCall.action(vr, i, "voce", 1500);
                if (Phone.waitStart(this)) { o.started = true; o.method = "servizio vocale SAIC"; }
                else o.why += " servizio vocale SAIC: " + vo.describe();
            } catch (Throwable e) { o.why += " servizio vocale SAIC: " + e; }
        }
        if (o.started) {
            Diag.event("telefono", "chiamata partita (" + o.method + ")");
            r.ok = true; r.silent = true; r.detail = "chiamata con " + o.method;
            r.reply = "Chiamo " + label + ".";
            closeAfterSpeak = true;
        } else {
            Diag.error("telefono", "chiamata non partita: " + o.why);
            r.ok = false; r.detail = o.why;
            r.reply = "Non riesco a chiamare dal sistema dell'auto.";
        }
    }

    /**
     * Risposta a una domanda in sospeso. true = gestita; false = non era una risposta (si interpreta come comando nuovo).
     * Bloccante solo per la chiamata (in un thread a parte).
     */
    private boolean handlePending(final String text) {
        final Pending p = pending;
        pending = null;
        if (p == null || System.currentTimeMillis() > p.until) return false;
        String t = com.mg4.voice.nlu.Nlu.normalizeForMatch(com.mg4.voice.nlu.Nlu.stripWake(text));
        boolean yes = t.matches("^(si|sì|certo|esatto|ok|okay|va bene|chiama|chiamalo|chiamala|chiamami|confermo|giusto|vai|procedi|perfetto|metti|mettila|quella)( .*)?$");
        boolean no = t.matches("^(no|annulla|lascia stare|lascia perdere|non chiamare|niente|nessuno|nessuna|stop|basta)( .*)?$");
        int pick = pickOption(t, p.options);
        Diag.event("conversazione", "risposta a \"" + p.kind + "\": \"" + text + "\" → " + (no ? "no" : yes ? "sì" : pick >= 0 ? "scelta " + (pick + 1) : "non chiara"));
        if (no) {
            closeAfterSpeak = true;
            respond("call".equals(p.kind) || "choice".equals(p.kind) ? "Va bene, non chiamo." : "Va bene.");
            return true;
        }
        final String[] chosen = "call".equals(p.kind) && yes ? p.options.get(0)
                : pick >= 0 ? p.options.get(pick)
                : "station".equals(p.kind) && yes ? p.options.get(0) : null;
        if (chosen != null) {
            new Thread(() -> {
                PhraseResult r = new PhraseResult();
                r.text = text;
                if ("station".equals(p.kind)) {
                    r.ok = true;
                    r.reply = car.run("radio.tune", chosen[1]);
                } else dialInto(chosen[0], chosen[1], r);
                lastResult = r;
                respondResult(r);
            }, "esegui").start();
            return true;
        }
        // non chiaro: se e' un comando nuovo vale quello, altrimenti si chiede una volta sola
        VoiceCommand c = nlu.parse(text);
        boolean command = c.kind == VoiceCommand.Kind.ACTION || c.kind == VoiceCommand.Kind.QUERY || c.kind == VoiceCommand.Kind.LOCAL;
        if (command) return false;
        if (p.unclear == 0) {
            p.unclear = 1;
            p.until = System.currentTimeMillis() + 30_000;
            pending = p;
            answerNext = true;
            respond("call".equals(p.kind) ? "Non ho capito: dimmi sì o no." : "Non ho capito quale. Dimmi il nome, oppure no.");
            return true;
        }
        closeAfterSpeak = true;
        respond("Va bene, lascio stare.");
        return true;
    }

    /** "il primo", "la seconda", oppure il nome piu' simile tra quelli proposti; -1 se niente. */
    private static int pickOption(String t, java.util.List<String[]> options) {
        if (options.isEmpty() || t.isEmpty()) return -1;
        String[][] ord = {{"primo", "prima", "uno"}, {"secondo", "seconda", "due"}, {"terzo", "terza", "tre"}};
        for (int i = 0; i < ord.length && i < options.size(); i++)
            for (String w : ord[i]) if ((" " + t + " ").contains(" " + w + " ")) return i;
        int best = -1;
        double bestSc = 0.6;
        String q = t.replaceAll("^(chiama |metti |quella |quello |la |il |l |intendo |dico )+", "").trim();
        for (int i = 0; i < options.size(); i++) {
            String n = com.mg4.voice.nlu.Nlu.normalizeForMatch(options.get(i)[0]);
            double sc = com.mg4.voice.nlu.Nlu.similarity(q, n);
            for (String w : n.split(" ")) if (w.length() >= 3) sc = Math.max(sc, com.mg4.voice.nlu.Nlu.similarity(q, w) * 0.95);
            if (sc > bestSc) { bestSc = sc; best = i; }
        }
        return best;
    }

    /**
     * Riconoscimento libero o guidato dall'elenco comandi? Si usa il libero se l'interprete lo capisce,
     * altrimenti la versione guidata (se capita). Le correzioni dell'addestramento valgono per entrambi.
     */
    private String chooseText(String free) {
        if ("en".equals(com.mg4.voice.i18n.Tr.lang())) {
            // 1.0.0-beta.18 (issue #3): guidato anche in inglese (elenco CommandPhrasesEn)
            StringBuilder why = new StringBuilder();
            String t;
            try { t = com.mg4.voice.nlu.CommandPhrasesEn.choose(nlu, free, VoskStt.lastGrammar, why); }
            catch (Throwable e) { Diag.error("stt", "scelta del guidato inglese", e); return free; }
            if (why.length() > 0) Diag.event("stt", why + ": \"" + Privacy.utterance(t) + "\" (libero \"" + Privacy.utterance(free) + "\", guidato \"" + Privacy.utterance(VoskStt.lastGrammar) + "\")");
            return t;
        }
        if (com.mg4.voice.i18n.Tr.active()) return free;   // 1.0.0-beta.8: guidato solo in italiano (e inglese, sopra)
        // capita grazie alla memoria della conversazione ("adesso puoi chiudere"): vale il libero
        if (convCtx.fresh() && nlu.parse(free).kind == VoiceCommand.Kind.UNKNOWN) {
            com.mg4.voice.nlu.Nlu.Context probe = new com.mg4.voice.nlu.Nlu.Context();
            probe.target = convCtx.target; probe.pendingOp = convCtx.pendingOp; probe.ms = convCtx.ms; probe.fromQuestion = convCtx.fromQuestion;
            VoiceCommand c = nlu.parse(free, probe);
            if (c.kind != VoiceCommand.Kind.UNKNOWN) return free;
        }
        StringBuilder why = new StringBuilder();
        String t = com.mg4.voice.nlu.CommandPhrases.choose(nlu, free, VoskStt.lastGrammar, why);
        if (why.length() > 0) Diag.event("stt", why + ": \"" + Privacy.utterance(t) + "\" (libero \"" + Privacy.utterance(free) + "\", guidato \"" + Privacy.utterance(VoskStt.lastGrammar) + "\")");
        return t;
    }

    /** Interpreta ed esegue una frase (da voce, comando rapido o testo). */
    /** Dopo "Dimmi il numero" (contatto non in rubrica): fino a questo istante un numero detto a voce chiama. */
    private volatile long pendingNumberUntil;

    private void handle(final String heard) {
        // 1.0.0-beta.8: in francese e polacco la frase si riscrive nel comando italiano equivalente (LangRules)
        // 1.0.0-beta.22: in italiano le regole delle lingue non servono e non si caricano (vedi backgroundChecks)
        final boolean rules = Packs.needsLangRules(prefs.lang());
        String tx = heard;
        if (rules) {
            try { tx = com.mg4.voice.nlu.LangRules.toItalian(heard, prefs.lang()); }
            catch (Throwable e) { Diag.error("lingua", "regole della lingua non applicate", e); tx = heard; }
        }
        final String text = tx;
        if (rules && com.mg4.voice.nlu.LangRules.last != null) Diag.event("lingua", com.mg4.voice.nlu.LangRules.last);
        overlay.setState(SphereView.State.THINKING);
        final boolean follow = followUp && !dryRunNext;
        // 1.0.0-beta.11: "Ciao MG" detto dopo aver premuto il tasto non e' un comando (prima: "ciao <nome>" = chiamata)
        if (!dryRunNext && pending == null && (com.mg4.voice.nlu.Nlu.onlyWake(heard) || com.mg4.voice.nlu.Nlu.onlyWake(text))) {
            Diag.event("stt", "solo la parola di attivazione: chiedo il comando");
            answerNext = true;
            respond("Dimmi.");
            return;
        }
        // 1.0.0-beta.8: risposta a "Vuoi chiamare Alice?", "Quale?", "Intendi Radio Italia?"
        if (pending != null && !dryRunNext && handlePending(text)) return;
        final String spokenNum = com.mg4.voice.nlu.Nlu.spokenDigits(text);
        final boolean awaiting = pendingNumberUntil > System.currentTimeMillis();
        final boolean numberFollowUp = awaiting && spokenNum.length() >= 6 && spokenNum.length() <= 15;
        VoiceCommand parsed = numberFollowUp ? com.mg4.voice.nlu.Nlu.callNumber(spokenNum) : nlu.parse(text, convCtx);
        if (awaiting) {
            if (numberFollowUp) {
                pendingNumberUntil = 0;
                Diag.event("telefono", "numero detto a voce: \"" + text + "\" → " + spokenNum);
            } else if (parsed.kind == VoiceCommand.Kind.UNKNOWN && spokenNum.length() > 0) {
                // cifre poche o troppe: si chiede di nuovo, restando in attesa del numero
                Diag.event("telefono", "numero non valido: \"" + text + "\" → " + spokenNum);
                parsed = VoiceCommand.unknown("Non ho capito il numero. Ripetilo, cifra per cifra.");
                answerNext = true;
            } else if (parsed.kind != VoiceCommand.Kind.UNKNOWN) {
                pendingNumberUntil = 0;   // l'utente ha cambiato discorso
            }
        }
        // 1.0.0-beta.6: "spegni il clima e chiudi il finestrino" = due comandi, eseguiti uno dopo l'altro
        if (!awaiting && !dryRunNext) {
            java.util.List<String> pieces = new java.util.ArrayList<>();
            java.util.List<VoiceCommand> many = nlu.parseCompound(text, pieces);
            if (many != null) { runCompound(text, many, pieces); return; }
        }
        final VoiceCommand cmd = parsed;
        final boolean question = com.mg4.voice.nlu.Nlu.lastWasQuestion;
        if (cmd.kind != VoiceCommand.Kind.UNKNOWN) {
            String tg = com.mg4.voice.nlu.Nlu.contextOf(cmd);
            if (tg != null) { convCtx.target = tg; convCtx.ms = System.currentTimeMillis(); }
            convCtx.pendingOp = null;
            convCtx.fromQuestion = false;
        }
        // 1.0.0-beta.13: "Vuoi aprire o chiudere il finestrino?" → la risposta "apri" va al finestrino
        else if (question && com.mg4.voice.nlu.Nlu.questionTarget != null) {
            convCtx.target = com.mg4.voice.nlu.Nlu.questionTarget;
            convCtx.fromQuestion = true;
            convCtx.ms = System.currentTimeMillis();
        }
        String concept = com.mg4.voice.nlu.Nlu.lastConcept;
        Diag.event("nlu", "\"" + (cmd.kind == VoiceCommand.Kind.UNKNOWN ? Privacy.unknownUtterance(text, com.mg4.voice.i18n.Tr.lang()) : text) + "\" → "
                + (question ? "domanda di chiarimento" : describe(cmd))   // 1.0.0-beta.15: non conta come "non capito"
                + (concept != null ? " (capito come \"" + concept + "\")" : "")
                + (cmd.reply != null ? " · risposta \"" + cmd.reply + "\"" : ""));
        if (dryRunNext) {
            // prova voce: si mostra cosa farebbe, senza toccare l'auto
            dryRunNext = false;
            PhraseResult r = new PhraseResult();
            r.text = text; r.kind = cmd.kind; r.what = describe(cmd); r.reply = cmd.reply;
            r.ok = cmd.kind != VoiceCommand.Kind.UNKNOWN;
            lastResult = r;
            respond("Prova: " + (r.ok ? "ho capito" : "non ho capito") + ".");
            overlay.setReply("(prova, non eseguito) " + r.what);
            return;
        }
        if (cmd.kind == VoiceCommand.Kind.END) closeAfterSpeak = true;
        new Thread(() -> {
            PhraseResult r = new PhraseResult();
            r.text = text; r.kind = cmd.kind; r.what = describe(cmd);
            executeInto(cmd, r);
            lastResult = r;
            // 1.0.0-beta.8 (log SWI132: 54 "Non ho capito" in tre giorni per "pasta", "problema"...): nell'ascolto di
            // seguito una frase senza comando chiude in silenzio, senza "Non ho capito" e senza imparare niente
            boolean generic = cmd.kind == VoiceCommand.Kind.UNKNOWN && !question && (cmd.reply == null
                    || cmd.reply.matches("^Non ho capito[.,].*") || cmd.reply.startsWith("Era una frase lunga"));
            boolean noCommand = r.noCommand || generic || cmd.kind == VoiceCommand.Kind.SMALLTALK;
            if (follow && noCommand && pending == null) {
                Diag.event("sessione", "ascolto di seguito: \"" + text + "\" non è un comando, chiudo in silenzio");
                closeSession();
                return;
            }
            boolean unknown = generic || r.noCommand;
            if (unknown) {
                // dopo la parola di attivazione o il tasto: al massimo un "Non ho capito, puoi ripetere?", poi si chiude
                misses++;
                if (misses >= 2 || !conversing) {
                    Diag.event("sessione", "non capito per la seconda volta: chiudo");
                    lastUnknownText = null;
                    if (!conversing) { closeAfterSpeak = true; respond("Non ho capito."); return; }
                    main.post(() -> { overlay.setReply("Non ho capito."); overlay.setState(SphereView.State.IDLE); });
                    main.postDelayed(this::closeSession, 2500);
                    return;
                }
                answerNext = true;
                r.reply = "Non ho capito, puoi ripetere?";
            } else if (!question) misses = 0;
            autoLearn(text, cmd, r);
            respondResult(r);
        }, "esegui").start();
    }

    /** Risposta di un comando: a voce, oppure solo scritta (chiamata partita). */
    private void respondResult(PhraseResult r) {
        if (r.silent) {
            main.post(() -> {
                overlay.setReply(r.reply);
                overlay.setState(SphereView.State.IDLE);
                Diag.event("risposta", "\"" + r.reply + "\" (solo scritta: chiamata in corso)");
                main.postDelayed(this::closeSession, 1500);
            });
            return;
        }
        respond(r.reply);
    }

    /** Piu' comandi nella stessa frase: si eseguono in fila e si risponde con tutte le conferme. */
    private void runCompound(final String text, final java.util.List<VoiceCommand> many, final java.util.List<String> pieces) {
        StringBuilder d = new StringBuilder();
        for (int i = 0; i < many.size(); i++) d.append(i > 0 ? " + " : "").append('"').append(pieces.get(i)).append("\" → ").append(describe(many.get(i)));
        Diag.event("nlu", "comando doppio: " + d);
        misses = 0;
        new Thread(() -> {
            StringBuilder reply = new StringBuilder();
            PhraseResult last = null;
            for (int i = 0; i < many.size(); i++) {
                if (i > 0) try { Thread.sleep(600); } catch (InterruptedException ignored) {}
                PhraseResult r = new PhraseResult();
                r.text = pieces.get(i); r.kind = many.get(i).kind; r.what = describe(many.get(i));
                executeInto(many.get(i), r);
                if (r.reply != null && !r.reply.isEmpty()) reply.append(reply.length() > 0 ? " " : "").append(r.reply);
                last = r;
            }
            lastResult = last;
            respond(reply.length() > 0 ? reply.toString() : "Fatto.");
        }, "esegui").start();
    }

    /**
     * Impara da ogni sessione (0.7.0): se una frase non viene capita e subito dopo (entro 20 s, stessa sessione)
     * la ripeti e viene capita ed eseguita, la versione storpiata diventa una correzione della ripetizione.
     * Prudenze: la frase storpiata non deve essere gia' un comando, deve somigliare almeno un po' alla
     * ripetizione e non deve essere troppo lunga; "no, hai capito male" la fa dimenticare.
     */
    private void autoLearn(String text, VoiceCommand cmd, PhraseResult r) {
        if (!Training.autoLearn) return;
        long now = System.currentTimeMillis();
        if (cmd.kind == VoiceCommand.Kind.UNKNOWN) {
            String n = com.mg4.voice.nlu.Nlu.normalizeForMatch(text);
            int words = n.isEmpty() ? 0 : n.split(" ").length;
            if (words >= 1 && words <= 7 && n.length() >= 4) { lastUnknownText = text; lastUnknownMs = now; }
            else lastUnknownText = null;
            return;
        }
        boolean command = cmd.kind == VoiceCommand.Kind.ACTION || cmd.kind == VoiceCommand.Kind.QUERY
                || (cmd.kind == VoiceCommand.Kind.LOCAL && !"learn.undo".equals(cmd.op));
        String prev = lastUnknownText;
        lastUnknownText = null;
        if (!command || !r.ok || prev == null || now - lastUnknownMs > 20_000) return;
        double sim = com.mg4.voice.nlu.Nlu.similarity(com.mg4.voice.nlu.Nlu.normalizeForMatch(prev),
                com.mg4.voice.nlu.Nlu.normalizeForMatch(text));
        if (sim < 0.35) {
            Diag.event("impara", "non imparo: \"" + prev + "\" troppo diversa da \"" + text + "\" (" + String.format(java.util.Locale.ROOT, "%.2f", sim) + ")");
            return;
        }
        Training.addCorrection(this, prev, text);
        lastAutoLearned = prev;
        Diag.event("impara", "imparato in automatico: \"" + prev + "\" = \"" + text + "\" (somiglianza "
                + String.format(java.util.Locale.ROOT, "%.2f", sim) + ")");
    }

    private String readValue(Vr.Result r, VoiceCommand cmd) {
        Bundle b = r.data;
        Object v = b.get(cmd.queryKey);
        if (v == null) {
            // a volte il valore e' sotto una chiave diversa: prova la prima non vuota
            for (String k : b.keySet()) { Object x = b.get(k); if (x != null) { v = x; break; } }
        }
        if (v == null) return null;
        if (cmd.queryType == Float.class && v instanceof Integer) {
            // decimi di grado: 210 -> "21", 215 -> "21 e mezzo"
            int t = (Integer) v;
            int whole = t / 10, dec = Math.abs(t % 10);
            return dec == 0 ? String.valueOf(whole) : dec == 5 ? whole + " e mezzo" : whole + "," + dec;
        }
        return String.valueOf(v);
    }

    private String errorPhrase(int code, String fallback) {
        switch (code) {
            case 1:  return "In questo momento non è disponibile.";
            case 2:  return "È già così.";
            case 5:  return "La sorgente audio non è disponibile.";
            case 6:  return "L'app necessaria non e' installata.";
            case 12: return "La luminosità è in automatico e non si può regolare.";
            case 97: return "Non ci sono stazioni preferite.";
            case 129: return "Il numero non è valido.";
            case 131: return "Il telefono non è collegato.";
            case 160: return "È oltre la temperatura massima.";
            case 161: return "È sotto la temperatura minima.";
            case 51: case 52: case 53: return "Non ho trovato il brano.";
            case 128: case 130: return "Non ho trovato il contatto.";
            case 255: return "Questa funzione non e' disponibile sull'auto.";
            default: return fallback;
        }
    }

    private void respond(final String phrase) {
        main.post(() -> {
            overlay.setReply(phrase);
            String spoken = spokenForm(phrase);
            Diag.event("risposta", "\"" + phrase + "\"" + (spoken.equals(phrase) ? "" : " · detta \"" + spoken + "\"")
                    + (ttsItalian ? "" : " (solo testo, voce non pronta)"));
            if (ttsItalian) tts.speak(spoken);
            else { overlay.setState(SphereView.State.IDLE); main.postDelayed(this::afterReply, 1500); }
        });
    }

    /**
     * 1.0.0-beta.7: con le voci registrate (Sara, Nicola) il nome del contatto non si pronuncia (resta scritto sullo
     * schermo): cosi' tutta la frase ha la stessa voce, invece del nome detto dalla voce maschile di riserva.
     */
    private String spokenForm(String phrase) {
        if (phrase == null || "piper".equals(prefs.voice())) return phrase;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^Non trovo (.+) in rubrica\\. Dimmi il numero\\.$").matcher(phrase);
        if (m.find()) return "Non ho trovato il contatto in rubrica. Dimmi il numero.";
        // 1.0.0-beta.8: conferme e scelte delle chiamate, il nome resta scritto sullo schermo
        if (phrase.matches("^Vuoi chiamare (?!il numero).+\\?$")) return "Vuoi chiamare questo contatto?";
        if (phrase.matches("^Ho trovato .+\\. Quale\\?$")) return "Ho trovato più contatti simili. Quale?";
        if (phrase.matches("^Chiamo (?!il numero).+\\.$")) return "Chiamo.";
        return phrase;
    }

    // -------------------------------------------------- callback overlay

    @Override public void onQuickCommand(String label, String phrase) {
        Diag.event("rapido", label + " → \"" + phrase + "\"");
        if (stt != null) stt.cancel();
        followUp = false;
        overlay.cancelAutoClose();
        overlay.setHeard(com.mg4.voice.i18n.Tr.t(phrase));
        handle(phrase);
    }

    @Override public void onTextSubmitted(String text) {
        Diag.event("testo", "scritto \"" + text + "\"");
        overlay.setHeard(text);
        handle(text);
    }

    @Override public void onMicTapped() {
        if (stt != null) stt.cancel();
        if (tts != null) tts.stop();
        conversing = Training.conversation;
        followUp = false;
        closeAfterSpeak = false;
        startListening();
    }

    @Override public void onDismiss() { closeSession(); }

    // -------------------------------------------------- foreground

    private void startForegroundNotif() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CH_ID, "MG4 Voice",
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification.Builder nb = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CH_ID)
                : new Notification.Builder(this);
        Notification n = nb.setContentTitle(com.mg4.voice.i18n.Tr.t("MG4 Voice attivo"))
                .setContentText(com.mg4.voice.i18n.Tr.t("Premi il tasto vocale al volante per parlare"))
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build();
        startForeground(NOTIF_ID, n);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        instance = null;
        Diag.event("app", "servizio fermato");
        main.removeCallbacks(wakeWatch);
        main.removeCallbacks(updateCheck);
        wake.stop();
        kwsWake.stop();
        try { unregisterReceiver(keyReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
        if (stt != null) stt.shutdown();
        if (tts != null) tts.shutdown();
        if (focus != null) focus.abandon();
        try { com.mg4.voice.audio.Ducker.end(this, "servizio fermato"); } catch (Throwable ignored) {}
        com.mg4.voice.audio.Mic.busyListener = null;
        if (vr != null) vr.unbind();
        if (overlay != null) overlay.hide();
        super.onDestroy();
    }
}
