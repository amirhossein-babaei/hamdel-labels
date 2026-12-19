package org.hamdel.labels.ui

import android.animation.ValueAnimator
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MenuItem
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.snackbar.Snackbar
import org.hamdel.labels.R
import org.hamdel.labels.core.Prefs
import java.util.Locale

class HamdelApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs(this).migrate()
        Ui.applyNightMode(Prefs(this).theme)
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(Prefs(this).language))
        }
    }
}

object Ui {
    const val CHANNEL_WEB = "https://t.me/Akademi_hamdel"
    const val CHANNEL_TG = "tg://resolve?domain=Akademi_hamdel"

    fun applyNightMode(theme: String) {
        AppCompatDelegate.setDefaultNightMode(when (theme) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark", "contrast" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        })
    }

    fun localizedContext(base: Context, lang: String): Context {
        val c = Configuration(base.resources.configuration)
        c.setLocale(Locale.forLanguageTag(lang))
        return base.createConfigurationContext(c)
    }

    /** True when the user turned animations off in system settings. */
    fun animationsOff(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 26) return !ValueAnimator.areAnimatorsEnabled()
        return Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    /** Gentle fade-and-rise for cards; skipped when animations are off. */
    fun animateIn(views: List<View>) {
        if (views.isEmpty() || animationsOff(views[0].context)) return
        views.forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = 24f
            v.animate().alpha(1f).translationY(0f).setStartDelay(40L * i).setDuration(220).start()
        }
    }

    fun vibrate(context: Context) {
        try {
            val vib: Vibrator = if (Build.VERSION.SDK_INT >= 31)
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") vib.vibrate(40)
        } catch (_: Exception) { }
    }

    /** Two short pulses: different from the screen reader's own single tick, so a saved label can be felt. */
    fun vibrateLabel(context: Context) {
        try {
            val vib: Vibrator = if (Build.VERSION.SDK_INT >= 31)
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            val pattern = longArrayOf(0, 30, 70, 30)
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
            else @Suppress("DEPRECATION") vib.vibrate(pattern, -1)
        } catch (_: Exception) { }
    }

    /**
     * Tell the user something happened in three ways at once: visible message,
     * spoken (screen reader), and a short vibration when enabled.
     */
    fun notify(view: View, message: String) {
        Snackbar.make(view, message, Snackbar.LENGTH_LONG).show()
        val am = view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        if (am.isEnabled) view.announceForAccessibility(message)
        if (Prefs(view.context).vibrate) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM.takeIf { Build.VERSION.SDK_INT >= 30 } ?: HapticFeedbackConstants.LONG_PRESS)
    }

    fun copyChannelLink(view: View) {
        val cm = view.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Team Hamdel", CHANNEL_WEB))
        notify(view, view.context.getString(R.string.link_copied))
    }

    /** The project's GitHub page; the repository is set once in project.json. */
    val PROJECT_URL: String get() = org.hamdel.labels.update.UpdateConfig.PROJECT_URL

    fun copyProjectLink(view: View) {
        val cm = view.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Hamdel Labels", PROJECT_URL))
        notify(view, view.context.getString(R.string.project_copied))
    }

    fun openProject(context: Context) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_URL))) } catch (_: Exception) { }
    }

    fun openTelegram(context: Context) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_TG)))
        } catch (_: Exception) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_WEB)))
        }
    }

    fun appLabel(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    fun heading(tv: TextView) { androidx.core.view.ViewCompat.setAccessibilityHeading(tv, true) }
}

/** Base for every screen: theme (incl. high contrast) and up navigation. */
abstract class BaseActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Prefs(this).theme == "contrast") setTheme(R.style.Theme_Hamdel_HighContrast)
        super.onCreate(savedInstanceState)
    }

    protected fun enableUp() { supportActionBar?.setDisplayHomeAsUpEnabled(true) }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
