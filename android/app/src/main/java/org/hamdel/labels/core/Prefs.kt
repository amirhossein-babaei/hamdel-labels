package org.hamdel.labels.core

import android.content.Context
import android.content.SharedPreferences

/** User settings. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /**
     * "talkback" (default since 0.1.2) = the screen reader itself reads the label: a transparent
     * accessibility overlay carrying the label sits exactly over the unlabeled control (falls back
     * to an announcement read by the screen reader when no overlay can be placed);
     * "tts" = the app's own voice, just after the screen reader (optional, off by default).
     * The old value "announce" (0.1.0) is treated as "talkback".
     */
    var speechMode: String
        get() = when (val v = sp.getString("speech_mode", SPEECH_TALKBACK)) { SPEECH_TTS -> SPEECH_TTS; else -> SPEECH_TALKBACK }
        set(v) = sp.edit().putString("speech_mode", v).apply()

    /** True when the app's own voice is used instead of the screen reader. */
    val appVoice: Boolean get() = speechMode == SPEECH_TTS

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

    /**
     * Game mode (off by default): labels on screen positions for games and other screens that give the screen reader
     * nothing to read. While a game screen is in front, tiny screenshots are taken to recognise the screen (Android 11+).
     */
    var gameMode: Boolean
        get() = sp.getBoolean("game_mode", false)
        set(v) = sp.edit().putBoolean("game_mode", v).apply()

    /** Turn game mode on by itself when an app shows a screen with nothing for the screen reader (one big drawing surface). */
    var gameAutoDetect: Boolean
        get() = sp.getBoolean("game_auto_detect", true)
        set(v) = sp.edit().putBoolean("game_auto_detect", v).apply()

    /** Apps where the user turned "Game mode for this app" on: always treated as games. */
    var gameApps: Set<String>
        get() = sp.getStringSet("game_apps", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("game_apps", v).apply()

    /** Say the name of a recognised game screen (or "Unknown screen") when it changes. */
    var announceGameScreens: Boolean
        get() = sp.getBoolean("announce_game_screens", true)
        set(v) = sp.edit().putBoolean("announce_game_screens", v).apply()

    /** How long a tap sent to a game lasts (ms, 60-300; default 120: Unity reads input once per frame). */
    var gameTapMs: Int
        get() = sp.getInt("game_tap_ms", 120).coerceIn(60, 300)
        set(v) = sp.edit().putInt("game_tap_ms", v.coerceIn(60, 300)).apply()

    /** Diagnostics: say "Touch sent" / "Touch cancelled" after each gesture sent to a game (off by default). */
    var announceTouchResult: Boolean
        get() = sp.getBoolean("announce_touch_result", false)
        set(v) = sp.edit().putBoolean("announce_touch_result", v).apply()

    /** versionCode whose "What's new" screen the user has closed with "Got it" (0 = never). */
    var notesSeenVersion: Long
        get() = sp.getLong("notes_seen_version", 0L)
        set(v) = sp.edit().putLong("notes_seen_version", v).apply()

    /** An update the user put off with "Later": its versionCode and when. */
    var snoozedVersion: Long
        get() = sp.getLong("snoozed_version", 0L)
        set(v) = sp.edit().putLong("snoozed_version", v).apply()

    var snoozedAt: Long
        get() = sp.getLong("snoozed_at", 0L)
        set(v) = sp.edit().putLong("snoozed_at", v).apply()

    /**
     * One-time settings migrations, run when the app process starts. Each step runs once, in order.
     * 0.1.2: everyone (also 0.1.1 users who had the app's own voice) moves to "the screen reader reads the label".
     */
    fun migrate() {
        val done = sp.getInt("settings_version", 0)
        if (done >= SETTINGS_VERSION) return
        val e = sp.edit()
        if (done < 102) e.putString("speech_mode", SPEECH_TALKBACK)
        e.putInt("settings_version", SETTINGS_VERSION).commit()
    }

    companion object {
        const val SETTINGS_VERSION = 102
        const val SPEECH_TALKBACK = "talkback"
        /** 0.1.0 value, read as [SPEECH_TALKBACK]. */
        const val SPEECH_ANNOUNCE = "announce"
        const val SPEECH_TTS = "tts"
        const val DEFAULT_DELAY_MS = 450
        val DELAY_CHOICES = listOf(250, 450, 800)
    }
}
