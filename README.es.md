> **Idiomas / Languages:** [English](README.md) | **Español**
> *Este proyecto y su documentacion estan disponibles en ingles y español.*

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

## Privacidad y aviso de Google Play Protect

- **100% offline y sin envio de datos:** **Raptor Spatial Audio** procesa todo localmente en el dispositivo, **no solicita el permiso `INTERNET`** y tiene configurado `android:allowBackup="false"`. No recolecta telemetria ni envia informacion a servidores externos.
- **Codigo abierto y verificable:** todo el codigo fuente es publico bajo licencia **MIT** y cada release incluye su archivo `SHA256SUMS.txt` para comprobar la integridad exacta del APK antes de instalarlo (`sha256sum -c SHA256SUMS.txt`).
- **Por que aparece la alerta de Google Play Protect:** al distribuirse como APK independiente fuera de Google Play Store, Android suele mostrar un bloqueo generico de proteccion por falta de historial en tienda. Es un falso positivo comun en apps independientes; cada usuario es responsable de revisar el codigo o el hash y decidir si instala la aplicacion.
- **Como instalarlo si Play Protect lo bloquea:** verifica primero el hash SHA-256, desactiva temporalmente **Analizar apps con Play Protect** en Google Play Store, instala el APK (o usa `adb install`) y vuelve a activar Play Protect al finalizar.


## Familia DSP y descarga oficial

| Proyecto | Plataforma | Enfoque | Release |
|---|---|---|---|
| **T-Rex Audio Spatial** | Linux (`PipeWire`) | Edición completa: DSP lock-free `rtrb`, XTC/Monitor, Modo Noche, temas dinámicos, media y CAVA | [v2.0.0](https://github.com/huayodogo19-web/trex-audio-spatial/releases/tag/v2.0.0) |
| **Carnotaurus Audio** | Linux (`PipeWire`) + Windows Portable | Edición ligera: interfaz sólida, bajo consumo, sin CAVA + `.exe` portable para Windows | [v1.2.0](https://github.com/huayodogo19-web/carnotaurus-audio/releases/tag/v1.2.0) |
| **Raptor Spatial Audio** | Android | 100% offline, sin permiso `INTERNET`, `allowBackup=false` | [v1.0.0-snapshot.2](https://github.com/huayodogo19-web/raptor-spatial-audio/releases/tag/v1.0.0-snapshot.2) |

### Verificar integridad (`SHA256SUMS.txt`)

```bash
sha256sum -c SHA256SUMS.txt
```
