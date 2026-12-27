<div align="center">

<img src="branding/app_icon_1024.png" alt="Printile App Icon" width="128" height="128" />

# Printile: Thermal & Tile Print

**100% Offline • Zero-Bloat Native • ESC/POS Thermal Receipt & Auto-Tiling Poster Printer**

[![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20iOS-0EA5E9?style=for-the-badge)](https://github.com/thanhnhan2tn/Printle)
[![Native](https://img.shields.io/badge/Native-Kotlin%20%26%20Swift-0F172A?style=for-the-badge)](https://github.com/thanhnhan2tn/Printle)
[![Offline](https://img.shields.io/badge/Privacy-100%25%20Offline-22C55E?style=for-the-badge)](https://github.com/thanhnhan2tn/Printle)
[![iOS Build](https://github.com/thanhnhan2tn/Printle/actions/workflows/ios-build.yml/badge.svg)](https://github.com/thanhnhan2tn/Printle/actions/workflows/ios-build.yml)

<br />

<img src="branding/hero_banner.png" alt="Printile Hero Banner" width="100%" />

</div>

---

> [!IMPORTANT]
> **Community Early Access (Pre-Store Release):**
> Printile is **not yet published on Google Play or the Apple App Store**. We are sharing pre-release builds here so the maker, DIY, and small-business community can sideload, test on real 58mm/80mm thermal printers (MTP-2, Xprinter, Goojprt, POS-58, etc.), and help shape the 1.0 store launch with feedback and bug reports!

---

## Why Printile?

Most thermal printer apps only print narrow receipts—or bundle bloated, ad-heavy third-party SDKs. **Printile** is built from the ground up using **100% first-party OS APIs** (no third-party printer SDKs, no cloud servers, no tracking) with two core superpowers:

1. **Auto-Tiling / Poster Slicing Engine:** Turn any portable 58mm or 80mm pocket thermal printer into a large-format poster/schematic/label printer. Slice **A3, A4, A5, A6, A7**, or custom documents into precise overlapping strips or 2D grid tiles ready to tape together at **1:1 physical scale**.
2. **Thermer-Style Receipt & Label Builder:** Design custom receipts, shipping labels, and tickets with full **Unicode / Vietnamese** support (rendered via high-contrast 1-bit raster bitmaps), 2-column price tables, dynamic date/time shortcodes, **QR Codes**, and **Code128 Barcodes**.

---

## How Auto-Tiling Works

<div align="center">
  <img src="branding/feature_poster.png" alt="Printile Auto-Tiling & Receipt Workflow" width="100%" />
</div>

- **1D Strip Mode & 2D Grid Mode:** Choose vertical/horizontal strips or custom-height 2D grids (`R1-C1`, `R1-C2`, ...).
- **Precision Alignment Guides:** Configurable overlap (`0–10mm`), **crop marks**, **registration crosshairs**, and **tile mini-map headers** printed directly on each strip.
- **Auto-Orientation:** Automatically recommends Portrait vs. Landscape to minimize strip count and paper waste.
- **Guided Print Queue & Selective Reprint:** Print step-by-step with tear-off pauses between strips, or tap any single tile on the grid map to reprint only that tile.
- **4 Dithering Algorithms:** `Fixed Threshold`, `Adaptive`, `Atkinson`, and `Floyd-Steinberg` with live 1-bit preview before printing.

---

## Hardware & OS Integration (Zero-Bloat Native)

| Feature | Android (Kotlin / Jetpack Compose) | iOS (Swift / SwiftUI) |
| :--- | :--- | :--- |
| **Bluetooth Classic (SPP)** | Native `BluetoothSocket` with 3-tier RFCOMM fallback (tested with **MTP-2**) | — |
| **Bluetooth Low Energy (BLE)** | Native `BluetoothGatt` dynamic characteristic discovery & MTU chunking | Native `CoreBluetooth` (`CBCentralManager`) + MTU-aware chunking |
| **USB OTG** | Native `UsbManager` bulk transfer | — |
| **Network (TCP/IP)** | Raw `Socket` port `9100` | Native `Network.framework` (`NWConnection`) port `9100` |
| **Auto-Discover & Connect Popup** | Thermer-style live scanner popup when printing without an active connection | Live BLE printer scanner in Printers manager |
| **Share-to-Print** | Native `ACTION_SEND` Intent (Images & PDFs) | Native `ShareExtension` + App Groups (`group.com.tileprint.shared`) |
| **Virtual Mock Printer** | Built-in `GS v 0` decoder & thermal roll viewer | Built-in `GS v 0` decoder & thermal roll viewer |

---

## Try It Now (Direct Pre-Release Downloads)

Since Printile is not on the App Store or Google Play yet, you can install the latest builds directly:

- **Android APK (`Printile-android-release.apk`):**
  [Download Android Release APK](https://github.com/thanhnhan2tn/Printle/raw/main/artifacts/Printile-android-release.apk)
  *Enable "Install unknown apps" on your Android device and open the APK.*

- **iOS Unsigned IPA (`Printile-unsigned.ipa`):**
  [Download iOS Unsigned IPA](https://github.com/thanhnhan2tn/Printle/raw/main/artifacts/Printile-unsigned.ipa)
  *Sideload onto your iPhone/iPad using **AltStore**, **SideStore**, **BariStore**, **Sideloadly**, or **TrollStore** (iOS 17.0+).*

> [!TIP]
> **Testing without a physical printer?**
> Select the built-in **Virtual Mock 58mm** printer in the **Printers** tab, print any receipt or tiled poster, and inspect the exact 1-bit `GS v 0` output in the **Roll** tab!

---

## Monorepo Architecture

```text
tileprint/
├── spec/                  # Shared ESC/POS GS v 0 golden vectors & tiling math test cases
├── android/               # Native Kotlin + Jetpack Compose + Room + JUnit5 tests
├── ios/                   # Native Swift + SwiftUI + SwiftData + ShareExtension + XcodeGen
├── branding/              # Official Printile app icon, logo lockup, hero & feature banners
├── tools/                 # Python TCP:9100 mock ESC/POS printer server & strip stitch verifier
└── artifacts/             # Pre-built Android APK, iOS IPA, and E2E verification artifacts
```

### Build & Test Locally

- **Android:**
  ```bash
  gradle -p android lint testDebugUnitTest assembleRelease
  ```
- **iOS Core (Linux/macOS Swift):**
  ```bash
  swift test --package-path ios
  ```
- **iOS App (macOS + XcodeGen):**
  ```bash
  cd ios && xcodegen generate && open Printile.xcodeproj
  ```
- **Mock ESC/POS Printer Server (TCP `9100`):**
  ```bash
  python3 tools/mock_printer_server.py
  ```

---

## Support Printile

Printile is an independent, 100% offline, ad-free project built for the community. If Printile saved you time, paper, or helped you print something awesome on your pocket thermal printer, consider buying me a coffee to support ongoing development, App Store / Play Store developer fees, and hardware testing!

<div align="center">

<a href="https://www.buymeacoffee.com/thanhnhan2tn" target="_blank">
  <img src="https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20Printile-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=000000" alt="Buy Me A Coffee" />
</a>
&nbsp;
<a href="https://github.com/sponsors/thanhnhan2tn" target="_blank">
  <img src="https://img.shields.io/badge/GitHub%20Sponsors-Support%20Dev-EA4AAA?style=for-the-badge&logo=github-sponsors&logoColor=FFFFFF" alt="GitHub Sponsors" />
</a>

<br /><br />

<img src="branding/logo_lockup.png" alt="Printile Logo Lockup" width="420" />

</div>
