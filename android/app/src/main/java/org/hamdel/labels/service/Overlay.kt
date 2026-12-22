package org.hamdel.labels.service

import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.RegionLabel

/*
 * "The screen reader reads the label" (0.1.2): a transparent accessibility overlay that carries the
 * saved label is placed exactly over the unlabeled control. The screen reader focuses it and reads
 * the label in its own voice; a double tap on it clicks the real control.
 *
 * Everything in this file is plain Kotlin (no Android), so placement, removal and focus decisions are unit-tested.
 */

/** A rectangle in screen pixels (left/top inclusive, right/bottom exclusive). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0
    val area: Long get() = if (isEmpty) 0 else width.toLong() * height

    fun intersect(o: Box): Box = Box(maxOf(left, o.left), maxOf(top, o.top), minOf(right, o.right), minOf(bottom, o.bottom))
    fun intersects(o: Box): Boolean = !intersect(o).isEmpty
    fun contains(o: Box): Boolean = o.left >= left && o.top >= top && o.right <= right && o.bottom <= bottom
}

object OverlayGeometry {
    /**
     * Where the overlay for a control goes, or null when it must not be placed (then the label is
     * announced instead). The overlay never grows beyond the control; it is cut to the visible part of
     * the control's window and the screen, and kept off every [blocked] area (status and navigation bars,
     * the keyboard, windows on top, and other controls drawn over this one). It is dropped when what is
     * left is smaller than [minSide] on a side, or when it would cover more than [maxScreenFraction] of
     * the screen (that is a container, not a button, and would hide its neighbours).
     */
    fun place(node: Box, window: Box, screen: Box, blocked: List<Box>, minSide: Int, maxScreenFraction: Double = 0.4): Box? {
        var r = node.intersect(window).intersect(screen)
        if (!ok(r, minSide)) return null
        if (r.area > screen.area * maxScreenFraction) return null
        for (b in blocked) {
            if (!r.intersects(b)) continue
            if (b.contains(r)) return null
            val parts = listOf(
                Box(r.left, r.top, r.right, minOf(r.bottom, b.top)),    // above
                Box(r.left, maxOf(r.top, b.bottom), r.right, r.bottom), // below
                Box(r.left, r.top, minOf(r.right, b.left), r.bottom),   // left of
                Box(maxOf(r.left, b.right), r.top, r.right, r.bottom),  // right of
            ).filter { ok(it, minSide) }
            r = parts.maxByOrNull { it.area } ?: return null
        }
        return r
    }

    private fun ok(b: Box, minSide: Int) = !b.isEmpty && b.width >= minSide && b.height >= minSide
}

/** One node of a scanned window, in depth-first (drawing / reading) order. */
data class ScanNode(
    val desc: NodeDescriptor,
    val box: Box,
    /** Index of the parent in the list, -1 for the window root. */
    val parent: Int,
    val visible: Boolean = true,
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val focusable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
) {
    /** Something the user can act on or land on (a neighbour the overlay must not cover). */
    val actionable: Boolean get() = visible && (clickable || longClickable || focusable)
    /** Roughly what the screen reader stops on when swiping: actionable controls and leaves with text. */
    val readable: Boolean get() = visible && (actionable || !desc.text.isNullOrBlank() || !desc.contentDescription.isNullOrBlank())
}

/** What one overlay shows and does. */
data class OverlaySpec(
    val key: String,
    val desc: NodeDescriptor,
    val label: String,
    val hint: String?,
    /** Class name given to the screen reader, so it says "button", "switch", ... */
    val role: String,
    /** Always true: a double tap clicks the control, or its nearest clickable parent. */
    val clickable: Boolean,
    val longClickable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val box: Box,
    val windowId: Int,
    /** Keys of the controls before and after this one in reading order, to continue a swipe that leaves the overlay. */
    val prevKey: String?,
    val nextKey: String?,
    /** Game mode: the screen-position label this overlay shows (double tap = a tap gesture at its centre). */
    val region: RegionLabel? = null,
    /** Extra actions for the screen reader's actions menu (game mode: swipes, hold, read the screen). */
    val customActions: List<CustomAction> = emptyList(),
)

/** One extra action of an overlay: [id] is a resource id, [label] what the screen reader says. */
data class CustomAction(val id: Int, val label: String)

object OverlayPlanner {
    private val ROLES = setOf(
        "android.widget.Button", "android.widget.ImageButton", "android.widget.CheckBox", "android.widget.Switch",
        "android.widget.ToggleButton", "android.widget.RadioButton", "android.widget.CompoundButton", "android.widget.SeekBar",
    )

    fun role(n: ScanNode): String = when {
        n.desc.className in ROLES -> if (n.desc.className == "android.widget.ImageButton") "android.widget.Button" else n.desc.className!!
        n.checkable -> "android.widget.CheckBox"
        n.clickable || n.longClickable -> "android.widget.Button"
        else -> "android.widget.TextView"
    }

    /**
     * Overlays for every control in [nodes] that has a saved label in [pack].
     * Controls that contain other actionable controls (a list row with buttons inside) get no overlay:
     * covering them would steal those buttons. Actionable controls drawn after (on top of) the labeled one
     * are kept clear. [fallback] receives the keys of labeled controls that could not get an overlay.
     */
    fun plan(
        nodes: List<ScanNode>, pack: Pack, windowId: Int, window: Box, screen: Box, blocked: List<Box>,
        minSide: Int, speakHint: Boolean, fallback: MutableSet<String>? = null,
    ): List<OverlaySpec> {
        val out = ArrayList<OverlaySpec>()
        val readOrder = nodes.indices.filter { nodes[it].readable }
        for ((i, n) in nodes.withIndex()) {
            if (!n.visible) continue
            val label = Matcher.find(pack, "android", n.desc) ?: continue
            val key = n.desc.key
            val descendants = descendantsOf(nodes, i)
            if (descendants.any { nodes[it].actionable }) { fallback?.add(key); continue }
            val onTop = nodes.indices.filter { j -> j > i && j !in descendants && nodes[j].actionable && !isAncestor(nodes, j, i) }
                .map { nodes[it].box }
            val box = OverlayGeometry.place(n.box, window, screen, blocked + onTop, minSide)
            if (box == null) { fallback?.add(key); continue }
            val pos = readOrder.indexOf(i)
            out += OverlaySpec(
                key = key, desc = n.desc, label = label.label,
                hint = if (speakHint) label.hint?.takeIf { it.isNotBlank() } else null,
                role = role(n), clickable = true, longClickable = n.longClickable,
                checkable = n.checkable, checked = n.checked, box = box, windowId = windowId,
                prevKey = if (pos > 0) nodes[readOrder[pos - 1]].desc.key else null,
                nextKey = if (pos >= 0 && pos < readOrder.size - 1) nodes[readOrder[pos + 1]].desc.key else null,
            )
        }
        return out
    }

    private fun descendantsOf(nodes: List<ScanNode>, i: Int): Set<Int> {
        val out = HashSet<Int>()
        for (j in i + 1 until nodes.size) {
            if (isAncestor(nodes, i, j)) out += j
        }
        return out
    }

    /** True when [a] is an ancestor of [b]. */
    private fun isAncestor(nodes: List<ScanNode>, a: Int, b: Int): Boolean {
        var p = nodes[b].parent
        var guard = 0
        while (p >= 0 && guard++ < 200) { if (p == a) return true; p = nodes[p].parent }
        return false
    }
}

/** Puts overlay windows on screen; the real one uses WindowManager, tests use a fake. */
interface OverlayHost {
    fun add(spec: OverlaySpec): Any?
    fun update(handle: Any, spec: OverlaySpec)
    fun remove(handle: Any)
    /** Move the screen reader's focus onto this overlay. */
    fun focus(handle: Any): Boolean
    /** Let touches through the overlay (false) while a gesture is sent to the game below it, then take them again. */
    fun setTouchable(handle: Any, touchable: Boolean) {}
}

/**
 * Keeps the overlays on screen in step with the latest scan: adds new ones, moves or relabels changed ones,
 * and removes the ones whose control disappeared, scrolled away or whose screen changed.
 */
class OverlayManager(private val host: OverlayHost, private val maxOverlays: Int = 40) {
    private val shown = LinkedHashMap<String, Pair<OverlaySpec, Any>>()

    val keys: Set<String> get() = shown.keys
    fun spec(key: String): OverlaySpec? = shown[key]?.first
    fun has(key: String) = key in shown

    fun sync(specs: List<OverlaySpec>) {
        val wanted = LinkedHashMap<String, OverlaySpec>()
        for (s in specs) { if (wanted.size >= maxOverlays) break; wanted.putIfAbsent(s.key, s) }
        for (k in shown.keys.toList()) if (k !in wanted) shown.remove(k)?.let { host.remove(it.second) }
        for ((k, s) in wanted) {
            val cur = shown[k]
            if (cur == null) host.add(s)?.let { shown[k] = s to it }
            else if (cur.first != s) { host.update(cur.second, s); shown[k] = s to cur.second }
        }
    }

    fun remove(key: String) { shown.remove(key)?.let { host.remove(it.second) } }

    fun clear() { shown.values.toList().forEach { host.remove(it.second) }; shown.clear() }

    fun focus(key: String): Boolean = shown[key]?.let { host.focus(it.second) } ?: false

    /** Game mode: overlays must not catch the tap the service sends to the game under them. */
    fun setAllTouchable(touchable: Boolean) { shown.values.forEach { host.setTouchable(it.second, touchable) } }
}

/**
 * Swipe navigation across windows: the overlay is its own window with one item, so a swipe from it makes
 * the screen reader jump to the first item of the next window (forward) or the last item of the previous
 * window (back). When that happens right after leaving an overlay (and the user was not exploring by touch),
 * focus is moved to the control after / before the labeled one instead, so reading continues in place.
 */
object SwipeContinuation {
    enum class Direction { FORWARD, BACKWARD }

    /**
     * [landedOrder] is the reading order of the window focus landed in; [landed] where it landed;
     * [target] the labeled control whose overlay was just left.
     */
    fun direction(landedOrder: List<String>, landed: String, target: String): Direction? {
        if (landedOrder.isEmpty() || landed == target) return null
        return when (landed) {
            landedOrder.first() -> Direction.FORWARD
            landedOrder.last() -> Direction.BACKWARD
            else -> null
        }
    }

    fun next(spec: OverlaySpec, d: Direction): String? = if (d == Direction.FORWARD) spec.nextKey else spec.prevKey
}
