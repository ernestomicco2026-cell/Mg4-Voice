// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;

/**
 * STT con lo SpeechRecognizer di Android in italiano. Richiede un servizio di riconoscimento
 * sul sistema; su molte radio SAIC potrebbe non esserci, nel qual caso isAvailable() e' false
 * e si usa l'inserimento a mano nell'overlay (o, in futuro, il motore Vosk offline).
 */
public final class SystemStt implements SttEngine {

    private final Context ctx;
    private SpeechRecognizer recognizer;
    private Listener listener;
    private volatile boolean running;

    public SystemStt(Context c) { this.ctx = c.getApplicationContext(); }

    @Override
    public boolean isAvailable() {
        return SpeechRecognizer.isRecognitionAvailable(ctx);
    }

    @Override
    public void start(final Listener l) {
        this.listener = l;
        if (!isAvailable()) {
            if (l != null) l.onError("Nessun riconoscitore vocale sul sistema");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { if (listener != null) listener.onReady(); }
                @Override public void onBeginningOfSpeech() { if (listener != null) listener.onBeginningOfSpeech(); }
                @Override public void onRmsChanged(float rms) {
                    // rms in dB circa -2..10; normalizzo grossolanamente a 0..1
                    float lvl = Math.max(0f, Math.min(1f, (rms + 2f) / 12f));
                    if (listener != null) listener.onRms(lvl);
                }
                @Override public void onBufferReceived(byte[] bytes) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onError(int error) {
                    running = false;
                    if (listener != null) { listener.onError(errText(error)); listener.onEnd(); }
                }
                @Override public void onResults(Bundle results) {
                    running = false;
                    String t = first(results);
                    if (listener != null) { if (t != null) listener.onFinal(t); listener.onEnd(); }
                }
                @Override public void onPartialResults(Bundle results) {
                    String t = first(results);
                    if (t != null && listener != null) listener.onPartial(t);
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "it-IT");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
        running = true;
        recognizer.startListening(i);
    }

    private static String first(Bundle results) {
        if (results == null) return null;
        ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (list != null && !list.isEmpty()) ? list.get(0) : null;
    }

    private static String errText(int e) {
        switch (e) {
            case SpeechRecognizer.ERROR_AUDIO: return "errore audio";
            case SpeechRecognizer.ERROR_CLIENT: return "errore client";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "permesso microfono mancante";
            case SpeechRecognizer.ERROR_NETWORK: return "errore di rete";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "timeout di rete";
            case SpeechRecognizer.ERROR_NO_MATCH: return "non ho capito";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "riconoscitore occupato";
            case SpeechRecognizer.ERROR_SERVER: return "errore del server";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "non ho sentito nulla";
            default: return "errore (" + e + ")";
        }
    }

    @Override public void stop() { if (recognizer != null) recognizer.stopListening(); }
    @Override public void cancel() { running = false; if (recognizer != null) recognizer.cancel(); }
    @Override public String name() { return "SpeechRecognizer di sistema (it-IT)"; }

    @Override
    public void shutdown() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        running = false;
    }
}
