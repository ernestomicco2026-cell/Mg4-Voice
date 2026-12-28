// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Testo su "liquid glass" (0.8.3), al posto dei fumetti scuri:
 *  - dietro: la porzione di schermo sfocata che sta esattamente sotto il fumetto (foto del launcher, GlassBackdrop);
 *  - una tinta leggera (chiara per la frase detta, azzurra per la risposta) per leggere il testo bianco;
 *  - riflesso lucido in alto, bordo chiaro che sfuma (luce rifratta dal bordo del vetro), ombra interna in basso.
 * Senza foto dello schermo (firmware che non la consente) resta un vetro scuro trasparente con gli stessi riflessi.
 */
final class GlassText extends TextView {

    /** Foto sfocata dello schermo condivisa da tutti i fumetti della scheda (null = non disponibile). */
    static Bitmap backdrop;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF r = new RectF();
    private final Rect dst = new Rect();
    private final int[] loc = new int[2];
    private final int sw, sh;
    private final float radius;
    private final int tint;

    /** tint: colore ARGB della tinta del vetro; radiusPx: raggio degli angoli. */
    GlassText(Context c, int tint, float radiusPx) {
        super(c);
        this.tint = tint;
        this.radius = radiusPx;
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        sw = dm.widthPixels;
        sh = dm.heightPixels;
        stroke.setStyle(Paint.Style.STROKE);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float d = getResources().getDisplayMetrics().density;
        r.set(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(r, radius, radius, Path.Direction.CW);
        int save = c.save();
        c.clipPath(clip);

        // 1) cio' che sta dietro, sfocato
        Bitmap b = backdrop;
        if (b != null && !b.isRecycled()) {
            getLocationOnScreen(loc);
            dst.set(-loc[0], -loc[1], sw - loc[0], sh - loc[1]);
            p.setShader(null);
            p.setAlpha(255);
            c.drawBitmap(b, null, dst, p);
        }
        // 2) tinta del vetro (piu' coprente senza foto dello schermo)
        p.setShader(null);
        p.setColor(b != null ? tint : withAlpha(tint, Math.min(255, ((tint >>> 24) * 2))));
        c.drawRect(r, p);
        // 3) riflesso lucido nella meta' alta
        p.setShader(new LinearGradient(0, 0, 0, h * 0.55f, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(r, p);
        // 4) ombra interna in basso (spessore del vetro)
        p.setShader(new LinearGradient(0, h * 0.6f, 0, h, 0x00000000, 0x26000000, Shader.TileMode.CLAMP));
        c.drawRect(r, p);
        p.setShader(null);
        c.restoreToCount(save);

        // 5) bordo: luce rifratta, chiara in alto a sinistra e quasi invisibile in basso a destra
        float sw2 = Math.max(1.5f, 1.6f * d);
        stroke.setStrokeWidth(sw2);
        stroke.setShader(new LinearGradient(0, 0, w * 0.6f, h, new int[]{0xCCFFFFFF, 0x40FFFFFF, 0x1AFFFFFF},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        r.inset(sw2 / 2, sw2 / 2);
        c.drawRoundRect(r, radius, radius, stroke);
        // filo luminoso sottile in alto (il "bordo liquido")
        stroke.setStrokeWidth(Math.max(1f, d));
        stroke.setShader(new LinearGradient(0, 0, w, 0, new int[]{0x00FFFFFF, 0xB3FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        c.drawLine(radius, sw2, w - radius, sw2, stroke);
        stroke.setShader(null);

        super.onDraw(c);   // il testo sopra il vetro
    }

    private static int withAlpha(int color, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (color & 0x00FFFFFF); }
}
