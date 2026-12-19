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
            o.error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        o.ms = System.currentTimeMillis() - t0;
        log(origin, "action", i, o);
        return o;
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
