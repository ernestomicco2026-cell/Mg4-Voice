// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.car;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.mg4.voice.svc.Diag;

/**
 * 1.0.0-beta.23: marcia e velocità, SOLO in lettura, per la regola comune della finestra Novità (mai in marcia, mai
 * sopra la telecamera: in P la telecamera della retromarcia non c'è). Stesse fonti di MG4 Radio ed MG4 Energia:
 * <ul>
 *   <li>SWI68 / SWI133: servizio veicolo SAIC, IVehicleConditionService (velocità 3, marcia 5, 1 = P);</li>
 *   <li>SWI69 / SWI132: velocità dal CarService (PERF_VEHICLE_SPEED, m/s), marcia dal servizio stato auto SAIC
 *       (caradapter, ICarStateService.getGearState, 1 = P).</li>
 * </ul>
 * Nessun comando all'auto. Le letture si fanno in un thread di lavoro.
 */
public final class Veicolo {
    private static final String V_PKG = "com.saicmotor.service.vehicle", V_ACTION = "com.saicmotor.service.vehicle.VehicleService";
    private static final String HUB = "com.saicmotor.sdk.vehiclesettings.IHubService";
    private static final String COND = "com.saicmotor.sdk.vehiclesettings.IVehicleConditionService";
    private static final int HUB_GET_SERVICE = 1, COND_SPEED = 3, COND_GEAR = 5;
    public static final int GEAR_P = 1;
    private static final String A_PKG = "com.saicmotor.caradapter", A_ACTION = "com.saicmotor.caradapter.CarAdapterService";
    private static final String A_HUB = "com.saicmotor.carapi.ICarAdapterService", STATE = "com.saicmotor.carapi.carstate.ICarStateService";
    private static final int A_QUERY = 1, BIND_STATE = 11, ST_READY = 3, ST_GEAR = 5;
    private static final int PERF_VEHICLE_SPEED = 291504647;

    private static volatile Veicolo instance;

    public static synchronized Veicolo get(Context c) {
        if (instance == null) instance = new Veicolo(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final boolean saic;
    private final ServiceLink link;
    private volatile IBinder sub;
    private volatile Object car, prop;
    private volatile boolean started, speedDenied;
    private volatile int lastGear = -1;
    private volatile float lastSpeed = Float.NaN;

    private Veicolo(Context c) {
        ctx = c;
        saic = !Firmware.isEh32();
        link = saic ? new ServiceLink(c, "veicolo", ServiceLink.byAction(V_PKG, V_ACTION))
                : new ServiceLink(c, "statoauto", ServiceLink.byAction(A_PKG, A_ACTION));
    }

    private void start() {
        if (started) return;
        started = true;
        link.start();
        if (!saic) new Handler(Looper.getMainLooper()).post(this::connectCar);
    }

    /** CAR_SPEED è un permesso "a richiesta" che l'app si concede da sola con la firma platform (come MG4 Radio). */
    private void ensurePermission(String perm) {
        if (ctx.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            pm.getClass().getMethod("grantRuntimePermission", String.class, String.class, android.os.UserHandle.class)
                    .invoke(pm, ctx.getPackageName(), perm, android.os.Process.myUserHandle());
        } catch (Throwable ignored) { }
    }

    private void connectCar() {
        ensurePermission("android.car.permission.CAR_SPEED");
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            car = carCls.getMethod("createCar", Context.class, ServiceConnection.class).invoke(null, ctx, new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) {
                    try { prop = car.getClass().getMethod("getCarManager", String.class).invoke(car, "property"); } catch (Throwable ignored) { }
                }
                @Override public void onServiceDisconnected(ComponentName n) { prop = null; }
            });
            carCls.getMethod("connect").invoke(car);
        } catch (Throwable e) {
            car = null;
        }
    }

    /** Velocità in km/h (NaN = non letta). */
    public float speed() {
        start();
        float v = Float.NaN;
        try {
            if (saic) {
                IBinder s = cond();
                v = s == null ? Float.NaN : Math.abs(Rpc.callFloat(s, COND, COND_SPEED));
            } else if (prop != null && !speedDenied) {
                Object o = prop.getClass().getMethod("getFloatProperty", int.class, int.class).invoke(prop, PERF_VEHICLE_SPEED, 0);
                v = o instanceof Float ? Math.abs((Float) o) * 3.6f : Float.NaN;
            }
        } catch (Throwable e) {
            Throwable c = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            if (!saic && (c instanceof SecurityException || c instanceof IllegalArgumentException)) speedDenied = true;
            if (saic) sub = null;
        }
        lastSpeed = v;
        return v;
    }

    /** Marcia (1 = P, -1 = non letta). */
    public int gear() {
        start();
        int g = -1;
        try {
            if (saic) {
                IBinder s = cond();
                g = s == null ? -1 : Rpc.callInt(s, COND, COND_GEAR);
            } else {
                IBinder st = sub;
                if (st == null || !st.isBinderAlive()) {
                    IBinder h = link.binder();
                    st = h == null ? null : Rpc.callBinder(h, A_HUB, A_QUERY, p -> p.writeInt(BIND_STATE));
                    sub = st;
                }
                if (st != null) {
                    Boolean ok = Rpc.call(st, STATE, ST_READY, Rpc.NONE, p -> p.readInt() != 0);
                    if (ok != null && ok) {
                        int r = Rpc.callInt(st, STATE, ST_GEAR);
                        g = r >= 0 && r <= 11 ? r : -1;
                    }
                }
            }
        } catch (Throwable e) {
            sub = null;
        }
        lastGear = g;
        return g;
    }

    private IBinder cond() throws Exception {
        IBinder s = sub;
        if (s != null && s.isBinderAlive()) return s;
        IBinder h = link.binder();
        if (h == null) return null;
        s = Rpc.callBinder(h, HUB, HUB_GET_SERVICE, p -> p.writeString("vehiclecondition"));
        sub = s;
        return s;
    }

    /** Ferma in P (marcia letta = P e velocità sotto 1 km/h o non leggibile). Senza marcia letta: non ferma. */
    public boolean parked() {
        boolean p = stopped(gear(), speed());
        Diag.putQuiet("veicolo.fermo", line());   // tra i valori attuali, senza una riga a ogni lettura
        return p;
    }

    /** Regola senza letture (SmokeTest). */
    public static boolean stopped(int gear, float kmh) {
        return gear == GEAR_P && (Float.isNaN(kmh) || kmh < 1f);
    }

    /** Ultimi valori letti, per il log (nessuna lettura nuova). */
    public String line() {
        int g = lastGear;
        float v = lastSpeed;
        return "marcia " + (g < 0 ? "non letta" : g == GEAR_P ? "P" : String.valueOf(g)) + " · velocità "
                + (Float.isNaN(v) ? "non letta" : Math.round(v) + " km/h") + " · fonte "
                + (saic ? "servizio veicolo SAIC" : "CarService + caradapter");
    }
}
