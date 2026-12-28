// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Scheda di vetro in alto a destra, in stile Siri: vetro smerigliato sul launcher (GlassBackdrop/BackdropView),
 * bagliore iridescente sul bordo (EdgeGlowView) e sfera luminosa (SphereView), con la frase riconosciuta,
 * la risposta e un campo per scrivere il comando a mano (utile se manca il riconoscitore).
 */
public final class OverlayController {

    public interface Callback {
        void onTextSubmitted(String text);
        /** Comando rapido toccato nella scheda. */
        void onQuickCommand(String label, String phrase);
        void onMicTapped();
        void onDismiss();
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Callback cb;

    private View root;
    /** Finestra a tutto schermo col bagliore sui bordi (non tocca nulla: i tocchi passano sotto). */
    private EdgeGlowView edgeWin;
    private SphereView sphere;
    private EdgeGlowView edge;   // non usato nello stile "originale"
    private TextView heardView;
    private TextView replyView;
    private TextView hintView;
    private String hint;
    private boolean showing;
    private Runnable autoClose;

    public OverlayController(Context c, Callback cb) {
        this.ctx = c;
        this.cb = cb;
        this.wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
    }

    public boolean isShowing() { return showing; }

    public void show() {
        ui.post(() -> {
            if (showing) return;
            com.mg4.voice.svc.Prefs prefs = new com.mg4.voice.svc.Prefs(ctx);
            left = !prefs.rightHandDrive();   // lato guidatore
            // 0.8.3: niente bagliore sui bordi (non piaceva); vetro "liquid glass" con lo schermo sfocato dietro
            GlassText.backdrop = GlassBackdrop.capture(ctx);
            VoiceTheme.refresh(ctx);   // 1.0.0-beta.23: fumetti nei colori del tema in uso (giorno o notte)
            build();
            // scheda di vetro in alto a destra: il launcher resta visibile e usabile attorno
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType(),
                    // NOT_FOCUSABLE (0.7.0): la scheda non ruba il focus alla schermata sotto. Con il focus la radio
                    // reagiva come a un cambio di app e faceva comparire il menu laterale a ogni attivazione.
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                            | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | (left ? Gravity.START : Gravity.END);
            lp.x = 0;
            lp.y = 0;
            lp.windowAnimations = 0;
            try {
                wm.addView(root, lp);
                showing = true;
                // entrata: dissolvenza del vetro e sfera che "sboccia"
                // entrata: la scheda si apre dall'angolo in alto a destra, la sfera "sboccia"
                root.setAlpha(0f);
                root.setPivotX(left ? 0 : (root.getWidth() > 0 ? root.getWidth() : dp(1100)));
                root.setPivotY(0);
                root.setScaleX(0.85f);
                root.setScaleY(0.85f);
                root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                sphere.setScaleX(0.5f);
                sphere.setScaleY(0.5f);
                sphere.animate().scaleX(1f).scaleY(1f).setDuration(420).setStartDelay(60)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.5f)).start();
            } catch (Exception e) {
                com.mg4.voice.svc.Diag.error("overlay", "finestra non mostrata (permesso overlay?): " + e);
            }
        });
    }

    /** Bagliore stile Siri lungo i bordi dello schermo, sotto la scheda. */
    private void showEdge() {
        if (edgeWin != null) return;
        EdgeGlowView v = new EdgeGlowView(ctx);
        v.setCornerRadiusDp(18);
        v.setSystemUiVisibility(Immersive.FLAGS);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.windowAnimations = 0;
        try {
            wm.addView(v, lp);
            edgeWin = v;
            v.setAlpha(0f);
            v.animate().alpha(1f).setDuration(350).start();
        } catch (Exception e) {
            com.mg4.voice.svc.Diag.error("overlay", "bagliore sui bordi non mostrato: " + e);
        }
    }

    private void hideEdge() {
        final EdgeGlowView v = edgeWin;
        edgeWin = null;
        if (v == null) return;
        v.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            try { wm.removeView(v); } catch (Exception ignored) {}
        }).start();
    }

    public void hide() {
        ui.post(() -> {
            hideEdge();
            GlassText.backdrop = null;
            if (!showing || root == null) return;
            cancelAutoClose();
            final View r = root;
            showing = false;
            root = null;
            r.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                try { wm.removeView(r); } catch (Exception ignored) {}
            }).start();
        });
    }

    public void setState(SphereView.State s) {
        ui.post(() -> { if (sphere != null) sphere.setState(s); if (edge != null) edge.setState(s); if (edgeWin != null) edgeWin.setState(s); });
    }

    public void setLevel(float l) {
        ui.post(() -> { if (sphere != null) sphere.setLevel(l); if (edge != null) edge.setLevel(l); if (edgeWin != null) edgeWin.setLevel(l); });
    }

    public void setHeard(String text) {
        ui.post(() -> showBubble(heardView, text));
    }

    public void setReply(String text) {
        ui.post(() -> showBubble(replyView, com.mg4.voice.i18n.Tr.t(text)));   // 1.0.0-beta.8: nella lingua scelta
    }

    /** Riga piccola sotto i fumetti (es. "di' grazie per chiudere"); null = nascosta. */
    public void setHint(String text) {
        ui.post(() -> {
            hint = com.mg4.voice.i18n.Tr.t(text);
            if (hintView == null) return;
            hintView.setText(hint == null ? "" : hint);
            hintView.setVisibility(text == null ? View.GONE : View.VISIBLE);
        });
    }

    /** Fumetto visibile solo con del testo; quando compare scivola verso la sfera, come nell'originale. */
    private void showBubble(TextView v, String text) {
        if (v == null) return;
        boolean has = text != null && !text.trim().isEmpty();
        v.setText(has ? text : "");
        if (has && v.getVisibility() != View.VISIBLE) {
            v.setVisibility(View.VISIBLE);
            v.setAlpha(0f);
            v.setTranslationX(left ? dp(30) : -dp(30));
            v.animate().alpha(1f).translationX(0).setDuration(220).start();
        } else if (!has) {
            v.setVisibility(View.GONE);
        }
    }

    /** Chiude da sola dopo i millisecondi indicati (annullata se arriva altra attivita'). */
    public void autoCloseAfter(long ms) {
        ui.post(() -> {
            cancelAutoClose();
            autoClose = this::hide;
            ui.postDelayed(autoClose, ms);
        });
    }

    public void cancelAutoClose() {
        if (autoClose != null) { ui.removeCallbacks(autoClose); autoClose = null; }
    }

    // ---------------------------------------------------------------- UI

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    /** Comandi rapidi ("Prova a dire"): etichetta e frase inviata all'interprete. */
    static final String[][] QUICK = {
            {"21°", "metti 21 gradi"}, {"Clima", "accendi il clima"}, {"Sedile", "scalda il sedile"},
            {"Volante", "accendi il volante riscaldato"}, {"Radio", "metti la radio"}, {"Autonomia", "quanta autonomia ho"}};

    private static final int ORB = 300;   // dp (0.6.0: 176, come la bolla originale; ingrandita su richiesta)
    /** true = guida a sinistra: sfera in alto a sinistra e fumetti alla sua destra (immagine speculare). */
    private boolean left = true;

    /**
     * Stile dell'assistente originale MG, ma senza pannello: solo la sfera in alto a destra e, alla sua
     * sinistra, i fumetti (grigio scuro = quello che hai detto, blu-viola = la risposta) e la riga
     * "Prova a dire" con i comandi rapidi. Un'ombra morbida attorno all'angolo stacca il testo dal launcher.
     */
    private void build() {
        FrameLayout frame = new FrameLayout(ctx) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                    dismiss();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        frame.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_OUTSIDE) { dismiss(); return true; }
            return false;
        });
        // ombra radiale dall'angolo in alto a destra (come shadow_bg dell'originale, ma morbida)
        android.graphics.drawable.GradientDrawable shade = new android.graphics.drawable.GradientDrawable();
        shade.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        shade.setColors(new int[]{VoiceTheme.c(0xE6050610), VoiceTheme.c(0xB3050610), VoiceTheme.c(0x00050610)});   // piu' scuro: testo leggibile sopra la home
        shade.setGradientCenter(left ? 0f : 1f, 0.15f);
        shade.setGradientRadius(dp(1500));
        // 0.8.3: niente piu' ombra scura dietro la scheda: i fumetti sono di vetro e si leggono da soli
        frame.setBackground(null);
        // come MG4 Launcher (SWI68): la SystemUI SAIC segue i flag standard. Se per qualsiasi motivo questa finestra
        // decidesse le barre di sistema, chiede anche lei schermo intero: barra di stato e dock MG restano nascosti.
        frame.setSystemUiVisibility(Immersive.FLAGS);

        LinearLayout rowAll = new LinearLayout(ctx);
        rowAll.setOrientation(LinearLayout.HORIZONTAL);
        rowAll.setGravity(Gravity.TOP);
        rowAll.setPadding(left ? dp(14) : dp(40), dp(18), left ? dp(40) : dp(14), dp(50));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(left ? Gravity.START : Gravity.END);
        col.setPadding(left ? dp(12) : 0, dp(40), left ? 0 : dp(12), 0);

        heardView = glassBubble(VoiceTheme.c(0x30FFFFFF), 40);   // vetro chiaro: quello che hai detto
        heardView.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        col.addView(heardView, bubbleLp());
        replyView = glassBubble(VoiceTheme.c(0x664A6CF0), 36);   // vetro azzurro-viola: la risposta
        col.addView(replyView, bubbleLp());

        hintView = new GlassText(ctx, VoiceTheme.c(0x1AFFFFFF), dp(20));   // lastra di vetro piccola: leggibile sopra il launcher
        hintView.setTextColor(VoiceTheme.c(0xE6FFFFFF));
        hintView.setTextSize(22);
        hintView.setShadowLayer(dp(5), 0, dp(1), VoiceTheme.c(0xB3000000));
        hintView.setPadding(dp(22), dp(8), dp(22), dp(8));
        hintView.setBackground(null);
        hintView.setText(hint == null ? "" : hint);
        hintView.setVisibility(hint == null ? View.GONE : View.VISIBLE);
        col.addView(hintView, bubbleLp());

        // "Prova a dire:" + comandi rapidi
        LinearLayout tips = new LinearLayout(ctx);
        tips.setOrientation(LinearLayout.HORIZONTAL);
        tips.setGravity(Gravity.CENTER_VERTICAL | (left ? Gravity.START : Gravity.END));
        tips.setPadding(0, dp(14), 0, 0);
        TextView label = new GlassText(ctx, VoiceTheme.c(0x1AFFFFFF), dp(32));
        label.setBackground(null);
        label.setGravity(Gravity.CENTER);
        label.setText(com.mg4.voice.i18n.Tr.t("Prova a dire:"));
        label.setTextColor(VoiceTheme.c(0xC0FFFFFF));
        label.setTextSize(26);
        label.setShadowLayer(dp(6), 0, 0, VoiceTheme.c(0xE6000000));
        label.setPadding(dp(22), 0, dp(22), 0);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, dp(64));
        llp.setMargins(0, 0, dp(7), 0);
        tips.addView(label, llp);
        for (final String[] q : QUICK) {
            TextView chip = new GlassText(ctx, VoiceTheme.c(0x22FFFFFF), dp(32));
            chip.setText(com.mg4.voice.i18n.Tr.t(q[0]));
            chip.setTextColor(VoiceTheme.c(0xFFE6FAFF));
            chip.setShadowLayer(dp(5), 0, dp(1), VoiceTheme.c(0xB3000000));
            chip.setTextSize(26);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setBackground(null);
            chip.setPadding(dp(24), 0, dp(24), 0);
            chip.setClickable(true);
            chip.setOnClickListener(v -> {
                v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70)
                        .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
                if (cb != null) cb.onQuickCommand(q[0], q[1]);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(64));
            clp.setMargins(dp(7), 0, dp(7), 0);
            tips.addView(chip, clp);
        }
        col.addView(tips);

        sphere = new SphereView(ctx);
        sphere.setOnClickListener(v -> { if (cb != null) cb.onMicTapped(); });   // tocco sulla sfera = riascolta
        if (left) {   // sfera dal lato del guidatore, testo verso il centro dello schermo
            rowAll.addView(sphere, new LinearLayout.LayoutParams(dp(ORB), dp(ORB)));
            rowAll.addView(col, new LinearLayout.LayoutParams(-2, -2));
        } else {
            rowAll.addView(col, new LinearLayout.LayoutParams(-2, -2));
            rowAll.addView(sphere, new LinearLayout.LayoutParams(dp(ORB), dp(ORB)));
        }

        frame.addView(rowAll, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | (left ? Gravity.START : Gravity.END)));
        root = frame;
    }

    /** Fumetto di vetro (GlassText): schermo sfocato dietro, tinta leggera, riflessi. */
    private TextView glassBubble(int tint, int sp) {
        TextView t = new GlassText(ctx, tint, dp(26));
        t.setTextColor(VoiceTheme.c(Color.WHITE));
        t.setTextSize(sp);
        t.setMaxWidth(dp(1000));
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(40), dp(20), dp(40), dp(20));
        t.setShadowLayer(dp(6), 0, dp(1), VoiceTheme.c(0x99000000));
        t.setBackground(null);
        t.setVisibility(View.GONE);
        return t;
    }

    private TextView bubble(int[] colors, int sp) {
        TextView t = new TextView(ctx);
        t.setTextColor(VoiceTheme.c(Color.WHITE));
        t.setTextSize(sp);
        t.setMaxWidth(dp(1000));
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(40), dp(20), dp(40), dp(20));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, colors);
        g.setCornerRadius(dp(20));
        g.setStroke(Math.max(1, dp(1)), VoiceTheme.c(0x2EFFFFFF));
        t.setBackground(g);
        t.setElevation(dp(6));
        t.setVisibility(View.GONE);
        return t;
    }

    private LinearLayout.LayoutParams bubbleLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = left ? Gravity.START : Gravity.END;
        lp.setMargins(0, dp(6), 0, dp(4));
        return lp;
    }

    /** Pillola di vetro: bianco quasi trasparente con filo chiaro. */
    private android.graphics.drawable.GradientDrawable glassPill(int radius) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{VoiceTheme.c(0x2EFFFFFF), VoiceTheme.c(0x14FFFFFF)});
        g.setCornerRadius(radius);
        g.setStroke(Math.max(1, dp(1)), VoiceTheme.c(0x40FFFFFF));
        return g;
    }

    private TextView roundGlassButton(String label) {
        TextView b = new TextView(ctx);
        b.setText(com.mg4.voice.i18n.Tr.t(label));
        b.setTextColor(VoiceTheme.c(Color.WHITE));
        b.setTextSize(20);
        b.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = glassPill(dp(28));
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    private void dismiss() {
        if (cb != null) cb.onDismiss();
        hide();
    }

    private int dp(int v) { return (int) (v * ctx.getResources().getDisplayMetrics().density); }
}
