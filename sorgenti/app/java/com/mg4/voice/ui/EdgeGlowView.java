// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

/**
 * Bagliore colorato lungo i bordi dello schermo, come il Siri nuovo: un gradiente iridescente che gira
 * attorno allo schermo. Il "blur" e' simulato con piu' tratti sovrapposti (larghi e trasparenti fuori,
 * sottili e pieni sul filo), cosi' funziona anche dove i filtri di sfocatura non sono accelerati.
 * L'intensita' segue lo stato della sfera e il livello della voce.
 */
public final class EdgeGlowView extends View {

    private static final int[] COLS = {SphereView.CYAN, SphereView.VIOLET, SphereView.PINK,
            SphereView.ORANGE, SphereView.BLUE, SphereView.CYAN};
    private static final float[][] LAYERS = {{46, 0.08f}, {30, 0.15f}, {16, 0.30f}, {6, 0.85f}}; // dp, alpha

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Matrix m = new Matrix();
    private SweepGradient sweep;
    private float intensity = 0.6f, target = 0.6f, level, rot;
    private long last = System.nanoTime();
    private final float density;

    public EdgeGlowView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        p.setStyle(Paint.Style.STROKE);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setState(SphereView.State s) {
        switch (s) {
            case LISTENING: target = 0.85f; break;
            case THINKING:  target = 0.7f; break;
            case SPEAKING:  target = 1f; break;
            default:        target = 0.45f; break;
        }
    }

    public void setLevel(float l) { level = Math.max(0f, Math.min(1f, l)); }

    private float cornerDp = 28;
    /** Raggio degli angoli (dp): 28 per lo schermo, quello della scheda quando il bagliore la contorna. */
    public void setCornerRadiusDp(float dp) { cornerDp = dp; }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        sweep = new SweepGradient(w / 2f, h / 2f, COLS, null);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        float goal = Math.min(1f, target + level * 0.35f);
        intensity += (goal - intensity) * Math.min(1f, dt * 5f);
        rot += dt * (40 + 80 * intensity);   // gradi/s

        if (sweep != null) {
            m.setRotate(rot, getWidth() / 2f, getHeight() / 2f);
            sweep.setLocalMatrix(m);
            p.setShader(sweep);
        }
        float radius = cornerDp * density;
        for (float[] layer : LAYERS) {
            float sw = layer[0] * density * (0.7f + 0.5f * intensity);
            p.setStrokeWidth(sw);
            p.setAlpha((int) (255 * layer[1] * intensity));
            r.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(r, radius, radius, p);
        }
        postInvalidateOnAnimation();
    }
}
