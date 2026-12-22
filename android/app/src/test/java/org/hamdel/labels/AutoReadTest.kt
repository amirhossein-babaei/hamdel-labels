package org.hamdel.labels

import org.hamdel.labels.service.AutoItem
import org.hamdel.labels.service.AutoPlanner
import org.hamdel.labels.service.AutoReadPolicy
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.ControlPlacement
import org.hamdel.labels.service.GameDetector
import org.hamdel.labels.service.GameModeState
import org.hamdel.labels.service.NodeSummary
import org.hamdel.labels.service.OcrLayout
import org.hamdel.labels.service.ReadQueue
import org.hamdel.labels.service.TextBlock
import org.hamdel.labels.service.WordBuilder
import org.hamdel.labels.service.WordPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Game mode 0.1.3: Unity's "Game view" screens are detected, the automatic layer turns recognised text into items in
 * reading order, and letter-wheel words become one swipe. The recognizer is faked: the tests feed what Tesseract
 * returns (words with boxes and confidence).
 */
class AutoReadTest {
    private val phone = Box(0, 0, 1080, 2400)
    private val phoneLand = Box(0, 0, 2400, 1080)

    // ---------- detection: Unity says only "Game view" ----------

    /** What TalkBack gets from a Unity game such as Amirza: a few layouts and one leaf named "Game view". */
    private val unityTree = listOf(
        NodeSummary("android.widget.FrameLayout", phone, childCount = 1),
        NodeSummary("android.widget.LinearLayout", phone, childCount = 1),
        NodeSummary("android.widget.FrameLayout", Box(0, 80, 1080, 2400), childCount = 1),
        // The SurfaceView reaches the screen reader as "android.view.View", focusable, named "Game view".
        NodeSummary("android.view.View", Box(0, 80, 1080, 2400), hasText = true, actionable = true, label = "Game view", childCount = 0),
    )

    @Test fun unityGameViewIsAGameScreen() {
        assertTrue(GameDetector.isGameScreen(unityTree, phone))
        // The same with the name on the UnityPlayer layout and an unnamed surface inside it.
        val player = listOf(
            NodeSummary("android.widget.FrameLayout", phoneLand, childCount = 1),
            NodeSummary("android.widget.FrameLayout", phoneLand, hasText = true, label = "Game view", childCount = 1),
            NodeSummary("android.view.View", phoneLand, childCount = 0),
        )
        assertTrue(GameDetector.isGameScreen(player, phoneLand))
    }

    @Test fun placeholderNamesAreNotReadableText() {
        assertTrue(GameDetector.isPlaceholderLabel("Game view"))
        assertTrue(GameDetector.isPlaceholderLabel("  game VIEW "))
        assertFalse(GameDetector.isPlaceholderLabel("Game over"))
        assertFalse(GameDetector.isPlaceholderLabel(null))
        // A Unity screen with an ad's close button and one more control is still a game...
        val withTwo = unityTree + listOf(
            NodeSummary("android.widget.Button", Box(1000, 100, 1070, 170), hasText = true, actionable = true, label = "Close"),
            NodeSummary("android.widget.TextView", Box(10, 100, 300, 170), hasText = true, label = "Ad"),
        )
        assertTrue(GameDetector.isGameScreen(withTwo, phone))
        // ...but with a real interface on top it is not.
        val withMore = withTwo + NodeSummary("android.widget.Button", Box(0, 300, 300, 400), hasText = true, actionable = true, label = "OK")
        assertFalse(GameDetector.isGameScreen(withMore, phone))
    }

    @Test fun unnamedFullScreenCanvasIsAGameButNormalScreensAreNot() {
        val canvas = listOf(NodeSummary("android.widget.FrameLayout", phone, childCount = 1),
            NodeSummary("android.view.View", phone, actionable = true, childCount = 0))
        assertTrue(GameDetector.isGameScreen(canvas, phone))
        // A big picture with a real toolbar: a normal app.
        val gallery = listOf(NodeSummary("android.widget.FrameLayout", phone, childCount = 5),
            NodeSummary("android.widget.ImageView", phone, childCount = 0)) +
            (0 until 4).map { NodeSummary("android.widget.ImageButton", Box(it * 200, 2200, it * 200 + 150, 2350), hasText = true, actionable = true, label = "b$it") }
        assertFalse(GameDetector.isGameScreen(gallery, phone))
        // A list app whose rows say "Game": not a placeholder, not a game.
        val list = listOf(NodeSummary("android.widget.FrameLayout", phone, childCount = 6)) +
            (0 until 6).map { NodeSummary("android.widget.TextView", Box(0, it * 150, 1080, it * 150 + 140), hasText = true, actionable = true, label = "Game $it") }
        assertFalse(GameDetector.isGameScreen(list, phone))
    }

    @Test fun gameViewTurnsGameModeOnAndItIsAnnounced() {
        var now = 0L
        val s = GameModeState({ now }, confirmMs = 1500)
        val detected = GameDetector.isGameScreen(unityTree, phone)
        assertEquals(GameModeState.Change.None, s.update("com.amirza", forced = false, detected = detected))
        now = 1600
        assertEquals(GameModeState.Change.Entered("com.amirza"), s.update("com.amirza", forced = false, detected = detected))
        // GameController says game_mode_on_for on Entered: it must say "حالت بازی فعال شد" (fa) / "Game mode on" (en).
        assertTrue(string("values", "game_mode_on_for").startsWith("حالت بازی فعال شد"))
        assertTrue(string("values-en", "game_mode_on_for").startsWith("Game mode on"))
    }

    private fun string(dir: String, name: String): String {
        val f = listOf(File("src/main/res/$dir/strings.xml"), File("app/src/main/res/$dir/strings.xml")).first { it.isFile }
        return Regex("<string name=\"$name\">(.*?)</string>").find(f.readText())!!.groupValues[1]
    }

    // ---------- recognised text -> items ----------

    /** What the fake recognizer "finds" on an Amirza-like screen (portrait 1080 x 2400). */
    private val amirza = listOf(
        TextBlock("Level", Box(100, 300, 250, 360), 92f), TextBlock("5", Box(270, 300, 300, 360), 88f),
        TextBlock("سطح", Box(800, 300, 950, 360), 85f), TextBlock("۱۲", Box(700, 300, 780, 360), 80f),
        // A solved word in the crossword: one letter per cell, right to left.
        TextBlock("ل", Box(700, 800, 770, 880), 75f), TextBlock("س", Box(780, 800, 850, 880), 77f),
        TextBlock("م", Box(540, 800, 610, 880), 70f), TextBlock("ا", Box(620, 800, 690, 880), 72f),
        // The letter wheel: four letters around a circle.
        TextBlock("س", Box(500, 1610, 580, 1700), 66f), TextBlock("ل", Box(750, 1855, 830, 1945), 61f),
        TextBlock("ا", Box(500, 2100, 580, 2190), 58f), TextBlock("م", Box(250, 1855, 330, 1945), 63f),
        // Noise: a stroke read as "|" and a picture read as a letter with low confidence.
        TextBlock("|", Box(20, 1000, 30, 1100), 90f), TextBlock("ق", Box(900, 1300, 960, 1360), 20f),
    )

    @Test fun cleanDropsNoiseAndLowConfidence() {
        val c = OcrLayout.clean(amirza)
        assertFalse(c.any { it.text == "|" })
        assertFalse(c.any { it.text == "ق" })
        assertEquals("Play", OcrLayout.clean(listOf(TextBlock(" «Play» ", Box(0, 0, 10, 10)))).single().text)
    }

    @Test fun wordsAreGroupedIntoLinesAndLettersStayAlone() {
        val g = OcrLayout.group(amirza)
        val byText = g.associateBy { it.text }
        assertEquals(AutoItem.Kind.LINE, byText.getValue("Level 5").kind)
        assertEquals(AutoItem.Kind.LINE, byText.getValue("سطح ۱۲").kind)
        // Letters in neighbouring cells are joined (right to left) into the word.
        assertEquals(AutoItem.Kind.WORD, byText.getValue("سلام").kind)
        assertEquals(Box(540, 800, 850, 880), byText.getValue("سلام").box)
        // The four wheel letters are four items.
        assertEquals(4, g.count { it.kind == AutoItem.Kind.LETTER })
        assertEquals(7, g.size)
    }

    @Test fun itemsComeInReadingOrderRightToLeftForPersian() {
        val items = AutoPlanner.plan(amirza, emptyList(), phone, emptyList(), 48)
        assertEquals(listOf("Level 5", "سطح ۱۲", "سلام", "س", "ل", "م", "ا"), items.map { it.text })
    }

    @Test fun userLabelsWinAndSmallItemsAreMadeFindable() {
        val items = AutoPlanner.plan(amirza, listOf(Box(530, 790, 860, 890)), phone, emptyList(), 48)
        assertFalse(items.any { it.text == "سلام" })
        assertEquals(6, items.size)
        // A tiny letter grows around its centre to the smallest touchable size.
        val tiny = AutoPlanner.plan(listOf(TextBlock("ب", Box(500, 500, 510, 520))), emptyList(), phone, emptyList(), 48)
        assertEquals(Box(481, 486, 529, 534), tiny.single().box)
        // Things under the status bar are moved off it (or dropped when nothing is left).
        val bar = Box(0, 0, 1080, 80)
        assertTrue(AutoPlanner.plan(listOf(TextBlock("12:30", Box(10, 10, 200, 60))), emptyList(), phone, listOf(bar), 48).isEmpty())
        // At most MAX_ITEMS.
        val many = (0 until 60).map { TextBlock("w$it", Box((it % 6) * 180, 100 + (it / 6) * 200, (it % 6) * 180 + 100, 160 + (it / 6) * 200)) }
        assertEquals(AutoPlanner.MAX_ITEMS, AutoPlanner.plan(many, emptyList(), phone, emptyList(), 48).size)
    }

    @Test fun keysAreStableAndUnique() {
        val a = AutoItem("س", Box(500, 1610, 580, 1700), AutoItem.Kind.LETTER)
        val moved = a.copy(box = Box(502, 1610, 582, 1700)) // the same letter, a few pixels off on the next reading
        assertEquals(AutoPlanner.key("p", a), AutoPlanner.key("p", moved))
        val keys = AutoPlanner.keys("p", listOf(a, a, a))
        assertEquals(3, keys.toSet().size)
    }

    @Test fun secondPassAddsOnlyWhatTheFirstMissed() {
        val first = listOf(TextBlock("Play", Box(100, 100, 300, 160)))
        val second = listOf(TextBlock("Play", Box(102, 101, 298, 158)), TextBlock("Shop", Box(100, 400, 300, 460)))
        assertEquals(listOf("Play", "Shop"), OcrLayout.mergePasses(first, second).map { it.text })
    }

    // ---------- when to read ----------

    @Test fun readsFirstThenOnlyWhenTheScreenChangedAndSettled() {
        var now = 0L
        val p = AutoReadPolicy({ now })
        val h1 = 0x0F0F0F0F0F0F0F0FL
        assertTrue(p.onHash(h1)); p.markRead(h1)
        now = 5000
        assertFalse(p.onHash(h1))               // same screen
        val h2 = h1 xor 0xFFFFL
        assertFalse(p.onHash(h2))               // changed, still moving
        assertTrue(p.onHash(h2)); p.markRead(h2) // changed and settled
        now = 6000
        val h3 = h2 xor 0xFF00000000L
        assertFalse(p.onHash(h3)); assertFalse(p.onHash(h3)) // too soon after the last reading
        now = 9500
        assertTrue(p.onHash(h3))
        p.reset(); assertTrue(p.onHash(h3))
    }

    @Test fun onlyTheNewestReadingCountsAndNoneRunTwice() {
        val q = ReadQueue()
        assertEquals(1, q.request())
        assertNull(q.request())                 // queued while reading
        assertTrue(q.finished(1))
        assertTrue(q.takeAgain()); assertFalse(q.takeAgain())
        assertEquals(2, q.request())
        q.cancel()                              // game left while reading
        assertFalse(q.finished(2))              // stale result dropped
        assertEquals(4, q.request())
    }

    // ---------- build a word ----------

    @Test fun lettersArePickedOnceAndSwipedInOrder() {
        val w = WordBuilder()
        assertTrue(w.add("k1", "س", 540 to 1655))
        assertFalse(w.add("k1", "س", 540 to 1655)) // a tile is used once
        assertTrue(w.add("k2", "ل", 790 to 1900))
        assertTrue(w.add("k3", "ا", 540 to 2145))
        assertTrue(w.add("k4", "م", 290 to 1900))
        assertEquals("سلام", w.word)
        val pts = WordPath.points(w.letters.map { it.center })
        assertEquals(listOf(540 to 1655, 790 to 1900, 540 to 2145, 290 to 1900), pts)
        assertEquals(120L + 220 * 3, WordPath.durationMs(pts, 60_000))
        assertEquals(500L, WordPath.durationMs(pts, 500))
        assertEquals("م", w.removeLast()!!.letter); assertEquals("سلا", w.word)
        w.clear(); assertTrue(w.isEmpty); assertNull(w.removeLast())
    }

    @Test fun pathDropsRepeatsAndOneLetterStillMoves() {
        assertEquals(listOf(1 to 1, 5 to 5), WordPath.points(listOf(1 to 1, 1 to 1, 5 to 5)))
        assertEquals(listOf(1 to 1, 3 to 3), WordPath.points(listOf(1 to 1)))
        assertEquals(11, WordPath.length(listOf(0 to 0, 3 to 4, 3 to 10)))
    }

    // ---------- the always-there items ----------

    @Test fun controlItemsSitInTheCornerBelowTheStatusBar() {
        val bar = Box(0, 0, 1080, 80)
        assertEquals(Box(0, 99, 132, 231), ControlPlacement.corner(phone, listOf(bar), 132, 0))
        assertEquals(Box(132, 99, 264, 231), ControlPlacement.corner(phone, listOf(bar), 132, 1))
        assertEquals(Box(0, 0, 132, 132), ControlPlacement.corner(phone, emptyList(), 132, 0))
    }

    @Test fun aNewScreenIsSaidOnlyWhenMostItemsChanged() {
        assertFalse(ControlPlacement.changedMuch(listOf("a", "b"), listOf("a", "b", "c")))
        assertTrue(ControlPlacement.changedMuch(listOf("a", "b", "c"), listOf("x", "y", "a")))
        assertTrue(ControlPlacement.changedMuch(emptyList(), listOf("a")))
        assertFalse(ControlPlacement.changedMuch(emptyList(), emptyList()))
    }
}
