package org.hamdel.labels.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/*
 * Game mode (حالت بازی): labels on screen positions ("region labels") for games and other apps that
 * draw everything themselves and give the screen reader nothing to read (Unity, OpenGL, ...).
 *
 * Stored in the optional, versioned "game" section of a target (see spec/HLABELS_SPEC.md):
 *
 *   "game": { "version": 1,
 *             "screens": [ {"id": "s1", "name": "Main menu", "hash": "8f3a01c2d4e5b6a7", "orientation": "landscape"} ],
 *             "regions": [ {"id": "r1", "screen": "s1", "x": 0.42, "y": 0.8, "w": 0.16, "h": 0.08,
 *                           "orientation": "landscape", "label": "Move", "drag": {"directions": ["up", "down"], "durationMs": 800}} ] }
 *
 * Positions are fractions (0..1) of the whole screen in the orientation the label was saved in, so they
 * survive other resolutions and both landscape sides. Everything here is plain Kotlin (no Android).
 */

/**
 * Joystick-like controls: swipe actions from the centre of the region in each of [directions], and a "hold",
 * each lasting [durationMs]. They are offered as extra actions in the screen reader's actions menu.
 */
data class Drag(
    val directions: List<String>,
    val durationMs: Int,
    /** Length of the swipe as a fraction of the screen's shorter side. */
    val distance: Double = DEFAULT_DISTANCE,
) {
    companion object {
        val DIRECTIONS = listOf("up", "down", "left", "right")
        const val DEFAULT_DISTANCE = 0.15
        const val MIN_MS = 50
        const val MAX_MS = 10_000
    }
}

/** A game screen, recognised by a 64-bit difference hash (dHash) of a tiny greyscale screenshot. */
data class GameScreen(
    val id: String,
    val hash: String,
    val name: String? = null,
    val orientation: String? = null,
)

/** A label on a screen position. [screen] null = shown on every screen of the game. */
data class RegionLabel(
    val id: String,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    val label: String,
    val screen: String? = null,
    val orientation: String? = null,
    val hint: String? = null,
    val role: String? = null,
    val drag: Drag? = null,
)

data class GameSection(
    val screens: List<GameScreen> = emptyList(),
    val regions: List<RegionLabel> = emptyList(),
) {
    val isEmpty: Boolean get() = screens.isEmpty() && regions.isEmpty()

    fun screen(id: String?): GameScreen? = if (id == null) null else screens.firstOrNull { it.id == id }

    fun upsertRegion(r: RegionLabel): GameSection {
        val i = regions.indexOfFirst { it.id == r.id }
        return copy(regions = if (i >= 0) regions.toMutableList().also { it[i] = r } else regions + r)
    }

    /** Remove a region; a screen no region uses any more is removed too. */
    fun removeRegion(id: String): GameSection {
        val left = regions.filterNot { it.id == id }
        val used = left.mapNotNull { it.screen }.toSet()
        return GameSection(screens.filter { it.id in used }, left)
    }

    /** Drop the screens no region uses. */
    fun pruneScreens(): GameSection {
        val used = regions.mapNotNull { it.screen }.toSet()
        return copy(screens = screens.filter { it.id in used })
    }

    fun upsertScreen(s: GameScreen): GameSection {
        val i = screens.indexOfFirst { it.id == s.id }
        return copy(screens = if (i >= 0) screens.toMutableList().also { it[i] = s } else screens + s)
    }

    fun newScreenId(): String = GameIds.next("s", screens.map { it.id }.toSet())
    fun newRegionId(): String = GameIds.next("r", regions.map { it.id }.toSet())

    fun toJson(): JSONObject {
        val o = JSONObject().put("version", VERSION)
        val ss = JSONArray()
        for (s in screens) {
            val j = JSONObject().put("id", s.id).put("hash", s.hash)
            s.name?.let { j.put("name", it) }
            s.orientation?.let { j.put("orientation", it) }
            ss.put(j)
        }
        o.put("screens", ss)
        val rs = JSONArray()
        for (r in regions) {
            val j = JSONObject().put("id", r.id)
            r.screen?.let { j.put("screen", it) }
            j.put("x", round4(r.x)).put("y", round4(r.y)).put("w", round4(r.w)).put("h", round4(r.h))
            r.orientation?.let { j.put("orientation", it) }
            j.put("label", r.label)
            r.hint?.let { j.put("hint", it) }
            r.role?.let { j.put("role", it) }
            r.drag?.let { d ->
                val dj = JSONObject().put("directions", JSONArray(d.directions)).put("durationMs", d.durationMs)
                if (d.distance != Drag.DEFAULT_DISTANCE) dj.put("distance", round4(d.distance))
                j.put("drag", dj)
            }
            rs.put(j)
        }
        o.put("regions", rs)
        return o
    }

    companion object {
        /** Version of the "game" section this app writes and understands. Newer sections are ignored, never rejected. */
        const val VERSION = 1
        /** Longest texts a region label may have (as in spec/hlabels.schema.json). */
        const val MAX_LABEL = 500
        const val MAX_HINT = 1000
        const val MAX_ROLE = 100
        val ORIENTATIONS = listOf("portrait", "landscape")
        private val HASH = Regex("^[0-9a-f]{16}$")

        fun round4(v: Double): Double = (v * 10000).roundToLong() / 10000.0

        /**
         * Check a "game" section and say what is wrong (Persian and English), using [where]/[whereEn]
         * ("in app X") and [path] for the messages. Unknown fields are allowed (forward compatible).
         * A section with a newer version is not checked at all: it is ignored.
         */
        fun validate(g: Any?, path: String, where: String, whereEn: String): List<Problem> {
            val e = mutableListOf<Problem>()
            if (g !is JSONObject) { e += Problem(path, "بخش بازی (game)$where درست نیست.", "The game section$whereEn is not an object."); return e }
            val v = g.opt("version")
            if (!(v is Number && v.toDouble() >= 1 && v.toDouble() == Math.floor(v.toDouble())))
                { e += Problem("$path.version", "نسخه‌ی بخش بازی$where باید عدد صحیح باشد.", "The game section$whereEn needs a whole version number."); return e }
            if ((v as Number).toInt() > VERSION) return e // newer: ignored by this reader
            val ids = HashSet<String>()
            val screens = g.opt("screens")
            if (screens != null && screens !is JSONArray) e += Problem("$path.screens", "فهرست صفحه‌های بازی$where درست نیست.", "The game screens list$whereEn is not a list.")
            if (screens is JSONArray) for (i in 0 until screens.length()) {
                val n = HLabelsParser.faNum(i + 1); val p = "$path.screens[$i]"
                val s = screens.opt(i)
                if (s !is JSONObject) { e += Problem(p, "صفحه‌ی بازی شماره‌ی $n$where درست نیست.", "Game screen ${i + 1}$whereEn is not an object."); continue }
                val id = s.opt("id")
                if (id !is String || id.isBlank()) e += Problem("$p.id", "صفحه‌ی بازی شماره‌ی $n$where شناسه ندارد.", "Game screen ${i + 1}$whereEn has no id.")
                else if (!ids.add(id)) e += Problem("$p.id", "شناسه‌ی صفحه‌ی بازی «$id»$where تکراری است.", "Game screen id \"$id\"$whereEn is used twice.")
                val h = s.opt("hash")
                if (h !is String || !HASH.matches(h)) e += Problem("$p.hash", "اثر صفحه‌ی بازی شماره‌ی $n$where باید ۱۶ رقم هگز باشد.", "Game screen ${i + 1}$whereEn hash must be 16 hex digits.")
                if (s.has("name") && s.opt("name") !is String) e += Problem("$p.name", "نام صفحه‌ی بازی شماره‌ی $n$where باید متن باشد.", "Game screen ${i + 1}$whereEn name must be text.")
                if (s.has("orientation") && s.opt("orientation") !in ORIENTATIONS) e += Problem("$p.orientation",
                    "جهت صفحه‌ی بازی شماره‌ی $n$where باید portrait یا landscape باشد.", "Game screen ${i + 1}$whereEn orientation must be portrait or landscape.")
            }
            val regions = g.opt("regions")
            if (regions != null && regions !is JSONArray) e += Problem("$path.regions", "فهرست برچسب‌های مکانی$where درست نیست.", "The region labels list$whereEn is not a list.")
            val regionIds = HashSet<String>()
            if (regions is JSONArray) for (i in 0 until regions.length()) {
                val n = HLabelsParser.faNum(i + 1); val p = "$path.regions[$i]"
                val r = regions.opt(i)
                if (r !is JSONObject) { e += Problem(p, "برچسب مکانی شماره‌ی $n$where درست نیست.", "Region label ${i + 1}$whereEn is not an object."); continue }
                val id = r.opt("id")
                if (id !is String || id.isBlank()) e += Problem("$p.id", "برچسب مکانی شماره‌ی $n$where شناسه ندارد.", "Region label ${i + 1}$whereEn has no id.")
                // Two labels with one id: editing or deleting one would touch the other.
                else if (!regionIds.add(id)) e += Problem("$p.id", "شناسه‌ی برچسب مکانی «$id»$where تکراری است.", "Region label id \"$id\"$whereEn is used twice.")
                val label = r.opt("label")
                if (label !is String || label.isBlank()) e += Problem("$p.label", "برچسب مکانی شماره‌ی $n$where متن ندارد.", "Region label ${i + 1}$whereEn has no text.")
                else if (label.length > MAX_LABEL) e += Problem("$p.label", "متن برچسب مکانی شماره‌ی $n$where بیشتر از ۵۰۰ حرفه.", "Region label ${i + 1}$whereEn is longer than 500 characters.")
                for ((k, max) in listOf("hint" to MAX_HINT, "role" to MAX_ROLE)) {
                    val v = r.opt(k)
                    if (r.has(k) && v !is String)
                        e += Problem("$p.$k", "فیلد «$k» در برچسب مکانی شماره‌ی $n$where باید متن باشد.", "Field \"$k\" in region label ${i + 1}$whereEn must be text.")
                    else if (v is String && v.length > max)
                        e += Problem("$p.$k", "فیلد «$k» در برچسب مکانی شماره‌ی $n$where خیلی بلنده.", "Field \"$k\" in region label ${i + 1}$whereEn is too long.")
                }
                val nums = listOf("x", "y", "w", "h").map { k -> (r.opt(k) as? Number)?.toDouble() }
                val (x, y, w, h) = nums
                val okNums = x != null && y != null && w != null && h != null &&
                    x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= 1.0001 && y + h <= 1.0001
                if (!okNums) e += Problem("$p.x", "جای برچسب مکانی شماره‌ی $n$where باید x، y، w و h بین ۰ و ۱ داشته باشد و از صفحه بیرون نزند.",
                    "Region label ${i + 1}$whereEn needs x, y, w and h between 0 and 1, inside the screen.")
                if (r.has("orientation") && r.opt("orientation") !in ORIENTATIONS) e += Problem("$p.orientation",
                    "جهت برچسب مکانی شماره‌ی $n$where باید portrait یا landscape باشد.", "Region label ${i + 1}$whereEn orientation must be portrait or landscape.")
                val sc = r.opt("screen")
                if (r.has("screen") && (sc !is String || sc !in ids)) e += Problem("$p.screen",
                    "برچسب مکانی شماره‌ی $n$where به صفحه‌ای اشاره می‌کند که در فایل نیست.", "Region label ${i + 1}$whereEn refers to a screen that is not in the file.")
                if (r.has("drag")) {
                    val d = r.opt("drag")
                    val dirs = (d as? JSONObject)?.opt("directions") as? JSONArray
                    val ms = (d as? JSONObject)?.opt("durationMs") as? Number
                    val dist = (d as? JSONObject)?.opt("distance")
                    val dirsOk = dirs != null && dirs.length() in 1..4 && (0 until dirs.length()).all { dirs.opt(it) in Drag.DIRECTIONS }
                    val ok = d is JSONObject && dirsOk && ms != null && ms.toDouble() >= Drag.MIN_MS && ms.toDouble() <= Drag.MAX_MS &&
                        (dist == null || (dist is Number && dist.toDouble() > 0 && dist.toDouble() <= 1))
                    if (!ok) e += Problem("$p.drag", "کشیدنِ برچسب مکانی شماره‌ی $n$where باید جهت‌ها (up/down/left/right) و زمان ۵۰ تا ۱۰۰۰۰ میلی‌ثانیه داشته باشد.",
                        "The drag of region label ${i + 1}$whereEn needs directions (up/down/left/right) and 50 to 10000 ms.")
                }
            }
            return e
        }

        /** Build a validated section; null when it is a newer version this app does not understand (ignored). */
        fun build(g: JSONObject): GameSection? {
            if (g.optInt("version", 1) > VERSION) return null
            fun JSONObject.s(k: String): String? = if (has(k) && opt(k) is String) getString(k) else null
            val ss = g.optJSONArray("screens") ?: JSONArray()
            val screens = (0 until ss.length()).map { i ->
                val s = ss.getJSONObject(i)
                GameScreen(s.getString("id"), s.getString("hash"), s.s("name"), s.s("orientation"))
            }
            val rs = g.optJSONArray("regions") ?: JSONArray()
            val regions = (0 until rs.length()).map { i ->
                val r = rs.getJSONObject(i)
                val drag = r.optJSONObject("drag")?.let { d ->
                    val dirs = d.getJSONArray("directions")
                    Drag((0 until dirs.length()).map { dirs.getString(it) }.distinct(), d.getInt("durationMs"), d.optDouble("distance", Drag.DEFAULT_DISTANCE))
                }
                RegionLabel(r.getString("id"), r.getDouble("x"), r.getDouble("y"), r.getDouble("w"), r.getDouble("h"),
                    r.getString("label"), r.s("screen"), r.s("orientation"), r.s("hint"), r.s("role"), drag)
            }
            return GameSection(screens, regions)
        }

        /**
         * Merge [theirs] into [mine]. Screens of the same orientation whose hashes differ by at most
         * [DHash.DEFAULT_THRESHOLD] bits are the same screen (the threshold used to recognise a screen: the same screen
         * on another phone is almost never bit for bit the same); other imported
         * screens get a fresh id when theirs is taken. A region at the same place on the same screen is a duplicate when its
         * text is the same, and is skipped (mine kept) when the text differs. Returns the section and (added, kept, duplicates).
         */
        fun merge(mine: GameSection?, theirs: GameSection): Triple<GameSection, Int, Pair<Int, Int>> {
            var cur = mine ?: GameSection()
            val idMap = HashMap<String, String>()
            for (s in theirs.screens) {
                val h = DHash.fromHex(s.hash)
                val same = if (h == null) cur.screens.firstOrNull { it.hash == s.hash && it.orientation == s.orientation }
                    else DHash.bestMatch(cur.screens.filter { it.orientation == s.orientation }, h, s.orientation)
                if (same != null) { idMap[s.id] = same.id; continue }
                val id = if (cur.screens.any { it.id == s.id }) cur.newScreenId() else s.id
                cur = cur.upsertScreen(s.copy(id = id)); idMap[s.id] = id
            }
            var added = 0; var kept = 0; var dups = 0
            for (r in theirs.regions) {
                val screen = r.screen?.let { idMap[it] }
                val mapped = r.copy(screen = screen)
                val same = cur.regions.firstOrNull { it.screen == screen && it.orientation == r.orientation && samePlace(it, r) }
                when {
                    same == null -> {
                        val id = if (cur.regions.any { it.id == r.id }) cur.newRegionId() else r.id
                        cur = cur.upsertRegion(mapped.copy(id = id)); added++
                    }
                    same.label == r.label && (same.hint ?: "") == (r.hint ?: "") -> dups++
                    else -> kept++
                }
            }
            return Triple(cur, added, kept to dups)
        }

        fun samePlace(a: RegionLabel, b: RegionLabel, tolerance: Double = 0.01): Boolean =
            abs(a.x - b.x) <= tolerance && abs(a.y - b.y) <= tolerance && abs(a.w - b.w) <= tolerance && abs(a.h - b.h) <= tolerance
    }
}

/** Short ids like "r1", "r2", "s1": unique within one game section. */
object GameIds {
    fun next(prefix: String, used: Set<String>): String {
        var n = used.size + 1
        while ("$prefix$n" in used) n++
        return "$prefix$n"
    }
}

/** 64-bit difference hash: a tiny fingerprint of how a screen looks, compared by Hamming distance. */
object DHash {
    const val W = 9
    const val H = 8
    /** Two screenshots of the same screen usually differ by a few bits; different screens by many. */
    const val DEFAULT_THRESHOLD = 10

    /**
     * Shrink an ARGB image ([width] x [height], row by row) to [W] x [H] greys by averaging each block of pixels.
     */
    fun greyThumb(argb: IntArray, width: Int, height: Int): IntArray {
        require(width > 0 && height > 0 && argb.size >= width * height)
        val out = IntArray(W * H)
        for (ty in 0 until H) for (tx in 0 until W) {
            val x0 = tx * width / W; val x1 = maxOf(x0 + 1, (tx + 1) * width / W)
            val y0 = ty * height / H; val y1 = maxOf(y0 + 1, (ty + 1) * height / H)
            var sum = 0L; var n = 0
            // Sample at most ~16 x 16 points per block: enough for a fingerprint, cheap on big screenshots.
            val sx = maxOf(1, (x1 - x0) / 16); val sy = maxOf(1, (y1 - y0) / 16)
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val c = argb[y * width + x]
                    sum += (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                    n++; x += sx
                }
                y += sy
            }
            out[ty * W + tx] = (sum / n).toInt()
        }
        return out
    }

    /** dHash of a [W] x [H] grey thumbnail: one bit per neighbour pair, set when the left pixel is brighter. */
    fun hash(grey: IntArray): Long {
        require(grey.size == W * H)
        var h = 0L
        for (y in 0 until H) for (x in 0 until W - 1) {
            h = h shl 1
            if (grey[y * W + x] > grey[y * W + x + 1]) h = h or 1L
        }
        return h
    }

    fun of(argb: IntArray, width: Int, height: Int): Long = hash(greyThumb(argb, width, height))

    fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun toHex(h: Long): String = String.format(Locale.ROOT, "%016x", h)

    fun fromHex(s: String): Long? = if (s.length == 16) s.toULongOrNull(16)?.toLong() else null

    /**
     * The saved screen that matches [hash] best (same orientation, or no orientation saved), or null when none is
     * within [threshold] bits. Ties go to the earlier screen.
     */
    fun bestMatch(screens: List<GameScreen>, hash: Long, orientation: String?, threshold: Int = DEFAULT_THRESHOLD): GameScreen? {
        var best: GameScreen? = null; var bestD = Int.MAX_VALUE
        for (s in screens) {
            if (s.orientation != null && orientation != null && s.orientation != orientation) continue
            val h = fromHex(s.hash) ?: continue
            val d = distance(h, hash)
            if (d <= threshold && d < bestD) { best = s; bestD = d }
        }
        return best
    }
}
