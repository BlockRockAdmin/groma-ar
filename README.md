# GROMA — Rilievo Ambienti con ARCore, Planimetrie 2D e Modelli 3D

**GROMA** (`com.linkvibes.groma`) è un'app Android **100% offline** in Kotlin + Jetpack Compose per rilevare gli angoli del pavimento con **Google Play Services for AR (ARCore)** o tramite **Disegno Manuale**, generare **planimetrie 2D quotate** ed esplorare il **modello 3D locale** della stanza o dell'intero appartamento.

- **Showcase Web:** https://linkvibes.netlify.app/groma/
- **Privacy Policy (Google Play):** https://linkvibes.netlify.app/groma/privacy/
- **Autore:** Alessandro Lupi ([LinkVibes](https://linkvibes.netlify.app/))
- **Stato:** in sviluppo, non ancora sul Play Store

![Groma: rilievo angoli con ARCore, planimetrie 2D e modelli 3D](store-assets/feature-graphic-1024x500.png)

## Schermate

| Planimetria 2D | Modello 3D, tema chiaro | Modello 3D, tema scuro |
|:---:|:---:|:---:|
| <img src="docs/immagini/planimetria-2d.png" alt="Planimetria quotata di un soggiorno di 5,60 per 4,40 metri, con porte e finestre" width="240"> | <img src="docs/immagini/modello-3d-chiaro.png" alt="Modello 3D di un appartamento di cinque stanze, tema chiaro" width="240"> | <img src="docs/immagini/modello-3d-scuro.png" alt="Lo stesso appartamento in 3D, tema scuro" width="240"> |

Le schermate mostrano l'appartamento di esempio incluso nell'app, non un rilievo reale. Quella del rilievo con ARCore arriverà dopo la prova su un telefono vero.

---

## Come funziona il rilievo

- **Rilievo ARCore (su dispositivi compatibili):**
  - Fotocamera OpenGL ES nativa con sessione `ARCore` reale (`ArCoreCameraView`).
  - Hit-test sul centro esatto del mirino limitato ai piani orizzontali rivolti verso l'alto (`Plane.Type.HORIZONTAL_UPWARD_FACING`) alla quota del pavimento: per il primo angolo viene accettato solo il piano tracciato più basso (±5 cm), e per gli angoli successivi solo punti entro ±5 cm dalla quota del primo angolo (`FloorPlanePolicy`), scartando tavoli, letti e ripiani rialzati.
  - Ogni angolo fissato crea un vero `Anchor` ARCore (`HitResult.createAnchor()`); le pose degli Anchor vengono rilette ad ogni frame così che eventuali correzioni di deriva di ARCore aggiornino in tempo reale le lunghezze delle pareti.
  - Protezione di sessione (`ArScanSessionGuard`): se l'utente lascia la scheda *Rilievo* o la sessione ARCore viene ricreata durante un rilievo non salvato, gli angoli temporanei vengono azzerati con avviso esplicito per non mescolare coordinate di sessioni diverse.
- **Disegno Manuale (senza ARCore o su scelta dell'utente):**
  - Griglia metrica 2D interattiva per tracciare direttamente gli angoli senza alcuna simulazione AR; gli angoli in modalità manuale restano preservati al cambio scheda.
- **Altezza soffitto manuale:**
  - L'altezza delle pareti (da `2,20 m` a `4,00 m`) viene **impostata manualmente dall'utente** tramite lo slider dedicato nella schermata *Rilievo* (non viene misurata automaticamente dal soffitto) ed è usata per estrudere il modello 3D e calcolare volumi e superfici murali.
- **Planimetria 2D e Modello 3D locale:**
  - Editor 2D quotato con modifica delle lunghezze parete e aggiunta di porte e finestre.
  - Visualizzatore 3D locale (dollhouse / isometrico su canvas nativo, non in realtà aumentata).
  - Esportazione 100% on-device in **OBJ**, **SVG**, **Report tecnico** e **JSON** tramite `FileProvider`.

---

## Architettura

- **UI & State (`ui/`):** Jetpack Compose + Material 3 + `RoomScanViewModel` (`ui/screens`, `ui/components`, `ui/theme`, `ui/viewmodel`)
- **Pipeline ARCore (`ar/`):**
  - `ArHardwareProbe` — verifica asincrona del supporto ARCore (con polling su `UNKNOWN_CHECKING` e refresh su `ON_RESUME` dopo installazione) e della Depth API
  - `ArCoreCameraView` — sessione OpenGL ES ARCore, proiezione angoli e gestione ciclo di vita degli `Anchor`
  - `ArCoreHitTester` — hit-test sul pavimento + lettura di campioni reali da Depth API / PointCloud
  - `FloorPlanePolicy` & `ArScanSessionGuard` — filtro quota pavimento (±5 cm) e guardia contro interruzione/cambio sessione
- **Motore Geometrico (`domain/geometry`, `domain/model`):** calcolo locale di aree (Shoelace), triangolazione ear-clipping, lunghezze pareti, snap ortogonale ed esportazione OBJ/SVG
- **Persistenza & Export (`data/`):** salvataggio locale `kotlinx.serialization` e condivisione offline tramite `FileProvider`

---

## Requisiti Build & Firma Release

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
