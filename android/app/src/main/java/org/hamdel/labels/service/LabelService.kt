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
 * Watches which control has focus. When a control the user has named gets focus,
 * its name is spoken (and shown as a caption). "Label this" opens a dialog to name
 * the last control the user was on in a normal app window (captured before the trigger,
 * so the accessibility button, the system UI and the keyboard are never named by mistake).
 */
class LabelService : AccessibilityService() {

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

    /** The control "Label this" will name. */
    val lastTarget: NodeDescriptor? get() = if (this::logic.isInitialized) logic.lastTarget else null

    /** Everything except the system connections; tests call this directly. */
    fun setUp(withSpeaker: Speaker? = null) {
        store = LabelStore.get(this)
        prefs = Prefs(this)
        logic = FocusLogic(packageName, clock = { android.os.SystemClock.elapsedRealtime() })
        speaker = withSpeaker ?: speaker ?: TtsSpeaker(this) { prefs.language }
        instance = this
    }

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
        speaker?.shutdown(); speaker = null
        removeCaption()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }

    override fun onInterrupt() { cancelPendingSpeech(); speaker?.stop() }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!this::logic.isInitialized) return
        val type = event.eventType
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
        handleFocus(describe(node, pkg), windowType, speakAllowed)
    }

    /** The whole focus decision, also used by tests with a hand-made node. */
    fun handleFocus(desc: NodeDescriptor, windowType: Int?, speakAllowed: Boolean = true) {
        val r = logic.onFocus(desc, windowType, imePackage(), prefs.systemWindowPackages, store.pack, prefs.speakHint, speakAllowed)
        r.systemWindowPackage?.let { prefs.systemWindowPackages = prefs.systemWindowPackages + it }
        if (r.focusChanged) { cancelPendingSpeech(); speaker?.stop() }
        r.speak?.let { sayLabel(it) }
    }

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
            if (prefs.speechMode == Prefs.SPEECH_ANNOUNCE) announce(text) else speaker?.speak(text)
        }
        pendingSpeech += r
        handler.postDelayed(r, prefs.speechDelayMs.toLong().coerceIn(0, 3000))
    }

    private fun cancelPendingSpeech() { pendingSpeech.forEach { handler.removeCallbacks(it) }; pendingSpeech.clear() }

    private fun announce(text: String) {
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        if (!am.isEnabled) return
        @Suppress("DEPRECATION")
        val ev = if (Build.VERSION.SDK_INT >= 30) AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
                 else AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        ev.packageName = packageName
        ev.className = javaClass.name
        ev.text.add(text)
        try { am.sendAccessibilityEvent(ev) } catch (_: IllegalStateException) { }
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

    private fun localized(): Context = Ui.localizedContext(this, Prefs(this).language)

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
