package com.mg4.voice.svc;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 1.0.0-beta.18 (issue #3: "l'app va in crash all'avvio"): avvio protetto.
 * <p>
 * Ogni passo dell'avvio passa da {@link #step}: se va in errore si scrive una riga avvio.errore con il punto e la
 * classe dell'errore (mai il messaggio, che potrebbe contenere dati) e l'app continua con quello che c'e'.
 * I passi con codice nativo (voce Piper, modello di riconoscimento) si segnano con {@link #mark}: se il processo muore
 * li' dentro (crash nativo, che nessun try/catch prende), al prossimo avvio il segno e' ancora sul disco e si sa dove;
 * dopo due volte di fila quel passo si salta (voce di sistema / pacchetto della lingua da riscaricare).
 * Tutto su file semplici: niente SharedPreferences (all'accensione possono non essere ancora leggibili).
 */
public final class Avvio {

    private Avvio() {}

    private static final String MARK = "avvio.punto";
    private static final String HIST = "avvio.storia";
    private static final int KEEP = 10;

    /** Errori di questo avvio (punto · classe), per verifica.avvio e la schermata principale. */
    public static final List<String> errors = Collections.synchronizedList(new ArrayList<>());

    /** Esegue un passo dell'avvio; false se e' andato in errore (gia' scritto nel log). */
    public static boolean step(String where, Runnable r) {
        try {
            r.run();
            return true;
        } catch (Throwable e) {
            error(where, e);
            return false;
        }
    }

    public static void error(String where, Throwable e) {
        String v = where + " · " + e.getClass().getSimpleName();
        if (errors.size() < 30) errors.add(v);
        try { Diag.event("avvio.errore", v); } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ passi con codice nativo

    /** Segna l'inizio di un passo con codice nativo ("voce", "riconoscimento"). */
    public static void mark(Context c, String point) {
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), MARK + "." + point))) {
            o.write(String.valueOf(System.currentTimeMillis()).getBytes("UTF-8"));
        } catch (Throwable ignored) {}
    }

    /** Il passo e' finito (bene o con un errore preso): il segno si toglie e il conteggio dei crash si azzera. */
    public static void unmark(Context c, String point) {
        try {
            //noinspection ResultOfMethodCallIgnored
            new File(c.getFilesDir(), MARK + "." + point).delete();
            //noinspection ResultOfMethodCallIgnored
            new File(c.getFilesDir(), MARK + "." + point + ".n").delete();
        } catch (Throwable ignored) {}
    }

    /**
     * Da chiamare una volta all'inizio dell'avvio: se il segno di un passo e' rimasto, l'avvio precedente e' morto
     * li' dentro. Restituisce quante volte di fila (0 = nessun crash in quel passo).
     */
    public static int deaths(Context c, String point) {
        try {
            File m = new File(c.getFilesDir(), MARK + "." + point);
            File n = new File(c.getFilesDir(), MARK + "." + point + ".n");
            if (!m.exists()) return 0;
            int k = 1;
            try { k = Integer.parseInt(read(n).trim()) + 1; } catch (Throwable ignored) {}
            try (FileOutputStream o = new FileOutputStream(n)) { o.write(String.valueOf(k).getBytes("UTF-8")); }
            //noinspection ResultOfMethodCallIgnored
            m.delete();
            Diag.event("avvio.errore", point + " · crash nativo all'avvio precedente (" + k + " di fila)");
            record(c, "crash " + point);
            return k;
        } catch (Throwable e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ storia per verifica.avvio

    /** Aggiunge l'esito di un avvio ("ok", "errori 2", "crash voce", "crash java"). */
    public static void record(Context c, String outcome) {
        try {
            if (c == null) return;
            File f = new File(c.getFilesDir(), HIST);
            List<String> l = new ArrayList<>();
            if (f.exists()) for (String s : read(f).split("\n")) if (!s.trim().isEmpty()) l.add(s.trim());
            l.add(outcome);
            while (l.size() > KEEP) l.remove(0);
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(String.join("\n", l).getBytes("UTF-8")); }
        } catch (Throwable ignored) {}
    }

    /** verifica.avvio: ultimi avvii senza crash? */
    public static String check(Context c) {
        try {
            File f = new File(c.getFilesDir(), HIST);
            if (!f.exists()) return "✓ primo avvio registrato";
            String[] l = read(f).split("\n");
            int crash = 0;
            String lastBad = null;
            for (String s : l) if (s.startsWith("crash")) { crash++; lastBad = s; }
            int n = l.length;
            String now = errors.isEmpty() ? "" : " · errori presi in questo avvio: " + errors.size() + " (primo: " + errors.get(0) + ")";
            if (crash == 0) return "✓ ultimi " + n + " avvii senza crash" + now;
            return "✗ " + crash + " crash negli ultimi " + n + " avvii (ultimo: " + lastBad + ")" + now;
        } catch (Throwable e) {
            return "non disponibile: " + e.getClass().getSimpleName();
        }
    }

    private static String read(File f) throws java.io.IOException {
        try (FileInputStream in = new FileInputStream(f)) { return new String(Packs.readAll(in), "UTF-8"); }
    }
}
