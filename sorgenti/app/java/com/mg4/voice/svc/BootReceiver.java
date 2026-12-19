package com.mg4.voice.svc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Riavvia il servizio all'accensione dell'auto, se l'assistente e' attivo. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (!new Prefs(ctx).enabled()) return;
        Intent svc = new Intent(ctx, AssistantService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(svc);
        else ctx.startService(svc);
    }
}
