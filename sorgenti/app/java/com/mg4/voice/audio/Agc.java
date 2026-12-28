// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

/**
 * Guadagno automatico semplice per il microfono dell'auto: dal log della verifica (20/10) la sorgente
 * VOICE_RECOGNITION arriva molto bassa (picco ~700 su 32767) e anche MIC e' debole (~2000).
 * Porta il parlato verso un picco di circa 12000, con guadagno da 1x a 6x, che sale piano e scende in fretta
 * (niente "pompaggio" sul rumore e niente distorsione sulle parole forti).
 */
final class Agc {
    private static final float TARGET = 12000f, MAX_GAIN = 6f;
    private float env = 1500f, gain = 2f;

    Agc() { this(2f); }
    /** Guadagno di partenza dalla calibrazione dell'addestramento. */
    Agc(float start) { gain = Math.max(1f, Math.min(MAX_GAIN, start)); env = TARGET / gain; }

    void process(short[] b, int n) {
        int peak = 1;
        for (int i = 0; i < n; i++) { int a = Math.abs(b[i]); if (a > peak) peak = a; }
        env = peak > env ? peak : env * 0.97f + peak * 0.03f;
        float want = Math.max(1f, Math.min(MAX_GAIN, TARGET / Math.max(env, 400f)));
        gain += (want - gain) * (want < gain ? 0.5f : 0.05f);
        if (gain <= 1.01f) return;
        for (int i = 0; i < n; i++) {
            int v = Math.round(b[i] * gain);
            b[i] = (short) (v > 32767 ? 32767 : v < -32768 ? -32768 : v);
        }
    }

    float gain() { return gain; }
}
