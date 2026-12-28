// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;

/**
 * Sfera in stile Siri, ispirata alla bolla dell'assistente originale MG (vetro con fluido luminoso dentro):
 *  - bolla di vetro scura con bordo iridescente che ruota e riflesso speculare;
 *  - dentro, "nastri" e nuvole di luce (rosa, viola, azzurro, blu, un tocco d'arancio) sommati in modo additivo,
 *    che scorrono e si gonfiano con la voce;
 *  - alone luminoso esterno e onde concentriche quando si parla.
 *
 * Stati: IDLE (respiro lento), LISTENING (reagisce al livello voce), THINKING (vortice veloce),
 * SPEAKING (pulsazione ritmica). Solo Canvas, nessuna risorsa esterna.
 */
public final class SphereView extends View {

    public enum State { IDLE, LISTENING, THINKING, SPEAKING }

    // palette Siri
    static final int PINK = 0xFFFF2D95, VIOLET = 0xFF8E5CFF, CYAN = 0xFF2BD9FE, BLUE = 0xFF2E6BFF,
            ORANGE = 0xFFFF9F0A, MINT = 0xFF5BF2C8;
    private static final int[] BLOB_COLORS = {PINK, CYAN, VIOLET, BLUE, ORANGE};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint add = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final PorterDuffXfermode DST_IN = new PorterDuffXfermode(PorterDuff.Mode.DST_IN);
    private final Path clip = new Path();
    private final RectF oval = new RectF();
    private final Matrix m = new Matrix();

    private State state = State.IDLE;
    private float level, smooth, energy;   // energia = quanto e' "vivo" lo stato (sfuma tra gli stati)
    private float spin;                    // fase del vortice, accelera in THINKING
    private long last = System.nanoTime();
    private final float[] ripples = {-1, -1, -1};
    private int nextRipple;
    private float rippleCooldown;

    public SphereView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setState(State s) { state = s; invalidate(); }

    public void setLevel(float l) { level = Math.max(0f, Math.min(1f, l)); }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        float t = now / 1e9f;

        // dinamica: livello voce smussato, energia per stato, velocita' del vortice
        float target = state == State.LISTENING ? level : 0f;
        smooth += (target - smooth) * Math.min(1f, dt * 12f);
        float energyTarget;
        float speed;
        switch (state) {
            case LISTENING: energyTarget = 0.65f + smooth * 0.35f; speed = 0.9f + smooth * 1.5f; break;
            case THINKING:  energyTarget = 0.8f; speed = 3.2f; break;
            case SPEAKING:  energyTarget = 0.75f + 0.25f * Math.abs((float) Math.sin(t * 6.5f)); speed = 1.4f; break;
            default:        energyTarget = 0.35f; speed = 0.45f; break;
        }
        energy += (energyTarget - energy) * Math.min(1f, dt * 4f);
        spin += dt * speed;

        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float breathe = 1f + 0.025f * (float) Math.sin(t * 1.7f);
        float R = Math.min(w, h) * 0.21f * breathe * (1f + 0.10f * smooth + (state == State.SPEAKING ? 0.05f * energy : 0f));

        // 0.8.1 — stile Siri "luminoso": niente bolla di vetro scura, niente bordo ne' riflessi bianchi.
        // Solo luce: alone morbido + plasma colorato sommato in modo additivo che sfuma nel trasparente.
        drawGlow(c, cx, cy, R, t);
        drawRipples(c, cx, cy, R, dt);

        float Rp = R * 1.12f;   // il plasma sfuma un po' oltre il raggio: niente contorno netto
        int layer = c.saveLayer(cx - Rp, cy - Rp, cx + Rp, cy + Rp, null);
        drawBlobs(c, cx, cy, R, t);
        drawRibbons(c, cx, cy, R, t);
        // nucleo chiaro, piu' intenso quando parla o ascolta
        int core = (int) (70 + 120 * energy + 60 * smooth);
        add.setShader(new RadialGradient(cx, cy, R * 0.55f,
                new int[]{withA(0xFFFFFFFF, core), withA(lerp(CYAN, VIOLET, 0.5f + 0.5f * (float) Math.sin(t)), core / 2), 0x00000000},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, R * 0.55f, add);
        // maschera morbida: piena al centro, trasparente al bordo
        fill.setShader(new RadialGradient(cx, cy, Rp,
                new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0x99FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.45f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        fill.setXfermode(DST_IN);
        c.drawCircle(cx, cy, Rp, fill);
        fill.setXfermode(null);
        c.restoreToCount(layer);

        postInvalidateOnAnimation();
    }

    /** Alone esterno luminoso: tre colori di Siri che si rincorrono, ampio e morbido. */
    private void drawGlow(Canvas c, float cx, float cy, float R, float t) {
        float gR = R * (1.9f + 0.35f * energy + 0.15f * smooth);
        int a = (int) (80 + 140 * energy + 35 * smooth);
        float k = 0.5f + 0.5f * (float) Math.sin(t * 0.8f);
        int col1 = lerp(PINK, CYAN, k), col2 = lerp(VIOLET, BLUE, 1 - k), col3 = lerp(CYAN, MINT, k);
        add.setShader(new RadialGradient(cx, cy, gR,
                new int[]{withA(col1, a), withA(col2, (int) (a * 0.6f)), withA(col3, (int) (a * 0.25f)), 0x00000000},
                new float[]{0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, gR, add);
    }

    /** Onde concentriche quando la voce supera una soglia (ascolto) o a ritmo (risposta). */
    private void drawRipples(Canvas c, float cx, float cy, float R, float dt) {
        rippleCooldown -= dt;
        boolean trigger = (state == State.LISTENING && smooth > 0.35f) || state == State.SPEAKING;
        if (trigger && rippleCooldown <= 0) {
            ripples[nextRipple] = 0f;
            nextRipple = (nextRipple + 1) % ripples.length;
            rippleCooldown = state == State.SPEAKING ? 0.55f : 0.35f;
        }
        for (int i = 0; i < ripples.length; i++) {
            if (ripples[i] < 0) continue;
            ripples[i] += dt / 1.3f;
            if (ripples[i] >= 1f) { ripples[i] = -1; continue; }
            float p = ripples[i];
            float rr = R * (1.02f + 0.75f * p);
            stroke.setShader(null);
            stroke.setStrokeWidth(R * 0.03f * (1 - p) + 1f);
            stroke.setColor(withA(lerp(CYAN, PINK, p), (int) (150 * (1 - p))));
            c.drawCircle(cx, cy, rr, stroke);
        }
    }

    /** Nuvole di luce colorate che orbitano dentro la bolla. */
    private void drawBlobs(Canvas c, float cx, float cy, float R, float t) {
        float s = spin;
        for (int i = 0; i < BLOB_COLORS.length; i++) {
            float ph = i * 1.256f;
            float orbit = R * (0.30f + 0.12f * (float) Math.sin(s * 0.7f + ph * 2));
            float bx = cx + orbit * (float) Math.cos(s * (0.8f + i * 0.13f) + ph);
            float by = cy + orbit * (float) Math.sin(s * (0.65f + i * 0.17f) + ph * 1.3f);
            float br = R * (0.48f + 0.10f * (i % 3)) * (0.85f + 0.5f * energy + 0.35f * smooth);
            int alpha = (int) ((i == 4 ? 70 : 150) * (0.55f + 0.45f * energy));
            add.setShader(new RadialGradient(bx, by, br,
                    new int[]{withA(BLOB_COLORS[i], alpha), withA(BLOB_COLORS[i], alpha / 3), 0x00000000},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(bx, by, br, add);
        }
    }

    /** "Nastri" luminosi a mezzaluna, come il fluido dell'assistente originale, ma con i colori di Siri. */
    private void drawRibbons(Canvas c, float cx, float cy, float R, float t) {
        int[][] cols = {{CYAN, BLUE, VIOLET}, {PINK, VIOLET, CYAN}, {MINT, CYAN, BLUE}};
        for (int i = 0; i < 3; i++) {
            float rr = R * (0.38f + 0.17f * i) * (0.9f + 0.25f * smooth);
            float rot = (float) Math.toDegrees(spin * (i % 2 == 0 ? 1.1f : -0.8f) + i * 2.1f);
            float sweep = 110 + 70 * energy + 30 * (float) Math.sin(t * 1.3f + i);
            stroke.setStrokeWidth(R * (0.16f - 0.03f * i) * (0.7f + 0.6f * energy));
            SweepGradient sg = new SweepGradient(cx, cy,
                    new int[]{0x00000000, withA(cols[i][0], 200), withA(cols[i][1], 230), withA(cols[i][2], 120), 0x00000000},
                    new float[]{0f, 0.12f, 0.24f, 0.36f, 0.48f});
            m.setRotate(rot, cx, cy);
            sg.setLocalMatrix(m);
            stroke.setShader(sg);
            stroke.setXfermode(add.getXfermode());
            oval.set(cx - rr, cy - rr * 0.82f, cx + rr, cy + rr * 0.82f);
            c.save();
            c.rotate(rot * 0.35f + i * 40, cx, cy);
            c.drawArc(oval, rot, sweep, false, stroke);
            c.restore();
            stroke.setXfermode(null);
        }
    }

    /** Bordo iridescente rotante + filo bianco sottile. */
    private void drawRim(Canvas c, float cx, float cy, float R) {
        SweepGradient sg = new SweepGradient(cx, cy,
                new int[]{CYAN, VIOLET, PINK, ORANGE, BLUE, CYAN}, null);
        m.setRotate((float) Math.toDegrees(spin * 0.8f), cx, cy);
        sg.setLocalMatrix(m);
        stroke.setShader(sg);
        stroke.setStrokeWidth(R * 0.045f);
        stroke.setAlpha((int) (120 + 110 * energy));
        c.drawCircle(cx, cy, R * 0.975f, stroke);
        stroke.setAlpha(255);
        stroke.setShader(null);
        stroke.setStrokeWidth(Math.max(1f, R * 0.012f));
        stroke.setColor(0x55FFFFFF);
        c.drawCircle(cx, cy, R, stroke);
    }

    /** Riflessi del vetro: lunetta in alto a sinistra e riflesso piccolo in basso a destra. */
    private void drawHighlights(Canvas c, float cx, float cy, float R) {
        oval.set(cx - R * 0.62f, cy - R * 0.82f, cx + R * 0.18f, cy - R * 0.30f);
        fill.setShader(new LinearGradient(0, oval.top, 0, oval.bottom,
                new int[]{0x80FFFFFF, 0x0CFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.save();
        c.rotate(-28, cx, cy);
        c.drawOval(oval, fill);
        c.restore();

        stroke.setShader(null);
        stroke.setColor(0x66FFFFFF);
        stroke.setStrokeWidth(R * 0.035f);
        oval.set(cx - R * 0.80f, cy - R * 0.80f, cx + R * 0.80f, cy + R * 0.80f);
        c.drawArc(oval, 20, 38, false, stroke);
        fill.setShader(null);
        fill.setColor(Color.WHITE);
        fill.setAlpha(190);
        c.drawCircle(cx - R * 0.42f, cy - R * 0.50f, R * 0.045f, fill);
        fill.setAlpha(255);
    }

    static int withA(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    static int lerp(int a, int b, float f) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * f) << 16)
                | ((int) (ag + (bg - ag) * f) << 8) | (int) (ab + (bb - ab) * f);
    }
}
