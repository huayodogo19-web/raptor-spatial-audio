package dev.raptor.spatialaudio

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class ModoGenerador {
    SENOIDAL,
    BARRIDO,
    RUIDO_ROSA
}

object RaptorAudioLab {

    @Volatile
    var generando = false
        private set

    @Volatile
    var modoActual = ModoGenerador.SENOIDAL

    @Volatile
    var frecuenciaHz = 100.0

    var onFrecuenciaLectura: ((String) -> Unit)? = null

    private var hiloAudio: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // Estado del Sleep Timer
    var timerActivo = false
        private set
    private var finTimerMs = 0L
    private var appContextTimer: Context? = null
    var onTimerTick: ((String) -> Unit)? = null

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!timerActivo) return
            val restanteMs = finTimerMs - System.currentTimeMillis()

            if (restanteMs <= 0L) {
                finalizarSleepTimer()
                return
            }

            // Últimos 30 segundos: fade-out suave directamente en el DSP
            if (restanteMs <= 30_000L) {
                val progresoFade = (1f - (restanteMs / 30_000f)).coerceIn(0f, 1f)
                RaptorEngine.fadeOutAttenuationDb = -36f * progresoFade
                RaptorEngine.aplicarGananciaYBalance()
            } else if (RaptorEngine.fadeOutAttenuationDb != 0f) {
                RaptorEngine.fadeOutAttenuationDb = 0f
                RaptorEngine.aplicarGananciaYBalance()
            }

            onTimerTick?.invoke(obtenerTextoBotonTimer())
            mainHandler.postDelayed(this, 500L)
        }
    }

    fun iniciarGenerador() {
        if (generando) return
        generando = true

        hiloAudio = Thread {
            val sampleRate = 48000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Exception) {
                generando = false
                return@Thread
            }

            val framesPorBloque = 1024
            val buffer = ShortArray(framesPorBloque * 2)
            var fase = 0.0
            var sweepPos = 0.0
            val minLog = ln(20.0)
            val maxLog = ln(20000.0)
            var ultimoReporteMs = 0L

            // Filtro de ruido rosa (Paul Kellet)
            var b0 = 0.0
            var b1 = 0.0
            var b2 = 0.0
            var b3 = 0.0
            var b4 = 0.0
            var b5 = 0.0
            var b6 = 0.0

            try {
                track.play()
                while (generando) {
                    val modo = modoActual
                    var freqBloque = frecuenciaHz

                    var idx = 0
                    for (n in 0 until framesPorBloque) {
                        val muestra = when (modo) {
                            ModoGenerador.SENOIDAL -> {
                                val f = frecuenciaHz.coerceIn(20.0, 20000.0)
                                freqBloque = f
                                val v = sin(fase) * 0.24
                                fase += (2.0 * PI * f) / sampleRate
                                if (fase > 2.0 * PI) fase -= 2.0 * PI
                                v
                            }
                            ModoGenerador.BARRIDO -> {
                                // Barrido logarítmico de 20 Hz a 20 kHz en 10 segundos
                                sweepPos += 1.0 / (sampleRate * 10.0)
                                if (sweepPos >= 1.0) sweepPos -= 1.0
                                val f = exp(minLog + sweepPos * (maxLog - minLog))
                                freqBloque = f
                                val v = sin(fase) * 0.22
                                fase += (2.0 * PI * f) / sampleRate
                                if (fase > 2.0 * PI) fase -= 2.0 * PI
                                v
                            }
                            ModoGenerador.RUIDO_ROSA -> {
                                val white = Random.nextDouble(-1.0, 1.0)
                                b0 = 0.99886 * b0 + white * 0.0555179
                                b1 = 0.99332 * b1 + white * 0.0750759
                                b2 = 0.96900 * b2 + white * 0.1538520
                                b3 = 0.86650 * b3 + white * 0.3104856
                                b4 = 0.55000 * b4 + white * 0.5329522
                                b5 = -0.7616 * b5 - white * 0.0168980
                                val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.045
                                b6 = white * 0.115926
                                pink.coerceIn(-0.4, 0.4)
                            }
                        }

                        val pcm = (muestra * Short.MAX_VALUE).roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            .toShort()
                        buffer[idx++] = pcm
                        buffer[idx++] = pcm
                    }

                    track.write(buffer, 0, buffer.size)

                    val ahora = System.currentTimeMillis()
                    if (ahora - ultimoReporteMs >= 100L) {
                        ultimoReporteMs = ahora
                        val texto = when (modo) {
                            ModoGenerador.RUIDO_ROSA -> "Ruido Rosa (-3 dB/oct)"
                            ModoGenerador.BARRIDO -> "Barrido: ${formatearHz(freqBloque)}"
                            ModoGenerador.SENOIDAL -> "Senoidal: ${formatearHz(freqBloque)}"
                        }
                        mainHandler.post { onFrecuenciaLectura?.invoke(texto) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.stop()
                    }
                    track.release()
                } catch (_: Exception) {
                }
                generando = false
            }
        }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun detenerGenerador() {
        generando = false
        hiloAudio = null
    }

    fun iniciarSleepTimer(context: Context, minutos: Int) {
        appContextTimer = context.applicationContext
        finTimerMs = System.currentTimeMillis() + (minutos * 60_000L)
        timerActivo = true
        RaptorEngine.fadeOutAttenuationDb = 0f
        RaptorEngine.aplicarGananciaYBalance()
        mainHandler.removeCallbacks(timerRunnable)
        mainHandler.post(timerRunnable)
    }

    fun cancelarSleepTimer() {
        timerActivo = false
        mainHandler.removeCallbacks(timerRunnable)
        RaptorEngine.fadeOutAttenuationDb = 0f
        RaptorEngine.aplicarGananciaYBalance()
        onTimerTick?.invoke(obtenerTextoBotonTimer())
    }

    private fun finalizarSleepTimer() {
        timerActivo = false
        mainHandler.removeCallbacks(timerRunnable)

        val ctx = appContextTimer
        if (RaptorMediaHub.estadoActual.reproduciendo) {
            RaptorMediaHub.playPause()
        } else if (ctx != null) {
            try {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
            } catch (_: Exception) {
            }
        }

        // Restaura el nivel del DSP tras pausar para la próxima vez que escuches música
        mainHandler.postDelayed({
            RaptorEngine.fadeOutAttenuationDb = 0f
            RaptorEngine.aplicarGananciaYBalance()
            onTimerTick?.invoke(obtenerTextoBotonTimer())
        }, 400L)
    }

    fun obtenerTextoBotonTimer(): String {
        if (!timerActivo) return "Sleep Timer"
        val segs = ((finTimerMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
        val min = segs / 60L
        val seg = segs % 60L
        return "Sleep %02d:%02d".format(min, seg)
    }

    fun formatearHz(hz: Double): String {
        return if (hz >= 1000.0) {
            "${"%.2f".format(hz / 1000.0)} kHz"
        } else {
            "${hz.roundToInt()} Hz"
        }
    }

    fun progressToHz(progress: Int): Double {
        val minLog = ln(20.0)
        val maxLog = ln(20000.0)
        return exp(minLog + (progress.coerceIn(0, 1000) / 1000.0) * (maxLog - minLog))
    }

    fun hzToProgress(hz: Double): Int {
        val minLog = ln(20.0)
        val maxLog = ln(20000.0)
        return (((ln(hz.coerceIn(20.0, 20000.0)) - minLog) / (maxLog - minLog)) * 1000.0)
            .roundToInt()
            .coerceIn(0, 1000)
    }

    fun mostrarDialogoLaboratorio(context: Context, colorAcento: Int, temaAmoled: Boolean) {
        val fondo = if (temaAmoled) Color.BLACK else Color.parseColor("#0D1117")
        val acentoList = ColorStateList.valueOf(colorAcento)
        val acentoSuave = Color.argb(55, Color.red(colorAcento), Color.green(colorAcento), Color.blue(colorAcento))

        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(fondo)
            setPadding(44, 34, 44, 24)
        }

        val tvLectura = TextView(context).apply {
            text = "Senoidal: ${formatearHz(frecuenciaHz)}"
            typeface = Typeface.MONOSPACE
            textSize = 16f
            setTextColor(colorAcento)
        }
        layout.addView(tvLectura)

        val tvNota = TextView(context).apply {
            text = "Pasa directo por tu EQ, Balance L/R y Motor 2.1 para calibrar a oído."
            textSize = 11f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 4, 0, 16)
        }
        layout.addView(tvNota)

        // Botones de modo
        val filaModos = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val btnSeno = Button(context).apply { text = "Senoidal"; textSize = 11f }
        val btnBarrido = Button(context).apply { text = "Barrido"; textSize = 11f }
        val btnRosa = Button(context).apply { text = "Ruido Rosa"; textSize = 11f }

        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        filaModos.addView(btnSeno, lp)
        filaModos.addView(btnBarrido, lp)
        filaModos.addView(btnRosa, lp)
        layout.addView(filaModos)

        val seekFreq = SeekBar(context).apply {
            max = 1000
            progress = hzToProgress(frecuenciaHz)
            progressTintList = acentoList
            thumbTintList = acentoList
            setPadding(0, 20, 0, 10)
        }
        layout.addView(seekFreq)

        // Atajos de frecuencias clave para calibrar 2.1 y voces
        val filaAtajos = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val atajos = listOf(50.0 to "50Hz", 80.0 to "80Hz", 100.0 to "100Hz", 120.0 to "120Hz", 1000.0 to "1kHz")
        for ((hz, label) in atajos) {
            val b = Button(context).apply {
                text = label
                textSize = 10f
                setPadding(4, 4, 4, 4)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
                setTextColor(Color.parseColor("#C9D1D9"))
                setOnClickListener {
                    modoActual = ModoGenerador.SENOIDAL
                    frecuenciaHz = hz
                    seekFreq.progress = hzToProgress(hz)
                    tvLectura.text = "Senoidal: ${formatearHz(hz)}"
                }
            }
            filaAtajos.addView(b, lp)
        }
        layout.addView(filaAtajos)

        val btnToggle = Button(context).apply {
            text = if (generando) "Detener señal" else "Emitir tono"
            textSize = 13f
            backgroundTintList = ColorStateList.valueOf(acentoSuave)
            setTextColor(colorAcento)
        }
        val lpToggle = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 }
        layout.addView(btnToggle, lpToggle)

        fun pintarModos() {
            val botones = listOf(
                btnSeno to ModoGenerador.SENOIDAL,
                btnBarrido to ModoGenerador.BARRIDO,
                btnRosa to ModoGenerador.RUIDO_ROSA
            )
            for ((b, m) in botones) {
                if (modoActual == m) {
                    b.backgroundTintList = ColorStateList.valueOf(acentoSuave)
                    b.setTextColor(colorAcento)
                } else {
                    b.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
                    b.setTextColor(Color.parseColor("#C9D1D9"))
                }
            }
            seekFreq.isEnabled = modoActual == ModoGenerador.SENOIDAL
            seekFreq.alpha = if (seekFreq.isEnabled) 1f else 0.35f
        }

        btnSeno.setOnClickListener {
            modoActual = ModoGenerador.SENOIDAL
            tvLectura.text = "Senoidal: ${formatearHz(frecuenciaHz)}"
            pintarModos()
        }
        btnBarrido.setOnClickListener {
            modoActual = ModoGenerador.BARRIDO
            tvLectura.text = "Barrido logarítmico (20 Hz – 20 kHz)"
            pintarModos()
        }
        btnRosa.setOnClickListener {
            modoActual = ModoGenerador.RUIDO_ROSA
            tvLectura.text = "Ruido Rosa (-3 dB/oct)"
            pintarModos()
        }

        seekFreq.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    frecuenciaHz = progressToHz(progress)
                    tvLectura.text = "Senoidal: ${formatearHz(frecuenciaHz)}"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnToggle.setOnClickListener {
            if (generando) {
                detenerGenerador()
                btnToggle.text = "Emitir tono"
            } else {
                iniciarGenerador()
                btnToggle.text = "Detener señal"
            }
        }

        pintarModos()
        onFrecuenciaLectura = { texto -> tvLectura.text = texto }

        AlertDialog.Builder(context)
            .setTitle("Laboratorio de Calibración DSP")
            .setView(layout)
            .setPositiveButton("Cerrar", null)
            .setOnDismissListener {
                onFrecuenciaLectura = null
                detenerGenerador()
            }
            .show()
    }

    fun mostrarDialogoSleepTimer(context: Context) {
        val opciones = arrayOf(
            "1 min (Prueba rápida con fade-out)",
            "15 minutos",
            "30 minutos",
            "45 minutos",
            "60 minutos"
        )
        val minutos = intArrayOf(1, 15, 30, 45, 60)

        val builder = AlertDialog.Builder(context)
            .setTitle("Sleep Timer con Fade-Out DSP")
            .setItems(opciones) { _, which ->
                val mins = minutos[which]
                iniciarSleepTimer(context, mins)
                Toast.makeText(
                    context,
                    "Temporizador de $mins min activo (fade-out en los últimos 30 s)",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("Cerrar", null)

        if (timerActivo) {
            builder.setNeutralButton("Cancelar actual") { _, _ ->
                cancelarSleepTimer()
                Toast.makeText(context, "Sleep Timer cancelado", Toast.LENGTH_SHORT).show()
            }
        }

        builder.show()
    }
}