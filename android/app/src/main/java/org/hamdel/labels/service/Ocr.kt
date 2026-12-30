package org.hamdel.labels.service

import android.content.Context
import android.graphics.Bitmap

/**
 * On-device text recognition for game mode (the automatic layer and "Read the screen").
 *
 * The default build has Tesseract (Apache-2.0, free software) with the small "fast" Persian and English
 * models bundled in the APK (src/ocrTesseract): it runs on the phone, nothing is downloaded or sent anywhere.
 * `-PhamdelOcr=mlkit` builds with Google ML Kit instead (Latin script only, not free software);
 * `-PhamdelOcr=none` builds without a recognizer. The recognizer is found here by class name.
 */
interface TextRecognizer {
    /** False when this build has no recognizer. */
    val available: Boolean

    /**
     * Recognise the text on [bitmap] (screen pixels). [done] gets the words or lines with their boxes, or null on
     * failure. It may block and may call [done] on any thread: call it on a background thread. [quick]: one light
     * pass only (used for the automatic re-reads after a tap or a screen change, so weak phones keep up).
     * The bitmap stays the caller's; it must not be recycled before [done] was called.
     */
    fun recognize(bitmap: Bitmap, quick: Boolean, done: (List<TextBlock>?) -> Unit)

    fun close() {}
}

object NoTextRecognizer : TextRecognizer {
    override val available = false
    override fun recognize(bitmap: Bitmap, quick: Boolean, done: (List<TextBlock>?) -> Unit) = done(null)
}

object TextRecognizers {
    const val TESSERACT_CLASS = "org.hamdel.labels.ocr.TesseractTextRecognizer"
    const val MLKIT_CLASS = "org.hamdel.labels.ocr.MlKitTextRecognizer"

    fun create(context: Context): TextRecognizer {
        for (name in listOf(TESSERACT_CLASS, MLKIT_CLASS)) {
            try {
                return Class.forName(name).getConstructor(Context::class.java).newInstance(context.applicationContext) as TextRecognizer
            } catch (_: Throwable) { }
        }
        return NoTextRecognizer
    }
}
