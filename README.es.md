> **Idiomas / Languages:** [English](README.md) | **Español**
> *Este proyecto y su documentacion estan disponibles en ingles y español.*

# Raptor Spatial Audio (Android)

Ecualizador del sistema, procesador de dinamica multibanda y herramienta AutoEQ 100% offline para **Android** (API 28+), desarrollado en **Kotlin** sobre la API nativa `DynamicsProcessing` de Android.

> **Nota de transparencia:** Aunque comparte la marca de la familia con las versiones de escritorio (Linux/Windows), Android sin root no permite inyectar un motor HRTF/espacial global propio sobre otras apps. **Raptor** no realiza virtualizacion binaural HRTF; se enfoca en ecualizacion del sistema, perfiles AutoEQ, compresion multibanda (MBC), post-EQ Sub 2.1, balance L/R, auto-preamp y laboratorio local de tonos.

## Caracteristicas principales
- Servicio de audio en primer plano (`RaptorAudioService`) basado en `DynamicsProcessing` (Pre-EQ, compresor multibanda de 3 bandas MBC, Post-EQ Sub 2.1, limitador, Auto-Preamp, Auto-Loudness y Balance L/R).
- **Importacion de perfiles AutoEQ (`.txt`)** y respaldo/restauracion en JSON.
- Acceso rapido desde Ajustes Rapidos (`RaptorTileService`), gestor multimedia, widget de pantalla de inicio y laboratorio local de tonos de prueba.
- **Boton de buscar actualizaciones** que abre GitHub Releases en tu navegador — manteniendo **cero permisos de red**.

> **Nota de compatibilidad:** Raptor adjunta `DynamicsProcessing` a la mezcla global de Android (sesion de audio `0`). Como Android marco la sesion `0` como obsoleta, el resultado depende del fabricante del telefono y su capa de audio.

## Instalacion oficial (APK)
Descarga el APK firmado unicamente desde **GitHub Releases** y verifica tanto el checksum del archivo como el certificado de firma antes de instalar:

```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs raptor-spatial-audio-v1.0.0.apk
```

### Certificado oficial de firma (SHA-256)
- **Hex (`apksigner`):** `ce9bc5738a7fca5bf76f1f7181d9577a2c24a3d4e32cefbe4296676454dbfa5f`
- **Formato con dos puntos:** `CE:9B:C5:73:8A:7F:CA:5B:F7:6F:1F:71:81:D9:57:7A:2C:24:A3:D4:E3:2C:EF:BE:42:96:67:64:54:DB:FA:5F`

## Seguridad, privacidad y verificacion del APK
- **100% offline:** el manifiesto (`AndroidManifest.xml`) **no** solicita el permiso `INTERNET`.
- Cero API keys, cero tokens de IA y cero telemetria; `android:allowBackup="false"`.
- Las llaves de firma (`.jks`, `keystore.properties`) y los `.apk` compilados nunca se versionan en Git.
- **Avisos en APKs independientes:** al distribuirse fuera de Google Play Store con una firma independiente, Android o Play Protect pueden mostrar una advertencia generica por desarrollador desconocido. **No desactives protecciones a ciegas**: verifica el hash de `SHA256SUMS.txt` y la huella del certificado de arriba, audita el codigo fuente MIT o compila tu propio APK.
- Consulta [SECURITY.md](SECURITY.md).

## Compilacion desde codigo fuente
1. Abre el proyecto en Android Studio o compila por terminal:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
2. Para builds de lanzamiento firmados, crea tu propio archivo local `keystore.properties` (excluido de Git) con `storeFile`, `storePassword`, `keyAlias` y `keyPassword` y ejecuta `./gradlew assembleRelease`.

## Descargo de responsabilidad y licencia
Ajusta el volumen y la ganancia con precaucion para proteger tus oidos y audifonos. Consulta [DISCLAIMER.md](DISCLAIMER.md).

Distribuido bajo licencia **MIT** ([LICENSE](LICENSE)) - tal cual (`AS IS`), sin garantias.

## Apoyar el proyecto
Si este software te resulta util y quieres apoyar su desarrollo independiente, puedes invitar un cafe en Ko-fi:

- **Ko-fi:** [https://ko-fi.com/huaydog19](https://ko-fi.com/huaydog19)

> Las donaciones son estrictamente voluntarias y no constituyen una compra comercial, soporte garantizado ni garantia adicional (ver [DISCLAIMER.md](DISCLAIMER.md)).

## Capturas de pantalla

Interfaz nativa offline de **Raptor Spatial Audio** en Android:

### Captura 1
![Raptor Spatial Audio - Captura 1](docs/screenshots/raptor-01.jpg)

### Captura 2
![Raptor Spatial Audio - Captura 2](docs/screenshots/raptor-02.jpg)

### Captura 3
![Raptor Spatial Audio - Captura 3](docs/screenshots/raptor-03.jpg)

### Captura 4
![Raptor Spatial Audio - Captura 4](docs/screenshots/raptor-04.jpg)

### Captura 5
![Raptor Spatial Audio - Captura 5](docs/screenshots/raptor-05.jpg)

## Familia DSP y descarga oficial

| Proyecto | Plataforma | Enfoque | Release |
|---|---|---|---|
| **T-Rex Audio Spatial** | Linux (`PipeWire`) | Edición completa: DSP lock-free `rtrb`, XTC/Monitor, Modo Noche, temas dinámicos, media y CAVA | [v2.0.0](https://github.com/huayodogo19-web/trex-audio-spatial/releases/tag/v2.0.0) |
| **Carnotaurus Audio** | Linux (`PipeWire`) + Windows Portable | Edición ligera: interfaz sólida, bajo consumo, sin CAVA + `.exe` portable para Windows | [v1.2.0](https://github.com/huayodogo19-web/carnotaurus-audio/releases/tag/v1.2.0) |
| **Raptor Spatial Audio** | Android | EQ del sistema, dinámica multibanda y AutoEQ (`DynamicsProcessing`, 100% offline, sin permiso `INTERNET`) | [v1.0.0](https://github.com/huayodogo19-web/raptor-spatial-audio/releases/tag/v1.0.0) |

### Verificar integridad (`SHA256SUMS.txt`)

```bash
sha256sum -c SHA256SUMS.txt
```
