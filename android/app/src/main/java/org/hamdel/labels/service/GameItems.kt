package org.hamdel.labels.service

import org.hamdel.labels.core.RegionLabel
import kotlin.math.abs
import kotlin.math.hypot

/*
 * Game mode, one layer (0.1.3, second fix): every item of a game screen (the user's own place labels, the words,
 * lines and letters read from the screen, and "Submit word", "Read the screen again", "Screen grid") is a virtual
 * child of ONE view in ONE full-screen accessibility overlay window (see GameSurface.kt). TalkBack then moves through
 * them with swipes right and left like through the buttons of a normal app, in reading order, and touch exploration
 * lands on the item under the finger. (Before, each item was its own little window, and TalkBack's swipes do not go
 * from one window to the next, so only touching the right spot worked.)
 *
 * Everything in this file is plain Kotlin (no Android), so order, ids, focus and hit-testing are unit-tested.
 */

/** One item of the game layer. [box] is in screen pixels. */
data class GameItem(
    /** Stable across readings when the same thing is still there (the same key keeps the same virtual id). */
    val key: String,
    val text: String,
    val box: Box,
    val kind: Kind,
    val hint: String? = null,
    val longClickable: Boolean = true,
    val actions: List<CustomAction> = emptyList(),
    /** The place label this item shows (user labels and read items), for taps, swipes and "Label this". */
    val region: RegionLabel? = null,
) {
    enum class Kind { USER, LETTER, WORD, LINE, SUBMIT_WORD, READ_AGAIN, GRID }

    /** Something on the game screen (not one of the layer's own controls). */
    val isContent: Boolean get() = kind == Kind.USER || kind == Kind.LETTER || kind == Kind.WORD || kind == Kind.LINE
    /** What the screen reader calls it: a button, except plain read text that taps nothing special. */
    val role: String get() = "android.widget.Button"
}

object GameItemOrder {
    /**
     * The whole list in the order the screen reader goes through it: the game's items in reading order (rows top to
     * bottom; a row with Persian text right to left), then the layer's own controls ("Submit word", "Read the screen
     * again", "Screen grid") at the end.
     */
    fun order(content: List<GameItem>, controls: List<GameItem>): List<GameItem> =
        ReadingOrder.order(content, { it.text }, { it.box }) + controls
}

/**
 * The items shown as virtual children, with ids the screen reader keeps between readings. An item keeps its id when
 * it has the same key, or the same text at about the same place, so the screen reader's focus stays on it when the
 * screen is read again. Ids are never reused for something else.
 */
class VirtualItems {
    private var list: List<GameItem> = emptyList()
    private var idList: List<Int> = emptyList()
    private val byId = HashMap<Int, GameItem>()
    private var nextId = 1

    val items: List<GameItem> get() = list
    val ids: List<Int> get() = idList

    fun item(id: Int): GameItem? = byId[id]
    fun idOf(key: String): Int? = list.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let { idList[it] }
    fun firstContentId(): Int? = list.indexOfFirst { it.isContent }.takeIf { it >= 0 }?.let { idList[it] } ?: idList.firstOrNull()

    /** What to do with the screen reader's focus after [update]. */
    data class FocusMove(val toId: Int?)

    /**
     * Show [items] (already in order). [focusedId] is the item the screen reader is on now (null: not on this layer).
     * Returns where focus must go: null when it stays where it is (the same item is still there, or focus was not
     * on the layer); the first item when the focused item went away on a [newScreen]; otherwise the item nearest to
     * where the focused one was.
     */
    fun update(items: List<GameItem>, focusedId: Int?, newScreen: Boolean): FocusMove? {
        val oldList = list; val oldIds = idList
        val used = HashSet<Int>()
        val newIds = ArrayList<Int>(items.size)
        for (it in items) {
            var id: Int? = null
            val sameKey = oldList.indexOfFirst { o -> o.key == it.key }
            if (sameKey >= 0 && oldIds[sameKey] !in used) id = oldIds[sameKey]
            if (id == null) {
                val similar = oldList.indices.filter { i -> oldIds[i] !in used && similar(oldList[i], it) }
                    .minByOrNull { i -> centerDistance(oldList[i].box, it.box) }
                if (similar != null) id = oldIds[similar]
            }
            val final = id ?: nextId++
            used += final; newIds += final
        }
        val focusedBefore = focusedId?.let { byId[it] }
        list = items; idList = newIds
        byId.clear(); items.forEachIndexed { i, it -> byId[newIds[i]] = it }
        if (focusedId == null || focusedBefore == null) return null
        if (focusedId in byId) return null // the same item is still there: focus stays on it
        if (items.isEmpty()) return FocusMove(null)
        if (newScreen) return FocusMove(firstContentId())
        // The item changed a little or went away: the nearest one, preferring the same text.
        val near = items.indices.minWithOrNull(compareBy<Int>(
            { if (items[it].text == focusedBefore.text) 0 else 1 },
            { centerDistance(items[it].box, focusedBefore.box) },
        ))!!
        return FocusMove(newIds[near])
    }

    /** The item under a finger at (x, y) in screen pixels: the smallest item containing the point, or the nearest one
     *  within [slop] pixels, or null. Game items win over the layer's own controls. */
    fun hit(x: Int, y: Int, slop: Int): Int? {
        fun inside(b: Box) = x >= b.left && x < b.right && y >= b.top && y < b.bottom
        for (content in listOf(true, false)) {
            val idx = list.indices.filter { list[it].isContent == content && inside(list[it].box) }.minByOrNull { list[it].box.area }
            if (idx != null) return idList[idx]
        }
        val near = list.indices.map { it to edgeDistance(list[it].box, x, y) }.filter { it.second <= slop }
            .minWithOrNull(compareBy<Pair<Int, Double>>({ it.second }, { if (list[it.first].isContent) 0 else 1 }))
        return near?.let { idList[it.first] }
    }

    fun clear() { list = emptyList(); idList = emptyList(); byId.clear() }

    companion object {
        /** Same text, and the centre moved less than the item's own larger side. */
        fun similar(a: GameItem, b: GameItem): Boolean =
            a.kind == b.kind && a.text == b.text && centerDistance(a.box, b.box) <= maxOf(a.box.width, a.box.height, b.box.width, b.box.height)

        fun centerDistance(a: Box, b: Box): Double {
            val (ax, ay) = RegionGeometry.center(a); val (bx, by) = RegionGeometry.center(b)
            return hypot((ax - bx).toDouble(), (ay - by).toDouble())
        }

        fun edgeDistance(b: Box, x: Int, y: Int): Double {
            val dx = maxOf(b.left - x, 0, x - (b.right - 1)); val dy = maxOf(b.top - y, 0, y - (b.bottom - 1))
            return hypot(dx.toDouble(), dy.toDouble())
        }
    }
}

/**
 * Sends one gesture to the game under the layer. The layer catches touches (so touch exploration reaches it), so
 * it first stops taking touches, waits until the window manager applied that, sends the gesture, and takes touches
 * again only after the gesture ended. Several gestures in a row are counted, so the layer takes touches again only
 * after the last one.
 */
class PassThroughGesture(private val port: Port) {
    interface Port {
        /** Make the layer let touches through (false) or take them (true); call [applied] once the change is in effect. */
        fun setTouchable(touchable: Boolean, applied: () -> Unit)
        /** Send the gesture; [done] is called when it ended or was cancelled. False when it could not be sent. */
        fun dispatch(gesture: Any, done: () -> Unit): Boolean
        /** Run [r] after [ms] on the main thread. */
        fun later(ms: Long, r: () -> Unit)
    }

    var inFlight = 0
        private set

    fun run(gesture: Any, after: () -> Unit = {}) {
        inFlight++
        val send = {
            val finish = {
                port.later(RESTORE_DELAY_MS) {
                    inFlight = maxOf(0, inFlight - 1)
                    if (inFlight == 0) port.setTouchable(true) {}
                    after()
                }
            }
            if (!port.dispatch(gesture, finish)) finish()
        }
        if (inFlight == 1) port.setTouchable(false) { port.later(SETTLE_MS, send) } else send()
    }

    companion object {
        /** After the window manager took the change, a moment more for the input system to see it. */
        const val SETTLE_MS = 60L
        /** After the gesture ended, before the layer takes touches again (the game sees the whole touch first). */
        const val RESTORE_DELAY_MS = 150L
    }
}

/** Small helpers shared with the reading order. */
internal fun rowOverlapEnough(a: Box, b: Box): Boolean {
    val ca = (a.top + a.bottom) / 2; val cb = (b.top + b.bottom) / 2
    return abs(ca - cb) <= maxOf(a.height, b.height) / 2
}
