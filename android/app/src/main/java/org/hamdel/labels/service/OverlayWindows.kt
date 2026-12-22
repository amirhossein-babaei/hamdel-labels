package org.hamdel.labels.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import org.hamdel.labels.core.NodeDescriptor

/**
 * The transparent view placed over an unlabeled control. The screen reader sees it as a button (or switch,
 * check box ...) named with the saved label. A double tap clicks the real control; double tap and hold
 * long-clicks it. It draws nothing.
 */
@SuppressLint("ViewConstructor")
class LabelOverlayView(context: Context, spec: OverlaySpec, private val cb: Callbacks) : View(context) {
    interface Callbacks {
        fun onOverlayClick(spec: OverlaySpec): Boolean
        fun onOverlayLongClick(spec: OverlaySpec): Boolean
        fun onOverlayFocused(spec: OverlaySpec)
        fun onOverlayUnfocused(spec: OverlaySpec)
        /** One of the spec's [OverlaySpec.customActions] was chosen in the screen reader's actions menu. */
        fun onOverlayCustomAction(spec: OverlaySpec, actionId: Int): Boolean = false
    }

    var spec: OverlaySpec = spec
        private set

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
        setOnClickListener { cb.onOverlayClick(this.spec) }
        setOnLongClickListener { cb.onOverlayLongClick(this.spec) }
        apply(spec)
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val s = this@LabelOverlayView.spec
                info.className = s.role
                info.contentDescription = s.label
                if (Build.VERSION.SDK_INT >= 26 && s.hint != null) info.hintText = s.hint
                info.isCheckable = s.checkable
                info.isChecked = s.checked
                info.isEnabled = true
                info.isClickable = true
                if (!info.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                if (s.longClickable) {
                    info.isLongClickable = true
                    if (!info.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK))
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
                } else {
                    info.isLongClickable = false
                    info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
                }
                for (a in s.customActions) info.addAction(AccessibilityNodeInfo.AccessibilityAction(a.id, a.label))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val s = this@LabelOverlayView.spec
                if (s.customActions.any { it.id == action }) return cb.onOverlayCustomAction(s, action)
                val r = super.performAccessibilityAction(host, action, args)
                when (action) {
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> cb.onOverlayFocused(this@LabelOverlayView.spec)
                    AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> cb.onOverlayUnfocused(this@LabelOverlayView.spec)
                }
                return r
            }
        }
    }

    fun apply(s: OverlaySpec) {
        spec = s
        contentDescription = s.label
        isClickable = true
        isLongClickable = s.longClickable
    }
}

/** Shows overlays as accessibility-overlay windows. */
class WindowOverlayHost(private val context: Context, private val cb: LabelOverlayView.Callbacks) : OverlayHost {
    private val wm get() = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    override fun add(spec: OverlaySpec): Any? = try {
        val v = LabelOverlayView(context, spec, cb)
        wm.addView(v, params(spec))
        v
    } catch (_: Exception) { null }

    override fun update(handle: Any, spec: OverlaySpec) {
        val v = handle as LabelOverlayView
        val moved = v.spec.box != spec.box
        v.apply(spec)
        if (moved) try { wm.updateViewLayout(v, params(spec)) } catch (_: Exception) { }
    }

    override fun remove(handle: Any) { try { wm.removeViewImmediate(handle as View) } catch (_: Exception) { } }

    override fun focus(handle: Any): Boolean =
        (handle as View).performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)

    override fun setTouchable(handle: Any, touchable: Boolean) {
        val v = handle as LabelOverlayView
        val lp = params(v.spec)
        if (!touchable) lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try { wm.updateViewLayout(v, lp) } catch (_: Exception) { }
    }

    companion object {
        /** Window exactly over [OverlaySpec.box], in screen pixels; touches outside it go to the app below. */
        fun params(spec: OverlaySpec): WindowManager.LayoutParams {
            val lp = WindowManager.LayoutParams(
                spec.box.width, spec.box.height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            lp.gravity = Gravity.TOP or Gravity.LEFT // absolute, so right-to-left layouts do not mirror it
            lp.x = spec.box.left; lp.y = spec.box.top
            lp.title = "Hamdel Labels overlay"
            if (Build.VERSION.SDK_INT >= 30) lp.fitInsetsTypes = 0
            if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            return lp
        }
    }
}

/**
 * Fallback when no overlay can be placed: the screen reader announces the label. The announcement comes
 * from a tiny invisible view of ours (the screen reader speaks announcements from views reliably), or from
 * the accessibility manager when the view cannot be shown.
 */
class Announcer(private val context: Context) {
    private var view: View? = null

    fun announce(text: String) {
        val v = view ?: create()
        if (v != null && v.isAttachedToWindow) { v.announceForAccessibility(text); return }
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        if (!am.isEnabled) return
        @Suppress("DEPRECATION")
        val ev = if (Build.VERSION.SDK_INT >= 30) AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
                 else AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        ev.packageName = context.packageName
        ev.className = javaClass.name
        ev.text.add(text)
        try { am.sendAccessibilityEvent(ev) } catch (_: IllegalStateException) { }
    }

    private fun create(): View? = try {
        val v = View(context)
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        v.isFocusable = false
        val lp = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSPARENT)
        lp.gravity = Gravity.TOP or Gravity.LEFT
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, lp)
        view = v; v
    } catch (_: Exception) { null }

    fun release() {
        view?.let { try { (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(it) } catch (_: Exception) { } }
        view = null
    }
}

/** Reads windows into [ScanNode] lists, with the same descriptors the focus handling builds. */
object WindowScanner {
    const val MAX_NODES = 2500
    const val MAX_DEPTH = 60

    class Result(val nodes: List<ScanNode>, val infos: List<AccessibilityNodeInfo>)

    private fun own(n: AccessibilityNodeInfo?) = (n?.text ?: n?.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    fun box(n: AccessibilityNodeInfo): Box { val r = Rect(); n.getBoundsInScreen(r); return Box(r.left, r.top, r.right, r.bottom) }

    /** Depth-first, in the order the screen reader reads. indexPath and nearText follow LabelService.describe(). */
    fun scan(root: AccessibilityNodeInfo, pkg: String): Result {
        val nodes = ArrayList<ScanNode>(); val infos = ArrayList<AccessibilityNodeInfo>()
        class Item(val n: AccessibilityNodeInfo, val parent: Int, val path: List<Int>, val near: String?)
        val stack = ArrayDeque<Item>()
        stack.addLast(Item(root, -1, emptyList(), null))
        while (stack.isNotEmpty() && nodes.size < MAX_NODES) {
            val it = stack.removeLast()
            val n = it.n
            val desc = NodeDescriptor(
                packageName = pkg,
                resourceId = n.viewIdResourceName?.takeIf { s -> s.isNotBlank() },
                className = n.className?.toString(),
                text = n.text?.toString()?.takeIf { s -> s.isNotBlank() },
                contentDescription = n.contentDescription?.toString()?.takeIf { s -> s.isNotBlank() },
                indexPath = if (it.path.isEmpty()) "0" else it.path.joinToString("/"),
                nearText = it.near,
            )
            val idx = nodes.size
            nodes += ScanNode(desc, box(n), it.parent, n.isVisibleToUser, n.isClickable, n.isLongClickable,
                n.isFocusable || n.isScreenReaderFocusableCompat(), n.isCheckable, n.isChecked)
            infos += n
            if (it.path.size >= MAX_DEPTH) continue
            val kids = (0 until n.childCount).map { i -> n.getChild(i) }
            val texts = kids.map { k -> own(k) }
            for (i in kids.indices.reversed()) {
                val k = kids[i] ?: continue
                val near = (texts.withIndex().firstOrNull { (j, t) -> j != i && t != null }?.value ?: own(n))?.take(60)
                stack.addLast(Item(k, idx, it.path + i, near))
            }
        }
        return Result(nodes, infos)
    }

    private fun AccessibilityNodeInfo.isScreenReaderFocusableCompat(): Boolean =
        Build.VERSION.SDK_INT >= 28 && isScreenReaderFocusable

    /** Areas an overlay in a window of [layer] must stay off: bars, keyboard, other overlays, windows above. */
    fun blockedFor(windows: List<AccessibilityWindowInfo>, layer: Int, ownPackage: String): List<Box> = windows.mapNotNull { w ->
        val type = w.type
        val above = type == AccessibilityWindowInfo.TYPE_APPLICATION && w.layer > layer
        val bar = type == AccessibilityWindowInfo.TYPE_SYSTEM || type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER || type == 6 /* magnification overlay */
        val otherOverlay = type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
            (try { w.root?.packageName?.toString() } catch (_: Exception) { null }) != ownPackage
        if (above || bar || otherOverlay) { val r = Rect(); w.getBoundsInScreen(r); Box(r.left, r.top, r.right, r.bottom) } else null
    }
}

/** Clicks or long-clicks the real control (or its nearest parent that takes the action). False when it is gone. */
object NodeClicker {
    fun perform(node: AccessibilityNodeInfo, action: Int): Boolean {
        if (!node.refresh()) return false
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            val takes = if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) cur.isLongClickable else cur.isClickable
            if (takes && cur.performAction(action)) return true
            cur = try { cur.parent } catch (_: Exception) { null }
            depth++
        }
        return node.performAction(action)
    }
}
