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

    private static final int BG1 = 0xFF05070F, BG2 = 0xFF0E1230, WHITE = 0xFFFFFFFF, SUB = 0xB3FFFFFF;

    private Prefs prefs;
    private LinearLayout list;
    private TextView status;
    private SphereView sphere;
    private int versionTaps;
    private long lastTap;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Immersive.apply(this);
        prefs = new Prefs(this);
        if (prefs.consumeFirstRun()) prefs.setEnabled(true);
        Training.load(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{BG1, BG2, BG1}));
        LinearLayout row = new LinearLayout(this);
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER);
        sphere = new SphereView(this);
        sphere.setOnClickListener(v -> tryAssistant());
        left.addView(sphere, new LinearLayout.LayoutParams(dp(240), dp(240)));
        TextView name = text(getString(R.string.app_name), 44, WHITE, true);
        name.setGravity(Gravity.CENTER);
        left.addView(name);
        status = text("", 20, SUB, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16), dp(6), dp(16), 0);
        left.addView(status);
        TextView ver = text(getString(R.string.h_version, Updater.currentVersion(this)), 16, 0x66FFFFFF, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(dp(24), dp(24), dp(24), dp(12));
        ver.setOnClickListener(v -> versionTap());
        left.addView(ver);
        row.addView(left, new LinearLayout.LayoutParams(0, -1, 0.36f));

        ScrollView sc = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(28), dp(48), dp(28));
        sc.addView(list);
        row.addView(sc, new LinearLayout.LayoutParams(0, -1, 0.64f));
        setContentView(root);
        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta

        ensurePermissions();
        startSvc(new Intent(this, AssistantService.class));
        if (SetupActivity.needed(this)) startActivity(new Intent(this, SetupActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Immersive.apply(this);
        // 1.0.0-beta.8: lingua cambiata nella configurazione: la schermata si ricrea con le scritte nuove
        if (createdLang == null) createdLang = com.mg4.voice.i18n.Tr.lang();
        else if (!createdLang.equals(prefs.lang())) { recreate(); return; }
        build();
        offerLangUpdate();
    }

    private String createdLang;   // lingua con cui la schermata e' stata creata
    private static boolean updateOffered;

    /**
     * 1.0.0-beta.8: il pacchetto della lingua ha una versione nuova (per l'italiano: la voce Serena al posto delle
     * voci registrate). Si propone una volta per avvio dell'app; se si rimanda, resta la voce di prima.
     */
    private void offerLangUpdate() {
        if (updateOffered) return;
        new Thread(() -> {
            com.mg4.voice.svc.Packs.Catalog c = com.mg4.voice.svc.Packs.cachedCatalog(this);
            if (c == null) c = com.mg4.voice.svc.Packs.fetchCatalog(this);
            if (c == null) return;
            String id = "lang-" + prefs.lang();
            com.mg4.voice.svc.Packs.Pack p = c.langPack(prefs.lang());
            if (p == null || !com.mg4.voice.svc.Packs.installed(this, id) || p.version.equals(com.mg4.voice.svc.Packs.installedVersion(this, id))) return;
            final long mb = p.size / (1024 * 1024);
            runOnUiThread(() -> {
                if (isFinishing() || updateOffered) return;
                updateOffered = true;
                new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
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
        list.removeAllViews();
        boolean on = prefs.enabled();
        status.setText(on ? getString(R.string.h_status_on, langName(prefs.lang()), voiceName(prefs.voice())) : getString(R.string.h_status_off));
        sphere.setState(on ? SphereView.State.IDLE : SphereView.State.THINKING);

        LinearLayout card = card();
        card.addView(toggle(R.string.h_active, R.string.h_active_desc, on, v -> {
            prefs.setEnabled(v);
            if (v) startSvc(new Intent(this, AssistantService.class)); else stopService(new Intent(this, AssistantService.class));
            applyPrefs();
            build();
        }));
        card.addView(toggle(R.string.h_wake, R.string.h_wake_desc, prefs.wakeWord(), v -> { prefs.setWakeWord(v); applyPrefs(); }));
        card.addView(toggle(R.string.h_single, R.string.h_single_desc, prefs.wakeSingleWord(), prefs::setWakeSingleWord));
        card.addView(toggle(R.string.h_proj, R.string.h_proj_desc, prefs.pauseForProjection(), prefs::setPauseForProjection));
        card.addView(toggle(R.string.h_carplay, R.string.h_carplay_desc, prefs.pauseForCarPlay(), prefs::setPauseForCarPlay));
        card.addView(toggle(R.string.h_conv, R.string.h_conv_desc, Training.conversation, v -> Training.setConversation(this, v)));
        card.addView(toggle(R.string.h_duck, R.string.h_duck_desc, prefs.duckVolume(), prefs::setDuckVolume));
        card.addView(toggle(R.string.h_rhd, R.string.h_rhd_desc, prefs.rightHandDrive(), prefs::setRightHandDrive));
        card.addView(toggle(R.string.h_share, R.string.h_share_desc, prefs.shareTraining(), prefs::setShareTraining));
        card.addView(toggle(R.string.h_autoupd, R.string.h_autoupd_desc, Updater.autoEnabled(this), v -> Updater.setAuto(this, v)));
        list.addView(card);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.addView(pair(button(getString(R.string.h_try), true, v -> tryAssistant()),
                button(getString(R.string.h_training), false, v -> trainingMenu())));
        grid.addView(pair(button(getString(R.string.h_voice, voiceName(prefs.voice())), false,
                        v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "voice"))),
                button(getString(R.string.h_lang, langName(prefs.lang())), false,
                        v -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", "lang")))));
        grid.addView(pair(button(getString(R.string.h_commands), false, v -> startActivity(new Intent(this, CommandsActivity.class))),
                button(getString(R.string.h_synonyms), false, v -> UserDialogs.synonyms(this))));
        grid.addView(pair(button(getString(R.string.h_updates), false, v -> UserDialogs.update(this)),
                button(getString(R.string.h_setup), false, v -> startActivity(new Intent(this, SetupActivity.class)))));
        list.addView(grid);
    }

    private void trainingMenu() {
        final String[] modes = {"quick", "natural", "essential", "full"};
        String[] labels = {getString(R.string.s_train_title), getString(R.string.tr_nat_title),
                getString(R.string.tr_ess_title), getString(R.string.tr_full_title)};
        new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(R.string.h_training)
                .setItems(labels, (d, w) -> startActivity(new Intent(this, SetupActivity.class).putExtra("only", modes[w])))
                .show();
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
        new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(R.string.h_eng_code).setView(code)
                .setPositiveButton(R.string.s_ok, (d, w) -> {
                    if (ENG_HASH.equals(sha256(code.getText().toString().trim())))
                        startActivity(new Intent(this, SettingsActivity.class));
                    else new com.mg4.voice.i18n.TrDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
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

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(24), dp(10), dp(24), dp(10));
        c.setBackground(glass(0x14FFFFFF, 0x26FFFFFF));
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
        TextView t = text(label, 21, primary ? 0xFF05070F : WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(20), dp(16), dp(20));
        t.setBackground(primary ? glass(WHITE, WHITE) : glass(0x1AFFFFFF, 0x33FFFFFF));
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
