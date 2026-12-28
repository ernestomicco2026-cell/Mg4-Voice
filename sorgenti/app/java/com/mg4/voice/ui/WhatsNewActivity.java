// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mg4.voice.R;

/** Popup delle novita' dopo un aggiornamento (1.0), come MG4 Launcher: vetro scuro al centro, un pulsante OK. */
public final class WhatsNewActivity extends Activity {

    /** 1.0.0-beta.8: risorse e scritte nella lingua scelta per l'assistente (non quella del sistema). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Immersive.apply(this);
        VoiceTheme.observe(this);
        VoiceTheme.addListener(themeChanged);
        render();
        String t0 = getIntent().getStringExtra("title");
        if (t0 != null && !t0.isEmpty()) getWindow().getDecorView().postDelayed(() -> { if (!isFinishing()) finish(); }, 10_000);
    }

    // 1.0.0-beta.23: tema dal launcher o dal sistema, seguito dal vivo (si ridisegna sul posto, senza riaprire)
    private final Runnable themeChanged = () -> { if (!isFinishing()) render(); };

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        VoiceTheme.onConfigurationChanged(this);
    }

    @Override
    protected void onDestroy() {
        VoiceTheme.removeListener(themeChanged);
        super.onDestroy();
    }

    private void render() {
        String ver = getIntent().getStringExtra("version"), notes = getIntent().getStringExtra("notes");
        float d = getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(VoiceTheme.c(0xB3000000));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (40 * d), (int) (32 * d), (int) (40 * d), (int) (28 * d));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{VoiceTheme.c(0xF0222842), VoiceTheme.c(0xF0121528)});
        g.setCornerRadius(32 * d);
        g.setStroke((int) d, VoiceTheme.c(0x40FFFFFF));
        card.setBackground(g);

        TextView t = new TextView(this);
        String title = getIntent().getStringExtra("title");   // 1.0.0-beta.9: avviso a distanza (svc/Notice)
        t.setText(title != null && !title.isEmpty() ? title : getString(R.string.s_whatsnew, ver == null ? "" : ver));
        t.setTextSize(34);
        t.setTextColor(VoiceTheme.c(0xFFFFFFFF));
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        card.addView(t);

        ScrollView sc = new ScrollView(this);
        TextView n = new TextView(this);
        n.setText(notes == null || notes.trim().isEmpty() ? "" : notes.replace("**", "").replace("### ", "").replace("## ", "").replace("# ", ""));
        n.setTextSize(22);
        n.setTextColor(VoiceTheme.c(0xCCFFFFFF));
        n.setLineSpacing(6 * d, 1f);
        n.setPadding(0, (int) (16 * d), 0, (int) (16 * d));
        sc.addView(n);
        card.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView ok = new TextView(this);
        ok.setText(R.string.s_ok);
        ok.setTextSize(24);
        ok.setTextColor(VoiceTheme.c(0xFF05070F));
        ok.setGravity(Gravity.CENTER);
        ok.setPadding((int) (56 * d), (int) (14 * d), (int) (56 * d), (int) (14 * d));
        GradientDrawable og = new GradientDrawable();
        og.setColor(VoiceTheme.c(0xFFFFFFFF));
        og.setCornerRadius(40 * d);
        ok.setBackground(og);
        ok.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2);
        ol.gravity = Gravity.END;
        card.addView(ok, ol);

        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams((int) (dm.widthPixels * 0.62f), (int) (dm.heightPixels * 0.82f), Gravity.CENTER);
        root.addView(card, cl);
        // 1.0.0-beta.9: si chiude anche toccando in qualsiasi punto dello schermo; l'avviso a distanza (svc/Notice)
        // sparisce da solo dopo 10 secondi
        root.setOnClickListener(v -> finish());
        card.setOnClickListener(v -> finish());
        n.setOnClickListener(v -> finish());
        setContentView(root);
        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta
    }
}
