#!/usr/bin/env bash
# Estrae librerie, modelli e voce nelle cartelle giuste del progetto, partendo dai file scaricati.
# Uso: ./prepara-dipendenze.sh <cartella con i file scaricati>
# Servono nella cartella: vosk-android-0.3.47.aar, jna-5.13.0.aar, sherpa-onnx-1.13.6.aar (o 1_13_6),
#   vosk-model-small-it-0.22.zip (o 0_22), vits-piper-it_IT-*.tar.bz2, android.jar (API 28), d8.jar,
#   kotlin-stdlib-*.jar (es. da gradle/lib).
set -euo pipefail
SRC="${1:?cartella dei file scaricati}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
T="$ROOT/tools"; A="$ROOT/app"
mkdir -p "$T/libs" "$A/jniLibs/arm64-v8a" "$A/assets"
f() { ls "$SRC"/$1 2>/dev/null | head -1; }

cp "$(f 'android*.jar')" "$T/android.jar"
cp "$(f 'd8.jar')" "$T/d8.jar"
cp "$(f 'kotlin-stdlib*.jar')" "$T/libs/"

V=$(f 'vosk-android*.aar');  unzip -p "$V" classes.jar > "$T/libs/vosk-android.jar"
unzip -p "$V" jni/arm64-v8a/libvosk.so > "$A/jniLibs/arm64-v8a/libvosk.so"
J=$(f 'jna-*.aar');          unzip -p "$J" classes.jar > "$T/libs/jna.jar"
unzip -p "$J" jni/arm64-v8a/libjnidispatch.so > "$A/jniLibs/arm64-v8a/libjnidispatch.so"
S=$(f 'sherpa-onnx*.aar');   unzip -p "$S" classes.jar > "$T/libs/sherpa-onnx.jar"
for l in libonnxruntime.so libsherpa-onnx-jni.so; do unzip -p "$S" jni/arm64-v8a/$l > "$A/jniLibs/arm64-v8a/$l"; done

M=$(f 'vosk-model-small-it*.zip'); rm -rf "$A/assets/model-it"; TMP=$(mktemp -d)
unzip -q "$M" -d "$TMP"; mv "$TMP"/vosk-model-small-it-* "$A/assets/model-it"; rm -rf "$TMP"
P=$(f 'vits-piper-it_IT-*.tar.bz2'); rm -rf "$A/assets/tts-it"; TMP=$(mktemp -d)
tar xjf "$P" -C "$TMP"; D=$(ls -d "$TMP"/vits-piper-*); mkdir -p "$A/assets/tts-it"
cp -r "$D"/*.onnx "$D"/tokens.txt "$D"/espeak-ng-data "$A/assets/tts-it/"; rm -rf "$TMP"
echo "ok: ora lancia ./build.sh"
