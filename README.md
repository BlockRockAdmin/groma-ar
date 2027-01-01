# GROMA — AR 3D Floorplan & Maquette

**GROMA** è un'app Android **100% offline** in Kotlin + Jetpack Compose per il rilievo spaziale degli ambienti: **Auto-Scan 360°**, **Planimetria 2D** quotata e **Maquette 3D** interattiva.

- **Showcase Web:** https://linkvibes.netlify.app/groma/
- **Privacy Policy (Google Play):** https://linkvibes.netlify.app/groma/privacy/
- **Autore:** Alessandro Lupi ([LinkVibes](https://linkvibes.netlify.app/))

---

## Architettura

- **UI & State:** Jetpack Compose + Material 3 + `ViewModel` (`ui/screens`, `ui/components`, `ui/viewmodel`)
- **Hybrid AR / Camera Pipeline (`ar/`):**
  - `ArHardwareProbe` — rilevamento automatico del supporto ARCore / Depth sul dispositivo
  - `ArScanner` / `HybridRaycaster` — pipeline ibrida ARCore + CameraX con fallback automatico Spazio 3D
- **Geometry Engine (`domain/geometry`, `domain/model`):** calcolo locale di pareti, perimetro, superfici e coordinate 2D/3D
- **Local Persistence & Export (`data/`):** salvataggio ed esportazione 100% on-device tramite `kotlinx.serialization` e `FileProvider` (zero cloud, zero tracker)

## Requisiti Build

- Android Studio / JDK 21
- Android SDK `compileSdk 36`, `minSdk 26`, `targetSdk 36`

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

## Privacy

GROMA elabora il flusso fotocamera (`android.permission.CAMERA`) esclusivamente in locale sul dispositivo. Nessun dato, foto o telemetria viene mai inviata a server esterni. Consulta la [Privacy Policy completa](https://linkvibes.netlify.app/groma/privacy/).
