# QRVault — by [DigiRevLabs](https://digirevlabs.com)

> **Part of the [DigiRevLabs](https://digirevlabs.com) Open-Source Suite** — Explore more native apps, browser tools, and retro games at **[digirevlabs.com](https://digirevlabs.com)**.

A zero-ad, zero-tracker, 100% offline QR & barcode scanner and generator for Android — built in Kotlin & Jetpack Compose with CameraX and Apache-2.0 ZXing Core (zero Google Play Services, zero ML Kit proprietary blobs, **zero `INTERNET` permission**).

## Features
- **Instant Offline Scanner:** Real-time CameraX + ZXing scanner (QR, Aztec, DataMatrix, EAN-13, UPC-A, Code 128) with neon reticle, torch toggle, pause control, and **Scan from Gallery Image**
- **Phishing-Safe Previews:** Displays destination host and HTTPS status before opening any scanned link, plus masked Wi-Fi password reveal & 1-tap copy
- **6-Type Offline Generator:** Generate scannable QR codes for **URL, Wi-Fi (WPA/WEP/Open/Hidden), Plain Text, Contact (vCard), Email, and Phone** with 1-tap PNG image export/share
- **Searchable Local Vault:** Pin favorite Wi-Fi or contact QR codes locally in app-private storage
- **F-Droid Ready:** Zero `INTERNET` permission, zero ads, MIT open source

## Build & Test
```bash
gradle testReleaseUnitTest
gradle assembleRelease
```

## License
MIT License — Copyright (c) 2026 [DigiRevLabs](https://digirevlabs.com).
