// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.provider.Settings;

import com.mg4.voice.car.Car;
import com.mg4.voice.car.MediaApi;
import com.mg4.voice.car.MediaClient;
import com.mg4.voice.car.VehicleApi;
import com.mg4.voice.svc.AssistantService;
import com.mg4.voice.svc.Diag;
import com.mg4.voice.svc.LogUploader;
import com.mg4.voice.svc.Vr;
import com.mg4.voice.svc.VrCall;

import java.util.ArrayList;
import java.util.List;

/**
 * Verifica guidata: la "scaletta" di prove delle Impostazioni. Ogni passo si esegue da solo o, se serve,
 * chiede qualcosa all'utente (premere il tasto al volante, parlare, confermare di aver sentito la voce).
 * Ogni esito finisce nel log. Tutti i passi girano fuori dal thread principale.
 */
final class GuidedCheck {

    enum Status { TODO, RUNNING, OK, FAIL, SKIP }

    /** Cosa serve dalla schermata: domande, istruzioni a schermo, contesto. */
    interface Host {
        Context ctx();
        /** Domanda Sì/No bloccante; null se l'utente annulla o scade il tempo. */
        Boolean ask(String title, String question);
        /** Istruzione mostrata finche' non si chiama hidePrompt(). */
        void prompt(String title, String text);
        void hidePrompt();
        boolean cancelled();
        /** 1.0.0-beta.14: ferma tutta la procedura (es. microfono tenuto da un altro programma dell'auto). */
        void abort();
    }

    static final class Step {
        final String title, hint;
        final Runner run;
        Status status = Status.TODO;
        String detail = "";
        Step(String title, String hint, Runner run) { this.title = title; this.hint = hint; this.run = run; }
    }

    /** Ritorna l'esito; il dettaglio va in step.detail. */
    interface Runner { Status run(Step s, Host h) throws Exception; }

    private final Vr vr;

    GuidedCheck(Context c) {
        vr = new Vr(c);
        vr.bind();
    }

    void release() { vr.unbind(); }

    Vr vr() { return vr; }

    List<Step> steps() {
        List<Step> l = new ArrayList<>();

        l.add(new Step("Permessi", "Microfono, overlay e memoria", (s, h) -> {
            Context c = h.ctx();
            boolean mic = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            boolean ov = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
            boolean st = c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            s.detail = "microfono " + yn(mic) + " · overlay " + yn(ov) + " · memoria " + yn(st);
            return mic && ov ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Assistente avviato", "Il servizio di MG4 Voce è in esecuzione", (s, h) -> {
            if (!AssistantService.running()) {
                Intent i = new Intent(h.ctx(), AssistantService.class);
                if (Build.VERSION.SDK_INT >= 26) h.ctx().startForegroundService(i); else h.ctx().startService(i);
                waitFor(() -> AssistantService.running(), 4000);
            }
            s.detail = AssistantService.running() ? "in esecuzione" : "non parte (assistente spento nelle impostazioni?)";
            return AssistantService.running() ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Collegamento comandi auto", "VrSpeechService (servizio vocale SAIC)", (s, h) -> {
            if (!com.mg4.voice.car.Firmware.hasVrService()) { s.detail = com.mg4.voice.car.Firmware.model() + ": servizio vocale SAIC assente, comandi dai servizi dell'auto"; return Status.SKIP; }
            boolean ok = VrCall.ensureBound(vr, 4000);
            s.detail = ok ? "collegato" : "non risponde";
            return ok ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Lettura batteria", "Legge la percentuale dalla vettura", (s, h) -> {
            if (!com.mg4.voice.car.Firmware.hasVrService()) {
                Car c = Car.get(h.ctx());
                waitFor(() -> c.vehicle.last().soc >= 0, 6000);
                float soc = c.vehicle.last().soc;
                s.detail = soc >= 0 ? Math.round(soc) + "% (servizi dell'auto)" : "non leggibile";
                return soc >= 0 ? Status.OK : Status.FAIL;
            }
            VrCall.Outcome o = VrCall.sync(vr, Vr.action("get.battery.percentage"), "verifica");
            Object v = o.result != null && o.result.data != null ? o.result.data.get(Vr.EXTRA + "battery_percentage") : null;
            s.detail = v != null ? v + "%" : o.describe();
            return v != null ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Lettura autonomia", "Chilometri rimanenti", (s, h) -> {
            if (!com.mg4.voice.car.Firmware.hasVrService()) {
                Car c = Car.get(h.ctx());
                waitFor(() -> c.vehicle.last().rangeKm >= 0, 6000);
                int km = c.vehicle.last().rangeKm;
                s.detail = km >= 0 ? km + " km (servizi dell'auto)" : "non leggibile";
                return km >= 0 ? Status.OK : Status.FAIL;
            }
            VrCall.Outcome o = VrCall.sync(vr, Vr.action("get.mileage"), "verifica");
            Object v = o.result != null && o.result.data != null ? o.result.data.get(Vr.EXTRA + "mileage.num") : null;
            s.detail = v != null ? v + " km" : o.describe();
            return v != null ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Servizi auto del launcher", "Clima, sedili, ricarica (come MG4 Launcher)", (s, h) -> {
            Car car = Car.get(h.ctx());
            waitFor(() -> car.vehicle.last().connected && car.vehicle.last().soc >= 0, 6000);
            VehicleApi.State v = car.vehicle.last();
            s.detail = "collegato " + yn(v.connected) + " · batteria " + v.soc + "% · temp " + v.acTemp
                    + " · sedili " + v.seatLeft + "/" + v.seatRight + " · volante " + v.wheelHeat;
            return v.connected ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Blocco assistente originale", "Focus vocale di Android Automotive", (s, h) -> {
            if (!com.mg4.voice.car.Firmware.hasVrService()) { s.detail = com.mg4.voice.car.Firmware.model() + ": assistente originale assente, niente da bloccare"; return Status.SKIP; }
            waitFor(AssistantService::focusOwned, 3000);
            boolean own = AssistantService.focusOwned();
            s.detail = (own ? "focus nostro" : "focus NON nostro") + " · car service " + yn(AssistantService.focusConnected())
                    + (AssistantService.lastFocusMsg.isEmpty() ? "" : " · " + AssistantService.lastFocusMsg);
            return own ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Voce italiana", "Ascolta una frase e conferma", (s, h) -> {
            waitFor(AssistantService::ttsReady, 8000);
            if (!AssistantService.ttsReady()) { s.detail = "voce non pronta (" + AssistantService.ttsName() + ")"; return Status.FAIL; }
            Intent i = new Intent(h.ctx(), AssistantService.class).setAction(AssistantService.ACTION_SPEAK)
                    .putExtra("text", "Ciao, sono il tuo assistente MG. Mi senti bene?");
            if (Build.VERSION.SDK_INT >= 26) h.ctx().startForegroundService(i); else h.ctx().startService(i);
            Thread.sleep(3500);
            Boolean ok = h.ask("Voce italiana", "Hai sentito la frase in italiano?");
            s.detail = AssistantService.ttsName() + " · " + (ok == null ? "nessuna risposta" : ok ? "sentita" : "NON sentita");
            return ok == null ? Status.SKIP : ok ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Microfono", "Parla per 3 secondi", (s, h) -> {
            AssistantService.holdMic(6000);   // la parola di attivazione libera il microfono
            Thread.sleep(400);
            h.prompt("Microfono", "Parla normalmente per 3 secondi…");
            try {
                int[] src = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
                String best = null; int bestPeak = 0;
                for (int k = 0; k < src.length; k++) {
                    int peak = recordPeak(src[k], 1500);
                    String name = k == 0 ? "VOICE_RECOGNITION" : "MIC";
                    Diag.event("verifica", "microfono " + name + " picco " + peak);
                    if (peak > bestPeak) { bestPeak = peak; best = name; }
                }
                s.detail = best == null ? "nessun campione (microfono occupato?)" : "migliore " + best + ", picco " + bestPeak;
                return bestPeak > 600 ? Status.OK : Status.FAIL;
            } finally { h.hidePrompt(); }
        }));

        l.add(new Step("Riconoscimento vocale", "Dì \"che temperatura c'è\"", (s, h) -> {
            waitFor(AssistantService::sttReady, 15000);
            if (!AssistantService.sttReady()) { s.detail = "non pronto: " + AssistantService.sttName(); return Status.FAIL; }
            long t0 = System.currentTimeMillis();
            h.prompt("Riconoscimento", "Quando compare la sfera dì: \"che temperatura c'è\"");
            Intent i = new Intent(h.ctx(), AssistantService.class).setAction(AssistantService.ACTION_OPEN);
            if (Build.VERSION.SDK_INT >= 26) h.ctx().startForegroundService(i); else h.ctx().startService(i);
            waitFor(() -> AssistantService.lastHeardMs > t0, 15000);
            h.hidePrompt();
            boolean got = AssistantService.lastHeardMs > t0;
            // 0.7.0: conta solo se ha capito davvero la domanda (prima bastava una frase qualsiasi, anche "comunale")
            boolean right = got && AssistantService.lastResult != null && AssistantService.lastResult.what != null
                    && AssistantService.lastResult.what.contains("get.ac.cur.temp");
            s.detail = got ? "sentito: \"" + AssistantService.lastHeard + "\"" + (right ? " · capito" : " · NON è la frase giusta") : "nessuna frase riconosciuta";
            Thread.sleep(2500);
            AssistantService.closeOverlay();
            return right ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Parola di attivazione", "Dì \"Ehi MG\" oppure \"Ciao MG\"", (s, h) -> {
            if (!new com.mg4.voice.svc.Prefs(h.ctx()).wakeWord()) { s.detail = "disattivata nelle impostazioni"; return Status.SKIP; }
            waitFor(AssistantService::wakeRunning, 8000);
            if (!AssistantService.wakeRunning()) { s.detail = "non in ascolto (modello non pronto o microfono occupato)"; return Status.FAIL; }
            long t0 = System.currentTimeMillis();
            h.prompt("Parola di attivazione", "Dì ad alta voce: \"Ehi MG\" (hai 15 secondi)");
            waitFor(() -> AssistantService.lastWakeMs > t0, 15000);
            h.hidePrompt();
            boolean ok = AssistantService.lastWakeMs > t0;
            s.detail = ok ? "riconosciuta in " + (AssistantService.lastWakeMs - t0) / 100 / 10.0 + " s" : "non riconosciuta";
            Thread.sleep(1500);
            AssistantService.closeOverlay();
            return ok ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Tasto vocale al volante", "Si apre il nostro, non l'originale", (s, h) -> {
            long t0 = System.currentTimeMillis();
            h.prompt("Tasto al volante", "Premi BREVEMENTE il tasto vocale al volante (hai 20 secondi)");
            waitFor(() -> AssistantService.lastVoiceKeyMs > t0, 20000);
            h.hidePrompt();
            if (AssistantService.lastVoiceKeyMs <= t0) { s.detail = "tasto 287 non ricevuto"; return Status.FAIL; }
            Thread.sleep(1500);
            boolean ours = AssistantService.overlayShowing();
            Boolean original = com.mg4.voice.car.Firmware.hasVrService() ? h.ask("Tasto al volante", "Si è aperto ANCHE l'assistente originale in inglese?") : Boolean.FALSE;
            AssistantService.closeOverlay();
            s.detail = "tasto ricevuto · nostro " + (ours ? "aperto" : "NON aperto") + " · originale "
                    + (original == null ? "?" : original ? "APERTO" : "non aperto");
            return ours && Boolean.FALSE.equals(original) ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Comando clima", "Temperatura +1 e ritorno", (s, h) -> {
            Car car0 = Car.get(h.ctx());
            int hvacBefore = car0.vehicle.last().hvacPower;
            if (!com.mg4.voice.car.Firmware.hasVrService()) {
                int t0 = car0.vehicle.last().acTemp;
                if (t0 < 0) { s.detail = "temperatura non leggibile"; return Status.FAIL; }
                int t1 = t0 < car0.vehicle.tempHi() ? t0 + 1 : t0 - 1;
                car0.vehicle.setDriverTemp(t1);
                waitFor(() -> car0.vehicle.last().acTemp == t1, 5000);
                boolean moved = car0.vehicle.last().acTemp == t1;
                car0.vehicle.setDriverTemp(t0);
                Thread.sleep(2000);
                if (hvacBefore == 0 && car0.vehicle.last().hvacPower == 1) car0.vehicle.setHvacPower(false);
                s.detail = t0 + "° → " + t1 + "° " + (moved ? "ok" : "NON cambiata") + " → " + car0.vehicle.last().acTemp + "° (servizi dell'auto)";
                return moved ? Status.OK : Status.FAIL;
            }
            Intent up = Vr.action("ac.temp.up").putExtra(Vr.EXTRA + "drive_type", 0);
            Intent down = Vr.action("ac.temp.down").putExtra(Vr.EXTRA + "drive_type", 0);
            VrCall.Outcome a = VrCall.action(vr, up, "verifica", 3000);
            Thread.sleep(2000);
            VrCall.Outcome b = VrCall.action(vr, down, "verifica", 3000);
            // "temperatura +" accende il clima se era spento (verifica del 20/10): lo rispegno
            Thread.sleep(1500);
            boolean reOff = false;
            if (hvacBefore == 0 && car0.vehicle.last().hvacPower == 1) { car0.vehicle.setHvacPower(false); reOff = true; }
            s.detail = "su: " + a.describe() + " · giù: " + b.describe() + (reOff ? " · clima rispento" : "");
            return a.ok() && b.ok() ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Sedile guidatore", "Un tocco e ritorno (servizio clima)", (s, h) -> {
            Car car = Car.get(h.ctx());
            int before = car.vehicle.last().seatLeft;
            if (before < 0) { s.detail = "stato sedile non leggibile"; return Status.FAIL; }
            car.vehicle.pressSeatLeft();
            Thread.sleep(3500);
            int after = car.vehicle.last().seatLeft;
            // riporta com'era (ciclo 0 → 3 → 2 → 1 → 0), un tocco alla volta, controllando l'auto
            int n = 0;
            while (car.vehicle.last().seatLeft != before && n < 4) {
                car.vehicle.pressSeatLeft();
                n++;
                Thread.sleep(1800);
            }
            int fin = car.vehicle.last().seatLeft;
            s.detail = "livello " + before + " → " + after + " → " + fin + " (" + n + " tocchi di ripristino)";
            return after != before && fin == before ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Radio e media", "Sorgente e stazioni salvate", (s, h) -> {
            Car car = Car.get(h.ctx());
            waitFor(() -> car.media.last().source != 0, 5000);
            MediaApi.State m = car.media.last();
            s.detail = "sorgente " + MediaClient.sourceName(m.source) + " · \"" + m.title + "\" · preferite "
                    + m.favorites.size() + " · stazioni " + m.stations.size();
            return m.source != 0 ? Status.OK : Status.FAIL;
        }));

        l.add(new Step("Log", "Salvataggio e invio automatico", (s, h) -> {
            Diag.Saved sv = Diag.saveLog(h.ctx());
            Thread.sleep(6000);
            String up = LogUploader.configured() ? LogUploader.status() : "invio non configurato";
            s.detail = (sv.paths.isEmpty() ? "nessun file" : sv.paths.size() + " copie") + (sv.onUsb ? " (anche USB)" : "")
                    + " · invio: " + (up.isEmpty() ? "in corso" : up);
            return sv.paths.isEmpty() ? Status.FAIL : Status.OK;
        }));
        return l;
    }

    // ------------------------------------------------------------------ util

    interface Cond { boolean ok(); }

    /** Come waitFor, senza eccezione (ritorna se interrotto). */
    static void waitForQuiet(Cond c, long ms) {
        try { waitFor(c, ms); } catch (InterruptedException ignored) {}
    }

    static void waitFor(Cond c, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!c.ok() && System.currentTimeMillis() < end) Thread.sleep(150);
    }

    private static int recordPeak(int source, long ms) {
        AudioRecord r = null;
        try {
            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            r = new AudioRecord(source, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 6400));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) return 0;
            r.startRecording();
            short[] b = new short[1600];
            int peak = 0;
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                int n = r.read(b, 0, b.length);
                for (int i = 0; i < n; i++) peak = Math.max(peak, Math.abs(b[i]));
            }
            return peak;
        } catch (Throwable e) {
            return 0;
        } finally {
            if (r != null) { try { r.stop(); } catch (Throwable ignored) {} r.release(); }
        }
    }

    private static String yn(boolean b) { return b ? "sì" : "no"; }
}
