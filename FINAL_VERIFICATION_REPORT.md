# Printile (TilePrint) — Final Verification Report

## 1. Executive Summary & Environment Matrix
- **Branding:** **Printile: Thermal & Tile Print** (100% offline, zero third-party printer SDKs)
- **GitHub Repository:** `https://github.com/thanhnhan2tn/Printle` (branch `main`, commit `4b399b2`)
- **Paper Sizes Supported:** **A7 (74×105mm)**, **A6 (105×148mm)**, **A5 (148×210mm)**, **A4 (210×297mm)**, **A3 (297×420mm)**, **Poster (300×400mm)**, and **Custom**

| Component | Host / Toolchain | Build / Verification Status |
| :--- | :--- | :--- |
| **Host OS** | Linux (`x86_64`, Ubuntu 24.04, 4 vCPU, 15GB RAM) | Verified (`No /dev/kvm`; used QEMU TCG for Android E2E) |
| **Android App** | Kotlin 2.0.21, Jetpack Compose BOM 2024.09.03, Room 2.6.1, Gradle 8.8 | `lint`, `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest` **PASSED** |
| **Android APK** | `artifacts/Printile-android-debug.apk` (17 MB) | Built, installed, and verified on Android 10 (`tileprint_avd_29`) |
| **iOS Core Swift** | Swift 6.0.3 (`x86_64-unknown-linux-gnu`) via `ios/Package.swift` | `swift test` **4/4 PASSED** (0 failures) |
| **iOS `.ipa` Cloud Build** | GitHub Actions `macos-15` (`xcodegen` + `xcodebuild`) | Workflow `.github/workflows/ios-build.yml` triggered on `thanhnhan2tn/Printle` |

---

## 2. Multi-Agent Execution Log & Self-Corrections
1. **Phase 0 (Env Audit):** Detected Linux x86_64 without `/dev/kvm`, installed `ffmpeg 6.1.1`, `emulator`, `system-images;android-34;default;x86_64`, and later `system-images;android-29;default;x86` + **Swift 6.0.3**.
2. **Phase 1 (Spec & Mock Server):** Authored `spec/escpos_golden_vectors.json` & `spec/tiling_math_cases.json`, `tools/mock_printer_server.py`, `tools/verify_stitch.py`, and synthetic A4 + 2-page PDF test assets. Phase 1 self-test passed 100%.
3. **Phase 2 (Android Build & Unit Tests):** Fixed `disconnect(): Unit` return types across 4 transport classes and hoisted `plan` in `TilingStudioScreen.kt`. `gradle lint testDebugUnitTest assembleDebug` passed with 0 errors.
4. **Phase 3 (Android Virtual E2E & Self-Correction Loop):**
   - *Emulator TCG Boot:* Android 14 x86_64 hit `system_server` watchdog under software-only TCG; switched AVD to `android-29;default;x86` (`ANDROID_I_WANT_MY_TCG=yes`) which booted cleanly.
   - *Heap OOM Fix:* Eliminated 16MB Dalvik heap OOM on full A4 203 DPI posters by adding `android:largeHeap="true"`, implementing zero-intermediate-bitmap `TilingEngine.renderTileBitmapFromSource()`, and rewriting `DitherEngine` to use immutable `ByteArray` + 3-row rolling error buffers (< 1MB peak).
   - *PDF Scale Fix:* Clamped `PdfRenderer` render width to `1152px` max in `TilePrintViewModel.loadPdfPage()`.
   - *All 5 E2E Flows (`E2E-01`..`E2E-05`) Passed* against live `mock_printer_server.py` over `adb reverse tcp:9100 tcp:9100`.
5. **Phase 4 (iOS Build & Tests):** Implemented `ios/project.yml`, `Shared/Core`, `TilePrintApp` (SwiftUI + SwiftData), `ShareExtension` (App Group `group.com.tileprint.shared`), `TilePrintTests`, `TilePrintUITests`, and `.github/workflows/ios-build.yml`. Ran `swift test` on Linux Swift 6.0.3 (**4/4 passed**), pushed to `thanhnhan2tn/Printle`, and triggered GitHub Actions `macos-15` `.ipa` build.

---

## 3. Test Verification Table

| Suite | Tests Executed | Passed | Failed | Details |
| :--- | :---: | :---: | :---: | :--- |
| **Phase 1 Self-Test (`selftest_phase1.py`)** | 2 | 2 | 0 | 4/4 ESC/POS TCP vectors decoded; 5-strip stitcher 100.0% agreement |
| **Android Unit Tests (`testDebugUnitTest`)** | 4 | 4 | 0 | `GoldenVectorTests` (ESC/POS + chunking + Tiling math) & `DitherEngineTest` |
| **iOS Core Swift Tests (`swift test`)** | 4 | 4 | 0 | `GoldenVectorTests` (ESC/POS + chunking + Tiling math + 4 Dither algorithms) |
| **E2E-01: Printer Setup & Test Print** | 1 | 1 | 0 | Added TCP printer, printed TCP slip (`job_0001.png`, 384×484) & Virtual Roll |
| **E2E-02: Auto-Tiling Strip Mode (A4 on 58mm)** | 1 | 1 | 0 | Guided Queue printed 5 strips (`job_0004.png`..`job_0008.png`, 384×2440 each) |
| **Stitch Accuracy (`verify_stitch.py`)** | 1 | 1 | 0 | Reconstructed `1680×2376` A4 poster; **98.55% overlap agreement** (`passed: true`) |
| **E2E-03: Grid Mode (2D) + Selective Reprint** | 1 | 1 | 0 | Switched to Grid 2D, tapped `R1-C2`, reprinted `R1-C2` (`job_0009.png`, 384×626) |
| **E2E-04: PDF Import & Dithering Comparison** | 1 | 1 | 0 | Imported 2-page PDF, selected Page 2, toggled Threshold/Atkinson/Floyd-Steinberg |
| **E2E-05: Thermer Receipt (VN + QR/Barcode)** | 1 | 1 | 0 | Saved & loaded template, printed Vietnamese receipt + QR + Code128 (`job_0010.png`) |

---

## 4. Visual Evidence Catalog

### Downloadable App Binaries
- `artifacts/Printile-android-debug.apk` (17 MB)
- `ios/` XcodeGen project + `.github/workflows/ios-build.yml` (cloud `macos-15` `.ipa` build on `thanhnhan2tn/Printle`)

### Recorded E2E Videos & GIFs (`artifacts/e2e/android/`)
- `artifacts/e2e/android/E2E-01.mp4` (50 KB) & `E2E-01.gif` (252 KB)
- `artifacts/e2e/android/E2E-02.mp4` (71 KB) & `E2E-02.gif` (462 KB)
- `artifacts/e2e/android/E2E-03.mp4` (54 KB) & `E2E-03.gif` (399 KB)
- `artifacts/e2e/android/E2E-04.mp4` (54 KB) & `E2E-04.gif` (393 KB)
- `artifacts/e2e/android/E2E-05.mp4` (116 KB) & `E2E-05.gif` (661 KB)

### Decoded Thermal Strips & Reconstructed Poster (`artifacts/printed_strips/`)
- `artifacts/printed_strips/job_0001.png` (384×484 — E2E-01 Test Slip)
- `artifacts/printed_strips/job_0004.png` .. `job_0008.png` (384×2440 each — E2E-02 Strips S1..S5)
- `artifacts/printed_strips/reconstructed_poster.png` (1680×2376 — 98.55% overlap agreement)
- `artifacts/printed_strips/job_0009.png` (384×626 — E2E-03 Selective Reprint `R1-C2`)
- `artifacts/printed_strips/job_0010.png` (384×626 — E2E-05 Vietnamese Receipt + QR + Code128)

---

## 5. Known Limitations / Next Steps
- **Physical Hardware Pairing:** Bluetooth Classic SPP, BLE GATT, and USB OTG transports use 100% first-party OS APIs and compiled cleanly, but physical thermal printer pairing requires testing on real Android/iOS hardware.
- **iOS Sideloading:** `Printile-unsigned.ipa` from GitHub Actions can be installed on a personal iPhone using **Sideloadly** or **AltStore** (Apple ID personal signing automatically provisions the App Group `group.com.tileprint.shared` when re-signed).
