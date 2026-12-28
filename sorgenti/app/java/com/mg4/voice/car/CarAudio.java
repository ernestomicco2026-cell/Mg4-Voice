// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.car;

import android.content.Context;
import android.os.IBinder;

import com.mg4.voice.svc.Diag;

/**
 * Volume vero dell'auto (1.0.0-beta.7), come lo cambia l'assistente originale (SOIMTActionImpl.audioSetMin/Max):
 * com.saicmotor.caradapter → ICarAdapterService.queryClient(10) → com.saicmotor.carapi.audio.ICarAudioService.
 * Log del 30-31/10: il volume media di Android (STREAM_MUSIC) restava sempre 15/15 e cambiarlo non aveva effetto,
 * perche' sull'MG4 il volume lo tiene questo servizio. Stesso servizio su SWI68/SWI133 e SWI69/SWI132.
 *
 * 1.0.0-beta.11 (log SWI68 R69 del 9/11: "audio.bind = fallito", musica mai abbassata): sulla SWI68 il pacchetto
 * com.saicmotor.caradapter non c'e'. L'app impostazioni originale (com.saicmotor.service.systemsettings,
 * ISmartSoundBinder) usa android.car.media.CarAudioManager: getVolumeGroupIdForUsage / getGroupVolume /
 * setGroupVolume. Se il servizio SAIC non risponde si usa quello (permesso CAR_CONTROL_AUDIO_VOLUME, firma platform).
 */
public final class CarAudio {

    private static final String PKG = "com.saicmotor.caradapter";
    private static final String ACTION = "com.saicmotor.caradapter.CarAdapterService";
    private static final String HUB = "com.saicmotor.carapi.ICarAdapterService";
    private static final int HUB_QUERY_CLIENT = 1, CLIENT_AUDIO = 10;

    private static final String AU = "com.saicmotor.carapi.audio.ICarAudioService";
    private static final int GET_MIN = 4, GET_MAX = 5, GET_VOL = 6, SET_VOL = 7, GROUP_FOR_USAGE = 14;
    /** Gruppo usato dall'assistente originale per "volume al massimo/minimo". */
    public static final int GROUP_DEFAULT = 0;

    private static CarAudio instance;
    private final ServiceLinkEh32 hub;
    private volatile IBinder audio;
    /** android.car.media.CarAudioManager (SWI68), preso con riflessione come in VoiceFocus. */
    private volatile Object aosp;
    private Object car;

    public static synchronized CarAudio get(Context c) {
        if (instance == null) instance = new CarAudio(c.getApplicationContext());
        return instance;
    }

    private CarAudio(Context c) {
        hub = new ServiceLinkEh32(c, "audio", ServiceLinkEh32.byAction(PKG, ACTION));
        hub.setOnConnected(() -> audio = null);
        hub.start();
        connectAosp(c);
    }

    private void connectAosp(Context c) {
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            android.content.ServiceConnection conn = new android.content.ServiceConnection() {
                @Override public void onServiceConnected(android.content.ComponentName n, IBinder b) {
                    try {
                        aosp = car.getClass().getMethod("getCarManager", String.class).invoke(car, "audio");
                        Diag.put("audio.android", aosp != null ? "collegato" : "assente");
                    } catch (Throwable e) {
                        Diag.put("audio.android", "non disponibile: " + root(e));
                    }
                }
                @Override public void onServiceDisconnected(android.content.ComponentName n) { aosp = null; }
            };
            car = carCls.getMethod("createCar", Context.class, android.content.ServiceConnection.class).invoke(null, c, conn);
            carCls.getMethod("connect").invoke(car);
        } catch (Throwable e) {
            Diag.put("audio.android", "non disponibile: " + root(e));
        }
    }

    private static String root(Throwable e) {
        while (e.getCause() != null) e = e.getCause();
        return e.getClass().getSimpleName() + (e.getMessage() != null ? " " + e.getMessage() : "");
    }

    /** Chi regola il volume: "SAIC" (SWI132/69), "Android Car" (SWI68) o null. */
    public String source() {
        if (binder() != null) return "SAIC";
        if (aosp != null) return "Android Car";
        return null;
    }

    private boolean useAosp() { return binder() == null && aosp != null; }

    private int aospInt(String m, int... a) throws Exception {
        Object am = aosp;
        if (am == null) throw new IllegalStateException("servizio audio dell'auto non collegato");
        try {
            Object r;
            if (a.length == 1) r = am.getClass().getMethod(m, int.class).invoke(am, a[0]);
            else r = am.getClass().getMethod(m).invoke(am);
            return r instanceof Integer ? (Integer) r : -1;
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            throw t instanceof Exception ? (Exception) t : new Exception(t);
        }
    }

    private IBinder binder() {
        IBinder a = audio;
        if (a != null && a.isBinderAlive()) return a;
        IBinder h = hub.binder();
        if (h == null) return null;
        try {
            a = Rpc.callBinder(h, HUB, HUB_QUERY_CLIENT, p -> p.writeInt(CLIENT_AUDIO));
        } catch (Throwable e) {
            Diag.error("audio", "servizio audio dell'auto: " + e);
            a = null;
        }
        audio = a;
        return a;
    }

    public boolean ready() { return source() != null; }

    private int callInt(int code, int arg) throws Exception {
        IBinder b = binder();
        if (b == null) throw new IllegalStateException("servizio audio dell'auto non collegato");
        Integer v = Rpc.call(b, AU, code, p -> p.writeInt(arg), android.os.Parcel::readInt);
        return v == null ? -1 : v;
    }

    /** Gruppo di volume per un uso Android (AudioAttributes.USAGE_*); -1 se non disponibile. */
    public int groupForUsage(int usage) {
        try {
            if (useAosp()) return aospInt("getVolumeGroupIdForUsage", usage);
            return callInt(GROUP_FOR_USAGE, usage);
        } catch (Throwable e) { return -1; }
    }

    public int volume(int group) throws Exception { return useAosp() ? aospInt("getGroupVolume", group) : callInt(GET_VOL, group); }
    public int min(int group) throws Exception { return useAosp() ? aospInt("getGroupMinVolume", group) : callInt(GET_MIN, group); }
    public int max(int group) throws Exception { return useAosp() ? aospInt("getGroupMaxVolume", group) : callInt(GET_MAX, group); }

    public void setVolume(int group, int value) throws Exception {
        if (useAosp()) {
            Object am = aosp;
            try {
                am.getClass().getMethod("setGroupVolume", int.class, int.class, int.class).invoke(am, group, value, 0);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable t = e.getCause() != null ? e.getCause() : e;
                throw t instanceof Exception ? (Exception) t : new Exception(t);
            }
            return;
        }
        IBinder b = binder();
        if (b == null) throw new IllegalStateException("servizio audio dell'auto non collegato");
        Rpc.call(b, AU, SET_VOL, p -> { p.writeInt(group); p.writeInt(value); p.writeInt(0); });
    }
}
