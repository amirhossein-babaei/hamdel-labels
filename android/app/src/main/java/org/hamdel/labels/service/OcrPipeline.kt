package org.hamdel.labels.service

import kotlin.math.min
import kotlin.math.roundToInt

/*
 * How a game screenshot is read. Plain Kotlin over an abstract image, so
 * the steps and the merging of passes are unit-tested with a fake recognizer; the Tesseract recognizer supplies the
 * real image operations (Bitmap) and the real engine.
 *
 *  1. Enlarge: phone text is small for Tesseract; the screenshot is scaled so its short side is about [OcrPipeline.TARGET_SHORT]
 *     pixels (at most [OcrPipeline.MAX_SCALE] x), never smaller than the screen.
 *  2. Grey + contrast: colours become grey and the levels are stretched (game text is often coloured on colour).
 *  3. Pass 1, "sparse text" (PSM 11): finds text anywhere on the screen.
 *  4. Pass 2 on the inverted image (light text on dark) when the screen is dark or little was found.
 *  5. Pass 3, "one block" (PSM 6) on each place where a line was found with low confidence or looks cut: the line is
 *     cropped (with a margin) and read again whole; the longer, surer reading wins.
 *  6. Passes are merged without doubles (overlapping boxes are one word).
 * Boxes always come back in screen pixels.
 *
 * A quick reading (the automatic re-reads after a tap or a screen change) does less, so weak phones keep up: the
 * screenshot is enlarged at most [OcrPipeline.QUICK_MAX_SCALE] x, the inverted pass runs only on a dark screen, and
 * nothing is read again. The first reading and "Read the screen again" are always full.
 */
interface ImageOps<T> {
    fun width(img: T): Int
    fun height(img: T): Int
    fun scale(img: T, factor: Float): T
    /** Grey with stretched contrast. */
    fun grayContrast(img: T): T
    fun invert(img: T): T
    fun crop(img: T, box: Box): T
    /** Mean brightness 0..255. */
    fun meanLuma(img: T): Int
    fun recycle(img: T)
}

enum class Psm { SPARSE, BLOCK }

class OcrPipeline<T>(
    private val ops: ImageOps<T>,
    /** Words with boxes in the given image's pixels. */
    private val engine: (T, Psm) -> List<TextBlock>,
) {
    fun read(screen: T, quick: Boolean = false): List<TextBlock> {
        val factor = scaleFor(ops.width(screen), ops.height(screen)).let { if (quick) minOf(it, QUICK_MAX_SCALE) else it }
        val big = if (factor != 1f) ops.scale(screen, factor) else screen
        val prep = ops.grayContrast(big)
        if (big !== screen && big !== prep) ops.recycle(big)
        try {
            var words = engine(prep, Psm.SPARSE).map { it.scaled(1f / factor, 0, 0) }
            if (ops.meanLuma(prep) < DARK_LUMA || (!quick && OcrLayout.clean(words).size < FEW_WORDS)) {
                val inv = ops.invert(prep)
                try { words = mergePasses(words, engine(inv, Psm.SPARSE).map { it.scaled(1f / factor, 0, 0) }) } finally { ops.recycle(inv) }
            }
            for (region in if (quick) emptyList() else regionsToReread(words)) {
                val crop = pad(region, factor, ops.width(prep), ops.height(prep)) ?: continue
                val img = ops.crop(prep, crop)
                val again = try { engine(img, Psm.BLOCK) } finally { ops.recycle(img) }
                    .map { it.scaled(1f / factor, crop.left, crop.top) }
                words = replaceIfBetter(words, region, again)
            }
            return words
        } finally {
            if (prep !== screen) ops.recycle(prep)
        }
    }

    /** The region in screen pixels → a crop box in the enlarged image, with a margin of half a line around it. */
    private fun pad(region: Box, factor: Float, w: Int, h: Int): Box? {
        val m = (region.height * 0.5f).roundToInt()
        val b = Box(((region.left - m) * factor).roundToInt(), ((region.top - m) * factor).roundToInt(),
            ((region.right + m) * factor).roundToInt(), ((region.bottom + m) * factor).roundToInt()).intersect(Box(0, 0, w, h))
        return if (b.isEmpty) null else b
    }

    companion object {
        const val TARGET_SHORT = 1600
        const val MAX_SCALE = 2f
        const val QUICK_MAX_SCALE = 1.25f
        const val DARK_LUMA = 100
        const val FEW_WORDS = 6
        /** Lines read with a mean confidence below this are read again as one block. */
        const val REREAD_CONFIDENCE = 75f
        const val MAX_REREADS = 10

        fun scaleFor(w: Int, h: Int): Float {
            val short = min(w, h).coerceAtLeast(1)
            return (TARGET_SHORT.toFloat() / short).coerceIn(1f, MAX_SCALE)
        }

        /** Same as [OcrLayout.mergePasses]: words of a later pass only where nothing was found yet. */
        fun mergePasses(first: List<TextBlock>, second: List<TextBlock>): List<TextBlock> = OcrLayout.mergePasses(first, second)

        /**
         * Places worth reading again whole: groups of words on one row (lines) whose mean confidence is low, or where
         * some words were too unsure to keep (a line read in part). Single letters (a letter wheel) are not re-read.
         */
        fun regionsToReread(words: List<TextBlock>): List<Box> {
            val kept = words.filter { it.text.isNotBlank() && !it.box.isEmpty }
            val lines = OcrLayout.rows(kept)
            return lines.filter { line ->
                val text = line.joinToString("") { it.text.trim() }
                if (text.length <= 1) return@filter false
                val box = line.map { it.box }.reduce(::union)
                if (box.width < box.height * 2) return@filter false
                val mean = line.map { it.confidence }.average()
                mean < REREAD_CONFIDENCE || line.any { it.confidence < OcrLayout.MIN_CONFIDENCE }
            }.sortedBy { line -> line.map { it.confidence }.average() }
                .take(MAX_REREADS).map { line -> line.map { it.box }.reduce(::union) }
        }

        /**
         * The words of a re-read [region] replace the first reading there when they say more (more letters kept)
         * or the same with more confidence.
         */
        fun replaceIfBetter(words: List<TextBlock>, region: Box, again: List<TextBlock>): List<TextBlock> {
            val inRegion = { b: TextBlock -> val (cx, cy) = RegionGeometry.center(b.box); cx >= region.left && cx < region.right && cy >= region.top && cy < region.bottom }
            val old = words.filter(inRegion)
            val new = again.filter { !it.box.isEmpty }
            fun letters(l: List<TextBlock>) = OcrLayout.clean(l).sumOf { b -> b.text.count { it.isLetterOrDigit() } }
            fun conf(l: List<TextBlock>) = OcrLayout.clean(l).map { it.confidence }.average().takeIf { !it.isNaN() } ?: 0.0
            val better = letters(new) > letters(old) || (letters(new) == letters(old) && letters(new) > 0 && conf(new) > conf(old))
            return if (better) words.filterNot(inRegion) + new else words
        }

        private fun union(a: Box, b: Box) = Box(min(a.left, b.left), min(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }
}

/** This block's box scaled by [f] then moved by ([dx], [dy]) (crop offset, in the scaled image's pixels before scaling back). */
fun TextBlock.scaled(f: Float, dx: Int, dy: Int): TextBlock = copy(box = Box(
    ((box.left + dx) * f).roundToInt(), ((box.top + dy) * f).roundToInt(),
    ((box.right + dx) * f).roundToInt(), ((box.bottom + dy) * f).roundToInt(),
))
