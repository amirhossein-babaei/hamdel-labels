package org.hamdel.labels

import android.accessibilityservice.GestureDescription
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamdel.labels.core.DHash
import org.hamdel.labels.core.GameScreen
import org.hamdel.labels.core.GameSection
import org.hamdel.labels.core.HLabelsParser
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.core.RegionLabel
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.GameDetector
import org.hamdel.labels.service.GameItem
import org.hamdel.labels.service.LabelService
import org.hamdel.labels.service.NodeSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** The fixes made for 0.1.3 on top of the game mode contribution (review of pull request 2). */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "fa")
class GameFixesTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val phone = Box(0, 0, 1080, 2400)
    private val started = mutableListOf<LabelService>()

    @Before fun clean() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(ctx).migrate()
        LabelStore.resetForTests()
    }
    @After fun reset() { started.forEach { it.onDestroy() }; LabelStore.resetForTests() }

    private fun service(said: MutableList<String>): LabelService =
        Robolectric.buildService(LabelService::class.java).create().get().also {
            it.setUp(); it.screenReaderOnOverride = true; it.announceSink = { t -> said += t }; started += it
        }

    private val letter = GameItem("a1", "س", Box(500, 1610, 580, 1700), GameItem.Kind.LETTER,
        region = RegionLabel("a1", 0.4, 0.6, 0.1, 0.05, "س"))
    private val submit = GameItem("ctl|word", "ثبت کلمه", Box(0, 100, 132, 232), GameItem.Kind.SUBMIT_WORD, longClickable = false)

    // ---------- automatic detection: only sure signs of a game ----------

    @Test fun autoDetectionTakesOnlySureSignsOfAGame() {
        val unity = listOf(NodeSummary("android.widget.FrameLayout", phone, childCount = 1),
            NodeSummary("android.view.View", phone, hasText = true, actionable = true, label = "Game view", childCount = 0))
        assertTrue(GameDetector.isAutoGame(unity, phone, isGameApp = false))
        assertTrue(GameDetector.isAutoGame(listOf(NodeSummary("com.unity3d.player.UnityPlayer", phone)), phone, false))
        // A full-screen video, the camera preview or a map: a plain surface is not enough.
        val video = listOf(NodeSummary("android.widget.FrameLayout", phone, childCount = 1), NodeSummary("android.view.SurfaceView", phone))
        assertFalse(GameDetector.isAutoGame(video, phone, isGameApp = false))
        val camera = listOf(NodeSummary("android.view.TextureView", phone, childCount = 0))
        assertFalse(GameDetector.isAutoGame(camera, phone, false))
        // A loading screen / an app that gives the screen reader nothing (a bank app): not a game by itself...
        assertFalse(GameDetector.isAutoGame(emptyList(), phone, false))
        assertFalse(GameDetector.isAutoGame(listOf(NodeSummary("android.widget.FrameLayout", phone)), phone, false))
        // ...but an app whose system category is "game" with nothing to read is.
        assertTrue(GameDetector.isAutoGame(video, phone, isGameApp = true))
        // A button or a list row called "Game" is not an engine placeholder.
        assertFalse(GameDetector.isPlaceholderLabel("Game"))
        val gameButton = listOf(NodeSummary("android.widget.FrameLayout", phone, childCount = 1),
            NodeSummary("android.widget.Button", phone, hasText = true, actionable = true, label = "Game", childCount = 0))
        assertFalse(GameDetector.isAutoGame(gameButton, phone, false))
        // "Label this" (the user asked) still sees an empty screen as one to label places on.
        assertTrue(GameDetector.isGameScreen(emptyList(), phone))
    }

    // ---------- touches ----------

    @Test fun onAndroid10AndOlderATapIsNotSentAndTheUserHearsWhy() {
        val said = mutableListOf<String>()
        val s = service(said)
        val sent = mutableListOf<GestureDescription>()
        s.game.dispatchOverride = { g, done -> sent += g as GestureDescription; done(true); true }
        s.game.apiLevel = 29
        s.game.click(letter)
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertTrue(sent.isEmpty())
        assertTrue(said.toString(), said.any { it.contains("اندروید ۱۱") })
    }

    @Test fun submitWordSaysTheResultOnlyAfterTheSwipeEnded() {
        val said = mutableListOf<String>()
        val s = service(said)
        s.game.dispatchOverride = { _, done -> done(false); true } // the system cancels both tries
        s.game.customAction(letter, R.id.game_action_word_add)
        said.clear()
        s.game.click(submit)
        assertTrue("nothing said before the swipe ran: $said", said.none { it.contains("کشیده شد") })
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS)
        assertTrue(said.toString(), said.any { it.contains("نشد کلمه‌ی") })
        assertTrue(said.toString(), said.none { it.contains("کشیده شد") })
    }

    @Test fun readTheScreenIsNeverSilentWithGameModeOff() {
        // The Quick Settings tile with game mode off and nothing in front that can be read: a clear message, not silence.
        assertFalse(Prefs(ctx).gameMode)
        val said = mutableListOf<String>()
        val s = service(said)
        s.game.readScreen()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertTrue(said.toString(), said.isNotEmpty())
    }

    // ---------- the layer ----------

    @Test fun readTextIsNotAnnouncedAsAButtonAndHasNoHintOnEachItem() {
        assertEquals("android.widget.TextView", GameItem("w", "سلام", phone, GameItem.Kind.WORD).role)
        assertEquals("android.widget.TextView", GameItem("l", "سطح ۱۲", phone, GameItem.Kind.LINE).role)
        assertEquals("android.widget.Button", GameItem("a", "س", phone, GameItem.Kind.LETTER).role)
        assertEquals("android.widget.Button", GameItem("u", "شروع", phone, GameItem.Kind.USER).role)
    }

    @Test fun gridCellsUsePersianDigitsAndCountsUsePlurals() {
        val fa = ctx.resources
        assertEquals("ردیف ۲، ستون ۳", fa.getString(R.string.grid_cell, 2, 3))
        val en = ctx.createConfigurationContext(android.content.res.Configuration(fa.configuration).apply { setLocale(java.util.Locale.ENGLISH) }).resources
        assertEquals("1 item found on the screen.", en.getQuantityString(R.plurals.auto_found, 1, 1))
        assertEquals("5 items found on the screen.", en.getQuantityString(R.plurals.auto_found, 5, 5))
    }

    // ---------- the "game" section ----------

    private fun file(regions: String) = """{"format":"hamdel-labels","version":1,"pack":{"name":"t"},"targets":[
        {"platform":"android","app":"com.game","labels":[],"game":{"version":1,"regions":[$regions]}}]}"""

    private fun problemsOf(text: String) = (HLabelsParser.parse(text) as? org.hamdel.labels.core.ParseResult.Invalid)?.problems ?: emptyList()

    @Test fun duplicateRegionIdsAndTooLongTextsAreRejected() {
        val r = """{"id":"r1","x":0.1,"y":0.1,"w":0.2,"h":0.2,"label":"A"}"""
        assertTrue(HLabelsParser.parse(file(r)) is org.hamdel.labels.core.ParseResult.Ok)
        val dup = problemsOf(file("$r,$r"))
        assertTrue(dup.toString(), dup.any { it.path.endsWith("regions[1].id") })
        val long = problemsOf(file("""{"id":"r1","x":0.1,"y":0.1,"w":0.2,"h":0.2,"label":"${"x".repeat(501)}"}"""))
        assertTrue(long.toString(), long.any { it.path.endsWith("regions[0].label") })
    }

    @Test fun importingTheSameScreenFromAnotherPhoneDoesNotAddASecondScreen() {
        val mine = GameSection(listOf(GameScreen("s1", "8f3a01c2d4e5b6a7", "Menu", "landscape")),
            listOf(RegionLabel("r1", 0.1, 0.1, 0.2, 0.2, "Play", screen = "s1", orientation = "landscape")))
        // The same menu, read on another phone: 3 bits differ.
        val h = DHash.fromHex("8f3a01c2d4e5b6a7")!! xor 0b10101L
        val theirs = GameSection(listOf(GameScreen("s1", DHash.toHex(h), "Menu", "landscape")),
            listOf(RegionLabel("r1", 0.5, 0.5, 0.2, 0.2, "Shop", screen = "s1", orientation = "landscape")))
        val (merged, added, _) = GameSection.merge(mine, theirs)
        assertEquals(1, merged.screens.size)
        assertEquals(1, added)
        assertTrue(merged.regions.all { it.screen == "s1" })
        // A really different screen is still a new one.
        val other = GameSection(listOf(GameScreen("s9", DHash.toHex(h.inv()), null, "landscape")), emptyList())
        assertEquals(2, GameSection.merge(mine, other).first.screens.size)
    }
}
