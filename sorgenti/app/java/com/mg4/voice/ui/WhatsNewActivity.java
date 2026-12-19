package com.mg4.voice.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mg4.voice.R;

/** Popup delle novita' dopo un aggiornamento (1.0), come MG4 Launcher: vetro scuro al centro, un pulsante OK. */
public final class WhatsNewActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Immersive.apply(this);
        String ver = getIntent().getStringExtra("version"), notes = getIntent().getStringExtra("notes");
        float d = getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xB3000000);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (40 * d), (int) (32 * d), (int) (40 * d), (int) (28 * d));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF0222842, 0xF0121528});
        g.setCornerRadius(32 * d);
        g.setStroke((int) d, 0x40FFFFFF);
        card.setBackground(g);

        TextView t = new TextView(this);
        t.setText(getString(R.string.s_whatsnew, ver == null ? "" : ver));
        t.setTextSize(34);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        card.addView(t);

        ScrollView sc = new ScrollView(this);
        TextView n = new TextView(this);
        n.setText(notes == null || notes.trim().isEmpty() ? "" : notes.replace("**", "").replace("### ", "").replace("## ", "").replace("# ", ""));
        n.setTextSize(22);
        n.setTextColor(0xCCFFFFFF);
        n.setLineSpacing(6 * d, 1f);
        n.setPadding(0, (int) (16 * d), 0, (int) (16 * d));
        sc.addView(n);
        card.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView ok = new TextView(this);
        ok.setText(R.string.s_ok);
        ok.setTextSize(24);
        ok.setTextColor(0xFF05070F);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding((int) (56 * d), (int) (14 * d), (int) (56 * d), (int) (14 * d));
        GradientDrawable og = new GradientDrawable();
        og.setColor(0xFFFFFFFF);
        og.setCornerRadius(40 * d);
        ok.setBackground(og);
        ok.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2);
        ol.gravity = Gravity.END;
        card.addView(ok, ol);

        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams((int) (dm.widthPixels * 0.62f), (int) (dm.heightPixels * 0.82f), Gravity.CENTER);
        root.addView(card, cl);
        setContentView(root);
    }
}
