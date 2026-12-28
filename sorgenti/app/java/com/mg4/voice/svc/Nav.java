// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.util.List;

/**
 * 1.0.0-beta.8: "naviga verso ...", "portami a ...": apre il navigatore installato con la ricerca della destinazione
 * (Intent geo con query). CarPlay e Android Auto non si toccano: le app di proiezione si saltano.
 */
public final class Nav {

    private Nav() {}

    private static final String SKIP = "(?i).*(carplay|allgo|androidauto|android\\.auto|aap|projection|mirroring|remoteui).*";

    /** Nome dell'app usata, oppure null se nessun navigatore gestisce la ricerca. */
    public static String open(Context ctx, String destination) {
        Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(destination)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            List<ResolveInfo> l = ctx.getPackageManager().queryIntentActivities(geo, 0);
            StringBuilder all = new StringBuilder();
            ResolveInfo pick = null;
            for (ResolveInfo ri : l) {
                String pkg = ri.activityInfo.packageName;
                all.append(all.length() > 0 ? ", " : "").append(pkg);
                if (pick == null && !pkg.matches(SKIP) && !(pkg + "/" + ri.activityInfo.name).matches(SKIP)) pick = ri;
            }
            Diag.event("navigazione", "\"" + destination + "\": app per geo = " + (all.length() == 0 ? "nessuna" : all));
            if (pick == null) return null;
            geo.setClassName(pick.activityInfo.packageName, pick.activityInfo.name);
            ctx.startActivity(geo);
            CharSequence label = pick.loadLabel(ctx.getPackageManager());
            return label != null ? label.toString() : pick.activityInfo.packageName;
        } catch (Throwable e) {
            Diag.error("navigazione", "apertura del navigatore: " + e);
            return null;
        }
    }
}
