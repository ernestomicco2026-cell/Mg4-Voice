# Licenze / Licenses

## Italiano

**MG4 Voice** è software libero sotto la **GNU General Public License, versione 3 o successiva** (testo completo in
[`LICENSE`](LICENSE)). © 2026 ernestomicco2026-cell e gli autori dei contributi. Viene distribuito senza alcuna garanzia.

Perché GPL: la voce dell'assistente usa **sherpa-onnx**, la cui libreria per Android contiene **eSpeak NG**, che è
sotto GPL-3.0. Per questo tutta l'app è distribuita sotto GPL-3.0, con i sorgenti.

**Dove sono i sorgenti**
- Cartella [`sorgenti/`](sorgenti/): i sorgenti dell'ultima versione pubblicata.
- Tabella qui sotto: il commit con i sorgenti esatti di ogni APK in `releases/` (le etichette `sorgenti-v<versione>` citate nell'app arriveranno a parte).
- [`sorgenti/terze-parti/`](sorgenti/terze-parti/): copia dei sorgenti di eSpeak NG (fork `csukuangfj/espeak-ng`,
  commit `ed530aa113046142eb5115cf2fc9157854d0ffe1`) e di sherpa-onnx 1.13.6, con cui è compilata
  `libsherpa-onnx-jni.so` (presa dal pacchetto AAR ufficiale di sherpa-onnx 1.13.6).
- Non sono nei sorgenti: l'indirizzo e la chiave del servizio che riceve i log (`tools/relay.txt`) e gli strumenti di
  compilazione scaricabili a parte (vedi [`sorgenti/COMPILARE.md`](sorgenti/COMPILARE.md)). La chiave di firma è quella pubblica di prova
  di AOSP. Senza `relay.txt` l'app funziona uguale, ma non manda i log.

## English

**MG4 Voice** is free software under the **GNU General Public License, version 3 or later** (full text in
[`LICENSE`](LICENSE)). © 2026 ernestomicco2026-cell e gli autori dei contributi. It comes with no warranty.

Why GPL: the assistant's voice uses **sherpa-onnx**, whose Android library includes **eSpeak NG**, licensed under
GPL-3.0. So the whole app is distributed under GPL-3.0, with its source code.

**Where the source code is**
- Folder [`sorgenti/`](sorgenti/): source code of the latest published version.
- Table below: the commit with the exact source of every APK in `releases/` (the `sorgenti-v<version>` tags mentioned in the app will follow).
- [`sorgenti/terze-parti/`](sorgenti/terze-parti/): copy of the source of eSpeak NG (fork `csukuangfj/espeak-ng`,
  commit `ed530aa113046142eb5115cf2fc9157854d0ffe1`) and sherpa-onnx 1.13.6, used to build `libsherpa-onnx-jni.so`
  (taken from the official sherpa-onnx 1.13.6 AAR).
- Not included: the address and key of the log service (`tools/relay.txt`) and the build tools you download
  separately (see [`sorgenti/COMPILARE.md`](sorgenti/COMPILARE.md)). The signing key is the public AOSP test key. Without `relay.txt`
  the app works the same, it just doesn't send logs.

## Sorgenti per versione / Source per version

| Versione / Version | Sorgenti / Source |
|---|---|
| 1.0.0-beta.2 | [`7b6aec5`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/7b6aec57eb3aebf4bd8a8681a06c7a48b31b85a1/sorgenti) |
| 1.0.0-beta.3 | [`a6d8cee`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/a6d8ceef852d91c0939ea42b397298a7e90b73b9/sorgenti) |
| 1.0.0-beta.9 | [`ee3e28c`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/ee3e28cd62ee3a3fdc49262815a1d9b2bc55e6ca/sorgenti) |
| 1.0.0-beta.10 | [`397f202`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/397f202e5e0101d14d008f8cdf3dc220dbe778ac/sorgenti) |
| 1.0.0-beta.11 | [`9d33ca0`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/9d33ca0a148e32b78109e1e7b42b2cf109fafd7c/sorgenti) |
| 1.0.0-beta.12 | [`2dc3994`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/2dc39949de8cee26ebe8a8bc02c1c317e5faa2c2/sorgenti) |
| 1.0.0-beta.13 | [`669e38a`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/669e38a6812feffc9f5ceed009ef1ee0ba6045a8/sorgenti) |
| 1.0.0-beta.14 | [`08f0241`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/08f0241bb2e99d12dfb2aa8b759fb3ad1fdd9f9d/sorgenti) |
| 1.0.0-beta.15 | [`a8e9871`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/a8e9871167b0197ef6acd77325eeaa035dc7cacb/sorgenti) |
| 1.0.0-beta.16 | [`f4235ca`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/f4235cab00e90a879d114c164c1b260a1f1c24c8/sorgenti) |
| 1.0.0-beta.17 | [`0e000ce`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/0e000ce2104fdf2b9925319cbdea4be4ef9ef268/sorgenti) |
| 1.0.0-beta.18 | [`b31d537`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/b31d5370e445de70fe305dc3c89f66cac2ded440/sorgenti) |
| 1.0.0-beta.19 | [`92a49f5`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/92a49f5bc221739d3a62e26ad897e32bc89cb3a1/sorgenti) |
| 1.0.0-beta.20 | [`2c0a36d`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/2c0a36d61328047e2f57536aa9c4cf4177a786b1/sorgenti) |
| 1.0.0-beta.21 | [`e715176`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/e715176a1c7874c36fabc62ee78a87ad404f9ea4/sorgenti) |
| 1.0.0-beta.22 | [`beb629a`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/beb629a1e7db14a9fb3803da45d8f7f34b64c897/sorgenti) |
| 1.0.0-beta.23 | [`2359fc7`](https://github.com/ernestomicco2026-cell/Mg4-Voice/tree/2359fc735d0e012171e18150078ca01190a81e9f/sorgenti) |

Le beta.4-8 non sono più distribuite: i loro sorgenti non sono stati conservati. / Betas 4-8 are no longer distributed: their source was not kept.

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
