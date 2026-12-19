package com.mg4.voice.car;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import com.mg4.voice.svc.Diag;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Comandi che VrSpeechService NON gestisce sul firmware SWI68 (sedili, volante, fendinebbia, sintonia
 * radio per frequenza o per nome, ecc.): si eseguono con i client del launcher (VehicleClient, MediaClient),
 * gia' collaudati sull'auto. Un'istanza per processo, avviata dal servizio dell'assistente.
 *
 * Ogni comando restituisce la frase da pronunciare.
 */
public final class Car {

    private static Car instance;

    public final VehicleApi vehicle;
    public final MediaApi media;
    private final Context ctx;

    private Car(Context c) {
        ctx = c.getApplicationContext();
        Firmware.init(ctx);
        boolean eh32 = Firmware.isEh32();
        vehicle = eh32 ? new VehicleClientEh32(ctx) : new VehicleClient(ctx);
        media = eh32 ? new MediaClientEh32(ctx) : new MediaClient(ctx);
        vehicle.start();
        media.start();
        Diag.put("auto.firmware", Firmware.version() + " → famiglia " + (eh32 ? "EH32 (SWI69/SWI132)" : "SAIC (SWI68/SWI133)"));
        Diag.event("auto", "client veicolo e media avviati (" + (eh32 ? "EH32, dal launcher SWI132" : "SAIC, dal launcher SWI68/133") + ")");
    }

    public static synchronized Car get(Context c) {
        if (instance == null) instance = new Car(c);
        return instance;
    }

    /** Esegue un comando locale "op" (vedi Nlu) e restituisce la risposta. Da chiamare fuori dal thread principale. */
    public String run(String op, String arg) {
        Diag.event("auto", "comando locale " + op + (arg != null ? " (" + arg + ")" : ""));
        VehicleApi.State s = vehicle.last();
        switch (op) {
            case "seat.left": return seat(true, arg);
            case "seat.right": return seat(false, arg);
            case "seat.both": {
                seat(true, arg);
                seat(false, arg);
                return "off".equals(arg) ? "Spengo entrambi i sedili." : "Scaldo entrambi i sedili.";
            }
            case "wheel": {
                boolean on = !"off".equals(arg);
                if (s.wheelHeat < 0 && Firmware.isEh32()) return "Su questa auto il volante riscaldato non si può comandare dall'assistente.";
                if (s.wheelHeat < 0) { vehicle.toggleWheelHeat(); return on ? "Accendo il volante riscaldato." : "Spengo il volante riscaldato."; }
                if ((s.wheelHeat > 0) == on) return on ? "Il volante è già riscaldato." : "Il volante riscaldato è già spento.";
                vehicle.toggleWheelHeat();
                return on ? "Accendo il volante riscaldato." : "Spengo il volante riscaldato.";
            }
            case "fog.front": return toggle(s.frontFog, !"off".equals(arg), vehicle::toggleFrontFog,
                    "Accendo i fendinebbia.", "Spengo i fendinebbia.", "I fendinebbia sono già accesi.", "I fendinebbia sono già spenti.");
            case "fog.rear": return toggle(s.rearFog, !"off".equals(arg), vehicle::toggleRearFog,
                    "Accendo il retronebbia.", "Spengo il retronebbia.", "Il retronebbia è già acceso.", "Il retronebbia è già spento.");
            case "auto": return toggle(s.autoOn, !"off".equals(arg), vehicle::toggleAuto,
                    "Clima in automatico.", "Tolgo il clima automatico.", "Il clima è già in automatico.", "Il clima automatico è già spento.");
            case "recirc": {
                boolean inner = !"outside".equals(arg);
                int cur = s.loopMode;
                if (cur < 0) return "Non riesco a leggere il ricircolo.";
                if ((cur == 0) == inner) return inner ? "Il ricircolo è già attivo." : "Sto già prendendo aria da fuori.";
                vehicle.toggleRecirc();
                return inner ? "Attivo il ricircolo." : "Prendo aria da fuori.";
            }
            case "radio.freq": {
                int khz = Integer.parseInt(arg);
                MediaApi.Station st = new MediaApi.Station();
                st.band = media.bandFm();
                st.khz = khz;
                media.tune(st);
                return "Sintonizzo " + mhz(khz) + ".";
            }
            case "radio.name": {
                MediaApi.Station st = findStation(arg);
                if (st == null) return "Non trovo " + arg + " tra le stazioni.";
                media.tune(st);
                return "Metto " + (st.name.isEmpty() ? arg : st.name) + ".";
            }
            case "radio.fav": {
                List<MediaApi.Station> fav = media.last().favorites;
                if (fav == null || fav.isEmpty()) return "Non ci sono stazioni preferite.";
                media.tune(fav.get(0));
                return "Metto " + fav.get(0).label() + ".";
            }
            case "media.next": media.skip(true); return "Avanti.";
            case "media.prev": media.skip(false); return "Indietro.";
            case "media.toggle": media.playPause(); return "Fatto.";
            case "media.pause":
                if (media.last().playing) media.playPause();
                return "Metto in pausa.";
            case "call.name": {
                String num = lookupNumber(arg);
                if (num == null) return null;   // il chiamante risponde "non trovato"
                return "num:" + num;
            }
            default:
                return "Comando non ancora supportato.";
        }
    }

    /** Sedile: ciclo dell'auto spento → 3 → 2 → 1 → spento, un "premuto" alla volta. */
    private String seat(boolean left, String arg) {
        VehicleApi.State s = vehicle.last();
        int cur = left ? s.seatLeft : s.seatRight;
        String who = left ? "guidatore" : "passeggero";
        int target;
        if ("off".equals(arg)) target = 0;
        else if (arg != null && arg.matches("[1-3]")) target = Integer.parseInt(arg);
        else target = 3;
        if (cur < 0 && Firmware.isEh32()) {
            // SWI69 R45: comandi assenti; SWI132: solo se l'auto ha i sedili riscaldati (configurazione)
            return "Su questa auto i sedili riscaldati non si possono comandare dall'assistente.";
        }
        if (cur < 0) {
            // stato sconosciuto: un tocco (da spento porta al massimo)
            if (left) vehicle.pressSeatLeft(); else vehicle.pressSeatRight();
            return "Premo il riscaldamento del sedile " + who + ".";
        }
        if (cur == target) return target == 0 ? "Il sedile " + who + " è già spento." : "Il sedile " + who + " è già al livello " + target + ".";
        int presses = 0, c = cur;
        while (c != target && presses < 4) { c = c == 0 ? 3 : c - 1; presses++; }
        // tocchi distanziati: con tocchi a raffica l'auto ne perde qualcuno (verifica del 20/10)
        for (int i = 0; i < presses; i++) {
            if (i > 0) try { Thread.sleep(700); } catch (InterruptedException ignored) {}
            if (left) vehicle.pressSeatLeft(); else vehicle.pressSeatRight();
        }
        Diag.event("auto", "sedile " + who + ": da " + cur + " a " + target + " con " + presses + " tocchi");
        return target == 0 ? "Spengo il sedile " + who + "." : "Sedile " + who + " al livello " + target + ".";
    }

    private interface Act { void run(); }

    private static String toggle(int cur, boolean on, Act a, String sOn, String sOff, String already, String alreadyOff) {
        if (cur >= 0 && (cur == 1) == on) return on ? already : alreadyOff;
        a.run();
        return on ? sOn : sOff;
    }

    private MediaApi.Station findStation(String name) {
        String q = norm(name);
        if (q.isEmpty()) return null;
        MediaApi.State ms = media.last();
        MediaApi.Station best = null;
        for (List<MediaApi.Station> l : new List[]{ms.favorites, ms.stations}) {
            if (l == null) continue;
            for (MediaApi.Station st : l) {
                String n = norm(st.name);
                if (n.isEmpty()) continue;
                if (n.equals(q)) return st;
                if (best == null && (n.contains(q) || q.contains(n))) best = st;
            }
        }
        Diag.event("auto", "stazione \"" + name + "\" → " + (best == null ? "non trovata" : best.name)
                + " (preferite " + ms.favorites.size() + ", elenco " + ms.stations.size() + ")");
        return best;
    }

    /** Cerca il numero nella rubrica Android (se il telefono la sincronizza li'). */
    private String lookupNumber(String name) {
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(name));
            try (Cursor c = ctx.getContentResolver().query(uri,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    Diag.event("telefono", "rubrica: \"" + name + "\" → " + c.getString(0) + " (" + c.getCount() + " risultati)");
                    return c.getString(1);
                }
            }
            Diag.event("telefono", "rubrica: \"" + name + "\" non trovato");
        } catch (Throwable e) {
            Diag.error("telefono", "rubrica non leggibile: " + e);
        }
        return null;
    }

    static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        n = n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", "").trim();
        n = n.replaceAll("\\bradio\\b", "").replaceAll("\\s+", "");
        return n;
    }

    private static String mhz(int khz) {
        int whole = khz / 1000, dec = (khz % 1000) / 100;
        return whole + (dec > 0 ? " e " + dec : "") + " megahertz";
    }
}
