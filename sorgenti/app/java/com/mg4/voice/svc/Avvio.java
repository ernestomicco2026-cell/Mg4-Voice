// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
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

    /**
     * Segna l'inizio di un passo con codice nativo ("voce", "riconoscimento").
     * 1.0.0-beta.19: nel segno anche l'avvio dell'auto (boot_id), il tempo dall'accensione e il processo, per non
     * scambiare per un crash un'auto spenta durante il caricamento (auto 740844a3 del 08/12) o un riavvio del servizio.
     */
    public static void mark(Context c, String point) {
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), MARK + "." + point))) {
            o.write(markLine(System.currentTimeMillis(), elapsed(), bootId(), myPid()).getBytes("UTF-8"));
            try { o.getFD().sync(); } catch (Throwable ignored) {}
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
     * Da chiamare una volta all'inizio dell'avvio: se il segno di un passo e' rimasto ed e' di un altro processo dello
     * stesso avvio dell'auto, quel processo e' morto li' dentro. Restituisce quante volte di fila (0 = nessun crash).
     * 1.0.0-beta.19: un segno di un avvio dell'auto precedente (auto spenta, cancellazione persa dal disco) o di un
     * formato vecchio non conta: si toglie e si scrive solo una riga [avvio].
     */
    public static int deaths(Context c, String point) {
        try {
            File m = new File(c.getFilesDir(), MARK + "." + point);
            File n = new File(c.getFilesDir(), MARK + "." + point + ".n");
            if (!m.exists()) return 0;
            String nowBoot = bootId();
            long nowEl = elapsed();
            String why = judge(read(m), nowBoot, nowEl, myPid());
            if (STILL_LOADING.equals(why)) return 0;   // stesso processo: il caricamento e' ancora in corso
            if (why != null) {
                //noinspection ResultOfMethodCallIgnored
                m.delete();
                //noinspection ResultOfMethodCallIgnored
                n.delete();
                Diag.event("avvio", point + " · segno rimasto non contato come crash: " + why);
                record(c, "interrotto " + point);
                return 0;
            }
            String prev = "";
            try { if (n.exists()) prev = read(n); } catch (Throwable ignored) {}
            int k = nextCount(prev, nowBoot, nowEl);
            try (FileOutputStream o = new FileOutputStream(n)) {
                o.write((k + " " + nowEl + " " + nowBoot).getBytes("UTF-8"));
                try { o.getFD().sync(); } catch (Throwable ignored) {}
            }
            //noinspection ResultOfMethodCallIgnored
            m.delete();
            Diag.event("avvio.errore", point + " · crash nativo all'avvio precedente (" + k + " di fila)");
            record(c, "crash nativo " + point);
            return k;
        } catch (Throwable e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ 1.0.0-beta.19: lettura dei segni (prove nello SmokeTest)

    /** Risposta di {@link #judge} quando il segno e' di questo stesso processo. */
    public static final String STILL_LOADING = "caricamento ancora in corso in questo processo";
    /** Senza boot_id: un segno conta solo se e' di meno di 30 minuti dopo l'accensione rispetto a ora. */
    static final long SAME_BOOT_MAX_MS = 30L * 60_000L;

    /** Contenuto del segno: v19 ora_ms ms_dall_accensione pid boot_id. */
    public static String markLine(long wall, long elapsed, String boot, int pid) {
        return "v19 " + wall + " " + elapsed + " " + pid + " " + (boot == null || boot.isEmpty() ? "-" : boot);
    }

    /**
     * null = crash vero (segno di un altro processo dello stesso avvio dell'auto); altrimenti il motivo per cui non conta.
     */
    public static String judge(String mark, String nowBoot, long nowElapsed, int nowPid) {
        String[] p = mark == null ? new String[0] : mark.trim().split("\\s+");
        if (p.length < 5 || !"v19".equals(p[0])) return "segno di una versione vecchia (senza avvio dell'auto)";
        long el;
        int pid;
        try { el = Long.parseLong(p[2]); pid = Integer.parseInt(p[3]); } catch (Throwable e) { return "segno illeggibile"; }
        String boot = "-".equals(p[4]) ? "" : p[4];
        if (!sameBoot(boot, el, nowBoot, nowElapsed)) return "auto spenta o riavviata durante il caricamento";
        if (pid == nowPid) return STILL_LOADING;
        return null;
    }

    /** Conteggio dei crash di fila: si somma solo a quelli dello stesso avvio dell'auto. */
    public static int nextCount(String prev, String nowBoot, long nowElapsed) {
        try {
            String[] p = prev == null ? new String[0] : prev.trim().split("\\s+");
            if (p.length < 2) return 1;
            int k = Integer.parseInt(p[0]);
            long el = Long.parseLong(p[1]);
            String boot = p.length > 2 ? p[2] : "";
            return sameBoot(boot, el, nowBoot, nowElapsed) ? k + 1 : 1;
        } catch (Throwable e) {
            return 1;
        }
    }

    static boolean sameBoot(String boot, long el, String nowBoot, long nowEl) {
        if (boot != null && !boot.isEmpty() && nowBoot != null && !nowBoot.isEmpty()) return boot.equals(nowBoot);
        return nowEl >= el && nowEl - el < SAME_BOOT_MAX_MS;
    }

    private static String bootId() {
        try { return read(new File("/proc/sys/kernel/random/boot_id")).trim(); } catch (Throwable e) { return ""; }
    }

    private static long elapsed() {
        try { return android.os.SystemClock.elapsedRealtime(); } catch (Throwable e) { return 0L; }
    }

    private static int myPid() {
        try { return android.os.Process.myPid(); } catch (Throwable e) { return 0; }
    }

    // ------------------------------------------------------------------ storia per verifica.avvio

    /** Aggiunge l'esito di un avvio ("ok", "errori 2", "crash nativo voce", "crash java", "interrotto voce"). */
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
            int cut = 0;
            // 1.0.0-beta.19: "crash voce" / "crash riconoscimento" scritti dalla beta.18 potevano essere falsi allarmi
            // (auto spenta durante il caricamento): contano solo "crash java" e "crash nativo …"
            for (String s : l) {
                if (s.startsWith("crash java") || s.startsWith("crash nativo")) { crash++; lastBad = s; }
                else if (s.startsWith("interrotto")) cut++;
            }
            int n = l.length;
            String now = errors.isEmpty() ? "" : " · errori presi in questo avvio: " + errors.size() + " (primo: " + errors.get(0) + ")";
            String cuts = cut == 0 ? "" : " · " + cut + " caricamenti interrotti (auto spenta), non contati";
            if (crash == 0) return "✓ ultimi " + n + " avvii senza crash" + cuts + now;
            return "✗ " + crash + " crash negli ultimi " + n + " avvii (ultimo: " + lastBad + ")" + cuts + now;
        } catch (Throwable e) {
            return "non disponibile: " + e.getClass().getSimpleName();
        }
    }

    private static String read(File f) throws java.io.IOException {
        try (FileInputStream in = new FileInputStream(f)) { return new String(Packs.readAll(in), "UTF-8"); }
    }
}
