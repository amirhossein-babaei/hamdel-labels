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
 *  - Switches on for an app the user marked as a game ("Game mode for this app"), or by itself only on sure signs of
 *    a game (GameDetector.isAutoGame: a game engine's surface such as Unity's "Game view", or an app whose system
 *    category is "game" showing nothing to read). Video, camera, maps, loading screens and apps without accessibility
 *    never switch it on by themselves.
 *  - Recognises the game screen with a dHash of a tiny screenshot (Android 11+, at most one every [SCREENSHOT_MIN_MS],
 *    only while game mode is on and the game is in front; the screenshot is reduced to 64 bits in memory and dropped).
 *  - Shows everything on the game screen as ONE layer (GameSurface.kt): one accessibility overlay window whose virtual
 *    children are the items, so TalkBack swipes go item by item through all of them in reading order, like in a normal
 *    app, and touch exploration lands on the item under the finger. Items: the labels saved on screen positions, and
 *    (the automatic layer) each word, line or single letter read from the screen with on-device text recognition
 *    (Tesseract, Persian + English, see Ocr.kt / OcrPipeline.kt), then "Submit word" (while letters are picked),
 *    "Read the screen again" and "Screen grid" at the end. The user's own labels win where they overlap.
 *  - A double tap sends a tap gesture to the game at the item (the layer lets touches through while it runs), double
 *    tap and hold a long press, and the actions menu has swipes, hold, build a word, read again and the grid.
 *  - "Read the screen": the same reading on request, also spoken aloud (also from the Quick Settings tile, with game
 *    mode off: then it reads the app in front once and says it).
 *  - Screenshots and text are read on the phone, kept in memory only, and dropped. Nothing is sent anywhere.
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

    // ---------- the game layer (one window, all items) ----------
    private val surface = GameSurface(service, object : GameSurfaceView.Callbacks {
        override fun onItemClick(item: GameItem) = click(item)
        override fun onItemLongClick(item: GameItem) = longClick(item)
        override fun onItemAction(item: GameItem, actionId: Int) = customAction(item, actionId)
        override fun onItemFocused(item: GameItem) = itemFocused(item)
    })
    /** The Android version the touch rules follow (tests set an older one). */
    internal var apiLevel: Int = Build.VERSION.SDK_INT
    /** Tests: receives the gestures instead of the system (done(true) = completed; return false = could not be sent). */
    var dispatchOverride: ((Any, (Boolean) -> Unit) -> Boolean)? = null
    /** The items last given to the layer (to skip identical updates, which would make the screen reader re-read). */
    private var shownItems: List<GameItem> = emptyList()
    /** The next update of the layer comes from a reading that found a new screen (focus may go to the first item). */
    private var nextIsNewScreen = false
    /** The touch exploration passthrough region in effect is the one we set (and only then do we clear it). */
    private var ownPassthrough = false
    /** "Is this app a game?" by its system category, per package (asked once). */
    private val gameApps = HashMap<String, Boolean>()
    private val passThrough = PassThroughGesture(object : PassThroughGesture.Port {
        override fun setTouchable(touchable: Boolean, applied: () -> Unit) {
            surface.setTouchable(touchable)
            grid?.setTouchable(touchable)
            GameDiag.log("layer", (if (touchable) "touchable again" else "not touchable") + ", flags=" + surface.flagsText() +
                (grid?.let { ", grid up" } ?: ""))
            // The window manager has the change; wait two frames so the input system has it too.
            try {
                val ch = android.view.Choreographer.getInstance()
                ch.postFrameCallback { ch.postFrameCallback { applied() } }
            } catch (_: Exception) { handler.postDelayed({ applied() }, 40) }
        }
        override fun passthrough(box: Box?) {
            if (Build.VERSION.SDK_INT < 30) return
            // Android keeps one passthrough region per display, shared by every accessibility service, and cannot
            // tell us what is in it. So: set it only while touch exploration is on (otherwise our touch reaches the
            // game anyway), and clear it only if we set it ourselves, right after our own gesture.
            if (box != null && !service.screenReaderOn()) return
            if (box == null && !ownPassthrough) return
            try { Api30.passthrough(service, box); ownPassthrough = box != null }
            catch (e: Throwable) { GameDiag.log("gesture", "passthrough failed: ${e.javaClass.simpleName}") }
        }
        override fun dispatch(gesture: Any, done: (Boolean) -> Unit): Boolean {
            dispatchOverride?.let { return it(gesture, done) }
            val cb = object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) { done(true) }
                override fun onCancelled(gestureDescription: GestureDescription?) { done(false) }
            }
            return try { service.dispatchGesture(gesture as GestureDescription, cb, handler) } catch (_: Exception) { false }
        }
        override fun later(ms: Long, r: () -> Unit) { handler.postDelayed({ r() }, ms) }
        override fun result(result: PassThroughGesture.Result, attempt: Int) {
            GameDiag.log("gesture", "${result.name.lowercase()} (attempt $attempt, screen reader ${if (service.screenReaderOn()) "on" else "off"}, api ${Build.VERSION.SDK_INT})")
            when (result) {
                PassThroughGesture.Result.FAILED -> service.say(str(R.string.touch_failed))
                PassThroughGesture.Result.SENT -> if (prefs.announceTouchResult) service.say(str(R.string.touch_sent))
                else -> if (prefs.announceTouchResult) service.say(str(R.string.touch_cancelled))
            }
        }
    })

    // ---------- the automatic layer ----------
    private val ocrWorker = Executors.newSingleThreadExecutor()
    private val readPolicy = AutoReadPolicy(::now)
    private val readQueue = ReadQueue()
    /** Why the queued reading was asked for (a manual request is spoken aloud). */
    private var queuedReason: Reason? = null
    private var autoItems: List<AutoItem> = emptyList()
    private var autoKeys: List<String> = emptyList()
    private var autoPkg: String? = null
    /** Focus the first item once the first reading after game mode started is on screen. */
    private var focusFirstAfterRead = false
    /** The layer's next update moves focus to its first item (set by the first reading). */
    private var focusFirstNow = false
    private val word = WordBuilder()
    /** "Word building mode": a double tap on an item adds it to the word instead of tapping the game. */
    private var wordMode = false
    private val readAfterAction = Runnable { requestRead(Reason.AFTER_ACTION) }

    enum class Reason { FIRST, CHANGE, AFTER_ACTION, MANUAL }

    /** The last fingerprint of the game screen, and the orientation it was taken in. */
    var lastHash: Long? = null
        private set

    /** The region overlay the screen reader is on, and when (for "edit this label" in the game menu). */
    private var focused: Pair<String, RegionLabel>? = null
    private var focusedAt = 0L

    val activePkg: String? get() = state.activePkg
    val currentScreenId: String? get() = tracker.current

    private fun str(id: Int, vararg args: Any): String = service.localized().getString(id, *args)
    private fun plural(id: Int, n: Int): String = service.localized().resources.getQuantityString(id, n, n)

    private fun game(pkg: String): GameSection? = store.pack.target("android", pkg)?.game

    // ---------- following the screen ----------

    /**
     * Called on every scan of the windows. Decides whether game mode is on and shows the game layer with the items of
     * the game in front (or takes it away).
     */
    fun update(windows: List<AccessibilityWindowInfo>, screenBox: Box, screenReaderOn: Boolean, ime: String?) {
        screen = screenBox
        if (!prefs.gameMode) { change(state.update(null, false, false)); frontPkg = null; hideSurface(); return }
        val w = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused) }
            ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val root = try { w?.root } catch (_: Exception) { null }
        val pkg = root?.packageName?.toString()
        if (pkg == null) { if (frontPkg != null && frontPkg == activePkg) render(activePkg!!, windows, w, screenReaderOn) else hideSurface(); return }
        frontPkg = pkg
        if (pkg == service.packageName) { hideSurface(); return } // our own dialog is in front: keep the state, show nothing
        if (!service.logic.isTarget(pkg, FocusLogic.WINDOW_APPLICATION, ime, prefs.systemWindowPackages)) {
            change(state.update(null, false, false)); hideSurface(); return
        }
        val forced = pkg in prefs.gameApps
        val detected = !forced && prefs.gameAutoDetect && GameDetector.isAutoGame(summaries(root!!), screenBox, isGameApp(pkg))
        change(state.update(pkg, forced, detected))
        handler.removeCallbacks(recheck)
        state.pendingMs.takeIf { it > 0 }?.let { handler.postDelayed(recheck, it + 50) }
        if (activePkg == pkg) render(pkg, windows, w, screenReaderOn) else hideSurface()
    }

    /** The app says it is a game: its category in the system (set by the developer, Android 8+) is "game". */
    private fun isGameApp(pkg: String): Boolean = gameApps.getOrPut(pkg) {
        try {
            @Suppress("DEPRECATION")
            val ai = service.packageManager.getApplicationInfo(pkg, 0)
            (Build.VERSION.SDK_INT >= 26 && ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME) ||
                @Suppress("DEPRECATION") (ai.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME != 0)
        } catch (_: Exception) { false }
    }

    private fun change(c: GameModeState.Change) {
        when (c) {
            is GameModeState.Change.Entered -> {
                GameDiag.log("detect", "game mode on: ${c.pkg} (${if (c.pkg in prefs.gameApps) "marked as game" else "detected"}), screen $screen")
                tracker.reset(); lastHash = null; throttle.reset(); focused = null
                resetAuto(); focusFirstAfterRead = true
                service.say(str(R.string.game_mode_on_for, org.hamdel.labels.ui.Ui.appLabel(service, c.pkg)))
                handler.removeCallbacks(poll); handler.postDelayed(poll, 300)
            }
            is GameModeState.Change.Left -> { GameDiag.log("detect", "game mode off"); stopWatching() }
            GameModeState.Change.None -> {}
        }
    }

    private fun stopWatching() {
        handler.removeCallbacks(poll); handler.removeCallbacks(recheck)
        tracker.reset(); lastHash = null; focused = null
        resetAuto()
        hideGrid()
        hideSurface()
    }

    private fun resetAuto() {
        handler.removeCallbacks(readAfterAction)
        readQueue.cancel(); queuedReason = null
        readPolicy.reset()
        autoItems = emptyList(); autoKeys = emptyList(); autoPkg = null
        word.clear(); wordMode = false; focusFirstAfterRead = false; focusFirstNow = false; nextIsNewScreen = false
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
            val label = n.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: n.text?.toString()
            out += NodeSummary(n.className?.toString(), Box(r.left, r.top, r.right, r.bottom), n.isVisibleToUser,
                !label.isNullOrBlank(), n.isClickable || n.isLongClickable, label, n.childCount)
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.addLast(it) }
        }
        return out
    }

    /** Put the game layer over the game with every item of this screen, or take it away. */
    private fun render(pkg: String, windows: List<AccessibilityWindowInfo>, w: AccessibilityWindowInfo?, screenReaderOn: Boolean) {
        if (!screenReaderOn || grid != null || w == null) { hideSurface(); return }
        // Another window on top of the game (a dialog of another app, the keyboard): the user works there, so the layer
        // steps aside instead of covering it.
        val covered = windows.any { o -> o.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            (o.type == AccessibilityWindowInfo.TYPE_APPLICATION && o.layer > w.layer && o.id != w.id) ||
            // the notification shade or quick settings pulled down (bigger than a bar)
            (o.type == AccessibilityWindowInfo.TYPE_SYSTEM && run { val r = Rect(); o.getBoundsInScreen(r); r.width().toLong() * r.height() * 3 > screen.area })
        }
        if (covered) { if (surface.isShown) GameDiag.log("layer", "stepped aside: another window on top"); hideSurface(); return }
        val blocked = WindowScanner.blockedFor(windows, w.layer, service.packageName)
        val bars = windows.filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }.map { o -> val r = Rect(); o.getBoundsInScreen(r); Box(r.left, r.top, r.right, r.bottom) }
        val wr = Rect(); w.getBoundsInScreen(wr)
        // The layer covers the game's window, but not the status and navigation bars (they stay explorable).
        val area = OverlayGeometry.place(Box(wr.left, wr.top, wr.right, wr.bottom), screen, screen, bars, 1, 1.0) ?: run { hideSurface(); return }
        val items = items(pkg, blocked)
        val view = surface.show(area) ?: return
        val newScreen = nextIsNewScreen; nextIsNewScreen = false
        if (items != shownItems || newScreen) {
            if (items.size != shownItems.size || newScreen) GameDiag.log("layer", "${items.size} items (${items.count { it.isContent }} from the game), area $area, flags=${surface.flagsText()}")
            shownItems = items; view.setItems(items, newScreen)
        }
        if (focusFirstNow) {
            focusFirstNow = false
            // Start the user on the first thing found (instead of the game's single "Game view").
            handler.postDelayed({ surface.view?.focusFirst() }, FOCUS_DELAY_MS)
        }
    }

    private fun hideSurface() {
        if (!surface.isShown) return
        surface.hide(); shownItems = emptyList()
    }

    /** Every item of the game screen, in the order the screen reader goes through them. */
    private fun items(pkg: String, blocked: List<Box>): List<GameItem> {
        val minSide = (MIN_SIDE_DP * service.resources.displayMetrics.density).toInt()
        val content = ArrayList<GameItem>()
        val userPlaced = RegionPlanner.place(game(pkg), tracker.current, screen, blocked, minSide)
        for ((r, box) in userPlaced) {
            content += GameItem(RegionPlanner.key(pkg, r), r.label, box, GameItem.Kind.USER,
                hint = if (prefs.speakHint) r.hint?.takeIf { it.isNotBlank() } else null,
                longClickable = true, actions = actionsFor(r), region = r)
        }
        content += autoItemsFor(pkg, userPlaced.map { it.second }, blocked, minSide)
        return GameItemOrder.order(content, controlItems(blocked))
    }

    // ---------- the automatic layer: items ----------

    private fun ctlRegion(id: String, box: Box, label: String) = AutoPlanner.region(id, AutoItem(label, box, AutoItem.Kind.WORD), screen)

    /** "Submit word" (while letters are picked), "Read the screen again" and "Screen grid": at the end of the list,
     *  placed in the top-left corner (touch finds them there when no game item is under the finger). */
    private fun controlItems(blocked: List<Box>): List<GameItem> {
        val side = (CONTROL_DP * service.resources.displayMetrics.density).toInt()
        val out = ArrayList<GameItem>()
        var slot = 0
        fun place(): Box? = ControlPlacement.corner(screen, blocked, side, slot++) ?: Box(screen.left, screen.top, screen.left + side, screen.top + side)
        if (!word.isEmpty) place()?.let { box ->
            val label = str(R.string.word_submit_item, word.letters.joinToString("، ") { it.letter })
            out += GameItem(KEY_WORD, label, box, GameItem.Kind.SUBMIT_WORD, longClickable = false, actions = listOf(
                CustomAction(R.id.game_action_word_remove_last, str(R.string.word_remove_last)),
                CustomAction(R.id.game_action_word_clear, str(R.string.word_clear)),
            ), region = ctlRegion("ctl-word", box, label))
        }
        place()?.let { box ->
            out += GameItem(KEY_READ, str(R.string.auto_read_again), box, GameItem.Kind.READ_AGAIN, longClickable = false,
                hint = if (prefs.speakHint) str(R.string.auto_read_again_hint) else null)
        }
        place()?.let { box ->
            out += GameItem(KEY_GRID, str(R.string.auto_grid_item), box, GameItem.Kind.GRID,
                hint = if (prefs.speakHint) str(R.string.auto_grid_hint) else null, longClickable = false, actions = listOf(
                    CustomAction(R.id.game_action_word_mode, str(if (wordMode) R.string.word_mode_off else R.string.word_mode_on)),
                ))
        }
        return out
    }

    /** The items found on the last reading, without those the user's own labels cover. */
    private fun autoItemsFor(pkg: String, userBoxes: List<Box>, blocked: List<Box>, minSide: Int): List<GameItem> {
        if (autoPkg != pkg || autoItems.isEmpty()) return emptyList()
        val out = ArrayList<GameItem>()
        autoItems.forEachIndexed { i, a ->
            if (userBoxes.any { AutoPlanner.overlapsUser(a.box, it) }) return@forEachIndexed
            val place = OverlayGeometry.place(a.box, screen, screen, blocked, minSide, RegionPlanner.MAX_SCREEN_FRACTION) ?: return@forEachIndexed
            val key = autoKeys[i]
            val r = AutoPlanner.region("auto$i", a.copy(box = place), screen)
            val picked = word.letters.any { it.key == key }
            val actions = ArrayList<CustomAction>()
            actions += CustomAction(R.id.game_action_word_add, str(R.string.word_add))
            if (!word.isEmpty) actions += CustomAction(R.id.game_action_word_submit, str(R.string.word_submit))
            actions += CustomAction(R.id.game_action_read_screen, str(R.string.auto_read_again))
            actions += CustomAction(R.id.game_action_open_grid, str(R.string.auto_grid_item))
            val kind = when (a.kind) { AutoItem.Kind.LETTER -> GameItem.Kind.LETTER; AutoItem.Kind.WORD -> GameItem.Kind.WORD; AutoItem.Kind.LINE -> GameItem.Kind.LINE }
            // No hint on each item: on a screen with 60 of them, "read automatically" after every word is just noise.
            out += GameItem(key, if (picked) str(R.string.word_picked_label, a.text) else a.text, place, kind,
                hint = null, longClickable = true, actions = actions, region = r)
        }
        return out
    }

    private fun actionsFor(r: RegionLabel): List<CustomAction> {
        val out = ArrayList<CustomAction>()
        r.drag?.let { d ->
            val secs = String.format(java.util.Locale.ROOT, "%.1f", d.durationMs / 1000.0)
            for (dir in d.directions) out += CustomAction(DIRECTION_ACTIONS.getValue(dir), str(R.string.game_swipe_action, str(DIRECTION_NAMES.getValue(dir)), secs))
            out += CustomAction(R.id.game_action_hold, str(R.string.game_hold_action, secs))
        }
        out += CustomAction(R.id.game_action_word_add, str(R.string.word_add))
        if (!word.isEmpty) out += CustomAction(R.id.game_action_word_submit, str(R.string.word_submit))
        out += CustomAction(R.id.game_action_read_screen, str(R.string.auto_read_again))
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
                var used = false
                if (hash != null && activePkg == pkg) {
                    onHash(pkg, hash)
                    // The automatic layer: read the screen the first time and whenever it changed and settled.
                    if (bmp != null && frontPkg == pkg && grid == null && service.screenReaderOn() && readPolicy.onHash(hash)) {
                        val reason = if (autoItems.isEmpty() && focusFirstAfterRead) Reason.FIRST else Reason.CHANGE
                        used = startRead(pkg, reason, bmp, hash)
                    }
                }
                if (!used) bmp?.recycle()
                if (activePkg == pkg) { handler.removeCallbacks(poll); handler.postDelayed(poll, POLL_MS) }
            }
        }
    }

    /** Take a screenshot (Android 11+) and hand a software bitmap to [done] on the worker thread (null on failure). */
    private fun shoot(done: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { done(null); return }
        try { Api30.shoot(service, worker, done) } catch (_: Throwable) { done(null) }
    }

    /** The fingerprint of a screenshot; the screenshot itself is kept (the caller recycles it or reads it). */
    private fun thumbHash(full: Bitmap): Long? = try {
        val small = Bitmap.createScaledBitmap(full, THUMB_W, THUMB_H, true)
        val px = IntArray(THUMB_W * THUMB_H)
        small.getPixels(px, 0, THUMB_W, 0, 0, THUMB_W, THUMB_H)
        if (small !== full) small.recycle()
        DHash.of(px, THUMB_W, THUMB_H)
    } catch (_: Throwable) { null }

    private fun onHash(pkg: String, hash: Long) {
        lastHash = hash
        val g = game(pkg)
        val match = RegionPlanner.recognise(g, hash, RegionGeometry.orientationOf(screen))
        if (!tracker.observe(match?.id)) return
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

    // ---------- the items: what a double tap, a hold and the actions menu do ----------

    private fun itemFocused(item: GameItem) {
        val r = item.region ?: return
        if (item.kind == GameItem.Kind.USER) { focused = (activePkg ?: return) to r; focusedAt = now() }
    }

    /** Double tap. Exposed for tests. */
    fun click(item: GameItem): Boolean = run { GameDiag.log("click", "double tap on ${item.kind.name.lowercase()} \"${item.text.take(30)}\" at ${item.box}"); clickInner(item) }

    private fun clickInner(item: GameItem): Boolean = when (item.kind) {
        GameItem.Kind.GRID -> { startTapGrid(); true }
        GameItem.Kind.READ_AGAIN -> { readScreen(); true }
        GameItem.Kind.SUBMIT_WORD -> submitWord()
        else -> if (wordMode && item.region != null) addToWord(item) else tapAt(item.box, PassThroughGesture.tapMs(prefs.gameTapMs))
    }

    /** Double tap and hold. */
    fun longClick(item: GameItem): Boolean = if (!item.isContent) click(item) else {
        GameDiag.log("click", "double tap and hold on \"${item.text.take(30)}\"")
        tapAt(item.box, LONG_PRESS_MS)
    }

    private fun tapAt(box: Box, ms: Long): Boolean {
        val c = RegionGeometry.center(box)
        return gesture(Path().apply { moveTo(c.first.toFloat(), c.second.toFloat()) }, ms, c)
    }

    fun customAction(item: GameItem, id: Int): Boolean {
        when (id) {
            R.id.game_action_read_screen -> { readScreen(); return true }
            R.id.game_action_open_grid -> { startTapGrid(); return true }
            R.id.game_action_word_mode -> {
                wordMode = !wordMode
                service.say(str(if (wordMode) R.string.word_mode_is_on else R.string.word_mode_is_off))
                service.scheduleScan(0); return true
            }
            R.id.game_action_word_add -> return addToWord(item)
            R.id.game_action_word_submit -> return submitWord()
            R.id.game_action_word_remove_last -> {
                val p = word.removeLast()
                service.say(if (p == null) str(R.string.word_empty) else str(R.string.word_removed, p.letter, word.word))
                service.scheduleScan(0); return true
            }
            R.id.game_action_word_clear -> { word.clear(); service.say(str(R.string.word_cleared)); service.scheduleScan(0); return true }
        }
        val r = item.region ?: return false
        val d = r.drag ?: return false
        val c = RegionGeometry.center(item.box)
        if (id == R.id.game_action_hold) return gesture(Path().apply { moveTo(c.first.toFloat(), c.second.toFloat()) }, PassThroughGesture.swipeMs(d.durationMs.toLong()), c)
        val dir = DIRECTION_ACTIONS.entries.firstOrNull { it.value == id }?.key ?: return false
        val (ex, ey) = GestureMath.dragEnd(c, dir, d.distance, screen)
        return gesture(Path().apply { moveTo(c.first.toFloat(), c.second.toFloat()); lineTo(ex.toFloat(), ey.toFloat()) }, PassThroughGesture.swipeMs(d.durationMs.toLong()), c)
    }

    /**
     * Send a gesture to the game. The game layer (and the grid) sit on top of it, so they let touches through while
     * it runs ([PassThroughGesture]); the screen reader stays on the same item. Afterwards the screen is read again.
     */
    private fun gesture(path: Path, durationMs: Long, start: Pair<Int, Int>, after: (Boolean) -> Unit = {}): Boolean {
        if (apiLevel < 30 && service.screenReaderOn()) {
            // Android 7-10 cannot let an injected touch skip the screen reader's touch exploration: say so plainly
            // instead of sending a touch that would silently do nothing.
            GameDiag.log("gesture", "not sent: API $apiLevel has no passthrough region")
            service.say(str(R.string.touch_needs_android11))
            return false
        }
        val ms = durationMs.coerceIn(1, GestureDescription.getMaxGestureDuration())
        val g = try {
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        } catch (e: Exception) { GameDiag.log("gesture", "could not build: ${e.javaClass.simpleName}"); return false }
        val half = (PassThroughGesture.PASSTHROUGH_HALF_DP * service.resources.displayMetrics.density).toInt()
        val startBox = Box(start.first - half, start.second - half, start.first + half, start.second + half)
        GameDiag.log("gesture", "queued ${ms} ms at ${start.first},${start.second} (${passThrough.inFlight} before it)")
        passThrough.run(g, startBox) { ok ->
            after(ok)
            onContentChanged()
            // The game probably answered the touch: read the screen again once it settled.
            if (grid == null) { handler.removeCallbacks(readAfterAction); handler.postDelayed(readAfterAction, READ_AFTER_ACTION_MS) }
        }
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
        val onControl = last != null && last.packageName == pkg && !GameDetector.isSurface(last.className) &&
            !GameDetector.isPlaceholderLabel(last.contentDescription ?: last.text)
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
        hideSurface() // the grid is the only layer while it is up
        service.scanNow()
        if (!g.show(placed)) { gridFailed(); return }
        service.say(str(R.string.grid_shown))
    }

    /** "Screen grid" of the automatic layer: 5 x 5 cells over the game; double tap = tap the game in that cell. */
    fun startTapGrid() {
        val pkg = activePkg ?: return
        hideGrid()
        gridRequest = GridRequest(pkg, lastHash?.let { DHash.toHex(it) }, RegionGeometry.orientationOf(screen), tracker.current)
        val placed = RegionPlanner.place(game(pkg), tracker.current, screen, emptyList(), 1)
        val g = GridLayer(service, screen, this, tapMode = true)
        grid = g
        hideSurface()
        service.scanNow()
        if (!g.show(placed)) { gridFailed(); return }
        service.say(str(R.string.grid_tap_shown))
    }

    /** The grid window could not be shown: say so, and bring the game layer back. */
    private fun gridFailed() {
        grid = null
        GameDiag.log("layer", "grid could not be shown")
        service.say(str(R.string.grid_failed))
        service.scheduleScan(0)
    }

    override fun onCellTap(box: Box) {
        val c = RegionGeometry.center(box)
        gesture(Path().apply { moveTo(c.first.toFloat(), c.second.toFloat()) }, PassThroughGesture.tapMs(prefs.gameTapMs), c)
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
            closeShadeOld()
        }
        handler.postDelayed({ readScreen() }, SHADE_CLOSE_MS)
    }

    /**
     * Android 7-11 (before GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE): the old broadcast that closes the panel. It is
     * allowed for an accessibility service up to Android 11 and never sent on 12+, where the system refuses it.
     */
    @android.annotation.SuppressLint("MissingPermission", "WrongConstant")
    @Suppress("DEPRECATION")
    private fun closeShadeOld() {
        try { service.sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)) } catch (_: Exception) { }
    }

    /** "Read the screen" / "Read again": read now, show the items, and say what was found. Never silent. */
    fun readScreen() {
        if (Build.VERSION.SDK_INT < 30) { service.say(str(R.string.ocr_needs_android11)); return }
        if (!recognizerOrNull().available) { service.say(str(R.string.ocr_not_in_build)); return }
        // With game mode off nothing follows the app in front (frontPkg stays empty): ask the window instead.
        val pkg = frontPkg ?: try { service.rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
        if (pkg == null) { service.say(str(R.string.ocr_failed)); return }
        if (pkg != activePkg) {
            // Not in a game (or game mode is off): read and speak only (no items to place).
            requestRead(Reason.MANUAL, speakOnly = true, pkgOverride = pkg); return
        }
        requestRead(Reason.MANUAL)
    }

    private fun recognizerOrNull(): TextRecognizer = recognizer ?: TextRecognizers.create(service).also { recognizer = it }

    /** Read with a fresh screenshot (for a request, or after the user's action). */
    private fun requestRead(reason: Reason, speakOnly: Boolean = false, pkgOverride: String? = null) {
        if (Build.VERSION.SDK_INT < 30) return
        val pkg = pkgOverride ?: frontPkg ?: run { if (reason == Reason.MANUAL) service.say(str(R.string.ocr_failed)); return }
        if (!speakOnly && (pkg != activePkg || grid != null)) return
        if (readQueue.running) {
            if (queuedReason != Reason.MANUAL) queuedReason = reason
            readQueue.request()
            if (reason == Reason.MANUAL && speakOnly) service.say(str(R.string.ocr_reading))
            return
        }
        shoot { bmp ->
            handler.post {
                if (bmp == null) { if (reason == Reason.MANUAL) service.say(str(R.string.ocr_failed)); return@post }
                val hash = thumbHash(bmp)
                if (!startRead(pkg, reason, bmp, hash, speakOnly)) bmp.recycle()
            }
        }
    }

    /**
     * Start reading [bmp] on the OCR thread (it is recycled there). False when nothing was started (no recognizer,
     * or a reading is running: then this request is done when it ends).
     */
    private fun startRead(pkg: String, reason: Reason, bmp: Bitmap, hash: Long?, speakOnly: Boolean = false): Boolean {
        val rec = recognizerOrNull()
        if (!rec.available) return false
        val gen = readQueue.request()
        if (gen == null) { if (queuedReason != Reason.MANUAL) queuedReason = reason; return false }
        readPolicy.markRead(hash)
        if (reason == Reason.FIRST || reason == Reason.MANUAL) service.say(str(R.string.ocr_reading))
        val shot = screen
        val t0 = now()
        // The automatic re-reads (after a tap, after a screen change) are one light pass, so weak phones keep up.
        val quick = reason == Reason.AFTER_ACTION || reason == Reason.CHANGE
        ocrWorker.execute {
            // Recognizers may answer later on another thread (ML Kit): wait here, on the OCR thread, for the answer.
            // The screenshot is recycled by whoever comes last: here when the answer came in time, otherwise in the
            // recognizer's late answer (never while the recognizer may still read it).
            val latch = java.util.concurrent.CountDownLatch(1)
            val result = java.util.concurrent.atomic.AtomicReference<List<TextBlock>?>(null)
            val state = java.util.concurrent.atomic.AtomicInteger(OCR_WAITING)
            try {
                rec.recognize(bmp, quick) {
                    result.set(it)
                    if (!state.compareAndSet(OCR_WAITING, OCR_ANSWERED)) safeRecycle(bmp) // we stopped waiting: ours to free
                    latch.countDown()
                }
                latch.await(OCR_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: Throwable) { }
            // Still waiting = gave up: the late answer frees it. Answered (or failed to start) = free it now.
            if (!state.compareAndSet(OCR_WAITING, OCR_GAVE_UP)) safeRecycle(bmp)
            val blocks = result.get()
            GameDiag.log("ocr", "${reason.name.lowercase()}: ${now() - t0} ms, ${blocks?.size ?: "failed/timeout"} blocks")
            handler.post { onRead(pkg, reason, gen, blocks, shot, speakOnly) }
        }
        return true
    }

    private fun safeRecycle(b: Bitmap) { try { if (!b.isRecycled) b.recycle() } catch (_: Throwable) { } }

    private fun onRead(pkg: String, reason: Reason, gen: Int, blocks: List<TextBlock>?, shot: Box, speakOnly: Boolean) {
        val current = readQueue.finished(gen)
        if (current && !speakOnly && pkg == activePkg && shot == screen) {
            val before = autoItems.map { it.text }
            val minSide = (MIN_SIDE_DP * service.resources.displayMetrics.density).toInt()
            val items = if (blocks == null) emptyList() else AutoPlanner.plan(blocks, emptyList(), screen, emptyList(), minSide)
            if (blocks != null) { autoItems = items; autoKeys = AutoPlanner.keys(pkg, items); autoPkg = pkg; GameDiag.log("ocr", "${items.size} items") }
            val after = autoItems.map { it.text }
            // A new screen: focus on an item that went away moves to the first item (otherwise it stays on its item).
            nextIsNewScreen = ControlPlacement.changedMuch(before, after)
            if (reason == Reason.FIRST || focusFirstAfterRead) { focusFirstAfterRead = false; focusFirstNow = true }
            service.scanNow()
            when {
                blocks == null -> if (reason == Reason.MANUAL || reason == Reason.FIRST) service.say(str(R.string.ocr_failed))
                reason == Reason.MANUAL -> service.say(if (items.isEmpty()) str(R.string.ocr_none) else
                    plural(R.plurals.auto_found, items.size) + "\n" + items.joinToString("\n") { it.text })
                reason == Reason.FIRST -> service.say(if (items.isEmpty()) str(R.string.auto_none_first) else plural(R.plurals.auto_found, items.size))
                prefs.announceGameScreens && ControlPlacement.changedMuch(before, after) && items.isNotEmpty() ->
                    service.say(plural(R.plurals.auto_new_screen, items.size))
            }
        } else if (current && speakOnly) {
            when {
                blocks == null -> service.say(str(R.string.ocr_failed))
                blocks.isEmpty() -> service.say(str(R.string.ocr_none))
                else -> service.say(OcrLayout.group(blocks).let { g -> ReadingOrder.sort(g.map { TextBlock(it.text, it.box) }) }.joinToString("\n") { it.text })
            }
        }
        // A request that came while reading: read again now, with a fresh screenshot.
        if (readQueue.takeAgain()) {
            val r = queuedReason ?: Reason.CHANGE
            queuedReason = null
            requestRead(r)
        }
    }

    // ---------- build a word (letter-wheel games) ----------

    private fun addToWord(item: GameItem): Boolean {
        val r = item.region ?: return false
        if (!item.isContent) return false
        val letter = r.label
        if (!word.add(item.key, letter, RegionGeometry.center(item.box))) {
            service.say(str(R.string.word_already, letter)); return true
        }
        service.say(str(R.string.word_added, letter, word.word))
        service.scheduleScan(0)
        return true
    }

    /** One continuous swipe through the picked letters' centres, then a fresh reading of the screen. */
    private fun submitWord(): Boolean {
        if (word.isEmpty) { service.say(str(R.string.word_empty)); return true }
        val pts = WordPath.points(word.letters.map { it.center })
        val path = Path().apply {
            moveTo(pts[0].first.toFloat(), pts[0].second.toFloat())
            for (p in pts.drop(1)) lineTo(p.first.toFloat(), p.second.toFloat())
        }
        val text = word.word
        // Said when the swipe really ended (not when it was queued), so the user never hears "done" then "failed".
        val queued = gesture(path, PassThroughGesture.swipeMs(WordPath.durationMs(pts, GestureDescription.getMaxGestureDuration())), pts[0]) { ok ->
            service.say(str(if (ok) R.string.word_sent else R.string.word_not_sent, text))
        }
        if (!queued) {
            // Android 10 and older already said why; otherwise the swipe could not even be built.
            if (apiLevel >= 30) service.say(str(R.string.word_not_sent, text))
            return true
        }
        word.clear()
        service.scheduleScan(0)
        return true
    }

    fun release() {
        stopWatching()
        state.reset()
        val rec = recognizer; recognizer = null
        // Close the recognizer on its own thread, after a reading that may still run.
        try { ocrWorker.execute { rec?.close() } } catch (_: Exception) { }
        ocrWorker.shutdown()
        worker.shutdownNow()
    }

    @android.annotation.TargetApi(30)
    private object Api30 {
        /** Touches starting in [box] skip touch exploration (so TalkBack does not turn our tap into exploring). */
        fun passthrough(service: AccessibilityService, box: Box?) {
            val region = if (box == null) android.graphics.Region() else android.graphics.Region(box.left, box.top, box.right, box.bottom)
            service.setTouchExplorationPassthroughRegion(Display.DEFAULT_DISPLAY, region)
        }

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
        const val LONG_PRESS_MS = PassThroughGesture.LONG_PRESS_MS
        const val SHADE_CLOSE_MS = 900L
        const val FOCUS_MEMORY_MS = 60_000L
        const val MIN_SIDE_DP = 24
        /** Size of the "Screen grid", "Read the screen again" and "Submit the word" items. */
        const val CONTROL_DP = 48
        const val READ_AFTER_ACTION_MS = 1500L
        const val OCR_TIMEOUT_MS = 20_000L
        private const val OCR_WAITING = 0
        private const val OCR_ANSWERED = 1
        private const val OCR_GAVE_UP = 2
        const val FOCUS_DELAY_MS = 500L
        const val KEY_GRID = "ctl|grid"
        const val KEY_WORD = "ctl|word"
        const val KEY_READ = "ctl|read"

        val DIRECTION_ACTIONS = mapOf(
            "up" to R.id.game_action_swipe_up, "down" to R.id.game_action_swipe_down,
            "left" to R.id.game_action_swipe_left, "right" to R.id.game_action_swipe_right,
        )
        val DIRECTION_NAMES = mapOf(
            "up" to R.string.dir_up, "down" to R.string.dir_down, "left" to R.string.dir_left, "right" to R.string.dir_right,
        )
    }
}
