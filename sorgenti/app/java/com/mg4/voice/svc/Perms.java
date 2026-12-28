// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;

/**
 * 1.0.0-beta.6: permessi "pericolosi" concessi dall'app stessa.
 * Log del 29/10 (SWI69): "rubrica non leggibile: SecurityException ... ContactsProvider2" perche' READ_CONTACTS
 * va concesso a parte (la finestra di richiesta compare solo aprendo l'app, e a volte non viene accettata).
 * MG4 Voice e' firmata con la chiave della piattaforma, quindi ha GRANT_RUNTIME_PERMISSIONS e puo' concederseli
 * da sola con PackageManager.grantRuntimePermission (API di sistema, via reflection).
 */
public final class Perms {

    private Perms() {}

    private static final String[] WANTED = {
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.CALL_PHONE,
            android.Manifest.permission.READ_PHONE_STATE,   // 1.0.0-beta.8: TelecomManager.isInCall e account del telefono
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
    };

    public static void grantAll(Context c) {
        PackageManager pm = c.getPackageManager();
        StringBuilder done = new StringBuilder(), failed = new StringBuilder();
        for (String p : WANTED) {
            if (c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) continue;
            String shortName = p.substring(p.lastIndexOf('.') + 1);
            try {
                pm.getClass().getMethod("grantRuntimePermission", String.class, String.class, UserHandle.class)
                        .invoke(pm, c.getPackageName(), p, Process.myUserHandle());
                if (c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) done.append(shortName).append(' ');
                else failed.append(shortName).append(" (non concesso) ");
            } catch (Throwable e) {
                Throwable t = e.getCause() != null ? e.getCause() : e;
                failed.append(shortName).append(" (").append(t.getClass().getSimpleName()).append(") ");
            }
        }
        if (done.length() > 0) Diag.event("permessi", "concessi da soli: " + done.toString().trim());
        if (failed.length() > 0) Diag.error("permessi", "non concessi: " + failed.toString().trim());
        Diag.put("permessi.rubrica", c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED ? "ok" : "mancante");
    }
}
