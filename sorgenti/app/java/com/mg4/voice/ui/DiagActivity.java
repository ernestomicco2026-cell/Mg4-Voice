// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mg4.voice.car.Car;
import com.mg4.voice.car.MediaApi;
import com.mg4.voice.car.MediaClient;
import com.mg4.voice.car.VehicleApi;
import com.mg4.voice.svc.Actions;
import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Diag;
import com.mg4.voice.svc.Vr;
import com.mg4.voice.svc.VrCall;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Diagnostica: prova di tutte le funzioni dell'auto esposte da VrSpeechService, prova di voce,
 * microfono e ascolto, test automatico reversibile e log in diretta (salvato anche su file e USB).
 */
public final class DiagActivity extends Activity {

    /** 1.0.0-beta.8: risorse e scritte nella lingua scelta per l'assistente (non quella del sistema). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    private static final int COLS = 5;
    private static final int C_BG = 0xFF101418, C_BTN = 0xFF2A3139, C_OK = 0xFF1E6B47,
            C_KO = 0xFF8A2C2C, C_WAIT = 0xFF6B5A1E, C_ACCENT = 0xFF3DDC97;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private Vr vr;

    private TextView logView, statusView;
    private ScrollView logScroll;
    private EditText numField, textField;
    private CheckBox allowMoves, allowCalls;
    private final List<String> lines = new ArrayList<>();
    private volatile boolean autoRunning;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        Immersive.apply(this);
        Diag.init(this);
        vr = new Vr(this);
        vr.bind();
        setContentView(buildUi());
        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta
        for (String l : Diag.recentEvents(150)) lines.add(l);
        renderLog();
        Diag.setListener(line -> main.post(() -> {
            lines.add(line);
            while (lines.size() > 250) lines.remove(0);
            renderLog();
        }));
        Diag.event("diag", "pagina Diagnostica aperta");
        List<String> need = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE})
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
        main.postDelayed(this::refreshStatus, 800);
    }

    @Override
    protected void onDestroy() {
        Diag.setListener(null);
        exec.shutdownNow();
        vr.unbind();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ UI

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(C_BG);

        // sinistra: comandi
        ScrollView left = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(12), dp(8), dp(16));
        left.addView(col);
        root.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3f));

        TextView title = text("MG4 Voice — Test funzioni auto e log", 20, C_ACCENT);
        col.addView(title);
        statusView = text("", 12, 0xFF8AB4F8);
        statusView.setTypeface(Typeface.MONOSPACE);
        col.addView(statusView);

        TextView warn = text("Esegui i test con l'auto ferma (in P). Ogni comando e il suo esito finiscono nel log.", 13, 0xFFE0B050);
        warn.setPadding(0, dp(6), 0, dp(6));
        col.addView(warn);

        LinearLayout tools = row();
        tools.addView(toolButton("Leggi tutti i valori", v -> readAll()));
        tools.addView(toolButton("Test automatico", v -> confirmAuto()));
        tools.addView(toolButton("Salva log (anche USB)", v -> saveLog()));
        col.addView(tools);
        LinearLayout tools2 = row();
        tools2.addView(toolButton("Prova voce", v -> speakTest()));
        tools2.addView(toolButton("Prova microfono", v -> micTest()));
        tools2.addView(toolButton("Prova ascolto", v -> listenTest()));
        tools2.addView(toolButton("Ricollega servizio", v -> rebind()));
        col.addView(tools2);

        numField = new EditText(this);
        numField.setHint("Numero per \"Chiama numero\"");
        numField.setInputType(InputType.TYPE_CLASS_PHONE);
        styleField(numField);
        col.addView(numField);
        textField = new EditText(this);
        textField.setHint("Brano / artista / contatto (per i test musica e \"Chiama nome\")");
        styleField(textField);
        col.addView(textField);

        allowMoves = new CheckBox(this);
        allowMoves.setText("Abilita comandi che muovono parti (finestrini, tetto, tendina, tergicristalli)");
        allowMoves.setTextColor(Color.WHITE);
        col.addView(allowMoves);
        allowCalls = new CheckBox(this);
        allowCalls.setText("Abilita comandi del telefono (fanno partire chiamate vere)");
        allowCalls.setTextColor(Color.WHITE);
        col.addView(allowCalls);

        // ---- comandi diretti ai servizi dell'auto (come il launcher), per cio' che VrSpeechService non fa
        TextView hc = text("Servizi auto diretti (come il launcher)", 17, C_ACCENT);
        hc.setPadding(0, dp(14), 0, dp(4));
        col.addView(hc);
        TextView hcd = text("Sedili, volante, fendinebbia, ricircolo e radio: VrSpeechService sul firmware SWI68 non li gestisce.", 12, 0xFF9AA4AD);
        col.addView(hcd);
        String[][] local = {
                {"Stato veicolo e media", "dump", null},
                {"Sedile guida (tocco)", "seat.left.press", null}, {"Sedile pass. (tocco)", "seat.right.press", null},
                {"Volante ON/OFF", "wheel.toggle", null}, {"Fendinebbia ant.", "fog.front.toggle", null},
                {"Retronebbia", "fog.rear.toggle", null}, {"Ricircolo ON/OFF", "recirc.toggle", null},
                {"Clima AUTO", "auto.toggle", null}, {"A/C ON/OFF", "ac.toggle", null},
                {"Sbrinamento ant.", "defrost.toggle", null}, {"Clima ON", "hvac.on", null},
                {"Clima OFF", "hvac.off", null}, {"Temp 21 (diretto)", "temp.21", null},
                {"Ventola 3 (diretto)", "fan.3", null}, {"FM 101.5 (diretto)", "radio.freq", "101500"},
                {"Stazione per nome", "radio.name", "{text}"}, {"Media play/pausa", "media.toggle", null},
                {"Media avanti", "media.next", null}, {"Media indietro", "media.prev", null},
                {"Cerca in rubrica", "call.lookup", "{text}"}};
        LinearLayout lr = null;
        for (int k = 0; k < local.length; k++) {
            if (k % COLS == 0) { lr = row(); col.addView(lr); }
            final String[] e = local[k];
            Button b = new Button(this);
            b.setText(e[0]);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setTextColor(Color.WHITE);
            b.setBackgroundColor(0xFF203A4A);
            b.setLayoutParams(cell());
            b.setOnClickListener(v -> runLocal(e[1], e[2], (Button) v));
            lr.addView(b);
        }
        for (int k = local.length; k % COLS != 0; k++) lr.addView(new View(this), cell());

        for (String cat : Actions.categories()) {
            TextView h = text(cat, 17, C_ACCENT);
            h.setPadding(0, dp(14), 0, dp(4));
            col.addView(h);
            LinearLayout r = null;
            int n = 0;
            for (final Actions.Item it : Actions.all()) {
                if (!it.category.equals(cat)) continue;
                if (n % COLS == 0) { r = row(); col.addView(r); }
                final Button b = actionButton(it);
                r.addView(b);
                n++;
            }
            // riempi l'ultima riga per tenere le colonne allineate
            while (n % COLS != 0) { View sp = new View(this); r.addView(sp, cell()); n++; }
        }

        // destra: log in diretta
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(8), dp(12), dp(12), dp(12));
        right.setBackgroundColor(0xFF0A0D10);
        right.addView(text("Log in diretta", 15, C_ACCENT));
        TextView where = text("File: " + Diag.logDir(this).getAbsolutePath(), 11, 0xFF7A8590);
        right.addView(where);
        logScroll = new ScrollView(this);
        logView = new TextView(this);
        logView.setTextColor(0xFFCFD8DC);
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logScroll.addView(logView);
        right.addView(logScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2f));
        return root;
    }

    private Button actionButton(final Actions.Item it) {
        final Button b = new Button(this);
        // niente icone: le azioni non gestite dal firmware sono in grigio; quelle che muovono parti
        // o chiamano hanno un bordo colorato
        String mark = "";
        b.setText(mark + it.label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
        bgd.setColor(it.firmwareHandles() ? C_BTN : 0xFF22262A);
        if (it.risk == Actions.MOVES) bgd.setStroke(3, 0xFFE0B050);
        else if (it.risk == Actions.CALL) bgd.setStroke(3, 0xFF5AA0FF);
        b.setBackground(bgd);
        if (!it.firmwareHandles()) b.setTextColor(0xFF8A939B);
        b.setLayoutParams(cell());
        b.setOnClickListener(v -> runItem(it, b));
        b.setOnLongClickListener(v -> { Diag.event("diag", "azione " + it.name + " (" + it.label + ")"); return true; });
        return b;
    }

    private void runItem(final Actions.Item it, final Button b) {
        if (it.risk == Actions.MOVES && !allowMoves.isChecked()) {
            Diag.event("diag", "bloccato " + it.name + ": spunta \"Abilita comandi che muovono parti\"");
            return;
        }
        if (it.risk == Actions.CALL && !allowCalls.isChecked()) {
            Diag.event("diag", "bloccato " + it.name + ": spunta \"Abilita comandi del telefono\"");
            return;
        }
        final String num = numField.getText().toString().trim();
        final String txt = textField.getText().toString().trim();
        b.setBackgroundColor(C_WAIT);
        exec.execute(() -> {
            Intent i = it.build(num, txt);
            VrCall.Outcome o = it.isRead() ? VrCall.sync(vr, i, "test") : VrCall.action(vr, i, "test", 3000);
            final int color = o.ok() ? C_OK : (o.result == null && o.error != null && o.error.startsWith("nessuna callback")) ? C_WAIT : C_KO;
            main.post(() -> { b.setBackgroundColor(color); refreshStatus(); });
        });
    }

    // ------------------------------------------------------------------ strumenti

    private void runLocal(final String op, final String argIn, final Button b) {
        String typed = "{text}".equals(argIn) ? textField.getText().toString().trim() : argIn;
        // campo vuoto: un esempio, invece di mandare un nome vuoto (log 21/10)
        if ("{text}".equals(argIn) && typed.isEmpty()) typed = "radio.name".equals(op) ? "Zeta" : "Mario";
        final String arg = typed;
        b.setBackgroundColor(C_WAIT);
        exec.execute(() -> {
            Car car = Car.get(this);
            VehicleApi v = car.vehicle;
            String res;
            try {
                switch (op) {
                    case "dump": res = dumpState(car); break;
                    case "seat.left.press": v.pressSeatLeft(); res = "tocco sedile guida (prima " + v.last().seatLeft + ")"; break;
                    case "seat.right.press": v.pressSeatRight(); res = "tocco sedile passeggero (prima " + v.last().seatRight + ")"; break;
                    case "wheel.toggle": v.toggleWheelHeat(); res = "volante (prima " + v.last().wheelHeat + ")"; break;
                    case "fog.front.toggle": v.toggleFrontFog(); res = "fendinebbia (prima " + v.last().frontFog + ")"; break;
                    case "fog.rear.toggle": v.toggleRearFog(); res = "retronebbia (prima " + v.last().rearFog + ")"; break;
                    case "recirc.toggle": v.toggleRecirc(); res = "ricircolo (prima " + v.last().loopMode + ")"; break;
                    case "auto.toggle": v.toggleAuto(); res = "AUTO (prima " + v.last().autoOn + ")"; break;
                    case "ac.toggle": v.toggleAc(); res = "A/C (prima " + v.last().acOn + ")"; break;
                    case "defrost.toggle": v.toggleFrontDefrost(); res = "sbrinamento (prima " + v.last().defrostOn + ")"; break;
                    case "hvac.on": v.setHvacPower(true); res = "clima acceso"; break;
                    case "hvac.off": v.setHvacPower(false); res = "clima spento"; break;
                    case "temp.21": v.setDriverTemp(21); res = "temperatura 21 (prima " + v.last().acTemp + ")"; break;
                    case "fan.3": v.setFanLevel(3); res = "ventola 3 (prima " + v.last().fanLevel + ")"; break;
                    case "call.lookup": res = "rubrica \"" + arg + "\" → " + car.run("call.name", arg); break;
                    default: res = car.run(op, arg); break;
                }
                Diag.event("diretto", op + " → " + res);
                sleep(2500);   // il client rilegge lo stato ogni 2 s: i nuovi valori finiscono nel log
                main.post(() -> b.setBackgroundColor(C_OK));
            } catch (Throwable e) {
                Diag.error("diretto", op, e);
                main.post(() -> b.setBackgroundColor(C_KO));
            }
        });
    }

    private static String dumpState(Car car) {
        VehicleApi.State s = car.vehicle.last();
        MediaApi.State m = car.media.last();
        StringBuilder sb = new StringBuilder();
        sb.append("collegato=").append(s.connected).append(" soc=").append(s.soc).append("% autonomia=").append(s.rangeKm)
          .append("km ricarica=").append(s.chargingStatus).append(" limite=").append(s.chargeLimit).append("%")
          .append(" | clima on=").append(s.hvacPower).append(" ac=").append(s.acOn).append(" auto=").append(s.autoOn)
          .append(" temp=").append(s.acTemp).append(" ventola=").append(s.fanLevel).append(" (").append(s.fanMin).append("-").append(s.fanMax).append(")")
          .append(" sbrin=").append(s.defrostOn).append(" ricircolo=").append(s.loopMode)
          .append(" | sedili sx/dx=").append(s.seatLeft).append("/").append(s.seatRight).append(" volante=").append(s.wheelHeat)
          .append(" | nebbia ant/post=").append(s.frontFog).append("/").append(s.rearFog)
          .append(" | est=").append(s.outsideTemp).append(" int=").append(s.insideTemp)
          .append(" gomme=").append(java.util.Arrays.toString(s.tireBar))
          .append(" || media sorgente=").append(MediaClient.sourceName(m.source)).append(" play=").append(m.playing)
          .append(" \"").append(m.title).append("\" ").append(m.radioFreq).append(m.radioUnit)
          .append(" preferite=").append(m.favorites.size()).append(" stazioni=").append(m.stations.size());
        StringBuilder names = new StringBuilder();
        for (MediaApi.Station st : m.favorites) names.append(st.label()).append(", ");
        if (names.length() > 0) sb.append(" [").append(names).append("]");
        return sb.toString();
    }

    private void readAll() {
        exec.execute(() -> {
            Diag.event("diag", "lettura di tutti i valori");
            int ok = 0, ko = 0;
            for (Actions.Item it : Actions.reads()) {
                VrCall.Outcome o = VrCall.sync(vr, it.build(null, null), "test");
                if (o.ok()) ok++; else ko++;
                if (o.error != null && o.error.contains("non collegato")) break;
            }
            Diag.event("diag", "letture: " + ok + " ok, " + ko + " fallite");
            main.post(this::refreshStatus);
        });
    }

    private void confirmAuto() {
        if (autoRunning) { Diag.event("diag", "test automatico già in corso"); return; }
        new com.mg4.voice.i18n.TrDialog(this)
                .setTitle("Test automatico")
                .setMessage("Con l'auto ferma prova una per una le funzioni reversibili (temperatura, ventola, "
                        + "volume, luminosità, muto, sedili, sbrinamento, clima) e le rimette com'erano. "
                        + "Non tocca finestrini, tetto, tergicristalli, radio, musica e telefono. "
                        + "Alla fine salva il log completo (anche su chiavetta USB, se inserita).")
                .setPositiveButton("Avvia", (d, w) -> runAuto())
                .setNegativeButton("Annulla", null)
                .show();
    }

    /** Coppie "fai / disfa", con le letture da controllare dopo ogni passo. */
    private static final String[][] PAIRS = {
            {"ac.temp.up", "ac.temp.down", "get.ac.cur.temp"},
            {"fan.up", "fan.down", "fan.level.get"},
            {"audio.volume.up", "audio.volume.down", "get.audio.volume.is.max"},
            {"screen.brightness.up", "screen.brightness.down", "get.screen.is.brightest"},
            {"audio.mute", "audio.mute.cancel", "get.audio.is.mute"},
            {"seat.main.heating.open", "seat.main.heating.close", null},
            {"seat.sub.heating.open", "seat.sub.heating.close", null},
            {"defrost.open", "defrost.close", null},
    };

    private void runAuto() {
        autoRunning = true;
        exec.execute(() -> {
            long t0 = System.currentTimeMillis();
            int ok = 0, ko = 0, silent = 0;
            Diag.event("autotest", "INIZIO test automatico");
            try {
                if (!VrCall.ensureBound(vr, 4000)) {
                    Diag.error("autotest", "VrSpeechService non collegato: test annullato");
                    return;
                }
                for (Actions.Item it : Actions.reads()) VrCall.sync(vr, it.build(null, null), "autotest-prima");

                // clima: lo accendo e spengo (o viceversa) per lasciarlo com'era
                VrCall.Outcome st = VrCall.sync(vr, Vr.action("get.ac.status"), "autotest");
                boolean acOn = looksOn(st);
                Diag.event("autotest", "clima inizialmente " + (acOn ? "ACCESO" : "spento"));
                String[][] steps = new String[PAIRS.length + 1][];
                System.arraycopy(PAIRS, 0, steps, 0, PAIRS.length);
                steps[PAIRS.length] = acOn ? new String[]{"ac.close", "ac.open", "get.ac.status"}
                        : new String[]{"ac.open", "ac.close", "get.ac.status"};

                for (String[] p : steps) {
                    for (int k = 0; k < 2; k++) {
                        Actions.Item it = Actions.find(p[k]);
                        Intent i = it != null ? it.build(null, null) : Vr.action(p[k]);
                        VrCall.Outcome o = VrCall.action(vr, i, "autotest", 3000);
                        if (o.ok()) ok++;
                        else if (o.result == null && o.error != null && o.error.startsWith("nessuna callback")) silent++;
                        else ko++;
                        sleep(2200);
                        if (p[2] != null) VrCall.sync(vr, Vr.action(p[2]), "autotest-verifica");
                    }
                }
                for (Actions.Item it : Actions.reads()) VrCall.sync(vr, it.build(null, null), "autotest-dopo");
            } catch (Throwable e) {
                Diag.error("autotest", "interrotto", e);
            } finally {
                Diag.event("autotest", "FINE: " + ok + " ok, " + ko + " falliti, " + silent
                        + " senza risposta, in " + (System.currentTimeMillis() - t0) / 1000 + " s");
                Diag.Saved sv = Diag.saveLog(this);
                Diag.event("autotest", sv.onUsb ? "log copiato anche su USB" : "log salvato (nessuna chiavetta trovata)");
                autoRunning = false;
                main.post(this::refreshStatus);
            }
        });
    }

    private static boolean looksOn(VrCall.Outcome o) {
        if (o == null || o.result == null || o.result.data == null) return false;
        for (String k : o.result.data.keySet()) {
            String v = String.valueOf(o.result.data.get(k)).toLowerCase();
            if (v.equals("1") || v.equals("true") || v.equals("on") || v.equals("open") || v.contains("open")) return true;
        }
        return false;
    }

    private void saveLog() {
        exec.execute(() -> {
            Diag.Saved sv = Diag.saveLog(this);
            main.post(() -> new com.mg4.voice.i18n.TrDialog(this)
                    .setTitle(sv.onUsb ? "Log salvato anche su USB" : "Log salvato")
                    .setMessage(sv.paths.isEmpty() ? "Nessuna memoria scrivibile trovata." : join(sv.paths))
                    .setPositiveButton("OK", null).show());
        });
    }

    private void speakTest() {
        String t = textField.getText().toString().trim();
        Intent i = new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_SPEAK);
        if (!t.isEmpty()) i.putExtra("text", t);
        startSvc(i);
    }

    private void listenTest() {
        startSvc(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_OPEN));
    }

    private void rebind() {
        exec.execute(() -> {
            vr.unbind();
            boolean ok = VrCall.ensureBound(vr, 4000);
            Diag.event("diag", "ricollegamento VrSpeechService: " + (ok ? "ok" : "fallito"));
            main.post(this::refreshStatus);
        });
    }

    /** Registra 3 s da ciascuna sorgente e annota livello medio e di picco. */
    private void micTest() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        AssistantService.holdMic(12000);   // libera il microfono dalla parola di attivazione
        exec.execute(() -> {
            sleep(400);
            int[] sources = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION};
            String[] names = {"VOICE_RECOGNITION", "MIC", "VOICE_COMMUNICATION"};
            Diag.event("mic", "prova microfono: parla per 3 secondi per ogni sorgente");
            for (int k = 0; k < sources.length; k++) {
                AudioRecord r = null;
                try {
                    int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    r = new AudioRecord(sources[k], 16000, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 6400));
                    if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                        Diag.error("mic", names[k] + ": non inizializzato");
                        continue;
                    }
                    r.startRecording();
                    if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                        Diag.error("mic", names[k] + ": non registra (microfono occupato?)");
                        continue;
                    }
                    short[] buf = new short[1600];
                    long end = System.currentTimeMillis() + 3000;
                    double sum = 0; long n = 0; int peak = 0; int zeroReads = 0;
                    while (System.currentTimeMillis() < end) {
                        int got = r.read(buf, 0, buf.length);
                        if (got <= 0) { zeroReads++; continue; }
                        for (int i = 0; i < got; i++) {
                            int a = Math.abs(buf[i]);
                            if (a > peak) peak = a;
                            sum += (double) buf[i] * buf[i];
                        }
                        n += got;
                    }
                    double rms = n > 0 ? Math.sqrt(sum / n) : 0;
                    String db = n > 0 ? String.format("%.1f", 20 * Math.log10(Math.max(rms, 1) / 32768.0)) : "-";
                    String verdict = n == 0 ? "NESSUN CAMPIONE" : peak < 50 ? "silenzio totale (mic muto?)" : "ok";
                    Diag.event("mic", names[k] + ": campioni=" + n + " rms=" + db + " dBFS picco=" + peak
                            + (zeroReads > 0 ? " letture vuote=" + zeroReads : "") + " → " + verdict);
                } catch (Throwable e) {
                    Diag.error("mic", names[k], e);
                } finally {
                    if (r != null) { try { r.stop(); } catch (Throwable ignored) {} r.release(); }
                }
            }
        });
    }

    // ------------------------------------------------------------------ util

    private void refreshStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("VrSpeechService: ").append(vr.isConnected() ? "collegato" : "NON collegato").append('\n');
        sb.append(AssistantService.engineStatus());
        statusView.setText(sb.toString().trim());
    }

    private void renderLog() {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        logView.setText(sb.toString());
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void startSvc(Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) sb.append(s).append('\n');
        return sb.toString();
    }

    private TextView text(String t, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private Button toolButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0xFF22303C);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private void styleField(EditText e) {
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0xFF6B7680);
        e.setTextSize(15);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Immersive.apply(this);   // schermo intero come MG4 Launcher
    }
}
