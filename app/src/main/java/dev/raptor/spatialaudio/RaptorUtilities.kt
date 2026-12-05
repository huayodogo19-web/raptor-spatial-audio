package dev.raptor.spatialaudio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.content.ContextCompat
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class RaptorBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val prefs = context.applicationContext.getSharedPreferences("raptor_dsp_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("auto_arranque", false)) return

        try {
            RaptorEngine.iniciar(context.applicationContext)
            val svcIntent = Intent(context.applicationContext, RaptorAudioService::class.java)
            ContextCompat.startForegroundService(context.applicationContext, svcIntent)
        } catch (_: Exception) {
            // En Android 14+ si el sistema restringe el arranque en segundo plano, evita cierre
        }
    }
}

data class DockAppInfo(
    val paquete: String,
    val nombre: String,
    val icono: Drawable?
)

object RaptorAppDock {

    private val paquetesPrioritarios = listOf(
        "com.aspiro.tidal",
        "com.spotify.music",
        "com.google.android.apps.youtube.music",
        "com.google.android.youtube",
        "com.apple.android.music",
        "deezer.android.app",
        "com.amazon.mp3",
        "com.soundcloud.android",
        "org.videolan.vlc",
        "com.maxmpz.audioplayer",
        "com.bandlab.bandlab"
    )

    fun obtenerAppsAudio(context: Context): List<DockAppInfo> {
        val pm = context.packageManager
        val encontradas = LinkedHashMap<String, DockAppInfo>()

        fun intentarAgregar(pkg: String) {
            if (pkg == context.packageName || encontradas.containsKey(pkg)) return
            val launchIntent = pm.getLaunchIntentForPackage(pkg) ?: return
            if (launchIntent.component == null) return
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                val nombre = pm.getApplicationLabel(info).toString()
                val icono = pm.getApplicationIcon(info)
                encontradas[pkg] = DockAppInfo(pkg, nombre, icono)
            } catch (_: Exception) {
            }
        }

        for (pkg in paquetesPrioritarios) {
            intentarAgregar(pkg)
        }

        val musicIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
        val resoluciones = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(musicIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(musicIntent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        for (res in resoluciones) {
            val pkg = res.activityInfo?.packageName ?: continue
            intentarAgregar(pkg)
        }

        return encontradas.values.toList()
    }
}

data class AutoEqResult(
    val bandas: FloatArray,
    val formato: String,
    val elementosLeidos: Int
)

object RaptorAutoEqParser {

    private data class BiquadFilter(
        val tipo: String,
        val fc: Double,
        val gainDb: Double,
        val q: Double
    )

    fun parsear(texto: String): AutoEqResult? {
        val limpio = texto.trim()
        if (limpio.isEmpty()) return null

        // 1. Formato GraphicEQ: 25 3.2; 40 2.1; ...
        if (limpio.contains("GraphicEQ:", ignoreCase = true)) {
            val cuerpo = limpio.substringAfter(":", "").replace("\n", " ")
            val puntos = mutableListOf<Pair<Double, Double>>()
            val partes = cuerpo.split(";")
            for (parte in partes) {
                val tokens = parte.trim().split(Regex("""\s+"""))
                if (tokens.size >= 2) {
                    val f = tokens[0].replace(",", ".").toDoubleOrNull()
                    val g = tokens[1].replace(",", ".").toDoubleOrNull()
                    if (f != null && g != null && f > 0.0) {
                        puntos.add(f to g)
                    }
                }
            }
            if (puntos.size >= 2) {
                puntos.sortBy { it.first }
                val bandas = FloatArray(RaptorEngine.frecuencias.size) { idx ->
                    interpolarLog(puntos, RaptorEngine.frecuencias[idx].toDouble())
                        .roundToInt()
                        .coerceIn(-12, 12)
                        .toFloat()
                }
                return AutoEqResult(bandas, "GraphicEQ", puntos.size)
            }
        }

        // 2. Formato ParametricEQ (Equalizer APO / AutoEQ):
        // Filter 1: ON PK Fc 105 Hz Gain 3.4 dB Q 0.70
        val regexFiltro = Regex(
            """Filter\s+\d+:\s+ON\s+(PK|LSC|HSC|LS|HS)\s+Fc\s+([\d.,]+)\s*Hz\s+Gain\s+([+-]?[\d.,]+)\s*dB(?:\s+Q\s+([\d.,]+))?""",
            RegexOption.IGNORE_CASE
        )

        val filtros = mutableListOf<BiquadFilter>()
        for (match in regexFiltro.findAll(limpio)) {
            val tipo = match.groupValues[1].uppercase()
            val fc = match.groupValues[2].replace(",", ".").toDoubleOrNull() ?: continue
            val gain = match.groupValues[3].replace(",", ".").toDoubleOrNull() ?: continue
            val q = match.groupValues[4].replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.1) ?: 0.707
            if (fc in 10.0..22000.0) {
                filtros.add(BiquadFilter(tipo, fc, gain, q))
            }
        }

        if (filtros.isNotEmpty()) {
            val bandas = FloatArray(RaptorEngine.frecuencias.size) { idx ->
                val freq = RaptorEngine.frecuencias[idx].toDouble()
                var sumaDb = 0.0
                for (f in filtros) {
                    sumaDb += evaluarRespuestaDb(f, freq, 48000.0)
                }
                sumaDb.roundToInt().coerceIn(-12, 12).toFloat()
            }
            return AutoEqResult(bandas, "ParametricEQ", filtros.size)
        }

        return null
    }

    private fun interpolarLog(puntos: List<Pair<Double, Double>>, freq: Double): Double {
        if (freq <= puntos.first().first) return puntos.first().second
        if (freq >= puntos.last().first) return puntos.last().second

        val logF = ln(freq)
        for (i in 0 until puntos.size - 1) {
            val (f1, g1) = puntos[i]
            val (f2, g2) = puntos[i + 1]
            if (freq in f1..f2) {
                val denom = ln(f2) - ln(f1)
                if (denom <= 0.0) return g1
                val t = (logF - ln(f1)) / denom
                return g1 + t * (g2 - g1)
            }
        }
        return 0.0
    }

    private fun evaluarRespuestaDb(filtro: BiquadFilter, freq: Double, fs: Double): Double {
        val a = 10.0.pow(filtro.gainDb / 40.0)
        val w0 = 2.0 * PI * filtro.fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * filtro.q)

        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double

        when (filtro.tipo) {
            "LSC", "LS" -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            "HSC", "HS" -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            else -> {
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / a
            }
        }

        val w = 2.0 * PI * freq / fs
        val cos1 = cos(w)
        val sin1 = sin(w)
        val cos2 = cos(2.0 * w)
        val sin2 = sin(2.0 * w)

        val numRe = b0 + b1 * cos1 + b2 * cos2
        val numIm = -b1 * sin1 - b2 * sin2
        val denRe = a0 + a1 * cos1 + a2 * cos2
        val denIm = -a1 * sin1 - a2 * sin2

        val numMag2 = (numRe * numRe) + (numIm * numIm)
        val denMag2 = (denRe * denRe) + (denIm * denIm)
        if (denMag2 <= 0.0 || numMag2 <= 0.0) return 0.0

        return 10.0 * log10(numMag2 / denMag2)
    }
}

object RaptorBackupManager {

    private val archivosPrefs = listOf(
        "raptor_dsp_prefs",
        "raptor_custom_presets",
        "raptor_device_profiles",
        "raptor_app_profiles",
        "raptor_media_cfg",
        "raptor_ui_prefs"
    )

    fun exportarJson(context: Context): String {
        val raiz = JSONObject()
        raiz.put("app", "Raptor Spatial Audio")
        raiz.put("version", 1)

        val bloques = JSONObject()
        for (nombrePref in archivosPrefs) {
            val prefs = context.applicationContext.getSharedPreferences(nombrePref, Context.MODE_PRIVATE)
            val mapaJson = JSONObject()
            for ((clave, valor) in prefs.all) {
                val entrada = JSONObject()
                when (valor) {
                    is Boolean -> {
                        entrada.put("t", "B")
                        entrada.put("v", valor)
                    }
                    is Int -> {
                        entrada.put("t", "I")
                        entrada.put("v", valor)
                    }
                    is Float -> {
                        entrada.put("t", "F")
                        entrada.put("v", valor.toDouble())
                    }
                    is Long -> {
                        entrada.put("t", "L")
                        entrada.put("v", valor)
                    }
                    is String -> {
                        entrada.put("t", "S")
                        entrada.put("v", valor)
                    }
                    else -> continue
                }
                mapaJson.put(clave, entrada)
            }
            bloques.put(nombrePref, mapaJson)
        }

        raiz.put("prefs", bloques)
        return raiz.toString(2)
    }

    fun importarJson(context: Context, jsonTexto: String): Boolean {
        return try {
            val raiz = JSONObject(jsonTexto)
            val bloques = raiz.getJSONObject("prefs")

            for (nombrePref in archivosPrefs) {
                if (!bloques.has(nombrePref)) continue
                val mapaJson = bloques.getJSONObject(nombrePref)
                val editor = context.applicationContext
                    .getSharedPreferences(nombrePref, Context.MODE_PRIVATE)
                    .edit()
                editor.clear()

                val claves = mapaJson.keys()
                while (claves.hasNext()) {
                    val clave = claves.next()
                    val entrada = mapaJson.getJSONObject(clave)
                    when (entrada.getString("t")) {
                        "B" -> editor.putBoolean(clave, entrada.getBoolean("v"))
                        "I" -> editor.putInt(clave, entrada.getInt("v"))
                        "F" -> editor.putFloat(clave, entrada.getDouble("v").toFloat())
                        "L" -> editor.putLong(clave, entrada.getLong("v"))
                        "S" -> editor.putString(clave, entrada.getString("v"))
                    }
                }
                editor.apply()
            }

            RaptorEngine.cargarEstado(context, forzarRecarga = true)
            if (RaptorEngine.estaEncendido) {
                RaptorEngine.aplicarTodoAlMotor()
            }
            RaptorMediaHub.cargarPreferencias(context)
            RaptorMediaHub.refrescar(context)
            RaptorAudioService.refrescarNotificacion()
            true
        } catch (_: Exception) {
            false
        }
    }
}