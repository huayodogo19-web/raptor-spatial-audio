# Raptor Spatial Audio (Android)

Procesador de audio espacial y laboratorio DSP nativo para **Android** (API 28+), desarrollado en **Kotlin** y **C++ (JNI / CMake)**.

## Caracteristicas principales
- Servicio DSP en primer plano (`RaptorAudioService`) con soporte de inicio automatico.
- Acceso rapido desde Ajustes Rapidos (`RaptorTileService`), gestor multimedia y widget de pantalla de inicio.
- Laboratorio de audio, ecualizacion y utilidades locales.

## Instalacion oficial (APK)
Descarga el APK firmado unicamente desde **GitHub Releases** y verifica su integridad antes de instalar:

```bash
sha256sum -c SHA256SUMS.txt
```

## Compilacion desde codigo fuente
1. Abre el proyecto en Android Studio o compila por terminal:
   ```bash
   ./gradlew assembleDebug
   ```
2. Para builds de lanzamiento firmados, crea tu propio archivo local `keystore.properties` (excluido de Git) con `storeFile`, `storePassword`, `keyAlias` y `keyPassword` y ejecuta `./gradlew assembleRelease`.

## Seguridad y privacidad
- **100% offline:** el manifiesto (`AndroidManifest.xml`) no solicita permiso `INTERNET`.
- Cero API keys, cero tokens de IA y cero telemetria; `android:allowBackup="false"`.
- Las llaves de firma (`.jks`, `keystore.properties`) y los `.apk` nunca se versionan en Git.
- Consulta [SECURITY.md](SECURITY.md).

## Descargo de responsabilidad y licencia
Ajusta el volumen y la ganancia con precaucion para proteger tus oidos y audifonos. Consulta [DISCLAIMER.md](DISCLAIMER.md).

Distribuido bajo licencia **MIT** ([LICENSE](LICENSE)) - tal cual (`AS IS`), sin garantias.

## Apoyar el proyecto
Si este software te resulta util y quieres apoyar su desarrollo independiente, puedes invitar un cafe en Ko-fi:

- **Ko-fi:** [https://ko-fi.com/huaydog19](https://ko-fi.com/huaydog19)

> Las donaciones son estrictamente voluntarias y no constituyen una compra comercial, soporte garantizado ni garantia adicional (ver [DISCLAIMER.md](DISCLAIMER.md)).
