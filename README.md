# DraftAR

DraftAR is an Android floorplan scanning and 2D CAD drafting application built with **Kotlin**, **Jetpack Compose**, **Material Design 3**, and **ARCore**. It lets you scan rooms in augmented reality, snap walls and multi-room boundaries into cohesive layouts, assign room labels, edit floorplans in a 2D blueprint editor, export scaled PDF/DXF files, and sync plans to a desktop REST endpoint.

## Features

- **ARCore Room Scanning & Floor Plane Guidance**
  - Detects and highlights horizontal floor planes using `PlaneSelector` with a live visual alignment overlay.
  - Real-time Compose dimension labels float above AR-tracked wall segments and dynamically update as you move the camera.
  - Place room corners, doors, and windows directly in 3D space.
- **90° Corner Snapping & Multi-Room Boundary Alignment**
  - Automatic 90° orthogonal snapping during AR corner placement and post-scan corner rectification.
  - Detects shared walls and boundaries across separately scanned rooms and snaps them together spatially into a cohesive multi-room floorplan.
- **2D Blueprint CAD Editor & Command-Pattern Undo/Redo**
  - Interactive pan/zoom canvas with magnetic snapping, room drag/rotate, wall resizing, and door/window editing.
  - Full command-pattern history (`Undo` / `Redo`) for both AR scanning actions and 2D blueprint edits.
- **Room Labeling with Local Persistence**
  - Assign custom or preset room names (e.g., *Kitchen*, *Bedroom*, *Living Room*) stored in a local **Room** database (`room_labels` table with migration support) and reused as quick-pick suggestions.
- **Scaled Vector PDF, AutoCAD DXF & Desktop REST Sync**
  - Generates to-scale architectural PDF blueprints (wall lines, doors with swing arcs, windows, grids, dimensions, and tags) with Save (SAF) and Share intents.
  - Exports standard `.dxf` CAD drawings and JSON payloads, with configurable desktop REST API sync and transfer history logs.
- **Material Design 3 & Multi-Language Support**
  - Adaptive layouts (bottom `NavigationBar` on phones, `NavigationRail` on tablets/foldables), edge-to-edge UI, Light/Dark/System themes, and Android 12+ Dynamic Color.
  - Localized in **English**, **German (`de`)**, and **Indonesian (`in`)** following Android's system and per-app language settings.
- **GitHub Releases Update Checker**
  - Checks public GitHub Releases (`GET /repos/{owner}/{repo}/releases/latest`) manually or automatically at startup, displays release notes in a Material 3 dialog, and opens verified HTTPS GitHub release/APK links in Android's browser and system installer.

## Tech Stack

| Category | Technologies |
| --- | --- |
| Language & UI | Kotlin, Jetpack Compose, Material Design 3, Navigation Compose |
| Augmented Reality | Google ARCore, CameraX |
| Persistence | AndroidX Room (SQLite + KSP), Jetpack DataStore Preferences |
| Networking & Serialization | OkHttp, Retrofit, Moshi |
| Architecture | MVVM (`ViewModel` + `StateFlow`), Command Pattern for Undo/Redo |
| Build & CI | Android Gradle Plugin 9.1.1, Gradle 9.3.1, JDK 21, GitHub Actions |

## Requirements

- **Android Studio** (or CLI with Android SDK 36 installed)
- **JDK 21**
- **Gradle 9.3.1**
- **Android Device**: Min SDK 24 (Android 7.0+), Target SDK 36. An ARCore-supported device is required for live AR scanning.

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt        # Edge-to-edge Compose host, adaptive navigation & update banner
├── ar/                    # ARCore tracking snapshots, PlaneSelector & dimension projection
├── data/                  # Room database, DAOs, migrations, repository & DataStore settings
├── domain/                # Geometry math, 90° snapping, shared-boundary alignment & Undo/Redo commands
├── export/                # Scaled vector PDF & AutoCAD DXF exporters + FileProvider/SAF manager
├── network/               # Desktop REST sync client & JSON payload builder
├── ui/                    # FloorplanViewModel, screens, Material 3 components & theme
├── update/                # GitHub Releases API checker, SemVer parser & HTTPS URL validator
└── util/                  # Theme helpers & locale/string resource utilities
```

## Building & Testing

### Build Debug APK

```bash
gradle :app:assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/`.

### Run Unit Tests

Run all unit tests:

```bash
gradle :app:testDebugUnitTest
```

Or run specific pure-JVM test suites (geometry, alignment, undo/redo, PDF export, plane selector, room labels, localization parity, and GitHub updater):

```bash
gradle :app:testDebugUnitTest \
  --tests "com.example.FloorplanGeometryTest" \
  --tests "com.example.SpatialAlignmentEngineTest" \
  --tests "com.example.CommandHistoryTest" \
  --tests "com.example.ArDimensionOverlayCalculatorTest" \
  --tests "com.example.PlaneSelectorTest" \
  --tests "com.example.PdfFloorplanExporterTest" \
  --tests "com.example.RoomLabelPersistenceTest" \
  --tests "com.example.LocalizationAndThemeTest" \
  --tests "com.example.GitHubReleaseUpdaterTest"
```

## CI/CD & GitHub Releases

This repository includes `.github/workflows/android-build.yml`, which automatically:

1. Runs unit tests and builds a Debug APK on pushes and pull requests to `main`/`master` (uploading `draftar-debug-apk` as a workflow artifact).
2. Builds and publishes a **GitHub Release** whenever a version tag matching `v*` (for example `v1.1.0`) is pushed.

### Optional Signed Release Builds

To publish signed release APKs and AABs from tagged releases, add the following repository secrets in **GitHub Settings → Secrets and variables → Actions**:

- `RELEASE_KEYSTORE_BASE64`: Base64-encoded upload keystore (`.jks`)
- `STORE_PASSWORD`: Keystore password
- `KEY_PASSWORD`: Signing key password (key alias: `upload`)

If those secrets are not configured, the release workflow falls back to building and attaching the Debug APK.

## Configuring In-App Updates

1. Open DraftAR and go to the **Export & Sync** tab.
2. Scroll to the **App Updates** card and enter your public GitHub repository as `owner/repo` (or `https://github.com/owner/repo`).
3. Tap **Check for Updates** or keep **Check on Startup** enabled.
4. When a newer semantic version tag is published on GitHub Releases, DraftAR displays an update banner and release notes dialog and opens the verified GitHub download link in your browser.
