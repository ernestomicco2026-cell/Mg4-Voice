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
    private boolean closeAfterSpeak;   // dopo questa risposta si chiude
    private int misses;                // frasi non capite di fila
    // impara da ogni sessione: ultima frase non capita e ultima correzione imparata in automatico
    private String lastUnknownText;
    private long lastUnknownMs;
    private String lastAutoLearned;
    /** Memoria della conversazione: ultima cosa comandata, azione in sospeso (0.8.1). */
    private final com.mg4.voice.nlu.Nlu.Context convCtx = new com.mg4.voice.nlu.Nlu.Context();
    private static final long FOLLOW_UP_SILENCE_MS = 6000;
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
    public static boolean ttsReady() { AssistantService s = instance; return s != null && s.ttsItalian; }
    public static String ttsName() { AssistantService s = instance; return s != null && s.tts != null ? s.tts.name() : "-"; }
    public static boolean sttReady() {
        AssistantService s = instance;
        if (s == null || s.stt == null) return false;
        if (s.stt instanceof VoskStt) return ((VoskStt) s.stt).isLoaded();
        return s.stt.isAvailable();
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
    public static void closeOverlay() { AssistantService s = instance; if (s != null) s.closeSession(); }

    // ---- parola di attivazione
    public static volatile long lastWakeMs;
    private static volatile long micHoldUntil;
    /** Libera il microfono per un po' (prove del microfono nella verifica guidata o nella diagnostica). */
    public static void holdMic(long ms) {
        micHoldUntil = System.currentTimeMillis() + ms;
        AssistantService s = instance;
        if (s != null) s.wake.stop();
    }
    /** Addestramento di "Ehi MG": ascolta con la grammatica data e restituisce il JSON del risultato. */
    public static String listenGrammar(String grammarJson, long ms) {
        AssistantService s = instance;
        if (s == null || !(s.stt instanceof VoskStt)) return "";
        return ((VoskStt) s.stt).listenGrammar(grammarJson, ms);
    }
    public static boolean wakeRunning() { AssistantService s = instance; return s != null && s.wake.isRunning(); }
    private final com.mg4.voice.audio.WakeWord wake = new com.mg4.voice.audio.WakeWord();
    private String wakeBlock = "";
    private volatile long sessionStartMs;

    /** Ogni 1,5 s: la parola di attivazione ascolta solo quando il microfono e' libero e non si telefona. */
    private final Runnable wakeWatch = new Runnable() {
        @Override public void run() {
            String block = wakeBlockReason();
            boolean want = block == null;
            if (want && !wake.isRunning()) {
                wake.start(((VoskStt) stt).model(), (phrase, tail) -> {
                    lastWakeMs = System.currentTimeMillis();
                    wake.stop();
                    pendingTail = tail;   // "Ciao MG accendi l'aria" detto di fila
                    sessionFromWakeNext = true;
                    openSession(true);
                });
            } else if (!want && wake.isRunning()) {
                wake.stop();
            }
            String b = block == null ? "" : block;
            if (!b.equals(wakeBlock)) { wakeBlock = b; Diag.put("wake.stato", b.isEmpty() ? "in ascolto" : "fermo: " + b); }
            main.postDelayed(this, 1500);
        }
    };

    private String wakeBlockReason() {
        if (!prefs.enabled()) return "assistente spento";
        if (!prefs.wakeWord()) return "disattivata nelle impostazioni";
        if (!(stt instanceof VoskStt) || ((VoskStt) stt).model() == null) return "modello non pronto";
        if (((VoskStt) stt).isListening()) return "ascolto comandi in corso";
        if (overlay != null && overlay.isShowing()) return "assistente aperto";
        // finestra tra apertura e avvio dell'ascolto: senza, la parola di attivazione ripartiva e rubava
        // il microfono al comando (log 20/10, AudioRecord start() -38)
        if (System.currentTimeMillis() - sessionStartMs < 4000) return "assistente in apertura";
        if (tts != null && tts.isSpeaking()) return "voce in corso";
        if (System.currentTimeMillis() < micHoldUntil) return "microfono riservato a una prova";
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
            Diag.event("tasto", "keycode=" + keycode + " down=" + down + " longpress=" + longp
                    + (keycode == VOICE_KEYCODE ? " (tasto vocale)" : ""));
            if (keycode != VOICE_KEYCODE) return;
            if (!down) lastVoiceKeyMs = System.currentTimeMillis();
            if (!down && !longp && !sessionOpen
                    && System.currentTimeMillis() - com.mg4.voice.audio.WakeWord.lastRejectMs < 8000)
                Training.nudgeWake(-0.03f, "\"Ehi MG\" scartato e subito dopo tasto al volante");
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

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Diag.init(this);
        Training.load(this);   // calibrazione, correzioni e varianti di attivazione imparate in auto
        com.mg4.voice.audio.Recordings.init(this);
        Training.attach(this);
        com.mg4.voice.car.Firmware.init(this);
        com.mg4.voice.audio.Mic.init(this);
        TrainingLog.init(this);
        Diag.put("firmware", com.mg4.voice.car.Firmware.version() + " · " + (com.mg4.voice.car.Firmware.hasVrService()
                ? "con assistente SAIC (SWI68/SWI133)" : "senza assistente SAIC (SWI69/SWI132)"));
        new LogUploader(this).start();
        prefs = new Prefs(this);
        nlu = new Nlu();
        vr = new Vr(this);
        if (com.mg4.voice.car.Firmware.hasVrService()) vr.bind();   // SWI69/SWI132: l'assistente SAIC non c'e'
        focus = new VoiceFocus(this, msg -> { lastFocusMsg = msg; Diag.event("focus", msg); });
        focus.connect();
        overlay = new OverlayController(this, this);

        initTts();
        initStt();
        car = com.mg4.voice.car.Car.get(this);   // sedili, volante, fendinebbia, radio (servizi del launcher)

        IntentFilter f = new IntentFilter(HARDKEY);
        registerReceiver(keyReceiver, f);
        IntentFilter fu = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        fu.addDataScheme("file");
        registerReceiver(usbReceiver, fu);

        main.postDelayed(wakeWatch, 3000);

        // lettura automatica di tutti i valori dell'auto, quando i servizi SAIC sono pronti
        main.postDelayed(this::snapshot, SNAPSHOT_DELAY_MS);

        startForegroundNotif();
        applyPrefs();

        // 1.0: configurazione iniziale, novita' dopo un aggiornamento, aggiornamento automatico
        main.postDelayed(this::firstRunOrNews, 5000);
        main.postDelayed(updateCheck, 120_000);
    }

    private static boolean setupShownThisRun;

    private void firstRunOrNews() {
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
            Updater.autoCheck(AssistantService.this, () -> !overlayShowing() && !speaking() && !Updater.busy());
            main.postDelayed(this, 6 * 3600_000L);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_OPEN.equals(a)) {
            boolean conv = intent.getBooleanExtra("conv", false);
            Diag.event("sessione", "aperta da " + (conv ? "app" : "impostazioni/diagnostica"));
            openSession(conv);
        }
        else if (ACTION_APPLY_PREFS.equals(a)) applyPrefs();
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
        if (PiperTts.isBundled(this)) {
            Diag.event("tts", "avvio voce Piper (sherpa-onnx)");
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
                ttsItalian = italianAvailable;
                Diag.put("motore.voce", tts.name() + (italianAvailable ? " (italiano ok)" : " (italiano ASSENTE)"));
            }
            @Override public void onSpeakStart() { overlay.setState(SphereView.State.SPEAKING); }
            @Override public void onSpeakDone() { main.post(() -> afterReply()); }
            @Override public void onError(String m) {
                lastTtsError = m;
                Diag.error("tts", m);
                if (piper) useSystemTts();   // ripiego sul TTS di sistema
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

    /** Applica l'interruttore: con l'assistente attivo richiede il focus vocale (blocca l'originale). */
    private void applyPrefs() {
        main.post(() -> {
            if (prefs.enabled() && prefs.suppressOriginal()) {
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
        sessionStartMs = System.currentTimeMillis();
        wake.stop();   // libera il microfono per l'ascolto del comando
        main.post(() -> {
            sessionOpen = true;
            conversing = conv && Training.conversation && !dryRunNext;
            sessionFromWake = sessionFromWakeNext;
            sessionFromWakeNext = false;
            followUp = false;
            closeAfterSpeak = false;
            misses = 0;
            lastUnknownText = null;
            lastAutoLearned = null;
            convCtx.clear();
            overlay.cancelAutoClose();
            overlay.show();
            overlay.setHeard("");
            overlay.setReply("");
            overlay.setHint(conversing ? "Parla pure · di' \"grazie\" o \"basta\" per chiudere" : null);
            startListening();
        });
    }

    /** Dopo la risposta: in conversazione si riascolta, altrimenti la scheda si chiude da sola. */
    private void afterReply() {
        if (!sessionOpen) return;
        if (closeAfterSpeak || !conversing) { overlay.autoCloseAfter(closeAfterSpeak ? 1200 : 2200); return; }
        overlay.cancelAutoClose();
        main.postDelayed(() -> {
            if (!sessionOpen) return;
            followUp = true;
            startListening();
        }, 350);
    }

    private void closeSession() {
        main.post(() -> {
            pendingTail = null;
            sessionOpen = false;
            conversing = false;
            followUp = false;
            if (stt != null) stt.cancel();
            if (tts != null) tts.stop();
            overlay.hide();
        });
    }

    private void startListening() {
        if (tts != null) tts.stop();
        if (stt != null && stt.isAvailable()) {
            final long t0 = System.currentTimeMillis();
            final boolean follow = followUp;
            Diag.event("stt", (follow ? "continuo ad ascoltare" : "ascolto") + " con " + stt.name());
            overlay.cancelAutoClose();
            overlay.setState(SphereView.State.LISTENING);
            overlay.setHeard(follow ? "Ti ascolto..." : "In ascolto...");
            SttEngine.Listener sl = new SttEngine.Listener() {
                @Override public void onReady() {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRms(float level) { overlay.setLevel(level); }
                @Override public void onPartial(String text) { overlay.setHeard(text); }
                @Override public void onFinal(String textIn) {
                    String text = chooseText(textIn);
                    Diag.event("stt", "capito \"" + text + "\" in " + (System.currentTimeMillis() - t0) + " ms");
                    lastHeard = text;
                    lastHeardMs = System.currentTimeMillis();
                    // calibrazione automatica solo nell'uso vero: nell'addestramento si parla piu' forte (log 23/10)
                    if (conversing) Training.observeSpeech(VoskStt.lastRawPeak);
                    overlay.setHeard(text);
                    handle(text);
                }
                @Override public void onError(String message) {
                    if (!follow && sessionFromWake) {
                        // aperto da "Ehi MG" e poi nessuno parla: probabile falso allarme
                        Training.nudgeWake(+0.02f, "attivato da \"Ehi MG\" ma nessuno ha parlato");
                    }
                    if (follow) {
                        // silenzio dopo una risposta: la conversazione e' finita, si chiude senza dire nulla
                        Diag.event("sessione", "fine conversazione (silenzio)");
                        closeSession();
                        return;
                    }
                    Diag.error("stt", message + " dopo " + (System.currentTimeMillis() - t0) + " ms");
                    overlay.setState(SphereView.State.IDLE);
                    overlay.setHeard("Tocca la sfera per parlare");
                    overlay.setReply(message);
                    overlay.autoCloseAfter(6000);
                }
                @Override public void onEnd() {}
            };
            short[] pre = pendingTail;
            pendingTail = null;
            if (stt instanceof VoskStt) ((VoskStt) stt).start(sl, follow ? FOLLOW_UP_SILENCE_MS : 7000, follow ? null : pre);
            else stt.start(sl);
        } else {
            // nessun riconoscitore: si usa l'input a mano nell'overlay
            overlay.setState(SphereView.State.IDLE);
            overlay.setHeard("Tocca un comando rapido");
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
        switch (cmd.kind) {
            case ACTION: case QUERY: {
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
                if (o.result != null && !o.result.success) { r.ok = false; r.reply = errorPhrase(o.result.errorCode, cmd.reply); }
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
                try {
                    if ((cmd.op.startsWith("seat") || cmd.op.startsWith("wheel")) && !com.mg4.voice.car.Firmware.seatsHeated()) {
                        r.ok = false; r.reply = "Su questa auto i sedili e il volante riscaldati non ci sono.";
                        break;
                    }
                    String res = car.run(cmd.op, cmd.arg);
                    if ("call.name".equals(cmd.op)) {
                        if (res == null || !res.startsWith("num:")) {
                            pendingNumberUntil = System.currentTimeMillis() + 60_000;
                            r.ok = false; r.reply = "Non trovo " + cmd.arg + " in rubrica. Dimmi il numero.";
                            break;
                        }
                        android.content.Intent i = Vr.action("phone.call.num");
                        i.putExtra(Vr.EXTRA + "phone_contacts_num", res.substring(4));
                        if (!com.mg4.voice.car.Firmware.hasVrService()) {
                            LocalActions.Result lr = LocalActions.run(this, i, cmd.reply);
                            r.detail = lr.detail; r.ok = lr.ok; r.reply = lr.reply;
                            break;
                        }
                        VrCall.Outcome o = VrCall.action(vr, i, "voce", 1500);
                        r.detail = o.describe();
                        r.ok = o.result == null || o.result.success;
                        r.reply = r.ok ? cmd.reply : errorPhrase(o.result.errorCode, cmd.reply);
                        break;
                    }
                    r.ok = true;
                    r.reply = res != null ? res : (cmd.reply != null ? cmd.reply : "Fatto.");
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

    /**
     * Riconoscimento libero o guidato dall'elenco comandi? Si usa il libero se l'interprete lo capisce,
     * altrimenti la versione guidata (se capita). Le correzioni dell'addestramento valgono per entrambi.
     */
    private String chooseText(String free) {
        // capita grazie alla memoria della conversazione ("adesso puoi chiudere"): vale il libero
        if (convCtx.fresh() && nlu.parse(free).kind == VoiceCommand.Kind.UNKNOWN) {
            com.mg4.voice.nlu.Nlu.Context probe = new com.mg4.voice.nlu.Nlu.Context();
            probe.target = convCtx.target; probe.pendingOp = convCtx.pendingOp; probe.ms = convCtx.ms;
            VoiceCommand c = nlu.parse(free, probe);
            if (c.kind != VoiceCommand.Kind.UNKNOWN) return free;
        }
        StringBuilder why = new StringBuilder();
        String t = com.mg4.voice.nlu.CommandPhrases.choose(nlu, free, VoskStt.lastGrammar, why);
        if (why.length() > 0) Diag.event("stt", why + ": \"" + t + "\" (libero \"" + free + "\", guidato \"" + VoskStt.lastGrammar + "\")");
        return t;
    }

    /** Interpreta ed esegue una frase (da voce, comando rapido o testo). */
    /** Dopo "Dimmi il numero" (contatto non in rubrica): fino a questo istante un numero detto a voce chiama. */
    private volatile long pendingNumberUntil;

    private void handle(final String text) {
        overlay.setState(SphereView.State.THINKING);
        final String spokenNum = com.mg4.voice.nlu.Nlu.spokenDigits(text);
        final boolean numberFollowUp = pendingNumberUntil > System.currentTimeMillis() && spokenNum.length() >= 6;
        pendingNumberUntil = 0;
        final VoiceCommand cmd = numberFollowUp ? com.mg4.voice.nlu.Nlu.callNumber(spokenNum) : nlu.parse(text, convCtx);
        final boolean question = com.mg4.voice.nlu.Nlu.lastWasQuestion;
        if (cmd.kind != VoiceCommand.Kind.UNKNOWN) {
            String tg = com.mg4.voice.nlu.Nlu.contextOf(cmd);
            if (tg != null) { convCtx.target = tg; convCtx.ms = System.currentTimeMillis(); }
            convCtx.pendingOp = null;
        }
        String concept = com.mg4.voice.nlu.Nlu.lastConcept;
        Diag.event("nlu", "\"" + text + "\" → " + describe(cmd)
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
        if (cmd.kind == VoiceCommand.Kind.UNKNOWN && !question) {
            misses++;
            if (misses >= 3 && conversing) closeAfterSpeak = true;   // tre volte di fila: meglio chiudere
        } else misses = 0;
        new Thread(() -> {
            PhraseResult r = new PhraseResult();
            r.text = text; r.kind = cmd.kind; r.what = describe(cmd);
            executeInto(cmd, r);
            lastResult = r;
            autoLearn(text, cmd, r);
            String reply = r.reply;
            if (cmd.kind == VoiceCommand.Kind.UNKNOWN && closeAfterSpeak) reply = "Non ho capito. Riprova quando vuoi.";
            respond(reply);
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
            Diag.event("risposta", "\"" + phrase + "\"" + (ttsItalian ? "" : " (solo testo, voce non pronta)"));
            if (ttsItalian) tts.speak(phrase);
            else { overlay.setState(SphereView.State.IDLE); main.postDelayed(this::afterReply, 1500); }
        });
    }

    // -------------------------------------------------- callback overlay

    @Override public void onQuickCommand(String label, String phrase) {
        Diag.event("rapido", label + " → \"" + phrase + "\"");
        if (stt != null) stt.cancel();
        followUp = false;
        overlay.cancelAutoClose();
        overlay.setHeard(phrase);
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
        Notification n = nb.setContentTitle("MG4 Voice attivo")
                .setContentText("Premi il tasto vocale al volante per parlare")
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
        try { unregisterReceiver(keyReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
        if (stt != null) stt.shutdown();
        if (tts != null) tts.shutdown();
        if (focus != null) focus.abandon();
        if (vr != null) vr.unbind();
        if (overlay != null) overlay.hide();
        super.onDestroy();
    }
}
