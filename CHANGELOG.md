# Changelog

All notable changes to **Raptor Spatial Audio** are documented in this file.

## [1.0.0] - 2026-12-17

### Added
- **Check for Updates** button in the About card showing the installed version (`BuildConfig.VERSION_NAME`) and opening GitHub Releases via system browser `Intent` with zero network permissions.
- Official APK signing certificate SHA-256 fingerprint published in `README.md`, `README.es.md`, and release notes.
- Real JVM unit tests for `RaptorAutoEqParser` and `RaptorEngine` (`RaptorDspUnitTest`), GitHub Actions CI workflow, and issue report template.

### Changed
- Clarified app description and bilingual READMEs to accurately describe Raptor as a 100% offline system equalizer, multiband dynamics processor (`DynamicsProcessing`), and AutoEQ tool for Android 9+.
- Replaced Google Play Protect disabling instructions with cryptographic verification (`SHA256SUMS.txt` and `apksigner verify --print-certs`).
- Bumped release version to `1.0.0` (`versionCode = 3`).

### Removed
- Unused Android Studio C++/CMake template (`app/src/main/cpp` and `externalNativeBuild`).
- Template `ExampleUnitTest` (`2 + 2`).

## [1.0.0-snapshot.2] - 2026-12

### Added
- Initial public preview APK signed with release key and distributed with `SHA256SUMS.txt`.
- Foreground `DynamicsProcessing` service, AutoEQ `.txt` import, 3-band MBC, Sub 2.1 Post-EQ, Quick Settings tile, media widget, and local audio lab.
