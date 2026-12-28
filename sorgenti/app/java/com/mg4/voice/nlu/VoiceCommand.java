// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

import android.content.Intent;

/** Esito dell'interpretazione di una frase in italiano. */
public final class VoiceCommand {

    public enum Kind {
        ACTION,     // esegue un'azione (clima, radio, telefono...)
        QUERY,      // legge un valore (autonomia, batteria...) e lo pronuncia
        LOCAL,      // comando eseguito con i client del launcher (car.Car): op + arg
        SMALLTALK,  // risposta senza toccare l'auto (saluti, ora...)
        END,        // fine della conversazione ("grazie", "basta"): risponde e chiude
        UNKNOWN     // non capito
    }

    public final Kind kind;
    /** Intent gia' pronto per VrSpeechService (azione com.saicmotor.action.* + extra). Null per SMALLTALK/UNKNOWN. */
    public final Intent intent;
    /** Per QUERY: chiave dell'extra nel Bundle del risultato (es. com.saicmotor.extra.mileage.num). */
    public final String queryKey;
    /** Tipo del valore letto per QUERY. */
    public final Class<?> queryType;
    /** Frase da pronunciare. Per QUERY contiene "%s" dove va il valore letto. */
    public final String reply;
    /** Per LOCAL: operazione (es. "seat.left") e argomento (es. "off", "2", "101500"). */
    public String op, arg;

    private VoiceCommand(Kind kind, Intent intent, String queryKey, Class<?> queryType, String reply) {
        this.kind = kind;
        this.intent = intent;
        this.queryKey = queryKey;
        this.queryType = queryType;
        this.reply = reply;
    }

    public static VoiceCommand action(Intent i, String reply) {
        return new VoiceCommand(Kind.ACTION, i, null, null, reply);
    }

    public static VoiceCommand query(Intent i, String key, Class<?> type, String replyTemplate) {
        return new VoiceCommand(Kind.QUERY, i, key, type, replyTemplate);
    }

    public static VoiceCommand local(String op, String arg, String reply) {
        VoiceCommand c = new VoiceCommand(Kind.LOCAL, null, null, null, reply);
        c.op = op;
        c.arg = arg;
        return c;
    }

    public static VoiceCommand smalltalk(String reply) {
        return new VoiceCommand(Kind.SMALLTALK, null, null, null, reply);
    }

    public static VoiceCommand end(String reply) {
        return new VoiceCommand(Kind.END, null, null, null, reply);
    }

    public static VoiceCommand unknown(String reply) {
        return new VoiceCommand(Kind.UNKNOWN, null, null, null, reply);
    }
}
