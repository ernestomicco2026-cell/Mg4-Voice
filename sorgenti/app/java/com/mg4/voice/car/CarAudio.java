package com.mg4.voice.car;

import android.content.Context;
import android.os.IBinder;

import com.mg4.voice.svc.Diag;

/**
 * Volume vero dell'auto (1.0.0-beta.7), come lo cambia l'assistente originale (SOIMTActionImpl.audioSetMin/Max):
 * com.saicmotor.caradapter → ICarAdapterService.queryClient(10) → com.saicmotor.carapi.audio.ICarAudioService.
 * Log del 30-31/10: il volume media di Android (STREAM_MUSIC) restava sempre 15/15 e cambiarlo non aveva effetto,
 * perche' sull'MG4 il volume lo tiene questo servizio. Stesso servizio su SWI68/SWI133 e SWI69/SWI132.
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

    public static synchronized CarAudio get(Context c) {
        if (instance == null) instance = new CarAudio(c.getApplicationContext());
        return instance;
    }

    private CarAudio(Context c) {
        hub = new ServiceLinkEh32(c, "audio", ServiceLinkEh32.byAction(PKG, ACTION));
        hub.setOnConnected(() -> audio = null);
        hub.start();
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

    public boolean ready() { return binder() != null; }

    private int callInt(int code, int arg) throws Exception {
        IBinder b = binder();
        if (b == null) throw new IllegalStateException("servizio audio dell'auto non collegato");
        Integer v = Rpc.call(b, AU, code, p -> p.writeInt(arg), android.os.Parcel::readInt);
        return v == null ? -1 : v;
    }

    /** Gruppo di volume per un uso Android (AudioAttributes.USAGE_*); -1 se non disponibile. */
    public int groupForUsage(int usage) {
        try { return callInt(GROUP_FOR_USAGE, usage); } catch (Throwable e) { return -1; }
    }

    public int volume(int group) throws Exception { return callInt(GET_VOL, group); }
    public int min(int group) throws Exception { return callInt(GET_MIN, group); }
    public int max(int group) throws Exception { return callInt(GET_MAX, group); }

    public void setVolume(int group, int value) throws Exception {
        IBinder b = binder();
        if (b == null) throw new IllegalStateException("servizio audio dell'auto non collegato");
        Rpc.call(b, AU, SET_VOL, p -> { p.writeInt(group); p.writeInt(value); p.writeInt(0); });
    }
}
