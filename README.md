# GROMA — Rilievo Ambienti con ARCore, Planimetrie 2D e Modelli 3D

**GROMA** (`com.linkvibes.groma`) è un'app Android **senza permesso Internet** in Kotlin + Jetpack Compose per rilevare gli angoli delle stanze con **Google Play Services for AR (ARCore)** (anche con mobili davanti agli spigoli tramite **Guida 90° in pianta**) oppure tramite **Disegno Manuale**, rifinire le **planimetrie 2D quotate** ed esplorare il **modello 3D locale** della stanza o dell'intero appartamento.

- **Manuale completo (PDF):** [**Scarica o leggi la Guida Completa, Comandi e Funzionalità (PDF, 6 pagine)**](docs/GROMA-Guida-Completa.pdf)
- **Showcase Web:** https://linkvibes.netlify.app/groma/
- **Privacy Policy (Google Play):** https://linkvibes.netlify.app/groma/privacy/
- **Autore:** Alessandro Lupi ([LinkVibes](https://linkvibes.netlify.app/))
- **Stato:** in sviluppo, non ancora sul Play Store

![Groma: rilievo angoli con ARCore, planimetrie 2D e modelli 3D](store-assets/feature-graphic-1024x500.png)

> **Guida completa in PDF:** [`docs/GROMA-Guida-Completa.pdf`](docs/GROMA-Guida-Completa.pdf) — include la guida passo-passo al rilievo di stanze arredate, gli schemi della Guida 90° e di «Chiudi a 90°», la tabella completa di tutti i comandi (Progetti, Scanner ARCore, Disegno Manuale, Planimetria 2D «Modifica», Modello 3D ed Export offline) e i comandi di build.

## Schermate

| Planimetria 2D | Modello 3D, tema chiaro | Modello 3D, tema scuro |
|:---:|:---:|:---:|
| <img src="docs/immagini/planimetria-2d.png" alt="Planimetria quotata di un soggiorno di 5,60 per 4,40 metri, con porte e finestre" width="240"> | <img src="docs/immagini/modello-3d-chiaro.png" alt="Modello 3D di un appartamento di cinque stanze, tema chiaro" width="240"> | <img src="docs/immagini/modello-3d-scuro.png" alt="Lo stesso appartamento in 3D, tema scuro" width="240"> |

Le schermate mostrano l'appartamento di esempio incluso nell'app, non un rilievo reale. Quella del rilievo con ARCore arriverà dopo la raccolta delle schermate finali sul telefono.

---

## Funzionalità principali

### 1. Scanner ARCore con Guida 90° (anche con mobili davanti agli angoli)
- **Sessione ARCore reale:** fotocamera OpenGL ES nativa (`ArCoreCameraView`) con veri `Anchor` ARCore aggiornati a ogni frame per compensare le derive di tracciamento e `DepthMode.DISABLED` per la massima stabilità su dispositivi Android.
- **Filtro quota pavimento (±5 cm):** `FloorPlanePolicy` accetta solo il piano orizzontale più basso tracciato per il 1° angolo e punti entro ±5 cm per gli angoli successivi, scartando tavoli, letti e ripiani rialzati.
- **Guida 90° in pianta (attiva di default, riferita alla 1ª parete):** dal 3° angolo in poi il punto è calcolato direttamente in pianta `(x, z)` sulla retta guida perpendicolare (`90°`) o parallela (`Dritto`) alla parete precedente, alla quota bloccata del pavimento — basta mirare lo spigolo visibile **sopra i mobili** senza bisogno del pavimento scoperto e senza blocco parete. Disegna la retta guida verde a terra, il filo a piombo verticale laser (2,2 m) e la lunghezza della parete in tempo reale; se la mira è quasi parallela alla guida (`|k| < sin 20°`), avvisa di spostarsi lateralmente.
- **«Scrivi misura» e «Chiudi a 90°»:** inserimento diretto della lunghezza presa col metro sulla guida attiva (supporta `,` e `.`) e chiusura automatica a 90° dell'ultimo angolo mancante su rettangoli, stanze a L e stanze a U. Quando «Chiudi a 90°» non è disponibile resta visibile spento con il motivo (es. *«Ultima parete parallela alla 1ª»*): in quel caso basta fissare un'altra parete a 90° con la Guida o *Scrivi misura* finché si abilita, oppure chiudere sul 1° angolo verde o ripartire da un angolo precedente.
- **Controllo chiusura a 90° prima del salvataggio:** in modalità 90°, se la parete di chiusura devia oltre 5° dagli assi della 1ª parete, appare l'avviso *«La stanza non si chiude a 90°: controlla il 1° angolo»* con scelta tra **Torna al rilievo** e **Salva comunque**.
- **Tocco sugli angoli fissati (`1, 2, 3…`):** **«Riparti da qui»** (elimina gli angoli successivi) e **«Riallinea»** (rimira lo stesso spigolo dopo una perdita di tracciamento per traslare tutti gli ancoraggi dello scarto).
- **Rilevamento automatico pareti + «Unisci»:** memoria persistente delle pareti verticali con possibilità di unire gli angoli auto a quelli manuali nell'ordine corretto del perimetro (conservando gli infissi e bloccando auto-intersezioni), con avviso esplicito sugli armadi a tutta parete.
- **Giroscopio anti-strappo e menu singolo:** `GyroMotionGuard` avvisa in caso di rotazioni brusche; con lo scanner ARCore aperto la barra inferiore di navigazione è nascosta e si esce dalla **`X`** in alto a sinistra (con conferma se ci sono angoli non salvati).
- **Allineamento automatico al salvataggio:** al salvataggio la stanza viene ruotata rigidamente affinché la 1ª parete sia parallela agli assi X/Y, così la pianta esce dritta e lo snap 90° in modifica 2D funziona anche sui rilievi AR.

### 2. Disegno Manuale e «Carica pianta»
- **Lavagna metrica 2D dedicata** (passo 0,5 m / 1,0 m, arrotondamento a 10 cm senza pianta di sfondo) senza alcuna simulazione AR: attiva automaticamente sui dispositivi senza ARCore o selezionabile dalle opzioni dello scanner. Gli angoli manuali e la pianta caricata restano conservati passando tra Disegno Manuale e ARCore.
- **«Carica pianta» (immagine o PDF):**
  - Importa una foto dal **Photo Picker** di Android oppure un **PDF** (con scelta della pagina tramite `PdfRenderer`), senza permessi aggiuntivi e senza rete. I PDF aprono direttamente il passo **Imposta scala**.
  - **Come fotografare bene una pianta su carta:** scatta la **foto dall'alto** tenendo **tutto il foglio nell'inquadratura**. Se la foto è inclinata, tocca i 4 angoli del foglio per raddrizzarla e inserisci la misura reale di **due pareti perpendicolari** (consigliate le più lunghe) così da recuperare le proporzioni corrette in entrambe le direzioni. Con PDF o immagini già dritte la seconda parete è facoltativa (con avviso se le due scale differiscono oltre il 3%).
  - **Tracciamento di precisione:** la pianta scorre sotto la griglia seguendo zoom e pan, con **trasparenza regolabile**, pulsante **Mostra/Nascondi** e arrotondamento automatico a **1 cm** (lo Snap 90° resta attivo).
  - **Solo sul telefono:** l'immagine della pianta viene salvata solo nella memoria privata dell'app (`filesDir`), **non entra mai nell'export JSON** e viene eliminata automaticamente insieme alla stanza o al progetto.

### 3. Planimetria 2D e modalità «Modifica»
- **Calibrazione rapida:** regola ogni parete a passi di ±10 cm (`updateWallLength` mantiene gli angoli a 90° su qualsiasi stanza con `n ≥ 4`, inclusi rettangoli, stanze a L e stanze a U) e aggiungi porte o finestre.
- **Editor «Modifica»:**
  - **Trascina una parete** restando rigorosamente **parallela** (spostamento accumulato dallo snapshot iniziale e arrotondato al cm solo al rilascio, con blocco anti-incrocio e anti-ribaltamento).
  - **Trascina un angolo** con **Snap 90°** magnetico X/Y, aggiungi un nuovo vertice (**`+ Angolo`**) o elimina un angolo.
  - **«Raddrizza a 90°»** (squadra tutte le pareti rispetto alla 1ª parete, chiudendo con precisione a 90° anche l'ultimo spigolo) e **«Annulla»** con cronologia per stanza.

### 4. Modello 3D locale ed Esportazione sul telefono
- **Visualizzatore 3D locale** (non in AR) con altezza soffitto impostata manualmente (`2,20–4,00 m`), 3 stili (*Maquette*, *Vetro Spatial*, *Schizzo CAD*), 3 inquadrature rapide (*Frontale*, *Isometrica*, *Dall'Alto*), toggle *Arredi*, *Soffitto* e *Orbita*.
- **Esportazione locale tramite `FileProvider`** (**Casa Intera** o **Solo `<nome stanza>`**): **OBJ (3D)**, **SVG (2D con quote pareti)**, **Report Tecnico (.txt)** e **JSON**.

> **Nota sulla precisione:** le misure rilevate con GROMA sono **indicative** e vanno sempre verificate con il metro prima di ordinare mobili, infissi o eseguire lavori.

---

## Riferimento rapido dei comandi

| Area | Comando / Gesto | Azione |
|---|---|---|
| **Progetti** | Sole/Luna · `m²`/`ft²` · Esporta | Cambia tema chiaro/scuro GROMA, commuta unità metrico/imperiale, esporta offline |
| **Progetti** | Nuova Casa · Carica Demo · Cestino | Crea immobile, carica demo (5 stanze · 73,8 m²), elimina stanza con conferma del nome |
| **Scanner AR** | `X` (alto sinistra) | Esce dallo scanner verso Progetti (chiede conferma se ci sono angoli) |
| **Scanner AR** | `90°` \| `Dritto` \| `Libero` | Sceglie guida ortogonale in pianta (default), prolungamento dritto o hit-test/continuità libera |
| **Scanner AR** | `Scrivi misura` · `Chiudi a 90°` | Inserisce una lunghezza esatta col metro sulla guida o chiude automaticamente l'angolo mancante |
| **Scanner AR** | Tocco su angolo `1, 2, 3…` | Apre **Riparti da qui** (taglia i successivi) e **Riallinea** (corregge deriva su tutti gli ancoraggi) |
| **Scanner AR** | Opzioni (`Tune`) | Passa a Disegno Manuale, slider altezza soffitto (manuale), Snap 90°, `+ Porta`, `+ Finestra`, Azzera |
| **Disegno Manuale** | `Carica pianta` (Foto / PDF) | Importa foto o PDF (scelta pagina), raddrizza 4 angoli, scala su 2 pareti perpendicolari, overlay trasparente a 1 cm |
| **Planimetria 2D** | `Modifica` / `Fine` | Attiva trascinamento pareti parallele, trascinamento angoli, `+ Angolo`, Elimina, `Raddrizza a 90°`, `Annulla` |
| **Modello 3D** | 1 dito / 2 dita · Preset | Orbita (anche dall'alto), zoom/rotazione, preset *Frontale* / *Isometrica* / *Dall'Alto*, toggle Arredi/Soffitto/Orbita |

Per la guida illustrata passo-passo e il dettaglio completo di ogni funzione consulta **[`docs/GROMA-Guida-Completa.pdf`](docs/GROMA-Guida-Completa.pdf)**.

---

## Architettura

- **UI & State (`ui/`):** Jetpack Compose + Material 3 + `RoomScanViewModel` (`ui/screens`, `ui/components`, `ui/theme`, `ui/viewmodel`)
- **Pipeline ARCore (`ar/`):**
  - `ArHardwareProbe` — verifica asincrona supporto ARCore (con polling `UNKNOWN_CHECKING` e refresh su `ON_RESUME`)
  - `ArCoreCameraView` — sessione OpenGL ES ARCore, `Anchor` per angolo, proiezione guida/filo a piombo, troncamento e riallineamento
  - `ArCoreHitTester` — hit-test pavimento + lettura PointCloud
  - `ArScanPolicy` (`Guide90Solver`, `FloorPlanePolicy`, `FloorRayProjector`, `GyroMotionGuard`, `PersistentWallMemory`, `ArScanSessionGuard`, merge perimetro)
  - `ArAutoCornerDetector` — rilevamento pareti verticali persistenti e intersezioni angolo-parete
- **Motore Geometrico (`domain/geometry`, `domain/model`):** aree (Shoelace), triangolazione ear-clipping, `alignRoomToFirstWallAxes`, `moveWallParallel`, `updateWallLength`, `squareUpRoomTo90`, controllo auto-intersezioni ed esportazione OBJ/SVG/Report
- **Persistenza & Export (`data/`):** salvataggio locale `kotlinx.serialization` e condivisione offline tramite `FileProvider`

---

## Requisiti Build, Test e Firma Release

- Android Studio / JDK 21
- Android SDK `compileSdk 36`, `minSdk 26`, `targetSdk 36`

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew lintVitalRelease assembleRelease bundleRelease
```

Per firmare la build release, copia `keystore.properties.example` in `keystore.properties` (file ignorato da git) e compila i parametri del tuo keystore di caricamento.

---

## Privacy

GROMA richiede esclusivamente il permesso `android.permission.CAMERA`, imposta `android:allowBackup="false"`, non usa permessi di rete e non invia dati, immagini o telemetria a server esterni. La schermata principale mostra l'informativa ARCore richiesta dalle [linee guida sulla privacy di Google ARCore](https://developers.google.com/ar/develop/privacy-requirements). Consulta la [Privacy Policy completa](https://linkvibes.netlify.app/groma/privacy/).
