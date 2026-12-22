package org.hamdel.labels

import android.accessibilityservice.GestureDescription
import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.core.RegionLabel
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.CustomAction
import org.hamdel.labels.service.GameItem
import org.hamdel.labels.service.GameItemOrder
import org.hamdel.labels.service.GameSurfaceView
import org.hamdel.labels.service.ImageOps
import org.hamdel.labels.service.LabelService
import org.hamdel.labels.service.OcrPipeline
import org.hamdel.labels.service.PassThroughGesture
import org.hamdel.labels.service.Psm
import org.hamdel.labels.service.TextBlock
import org.hamdel.labels.service.VirtualItems
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/**
 * Game mode, second fix: the whole game screen is ONE layer of virtual items (TalkBack swipes go item by item through
 * all of them, like in a normal app), focus survives re-reads, a double tap becomes a gesture that passes through the
 * layer, and the screenshot is read more completely (enlarged, grey + contrast, more passes, merged).
 */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "fa")
class GameLayerTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun item(key: String, text: String, box: Box, kind: GameItem.Kind = GameItem.Kind.WORD, actions: List<CustomAction> = emptyList()) =
        GameItem(key, text, box, kind, actions = actions, region = RegionLabel(key, 0.0, 0.0, 0.1, 0.1, text))

    private val controls = listOf(
        GameItem("ctl|read", "خواندن دوباره‌ی صفحه", Box(0, 100, 132, 232), GameItem.Kind.READ_AGAIN, longClickable = false),
        GameItem("ctl|grid", "شبکه‌ی صفحه", Box(132, 100, 264, 232), GameItem.Kind.GRID, longClickable = false),
    )

    // An Amirza-like screen: a Persian title row, a solved word, the letter wheel.
    private val title = item("t", "سطح ۱۲", Box(700, 300, 950, 360), GameItem.Kind.LINE)
    private val level = item("l", "Level 5", Box(100, 300, 300, 360), GameItem.Kind.LINE)
    private val word = item("w", "سلام", Box(540, 800, 850, 880))
    private val s1 = item("a1", "س", Box(500, 1610, 580, 1700), GameItem.Kind.LETTER)
    private val l1 = item("a2", "ل", Box(750, 1855, 830, 1945), GameItem.Kind.LETTER)
    private val m1 = item("a3", "م", Box(250, 1855, 330, 1945), GameItem.Kind.LETTER)
    private val a1 = item("a4", "ا", Box(500, 2100, 580, 2190), GameItem.Kind.LETTER)

    // ---------- one list, in reading order ----------

    @Test fun everyItemIsInOneListInReadingOrderWithControlsAtTheEnd() {
        val list = GameItemOrder.order(listOf(a1, s1, word, level, title, m1, l1), controls)
        assertEquals(listOf("Level 5", "سطح ۱۲", "سلام", "س", "ل", "م", "ا", "خواندن دوباره‌ی صفحه", "شبکه‌ی صفحه"), list.map { it.text })
    }

    // ---------- ids and focus across readings ----------

    @Test fun anItemKeepsItsIdWhenTheScreenIsReadAgain() {
        val v = VirtualItems()
        v.update(listOf(word, s1, l1) + controls, null, false)
        val idWord = v.idOf("w")!!; val idS = v.idOf("a1")!!
        // Next reading: the same word a few pixels off with another key, a new letter, one letter gone.
        val moved = word.copy(key = "w2", box = Box(544, 802, 852, 880))
        v.update(listOf(moved, s1, m1) + controls, null, false)
        assertEquals(idWord, v.idOf("w2"))
        assertEquals(idS, v.idOf("a1"))
        assertTrue(v.idOf("a3")!! > idS) // new things get new ids, never an old one
        assertNull(v.idOf("a2"))
    }

    @Test fun focusStaysOnTheSameItemAfterAReRead() {
        val v = VirtualItems()
        v.update(listOf(word, s1, l1) + controls, null, false)
        val focused = v.idOf("a1")!!
        assertNull(v.update(listOf(title, word, s1, l1) + controls, focused, false)) // stays
        assertNull(v.update(listOf(title, word, s1, l1) + controls, null, true))     // not on the layer: left alone
    }

    @Test fun focusGoesToTheFirstItemOnlyOnANewScreen() {
        val v = VirtualItems()
        v.update(listOf(word, s1, l1) + controls, null, false)
        val onL = v.idOf("a2")!!
        // A new screen where the letter is gone: the first game item.
        val shop = item("shop", "فروشگاه", Box(100, 500, 400, 560))
        val play = item("play", "بازی", Box(100, 700, 400, 760))
        assertEquals(v.idOf("shop") ?: -1, -1)
        val move = v.update(listOf(shop, play) + controls, onL, true)!!
        assertEquals(v.idOf("shop"), move.toId)
        // Same screen, the focused letter moved out (read again a bit differently): the nearest item, not the first.
        v.update(listOf(word, s1, l1, m1) + controls, null, false)
        val onM = v.idOf("a3")!!
        val near = v.update(listOf(word, s1, l1) + controls, onM, false)!!
        assertEquals(v.idOf("a1"), near.toId) // "س" is the closest to where "م" was
    }

    @Test fun touchLandsOnTheItemUnderTheFingerOrTheNearestCloseOne() {
        val v = VirtualItems()
        v.update(listOf(word, s1, l1) + controls, null, false)
        assertEquals(v.idOf("a1"), v.hit(540, 1650, 40))
        assertEquals(v.idOf("a1"), v.hit(590, 1650, 40))   // 10 px right of the letter
        assertNull(v.hit(700, 1300, 40))                    // nothing near: nothing
        // A letter inside a bigger item: the smaller one.
        val big = item("big", "بزرگ", Box(400, 1500, 900, 2000))
        v.update(listOf(big, s1), null, false)
        assertEquals(v.idOf("a1"), v.hit(540, 1650, 0))
        assertEquals(v.idOf("big"), v.hit(450, 1550, 0))
        // A game item under the finger wins over a control placed at the same spot.
        val corner = item("c", "۱۰۰", Box(0, 100, 132, 232))
        v.update(listOf(corner) + controls, null, false)
        assertEquals(v.idOf("c"), v.hit(50, 150, 0))
    }

    // ---------- the view: virtual nodes for the screen reader ----------

    private fun surfaceView(clicks: MutableList<String>): GameSurfaceView {
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(am).setEnabled(true)
        shadowOf(am).setTouchExplorationEnabled(true)
        val v = GameSurfaceView(ctx, object : GameSurfaceView.Callbacks {
            override fun onItemClick(item: GameItem): Boolean { clicks += "click:" + item.key; return true }
            override fun onItemLongClick(item: GameItem): Boolean { clicks += "long:" + item.key; return true }
            override fun onItemAction(item: GameItem, actionId: Int): Boolean { clicks += "action:" + item.key + ":" + actionId; return true }
        })
        FrameLayout(ctx).addView(v, 1080, 2400)
        return v
    }

    @Test fun eachItemIsAVirtualNodeWithTextBoundsAndActions() {
        val clicks = mutableListOf<String>()
        val v = surfaceView(clicks)
        val add = CustomAction(R.id.game_action_word_add, "افزودن به کلمه")
        val list = GameItemOrder.order(listOf(s1.copy(actions = listOf(add)), word, title), controls)
        v.setItems(list, newScreen = true)
        val host = v.nodeFor(ExploreByTouchHelper.HOST_ID)!!
        assertEquals(list.size, host.childCount)
        val ids = v.model.ids
        assertEquals(list.map { it.text }, ids.map { v.nodeFor(it)!!.contentDescription.toString() })
        val n = v.nodeFor(v.model.idOf("a1")!!)!!
        assertEquals("android.widget.Button", n.className.toString())
        val r = android.graphics.Rect(); @Suppress("DEPRECATION") n.getBoundsInParent(r)
        assertEquals(android.graphics.Rect(500, 1610, 580, 1700), r)
        val actionIds = n.actionList.map { it.id }
        assertTrue(actionIds.contains(AccessibilityNodeInfoCompat.ACTION_CLICK))
        assertTrue(actionIds.contains(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK))
        assertTrue(actionIds.contains(R.id.game_action_word_add))
        // Double tap, double tap and hold, and the actions menu reach the right item.
        assertTrue(v.performForTest(v.model.idOf("a1")!!, AccessibilityNodeInfoCompat.ACTION_CLICK))
        assertTrue(v.performForTest(v.model.idOf("w")!!, AccessibilityNodeInfoCompat.ACTION_LONG_CLICK))
        assertTrue(v.performForTest(v.model.idOf("a1")!!, R.id.game_action_word_add))
        assertFalse(v.performForTest(v.model.idOf("w")!!, R.id.game_action_word_add)) // not one of its actions
        assertEquals(listOf("click:a1", "long:w", "action:a1:${R.id.game_action_word_add}"), clicks)
    }

    @Test fun screenReaderFocusSurvivesAReReadAndMovesToTheFirstItemOnANewScreen() {
        val v = surfaceView(mutableListOf())
        v.setItems(GameItemOrder.order(listOf(word, s1, l1), controls), newScreen = true)
        assertTrue(v.focusId(v.model.idOf("a2")!!))
        assertEquals("ل", v.focusedItem()!!.text)
        // Re-read: same letter, the word changed around it.
        v.setItems(GameItemOrder.order(listOf(title, s1, l1), controls), newScreen = false)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        assertEquals("ل", v.focusedItem()!!.text)
        // A new screen without that letter: focus goes to the first item.
        v.setItems(GameItemOrder.order(listOf(item("shop", "فروشگاه", Box(100, 500, 400, 560)), item("play", "بازی", Box(100, 700, 400, 760))), controls), newScreen = true)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        assertEquals("فروشگاه", v.focusedItem()!!.text)
        // A node asked for an id that just went away does not crash the screen reader's request.
        assertNotNull(v.nodeFor(9999))
    }

    // ---------- a double tap becomes a gesture through the layer ----------

    private class FakePort(val log: MutableList<String>, var dispatchOk: Boolean = true) : PassThroughGesture.Port {
        val pending = ArrayList<Pair<Long, () -> Unit>>()
        override fun setTouchable(touchable: Boolean, applied: () -> Unit) { log += if (touchable) "touchable" else "pass-through"; applied() }
        override fun dispatch(gesture: Any, done: () -> Unit): Boolean { log += "dispatch:$gesture"; if (dispatchOk) pending += 0L to done; return dispatchOk }
        override fun later(ms: Long, r: () -> Unit) { log += "wait:$ms"; pending += ms to r }
        fun runAll() { while (pending.isNotEmpty()) pending.removeAt(0).second() }
    }

    @Test fun theLayerLetsTheTapThroughOnlyWhileTheGestureRuns() {
        val log = mutableListOf<String>()
        val port = FakePort(log)
        val g = PassThroughGesture(port)
        var after = 0
        g.run("tap1") { after++ }
        port.runAll()
        assertEquals(listOf("pass-through", "wait:${PassThroughGesture.SETTLE_MS}", "dispatch:tap1", "wait:${PassThroughGesture.RESTORE_DELAY_MS}", "touchable"), log)
        assertEquals(1, after)
        // Two gestures close together: touches come back only after the second.
        log.clear()
        g.run("a"); g.run("b"); port.runAll()
        assertEquals(1, log.count { it == "pass-through" })
        assertEquals("touchable", log.last())
        assertEquals(1, log.count { it == "touchable" })
        // A gesture the system refused still gives the touches back.
        log.clear(); port.dispatchOk = false
        g.run("x"); port.runAll()
        assertEquals("touchable", log.last()); assertEquals(0, g.inFlight)
    }

    private val started = mutableListOf<LabelService>()
    @Before fun clean() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(ctx).migrate()
        LabelStore.resetForTests()
    }
    @After fun reset() { started.forEach { it.onDestroy() }; LabelStore.resetForTests() }

    @Test fun doubleTapOnAGameItemSendsOneTapAtItsCentre() {
        val s = Robolectric.buildService(LabelService::class.java).create().get().also {
            it.setUp(); it.screenReaderOnOverride = true; it.announceSink = { }; started += it
        }
        val sent = mutableListOf<GestureDescription>()
        s.game.dispatchOverride = { g, done -> sent += g as GestureDescription; done(); true }
        assertTrue(s.game.click(s1))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals(1, sent.size)
        val stroke = sent.single().getStroke(0)
        assertEquals(org.hamdel.labels.service.GameController.TAP_MS, stroke.duration)
        assertFalse(stroke.willContinue())
        // "Screen grid" and "Read the screen again" are not taps on the game.
        assertTrue(s.game.click(controls[1])); assertTrue(s.game.click(controls[0]))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals(1, sent.size)
        // Double tap and hold: a long press.
        assertTrue(s.game.longClick(word))
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertEquals(org.hamdel.labels.service.GameController.LONG_PRESS_MS, sent.last().getStroke(0).duration)
    }

    // ---------- reading more of the screen ----------

    /** A fake image: its size, brightness, and the history of what was done to it. */
    private data class Img(val w: Int, val h: Int, val luma: Int, val ops: List<String> = emptyList(), val crop: Box? = null)

    private object FakeOps : ImageOps<Img> {
        override fun width(img: Img) = img.w
        override fun height(img: Img) = img.h
        override fun scale(img: Img, factor: Float) = img.copy(w = (img.w * factor).toInt(), h = (img.h * factor).toInt(), ops = img.ops + "scale")
        override fun grayContrast(img: Img) = img.copy(ops = img.ops + "gray")
        override fun invert(img: Img) = img.copy(luma = 255 - img.luma, ops = img.ops + "invert")
        override fun crop(img: Img, box: Box) = img.copy(w = box.width, h = box.height, ops = img.ops + "crop", crop = box)
        override fun meanLuma(img: Img) = img.luma
        override fun recycle(img: Img) {}
    }

    @Test fun theScreenshotIsEnlargedGreyedAndReadInSeveralPasses() {
        assertEquals(1600f / 1080, OcrPipeline.scaleFor(1080, 2400), 0.001f)
        assertEquals(2f, OcrPipeline.scaleFor(720, 1600), 0.001f)
        assertEquals(1f, OcrPipeline.scaleFor(2000, 3000), 0.001f)
        val f = OcrPipeline.scaleFor(800, 1600) // 2x
        val calls = mutableListOf<String>()
        val pipe = OcrPipeline(FakeOps) { img, psm ->
            calls += "${img.ops.joinToString("+")}:$psm"
            when {
                // Pass 1 (enlarged pixels): a title read in part with low confidence, and a wheel letter.
                psm == Psm.SPARSE && "invert" !in img.ops -> listOf(
                    TextBlock("سطح", Box(1200, 600, 1500, 700), 50f), TextBlock("?", Box(1000, 600, 1150, 700), 10f),
                    TextBlock("س", Box(1000, 3200, 1160, 3380), 60f))
                // Pass 2 (inverted, the screen is dark): the same letter again, and light text the first pass missed.
                psm == Psm.SPARSE -> listOf(TextBlock("س", Box(1002, 3202, 1158, 3378), 70f), TextBlock("Play", Box(200, 1400, 600, 1500), 90f))
                // Pass 3: the title line read whole, in the crop's own pixels.
                else -> listOf(TextBlock("سطح", Box(450, 50, 750, 150), 80f), TextBlock("۱۲", Box(250, 50, 400, 150), 78f))
            }
        }
        val words = pipe.read(Img(800, 1600, luma = 60))
        assertEquals(listOf("scale+gray:SPARSE", "scale+gray+invert:SPARSE", "scale+gray+crop:BLOCK"), calls)
        // Everything is back in screen pixels, without doubles, and the title is whole.
        val texts = words.map { it.text }.sorted()
        assertEquals(listOf("Play", "س", "سطح", "۱۲").sorted(), texts)
        assertEquals(Box(500, 1600, 580, 1690), words.single { it.text == "س" }.box)
        assertEquals(Box(100, 700, 300, 750), words.single { it.text == "Play" }.box)
        val twelve = words.single { it.text == "۱۲" }.box
        assertTrue("re-read words are placed back on the screen: $twelve", twelve.top in 280..320 && twelve.left in 580..620)
        assertEquals(2f, f, 0.001f)
    }

    @Test fun aBrightScreenWithEnoughTextIsReadOnceAndSureLinesAreNotReRead() {
        val calls = mutableListOf<Psm>()
        val words = (0 until 8).map { TextBlock("w$it", Box(100, 100 + it * 200, 400, 160 + it * 200), 92f) }
        val out = OcrPipeline(FakeOps) { _, psm -> calls += psm; words }.read(Img(1600, 3200, luma = 200))
        assertEquals(listOf(Psm.SPARSE), calls)
        assertEquals(8, out.size)
    }

    @Test fun aReReadOnlyReplacesWhenItSaysMore() {
        val region = Box(0, 0, 500, 100)
        val first = listOf(TextBlock("سطح", Box(300, 10, 450, 90), 50f))
        val shorter = listOf(TextBlock("س", Box(400, 10, 450, 90), 90f))
        assertEquals(first, OcrPipeline.replaceIfBetter(first, region, shorter))
        val longer = listOf(TextBlock("سطح", Box(300, 10, 450, 90), 70f), TextBlock("دوازده", Box(50, 10, 280, 90), 60f))
        assertEquals(longer, OcrPipeline.replaceIfBetter(first, region, longer))
        // Lines with sure words, and single letters, are not re-read.
        assertTrue(OcrPipeline.regionsToReread(listOf(TextBlock("Play", Box(0, 0, 200, 50), 95f), TextBlock("س", Box(0, 500, 60, 560), 20f))).isEmpty())
    }
}
