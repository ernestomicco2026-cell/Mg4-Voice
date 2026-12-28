// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.i18n;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;

/** 1.0.0-beta.8: AlertDialog.Builder che traduce titolo, messaggio, pulsanti, elenchi e la vista del dialogo. */
public class TrDialog extends AlertDialog.Builder {

    public TrDialog(Context c) { super(c); }
    public TrDialog(Context c, int theme) { super(c, theme); }

    @Override public AlertDialog.Builder setTitle(CharSequence s) { return super.setTitle(Tr.t(s)); }
    @Override public AlertDialog.Builder setMessage(CharSequence s) { return super.setMessage(Tr.t(s)); }
    @Override public AlertDialog.Builder setPositiveButton(CharSequence s, DialogInterface.OnClickListener l) { return super.setPositiveButton(Tr.t(s), l); }
    @Override public AlertDialog.Builder setNegativeButton(CharSequence s, DialogInterface.OnClickListener l) { return super.setNegativeButton(Tr.t(s), l); }
    @Override public AlertDialog.Builder setNeutralButton(CharSequence s, DialogInterface.OnClickListener l) { return super.setNeutralButton(Tr.t(s), l); }

    @Override public AlertDialog.Builder setItems(CharSequence[] items, DialogInterface.OnClickListener l) { return super.setItems(tr(items), l); }
    @Override public AlertDialog.Builder setSingleChoiceItems(CharSequence[] items, int checked, DialogInterface.OnClickListener l) { return super.setSingleChoiceItems(tr(items), checked, l); }
    @Override public AlertDialog.Builder setMultiChoiceItems(CharSequence[] items, boolean[] checked, DialogInterface.OnMultiChoiceClickListener l) { return super.setMultiChoiceItems(tr(items), checked, l); }

    private static CharSequence[] tr(CharSequence[] in) {
        if (in == null || !Tr.active()) return in;
        CharSequence[] o = new CharSequence[in.length];
        for (int i = 0; i < in.length; i++) o[i] = Tr.t(in[i]);
        return o;
    }

    @Override
    public AlertDialog create() {
        final AlertDialog d = super.create();
        // l'osservatore si aggancia alla finestra quando il dialogo si mostra (anche se il codice cambia l'OnShowListener)
        if (Tr.active() && d.getWindow() != null) Tr.attach(d.getWindow().getDecorView());
        return d;
    }
}
