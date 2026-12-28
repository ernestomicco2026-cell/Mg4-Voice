// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.app.Activity;
import android.view.View;

/**
 * Schermo intero come MG4 Launcher (SWI68 SAIC 1.0+): nasconde barra di stato e dock MG. Su SWI68 la SystemUI SAIC
 * segue i flag standard; se le barre ricompaiono (popup, trascinamento dal bordo) si rinascondono dopo 2,5 s.
 */
final class Immersive {
    private Immersive() {}

    static final int FLAGS = View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;

    static void apply(final Activity a) {
        final View d = a.getWindow().getDecorView();
        if (d.getSystemUiVisibility() != FLAGS) d.setSystemUiVisibility(FLAGS);
        d.setOnSystemUiVisibilityChangeListener(vis -> {
            if ((vis & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0)
                d.postDelayed(() -> { if (d.getSystemUiVisibility() != FLAGS) d.setSystemUiVisibility(FLAGS); }, 2500);
        });
    }
}
