package dev.raptor.spatialaudio

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import dev.raptor.spatialaudio.databinding.ActivityMainBinding
import kotlin.math.ln
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    companion object {
        private const val CUSTOM_PRESETS_PREFS = "raptor_custom_presets"
        private const val UI_PREFS = "raptor_ui_prefs"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var eqCurveView: EqCurveView
    private lateinit var verticalFadersView: VerticalFadersView
    private lateinit var audioManager: AudioManager
    private val eqSliders = mutableListOf<SeekBar>()
    private val eqLabels = mutableListOf<TextView>()

    private var actualizandoUi = false
    private var bandaMbcSeleccionada = 0

    // Estado de personalización visual
    private var panelUiVisible = false
    private var temaAmoled = false
    private var colorAcentoHex = "#00E676"
    private var modoFadersVerticales = false
    private var verCardMediaHub = true
    private var verCardSalida = true
    private var verCardPresets = true
    private var verCardDinamica = true

    private val exportarJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = RaptorBackupManager.exportarJson(applicationContext)
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, getString(R.string.toast_backup_exported), Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.toast_backup_save_error), Toast.LENGTH_SHORT).show()
        }
    }

    private val importarJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val contenido = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@registerForActivityResult
            if (RaptorBackupManager.importarJson(applicationContext, contenido)) {
                cargarPreferenciasUi()
                aplicarTemaVisual()
                sincronizarInterfazConMotor()
                actualizarUiMediaHub(RaptorMediaHub.estadoActual)
                Toast.makeText(this, getString(R.string.toast_backup_restored), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, getString(R.string.toast_backup_invalid), Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.toast_backup_read_error), Toast.LENGTH_SHORT).show()
        }
    }

    private val importarAutoEqLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val texto = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@registerForActivityResult
            aplicarTextoAutoEq(texto)
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.toast_autoeq_open_error), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cambiandoIdiomaInicial = RaptorLocaleHelper.asegurarIdiomaInicial(this)

        supportActionBar?.hide()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        cargarPreferenciasUi()
        RaptorEngine.cargarEstado(applicationContext)
        RaptorMediaHub.iniciar(applicationContext)
        pedirPermisoNotificaciones()

        eqCurveView = EqCurveView(this).apply {
            onBandDragged = { indice, db -> actualizarBandaDesdeControlTactil(indice, db) }
            onDragFinished = { RaptorEngine.guardarEstado(applicationContext) }
        }
        binding.contenedorGrafica.addView(eqCurveView)

        verticalFadersView = VerticalFadersView(this).apply {
            onBandDragged = { indice, db -> actualizarBandaDesdeControlTactil(indice, db) }
            onDragFinished = { RaptorEngine.guardarEstado(applicationContext) }
        }
        binding.contenedorFaders.addView(verticalFadersView)

        crearSlidersEq()
        configurarListenersMediaHub()
        configurarListenersPersonalizacion()
        configurarListenersPro()
        aplicarTemaVisual()
        sincronizarInterfazConMotor()
        actualizarUiMediaHub(RaptorMediaHub.estadoActual)
        poblarDockApps()
        configurarNavegacionYMediaCompacto()
        configurarIdiomaYTutorial()

        binding.btnPersonalizar.setOnClickListener {
            seleccionarTab(if (tabActiva == 3) 0 else 3)
            aplicarTemaVisual()
        }

        binding.btnModoFaders.setOnClickListener {
            modoFadersVerticales = !modoFadersVerticales
            guardarPreferenciasUi()
            sincronizarInterfazConMotor()
        }

        binding.btnBypassAB.setOnClickListener {
            if (!RaptorEngine.estaEncendido) return@setOnClickListener
            RaptorEngine.alternarBypass()
            sincronizarInterfazConMotor()
            notificarCambioMosaico()
            RaptorMediaHub.refrescar(applicationContext)
        }

        binding.btnPowerHeader.setOnClickListener {
            alternarMotorDsp(!RaptorEngine.estaEncendido)
        }

        binding.switchMaster.setOnCheckedChangeListener { _, encendido ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            alternarMotorDsp(encendido)
        }

        binding.switchAutoPreamp.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener

            RaptorEngine.autoPreamp = activado
            RaptorEngine.aplicarAutoPreamp()
            RaptorEngine.guardarEstado(applicationContext)
            sincronizarInterfazConMotor()
        }

        binding.switchModoPro.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            RaptorEngine.modoPro = activado
            RaptorEngine.guardarEstado(applicationContext)
            sincronizarInterfazConMotor()
        }

        binding.switchAutoLoudness.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            RaptorEngine.aplicarAutoLoudness(applicationContext, activado)
            sincronizarInterfazConMotor()
        }

        binding.switchAutoArranque.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            RaptorEngine.autoArranque = activado
            RaptorEngine.guardarEstado(applicationContext)
        }

        binding.btnLabTonos.setOnClickListener {
            RaptorAudioLab.mostrarDialogoLaboratorio(
                this,
                Color.parseColor(colorAcentoHex),
                temaAmoled
            )
        }

        binding.btnSleepTimer.setOnClickListener {
            RaptorAudioLab.mostrarDialogoSleepTimer(this)
        }

        binding.switchAutoPerfil.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener

            RaptorEngine.autoPerfilDispositivo = activado
            RaptorEngine.guardarEstado(applicationContext)
            if (activado && RaptorEngine.aplicarPerfilDeSalidaSiExiste(applicationContext)) {
                if (RaptorEngine.estaEncendido) {
                    aplicarCurvaActualAlMotor()
                }
                sincronizarInterfazConMotor()
                Toast.makeText(
                    this,
                    "Perfil automático aplicado para ${RaptorEngine.salidaActualNombre}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.btnGuardarSalida.setOnClickListener {
            val salida = RaptorEngine.guardarPerfilParaSalidaActual(applicationContext)
            sincronizarInterfazConMotor()
            Toast.makeText(this, getString(R.string.toast_output_profile_saved, salida), Toast.LENGTH_SHORT).show()
        }

        binding.btnVerSalidas.setOnClickListener {
            mostrarDialogoSalidasGuardadas()
        }

        binding.seekEspacial.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvEspacial.text = getString(R.string.dynamics_mbc_fmt, progress)
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.aplicarDinamicaMbc(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.seekSub21.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvSub21.text = getString(R.string.sub21_fmt, progress)
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.aplicarSub21(progress)
                    binding.tvPreamp.text = getString(R.string.engine_preamp_fmt, RaptorEngine.calcularPreamp().toInt())
                    eqCurveView.invalidate()
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
                notificarCambioMosaico()
            }
        })

        binding.btnCruce80.setOnClickListener { seleccionarCruce21(80) }
        binding.btnCruce100.setOnClickListener { seleccionarCruce21(100) }
        binding.btnCruce120.setOnClickListener { seleccionarCruce21(120) }

        binding.btnPlano.setOnClickListener {
            aplicarPreset(floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), 0, 0, 100)
        }
        binding.btnMusica.setOnClickListener {
            aplicarPreset(floatArrayOf(4f, 3f, 1f, 0f, -1f, 0f, 2f, 3f, 4f, 3f), 45, 35, 100)
        }
        binding.btnJuego.setOnClickListener {
            aplicarPreset(floatArrayOf(2f, 1f, -2f, 0f, 2f, 4f, 5f, 4f, 2f, 1f), 75, 50, 80)
        }
        binding.btnPelicula.setOnClickListener {
            aplicarPreset(floatArrayOf(5f, 4f, 1f, 2f, 3f, 2f, 1f, 2f, 3f, 2f), 85, 75, 80)
        }

        binding.btnGuardarPreset.setOnClickListener {
            mostrarDialogoGuardarPreset()
        }

        binding.btnMisPresets.setOnClickListener {
            mostrarDialogoMisPresets()
        }

        binding.btnImportarAutoEq.setOnClickListener {
            mostrarDialogoAutoEq()
        }

        binding.btnRespaldoJson.setOnClickListener {
            mostrarDialogoRespaldoJson()
        }
    }

    private fun configurarListenersMediaHub() {
        binding.btnActivarPermisoMedia.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                Toast.makeText(
                    this,
                    "Activa 'Raptor Spatial Audio' y regresa a la app",
                    Toast.LENGTH_LONG
                ).show()
            } catch (_: Exception) {
                Toast.makeText(this, getString(R.string.toast_enable_notif_access), Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnRutaSenal.setOnClickListener {
            mostrarInspectorRutaSenal()
        }

        binding.btnCambiarApp.setOnClickListener {
            RaptorMediaHub.cambiarSiguienteReproductor()
        }

        binding.btnMediaPrev.setOnClickListener { RaptorMediaHub.anterior() }
        binding.btnMediaPlayPause.setOnClickListener { RaptorMediaHub.playPause() }
        binding.btnMediaNext.setOnClickListener { RaptorMediaHub.siguiente() }
        binding.btnAbrirApp.setOnClickListener {
            if (!RaptorMediaHub.abrirReproductorActual(this)) {
                Toast.makeText(this, getString(R.string.toast_no_active_player), Toast.LENGTH_SHORT).show()
            }
        }

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        binding.seekVolumenMedia.max = maxVol
        sincronizarVolumenMedia()

        binding.seekVolumenMedia.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = ((progress * 100f) / maxVol).roundToInt()
                binding.tvVolumenMedia.text = getString(R.string.media_volume_fmt, pct)
                if (fromUser && !actualizandoUi) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                    RaptorEngine.actualizarVolumenSistema(applicationContext)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.switchAutoPerfilApp.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            RaptorMediaHub.autoPerfilPorApp = activado
            RaptorMediaHub.guardarPreferencias(applicationContext)
        }

        binding.btnVincularApp.setOnClickListener {
            val nombreApp = RaptorMediaHub.guardarPerfilParaAppActual(applicationContext)
            if (nombreApp != null) {
                Toast.makeText(this, getString(R.string.toast_app_profile_linked, nombreApp), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, getString(R.string.toast_play_first_to_link), Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnVerAppsPerfil.setOnClickListener {
            mostrarDialogoAppsVinculadas()
        }
    }

    private fun sincronizarVolumenMedia() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val pct = ((curVol * 100f) / maxVol).roundToInt()
        binding.seekVolumenMedia.max = maxVol
        binding.seekVolumenMedia.progress = curVol
        binding.tvVolumenMedia.text = getString(R.string.media_volume_fmt, pct)
    }

    private fun actualizarUiMediaHub(state: MediaHubState) {
        val acento = Color.parseColor(colorAcentoHex)

        binding.btnRutaSenal.text = "${state.badgeCalidad} ▸"
        binding.switchAutoPerfilApp.isChecked = RaptorMediaHub.autoPerfilPorApp

        if (!state.permisoConcedido) {
            binding.btnActivarPermisoMedia.visibility = View.VISIBLE
            binding.contenedorMediaControles.visibility = View.GONE
            binding.btnCambiarApp.visibility = View.GONE
            return
        }

        binding.btnActivarPermisoMedia.visibility = View.GONE
        binding.contenedorMediaControles.visibility = View.VISIBLE

        if (state.totalSesiones > 1) {
            binding.btnCambiarApp.visibility = View.VISIBLE
            binding.btnCambiarApp.text = "${state.indiceSesion + 1}/${state.totalSesiones} ⇄"
        } else {
            binding.btnCambiarApp.visibility = View.GONE
        }

        binding.tvTrackTitulo.text = state.titulo
        binding.tvTrackArtista.text = if (state.album.isNotBlank()) {
            "${state.artista} · ${state.album}"
        } else {
            state.artista
        }

        val infoApp = if (state.haySesion) {
            val marcaPerfil = if (state.perfilAppVinculado) " · EQ Auto" else ""
            "${state.nombreApp}$marcaPerfil · ${state.resumenFlujo}"
        } else {
            state.resumenFlujo
        }
        binding.tvTrackAppYCalidad.text = infoApp
        binding.tvTrackAppYCalidad.setTextColor(if (state.perfilAppVinculado) acento else Color.parseColor("#8B949E"))

        if (state.caratula != null) {
            binding.ivCaratula.setImageBitmap(state.caratula)
        } else {
            binding.ivCaratula.setImageResource(R.drawable.rptor)
        }

        binding.btnMediaPlayPause.text = if (state.reproduciendo) "⏸" else "▶"

        val controlesHabilitados = state.haySesion
        val alphaCtrl = if (controlesHabilitados) 1.0f else 0.4f
        binding.btnMediaPrev.isEnabled = controlesHabilitados
        binding.btnMediaPrev.alpha = alphaCtrl
        binding.btnMediaPlayPause.isEnabled = controlesHabilitados
        binding.btnMediaPlayPause.alpha = alphaCtrl
        binding.btnMediaNext.isEnabled = controlesHabilitados
        binding.btnMediaNext.alpha = alphaCtrl
        binding.btnAbrirApp.isEnabled = controlesHabilitados
        binding.btnAbrirApp.alpha = alphaCtrl
        binding.btnVincularApp.isEnabled = controlesHabilitados
        binding.btnVincularApp.alpha = alphaCtrl
        binding.btnVincularApp.text = if (state.haySesion) {
            getString(R.string.media_link_app_fmt, state.nombreApp)
        } else {
            getString(R.string.media_link_app)
        }

        sincronizarVolumenMedia()
    }

    private fun mostrarInspectorRutaSenal() {
        val reporte = RaptorMediaHub.generarReporteRutaSenal(applicationContext)
        val texto = TextView(this).apply {
            text = reporte.detalleCompleto
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(Color.parseColor("#E6EDF3"))
            setBackgroundColor(if (temaAmoled) Color.BLACK else Color.parseColor("#0D1117"))
            setPadding(44, 36, 44, 36)
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_signal_path_title, reporte.badgeCorto))
            .setView(texto)
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun mostrarDialogoAppsVinculadas() {
        val apps = RaptorMediaHub.obtenerAppsConPerfil(applicationContext)
        if (apps.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_no_linked_apps), Toast.LENGTH_SHORT).show()
            return
        }

        val nombres = apps.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_linked_apps_title))
            .setItems(nombres) { _, which ->
                val (pkg, nombre) = apps[which]
                AlertDialog.Builder(this)
                    .setTitle(nombre)
                    .setMessage(getString(R.string.dialog_delete_app_profile_msg, nombre))
                    .setPositiveButton("Eliminar") { _, _ ->
                        RaptorMediaHub.eliminarPerfilDeApp(applicationContext, pkg)
                        Toast.makeText(this, getString(R.string.toast_app_profile_deleted, nombre), Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun cargarPreferenciasUi() {
        val prefs = getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
        temaAmoled = prefs.getBoolean("tema_amoled", false)
        colorAcentoHex = prefs.getString("color_acento", "#00E676") ?: "#00E676"
        modoFadersVerticales = prefs.getBoolean("modo_faders", false)
        verCardMediaHub = prefs.getBoolean("ver_media_hub", true)
        verCardSalida = prefs.getBoolean("ver_salida", true)
        verCardPresets = prefs.getBoolean("ver_presets", true)
        verCardDinamica = prefs.getBoolean("ver_dinamica", true)
    }

    private fun guardarPreferenciasUi() {
        getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("tema_amoled", temaAmoled)
            .putString("color_acento", colorAcentoHex)
            .putBoolean("modo_faders", modoFadersVerticales)
            .putBoolean("ver_media_hub", verCardMediaHub)
            .putBoolean("ver_salida", verCardSalida)
            .putBoolean("ver_presets", verCardPresets)
            .putBoolean("ver_dinamica", verCardDinamica)
            .apply()
    }

    private fun configurarListenersPersonalizacion() {
        binding.switchAmoled.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            temaAmoled = activado
            guardarPreferenciasUi()
            aplicarTemaVisual()
        }

        binding.btnAcentoVerde.setOnClickListener { cambiarAcento("#00E676") }
        binding.btnAcentoCian.setOnClickListener { cambiarAcento("#00E5FF") }
        binding.btnAcentoAmbar.setOnClickListener { cambiarAcento("#FFB300") }
        binding.btnAcentoRojo.setOnClickListener { cambiarAcento("#FF5252") }
        binding.btnAcentoVioleta.setOnClickListener { cambiarAcento("#B388FF") }

        binding.switchVerMediaHub.setOnCheckedChangeListener { _, visible ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            verCardMediaHub = visible
            guardarPreferenciasUi()
            aplicarVisibilidadTarjetas()
        }
        binding.switchVerSalida.setOnCheckedChangeListener { _, visible ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            verCardSalida = visible
            guardarPreferenciasUi()
            aplicarVisibilidadTarjetas()
        }
        binding.switchVerPresets.setOnCheckedChangeListener { _, visible ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            verCardPresets = visible
            guardarPreferenciasUi()
            aplicarVisibilidadTarjetas()
        }
        binding.switchVerDinamica.setOnCheckedChangeListener { _, visible ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            verCardDinamica = visible
            guardarPreferenciasUi()
            aplicarVisibilidadTarjetas()
        }
    }

    private fun cambiarAcento(hex: String) {
        colorAcentoHex = hex
        guardarPreferenciasUi()
        aplicarTemaVisual()
        sincronizarInterfazConMotor()
        actualizarUiMediaHub(RaptorMediaHub.estadoActual)
    }

    private var cambiandoIdiomaInicial = false
    private var tabActiva = 0

    private fun configurarIdiomaYTutorial() {
        actualizarBotonesIdioma(RaptorLocaleHelper.obtenerIdioma(this))
        binding.btnIdiomaEn.setOnClickListener {
            if (RaptorLocaleHelper.obtenerIdioma(this) != "en") {
                RaptorLocaleHelper.cambiarIdioma(this, "en")
            }
        }
        binding.btnIdiomaEs.setOnClickListener {
            if (RaptorLocaleHelper.obtenerIdioma(this) != "es") {
                RaptorLocaleHelper.cambiarIdioma(this, "es")
            }
        }
        binding.btnAbrirTutorial.setOnClickListener {
            RaptorTutorial.mostrar(this, Color.parseColor(colorAcentoHex), temaAmoled)
        }
        binding.btnAcercaKofi.setOnClickListener {
            try {
                startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://ko-fi.com/huaydog19")
                    )
                )
            } catch (_: Exception) {
                android.widget.Toast.makeText(this, "https://ko-fi.com/huaydog19", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnBuscarActualizaciones.text = getString(R.string.about_check_updates_fmt, BuildConfig.VERSION_NAME)
        binding.btnBuscarActualizaciones.setOnClickListener {
            val releasesUrl = "https://github.com/huayodogo19-web/raptor-spatial-audio/releases/latest"
            try {
                startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(releasesUrl)
                    )
                )
            } catch (_: Exception) {
                android.widget.Toast.makeText(this, releasesUrl, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnAcercaGithub.setOnClickListener {
            try {
                startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/huayodogo19-web/raptor-spatial-audio")
                    )
                )
            } catch (_: Exception) {
                android.widget.Toast.makeText(this, "https://github.com/huayodogo19-web/raptor-spatial-audio", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        if (!cambiandoIdiomaInicial && !RaptorTutorial.yaFueVisto(this)) {
            binding.rootContainer.post {
                if (!isFinishing && !isDestroyed) {
                    RaptorTutorial.mostrar(this, Color.parseColor(colorAcentoHex), temaAmoled)
                }
            }
        }
    }

    private fun actualizarBotonesIdioma(lang: String) {
        val acento = Color.parseColor(colorAcentoHex)
        val acentoFondo = Color.argb(52, Color.red(acento), Color.green(acento), Color.blue(acento))
        val grisBg = Color.parseColor("#21262D")
        val grisTxt = Color.parseColor("#C9D1D9")
        val esEn = (lang == "en")
        binding.btnIdiomaEn.backgroundTintList = ColorStateList.valueOf(if (esEn) acentoFondo else grisBg)
        binding.btnIdiomaEn.setTextColor(if (esEn) acento else grisTxt)
        binding.btnIdiomaEs.backgroundTintList = ColorStateList.valueOf(if (!esEn) acentoFondo else grisBg)
        binding.btnIdiomaEs.setTextColor(if (!esEn) acento else grisTxt)
    }
    private var mediaExpandido = false

    private fun configurarNavegacionYMediaCompacto() {
        binding.btnTabConsola.setOnClickListener { seleccionarTab(0) }
        binding.btnTabMotor.setOnClickListener { seleccionarTab(1) }
        binding.btnTabSalidas.setOnClickListener { seleccionarTab(2) }
        binding.btnTabAjustes.setOnClickListener { seleccionarTab(3) }

        val alternarMedia = View.OnClickListener {
            mediaExpandido = !mediaExpandido
            android.transition.TransitionManager.beginDelayedTransition(binding.cardMediaHub)
            binding.panelMediaExtra.visibility = if (mediaExpandido) View.VISIBLE else View.GONE
            binding.btnExpandirMedia.text = if (mediaExpandido) "▴" else "▾"
        }
        binding.btnExpandirMedia.setOnClickListener(alternarMedia)
        binding.rowMediaCompactaInfo.setOnClickListener(alternarMedia)
        seleccionarTab(0)
    }

    private fun seleccionarTab(indice: Int) {
        tabActiva = indice
        binding.tabConsola.visibility = if (indice == 0) View.VISIBLE else View.GONE
        binding.tabMotor.visibility = if (indice == 1) View.VISIBLE else View.GONE
        binding.tabSalidas.visibility = if (indice == 2) View.VISIBLE else View.GONE
        binding.tabAjustes.visibility = if (indice == 3) View.VISIBLE else View.GONE
        panelUiVisible = (indice == 3)
        binding.cardPersonalizacion.visibility = if (panelUiVisible) View.VISIBLE else View.GONE
        binding.scrollRoot.scrollTo(0, 0)
        actualizarEstiloTabs()
    }

    private fun actualizarEstiloTabs() {
        val acento = Color.parseColor(colorAcentoHex)
        val acentoFondo = Color.argb(52, Color.red(acento), Color.green(acento), Color.blue(acento))
        val inactivoTexto = Color.parseColor("#8B949E")
        val tabs = listOf(
            binding.btnTabConsola,
            binding.btnTabMotor,
            binding.btnTabSalidas,
            binding.btnTabAjustes
        )
        tabs.forEachIndexed { idx, btn ->
            val activo = idx == tabActiva
            btn.backgroundTintList = ColorStateList.valueOf(if (activo) acentoFondo else Color.TRANSPARENT)
            btn.setTextColor(if (activo) acento else inactivoTexto)
        }
        if (panelUiVisible) {
            binding.btnPersonalizar.backgroundTintList = ColorStateList.valueOf(acentoFondo)
            binding.btnPersonalizar.setTextColor(acento)
        } else {
            binding.btnPersonalizar.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
            binding.btnPersonalizar.setTextColor(Color.parseColor("#F0F6FC"))
        }
        actualizarBotonesIdioma(RaptorLocaleHelper.obtenerIdioma(this))
    }

    private fun alternarMotorDsp(encendido: Boolean) {
        val servicioIntent = Intent(this, RaptorAudioService::class.java)
        if (encendido) {
            RaptorEngine.iniciar(applicationContext)
            ContextCompat.startForegroundService(this, servicioIntent)
        } else {
            RaptorEngine.detener()
            stopService(servicioIntent)
        }
        sincronizarInterfazConMotor()
        notificarCambioMosaico()
        RaptorMediaHub.refrescar(applicationContext)
    }

    private fun aplicarVisibilidadTarjetas() {
        binding.cardMediaHub.visibility = if (verCardMediaHub) View.VISIBLE else View.GONE
        binding.cardSalida.visibility = if (verCardSalida) View.VISIBLE else View.GONE
        binding.cardPresets.visibility = if (verCardPresets) View.VISIBLE else View.GONE
        binding.cardDinamica.visibility = if (verCardDinamica) View.VISIBLE else View.GONE
    }

    private fun aplicarTemaVisual() {
        val acento = Color.parseColor(colorAcentoHex)
        val acentoList = ColorStateList.valueOf(acento)
        val acentoFondoSuave = Color.argb(52, Color.red(acento), Color.green(acento), Color.blue(acento))

        val fondoRoot = if (temaAmoled) Color.BLACK else Color.parseColor("#0D1117")
        val fondoCard = if (temaAmoled) Color.parseColor("#0B0D10") else Color.parseColor("#161B22")
        val fondoCardPro = if (temaAmoled) Color.parseColor("#11120E") else Color.parseColor("#1A1F27")
        val fondoGrafica = if (temaAmoled) Color.BLACK else Color.parseColor("#0D1117")

        binding.rootContainer.setBackgroundColor(fondoRoot)
        binding.headerBar.setBackgroundColor(fondoRoot)
        binding.scrollRoot.setBackgroundColor(fondoRoot)
        binding.bottomNavBar.setBackgroundColor(fondoCard)
        binding.cardPersonalizacion.setBackgroundColor(fondoCard)
        binding.cardMediaHub.setBackgroundColor(fondoCard)
        binding.cardMotor.setBackgroundColor(fondoCard)
        binding.cardModoPro.setBackgroundColor(fondoCardPro)
        binding.cardSalida.setBackgroundColor(fondoCard)
        binding.cardPresets.setBackgroundColor(fondoCard)
        binding.cardDinamica.setBackgroundColor(fondoCard)
        binding.cardEq.setBackgroundColor(fondoCard)

        binding.tvTitulo.setTextColor(acento)
        binding.tvHeaderPersonalizacion.setTextColor(acento)
        binding.tvHeaderMediaHub.setTextColor(acento)
        binding.tvHeaderPresets.setTextColor(acento)
        binding.tvHeaderEq.setTextColor(acento)
        binding.tvPreamp.setTextColor(acento)

        binding.btnRutaSenal.backgroundTintList = ColorStateList.valueOf(acentoFondoSuave)
        binding.btnRutaSenal.setTextColor(acento)
        binding.btnMediaPlayPause.backgroundTintList = ColorStateList.valueOf(acentoFondoSuave)
        binding.btnMediaPlayPause.setTextColor(acento)
        binding.seekVolumenMedia.progressTintList = acentoList
        binding.seekVolumenMedia.thumbTintList = acentoList

        binding.btnGuardarPreset.backgroundTintList = ColorStateList.valueOf(acentoFondoSuave)
        binding.btnGuardarPreset.setTextColor(acento)

        if (panelUiVisible) {
            binding.btnPersonalizar.backgroundTintList = ColorStateList.valueOf(acentoFondoSuave)
            binding.btnPersonalizar.setTextColor(acento)
        } else {
            binding.btnPersonalizar.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
            binding.btnPersonalizar.setTextColor(Color.parseColor("#F0F6FC"))
        }

        binding.seekEspacial.progressTintList = acentoList
        binding.seekEspacial.thumbTintList = acentoList

        for (slider in eqSliders) {
            slider.progressTintList = acentoList
            slider.thumbTintList = acentoList
        }

        eqCurveView.aplicarTema(acento, fondoGrafica)
        verticalFadersView.aplicarTema(acento, fondoGrafica)
        aplicarVisibilidadTarjetas()
        actualizarEstiloTabs()
    }

    private fun actualizarBandaDesdeControlTactil(indice: Int, db: Float) {
        if (!RaptorEngine.estaEncendido) return
        val clamped = db.coerceIn(-12f, 12f)
        RaptorEngine.aplicarBanda(indice, clamped)
        val preamp = RaptorEngine.aplicarAutoPreamp()
        binding.tvPreamp.text = getString(R.string.engine_preamp_fmt, preamp.toInt())

        val freq = RaptorEngine.frecuencias[indice]
        val nombreFreq = if (freq >= 1000f) "${(freq / 1000f).toInt()} kHz" else "${freq.toInt()} Hz"
        val signo = if (clamped > 0) "+" else ""

        actualizandoUi = true
        eqSliders[indice].progress = (clamped + 12).toInt()
        eqLabels[indice].text = "$nombreFreq: $signo${clamped.toInt()} dB"
        actualizandoUi = false

        eqCurveView.invalidate()
        verticalFadersView.invalidate()
    }

    private fun configurarListenersPro() {
        binding.seekPreampManual.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val db = (progress - 15).toFloat()
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.preampManualDb = db
                    RaptorEngine.aplicarGananciaYBalance()
                    binding.tvPreamp.text = getString(R.string.engine_preamp_fmt, RaptorEngine.calcularPreamp().toInt())
                    binding.tvPreampManual.text = getString(R.string.pro_preamp_manual_fmt, "${if (db > 0) "+" else ""}${db.toInt()}")
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.seekBalanceLR.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val db = (progress - 12) * 0.5f
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.balanceLrDb = db
                    RaptorEngine.aplicarGananciaYBalance()
                    binding.tvBalanceLR.text = formatearBalance(db)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.seekLimiterThresh.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val db = -6f + (progress * 0.5f)
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.limiterThresholdDb = db
                    RaptorEngine.aplicarLimiterEnMotor()
                    binding.tvLimiterThresh.text = getString(R.string.pro_limiter_thresh_fmt, String.format("%.1f", db))
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.seekLimiterRelease.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val ms = 10f + progress
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.limiterReleaseMs = ms
                    RaptorEngine.aplicarLimiterEnMotor()
                    binding.tvLimiterRelease.text = getString(R.string.pro_limiter_release_fmt, ms.toInt())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.switchMbcPro.setOnCheckedChangeListener { _, activado ->
            if (actualizandoUi) return@setOnCheckedChangeListener
            RaptorEngine.mbcProActivo = activado
            RaptorEngine.aplicarMbcEnMotor()
            RaptorEngine.guardarEstado(applicationContext)
            sincronizarInterfazConMotor()
        }

        binding.btnMbcGraves.setOnClickListener {
            bandaMbcSeleccionada = 0
            sincronizarInterfazConMotor()
        }
        binding.btnMbcMedios.setOnClickListener {
            bandaMbcSeleccionada = 1
            sincronizarInterfazConMotor()
        }
        binding.btnMbcAgudos.setOnClickListener {
            bandaMbcSeleccionada = 2
            sincronizarInterfazConMotor()
        }

        binding.seekMbcThresh.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val db = -40f + progress
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.mbcThresholds[bandaMbcSeleccionada] = db
                    RaptorEngine.aplicarMbcEnMotor()
                    binding.tvMbcThresh.text = "Threshold: ${db.toInt()} dB"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.seekMbcRatio.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val ratio = 1f + (progress * 0.5f)
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.mbcRatios[bandaMbcSeleccionada] = ratio
                    RaptorEngine.aplicarMbcEnMotor()
                    binding.tvMbcRatio.text = "Ratio: " + String.format("%.1f", ratio) + ":1"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })

        binding.seekMbcPostGain.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val db = progress * 0.5f
                if (fromUser && !actualizandoUi) {
                    RaptorEngine.mbcPostGains[bandaMbcSeleccionada] = db
                    RaptorEngine.aplicarMbcEnMotor()
                    binding.tvMbcPostGain.text = "Post-Gain: +" + String.format("%.1f", db) + " dB"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                RaptorEngine.guardarEstado(applicationContext)
            }
        })
    }

    private fun formatearBalance(db: Float): String = when {
        db == 0f -> getString(R.string.pro_balance_center)
        db < 0f -> getString(R.string.pro_balance_left_fmt, String.format("%.1f", -db))
        else -> getString(R.string.pro_balance_right_fmt, String.format("%.1f", db))
    }

    override fun onStart() {
        super.onStart()
        RaptorEngine.onEstadoActualizado = {
            sincronizarInterfazConMotor()
            RaptorMediaHub.refrescar(applicationContext)
        }
        RaptorMediaHub.onMediaUpdated = { state ->
            actualizarUiMediaHub(state)
        }
        RaptorAudioLab.onTimerTick = { texto ->
            binding.btnSleepTimer.text = texto
        }
    }

    override fun onStop() {
        super.onStop()
        RaptorEngine.onEstadoActualizado = null
        RaptorMediaHub.onMediaUpdated = null
        RaptorAudioLab.onTimerTick = null
    }

    override fun onResume() {
        super.onResume()
        RaptorEngine.detectarSalidaActiva(applicationContext)
        RaptorEngine.leerVolumenSistema(applicationContext)
        RaptorMediaHub.iniciar(applicationContext)
        sincronizarInterfazConMotor()
        actualizarUiMediaHub(RaptorMediaHub.estadoActual)
    }

    private fun seleccionarCruce21(hz: Int) {
        RaptorEngine.aplicarCruce21(hz)
        RaptorEngine.guardarEstado(applicationContext)
        RaptorAudioService.refrescarNotificacion()
        notificarCambioMosaico()
        sincronizarInterfazConMotor()
    }

    private fun aplicarCurvaActualAlMotor() {
        for (i in RaptorEngine.frecuencias.indices) {
            RaptorEngine.aplicarBanda(i, RaptorEngine.ganancias[i])
        }
        RaptorEngine.aplicarDinamicaMbc(RaptorEngine.dinamicaPorcentaje)
        RaptorEngine.aplicarCruce21(RaptorEngine.cruce21Hz)
        RaptorEngine.aplicarSub21(RaptorEngine.sub21Porcentaje)
        RaptorEngine.aplicarAutoPreamp()
    }

    private fun notificarCambioMosaico() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                TileService.requestListeningState(
                    this,
                    ComponentName(this, RaptorTileService::class.java)
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun pedirPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permiso = Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(this, permiso) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(permiso), 100)
            }
        }
    }

    private fun crearSlidersEq() {
        val acentoList = ColorStateList.valueOf(Color.parseColor(colorAcentoHex))

        for (i in RaptorEngine.frecuencias.indices) {
            val freq = RaptorEngine.frecuencias[i]
            val nombreFreq = if (freq >= 1000f) "${(freq / 1000f).toInt()} kHz" else "${freq.toInt()} Hz"
            val dbActual = RaptorEngine.ganancias[i]
            val signoInicial = if (dbActual > 0) "+" else ""

            val etiqueta = TextView(this).apply {
                text = "$nombreFreq: $signoInicial${dbActual.toInt()} dB"
                setTextColor(Color.parseColor("#C9D1D9"))
                textSize = 13f
                setPadding(0, 18, 0, 2)
            }

            val slider = SeekBar(this).apply {
                max = 24
                progress = (dbActual + 12).toInt()
                progressTintList = acentoList
                thumbTintList = acentoList
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        val db = (progress - 12).toFloat()
                        val signo = if (db > 0) "+" else ""
                        etiqueta.text = "$nombreFreq: $signo${db.toInt()} dB"

                        if (fromUser && !actualizandoUi) {
                            RaptorEngine.aplicarBanda(i, db)
                            val preamp = RaptorEngine.aplicarAutoPreamp()
                            binding.tvPreamp.text = getString(R.string.engine_preamp_fmt, preamp.toInt())
                            eqCurveView.invalidate()
                            verticalFadersView.invalidate()
                        }
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        RaptorEngine.guardarEstado(applicationContext)
                    }
                })
            }

            eqLabels.add(etiqueta)
            eqSliders.add(slider)
            binding.contenedorEq.addView(etiqueta)
            binding.contenedorEq.addView(slider)
        }
    }

    private fun aplicarPreset(
        valoresDb: FloatArray,
        dinamicaPorcentaje: Int,
        sub21Porcentaje: Int,
        cruce21Hz: Int
    ) {
        for (i in RaptorEngine.frecuencias.indices) {
            val db = valoresDb[i].coerceIn(-12f, 12f)
            RaptorEngine.aplicarBanda(i, db)
        }

        RaptorEngine.aplicarDinamicaMbc(dinamicaPorcentaje)
        RaptorEngine.aplicarCruce21(cruce21Hz)
        RaptorEngine.aplicarSub21(sub21Porcentaje)
        RaptorEngine.aplicarAutoPreamp()
        RaptorEngine.guardarEstado(applicationContext)
        RaptorAudioService.refrescarNotificacion()
        notificarCambioMosaico()
        sincronizarInterfazConMotor()
    }

    private fun mostrarDialogoSalidasGuardadas() {
        val salidas = RaptorEngine.obtenerPerfilesPorSalida(applicationContext)
        if (salidas.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_no_linked_outputs), Toast.LENGTH_SHORT).show()
            return
        }

        val nombres = salidas.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_linked_outputs_title))
            .setItems(nombres) { _, which ->
                val (clave, nombre) = salidas[which]
                AlertDialog.Builder(this)
                    .setTitle(nombre)
                    .setMessage(getString(R.string.dialog_delete_output_profile_msg))
                    .setPositiveButton("Eliminar") { _, _ ->
                        RaptorEngine.eliminarPerfilDeSalida(applicationContext, clave)
                        sincronizarInterfazConMotor()
                        Toast.makeText(this, getString(R.string.toast_output_profile_deleted, nombre), Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun mostrarDialogoGuardarPreset() {
        val input = EditText(this).apply {
            hint = "Ej. Bocinas 2.1, Audífonos BT, Bass..."
            setPadding(48, 32, 48, 32)
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_save_profile_title))
            .setMessage(getString(R.string.dialog_save_profile_msg, RaptorEngine.cruce21Hz))
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val nombre = input.text.toString().trim()
                if (nombre.isEmpty()) {
                    Toast.makeText(this, getString(R.string.toast_enter_profile_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val serializado = listOf(
                    RaptorEngine.ganancias.joinToString(","),
                    RaptorEngine.dinamicaPorcentaje.toString(),
                    RaptorEngine.sub21Porcentaje.toString(),
                    RaptorEngine.cruce21Hz.toString()
                ).joinToString(";")

                getSharedPreferences(CUSTOM_PRESETS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(nombre, serializado)
                    .apply()
                Toast.makeText(this, getString(R.string.toast_profile_saved, nombre), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun mostrarDialogoMisPresets() {
        val prefs = getSharedPreferences(CUSTOM_PRESETS_PREFS, Context.MODE_PRIVATE)
        val nombres = prefs.all.keys.sorted().toTypedArray()

        if (nombres.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_no_saved_profiles), Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_load_profile_title))
            .setItems(nombres) { _, which ->
                val nombre = nombres[which]
                val datos = prefs.getString(nombre, null) ?: return@setItems
                cargarPresetSerializado(nombre, datos)
            }
            .setNeutralButton("Borrar uno") { _, _ ->
                mostrarDialogoBorrarPreset(nombres)
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun mostrarDialogoBorrarPreset(nombres: Array<String>) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_delete_profile_title))
            .setItems(nombres) { _, which ->
                val nombre = nombres[which]
                getSharedPreferences(CUSTOM_PRESETS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .remove(nombre)
                    .apply()
                Toast.makeText(this, getString(R.string.toast_profile_deleted, nombre), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun cargarPresetSerializado(nombre: String, datos: String) {
        try {
            val separador = if (datos.contains(";")) ";" else "|"
            val partes = datos.split(separador)
            val bandas = partes[0].split(",").map { it.toFloat() }.toFloatArray()
            val mbc = partes.getOrNull(1)?.toIntOrNull() ?: 0
            val sub21 = partes.getOrNull(2)?.toIntOrNull() ?: 0
            val cruce = partes.getOrNull(3)?.toIntOrNull() ?: 100
            if (bandas.size == RaptorEngine.frecuencias.size) {
                aplicarPreset(bandas, mbc, sub21, cruce)
                Toast.makeText(this, getString(R.string.toast_profile_applied, nombre), Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.toast_profile_read_error), Toast.LENGTH_SHORT).show()
        }
    }

    private fun actualizarEstiloBoton(boton: Button, seleccionado: Boolean, habilitado: Boolean, colorBg: String, colorTxt: String) {
        boton.isEnabled = habilitado
        boton.alpha = if (habilitado) 1.0f else 0.4f
        if (seleccionado) {
            boton.backgroundTintList = ColorStateList.valueOf(Color.parseColor(colorBg))
            boton.setTextColor(Color.parseColor(colorTxt))
        } else {
            boton.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
            boton.setTextColor(Color.parseColor("#C9D1D9"))
        }
    }

    private fun sincronizarInterfazConMotor() {
        actualizandoUi = true
        val encendido = RaptorEngine.estaEncendido
        val alpha = if (encendido) 1.0f else 0.4f
        val acento = Color.parseColor(colorAcentoHex)

        binding.switchAmoled.isChecked = temaAmoled
        binding.switchVerMediaHub.isChecked = verCardMediaHub
        binding.switchVerSalida.isChecked = verCardSalida
        binding.switchVerPresets.isChecked = verCardPresets
        binding.switchVerDinamica.isChecked = verCardDinamica

        binding.btnModoFaders.text = if (modoFadersVerticales) getString(R.string.eq_mode_list) else getString(R.string.eq_mode_faders)
        binding.contenedorFaders.visibility = if (modoFadersVerticales) View.VISIBLE else View.GONE
        binding.contenedorEq.visibility = if (modoFadersVerticales) View.GONE else View.VISIBLE

        binding.switchMaster.isChecked = encendido
        val acentoPower = Color.parseColor(colorAcentoHex)
        val fondoPowerOn = Color.argb(52, Color.red(acentoPower), Color.green(acentoPower), Color.blue(acentoPower))
        if (encendido) {
            binding.btnPowerHeader.text = "ON"
            binding.btnPowerHeader.backgroundTintList = ColorStateList.valueOf(fondoPowerOn)
            binding.btnPowerHeader.setTextColor(acentoPower)
        } else {
            binding.btnPowerHeader.text = "OFF"
            binding.btnPowerHeader.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
            binding.btnPowerHeader.setTextColor(Color.parseColor("#8B949E"))
        }
        binding.switchAutoPreamp.isChecked = RaptorEngine.autoPreamp
        binding.switchAutoPreamp.isEnabled = encendido
        binding.switchModoPro.isChecked = RaptorEngine.modoPro
        binding.switchAutoPerfil.isChecked = RaptorEngine.autoPerfilDispositivo

        binding.switchAutoLoudness.isChecked = RaptorEngine.autoLoudness
        binding.switchAutoLoudness.isEnabled = encendido
        val factorLoud = (RaptorEngine.calcularFactorLoudness() * 100f).roundToInt()
        binding.tvAutoLoudnessInfo.text = when {
            !RaptorEngine.autoLoudness -> getString(R.string.engine_loudness_inactive)
            factorLoud > 0 -> getString(R.string.engine_loudness_active_fmt, factorLoud, RaptorEngine.volumenActualPorcentaje)
            else -> getString(R.string.engine_loudness_standby_fmt, RaptorEngine.volumenActualPorcentaje)
        }
        binding.switchAutoArranque.isChecked = RaptorEngine.autoArranque
        binding.btnSleepTimer.text = RaptorAudioLab.obtenerTextoBotonTimer()

        binding.btnBypassAB.isEnabled = encendido
        binding.btnBypassAB.alpha = alpha
        if (encendido && RaptorEngine.bypassActivo) {
            binding.btnBypassAB.text = "ORIG"
            binding.btnBypassAB.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#5C2B29"))
            binding.btnBypassAB.setTextColor(Color.parseColor("#FF8A80"))
        } else {
            binding.btnBypassAB.text = "A/B"
            binding.btnBypassAB.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
            binding.btnBypassAB.setTextColor(acento)
        }

        binding.cardModoPro.visibility = if (RaptorEngine.modoPro) View.VISIBLE else View.GONE
        val preampEditable = encendido && !RaptorEngine.autoPreamp
        binding.seekPreampManual.isEnabled = preampEditable
        binding.seekPreampManual.alpha = if (preampEditable) 1.0f else 0.4f
        binding.seekPreampManual.progress = (RaptorEngine.preampManualDb + 15f).toInt()
        binding.tvPreampManual.text = if (RaptorEngine.autoPreamp) {
            getString(R.string.pro_preamp_manual_locked)
        } else {
            val db = RaptorEngine.preampManualDb.toInt()
            getString(R.string.pro_preamp_manual_fmt, "${if (db > 0) "+" else ""}$db")
        }

        binding.seekBalanceLR.isEnabled = encendido
        binding.seekBalanceLR.alpha = alpha
        binding.seekBalanceLR.progress = ((RaptorEngine.balanceLrDb * 2f) + 12f).toInt()
        binding.tvBalanceLR.text = formatearBalance(RaptorEngine.balanceLrDb)

        binding.seekLimiterThresh.isEnabled = encendido
        binding.seekLimiterThresh.alpha = alpha
        binding.seekLimiterThresh.progress = ((RaptorEngine.limiterThresholdDb + 6f) * 2f).toInt()
        binding.tvLimiterThresh.text = getString(R.string.pro_limiter_thresh_fmt, String.format("%.1f", RaptorEngine.limiterThresholdDb))

        binding.seekLimiterRelease.isEnabled = encendido
        binding.seekLimiterRelease.alpha = alpha
        binding.seekLimiterRelease.progress = (RaptorEngine.limiterReleaseMs - 10f).toInt()
        binding.tvLimiterRelease.text = getString(R.string.pro_limiter_release_fmt, RaptorEngine.limiterReleaseMs.toInt())

        binding.switchMbcPro.isChecked = RaptorEngine.mbcProActivo
        binding.switchMbcPro.isEnabled = encendido
        val mbcProHabilitado = encendido && RaptorEngine.mbcProActivo
        val alphaMbcPro = if (mbcProHabilitado) 1.0f else 0.4f

        actualizarEstiloBoton(binding.btnMbcGraves, bandaMbcSeleccionada == 0, mbcProHabilitado, "#3A2E0F", "#FFB300")
        actualizarEstiloBoton(binding.btnMbcMedios, bandaMbcSeleccionada == 1, mbcProHabilitado, "#3A2E0F", "#FFB300")
        actualizarEstiloBoton(binding.btnMbcAgudos, bandaMbcSeleccionada == 2, mbcProHabilitado, "#3A2E0F", "#FFB300")

        val th = RaptorEngine.mbcThresholds[bandaMbcSeleccionada]
        val ra = RaptorEngine.mbcRatios[bandaMbcSeleccionada]
        val pg = RaptorEngine.mbcPostGains[bandaMbcSeleccionada]

        binding.seekMbcThresh.isEnabled = mbcProHabilitado
        binding.seekMbcThresh.alpha = alphaMbcPro
        binding.seekMbcThresh.progress = (th + 40f).toInt()
        binding.tvMbcThresh.text = "Threshold: ${th.toInt()} dB"

        binding.seekMbcRatio.isEnabled = mbcProHabilitado
        binding.seekMbcRatio.alpha = alphaMbcPro
        binding.seekMbcRatio.progress = ((ra - 1f) * 2f).toInt()
        binding.tvMbcRatio.text = "Ratio: " + String.format("%.1f", ra) + ":1"

        binding.seekMbcPostGain.isEnabled = mbcProHabilitado
        binding.seekMbcPostGain.alpha = alphaMbcPro
        binding.seekMbcPostGain.progress = (pg * 2f).toInt()
        binding.tvMbcPostGain.text = "Post-Gain: +" + String.format("%.1f", pg) + " dB"

        binding.tvSalidaActiva.text = getString(R.string.output_active_fmt, RaptorEngine.salidaActualNombre)
        if (RaptorEngine.perfilAutoAplicado) {
            binding.tvPerfilAuto.text = getString(R.string.output_profile_linked)
            binding.tvPerfilAuto.setTextColor(acento)
        } else {
            binding.tvPerfilAuto.text = getString(R.string.output_no_profile)
            binding.tvPerfilAuto.setTextColor(Color.parseColor("#8B949E"))
        }

        binding.btnPlano.isEnabled = encendido
        binding.btnMusica.isEnabled = encendido
        binding.btnJuego.isEnabled = encendido
        binding.btnPelicula.isEnabled = encendido
        binding.btnGuardarPreset.isEnabled = encendido
        binding.btnMisPresets.isEnabled = encendido
        binding.btnImportarAutoEq.isEnabled = encendido

        val mbcSimpleHabilitado = encendido && !RaptorEngine.mbcProActivo
        binding.seekEspacial.progress = RaptorEngine.dinamicaPorcentaje
        binding.seekEspacial.isEnabled = mbcSimpleHabilitado
        binding.seekEspacial.alpha = if (mbcSimpleHabilitado) 1.0f else 0.4f
        binding.tvEspacial.text = if (RaptorEngine.mbcProActivo) {
            getString(R.string.dynamics_mbc_pro_controlled)
        } else {
            getString(R.string.dynamics_mbc_fmt, RaptorEngine.dinamicaPorcentaje)
        }

        binding.seekSub21.progress = RaptorEngine.sub21Porcentaje
        binding.seekSub21.isEnabled = encendido
        binding.seekSub21.alpha = alpha
        binding.tvSub21.text = getString(R.string.sub21_fmt, RaptorEngine.sub21Porcentaje)

        val cruce = RaptorEngine.cruce21Hz
        val lfe = (cruce * 0.8f).toInt()
        val enlace = (cruce * 1.3f).toInt()
        val limpieza = (cruce * 2.8f).toInt()
        binding.tvSub21Info.text = getString(R.string.sub21_crossover_fmt, cruce, lfe, enlace, limpieza)

        actualizarEstiloBoton(binding.btnCruce80, cruce == 80, encendido, "#0D3B5E", "#00B0FF")
        actualizarEstiloBoton(binding.btnCruce100, cruce == 100, encendido, "#0D3B5E", "#00B0FF")
        actualizarEstiloBoton(binding.btnCruce120, cruce == 120, encendido, "#0D3B5E", "#00B0FF")

        binding.tvPreamp.text = getString(R.string.engine_preamp_fmt, RaptorEngine.calcularPreamp().toInt())

        for (i in eqSliders.indices) {
            val db = RaptorEngine.ganancias[i]
            val freq = RaptorEngine.frecuencias[i]
            val nombreFreq = if (freq >= 1000f) "${(freq / 1000f).toInt()} kHz" else "${freq.toInt()} Hz"
            val signo = if (db > 0) "+" else ""
            eqSliders[i].progress = (db + 12).toInt()
            eqSliders[i].isEnabled = encendido
            eqSliders[i].alpha = alpha
            eqLabels[i].text = "$nombreFreq: $signo${db.toInt()} dB"
        }

        eqCurveView.isEnabled = encendido
        eqCurveView.alpha = alpha
        eqCurveView.invalidate()

        verticalFadersView.isEnabled = encendido
        verticalFadersView.alpha = alpha
        verticalFadersView.invalidate()

        if (RaptorEngine.ultimoError != null) {
            binding.tvEstado.text = RaptorEngine.ultimoError
            binding.tvEstado.setTextColor(Color.parseColor("#FF5252"))
        } else if (encendido && RaptorEngine.bypassActivo) {
            binding.tvEstado.text = getString(R.string.status_engine_bypass)
            binding.tvEstado.setTextColor(Color.parseColor("#FF8A80"))
        } else if (encendido) {
            binding.tvEstado.text = getString(R.string.status_engine_active)
            binding.tvEstado.setTextColor(acento)
        } else {
            binding.tvEstado.text = getString(R.string.status_engine_off)
            binding.tvEstado.setTextColor(Color.parseColor("#8B949E"))
        }

        actualizandoUi = false
    }

    private fun poblarDockApps() {
        val contenedor = binding.contenedorDockApps
        contenedor.removeAllViews()
        val apps = RaptorAppDock.obtenerAppsAudio(this)

        if (apps.isEmpty()) {
            val aviso = TextView(this).apply {
                text = "No se detectaron reproductores de música"
                setTextColor(Color.parseColor("#8B949E"))
                textSize = 11f
            }
            contenedor.addView(aviso)
            return
        }

        for (app in apps) {
            val btn = Button(this).apply {
                text = app.nombre
                isAllCaps = false
                textSize = 11f
                setTextColor(Color.parseColor("#F0F6FC"))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
                setPadding(24, 8, 24, 8)
                minWidth = 0
                minimumWidth = 0
                setOnClickListener {
                    val launch = packageManager.getLaunchIntentForPackage(app.paquete)
                    if (launch != null) {
                        startActivity(launch)
                    }
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 12
            }
            contenedor.addView(btn, params)
        }
    }

    private fun mostrarDialogoAutoEq() {
        val opciones = arrayOf(
            "Abrir archivo AutoEQ (.txt)",
            "Pegar texto GraphicEQ / ParametricEQ"
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_import_autoeq_title))
            .setItems(opciones) { _, which ->
                if (which == 0) {
                    importarAutoEqLauncher.launch(arrayOf("text/plain", "*/*"))
                } else {
                    mostrarDialogoPegarAutoEq()
                }
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun mostrarDialogoPegarAutoEq() {
        val input = EditText(this).apply {
            hint = "Pega aquí GraphicEQ: ... o Filter 1: ON PK Fc ..."
            minLines = 5
            maxLines = 8
            setPadding(40, 28, 40, 28)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_paste_autoeq_title))
            .setView(input)
            .setPositiveButton("Aplicar al EQ") { _, _ ->
                aplicarTextoAutoEq(input.text.toString())
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun aplicarTextoAutoEq(texto: String) {
        val resultado = RaptorAutoEqParser.parsear(texto)
        if (resultado == null) {
            Toast.makeText(
                this,
                "No se detectó formato GraphicEQ ni ParametricEQ válido",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        aplicarPreset(
            resultado.bandas,
            RaptorEngine.dinamicaPorcentaje,
            RaptorEngine.sub21Porcentaje,
            RaptorEngine.cruce21Hz
        )
        Toast.makeText(
            this,
            "AutoEQ (${resultado.formato}, ${resultado.elementosLeidos} puntos) aplicado",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun mostrarDialogoRespaldoJson() {
        val opciones = arrayOf(
            "Exportar todo a archivo .json",
            "Restaurar desde archivo .json"
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_backup_title))
            .setItems(opciones) { _, which ->
                if (which == 0) {
                    exportarJsonLauncher.launch("raptor_backup.json")
                } else {
                    importarJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }
}

class EqCurveView(context: Context) : View(context) {

    var onBandDragged: ((Int, Float) -> Unit)? = null
    var onDragFinished: (() -> Unit)? = null

    private var bandaActiva = -1
    private val bgRect = RectF()
    private val curvePath = Path()
    private val fillPath = Path()
    private val curve21Path = Path()
    private val fill21Path = Path()
    private val xs = FloatArray(10)
    private val ys = FloatArray(10)
    private val ys21 = FloatArray(10)
    private val etiquetas = arrayOf("60", "120", "250", "500", "1k", "2k", "4k", "8k", "12k", "16k")

    private val padX = 36f
    private val padTop = 30f
    private val padBottom = 42f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D1117")
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#30363D")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#21262D")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }

    private val zeroLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#484F58")
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A00E676")
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676")
        style = Paint.Style.STROKE
        strokeWidth = 5.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#69F0AE")
        style = Paint.Style.FILL
    }

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5500E676")
        style = Paint.Style.FILL
    }

    private val activeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676")
        textSize = 26f
        isFakeBoldText = true
        textAlign = Paint.Align.RIGHT
    }

    private val fill21Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2400B0FF")
        style = Paint.Style.FILL
    }

    private val line21Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00B0FF")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val crossoverLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9900B0FF")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }

    private val crossoverTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00B0FF")
        textSize = 23f
        textAlign = Paint.Align.LEFT
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8B949E")
        textSize = 24f
        textAlign = Paint.Align.CENTER
    }

    fun aplicarTema(colorAcento: Int, colorFondo: Int) {
        bgPaint.color = colorFondo
        linePaint.color = colorAcento
        dotPaint.color = colorAcento
        activeLabelPaint.color = colorAcento
        fillPaint.color = Color.argb(44, Color.red(colorAcento), Color.green(colorAcento), Color.blue(colorAcento))
        haloPaint.color = Color.argb(95, Color.red(colorAcento), Color.green(colorAcento), Color.blue(colorAcento))
        invalidate()
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false

        val usableW = w - (padX * 2f)
        val usableH = h - padTop - padBottom
        val centerY = padTop + (usableH / 2f)

        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val normX = ((event.x - padX) / usableW).coerceIn(0f, 1f)
                val indice = (normX * 9f).roundToInt().coerceIn(0, 9)
                val db = (((centerY - event.y) / (usableH / 2f)) * 12f)
                    .roundToInt()
                    .coerceIn(-12, 12)
                    .toFloat()

                bandaActiva = indice
                onBandDragged?.invoke(indice, db)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                bandaActiva = -1
                onDragFinished?.invoke()
                invalidate()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        bgRect.set(2f, 2f, w - 2f, h - 2f)
        canvas.drawRoundRect(bgRect, 20f, 20f, bgPaint)
        canvas.drawRoundRect(bgRect, 20f, 20f, borderPaint)

        val usableW = w - (padX * 2f)
        val usableH = h - padTop - padBottom
        val centerY = padTop + (usableH / 2f)

        canvas.drawLine(padX, padTop + usableH * 0.25f, w - padX, padTop + usableH * 0.25f, gridPaint)
        canvas.drawLine(padX, padTop + usableH * 0.75f, w - padX, padTop + usableH * 0.75f, gridPaint)
        canvas.drawLine(padX, centerY, w - padX, centerY, zeroLinePaint)

        for (i in 0 until 10) {
            xs[i] = padX + (usableW * i / 9f)
            val dbEq = RaptorEngine.ganancias[i].coerceIn(-12f, 12f)
            ys[i] = centerY - (dbEq / 12f) * (usableH / 2f)

            val db21 = RaptorEngine.obtenerGanancia21EnFrecuencia(RaptorEngine.frecuencias[i])
                .coerceIn(-12f, 12f)
            ys21[i] = centerY - (db21 / 12f) * (usableH / 2f)

            canvas.drawLine(xs[i], padTop, xs[i], padTop + usableH, gridPaint)
        }

        if (RaptorEngine.sub21Porcentaje > 0) {
            curve21Path.reset()
            curve21Path.moveTo(xs[0], ys21[0])
            for (i in 0 until 9) {
                val midX = (xs[i] + xs[i + 1]) / 2f
                curve21Path.cubicTo(midX, ys21[i], midX, ys21[i + 1], xs[i + 1], ys21[i + 1])
            }

            fill21Path.reset()
            fill21Path.addPath(curve21Path)
            fill21Path.lineTo(xs[9], centerY)
            fill21Path.lineTo(xs[0], centerY)
            fill21Path.close()

            canvas.drawPath(fill21Path, fill21Paint)
            canvas.drawPath(curve21Path, line21Paint)

            val fraccionOctava = (ln(RaptorEngine.cruce21Hz / 60.0) / ln(2.0)).toFloat().coerceIn(0f, 1f)
            val crossX = xs[0] + fraccionOctava * (xs[1] - xs[0])
            canvas.drawLine(crossX, padTop, crossX, padTop + usableH, crossoverLinePaint)
            canvas.drawText("2.1 · ${RaptorEngine.cruce21Hz} Hz", crossX + 10f, padTop + 18f, crossoverTextPaint)
        }

        curvePath.reset()
        curvePath.moveTo(xs[0], ys[0])
        for (i in 0 until 9) {
            val midX = (xs[i] + xs[i + 1]) / 2f
            curvePath.cubicTo(midX, ys[i], midX, ys[i + 1], xs[i + 1], ys[i + 1])
        }

        fillPath.reset()
        fillPath.addPath(curvePath)
        fillPath.lineTo(xs[9], centerY)
        fillPath.lineTo(xs[0], centerY)
        fillPath.close()

        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(curvePath, linePaint)

        for (i in 0 until 10) {
            if (i == bandaActiva) {
                canvas.drawCircle(xs[i], ys[i], 18f, haloPaint)
                canvas.drawCircle(xs[i], ys[i], 9f, dotPaint)
            } else {
                canvas.drawCircle(xs[i], ys[i], 6.5f, dotPaint)
            }

            if (i % 2 == 0 || i == 9) {
                canvas.drawText(etiquetas[i], xs[i], h - 12f, textPaint)
            }
        }

        if (bandaActiva in 0..9) {
            val db = RaptorEngine.ganancias[bandaActiva].toInt()
            val signo = if (db > 0) "+" else ""
            canvas.drawText("${etiquetas[bandaActiva]}: $signo$db dB", w - padX, padTop + 18f, activeLabelPaint)
        }
    }
}

class VerticalFadersView(context: Context) : View(context) {

    var onBandDragged: ((Int, Float) -> Unit)? = null
    var onDragFinished: (() -> Unit)? = null

    private var columnaBloqueada = -1
    private val bgRect = RectF()
    private val capRect = RectF()
    private val etiquetas = arrayOf("60", "120", "250", "500", "1k", "2k", "4k", "8k", "12k", "16k")

    private val padX = 18f
    private val padTop = 44f
    private val padBottom = 46f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D1117")
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#30363D")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#21262D")
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }

    private val zeroMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#484F58")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val activeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676")
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }

    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F0F6FC")
        style = Paint.Style.FILL
    }

    private val capLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D1117")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val freqTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8B949E")
        textSize = 21f
        textAlign = Paint.Align.CENTER
    }

    private val dbTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676")
        textSize = 21f
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    fun aplicarTema(colorAcento: Int, colorFondo: Int) {
        bgPaint.color = colorFondo
        activeFillPaint.color = colorAcento
        dbTextPaint.color = colorAcento
        invalidate()
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false

        val usableW = w - (padX * 2f)
        val colW = usableW / 10f
        val trackH = h - padTop - padBottom
        val centerY = padTop + (trackH / 2f)

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                columnaBloqueada = ((event.x - padX) / colW).toInt().coerceIn(0, 9)
                val db = (((centerY - event.y) / (trackH / 2f)) * 12f)
                    .roundToInt()
                    .coerceIn(-12, 12)
                    .toFloat()
                onBandDragged?.invoke(columnaBloqueada, db)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (columnaBloqueada in 0..9) {
                    val db = (((centerY - event.y) / (trackH / 2f)) * 12f)
                        .roundToInt()
                        .coerceIn(-12, 12)
                        .toFloat()
                    onBandDragged?.invoke(columnaBloqueada, db)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                columnaBloqueada = -1
                onDragFinished?.invoke()
                invalidate()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        bgRect.set(2f, 2f, w - 2f, h - 2f)
        canvas.drawRoundRect(bgRect, 20f, 20f, bgPaint)
        canvas.drawRoundRect(bgRect, 20f, 20f, borderPaint)

        val usableW = w - (padX * 2f)
        val colW = usableW / 10f
        val trackTop = padTop
        val trackBottom = h - padBottom
        val trackH = trackBottom - trackTop
        val centerY = trackTop + (trackH / 2f)

        canvas.drawLine(padX, centerY, w - padX, centerY, zeroMarkPaint)

        for (i in 0 until 10) {
            val cx = padX + colW * i + (colW / 2f)
            val db = RaptorEngine.ganancias[i].coerceIn(-12f, 12f)
            val knobY = centerY - (db / 12f) * (trackH / 2f)

            canvas.drawLine(cx, trackTop, cx, trackBottom, trackPaint)
            canvas.drawLine(cx, centerY, cx, knobY, activeFillPaint)

            val capW = (colW * 0.56f).coerceIn(22f, 38f)
            val capH = if (i == columnaBloqueada) 24f else 18f
            capRect.set(cx - capW / 2f, knobY - capH / 2f, cx + capW / 2f, knobY + capH / 2f)
            canvas.drawRoundRect(capRect, 6f, 6f, capPaint)
            canvas.drawLine(capRect.left + 5f, knobY, capRect.right - 5f, knobY, capLinePaint)

            val dbInt = db.toInt()
            val textoDb = if (dbInt > 0) "+$dbInt" else "$dbInt"
            canvas.drawText(textoDb, cx, padTop - 14f, dbTextPaint)
            canvas.drawText(etiquetas[i], cx, h - 14f, freqTextPaint)
        }
    }
}