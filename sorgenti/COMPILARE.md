# Come si compila MG4 Voice / How to build MG4 Voice

Serve / Requires: Linux x86-64, Java 17+, Python 3, `zip`/`unzip`. Niente Gradle né Android Studio / No Gradle or Android Studio.

Strumenti da scaricare a parte in `tools/` / Tools to download separately into `tools/`:
- `tools/aapt2`: build statica Linux x86-64 / static Linux build —
  https://github.com/lzhiyong/android-sdk-tools/releases/download/35.0.2/android-sdk-tools-static-x86_64.zip (`build-tools/aapt2`)
- `tools/android.jar`: API 28 — https://github.com/Sable/android-platforms (`android-28/android.jar`)
- `tools/d8.jar`: `jadx-1.5.1-all.jar` (https://github.com/skylot/jadx/releases/tag/v1.5.1), contiene D8 e apksig / contains D8 and apksig
- `keys/platform.p12`: chiave platform di prova pubblica di AOSP / public AOSP test platform key
  (`build/target/product/security/platform.pk8` + `platform.x509.pem`), convertita in PKCS#12 con alias `platform`
  e password `android` / converted to PKCS#12, alias `platform`, password `android`.
- `tools/relay.txt` (facoltativo / optional): indirizzo e chiave del servizio che riceve i log. Senza, l'app non
  manda i log / address and key of the log service. Without it the app doesn't send logs.

Le librerie native in `app/jniLibs/arm64-v8a/` vengono dagli AAR ufficiali / The native libraries come from the
official AARs: `vosk-android-0.3.47.aar`, `jna-5.13.0.aar`, `sherpa-onnx-1.13.6.aar` (vedi / see `prepara-dipendenze.sh`).
I sorgenti di `libsherpa-onnx-jni.so` (sherpa-onnx 1.13.6 + eSpeak NG) sono nel repository in `sorgenti/terze-parti/`.

```bash
chmod +x tools/aapt2
bash build.sh        # → build/MG4-Voice-<versione>.apk
```

Licenza / License: GPL-3.0-or-later, vedi / see `LICENSE` e `app/assets/licenze.txt`.
