# Licenze / Licenses

## Italiano

**MG4 Voice** è software libero sotto la **GNU General Public License, versione 3 o successiva** (testo completo in
[`LICENSE`](LICENSE)). Copyright (C) 2026 Ernesto Micco. Viene distribuito senza alcuna garanzia.

Perché GPL: la voce dell'assistente usa **sherpa-onnx**, la cui libreria per Android contiene **eSpeak NG**, che è
sotto GPL-3.0. Per questo tutta l'app è distribuita sotto GPL-3.0, con i sorgenti.

**Dove sono i sorgenti**
- Cartella [`sorgenti/`](sorgenti/): i sorgenti dell'ultima versione pubblicata.
- Etichette `sorgenti-v<versione>` (es. `sorgenti-v1.0.0-beta.21`): i sorgenti esatti di ogni APK in `releases/`.
- [`sorgenti/terze-parti/`](sorgenti/terze-parti/): copia dei sorgenti di eSpeak NG (fork `csukuangfj/espeak-ng`,
  commit `ed530aa113046142eb5115cf2fc9157854d0ffe1`) e di sherpa-onnx 1.13.6, con cui è compilata
  `libsherpa-onnx-jni.so` (presa dal pacchetto AAR ufficiale di sherpa-onnx 1.13.6).
- Non sono nei sorgenti: l'indirizzo e la chiave del servizio che riceve i log (`tools/relay.txt`) e gli strumenti di
  compilazione scaricabili a parte (vedi [`sorgenti/COMPILARE.md`](sorgenti/COMPILARE.md)). La chiave di firma è quella pubblica di prova
  di AOSP. Senza `relay.txt` l'app funziona uguale, ma non manda i log.

## English

**MG4 Voice** is free software under the **GNU General Public License, version 3 or later** (full text in
[`LICENSE`](LICENSE)). Copyright (C) 2026 Ernesto Micco. It comes with no warranty.

Why GPL: the assistant's voice uses **sherpa-onnx**, whose Android library includes **eSpeak NG**, licensed under
GPL-3.0. So the whole app is distributed under GPL-3.0, with its source code.

**Where the source code is**
- Folder [`sorgenti/`](sorgenti/): source code of the latest published version.
- Tags `sorgenti-v<version>` (e.g. `sorgenti-v1.0.0-beta.21`): the exact source of every APK in `releases/`.
- [`sorgenti/terze-parti/`](sorgenti/terze-parti/): copy of the source of eSpeak NG (fork `csukuangfj/espeak-ng`,
  commit `ed530aa113046142eb5115cf2fc9157854d0ffe1`) and sherpa-onnx 1.13.6, used to build `libsherpa-onnx-jni.so`
  (taken from the official sherpa-onnx 1.13.6 AAR).
- Not included: the address and key of the log service (`tools/relay.txt`) and the build tools you download
  separately (see [`sorgenti/COMPILARE.md`](sorgenti/COMPILARE.md)). The signing key is the public AOSP test key. Without `relay.txt`
  the app works the same, it just doesn't send logs.

## Componenti / Components

| Componente / Component | Dove / Where | Licenza / License |
|---|---|---|
| MG4 Voice | APK, `sorgenti/` | GPL-3.0-or-later |
| eSpeak NG (fork csukuangfj, ed530aa) | dentro / inside `libsherpa-onnx-jni.so`; `espeak-ng-data` nei pacchetti / in packs | GPL-3.0-or-later |
| sherpa-onnx 1.13.6 (k2-fsa) | APK | Apache-2.0 |
| ONNX Runtime (Microsoft) | APK | MIT |
| Vosk Android 0.3.47 (Alpha Cephei, con / with Kaldi, OpenFst) | APK | Apache-2.0 |
| JNA 5.13.0 | APK | Apache-2.0 (scelta tra / chosen from LGPL-2.1 / Apache-2.0) |
| Kotlin standard library 2.0.21 (JetBrains) | APK | Apache-2.0 |
| sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01 ("Ehi MG" / "Hey MG") | APK | Apache-2.0 |
| Modelli Vosk / Vosk models small it, en-us, fr, pl | pacchetti / packs (`packs-src/model-*`) | Apache-2.0 |
| Voce / Voice "Serena" it_IT-serena-medium (committa, dati / data committa/serena-synthetic-it-28h) | `packs-src/tts-it` | CC BY 4.0 |
| Voce / Voice "Jenny (Dioco)" en_GB-jenny_dioco-medium (dati / data: [Jenny TTS dataset, Dioco](https://github.com/dioco-group/jenny-tts-dataset)) | `packs-src/tts-en` | licenza Jenny con attribuzione / Jenny attribution license |
| Voce / Voice "Jessica" fr_FR-upmc-medium (dati / data UPMC) | `packs-src/tts-fr` | CC BY-SA 4.0 |
| Voce / Voice "Gosia" pl_PL-gosia-medium | `packs-src/tts-pl` | CC0 |
| Voci registrate / Recorded voices "Sara", "Nicola" (generate con / generated with Kokoro-82M, hexgrad) | `packs-src/voce` | Apache-2.0 |

Testi completi / Full texts: GPL-3.0 in [`LICENSE`](LICENSE); Apache-2.0, MIT e l'elenco completo nell'app
(*Sistema → Licenze open source*) e in [`sorgenti/app/assets/licenze.txt`](sorgenti/app/assets/licenze.txt).
CC BY 4.0: https://creativecommons.org/licenses/by/4.0/ · CC BY-SA 4.0: https://creativecommons.org/licenses/by-sa/4.0/

MG, MG4 e SAIC sono marchi dei rispettivi proprietari. MG4 Voice non è un prodotto MG né SAIC.
MG, MG4 and SAIC are trademarks of their respective owners. MG4 Voice is not an MG or SAIC product.
