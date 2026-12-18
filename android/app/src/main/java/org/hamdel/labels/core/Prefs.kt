package org.hamdel.labels.core

import android.content.Context
import android.content.SharedPreferences

/** User settings. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /**
     * "tts" (default) = speak with the app's own voice, just after the screen reader;
     * "announce" = ask the screen reader to speak it (TalkBack often ignores this from a service).
     */
    var speechMode: String
        get() = sp.getString("speech_mode", SPEECH_TTS) ?: SPEECH_TTS
        set(v) = sp.edit().putString("speech_mode", v).apply()

    /** Wait this long after focus before speaking, so the screen reader's own words come first. */
    var speechDelayMs: Int
        get() = sp.getInt("speech_delay_ms", DEFAULT_DELAY_MS)
        set(v) = sp.edit().putInt("speech_delay_ms", v).apply()

    /** Check GitHub for a newer version when the app opens (at most every few hours). */
    var autoUpdateCheck: Boolean
        get() = sp.getBoolean("auto_update_check", true)
        set(v) = sp.edit().putBoolean("auto_update_check", v).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) = sp.edit().putLong("last_update_check", v).apply()

    /** Packages seen drawing system or accessibility windows (e.g. a floating accessibility button). Never labeled. */
    var systemWindowPackages: Set<String>
        get() = sp.getStringSet("system_window_packages", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("system_window_packages", v).apply()

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) = sp.edit().putBoolean("vibrate", v).apply()

    /** Show every spoken label as an on-screen caption too (for deaf and hard-of-hearing users). */
    var captions: Boolean
        get() = sp.getBoolean("captions", true)
        set(v) = sp.edit().putBoolean("captions", v).apply()

    var speakHint: Boolean
        get() = sp.getBoolean("speak_hint", true)
        set(v) = sp.edit().putBoolean("speak_hint", v).apply()

    /** "system", "light", "dark", "contrast". */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    /** "fa" or "en". */
    var language: String
        get() = sp.getString("language", "fa") ?: "fa"
        set(v) = sp.edit().putString("language", v).apply()

    var notificationAction: Boolean
        get() = sp.getBoolean("notification_action", false)
        set(v) = sp.edit().putBoolean("notification_action", v).apply()

    companion object {
        const val SPEECH_ANNOUNCE = "announce"
        const val SPEECH_TTS = "tts"
        const val DEFAULT_DELAY_MS = 450
        val DELAY_CHOICES = listOf(250, 450, 800)
    }
}
