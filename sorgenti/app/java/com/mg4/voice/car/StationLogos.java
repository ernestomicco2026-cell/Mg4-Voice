// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.car;

import android.content.Context;
import android.graphics.Bitmap;

/** Versione ridotta di StationLogos del launcher: MG4 Voce non mostra loghi, servono solo le chiavi. */
public final class StationLogos {
    private Runnable onUpdate;
    public StationLogos(Context c) {}
    public void setOnUpdate(Runnable r) { onUpdate = r; }
    public Bitmap get(String key, String name) { return null; }
    public void put(String key, Bitmap b) {}

    public static String key(int band, long sid, int khz, String name) {
        if (band == MediaClient.BAND_DAB && sid > 0) return "dab_" + Long.toHexString(sid);
        String n = norm(name);
        return n.isEmpty() ? "fm_" + khz : "fm_" + n;
    }

    public static String norm(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
