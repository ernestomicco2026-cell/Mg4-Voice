// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mg4.voice.R;
import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Diag;
import com.mg4.voice.svc.Packs;
import com.mg4.voice.svc.Prefs;
import com.mg4.voice.svc.TrainingLog;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Configurazione iniziale (1.0), stile Apple: una schermata alla volta, testo grande, un solo pulsante.
 *  Benvenuto → Lingua → Download lingua → Voce → Consenso → Microfono → "Ehi MG" → Allenamento veloce → Pronto.
 * Lingue e voci arrivano dal catalogo dei pacchetti (Packs). Microfono, "Ehi MG" e allenamento usano gli stessi
 * passi delle procedure di prova (Procedures), e finiscono negli allenamenti salvati (TrainingLog).
 * Si apre al primo avvio (e dopo l'aggiornamento dalla 0.9) finche' non e' completata; si puo' rifare dalle impostazioni.
 */
public final class SetupActivity extends Activity implements GuidedCheck.Host {

    /** 1.0.0-beta.8: risorse e scritte nella lingua scelta per l'assistente (non quella del sistema). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    private enum Page { WELCOME, LANG, DOWNLOAD, VOICE, SHARE, MIC, WAKE, TRAIN, READY }

    // 1.0.0-beta.23: colori del tema in uso (giorno o notte di Voice), ricalcolati da palette()
    private static int BG1, BG2, WHITE, SUB, DIM;

    private static void palette() {
        BG1 = VoiceTheme.c(0xFF05070F); BG2 = VoiceTheme.c(0xFF0E1230); WHITE = VoiceTheme.c(0xFFFFFFFF);
        SUB = VoiceTheme.c(0xB3FFFFFF); DIM = VoiceTheme.c(0x66FFFFFF);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private Prefs prefs;
    private Page page = Page.WELCOME;
    private Packs.Catalog catalog;
    private String lang, voice;

    private FrameLayout root;
    private LinearLayout content;   // colonna destra
    private LinearLayout dots;
    private SphereView sphere;
    private MediaPlayer player;
    private volatile boolean cancel, running;
    private GuidedCheck check;
    private Procedures procs;

    // ---------------------------------------------------------------- avvio

    public static boolean needed(Context c) { return !new Prefs(c).setupDone(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Immersive.apply(this);
        prefs = new Prefs(this);
        lang = prefs.setupDone() || getSharedPreferences("mg4voice", MODE_PRIVATE).contains("lang") ? prefs.lang() : Packs.defaultLang();
        voice = prefs.voice();
        VoiceTheme.observe(this);   // 1.0.0-beta.23
        palette();
        VoiceTheme.addListener(themeChanged);

        root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{BG1, BG2, BG1}));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        // sinistra: la sfera e i puntini dei passi
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER);
        sphere = new SphereView(this);
        left.addView(sphere, new LinearLayout.LayoutParams(dp(300), dp(300)));
        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = dp(24);
        left.addView(dots, dl);
        row.addView(left, new LinearLayout.LayoutParams(0, -1, 0.38f));

        // destra: il contenuto della pagina
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(24), dp(40), dp(80), dp(40));
        sc.addView(content, new ScrollView.LayoutParams(-1, -1));
        row.addView(sc, new LinearLayout.LayoutParams(0, -1, 0.62f));

        setContentView(root);

        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta
        ensureService();
        exec.execute(() -> {
            Packs.Catalog c = Packs.fetchCatalog(this);
            main.post(() -> { catalog = c; if (page == Page.LANG || page == Page.VOICE) show(page); });
        });
        only = getIntent().getStringExtra("only");
        // 1.0.0-beta.8: "voice" e "lang" = cambia lingua (la voce e' quella della lingua); "update" = scarica la
        // versione nuova del pacchetto della lingua (es. Serena al posto delle voci registrate)
        onlyVoice = "voice".equals(only) || "lang".equals(only) || "update".equals(only);
        String startPage = getIntent().getStringExtra("page");
        show(startPage != null ? Page.valueOf(startPage) : "update".equals(only) ? Page.DOWNLOAD
                : onlyVoice ? Page.LANG : only != null ? Page.TRAIN : Page.WELCOME);
    }

    /** Aperta dalle impostazioni solo per cambiare voce: dopo la scelta si chiude. */
    private boolean onlyVoice;
    /** Aperta dalla schermata principale per un solo allenamento: "quick", "natural", "essential", "full". */
    private String only;

    @Override
    protected void onResume() {
        super.onResume();
        Immersive.apply(this);
    }

    // 1.0.0-beta.23: tema cambiato: fondo, puntini e pagina nei colori nuovi, sul posto. Durante uno scaricamento o un
    // allenamento la pagina non si ricostruisce (si perderebbe il lavoro): cambia il fondo, la pagina alla prossima.
    private final Runnable themeChanged = () -> {
        if (isFinishing()) return;
        palette();
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{BG1, BG2, BG1}));
        renderDots();
        if (!running) { content.removeAllViews(); build(page); }
    };

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        VoiceTheme.onConfigurationChanged(this);
    }

    @Override
    protected void onDestroy() {
        VoiceTheme.removeListener(themeChanged);
        cancel = true;
        stopPreview();
        if (check != null) check.release();
        exec.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (running) { cancel = true; return; }
        Page[] all = Page.values();
        if (page.ordinal() > 0) show(all[page.ordinal() - 1] == Page.DOWNLOAD ? Page.LANG : all[page.ordinal() - 1]);
        else super.onBackPressed();
    }

    // ---------------------------------------------------------------- pagine

    private void show(Page p) {
        page = p;
        cancel = false;
        stopPreview();
        renderDots();
        sphere.setState(p == Page.MIC || p == Page.WAKE || p == Page.TRAIN ? SphereView.State.LISTENING : SphereView.State.IDLE);
        content.animate().alpha(0f).translationX(dp(30)).setDuration(160).withEndAction(() -> {
            content.removeAllViews();
            build(p);
            content.setTranslationX(-dp(30));
            content.animate().alpha(1f).translationX(0).setDuration(320).setInterpolator(new DecelerateInterpolator()).start();
        }).start();
    }

    private void build(Page p) {
        switch (p) {
            case WELCOME:
                title(R.string.s_welcome_title, 64);
                sub(getString(R.string.s_welcome_sub));
                primary(getString(R.string.s_start), v -> show(Page.LANG));
                break;
            case LANG: buildLang(); break;
            case DOWNLOAD: buildDownload(); break;
            case VOICE: buildVoice(); break;
            case SHARE:
                title(R.string.s_share_title, 44);
                sub(getString(R.string.s_share_sub));
                LinearLayout two = hbox();
                two.addView(pill(getString(R.string.s_share_yes), true, v -> { prefs.setShareTraining(true); show(Page.MIC); }));
                two.addView(pill(getString(R.string.s_share_no), false, v -> { prefs.setShareTraining(false); show(Page.MIC); }));
                content.addView(two);
                break;
            case MIC:
                runPage(R.string.s_mic_title, getString(R.string.s_mic_sub) + "\n" + getString(R.string.s_parked), () -> {
                    List<GuidedCheck.Step> l = new ArrayList<>();
                    l.add(procs().noiseStep());
                    l.add(procs().voiceLevelStep());
                    return l;
                }, Page.WAKE, true);
                break;
            case WAKE:
                runPage(R.string.s_wake_title, getString(R.string.s_wake_sub), () -> {
                    List<GuidedCheck.Step> l = new ArrayList<>();
                    l.add(procs().wakeQuick());
                    return l;
                }, Page.TRAIN, false);
                break;
            case TRAIN:
                if ("natural".equals(only))
                    runPage(R.string.tr_nat_title, getString(R.string.tr_nat_sub), () -> procs().frasiNaturali().steps, Page.READY, true);
                else if ("essential".equals(only))
                    runPage(R.string.tr_ess_title, getString(R.string.tr_ess_sub) + "\n" + getString(R.string.s_parked),
                            () -> procs().essenziale().steps, Page.READY, true);
                else if ("full".equals(only))
                    runPage(R.string.tr_full_title, getString(R.string.tr_full_sub), () -> procs().addestramentoComandi().steps, Page.READY, true);
                else
                    runPage(R.string.s_train_title, getString(R.string.s_train_sub), () -> procs().quickTraining(), Page.READY, "quick".equals(only));
                break;
            case READY:
                if (onlyVoice) { restartService(); finish(); return; }
                if (only != null) {   // fine di un allenamento aperto dalla schermata principale
                    title(R.string.s_ready_title, 56);
                    if (lastSummary != null) sub(lastSummary);
                    primary(getString(R.string.s_done), v -> finish());
                    return;
                }
                title(R.string.s_ready_title, 56);
                sub(getString(R.string.s_ready_sub));
                primary(getString(R.string.s_done), v -> finishSetup());
                break;
        }
    }

    // ---- lingua

    private void buildLang() {
        title(R.string.s_lang_title, 44);
        sub(getString(R.string.s_lang_sub));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        // 1.0.0-beta.8: prima le lingue disponibili, poi quelle "presto disponibile"
        List<String[]> order = new ArrayList<>();
        for (String[] l : Packs.LANGS) if (available(l[0])) order.add(l);
        for (String[] l : Packs.LANGS) if (!available(l[0])) order.add(l);
        for (String[] l : order) {
            final String code = l[0];
            boolean avail = available(code);
            // 1.0.0-beta.15: pacchetto segnato "beta" nel catalogo (inglese)
            Packs.Pack lp0 = catalog == null ? null : catalog.langPack(code);
            String tag = lp0 != null && "beta".equals(lp0.note) ? "  ·  beta" : "";
            TextView t = text(l[1] + (avail ? tag : "  ·  " + getString(R.string.s_lang_soon)), 24, avail ? WHITE : DIM, code.equals(lang));
            t.setPadding(dp(24), dp(14), dp(24), dp(14));
            t.setBackground(code.equals(lang) && avail ? glass(VoiceTheme.c(0x40FFFFFF), VoiceTheme.c(0x80FFFFFF)) : glass(VoiceTheme.c(0x10FFFFFF), VoiceTheme.c(0x20FFFFFF)));
            if (avail) t.setOnClickListener(v -> { lang = code; show(Page.LANG); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            list.addView(t, lp);
        }
        content.addView(list);
        if (catalog == null && !available(lang)) {
            String why = Packs.lastError == null ? "" : Packs.lastError;
            // 404 = il file non c'e' sul repository (non e' un problema di rete)
            sub(getString(why.contains("HTTP 404") ? R.string.s_cat_missing : R.string.s_dl_offline));
        }
        primary(getString(R.string.s_continue_), v -> {
            if (!available(lang)) return;
            boolean changed = !lang.equals(prefs.lang());
            prefs.setLang(lang);
            if (changed) {
                // 1.0.0-beta.8: scritte e risposte nella nuova lingua
                com.mg4.voice.i18n.Tr.init(this);
                Diag.event("configurazione", "lingua cambiata: " + lang);
            }
            if (langReady(lang)) {
                if (changed) restartService();
                if (onlyVoice) { finish(); return; }   // solo cambio di lingua dalle impostazioni
                if (changed) { recreateOn(Page.SHARE); return; }
                show(Page.SHARE);
            } else show(Page.DOWNLOAD);
        });
    }

    /** Lingua scegliibile: c'e' nel catalogo, oppure e' gia' installata (o nell'APK di sviluppo). */
    private boolean available(String code) {
        if (langReady(code)) return true;
        return catalog != null && catalog.langPack(code) != null;
    }

    private boolean langReady(String code) {
        boolean inst = Packs.installed(this, "lang-" + code) || ("it".equals(code) && com.mg4.voice.audio.VoskStt.isBundled(this));
        // 1.0.0-beta.8: anche aggiornato all'ultima versione del catalogo (lang-it v3 = voce Serena)
        Packs.Pack p = catalog == null ? null : catalog.langPack(code);
        if (inst && p != null && Packs.installed(this, "lang-" + code) && !p.version.equals(Packs.installedVersion(this, "lang-" + code))) return false;
        return inst;
    }

    /** Dopo il cambio di lingua: la schermata si ricrea con le scritte nuove e riparte dalla pagina indicata. */
    private void recreateOn(Page p) {
        startActivity(new Intent(this, SetupActivity.class).putExtra("page", p.name()));
        finish();
    }

    // ---- download della lingua

    private void buildDownload() {
        final Packs.Pack p = catalog == null ? null : catalog.langPack(lang);
        title(R.string.s_dl_title, 44);
        if (p == null) {
            sub(getString(R.string.s_dl_offline));
            primary(getString(R.string.s_retry), v -> refetchThen(Page.DOWNLOAD));
            return;
        }
        sub(getString(R.string.s_dl_sub, langName(lang), (int) (p.size / (1024 * 1024))));
        download(p, onlyVoice ? Page.READY : Page.SHARE);
    }

    /** Scarica un pacchetto mostrando l'avanzamento; alla fine va alla pagina next. */
    private void download(final Packs.Pack p, final Page next) {
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(WHITE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(10));
        lp.topMargin = dp(24);
        content.addView(bar, lp);
        final TextView pct = text("0%", 22, SUB, false);
        content.addView(pct);
        long needMb = p.size * 3 / (1024 * 1024) + 50;
        if (Packs.freeMb(this) < needMb) { pct.setText(getString(R.string.s_dl_space, (int) needMb)); return; }
        running = true;
        exec.execute(() -> {
            try {
                Packs.install(this, p, (percent, what) -> main.post(() -> { bar.setProgress(percent); pct.setText(percent + "%"); }));
                running = false;
                main.post(() -> {
                    restartService();
                    // 1.0.0-beta.8: lingua appena scaricata e diversa da quella delle scritte: si ricrea la schermata
                    String shown = getResources().getConfiguration().getLocales().get(0).getLanguage();
                    if (!onlyVoice && !lang.startsWith(shown)) recreateOn(next); else show(next);
                });
            } catch (Exception e) {
                running = false;
                Diag.error("configurazione", "download " + p.id + ": " + e);
                main.post(() -> {
                    pct.setText(getString(R.string.s_dl_error, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                    primary(getString(R.string.s_retry), v -> show(page));
                });
            }
        });
    }

    // ---- voce

    private void buildVoice() {
        title(R.string.s_voice_title, 44);
        sub(getString(R.string.s_voice_sub));
        List<Packs.Pack> voices = catalog == null ? new ArrayList<>() : catalog.voices(lang);
        if (!voice.startsWith("voice-" + lang + "-") && !"piper".equals(voice))
            voice = voices.isEmpty() ? "piper" : voices.get(0).id;
        for (final Packs.Pack v : voices) content.addView(voiceRow(v.id, v.name, genderLabel(v.gender) + " · " + v.size / (1024 * 1024) + " MB", v.preview));
        // gia' installate ma non nel catalogo (senza rete)
        if (voices.isEmpty() && Packs.voiceDir(this, voice) != null) content.addView(voiceRow(voice, nameOf(voice), "", ""));
        content.addView(voiceRow("piper", getString(R.string.s_voice_basic), getString(R.string.s_voice_basic_desc), ""));
        primary(getString(R.string.s_continue_), x -> {
            prefs.setVoice(voice);
            Packs.Pack p = catalog == null ? null : catalog.find(voice);
            if (p != null && !p.version.equals(Packs.installedVersion(this, voice))) {
                content.removeViews(2, content.getChildCount() - 2);
                download(p, onlyVoice ? Page.READY : Page.SHARE);
            } else {
                AssistantService.applyVoice(voice, true);
                if (onlyVoice) finish(); else show(Page.SHARE);
            }
        });
    }

    private View voiceRow(final String id, String name, String desc, final String preview) {
        LinearLayout r = hbox();
        r.setPadding(dp(24), dp(12), dp(16), dp(12));
        r.setGravity(Gravity.CENTER_VERTICAL);
        boolean sel = id.equals(voice);
        r.setBackground(sel ? glass(VoiceTheme.c(0x40FFFFFF), VoiceTheme.c(0x80FFFFFF)) : glass(VoiceTheme.c(0x10FFFFFF), VoiceTheme.c(0x20FFFFFF)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(name, 26, WHITE, true));
        if (!desc.isEmpty()) col.addView(text(desc, 18, SUB, false));
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!preview.isEmpty()) {
            TextView play = text("▶", 28, WHITE, true);
            play.setGravity(Gravity.CENTER);
            play.setBackground(glass(VoiceTheme.c(0x30FFFFFF), VoiceTheme.c(0x60FFFFFF)));
            play.setOnClickListener(v -> preview(preview));
            r.addView(play, new LinearLayout.LayoutParams(dp(64), dp(64)));
        }
        r.setOnClickListener(v -> { voice = id; show(Page.VOICE); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        r.setLayoutParams(lp);
        return r;
    }

    private void preview(String url) {
        stopPreview();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(url);
            player.setOnPreparedListener(MediaPlayer::start);
            player.setOnErrorListener((m, w, e) -> { Diag.error("configurazione", "anteprima voce " + w + "/" + e); return true; });
            player.prepareAsync();
            sphere.setState(SphereView.State.SPEAKING);
            player.setOnCompletionListener(m -> sphere.setState(SphereView.State.IDLE));
        } catch (Exception e) {
            Diag.error("configurazione", "anteprima voce: " + e);
        }
    }

    private void stopPreview() {
        if (player != null) { try { player.release(); } catch (Exception ignored) {} player = null; }
    }

    // ---- microfono, "Ehi MG", allenamento: passi delle procedure

    private interface StepList { List<GuidedCheck.Step> get(); }

    private volatile String lastSummary;
    private TextView promptView;
    private TextView counter;

    private void runPage(int titleRes, String subText, final StepList steps, final Page next, final boolean beginLog) {
        title(titleRes, 44);
        sub(subText);
        counter = text("", 20, SUB, false);
        content.addView(counter);
        promptView = text("", 40, WHITE, true);
        promptView.setPadding(0, dp(18), 0, dp(18));
        content.addView(promptView);
        LinearLayout two = hbox();
        final TextView go = pill(getString(R.string.s_go), true, null);
        two.addView(go);
        two.addView(pill(getString(R.string.s_skip), false, v -> {
            cancel = true;
            CountDownLatch q = askLatch;   // 1.0.0-beta.18: una domanda aperta non blocca l'uscita
            if (q != null) q.countDown();
            if (!running) show(next);
        }));
        content.addView(two);
        go.setOnClickListener(v -> {
            if (running) return;
            go.setVisibility(View.GONE);
            running = true;
            cancel = false;
            exec.execute(() -> {
                ensureService();
                // 1.0.0-beta.14 (issue #1: "la schermata resta senza frase"): mentre si prepara il riconoscimento la
                // schermata lo dice; se non e' pronto, o non ci sono frasi, si spiega perche' e non si parte
                prompt(null, com.mg4.voice.i18n.Tr.t("Preparo il riconoscimento vocale…"));
                GuidedCheck.waitForQuiet(AssistantService::trainingReady, 20000);
                List<GuidedCheck.Step> l = steps.get();
                String stop = Procedures.cannotStart(AssistantService.trainingReady(), AssistantService.sttName(), l.size());
                if (stop != null) {
                    Diag.event("allenamento", "\"" + getString(titleRes) + "\" non parte: " + stop);
                    running = false;
                    main.post(() -> {
                        if (promptView != null) promptView.setText(com.mg4.voice.i18n.Tr.t(Procedures.cannotStartText(stop)));
                        go.setVisibility(View.VISIBLE);
                    });
                    return;
                }
                if (beginLog || !TrainingLog.active()) TrainingLog.begin(only == null ? "Configurazione iniziale" : getString(titleRes));
                for (int i = 0; i < l.size() && !cancel; i++) {
                    final int n = i + 1, tot = l.size();
                    GuidedCheck.Step st = l.get(i);
                    main.post(() -> counter.setText(tot > 1 ? getString(R.string.s_progress, n, tot) : ""));
                    try { st.status = st.run.run(st, this); }
                    catch (Throwable e) { st.status = GuidedCheck.Status.FAIL; st.detail = "eccezione: " + e; }
                    Diag.event("configurazione", st.title + " → " + st.status + " · " + st.detail);
                    TrainingLog.step(st.title, String.valueOf(st.status), st.detail);
                }
                if (next == Page.READY) TrainingLog.end(cancel);
                // riepilogo: passi riusciti (la Prova essenziale scrive la percentuale nell'ultimo passo)
                int okN = 0;
                for (GuidedCheck.Step st : l) if (st.status == GuidedCheck.Status.OK) okN++;
                GuidedCheck.Step lastStep = l.isEmpty() ? null : l.get(l.size() - 1);
                lastSummary = "essential".equals(only) && lastStep != null ? lastStep.detail : okN + " / " + l.size() + " ✓";
                // 1.0.0-beta.14: fermato per il microfono occupato: alla fine resta scritto cosa fare
                if (procs().micBlockedRecently()) lastSummary = com.mg4.voice.i18n.Tr.t(Procedures.MIC_BUSY_TEXT);
                running = false;
                main.post(() -> show(next));
            });
        });
    }

    private Procedures procs() {
        if (procs == null) {
            check = new GuidedCheck(this);
            procs = new Procedures(this, check.vr());
        }
        return procs;
    }

    // ---- fine

    private void finishSetup() {
        prefs.setSetupDone(true);
        prefs.setEnabled(true);
        Diag.event("configurazione", "completata · lingua " + prefs.lang() + " · voce " + prefs.voice()
                + " · invio allenamenti " + (prefs.shareTraining() ? "sì" : "no"));
        startService(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_APPLY_PREFS));
        finish();
    }

    // ---------------------------------------------------------------- GuidedCheck.Host

    @Override public Context ctx() { return this; }
    @Override public boolean cancelled() { return cancel; }
    @Override public void abort() { cancel = true; }

    @Override
    public void prompt(String title, String text) {
        main.post(() -> { if (promptView != null) { promptView.setText(text); sphere.setState(SphereView.State.LISTENING); } });
    }

    @Override
    public void hidePrompt() {
        main.post(() -> { if (promptView != null) { promptView.setText("…"); sphere.setState(SphereView.State.THINKING); } });
    }

    @Override
    public Boolean ask(String title, String question) {
        final CountDownLatch done = new CountDownLatch(1);
        askLatch = done;
        final AtomicReference<Boolean> res = new AtomicReference<>();
        main.post(() -> {
            promptView.setText(question);
            LinearLayout two = hbox();
            two.addView(pill(getString(R.string.s_yes), true, v -> { res.set(true); content.removeView(two); done.countDown(); }));
            two.addView(pill(getString(R.string.s_no), false, v -> { res.set(false); content.removeView(two); done.countDown(); }));
            content.addView(two);
            askRow = two;
        });
        // 1.0.0-beta.18 (issue #3): attesa massima, poi si va avanti come con "No" (prima si aspettava per sempre)
        try {
            if (!done.await(ASK_MAX_S, java.util.concurrent.TimeUnit.SECONDS)) {
                com.mg4.voice.svc.Diag.event("allenamento", "domanda senza risposta in " + ASK_MAX_S + " s: si va avanti");
                main.post(() -> { if (askRow != null) content.removeView(askRow); });
                return null;
            }
        } catch (InterruptedException e) { return null; }
        finally { askLatch = null; }
        if (cancel) main.post(() -> { if (askRow != null) content.removeView(askRow); });
        return res.get();
    }

    private static final long ASK_MAX_S = 120;
    private volatile LinearLayout askRow;
    private volatile CountDownLatch askLatch;

    // ---------------------------------------------------------------- servizio

    private void ensureService() {
        if (AssistantService.running()) return;
        Intent i = new Intent(this, AssistantService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    /** Dopo aver installato una lingua o una voce: il servizio riparte e carica i pacchetti nuovi. */
    private void restartService() {
        stopService(new Intent(this, AssistantService.class));
        main.postDelayed(this::ensureService, 800);
    }

    private void refetchThen(Page p) {
        exec.execute(() -> {
            Packs.Catalog c = Packs.fetchCatalog(this);
            main.post(() -> { catalog = c; show(p); });
        });
    }

    // ---------------------------------------------------------------- grafica

    private void renderDots() {
        dots.removeAllViews();
        Page[] all = Page.values();
        for (Page p : all) {
            View d = new View(this);
            boolean on = p == page;
            GradientDrawable g = new GradientDrawable();
            g.setColor(on ? WHITE : VoiceTheme.c(0x40FFFFFF));
            g.setCornerRadius(dp(6));
            d.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(on ? dp(28) : dp(10), dp(10));
            lp.setMargins(dp(5), 0, dp(5), 0);
            dots.addView(d, lp);
        }
    }

    private void title(int res, int sp) {
        TextView t = text(getString(res), sp, WHITE, true);
        t.setLetterSpacing(-0.02f);
        content.addView(t);
    }

    private void sub(String s) {
        TextView t = text(s, 24, SUB, false);
        t.setLineSpacing(dp(4), 1f);
        t.setPadding(0, dp(12), 0, dp(20));
        content.addView(t);
    }

    private void primary(String label, View.OnClickListener l) {
        LinearLayout box = hbox();
        box.addView(pill(label, true, l));
        content.addView(box);
    }

    private TextView pill(String label, boolean primary, View.OnClickListener l) {
        TextView b = text(label, 24, primary ? VoiceTheme.c(0xFF05070F) : WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(48), dp(16), dp(48), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(40));
        if (primary) g.setColor(WHITE); else { g.setColor(VoiceTheme.c(0x1AFFFFFF)); g.setStroke(dp(1), VoiceTheme.c(0x40FFFFFF)); }
        b.setBackground(g);
        if (l != null) b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(16), dp(16), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable glass(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(22));
        g.setStroke(dp(1), stroke);
        return g;
    }

    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif-light", Typeface.NORMAL));
        return t;
    }

    private static String langName(String code) {
        for (String[] l : Packs.LANGS) if (l[0].equals(code)) return l[1];
        return code;
    }

    private String genderLabel(String g) { return "f".equals(g) ? "♀" : "m".equals(g) ? "♂" : ""; }

    private static String nameOf(String id) {
        String n = id.substring(id.lastIndexOf('-') + 1);
        return n.isEmpty() ? id : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
}
