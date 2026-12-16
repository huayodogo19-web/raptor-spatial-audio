> **Languages / Idiomas:** **English** | [Español](README.es.md)
> *This project and its documentation are available in both English and Spanish.*

# Raptor Spatial Audio (Android)

Native spatial audio processor and DSP lab for **Android** (API 28+), built with **Kotlin** and **C++ (JNI / CMake)**.

## Key Features
- Foreground DSP service (`RaptorAudioService`) with autostart support.
- Quick Settings tile (`RaptorTileService`), media manager, and home screen widget.
- Local audio lab, equalizer, and offline utilities.

## Official Installation (APK)
Download the signed APK exclusively from **GitHub Releases** and verify its integrity before installing:

```bash
sha256sum -c SHA256SUMS.txt
```

## Building from Source
1. Open the project in Android Studio or build from the terminal:
   ```bash
   ./gradlew assembleDebug
   ```
2. For signed release builds, create your own local `keystore.properties` file (excluded from Git) with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`, then run `./gradlew assembleRelease`.

## Security and Privacy
- **100% offline:** `AndroidManifest.xml` does not request the `INTERNET` permission.
- Zero API keys, zero AI tokens, zero telemetry, and `android:allowBackup="false"`.
- Signing keys (`.jks`, `keystore.properties`) and compiled `.apk` files are never committed to Git.
- See [SECURITY.md](SECURITY.md).

## Disclaimer and License
Adjust volume and gain carefully to protect your hearing and headphones. See [DISCLAIMER.md](DISCLAIMER.md).

Distributed under the **MIT** License ([LICENSE](LICENSE)) — provided `AS IS`, without warranty.

## Support the Project
If you find this software useful and want to support independent development, you can buy me a coffee on Ko-fi:

- **Ko-fi:** [https://ko-fi.com/huaydog19](https://ko-fi.com/huaydog19)

> Donations are strictly voluntary and do not constitute a commercial purchase, guaranteed support, or additional warranty (see [DISCLAIMER.md](DISCLAIMER.md)).

## Screenshots

Native offline interface of **Raptor Spatial Audio** on Android:

### Screenshot 1
![Raptor Spatial Audio - Screenshot 1](docs/screenshots/raptor-01.jpg)

### Screenshot 2
![Raptor Spatial Audio - Screenshot 2](docs/screenshots/raptor-02.jpg)

### Screenshot 3
![Raptor Spatial Audio - Screenshot 3](docs/screenshots/raptor-03.jpg)

### Screenshot 4
![Raptor Spatial Audio - Screenshot 4](docs/screenshots/raptor-04.jpg)

### Screenshot 5
![Raptor Spatial Audio - Screenshot 5](docs/screenshots/raptor-05.jpg)

## Privacy and Google Play Protect Notice

- **100% offline and zero data collection:** **Raptor Spatial Audio** runs completely locally, **does not request the `INTERNET` permission**, and sets `android:allowBackup="false"`. It sends no telemetry or data to external servers.
- **Open source and verifiable:** All source code is publicly auditable under the **MIT** license, and every release includes `SHA256SUMS.txt` (`sha256sum -c SHA256SUMS.txt`).
- **Why Google Play Protect flags the APK:** Because it is distributed outside Google Play Store with an independent signing key, Play Protect may display a generic blocking warning due to low store history. This is a common false positive for independent FOSS APKs; each user is responsible for reviewing the source code or checksum before installing.
- **How to install if Play Protect blocks it:** Verify the SHA-256 hash first, temporarily disable **Scan apps with Play Protect** in Google Play Store, install the APK (or run `adb install raptor-spatial-audio-v1.0.0-snapshot.2.apk` via USB), and re-enable Play Protect right after.

## DSP Family and Official Downloads

| Project | Platform | Focus | Release |
|---|---|---|---|
| **T-Rex Audio Spatial** | Linux (`PipeWire`) | Full edition: lock-free `rtrb` DSP, XTC/Monitor, Night Mode, dynamic themes, media controls, and CAVA | [v2.0.0](https://github.com/huayodogo19-web/trex-audio-spatial/releases/tag/v2.0.0) |
| **Carnotaurus Audio** | Linux (`PipeWire`) + Windows Portable | Lightweight: solid UI, low resource usage, no CAVA, plus portable `.exe` preview for Windows | [v1.2.0](https://github.com/huayodogo19-web/carnotaurus-audio/releases/tag/v1.2.0) |
| **Raptor Spatial Audio** | Android | 100% offline, no `INTERNET` permission, `allowBackup=false` | [v1.0.0-snapshot.2](https://github.com/huayodogo19-web/raptor-spatial-audio/releases/tag/v1.0.0-snapshot.2) |

### Verify Integrity (`SHA256SUMS.txt`)

```bash
sha256sum -c SHA256SUMS.txt
```
