// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * Sintetizzatore basato sul TextToSpeech di Android, forzato in italiano.
 * Funziona offline se sul sistema e' installato un motore con voce italiana
 * (Google TTS, Cerence, Samsung, ecc.). E' il motore predefinito della beta.
 */
public final class SystemTts implements TtsEngine {

    private final Context ctx;
    private TextToSpeech tts;
    private Listener listener;
    private volatile boolean ready;
    private volatile boolean italian;
    private volatile boolean speaking;

    public SystemTts(Context c) { this.ctx = c.getApplicationContext(); }

    @Override
    public void init(final Listener l) {
        this.listener = l;
        tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int st) {
                if (st != TextToSpeech.SUCCESS) {
                    if (listener != null) listener.onError("TTS init fallito (" + st + ")");
                    return;
                }
                int r = tts.setLanguage(Locale.ITALIAN);
                italian = (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED);
                if (italian) {
                    tts.setLanguage(Locale.ITALY);
                    tts.setSpeechRate(1.02f);
                    tts.setPitch(1.0f);
                }
                ready = true;
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        speaking = true;
                        if (listener != null) listener.onSpeakStart();
                    }
                    @Override public void onDone(String id) {
                        speaking = false;
                        if (listener != null) listener.onSpeakDone();
                    }
                    @Override public void onError(String id) {
                        speaking = false;
                        if (listener != null) listener.onSpeakDone();
                    }
                });
                if (listener != null) listener.onReady(italian);
            }
        });
    }

    @Override
    public void speak(String text) {
        if (!ready || tts == null || text == null || text.isEmpty()) return;
        Bundle p = new Bundle();
        p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p, "mg4voice-" + System.currentTimeMillis());
    }

    @Override public void stop() { if (tts != null) tts.stop(); speaking = false; }
    @Override public boolean isSpeaking() { return speaking; }
    @Override public boolean isItalianAvailable() { return italian; }
    @Override public String name() { return "TTS di sistema (italiano)"; }

    @Override
    public void shutdown() {
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        ready = false;
    }
}
