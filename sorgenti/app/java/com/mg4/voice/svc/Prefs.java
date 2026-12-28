// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.SharedPreferences;

/** Impostazioni persistenti. */
public final class Prefs {
    private static final String FILE = "mg4voice";
    public static final String K_ENABLED = "assistant_enabled";   // usa il nostro assistente (focus vocale)
    public static final String K_FIRST_RUN = "first_run_done";
    public static final String K_SUPPRESS = "suppress_original";  // richiedi focus per bloccare l'originale

    private final SharedPreferences sp;

    public Prefs(Context c) { sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    public boolean enabled() { return sp.getBoolean(K_ENABLED, true); }
    public void setEnabled(boolean v) { sp.edit().putBoolean(K_ENABLED, v).apply(); }

    public static final String K_RHD = "right_hand_drive";
    /** Guida a destra: la sfera va in alto a destra (lato guidatore). Predefinito: guida a sinistra. */
    public boolean rightHandDrive() { return sp.getBoolean(K_RHD, false); }
    public void setRightHandDrive(boolean v) { sp.edit().putBoolean(K_RHD, v).apply(); }

    public static final String K_WAKE = "wake_word";
    /** Parola di attivazione "Ciao MG" / "Ehi MG". */
    public boolean wakeWord() { return sp.getBoolean(K_WAKE, true); }
    public void setWakeWord(boolean v) { sp.edit().putBoolean(K_WAKE, v).apply(); }

    public static final String K_WAKE_KWS = "wake_kws";
    /** 1.0.0-beta.8, in prova: parola di attivazione con la ricerca di parole chiave di sherpa-onnx (default: Vosk). */
    public boolean wakeKws() { return sp.getBoolean(K_WAKE_KWS, false); }
    public void setWakeKws(boolean v) { sp.edit().putBoolean(K_WAKE_KWS, v).apply(); }

    public static final String K_EDGE = "edge_glow";
    /** Bagliore colorato sui bordi dello schermo mentre l'assistente e' aperto (stile Siri). */
    public boolean edgeGlow() { return sp.getBoolean(K_EDGE, false); }   // 0.8.3: tolto
    public void setEdgeGlow(boolean v) { sp.edit().putBoolean(K_EDGE, v).apply(); }

    public static final String K_VOICE = "voice";
    /** Voce: "sara" o "nicola" (Kokoro, pre-registrate) oppure "riccardo" (Piper dal vivo). 0.9.0 */
    public String voice() {
        // 1.0.0-beta.8: una sola voce per lingua (Serena, Jessica, Gosia), dal pacchetto della lingua
        if (true) return "piper";
        String v = sp.getString(K_VOICE, "voice-it-sara");
        // fino alla 0.9.0: "sara" / "nicola" / "riccardo" (voci nell'APK)
        if ("riccardo".equals(v)) return "piper";
        if (!v.startsWith("voice-") && !"piper".equals(v)) return "voice-" + lang() + "-" + v;
        return v;
    }

    /** Lingua dell'assistente (codice del pacchetto: it, en, fr, es, de, pt-BR, pt-PT, tr, pl). 1.0 */
    public String lang() { return sp.getString("lang", "it"); }
    public void setLang(String l) { sp.edit().putString("lang", l).apply(); }

    /** Configurazione iniziale completata (1.0). */
    public boolean setupDone() { return sp.getBoolean("setup_done", false); }
    public void setSetupDone(boolean v) { sp.edit().putBoolean("setup_done", v).apply(); }

    /** Consenso a inviare allenamenti e registrazioni anonime (1.0, scelto nella configurazione). */
    // 08/12: attiva di default (scelta di Ernesto); chi l'ha spenta a mano resta spenta
    public boolean shareTraining() { return sp.getBoolean("share_training", true); }
    public void setShareTraining(boolean v) { sp.edit().putBoolean("share_training", v).apply(); }
    public void setVoice(String v) { sp.edit().putString(K_VOICE, v).apply(); }

    public static final String K_DUCK_VOL = "duck_volume";
    /** 1.0.0-beta.4: durante la conversazione abbassa anche il volume media (oltre al focus audio). */
    public boolean duckVolume() { return sp.getBoolean(K_DUCK_VOL, true); }
    public void setDuckVolume(boolean v) { sp.edit().putBoolean(K_DUCK_VOL, v).apply(); }

    /** 1.0.0-beta.10: con Android Auto o CarPlay attivo "Ehi MG" si ferma e il tasto al volante resta al loro assistente. */
    /** 1.0.0-beta.11: "MG" detto da solo attiva l'assistente (se isolato e ben riconosciuto). */
    public boolean wakeSingleWord() { return sp.getBoolean("wake_single", true); }
    public void setWakeSingleWord(boolean v) { sp.edit().putBoolean("wake_single", v).apply(); }

    public boolean pauseForProjection() { return sp.getBoolean("pause_projection", true); }
    public void setPauseForProjection(boolean v) { sp.edit().putBoolean("pause_projection", v).apply(); }
    /**
     * 1.0.0-beta.12: la stessa pausa per CarPlay, SPENTA di default. Nei log del 14-18/11 i dispositivi CarPlay erano
     * tutti scatole AI sempre collegate (AiBox, AutoKit-TBox, SmartBox, TBOX S): con la pausa MG4 Voice restava muto
     * (0 attivazioni, tasto ignorato fino a 19 volte). Chi ha un iPhone vero in CarPlay la accende.
     */
    public boolean pauseForCarPlay() { return sp.getBoolean("pause_carplay", false); }
    public void setPauseForCarPlay(boolean v) { sp.edit().putBoolean("pause_carplay", v).apply(); }

    public boolean suppressOriginal() { return sp.getBoolean(K_SUPPRESS, true); }
    public void setSuppressOriginal(boolean v) { sp.edit().putBoolean(K_SUPPRESS, v).apply(); }

    /** true la prima volta in assoluto; segna come fatto. L'assistente parte attivo al primo avvio. */
    public boolean consumeFirstRun() {
        boolean done = sp.getBoolean(K_FIRST_RUN, false);
        if (!done) sp.edit().putBoolean(K_FIRST_RUN, true).apply();
        return !done;
    }
}
