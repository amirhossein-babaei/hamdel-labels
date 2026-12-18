package org.hamdel.labels.service

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Something that can say a label out loud. */
interface Speaker {
    fun speak(text: String)
    fun stop()
    fun shutdown() {}
}

/**
 * The app's own voice. Uses the accessibility audio stream (so it is heard even with media volume
 * low), Persian when the text is Persian and a Persian voice exists, otherwise the default voice.
 * Only flushes its own queue, so the screen reader's words are not cut off.
 */
class TtsSpeaker(context: Context, private val appLanguage: () -> String) : Speaker {
    private var ready = false
    private var pending: String? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            engine().setAudioAttributes(ATTRS)
            pending?.let { say(it) }
        }
        pending = null
    }

    private fun engine() = tts

    override fun speak(text: String) { if (ready) say(text) else pending = text }

    private fun say(text: String) {
        pickLocale(text)?.let { tts.language = it }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
    }

    private fun pickLocale(text: String): Locale? {
        val wanted = if (isPersianScript(text)) listOf(Locale.forLanguageTag("fa-IR"), Locale.forLanguageTag("fa"))
                     else listOf(Locale.forLanguageTag(appLanguage()))
        return wanted.firstOrNull { available(it) } // null = keep the engine's default voice
    }

    private fun available(l: Locale) = try { tts.isLanguageAvailable(l) >= TextToSpeech.LANG_AVAILABLE } catch (_: Exception) { false }

    override fun stop() { if (ready) tts.stop(); pending = null }

    override fun shutdown() { tts.shutdown(); ready = false }

    companion object {
        const val UTTERANCE_ID = "hamdel-label"
        val ATTRS: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        fun isPersianScript(s: String) = s.any { it in '\u0600'..'\u06FF' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }
    }
}
