// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.svc;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pacchetti scaricabili (1.0.0): lingue e voci non sono piu' dentro l'APK.
 *
 * Catalogo: catalog.json nel repository pubblico {@value #REPO} (ramo main). Ogni pacchetto e' uno zip allegato a
 * una Release dello stesso repository:
 *   lang-&lt;lingua&gt;.zip   model/ (Vosk) + tts/ (voce Piper di riserva: .onnx, tokens.txt, espeak-ng-data/)
 *   voice-&lt;lingua&gt;-&lt;nome&gt;.zip   index.txt + frasi .ogg pre-registrate (Kokoro)
 * Installati in files/packs/&lt;id&gt;/ con un file ".ok" (versione) quando lo zip e' verificato (sha256) e scompattato.
 * Per le prove di sviluppo restano validi anche gli assets dell'APK (model-it, tts-it, voce/).
 */
public final class Packs {

    public static final String REPO = "ernestomicco2026-cell/mg4-voice";   // 1.0: un solo repository (APK + pacchetti)
    private static final String[] CATALOG_URLS = {
            "https://raw.githubusercontent.com/" + REPO + "/main/catalog.json",
            "https://github.com/" + REPO + "/raw/main/catalog.json"};

    private Packs() {}

    // ------------------------------------------------------------------ catalogo

    public static final class Pack {
        public String id, type, lang, name, gender = "", version = "1", sha256 = "", url = "", preview = "", note = "";
        public long size;
        public boolean isVoice() { return "voice".equals(type); }
    }

    public static final class Language {
        public String code, name;
        public boolean available;
    }

    public static final class Catalog {
        public final List<Pack> packs = new ArrayList<>();
        public final List<Language> languages = new ArrayList<>();

        public Pack find(String id) { for (Pack p : packs) if (p.id.equals(id)) return p; return null; }

        public Pack langPack(String lang) { return find("lang-" + lang); }

        public List<Pack> voices(String lang) {
            List<Pack> l = new ArrayList<>();
            for (Pack p : packs) if (p.isVoice() && p.lang.equals(lang)) l.add(p);
            return l;
        }
    }

    /** Le lingue del launcher, sempre mostrate (anche senza rete); "available" lo dice il catalogo. */
    public static final String[][] LANGS = {
            {"it", "Italiano"}, {"en", "English"}, {"fr", "Français"}, {"es", "Español"}, {"de", "Deutsch"},
            {"pt-BR", "Português (Brasil)"}, {"pt-PT", "Português (Portugal)"}, {"tr", "Türkçe"}, {"pl", "Polski"}};

    /** Scarica il catalogo (bloccante); se non c'e' rete restituisce l'ultimo salvato, o null. */
    /** Ultimo errore del catalogo (null se l'ultimo tentativo e' riuscito): serve a dire all'utente cosa non va. */
    public static volatile String lastError;

    public static Catalog fetchCatalog(Context c) {
        for (String u : CATALOG_URLS) {
            try {
                String json = new String(get(u), "UTF-8");
                Catalog cat = parse(json);
                write(new File(root(c), "catalog.json"), json.getBytes("UTF-8"));
                Diag.put("pacchetti.catalogo", cat.packs.size() + " pacchetti");
                lastError = null;
                return cat;
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (!Diag.netFail("pacchetti.catalogo", e)) Diag.put("pacchetti.catalogo", "non scaricato (" + lastError + ")");
            }
        }
        return cachedCatalog(c);
    }

    public static Catalog cachedCatalog(Context c) {
        try {
            return parse(new String(readAll(new FileInputStream(new File(root(c), "catalog.json"))), "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    static Catalog parse(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        Catalog cat = new Catalog();
        JSONArray a = o.optJSONArray("packs");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject j = a.getJSONObject(i);
            Pack p = new Pack();
            p.id = j.getString("id");
            p.type = j.optString("type");
            p.lang = j.optString("lang");
            p.name = j.optString("name", p.id);
            p.gender = j.optString("gender");
            p.version = j.optString("version", "1");
            p.sha256 = j.optString("sha256");
            p.url = j.optString("url");
            p.preview = j.optString("preview");
            p.note = j.optString("note");
            p.size = j.optLong("size");
            cat.packs.add(p);
        }
        for (String[] l : LANGS) {
            Language lg = new Language();
            lg.code = l[0];
            lg.name = l[1];
            lg.available = cat.langPack(l[0]) != null;
            cat.languages.add(lg);
        }
        return cat;
    }

    // ------------------------------------------------------------------ dove stanno

    public static File root(Context c) {
        File d = new File(c.getFilesDir(), "packs");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    public static File dir(Context c, String id) { return new File(root(c), id); }

    public static boolean installed(Context c, String id) { return new File(dir(c, id), ".ok").exists(); }

    public static String installedVersion(Context c, String id) {
        try { return new String(readAll(new FileInputStream(new File(dir(c, id), ".ok"))), "UTF-8").trim(); }
        catch (Exception e) { return null; }
    }

    /** Modello Vosk della lingua, se il pacchetto e' installato. */
    public static File voskModel(Context c, String lang) {
        File m = new File(dir(c, "lang-" + lang), "model");
        return installed(c, "lang-" + lang) && m.isDirectory() ? m : null;
    }

    /** Voce Piper di riserva della lingua (cartella con .onnx, tokens.txt, espeak-ng-data). */
    public static File piperDir(Context c, String lang) {
        File m = new File(dir(c, "lang-" + lang), "tts");
        return installed(c, "lang-" + lang) && m.isDirectory() ? m : null;
    }

    /**
     * 1.0.0-beta.18 (issue #3): stato del pacchetto di una lingua. null = a posto (o italiano, che ha il ripiego
     * nell'APK); "mancante"; "a metà" (scaricamento interrotto); "rovinato: &lt;cosa manca&gt;". Solo controlli sui file.
     */
    public static String check(Context c, String lang) {
        if (lang == null || "it".equals(lang)) return null;
        return checkDir(root(c), lang);
    }

    /** Come {@link #check}, sulla cartella dei pacchetti (provata nella build senza Android). */
    public static String checkDir(File root, String lang) {
        String id = "lang-" + lang;
        File d = new File(root, id);
        if (!new File(d, ".ok").exists()) {
            if (new File(root, id + ".zip.part").exists() || new File(root, id + ".new").exists()) return "a metà";
            return "mancante";
        }
        File m = new File(d, "model");
        if (!new File(m, "am/final.mdl").isFile()) return "rovinato: modello (am)";
        if (!new File(m, "conf").isDirectory()) return "rovinato: modello (conf)";
        File g = new File(m, "graph");
        String[] gl = g.list();
        if (gl == null || gl.length == 0) return "rovinato: modello (graph)";
        File t = new File(d, "tts");
        if (t.isDirectory()) {
            boolean onnx = false;
            File[] tl = t.listFiles();
            if (tl != null) for (File f : tl) if (f.getName().endsWith(".onnx") && f.length() > 0) onnx = true;
            if (!onnx) return "rovinato: voce (onnx)";
            if (!new File(t, "tokens.txt").isFile()) return "rovinato: voce (tokens)";
            if (!new File(t, "espeak-ng-data").isDirectory()) return "rovinato: voce (espeak)";
        }
        return null;
    }

    /**
     * 1.0.0-beta.20 (scelta di Ernesto del 14/12): in italiano senza pacchetto e senza modello nell'APK il
     * riconoscimento è quello di sistema (auto 060319f0, de0912ab, e605f04e). Si propone il pacchetto italiano,
     * una volta per avvio dell'app, mai scaricato da solo. Funzione pura (provata nello SmokeTest); la usa HomeActivity.
     */
    public static boolean offerItalianPack(String lang, boolean packInstalled, boolean modelAvailable) {
        return "it".equals(lang) && !packInstalled && !modelAvailable;
    }

    /**
     * 1.0.0-beta.21: verifica.lingua per l'italiano. Prima diceva sempre "✓ voce e modello dell'APK" anche quando
     * l'APK non li ha più (7 auto su 19 il 19/12: voce di sistema che non parte, niente "Ehi MG"). Funzione pura.
     */
    public static String italianStatus(boolean packInstalled, boolean modelAvailable, boolean voiceAvailable) {
        if (packInstalled) return "✓ italiano · pacchetto presente";
        if (modelAvailable && voiceAvailable) return "✓ italiano · voce e modello dell'APK";
        return "! italiano senza pacchetto · " + (voiceAvailable ? "voce Piper" : "voce di sistema") + ", "
                + (modelAvailable ? "riconoscimento Vosk" : "riconoscimento di sistema, niente Ehi MG");
    }

    /** 1.0.0-beta.21: testo dell'avviso quando l'assistente è muto, oppure null. Funzione pura (SmokeTest); la usa AssistantService all'apertura della scheda. */
    public static String muteHint(boolean voiceReady, boolean italianWithoutPack) {
        if (voiceReady) return null;
        return italianWithoutPack ? "La voce non funziona: apri MG4 Voice e scarica il pacchetto italiano"
                : "La voce non funziona: apri MG4 Voice per vedere cosa manca";
    }

    /** 1.0.0-beta.22: le regole delle lingue servono solo per en, fr, pl. Funzione pura (SmokeTest); la usa AssistantService. */
    public static boolean needsLangRules(String lang) {
        return "en".equals(lang) || "fr".equals(lang) || "pl".equals(lang);
    }

    /** verifica.lingua: pacchetto presente e integro. */
    public static String verify(Context c, String lang) {
        try {
            if ("it".equals(lang)) return italianStatus(installed(c, "lang-it"), com.mg4.voice.audio.VoskStt.isBundled(c), com.mg4.voice.audio.PiperTts.isBundled(c));
            String p = check(c, lang);
            if (p == null) return "✓ " + lang + " · pacchetto presente e integro (v" + installedVersion(c, "lang-" + lang) + ")";
            return "✗ " + lang + " · pacchetto " + p;
        } catch (Throwable e) {
            return "non disponibile: " + e.getClass().getSimpleName();
        }
    }

    /** Rete senza limiti di traffico (Wi-Fi): si puo' scaricare da soli. Con i dati (o senza saperlo) si chiede. */
    public static boolean unmetered(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected() && !cm.isActiveNetworkMetered();
        } catch (Throwable e) {
            return false;
        }
    }

    /** Cartella di una voce pre-registrata. */
    public static File voiceDir(Context c, String id) {
        File d = dir(c, id);
        return installed(c, id) && new File(d, "index.txt").exists() ? d : null;
    }

    // ------------------------------------------------------------------ installazione

    public interface Progress { void update(int percent, String what); }

    /** Scarica, verifica e scompatta un pacchetto (bloccante). Lancia un'eccezione con un messaggio leggibile. */
    public static void install(Context c, Pack p, Progress pr) throws Exception {
        File tmp = new File(root(c), p.id + ".zip.part");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        pr.update(0, "download");
        HttpURLConnection con = open(p.url);
        int code = con.getResponseCode();
        if (code != 200) { con.disconnect(); throw new IOException("download non riuscito (HTTP " + code + ")"); }
        long total = con.getContentLengthLong() > 0 ? con.getContentLengthLong() : p.size;
        try (InputStream in = new BufferedInputStream(con.getInputStream()); OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[64 * 1024];
            long done = 0;
            int n, last = -1;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                sha.update(b, 0, n);
                done += n;
                int pct = total > 0 ? (int) Math.min(95, done * 95 / total) : 50;
                if (pct != last) { last = pct; pr.update(pct, "download"); }
            }
        } finally {
            con.disconnect();
        }
        String got = hex(sha.digest());
        if (!p.sha256.isEmpty() && !p.sha256.equalsIgnoreCase(got)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("file danneggiato (controllo non riuscito), riprova");
        }
        pr.update(96, "install");
        File dest = dir(c, p.id), work = new File(root(c), p.id + ".new");
        deleteTree(work);
        unzip(tmp, work);
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
        write(new File(work, ".ok"), p.version.getBytes("UTF-8"));
        deleteTree(dest);
        if (!work.renameTo(dest)) throw new IOException("impossibile installare il pacchetto");
        pr.update(100, "ok");
        Diag.event("pacchetti", "installato " + p.id + " v" + p.version);
    }

    public static void uninstall(Context c, String id) { deleteTree(dir(c, id)); }

    /** Spazio libero nella memoria interna, in MB. */
    public static long freeMb(Context c) { return c.getFilesDir().getUsableSpace() / (1024 * 1024); }

    private static void unzip(File zip, File into) throws IOException {
        String base = into.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry e;
            byte[] b = new byte[64 * 1024];
            while ((e = z.getNextEntry()) != null) {
                File f = new File(into, e.getName());
                if (!f.getCanonicalPath().startsWith(base)) throw new IOException("zip non valido");
                if (e.isDirectory()) { //noinspection ResultOfMethodCallIgnored
                    f.mkdirs(); continue; }
                //noinspection ResultOfMethodCallIgnored
                f.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(f)) {
                    int n;
                    while ((n = z.read(b)) > 0) o.write(b, 0, n);
                }
            }
        }
    }

    // ------------------------------------------------------------------ utilita'

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "MG4Voce");
        // github.com → objects.githubusercontent.com: stesso protocollo, il redirect viene seguito
        return c;
    }

    static byte[] get(String url) throws IOException {
        HttpURLConnection c = open(url);
        int code = c.getResponseCode();
        if (code != 200) { c.disconnect(); throw new IOException("HTTP " + code); }
        try { return readAll(c.getInputStream()); } finally { c.disconnect(); }
    }

    static byte[] readAll(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = i.read(b)) > 0) bo.write(b, 0, n);
            return bo.toByteArray();
        }
    }

    static void write(File f, byte[] data) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        try (OutputStream o = new FileOutputStream(f)) { o.write(data); }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteTree(x);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    /** Lingua proposta all'inizio: quella del sistema, se e' tra le lingue del launcher, altrimenti italiano. */
    public static String defaultLang() {
        Locale l = Locale.getDefault();
        String code = l.getLanguage();
        if ("pt".equals(code)) return "BR".equalsIgnoreCase(l.getCountry()) ? "pt-BR" : "pt-PT";
        for (String[] x : LANGS) if (x[0].equals(code)) return code;
        return "it";
    }

    /** 1.0.0-beta.8: la voce di ogni lingua (una sola, nel pacchetto della lingua). */
    public static String voiceNameFor(String lang) {
        if ("fr".equals(lang)) return "Jessica";
        if ("pl".equals(lang)) return "Gosia";
        if ("en".equals(lang)) return "Jenny";
        return "Serena";
    }

    /** Lingua e voce scelte (salvate da Prefs). */
    public static String lang(Context c) {
        SharedPreferences sp = c.getSharedPreferences("mg4voice", Context.MODE_PRIVATE);
        return sp.getString("lang", "it");
    }
}
