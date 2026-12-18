package dev.raptor.spatialaudio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

object RaptorEngine {

    private const val PREFS_NAME = "raptor_dsp_prefs"
    private const val PREFS_DEVICE_PROFILES = "raptor_device_profiles"

    val frecuencias = floatArrayOf(
        60f, 120f, 250f, 500f, 1000f,
        2000f, 4000f, 8000f, 12000f, 16000f
    )
    val ganancias = FloatArray(10) { 0f }

    var estaEncendido = false
    var bypassActivo = false
    var modoPro = false
    var indicePresetRapido = 0

    var autoPreamp = true
    var preampManualDb = 0f
    var balanceLrDb = 0f
    var fadeOutAttenuationDb = 0f

    var autoLoudness = false
    var volumenActualPorcentaje = 50
    var autoArranque = false

    var limiterThresholdDb = -1f
    var limiterReleaseMs = 60f

    var autoPerfilDispositivo = true
    var dinamicaPorcentaje = 0
    var sub21Porcentaje = 0
    var cruce21Hz = 100

    var mbcProActivo = false
    val mbcThresholds = floatArrayOf(-22f, -24f, -28f)
    val mbcRatios = floatArrayOf(2.5f, 2.0f, 2.5f)
    val mbcPostGains = floatArrayOf(1.5f, 1.0f, 2.0f)

    var salidaActualId = "SPEAKER"
    var salidaActualNombre = "Phone speaker"
    var perfilAutoAplicado = false
    var ultimoError: String? = null

    var onEstadoActualizado: (() -> Unit)? = null

    private var estadoCargado = false
    private var appContext: Context? = null
    private var audioManager: AudioManager? = null
    private var callbackRegistrado = false
    private var ignorarPrimerEvento = true
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private var dspEngine: DynamicsProcessing? = null

    private val reconectarRunnable = Runnable {
        val ctx = appContext
        if (ctx != null) {
            detectarSalidaActiva(ctx)
            leerVolumenSistema(ctx)
            if (autoPerfilDispositivo) {
                aplicarPerfilDeSalidaSiExiste(ctx)
            }
        }
        if (estaEncendido) {
            reiniciarMotores()
            RaptorAudioService.refrescarNotificacion()
        }
        notificarUi()
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (ignorarPrimerEvento) {
                ignorarPrimerEvento = false
                return
            }
            if (addedDevices.any { it.isSink }) {
                programarReconexion()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.isSink }) {
                programarReconexion()
            }
        }
    }

    fun cargarEstado(context: Context, forzarRecarga: Boolean = false) {
        appContext = context.applicationContext
        if (!estadoCargado || forzarRecarga) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            modoPro = prefs.getBoolean("modo_pro", false)
            indicePresetRapido = prefs.getInt("indice_preset_rapido", 0).coerceIn(0, 3)
            autoPreamp = prefs.getBoolean("auto_preamp", true)
            preampManualDb = prefs.getFloat("preamp_manual", 0f).coerceIn(-15f, 10f)
            balanceLrDb = prefs.getFloat("balance_lr", 0f).coerceIn(-6f, 6f)
            autoLoudness = prefs.getBoolean("auto_loudness", false)
            autoArranque = prefs.getBoolean("auto_arranque", false)
            limiterThresholdDb = prefs.getFloat("limiter_thresh", -1f).coerceIn(-6f, 0f)
            limiterReleaseMs = prefs.getFloat("limiter_release", 60f).coerceIn(10f, 200f)

            autoPerfilDispositivo = prefs.getBoolean("auto_perfil_dispositivo", true)
            dinamicaPorcentaje = prefs.getInt("dinamica_mbc", 0).coerceIn(0, 100)
            sub21Porcentaje = prefs.getInt("sub_21", 0).coerceIn(0, 100)
            cruce21Hz = prefs.getInt("cruce_21_hz", 100).let { if (it in listOf(80, 100, 120)) it else 100 }

            mbcProActivo = prefs.getBoolean("mbc_pro_activo", false)
            for (b in 0..2) {
                mbcThresholds[b] = prefs.getFloat("mbc_th_$b", mbcThresholds[b]).coerceIn(-40f, 0f)
                mbcRatios[b] = prefs.getFloat("mbc_ra_$b", mbcRatios[b]).coerceIn(1f, 10f)
                mbcPostGains[b] = prefs.getFloat("mbc_pg_$b", mbcPostGains[b]).coerceIn(0f, 6f)
            }

            for (i in ganancias.indices) {
                ganancias[i] = prefs.getFloat("banda_$i", 0f).coerceIn(-12f, 12f)
            }
            estadoCargado = true
        }
        detectarSalidaActiva(context)
        leerVolumenSistema(context)
    }

    fun guardarEstado(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.putBoolean("modo_pro", modoPro)
        editor.putInt("indice_preset_rapido", indicePresetRapido)
        editor.putBoolean("auto_preamp", autoPreamp)
        editor.putFloat("preamp_manual", preampManualDb)
        editor.putFloat("balance_lr", balanceLrDb)
        editor.putBoolean("auto_loudness", autoLoudness)
        editor.putBoolean("auto_arranque", autoArranque)
        editor.putFloat("limiter_thresh", limiterThresholdDb)
        editor.putFloat("limiter_release", limiterReleaseMs)
        editor.putBoolean("auto_perfil_dispositivo", autoPerfilDispositivo)
        editor.putInt("dinamica_mbc", dinamicaPorcentaje)
        editor.putInt("sub_21", sub21Porcentaje)
        editor.putInt("cruce_21_hz", cruce21Hz)
        editor.putBoolean("mbc_pro_activo", mbcProActivo)
        for (b in 0..2) {
            editor.putFloat("mbc_th_$b", mbcThresholds[b])
            editor.putFloat("mbc_ra_$b", mbcRatios[b])
            editor.putFloat("mbc_pg_$b", mbcPostGains[b])
        }
        for (i in ganancias.indices) {
            editor.putFloat("banda_$i", ganancias[i])
        }
        editor.apply()
    }

    fun leerVolumenSistema(context: Context): Int {
        val manager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = manager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        volumenActualPorcentaje = ((curVol * 100f) / maxVol).roundToInt().coerceIn(0, 100)
        return volumenActualPorcentaje
    }

    fun actualizarVolumenSistema(context: Context) {
        leerVolumenSistema(context)
        if (autoLoudness && estaEncendido) {
            aplicarBandasAlMotor()
            aplicarGananciaYBalance()
        }
    }

    fun actualizarVolumenSistema(porcentaje: Int) {
        volumenActualPorcentaje = porcentaje.coerceIn(0, 100)
        if (autoLoudness && estaEncendido) {
            aplicarBandasAlMotor()
            aplicarGananciaYBalance()
        }
    }

    fun actualizarVolumenSistema(context: Context, porcentaje: Int) {
        appContext = context.applicationContext
        actualizarVolumenSistema(porcentaje)
    }

    fun aplicarAutoLoudness(activado: Boolean) {
        autoLoudness = activado
        appContext?.let { leerVolumenSistema(it) }
        if (estaEncendido) {
            aplicarBandasAlMotor()
            aplicarGananciaYBalance()
        }
        appContext?.let { guardarEstado(it) }
        notificarUi()
    }

    fun aplicarAutoLoudness(context: Context, activado: Boolean) {
        appContext = context.applicationContext
        aplicarAutoLoudness(activado)
    }

    fun calcularFactorLoudness(volumenPorcentaje: Int = volumenActualPorcentaje): Float {
        if (!autoLoudness || volumenPorcentaje >= 45) return 0f
        return ((45f - volumenPorcentaje) / 45f).coerceIn(0f, 1f)
    }

    private fun compensacionLoudnessBanda(indice: Int): Float {
        val factor = calcularFactorLoudness()
        if (factor <= 0f) return 0f
        val curva = floatArrayOf(5.0f, 3.5f, 1.5f, 0f, 0f, 0f, 0.5f, 1.5f, 2.5f, 3.0f)
        return curva[indice] * factor
    }

    private fun aplicarBandasAlMotor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                for (i in frecuencias.indices) {
                    val dbEfectivo = (ganancias[i] + compensacionLoudnessBanda(i)).coerceIn(-15f, 15f)
                    dspEngine?.setPreEqBandAllChannelsTo(
                        i,
                        DynamicsProcessing.EqBand(true, frecuencias[i], dbEfectivo)
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    fun aplicarTodoAlMotor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dspEngine != null) {
            try {
                aplicarBandasAlMotor()
                dspEngine?.setMbcAllChannelsTo(construirMbc())
                dspEngine?.setPostEqAllChannelsTo(construirPostEq21(sub21Porcentaje, cruce21Hz))
                dspEngine?.setLimiterAllChannelsTo(construirLimiter())
                aplicarGananciaYBalance()
                dspEngine?.setEnabled(estaEncendido && !bypassActivo)
            } catch (_: Exception) {
            }
        }
        RaptorAudioService.refrescarNotificacion()
        notificarUi()
    }

    fun detectarSalidaActiva(context: Context) {
        val loc = RaptorLocaleHelper.contextoLocalizado(context)
        val manager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val salidas = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val btDevice = salidas.firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
        val usbDevice = salidas.firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            device.type == AudioDeviceInfo.TYPE_USB_HEADSET)
        }
        val wiredDevice = salidas.firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        }
        when {
            btDevice != null -> {
                val nombre = btDevice.productName?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: "Bluetooth"
                salidaActualId = "BT:$nombre"
                salidaActualNombre = "BT · $nombre"
            }
            usbDevice != null -> {
                val nombre = usbDevice.productName?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: loc.getString(R.string.output_usb_generic)
                salidaActualId = "USB:$nombre"
                salidaActualNombre = "USB · $nombre"
            }
            wiredDevice != null -> {
                salidaActualId = "WIRED"
                salidaActualNombre = loc.getString(R.string.output_wired)
            }
            else -> {
                salidaActualId = "SPEAKER"
                salidaActualNombre = loc.getString(R.string.output_speaker)
            }
        }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_DEVICE_PROFILES, Context.MODE_PRIVATE)
        perfilAutoAplicado = prefs.contains(salidaActualId)
    }
    fun guardarPerfilParaSalidaActual(context: Context): String {
        detectarSalidaActiva(context)
        val serializado = listOf(
            ganancias.joinToString(","),
            dinamicaPorcentaje.toString(),
            sub21Porcentaje.toString(),
            cruce21Hz.toString()
        ).joinToString(";")

        context.applicationContext
            .getSharedPreferences(PREFS_DEVICE_PROFILES, Context.MODE_PRIVATE)
            .edit()
            .putString(salidaActualId, serializado)
            .apply()
        perfilAutoAplicado = true
        RaptorAudioService.refrescarNotificacion()
        return salidaActualNombre
    }

    fun obtenerPerfilesPorSalida(context: Context): List<Pair<String, String>> {
        val loc = RaptorLocaleHelper.contextoLocalizado(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_DEVICE_PROFILES, Context.MODE_PRIVATE)
        return prefs.all.keys.sorted().map { clave ->
            val nombreLegible = when {
                clave.startsWith("BT:") -> "BT · ${clave.removePrefix("BT:")}"
                clave.startsWith("USB:") -> "USB · ${clave.removePrefix("USB:")}"
                clave == "WIRED" -> loc.getString(R.string.output_wired)
                clave == "SPEAKER" -> loc.getString(R.string.output_speaker)
                else -> clave
            }
            clave to nombreLegible
        }
    }

    fun eliminarPerfilDeSalida(context: Context, clave: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_DEVICE_PROFILES, Context.MODE_PRIVATE)
            .edit()
            .remove(clave)
            .apply()
        if (clave == salidaActualId) {
            perfilAutoAplicado = false
        }
    }

    fun aplicarPerfilDeSalidaSiExiste(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_DEVICE_PROFILES, Context.MODE_PRIVATE)
        val datos = prefs.getString(salidaActualId, null)
        if (datos == null) {
            perfilAutoAplicado = false
            return false
        }
        return try {
            val separador = if (datos.contains(";")) ";" else "|"
            val partes = datos.split(separador)
            val bandas = partes[0].split(",").map { it.toFloat().coerceIn(-12f, 12f) }
            if (bandas.size != frecuencias.size) return false
            for (i in frecuencias.indices) {
                ganancias[i] = bandas[i]
            }
            dinamicaPorcentaje = (partes.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 100)
            sub21Porcentaje = (partes.getOrNull(2)?.toIntOrNull() ?: 0).coerceIn(0, 100)
            cruce21Hz = (partes.getOrNull(3)?.toIntOrNull() ?: 100).let {
                if (it in listOf(80, 100, 120)) it else 100
            }
            perfilAutoAplicado = true
            guardarEstado(context)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun iniciar(context: Context): Boolean {
        cargarEstado(context)
        if (autoPerfilDispositivo) {
            aplicarPerfilDeSalidaSiExiste(context)
        }
        estaEncendido = true
        bypassActivo = false
        fadeOutAttenuationDb = 0f
        ultimoError = null

        val manager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = manager
        if (!callbackRegistrado) {
            ignorarPrimerEvento = true
            manager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            callbackRegistrado = true
        }
        reiniciarMotores()
        notificarUi()
        return dspEngine != null
    }

    fun detener() {
        estaEncendido = false
        bypassActivo = false
        fadeOutAttenuationDb = 0f
        mainHandler.removeCallbacks(reconectarRunnable)
        if (callbackRegistrado) {
            try {
                audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
            } catch (_: Exception) {
            }
            callbackRegistrado = false
        }
        liberarMotores()
        notificarUi()
    }

    fun alternarBypass(): Boolean {
        if (!estaEncendido) return false
        bypassActivo = !bypassActivo
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dspEngine?.setEnabled(!bypassActivo)
            } catch (_: Exception) {
            }
        }
        RaptorAudioService.refrescarNotificacion()
        notificarUi()
        return bypassActivo
    }

    private fun notificarUi() {
        mainHandler.post {
            onEstadoActualizado?.invoke()
            appContext?.let { RaptorMediaWidget.actualizarTodos(it) }
        }
    }

    private fun programarReconexion() {
        mainHandler.removeCallbacks(reconectarRunnable)
        mainHandler.postDelayed(reconectarRunnable, 600)
    }
    private fun construirMbc(): DynamicsProcessing.Mbc {
        val corteGraves = if (sub21Porcentaje > 0) cruce21Hz * 1.35f else 250f
        if (mbcProActivo) {
            val mbc = DynamicsProcessing.Mbc(true, true, 3)
            val cortes = floatArrayOf(corteGraves, 3500f, 20000f)
            val attacks = floatArrayOf(15f, 8f, 3f)
            val releases = floatArrayOf(120f, 90f, 60f)
            for (b in 0..2) {
                val band = DynamicsProcessing.MbcBand(
                    true, cortes[b], attacks[b], releases[b],
                    mbcRatios[b], mbcThresholds[b], 6f, -90f, 1f, 0f, mbcPostGains[b]
                )
                mbc.setBand(b, band)
            }
            return mbc
        }

        val activo = dinamicaPorcentaje > 0
        val factor = dinamicaPorcentaje.coerceIn(0, 100) / 100f
        val mbc = DynamicsProcessing.Mbc(true, activo, 3)
        mbc.setBand(0, DynamicsProcessing.MbcBand(
            activo, corteGraves, 15f, 120f,
            1f + (2.5f * factor), -20f - (6f * factor), 6f, -90f, 1f, 0f, 2.5f * factor
        ))
        mbc.setBand(1, DynamicsProcessing.MbcBand(
            activo, 3500f, 8f, 90f,
            1f + (1.8f * factor), -22f - (4f * factor), 6f, -90f, 1f, 0f, 1.5f * factor
        ))
        mbc.setBand(2, DynamicsProcessing.MbcBand(
            activo, 20000f, 3f, 60f,
            1f + (2.2f * factor), -26f - (6f * factor), 6f, -90f, 1f, 0f, 3.5f * factor
        ))
        return mbc
    }

    private fun construirPostEq21(porcentaje: Int, cruceHz: Int): DynamicsProcessing.Eq {
        val activo = porcentaje > 0
        val factor = porcentaje.coerceIn(0, 100) / 100f
        val postEq = DynamicsProcessing.Eq(true, activo, 4)
        postEq.setBand(0, DynamicsProcessing.EqBand(activo, cruceHz * 0.8f, 6.0f * factor))
        postEq.setBand(1, DynamicsProcessing.EqBand(activo, cruceHz * 1.3f, 1.5f * factor))
        postEq.setBand(2, DynamicsProcessing.EqBand(activo, cruceHz * 2.8f, -2.5f * factor))
        postEq.setBand(3, DynamicsProcessing.EqBand(activo, 20000f, 0f))
        return postEq
    }

    private fun construirLimiter(): DynamicsProcessing.Limiter {
        return DynamicsProcessing.Limiter(
            true, true, 0, 1f, limiterReleaseMs, 10f, limiterThresholdDb, 0f
        )
    }

    fun obtenerGanancia21EnFrecuencia(freqHz: Float): Float {
        if (sub21Porcentaje <= 0) return 0f
        val factor = sub21Porcentaje.coerceIn(0, 100) / 100f
        return when {
            freqHz <= cruce21Hz * 0.8f -> 6.0f * factor
            freqHz <= cruce21Hz * 1.3f -> 1.5f * factor
            freqHz <= cruce21Hz * 2.8f -> -2.5f * factor
            else -> 0f
        }
    }

    private fun reiniciarMotores() {
        liberarMotores()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            ultimoError = "Requiere Android 9 o superior"
            return
        }
        try {
            val preEq = DynamicsProcessing.Eq(true, true, frecuencias.size)
            for (i in frecuencias.indices) {
                val dbEfectivo = (ganancias[i] + compensacionLoudnessBanda(i)).coerceIn(-15f, 15f)
                preEq.setBand(i, DynamicsProcessing.EqBand(true, frecuencias[i], dbEfectivo))
            }
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2, true, frecuencias.size, true, 3, true, 4, true
            )
                .setPreEqAllChannelsTo(preEq)
                .setMbcAllChannelsTo(construirMbc())
                .setPostEqAllChannelsTo(construirPostEq21(sub21Porcentaje, cruce21Hz))
                .setLimiterAllChannelsTo(construirLimiter())
                .build()

            dspEngine = DynamicsProcessing(0, 0, config).apply {
                setEnabled(estaEncendido && !bypassActivo)
            }
            aplicarGananciaYBalance()
        } catch (e: Exception) {
            ultimoError = "Error DSP: ${e.message}"
        }
    }

    private fun liberarMotores() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dspEngine?.release()
            } catch (_: Exception) {
            }
            dspEngine = null
        }
    }
    fun calcularPreamp(): Float {
        if (!autoPreamp) return preampManualDb
        var picoMaximo = 0f
        for (i in ganancias.indices) {
            val efectivo = ganancias[i] + compensacionLoudnessBanda(i)
            if (efectivo > picoMaximo) picoMaximo = efectivo
        }
        val margenSub21 = (sub21Porcentaje / 100f) * 3.0f
        return -(picoMaximo + margenSub21)
    }

    fun aplicarGananciaYBalance(): Float {
        val basePreamp = calcularPreamp()
        val atenuacionFade = abs(fadeOutAttenuationDb)
        val gainL = basePreamp - max(0f, balanceLrDb) - atenuacionFade
        val gainR = basePreamp - max(0f, -balanceLrDb) - atenuacionFade
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dspEngine?.setInputGainbyChannel(0, gainL)
                dspEngine?.setInputGainbyChannel(1, gainR)
            } catch (_: Exception) {
            }
        }
        return basePreamp
    }

    fun aplicarBanda(indice: Int, db: Float) {
        ganancias[indice] = db
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val dbEfectivo = (db + compensacionLoudnessBanda(indice)).coerceIn(-15f, 15f)
                dspEngine?.setPreEqBandAllChannelsTo(
                    indice,
                    DynamicsProcessing.EqBand(true, frecuencias[indice], dbEfectivo)
                )
            } catch (_: Exception) {
            }
        }
    }

    fun aplicarAutoPreamp(): Float = aplicarGananciaYBalance()

    fun aplicarDinamicaMbc(porcentaje: Int) {
        dinamicaPorcentaje = porcentaje.coerceIn(0, 100)
        aplicarMbcEnMotor()
    }

    fun aplicarMbcEnMotor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dspEngine?.setMbcAllChannelsTo(construirMbc())
            } catch (_: Exception) {
            }
        }
    }

    fun aplicarLimiterEnMotor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dspEngine?.setLimiterAllChannelsTo(construirLimiter())
            } catch (_: Exception) {
            }
        }
    }

    fun aplicarSub21(porcentaje: Int) {
        sub21Porcentaje = porcentaje.coerceIn(0, 100)
        aplicarAjustesPost21EnMotor()
    }

    fun aplicarCruce21(hz: Int) {
        cruce21Hz = if (hz in listOf(80, 100, 120)) hz else 100
        aplicarAjustesPost21EnMotor()
    }

    private fun aplicarAjustesPost21EnMotor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dspEngine?.setPostEqAllChannelsTo(construirPostEq21(sub21Porcentaje, cruce21Hz))
                dspEngine?.setMbcAllChannelsTo(construirMbc())
                aplicarGananciaYBalance()
            } catch (_: Exception) {
            }
        }
    }
}

class RaptorAudioService : Service() {

    companion object {
        private const val CANAL_ID = "raptor_dsp_channel"
        private const val NOTIF_ID = 1001
        private var instancia: RaptorAudioService? = null

        fun refrescarNotificacion() {
            instancia?.actualizarNotificacionActual()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instancia = this
        crearCanalNotificacion()
        val notificacion = construirNotificacion()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notificacion, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notificacion)
        }
        if (!RaptorEngine.estaEncendido) {
            RaptorEngine.iniciar(applicationContext)
        }
        actualizarNotificacionActual()
        RaptorMediaWidget.actualizarTodos(applicationContext)
        return START_STICKY
    }

    override fun onDestroy() {
        instancia = null
        RaptorEngine.detener()
        RaptorMediaWidget.actualizarTodos(applicationContext)
        super.onDestroy()
    }

    private fun actualizarNotificacionActual() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIF_ID, construirNotificacion())
    }

    private fun crearCanalNotificacion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val loc = RaptorLocaleHelper.contextoLocalizado(this)
            val canal = NotificationChannel(
                CANAL_ID, loc.getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW
            ).apply { description = loc.getString(R.string.notif_channel_desc) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        }
    }

    private fun construirNotificacion(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val loc = RaptorLocaleHelper.contextoLocalizado(this)
        val estado = if (RaptorEngine.bypassActivo) {
            loc.getString(R.string.notif_state_bypass)
        } else {
            loc.getString(R.string.notif_state_active)
        }
        val salida = when (RaptorEngine.salidaActualId) {
            "WIRED" -> loc.getString(R.string.output_wired)
            "SPEAKER" -> loc.getString(R.string.output_speaker)
            else -> RaptorEngine.salidaActualNombre
        }
        val texto = "$salida · $estado · 2.1 (${RaptorEngine.cruce21Hz} Hz)"
        return NotificationCompat.Builder(this, CANAL_ID)
            .setContentTitle("Raptor Spatial Audio")
            .setContentText(texto)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }
}

class RaptorTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        actualizarMosaico()
    }

    override fun onClick() {
        super.onClick()
        val servicioIntent = Intent(this, RaptorAudioService::class.java)
        if (RaptorEngine.estaEncendido) {
            RaptorEngine.detener()
            stopService(servicioIntent)
        } else {
            RaptorEngine.iniciar(applicationContext)
            ContextCompat.startForegroundService(this, servicioIntent)
        }
        RaptorMediaWidget.actualizarTodos(applicationContext)
        actualizarMosaico()
    }

    private fun actualizarMosaico() {
        val tile = qsTile ?: return
        tile.state = if (RaptorEngine.estaEncendido) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val loc = RaptorLocaleHelper.contextoLocalizado(applicationContext)
            tile.subtitle = when {
                !RaptorEngine.estaEncendido -> loc.getString(R.string.tile_off)
                RaptorEngine.bypassActivo -> loc.getString(R.string.tile_bypass)
                RaptorEngine.sub21Porcentaje > 0 -> "2.1 · ${RaptorEngine.cruce21Hz} Hz"
                else -> loc.getString(R.string.tile_active)
            }
        }
        tile.updateTile()
    }
}
