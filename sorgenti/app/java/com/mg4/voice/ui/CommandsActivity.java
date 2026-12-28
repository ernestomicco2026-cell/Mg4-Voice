// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mg4.voice.nlu.CommandGuide;

/** Pagina "Comandi": cosa si puo' dire, a sezioni, in due colonne a caratteri grandi. */
public final class CommandsActivity extends Activity {

    /** 1.0.0-beta.8: risorse e scritte nella lingua scelta per l'assistente (non quella del sistema). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        com.mg4.voice.i18n.Tr.init(base);
        super.attachBaseContext(com.mg4.voice.i18n.Tr.wrap(base));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Immersive.apply(this);
        VoiceTheme.observe(this);
        VoiceTheme.addListener(themeChanged);
        render();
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
        ScrollView sv = new ScrollView(this);
        sv.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{VoiceTheme.c(0xFF0B0E1A), VoiceTheme.c(0xFF101634), VoiceTheme.c(0xFF1A1033)}));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(32), dp(20), dp(32), dp(32));
        sv.addView(page);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv("Cosa puoi dire", 34, VoiceTheme.c(0xFFFFFFFF), true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = tv("Chiudi", 24, VoiceTheme.c(0xFFB3F1FF), true);
        close.setPadding(dp(24), dp(10), dp(24), dp(10));
        close.setOnClickListener(v -> finish());
        head.addView(close);
        page.addView(head);
        page.addView(tv("Sono esempi: capisce anche varianti come \"mi puoi accendere il clima\" o \"accendi l'aria per favore\". "
                + "Dopo la risposta continua ad ascoltare: di' \"grazie\" o \"basta\" per chiudere.", 20, VoiceTheme.c(0xA6FFFFFF), false));

        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout c1 = col(), c2 = col();
        cols.addView(c1, new LinearLayout.LayoutParams(0, -2, 1f));
        cols.addView(c2, new LinearLayout.LayoutParams(0, -2, 1f));
        page.addView(cols);

        int half = (CommandGuide.SECTIONS.length + 1) / 2;
        for (int i = 0; i < CommandGuide.SECTIONS.length; i++) {
            String[][] sec = CommandGuide.SECTIONS[i];
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(22), dp(16), dp(22), dp(16));
            GradientDrawable g = new GradientDrawable();
            g.setColor(VoiceTheme.c(0x1AFFFFFF));
            g.setCornerRadius(dp(18));
            g.setStroke(1, VoiceTheme.c(0x26FFFFFF));
            card.setBackground(g);
            card.addView(tv(sec[0][0], 26, VoiceTheme.c(0xFFFFFFFF), true));
            for (int k = 1; k < sec.length; k++) {
                TextView say = tv("“" + sec[k][0] + "”", 22, VoiceTheme.c(0xFFB3F1FF), false);
                say.setPadding(0, dp(10), 0, 0);
                card.addView(say);
                card.addView(tv(sec[k][1], 18, VoiceTheme.c(0xA6FFFFFF), false));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(dp(8), dp(14), dp(8), 0);
            (i < half ? c1 : c2).addView(card, lp);
        }
        setContentView(sv);
        com.mg4.voice.i18n.Tr.attach(this);   // 1.0.0-beta.8: scritte nella lingua scelta
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Immersive.apply(this);   // schermo intero come MG4 Launcher
    }
}
