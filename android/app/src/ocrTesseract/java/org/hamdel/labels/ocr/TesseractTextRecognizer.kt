package org.hamdel.labels.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.googlecode.tesseract.android.TessBaseAPI
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.OcrLayout
import org.hamdel.labels.service.TextBlock
import org.hamdel.labels.service.TextRecognizer
import java.io.File
import kotlin.math.roundToInt

/**
 * Default text recognizer (0.1.3): Tesseract through Tesseract4Android (Apache-2.0), with the "fast" Persian and
 * English models from tesseract-ocr/tessdata_fast (Apache-2.0) bundled in the APK as assets.
 * On first use the models are copied once into the app's private files (Tesseract needs real files).
 * Runs entirely on the phone; nothing is downloaded or sent.
 *
 * Games draw text anywhere, so the page is read as "sparse text" (find as much text as possible, in no order);
 * the words come back with their boxes and confidence, and [OcrLayout] groups them into items.
 * When little is found, a second pass reads the screen with colours inverted (light text on a dark background).
 */
@Suppress("unused") // created by name from TextRecognizers
class TesseractTextRecognizer(context: Context) : TextRecognizer {
    private val app = context.applicationContext
    private var api: TessBaseAPI? = null

    override val available = true

    @Synchronized
    override fun recognize(bitmap: Bitmap, done: (List<TextBlock>?) -> Unit) {
        val out = try { read(bitmap) } catch (_: Throwable) { null }
        done(out)
    }

    private fun read(src: Bitmap): List<TextBlock> {
        val a = engine()
        val scale = if (src.width > MAX_WIDTH) MAX_WIDTH.toFloat() / src.width else 1f
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).roundToInt(), (src.height * scale).roundToInt(), true) else src
        try {
            var words = words(a, bmp, scale)
            if (OcrLayout.clean(words).size < FEW_WORDS) {
                val inv = inverted(bmp)
                try { words = OcrLayout.mergePasses(words, words(a, inv, scale)) } finally { inv.recycle() }
            }
            return words
        } finally {
            if (bmp !== src) bmp.recycle()
        }
    }

    private fun words(a: TessBaseAPI, bmp: Bitmap, scale: Float): List<TextBlock> {
        val out = ArrayList<TextBlock>()
        a.setImage(bmp)
        a.getUTF8Text() // runs the recognition
        val it = a.resultIterator ?: run { a.clear(); return out }
        try {
            it.begin()
            val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
            do {
                val text = it.getUTF8Text(level)
                if (text.isNullOrBlank()) continue
                val r = it.getBoundingRect(level) ?: continue
                fun s(v: Int) = (v / scale).roundToInt()
                out += TextBlock(text, Box(s(r.left), s(r.top), s(r.right), s(r.bottom)), it.confidence(level))
            } while (it.next(level))
        } finally {
            it.delete()
            a.clear()
        }
        return out
    }

    private fun inverted(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val m = ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ))
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
        return out
    }

    private fun engine(): TessBaseAPI {
        api?.let { return it }
        val base = prepare()
        val a = TessBaseAPI()
        if (!a.init(base.absolutePath, LANGUAGES)) { a.recycle(); throw IllegalStateException("Tesseract init failed") }
        a.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
        api = a
        return a
    }

    /** Copy the bundled models into private files once (again when a new app version brings other models). */
    private fun prepare(): File {
        val base = File(app.noBackupFilesDir, "tesseract")
        val dir = File(base, "tessdata")
        val marker = File(dir, ".models")
        if (marker.isFile && marker.readText() == MODELS_VERSION && MODELS.all { File(dir, it).isFile }) return base
        dir.mkdirs()
        for (name in MODELS) {
            val tmp = File(dir, "$name.tmp")
            app.assets.open("tessdata/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            val dest = File(dir, name)
            if (!tmp.renameTo(dest)) { dest.delete(); check(tmp.renameTo(dest)) }
        }
        marker.writeText(MODELS_VERSION)
        return base
    }

    @Synchronized
    override fun close() {
        try { api?.recycle() } catch (_: Throwable) { }
        api = null
    }

    companion object {
        const val LANGUAGES = "fas+eng"
        val MODELS = listOf("fas.traineddata", "eng.traineddata")
        /** tessdata_fast commit the models come from (also in app/build.gradle.kts). */
        const val MODELS_VERSION = "tessdata_fast@87416418657359cb625c412a48b6e1d6d41c29bd"
        /** Wider screenshots are scaled down first (speed); phone text stays readable at this width. */
        const val MAX_WIDTH = 1600
        /** Fewer words than this on the first pass: try again with colours inverted. */
        const val FEW_WORDS = 3
    }
}
