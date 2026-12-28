// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;

/**
 * 1.0.0-beta.8: chiamata vera dal telefono collegato in Bluetooth.
 *
 * Log 5-7/11 (SWI132): "ERRORE phone.call.num: ActivityNotFoundException ... act=android.intent.action.CALL" 97 volte:
 * l'auto non ha il compositore di Android. Le app telefono originali (BTCall_my24_ll SWI132, btcallservice SWI68)
 * chiamano con TelecomManager.placeCall(tel:numero), con l'account del telefono Bluetooth
 * (HfpClientConnectionService) negli extra. Qui si fa lo stesso, in ordine:
 *  1) TelecomManager.placeCall con l'account HFP (come BTCall SWI132);
 *  2) solo SWI69/SWI132: il servizio dell'app telefono originale (azione com.saicmotor.btphone.call.number, extra "number");
 *  3) ultimo tentativo: Intent ACTION_CALL, se qualcuno lo gestisce.
 * Dopo ogni tentativo si aspetta che la chiamata parta davvero (TelecomManager.isInCall o modalita' audio "in chiamata"):
 * solo allora si risponde "Chiamo ...".
 */
public final class Phone {

    private Phone() {}

    /** Esito della chiamata: partita davvero, con quale metodo, e cosa e' andato storto. */
    public static final class Outcome {
        public boolean started;
        public String method = "", why = "";
    }

    /** Quanto si aspetta che la chiamata parta (ms). */
    static final long START_WAIT_MS = 5000;

    /** Bloccante: da chiamare fuori dal thread principale. */
    /**
     * 1.0.0-beta.11 (log SWI68 del 9/11: "rubrica: 0 numeri" con bt_connect_status=false): c'e' un telefono collegato
     * per le chiamate? TRUE/FALSE se si capisce, null se non si sa (allora si prova comunque).
     * Si guarda l'account Bluetooth di Telecom (HfpClientConnectionService, c'e' solo con il telefono collegato) e il
     * profilo HFP client (16) dell'adattatore Bluetooth.
     */
    public static Boolean connected(Context ctx) {
        Boolean acc = null, prof = null;
        try {
            android.telecom.TelecomManager tm = (android.telecom.TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            java.util.List<android.telecom.PhoneAccountHandle> l = tm != null ? tm.getCallCapablePhoneAccounts() : null;
            if (l != null) {
                acc = false;
                for (android.telecom.PhoneAccountHandle h : l)
                    if (h.getComponentName() != null && h.getComponentName().flattenToShortString().contains("HfpClientConnectionService")) acc = true;
            }
        } catch (Throwable ignored) {}
        try {
            android.bluetooth.BluetoothAdapter ba = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ba != null) prof = !ba.isEnabled() ? Boolean.FALSE
                    : ba.getProfileConnectionState(16) == android.bluetooth.BluetoothProfile.STATE_CONNECTED;
        } catch (Throwable ignored) {}
        Boolean r = Boolean.TRUE.equals(acc) || Boolean.TRUE.equals(prof) ? Boolean.TRUE
                : (acc == null && prof == null ? null : Boolean.FALSE);
        Diag.put("telefono.collegato", (r == null ? "non si sa" : r ? "sì" : "no")
                + " (account Bluetooth: " + (acc == null ? "?" : acc ? "sì" : "no") + ", profilo HFP: " + (prof == null ? "?" : prof ? "collegato" : "scollegato") + ")");
        return r;
    }

    public static Outcome dial(Context ctx, String number) {
        Outcome o = new Outcome();
        String num = number == null ? "" : number.replaceAll("[^0-9+*#]", "");
        if (num.length() < 3) { o.why = "numero non valido"; return o; }
        Perms.grantAll(ctx);
        StringBuilder why = new StringBuilder();
        if (inCall(ctx)) { o.why = "c'è già una chiamata in corso"; return o; }

        // 1) TelecomManager.placeCall con l'account del telefono Bluetooth
        try {
            android.telecom.TelecomManager tm = (android.telecom.TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            if (tm == null) why.append("telecom assente; ");
            else {
                Bundle extras = new Bundle();
                String acc = "nessun account";
                try {
                    java.util.List<android.telecom.PhoneAccountHandle> l = tm.getCallCapablePhoneAccounts();
                    if (l != null) {
                        acc = l.size() + " account";
                        for (android.telecom.PhoneAccountHandle h : l) {
                            String cn = h.getComponentName() != null ? h.getComponentName().flattenToShortString() : "";
                            if (cn.contains("HfpClientConnectionService")) {
                                extras.putParcelable(android.telecom.TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h);
                                acc = "account Bluetooth " + cn;
                                break;
                            }
                        }
                    }
                } catch (Throwable e) { acc = "account non leggibili (" + e.getClass().getSimpleName() + ")"; }
                Diag.event("telefono", "chiamo con TelecomManager.placeCall (" + acc + ")");
                tm.placeCall(Uri.fromParts("tel", num, null), extras);
                if (waitStart(ctx)) { o.started = true; o.method = "TelecomManager"; return o; }
                why.append("TelecomManager: la chiamata non è partita (").append(acc).append("); ");
            }
        } catch (Throwable e) {
            why.append("TelecomManager: ").append(e.getClass().getSimpleName()).append(' ').append(e.getMessage()).append("; ");
        }

        // 2) SWI69/SWI132: servizio dell'app telefono originale
        if (com.mg4.voice.car.Firmware.isEh32()) {
            try {
                Intent i = new Intent("com.saicmotor.btphone.call.number").setPackage("com.saicmotor.btphone").putExtra("number", num);
                if (ctx.startService(i) != null) {
                    Diag.event("telefono", "chiamo con l'app telefono originale (com.saicmotor.btphone)");
                    if (waitStart(ctx)) { o.started = true; o.method = "app telefono originale"; return o; }
                    why.append("app telefono: la chiamata non è partita; ");
                } else why.append("app telefono originale assente; ");
            } catch (Throwable e) {
                why.append("app telefono: ").append(e.getClass().getSimpleName()).append("; ");
            }
        }

        // 3) Intent ACTION_CALL, solo se qualcuno lo gestisce (prima dava ActivityNotFoundException)
        try {
            Intent call = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + num)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (call.resolveActivity(ctx.getPackageManager()) != null) {
                ctx.startActivity(call);
                if (waitStart(ctx)) { o.started = true; o.method = "ACTION_CALL"; return o; }
                why.append("ACTION_CALL: la chiamata non è partita; ");
            } else why.append("nessun compositore per ACTION_CALL; ");
        } catch (Throwable e) {
            why.append("ACTION_CALL: ").append(e.getClass().getSimpleName()).append("; ");
        }
        o.why = why.toString().trim();
        return o;
    }

    /** Aspetta fino a START_WAIT_MS che la chiamata risulti in corso. */
    public static boolean waitStart(Context ctx) {
        long end = System.currentTimeMillis() + START_WAIT_MS;
        while (System.currentTimeMillis() < end) {
            if (inCall(ctx)) return true;
            try { Thread.sleep(250); } catch (InterruptedException e) { return false; }
        }
        return false;
    }

    /** Chiamata in corso (anche in uscita): TelecomManager o modalita' audio. */
    public static boolean inCall(Context ctx) {
        try {
            android.telecom.TelecomManager tm = (android.telecom.TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            if (tm != null && tm.isInCall()) return true;
        } catch (Throwable ignored) {}
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int m = am != null ? am.getMode() : 0;
            return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION;
        } catch (Throwable ignored) {}
        return false;
    }
}
