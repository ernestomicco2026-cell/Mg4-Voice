// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.ui;

/** 1.0.0-beta.14: accesso per la prova della build alle parti in Java puro di Procedures (che e' package-private). */
public final class ProceduresProbe {
    private ProceduresProbe() {}
    public static final long MIC_WAIT_MS = Procedures.MIC_WAIT_MS;
    public static String cannotStart(boolean ready, String stt, int steps) { return Procedures.cannotStart(ready, stt, steps); }
    public static String text(String why) { return Procedures.cannotStartText(why); }
}
