package dev.raptor.spatialaudio

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

object RaptorLocaleHelper {
    private const val PREFS = "raptor_locale_prefs"
    private const val KEY_LANG = "app_lang"

    fun obtenerIdioma(context: Context): String {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANG, "en")
            ?.takeIf { it == "en" || it == "es" }
            ?: "en"
    }

    fun asegurarIdiomaInicial(context: Context): Boolean {
        val deseado = obtenerIdioma(context)
        val actual = AppCompatDelegate.getApplicationLocales().toLanguageTags().lowercase()
        if (!actual.startsWith(deseado)) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(deseado))
            return true
        }
        return false
    }

    fun contextoLocalizado(context: Context): Context {
        val lang = obtenerIdioma(context)
        val locale = java.util.Locale.forLanguageTag(lang)
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    fun cambiarIdioma(context: Context, lang: String) {
        val limpio = if (lang == "es") "es" else "en"
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANG, limpio)
            .commit()
        RaptorEngine.detectarSalidaActiva(appCtx)
        RaptorAudioService.refrescarNotificacion()
        RaptorMediaWidget.actualizarTodos(appCtx)
        try {
            android.service.quicksettings.TileService.requestListeningState(
                appCtx,
                android.content.ComponentName(appCtx, RaptorTileService::class.java)
            )
        } catch (_: Exception) {
        }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(limpio))
    }
}

object RaptorTutorial {
    private const val PREFS = "raptor_tutorial_prefs"
    private const val KEY_SEEN = "tutorial_v1_seen"

    fun yaFueVisto(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SEEN, false)
    }

    fun marcarVisto(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SEEN, true)
            .apply()
    }

    fun mostrar(activity: Activity, acento: Int, amoled: Boolean) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val pasos = listOf(
            R.string.tut_title_1 to R.string.tut_body_1,
            R.string.tut_title_2 to R.string.tut_body_2,
            R.string.tut_title_3 to R.string.tut_body_3,
            R.string.tut_title_4 to R.string.tut_body_4
        )
        var indice = 0

        val fondo = if (amoled) Color.parseColor("#0B0D10") else Color.parseColor("#161B22")
        val acentoSuave = Color.argb(52, Color.red(acento), Color.green(acento), Color.blue(acento))

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                setColor(fondo)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#30363D"))
            }
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tvBadge = TextView(activity).apply {
            textSize = 11f
            setTextColor(acento)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(acentoSuave)
                cornerRadius = dp(10).toFloat()
            }
        }

        val spacer = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val btnSkip = Button(activity).apply {
            text = activity.getString(R.string.tut_skip)
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#8B949E"))
            backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            stateListAnimator = null
            minWidth = 0
            minHeight = 0
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        topRow.addView(tvBadge)
        topRow.addView(spacer)
        topRow.addView(btnSkip)

        val tvTitle = TextView(activity).apply {
            textSize = 18f
            setTextColor(Color.parseColor("#F0F6FC"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }

        val tvBody = TextView(activity).apply {
            textSize = 13.5f
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(dp(4).toFloat(), 1f)
            minHeight = dp(104)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val dotsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }

        val dotViews = List(pasos.size) {
            View(activity).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(4), 1f).apply {
                    marginEnd = dp(6)
                }
            }
        }
        dotViews.forEach { dotsRow.addView(it) }

        val bottomRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }

        val btnPrev = Button(activity).apply {
            text = activity.getString(R.string.tut_back)
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor("#C9D1D9"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#21262D"))
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
        }

        val btnNext = Button(activity).apply {
            textSize = 12f
            isAllCaps = false
            setTextColor(acento)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            backgroundTintList = ColorStateList.valueOf(acentoSuave)
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1.4f).apply {
                marginStart = dp(8)
            }
        }

        bottomRow.addView(btnPrev)
        bottomRow.addView(btnNext)

        root.addView(topRow)
        root.addView(tvTitle)
        root.addView(tvBody)
        root.addView(dotsRow)
        root.addView(bottomRow)

        val dialog = AlertDialog.Builder(activity)
            .setView(root)
            .setCancelable(true)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnCancelListener { marcarVisto(activity) }

        fun pintarPaso() {
            val (tRes, bRes) = pasos[indice]
            tvBadge.text = activity.getString(R.string.tut_step_badge, indice + 1, pasos.size)
            tvTitle.text = activity.getString(tRes)
            tvBody.text = activity.getString(bRes)
            btnPrev.visibility = if (indice == 0) View.INVISIBLE else View.VISIBLE
            btnNext.text = if (indice == pasos.lastIndex) {
                activity.getString(R.string.tut_finish)
            } else {
                activity.getString(R.string.tut_next)
            }
            dotViews.forEachIndexed { idx, v ->
                v.background = GradientDrawable().apply {
                    setColor(if (idx <= indice) acento else Color.parseColor("#30363D"))
                    cornerRadius = dp(4).toFloat()
                }
            }
        }

        btnSkip.setOnClickListener {
            marcarVisto(activity)
            dialog.dismiss()
        }
        btnPrev.setOnClickListener {
            if (indice > 0) {
                indice--
                pintarPaso()
            }
        }
        btnNext.setOnClickListener {
            if (indice < pasos.lastIndex) {
                indice++
                pintarPaso()
            } else {
                marcarVisto(activity)
                dialog.dismiss()
            }
        }

        pintarPaso()
        dialog.show()
    }
}
