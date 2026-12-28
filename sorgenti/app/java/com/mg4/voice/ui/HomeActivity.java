// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.mg4.voice.R;
import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Packs;
import com.mg4.voice.svc.Prefs;
import com.mg4.voice.svc.Training;
import com.mg4.voice.svc.Updater;

import java.security.MessageDigest;

/**
 * 1.0.0-beta.15: impostazioni sul modello delle app MG4 (MG4 Clima, Launcher), con i colori di Voice: menu a
 * sinistra con le sezioni (nome + una riga di spiegazione) e la versione in fondo; a destra le voci in riquadri,
 * interruttori a destra, scelte come bottoni affiancati. Le voci sono le stesse di prima, una volta sola.
 *
 * La schermata dell'app "MG4 Voice" (1.0): l'unica icona. Solo le cose che servono a chi la usa: interruttori,
 * voce e lingua, allenamenti, comandi, sinonimi, aggiornamenti. La parte tecnica (procedure di prova, test di tutte
 * le funzioni auto, stato dei servizi, log) e' nella modalita' tecnica: 7 tocchi sul numero di versione + codice.
 */
public final class HomeActivity extends Activity {

    /** 1.0.0-beta.8: risorse e scritte nella lingua scelta per l'assistente (non quella del sistema). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    /** SHA-256 del codice della modalita' tecnica (il codice non e' scritto nell'APK). */
    private static final String ENG_HASH = "afafb5b1296d7c9d54d6b50401c1f1a8f67c8c3579e05b681e48b68b9a3b049b";

    // 1.0.0-beta.23: colori del tema in uso (giorno o notte di Voice), ricalcolati da palette()
    private static int BG1, BG2, WHITE, SUB;
    /** Colori della sfera (come la copertina del README) e rosso per "Disinstalla". */
    private static int MAGENTA, CYAN, RED;

    /** 1.0.0-beta.23: colori notte di Voice portati al tema in uso (VoiceTheme). */
    private static void palette() {
        BG1 = VoiceTheme.c(0xFF05070F); BG2 = VoiceTheme.c(0xFF0E1230); WHITE = VoiceTheme.c(0xFFFFFFFF); SUB = VoiceTheme.c(0xB3FFFFFF);
        MAGENTA = VoiceTheme.c(0xFFFF5CCD); CYAN = VoiceTheme.c(0xFF40C4FF); RED = VoiceTheme.c(0xFFFF5470);
    }

    /** Sezioni del menu: titolo e riga di spiegazione. */
    private static final int[][] SECTIONS = {
            {R.string.h_sec_assistant, R.string.h_sec_assistant_desc},
            {R.string.h_sec_connect, R.string.h_sec_connect_desc},
            {R.string.h_sec_look, R.string.h_sec_look_desc},
            {R.string.h_sec_commands, R.string.h_sec_commands_desc},
            {R.string.h_sec_system, R.string.h_sec_system_desc}};
    /** Sezione aperta (resta scelta quando la schermata si ricrea). */
    private static int section;

    private Prefs prefs;
    private LinearLayout list, menu;
    private TextView status;
    private SphereView sphere;
    private int versionTaps;
    private long lastTap;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Immersive.apply(this);
        // 1.0.0-beta.18 (issue #3): log e crash dell'app anche quando il servizio non e' ancora partito; ogni passo
        // che non e' indispensabile per disegnare la schermata e' protetto (avvio.errore)
        com.mg4.voice.svc.Avvio.step("schermata.log", () -> com.mg4.voice.svc.Diag.init(this));
        prefs = new Prefs(this);
        if (prefs.consumeFirstRun()) prefs.setEnabled(true);
        com.mg4.voice.svc.Avvio.step("schermata.allenamento", () -> Training.load(this));

        VoiceTheme.observe(this);   // 1.0.0-beta.23: tema dal launcher (mg4_tema) o dal sistema
        palette();
        buildRoot();
        VoiceTheme.addListener(themeChanged);
        try {
            getContentResolver().registerContentObserver(android.provider.Settings.Global.getUriFor(com.mg4.voice.svc.Officina.KEY_COMUNE), false, officinaObserver);
        } catch (Throwable ignored) { }

        com.mg4.voice.svc.Avvio.step("schermata.permessi", this::ensurePermissions);
        com.mg4.voice.svc.Avvio.step("schermata.servizio", () -> startSvc(new Intent(this, AssistantService.class)));
        com.mg4.voice.svc.Avvio.step("schermata.configurazione", () -> {
            if (SetupActivity.needed(this)) startActivity(new Intent(this, SetupActivity.class));
        });
    }

    /** 1.0.0-beta.23: schermata intera (menu a sinistra e contenuto), ridisegnabile quando cambia il tema. */
    private boolean builtNight;

    private void buildRoot() {
        builtNight = VoiceTheme.isNight();
        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{BG1, BG2, BG1}));
        LinearLayout row = new LinearLayout(this);
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        // ---- menu a sinistra: sfera e nome, sezioni, versione in fondo
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(dp(28), dp(22), dp(12), dp(10));
        left.setBackgroundColor(VoiceTheme.c(0x33000000));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        sphere = new SphereView(this);
        sphere.setOnClickListener(v -> tryAssistant());
        head.addView(sphere, new LinearLayout.LayoutParams(dp(96), dp(96)));
        LinearLayout hn = new LinearLayout(this);
        hn.setOrientation(LinearLayout.VERTICAL);
        hn.setPadding(dp(14), 0, 0, 0);
        hn.addView(text(getString(R.string.app_name), 32, WHITE, true));
        status = text("", 16, SUB, false);
        hn.addView(status);
        head.addView(hn, new LinearLayout.LayoutParams(0, -2, 1f));
        left.addView(head);
        ScrollView ms = new ScrollView(this);
        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(0, dp(18), 0, dp(8));
        ms.addView(menu);
        left.addView(ms, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView ver = text(getString(R.string.h_version, Updater.currentVersion(this)), 16, VoiceTheme.c(0x80FFFFFF), false);
        ver.setPadding(dp(16), dp(10), dp(16), dp(6));
        ver.setOnClickListener(v -> versionTap());   // 7 tocchi: modalita' tecnica
        left.addView(ver);
        row.addView(left, new LinearLayout.LayoutParams(0, -1, 0.34f));

        // ---- contenuto della sezione
        ScrollView sc = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(32), dp(28), dp(48), dp(28));
        sc.addView(list);
        row.addView(sc, new LinearLayout.LayoutParams(0, -1, 0.66f));
        setContentView(root);
        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta
    }

    /** 1.0.0-beta.23: il tema è cambiato (launcher o sistema): si ridisegna sul posto, senza riaprire la schermata. */
    private final Runnable themeChanged = () -> {
        if (isFinishing() || builtNight == VoiceTheme.isNight()) return;
        palette();
        buildRoot();
        build();
    };

    /** 1.0.0-beta.23: officina comune accesa o spenta da un'altra app: si aggiorna la voce in Sistema. */
    private final android.database.ContentObserver officinaObserver = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
        @Override public void onChange(boolean self) { if (!isFinishing()) build(); }
    };

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        VoiceTheme.onConfigurationChanged(this);
    }

    @Override
    protected void onDestroy() {
        VoiceTheme.removeListener(themeChanged);
        try { getContentResolver().unregisterContentObserver(officinaObserver); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausedMs = System.currentTimeMillis();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Immersive.apply(this);
        // 1.0.0-beta.18: la richiesta di disinstallazione si e' chiusa subito da sola (Android l'ha rifiutata)
        if (deleteAskedMs > 0 && pausedMs >= deleteAskedMs && System.currentTimeMillis() - pausedMs < 1500) {
            deleteAskedMs = 0;
            com.mg4.voice.svc.Diag.event("disinstalla", "la richiesta di Android si è chiusa subito: ripiego");
            uninstallFallback();
        }
        // 1.0.0-beta.8: lingua cambiata nella configurazione: la schermata si ricrea con le scritte nuove
        if (createdLang == null) createdLang = com.mg4.voice.i18n.Tr.lang();
        else if (!createdLang.equals(prefs.lang())) { recreate(); return; }
        VoiceTheme.refresh(this);   // 1.0.0-beta.23: tema cambiato a schermata chiusa
        if (builtNight != VoiceTheme.isNight()) { palette(); buildRoot(); }
        build();
        if (!com.mg4.voice.svc.Officina.active(this)) { offerLangUpdate(); offerDataUpdate(); }   // in officina nessuna finestra non chiesta
    }

    /** 1.0.0-beta.23: versioni già proposte con la connessione dati in questo avvio dell'app (una domanda per versione). */
    private static String dataAsked = "";

    /**
     * 1.0.0-beta.23 (regola comune): il controllo automatico ha trovato una versione nuova con la connessione dati
     * dell'auto: si chiede l'ok all'apertura, dicendo i MB (in Wi-Fi si installa da sola).
     */
    private void offerDataUpdate() {
        new Thread(() -> {
            final String[] ask = Updater.pendingAsk(this);
            if (ask == null || dataAsked.equals(ask[0])) return;
            runOnUiThread(() -> {
                if (isFinishing() || dataAsked.equals(ask[0])) return;
                dataAsked = ask[0];
                long size = 0;
                try { size = Long.parseLong(ask[1]); } catch (Exception ignored) { }
                String ver = com.mg4.voice.svc.RegoleAggiornamento.pulita(ask[0]);
                com.mg4.voice.svc.Diag.event("aggiornamenti", "domanda con la connessione dati per " + ver);
                new android.app.AlertDialog.Builder(this, VoiceTheme.dialog())
                        .setTitle(getString(R.string.u_q_title, ver))
                        .setMessage(getString(R.string.u_q_data, com.mg4.voice.svc.RegoleAggiornamento.mb(size,
                                getResources().getConfiguration().locale)))
                        .setPositiveButton(R.string.u_go, (d, w) -> {
                            com.mg4.voice.svc.Diag.event("aggiornamenti", "ok con la connessione dati per " + ver);
                            UserDialogs.update(this, true);
                        })
                        .setNegativeButton(R.string.u_later, (d, w) -> com.mg4.voice.svc.Diag.event("aggiornamenti", "rimandato dall'utente: " + ver))
                        .show();
            });
        }, "domanda-aggiornamento").start();
    }

    private String createdLang;   // lingua con cui la schermata e' stata creata
    private static boolean updateOffered;
    private boolean itOffered;   // 1.0.0-beta.21: proposta del pacchetto italiano, una per apertura della schermata

    /**
     * 1.0.0-beta.8: il pacchetto della lingua ha una versione nuova (per l'italiano: la voce Serena al posto delle
     * voci registrate). Si propone una volta per avvio dell'app; se si rimanda, resta la voce di prima.
     */
    private void offerLangUpdate() {
        // 1.0.0-beta.21: la proposta del pacchetto italiano torna a ogni apertura della schermata (itOffered è della
        // singola schermata), anche se la voce nuova è già stata proposta; le altre proposte restano una per avvio.
        if (updateOffered && itOffered) return;
        new Thread(() -> {
            com.mg4.voice.svc.Packs.Catalog c = com.mg4.voice.svc.Packs.cachedCatalog(this);
            if (c == null) c = com.mg4.voice.svc.Packs.fetchCatalog(this);
            if (c == null) return;
            String id = "lang-" + prefs.lang();
            com.mg4.voice.svc.Packs.Pack p = c.langPack(prefs.lang());
            if (p != null && com.mg4.voice.svc.Packs.offerItalianPack(prefs.lang(), com.mg4.voice.svc.Packs.installed(this, id), com.mg4.voice.audio.VoskStt.isBundled(this))) {
                final long mbIt = Math.max(1, p.size / (1024 * 1024));
                runOnUiThread(() -> {
                    if (isFinishing() || itOffered) return;
                    itOffered = true;
                    com.mg4.voice.svc.Diag.event("pacchetti", "italiano senza pacchetto (riconoscimento di sistema): proposto il download di " + mbIt + " MB");
                    new android.app.AlertDialog.Builder(this, VoiceTheme.dialog())
                            .setTitle(R.string.h_itpack_title)
                            .setMessage(getString(R.string.h_itpack_msg, (int) mbIt))
                            .setPositiveButton(R.string.h_itpack_yes, (d, w) -> {
                                com.mg4.voice.svc.Diag.event("pacchetti", "pacchetto italiano: l'utente ha scelto di scaricarlo");
                                startActivity(new Intent(this, SetupActivity.class).putExtra("only", "update"));
                            })
                            .setNegativeButton(R.string.h_itpack_later, (d, w) -> com.mg4.voice.svc.Diag.event("pacchetti", "pacchetto italiano: rimandato"))
                            .setCancelable(false)   // 1.0.0-beta.21: non si chiude toccando fuori (22 proposte senza risposta)
                            .setOnCancelListener(d -> com.mg4.voice.svc.Diag.event("pacchetti", "pacchetto italiano: finestra chiusa senza scelta"))
                            .setOnDismissListener(d -> { if (!isFinishing()) return; com.mg4.voice.svc.Diag.event("pacchetti", "pacchetto italiano: schermata chiusa con la proposta aperta"); })
                            .show();
                });
                return;
            }
            if (updateOffered || p == null || !com.mg4.voice.svc.Packs.installed(this, id) || p.version.equals(com.mg4.voice.svc.Packs.installedVersion(this, id))) return;
            final long mb = p.size / (1024 * 1024);
            runOnUiThread(() -> {
                if (isFinishing() || updateOffered) return;
                updateOffered = true;
                new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog())
                        .setTitle("Nuova voce disponibile")
                        .setMessage("C'è una versione nuova della lingua con la voce " + com.mg4.voice.svc.Packs.voiceNameFor(prefs.lang())
                                + ", più naturale. Il download è di " + mb + " MB. Scaricarla adesso?")
                        .setPositiveButton("Scarica", (d, w) -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "update")))
                        .setNegativeButton("Più tardi", null).show();
            });
        }, "aggiornamento-lingua").start();
    }

    // ---------------------------------------------------------------- contenuto

    private void build() {
        boolean on = prefs.enabled();
        status.setText(on ? getString(R.string.h_status_on, langName(prefs.lang()), voiceName(prefs.voice())) : getString(R.string.h_status_off));
        status.setOnClickListener(null);
        showProblem();
        sphere.setState(on ? SphereView.State.IDLE : SphereView.State.THINKING);
        buildMenu();
        list.removeAllViews();
        list.addView(sectionTitle(SECTIONS[section][0], SECTIONS[section][1]));
        switch (section) {
            case 0: {   // Assistente
                list.addView(tile(toggle(R.string.h_active, R.string.h_active_desc, on, v -> {
                    prefs.setEnabled(v);
                    if (v) startSvc(new Intent(this, AssistantService.class)); else stopService(new Intent(this, AssistantService.class));
                    applyPrefs();
                    build();
                })));
                list.addView(tile(toggle(R.string.h_wake, R.string.h_wake_desc, prefs.wakeWord(), v -> { prefs.setWakeWord(v); applyPrefs(); })));
                list.addView(tile(toggle(R.string.h_single, R.string.h_single_desc, prefs.wakeSingleWord(), prefs::setWakeSingleWord)));
                list.addView(tile(toggle(R.string.h_conv, R.string.h_conv_desc, Training.conversation, v -> Training.setConversation(this, v))));
                list.addView(tile(toggle(R.string.h_duck, R.string.h_duck_desc, prefs.duckVolume(), prefs::setDuckVolume)));
                list.addView(button(getString(R.string.h_try), true, v -> tryAssistant()));
                break;
            }
            case 1:   // Android Auto e CarPlay
                list.addView(tile(toggle(R.string.h_proj, R.string.h_proj_desc, prefs.pauseForProjection(), prefs::setPauseForProjection)));
                list.addView(tile(toggle(R.string.h_carplay, R.string.h_carplay_desc, prefs.pauseForCarPlay(), prefs::setPauseForCarPlay)));
                break;
            case 2:   // Aspetto e lingua
                list.addView(tile(action(getString(R.string.h_lang, langName(prefs.lang())), null,
                        v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "lang")))));
                list.addView(tile(action(getString(R.string.h_voice, voiceName(prefs.voice())), null,
                        v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "voice")))));
                list.addView(tile(choice(R.string.h_side, R.string.h_side_desc,
                        new int[]{R.string.h_side_left, R.string.h_side_right}, prefs.rightHandDrive() ? 1 : 0,
                        i -> prefs.setRightHandDrive(i == 1))));
                // 1.0.0-beta.23: quando decide MG4 Launcher (mg4_tema) una sola riga, senza scelta. Voice non ha mai
                // avuto una scelta del tema sua: se il launcher non decide, segue il tema dell'auto e qui non c'è riga.
                if (VoiceTheme.fromLauncher()) {
                    LinearLayout th = card();
                    th.addView(text(getString(R.string.h_theme_launcher), 22, WHITE, true));
                    list.addView(tile(th));
                }
                break;
            case 3: {   // Comandi e allenamento
                final String[] modes = {"quick", "natural", "essential", "full"};
                final int[] labels = {R.string.s_train_title, R.string.tr_nat_title, R.string.tr_ess_title, R.string.tr_full_title};
                LinearLayout tr = new LinearLayout(this);
                tr.setOrientation(LinearLayout.VERTICAL);
                tr.addView(text(getString(R.string.h_training), 22, WHITE, true));
                tr.addView(text(getString(R.string.h_training_desc), 16, SUB, false));
                LinearLayout g = new LinearLayout(this);
                g.setOrientation(LinearLayout.VERTICAL);
                g.setPadding(0, dp(12), 0, 0);
                for (int i = 0; i < modes.length; i += 2) {
                    final String m0 = modes[i], m1 = modes[i + 1];
                    g.addView(pair(button(getString(labels[i]), false, v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", m0))),
                            button(getString(labels[i + 1]), false, v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", m1)))));
                }
                tr.addView(g);
                list.addView(tile(tr));
                list.addView(tile(action(getString(R.string.h_commands), getString(R.string.h_commands_desc),
                        v -> startActivity(new Intent(this, CommandsActivity.class)))));
                list.addView(tile(action(getString(R.string.h_synonyms), getString(R.string.h_synonyms_desc), v -> UserDialogs.synonyms(this))));
                break;
            }
            default:   // Sistema
                list.addView(tile(toggle(R.string.h_autoupd, R.string.h_autoupd_desc, Updater.autoEnabled(this), v -> Updater.setAuto(this, v))));
                list.addView(tile(action(getString(R.string.h_updates), getString(R.string.h_updates_desc), v -> UserDialogs.update(this))));
                list.addView(tile(toggle(R.string.h_share, R.string.h_share_desc, prefs.shareTraining(), prefs::setShareTraining)));
                list.addView(tile(action(getString(R.string.h_setup), getString(R.string.h_setup_desc),
                        v -> startActivity(new Intent(this, SetupActivity.class)))));
                list.addView(tile(officinaTile()));   // 1.0.0-beta.23: officina comune, sopra Licenze e Disinstalla
                list.addView(tile(action(getString(R.string.h_licenses), getString(R.string.h_licenses_desc), v -> showLicenses())));
                View un = action(getString(R.string.h_uninstall), getString(R.string.h_uninstall_desc), v -> uninstall());
                ((TextView) ((LinearLayout) ((LinearLayout) un).getChildAt(0)).getChildAt(0)).setTextColor(RED);
                LinearLayout ut = tile(un);
                ut.setBackground(glass(VoiceTheme.c(0x14FF5470), VoiceTheme.c(0x66FF5470)));
                list.addView(ut);
                break;
        }
    }

    /** Menu delle sezioni: la sezione aperta ha lo sfondo chiaro e la barretta con i colori della sfera. */
    private void buildMenu() {
        menu.removeAllViews();
        for (int i = 0; i < SECTIONS.length; i++) {
            final int idx = i;
            boolean sel = i == section;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(14), dp(14), dp(14), dp(14));
            r.setBackground(sel ? glass(VoiceTheme.c(0x22FFFFFF), VoiceTheme.c(0x40FFFFFF)) : null);
            View bar = new View(this);
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{MAGENTA, CYAN});
            bg.setCornerRadius(dp(3));
            bar.setBackground(bg);
            bar.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            r.addView(bar, new LinearLayout.LayoutParams(dp(5), dp(44)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(14), 0, 0, 0);
            col.addView(text(getString(SECTIONS[i][0]), 22, sel ? WHITE : VoiceTheme.c(0xD9FFFFFF), true));
            col.addView(text(getString(SECTIONS[i][1]), 15, SUB, false));
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            r.setOnClickListener(v -> { section = idx; build(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            menu.addView(r, lp);
        }
    }

    /**
     * Disinstalla: prima rimette l'assistente originale (la sua disattivazione resterebbe anche senza MG4 Voice),
     * spegne l'assistente, poi apre la disinstallazione di Android.
     */
    private void uninstall() {
        new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog())
                .setMessage(R.string.h_uninstall_q)
                .setPositiveButton(R.string.h_uninstall, (d, w) -> {
                    // 1.0.0-beta.18 (issue #3): prima si rimette a posto (assistente originale riacceso; servizio
                    // fermato = focus vocale e tasto al volante restituiti), poi la richiesta di Android
                    try {
                        String r = com.mg4.voice.svc.OriginalAssistant.apply(this, true);
                        com.mg4.voice.svc.Diag.event("disinstalla", "chiesta · " + (r == null ? "assistente originale già attivo o assente" : r));
                    } catch (Throwable e) {
                        com.mg4.voice.svc.Diag.event("disinstalla", "errore · assistente originale · " + e.getClass().getSimpleName());
                    }
                    prefs.setEnabled(false);
                    try { stopService(new Intent(this, AssistantService.class)); } catch (Throwable ignored) {}
                    openUninstall();
                })
                .setNegativeButton(R.string.s_no, null).show();
    }

    private long deleteAskedMs, pausedMs;

    /**
     * Richiesta di disinstallazione di Android. Con targetSdk 28 serve il permesso REQUEST_DELETE_PACKAGES (mancava
     * fino alla beta.17: Android chiudeva la richiesta senza mostrarla). Se la richiesta non compare entro 2,5 s, o
     * si chiude da sola subito, ripiego: la pagina dell'app nelle impostazioni di Android, con la spiegazione.
     */
    private void openUninstall() {
        Intent del = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + getPackageName()));
        try {
            if (getPackageManager().resolveActivity(del, 0) == null) throw new android.content.ActivityNotFoundException();
            deleteAskedMs = System.currentTimeMillis();
            startActivity(del);
        } catch (Throwable e) {
            deleteAskedMs = 0;
            com.mg4.voice.svc.Diag.event("disinstalla", "errore · richiesta di Android · " + e.getClass().getSimpleName());
            uninstallFallback();
            return;
        }
        final long asked = deleteAskedMs;
        status.postDelayed(() -> {
            if (deleteAskedMs != asked || isFinishing()) return;
            if (pausedMs >= asked) { com.mg4.voice.svc.Diag.event("disinstalla", "richiesta aperta"); return; }
            deleteAskedMs = 0;
            com.mg4.voice.svc.Diag.event("disinstalla", "la richiesta di Android non è comparsa: ripiego");
            uninstallFallback();
        }, 2500);
    }

    /** Ripiego: spiegazione, poi la pagina di MG4 Voice nelle impostazioni di Android. */
    /**
     * 1.0.0-beta.21: licenze open source. MG4 Voice è sotto GPL-3.0 (eSpeak NG, GPL-3.0, è compilato dentro la
     * libreria di sherpa-onnx); il testo è assets/licenze.txt, con i testi completi di GPL-3.0, Apache-2.0 e MIT.
     */
    private void showLicenses() {
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(getAssets().open("licenze.txt"), "UTF-8"))) {
            char[] buf = new char[8192];
            for (int n; (n = r.read(buf)) > 0; ) sb.append(buf, 0, n);
        } catch (Exception e) {
            com.mg4.voice.svc.Diag.error("licenze", "file non letto: " + e);
            return;
        }
        TextView t = new TextView(this);
        t.setText(sb.toString());
        t.setTextSize(15);
        t.setTextColor(WHITE);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(false);
        t.setPadding(dp(24), dp(12), dp(24), dp(12));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(t);
        new android.app.AlertDialog.Builder(this, VoiceTheme.dialog())
                .setTitle(R.string.h_licenses)
                .setView(sv)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void uninstallFallback() {
        new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog())
                .setTitle(R.string.h_uninstall)
                .setMessage(R.string.h_uninstall_fallback)
                .setPositiveButton(R.string.s_ok, (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                        com.mg4.voice.svc.Diag.event("disinstalla", "ripiego: impostazioni dell'app aperte");
                    } catch (Throwable e) {
                        com.mg4.voice.svc.Diag.event("disinstalla", "errore · ripiego · " + e.getClass().getSimpleName());
                    }
                })
                .setNegativeButton(R.string.s_no, null).show();
    }

    /**
     * 1.0.0-beta.18 (issue #3): sotto il nome, cosa manca perche' l'assistente funzioni (pacchetto della lingua
     * mancante o in riscaricamento, microfono occupato). Il pacchetto si scarica toccando la scritta.
     */
    private void showProblem() {
        try {
            String lang = prefs.lang();
            String p = Packs.check(this, lang);
            if (AssistantService.packRedownloading) {
                status.setText(getString(R.string.h_pack_redownload, langName(lang)));
                status.setTextColor(VoiceTheme.c(0xFFFFC857));
            } else if (p != null) {
                status.setText(getString(R.string.h_pack_missing, langName(lang)));
                status.setTextColor(VoiceTheme.c(0xFFFFC857));
                status.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "lang")));
            } else if (com.mg4.voice.audio.Mic.busyRecently(60_000)) {
                status.setText(getString(R.string.h_mic_busy));
                status.setTextColor(VoiceTheme.c(0xFFFFC857));
            } else status.setTextColor(SUB);
        } catch (Throwable e) {
            com.mg4.voice.svc.Avvio.error("schermata.stato", e);
        }
    }

    private void tryAssistant() {
        startSvc(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_OPEN).putExtra("conv", true));
    }

    // ---------------------------------------------------------------- modalita' tecnica

    private void versionTap() {
        long now = System.currentTimeMillis();
        versionTaps = now - lastTap < 1500 ? versionTaps + 1 : 1;
        lastTap = now;
        if (versionTaps < 7) return;
        versionTaps = 0;
        final EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setTextSize(28);
        code.setGravity(Gravity.CENTER);
        new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog()).setTitle(R.string.h_eng_code).setView(code)
                .setPositiveButton(R.string.s_ok, (d, w) -> {
                    if (ENG_HASH.equals(sha256(code.getText().toString().trim())))
                        startActivity(new Intent(this, SettingsActivity.class));
                    else new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog())
                            .setMessage(R.string.h_eng_wrong).setPositiveButton(R.string.s_ok, null).show();
                }).setNegativeButton(R.string.s_no, null).show();
    }

    static String sha256(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : h) sb.append(String.format(java.util.Locale.ROOT, "%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    // ---------------------------------------------------------------- servizio e permessi

    private void ensurePermissions() {
        java.util.List<String> need = new java.util.ArrayList<>();
        for (String p : new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_CONTACTS})
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
            catch (Exception ignored) {}
        }
    }

    private void applyPrefs() { startSvc(new Intent(this, AssistantService.class).setAction(AssistantService.ACTION_APPLY_PREFS)); }

    private void startSvc(Intent i) {
        if (!prefs.enabled() && i.getAction() == null) return;
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    // ---------------------------------------------------------------- grafica

    private interface OnToggle { void set(boolean on); }

    private View toggle(int title, int desc, boolean on, OnToggle cb) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(10), 0, dp(10));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(getString(title), 22, WHITE, true));
        col.addView(text(getString(desc), 16, SUB, false));
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setScaleX(1.4f);
        sw.setScaleY(1.4f);
        sw.setOnCheckedChangeListener((x, v) -> cb.set(v));
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        return r;
    }

    /** 1.0.0-beta.23: giorni scelti per l'officina comune (1 / 3 / 7). */
    private static int offDays = 3;

    /**
     * 1.0.0-beta.23 (Regola Officina comune): «Modalità officina (tutte le app MG4)». Spenta: spiegazione, 1 / 3 / 7 giorni
     * affiancati e «Attiva» (con conferma). Accesa: «Attiva fino al …» e «Termina». Senza permesso di scrivere la
     * chiave: solo lo stato e «Apri MG4 Store», mai un errore in rosso. Stesse parole e stessa posizione delle altre app.
     */
    private View officinaTile() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, dp(10), 0, dp(10));
        c.addView(text(getString(R.string.of_title), 22, WHITE, true));
        long k = com.mg4.voice.svc.Officina.until(this);
        boolean write = com.mg4.voice.svc.Officina.canWrite(this);
        String d = k > 0 ? com.mg4.voice.svc.Officina.date(k) : "", t = k > 0 ? com.mg4.voice.svc.Officina.time(k) : "";
        c.addView(text(k > 0 ? getString(R.string.of_until, d, t) : getString(R.string.of_sub), 16, SUB, false));
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(12), 0, 0);
        if (!write) {
            if (k == 0 && !officinaLogged) { officinaLogged = true; com.mg4.voice.svc.Diag.put("officina.stato", "chiave non scrivibile da MG4 Voice (permesso WRITE_SECURE_SETTINGS assente): resta «Apri MG4 Store»"); }
            r.addView(button(getString(R.string.of_store), false, v -> openStore()), new LinearLayout.LayoutParams(-1, -2));
        } else if (k > 0) {
            r.addView(button(getString(R.string.of_end), false, v -> new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog())
                    .setTitle(getString(R.string.of_end_title))
                    .setMessage(getString(R.string.of_end_text, d, t))
                    .setPositiveButton(getString(R.string.of_end), (x, w) -> { com.mg4.voice.svc.Officina.stop(this); build(); })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()), new LinearLayout.LayoutParams(-1, -2));
        } else {
            int[] days = {1, 3, 7};
            int[] names = {R.string.of_d1, R.string.of_d3, R.string.of_d7};
            for (int i = 0; i < 3; i++) {
                final int dd = days[i];
                TextView b = button(getString(names[i]), offDays == dd, v -> { offDays = dd; build(); });
                b.setPadding(dp(12), dp(14), dp(12), dp(14));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                lp.setMargins(i == 0 ? 0 : dp(7), 0, dp(7), 0);
                r.addView(b, lp);
            }
            TextView go = button(getString(R.string.of_go), false, v -> {
                long end = com.mg4.voice.svc.OfficinaStato.scadenza(System.currentTimeMillis(), offDays);
                new com.mg4.voice.i18n.TrDialog(this, VoiceTheme.dialog())
                        .setTitle(getString(R.string.of_q_title))
                        .setMessage(getString(R.string.of_q_text, com.mg4.voice.svc.Officina.date(end), com.mg4.voice.svc.Officina.time(end)))
                        .setPositiveButton(getString(R.string.of_go), (x, w) -> { com.mg4.voice.svc.Officina.start(this, offDays); build(); })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
            go.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams lg = new LinearLayout.LayoutParams(0, -2, 1.3f);
            lg.setMargins(dp(7), 0, 0, 0);
            r.addView(go, lg);
        }
        c.addView(r);
        return c;
    }

    private static boolean officinaLogged;

    /** «Apri MG4 Store» (com.mg4.store); se non c'è, nessun errore: resta la voce con lo stato. */
    private void openStore() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.mg4.store");
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else com.mg4.voice.svc.Diag.event("officina", "MG4 Store non installato: «Apri MG4 Store» non ha aperto niente");
        } catch (Throwable e) {
            com.mg4.voice.svc.Diag.event("officina", "MG4 Store non aperto: " + e.getClass().getSimpleName());
        }
    }

    private interface OnChoice { void set(int i); }

    private View sectionTitle(int title, int desc) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(4), 0, 0, dp(16));
        c.addView(text(getString(title), 34, WHITE, true));
        c.addView(text(getString(desc), 18, SUB, false));
        return c;
    }

    /** Riquadro di una voce. */
    private LinearLayout tile(View content) {
        LinearLayout c = card();
        c.setPadding(dp(24), dp(8), dp(24), dp(8));
        c.addView(content);
        return c;
    }

    /** Voce che apre qualcosa: titolo, riga di spiegazione (facoltativa) e freccia a destra. */
    private View action(String title, String desc, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(12), 0, dp(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(title, 22, WHITE, true));
        if (desc != null) col.addView(text(desc, 16, SUB, false));
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(text("›", 34, SUB, false));
        r.setOnClickListener(l);
        return r;
    }

    /** Scelta tra poche opzioni: bottoni affiancati, quello scelto pieno. */
    private View choice(int title, int desc, int[] options, int selected, OnChoice cb) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, dp(10), 0, dp(10));
        c.addView(text(getString(title), 22, WHITE, true));
        c.addView(text(getString(desc), 16, SUB, false));
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(12), 0, 0);
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView b = button(getString(options[i]), i == selected, v -> { cb.set(idx); build(); });
            b.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(i == 0 ? 0 : dp(7), 0, i == options.length - 1 ? 0 : dp(7), 0);
            r.addView(b, lp);
        }
        c.addView(r);
        return c;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(24), dp(10), dp(24), dp(10));
        c.setBackground(glass(VoiceTheme.c(0x14FFFFFF), VoiceTheme.c(0x26FFFFFF)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout pair(View a, View b) {
        LinearLayout r = new LinearLayout(this);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(0, -2, 1f);
        la.setMargins(0, 0, dp(7), dp(14));
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(0, -2, 1f);
        lb.setMargins(dp(7), 0, 0, dp(14));
        r.addView(a, la);
        r.addView(b, lb);
        return r;
    }

    private TextView button(String label, boolean primary, View.OnClickListener l) {
        TextView t = text(label, 21, primary ? VoiceTheme.c(0xFF05070F) : WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(20), dp(16), dp(20));
        t.setBackground(primary ? glass(WHITE, WHITE) : glass(VoiceTheme.c(0x1AFFFFFF), VoiceTheme.c(0x33FFFFFF)));
        t.setOnClickListener(l);
        return t;
    }

    private GradientDrawable glass(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(24));
        g.setStroke(dp(1), stroke);
        return g;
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

    private String voiceName(String id) {
        if ("piper".equals(id)) return com.mg4.voice.svc.Packs.voiceNameFor(prefs.lang());   // 1.0.0-beta.8
        String n = id.substring(id.lastIndexOf('-') + 1);
        return n.isEmpty() ? id : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
}
