// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.car;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Media e radio: base comune alle due famiglie di firmware (0.7.0), come VehicleApi.
 *  - MediaClient     = SWI68 / SWI133
 *  - MediaClientEh32 = SWI69 / SWI132 (dal launcher SWI132)
 * Attenzione: i codici di BANDA cambiano (SWI68 AM 1 / FM 2, EH32 AM 0 / FM 1; DAB 4 per entrambe): usare bandFm().
 */
public abstract class MediaApi {

    /**
     * 1.0.0-beta.12: nel log non il nome del dispositivo (lo sceglie il proprietario e puo' contenere il suo nome:
     * "iPhone di …"), ma solo che cosa e': "scatola AI" o "telefono".
     */
    public static String deviceKind(String name) {
        if (name == null || name.trim().isEmpty()) return "senza nome";
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.matches(".*(box|autokit|carlinkit|ottocast|cplay2air|dongle|adapter).*") ? "scatola AI" : "telefono";
    }

    public interface Listener {
        void onMediaState(State s);
    }

    public static final class State {
        public int source;                 // sorgente attiva o scelta
        public boolean playing;
        public String title = "";
        public String subtitle = "";
        public long positionMs = -1, durationMs = -1;
        public int radioBand = -1;
        public String radioFreq = "";      // es. "101,5"
        public String radioUnit = "MHz";
        public String stationKey = "";     // stazione in onda (per evidenziarla tra i preferiti)
        public boolean stationIsFavorite;
        public Bitmap logo;                // logo della stazione in onda, se disponibile
        public List<Station> favorites = new ArrayList<>();
        public List<Station> stations = new ArrayList<>();   // elenco della banda in onda (FM o DAB)
        public boolean scanning;                              // ricerca stazioni in corso
        public int radioKhz;                                  // frequenza FM in onda (per evidenziarla)
        public int deviceType;             // 0 nessuno, 1 CarPlay, 2 Android Auto
        public String deviceName = "";
        public final List<Integer> sources = new ArrayList<>();
        // indicazioni di navigazione da CarPlay/AA
        public boolean tbtActive;
        public String tbtDistance = "", tbtRoad = "";
    }

    public static final class Station {
        public int band, khz, eid, secId, index, pty, type, channel;
        public long sid;
        public String name = "", ensemble = "";
        public String key = "";
        public Bitmap logo;

        /** Nome breve da mostrare: nome RDS/DAB o frequenza. */
        public String label() {
            if (!name.isEmpty()) return name;
            if (khz > 0 && khz < 3000) return khz + " kHz";   // AM (i codici di banda cambiano tra le famiglie)
            return String.format(java.util.Locale.ITALY, "%.1f", khz / 1000f);
        }

        /** Seconda riga nell'elenco: frequenza (FM) o multiplex (DAB). */
        public String detail() {
            if (band == 4) return ensemble.isEmpty() ? "DAB+" : "DAB+ · " + ensemble;
            if (khz > 0 && khz < 3000) return khz + " kHz";
            return String.format(java.util.Locale.ITALY, "%.1f MHz", khz / 1000f);
        }

        org.json.JSONObject toJson() throws Exception {
            return new org.json.JSONObject().put("band", band).put("khz", khz).put("sid", sid).put("eid", eid)
                    .put("index", index).put("pty", pty).put("type", type).put("channel", channel)
                    .put("name", name).put("ensemble", ensemble);
        }
    }

    /**
     * 1.0.0-beta.15: risposta da dire se la radio di questa auto ora non si puo' comandare (radio vecchia, servizio
     * appena avviato, codici non sicuri); null = si puo'.
     */
    public String radioVoiceBlock() { return null; }

    public abstract void setListener(Listener l);
    public abstract State last();
    public abstract void start();
    public abstract void pause();
    public abstract void resume();
    public abstract void stop();
    public abstract void cycleSource(int dir);
    public abstract void selectSource(int src);
    public abstract void switchBand(int band);
    public abstract void tune(Station st);
    public abstract void playPause();
    public abstract void skip(boolean forward);
    public abstract boolean openProjection();
    public abstract void openRemoteNavigation();

    /** Codice della banda FM per questa famiglia. */
    public abstract int bandFm();
}
