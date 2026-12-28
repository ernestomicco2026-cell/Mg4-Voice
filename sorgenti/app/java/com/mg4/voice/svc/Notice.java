// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.net.HttpURLConnection;

/**
 * 1.0.0-beta.9: avviso a distanza, nato dal crash della beta.8 (108). Legge avviso.json dal repository pubblico e,
 * se la versione installata e' piu' vecchia di "sotto", mostra un riquadro in sovraimpressione (lo stesso delle
 * novita') con titolo e testo nella lingua dell'app; se la lingua manca usa l'inglese, poi l'italiano.
 * Ogni avviso si mostra una sola volta: dopo l'OK sparisce e non torna (per un avviso nuovo serve un "id" nuovo). Si controlla insieme agli aggiornamenti (2 minuti dopo l'avvio e poi
 * ogni 6 ore), mai durante una conversazione.
 *
 * avviso.json: {"id": "beta9", "sotto": "1.0.0-beta.9", "titolo": {"it": "...", "en": "..."}, "testo": {...}}
 * Per spegnerlo: "sotto" vuoto, oppure si toglie il file.
 */
public final class Notice {

    private static final String URL = "https://raw.githubusercontent.com/" + Updater.REPO + "/main/avviso.json";

    private Notice() {}

    public static void check(final Context c, final Updater.BooleanSupplier idle) {
        new Thread(() -> {
            try {
                HttpURLConnection con = Packs.open(URL);
                int code = con.getResponseCode();
                if (code != 200) { con.disconnect(); Diag.put("avviso", "nessuno (HTTP " + code + ")"); return; }
                JSONObject o = new JSONObject(new String(Packs.readAll(con.getInputStream()), "UTF-8"));
                con.disconnect();
                String below = o.optString("sotto", "").trim(), id = o.optString("id", below);
                String cur = Updater.currentVersion(c);
                if (below.isEmpty() || Updater.compare(cur, below) >= 0) { Diag.put("avviso", "nessuno per " + cur); return; }
                SharedPreferences sp = c.getSharedPreferences("mg4voice_update", Context.MODE_PRIVATE);
                if (id.equals(sp.getString("notice_shown", ""))) return;
                if (!idle.get()) return;
                String lang = new Prefs(c).lang();
                String title = pick(o.optJSONObject("titolo"), lang), text = pick(o.optJSONObject("testo"), lang);
                if (text.isEmpty()) return;
                sp.edit().putString("notice_shown", id).apply();
                Diag.event("avviso", "mostrato \"" + id + "\" (versione " + cur + ", sotto " + below + ")");
                c.startActivity(new Intent(c, com.mg4.voice.ui.WhatsNewActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("title", title).putExtra("notes", text).putExtra("version", cur));
            } catch (Throwable e) {
                if (!Diag.netFail("avviso", e)) Diag.put("avviso", "controllo non riuscito (" + e.getClass().getSimpleName() + ")");
            }
        }, "avviso").start();
    }

    private static String pick(JSONObject m, String lang) {
        if (m == null) return "";
        String s = m.optString(lang, "");
        if (s.isEmpty()) s = m.optString("en", "");
        if (s.isEmpty()) s = m.optString("it", "");
        return s;
    }
}
