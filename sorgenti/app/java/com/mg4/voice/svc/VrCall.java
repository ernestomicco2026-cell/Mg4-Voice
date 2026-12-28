// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Intent;
import android.os.Bundle;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Chiamate a VrSpeechService con log automatico: cosa si invia (azione + extra), esito, codice,
 * dati ricevuti e tempo di risposta. Da usare fuori dal thread principale.
 */
public final class VrCall {

    private VrCall() {}

    /** Esito completo, anche quando il servizio non risponde. */
    public static final class Outcome {
        public Vr.Result result;   // null se nessuna risposta
        public long ms;
        public String error;       // eccezione o timeout
        public boolean ok() { return result != null && result.success && error == null; }
        public String describe() {
            if (error != null) return error + " (" + ms + " ms)";
            if (result == null) return "nessun risultato (" + ms + " ms)";
            return result.describe() + " (" + ms + " ms)";
        }
    }

    /** Assicura il collegamento al servizio, aspettando fino a waitMs. */
    public static boolean ensureBound(Vr vr, long waitMs) {
        if (vr.isConnected()) return true;
        boolean b = vr.bind();
        long end = System.currentTimeMillis() + waitMs;
        while (!vr.isConnected() && System.currentTimeMillis() < end) {
            try { Thread.sleep(50); } catch (InterruptedException e) { break; }
        }
        boolean ok = vr.isConnected();
        Diag.put("vr.collegato", ok ? "sì" : (b ? "bind accettato ma servizio non risponde" : "bind rifiutato (servizio assente?)"));
        return ok;
    }

    /**
     * Letture get.*: sul firmware doSyncAction e' vuoto (restituisce sempre null), quindi anche le letture
     * passano da doAction e il valore arriva nel Bundle della callback.
     */
    public static Outcome sync(Vr vr, Intent i, String origin) {
        return action(vr, i, origin, 2500);
    }

    /** doAction con attesa della callback (timeout). */
    public static Outcome action(Vr vr, Intent i, String origin, long timeoutMs) {
        final Outcome o = new Outcome();
        final CountDownLatch done = new CountDownLatch(1);
        long t0 = System.currentTimeMillis();
        try {
            if (!ensureBound(vr, 3000)) throw new IllegalStateException("VrSpeechService non collegato");
            String a = i.getAction() == null ? "" : i.getAction();
            if (a.startsWith(Vr.ACTION + "music.") || a.startsWith(Vr.ACTION + "radio.")) {
                try { vr.offlineCommandNotify(); } catch (Throwable e) { Diag.error("vr", "offlineCommandNotify: " + e); }
            }
            vr.doAction(i, r -> { o.result = r; done.countDown(); });
            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS) && o.result == null)
                o.error = "nessuna callback entro " + timeoutMs + " ms (comando forse eseguito comunque)";
        } catch (Throwable e) {
            if (isNoStation(i.getAction(), e)) o.result = noStation();
            else o.error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        o.ms = System.currentTimeMillis() - t0;
        blowFallback(i, o);
        log(origin, "action", i, o);
        return o;
    }

    /**
     * 1.0.0-beta.14 (log di 6 auto, fino al 01/12): senza una stazione corrente il servizio radio SAIC risponde a
     * get.radio.is.saved con una NullPointerException su RadioBean.isCollection(). Non e' un errore: non c'e' nessuna
     * stazione. Solo Java puro, provata nella build.
     */
    public static boolean isNoStation(String action, Throwable e) {
        if (action == null || !action.endsWith("get.radio.is.saved") || !(e instanceof NullPointerException)) return false;
        String m = e.getMessage();
        return m == null || m.contains("RadioBean") || m.contains("isCollection");
    }

    /**
     * 1.0.0-beta.15 (log 12/2026: 300 "get.ac.blow.cur.mode → FALLITO (code=1)" su 8 auto SWI68): il servizio vocale
     * non sa nominare le direzioni "tutte e tre" e "viso+parabrezza". Se fallisce, la direzione si legge dal servizio
     * clima (come MG4 Clima): la lettura riesce e nel log c'e' da dove viene.
     */
    public static volatile java.util.concurrent.Callable<Integer> blowerMode;

    private static void blowFallback(Intent i, Outcome o) {
        String a = i.getAction();
        if (a == null || !a.endsWith("get.ac.blow.cur.mode")) return;
        if (o.result != null && o.result.success) return;
        int m = -1;
        try { java.util.concurrent.Callable<Integer> c = blowerMode; if (c != null) m = c.call(); } catch (Throwable ignored) {}
        String name = com.mg4.voice.car.VehicleApi.blowName(m);
        Vr.Result r = new Vr.Result();
        r.success = name != null;
        r.errorCode = name != null ? 0 : (o.result != null ? o.result.errorCode : 1);
        r.data = new Bundle();
        r.data.putString("blow_mode", name != null ? name + " (dal servizio clima)" : "non disponibile su questa auto");
        if (name == null) r.success = true;   // non e' un errore: l'auto non lo dice, si scrive "non disponibile"
        o.result = r;
        o.error = null;
    }

    /** Risposta al posto dell'eccezione: lettura riuscita, "nessuna stazione". */
    private static Vr.Result noStation() {
        Vr.Result r = new Vr.Result();
        r.success = true;
        r.errorCode = 0;
        r.data = new Bundle();
        r.data.putString("is_saved", "nessuna stazione");
        return r;
    }

    static void log(String origin, String kind, Intent i, Outcome o) {
        String line = origin + " " + kind + " " + describe(i) + " → " + o.describe();
        if (o.error != null || (o.result != null && !o.result.success)) Diag.error("vr", line);
        else Diag.event("vr", line);
        if (o.result != null && o.result.data != null && !o.result.data.isEmpty()) {
            String a = i.getAction() == null ? "?" : i.getAction().replace(Vr.ACTION, "");
            Diag.put("auto." + a, o.result.describe());
        }
    }

    public static String describe(Intent i) {
        StringBuilder sb = new StringBuilder(i.getAction() == null ? "?" : i.getAction().replace(Vr.ACTION, ""));
        Bundle b = i.getExtras();
        if (b != null && !b.isEmpty()) {
            sb.append(" {");
            boolean first = true;
            for (String k : b.keySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(k.replace(Vr.EXTRA, "")).append('=').append(String.valueOf(b.get(k)));
            }
            sb.append('}');
        }
        return sb.toString();
    }
}
