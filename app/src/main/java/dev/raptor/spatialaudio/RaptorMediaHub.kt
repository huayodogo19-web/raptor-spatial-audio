package dev.raptor.spatialaudio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService

data class MediaHubState(
    val permisoConcedido: Boolean = false,
    val haySesion: Boolean = false,
    val totalSesiones: Int = 0,
    val indiceSesion: Int = 0,
    val paquete: String = "",
    val nombreApp: String = "Sin reproductor activo",
    val titulo: String = "Nada reproduciéndose",
    val artista: String = "Abre tu app de música o video",
    val album: String = "",
    val caratula: Bitmap? = null,
    val reproduciendo: Boolean = false,
    val duracionMs: Long = 0L,
    val badgeCalidad: String = "48 kHz · PCM",
    val resumenFlujo: String = "En espera",
    val perfilAppVinculado: Boolean = false
)

data class SignalPathReport(
    val badgeCorto: String,
    val resumenLinea: String,
    val detalleCompleto: String
)

class RaptorMediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        RaptorMediaHub.iniciar(applicationContext)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        RaptorMediaHub.refrescar(applicationContext)
    }
}

object RaptorMediaHub {

    private const val PREFS_APP_PROFILES = "raptor_app_profiles"
    private const val PREFS_MEDIA_CFG = "raptor_media_cfg"

    var autoPerfilPorApp = true
    var estadoActual = MediaHubState()
        private set

    var onMediaUpdated: ((MediaHubState) -> Unit)? = null

    private var appContext: Context? = null
    private var sessionManager: MediaSessionManager? = null
    private var listenerRegistrado = false
    private var sesionesActivas: List<MediaController> = emptyList()
    private var controladorActual: MediaController? = null
    private var indiceSeleccionado = 0
    private var ultimoPaqueteAutoAplicado: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            actualizarListaSesiones(controllers ?: emptyList())
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            reconstruirEstado(intentarAutoPerfil = true)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            reconstruirEstado(intentarAutoPerfil = false)
        }

        override fun onSessionDestroyed() {
            appContext?.let { refrescar(it) }
        }
    }

    fun tienePermisoAccesoMultimedia(context: Context): Boolean {
        val componente = ComponentName(context, RaptorMediaListenerService::class.java)
        val habilitados = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        )
        return habilitados != null && habilitados.contains(componente.flattenToString())
    }

    fun cargarPreferencias(context: Context) {
        val prefs =
            context.applicationContext.getSharedPreferences(PREFS_MEDIA_CFG, Context.MODE_PRIVATE)
        autoPerfilPorApp = prefs.getBoolean("auto_perfil_app", true)
    }

    fun guardarPreferencias(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_MEDIA_CFG, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("auto_perfil_app", autoPerfilPorApp)
            .apply()
    }

    fun iniciar(context: Context) {
        appContext = context.applicationContext
        cargarPreferencias(context)

        if (!tienePermisoAccesoMultimedia(context)) {
            estadoActual = MediaHubState(permisoConcedido = false)
            notificarUi()
            return
        }

        val manager =
            context.applicationContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        sessionManager = manager
        val componente =
            ComponentName(context.applicationContext, RaptorMediaListenerService::class.java)

        if (!listenerRegistrado) {
            try {
                manager.addOnActiveSessionsChangedListener(
                    sessionsChangedListener,
                    componente,
                    mainHandler
                )
                listenerRegistrado = true
            } catch (_: SecurityException) {
                estadoActual = MediaHubState(permisoConcedido = false)
                notificarUi()
                return
            }
        }

        refrescar(context)
    }

    fun refrescar(context: Context) {
        appContext = context.applicationContext
        if (!tienePermisoAccesoMultimedia(context)) {
            desvincularControlador()
            sesionesActivas = emptyList()
            estadoActual = MediaHubState(permisoConcedido = false)
            notificarUi()
            return
        }

        val manager = sessionManager
            ?: (context.applicationContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).also {
                sessionManager = it
            }
        val componente =
            ComponentName(context.applicationContext, RaptorMediaListenerService::class.java)

        try {
            val controllers = manager.getActiveSessions(componente)
            actualizarListaSesiones(controllers)
        } catch (_: SecurityException) {
            estadoActual = MediaHubState(permisoConcedido = false)
            notificarUi()
        }
    }

    private fun actualizarListaSesiones(controllers: List<MediaController>) {
        sesionesActivas = controllers

        if (controllers.isEmpty()) {
            desvincularControlador()
            indiceSeleccionado = 0
            reconstruirEstado(intentarAutoPerfil = false)
            return
        }

        // Si el controlador actual sigue en la lista, mantenerlo; si no, priorizar el que esté sonando
        val paquetePrevio = controladorActual?.packageName
        val idxPrevio = if (paquetePrevio != null) {
            controllers.indexOfFirst { it.packageName == paquetePrevio }
        } else {
            -1
        }

        val idxReproduciendo = controllers.indexOfFirst {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }

        indiceSeleccionado = when {
            idxReproduciendo >= 0 && (idxPrevio < 0 || controllers[idxPrevio].playbackState?.state != PlaybackState.STATE_PLAYING) -> idxReproduciendo
            idxPrevio >= 0 -> idxPrevio
            else -> 0
        }

        vincularControlador(controllers[indiceSeleccionado])
        reconstruirEstado(intentarAutoPerfil = true)
    }

    private fun vincularControlador(controller: MediaController) {
        if (controladorActual?.sessionToken == controller.sessionToken) return
        desvincularControlador()
        controladorActual = controller
        try {
            controller.registerCallback(controllerCallback, mainHandler)
        } catch (_: Exception) {
        }
    }

    private fun desvincularControlador() {
        try {
            controladorActual?.unregisterCallback(controllerCallback)
        } catch (_: Exception) {
        }
        controladorActual = null
    }

    fun cambiarSiguienteReproductor() {
        if (sesionesActivas.size <= 1) return
        indiceSeleccionado = (indiceSeleccionado + 1) % sesionesActivas.size
        vincularControlador(sesionesActivas[indiceSeleccionado])
        reconstruirEstado(intentarAutoPerfil = true)
    }

    fun playPause() {
        val ctrl = controladorActual ?: return
        val estado = ctrl.playbackState?.state
        if (estado == PlaybackState.STATE_PLAYING || estado == PlaybackState.STATE_BUFFERING) {
            ctrl.transportControls.pause()
        } else {
            ctrl.transportControls.play()
        }
    }

    fun siguiente() {
        controladorActual?.transportControls?.skipToNext()
    }

    fun anterior() {
        controladorActual?.transportControls?.skipToPrevious()
    }

    fun abrirReproductorActual(context: Context): Boolean {
        val pkg = controladorActual?.packageName ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun guardarPerfilParaAppActual(context: Context): String? {
        val pkg = controladorActual?.packageName ?: return null
        val serializado = listOf(
            RaptorEngine.ganancias.joinToString(","),
            RaptorEngine.dinamicaPorcentaje.toString(),
            RaptorEngine.sub21Porcentaje.toString(),
            RaptorEngine.cruce21Hz.toString()
        ).joinToString("|")

        context.applicationContext
            .getSharedPreferences(PREFS_APP_PROFILES, Context.MODE_PRIVATE)
            .edit()
            .putString(pkg, serializado)
            .apply()

        ultimoPaqueteAutoAplicado = pkg
        reconstruirEstado(intentarAutoPerfil = false)
        return resolverNombreApp(context, pkg)
    }

    fun obtenerAppsConPerfil(context: Context): List<Pair<String, String>> {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_APP_PROFILES,
            Context.MODE_PRIVATE
        )
        return prefs.all.keys.sorted().map { pkg ->
            pkg to resolverNombreApp(context, pkg)
        }
    }

    fun eliminarPerfilDeApp(context: Context, paquete: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_APP_PROFILES, Context.MODE_PRIVATE)
            .edit()
            .remove(paquete)
            .apply()
        if (ultimoPaqueteAutoAplicado == paquete) {
            ultimoPaqueteAutoAplicado = null
        }
        reconstruirEstado(intentarAutoPerfil = false)
    }

    private fun intentarAplicarPerfilDeApp(context: Context, pkg: String, reproduciendo: Boolean) {
        if (!autoPerfilPorApp || !reproduciendo || !RaptorEngine.estaEncendido) return
        if (pkg == ultimoPaqueteAutoAplicado) return

        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_APP_PROFILES,
            Context.MODE_PRIVATE
        )
        val datos = prefs.getString(pkg, null) ?: return

        try {
            val partes = datos.split("|")
            val bandas = partes[0].split(",").map { it.toFloat().coerceIn(-12f, 12f) }
            if (bandas.size != RaptorEngine.frecuencias.size) return

            for (i in RaptorEngine.frecuencias.indices) {
                RaptorEngine.aplicarBanda(i, bandas[i])
            }
            val mbc = (partes.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 100)
            val sub21 = (partes.getOrNull(2)?.toIntOrNull() ?: 0).coerceIn(0, 100)
            val cruce = (partes.getOrNull(3)?.toIntOrNull() ?: 100).let {
                if (it in listOf(80, 100, 120)) it else 100
            }

            RaptorEngine.aplicarDinamicaMbc(mbc)
            RaptorEngine.aplicarCruce21(cruce)
            RaptorEngine.aplicarSub21(sub21)
            RaptorEngine.aplicarAutoPreamp()
            RaptorEngine.guardarEstado(context)
            RaptorAudioService.refrescarNotificacion()

            ultimoPaqueteAutoAplicado = pkg
            mainHandler.post { RaptorEngine.onEstadoActualizado?.invoke() }
        } catch (_: Exception) {
        }
    }

    private fun reconstruirEstado(intentarAutoPerfil: Boolean) {
        val ctx = appContext ?: return
        val permiso = tienePermisoAccesoMultimedia(ctx)
        val reporte = generarReporteRutaSenal(ctx)

        val ctrl = controladorActual
        if (!permiso || ctrl == null) {
            estadoActual = MediaHubState(
                permisoConcedido = permiso,
                haySesion = false,
                totalSesiones = sesionesActivas.size,
                badgeCalidad = reporte.badgeCorto,
                resumenFlujo = reporte.resumenLinea
            )
            notificarUi()
            return
        }

        val meta = ctrl.metadata
        val state = ctrl.playbackState
        val pkg = ctrl.packageName ?: ""
        val nombreApp = resolverNombreApp(ctx, pkg)
        val titulo = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: "Sin título"
        val artista = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
            ?: nombreApp
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val caratula = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val duracion = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val reproduciendo = state?.state == PlaybackState.STATE_PLAYING ||
                state?.state == PlaybackState.STATE_BUFFERING

        if (intentarAutoPerfil && pkg.isNotEmpty()) {
            intentarAplicarPerfilDeApp(ctx, pkg, reproduciendo)
        }

        val prefsApps = ctx.getSharedPreferences(PREFS_APP_PROFILES, Context.MODE_PRIVATE)
        val tienePerfilApp = pkg.isNotEmpty() && prefsApps.contains(pkg)

        estadoActual = MediaHubState(
            permisoConcedido = true,
            haySesion = true,
            totalSesiones = sesionesActivas.size,
            indiceSesion = indiceSeleccionado,
            paquete = pkg,
            nombreApp = nombreApp,
            titulo = titulo,
            artista = artista,
            album = album,
            caratula = caratula,
            reproduciendo = reproduciendo,
            duracionMs = duracion,
            badgeCalidad = reporte.badgeCorto,
            resumenFlujo = reporte.resumenLinea,
            perfilAppVinculado = tienePerfilApp
        )
        notificarUi()
    }

    fun generarReporteRutaSenal(context: Context): SignalPathReport {
        val manager =
            context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // 1. Mezclador nativo de Android
        val mixerRateHz =
            manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val framesBuffer =
            manager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0
        val mixerKhz = formatearKhz(mixerRateHz)
        val latenciaMs = if (framesBuffer > 0 && mixerRateHz > 0) {
            "%.1f ms".format((framesBuffer * 1000f) / mixerRateHz)
        } else {
            "N/D"
        }

        // 2. Dispositivo físico activo y sus capacidades reales
        val salidas = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val dispositivoActivo = salidas.firstOrNull { d ->
            d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (d.type == AudioDeviceInfo.TYPE_BLE_HEADSET || d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        } ?: salidas.firstOrNull { d ->
            d.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && d.type == AudioDeviceInfo.TYPE_USB_HEADSET)
        } ?: salidas.firstOrNull { d ->
            d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        } ?: salidas.firstOrNull { d ->
            d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }

        val tipoEnlace = when (dispositivoActivo?.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Audio / DAC"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Jack 3.5 mm / Cable"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Bocina interna"
            else -> "Salida del sistema"
        }

        val tasasSoportadas = dispositivoActivo?.sampleRates
            ?.filter { it > 0 }
            ?.distinct()
            ?.sorted()
            ?: emptyList()
        val maxRateHw = tasasSoportadas.maxOrNull() ?: mixerRateHz
        val textoTasas = if (tasasSoportadas.isNotEmpty()) {
            tasasSoportadas.joinToString(" / ") { formatearKhz(it) }
        } else {
            mixerKhz
        }

        val formatosSoportados = dispositivoActivo?.encodings
            ?.map { nombreFormatoAudio(it) }
            ?.filterNotNull()
            ?.distinct()
            ?: emptyList()
        val mejorFormato = formatosSoportados.firstOrNull { it.contains("32") || it.contains("24") }
            ?: formatosSoportados.firstOrNull()
            ?: "PCM 16-bit"
        val textoFormatos = if (formatosSoportados.isNotEmpty()) {
            formatosSoportados.joinToString(", ")
        } else {
            "PCM 16-bit"
        }

        val canalesMax = dispositivoActivo?.channelCounts?.maxOrNull() ?: 2
        val textoCanales = if (canalesMax >= 2) "Estéreo (${canalesMax}ch)" else "Mono (1ch)"

        // 3. Tipo de flujo activo reportado por Android
        val tipoFlujo = detectarTipoFlujoActivo(manager)

        // 4. Clasificación honesta de la ruta
        val esRutaHiRes = maxRateHw >= 96000 ||
                formatosSoportados.any { it.contains("24-bit") || it.contains("32-bit") }
        val etiquetaRuta = when {
            RaptorEngine.estaEncendido && RaptorEngine.bypassActivo -> "BYPASS · $mixerKhz"
            esRutaHiRes && (dispositivoActivo?.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    dispositivoActivo?.type == AudioDeviceInfo.TYPE_USB_HEADSET) -> "HI-RES DAC · ${
                formatearKhz(
                    maxRateHw
                )
            }"

            esRutaHiRes -> "ALTA RES · $mixerKhz"
            else -> "$mixerKhz · ${mejorFormato.replace("PCM ", "")}"
        }

        val ctrl = controladorActual
        val appActiva = ctrl?.packageName?.let { resolverNombreApp(context, it) } ?: "Sistema"
        val pistaActiva =
            ctrl?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Sin metadatos"

        val estadoDsp = when {
            !RaptorEngine.estaEncendido -> "APAGADO (Sin proceso)"
            RaptorEngine.bypassActivo -> "BYPASS A/B (Audio directo)"
            else -> "ACTIVO (Sesión 0 · 2ch)"
        }
        val estadoMbc = when {
            RaptorEngine.mbcProActivo -> "Pro Manual (3 bandas)"
            RaptorEngine.dinamicaPorcentaje > 0 -> "Dinámica ${RaptorEngine.dinamicaPorcentaje}%"
            else -> "Inactivo"
        }
        val estado21 = if (RaptorEngine.sub21Porcentaje > 0) {
            "Activo ${RaptorEngine.sub21Porcentaje}% · Cruce ${RaptorEngine.cruce21Hz} Hz"
        } else {
            "Inactivo"
        }

        val detalle = buildString {
            appendLine("[1] FUENTE / REPRODUCTOR")
            appendLine("    App: $appActiva")
            appendLine("    Pista: $pistaActiva")
            appendLine("    Flujo: $tipoFlujo")
            appendLine()
            appendLine("[2] MEZCLADOR ANDROID")
            appendLine("    Frecuencia nativa: $mixerKhz ($mixerRateHz Hz)")
            appendLine("    Buffer / Latencia: $framesBuffer frames ($latenciaMs)")
            appendLine()
            appendLine("[3] PROCESAMIENTO RAPTOR DSP")
            appendLine("    Estado: $estadoDsp")
            appendLine(
                "    Preamp: ${
                    RaptorEngine.calcularPreamp().toInt()
                } dB | Balance: ${"%.1f".format(RaptorEngine.balanceLrDb)} dB"
            )
            appendLine("    MBC: $estadoMbc")
            appendLine("    Motor 2.1: $estado21")
            appendLine("    Limitador: ${"%.1f".format(RaptorEngine.limiterThresholdDb)} dB")
            appendLine()
            appendLine("[4] SALIDA Y HARDWARE")
            appendLine("    Dispositivo: ${RaptorEngine.salidaActualNombre}")
            appendLine("    Enlace: $tipoEnlace · $textoCanales")
            appendLine("    Tasas HW: $textoTasas")
            append("    Formatos HW: $textoFormatos")
        }

        val resumenLinea = "$tipoFlujo · $tipoEnlace · $mixerKhz"
        return SignalPathReport(etiquetaRuta, resumenLinea, detalle)
    }

    private fun detectarTipoFlujoActivo(manager: AudioManager): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return "Audio Multimedia"
        val configs = try {
            manager.activePlaybackConfigurations
        } catch (_: Exception) {
            emptyList()
        }
        val attrs = configs.firstOrNull()?.audioAttributes ?: return "Multimedia"
        return when (attrs.usage) {
            AudioAttributes.USAGE_GAME -> "Juego"
            AudioAttributes.USAGE_MEDIA -> when (attrs.contentType) {
                AudioAttributes.CONTENT_TYPE_MOVIE -> "Película / Video"
                AudioAttributes.CONTENT_TYPE_SPEECH -> "Podcast / Voz"
                else -> "Música"
            }

            AudioAttributes.USAGE_VOICE_COMMUNICATION -> "Llamada / Voz"
            else -> "Multimedia"
        }
    }

    private fun nombreFormatoAudio(encoding: Int): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) return "PCM 24-bit"
            if (encoding == AudioFormat.ENCODING_PCM_32BIT) return "PCM 32-bit"
        }
        return when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> "PCM 32-bit Float"
            AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
            AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
            else -> null
        }
    }

    private fun formatearKhz(hz: Int): String {
        val khz = hz / 1000f
        return if (hz % 1000 == 0) "${khz.toInt()} kHz" else "${"%.1f".format(khz)} kHz"
    }

    private fun resolverNombreApp(context: Context, pkg: String): String {
        val conocidos = mapOf(
            "com.spotify.music" to "Spotify",
            "com.aspiro.tidal" to "Tidal",
            "com.google.android.youtube" to "YouTube",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.apple.android.music" to "Apple Music",
            "deezer.android.app" to "Deezer",
            "com.amazon.mp3" to "Amazon Music",
            "com.soundcloud.android" to "SoundCloud",
            "org.videolan.vlc" to "VLC",
            "com.maxmpz.audioplayer" to "Poweramp",
            "com.brave.browser" to "Brave"
        )
        conocidos[pkg]?.let { return it }

        return try {
            val info = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast(".").replaceFirstChar { it.uppercase() }
        }
    }

    private fun notificarUi() {
        val snapshot = estadoActual
        mainHandler.post {
            onMediaUpdated?.invoke(snapshot)
            appContext?.let { RaptorMediaWidget.actualizarTodos(it) }
        }
    }
}