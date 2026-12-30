package org.hamdel.labels.service

import org.hamdel.labels.core.DHash
import org.hamdel.labels.core.GameScreen
import org.hamdel.labels.core.GameSection
import org.hamdel.labels.core.RegionLabel
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Game mode decisions that need no Android, so they are unit-tested:
 * screen-position maths, "is this a game screen?", screenshot throttling, the placement grid,
 * reading order of recognised text, and which region overlays to show.
 */

/** Positions saved as fractions of the screen, so they survive other resolutions and both landscape sides. */
object RegionGeometry {
    const val PORTRAIT = "portrait"
    const val LANDSCAPE = "landscape"

    fun orientationOf(screen: Box): String = if (screen.width > screen.height) LANDSCAPE else PORTRAIT

    /** Fractions (x, y, w, h) of [box] on [screen], clamped to the screen and rounded to 4 decimals. */
    fun normalize(box: Box, screen: Box): DoubleArray {
        val b = box.intersect(screen)
        val w = screen.width.toDouble(); val h = screen.height.toDouble()
        if (b.isEmpty || w <= 0 || h <= 0) return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        return doubleArrayOf(
            GameSection.round4((b.left - screen.left) / w), GameSection.round4((b.top - screen.top) / h),
            GameSection.round4(b.width / w), GameSection.round4(b.height / h),
        )
    }

    /** The region on a screen of this size, in pixels. */
    fun toBox(r: RegionLabel, screen: Box): Box {
        val w = screen.width; val h = screen.height
        val l = screen.left + (r.x * w).roundToInt(); val t = screen.top + (r.y * h).roundToInt()
        val rr = screen.left + ((r.x + r.w) * w).roundToInt(); val b = screen.top + ((r.y + r.h) * h).roundToInt()
        return Box(l, t, min(rr, screen.right), min(b, screen.bottom))
    }

    /** A region saved in one orientation applies only in that orientation (a landscape layout is not a portrait one). */
    fun applies(r: RegionLabel, orientation: String): Boolean = r.orientation == null || r.orientation == orientation

    fun center(b: Box): Pair<Int, Int> = Pair((b.left + b.right) / 2, (b.top + b.bottom) / 2)
}

/** Where a swipe action ends: from the centre, [distanceFraction] of the shorter screen side, kept on screen. */
object GestureMath {
    fun dragEnd(from: Pair<Int, Int>, direction: String, distanceFraction: Double, screen: Box): Pair<Int, Int> {
        val d = (min(screen.width, screen.height) * distanceFraction).roundToInt()
        val (x, y) = from
        val (ex, ey) = when (direction) {
            "up" -> x to y - d
            "down" -> x to y + d
            "left" -> x - d to y
            else -> x + d to y
        }
        return ex.coerceIn(screen.left, screen.right - 1) to ey.coerceIn(screen.top, screen.bottom - 1)
    }
}

/** What a window gives the screen reader, reduced to what the game detector needs. */
data class NodeSummary(
    val className: String?,
    val box: Box,
    val visible: Boolean = true,
    val hasText: Boolean = false,
    val actionable: Boolean = false,
    /** The node's own text or content description (to spot placeholders such as Unity's "Game view"). */
    val label: String? = null,
    /** -1 = not known. */
    val childCount: Int = -1,
)

object GameDetector {
    /** Classes that draw a whole screen themselves (games, but also video players, camera, maps): only a hint. */
    private val SURFACE_HINTS = listOf("SurfaceView", "GLSurfaceView", "TextureView", "UnityPlayer", "unity3d", "UnrealEngine", "NativeActivity", "Cocos2dx", "GodotView")

    /** Class names only game engines use. A video player, the camera or a map never has these. */
    private val ENGINE_HINTS = listOf("UnityPlayer", "unity3d", "UnrealEngine", "com.epicgames", "Cocos2dx", "GodotView", "org.godotengine", "com.badlogic.gdx")

    /**
     * Names game engines give their one drawing surface. Unity sets the content description "Game view" on its
     * player view, so TalkBack says "Game view" and nothing else: that is a placeholder, not something to read.
     * (A plain "Game" is not here: a button or a list row may well be called that.)
     */
    private val PLACEHOLDER_LABELS = setOf("game view", "gameview", "unity game view", "unityplayer", "godot", "cocos2dxglsurfaceview")
    const val MIN_COVER = 0.6
    /** A single node without children drawn over this much of the screen is a canvas (a game, not a control). */
    const val MIN_LEAF_COVER = 0.8
    const val MAX_OTHER_READABLE = 2

    fun isSurface(className: String?): Boolean = className != null && SURFACE_HINTS.any { className.contains(it) }

    fun isEngine(className: String?): Boolean = className != null && ENGINE_HINTS.any { className.contains(it) }

    fun isPlaceholderLabel(label: CharSequence?): Boolean =
        label != null && label.toString().trim().lowercase(java.util.Locale.ROOT) in PLACEHOLDER_LABELS

    private fun covers(b: Box, screen: Box, fraction: Double) = b.intersect(screen).area >= screen.area * fraction

    /**
     * A node that is the screen's drawing surface: a surface class, a node named with an engine placeholder such as
     * "Game view", or a leaf (no children) drawn over most of the screen. Note: the screen reader usually gets
     * "android.view.View" as the class of a SurfaceView, so the class alone often cannot tell.
     */
    fun isCanvas(n: NodeSummary, screen: Box): Boolean {
        if (!covers(n.box, screen, MIN_COVER)) return false
        return isSurface(n.className) || isPlaceholderLabel(n.label) || (n.childCount == 0 && covers(n.box, screen, MIN_LEAF_COVER))
    }

    /**
     * True when this screen gives the screen reader (almost) nothing: no node at all, or one big drawing surface
     * covering most of the screen with at most [MAX_OTHER_READABLE] other things to read or press.
     * Broad on purpose: used only when the user asked for something here ("Label this"), or for an app that the user
     * or the app itself marked as a game ([isAutoGame]). A full-screen video, the camera, a map, a loading screen or an
     * app without accessibility (a bank app) also look like this.
     */
    fun isGameScreen(nodes: List<NodeSummary>, screen: Box): Boolean {
        val visible = nodes.filter { it.visible && !it.box.isEmpty }
        if (visible.isEmpty()) return true // nothing at all for the screen reader
        // An engine placeholder such as "Game view" is not something to read.
        val readable = visible.filter { (it.hasText || it.actionable) && !isPlaceholderLabel(it.label) }
        val canvas = visible.firstOrNull { isCanvas(it, screen) }
        if (canvas != null) return readable.count { it !== canvas } <= MAX_OTHER_READABLE
        // A window with nothing to read at all, drawn over most of the screen (e.g. a custom game view).
        return readable.isEmpty() && covers(visible.first().box, screen, MIN_COVER)
    }

    /**
     * Should game mode switch itself on here (the automatic detection)? Only on sure signs of a game:
     *  - a game engine's own surface (Unity's "Game view", UnityPlayer, Unreal, Godot, Cocos, libGDX) covering most of
     *    the screen with at most [MAX_OTHER_READABLE] other things to read; or
     *  - an app that says it is a game ([isGameApp]: its category in the system is "game") showing a screen with
     *    nothing to read ([isGameScreen]).
     * A plain SurfaceView / TextureView (video, camera, maps), an empty loading screen or an app without accessibility
     * never switches it on by itself; for those the user can turn on "Game mode for this app".
     */
    fun isAutoGame(nodes: List<NodeSummary>, screen: Box, isGameApp: Boolean): Boolean {
        val visible = nodes.filter { it.visible && !it.box.isEmpty }
        val engine = visible.firstOrNull { covers(it.box, screen, MIN_COVER) && (isEngine(it.className) || isPlaceholderLabel(it.label)) }
        if (engine != null) {
            val readable = visible.filter { (it.hasText || it.actionable) && !isPlaceholderLabel(it.label) && it !== engine }
            return readable.size <= MAX_OTHER_READABLE
        }
        return isGameApp && isGameScreen(nodes, screen)
    }
}

/** At most one screenshot every [minIntervalMs]. */
class Throttle(private val minIntervalMs: Long, private val clock: () -> Long) {
    private var last = Long.MIN_VALUE / 2

    /** 0 when a screenshot may be taken now, otherwise how long to wait. */
    fun waitMs(): Long = maxOf(0L, last + minIntervalMs - clock())

    fun mark() { last = clock() }

    fun reset() { last = Long.MIN_VALUE / 2 }
}

/** The placement grid: [cols] x [rows] cells over [area]; a cell can be split again ("zoom in") for finer places. */
object PlacementGrid {
    const val COLS = 5
    const val ROWS = 5
    const val ZOOM = 3

    data class Cell(val row: Int, val col: Int, val box: Box)

    fun cells(area: Box, cols: Int = COLS, rows: Int = ROWS): List<Cell> {
        val out = ArrayList<Cell>(cols * rows)
        for (r in 0 until rows) for (c in 0 until cols) {
            val l = area.left + area.width * c / cols; val rr = area.left + area.width * (c + 1) / cols
            val t = area.top + area.height * r / rows; val b = area.top + area.height * (r + 1) / rows
            out += Cell(r, c, Box(l, t, rr, b))
        }
        return out
    }

    /** The labels already saved in [cell] (their centre is inside it), to name the cell with them. */
    fun labelsIn(cell: Box, placed: List<Pair<RegionLabel, Box>>): List<String> =
        placed.filter { (_, b) -> val (x, y) = RegionGeometry.center(b); x >= cell.left && x < cell.right && y >= cell.top && y < cell.bottom }
            .map { it.first.label }
}

/** Text found on a screenshot, put in reading order. [confidence] is the recognizer's own (0-100; 100 when it gives none). */
data class TextBlock(val text: String, val box: Box, val confidence: Float = 100f)

object ReadingOrder {
    /** Persian / Arabic letters (same ranges as the app's voice uses). */
    fun isRtl(s: String) = s.any { it in '\u0600'..'\u06FF' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }

    /** Rows top to bottom (blocks whose vertical centres are within half a line); inside a row left to right, or right to left for Persian/Arabic text. */
    fun sort(blocks: List<TextBlock>): List<TextBlock> = order(blocks, { it.text }, { it.box })

    /** The same order for anything with a text and a box (game layer items). */
    fun <T> order(items: List<T>, text: (T) -> String, box: (T) -> Box): List<T> {
        val rows = ArrayList<MutableList<T>>()
        for (b in items.filter { text(it).isNotBlank() }.sortedBy { box(it).top }) {
            val row = rows.firstOrNull { r -> rowOverlapEnough(box(r.first()), box(b)) }
            if (row != null) row += b else rows += mutableListOf(b)
        }
        return rows.flatMap { r ->
            val rtl = r.count { isRtl(text(it)) } * 2 > r.size
            if (rtl) r.sortedByDescending { box(it).right } else r.sortedBy { box(it).left }
        }
    }
}

/** Which saved screen this is, and which region overlays to show on it. */
object RegionPlanner {
    const val MAX_SCREEN_FRACTION = 0.6

    /** The saved screen matching [hash], or null (unknown screen, or no hash below Android 11). */
    fun recognise(game: GameSection?, hash: Long?, orientation: String, threshold: Int = DHash.DEFAULT_THRESHOLD): GameScreen? =
        if (game == null || hash == null) null else DHash.bestMatch(game.screens, hash, orientation, threshold)

    /**
     * Regions to show now: those on [screenId] plus those saved for every screen, in this orientation, placed on [screen]
     * and kept off [blocked] areas (system bars, keyboard). Returned in reading order (top to bottom, then left to right).
     */
    fun place(game: GameSection?, screenId: String?, screen: Box, blocked: List<Box>, minSide: Int): List<Pair<RegionLabel, Box>> {
        if (game == null) return emptyList()
        val o = RegionGeometry.orientationOf(screen)
        return game.regions
            .filter { (it.screen == null || it.screen == screenId) && RegionGeometry.applies(it, o) }
            .mapNotNull { r ->
                OverlayGeometry.place(RegionGeometry.toBox(r, screen), screen, screen, blocked, minSide, MAX_SCREEN_FRACTION)?.let { r to it }
            }
            .sortedWith(compareBy({ it.second.top }, { it.second.left }))
    }

    fun key(pkg: String, r: RegionLabel) = "region|$pkg|${r.id}"
}

/**
 * Whether game mode is on, and for which app. An app the user marked ("Game mode for this app") is on at once;
 * a detected game screen must stay for [confirmMs] first, so a normal app's short loading screen does not switch it on.
 */
class GameModeState(private val clock: () -> Long, private val confirmMs: Long = 1500L) {
    sealed class Change {
        object None : Change()
        data class Entered(val pkg: String) : Change()
        data class Left(val pkg: String) : Change()
    }

    var activePkg: String? = null
        private set
    private var candidate: String? = null
    private var candidateSince = 0L

    /** A detected screen waits for confirmation: ask again after this long (0 = nothing waiting). */
    val pendingMs: Long get() = if (candidate == null) 0L else maxOf(1L, candidateSince + confirmMs - clock())

    /** [pkg] is the app in front (null = none / game mode switched off). */
    fun update(pkg: String?, forced: Boolean, detected: Boolean): Change {
        val was = activePkg
        val on = pkg != null && (forced || detected && (was == pkg || confirmed(pkg)))
        if (!(pkg != null && detected && !forced && !on)) candidate = null
        activePkg = if (on) pkg else null
        return when {
            was == activePkg -> Change.None
            activePkg != null -> Change.Entered(activePkg!!)
            else -> Change.Left(was!!)
        }
    }

    private fun confirmed(pkg: String): Boolean {
        val now = clock()
        if (candidate != pkg) { candidate = pkg; candidateSince = now }
        return now - candidateSince >= confirmMs
    }

    fun reset() { activePkg = null; candidate = null }
}

/**
 * Which saved screen is in front. A new result must be seen [confirmations] times in a row before it counts,
 * so an animated screen that flickers between "known" and "unknown" does not chatter.
 */
class ScreenTracker(private val confirmations: Int = 2) {
    /** Id of the recognised screen, or null for an unknown screen. */
    var current: String? = null
        private set
    /** False until the first result has been confirmed. */
    var settled = false
        private set
    private var pending: String? = null
    private var pendingCount = 0

    /** Feed one result (screen id, or null = unknown). True when the screen in front changed. */
    fun observe(id: String?): Boolean {
        if (settled && id == current) { pendingCount = 0; return false }
        if (pendingCount > 0 && id == pending) pendingCount++ else { pending = id; pendingCount = 1 }
        if (pendingCount < confirmations) return false
        current = id; settled = true; pendingCount = 0
        return true
    }

    fun reset() { current = null; settled = false; pending = null; pendingCount = 0 }
}
