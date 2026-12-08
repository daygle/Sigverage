# 📡 Sigverage

[![Android CI](https://github.com/daygle/Sigverage/actions/workflows/android-ci.yml/badge.svg)](https://github.com/daygle/Sigverage/actions/workflows/android-ci.yml)
[![Kotlin](https://img.shields.io/badge/kotlin-2.5.0-blue.svg?logo=kotlin)](http://kotlinlang.org)
[![Platform](https://img.shields.io/badge/platform-Android-green.svg?logo=android)](https://www.android.com)
![Status](https://img.shields.io/badge/status-private%20build-lightgrey.svg)

**Sigverage** is a native Android application that records the cellular signal around you and paints a coverage map from your own readings.
It pairs every GPS fix with the serving cell's technology, signal strength and carrier, aggregates those readings into an OpenStreetMap overlay, and keeps everything on the device.

2G, 3G, 4G (LTE) and 5G (NR/NSA) are all classified, with no accounts, no backends and no telemetry.

---

## ✨ Key Features

- 📡 **Signal Snapshots**: `CellularScanner` reads the registered cell (plus neighbours), classifies it as 2G/3G/4G/5G and captures signal strength, cell identity, MCC/MNC, carrier name and — on LTE — RSRP, RSRQ and SNR.
- 🛰️ **5G NSA Detection**: Uses `TelephonyDisplayInfo.overrideNetworkType` on Android 12+ for a definitive Non-Standalone answer, with the synchronous `dataNetworkType` bearer type as a fallback.
- 🏃 **Movement-Aware Sampling**: The Activity Recognition Transition API starts sampling when you move and pauses when you stop, so a stationary phone is not burning GPS.
- 🔋 **Battery-Safe Persistence**: A typed foreground service keeps recording with the screen off; `WakeLockManager` releases the CPU lock below your battery threshold (unless charging), and a watchdog restarts the service if the system kills it.
- 🎚️ **Sampling Modes**: Auto, Balanced, High Accuracy and Power Saver scale the location interval and distance filter; Auto drops to Power Saver at 20% battery or when Android's Battery Saver is on.
- 🧠 **Smart Sampling**: Only fixes accurate to 50 m are stored, and only one reading is recorded per zoom-20 coverage tile (~38 m) until you leave it — revisiting a tile adds another sample to its average.
- 🗺️ **Coverage Overlay**: Readings are binned into Mercator tiles; each tile shows the dominant network (hue) and mean signal (opacity), plus a 2×4 corner grid of every technology seen there.
- 🔍 **Tile Details**: Tap a coverage square for coordinates, per-network counts, the carriers observed and the best/worst dBm in that cell.
- 🎛️ **Live Filters**: Hide or show network types and carriers from the map, with a default filter set for each new session.
- 🎨 **Custom Network Colours**: Give each technology its own palette entry from Settings → Network Colours.
- 📋 **Reading History**: A chronological list of every reading with its metrics and a map jump.
- 🗓️ **Schedules**: Recurring weekday windows (start/stop times) driven by exact alarms, re-registered after reboot.
- 📤 **CSV Import & Export**: RFC-4180 quoting with spreadsheet formula-injection protection; move history between devices or analyse it elsewhere.
- 🧹 **Retention Policy**: Auto-expire readings after 30 days, 90 days, 6 months or 1 year — or keep them forever.
- 🌓 **Material 3 UI**: Light, dark and system themes across every screen.

---

## 🛠 Tech Stack

- **Language**: Kotlin 2.5.0
- **UI**: Jetpack Compose (Material 3, Compose BOM 2026.12.00)
- **Architecture**: MVVM, split-concern ViewModels (`MainViewModel`, `SettingsViewModel`) over a repository
- **Database**: Room 3.0.3 with KSP 2.3.15
- **Maps**: [osmdroid](https://github.com/osmdroid/osmdroid) 6.1.20 (OpenStreetMap)
- **Location**: Android `LocationManager` with per-mode intervals and an accuracy gate
- **Activity**: Google Play Services (`play-services-location` 21.4.0) for Activity Recognition transitions
- **Background**: Typed foreground service, `WakeLock`, `AlarmManager`, `BOOT_COMPLETED`
- **Async**: Kotlin Coroutines 1.11.0
- **Build**: Gradle 9.9.3 (wrapper) with Android Gradle Plugin 9.5.3, run on JDK 21

---

## 🚀 Getting Started

### Requirements

- **Android Studio Rabbit (2026.2) or newer** — the current stable release, which supports AGP 9.5.
- **JDK 21** — Android Studio bundles it; for a standalone shell, point `JAVA_HOME` at a JDK 21 install (CI uses Temurin 21).
- **Android SDK Platform 37.1** — the project compiles against API 37.1 with `targetSdk 37` and `minSdk 26`. Android Studio installs it; on CI, AGP downloads it once the SDK licences are accepted.
- A **physical device** is strongly recommended: emulators report synthetic cell info and a fixed location.

### Installation

1.  Clone the repository.
2.  Open it in Android Studio Rabbit (2026.2) or newer and let Gradle sync (Gradle 9.9.3 is provided by the wrapper).
3.  Run the `app` configuration on your device.
4.  Grant location access when onboarding asks; background location, activity recognition, notifications and phone state are optional and can be granted later from Settings → Permissions.

### Build & Test

```bash
# Build the debug APK
./gradlew :app:assembleDebug

# Android lint - a hard gate, the build fails on any lint error
./gradlew :app:lintDebug

# Unit tests (CSV format and schedule-window logic)
./gradlew :app:testDebugUnitTest

# Build the release App Bundle (R8 minified)
./gradlew :app:bundleRelease
```

Release builds are minified and resource-shrunk but are currently signed with the debug key; a real signing config still has to be wired before publishing.

CI runs `Android CI` (assemble, lint and unit tests) and `CodeQL` on every pull request to `main`; the filtered `Dependency submission` workflow runs on pushes to `main`.

---

## 📡 Supported Networks

| Technology | Reported as | Notes |
| :--- | :--- | :--- |
| **5G NR** | `FiveG` | Standalone NR cells (`CellInfoNr`, API 29+). |
| **5G NSA** | `NR_NSA` | LTE anchor plus NR secondary, detected from the display override (API 31+) or the data bearer type. |
| **4G LTE** | `LTE` | Also records RSRP, RSRQ and SNR. |
| **3G** | `HSPA` | WCDMA and TD-SCDMA cells. |
| **2G** | `GSM` / `EDGE` | EDGE is split out from GPRS via the data bearer type. |
| **No service** | `Unknown` | No cell registered, or a cell type the app cannot classify. |

CDMA is not classified: legacy CDMA networks are shut down and the platform retired `CellInfoCdma` in API 36 ("legacy CDMA is unsupported").

---

## 🔑 Permissions

| Permission | Used for | Required |
| :--- | :--- | :--- |
| `ACCESS_FINE_LOCATION` | The GPS pin on every reading; also the gate Android puts on cell info | Yes |
| `ACCESS_COARSE_LOCATION` | Network-based fallback when GPS is unavailable | Yes |
| `ACCESS_BACKGROUND_LOCATION` | Keep sampling while the screen is off (Android 10+) | Optional |
| `ACTIVITY_RECOGNITION` | Movement-based start/stop (Android 10+) | Optional |
| `POST_NOTIFICATIONS` | The foreground-service notification (Android 13+) | Optional |
| `READ_PHONE_STATE` | Carrier name and active data network type, used for network labels and 5G NSA | Optional |

Internally the app also declares `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM`, `INTERNET` and `ACCESS_NETWORK_STATE`. Every user-facing row is a runtime permission; `PermissionsInventory` is the single source of truth for the rows and the API-level gates.

---

## 🏗 Project Architecture

Sigverage is a single-module app split into layers under `com.sigverage.app`:

### 📡 `cellular`

- **`CellularScanner`**: Snapshots `TelephonyManager` state, picks the strongest registered cell, classifies it and extracts metrics. Radio reads are best-effort: a missing permission or an unavailable radio degrades a reading rather than losing it.

### 📍 `location`

- **`LocationTracker`**: Platform `LocationManager` wrapper (no Play Services for fixes) that listens to one battery-efficient provider, applies the active sampling mode, rejects fixes worse than 50 m and offers a one-shot fresh fix for manual captures.

### 🗺️ `coverage`

- **`CoverageModel`**: Mercator tile binning at zoom 20 and the per-tile aggregates (counts, mean dBm, networks, carriers).
- **`CoverageGrid`**: The osmdroid overlay — segmented fills, the 2×4 corner grid, mean-dBm labels and tap hit-testing.
- **`CoverageMapScreen` / `MapPanel`**: Compose map host, FABs, tile details and the filter sheet (`CoverageFilterChips`).

### 🧠 `service`

- **`SamplingService`**: The foreground recording engine that ties location, cellular and wake-lock handling together.
- **`TransitionReceiver`**: Turns Activity Recognition transitions into start/stop intents.
- **`ScheduleManager` / `ScheduleReceiver` / `ScheduleWindow`**: Exact-alarm windows and the window maths.
- **`WakeLockManager`**: Partial wake lock with battery-threshold and charging rules.
- **`WatchdogReceiver` / `BootReceiver`**: Restarts recording after a kill or a reboot.

### 💾 `data`

- **`SignalDatabase` / `SignalRepository`**: Room 3 entities, DAOs and the single source of truth for readings and schedules.
- **`PreferencesStore`**: `SharedPreferences` wrapper for sampling mode, theme, retention, battery threshold and default filters.
- **`CsvManager` / `CsvFormat`**: Storage Access Framework I/O plus the pure, unit-tested CSV encoder/decoder.

### 🔑 `permissions`

- **`PermissionsInventory`**: One list of runtime permissions with API-level gating, consumed by the Settings → Permissions screen.

### 🎨 `ui`

- **`MainScreen` / `MainViewModel`**: Map and reading list.
- **`SettingsScreen` / `SettingsViewModel`**: Configuration, imports/exports, retention and schedules.
- **`OnboardingScreen`**: The first-launch permission walkthrough.
- **`PermissionsSection`**: Grant state, requests and permanently-denied handling.
- **`ListAndDetails`, `SchedulesPage`, dialogs and `theme/`**: The remaining Compose surfaces.

### 📱 app shell

- **`MainActivity`**: Activity host and theme orchestration.
- **`SigverageApp`**: osmdroid setup and notification channels.

---

## 🔒 Security & Privacy

We value your privacy.
Sigverage has no accounts, no backend and no analytics. Recorded locations and cellular readings live in a local SQLite database and leave the device only when you export them yourself; the only network traffic the app generates is OpenStreetMap tile downloads for the map.

- **Local-only data**: nothing is synced, uploaded or shared automatically.
- **Safe imports**: CSV parsing enforces RFC-4180 quoting, validates coordinates, accuracy and timestamps, and neutralises spreadsheet formula injection on export.
- **Data control**: readings can be purged on demand or auto-expired by the retention policy.
- **Not encrypted**: the database relies on Android's app sandbox rather than at-rest encryption, so a rooted device or a device backup can read it.

For more information, please see our [SECURITY.md](SECURITY.md).

---

## 🤝 Contributing

Contributions are welcome! Please feel free to submit a Pull Request.

1.  Fork the Project.
2.  Create your Feature Branch (`git checkout -b feature/AmazingFeature`).
3.  Commit your Changes (`git commit -m 'Add some AmazingFeature'`).
4.  Push to the Branch (`git push origin feature/AmazingFeature`).
5.  Open a Pull Request.

CI runs `assembleDebug`, `lintDebug` and `testDebugUnitTest` on every pull request to `main`, so keep those green.

---

## 📄 License

Private / Unreleased. (c) 2026 Sigverage Authors.

---

Developed with ❤️ for anyone who has ever wondered why the signal is bad right there.
