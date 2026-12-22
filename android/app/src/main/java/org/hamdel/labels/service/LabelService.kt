package org.hamdel.labels.service

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.graphics.Rect
import android.util.DisplayMetrics
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.hamdel.labels.R
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.ui.LabelDialogActivity
import org.hamdel.labels.ui.Ui

/**
 * Watches which control has focus. Since 0.1.2 the screen reader itself reads saved labels: a transparent
 * overlay carrying the label is placed over each labeled control (see Overlay.kt); when the screen reader
 * lands on the real control, its focus is moved onto the overlay. Where no overlay fits, the label is
 * announced through the screen reader. The app's own voice is an optional setting (off by default).
 * "Label this" opens a dialog to name
 * the last control the user was on in a normal app window (captured before the trigger,
 * so the accessibility button, the system UI and the keyboard are never named by mistake).
 */
class LabelService : AccessibilityService(), LabelOverlayView.Callbacks {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: LabelStore
    private lateinit var prefs: Prefs
    lateinit var logic: FocusLogic
        private set
    /** Replaceable in tests. */
    var speaker: Speaker? = null
    private var captionView: View? = null
    private var buttonCallback: Any? = null
    private val pendingSpeech = ArrayList<Runnable>()
    /** Replaceable in tests. */
    var overlayHost: OverlayHost? = null
    lateinit var overlays: OverlayManager
        private set
    /** Live nodes of the last scan by key: labeled controls and their reading-order neighbours. */
    internal val liveNodes = HashMap<String, AccessibilityNodeInfo>()
    private var announcer: Announcer? = null
    /** The overlay the screen reader is on now, and when the user last explored by touch. */
    private var currentOverlay: OverlaySpec? = null
    private var touchExploredAt = 0L
    private var overlayFocusedAt = 0L
    /** Tests set this; null = ask the system whether a screen reader (touch exploration) is on. */
    var screenReaderOnOverride: Boolean? = null
    private val scanRunnable = Runnable { scanNow() }
    /** Game mode: labels on screen positions for games and screens with nothing to read. */
    lateinit var game: GameController
        private set
    private val storeListener: () -> Unit = { handler.post { if (this::game.isInitialized) game.onStoreChanged() } }

    /** The control "Label this" will name. */
    val lastTarget: NodeDescriptor? get() = if (this::logic.isInitialized) logic.lastTarget else null

    /** Everything except the system connections; tests call this directly. */
    fun setUp(withSpeaker: Speaker? = null, withHost: OverlayHost? = null) {
        store = LabelStore.get(this)
        prefs = Prefs(this)
        prefs.migrate()
        logic = FocusLogic(packageName, clock = { android.os.SystemClock.elapsedRealtime() })
        // The app's own voice is created only when the user turned it on.
        speaker = withSpeaker ?: speaker
        overlayHost = withHost ?: overlayHost ?: WindowOverlayHost(this, this)
        overlays = OverlayManager(overlayHost!!, maxOverlays = 64)
        announcer = Announcer(this)
        if (this::game.isInitialized) game.release()
        game = GameController(this, prefs, store, handler)
        store.removeListener(storeListener); store.addListener(storeListener)
        instance = this
    }

    private fun voice(): Speaker? {
        if (speaker == null && prefs.appVoice) speaker = TtsSpeaker(this) { prefs.language }
        return speaker
    }

    private fun clock() = android.os.SystemClock.elapsedRealtime()

    fun screenReaderOn(): Boolean = screenReaderOnOverride
        ?: (getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled

    /** Overlays are used when the screen reader reads labels (default) and a screen reader is on. */
    fun overlayMode(): Boolean = this::prefs.isInitialized && !prefs.appVoice && screenReaderOn()

    override fun onServiceConnected() {
        super.onServiceConnected()
        setUp()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val cb = object : AccessibilityButtonController.AccessibilityButtonCallback() {
                override fun onClicked(controller: AccessibilityButtonController) { labelThis() }
            }
            accessibilityButtonController.registerAccessibilityButtonCallback(cb, handler)
            buttonCallback = cb
        }
        refreshNotification()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() { cleanup(); super.onDestroy() }

    private fun cleanup() {
        if (instance === this) instance = null
        cancelPendingSpeech()
        handler.removeCallbacks(scanRunnable)
        if (this::game.isInitialized) game.release()
        if (this::store.isInitialized) store.removeListener(storeListener)
        if (this::overlays.isInitialized) overlays.clear()
        liveNodes.clear()
        announcer?.release(); announcer = null
        speaker?.shutdown(); speaker = null
        removeCaption()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }

    override fun onInterrupt() { cancelPendingSpeech(); speaker?.stop() }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!this::logic.isInitialized) return
        val type = event.eventType
        when (type) {
            AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_START -> { touchExploredAt = clock(); return }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                // Our own overlay windows cause window events too; those never need a new scan.
                if (event.packageName?.toString() != packageName) {
                    scheduleScan()
                    if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) game.onContentChanged()
                }
                return
            }
        }
        if (type != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED && type != AccessibilityEvent.TYPE_VIEW_FOCUSED) return
        val pkg = event.packageName?.toString() ?: return
        val node = event.source
            ?: (if (type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                    try { rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) } catch (_: Exception) { null }
                else null)
            ?: return
        val windowType = try { node.window?.type } catch (_: Exception) { null }
        // With a screen reader on, keyboard focus and accessibility focus both fire; speak on one only.
        val a11yFocusUsed = (getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled
        val speakAllowed = !(a11yFocusUsed && type == AccessibilityEvent.TYPE_VIEW_FOCUSED)
        val a11yFocus = type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
        handleFocus(describe(node, pkg), windowType, speakAllowed && (a11yFocus || !overlayMode())) {
            try { node.window?.root?.let { r -> WindowScanner.scan(r, pkg).nodes.filter { it.readable }.map { it.desc.key } } } catch (_: Exception) { null }
                ?: emptyList()
        }
    }

    /**
     * The whole focus decision, also used by tests with a hand-made node.
     * [landedOrder] gives the reading order of the window focus landed in (to continue a swipe that left an overlay).
     */
    fun handleFocus(desc: NodeDescriptor, windowType: Int?, speakAllowed: Boolean = true, landedOrder: () -> List<String> = { emptyList() }) {
        val r = logic.onFocus(desc, windowType, imePackage(), prefs.systemWindowPackages, store.pack, prefs.speakHint, speakAllowed)
        r.systemWindowPackage?.let { prefs.systemWindowPackages = prefs.systemWindowPackages + it }
        if (r.focusChanged) { cancelPendingSpeech(); speaker?.stop() }
        if (desc.packageName == packageName || !overlayMode()) { if (desc.packageName != packageName) r.speak?.let { sayLabel(it) }; return }
        if (!speakAllowed) return
        // The screen reader left one of our overlays and landed here.
        val left = currentOverlay; currentOverlay = null
        if (left != null && touchExploredAt < overlayFocusedAt) {
            val dir = SwipeContinuation.direction(landedOrder(), desc.key, left.key)
            val next = dir?.let { SwipeContinuation.next(left, it) }
            if (next != null && focusNode(next)) return
        }
        val key = desc.key
        val bounced = left != null && left.key == key
        if (!bounced) {
            if (!overlays.has(key) && Matcher.find(store.pack, "android", desc) != null) scanNow()
            // Move the screen reader onto the overlay: it reads the label in its own voice.
            if (overlays.has(key) && overlays.focus(key)) { cancelPendingSpeech(); return }
        }
        r.speak?.let { sayLabel(it) } // no overlay here: the screen reader announces the label
    }

    private fun focusNode(key: String): Boolean {
        val n = liveNodes[key] ?: return false
        if (overlays.has(key)) return overlays.focus(key)
        return try { n.refresh() && n.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) } catch (_: Exception) { false }
    }

    // ---------- overlays ----------

    fun scheduleScan(delayMs: Long = SCAN_DELAY_MS) {
        handler.removeCallbacks(scanRunnable)
        handler.postDelayed(scanRunnable, delayMs)
    }

    /** Read the app windows on screen and put an overlay over every labeled control (removing stale ones). */
    fun scanNow() {
        handler.removeCallbacks(scanRunnable)
        if (!this::overlays.isInitialized) return
        val ws = try { windows } catch (_: Exception) { emptyList() }
        val screen = screenBox()
        val ime = imePackage()
        // Game mode: overlays for labels on screen positions of the game in front (needs a screen reader).
        val gameSpecs = if (this::game.isInitialized) game.update(ws, screen, screenReaderOn(), ime) else emptyList()
        if (!overlayMode()) { liveNodes.clear(); overlays.sync(gameSpecs); return }
        val minSide = (MIN_SIDE_DP * resources.displayMetrics.density).toInt()
        val specs = ArrayList<OverlaySpec>()
        val live = HashMap<String, AccessibilityNodeInfo>()
        for (w in ws) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = try { w.root } catch (_: Exception) { null } ?: continue
            val pkg = root.packageName?.toString() ?: continue
            if (!logic.isTarget(pkg, FocusLogic.WINDOW_APPLICATION, ime, prefs.systemWindowPackages)) continue
            if (store.pack.target("android", pkg)?.labels.isNullOrEmpty()) continue
            val res = WindowScanner.scan(root, pkg)
            val wr = Rect(); w.getBoundsInScreen(wr)
            val planned = OverlayPlanner.plan(res.nodes, store.pack, w.id, Box(wr.left, wr.top, wr.right, wr.bottom), screen,
                WindowScanner.blockedFor(ws, w.layer, packageName), minSide, prefs.speakHint)
            if (planned.isEmpty()) continue
            val wanted = planned.flatMap { listOfNotNull(it.key, it.prevKey, it.nextKey) }.toSet()
            res.nodes.forEachIndexed { i, n -> if (n.desc.key in wanted) live.putIfAbsent(n.desc.key, res.infos[i]) }
            specs += planned
        }
        liveNodes.clear(); liveNodes.putAll(live)
        overlays.sync(specs + gameSpecs)
    }

    private fun screenBox(): Box {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { return Box(it.left, it.top, it.right, it.bottom) }
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
        return Box(0, 0, m.widthPixels, m.heightPixels)
    }

    override fun onOverlayClick(spec: OverlaySpec): Boolean =
        if (spec.region != null) game.tap(spec) else forward(spec, AccessibilityNodeInfo.ACTION_CLICK)

    override fun onOverlayLongClick(spec: OverlaySpec): Boolean =
        if (spec.region != null) game.longPress(spec) else forward(spec, AccessibilityNodeInfo.ACTION_LONG_CLICK)

    override fun onOverlayCustomAction(spec: OverlaySpec, actionId: Int): Boolean = game.customAction(spec, actionId)

    /** Do the action on the real control; when it is gone, the overlay goes too. */
    private fun forward(spec: OverlaySpec, action: Int): Boolean {
        val n = liveNodes[spec.key]
        val ok = n != null && try { NodeClicker.perform(n, action) } catch (_: Exception) { false }
        if (!ok) overlays.remove(spec.key)
        scheduleScan()
        return ok
    }

    override fun onOverlayFocused(spec: OverlaySpec) {
        currentOverlay = spec
        overlayFocusedAt = clock()
        cancelPendingSpeech()
        // A game place is not a control: "Label this" there opens the game menu instead.
        if (spec.region != null) game.onRegionFocused(spec) else logic.focusedOverlayOf(spec.desc)
        if (prefs.captions) showCaption(spec.label)
        if (prefs.vibrate) Ui.vibrateLabel(this)
    }

    override fun onOverlayUnfocused(spec: OverlaySpec) { /* leaving is seen on the next focus event */ }

    private fun imePackage(): String? = try {
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
    } catch (_: Exception) { null }

    /** Build a plain description of a node, including its position path from the window root and nearby text. */
    fun describe(node: AccessibilityNodeInfo, pkg: String): NodeDescriptor {
        val path = ArrayList<Int>()
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 60) {
            val parent = cur.parent ?: break
            var idx = 0
            for (i in 0 until parent.childCount) { if (parent.getChild(i) == cur) { idx = i; break } }
            path.add(0, idx)
            cur = parent; depth++
        }
        return NodeDescriptor(
            packageName = pkg,
            resourceId = node.viewIdResourceName?.takeIf { it.isNotBlank() },
            className = node.className?.toString(),
            text = node.text?.toString()?.takeIf { it.isNotBlank() },
            contentDescription = node.contentDescription?.toString()?.takeIf { it.isNotBlank() },
            indexPath = if (path.isEmpty()) "0" else path.joinToString("/"),
            nearText = nearText(node),
        )
    }

    /** Text of the nearest sibling, or of the parent, that has text; helps tell look-alike buttons apart. */
    private fun nearText(node: AccessibilityNodeInfo): String? = try {
        fun own(n: AccessibilityNodeInfo?) = (n?.text ?: n?.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val parent = node.parent
        var found: String? = null
        if (parent != null) {
            for (i in 0 until parent.childCount) {
                val c = parent.getChild(i) ?: continue
                if (c == node) continue
                own(c)?.let { found = it }
                if (found != null) break
            }
            if (found == null) found = own(parent)
        }
        found?.take(60)
    } catch (_: Exception) { null }

    /** Open the naming dialog for the last control the user was on in an app (never the trigger itself). */
    fun labelThis() {
        if (this::game.isInitialized && game.handleLabelThis()) return
        val target = lastTarget
        val active = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
        val ok = target != null && (active == null || active == target.packageName ||
            !logic.isTarget(active, null, imePackage(), prefs.systemWindowPackages))
        if (!ok) { say(localized().getString(R.string.no_focused_control)); return }
        val intent = LabelDialogActivity.intent(this, target!!)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    /** A saved label: caption, a distinct double vibration, then speech just after the screen reader's own words. */
    fun sayLabel(text: String) {
        if (prefs.captions) showCaption(text)
        if (prefs.vibrate) Ui.vibrateLabel(this)
        speakLater(text)
    }

    /** A message from the app (not a label). */
    fun say(text: String) {
        if (prefs.captions) showCaption(text)
        if (prefs.vibrate) Ui.vibrate(this)
        speakLater(text)
    }

    private fun speakLater(text: String) {
        cancelPendingSpeech()
        val r = Runnable {
            if (prefs.appVoice) voice()?.speak(text) else announce(text)
        }
        pendingSpeech += r
        handler.postDelayed(r, prefs.speechDelayMs.toLong().coerceIn(0, 3000))
    }

    private fun cancelPendingSpeech() { pendingSpeech.forEach { handler.removeCallbacks(it) }; pendingSpeech.clear() }

    /** Read by the screen reader in its own voice. Replaceable in tests. */
    var announceSink: ((String) -> Unit)? = null

    private fun announce(text: String) {
        announceSink?.let { it(text); return }
        (announcer ?: Announcer(this).also { announcer = it }).announce(text)
    }

    private fun showCaption(text: String) {
        handler.post {
            try {
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                removeCaption()
                val v = LayoutInflater.from(localized()).inflate(R.layout.caption_overlay, null)
                v.findViewById<TextView>(R.id.caption_text).text = text
                // The caption is for eyes only; the screen reader already hears the text.
                v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                )
                lp.gravity = Gravity.BOTTOM
                lp.y = (96 * resources.displayMetrics.density).toInt()
                wm.addView(v, lp)
                captionView = v
                handler.removeCallbacks(removeCaptionRunnable)
                handler.postDelayed(removeCaptionRunnable, CAPTION_MS)
            } catch (_: Exception) { }
        }
    }

    private val removeCaptionRunnable = Runnable { removeCaption() }

    private fun removeCaption() {
        val v = captionView ?: return
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) { }
        captionView = null
    }

    fun localized(): Context = Ui.localizedContext(this, Prefs(this).language)

    /** Show or hide the persistent notification with a "Label this" action. */
    fun refreshNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (!prefs.notificationAction) { nm.cancel(NOTIFICATION_ID); return }
        val ctx = localized()
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val pi = PendingIntent.getBroadcast(this, 1, Intent(this, LabelActionReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_label)
            .setContentTitle(ctx.getString(R.string.app_name))
            .setContentText(ctx.getString(R.string.notif_text))
            .setOngoing(true)
            .setColor(ContextCompat.getColor(this, R.color.brand))
            .addAction(R.drawable.ic_label, ctx.getString(R.string.label_this), pi)
            .setContentIntent(pi)
            .build()
        try { nm.notify(NOTIFICATION_ID, n) } catch (_: SecurityException) { }
    }

    companion object {
        const val SYSTEM_UI = "com.android.systemui"
        private const val CHANNEL = "label_action"
        private const val NOTIFICATION_ID = 7
        private const val CAPTION_MS = 4000L
        private const val SCAN_DELAY_MS = 120L
        private const val MIN_SIDE_DP = 12

        @Volatile var instance: LabelService? = null
            private set

        val isRunning: Boolean get() = instance != null

        /** Intent for the naming dialog, or null when no app control has been focused yet. */
        fun buildLabelIntent(context: Context): Intent? {
            val d = instance?.lastTarget ?: return null
            return LabelDialogActivity.intent(context, d)
        }
    }
}
