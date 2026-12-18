> **Languages / Idiomas:** **English** | [Español](README.es.md)
> *This project and its documentation are available in both English and Spanish.*

# Raptor Spatial Audio (Android)

Offline system equalizer, multiband dynamics processor, and AutoEQ utility for **Android** (API 28+), built in **Kotlin** on top of Android's native `DynamicsProcessing` API.

> **Transparency note:** Despite sharing the dinosaur brand with the Linux/Windows desktop projects, Android without root does not allow third-party apps to inject custom global HRTF/spatial DSP into other apps. **Raptor** does not perform HRTF binaural virtualization; it focuses on system-wide equalization, AutoEQ profiles, 3-band dynamic compression (MBC), Sub 2.1 post-EQ, L/R balance, auto-preamp, and a local test-tone lab.

## Key Features
- Foreground audio service (`RaptorAudioService`) powered by Android `DynamicsProcessing` (Pre-EQ, 3-band MBC, Sub 2.1 Post-EQ, Limiter, Auto-Preamp, Auto-Loudness, and L/R Balance).
- **AutoEQ `.txt` profile import** and JSON backup/restore.
- Quick Settings tile (`RaptorTileService`), media hub, home screen widget, and local test-tone audio lab.
- **Check for Updates button** that opens GitHub Releases in your browser — keeping **zero network permissions**.

> **Compatibility note:** Raptor attaches `DynamicsProcessing` to Android's global mix (audio session `0`). Because Android marked session `0` as legacy, behavior varies depending on the phone manufacturer and ROM audio stack.

## Official Installation (APK)
Download the signed APK exclusively from **GitHub Releases** and verify both the file checksum and the signing certificate before installing:

```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs raptor-spatial-audio-v1.0.0.apk
```

### Official Signing Certificate (SHA-256)
- **Hex (`apksigner`):** `ce9bc5738a7fca5bf76f1f7181d9577a2c24a3d4e32cefbe4296676454dbfa5f`
- **Colon format:** `CE:9B:C5:73:8A:7F:CA:5B:F7:6F:1F:71:81:D9:57:7A:2C:24:A3:D4:E3:2C:EF:BE:42:96:67:64:54:DB:FA:5F`

## Security, Privacy & Sideloading Verification
- **100% offline:** `AndroidManifest.xml` does **not** request the `INTERNET` permission.
- Zero API keys, zero AI tokens, zero telemetry, and `android:allowBackup="false"`.
- Signing keys (`.jks`, `keystore.properties`) and compiled `.apk` binaries are never committed to Git.
- **Independent APK warnings:** Because this APK is distributed outside Google Play Store with an independent key, Android or Play Protect may show an unrecognized-developer warning. **Do not blindly disable device protections** — verify the `SHA256SUMS.txt` hash and the signing certificate fingerprint above, audit the MIT-licensed source code, or build the APK yourself from source.
- See [SECURITY.md](SECURITY.md).

## Building from Source
1. Open the project in Android Studio or build from the terminal:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
2. For signed release builds, create your own local `keystore.properties` file (excluded from Git) with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`, then run `./gradlew assembleRelease`.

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

## DSP Family and Official Downloads

| Project | Platform | Focus | Release |
|---|---|---|---|
| **T-Rex Audio Spatial** | Linux (`PipeWire`) | Full edition: lock-free `rtrb` DSP, XTC/Monitor, Night Mode, dynamic themes, media controls, and CAVA | [v2.0.0](https://github.com/huayodogo19-web/trex-audio-spatial/releases/tag/v2.0.0) |
| **Carnotaurus Audio** | Linux (`PipeWire`) + Windows Portable | Lightweight: solid UI, low resource usage, no CAVA, plus portable `.exe` preview for Windows | [v1.2.0](https://github.com/huayodogo19-web/carnotaurus-audio/releases/tag/v1.2.0) |
| **Raptor Spatial Audio** | Android | System EQ, multiband dynamics & AutoEQ (`DynamicsProcessing`, 100% offline, no `INTERNET` permission) | [v1.0.0](https://github.com/huayodogo19-web/raptor-spatial-audio/releases/tag/v1.0.0) |

### Verify Integrity (`SHA256SUMS.txt`)

```bash
sha256sum -c SHA256SUMS.txt
```
