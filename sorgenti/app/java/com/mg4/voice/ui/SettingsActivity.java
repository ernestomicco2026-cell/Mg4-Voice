// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Diag;
import com.mg4.voice.svc.Prefs;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Impostazioni in stile vetro scuro, su due colonne:
 *  - sinistra: sfera, interruttori, pulsanti (prova, test funzioni, log) e stato dei motori;
 *  - destra: VERIFICA GUIDATA, la scaletta di prove cliccabili (una alla volta o tutte in fila) con l'esito
 *    di ciascuna. Gli esiti finiscono nel log.
 */
public final class SettingsActivity extends Activity implements GuidedCheck.Host {

    /** 1.0.0-beta.8: risorse e scritte nella lingua scelta per l'assistente (non quella del sistema). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    private static final int C_BG1 = 0xFF0B0E1A, C_BG2 = 0xFF1A1033, C_TXT = 0xFFFFFFFF, C_SUB = 0xA6FFFFFF,
            C_OK = 0xFF34D399, C_KO = 0xFFFF5470, C_RUN = 0xFF2BD9FE, C_SKIP = 0xFFB0B8C4;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    private Prefs prefs;
    private TextView status, summary, runAll;
    private LinearLayout stepList;
    private GuidedCheck check;
    private List<GuidedCheck.Step> steps;
    private List<Procedures.Procedure> procs;
    private int cur;
    private LinearLayout procBar;
    private volatile boolean running, cancel;
    private AlertDialog promptDialog;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        Immersive.apply(this);
        com.mg4.voice.svc.Training.load(this);
        prefs = new Prefs(this);
        if (prefs.consumeFirstRun()) prefs.setEnabled(true);   // attivo al primo avvio
        Diag.init(this);
        check = new GuidedCheck(this);
        procs = new Procedures(this, check.vr()).all(check.steps());
        steps = procs.get(0).steps;
        setContentView(buildUi());
        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta
        ensurePermissions();
        startAssistant();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        cancel = true;
        exec.shutdownNow();
        check.release();
        super.onDestroy();
    }

    // ================================================================== UI

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{C_BG1, 0xFF101634, C_BG2}));

        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        cols.setPadding(dp(20), dp(16), dp(20), dp(16));
        root.addView(cols, new FrameLayout.LayoutParams(-1, -1));

        // ---------------- colonna sinistra
        ScrollView ls = new ScrollView(this);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(0, 0, dp(10), 0);
        ls.addView(left);
        cols.addView(ls, new LinearLayout.LayoutParams(0, -1, 2f));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        SphereView orb = new SphereView(this);
        head.addView(orb, new LinearLayout.LayoutParams(dp(96), dp(96)));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setPadding(dp(10), 0, 0, 0);
        tt.addView(text("MG4 Voice · Modalità tecnica", 26, C_TXT, true));
        tt.addView(text("Assistente vocale in italiano · " + Diag.version(this), 13, C_SUB, false));
        head.addView(tt);
        left.addView(head);

        LinearLayout card = glassCard();
        card.addView(makeSwitch("Assistente attivo", "Usa il nostro assistente in italiano al posto dell'originale.",
                prefs.enabled(), on -> {
                    prefs.setEnabled(on);
                    if (on) startAssistant(); else stopAssistant();
                    applyPrefs();
                    refreshStatus();
                }));
        card.addView(divider());
        card.addView(makeSwitch("Blocca l'assistente originale",
                "Disattiva l'assistente originale: il tasto al volante apre il nostro e il microfono resta libero. Spegnilo per tornare all'originale (da fare anche PRIMA di disinstallare MG4 Voice).",
                prefs.suppressOriginal(), on -> {
                    prefs.setSuppressOriginal(on);
                    applyPrefs();
                    refreshStatus();
                }));
        card.addView(divider());
        card.addView(makeSwitch("Parola di attivazione \"Ehi MG\" / \"Hey MG\" / \"Ciao MG\"",
                "Ascolta in sottofondo solo queste frasi (offline). Si ferma da sola durante le telefonate.",
                prefs.wakeWord(), on -> { prefs.setWakeWord(on); refreshStatus(); }));
        card.addView(divider());
        card.addView(makeSwitch("«MG» da solo",
                "Anche «MG» detto da solo (con una pausa prima e dopo) apre l'assistente.",
                prefs.wakeSingleWord(), on -> { prefs.setWakeSingleWord(on); refreshStatus(); }));
        card.addView(divider());
        card.addView(makeSwitch("Pausa con Android Auto",
                "Con Android Auto attivo, «Ehi MG» si ferma e il tasto al volante apre il suo assistente.",
                prefs.pauseForProjection(), on -> { prefs.setPauseForProjection(on); refreshStatus(); }));
        card.addView(divider());
        card.addView(makeSwitch("Pausa con CarPlay e scatole AI",
                "Spenta: MG4 Voice funziona anche con una scatola CarPlay collegata. Accendila se usi un iPhone vero con CarPlay e Siri.",
                prefs.pauseForCarPlay(), on -> { prefs.setPauseForCarPlay(on); refreshStatus(); }));
        card.addView(divider());
        card.addView(makeSwitch("Guida a destra",
                "Spento (guida a sinistra): la sfera compare in alto a sinistra. Acceso: in alto a destra.",
                prefs.rightHandDrive(), on -> prefs.setRightHandDrive(on)));
        card.addView(divider());
        card.addView(makeSwitch("Conversazione",
                "Dopo la risposta continua ad ascoltare. Si chiude con \"grazie\" / \"basta\" o dopo 6 secondi di silenzio.",
                com.mg4.voice.svc.Training.conversation, on -> com.mg4.voice.svc.Training.setConversation(this, on)));
        card.addView(divider());
        card.addView(makeSwitch("Abbassa radio e musica mentre parlo",
                "Durante la conversazione abbassa il volume dell'auto (circa al 40%); a fine conversazione lo rimette com'era.",
                prefs.duckVolume(), on -> prefs.setDuckVolume(on)));
        card.addView(divider());
        if (com.mg4.voice.audio.KwsWake.available(this)) {
            card.addView(makeSwitch("\"Ehi MG\" con sherpa-onnx (in prova)",
                    "Metodo alternativo per la parola di attivazione. Spento = metodo normale. Provalo e confronta: i numeri sono nel log (wake.taratura).",
                    prefs.wakeKws(), on -> prefs.setWakeKws(on)));
            card.addView(divider());
        }
        card.addView(makeSwitch("Impara da ogni sessione",
                "Se non capisce e tu ripeti, si ricorda come ti ha sentito la prima volta. \"No, hai capito male\" lo fa dimenticare.",
                com.mg4.voice.svc.Training.autoLearn, on -> com.mg4.voice.svc.Training.setAutoLearn(this, on)));
        card.addView(divider());
        card.addView(makeSwitch("Contribuisci all'allenamento",
                "Invia in forma anonima allenamenti, brevi registrazioni dei comandi e log tecnici (senza numero di telaio). Aggiornamento automatico sempre attivo.",
                prefs.shareTraining(), on -> prefs.setShareTraining(on)));
        card.addView(divider());
        card.addView(makeSwitch("Salva le registrazioni dei comandi",
                "Audio di ogni comando (ultimi 60) nella cartella dei log e inviato con i log: serve a capire i problemi del microfono.",
                com.mg4.voice.svc.Training.recordings(this), on -> com.mg4.voice.svc.Training.setRecordings(this, on)));
        left.addView(card);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.VERTICAL);
        btns.setPadding(0, dp(6), 0, 0);
        btns.addView(pillButton("Prova l'assistente", 0x552BD9FE, v -> startSvcForce(
                new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_OPEN).putExtra("conv", true))));
        btns.addView(pillButton("Lingua e voce: " + com.mg4.voice.svc.Packs.voiceNameFor(prefs.lang()), 0x552BD9FE,
                v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "lang"))));
        btns.addView(pillButton("Configurazione iniziale", 0x552BD9FE, v -> startActivity(new Intent(this, SetupActivity.class))));
        btns.addView(pillButton("Aggiornamenti · " + com.mg4.voice.svc.Updater.currentVersion(this), 0x558E5CFF, v -> updateDialog()));
        btns.addView(pillButton("Elenco dei comandi", 0x552BD9FE,
                v -> startActivity(new Intent(this, CommandsActivity.class))));
        btns.addView(pillButton("Sinonimi", 0x552BD9FE, v -> synonymsDialog()));
        btns.addView(pillButton("Frasi imparate", 0x552BD9FE, v -> UserDialogs.learned(this)));
        btns.addView(pillButton("Test di tutte le funzioni auto", 0x558E5CFF,
                v -> startActivity(new Intent(this, DiagActivity.class))));
        btns.addView(pillButton("Salva e invia il log", 0x33FFFFFF, v -> exec.execute(() -> {
            Diag.Saved sv = Diag.saveLog(this);
            main.post(() -> toastDialog("Log salvato", sv.paths.isEmpty() ? "Nessuna memoria scrivibile."
                    : (sv.onUsb ? "Copiato anche su chiavetta USB.\n\n" : "") + String.join("\n", sv.paths)));
        })));
        btns.addView(pillButton("Permesso overlay", 0x22FFFFFF, v -> requestOverlay()));
        left.addView(btns);

        LinearLayout sc = glassCard();
        sc.addView(text("Stato", 15, C_TXT, true));
        status = text("", 12, C_SUB, false);
        status.setTypeface(Typeface.MONOSPACE);
        sc.addView(status);
        left.addView(sc);

        // ---------------- colonna destra: verifica guidata
        LinearLayout right = glassCard();
        right.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 3f);
        rlp.setMargins(dp(10), 0, 0, 0);
        cols.addView(right, rlp);

        LinearLayout rh = new LinearLayout(this);
        rh.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout rt = new LinearLayout(this);
        rt.setOrientation(LinearLayout.VERTICAL);
        rt.addView(text("Procedure di prova", 22, C_TXT, true));
        summary = text("Tocca una prova per eseguirla, oppure avviale tutte in fila.", 13, C_SUB, false);
        rt.addView(summary);
        rh.addView(rt, new LinearLayout.LayoutParams(0, -2, 1f));
        runAll = pillButton("Avvia tutte", 0x8834D399, v -> runAll());
        runAll.setLayoutParams(new LinearLayout.LayoutParams(dp(200), dp(52)));
        rh.addView(runAll);
        right.addView(rh);

        // selettore delle procedure
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        procBar = new LinearLayout(this);
        procBar.setPadding(0, dp(10), 0, dp(2));
        hs.addView(procBar);
        right.addView(hs);
        renderProcBar();

        ScrollView ss = new ScrollView(this);
        stepList = new LinearLayout(this);
        stepList.setOrientation(LinearLayout.VERTICAL);
        stepList.setPadding(0, dp(8), 0, 0);
        ss.addView(stepList);
        right.addView(ss, new LinearLayout.LayoutParams(-1, 0, 1f));
        renderSteps();
        return root;
    }

    private void renderProcBar() {
        procBar.removeAllViews();
        for (int i = 0; i < procs.size(); i++) {
            final int idx = i;
            TextView c = text(procs.get(i).name, 15, i == cur ? 0xFF0B0E1A : C_TXT, true);
            c.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(20));
            g.setColor(i == cur ? 0xFFB3F1FF : 0x1AFFFFFF);
            g.setStroke(1, 0x33FFFFFF);
            c.setBackground(g);
            c.setPadding(dp(16), 0, dp(16), 0);
            c.setOnClickListener(v -> {
                if (running) return;
                cur = idx;
                steps = procs.get(idx).steps;
                summary.setText(procs.get(idx).hint);
                renderProcBar();
                renderSteps();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
            lp.setMargins(0, 0, dp(8), 0);
            procBar.addView(c, lp);
        }
    }

    private void renderSteps() {
        stepList.removeAllViews();
        int ok = 0, ko = 0, done = 0;
        for (int i = 0; i < steps.size(); i++) {
            final GuidedCheck.Step st = steps.get(i);
            final int idx = i;
            if (st.status == GuidedCheck.Status.OK) ok++;
            if (st.status == GuidedCheck.Status.FAIL) ko++;
            if (st.status != GuidedCheck.Status.TODO && st.status != GuidedCheck.Status.RUNNING) done++;

            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(16));
            bg.setColor(st.status == GuidedCheck.Status.RUNNING ? 0x262BD9FE : 0x10FFFFFF);
            bg.setStroke(1, 0x1FFFFFFF);
            row.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(4), 0, dp(4));

            TextView num = text(String.valueOf(i + 1), 15, C_TXT, true);
            num.setGravity(Gravity.CENTER);
            GradientDrawable nb = new GradientDrawable();
            nb.setShape(GradientDrawable.OVAL);
            nb.setColor(0x26FFFFFF);
            num.setBackground(nb);
            row.addView(num, new LinearLayout.LayoutParams(dp(34), dp(34)));

            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            mid.setPadding(dp(12), 0, dp(8), 0);
            mid.addView(text(st.title, 16, C_TXT, true));
            mid.addView(text(st.detail.isEmpty() ? st.hint : st.detail, 12,
                    st.detail.isEmpty() ? C_SUB : 0xD9FFFFFF, false));
            row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView chip = text(chipText(st.status), 13, chipColor(st.status), true);
            chip.setGravity(Gravity.CENTER);
            GradientDrawable cb = new GradientDrawable();
            cb.setCornerRadius(dp(14));
            cb.setColor(SphereView.withA(chipColor(st.status), 0x2A));
            cb.setStroke(1, SphereView.withA(chipColor(st.status), 0x80));
            chip.setBackground(cb);
            chip.setPadding(dp(10), dp(4), dp(10), dp(4));
            row.addView(chip, new LinearLayout.LayoutParams(dp(110), -2));

            row.setOnClickListener(v -> { if (!running) runSteps(idx, idx); });
            stepList.addView(row, lp);
        }
        if (done > 0) summary.setText(done + " di " + steps.size() + " eseguite · " + ok + " ok · " + ko + " da sistemare");
    }

    private static String chipText(GuidedCheck.Status s) {
        switch (s) {
            case RUNNING: return "in corso…";
            case OK: return "OK";
            case FAIL: return "Errore";
            case SKIP: return "Saltata";
            default: return "da fare";
        }
    }

    private static int chipColor(GuidedCheck.Status s) {
        switch (s) {
            case RUNNING: return C_RUN;
            case OK: return C_OK;
            case FAIL: return C_KO;
            case SKIP: return C_SKIP;
            default: return 0xFF8A93A6;
        }
    }

    // ================================================================== esecuzione

    private void runAll() {
        if (running) { cancel = true; return; }
        for (GuidedCheck.Step s : steps) { s.status = GuidedCheck.Status.TODO; s.detail = ""; }
        renderSteps();
        runSteps(0, steps.size() - 1);
    }

    private void runSteps(final int from, final int to) {
        running = true;
        cancel = false;
        runAll.setText("Ferma");
        exec.execute(() -> {
            final List<GuidedCheck.Step> steps = this.steps;
            final String pname = procs.get(cur).name;
            Diag.event("verifica", "INIZIO procedura \"" + pname + "\" (" + (from == to ? "passo " + (from + 1) : "tutti i passi") + ")");
            com.mg4.voice.svc.TrainingLog.begin(pname);
            for (int i = from; i <= to && !cancel; i++) {
                final GuidedCheck.Step st = steps.get(i);
                st.status = GuidedCheck.Status.RUNNING;
                st.detail = "";
                main.post(this::renderSteps);
                try {
                    st.status = st.run.run(st, this);
                } catch (Throwable e) {
                    st.status = GuidedCheck.Status.FAIL;
                    st.detail = "eccezione: " + e;
                }
                Diag.event("verifica", (i + 1) + ". " + st.title + " → " + st.status + " · " + st.detail);
                com.mg4.voice.svc.TrainingLog.step(st.title, String.valueOf(st.status), st.detail);
                main.post(this::renderSteps);
            }
            int ok = 0, ko = 0;
            for (GuidedCheck.Step s : steps) { if (s.status == GuidedCheck.Status.OK) ok++; if (s.status == GuidedCheck.Status.FAIL) ko++; }
            Diag.event("verifica", "FINE procedura \"" + pname + "\": " + ok + " ok, " + ko + " errori" + (cancel ? " (interrotta)" : ""));
            com.mg4.voice.svc.TrainingLog.end(cancel);
            if (from != to) Diag.saveLog(this);
            running = false;
            main.post(() -> { runAll.setText("Avvia tutte"); renderSteps(); refreshStatus(); });
        });
    }

    // ---- GuidedCheck.Host

    @Override public Context ctx() { return this; }
    @Override public boolean cancelled() { return cancel; }
    @Override public void abort() { cancel = true; }

    @Override
    public Boolean ask(String title, String question) {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Boolean> res = new AtomicReference<>();
        main.post(() -> {
            AlertDialog d = new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(title).setMessage(question)
                    .setPositiveButton("Sì", (x, w) -> { res.set(true); done.countDown(); })
                    .setNegativeButton("No", (x, w) -> { res.set(false); done.countDown(); })
                    .setOnCancelListener(x -> done.countDown())
                    .create();
            d.show();
        });
        try { done.await(60, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return res.get();
    }

    @Override
    public void prompt(String title, String text) {
        main.post(() -> {
            if (promptDialog != null) promptDialog.dismiss();
            promptDialog = new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(title).setMessage(text).setCancelable(false)
                    .setNegativeButton("Annulla", (x, w) -> cancel = true).create();
            promptDialog.show();
        });
    }

    @Override
    public void hidePrompt() {
        main.post(() -> { if (promptDialog != null) { promptDialog.dismiss(); promptDialog = null; } });
    }

    // ================================================================== mattoncini grafici

    private LinearLayout glassCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x1FFFFFFF, 0x0DFFFFFF});
        g.setCornerRadius(dp(22));
        g.setStroke(1, 0x2EFFFFFF);
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, dp(4));
        c.setLayoutParams(lp);
        return c;
    }

    private static String voiceLabel(String id) {
        if ("piper".equals(id)) return "semplice";
        String n = id.substring(id.lastIndexOf('-') + 1);
        return n.isEmpty() ? id : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** Aggiornamenti: controlla l'ultima versione su GitHub e, se c'e', la installa (senza conferma). */
    private void updateDialog() { UserDialogs.update(this); }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0x1AFFFFFF);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
        return v;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    private TextView pillButton(String label, int tint, View.OnClickListener l) {
        TextView b = text(label, 16, C_TXT, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{tint, SphereView.withA(tint, ((tint >>> 24) & 0xFF) / 2)});
        g.setCornerRadius(dp(26));
        g.setStroke(1, 0x40FFFFFF);
        b.setBackground(g);
        b.setClickable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.setMargins(0, dp(6), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private interface OnToggle { void changed(boolean on); }

    private View makeSwitch(String title, String desc, boolean on, OnToggle cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(8));
        Switch sw = new Switch(this);
        sw.setText(title);
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(18);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, checked) -> cb.changed(checked));
        box.addView(sw);
        box.addView(text(desc, 13, C_SUB, false));
        return box;
    }

    /**
     * Sinonimi scelti da te: "quando dico X intendo Y". Si aggiungono qui o a voce ("quando dico freschino intendo
     * più freddo"); un tocco su una riga la toglie. Y deve essere un comando che l'assistente capisce gia'.
     */
    private void synonymsDialog() { UserDialogs.synonyms(this); }

    private void toastDialog(String title, String msg) {
        new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    // ================================================================== servizio e permessi

    private void ensurePermissions() {
        java.util.List<String> need = new java.util.ArrayList<>();
        for (String p : new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_CONTACTS})
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
        if (!canOverlay()) requestOverlay();
    }

    private boolean canOverlay() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    private void requestOverlay() {
        if (canOverlay()) { toastDialog("Overlay", "Permesso già concesso."); return; }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {}
    }

    private void startAssistant() { startSvc(new Intent(this, AssistantService.class)); }
    private void stopAssistant() { stopService(new Intent(this, AssistantService.class)); }

    private void applyPrefs() {
        startSvc(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_APPLY_PREFS));
    }

    private void startSvc(Intent i) {
        if (!prefs.enabled() && !AssistantService.ACTION_OPEN.equals(i.getAction())) return;
        startSvcForce(i);
    }

    private void startSvcForce(Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private final Runnable refresher = new Runnable() {
        @Override public void run() { if (!isFinishing()) refreshStatus(); }
    };

    private void refreshStatus() {
        boolean rec = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        StringBuilder sb = new StringBuilder();
        sb.append("• assistente: ").append(prefs.enabled() ? "attivo" : "spento")
          .append(AssistantService.running() ? " (in esecuzione)" : " (fermo)").append("\n");
        sb.append("• blocca originale: ").append(prefs.suppressOriginal() ? "sì" : "no")
          .append(AssistantService.focusOwned() ? " · focus nostro" : " · focus non nostro").append("\n");
        sb.append("• \"Ciao MG\": ").append(prefs.wakeWord() ? (AssistantService.wakeRunning() ? "in ascolto" : "attiva, in pausa") : "spenta").append("\n");
        sb.append("• microfono: ").append(rec ? "ok" : "mancante").append(" · overlay: ").append(canOverlay() ? "ok" : "mancante").append("\n");
        sb.append(AssistantService.engineStatus());
        if (status != null) {
            status.setText(sb.toString().trim());
            status.removeCallbacks(refresher);
            status.postDelayed(refresher, 2000);
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) { refreshStatus(); }

    @Override
    protected void onResume() { super.onResume(); refreshStatus(); }

    @Override
    protected void onPause() {
        if (status != null) status.removeCallbacks(refresher);
        super.onPause();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Immersive.apply(this);   // schermo intero come MG4 Launcher
    }
}
