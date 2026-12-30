package org.hamdel.labels.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import org.hamdel.labels.R
import org.hamdel.labels.core.RegionLabel

/**
 * The placement grid of game mode: an invisible full-screen layer split into [PlacementGrid.COLS] x [PlacementGrid.ROWS]
 * cells, each one a named element for the screen reader ("Row 2, column 3", plus the labels already there).
 * Explore by touch or swipe through the cells; double tap = label this place; double tap and hold = split this
 * cell into 3 x 3 smaller parts. "Cancel" is in the actions menu of every cell; the grid also closes by itself
 * after [TIMEOUT_MS].
 *
 * Why a grid and not "the point under the finger": while TalkBack explores by touch, an accessibility service is
 * not told where the finger is (the game's single surface is all TalkBack reports). A grid of real elements works
 * the same with touch exploration and with swipes, on every Android version.
 */
class GridLayer(
    private val context: Context,
    private val screen: Box,
    private val listener: Listener,
    /** Tap mode ("Screen grid" of the automatic layer): double tap = tap the game in that cell; labeling is in the actions menu. */
    private val tapMode: Boolean = false,
) {
    interface Listener {
        /** Label this place. */
        fun onCellChosen(box: Box)
        /** Tap mode: tap the game in the middle of this cell (the grid stays). */
        fun onCellTap(box: Box) {}
        fun onGridClosed()
        fun gridString(id: Int, vararg args: Any): String
        /** "top left" ... "bottom right", in the app's language. */
        fun gridParts(): List<String>
    }

    private val handler = Handler(Looper.getMainLooper())
    private val wm get() = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: FrameLayout? = null
    private var placed: List<Pair<RegionLabel, Box>> = emptyList()
    private val timeout = Runnable { listener.onGridClosed() }

    /** Put the grid up. False when its window could not be added (then nothing is shown). */
    fun show(placed: List<Pair<RegionLabel, Box>>): Boolean {
        this.placed = placed
        val r = FrameLayout(context)
        r.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        try { wm.addView(r, params()) } catch (_: Exception) { return false }
        root = r
        // Numbers as Int: the app's language formats them (Persian digits in Persian).
        fill(PlacementGrid.cells(screen).map { c ->
            Triple(c.box, listener.gridString(R.string.grid_cell, c.row + 1, c.col + 1), true)
        })
        return true
    }

    /** Split one cell into 3 x 3 smaller parts named "top left" ... "bottom right". */
    private fun zoom(area: Box) {
        val names = listener.gridParts()
        val parts = PlacementGrid.cells(area, PlacementGrid.ZOOM, PlacementGrid.ZOOM)
        fill(parts.mapIndexed { i, c -> Triple(c.box, listener.gridString(R.string.grid_part, names.getOrElse(i) { (i + 1).toString() }), false) })
    }

    // Gravity.LEFT on purpose: cells sit at absolute screen positions, which must not mirror in right-to-left layouts.
    @android.annotation.SuppressLint("RtlHardcoded")
    private fun fill(cells: List<Triple<Box, String, Boolean>>) {
        val r = root ?: return
        r.removeAllViews()
        var first: View? = null
        for ((box, name, canZoom) in cells) {
            val here = PlacementGrid.labelsIn(box, placed)
            val text = if (here.isEmpty()) name else listener.gridString(R.string.grid_cell_with, name, here.joinToString("، "))
            val v = cell(box, text, canZoom)
            val lp = FrameLayout.LayoutParams(box.width, box.height)
            lp.leftMargin = box.left - screen.left; lp.topMargin = box.top - screen.top
            lp.gravity = Gravity.TOP or Gravity.LEFT
            r.addView(v, lp)
            if (first == null) first = v
        }
        restartTimeout()
        first?.let { f -> handler.postDelayed({ f.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 400) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun cell(box: Box, name: String, canZoom: Boolean): View {
        val v = View(context)
        v.contentDescription = name
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        v.isFocusable = true
        v.setOnClickListener { restartTimeout(); if (tapMode) listener.onCellTap(box) else listener.onCellChosen(box) }
        if (canZoom) v.setOnLongClickListener { zoom(box); true }
        v.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.game_action_cancel_grid, listener.gridString(R.string.grid_cancel)))
                if (canZoom) info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.game_action_zoom, listener.gridString(R.string.grid_zoom)))
                if (tapMode) info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.game_action_label_here, listener.gridString(R.string.grid_label_here)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                restartTimeout()
                return when (action) {
                    R.id.game_action_cancel_grid -> { listener.onGridClosed(); true }
                    R.id.game_action_zoom -> { if (canZoom) zoom(box); canZoom }
                    R.id.game_action_label_here -> { listener.onCellChosen(box); true }
                    else -> super.performAccessibilityAction(host, action, args)
                }
            }
        }
        return v
    }

    private fun restartTimeout() { handler.removeCallbacks(timeout); handler.postDelayed(timeout, TIMEOUT_MS) }

    /** Let touches through (false) while a tap is sent to the game under the grid, then take them again. */
    fun setTouchable(touchable: Boolean) {
        val r = root ?: return
        val lp = r.layoutParams as? WindowManager.LayoutParams ?: return
        lp.flags = if (touchable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try { wm.updateViewLayout(r, lp) } catch (_: Exception) { }
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        root?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } }
        root = null
    }

    @android.annotation.SuppressLint("RtlHardcoded") // absolute screen position, never mirrored
    private fun params(): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            screen.width, screen.height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.TOP or Gravity.LEFT
        lp.x = screen.left; lp.y = screen.top
        lp.title = if (tapMode) "Hamdel Labels screen grid" else "Hamdel Labels game grid"
        if (Build.VERSION.SDK_INT >= 30) lp.fitInsetsTypes = 0
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return lp
    }

    companion object {
        const val TIMEOUT_MS = 90_000L
    }
}
