package org.hamdel.labels.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.googlecode.tesseract.android.TessBaseAPI
import android.graphics.Color
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.ImageOps
import org.hamdel.labels.service.OcrPipeline
import org.hamdel.labels.service.Psm
import org.hamdel.labels.service.TextBlock
import org.hamdel.labels.service.TextRecognizer
import java.io.File
import kotlin.math.roundToInt

/**
 * Default text recognizer: Tesseract through Tesseract4Android (Apache-2.0), with the "fast" Persian and
 * English models from tesseract-ocr/tessdata_fast (Apache-2.0) bundled in the APK as assets.
 * On first use the models are copied once into the app's private files (Tesseract needs real files).
 * Runs entirely on the phone; nothing is downloaded or sent.
 *
 * The steps (enlarge, grey + contrast, sparse-text pass, inverted pass, whole-block re-read of unsure lines, merge)
 * are in [OcrPipeline]; this class gives it the Bitmap operations and the engine.
 */
@Suppress("unused") // created by name from TextRecognizers
class TesseractTextRecognizer(context: Context) : TextRecognizer {
    private val app = context.applicationContext
    private var api: TessBaseAPI? = null

    override val available = true

    @Synchronized
    override fun recognize(bitmap: Bitmap, quick: Boolean, done: (List<TextBlock>?) -> Unit) {
        val out = try { OcrPipeline(BitmapOps) { img, psm -> words(engine(), img, psm) }.read(bitmap, quick) } catch (_: Throwable) { null }
        done(out)
    }

    private fun words(a: TessBaseAPI, bmp: Bitmap, psm: Psm): List<TextBlock> {
        val out = ArrayList<TextBlock>()
        a.setPageSegMode(if (psm == Psm.BLOCK) TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK else TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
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
                out += TextBlock(text, Box(r.left, r.top, r.right, r.bottom), it.confidence(level))
            } while (it.next(level))
        } finally {
            it.delete()
            a.clear()
        }
        return out
    }

    /** Bitmap operations for [OcrPipeline]; every result is a new ARGB_8888 bitmap. */
    private object BitmapOps : ImageOps<Bitmap> {
        override fun width(img: Bitmap) = img.width
        override fun height(img: Bitmap) = img.height
        override fun scale(img: Bitmap, factor: Float): Bitmap =
            Bitmap.createScaledBitmap(img, (img.width * factor).roundToInt().coerceAtLeast(1), (img.height * factor).roundToInt().coerceAtLeast(1), true)

        /** Grey (luma), then the levels between the 2nd and 98th percentile are stretched to 0..255. Row by row (memory). */
        override fun grayContrast(img: Bitmap): Bitmap {
            val w = img.width; val h = img.height
            val rows = maxOf(1, CHUNK / w)
            val buf = IntArray(w * rows)
            val hist = LongArray(256)
            var y = 0
            while (y < h) {
                val n = minOf(rows, h - y)
                img.getPixels(buf, 0, w, 0, y, w, n)
                for (i in 0 until w * n) hist[luma(buf[i])]++
                y += n
            }
            val total = w.toLong() * h
            var lo = 0; var acc = 0L
            while (lo < 255 && acc + hist[lo] < total * 2 / 100) { acc += hist[lo]; lo++ }
            var hi = 255; acc = 0L
            while (hi > 0 && acc + hist[hi] < total * 2 / 100) { acc += hist[hi]; hi-- }
            if (hi - lo < 32) { lo = 0; hi = 255 } // flat picture: do not blow up noise
            val map = IntArray(256) { v -> (((v - lo) * 255f) / (hi - lo)).roundToInt().coerceIn(0, 255) }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            y = 0
            while (y < h) {
                val n = minOf(rows, h - y)
                img.getPixels(buf, 0, w, 0, y, w, n)
                for (i in 0 until w * n) { val g = map[luma(buf[i])]; buf[i] = Color.argb(255, g, g, g) }
                out.setPixels(buf, 0, w, 0, y, w, n)
                y += n
            }
            return out
        }

        override fun invert(img: Bitmap): Bitmap {
            val out = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
            val m = ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ))
            Canvas(out).drawBitmap(img, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
            return out
        }

        override fun crop(img: Bitmap, box: Box): Bitmap =
            Bitmap.createBitmap(img, box.left, box.top, box.width, box.height).let { if (it === img) it.copy(Bitmap.Config.ARGB_8888, false) else it }

        override fun meanLuma(img: Bitmap): Int {
            // A sample is enough: every 8th pixel of every 8th row.
            var sum = 0L; var n = 0L
            val row = IntArray(img.width)
            var y = 0
            while (y < img.height) {
                img.getPixels(row, 0, img.width, 0, y, img.width, 1)
                var x = 0
                while (x < img.width) { sum += luma(row[x]); n++; x += 8 }
                y += 8
            }
            return if (n == 0L) 255 else (sum / n).toInt()
        }

        override fun recycle(img: Bitmap) { if (!img.isRecycled) img.recycle() }

        private fun luma(c: Int): Int = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
        private const val CHUNK = 1 shl 18
    }

    private fun engine(): TessBaseAPI {
        api?.let { return it }
        val base = prepare()
        val a = TessBaseAPI()
        if (!a.init(base.absolutePath, LANGUAGES)) { a.recycle(); throw IllegalStateException("Tesseract init failed") }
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
    }
}
