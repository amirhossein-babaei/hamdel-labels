package org.hamdel.labels.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.TextBlock
import org.hamdel.labels.service.TextRecognizer

/**
 * Optional (build with -PhamdelOcr=mlkit): Google ML Kit text recognition with the model bundled in the APK.
 * Runs on the phone; Latin script only (no Persian / Arabic). Not part of the default, free build.
 */
@Suppress("unused") // created by name from TextRecognizers
class MlKitTextRecognizer(@Suppress("UNUSED_PARAMETER") context: Context) : TextRecognizer {
    private val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override val available = true

    override fun recognize(bitmap: Bitmap, quick: Boolean, done: (List<TextBlock>?) -> Unit) {
        client.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                done(result.textBlocks.mapNotNull { b ->
                    val r = b.boundingBox ?: return@mapNotNull null
                    TextBlock(b.text.replace('\n', ' '), Box(r.left, r.top, r.right, r.bottom))
                })
            }
            .addOnFailureListener { done(null) }
    }

    override fun close() { client.close() }
}
