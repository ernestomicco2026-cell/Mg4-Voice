# MG4 Voice 1.0 beta — come pubblicarla

Guida passo passo. **Da fare una volta sola:** i passi 1–3 (circa 20 minuti).

---

## 1. I due repository GitHub

| Repository | Visibilità | Contenuto |
|---|---|---|
| `mg4-voice` | **pubblico** | README, `catalog.json`, **Release con l'APK** (aggiornamenti) e **Release `packs-v1`** con lingue e voci |
| `mg4-voice-data` | **privato** | **log e allenamenti** degli utenti, ricevuti tramite il ponte |

### In `mg4-voice`
1. Carica nella radice **`README.md`**, la cartella delle immagini e **`catalog.json`**.
2. **Release dei pacchetti:**
   - tag **`packs-v1`**;
   - allega `lang-it.zip`, `voice-it-sara.zip`, `voice-it-nicola.zip`, `voice-it-sara.ogg` e `voice-it-nicola.ogg`;
   - **togli la spunta "Set as the latest release"**, così come "ultima versione" resta sempre l'app.
3. **Release dell'app:** vedi il punto 4.

---

## 2. Token GitHub (solo per il ponte, MAI nell'APK)
1. GitHub → **Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token**.
2. **Repository access:** *Only select repositories* → solo **`mg4-voice-data`**.
3. **Permissions → Repository permissions → Contents:** *Read and write*. Tutto il resto lascialo su *No access*.
4. **Scadenza:** 1 anno. Copialo: serve solo al passo 3.

---

## 3. Il ponte (Cloudflare Worker, gratuito)
1. Crea un account gratuito su **dash.cloudflare.com** (basta l'email).
2. **Workers & Pages → Create → Create Worker**, chiamalo **`mg4-voice-ponte`** → *Deploy*.
3. **Edit code:** cancella tutto, incolla `worker.js` → **Deploy**.
4. **Settings → Variables and Secrets → Add:**

   | Nome | Tipo | Valore |
   |---|---|---|
   | `LOG_REPO` | Text | `ernestomicco2026-cell/mg4-voice-data` |
   | `TRAIN_REPO` | Text | `ernestomicco2026-cell/mg4-voice-data` |
   | `APP_KEY` | **Secret** | la chiave che ti ho dato in chat |
   | `GITHUB_TOKEN` | **Secret** | il token del passo 2 |

5. Apri l'indirizzo del Worker (`https://mg4-voice-ponte.<nome>.workers.dev`): deve comparire **"MG4 Voce ponte ok"**.
6. **Mandami l'indirizzo** e **aggiungi `mg4-voice-data` alla chat**.

---

## 4. Pubblicare una versione dell'app (ogni volta)
1. Io ti mando **`MG4-Voice-<versione>.apk`** e le note.
2. `mg4-voice` → **Releases → Draft a new release**:
   - tag = la versione con la `v` davanti (es. `v1.0.0-beta.2`);
   - allega l'APK e incolla le note (diventano il **popup "Novità"**);
   - per le beta spunta **"Set as a pre-release"**.
3. Entro 6 ore le auto con internet si aggiornano da sole. Si può forzare da **Aggiornamenti**.

> Si pubblica solo dopo averla provata sulla tua auto.

---

## 5. Prima installazione per chi prova
- **Una sola volta** con adb: `adb install -r -f MG4-Voice-1.0.0-beta.x.apk`. Poi si aggiorna da sola.
- Compare **una sola icona: MG4 Voice**. Al primo avvio parte la configurazione (serve internet solo per scaricare
  lingua e voce).
- **Modalità tecnica:** nella schermata di MG4 Voice tocca **7 volte il numero di versione** (in basso a sinistra)
  e inserisci il codice. **Non scrivere il codice nel README.**

---

## 6. Dove finiscono i dati (`mg4-voice-data`)
```
MG4Voce/<codice>/<giorno>/<ora>.txt                    log tecnici (senza numero di telaio)
MG4Voce/<codice>/<giorno>/audio/*.wav                  registrazioni dei comandi
Allenamenti/<codice>/<giorno>/<ora>-<procedura>.json   frasi chieste/sentite/capite, esito, tentativo
Allenamenti/<codice>/<giorno>/<ora>-<n>.wav            frasi sbagliate, imparate o "naturali"
```
Si invia **solo con il consenso**: "Contribuisci all'allenamento", che si sceglie nella configurazione e si cambia
nella schermata principale. Il `<codice>` è casuale.
