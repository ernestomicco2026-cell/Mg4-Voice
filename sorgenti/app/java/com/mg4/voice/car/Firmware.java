// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.car;

import java.lang.reflect.Method;

/**
 * Quale software dell'infotainment c'e' sull'auto (0.7.0). Dalla proprieta' ro.build.mt2712.version
 * ("SWI68-29958-1300R69", "SWI69-...", "SWI132-...", "SWI133-..."), come i launcher MG4.
 *
 * Due famiglie, verificate sui firmware originali (21/10/2026):
 *  - SAIC  (SWI68, SWI133): assistente originale + VrSpeechService, servizi com.saicmotor.service.vehicle/media/radio;
 *  - EH32  (SWI69, SWI132): nessun assistente originale, servizi "caradapter" (come i launcher SWI69/SWI132).
 * Tutte Android 9, firmate con la stessa chiave di sistema (test-keys C8A2E9BC…): lo stesso APK va su tutte.
 */
public final class Firmware {

    private Firmware() {}

    private static volatile String version;
    /** Riserva se la proprieta' manca: famiglia dedotta dalle app installate (come i launcher MG4). */
    private static volatile Boolean eh32ByApps;

    /** Da chiamare all'avvio: se la versione non e' leggibile, deduce la famiglia dalle app originali installate. */
    public static void init(android.content.Context c) {
        if (!model().isEmpty() || eh32ByApps != null) return;
        android.content.pm.PackageManager pm = c.getPackageManager();
        boolean vr = installed(pm, "com.saicmotor.voiceservice") || installed(pm, "com.saicmotor.hmi.launcher");
        boolean mgHome = installed(pm, "com.saicmotor.launcher") || installed(pm, "com.saicmotor.adapterservice");
        eh32ByApps = !vr && mgHome;
    }

    private static boolean installed(android.content.pm.PackageManager pm, String p) {
        try { pm.getPackageInfo(p, 0); return true; } catch (Exception e) { return false; }
    }

    /** Versione completa, es. "SWI68-29958-1300R69" ("" se non leggibile). */
    public static String version() {
        String v = version;
        if (v != null) return v;
        String s = prop("ro.build.mt2712.version");
        if (s.isEmpty()) s = prop("ro.build.display.id");
        version = s;
        return s;
    }

    /** "SWI68", "SWI69", "SWI132", "SWI133" o "" se sconosciuto. */
    public static String model() {
        String v = version().toUpperCase(java.util.Locale.ROOT);
        for (String m : new String[]{"SWI132", "SWI133", "SWI68", "SWI69"}) if (v.startsWith(m)) return m;
        return "";
    }

    public static boolean isSwi133() { return "SWI133".equals(model()); }
    public static boolean isSwi132() { return "SWI132".equals(model()); }
    public static boolean isSwi69() { return "SWI69".equals(model()); }

    /** Sedili e volante riscaldati: solo Luxury/Trophy X-Power (SWI68, SWI133). Modello sconosciuto: si prova. */
    public static boolean seatsHeated() {
        String m = model();
        return m.isEmpty() || "SWI68".equals(m) || "SWI133".equals(m);
    }

    /** Famiglia EH32 (SWI69, SWI132): niente VrSpeechService, comandi tutti dai client "caradapter". */
    public static boolean isEh32() { return isSwi69() || isSwi132() || (model().isEmpty() && Boolean.TRUE.equals(eh32ByApps)); }

    /** C'e' l'assistente originale SAIC (VrSpeechService) a cui mandare i comandi? */
    public static boolean hasVrService() { return !isEh32(); }

    private static String prop(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method m = c.getMethod("get", String.class, String.class);
            Object r = m.invoke(null, key, "");
            return r == null ? "" : r.toString().trim();
        } catch (Throwable e) {
            return "";
        }
    }
}
