# MC2 Notte — Guida per creare il tuo APK Android (gratis, senza installare Android Studio)

Questo progetto crea una vera app Android nativa per **MC2 Gipsy Lounge** pensata per il tuo **Samsung Galaxy A23 5G**:
- **Servizio audio nativo in background (Media3 / ExoPlayer)** con `WakeLock` e `WifiLock`: non muore a schermo spento.
- **Timer reale di sistema (`AlarmManager`)**: si ferma anche in *Doze mode* e anche se il segnale cade e si riconnette.
- **Volume interno "Sussurro" (0,1% – 10%)** indipendente dal volume del telefono e dalle sveglie.
- **Dissolvenza morbida finale** (No / 2 min / 5 min) che poi ripristina il volume per la notte successiva.
- **Auto-riconnessione intelligente** (e pausa automatica se si staccano le cuffie!).
- **Schermo nero OLED + "Buio totale"** (abbassa anche la luminosità dello schermo mentre è attivo).

---

## Passo 1 — Carica il progetto su GitHub (gratis)

1. Vai su [github.com](https://github.com) ed entra (o crea un account gratuito).
2. Clicca sul **`+`** in alto a destra → **New repository**.
3. Dai un nome tipo `mc2-notte`, lascialo **Private** o **Public** (funziona gratis in entrambi i casi!) e clicca **Create repository**.
4. Estrai sul PC lo zip `mc2-notte-android.zip`.

### Opzione A — Da browser (più veloce, zero installazioni)
1. Nel nuovo repository su GitHub clicca **uploading an existing file**.
2. Trascina **tutto il contenuto** della cartella estratta (`app`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `.gitignore`) e clicca **Commit changes**.
3. **Importante:** molti browser saltano le cartelle nascoste che iniziano con il punto (`.github`). Per aggiungere il robot che compila l'APK:
   - Clicca **Add file → Create new file**.
   - Nel campo del nome scrivi esattamente:
     ```
     .github/workflows/build-apk.yml
     ```
   - Apri sul PC il file `.github/workflows/build-apk.yml` con il Blocco Note, copia tutto e incollalo lì.
   - Clicca **Commit changes**.

### Opzione B — Con GitHub Desktop (se ce l'hai già)
Aggiungi la cartella estratta come repository, pubblica su GitHub e includerà in automatico anche `.github/workflows/build-apk.yml`.

---

## Passo 2 — Lascia che GitHub compili il file `.apk`

1. Apri la scheda **Actions** del tuo repository su GitHub.
2. Vedrai partire automaticamente il workflow **Build MC2 Notte APK** (se non parte, cliccalo a sinistra → **Run workflow**).
3. Aspetta **2–3 minuti** finché compare il segno di spunta verde ✅.
4. Clicca sulla build verde → scorri in basso fino a **Artifacts** → scarica **`MC2-Notte-APK`** (è un piccolo zip con dentro **`MC2-Notte.apk`**).

---

## Passo 3 — Installa sul Samsung Galaxy A23 5G

1. Estrai `MC2-Notte.apk` e mandalo al telefono (cavetto, Google Drive, Telegram "Messaggi salvati", ecc.).
2. Tocca `MC2-Notte.apk` sul telefono.
3. Android ti chiederà **Consenti da questa origine** (normale per app personali fuori dal Play Store): consenti e completa l'installazione.
   *(Se Google Play Protect mostra un avviso "App non riconosciuta", tocca **Altri dettagli → Installa comunque**.)*
4. **Impostazione d'oro per Samsung (falla una volta sola):**
   - Apri **MC2 Notte** → tocca l'ingranaggio ⚙️ → **Apri impostazioni Batteria app (Samsung)**.
   - Entra in **Batteria** → scegli **Senza restrizioni**.
5. Premi Play, imposta il volume **Sussurro**, scegli il timer e dormi sereno! 🌙

---

## Se un giorno vuoi modificare la radio o aggiungere funzioni
- Per cambiare solo l'indirizzo dello stream: puoi farlo direttamente dall'ingranaggio ⚙️ dentro l'app, senza ricompilare nulla!
- Per cambiare l'app: modifica i file su GitHub e la scheda **Actions** ricompila automaticamente il nuovo APK aggiornato.
