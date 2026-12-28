// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Intent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Catalogo delle azioni com.saicmotor.action.* di VrSpeechService, per la pagina Diagnostica.
 * Ogni voce ha un'etichetta italiana, la categoria, il livello di rischio e gli extra di prova.
 *
 * Escluse di proposito: phone.call.help (chiamata di soccorso) e phone.call.service (assistenza),
 * perche' farebbero partire una chiamata vera verso un centro servizi.
 */
public final class Actions {

    /** Livelli di rischio, mostrati sui pulsanti. */
    public static final int READ = 0;        // sola lettura
    public static final int NORMAL = 1;      // reversibile (clima, volume, ...)
    public static final int MOVES = 2;       // muove parti dell'auto (finestrini, tetto, tergicristalli)
    public static final int CALL = 3;        // telefono

    public static final class Item {
        public final String name, label, category;
        public final int risk;
        final String[] extras; // coppie chiave(senza prefisso)/valore; valore "i:" = int

        Item(String category, String name, String label, int risk, String... extras) {
            this.category = category; this.name = name; this.label = label; this.risk = risk; this.extras = extras;
        }

        /** false se lo switch di VrSpeechService (firmware SWI68) non la gestisce o non risponde. */
        public boolean firmwareHandles() { return !UNSUPPORTED.contains(name); }

        public boolean isRead() { return name.startsWith("get.") || name.endsWith(".get") || name.equals("contacts.sync.status") || name.equals("recentcall.empty.status"); }

        /** Intent con gli extra di prova; i valori "{num}" e "{song}" vengono dai campi della pagina. */
        public Intent build(String phoneNum, String song) {
            Intent i = new Intent(Vr.ACTION + name);
            for (int k = 0; k + 1 < extras.length; k += 2) {
                String key = Vr.EXTRA + extras[k];
                String v = extras[k + 1];
                if (v.equals("{num}")) v = phoneNum == null ? "" : phoneNum;
                if (v.equals("{song}")) v = song == null ? "" : song;
                if (v.startsWith("i:")) i.putExtra(key, Integer.parseInt(v.substring(2)));
                else i.putExtra(key, v);
            }
            return i;
        }
    }

    private static final List<Item> ALL = new ArrayList<>();

    /**
     * Dal decompilato di VrSpeechService.doAction (SaicVoiceService_overseas_eh32 1.8.6.06):
     * azioni assenti dallo switch (risposta NOT_SUPPORT = 255) o presenti ma senza callback.
     * Le teniamo nel catalogo per verificarlo sull'auto, ma sono segnate con ✖.
     */
    static final java.util.Set<String> UNSUPPORTED = new java.util.HashSet<>(java.util.Arrays.asList(
            "cycle.auto.open", "get.sky_window.is_supported", "get.window.status",
            "music.play.album", "music.play.bt", "music.play.local", "music.play.top", "music.play.type",
            "music.play.song", "music.play.singer", "music.play.singer.song", "radio.play.fav.list.number",
            "phone.answer", "phone.hangup", "phone.call.name",
            "seat.main.heating.open", "seat.main.heating.close", "seat.sub.heating.open", "seat.sub.heating.close",
            "sunshade.open", "sunshade.close",
            // verificato sull'auto (log 20/10): 255 = non supportato
            "get.window.status", "get.sky_window.is_supported"));
    private static void a(String cat, String name, String label, int risk, String... ex) {
        ALL.add(new Item(cat, name, label, risk, ex));
    }

    static {
        final String CL = "Clima", SE = "Sedili", CA = "Carrozzeria", AU = "Audio e schermo",
                RA = "Radio", MU = "Musica", TE = "Telefono", VA = "Varie", LE = "Letture";
        final String D = "drive_type", DT = "i:0";

        a(CL, "ac.open", "Clima ON", NORMAL);
        a(CL, "ac.close", "Clima OFF", NORMAL);
        a(CL, "ac.temp.up", "Temp +", NORMAL, D, DT);
        a(CL, "ac.temp.down", "Temp −", NORMAL, D, DT);
        a(CL, "ac.temp.set.to", "Temp = 21", NORMAL, "ac_temp", "21", D, DT);
        a(CL, "ac.temp.up.to", "Temp su a 23", NORMAL, "ac_temp", "23", D, DT);
        a(CL, "ac.temp.down.to", "Temp giù a 19", NORMAL, "ac_temp", "19", D, DT);
        a(CL, "ac.temp.set.to.max", "Temp MAX", NORMAL, D, DT);
        a(CL, "ac.temp.set.to.min", "Temp MIN", NORMAL, D, DT);
        a(CL, "ac.wind.up", "Vento +", NORMAL);
        a(CL, "ac.wind.down", "Vento −", NORMAL);
        a(CL, "ac.wind.set.to.max", "Vento MAX", NORMAL);
        a(CL, "ac.wind.set.to.min", "Vento MIN", NORMAL);
        a(CL, "ac.gear.up", "Marcia clima +", NORMAL);
        a(CL, "ac.gear.down", "Marcia clima −", NORMAL);
        a(CL, "ac.gear.set.to.max", "Marcia clima MAX", NORMAL);
        a(CL, "ac.gear.set.to.min", "Marcia clima MIN", NORMAL);
        a(CL, "fan.open", "Ventola ON", NORMAL);
        a(CL, "fan.close", "Ventola OFF", NORMAL);
        a(CL, "fan.up", "Ventola +", NORMAL);
        a(CL, "fan.down", "Ventola −", NORMAL);
        a(CL, "fan.level.set", "Ventola = 3", NORMAL, "fan_level", "i:3");
        a(CL, "mode.blow.face", "Flusso viso", NORMAL);
        a(CL, "mode.blow.foot", "Flusso piedi", NORMAL);
        a(CL, "mode.blow.face.foot", "Viso+piedi", NORMAL);
        a(CL, "mode.blow.window", "Flusso parabrezza", NORMAL);
        a(CL, "mode.blow.foot.window", "Piedi+parabrezza", NORMAL);
        a(CL, "mode.blow.auto", "Flusso AUTO", NORMAL);
        a(CL, "defrost.open", "Sbrinamento ON", NORMAL);
        a(CL, "defrost.close", "Sbrinamento OFF", NORMAL);
        a(CL, "cycle.inner.open", "Ricircolo interno", NORMAL);
        a(CL, "cycle.outside.open", "Aria esterna", NORMAL);
        a(CL, "cycle.auto.open", "Ricircolo AUTO", NORMAL);

        a(SE, "seat.main.heating.open", "Sedile guida ON", NORMAL);
        a(SE, "seat.main.heating.close", "Sedile guida OFF", NORMAL);
        a(SE, "seat.sub.heating.open", "Sedile pass. ON", NORMAL);
        a(SE, "seat.sub.heating.close", "Sedile pass. OFF", NORMAL);

        a(CA, "window.main.open", "Finestrino guida apri", MOVES);
        a(CA, "window.main.close", "Finestrino guida chiudi", MOVES);
        a(CA, "window.sub.open", "Finestrino pass. apri", MOVES);
        a(CA, "window.sub.close", "Finestrino pass. chiudi", MOVES);
        a(CA, "wiper.open", "Tergi ON", MOVES);
        a(CA, "wiper.close", "Tergi OFF", MOVES);
        a(CA, "wiper.fast", "Tergi veloce", MOVES);
        a(CA, "wiper.slow", "Tergi lento", MOVES);
        a(CA, "skylight.open", "Tetto apri", MOVES);
        a(CA, "skylight.close", "Tetto chiudi", MOVES);
        a(CA, "skylight.tilt", "Tetto a compasso", MOVES);
        a(CA, "sunshade.open", "Tendina apri", MOVES);
        a(CA, "sunshade.close", "Tendina chiudi", MOVES);

        a(AU, "audio.volume.up", "Volume +", NORMAL);
        a(AU, "audio.volume.down", "Volume −", NORMAL);
        a(AU, "audio.volume.set.to.max", "Volume MAX", NORMAL);
        a(AU, "audio.volume.set.to.min", "Volume MIN", NORMAL);
        a(AU, "audio.mute", "Muto", NORMAL);
        a(AU, "audio.mute.cancel", "Togli muto", NORMAL);
        a(AU, "screen.brightness.up", "Luminosità +", NORMAL);
        a(AU, "screen.brightness.down", "Luminosità −", NORMAL);
        a(AU, "screen.brightness.set.to.max", "Luminosità MAX", NORMAL);
        a(AU, "screen.brightness.set.to.min", "Luminosità MIN", NORMAL);

        a(RA, "radio.open", "Radio ON", NORMAL);
        a(RA, "radio.stop", "Radio OFF", NORMAL);
        a(RA, "radio.play.specified", "FM 101.5", NORMAL, "radio_frequency", "101.5", "radio_type", "radio_type.fm");
        a(RA, "radio.play.next", "Stazione >", NORMAL);
        a(RA, "radio.play.prev", "Stazione <", NORMAL);
        a(RA, "radio.scan", "Scansione", NORMAL);
        a(RA, "radio.fav", "Salva preferita", NORMAL);
        a(RA, "radio.fav.cancel", "Togli preferita", NORMAL);
        a(RA, "radio.play.fav.list", "Preferite", NORMAL);
        a(RA, "radio.play.fav.list.number", "Preferita n.1", NORMAL);

        a(MU, "music.play", "Play", NORMAL);
        a(MU, "music.pause", "Pausa", NORMAL);
        a(MU, "music.play.next", "Brano >", NORMAL);
        a(MU, "music.play.prev", "Brano <", NORMAL);
        a(MU, "music.play.random", "Casuale", NORMAL);
        a(MU, "music.play.song", "Cerca brano", NORMAL, "music_song_name", "{song}");
        a(MU, "music.play.singer", "Cerca artista", NORMAL, "music_singer_name", "{song}");
        a(MU, "music.play.singer.song", "Artista+brano", NORMAL, "music_singer_name", "{song}", "music_song_name", "{song}");
        a(MU, "music.play.album", "Album", NORMAL);
        a(MU, "music.play.local", "USB", NORMAL);
        a(MU, "music.play.bt", "Bluetooth", NORMAL);
        a(MU, "music.play.cycle.all", "Ripeti tutto", NORMAL);
        a(MU, "music.play.cycle.single", "Ripeti uno", NORMAL);
        a(MU, "music.play.fav.list", "Preferiti", NORMAL, "voice_mode", "voice_mode.normal");
        a(MU, "music.fav", "Aggiungi preferito", NORMAL);
        a(MU, "music.fav.cancel", "Togli preferito", NORMAL);
        a(MU, "music.play.top", "Top", NORMAL);
        a(MU, "music.play.type", "Per genere", NORMAL);

        a(TE, "phone.call.num", "Chiama numero", CALL, "phone_contacts_num", "{num}");
        a(TE, "phone.call.name", "Chiama nome", CALL, "phone_contacts_name", "{song}");
        a(TE, "phone.answer", "Rispondi", CALL);
        a(TE, "phone.hangup", "Riaggancia", CALL);
        a(TE, "phone.redial", "Richiama ultimo", CALL);
        a(TE, "phone.call.back", "Richiama", CALL);
        a(TE, "phone.missed.call", "Perse", CALL);
        a(TE, "get.contacts.info", "Rubrica", READ);
        a(TE, "contacts.sync.status", "Sync rubrica", READ);

        a(VA, "open.settings", "Apri impostazioni", NORMAL);
        a(VA, "navigate.status", "Stato navigatore", NORMAL);
        a(VA, "turn.battery_view", "Vista batteria", NORMAL);

        String[] reads = {
                "get.battery.percentage", "Batteria %", "get.mileage", "Autonomia",
                "get.vin.num", "Telaio (VIN)", "get.sn.num", "Seriale radio", "get.mpu_version", "Versione MPU",
                "get.engine.status", "Stato motore",
                "get.ac.status", "Clima stato", "get.ac.cur.temp", "Temp attuale",
                "get.ac.temp.is.max", "Temp è max", "get.ac.temp.is.min", "Temp è min",
                "get.ac.temp.max.value", "Temp max valore", "get.ac.temp.min.value", "Temp min valore",
                "get.ac.temp.types", "Tipi temp", "get.ac.blow.cur.mode", "Flusso attuale",
                "get.ac.wind.is.max", "Vento è max", "get.ac.wind.is.min", "Vento è min",
                "get.ac.gear.is.max", "Marcia clima max", "get.ac.gear.is.min", "Marcia clima min",
                "fan.level.get", "Ventola livello", "fan.max.level.get", "Ventola max",
                "get.window.status", "Finestrini", "get.wiper.status", "Tergi",
                "get.skylight.status", "Tetto", "get.sky_window.is_supported", "Tetto presente",
                "get.audio.is.mute", "Muto?", "get.audio.volume.is.max", "Volume max?",
                "get.audio.volume.is.min", "Volume min?", "get.screen.is.brightest", "Schermo max?",
                "get.screen.is.darkest", "Schermo min?",
                "get.radio.is.playing", "Radio suona?",
                "get.radio.is.saved", "Radio salvata?", "get.radio.favorite.is.empty", "Preferite vuote?",
                "get.radio.is.screen.on", "Radio a schermo?",
                "get.music.status", "Musica stato", "get.music.play.source", "Sorgente",
                "get.music.prev.play.source", "Sorgente prec.", "get.music.is.saved", "Brano salvato?",
                "get.music.favorite.is.empty", "Preferiti vuoti?", "get.music.is.screen.on", "Musica a schermo?",
                "get.phone.status", "Telefono stato", "get.bt.connect.status", "Bluetooth",
                "get.usb.connect.status", "USB", "get.carplay.status", "CarPlay"};
        for (int k = 0; k < reads.length; k += 2) a(LE, reads[k], reads[k + 1], READ);
        a(LE, "get.radio.wave.type", "Banda di 101.5", READ, "radio_frequency", "101.5");
        a(LE, "recentcall.empty.status", "Chiamate recenti vuote?", READ);
    }

    public static List<Item> all() { return Collections.unmodifiableList(ALL); }

    public static List<String> categories() {
        List<String> c = new ArrayList<>();
        for (Item it : ALL) if (!c.contains(it.category)) c.add(it.category);
        return c;
    }

    /** Letture che dal log dell'auto non vanno fatte in automatico: NPE senza elenco contatti, nessuna callback. */
    static final java.util.Set<String> SKIP_AUTO = new java.util.HashSet<>(java.util.Arrays.asList(
            "get.contacts.info", "get.music.favorite.is.empty"));

    /** Letture per la lettura automatica: solo quelle gestite dal firmware e che rispondono. */
    public static List<Item> reads() {
        List<Item> r = new ArrayList<>();
        for (Item it : ALL) if (it.isRead() && it.firmwareHandles() && !SKIP_AUTO.contains(it.name)) r.add(it);
        return r;
    }

    public static Item find(String name) {
        for (Item it : ALL) if (it.name.equals(name)) return it;
        return null;
    }
}
