// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;

/**
 * Mostra la porzione di schermo (gia' sfocata) che sta esattamente dietro questa vista: la foto del
 * launcher viene stirata a tutto schermo e spostata della posizione della vista, cosi' la scheda
 * sembra un vetro smerigliato appoggiato sopra.
 */
final class BackdropView extends View {

    private final Bitmap bmp;
    private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Rect dst = new Rect();
    private final int[] loc = new int[2];
    private final int sw, sh;

    BackdropView(Context c, Bitmap blurredScreen) {
        super(c);
        bmp = blurredScreen;
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        sw = dm.widthPixels;
        sh = dm.heightPixels;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (bmp == null) return;
        getLocationOnScreen(loc);
        dst.set(-loc[0], -loc[1], sw - loc[0], sh - loc[1]);
        c.drawBitmap(bmp, null, dst, p);
    }
}
