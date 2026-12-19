package com.mg4.voice.audio;

/**
 * Sintetizzatore vocale (astratto) per permettere piu' motori:
 *  - {@link SystemTts}: TTS di Android con voce italiana (default della beta, offline, senza download).
 *  - in futuro un motore Piper/sherpa-onnx (vedi README) con la stessa interfaccia.
 */
public interface TtsEngine {

    interface Listener {
        /** Il motore e' pronto; italianAvailable indica se esiste una voce italiana utilizzabile. */
        void onReady(boolean italianAvailable);
        /** Inizio/fine pronuncia, utile per animare la sfera e gestire il microfono. */
        void onSpeakStart();
        void onSpeakDone();
        void onError(String message);
    }

    void init(Listener listener);

    /** Pronuncia la frase in italiano. */
    void speak(String text);

    /** Ferma la pronuncia in corso. */
    void stop();

    boolean isSpeaking();

    boolean isItalianAvailable();

    /** Nome leggibile del motore, per le impostazioni. */
    String name();

    void shutdown();
}
