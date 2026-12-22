package org.hamdel.labels.service

import org.hamdel.labels.core.DHash
import org.hamdel.labels.core.RegionLabel
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Game mode, automatic layer (0.1.3): when a game screen is in front, the screen is read with on-device text
 * recognition and every word, line or single letter found becomes a transparent item the screen reader can land on
 * (double tap = tap the game there). Letter-wheel games (Amirza, Wordscapes ...) get "build a word": pick letters
 * in order, then one continuous swipe goes through them.
 *
 * Everything here is plain Kotlin (no Android), so it is unit-tested with a fake recognizer's output.
 */

/** One item of the automatic layer. */
data class AutoItem(val text: String, val box: Box, val kind: Kind) {
    enum class Kind { LETTER, WORD, LINE }
}

object OcrLayout {
    /**
     * Words below this confidence (0-100) are dropped: in games they are mostly pictures read as letters. Persian
     * words read by the fast model often score 30-60, so the bar is low (it was 40, which lost half of some lines);
     * a single letter needs a little more, since bits of pictures are read as single letters most often.
     */
    const val MIN_CONFIDENCE = 25f
    const val MIN_LETTER_CONFIDENCE = 35f

    /** Keep a recognised word only when it has a letter or digit and enough confidence. Trims odd marks around it. */
    fun clean(blocks: List<TextBlock>): List<TextBlock> = blocks.mapNotNull { b ->
        val t = b.text.trim().trim { !it.isLetterOrDigit() && it != '؟' && it != '!' && it != '?' }
            .replace(Regex("\\s+"), " ")
        if (t.isEmpty() || t.none { it.isLetterOrDigit() } || b.box.isEmpty) null
        else if (b.confidence < (if (t.length == 1) MIN_LETTER_CONFIDENCE else MIN_CONFIDENCE)) null
        else b.copy(text = t)
    }

    /** Same row: the vertical overlap is at least half the smaller height. */
    private fun sameRow(a: Box, b: Box): Boolean {
        val overlap = min(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return overlap * 2 >= min(a.height, b.height)
    }

    /** Horizontal gap between two boxes (0 when they overlap). */
    private fun gap(a: Box, b: Box): Int = maxOf(0, maxOf(a.left, b.left) - min(a.right, b.right))

    private fun union(a: Box, b: Box) = Box(min(a.left, b.left), min(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))

    private fun isLetter(t: String) = t.length == 1 && t[0].isLetter()

    /**
     * Words close together on one row become one line (read as one item); words or letters far apart stay separate
     * (the letters of a letter wheel, buttons side by side). Close = the gap is at most [GAP_FACTOR] x the height.
     * Single letters next to each other (letters in the cells of a crossword) are joined without spaces.
     */
    const val GAP_FACTOR = 0.6

    fun group(words: List<TextBlock>): List<AutoItem> {
        val groups = rows(clean(words))
        return groups.map { g ->
            val rtl = g.count { ReadingOrder.isRtl(it.text) } * 2 > g.size
            val ordered = if (rtl) g.sortedByDescending { it.box.right } else g.sortedBy { it.box.left }
            val allLetters = ordered.size > 1 && ordered.all { isLetter(it.text) }
            val text = ordered.joinToString(if (allLetters) "" else " ") { it.text }
            val box = ordered.map { it.box }.reduce(::union)
            val kind = when {
                ordered.size == 1 && isLetter(text) -> AutoItem.Kind.LETTER
                ordered.size == 1 || allLetters -> AutoItem.Kind.WORD
                else -> AutoItem.Kind.LINE
            }
            AutoItem(text, box, kind)
        }
    }

    /** Words close together on one row, as groups (see [GAP_FACTOR]); nothing is dropped here. */
    fun rows(words: List<TextBlock>): List<List<TextBlock>> {
        val groups = ArrayList<MutableList<TextBlock>>()
        for (w in words.sortedWith(compareBy({ it.box.top }, { it.box.left }))) {
            val g = groups.firstOrNull { g ->
                g.any { o -> sameRow(o.box, w.box) && gap(o.box, w.box) <= GAP_FACTOR * maxOf(o.box.height, w.box.height) }
            }
            if (g != null) g += w else groups += mutableListOf(w)
        }
        return groups
    }

    /**
     * Results of a second pass (the same screen with colours inverted, for light text on dark) added to the first:
     * only items that do not overlap one already found.
     */
    fun mergePasses(first: List<TextBlock>, second: List<TextBlock>): List<TextBlock> =
        first + second.filter { s -> first.none { f -> f.box.intersect(s.box).area * 2 >= min(f.box.area, s.box.area) } }
}

object AutoPlanner {
    /** At most this many automatic items (all live in one layer now; the screen reader gets slow with hundreds). */
    const val MAX_ITEMS = 60

    /**
     * Items to show: grouped, without those the user already labeled ([userBoxes] win where they overlap),
     * placed off [blocked] areas, in reading order (rows top to bottom; Persian rows right to left).
     */
    fun plan(words: List<TextBlock>, userBoxes: List<Box>, screen: Box, blocked: List<Box>, minSide: Int, max: Int = MAX_ITEMS): List<AutoItem> {
        val items = OcrLayout.group(words)
            .filter { a -> userBoxes.none { u -> overlapsUser(a.box, u) } }
            .mapNotNull { a ->
                // Small letters still get a box the finger can find: grow around the centre to minSide.
                val grown = grow(a.box, minSide, screen)
                OverlayGeometry.place(grown, screen, screen, blocked, minSide, RegionPlanner.MAX_SCREEN_FRACTION)?.let { a.copy(box = it) }
            }
        val order = ReadingOrder.sort(items.map { TextBlock(it.text, it.box) })
        val used = BooleanArray(items.size)
        val sorted = order.map { b -> val i = items.indices.first { !used[it] && items[it].text == b.text && items[it].box == b.box }; used[i] = true; items[i] }
        return sorted.take(max)
    }

    /** The user's label wins when it covers the item's centre or a third of the item. */
    fun overlapsUser(item: Box, user: Box): Boolean {
        val (cx, cy) = RegionGeometry.center(item)
        if (cx >= user.left && cx < user.right && cy >= user.top && cy < user.bottom) return true
        return item.intersect(user).area * 3 >= item.area
    }

    fun grow(b: Box, minSide: Int, screen: Box): Box {
        var l = b.left; var r = b.right; var t = b.top; var btm = b.bottom
        if (b.width < minSide) { val extra = minSide - b.width; l -= extra / 2; r = l + minSide }
        if (b.height < minSide) { val extra = minSide - b.height; t -= extra / 2; btm = t + minSide }
        return Box(l, t, r, btm).intersect(screen)
    }

    /** A stable key for an item, so a re-read that finds the same thing keeps the same overlay (and the focus on it). */
    fun key(pkg: String, a: AutoItem, cell: Int = 24): String =
        "auto|$pkg|${a.text}|${(a.box.left + a.box.right) / 2 / cell}|${(a.box.top + a.box.bottom) / 2 / cell}"

    /** Keys for a list, made unique when two items happen to share one. */
    fun keys(pkg: String, items: List<AutoItem>): List<String> {
        val seen = HashMap<String, Int>()
        return items.map { a -> val k = key(pkg, a); val n = seen.merge(k, 1, Int::plus)!!; if (n == 1) k else "$k#$n" }
    }

    /** The descriptor-style label of an automatic item, as a [RegionLabel] (fractions of the screen). */
    fun region(id: String, a: AutoItem, screen: Box): RegionLabel {
        val f = RegionGeometry.normalize(a.box, screen)
        return RegionLabel(id, f[0], f[1], f[2], f[3], a.text, role = "button")
    }
}

/**
 * When to read the screen again by itself: when the screen's fingerprint moved far from the one read last time and
 * has settled (two readings in a row close together), and not more often than [minIntervalMs].
 * The first reading after game mode starts is always read.
 */
class AutoReadPolicy(
    private val clock: () -> Long,
    private val changeBits: Int = 6,
    private val stableBits: Int = 3,
    private val minIntervalMs: Long = 4000L,
) {
    private var lastRead: Long? = null
    private var lastReadAt = Long.MIN_VALUE / 2
    private var prev: Long? = null

    /** Feed the fingerprint of a new screenshot; true when the screen should be read now. */
    fun onHash(h: Long): Boolean {
        val stable = prev?.let { DHash.distance(it, h) <= stableBits } ?: false
        prev = h
        val last = lastRead ?: return true
        if (clock() - lastReadAt < minIntervalMs) return false
        return stable && DHash.distance(last, h) > changeBits
    }

    /** A reading of the screen with this fingerprint started (null = unknown fingerprint). */
    fun markRead(h: Long?) { lastRead = h ?: lastRead ?: 0L; lastReadAt = clock() }

    fun reset() { lastRead = null; prev = null; lastReadAt = Long.MIN_VALUE / 2 }
}

/**
 * Only the newest reading counts: a reading started earlier that finishes later is dropped, and a request that
 * comes while a reading runs is done once it ends (never two readings at the same time).
 */
class ReadQueue {
    var generation = 0
        private set
    var running = false
        private set
    /** A request came while reading: read again when this one ends. */
    var again = false
        private set

    /** Returns the generation to start, or null when a reading runs (it is queued then). */
    fun request(): Int? {
        if (running) { again = true; return null }
        running = true; again = false
        return ++generation
    }

    /** A reading ended; true when its result is still current. */
    fun finished(gen: Int): Boolean {
        if (gen == generation) running = false
        return gen == generation
    }

    /** Throw away what is running (game mode ended, app changed). */
    fun cancel() { generation++; running = false; again = false }

    /** True (once) when a request was queued during the last reading. */
    fun takeAgain(): Boolean { val a = again; again = false; return a }
}

/**
 * "Build a word" for letter-wheel games: letters picked in order, then one continuous swipe through their centres.
 * A letter tile can be used once per word (as in Amirza / Wordscapes).
 */
class WordBuilder {
    data class Pick(val key: String, val letter: String, val center: Pair<Int, Int>)

    private val picks = ArrayList<Pick>()
    val letters: List<Pick> get() = picks
    val isEmpty: Boolean get() = picks.isEmpty()
    val word: String get() = picks.joinToString("") { it.letter }

    /** False when that tile is already in the word. */
    fun add(key: String, letter: String, center: Pair<Int, Int>): Boolean {
        if (picks.any { it.key == key }) return false
        picks += Pick(key, letter, center); return true
    }

    fun removeLast(): Pick? = if (picks.isEmpty()) null else picks.removeAt(picks.size - 1)

    fun clear() = picks.clear()
}

object WordPath {
    /** Time for each part of the swipe: slow enough that the game sees every letter it passes. */
    const val SEGMENT_MS = 220L
    const val START_MS = 120L

    /**
     * The points of the swipe: the letters' centres in order, with a tiny wiggle at the first one so a word of one
     * letter is still a touch that moves (some games ignore a still touch). Repeated neighbours are dropped.
     */
    fun points(centers: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (c in centers) if (out.lastOrNull() != c) out += c
        if (out.size == 1) out += out[0].first + 2 to out[0].second + 2
        return out
    }

    fun durationMs(points: List<Pair<Int, Int>>, maxMs: Long): Long =
        (START_MS + SEGMENT_MS * maxOf(1, points.size - 1)).coerceAtMost(maxMs)

    /** Length of the whole path in pixels (for tests and to sanity-check a swipe). */
    fun length(points: List<Pair<Int, Int>>): Int = points.zipWithNext { a, b ->
        val dx = (a.first - b.first).toDouble(); val dy = (a.second - b.second).toDouble()
        kotlin.math.sqrt(dx * dx + dy * dy)
    }.sum().roundToInt()
}

/** Where the always-there control items of the automatic layer go: a row of squares in the top-left corner, under the status bar. */
object ControlPlacement {
    fun corner(screen: Box, blocked: List<Box>, side: Int, index: Int): Box? {
        val left = screen.left + index * side
        var top = screen.top
        val limit = screen.top + screen.height / 3
        while (top + side <= limit) {
            val b = Box(left, top, left + side, top + side)
            val placed = OverlayGeometry.place(b, screen, screen, blocked, side, 1.0)
            if (placed == b) return b
            top += maxOf(1, side / 4)
        }
        return null
    }

    /** True when two lists of item texts differ in more than half of their items (a new screen, worth saying). */
    fun changedMuch(before: List<String>, after: List<String>): Boolean {
        if (before.isEmpty()) return after.isNotEmpty()
        val common = before.toSet().intersect(after.toSet()).size
        return common * 2 < maxOf(before.size, after.size)
    }
}
