// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.car;

/**
 * Veicolo: base comune alle due famiglie di firmware (0.7.0).
 *  - VehicleClient     = SWI68 / SWI133 (servizi com.saicmotor.service.vehicle, dal launcher SWI68/SWI133)
 *  - VehicleClientEh32 = SWI69 / SWI132 (servizi EH32 "caradapter", dal launcher SWI132)
 * Stesso stato e stessi comandi: il resto dell'app non sa quale delle due sta usando (vedi Car e Firmware).
 */
public abstract class VehicleApi {

    public interface Listener {
        void onVehicleState(State s);
    }

    public static final class State {
        public boolean connected;
        public float soc = -1;            // %
        public int rangeKm = -1;
        public int chargingStatus = -1;   // codici SAIC (uguali alla SWI68), vedi chargeText
        public int predictMinutes = -1;
        public float chargeKw = 0;
        public int chargeLimit = -1;      // % (convertito dal codice SAIC)
        public int chargeLimitCode = -1;  // 1..7
        public int currentLimit = -1;     // 1..4 (6 A, 8 A, 16 A, Max), 0 = non disponibile
        public int chargeControl = -1;    // 1 in carica, 2 fermo, 3 in preparazione
        public int dischargeControl = -1; // idem per il V2L
        public int dischargeLimit = -1;   // % sotto cui il V2L si ferma
        public int dischargeMinutes = -1;
        public boolean bmsAvailable;
        public int distUnit = -1;         // 0 km, 1 miglia (dal quadro)
        public int tyreUnitCluster = -1;  // unità pressione del quadro: 0 bar, 1 kPa, 2 psi
        public int dischargeStatus = -1;
        public int loopMode = -1;         // ricircolo: 0 interno, 1 esterno, 2 auto, -1 non supportato
        public int acTemp = -1;           // 15 = LO, 16..30, 31 = HI
        public int hvacPower = -1;
        public int acOn = -1, autoOn = -1, defrostOn = -1;   // 1 acceso, 0 spento, -1 sconosciuto
        public int seatLeft = -1, seatRight = -1;          // 0..3, -1 non disponibile (dalla configurazione dell'auto)
        public int wheelHeat = -1;                         // 1 acceso, 0 spento, -1 non disponibile
        public float[] tireBar = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};   // AS, AD, PS, PD
        public float insideTemp = Float.NaN;
        public int rearFog = -1, frontFog = -1;           // 1 acceso, 0 spento, -1 non disponibile
        public boolean hasFrontFog;
        public int lka = -1;              // 1 acceso, 0 spento, -1 non disponibile
        public int lkaMode = -1;          // valore grezzo dell'auto (vedi VS_GET_LAS)
        public int opd = -1;              // One Pedal Drive: 1 acceso, 0 spento, -1 non disponibile
        public int opdInhibit;            // motivo del blocco OPD (1 in carica, 2 sistema, 3 condizioni), 0 nessuno
        public int fanLevel = -1;         // 0 spenta, 1..max, 15 auto
        public int fanMin = 1, fanMax = 11;
        public float outsideTemp = -10000f;   // °C
        /**
         * 1.0.0-beta.15: direzione dell'aria dal servizio clima (come MG4 Clima): 0 viso, 1 viso+piedi, 2 piedi,
         * 3 piedi+parabrezza, 4 parabrezza, 5 tutte e tre, 6 viso+parabrezza, 7 decisa dall'auto (AUTO); -1 non letta.
         */
        public int blowerMode = -1;
    }

    /**
     * 1.0.0-beta.15: nome della direzione come la scrive il servizio vocale SAIC (blow_mode.blow.*). Il servizio
     * vocale non ha un nome per 5 (tutte) e 6 (viso+parabrezza): li' "get.ac.blow.cur.mode" falliva con code=1.
     */
    public static String blowName(int m) {
        switch (m) {
            case 0: return "blow_mode.blow.face";
            case 1: return "blow_mode.blow.face.foot";
            case 2: return "blow_mode.blow.foot";
            case 3: return "blow_mode.blow.foot.window";
            case 4: return "blow_mode.blow.window";
            case 5: return "blow_mode.blow.face.foot.window";
            case 6: return "blow_mode.blow.face.window";
            case 7: return "blow_mode.blow.auto";
            default: return null;
        }
    }

    public abstract void setListener(Listener l);
    public abstract State last();
    public abstract void start();
    public abstract void stop();
    public abstract void pause();
    public abstract void resume();
    public abstract void setDriverTemp(int celsius);
    public abstract void setFanLevel(int level);
    public abstract void toggleAc();
    public abstract void toggleAuto();
    public abstract void pressSeatLeft();
    public abstract void pressSeatRight();
    public abstract void toggleWheelHeat();
    public abstract void toggleRearFog();
    public abstract void toggleFrontFog();
    public abstract void toggleFrontDefrost();
    public abstract void toggleRecirc();
    public abstract void setChargeLimitCode(int code);
    public abstract void setCurrentLimit(int code);
    public abstract void setCharging(boolean start);
    public abstract void setDischarging(boolean start);
    public abstract void setHvacPower(boolean on);

    /** Temperature del clima per questa famiglia: LO e HI (SWI68/133: 17 e 33). */
    public int tempLo() { return 17; }
    public int tempHi() { return 33; }
}
