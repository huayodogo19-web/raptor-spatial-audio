package dev.raptor.spatialaudio

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import androidx.core.content.ContextCompat

class RaptorMediaWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_PREV = "dev.raptor.spatialaudio.WIDGET_PREV"
        const val ACTION_PLAY_PAUSE = "dev.raptor.spatialaudio.WIDGET_PLAY_PAUSE"
        const val ACTION_NEXT = "dev.raptor.spatialaudio.WIDGET_NEXT"
        const val ACTION_BYPASS = "dev.raptor.spatialaudio.WIDGET_BYPASS"
        const val ACTION_PRESET = "dev.raptor.spatialaudio.WIDGET_PRESET"
        private const val WIDGET_PREFS = "raptor_widget_prefs"
        private const val KEY_PRESET_IDX = "preset_idx"

        fun actualizarTodos(context: Context) {
            try {
                val appCtx = context.applicationContext
                val manager = AppWidgetManager.getInstance(appCtx)
                val comp = ComponentName(appCtx, RaptorMediaWidget::class.java)
                val ids = manager.getAppWidgetIds(comp)
                if (ids.isEmpty()) return
                for (id in ids) {
                    actualizarInstancia(appCtx, manager, id)
                }
            } catch (_: Exception) {
            }
        }

        private fun obtenerIndicePreset(context: Context): Int {
            return context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PRESET_IDX, 0)
        }

        private fun guardarIndicePreset(context: Context, indice: Int) {
            context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_PRESET_IDX, indice)
                .apply()
        }

        private fun nombrePresetActual(context: Context): String {
            val loc = RaptorLocaleHelper.contextoLocalizado(context)
            return when (obtenerIndicePreset(context)) {
                1 -> loc.getString(R.string.preset_music)
                2 -> loc.getString(R.string.preset_game)
                3 -> loc.getString(R.string.preset_movie)
                else -> loc.getString(R.string.preset_flat)
            }
        }

        private fun aplicarPresetWidget(
            context: Context,
            valoresDb: FloatArray,
            dinamica: Int,
            sub21: Int,
            cruce: Int
        ) {
            for (i in RaptorEngine.frecuencias.indices) {
                RaptorEngine.aplicarBanda(i, valoresDb[i].coerceIn(-12f, 12f))
            }
            RaptorEngine.aplicarDinamicaMbc(dinamica)
            RaptorEngine.aplicarCruce21(cruce)
            RaptorEngine.aplicarSub21(sub21)
            RaptorEngine.aplicarAutoPreamp()
            RaptorEngine.guardarEstado(context)
            RaptorAudioService.refrescarNotificacion()
        }

        private fun actualizarInstancia(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_raptor_media)
            val media = RaptorMediaHub.estadoActual

            views.setTextViewText(
                R.id.widgetTitle,
                if (media.haySesion) media.titulo else "Raptor Spatial Audio"
            )
            views.setTextViewText(
                R.id.widgetArtist,
                if (media.haySesion) {
                    "${media.artista} · ${media.nombreApp}"
                } else {
                    RaptorLocaleHelper.contextoLocalizado(context).getString(R.string.widget_tap_to_open)
                }
            )

            val estadoDsp = when {
                !RaptorEngine.estaEncendido -> "DSP OFF"
                RaptorEngine.bypassActivo -> "BYPASS"
                else -> "DSP ON"
            }
            views.setTextViewText(R.id.widgetBadge, "$estadoDsp · ${media.badgeCalidad}")
            views.setTextViewText(R.id.widgetBtnPlay, if (media.reproduciendo) "⏸" else "▶")
            views.setTextViewText(
                R.id.widgetBtnBypass,
                when {
                    !RaptorEngine.estaEncendido -> "ON"
                    RaptorEngine.bypassActivo -> "ORIG"
                    else -> "A/B"
                }
            )
            views.setTextViewText(R.id.widgetBtnPreset, "${nombrePresetActual(context)} ▸")

            val art = media.caratula
            if (art != null && !art.isRecycled) {
                try {
                    val scaled = Bitmap.createScaledBitmap(art, 200, 200, true)
                    views.setImageViewBitmap(R.id.widgetArt, scaled)
                } catch (_: Exception) {
                    views.setImageViewResource(R.id.widgetArt, R.drawable.rptor)
                }
            } else {
                views.setImageViewResource(R.id.widgetArt, R.drawable.rptor)
            }

            val openIntent = Intent(context, MainActivity::class.java)
            val openPending = PendingIntent.getActivity(
                context,
                200,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widgetArt, openPending)
            views.setOnClickPendingIntent(R.id.widgetTitle, openPending)

            views.setOnClickPendingIntent(R.id.widgetBtnPrev, crearAccion(context, ACTION_PREV, 201))
            views.setOnClickPendingIntent(R.id.widgetBtnPlay, crearAccion(context, ACTION_PLAY_PAUSE, 202))
            views.setOnClickPendingIntent(R.id.widgetBtnNext, crearAccion(context, ACTION_NEXT, 203))
            views.setOnClickPendingIntent(R.id.widgetBtnBypass, crearAccion(context, ACTION_BYPASS, 204))
            views.setOnClickPendingIntent(R.id.widgetBtnPreset, crearAccion(context, ACTION_PRESET, 205))

            manager.updateAppWidget(widgetId, views)
        }

        private fun crearAccion(context: Context, accion: String, code: Int): PendingIntent {
            val intent = Intent(context, RaptorMediaWidget::class.java).apply {
                action = accion
            }
            return PendingIntent.getBroadcast(
                context,
                code,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        RaptorEngine.cargarEstado(context.applicationContext)
        RaptorMediaHub.iniciar(context.applicationContext)
        for (id in appWidgetIds) {
            actualizarInstancia(context.applicationContext, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val appCtx = context.applicationContext
        val accion = intent.action ?: return

        when (accion) {
            ACTION_PREV -> {
                RaptorMediaHub.iniciar(appCtx)
                RaptorMediaHub.anterior()
            }
            ACTION_PLAY_PAUSE -> {
                RaptorMediaHub.iniciar(appCtx)
                RaptorMediaHub.playPause()
            }
            ACTION_NEXT -> {
                RaptorMediaHub.iniciar(appCtx)
                RaptorMediaHub.siguiente()
            }
            ACTION_BYPASS -> {
                if (RaptorEngine.estaEncendido) {
                    RaptorEngine.alternarBypass()
                    RaptorAudioService.refrescarNotificacion()
                } else {
                    RaptorEngine.iniciar(appCtx)
                    val svc = Intent(appCtx, RaptorAudioService::class.java)
                    ContextCompat.startForegroundService(appCtx, svc)
                }
            }
            ACTION_PRESET -> {
                if (!RaptorEngine.estaEncendido) {
                    RaptorEngine.iniciar(appCtx)
                    val svc = Intent(appCtx, RaptorAudioService::class.java)
                    ContextCompat.startForegroundService(appCtx, svc)
                }
                val siguiente = (obtenerIndicePreset(appCtx) + 1) % 4
                guardarIndicePreset(appCtx, siguiente)
                when (siguiente) {
                    0 -> {
                        val eq = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                        aplicarPresetWidget(appCtx, eq, 0, 0, 100)
                    }
                    1 -> {
                        val eq = floatArrayOf(4f, 3f, 1f, 0f, -1f, 0f, 2f, 3f, 4f, 3f)
                        aplicarPresetWidget(appCtx, eq, 45, 35, 100)
                    }
                    2 -> {
                        val eq = floatArrayOf(2f, 1f, -2f, 0f, 2f, 4f, 5f, 4f, 2f, 1f)
                        aplicarPresetWidget(appCtx, eq, 75, 50, 80)
                    }
                    3 -> {
                        val eq = floatArrayOf(5f, 4f, 1f, 2f, 3f, 2f, 1f, 2f, 3f, 2f)
                        aplicarPresetWidget(appCtx, eq, 85, 75, 80)
                    }
                }
            }
            else -> return
        }

        actualizarTodos(appCtx)

        val pendingResult = goAsync()
        val handler = Handler(Looper.getMainLooper())

        handler.postDelayed(Runnable {
            RaptorMediaHub.refrescar(appCtx)
            actualizarTodos(appCtx)
        }, 250L)

        handler.postDelayed(Runnable {
            try {
                RaptorMediaHub.refrescar(appCtx)
                actualizarTodos(appCtx)
            } finally {
                pendingResult.finish()
            }
        }, 850L)
    }
}