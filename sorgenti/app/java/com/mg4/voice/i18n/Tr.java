// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.i18n;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.0.0-beta.8: traduzione di tutta l'app nella lingua scelta (francese, polacco; l'italiano resta com'e').
 *
 * Il codice resta scritto in italiano; le frasi si traducono al volo con le tabelle assets/i18n/&lt;lingua&gt;.tsv:
 * una riga per frase, "italiano TAB traduzione". {0}, {1}... sono le parti che cambiano (nomi, numeri): nella
 * traduzione si rimettono uguali. Passano di qui:
 *  - le risposte dette e scritte dall'assistente (PiperTts.speak, OverlayController.setReply);
 *  - le scritte delle schermate: tree() le traduce tutte, anche quando il codice le cambia dopo (attach);
 *  - i dialoghi (TrDialog) e i messaggi brevi (toast).
 * Le frasi senza traduzione restano in italiano e finiscono una volta sola nel log (traduzione.mancante), cosi'
 * si completano le tabelle. Il log tecnico resta in italiano.
 */
public final class Tr {

    private Tr() {}

    private static volatile String lang = "it";
    private static final Map<String, String> EXACT = new HashMap<>();
    private static final List<Object[]> TEMPLATES = new ArrayList<>();   // {Pattern, String traduzione, Integer n}
    private static final Set<String> OUTPUTS = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> MISSING = Collections.synchronizedSet(new HashSet<>());
    /** Scritte delle risorse con parti variabili (%s, %1$s, %d) nella lingua scelta: gia' tradotte. */
    private static final List<Pattern> OUT_PATTERNS = Collections.synchronizedList(new ArrayList<>());
    /** Nomi che restano uguali in ogni lingua (lingue, voci, app). */
    private static final Set<String> NAMES = new HashSet<>(java.util.Arrays.asList(
            "MG4 Voice", "Serena", "Jessica", "Gosia", "Jenny", "Italiano", "English", "Français", "Español", "Deutsch",
            "Português (Brasil)", "Português (Portugal)", "Türkçe", "Polski"));
    private static final Map<TextView, String> SHOWN = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<TextView, String> SHOWN_HINT = Collections.synchronizedMap(new WeakHashMap<>());

    public static String lang() { return lang; }
    /** "e" / "o" negli elenchi composti dal codice ("Alice Rossi e Alice Bianchi", "RDS o Radio Italia"). */
    public static String and() { return "fr".equals(lang) ? " et " : "pl".equals(lang) ? " i " : "en".equals(lang) ? " and " : " e "; }
    public static String or() { return "fr".equals(lang) ? " ou " : "pl".equals(lang) ? " albo " : "en".equals(lang) ? " or " : " o "; }
    public static boolean active() { return !"it".equals(lang); }

    /** Carica la tabella della lingua scelta (da chiamare all'avvio e quando si cambia lingua). */
    public static synchronized void init(Context c) {
        String l;
        // 1.0.0-beta.18 (issue #3): impostazioni non leggibili (prima dello sblocco): resta la lingua di prima
        try { l = c.getSharedPreferences("mg4voice", Context.MODE_PRIVATE).getString("lang", null); }
        catch (Throwable e) { return; }
        if (l == null || l.isEmpty()) l = com.mg4.voice.svc.Packs.defaultLang();
        if (!"fr".equals(l) && !"pl".equals(l) && !"en".equals(l)) l = "it";   // lingue con la tabella delle traduzioni
        if (l.equals(lang) && (!EXACT.isEmpty() || "it".equals(l))) return;
        lang = l;
        EXACT.clear();
        TEMPLATES.clear();
        OUTPUTS.clear();
        MISSING.clear();
        OUT_PATTERNS.clear();
        if ("it".equals(l)) return;
        try (java.io.Reader in = new InputStreamReader(c.getAssets().open("i18n/" + l + ".tsv"), "UTF-8")) {
            load(l, in);
        } catch (Exception e) {
            com.mg4.voice.svc.Diag.error("traduzione", "tabella " + l + " non caricata: " + e);
        }
        addResourceOutputs(c, l);
        com.mg4.voice.svc.Diag.put("traduzione", l + " · " + EXACT.size() + " frasi, " + TEMPLATES.size() + " modelli");
    }

    /** Carica una tabella (usato anche dalle prove fuori dall'auto). */
    public static synchronized void load(String l, java.io.Reader in) throws java.io.IOException {
        lang = l;
        EXACT.clear();
        TEMPLATES.clear();
        OUTPUTS.clear();
        MISSING.clear();
        OUT_PATTERNS.clear();
        List<Object[]> tpl = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(in)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String it = unescape(line.substring(0, tab)), tr = unescape(line.substring(tab + 1));
                if (tr.isEmpty()) continue;
                if (it.contains("{0}")) tpl.add(new Object[]{compile(it), tr, it.length()});
                else EXACT.put(norm(it), tr);
                if (!tr.contains("{0}")) OUTPUTS.add(norm(tr));
            }
        }
        // i modelli piu' lunghi (piu' precisi) per primi
        Collections.sort(tpl, (a, b) -> Integer.compare((Integer) b[2], (Integer) a[2]));
        TEMPLATES.addAll(tpl);
    }

    private static String unescape(String s) { return s.replace("\\n", "\n").replace("\\t", "\t"); }

    private static Pattern compile(String it) {
        StringBuilder re = new StringBuilder("^");
        Matcher m = Pattern.compile("\\{(\\d)\\}").matcher(it);
        int last = 0;
        while (m.find()) {
            re.append(Pattern.quote(it.substring(last, m.start()))).append("(?<g").append(m.group(1)).append(">.+?)");
            last = m.end();
        }
        re.append(Pattern.quote(it.substring(last))).append("$");
        return Pattern.compile(re.toString(), Pattern.DOTALL);
    }

    private static String norm(String s) { return s.trim(); }

    /** La frase nella lingua scelta (in italiano se manca la traduzione). */
    public static String t(String it) {
        if (it == null || "it".equals(lang)) return it;
        String s = it.trim();
        if (s.isEmpty() || !hasLetters(s)) return it;
        String r = one(s);
        if (r != null) { remember(r); return r; }
        // frase lunga fatta di piu' frasi: si traduce un pezzo alla volta
        String[] parts = s.split("(?<=[.!?:])\\s+|\\n");
        if (parts.length > 1) {
            StringBuilder sb = new StringBuilder();
            boolean any = false;
            int pos = 0;
            for (String p : parts) {
                int at = s.indexOf(p, pos);
                if (at > pos) sb.append(s, pos, at);   // spazi o a capo originali
                String q = one(p);
                if (q != null) any = true;
                sb.append(q != null ? q : p);
                pos = at + p.length();
            }
            if (any) { remember(sb.toString()); return sb.toString(); }
        }
        if (!isOutput(s) && MISSING.add(s) && MISSING.size() < 400)
            try { com.mg4.voice.svc.Diag.event("traduzione", "mancante " + lang + ": \"" + s + "\""); } catch (Throwable ignored) {}
        return it;
    }

    /**
     * 1.0.0-beta.10 (log 99b9b2f8: 28 righe "mancante fr" che erano gia' in francese): le scritte delle schermate che
     * vengono dalle risorse values-fr / values-pl sono gia' nella lingua giusta. Si caricano tutte come "uscite":
     * quelle con %s diventano modelli ("Version %s", "Prêt · %1$s · voix %2$s").
     */
    private static void addResourceOutputs(Context c, String l) {
        try {
            Configuration cf = new Configuration(c.getResources().getConfiguration());
            cf.setLocale(new Locale(l));
            android.content.res.Resources res = c.createConfigurationContext(cf).getResources();
            int n = 0;
            for (java.lang.reflect.Field f : com.mg4.voice.R.string.class.getFields()) {
                try { addOutput(res.getString(f.getInt(null))); n++; } catch (Throwable ignored) {}
            }
            com.mg4.voice.svc.Diag.put("traduzione.risorse", l + " · " + n + " scritte");
        } catch (Throwable e) {
            com.mg4.voice.svc.Diag.error("traduzione", "risorse " + l + " non lette: " + e);
        }
    }

    /** Una scritta gia' nella lingua scelta (anche con %s / %1$s / %d al posto delle parti variabili). */
    public static void addOutput(String v) {
        if (v == null) return;
        String t = v.trim().replace("\\'", "'").replace("\\\"", "\"");
        if (t.isEmpty()) return;
        if (!t.contains("%")) { if (OUTPUTS.size() < 5000) OUTPUTS.add(t); return; }
        Matcher m = Pattern.compile("%(\\d+\\$)?[sd]").matcher(t);
        StringBuilder re = new StringBuilder("^");
        int last = 0;
        while (m.find()) {
            re.append(Pattern.quote(t.substring(last, m.start()))).append(".+?");
            last = m.end();
        }
        re.append(Pattern.quote(t.substring(last))).append("$");
        try { OUT_PATTERNS.add(Pattern.compile(re.toString(), Pattern.DOTALL)); } catch (Throwable ignored) {}
    }

    /** La scritta e' gia' nella lingua scelta: tradotta da qui, presa dalle risorse, oppure fatta di pezzi gia' tradotti e nomi. */
    public static boolean isOutput(String s) {
        String t = s.trim();
        if (OUTPUTS.contains(t) || NAMES.contains(t)) return true;
        synchronized (OUT_PATTERNS) { for (Pattern p : OUT_PATTERNS) if (p.matcher(t).matches()) return true; }
        String[] parts = t.split("\\s+·\\s+");
        if (parts.length < 2) return false;
        for (String p : parts) {
            String q = p.trim();
            if (!(OUTPUTS.contains(q) || NAMES.contains(q))) {
                boolean any = false;
                synchronized (OUT_PATTERNS) { for (Pattern pp : OUT_PATTERNS) if (pp.matcher(q).matches()) { any = true; break; } }
                if (!any) return false;
            }
        }
        return true;
    }

    /** Le frasi gia' tradotte non si ritraducono (e non finiscono tra le mancanti). */
    private static void remember(String out) {
        if (OUTPUTS.size() < 5000) OUTPUTS.add(out.trim());
    }

    public static CharSequence t(CharSequence cs) {
        if (cs == null || "it".equals(lang) || cs instanceof android.text.Spanned) return cs;
        return t(cs.toString());
    }

    private static String one(String s) {
        String e = EXACT.get(s);
        if (e != null) return e;
        // frase tra virgolette ("accendi il clima"): si traduce dentro, con le virgolette della lingua
        if (s.length() > 2 && "\"“«„".indexOf(s.charAt(0)) >= 0 && "\"”»“".indexOf(s.charAt(s.length() - 1)) >= 0) {
            String in = one(s.substring(1, s.length() - 1).trim());
            if (in != null) return "fr".equals(lang) ? "« " + in + " »" : "pl".equals(lang) ? "„" + in + "”" : "\"" + in + "\"";
        }
        if (OUTPUTS.contains(s)) return s;   // gia' tradotta
        synchronized (TEMPLATES) {
            for (Object[] tp : TEMPLATES) {
                Matcher m = ((Pattern) tp[0]).matcher(s);
                if (!m.matches()) continue;
                String out = (String) tp[1];
                for (int i = 0; i < 10; i++) {
                    if (!out.contains("{" + i + "}")) continue;
                    String g;
                    try { g = m.group("g" + i); } catch (IllegalArgumentException ex) { g = ""; }
                    // la parte che cambia puo' essere a sua volta una frase da tradurre ("Stato: {0}")
                    String gt = g == null ? "" : (EXACT.containsKey(g.trim()) ? EXACT.get(g.trim()) : g);
                    out = out.replace("{" + i + "}", gt);
                }
                return out;
            }
        }
        return null;
    }

    private static boolean hasLetters(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
        return false;
    }

    // ------------------------------------------------------------------ schermate

    /** Traduce tutte le scritte di una schermata (e quelle cambiate dopo, se gia' tradotte cambiano solo le nuove). */
    public static void tree(View v) {
        if (v == null || "it".equals(lang)) return;
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            CharSequence cur = tv.getText();
            // il testo scritto dall'utente (campi di inserimento) non si tocca: solo il suggerimento
            if (!(tv instanceof android.widget.EditText) && cur != null && !(cur instanceof android.text.Spanned) && cur.length() > 0) {
                String s = cur.toString();
                if (!s.equals(SHOWN.get(tv))) {
                    String out = t(s);
                    SHOWN.put(tv, out);
                    if (!out.equals(s)) tv.setText(out);
                }
            }
            CharSequence h = tv.getHint();
            if (h != null && h.length() > 0) {
                String s = h.toString();
                if (!s.equals(SHOWN_HINT.get(tv))) {
                    String out = t(s);
                    SHOWN_HINT.put(tv, out);
                    if (!out.equals(s)) tv.setHint(out);
                }
            }
            CharSequence cd = tv.getContentDescription();
            if (cd != null && cd.length() > 0) tv.setContentDescription(t(cd.toString()));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tree(g.getChildAt(i));
        }
    }

    /** Da chiamare in onCreate dopo setContentView: traduce adesso e a ogni cambio della schermata. */
    public static void attach(Activity a) {
        if ("it".equals(lang)) return;
        final View root = a.getWindow().getDecorView();
        tree(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> tree(root));
    }

    /** Come attach, per una vista fuori dalle Activity (la sfera sopra il launcher). */
    public static void attach(final View root) {
        if ("it".equals(lang) || root == null) return;
        tree(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> tree(root));
    }

    public static Toast toast(Context c, CharSequence text, int duration) {
        return com.mg4.voice.i18n.Tr.toast(c, t(text), duration);
    }

    // ------------------------------------------------------------------ lingua delle risorse Android

    /** Context con la lingua scelta per le risorse (strings.xml), al posto della lingua del sistema. */
    public static Context wrap(Context base) {
        String l = base.getSharedPreferences("mg4voice", Context.MODE_PRIVATE).getString("lang", null);
        if (l == null) l = com.mg4.voice.svc.Packs.defaultLang();   // primo avvio: la lingua del sistema, se c'e'
        Locale loc = l.contains("-") ? new Locale(l.substring(0, 2), l.substring(3)) : new Locale(l);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(loc);
        return base.createConfigurationContext(cfg);
    }
}
