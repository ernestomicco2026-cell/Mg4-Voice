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
    static void update(final Activity a) {
        final Handler main = new Handler(Looper.getMainLooper());
        final AlertDialog d = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Aggiornamenti")
                .setMessage("Versione installata: " + Updater.currentVersion(a) + "\n\nControllo…")
                .setPositiveButton("Chiudi", null).create();
        d.show();
        new Thread(() -> {
            try {
                final Updater.Release r = Updater.latest(a);
                main.post(() -> {
                    if (!r.newer) { d.setMessage("Hai già l'ultima versione (" + r.tag + ")."); return; }
                    d.setMessage("Nuova versione " + r.tag + "\n\n" + r.notes);
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setText("Installa");
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> new Thread(() ->
                            Updater.install(a, r, (t, busy) -> main.post(() -> d.setMessage(t))), "aggiorna").start());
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
                + "\"quando dico freschino intendo più freddo\". Tocca una riga per toglierla.", 17, 0xB3FFFFFF));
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
            if (m.isEmpty()) list.addView(text(a, "(nessun sinonimo)", 18, 0xB3FFFFFF));
            for (final Map.Entry<String, String> e : m.entrySet()) {
                TextView row = text(a, "“" + e.getKey() + "”  →  " + e.getValue(), 20, 0xFFFFFFFF);
                row.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
                row.setOnClickListener(v -> { Training.removeSynonym(a, e.getKey()); refresh[0].run(); });
                list.addView(row);
            }
        };
        refresh[0].run();
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final AlertDialog d = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sinonimi").setView(sv)
                .setPositiveButton("Aggiungi", null).setNegativeButton("Chiudi", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String s1 = said.getText().toString().trim(), s2 = meant.getText().toString().trim();
            if (s1.isEmpty() || s2.isEmpty()) return;
            AssistantService.PhraseResult r = AssistantService.runPhrase(s2, false, false);
            if (r.kind == null || r.kind == com.mg4.voice.nlu.VoiceCommand.Kind.UNKNOWN) {
                new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Comando non capito")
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

    private static TextView text(Activity a, String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }
}
