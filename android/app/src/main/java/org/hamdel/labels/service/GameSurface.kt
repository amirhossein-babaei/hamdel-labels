package org.hamdel.labels.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper

/**
 * The game layer: ONE view in ONE accessibility overlay window over the game, whose virtual children are all the
 * items of the game screen (see GameItems.kt). For TalkBack it is like a normal app screen:
 *  - swipe right / left goes item by item through all of them, in reading order;
 *  - touch exploration says the item under the finger (between items: the nearest one close by, else nothing);
 *  - double tap = ACTION_CLICK on the item, double tap and hold = ACTION_LONG_CLICK, and the actions menu has the
 *    item's custom actions.
 * The view draws nothing.
 */
@SuppressLint("ViewConstructor")
class GameSurfaceView(context: Context, private val cb: Callbacks) : View(context) {
    interface Callbacks {
        fun onItemClick(item: GameItem): Boolean
        fun onItemLongClick(item: GameItem): Boolean
        fun onItemAction(item: GameItem, actionId: Int): Boolean
        fun onItemFocused(item: GameItem) {}
    }

    val model = VirtualItems()
    private val helper = Helper()
    private val loc = IntArray(2)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    /** How far from an item a finger may be and still land on it (between items). */
    var slopPx: Int = (16 * resources.displayMetrics.density).toInt()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = false
        ViewCompat.setAccessibilityDelegate(this, helper)
    }

    /** Show [items] (in order). On a [newScreen] focus goes to the first item if the focused one went away. */
    fun setItems(items: List<GameItem>, newScreen: Boolean) {
        val focused = focusedId()
        // Clear focus from an item that is about to go away while it still exists (the screen reader is told).
        val move = model.update(items, focused, newScreen)
        if (move != null && focused != null) {
            // The old id is gone: tell the helper, so it does not think it still has focus there.
            provider()?.performAction(focused, AccessibilityNodeInfoCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
        }
        helper.invalidateRoot()
        // A moment later, so the screen reader has the new list first (a main-thread handler: works attached or not).
        move?.toId?.let { id -> mainHandler.postDelayed({ if (model.item(id) != null) focusId(id) }, REFOCUS_DELAY_MS) }
    }

    fun focusedId(): Int? = helper.accessibilityFocusedVirtualViewId.takeIf { it != ExploreByTouchHelper.INVALID_ID && it != ExploreByTouchHelper.HOST_ID }
    fun focusedItem(): GameItem? = focusedId()?.let { model.item(it) }

    fun focusKey(key: String): Boolean = model.idOf(key)?.let { focusId(it) } ?: false
    fun focusFirst(): Boolean = model.firstContentId()?.let { focusId(it) } ?: false

    fun focusId(id: Int): Boolean =
        provider()?.performAction(id, AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS, null) ?: false

    /** For tests: the node the screen reader gets for a virtual id (or the host for [ExploreByTouchHelper.HOST_ID]). */
    fun nodeFor(id: Int): AccessibilityNodeInfoCompat? = provider()?.createAccessibilityNodeInfo(id)

    fun performForTest(id: Int, action: Int): Boolean = provider()?.performAction(id, action, null) ?: false

    private fun provider() = helper.getAccessibilityNodeProvider(this)

    companion object { const val REFOCUS_DELAY_MS = 50L }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (helper.dispatchHoverEvent(event)) return true
        // A gap between items: say nothing (and never land on this empty full-screen view).
        return true
    }

    /** Screen pixels of an item → this view's own coordinates. */
    private fun toLocal(b: Box): Rect { getLocationOnScreen(loc); return Rect(b.left - loc[0], b.top - loc[1], b.right - loc[0], b.bottom - loc[1]) }

    private inner class Helper : ExploreByTouchHelper(this@GameSurfaceView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            getLocationOnScreen(loc)
            return model.hit(x.toInt() + loc[0], y.toInt() + loc[1], slopPx) ?: INVALID_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) { virtualViewIds.addAll(model.ids) }

        override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
            val item = model.item(virtualViewId)
            if (item == null) {
                // An item that just went away (the screen reader may still ask once): empty and not visible.
                node.contentDescription = ""
                @Suppress("DEPRECATION") node.setBoundsInParent(Rect(0, 0, 1, 1))
                node.isVisibleToUser = false
                return
            }
            node.className = item.role
            node.contentDescription = item.text
            if (item.hint != null) node.hintText = item.hint
            @Suppress("DEPRECATION") node.setBoundsInParent(toLocal(item.box))
            node.isEnabled = true
            node.isClickable = true
            node.isScreenReaderFocusable = true
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            if (item.longClickable) { node.isLongClickable = true; node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK) }
            for (a in item.actions) node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(a.id, a.label))
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            val item = model.item(virtualViewId) ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> { sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED); cb.onItemClick(item) }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> { sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED); cb.onItemLongClick(item) }
                else -> if (item.actions.any { it.id == action }) cb.onItemAction(item, action) else false
            }
        }

        override fun onPopulateEventForVirtualView(virtualViewId: Int, event: AccessibilityEvent) {
            val item = model.item(virtualViewId)
            event.contentDescription = item?.text ?: ""
            event.className = item?.role ?: "android.view.View"
            if (item != null && event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) cb.onItemFocused(item)
        }
    }
}

/** The window that holds the game layer. Created when game mode shows items, removed when it ends. */
class GameSurface(private val context: Context, private val cb: GameSurfaceView.Callbacks) {
    private val wm get() = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    var view: GameSurfaceView? = null
        private set
    private var params: WindowManager.LayoutParams? = null
    private var area: Box? = null

    val isShown: Boolean get() = view != null

    /** Put the layer over [box] (screen pixels: the game's window, off the system bars), or move it there. */
    fun show(box: Box): GameSurfaceView? {
        val v = view
        if (v != null) {
            if (box != area) {
                val notTouchable = ((params?.flags ?: 0) and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0
                area = box; params = params(box, notTouchable)
                try { wm.updateViewLayout(v, params) } catch (_: Exception) { }
            }
            return v
        }
        return try {
            val nv = GameSurfaceView(context, cb)
            val p = params(box, false)
            wm.addView(nv, p)
            view = nv; params = p; area = box
            nv
        } catch (_: Exception) { null }
    }

    fun hide() {
        view?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } }
        view = null; params = null; area = null
    }

    /** Let touches through to the game (false) while a gesture is sent to it, or take them again (true). */
    fun setTouchable(touchable: Boolean) {
        val v = view; val p = params ?: return
        if (v == null) return
        p.flags = if (touchable) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try { wm.updateViewLayout(v, p) } catch (_: Exception) { }
    }

    /** The layer window's flags, for the diagnostic log ("none" when it is not up). */
    fun flagsText(): String = params?.let { p ->
        "0x" + Integer.toHexString(p.flags) + if ((p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) " (not touchable)" else " (touchable)"
    } ?: "none"

    @SuppressLint("RtlHardcoded") // absolute screen position, never mirrored
    private fun params(box: Box, notTouchable: Boolean): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            box.width, box.height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                (if (notTouchable) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.TOP or Gravity.LEFT // absolute, so right-to-left layouts do not mirror it
        lp.x = box.left; lp.y = box.top
        lp.title = "Hamdel Labels game layer"
        if (Build.VERSION.SDK_INT >= 30) lp.fitInsetsTypes = 0
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return lp
    }
}
