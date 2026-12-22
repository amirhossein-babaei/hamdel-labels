package org.hamdel.labels

import android.content.Context
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamdel.labels.R
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.FocusLogic
import org.hamdel.labels.service.LabelOverlayView
import org.hamdel.labels.service.LabelService
import org.hamdel.labels.service.OverlayGeometry
import org.hamdel.labels.service.OverlayHost
import org.hamdel.labels.service.OverlayManager
import org.hamdel.labels.service.OverlayPlanner
import org.hamdel.labels.service.OverlaySpec
import org.hamdel.labels.service.ScanNode
import org.hamdel.labels.service.Speaker
import org.hamdel.labels.service.SwipeContinuation
import org.hamdel.labels.service.WindowOverlayHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** 0.1.2: labels read by the screen reader through overlays placed over the real controls. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "fa")
class OverlayTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val app = "com.example.chat"
    private val screen = Box(0, 0, 1080, 2400)
    private val statusBar = Box(0, 0, 1080, 80)
    private val navBar = Box(0, 2280, 1080, 2400)

    // ---------- placement ----------
    @Test fun overlayKeepsExactlyToTheControl() {
        val b = Box(100, 300, 244, 444)
        assertEquals(b, OverlayGeometry.place(b, screen, screen, listOf(statusBar, navBar), 24))
    }

    @Test fun overlayNeverCoversSystemBarsOrKeyboard() {
        // Control half under the status bar: only its visible part is covered.
        assertEquals(Box(100, 80, 244, 150), OverlayGeometry.place(Box(100, 10, 244, 150), screen, screen, listOf(statusBar, navBar), 24))
        // Keyboard over the whole control: no overlay.
        val ime = Box(0, 1500, 1080, 2400)
        assertNull(OverlayGeometry.place(Box(100, 1600, 244, 1744), screen, screen, listOf(ime), 24))
        // Keyboard over the lower part.
        assertEquals(Box(100, 1400, 244, 1500), OverlayGeometry.place(Box(100, 1400, 244, 1544), screen, screen, listOf(ime), 24))
    }

    @Test fun tooSmallOrContainerSizedOverlaysAreNotPlaced() {
        assertNull(OverlayGeometry.place(Box(100, 70, 244, 90), screen, screen, listOf(statusBar), 24)) // 10px left visible
        assertNull(OverlayGeometry.place(Box(0, 100, 1080, 2200), screen, screen, emptyList(), 24))    // a whole list
        assertNull(OverlayGeometry.place(Box(-300, 100, -100, 200), screen, screen, emptyList(), 24))  // scrolled off
        // Clipped to its own window (a dialog smaller than the screen).
        assertEquals(Box(200, 500, 260, 560), OverlayGeometry.place(Box(150, 500, 260, 560), Box(200, 400, 900, 1200), screen, emptyList(), 24))
    }

    // ---------- planning ----------
    private val waitBtn = NodeDescriptor(app, null, "android.widget.ImageButton", indexPath = "0/1", nearText = "پیام‌ها")
    private val pack get() = Pack.empty().upsert("android", app, Label(waitBtn.toMatch(), "انتظار", "پیام بعدی را نگه می‌دارد"))

    private fun tree(fabOver: Boolean = false, rowWithButton: Boolean = false): List<ScanNode> {
        val list = mutableListOf(
            ScanNode(NodeDescriptor(app, null, "android.widget.FrameLayout", indexPath = "0"), Box(0, 80, 1080, 2280), -1),
            ScanNode(NodeDescriptor(app, null, "android.widget.TextView", text = "پیام‌ها", indexPath = "0/0", nearText = null), Box(0, 80, 900, 200), 0),
            ScanNode(waitBtn, Box(900, 80, 1044, 224), 0, clickable = true, focusable = true),
            ScanNode(NodeDescriptor(app, "$app:id/send", "android.widget.Button", text = "ارسال", indexPath = "0/2"), Box(100, 300, 400, 420), 0, clickable = true),
        )
        if (fabOver) list += ScanNode(NodeDescriptor(app, "$app:id/fab", "android.widget.ImageButton", contentDescription = "تازه", indexPath = "0/3"),
            Box(900, 150, 1044, 294), 0, clickable = true)
        if (rowWithButton) list += ScanNode(NodeDescriptor(app, "$app:id/inner", "android.widget.Button", text = "داخل", indexPath = "0/1/0"),
            Box(910, 90, 1000, 200), 2, clickable = true)
        return list
    }

    @Test fun plannerPutsOneOverlayOverTheLabeledButtonWithNeighbours() {
        val specs = OverlayPlanner.plan(tree(), pack, 7, screen, screen, listOf(statusBar, navBar), 24, speakHint = true)
        assertEquals(1, specs.size)
        val s = specs[0]
        assertEquals(waitBtn.key, s.key)
        assertEquals("انتظار", s.label)
        assertEquals("پیام بعدی را نگه می‌دارد", s.hint)
        assertEquals("android.widget.Button", s.role)
        assertEquals(Box(900, 80, 1044, 224), s.box)
        assertEquals(7, s.windowId)
        assertTrue(s.prevKey!!.contains("پیام‌ها"))
        assertTrue(s.nextKey!!.contains("ارسال"))
        assertNull(OverlayPlanner.plan(tree(), pack, 7, screen, screen, emptyList(), 24, speakHint = false)[0].hint)
    }

    @Test fun plannerNeverStealsANeighbourDrawnOnTop() {
        val specs = OverlayPlanner.plan(tree(fabOver = true), pack, 7, screen, screen, listOf(statusBar), 24, true)
        assertEquals(Box(900, 80, 1044, 150), specs.single().box) // cut above the floating button
    }

    @Test fun controlWithButtonsInsideGetsNoOverlayButIsAnnounced() {
        val fallback = mutableSetOf<String>()
        val specs = OverlayPlanner.plan(tree(rowWithButton = true), pack, 7, screen, screen, emptyList(), 24, true, fallback)
        assertTrue(specs.isEmpty())
        assertEquals(setOf(waitBtn.key), fallback)
    }

    // ---------- adding, moving, removing ----------
    class FakeHost(var onFocus: (OverlaySpec) -> Boolean = { true }) : OverlayHost {
        val live = LinkedHashMap<Int, OverlaySpec>(); var next = 0; val removed = mutableListOf<OverlaySpec>(); val focused = mutableListOf<String>()
        override fun add(spec: OverlaySpec): Any { live[next] = spec; return next++ }
        override fun update(handle: Any, spec: OverlaySpec) { live[handle as Int] = spec }
        override fun remove(handle: Any) { live.remove(handle as Int)?.let { removed += it } }
        override fun focus(handle: Any): Boolean { val s = live[handle as Int] ?: return false; focused += s.key; return onFocus(s) }
    }

    private fun spec(key: String = waitBtn.key, box: Box = Box(900, 80, 1044, 224), desc: NodeDescriptor = waitBtn, next: String? = null) =
        OverlaySpec(key, desc, "انتظار", null, "android.widget.Button", true, false, false, false, box, 7, null, next)

    @Test fun overlaysFollowScrollingAndAreRemovedWhenTheControlGoes() {
        val host = FakeHost(); val m = OverlayManager(host)
        m.sync(listOf(spec()))
        assertEquals(1, host.live.size)
        m.sync(listOf(spec(box = Box(900, 500, 1044, 644)))) // scrolled
        assertEquals(1, host.live.size)
        assertEquals(Box(900, 500, 1044, 644), host.live.values.single().box)
        m.sync(emptyList()) // scrolled away / screen changed
        assertTrue(host.live.isEmpty())
        assertEquals(1, host.removed.size)
        m.sync(listOf(spec(), spec(key = "other"))); m.clear()
        assertTrue(host.live.isEmpty())
    }

    @Test fun overlayWindowIsAnAccessibilityOverlayExactlyOverTheControl() {
        val lp = WindowOverlayHost.params(spec(box = Box(900, 80, 1044, 224)))
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, lp.type)
        assertEquals(900, lp.x); assertEquals(80, lp.y); assertEquals(144, lp.width); assertEquals(144, lp.height)
        assertTrue(lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0)
        assertEquals("touchable, so exploring by touch finds it", 0, lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    }

    // ---------- what the screen reader sees, and click forwarding ----------
    @Test fun overlayViewIsANamedButtonThatForwardsClicks() {
        val clicks = mutableListOf<String>()
        val cb = object : LabelOverlayView.Callbacks {
            override fun onOverlayClick(spec: OverlaySpec): Boolean { clicks += "click"; return true }
            override fun onOverlayLongClick(spec: OverlaySpec): Boolean { clicks += "long"; return true }
            override fun onOverlayFocused(spec: OverlaySpec) { clicks += "focus" }
            override fun onOverlayUnfocused(spec: OverlaySpec) {}
        }
        val v = LabelOverlayView(ctx, spec().copy(hint = "توضیح", longClickable = true), cb)
        @Suppress("DEPRECATION") val info = AccessibilityNodeInfo.obtain()
        v.onInitializeAccessibilityNodeInfo(info)
        assertEquals("انتظار", info.contentDescription.toString())
        assertEquals("android.widget.Button", info.className.toString())
        assertEquals("توضیح", info.hintText.toString())
        assertTrue(info.isClickable)
        assertTrue(v.performClick())
        assertTrue(v.performLongClick())
        v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        assertEquals(listOf("click", "long", "focus"), clicks)
    }

    @Test fun gameRegionOverlayOffersSwipeActionsToTheScreenReader() {
        val calls = mutableListOf<Int>()
        val cb = object : LabelOverlayView.Callbacks {
            override fun onOverlayClick(spec: OverlaySpec): Boolean = true
            override fun onOverlayLongClick(spec: OverlaySpec): Boolean = true
            override fun onOverlayFocused(spec: OverlaySpec) {}
            override fun onOverlayUnfocused(spec: OverlaySpec) {}
            override fun onOverlayCustomAction(spec: OverlaySpec, actionId: Int): Boolean { calls += actionId; return true }
        }
        val region = org.hamdel.labels.core.RegionLabel("r1", 0.1, 0.6, 0.2, 0.3, "حرکت")
        val s = spec().copy(region = region, longClickable = true,
            customActions = listOf(org.hamdel.labels.service.CustomAction(R.id.game_action_swipe_up, "بالا"), org.hamdel.labels.service.CustomAction(R.id.game_action_hold, "نگه داشتن")))
        val v = LabelOverlayView(ctx, s, cb)
        @Suppress("DEPRECATION") val info = AccessibilityNodeInfo.obtain()
        v.onInitializeAccessibilityNodeInfo(info)
        val ids = info.actionList.map { it.id }
        assertTrue(ids.contains(R.id.game_action_swipe_up))
        assertTrue(ids.contains(R.id.game_action_hold))
        assertTrue(ids.contains(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertTrue(v.performAccessibilityAction(R.id.game_action_hold, null))
        assertEquals(listOf(R.id.game_action_hold), calls)
    }

    @Test fun gameModeOffChangesNothingForNormalApps() {
        assertFalse(Prefs(ctx).gameMode)
        val host = FakeHost(); val s = service(host)
        s.scanNow()
        assertTrue(host.live.isEmpty())
        assertNull(s.game.activePkg)
    }

    private val started = mutableListOf<LabelService>()
    private val announced = mutableListOf<String>()

    @Before fun clean() {
        ctx.filesDir.listFiles()?.filter { it.name.startsWith("my-labels") }?.forEach { it.delete() }
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(ctx).migrate()
        LabelStore.resetForTests()
        LabelStore.get(ctx).update { it.upsert("android", app, Label(waitBtn.toMatch(), "انتظار")) }
    }

    @After fun reset() { started.forEach { it.onDestroy() }; LabelStore.resetForTests() }

    class SilentSpeaker : Speaker { val spoken = mutableListOf<String>(); override fun speak(text: String) { spoken += text }; override fun stop() {} }

    private fun service(host: FakeHost, speaker: SilentSpeaker = SilentSpeaker()): LabelService =
        Robolectric.buildService(LabelService::class.java).create().get().also {
            it.setUp(speaker, host); it.screenReaderOnOverride = true; it.announceSink = { t -> announced += t }; started += it
        }

    @Test fun doubleTapOnOverlayClicksTheRealControlAndLongPressLongClicks() {
        val host = FakeHost(); val s = service(host)
        @Suppress("DEPRECATION") val real = AccessibilityNodeInfo.obtain()
        real.isClickable = true; real.isLongClickable = true
        s.liveNodes[waitBtn.key] = real
        s.overlays.sync(listOf(spec()))
        assertTrue(s.onOverlayClick(spec()))
        assertTrue(s.onOverlayLongClick(spec()))
        assertEquals(listOf(AccessibilityNodeInfo.ACTION_CLICK, AccessibilityNodeInfo.ACTION_LONG_CLICK), shadowOf(real).performedActions)
    }

    @Test fun clickOnOverlayWhoseControlIsGoneRemovesIt() {
        val host = FakeHost(); val s = service(host)
        @Suppress("DEPRECATION") val real = AccessibilityNodeInfo.obtain()
        real.isClickable = true
        shadowOf(real).setRefreshReturnValue(false)
        s.liveNodes[waitBtn.key] = real
        s.overlays.sync(listOf(spec()))
        assertFalse(s.onOverlayClick(spec()))
        assertFalse(s.overlays.has(waitBtn.key))
        assertTrue(shadowOf(real).performedActions.isEmpty())
    }

    @Test fun screenReaderLandingOnTheControlIsMovedToItsOverlay() {
        lateinit var s: LabelService
        val host = FakeHost { sp -> s.onOverlayFocused(sp); true }
        s = service(host)
        s.overlays.sync(listOf(spec()))
        s.handleFocus(waitBtn, FocusLogic.WINDOW_APPLICATION)
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        assertEquals(listOf(waitBtn.key), host.focused)
        assertTrue("TalkBack reads the overlay itself; nothing else is spoken", announced.isEmpty())
        assertEquals(waitBtn, s.lastTarget) // "Label this" on the overlay renames this control
    }

    @Test fun withoutAnOverlayTheScreenReaderAnnouncesTheLabel() {
        val sp = SilentSpeaker(); val s = service(FakeHost(), sp)
        s.handleFocus(waitBtn, FocusLogic.WINDOW_APPLICATION)
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        assertEquals(listOf("انتظار"), announced)
        assertTrue("the app's own voice is off by default", sp.spoken.isEmpty())
    }

    @Test fun appVoiceIsOnlyUsedWhenChosen() {
        Prefs(ctx).speechMode = Prefs.SPEECH_TTS
        val sp = SilentSpeaker(); val host = FakeHost(); val s = service(host, sp)
        s.overlays.sync(listOf(spec()))
        s.scanNow() // app voice mode takes overlays down
        assertFalse(s.overlays.has(waitBtn.key))
        s.handleFocus(waitBtn, FocusLogic.WINDOW_APPLICATION)
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        assertEquals(listOf("انتظار"), sp.spoken)
        assertTrue(announced.isEmpty())
    }

    @Test fun swipeOutOfAnOverlayContinuesFromTheLabeledControl() {
        lateinit var s: LabelService
        val host = FakeHost { sp -> s.onOverlayFocused(sp); true }
        s = service(host)
        val sendDesc = NodeDescriptor(app, "$app:id/send", "android.widget.Button", text = "ارسال", indexPath = "0/2")
        val first = NodeDescriptor(app, null, "android.widget.TextView", text = "پیام‌ها", indexPath = "0/0")
        @Suppress("DEPRECATION") val sendNode = AccessibilityNodeInfo.obtain()
        s.liveNodes[sendDesc.key] = sendNode
        s.overlays.sync(listOf(spec(next = sendDesc.key)))
        s.handleFocus(waitBtn, FocusLogic.WINDOW_APPLICATION) // moved onto the overlay
        // Swipe right from the one-item overlay window: the screen reader jumps to the first item of the app window.
        s.handleFocus(first, FocusLogic.WINDOW_APPLICATION) { listOf(first.key, waitBtn.key, sendDesc.key) }
        assertEquals(listOf(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS), shadowOf(sendNode).performedActions)
    }

    @Test fun touchingAnotherControlAfterTheOverlayIsLeftAlone() {
        lateinit var s: LabelService
        val host = FakeHost { sp -> s.onOverlayFocused(sp); true }
        s = service(host)
        val sendDesc = NodeDescriptor(app, "$app:id/send", "android.widget.Button", text = "ارسال", indexPath = "0/2")
        val first = NodeDescriptor(app, null, "android.widget.TextView", text = "پیام‌ها", indexPath = "0/0")
        @Suppress("DEPRECATION") val sendNode = AccessibilityNodeInfo.obtain()
        s.liveNodes[sendDesc.key] = sendNode
        s.overlays.sync(listOf(spec(next = sendDesc.key)))
        s.handleFocus(waitBtn, FocusLogic.WINDOW_APPLICATION)
        ShadowLooper.idleMainLooper(10, TimeUnit.MILLISECONDS)
        @Suppress("DEPRECATION")
        val touch = android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_START)
        android.os.SystemClock.sleep(5)
        s.onAccessibilityEvent(touch)
        s.handleFocus(first, FocusLogic.WINDOW_APPLICATION) { listOf(first.key, waitBtn.key, sendDesc.key) }
        assertTrue(shadowOf(sendNode).performedActions.isEmpty())
    }

    @Test fun swipeDirections() {
        val order = listOf("a", "b", "c", "d")
        assertEquals(SwipeContinuation.Direction.FORWARD, SwipeContinuation.direction(order, "a", "c"))
        assertEquals(SwipeContinuation.Direction.BACKWARD, SwipeContinuation.direction(order, "d", "b"))
        assertNull(SwipeContinuation.direction(order, "b", "c"))
        assertNull(SwipeContinuation.direction(order, "c", "c"))
        assertNull(SwipeContinuation.direction(emptyList(), "a", "c"))
    }

    // ---------- settings migration ----------
    @Test fun usersOfTheAppVoiceIn011MoveToTalkBackOnce() {
        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp.edit().clear().putString("speech_mode", "tts").commit() // what 0.1.1 stored
        val p = Prefs(ctx)
        p.migrate()
        assertEquals(Prefs.SPEECH_TALKBACK, p.speechMode)
        assertFalse(p.appVoice)
        p.speechMode = Prefs.SPEECH_TTS // the user turns the app voice back on
        p.migrate()
        assertTrue(p.appVoice)
        sp.edit().clear().putString("speech_mode", "announce").commit() // 0.1.0 value
        assertEquals(Prefs.SPEECH_TALKBACK, Prefs(ctx).speechMode)
        assertTrue(Build.VERSION.SDK_INT >= 24)
    }
}
