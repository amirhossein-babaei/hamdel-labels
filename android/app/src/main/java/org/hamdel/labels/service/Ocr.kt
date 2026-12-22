package org.hamdel.labels.service

import android.content.Context
import android.graphics.Bitmap

/**
 * On-device text recognition for "Read the screen" in game mode.
 *
 * The default build has NO recognizer: Hamdel Labels sends nothing to the internet and stays buildable from free
 * software only, and no free, offline, small OCR engine is available from Maven Central / Google Maven without
 * extra native setup. A build made with `-PhamdelOcr=mlkit` adds Google ML Kit text recognition (bundled model,
 * works offline, Latin script only: no Persian) from src/ocrMlkit; it is found here by class name.
 * ML Kit is not free software and Google says it may send usage metrics, so it is never in the default build.
 */
interface TextRecognizer {
    /** False when this build has no recognizer. */
    val available: Boolean

    /** Recognise the text on [bitmap] (screen pixels). [done] gets the blocks, or null on failure; it may run on any thread. */
    fun recognize(bitmap: Bitmap, done: (List<TextBlock>?) -> Unit)

    fun close() {}
}

object NoTextRecognizer : TextRecognizer {
    override val available = false
    override fun recognize(bitmap: Bitmap, done: (List<TextBlock>?) -> Unit) = done(null)
}

object TextRecognizers {
    const val MLKIT_CLASS = "org.hamdel.labels.ocr.MlKitTextRecognizer"

    fun create(context: Context): TextRecognizer = try {
        Class.forName(MLKIT_CLASS).getConstructor(Context::class.java).newInstance(context.applicationContext) as TextRecognizer
    } catch (_: Throwable) {
        NoTextRecognizer
    }
}
