// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Richiede/rilascia il focus vocale di Android Automotive (APP_FOCUS_TYPE_VOICE_COMMAND = 2) via reflection,
 * perche' android.car non fa parte dell'SDK pubblico.
 *
 * Quando questa app ottiene il focus vocale, VrSpeechService imposta mOtherVrRunningStatus=true e ferma
 * l'ascolto della propria parola di attivazione: la pressione breve del tasto al volante non apre piu'
 * l'assistente originale e il microfono resta libero. Al rilascio (o se l'app muore) l'originale torna attivo.
 */
public final class VoiceFocus {

    public static final int APP_FOCUS_TYPE_VOICE_COMMAND = 2;
    public static final int APP_FOCUS_REQUEST_SUCCEEDED = 1;

    public interface StatusCallback { void onStatus(String msg); }

    private final Context ctx;
    private final StatusCallback status;
    private Object car;            // android.car.Car
    private Object focusManager;   // android.car.CarAppFocusManager
    private Object ownershipCb;    // proxy di OnAppFocusOwnershipCallback
    private volatile boolean connected;
    private boolean owning;

    public VoiceFocus(Context c, StatusCallback status) {
        this.ctx = c.getApplicationContext();
        this.status = status;
    }

    private void say(String m) { if (status != null) status.onStatus(m); }

    /** Collega il CarService. Chiamare prima di request(). */
    public synchronized void connect() {
        if (car != null) return;
        try {
            final Class<?> carCls = Class.forName("android.car.Car");
            ServiceConnection conn = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) {
                    connected = true;
                    say("CarService collegato");
                }
                @Override public void onServiceDisconnected(ComponentName n) {
                    connected = false; focusManager = null;
                    say("CarService scollegato");
                }
            };
            car = carCls.getMethod("createCar", Context.class, ServiceConnection.class)
                        .invoke(null, ctx, conn);
            carCls.getMethod("connect").invoke(car);
            say("CarService: collegamento in corso...");
        } catch (Throwable e) {
            say("connect errore: " + e);
        }
    }

    private Object manager() throws Exception {
        if (focusManager == null && car != null && connected) {
            // Car.APP_FOCUS_SERVICE = "app_focus"
            focusManager = car.getClass().getMethod("getCarManager", String.class)
                              .invoke(car, "app_focus");
        }
        return focusManager;
    }

    /** Costruisce un proxy di CarAppFocusManager$OnAppFocusOwnershipCallback. */
    private Object ownershipCallback(Class<?> cbIface) {
        if (ownershipCb == null) {
            ownershipCb = Proxy.newProxyInstance(cbIface.getClassLoader(),
                new Class<?>[]{cbIface},
                new InvocationHandler() {
                    @Override public Object invoke(Object proxy, Method m, Object[] args) {
                        String name = m.getName();
                        if ("onAppFocusOwnershipGranted".equals(name)) say("focus: ottenuto");
                        else if ("onAppFocusOwnershipLost".equals(name)) say("focus: perso");
                        if (m.getReturnType() == boolean.class) return false;
                        if (m.getReturnType() == int.class) return 0;
                        return null;
                    }
                });
        }
        return ownershipCb;
    }

    /** Richiede il focus vocale. Restituisce true se concesso. */
    public synchronized boolean request() {
        try {
            Object fm = manager();
            if (fm == null) { say("focus: CarService non pronto"); return false; }
            Class<?> fmCls = fm.getClass();
            Class<?> cbIface = Class.forName(
                "android.car.CarAppFocusManager$OnAppFocusOwnershipCallback");
            Object cb = ownershipCallback(cbIface);
            // int requestAppFocus(int appType, OnAppFocusOwnershipCallback cb)
            Method req = fmCls.getMethod("requestAppFocus", int.class, cbIface);
            Object res = req.invoke(fm, APP_FOCUS_TYPE_VOICE_COMMAND, cb);
            int code = (res instanceof Integer) ? (Integer) res : -1;
            owning = (code == APP_FOCUS_REQUEST_SUCCEEDED);
            say("requestAppFocus(VOICE_COMMAND) = " + code + (owning ? " (concesso)" : ""));
            return owning;
        } catch (Throwable e) {
            say("request errore: " + e);
            return false;
        }
    }

    /** Rilascia il focus vocale (l'assistente originale torna attivo). */
    public synchronized void abandon() {
        try {
            Object fm = manager();
            if (fm == null || ownershipCb == null) { say("focus: niente da rilasciare"); return; }
            Class<?> cbIface = Class.forName(
                "android.car.CarAppFocusManager$OnAppFocusOwnershipCallback");
            Method ab = fm.getClass().getMethod("abandonAppFocus", cbIface, int.class);
            ab.invoke(fm, ownershipCb, APP_FOCUS_TYPE_VOICE_COMMAND);
            owning = false;
            say("abandonAppFocus(VOICE_COMMAND) eseguito");
        } catch (Throwable e) {
            say("abandon errore: " + e);
        }
    }

    public boolean isOwning() { return owning; }
    public boolean isConnected() { return connected; }
}
