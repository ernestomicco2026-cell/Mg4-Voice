// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RenderScript;
import android.renderscript.ScriptIntrinsicBlur;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import com.mg4.voice.svc.Diag;

import java.lang.reflect.Method;

/**
 * Vetro smerigliato: fotografa lo schermo (il launcher) un attimo prima che compaia l'overlay e lo sfoca,
 * cosi' sotto la sfera si vede il launcher come attraverso un vetro.
 *
 * Android 9 non sa sfocare "dal vivo" cio' che sta sotto una finestra. Per la foto si usa
 * SurfaceControl.screenshot (API nascosta, consentita alle app firmate con la chiave di piattaforma che
 * hanno READ_FRAME_BUFFER). Se non e' disponibile restituisce null e l'overlay usa un vetro scuro trasparente.
 */
final class GlassBackdrop {

    private GlassBackdrop() {}

    private static Boolean works;   // null = non ancora provato

    static Bitmap capture(Context c) {
        if (Boolean.FALSE.equals(works)) return null;
        long t0 = System.currentTimeMillis();
        try {
            WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            int w = dm.widthPixels, h = dm.heightPixels;
            // foto ridotta a 1/6: piu' veloce e gia' meta' del lavoro di sfocatura
            int sw = Math.max(32, w / 6), sh = Math.max(32, h / 6);
            Class<?> sc = Class.forName("android.view.SurfaceControl");
            Method shot = sc.getMethod("screenshot", Rect.class, int.class, int.class, int.class);
            Bitmap hw = (Bitmap) shot.invoke(null, new Rect(0, 0, w, h), sw, sh, 0);
            if (hw == null) throw new IllegalStateException("screenshot null");
            Bitmap small = hw.copy(Bitmap.Config.ARGB_8888, true);
            hw.recycle();
            Bitmap out = blur(c, small, 18f);
            out = blur(c, out, 18f);
            if (works == null) Diag.event("overlay", "vetro smerigliato attivo (" + sw + "x" + sh + ", "
                    + (System.currentTimeMillis() - t0) + " ms)");
            works = true;
            return out;
        } catch (Throwable e) {
            if (works == null) Diag.event("overlay", "vetro smerigliato non disponibile, uso il vetro scuro: " + e);
            works = false;
            return null;
        }
    }

    private static Bitmap blur(Context c, Bitmap src, float radius) {
        RenderScript rs = RenderScript.create(c);
        try {
            Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
            Allocation in = Allocation.createFromBitmap(rs, src);
            Allocation o = Allocation.createFromBitmap(rs, out);
            ScriptIntrinsicBlur b = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
            b.setRadius(Math.min(25f, radius));
            b.setInput(in);
            b.forEach(o);
            o.copyTo(out);
            in.destroy();
            o.destroy();
            b.destroy();
            return out;
        } finally {
            rs.destroy();
        }
    }
}
