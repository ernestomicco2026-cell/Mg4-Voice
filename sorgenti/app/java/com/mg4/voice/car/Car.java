// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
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
            // 1.0.0-beta.15: radio vecchia (SWI68 R40-R59) non sicura: meglio dirlo che rischiare
            case "radio.freq": case "radio.name": case "radio.tune": case "radio.fav": case "radio.fav.next": case "radio.fav.prev":
            case "media.next": case "media.prev": case "media.toggle": case "media.pause": {
                String rb = (op.startsWith("radio.") || media.last().source == 1 /* SRC_RADIO */) ? media.radioVoiceBlock() : null;
                if (rb != null) return rb;
                return radioOrMedia(op, arg);
            }
            case "call.name":
                return radioOrMedia(op, arg);
            default:
                return "Comando non ancora supportato.";
        }
    }

    private String radioOrMedia(String op, String arg) {
        switch (op) {
            case "radio.freq": {
                int khz = Integer.parseInt(arg);
                MediaApi.Station st = new MediaApi.Station();
                st.band = media.bandFm();
                st.khz = khz;
                media.tune(st);
                return "Sintonizzo " + mhz(khz) + ".";
            }
            case "radio.name": {
                lastSuggestions = new java.util.ArrayList<>();
                MediaApi.Station st = findStation(arg);
                if (st == null) {
                    // 1.0.0-beta.8 (log: "lei", "p lei" → non trovata): le 2-3 stazioni piu' simili, da proporre
                    lastSuggestions = similarStations(arg, 3);
                    if (lastSuggestions.isEmpty()) return "Non trovo " + arg + " tra le stazioni.";
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < lastSuggestions.size(); i++) {
                        if (i > 0) sb.append(i == lastSuggestions.size() - 1 ? com.mg4.voice.i18n.Tr.or() : ", ");
                        sb.append(lastSuggestions.get(i).label());
                    }
                    return "Non trovo " + arg + ". Intendi " + sb + "?";
                }
                media.tune(st);
                return "Metto " + (st.name.isEmpty() ? arg : st.name) + ".";
            }
            case "radio.tune": {   // stazione scelta tra quelle proposte
                int i = Integer.parseInt(arg);
                if (lastSuggestions == null || i < 0 || i >= lastSuggestions.size()) return "Non trovo la stazione.";
                MediaApi.Station st = lastSuggestions.get(i);
                media.tune(st);
                return "Metto " + st.label() + ".";
            }
            case "radio.fav": {
                List<MediaApi.Station> fav = media.last().favorites;
                if (fav == null || fav.isEmpty()) return "Non ci sono stazioni preferite.";
                media.tune(fav.get(0));
                return "Metto " + fav.get(0).label() + ".";
            }
            case "radio.fav.next": case "radio.fav.prev": {
                // 1.0.0-beta.8: "un'altra preferita" = la preferita dopo quella in onda (non si salva niente)
                MediaApi.State ms = media.last();
                List<MediaApi.Station> fav = ms.favorites;
                if (fav == null || fav.isEmpty()) return "Non ci sono stazioni preferite.";
                int cur = currentFavorite(ms);
                int n = fav.size();
                int next = cur < 0 ? 0 : ("radio.fav.next".equals(op) ? (cur + 1) % n : (cur - 1 + n) % n);
                Diag.event("auto", "preferita " + ("radio.fav.next".equals(op) ? "successiva" : "precedente") + ": da "
                        + (cur < 0 ? "nessuna" : fav.get(cur).label()) + " a " + fav.get(next).label() + " (" + n + " preferite)");
                if (n == 1 && cur == 0) return "C'è solo una stazione preferita.";
                media.tune(fav.get(next));
                return "Metto " + fav.get(next).label() + ".";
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

    /** Stazioni proposte dopo "Non trovo ... Intendi ...?" (1.0.0-beta.8). */
    public volatile List<MediaApi.Station> lastSuggestions = new java.util.ArrayList<>();

    /** Posizione della stazione in onda tra le preferite, oppure -1. */
    private static int currentFavorite(MediaApi.State ms) {
        List<MediaApi.Station> fav = ms.favorites;
        for (int i = 0; i < fav.size(); i++) {
            MediaApi.Station f = fav.get(i);
            if (!ms.stationKey.isEmpty() && ms.stationKey.equals(f.key)) return i;
        }
        for (int i = 0; i < fav.size(); i++) {
            MediaApi.Station f = fav.get(i);
            if (f.band != 4 && ms.radioKhz > 0 && f.khz == ms.radioKhz) return i;
            if (!f.name.isEmpty() && norm(f.name).equals(norm(ms.title))) return i;
        }
        return -1;
    }

    /** Le stazioni (preferite ed elenco) con il nome piu' simile a quello detto, senza doppioni. */
    private List<MediaApi.Station> similarStations(String name, int max) {
        String q = norm(name);
        List<MediaApi.Station> out = new java.util.ArrayList<>();
        if (q.isEmpty()) return out;
        MediaApi.State ms = media.last();
        java.util.Map<String, Double> score = new java.util.HashMap<>();
        java.util.Map<String, MediaApi.Station> byName = new java.util.LinkedHashMap<>();
        for (List<MediaApi.Station> l : new List[]{ms.favorites, ms.stations}) {
            if (l == null) continue;
            for (MediaApi.Station st : l) {
                String n = norm(st.name);
                if (n.isEmpty() || byName.containsKey(n)) continue;
                double sc = com.mg4.voice.nlu.Nlu.similarity(q, n);
                // nomi lunghi ("radioitalia" dentro "radioitaliasolomusicaitaliana"): conta anche l'inizio
                if (n.length() > q.length()) sc = Math.max(sc, com.mg4.voice.nlu.Nlu.similarity(q, n.substring(0, q.length())) * 0.9);
                if (sc < 0.34) continue;
                byName.put(n, st);
                score.put(n, sc + (ms.favorites.contains(st) ? 0.05 : 0));
            }
        }
        List<String> keys = new java.util.ArrayList<>(byName.keySet());
        java.util.Collections.sort(keys, (a, b) -> Double.compare(score.get(b), score.get(a)));
        for (String k : keys) { if (out.size() >= max) break; out.add(byName.get(k)); }
        Diag.event("auto", "stazioni simili a \"" + name + "\": " + keys.subList(0, Math.min(keys.size(), max)));
        return out;
    }

    /** Cerca il numero nella rubrica Android (se il telefono la sincronizza li'). */
    private String lookupNumber(String name) {
        // 1.0.0-beta.6: senza il permesso della rubrica lo si concede subito (app firmata con la chiave di sistema)
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            com.mg4.voice.svc.Perms.grantAll(ctx);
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
