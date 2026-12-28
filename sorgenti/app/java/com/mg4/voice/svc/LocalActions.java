// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.provider.Settings;

import com.mg4.voice.car.Car;
import com.mg4.voice.car.Firmware;
import com.mg4.voice.car.MediaApi;
import com.mg4.voice.car.VehicleApi;

/**
 * Famiglia EH32 (SWI69, SWI132): l'assistente originale SAIC non c'e', quindi le azioni com.saicmotor.action.* che
 * su SWI68/SWI133 vanno a VrSpeechService si eseguono qui (0.7.0):
 *  - clima, ventola, sbrinamento, temperatura: client veicolo "caradapter" (come il launcher SWI132);
 *  - musica e radio: client media (come il launcher SWI132);
 *  - volume e muto: AudioManager di Android; luminosita': impostazione di sistema;
 *  - chiamata a un numero: Phone (TelecomManager, come l'app telefono originale);
 *  - letture (batteria, autonomia, temperatura): dallo stato del veicolo.
 * Cio' che su queste versioni non esiste (finestrini, tetto, flussi d'aria, preferiti...) risponde "non disponibile".
 */
public final class LocalActions {

    private LocalActions() {}

    /** Esito: ok, frase da dire, dettaglio per il log. value = valore letto (per le letture), altrimenti null. */
    public static final class Result {
        public boolean ok;
        public String reply, detail = "", value;
    }

    private static final String NOT_HERE = "Su questa versione della radio questa funzione non è disponibile.";

    public static Result run(Context ctx, Intent in, String okReply) {
        Result r = new Result();
        String a = in.getAction() == null ? "" : in.getAction().replace(Vr.ACTION, "");
        Car car = Car.get(ctx);
        VehicleApi v = car.vehicle;
        VehicleApi.State s = v.last();
        MediaApi m = car.media;
        r.ok = true;
        r.reply = okReply;
        r.detail = "locale " + Firmware.model() + ": " + a;
        try {
            // 1.0.0-beta.15: radio vecchia (SWI68 R40-R59) non sicura: si dice invece di rischiare
            if (a.startsWith("radio.") || (a.startsWith("music.") && m.last().source == 1 /* SRC_RADIO */)) {
                String rb = m.radioVoiceBlock();
                if (rb != null) return fail(r, rb);
            }
            switch (a) {
                // ---------------- clima
                case "ac.open": v.setHvacPower(true); break;
                case "ac.close": v.setHvacPower(false); break;
                case "ac.temp.set.to": {
                    int t = parseInt(in.getStringExtra(Vr.EXTRA + "ac_temp"), -1);
                    if (t < 0) return fail(r, "Non ho capito la temperatura.");
                    v.setDriverTemp(Math.max(v.tempLo() + 1, Math.min(v.tempHi() - 1, t)));
                    break;
                }
                case "ac.temp.up": case "ac.temp.down": {
                    if (s.acTemp < 0) return fail(r, "Non riesco a leggere la temperatura del clima.");
                    int t = s.acTemp + (a.endsWith("up") ? 1 : -1);
                    if (t > v.tempHi() || t < v.tempLo()) return fail(r, a.endsWith("up") ? "È già al massimo." : "È già al minimo.");
                    v.setDriverTemp(t);
                    break;
                }
                case "ac.temp.set.to.max": v.setDriverTemp(v.tempHi()); break;
                case "ac.temp.set.to.min": v.setDriverTemp(v.tempLo()); break;
                case "fan.level.set": {
                    int l = in.getIntExtra(Vr.EXTRA + "fan_level", -1);
                    if (l < 1) return fail(r, "Non ho capito il livello.");
                    v.setFanLevel(Math.max(s.fanMin, Math.min(s.fanMax, l)));
                    break;
                }
                case "fan.up": case "fan.down": {
                    int cur = s.fanLevel;
                    if (cur < 0 || cur > s.fanMax) cur = 3;   // spenta/automatica: si parte da un livello medio
                    int l = cur + (a.endsWith("up") ? 1 : -1);
                    v.setFanLevel(Math.max(s.fanMin, Math.min(s.fanMax, l)));
                    break;
                }
                case "ac.wind.set.to.max": v.setFanLevel(s.fanMax); break;
                case "ac.wind.set.to.min": v.setFanLevel(s.fanMin); break;
                case "defrost.open": case "defrost.close": {
                    boolean on = a.endsWith("open");
                    if (s.defrostOn >= 0 && (s.defrostOn == 1) == on) { r.reply = on ? "Lo sbrinamento è già acceso." : "Lo sbrinamento è già spento."; break; }
                    v.toggleFrontDefrost();
                    break;
                }
                // ---------------- letture
                case "get.battery.percentage":
                    if (s.soc < 0) return fail(r, "Non riesco a leggere la batteria ora.");
                    r.value = String.valueOf(Math.round(s.soc));
                    break;
                case "get.mileage":
                    if (s.rangeKm < 0) return fail(r, "Non riesco a leggere l'autonomia ora.");
                    r.value = String.valueOf(s.rangeKm);
                    break;
                case "get.ac.cur.temp":
                    if (s.acTemp < 0) return fail(r, "Non riesco a leggere la temperatura ora.");
                    r.value = String.valueOf(s.acTemp);
                    break;
                // ---------------- musica e radio
                case "music.play": if (!m.last().playing) m.playPause(); break;
                case "music.pause": if (m.last().playing) m.playPause(); break;
                case "music.play.next": case "radio.play.next": m.skip(true); break;
                case "music.play.prev": case "radio.play.prev": m.skip(false); break;
                case "radio.open": m.selectSource(1 /* SRC_RADIO */); break;
                // ---------------- volume e schermo (Android)
                case "audio.volume.up": case "audio.volume.down": case "audio.mute": case "audio.mute.cancel":
                case "audio.volume.set.to.max": case "audio.volume.set.to.min":
                    volume(ctx, a);
                    break;
                case "screen.brightness.up": case "screen.brightness.down":
                case "screen.brightness.set.to.max": case "screen.brightness.set.to.min":
                    brightness(ctx, a);
                    break;
                // ---------------- telefono
                case "phone.call.num": {
                    String num = in.getStringExtra(Vr.EXTRA + "phone_contacts_num");
                    if (num == null || num.isEmpty()) return fail(r, "Non ho capito il numero.");
                    // 1.0.0-beta.8: TelecomManager come l'app telefono originale (ACTION_CALL non ha nessun compositore)
                    Phone.Outcome po = Phone.dial(ctx, num);
                    r.detail += " · " + (po.started ? "chiamata con " + po.method : po.why);
                    if (!po.started) return fail(r, "Non riesco a chiamare dal sistema dell'auto.");
                    break;
                }
                case "open.settings": {
                    Intent i = ctx.getPackageManager().getLaunchIntentForPackage("com.saicmotor.vehiclesetting");
                    if (i == null) i = new Intent(Settings.ACTION_SETTINGS);
                    ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    break;
                }
                default:
                    return fail(r, NOT_HERE);
            }
        } catch (Throwable e) {
            Diag.error("locale", a + ": " + e);
            return fail(r, "Non riesco a eseguire il comando ora.");
        }
        return r;
    }

    private static Result fail(Result r, String reply) { r.ok = false; r.reply = reply; return r; }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    /** Volume dei media (stream musica): passi o estremi, con la barra del volume di sistema. */
    private static void volume(Context ctx, String a) {
        // 1.0.0-beta.7: prima il volume vero dell'auto (servizio audio SAIC), passi da circa il 10% come l'originale
        try {
            com.mg4.voice.car.CarAudio ca = com.mg4.voice.car.CarAudio.get(ctx);
            if (ca.ready() && !a.contains("mute")) {
                int g = ca.groupForUsage(android.media.AudioAttributes.USAGE_MEDIA);
                if (g < 0) g = com.mg4.voice.car.CarAudio.GROUP_DEFAULT;
                int v = ca.volume(g), mn = ca.min(g), mx = ca.max(g), step = Math.max(1, Math.round(mx * 0.1f)), nv = v;
                switch (a) {
                    case "audio.volume.up": nv = Math.min(mx, v + step); break;
                    case "audio.volume.down": nv = Math.max(mn, v - step); break;
                    case "audio.volume.set.to.max": nv = mx; break;
                    case "audio.volume.set.to.min": nv = Math.max(mn, Math.max(1, mx / 10)); break;
                }
                ca.setVolume(g, nv);
                Diag.put("locale.volume", "auto " + v + " → " + ca.volume(g) + " / " + mx);
                return;
            }
        } catch (Throwable e) {
            Diag.error("audio", "volume auto: " + e);
        }
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        int st = AudioManager.STREAM_MUSIC, flags = AudioManager.FLAG_SHOW_UI;
        switch (a) {
            case "audio.volume.up": am.adjustStreamVolume(st, AudioManager.ADJUST_RAISE, flags); break;
            case "audio.volume.down": am.adjustStreamVolume(st, AudioManager.ADJUST_LOWER, flags); break;
            case "audio.mute": am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, flags); break;
            case "audio.mute.cancel": am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, flags); break;
            case "audio.volume.set.to.max": am.setStreamVolume(st, am.getStreamMaxVolume(st), flags); break;
            case "audio.volume.set.to.min": am.setStreamVolume(st, Math.max(1, am.getStreamMaxVolume(st) / 10), flags); break;
        }
        Diag.put("locale.volume", am.getStreamVolume(st) + " / " + am.getStreamMaxVolume(st));
    }

    /** Luminosita' dello schermo (impostazione di sistema 0..255, a passi di circa il 15%). */
    private static void brightness(Context ctx, String a) {
        int cur = Settings.System.getInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
        int nu;
        switch (a) {
            case "screen.brightness.up": nu = cur + 40; break;
            case "screen.brightness.down": nu = cur - 40; break;
            case "screen.brightness.set.to.max": nu = 255; break;
            default: nu = 20; break;
        }
        nu = Math.max(10, Math.min(255, nu));
        Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, nu);
        Diag.put("locale.luminosità", cur + " → " + nu);
    }
}
