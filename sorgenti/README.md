# MG4 Voce — assistente vocale in italiano (1.0.0-beta.1)

Assistente vocale di terze parti per MG4 con infotainment **SWI68 (SAIC 1.0, EH32)**.
Si apre con il **tasto vocale al volante** (keycode 287), mostra un overlay semitrasparente
("penombra") con una **sfera animata**, capisce comandi in **italiano** e li esegue sull'auto
tramite `VrSpeechService`, rispondendo a voce in italiano.

> Progetto amatoriale, non ufficiale, non affiliato a MG Motor / SAIC. Usalo a tuo rischio.

## Novità 1.0.0-beta.1 — una sola app da far allenare alle persone
- **Una sola icona "MG4 Voice"** (ui/HomeActivity): interruttori, voce, lingua, allenamenti (veloce, frasi
  naturali, prova essenziale, tutti i comandi), elenco comandi, sinonimi, aggiornamenti, rifai configurazione.
  **Modalità tecnica** (SettingsActivity + DiagActivity, senza icona): 7 tocchi sul numero di versione + codice
  (nell'APK solo lo SHA-256 del codice).
- **Un solo repository pubblico** `ernestomicco2026-cell/mg4-voice`: Release dell'APK + Release `packs-v1` +
  `catalog.json` nella radice. Dati privati in `mg4-voice-data` (ponte).
- **Configurazione iniziale stile Apple** (ui/SetupActivity, testi in 8 lingue in res/values-*):
  benvenuto → lingua → download lingua → voce (▶ anteprima) → consenso → microfono → "Ehi MG" → allenamento veloce
  (10 frasi) → pronto. Si apre al primo avvio; si rifà da Impostazioni → "Configurazione iniziale".
- **Tutto scaricabile** (svc/Packs): l'APK passa da 156 a **14 MB**. Il catalogo `catalog.json` e i pacchetti stanno
  in `ernestomicco2026-cell/mg4-voice` (Release packs-v1): `lang-it` (Vosk + Piper di riserva, 77 MB), `voice-it-sara`,
  `voice-it-nicola` (10 MB). Sorgenti dei pacchetti in `packs-src/`, creazione con `tools/packs/make_packs.py` → `dist/packs/`.
- **Aggiornamento automatico** (svc/Updater): Release di `ernestomicco2026-cell/mg4-voice`, beta comprese; installazione
  silenziosa ogni 6 ore se c'è una versione nuova e l'assistente è fermo; popup "Novità" (ui/WhatsNewActivity)
  con le note della release; Impostazioni → "Aggiornamenti".
- **Allenamenti salvati** (svc/TrainingLog): JSON per procedura (chiesto, sentito libero/guidato, capito, ok,
  tentativo, imparata) + WAV delle frasi sbagliate/imparate/naturali, in `Allenamenti/<codice>/<giorno>/`.
- **Ponte Cloudflare** (tools/ponte/worker.js): log e allenamenti passano dal Worker, che tiene il token GitHub.
  Nell'APK solo l'indirizzo (tools/relay.txt, escluso da git). Con il ponte il token non viene incluso.
  Numero di telaio tolto dai log. Invio solo con il consenso ("Contribuisci all'allenamento").
- Guida per i repository, il Worker e la pubblicazione: `docs/MG4-Voice-1.0-Pubblicazione.md`.

## Novità 0.9.0
- **Prova essenziale (100%)** (prima voce delle prove): "Ehi MG"/"Hey MG"/"Ciao MG" + 25 comandi chiave detti a voce ed
  ESEGUITI (clima, gradi, ventola, sbrinamento, sedile, volante, volume, radio, autonomia, batteria, chiamate perse e
  4 frasi colloquiali), controllo sull'auto dove si legge, 2 tentativi, ripristino del clima, punteggio finale in %.
- **Addestramento frasi naturali**: 14 situazioni ("hai freddo", "il vetro è appannato"...), ognuna detta in 2 modi
  come viene; se non capisce impara la frase. Log "[naturale]" + registrazioni.
- **Risposta più veloce**: se la frase sentita è già un comando completo bastano 0,45 s di silenzio (prima 0,9 s);
  il file WAV si salva dopo aver passato la frase (prima ~250 ms di ritardo).
- **Voci Kokoro Sara e Nicola** pre-registrate (assets/voce/<voce>/, Vorbis 22 kHz, index.txt): risposte intere,
  percentuali batteria 0–100, gradi, livelli, numeri 0–600 per comporre il resto (audio/ClipVoice.java). Se manca un
  pezzo (nomi di contatti o stazioni) parla Riccardo (Piper) e il log scrive "frase non registrata".
  Scelta in Impostazioni → "Voce" (si sente subito). Script: tools/voce/ (build_list.py, gen.c, pack.py).

## Novità 0.8.4 (log del 22/10 e 24/10: "microfono occupato")
- **Microfono occupato dall'accensione** (start() status -38 per tutto il viaggio, a volte): audio/Mic.java prova MIC e
  poi VOICE_RECOGNITION, VOICE_COMMUNICATION, UNPROCESSED, CAMCORDER, ricorda quella che funziona, e scrive nel log
  **chi** tiene il microfono (getActiveRecordingConfigurations: pacchetto, uid, sorgente).
- **Audio a zero dopo "Ehi MG"** (picco grezzo 0): dopo 0,8 s di soli zeri il microfono si riapre (max 2 volte).
- Ascolto comandi: se il microfono e' ancora in chiusura da "Ehi MG" si riprova dopo 300 ms.

## Novità 0.8.3
- **Tolto il bagliore sui bordi** stile Siri (anche l'interruttore nelle impostazioni).
- **Liquid glass**: frase detta, risposta, suggerimenti e "Prova a dire" sono vetro sfocato (foto sfocata dello
  schermo dietro, riflesso in alto, bordo chiaro) al posto dei fumetti neri; tolta l'ombra scura dietro la scheda (GlassText).
- **Frasi colloquiali** (nlu/Colloquial.java): "fa un freddo cane", "si muore di caldo", "la musica è troppo alta",
  "non si sente niente", "zitto un attimo", "questa canzone fa schifo", "il vetro è appannato", "ho le mani fredde",
  "ce la faccio ad arrivare", "sono scarico", "lo schermo è troppo luminoso", "lascia perdere"...
  Code esplicative tolte ("alza la musica che non si sente"), persone → passeggero ("il sedile di mia moglie"),
  forme di cortesia del verbo ("mi alzi", "accenda", "mettimi"), "telefona a". Banco: 60/60 + 27/28 frasi nuove mai viste.

## Novità 0.8.2 (dal log del 23/10, prova della 0.8.1 su SWI68)

- Dopo "Ehi MG" l'audio passato al comando partiva troppo presto e conteneva la fine di "MG" ("emg…"): ora parte
  0,10 s dopo e i resti della parola di attivazione vengono tolti; se c'era solo "MG" si ascolta normalmente.
- "al volume" / "al il volume" / "alla ventola" = "alza…" (la z persa), "attiva circolo" = ricircolo,
  "mettili toni preferite" = canzoni preferite (non una stazione radio), "metti" non blocca più il guidato.
- Calibrazione automatica del microfono solo nell'uso vero (nell'addestramento si parla più forte: guadagno sceso a 1,0x).

## Novità 0.8.1 (dal log del 22/10, SWI68)

- **Memoria della conversazione**: "abbassa il finestrino" → poi "adesso puoi chiudere", "chiudilo", "più forte",
  "cambia" usano l'ultima cosa comandata (60 s, stessa sessione). Senza memoria chiede "Cosa vuoi chiudere?" e
  capisce la risposta ("il finestrino"); le domande non contano come "non capito".
- "va benissimo così", "perfetto così", "mi piace tanto" chiudono la conversazione.
- Verifica di "Ehi MG" 0,50 (0,55 scartava un tentativo vero).
- **Sfera luminosa** stile Siri: niente bolla di vetro scura, bordo e riflessi; luce colorata che sfuma + alone.
  **Bagliore sui bordi dello schermo** (finestra che non intercetta i tocchi, interruttore nelle impostazioni).
- **Voce Riccardo** di nuovo (APK 134 MB).
- Registrazioni del 22/10 nel banco di prova: microfono ottimo (rumore 10–120, voce 2.300–6.100), il riconoscimento
  scrive esattamente quello che si dice: il limite era la comprensione del contesto.

## Novità 0.8.0 — tutte le versioni dell'infotainment MG4

Un solo APK per **SWI68, SWI69, SWI132 e SWI133** (analisi dei firmware originali del 21/10/2026: tutte Android 9,
stessa chiave di sistema test-keys C8A2E9BC…). La versione si riconosce da `ro.build.mt2712.version` (riserva: app
installate), vedi `car/Firmware`.

| Versione | Assistente originale | Comandi dell'auto | Note |
|---|---|---|---|
| SWI68 | sì (bloccato col focus vocale) | VrSpeechService + client del launcher SWI68 | collaudata in auto |
| SWI133 | sì, identico a SWI68 | come SWI68 | BMS 52 invece di 56, niente fendinebbia anteriori, niente focus audio media |
| SWI132 | no | client "caradapter" del launcher SWI132 + Android | sedili/volante se l'auto li ha |
| SWI69 | no | come SWI132 | niente sedili/volante (R45) |

Su SWI69/SWI132 (`svc/LocalActions`): clima, temperatura, ventola, sbrinamento, AUTO, ricircolo, musica, radio,
letture (batteria, autonomia, temperatura) dai servizi dell'auto; volume, muto e luminosità da Android; chiamata a un
numero con ACTION_CALL. Finestrini, tetto, flussi d'aria e preferiti rispondono "non disponibile su questa versione".
Aggiunti i permessi dell'auto usati dai launcher (anche CAR_ENGINE_DETAILED: niente più errori sulle gomme su SWI68).

## Novità 0.7.0 (dai log del 21/10)

- **"Ehi MG" più affidabile**: anche "Hey MG"; decide solo a frase finita, la frase deve stare all'inizio e ogni
  parola deve superare una soglia di confidenza (regolata dall'addestramento). Ogni attivazione scartata va nel log
  con il motivo. Corretto il thread "orfano" che teneva il microfono ("microfono occupato" ogni 1,5 s).
- **Conversazione**: dopo la risposta continua ad ascoltare; si chiude con "grazie"/"basta"/"niente" o dopo 6 s di
  silenzio. Seconda pressione del tasto al volante = chiudi.
- **Impara da ogni sessione**: frase non capita + ripetizione capita = correzione salvata. "No, hai capito male" la
  fa dimenticare.
- **Registrazioni dei comandi** (WAV grezzi, ultimi 60, inviati con i log) per capire i problemi del microfono.
- **Comprensione più prudente**: il riconoscimento guidato non inventa più comandi (deve essere una frase intera
  dell'elenco e somigliare al parlato); negazioni ("non accendere…") non eseguono nulla; frasi lunghe (conversazioni)
  non eseguono nulla; i finestrini si muovono solo con "apri"/"chiudi"; ascolto massimo 7 s.
- **Più frasi capite**: "ho freddo/ho caldo", "mi puoi accendere il clima", "cambia stazione", "quanti chilometri mi
  restano", "canzone successiva"…
- **Addestramento nuovo**: "Ehi/Hey/Ciao MG" 4 volte ciascuna con grammatica larga, prova attivazione, falsi allarmi
  (60 s, alza la soglia da solo), ogni frase con secondo tentativo. Nuova procedura "Addestramento comandi (tutti)".
- **Comprensione per concetti** (secondo livello): cosa vuoi comandare + cosa vuoi fare, con molti sinonimi e
  parole storpiate ("fai partire l'aria", "stacca il riscaldamento", "musica più forte", "vetro appannato").
  **Sinonimi tuoi**: impostazioni → Sinonimi, oppure a voce "quando dico X intendo Y".
- **"Ciao MG accendi l'aria" tutto di fila**: l'audio dopo "MG" passa direttamente al comando.
- **Banco di prova** (fuori dall'auto, stesso modello Vosk + voci sintetiche): "Ehi MG" con una sola scrittura per
  suono (prima ehi/hey/hei/ei si dividevano la confidenza e venivano scartati) e verifica col riconoscimento completo
  (falsi allarmi da 33 a 4 su 168 frasi); comprensione da capo a fondo 87% con solo 6 azioni sbagliate lievi.
- **Addestramento automatico** in sottofondo: microfono (rumore e voce) e soglia di "Ehi MG" si regolano da soli.
- **Voce Paola** (Piper it_IT-paola-medium) al posto di Riccardo x_low: più naturale.
- **Grafica più grande** (sfera 260, testi ~+45%) e scheda **non focalizzabile** (non ruba il focus alla schermata sotto).
- Pagina **"Elenco dei comandi"** nelle impostazioni; interruttori Conversazione / Impara / Registrazioni.
- Minori: muto verificato a voce (get.audio.is.mute risponde sempre true), nomi vuoti nella pagina Test, lettura
  automatica non più doppia, verifica "Riconoscimento vocale" che controlla la frase giusta.

## Cosa fa questa beta

- **Trigger**: pressione breve del tasto vocale al volante (287) → apre il nostro assistente.
  Pressione lunga → chiude. Si può aprire anche da *Impostazioni → Prova adesso*.
- **Blocco dell'originale senza ADB**: richiede il *focus vocale* di Android Automotive
  (`CarAppFocusManager.requestAppFocus(APP_FOCUS_TYPE_VOICE_COMMAND)`). Così `VrSpeechService`
  imposta `mOtherVrRunningStatus=true`, non apre più l'assistente originale con la pressione breve
  e libera il microfono. Interruttore in *Impostazioni*; attivo al primo avvio; se l'app muore il
  focus si rilascia da solo e l'originale torna attivo.
- **Overlay**: finestra `TYPE_APPLICATION_OVERLAY` con sfondo in penombra, sfera animata (stati
  ascolto / elaborazione / risposta), frase riconosciuta, risposta testuale e un **campo per
  scrivere il comando** (utile se la radio non ha un riconoscitore vocale).
- **Comprensione (NLU)**: regole e pattern in italiano che mappano sulle azioni
  `com.saicmotor.action.*` (clima, temperatura, ventola, sbrinamento, sedili riscaldati,
  finestrini, tetto, volume, muto, luminosità, radio/FM, musica, telefono) e sulle letture
  `get.*` (autonomia, batteria, temperatura).
- **Esecuzione**: bind a `VrSpeechService` (`com.saicmotor.voiceservice`, action
  `com.saic.SaicMotorActionService`) con chiamate binder a mano — `doAction` per i comandi,
  `doSyncAction` per le letture.
- **Sintetizzatore vocale (TTS)**: motore di sistema Android forzato in **italiano**
  (`SystemTts`). Offline, senza download, se la radio ha una voce italiana installata.

### Comandi di esempio

`metti 21 gradi` · `più caldo` · `accendi il clima` · `spegni l'aria` · `ventola al tre` ·
`alza/abbassa il volume` · `muto` · `metti la radio` · `sintonizza 101.5` · `metti musica` ·
`prossima canzone` · `pausa` · `metti una canzone di Vasco Rossi` · `scalda il sedile` ·
`apri/chiudi il finestrino` · `sbrinamento` · `chiama Mario` · `chiama il 02 1234567` ·
`rispondi` · `riaggancia` · `quanta autonomia ho` · `a che percentuale è la batteria`

## Installazione sull'auto

Serve un computer con `adb` collegato all'auto (il firmware SWI68 blocca l'installazione normale,
l'opzione `-f` la permette):

```
adb install -r -f MG4-Voce-0.4.0-beta.apk
```

Apri **MG4 Voce** dall'elenco app e concedi i permessi **Microfono** e **Overlay** quando richiesti
(se l'app è firmata con la chiave platform del sistema, l'overlay è di norma già concesso).
L'assistente parte da solo (servizio in foreground) e si riavvia all'accensione.

Per rimuoverlo: `adb uninstall com.mg4.voice`. Non tocca nulla dell'assistente originale.

## Novità 0.4.0

- **Grafica stile Siri**: scheda di vetro in alto a destra (il launcher resta visibile e usabile), vetro smerigliato
  vero se la radio permette la foto dello schermo (`GlassBackdrop`, permesso READ_FRAME_BUFFER), altrimenti vetro scuro;
  sfera luminosa ispirata alla bolla dell'assistente originale (`SphereView`); bagliore iridescente sul bordo (`EdgeGlowView`).
- **Comandi rapidi** nella scheda (Parla, 21°, Clima, Sedile, Volante, Sbrina, Radio, Avanti, Autonomia): niente da scrivere alla guida.
- **"Ciao MG" / "Ehi MG"** senza addestramento: Vosk in ascolto continuo con grammatica ristretta alle frasi di
  attivazione (`audio/WakeWord`). Si ferma da solo con l'assistente aperto, mentre parla, durante le telefonate e le prove.
- **Impostazioni nuove** con la **verifica guidata**: 16 prove cliccabili (una o tutte), con esito e dettaglio; finiscono nel log.

## Verificato sul firmware originale (0.3.0)

Dal decompilato di `SaicVoiceService_overseas_eh32` (1.8.6.06):

- **`doSyncAction` restituisce sempre `null`**: anche le letture `get.*` passano da `doAction` e il valore
  arriva nel Bundle della callback (`VrCall.sync`).
- Musica e radio vengono **rimandate** a quando si chiude l'assistente originale. Prima di `music.*` / `radio.*`
  si chiama `offlineCommandNotify()` (codice 7), così `music.play/pause/next/prev` e `radio.open` partono subito.
  `radio.play.specified/stop/next/prev` restano comunque rimandate → si usa il servizio radio come il launcher.
- **Non gestite** dallo switch (NOT_SUPPORT o nessuna risposta): sedili riscaldati, tendina, `cycle.auto.open`,
  `get.window.status`, `phone.answer`, `phone.hangup`, `phone.call.name`, `music.play.song/singer/album/local/bt/...`.
  Nella Diagnostica sono segnate con ✖.
- `get.ac.cur.temp` restituisce un **int in decimi** (210 = 21,0 °C).
- Sedili, volante, fendinebbia, ricircolo, clima AUTO e radio (frequenza, stazione per nome, avanti/indietro)
  passano da `car/VehicleClient` e `car/MediaClient`, portati dal launcher SWI68 (stesso codice collaudato).
- Chiamata per nome: ricerca nella rubrica Android, poi `phone.call.num`.

## Diagnostica e log automatici (0.2.0)

L'APK ha una seconda icona, **MG4 Test auto** (anche da *Impostazioni → Test funzioni auto e log*):

- **un pulsante per ogni azione** di `VrSpeechService` divise per categoria (clima, sedili, carrozzeria,
  audio/schermo, radio, musica, telefono, letture). Verde = OK, rosso = errore, giallo = nessuna risposta.
  I comandi che muovono parti (⚠ finestrini, tetto, tendina, tergi) e il telefono (☎) vanno abilitati con
  la spunta. Le chiamate di soccorso e assistenza sono escluse;
- **Leggi tutti i valori**: tutte le letture `get.*`;
- **Test automatico** (auto ferma): prova le funzioni reversibili e le rimette com'erano, poi salva il log;
- **Prova voce / microfono / ascolto**: il microfono viene provato con 3 sorgenti diverse (livello e picco nel log);
- **log in diretta** a destra.

Il log si scrive da solo, sempre: tasti al volante (tutti i keycode), frasi capite, comandi inviati
con extra, esito, codice e tempo, risposte, motori vocali, focus, errori e crash. Dove finisce:
- `Android/data/com.mg4.voice/files/logs/mg4voce-AAAAMMGG.log` (14 giorni) → `adb pull /sdcard/Android/data/com.mg4.voice/files/logs`;
- **chiavetta USB**: alla chiavetta inserita il log completo viene copiato da solo in `MG4Voce-log/`
  (anche con il pulsante *Salva log*);
- 60 s dopo l'avvio vengono lette e registrate tutte le letture `get.*`;
- invio automatico nel repository privato dei log (cartella `MG4Voce/`) **se** `tools/log-token.txt`
  è presente quando compili, come nel launcher.

## Motori vocali offline (0.2.0)

Dalla 0.2.0 l'APK include i motori offline e li sceglie da solo all'avvio:

| Funzione | Motore | Dove sta | Ripiego |
|---|---|---|---|
| Riconoscimento | **Vosk** `vosk-model-small-it-0.22` | `app/assets/model-it/` (copiato in memoria interna al primo avvio, ~90 MB) | SpeechRecognizer di sistema, poi testo |
| Voce | **Piper** via **sherpa-onnx** | `app/assets/tts-it/` (`*.onnx`, `tokens.txt`, `espeak-ng-data/`) | TTS di sistema |

- I numeri detti a voce arrivano da Vosk in lettere ("ventuno gradi", "cento uno punto cinque"):
  `nlu/ItNumbers` li converte in cifre prima di estrarre temperatura, livello ventola, frequenza e numeri di telefono.
- Mentre la voce parla, la musica si abbassa (focus audio transitorio con *duck*).
- *Impostazioni → Stato* mostra quale motore e' attivo e se il modello e' ancora in caricamento.

### Dipendenze (da mettere prima di `./build.sh`)

Si preparano in automatico con `./prepara-dipendenze.sh <cartella con i file scaricati>`.

```
tools/android.jar                      API 28
tools/d8.jar                           jadx-1.5.1-all.jar rinominato
tools/libs/vosk-android-0.3.47.jar     classes.jar dell'AAR vosk-android
tools/libs/jna-5.13.0.jar              classes.jar dell'AAR jna 5.13.0
tools/libs/sherpa-onnx-1.13.6.jar      classes.jar dell'AAR sherpa-onnx
tools/libs/kotlin-stdlib-2.0.21.jar    richiesto dalle classi Kotlin di sherpa-onnx
app/jniLibs/arm64-v8a/                 libvosk.so, libjnidispatch.so, libonnxruntime.so, libsherpa-onnx-jni.so
```

### Wake word "Ehi MG"

Non inclusa in questa beta: una parola di attivazione personalizzata richiede un modello
(openWakeWord o Porcupine) addestrato apposta. Il percorso del tasto al volante è già completo e
affidabile; il wake word si aggiunge come ulteriore trigger quando il modello è pronto.

## Compilare

Nessun Gradle: `./build.sh` usa aapt2, javac (bytecode 8), D8 e firma v1+v2 con la chiave platform
AOSP (la stessa del launcher). Prima di compilare metti in `tools/`:

- `tools/android.jar` — API 28 (lo stesso del launcher).
- `tools/d8.jar` — `lib/jadx-1.5.1-all.jar` di jadx 1.5.1, rinominato (contiene D8 + apksig).

`tools/aapt2` e `keys/platform.p12` (chiave platform pubblica di test AOSP, password `android`) sono inclusi.
L'APK esce in `build/MG4-Voce-0.4.0-beta.apk`.

## Struttura

```
app/java/com/mg4/voice/
  svc/   AssistantService (cuore), Vr (binder VrSpeechService), VoiceFocus (focus vocale),
         Prefs, BootReceiver
  audio/ TtsEngine: PiperTts, SystemTts  |  SttEngine: VoskStt, SystemStt  |  AssetFiles
  nlu/   Nlu (italiano → azioni), ItNumbers (numeri in lettere → cifre), VoiceCommand
  ui/    OverlayController (penombra), SphereView (sfera animata), SettingsActivity
```

## Verificato dal firmware

- `VrSpeechService` esportato senza permesso né controllo del chiamante: bind + 162 azioni libere.
- Callback `VrResultListener.feedbackResult` = codice 1 (non oneway).
- `ResultInform`: `byte isOperationSuccess, int errorCode, String errorMsg, Bundle data`.
- Tasto vocale = broadcast non protetto `com.saic.keyevent.hardkey.report`, keycode **287**.
- Focus vocale `APP_FOCUS_TYPE_VOICE_COMMAND = 2` → `mOtherVrRunningStatus=true`, originale zitto.
- Firma: chiave platform test-keys AOSP, SHA-256 `C8A2E9BC…` (la stessa del launcher).
```
