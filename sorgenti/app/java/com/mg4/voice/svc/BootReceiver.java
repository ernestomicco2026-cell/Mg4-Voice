// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Riavvia il servizio all'accensione dell'auto, se l'assistente e' attivo. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        // 1.0.0-beta.18 (issue #3): prima dello sblocco le impostazioni non si possono leggere ("SharedPreferences in
        // credential encrypted storage are not available until after user is unlocked"): si aspetta BOOT_COMPLETED.
        try {
            android.os.UserManager um = (android.os.UserManager) ctx.getSystemService(Context.USER_SERVICE);
            if (um != null && !um.isUserUnlocked()) return;
            if (!new Prefs(ctx).enabled()) return;
            Intent svc = new Intent(ctx, AssistantService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(svc);
            else ctx.startService(svc);
        } catch (Throwable e) {
            try { Diag.init(ctx); Avvio.error("accensione", e); } catch (Throwable ignored) {}
        }
    }
}
