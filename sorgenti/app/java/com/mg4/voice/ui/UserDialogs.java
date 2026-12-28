// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Training;
import com.mg4.voice.svc.Updater;

import java.util.Map;

/** Finestre usate sia dalla schermata normale (HomeActivity) sia dalla modalita' tecnica (1.0). */
final class UserDialogs {

    private UserDialogs() {}

    /** Aggiornamenti: controlla l'ultima versione e, se c'e', la installa senza conferma. */
    static void update(final Activity a) { update(a, false); }

    /**
     * @param go true = l'utente ha già detto sì (domanda con la connessione dati): si installa subito.
     * 1.0.0-beta.23: in modalità officina niente aggiornamenti; con la connessione dati il messaggio dice i MB.
     */
    static void update(final Activity a, final boolean go) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (com.mg4.voice.svc.Officina.active(a)) {
            new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog()).setTitle("Aggiornamenti")
                    .setMessage(a.getString(com.mg4.voice.R.string.u_officina)).setPositiveButton("Chiudi", null).show();
            return;
        }
        final AlertDialog d = new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog()).setTitle("Aggiornamenti")
                .setMessage("Versione installata: " + Updater.currentVersion(a) + "\n\nControllo…")
                .setPositiveButton("Chiudi", null).create();
        d.show();
        new Thread(() -> {
            try {
                final Updater.Release r = Updater.latest(a);
                main.post(() -> {
                    if (!r.newer) { d.setMessage("Hai già l'ultima versione (" + r.tag + ")."); return; }
                    boolean data = Updater.network(a) == com.mg4.voice.svc.RegoleAggiornamento.DATI;
                    d.setMessage("Nuova versione " + r.tag + "\n\n" + (data && r.apkSize > 0
                            ? a.getString(com.mg4.voice.R.string.u_q_data, com.mg4.voice.svc.RegoleAggiornamento.mb(r.apkSize,
                                    a.getResources().getConfiguration().locale)) + "\n\n" : "") + r.notes);
                    Runnable inst = () -> new Thread(() ->
                            Updater.install(a, r, (t, busy) -> main.post(() -> d.setMessage(t))), "aggiorna").start();
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setText("Installa");
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> inst.run());
                    if (go) inst.run();
                });
            } catch (Exception e) {
                main.post(() -> d.setMessage("Controllo non riuscito: " + e.getMessage() + "\n(serve internet)"));
            }
        }, "aggiornamenti").start();
    }

    /** Sinonimi: "quando dico X intendo Y". */
    static void synonyms(final Activity a) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (24 * dp), (int) (12 * dp), (int) (24 * dp), (int) (4 * dp));
        box.addView(text(a, "Esempio: quando dico \"freschino\" intendo \"più freddo\". Anche a voce: "
                + "\"quando dico freschino intendo più freddo\". Tocca una riga per toglierla.", 17, VoiceTheme.c(0xB3FFFFFF)));
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, (int) (10 * dp), 0, (int) (10 * dp));
        box.addView(list);
        final EditText said = new EditText(a);
        said.setHint("quando dico…");
        said.setTextSize(20);
        said.setSingleLine(true);
        final EditText meant = new EditText(a);
        meant.setHint("intendo… (un comando, es. accendi il clima)");
        meant.setTextSize(20);
        meant.setSingleLine(true);
        box.addView(said);
        box.addView(meant);
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            list.removeAllViews();
            Map<String, String> m = Training.synonyms(a);
            if (m.isEmpty()) list.addView(text(a, "(nessun sinonimo)", 18, VoiceTheme.c(0xB3FFFFFF)));
            for (final Map.Entry<String, String> e : m.entrySet()) {
                TextView row = text(a, "“" + e.getKey() + "”  →  " + e.getValue(), 20, VoiceTheme.c(0xFFFFFFFF));
                row.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
                row.setOnClickListener(v -> { Training.removeSynonym(a, e.getKey()); refresh[0].run(); });
                list.addView(row);
            }
        };
        refresh[0].run();
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final AlertDialog d = new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog())
                .setTitle("Sinonimi").setView(sv)
                .setPositiveButton("Aggiungi", null).setNegativeButton("Chiudi", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String s1 = said.getText().toString().trim(), s2 = meant.getText().toString().trim();
            if (s1.isEmpty() || s2.isEmpty()) return;
            AssistantService.PhraseResult r = AssistantService.runPhrase(s2, false, false);
            if (r.kind == null || r.kind == com.mg4.voice.nlu.VoiceCommand.Kind.UNKNOWN) {
                new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog()).setTitle("Comando non capito")
                        .setMessage("\"" + s2 + "\" non è un comando che conosco. Prova con una frase dell'elenco dei comandi.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            Training.addSynonym(a, s1, s2);
            said.setText("");
            meant.setText("");
            refresh[0].run();
        }));
        d.show();
    }

    /**
     * 1.0.0-beta.8: frasi imparate in automatico ("a via" = "aria"): elenco, cancellazione di una (tocco sulla riga,
     * con conferma) o di tutte. In passato l'apprendimento aveva imparato frasi sbagliate.
     */
    static void learned(final Activity a) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (24 * dp), (int) (12 * dp), (int) (24 * dp), (int) (4 * dp));
        box.addView(text(a, "Quando non capisce e tu ripeti, l'assistente ricorda come ti ha sentito la prima volta. "
                + "Tocca una riga per cancellarla.", 17, VoiceTheme.c(0xB3FFFFFF)));
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, (int) (10 * dp), 0, (int) (10 * dp));
        box.addView(list);
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            list.removeAllViews();
            Map<String, String> m = Training.corrections(a);
            if (m.isEmpty()) list.addView(text(a, "(nessuna frase imparata)", 18, VoiceTheme.c(0xB3FFFFFF)));
            for (final Map.Entry<String, String> e : m.entrySet()) {
                TextView row = text(a, "“" + e.getKey() + "”  →  " + e.getValue(), 20, VoiceTheme.c(0xFFFFFFFF));
                row.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
                row.setOnClickListener(v -> new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog())
                        .setTitle("Cancellare questa frase?")
                        .setMessage("“" + e.getKey() + "” non verrà più capito come “" + e.getValue() + "”.")
                        .setPositiveButton("Cancella", (x, y) -> { Training.removeCorrection(a, e.getKey()); refresh[0].run(); })
                        .setNegativeButton("Annulla", null).show());
                list.addView(row);
            }
        };
        refresh[0].run();
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final AlertDialog d = new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog())
                .setTitle("Frasi imparate").setView(sv)
                .setNeutralButton("Cancella tutte", null).setNegativeButton("Chiudi", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (Training.corrections(a).isEmpty()) return;
            new com.mg4.voice.i18n.TrDialog(a, VoiceTheme.dialog())
                    .setTitle("Cancellare tutte le frasi imparate?")
                    .setMessage("I sinonimi scelti da te e la taratura del microfono restano.")
                    .setPositiveButton("Cancella tutte", (x2, y2) -> { Training.clearCorrections(a); refresh[0].run(); })
                    .setNegativeButton("Annulla", null).show();
        }));
        d.show();
    }

    private static TextView text(Activity a, String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }
}
