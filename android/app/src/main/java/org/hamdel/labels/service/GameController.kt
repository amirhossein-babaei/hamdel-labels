package org.hamdel.labels.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import org.hamdel.labels.R
import org.hamdel.labels.core.DHash
import org.hamdel.labels.core.GameSection
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.core.RegionLabel
import org.hamdel.labels.ui.GameActivity
import java.util.concurrent.Executors

/**
 * Game mode (حالت بازی) inside the accessibility service.
 *
 *  - Notices when the app in front shows a screen with nothing for the screen reader (one big SurfaceView,
 *    GLSurfaceView, TextureView or UnityPlayer, or no nodes at all), or an app the user marked as a game.
 *  - Recognises the game screen with a dHash of a tiny screenshot (Android 11+, at most one every [SCREENSHOT_MIN_MS],
 *    only while game mode is on and the game is in front; the screenshot is reduced to 64 bits in memory and dropped).
 *  - Shows the labels saved on screen positions as transparent overlays the screen reader reads; a double tap sends a
 *    tap gesture to the game at that place, double tap and hold a long press, and the actions menu has swipes and hold.
 *  - "Read the screen": on-device text recognition of a screenshot when the build has a recognizer (see Ocr.kt).
 * Nothing is sent anywhere.
 */
class GameController(
    private val service: LabelService,
    private val prefs: Prefs,
    private val store: LabelStore,
    private val handler: Handler,
) : GridLayer.Listener {
    private fun now() = SystemClock.elapsedRealtime()
    private val state = GameModeState(::now)
    private val throttle = Throttle(SCREENSHOT_MIN_MS, ::now)
    private val tracker = ScreenTracker()
    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: TextRecognizer? = null
    private var capturing = false
    private var frontPkg: String? = null
    private var screen = Box(0, 0, 1, 1)
    private val poll = Runnable { capture() }
    private val recheck = Runnable { service.scheduleScan(0) }
    private var grid: GridLayer? = null
    private var gridRequest: GridRequest? = null

    /** The last fingerprint of the game screen, and the orientation it was taken in. */
    var lastHash: Long? = null
        private set

    /** The region overlay the screen reader is on, and when (for "edit this label" in the game menu). */
    private var focused: Pair<String, RegionLabel>? = null
    private var focusedAt = 0L

    /** Text found by "Read the screen", shown as overlays until the screen changes or [TEXT_OVERLAY_MS] pass. */
    private var textBlocks: List<TextBlock> = emptyList()
    private var textUntil = 0L

    val activePkg: String? get() = state.activePkg
    val currentScreenId: String? get() = tracker.current

    private fun str(id: Int, vararg args: Any): String = service.localized().getString(id, *args)

    private fun game(pkg: String): GameSection? = store.pack.target("android", pkg)?.game

    // ---------- following the screen ----------

    /**
     * Called on every scan of the windows. Decides whether game mode is on and returns the overlays to show
     * for the app in front (empty when none).
     */
    fun update(windows: List<AccessibilityWindowInfo>, screenBox: Box, screenReaderOn: Boolean, ime: String?): List<OverlaySpec> {
        screen = screenBox
        if (!prefs.gameMode) { change(state.update(null, false, false)); frontPkg = null; return emptyList() }
        val w = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused) }
            ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val root = try { w?.root } catch (_: Exception) { null }
        val pkg = root?.packageName?.toString()
        if (pkg == null) return if (frontPkg != null && frontPkg == activePkg) specs(activePkg!!, windows, w, screenReaderOn) else emptyList()
        frontPkg = pkg
        if (pkg == service.packageName) return emptyList() // our own dialog is in front: keep the state, show nothing
        if (!service.logic.isTarget(pkg, FocusLogic.WINDOW_APPLICATION, ime, prefs.systemWindowPackages)) {
            change(state.update(null, false, false)); return emptyList()
        }
        val forced = pkg in prefs.gameApps
        val detected = !forced && prefs.gameAutoDetect && GameDetector.isGameScreen(summaries(root!!), screenBox)
        change(state.update(pkg, forced, detected))
        handler.removeCallbacks(recheck)
        state.pendingMs.takeIf { it > 0 }?.let { handler.postDelayed(recheck, it + 50) }
        return if (activePkg == pkg) specs(pkg, windows, w, screenReaderOn) else emptyList()
    }

    private fun change(c: GameModeState.Change) {
        when (c) {
            is GameModeState.Change.Entered -> {
                tracker.reset(); lastHash = null; throttle.reset(); clearText(); focused = null
                service.say(str(R.string.game_mode_on_for, org.hamdel.labels.ui.Ui.appLabel(service, c.pkg)))
                handler.removeCallbacks(poll); handler.postDelayed(poll, 300)
            }
            is GameModeState.Change.Left -> stopWatching()
            GameModeState.Change.None -> {}
        }
    }

    private fun stopWatching() {
        handler.removeCallbacks(poll); handler.removeCallbacks(recheck)
        tracker.reset(); lastHash = null; clearText(); focused = null
        hideGrid()
    }

    /** A content change in the game: look at the screen again soon (throttled). */
    fun onContentChanged() {
        if (activePkg == null || frontPkg != activePkg) return
        handler.removeCallbacks(poll); handler.post(poll)
    }

    private fun summaries(root: AccessibilityNodeInfo): List<NodeSummary> {
        val out = ArrayList<NodeSummary>()
        val queue = ArrayDeque<AccessibilityNodeInfo>(); queue.addLast(root)
        while (queue.isNotEmpty() && out.size < 60) {
            val n = queue.removeFirst()
            val r = Rect(); n.getBoundsInScreen(r)
            out += NodeSummary(n.className?.toString(), Box(r.left, r.top, r.right, r.bottom), n.isVisibleToUser,
                !n.text.isNullOrBlank() || !n.contentDescription.isNullOrBlank(), n.isClickable || n.isLongClickable)
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.addLast(it) }
        }
        return out
    }

    private fun specs(pkg: String, windows: List<AccessibilityWindowInfo>, w: AccessibilityWindowInfo?, screenReaderOn: Boolean): List<OverlaySpec> {
        if (!screenReaderOn || grid != null) return emptyList()
        val blocked = if (w != null) WindowScanner.blockedFor(windows, w.layer, service.packageName) else emptyList()
        val minSide = (MIN_SIDE_DP * service.resources.displayMetrics.density).toInt()
        val out = ArrayList<OverlaySpec>()
        for ((r, box) in RegionPlanner.place(game(pkg), tracker.current, screen, blocked, minSide)) {
            out += OverlaySpec(
                key = RegionPlanner.key(pkg, r), desc = RegionPlanner.descriptor(pkg, r), label = r.label,
                hint = if (prefs.speakHint) r.hint?.takeIf { it.isNotBlank() } else null,
                role = if (r.role == "text") "android.widget.TextView" else "android.widget.Button",
                clickable = true, longClickable = true, checkable = false, checked = false,
                box = box, windowId = -1, prevKey = null, nextKey = null, region = r, customActions = actionsFor(r),
            )
        }
        if (textBlocks.isNotEmpty() && now() < textUntil) {
            textBlocks.forEachIndexed { i, b ->
                val place = OverlayGeometry.place(b.box, screen, screen, blocked, minSide, RegionPlanner.MAX_SCREEN_FRACTION) ?: return@forEachIndexed
                val f = RegionGeometry.normalize(place, screen)
                if (f[2] <= 0 || f[3] <= 0) return@forEachIndexed
                val r = RegionLabel("ocr$i", f[0], f[1], f[2], f[3], b.text, role = "text")
                out += OverlaySpec("ocr|$pkg|$i", RegionPlanner.descriptor(pkg, r), b.text, null, "android.widget.TextView",
                    true, false, false, false, place, -1, null, null, region = r,
                    customActions = listOf(CustomAction(R.id.game_action_read_screen, str(R.string.game_read_screen))))
            }
        } else if (textBlocks.isNotEmpty()) clearText()
        return out
    }

    private fun actionsFor(r: RegionLabel): List<CustomAction> {
        val out = ArrayList<CustomAction>()
        r.drag?.let { d ->
            val secs = String.format(java.util.Locale.ROOT, "%.1f", d.durationMs / 1000.0)
            for (dir in d.directions) out += CustomAction(DIRECTION_ACTIONS.getValue(dir), str(R.string.game_swipe_action, str(DIRECTION_NAMES.getValue(dir)), secs))
            out += CustomAction(R.id.game_action_hold, str(R.string.game_hold_action, secs))
        }
        out += CustomAction(R.id.game_action_read_screen, str(R.string.game_read_screen))
        return out
    }

    // ---------- screenshots and screen recognition ----------

    private fun capture() {
        val pkg = activePkg ?: return
        if (Build.VERSION.SDK_INT < 30) return // no screenshots before Android 11: labels for every screen still work
        if (frontPkg != pkg || grid != null) { handler.postDelayed(poll, POLL_MS); return }
        if (capturing) return
        val wait = throttle.waitMs()
        if (wait > 0) { handler.postDelayed(poll, wait); return }
        throttle.mark(); capturing = true
        shoot { bmp ->
            val hash = bmp?.let { thumbHash(it) }
            handler.post {
                capturing = false
                if (hash != null && activePkg == pkg) onHash(pkg, hash)
                if (activePkg == pkg) { handler.removeCallbacks(poll); handler.postDelayed(poll, POLL_MS) }
            }
        }
    }

    /** Take a screenshot (Android 11+) and hand a software bitmap to [done] on the worker thread (null on failure). */
    private fun shoot(done: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { done(null); return }
        try { Api30.shoot(service, worker, done) } catch (_: Throwable) { done(null) }
    }

    private fun thumbHash(full: Bitmap): Long? = try {
        val small = Bitmap.createScaledBitmap(full, THUMB_W, THUMB_H, true)
        val px = IntArray(THUMB_W * THUMB_H)
        small.getPixels(px, 0, THUMB_W, 0, 0, THUMB_W, THUMB_H)
        if (small !== full) small.recycle()
        DHash.of(px, THUMB_W, THUMB_H)
    } catch (_: Throwable) { null } finally { full.recycle() }

    private fun onHash(pkg: String, hash: Long) {
        lastHash = hash
        val g = game(pkg)
        val match = RegionPlanner.recognise(g, hash, RegionGeometry.orientationOf(screen))
        if (!tracker.observe(match?.id)) return
        clearText()
        service.scheduleScan(0)
        if (!prefs.announceGameScreens) return
        when {
            match != null -> match.name?.takeIf { it.isNotBlank() }?.let { service.say(it) }
            !g?.screens.isNullOrEmpty() -> service.say(str(R.string.game_unknown_screen))
        }
    }

    /** The saved screen is renamed or a label was saved: recognise again. */
    fun onStoreChanged() {
        if (activePkg == null) return
        tracker.reset(); throttle.reset(); onContentChanged(); service.scheduleScan(0)
    }

    // ---------- the overlays ----------

    fun onRegionFocused(spec: OverlaySpec) {
        val r = spec.region ?: return
        if (!r.id.startsWith("ocr")) { focused = spec.desc.packageName to r; focusedAt = now() }
    }

    fun tap(spec: OverlaySpec): Boolean {
        val (x, y) = RegionGeometry.center(spec.box)
        return gesture(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, TAP_MS)
    }

    fun longPress(spec: OverlaySpec): Boolean {
        val (x, y) = RegionGeometry.center(spec.box)
        return gesture(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, LONG_PRESS_MS)
    }

    fun customAction(spec: OverlaySpec, id: Int): Boolean {
        if (id == R.id.game_action_read_screen) { readScreen(); return true }
        val r = spec.region ?: return false
        val d = r.drag ?: return false
        val c = RegionGeometry.center(spec.box)
        if (id == R.id.game_action_hold) return gesture(Path().apply { moveTo(c.first.toFloat(), c.second.toFloat()) }, d.durationMs.toLong())
        val dir = DIRECTION_ACTIONS.entries.firstOrNull { it.value == id }?.key ?: return false
        val (ex, ey) = GestureMath.dragEnd(c, dir, d.distance, screen)
        return gesture(Path().apply { moveTo(c.first.toFloat(), c.second.toFloat()); lineTo(ex.toFloat(), ey.toFloat()) }, d.durationMs.toLong())
    }

    /**
     * Send a gesture to the game. Our overlays sit on top of it, so they let touches through while it runs
     * (they stay on screen, and the screen reader stays on the same label).
     */
    private fun gesture(path: Path, durationMs: Long): Boolean {
        val g = try {
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(1, GestureDescription.getMaxGestureDuration()))).build()
        } catch (_: Exception) { return false }
        service.overlays.setAllTouchable(false)
        val restore = Runnable { service.overlays.setAllTouchable(true); onContentChanged() }
        handler.postDelayed({
            val cb = object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) { handler.postDelayed(restore, 150) }
                override fun onCancelled(gestureDescription: GestureDescription?) { handler.post(restore) }
            }
            val ok = try { service.dispatchGesture(g, cb, handler) } catch (_: Exception) { false }
            if (!ok) handler.post(restore)
        }, TOUCH_THROUGH_DELAY_MS)
        return true
    }

    // ---------- "Label this" in a game: the game menu ----------

    /** True when "Label this" was meant for a game (the game menu opened, or the user was told how to turn game mode on). */
    fun handleLabelThis(): Boolean {
        val root = try { service.rootInActiveWindow } catch (_: Exception) { null }
        val pkg = root?.packageName?.toString() ?: frontPkg ?: return false
        if (pkg == service.packageName || !service.logic.isTarget(pkg, null, null, prefs.systemWindowPackages)) return false
        val last = service.lastTarget
        // The user was on a real control of this app: that is what "Label this" names (not a game place).
        val onControl = last != null && last.packageName == pkg && !GameDetector.isSurface(last.className)
        val noTree = root != null && GameDetector.isGameScreen(summaries(root), screen)
        if (!prefs.gameMode) {
            if (noTree && !onControl) { service.say(str(R.string.game_mode_is_off)); return true }
            return false
        }
        if (activePkg != pkg && pkg !in prefs.gameApps && !(noTree && !onControl)) return false
        openMenu(pkg)
        return true
    }

    private fun openMenu(pkg: String) {
        val f = focused?.takeIf { it.first == pkg && now() - focusedAt < FOCUS_MEMORY_MS }?.second
        val intent = GameActivity.menuIntent(service, pkg, lastHash?.let { DHash.toHex(it) }, RegionGeometry.orientationOf(screen),
            tracker.current.takeIf { activePkg == pkg }, f?.id)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        service.startActivity(intent)
    }

    // ---------- the placement grid ----------

    data class GridRequest(val pkg: String, val hashHex: String?, val orientation: String, val screenId: String?)

    /** Show the grid over the game (called by the game menu after it closed). */
    fun startGrid(req: GridRequest) {
        hideGrid()
        gridRequest = req
        val placed = RegionPlanner.place(game(req.pkg), req.screenId, screen, emptyList(), 1)
        val g = GridLayer(service, screen, this)
        grid = g
        service.scanNow() // takes the region overlays away while the grid is up
        g.show(placed)
        service.say(str(R.string.grid_shown))
    }

    private fun hideGrid() { grid?.hide(); grid = null }

    override fun onCellChosen(box: Box) {
        val req = gridRequest ?: return
        hideGrid()
        service.scheduleScan(0)
        val f = RegionGeometry.normalize(box, screen)
        val intent = GameActivity.nameIntent(service, req.pkg, f, req.orientation, req.hashHex, req.screenId, null)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        service.startActivity(intent)
    }

    override fun onGridClosed() {
        hideGrid()
        service.scheduleScan(0)
        service.say(str(R.string.grid_closed))
    }

    override fun gridString(id: Int, vararg args: Any): String = str(id, *args)

    override fun gridParts(): List<String> = service.localized().resources.getStringArray(R.array.grid_parts).toList()

    // ---------- reading the screen ----------

    /** From the quick settings tile: close the panel first, so the screenshot shows the app. */
    fun readScreenFromTile() {
        if (Build.VERSION.SDK_INT >= 31) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        } else {
            try {
                @Suppress("DEPRECATION") val close = Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                service.sendBroadcast(close)
            } catch (_: Exception) { }
        }
        handler.postDelayed({ readScreen() }, SHADE_CLOSE_MS)
    }

    fun readScreen() {
        if (Build.VERSION.SDK_INT < 30) { service.say(str(R.string.ocr_needs_android11)); return }
        val rec = recognizer ?: TextRecognizers.create(service).also { recognizer = it }
        if (!rec.available) { service.say(str(R.string.ocr_not_in_build)); return }
        service.say(str(R.string.ocr_reading))
        val pkg = frontPkg
        shoot { bmp ->
            if (bmp == null) { handler.post { service.say(str(R.string.ocr_failed)) }; return@shoot }
            rec.recognize(bmp) { blocks ->
                handler.post {
                    bmp.recycle()
                    when {
                        blocks == null -> service.say(str(R.string.ocr_failed))
                        blocks.isEmpty() -> service.say(str(R.string.ocr_none))
                        else -> {
                            val sorted = ReadingOrder.sort(blocks)
                            service.say(sorted.joinToString("\n") { it.text })
                            if (pkg != null && pkg == activePkg) { textBlocks = sorted; textUntil = now() + TEXT_OVERLAY_MS; service.scheduleScan(0) }
                        }
                    }
                }
            }
        }
    }

    private fun clearText() { if (textBlocks.isNotEmpty()) { textBlocks = emptyList(); service.scheduleScan(0) } }

    fun release() {
        stopWatching()
        state.reset()
        recognizer?.close(); recognizer = null
        worker.shutdownNow()
    }

    @android.annotation.TargetApi(30)
    private object Api30 {
        fun shoot(service: AccessibilityService, worker: java.util.concurrent.Executor, done: (Bitmap?) -> Unit) {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val bmp = try {
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.let { hw ->
                            val sw = hw.copy(Bitmap.Config.ARGB_8888, false); hw.recycle(); sw
                        }
                    } catch (_: Throwable) { null } finally { buffer.close() }
                    done(bmp)
                }
                override fun onFailure(errorCode: Int) { done(null) }
            })
        }
    }

    companion object {
        /** Never more than one screenshot this often (Android itself refuses more than about three a second). */
        const val SCREENSHOT_MIN_MS = 700L
        /** Look again this often while a game is in front, since games rarely report their own changes. */
        const val POLL_MS = 1500L
        const val THUMB_W = 72
        const val THUMB_H = 64
        const val TAP_MS = 60L
        const val LONG_PRESS_MS = 800L
        const val TOUCH_THROUGH_DELAY_MS = 80L
        const val SHADE_CLOSE_MS = 900L
        const val TEXT_OVERLAY_MS = 60_000L
        const val FOCUS_MEMORY_MS = 60_000L
        const val MIN_SIDE_DP = 24

        val DIRECTION_ACTIONS = mapOf(
            "up" to R.id.game_action_swipe_up, "down" to R.id.game_action_swipe_down,
            "left" to R.id.game_action_swipe_left, "right" to R.id.game_action_swipe_right,
        )
        val DIRECTION_NAMES = mapOf(
            "up" to R.string.dir_up, "down" to R.string.dir_down, "left" to R.string.dir_left, "right" to R.string.dir_right,
        )
    }
}
