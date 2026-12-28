// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Collegamento al servizio comandi auto SAIC (com.saicmotor.voiceservice / VrSpeechService) tramite
 * chiamate binder "a mano", senza dipendere dalle classi dell'originale.
 *
 * Interfaccia AIDL (descriptor com.saicmotor.voicevui.services.SaicMotorActionService):
 *   codice 1 = doAction(Intent, VrResultListener)   -> risultato via callback
 *   codice 2 = doSyncAction(Intent) : ResultInform  -> risultato immediato
 *
 * ResultInform (Parcelable): byte isOperationSuccess, int errorCode, String errorMsg, Bundle data.
 */
public final class Vr {

    public static final String SVC_PACKAGE   = "com.saicmotor.voiceservice";
    public static final String BIND_ACTION   = "com.saic.SaicMotorActionService";
    public static final String IFACE_ACTION  = "com.saicmotor.voicevui.services.SaicMotorActionService";
    public static final String IFACE_LISTENER = "com.saicmotor.voicevui.services.VrResultListener";

    public static final int TX_DO_ACTION      = 1;
    public static final int TX_DO_SYNC_ACTION = 2;   // sul firmware SWI68 restituisce SEMPRE null: non usarlo
    public static final int TX_OFFLINE_COMMAND = 7;  // offlineCommandNotify(): musica/radio subito, non "dopo l'assistente"

    /** Prefissi azioni/extra del firmware. */
    public static final String ACTION = "com.saicmotor.action.";
    public static final String EXTRA  = "com.saicmotor.extra.";

    /** Risultato di una chiamata, leggibile sia da doSyncAction sia dalla callback di doAction. */
    public static final class Result {
        public boolean success;
        public int errorCode;
        public String errorMsg;
        public Bundle data;

        public String describe() {
            StringBuilder sb = new StringBuilder();
            sb.append(success ? "OK" : "FALLITO").append(" (code=").append(errorCode).append(")");
            if (errorMsg != null && !errorMsg.isEmpty()) sb.append(" msg=").append(errorMsg);
            if (data != null && !data.isEmpty()) {
                sb.append(" dati={");
                boolean first = true;
                for (String k : data.keySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    sb.append(shortKey(k)).append("=").append(String.valueOf(data.get(k)));
                }
                sb.append("}");
            }
            return sb.toString();
        }

        private static String shortKey(String k) {
            int i = k.lastIndexOf('.');
            return i >= 0 ? k.substring(i + 1) : k;
        }

        static Result fromParcel(Parcel p) {
            Result r = new Result();
            r.success  = p.readByte() != 0;
            r.errorCode = p.readInt();
            r.errorMsg  = p.readString();
            r.data      = p.readBundle(Vr.class.getClassLoader());
            return r;
        }
    }

    public interface Listener {
        void onResult(Result r);
    }

    private final Context ctx;
    private volatile IBinder binder;
    private boolean bound;

    /** 1.0.0-beta.5: avvisa quando VrSpeechService si collega (again = si e' riavviato, per esempio dopo un crash). */
    public interface ConnListener { void onVrConnected(boolean again); }
    private volatile ConnListener connListener;
    private volatile boolean everConnected;
    public void setConnListener(ConnListener l) { connListener = l; }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            binder = b;
            boolean again = everConnected;
            everConnected = true;
            com.mg4.voice.svc.Diag.event("vr", again ? "servizio vocale SAIC di nuovo collegato (si era riavviato)"
                    : "servizio vocale SAIC collegato");
            ConnListener l = connListener;
            if (l != null) try { l.onVrConnected(again); } catch (Throwable ignored) {}
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            binder = null;
            com.mg4.voice.svc.Diag.event("vr", "servizio vocale SAIC scollegato");
        }
    };

    public Vr(Context c) { this.ctx = c.getApplicationContext(); }

    public boolean bind() {
        Intent i = new Intent(BIND_ACTION).setPackage(SVC_PACKAGE);
        bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
        return bound;
    }

    public void unbind() {
        if (bound) { try { ctx.unbindService(conn); } catch (Exception ignored) {} bound = false; }
        binder = null;
    }

    public boolean isConnected() {
        IBinder b = binder;
        return b != null && b.isBinderAlive();
    }

    /** Scrive un Intent come Parcelable nullable, secondo la convenzione AIDL. */
    private static void writeIntent(Parcel p, Intent intent) {
        if (intent != null) { p.writeInt(1); intent.writeToParcel(p, 0); }
        else p.writeInt(0);
    }

    /** Lettura sincrona (consigliata per i comandi get.*). */
    public Result doSyncAction(Intent action) throws RemoteException {
        IBinder b = binder;
        if (b == null) throw new RemoteException("servizio non collegato");
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(IFACE_ACTION);
            writeIntent(data, action);
            b.transact(TX_DO_SYNC_ACTION, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0 ? Result.fromParcel(reply) : null;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /** Comando asincrono con risultato via callback. */
    public void doAction(Intent action, final Listener cb) throws RemoteException {
        IBinder b = binder;
        if (b == null) throw new RemoteException("servizio non collegato");
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(IFACE_ACTION);
            writeIntent(data, action);
            data.writeStrongBinder(new ResultBinder(cb));
            b.transact(TX_DO_ACTION, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /**
     * offlineCommandNotify(): imposta mOfflineCommand=true nel servizio. Senza, music.play/pause/next/prev e
     * radio.open vengono rimandati a quando si chiude l'assistente ORIGINALE, quindi con il nostro non partirebbero mai.
     */
    public void offlineCommandNotify() throws RemoteException {
        IBinder b = binder;
        if (b == null) throw new RemoteException("servizio non collegato");
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(IFACE_ACTION);
            b.transact(TX_OFFLINE_COMMAND, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /** Scorciatoie. */
    public static Intent action(String shortName) {
        return new Intent(ACTION + shortName);
    }

    /** Callback che implementa com.saicmotor.voicevui.services.VrResultListener (feedbackResult = codice 1). */
    private static final class ResultBinder extends Binder implements android.os.IInterface {
        private final Listener cb;
        ResultBinder(Listener cb) {
            this.cb = cb;
            attachInterface(this, IFACE_LISTENER);
        }
        @Override public IBinder asBinder() { return this; }
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == 1) { // feedbackResult(ResultInform)
                data.enforceInterface(IFACE_LISTENER);
                Result r = data.readInt() != 0 ? Result.fromParcel(data) : null;
                if (reply != null) reply.writeNoException();
                if (cb != null && r != null) cb.onResult(r);
                return true;
            }
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(IFACE_LISTENER);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    }
}
