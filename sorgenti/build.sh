#!/usr/bin/env bash
# Compila MG4 Voce (beta) senza Gradle: aapt2 -> javac -> D8 -> firma (v1+v2).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
T="$ROOT/tools"
APP="$ROOT/app"
OUT="$ROOT/build"
ANDROID_JAR="$T/android.jar"
KEYSTORE="${KEYSTORE:-$ROOT/keys/platform.p12}"
KEY_PASS="${KEY_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-platform}"

VERSION_CODE=118
VERSION_NAME=1.0.0-beta.18
OUT_NAME="MG4-Voice-$VERSION_NAME.apk"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/tools"

SRC="$APP/java"
MANIFEST="$APP/AndroidManifest.xml"

# librerie Java esterne (Vosk, JNA, sherpa-onnx, kotlin-stdlib): tools/libs/*.jar
LIBS=""
for j in "$T"/libs/*.jar; do [ -f "$j" ] && LIBS="$LIBS:$j"; done
LIBS="${LIBS#:}"
ASSETS_ARG=()
echo "==> testi (1.0.0-beta.18: tabelle delle traduzioni e controllo dei testi italiani rimasti)"
python3 "$T/i18n/frasi.py" > /dev/null || { echo "tabelle delle traduzioni non generate"; exit 1; }
python3 "$T/i18n/controlla_testi.py" || { echo "controllo dei testi fallito"; exit 1; }

# 1.0.0-beta.10: i modelli di "Ehi MG con sherpa-onnx" (assets/kws, circa 5 MB) restano fuori dall'APK.
# Nessuna auto usa quel metodo (log: sempre "Vosk (grammatica)") e con loro l'APK passava da 13 a 18,5 MB: le auto
# con la connessione lenta non riuscivano piu' a scaricare l'aggiornamento. Senza i file l'opzione sparisce da sola
# (KwsWake.available). Per rimetterli: KWS=1 bash build.sh
if [ -d "$APP/assets" ]; then
  rm -rf "$OUT/assets" && mkdir -p "$OUT/assets"
  cp -r "$APP/assets/." "$OUT/assets/"
  [ "${KWS:-0}" = "1" ] || rm -rf "$OUT/assets/kws"
  ASSETS_ARG=(-A "$OUT/assets")
fi

echo "==> risorse (aapt2)"
"$T/aapt2" compile --dir "$APP/res" -o "$OUT/res/compiled.zip"
"$T/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST" \
  --min-sdk-version 26 --target-sdk-version 28 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java "$OUT/gen" \
  "${ASSETS_ARG[@]}" \
  -0 onnx -0 fst -0 mdl -0 ogg \
  -o "$OUT/base.apk" \
  "$OUT/res/compiled.zip"

echo "==> configurazione invio log"
# Il token del repository privato dei log NON è nel repository: sta in tools/log-token.txt (escluso da git).
# Qui diventa una classe generata, offuscata con XOR (solo per non lasciarlo in chiaro nell'APK).
python3 - "$T/log-token.txt" "$OUT/gen/com/mg4/voice/svc/LogConfig.java" <<'PY'
import os, random, sys
src, dst = sys.argv[1], sys.argv[2]
tok = open(src).read().strip() if os.path.exists(src) else ""
# solo caratteri validi
import re
tok = re.sub(r"[^A-Za-z0-9_]", "", tok)
key = [random.randrange(1, 255) for _ in tok] or [0]
enc = [ord(ch) ^ key[i] for i, ch in enumerate(tok)]
os.makedirs(os.path.dirname(dst), exist_ok=True)
open(dst, "w").write(
    "package com.mg4.voice.svc;\n\n/** Generato da build.sh: non modificare, non salvare in git. */\n"
    "final class LogConfig {\n    private LogConfig() {}\n"
    "    private static final int[] A = {%s};\n    private static final int[] B = {%s};\n"
    "    static String token() {\n        char[] c = new char[A.length];\n"
    "        for (int i = 0; i < A.length; i++) c[i] = (char) (A[i] ^ B[i]);\n        return new String(c);\n    }\n}\n"
    % (",".join(map(str, enc)), ",".join(map(str, key[:len(enc)]))))
print("    token:", "presente" if tok else "ASSENTE (invio log disattivato in questo APK)")
PY

echo "==> ponte per log e allenamenti (1.0)"
# tools/relay.txt (escluso da git): riga 1 = indirizzo del Cloudflare Worker, riga 2 = chiave dell'app.
# Con il ponte il token GitHub NON entra nell'APK (anche se tools/log-token.txt esiste).
python3 - "$T/relay.txt" "$OUT/gen/com/mg4/voice/svc/RelayConfig.java" "$OUT/gen/com/mg4/voice/svc/LogConfig.java" <<'PY'
import os, sys
src, dst, logcfg = sys.argv[1:4]
url = key = ""
if os.path.exists(src):
    lines = [l.strip() for l in open(src) if l.strip()]
    url = lines[0].rstrip("/") if lines else ""
    key = lines[1] if len(lines) > 1 else ""
esc = lambda s: s.replace("\\", "\\\\").replace('"', '\\"')
open(dst, "w").write(
    "package com.mg4.voice.svc;\n\n/** Generato da build.sh. */\nfinal class RelayConfig {\n    private RelayConfig() {}\n"
    '    static String url() { return "%s"; }\n    static String key() { return "%s"; }\n}\n' % (esc(url), esc(key)))
if url:
    # niente token nell'APK pubblico
    open(logcfg, "w").write("package com.mg4.voice.svc;\n\nfinal class LogConfig {\n    private LogConfig() {}\n"
                            '    static String token() { return ""; }\n}\n')
print("    ponte:", url if url else "ASSENTE (si usa il token, solo per le prove)")
PY

echo "==> java (javac, bytecode 8)"
find "$SRC" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
if ! javac -nowarn -encoding UTF-8 --release 8 -classpath "$ANDROID_JAR${LIBS:+:$LIBS}" \
     -d "$OUT/classes" @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1; then
  grep -v 'Picked up JAVA_TOOL_OPTIONS' "$OUT/javac.log"
  echo "compilazione fallita"; exit 1
fi
grep -v -E '^(Picked up JAVA_TOOL_OPTIONS|Note: )' "$OUT/javac.log" || true

echo "==> controllo compatibilita' Android (1.0.0-beta.9)"
# Dopo il crash della beta.8 (108): flag delle espressioni regolari e API che Android 9 non ha fermano la build,
# poi tutte le frasi di prova (it, fr, pl) passano per LangRules e Nlu come nell'app.
python3 "$T/controlla-android.py" "$SRC" "$OUT/classes"
python3 - "$T/i18n" "$OUT/frasi-prova.tsv" <<'PY'
import sys; sys.path.insert(0, sys.argv[1]); import frasi
rows = []
for it, fr, pl in frasi.C:
    rows += [("it", it), ("fr", fr), ("pl", pl)]
rows += [("it", "chiama 333 123 4567"), ("it", "naviga verso Parma"), ("fr", "appelle zéro six douze trente quatre"),
         ("pl", "zadzwoń dwa trzy cztery pięć sześć"), ("fr", "emmène-moi à Lyon"), ("pl", "zawieź mnie do Łodzi")]
open(sys.argv[2], "w", encoding="utf-8").write("".join(f"{l}\t{t}\n" for l, t in rows))
PY
javac -nowarn -encoding UTF-8 -d "$OUT/tools" -cp "$OUT/classes" "$T/src/SmokeTest.java" 2>&1 | grep -v 'Picked up' || true
java -cp "$OUT/tools:$OUT/classes:$ANDROID_JAR${LIBS:+:$LIBS}" SmokeTest "$OUT/frasi-prova.tsv" "$APP" 2>&1 | grep -v 'Picked up'
test "${PIPESTATUS[0]}" = 0 || { echo "prova delle frasi fallita"; exit 1; }

echo "==> dex (D8)"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
for j in "$T"/libs/*.jar; do [ -f "$j" ] && echo "$j" >> "$OUT/classes.txt"; done
java -cp "$T/d8.jar" com.android.tools.r8.D8 --release --min-api 26 \
  --lib "$ANDROID_JAR" --output "$OUT/dex" @"$OUT/classes.txt" 2>&1 | grep -v 'Picked up JAVA_TOOL_OPTIONS' || true
test -f "$OUT/dex/classes.dex" || { echo "D8 fallito"; exit 1; }

echo "==> pacchetto"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes*.dex)
if [ -d "$APP/jniLibs" ]; then
  mkdir -p "$OUT/native/lib"
  cp -r "$APP/jniLibs/." "$OUT/native/lib/"
  (cd "$OUT/native" && zip -q -X -r "$OUT/unsigned.apk" lib)
fi

echo "==> firma"
javac -nowarn -d "$OUT/tools" -cp "$T/d8.jar" "$T/src/Sign.java" 2>&1 | grep -v 'Picked up' || true
java -cp "$OUT/tools:$T/d8.jar" Sign "$KEYSTORE" "$KEY_PASS" "$KEY_ALIAS" \
  "$OUT/unsigned.apk" "$OUT/$OUT_NAME" 2>&1 | grep -v 'Picked up' || true
test -f "$OUT/$OUT_NAME"
ls -la "$OUT/$OUT_NAME"
