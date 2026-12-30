package org.hamdel.labels

import org.hamdel.labels.core.DHash
import org.hamdel.labels.core.Drag
import org.hamdel.labels.core.GameScreen
import org.hamdel.labels.core.GameSection
import org.hamdel.labels.core.HLabelsParser
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Merger
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.ParseResult
import org.hamdel.labels.core.RegionLabel
import org.hamdel.labels.core.StorageMigrations
import org.hamdel.labels.service.Box
import org.hamdel.labels.service.GameDetector
import org.hamdel.labels.service.GameModeState
import org.hamdel.labels.service.GestureMath
import org.hamdel.labels.service.NodeSummary
import org.hamdel.labels.service.PlacementGrid
import org.hamdel.labels.service.ReadingOrder
import org.hamdel.labels.service.RegionGeometry
import org.hamdel.labels.service.RegionPlanner
import org.hamdel.labels.service.ScreenTracker
import org.hamdel.labels.service.TextBlock
import org.hamdel.labels.service.Throttle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Game mode: positions, screen fingerprints, the "game" section of .hlabels, storage migration and the decisions around them. */
class GameTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---------- coordinates ----------
    private val phone = Box(0, 0, 1080, 2400)
    private val phoneLand = Box(0, 0, 2400, 1080)
    private val tabletLand = Box(0, 0, 2560, 1600)

    @Test fun positionsAreStoredAsFractionsAndSurviveOtherResolutions() {
        val f = RegionGeometry.normalize(Box(1200, 540, 1440, 756), phoneLand)
        assertEquals(0.5, f[0], 1e-9); assertEquals(0.5, f[1], 1e-9); assertEquals(0.1, f[2], 1e-9); assertEquals(0.2, f[3], 1e-9)
        val r = RegionLabel("r1", f[0], f[1], f[2], f[3], "Play", orientation = "landscape")
        assertEquals(Box(1200, 540, 1440, 756), RegionGeometry.toBox(r, phoneLand))
        // Same place, scaled, on a tablet with another resolution and aspect ratio.
        assertEquals(Box(1280, 800, 1536, 1120), RegionGeometry.toBox(r, tabletLand))
    }

    @Test fun normaliseClampsToTheScreenAndRounds() {
        val f = RegionGeometry.normalize(Box(-50, 2300, 200, 2600), phone)
        assertEquals(0.0, f[0], 1e-9); assertEquals(0.9583, f[1], 1e-9)
        assertEquals(0.1852, f[2], 1e-9); assertEquals(0.0417, f[3], 1e-9)
        assertTrue(RegionGeometry.normalize(Box(5000, 5000, 5100, 5100), phone).all { it == 0.0 })
    }

    @Test fun orientationDecidesWhereARegionApplies() {
        assertEquals("portrait", RegionGeometry.orientationOf(phone))
        assertEquals("landscape", RegionGeometry.orientationOf(phoneLand))
        val land = RegionLabel("r1", 0.1, 0.1, 0.1, 0.1, "x", orientation = "landscape")
        assertTrue(RegionGeometry.applies(land, "landscape"))
        assertFalse(RegionGeometry.applies(land, "portrait"))
        assertTrue(RegionGeometry.applies(land.copy(orientation = null), "portrait"))
    }

    @Test fun swipeEndsStayOnScreen() {
        assertEquals(540 to 1038, GestureMath.dragEnd(540 to 1200, "up", 0.15, phone))   // 15% of 1080 = 162
        assertEquals(1079 to 1200, GestureMath.dragEnd(1000 to 1200, "right", 0.5, phone))
        assertEquals(0 to 1200, GestureMath.dragEnd(100 to 1200, "left", 0.5, phone))
        assertEquals(540 to 1362, GestureMath.dragEnd(540 to 1200, "down", 0.15, phone))
    }

    @Test fun gridCoversTheScreenAndNamesSavedPlaces() {
        val cells = PlacementGrid.cells(phoneLand)
        assertEquals(25, cells.size)
        assertEquals(phoneLand.area, cells.sumOf { it.box.area })
        assertEquals(Box(0, 0, 480, 216), cells.first().box)
        assertEquals(Box(1920, 864, 2400, 1080), cells.last().box)
        val parts = PlacementGrid.cells(cells[12].box, PlacementGrid.ZOOM, PlacementGrid.ZOOM)
        assertEquals(9, parts.size)
        assertTrue(parts.all { cells[12].box.contains(it.box) })
        val play = RegionLabel("r1", 0.45, 0.45, 0.1, 0.1, "Play")
        val placed = listOf(play to RegionGeometry.toBox(play, phoneLand))
        assertEquals(listOf("Play"), PlacementGrid.labelsIn(cells[12].box, placed))
        assertTrue(PlacementGrid.labelsIn(cells[0].box, placed).isEmpty())
    }

    // ---------- dHash ----------
    /** Big blocks of grey, like a game menu; [seed] picks the pattern. */
    private fun image(w: Int, h: Int, seed: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val g = (((x * 6 / w) * 37 + (y * 6 / h) * 91 + seed * 53) * 7919) % 256
        (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }

    @Test fun sameScreenGivesTheSameHashAndSmallNoiseStaysClose() {
        val a = image(270, 600, 1)
        assertEquals(DHash.of(a, 270, 600), DHash.of(a.copyOf(), 270, 600))
        val noisy = a.copyOf()
        for (i in noisy.indices step 3) {
            val g = ((noisy[i] and 0xFF) + (i * 31) % 13 - 6).coerceIn(0, 255)
            noisy[i] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }
        assertTrue(DHash.distance(DHash.of(a, 270, 600), DHash.of(noisy, 270, 600)) <= DHash.DEFAULT_THRESHOLD)
    }

    @Test fun differentScreensAreFarApart() {
        val h1 = DHash.of(image(270, 600, 1), 270, 600)
        val h2 = DHash.of(image(270, 600, 2), 270, 600)
        assertTrue(DHash.distance(h1, h2) > DHash.DEFAULT_THRESHOLD)
    }

    @Test fun hashIsResolutionIndependentAndHexRoundTrips() {
        // The same picture at two resolutions gives (nearly) the same fingerprint.
        val small = DHash.of(image(270, 600, 3), 270, 600)
        val big = DHash.of(image(540, 1200, 3), 540, 1200)
        assertTrue(DHash.distance(small, big) <= 2)
        val hex = DHash.toHex(big)
        assertEquals(16, hex.length)
        assertEquals(big, DHash.fromHex(hex))
        assertEquals(-1L, DHash.fromHex("ffffffffffffffff"))
        assertNull(DHash.fromHex("123"))
        assertEquals(64, DHash.distance(0L, -1L))
    }

    @Test fun bestMatchHonoursThresholdOrientationAndOrder() {
        val h = 0x0F0F0F0F0F0F0F0FL
        val screens = listOf(
            GameScreen("s1", DHash.toHex(h xor 0x7L), "Menu", "landscape"),       // 3 bits away
            GameScreen("s2", DHash.toHex(h xor 0x1L), "Shop", "portrait"),        // 1 bit, other orientation
            GameScreen("s3", DHash.toHex(h xor 0xFFFFFFL), "Map", "landscape"),   // 24 bits away
        )
        assertEquals("s1", DHash.bestMatch(screens, h, "landscape")?.id)
        assertEquals("s2", DHash.bestMatch(screens, h, "portrait")?.id)
        assertNull(DHash.bestMatch(screens.take(1), h, "landscape", threshold = 2))
        assertNull(DHash.bestMatch(listOf(screens[2]), h, "landscape"))
    }

    // ---------- detection and state ----------
    @Test fun detectsUnityAndSurfaceScreensButNotNormalApps() {
        val unity = listOf(NodeSummary("android.widget.FrameLayout", phoneLand), NodeSummary("android.view.SurfaceView", phoneLand, actionable = true))
        assertTrue(GameDetector.isGameScreen(unity, phoneLand))
        assertTrue(GameDetector.isGameScreen(listOf(NodeSummary("com.unity3d.player.UnityPlayer", phoneLand)), phoneLand))
        assertTrue(GameDetector.isGameScreen(emptyList(), phone))
        assertTrue(GameDetector.isGameScreen(listOf(NodeSummary("android.widget.FrameLayout", phone)), phone))
        // A normal app: lots of buttons and text.
        val app = listOf(NodeSummary("android.widget.FrameLayout", phone)) +
            (0 until 6).map { NodeSummary("android.widget.Button", Box(0, it * 100, 300, it * 100 + 90), hasText = true, actionable = true) }
        assertFalse(GameDetector.isGameScreen(app, phone))
        // A small video surface inside a normal screen is not a game.
        val video = listOf(NodeSummary("android.widget.FrameLayout", phone), NodeSummary("android.view.TextureView", Box(0, 0, 1080, 600)),
            NodeSummary("android.widget.TextView", Box(0, 700, 1080, 800), hasText = true))
        assertFalse(GameDetector.isGameScreen(video, phone))
    }

    @Test fun detectedGameNeedsToStayAMomentButMarkedAppIsAtOnce() {
        var now = 0L
        val s = GameModeState({ now }, confirmMs = 1500)
        assertEquals(GameModeState.Change.None, s.update("com.game", forced = false, detected = true))
        assertTrue(s.pendingMs > 0)
        now = 1000; assertEquals(GameModeState.Change.None, s.update("com.game", false, true))
        now = 1600; assertEquals(GameModeState.Change.Entered("com.game"), s.update("com.game", false, true))
        assertEquals(0L, s.pendingMs)
        now = 1700; assertEquals(GameModeState.Change.Left("com.game"), s.update("com.chat", false, false))
        assertEquals(GameModeState.Change.Entered("com.marked"), s.update("com.marked", forced = true, detected = false))
        assertEquals(GameModeState.Change.Left("com.marked"), s.update(null, false, false))
        assertNull(s.activePkg)
    }

    @Test fun throttleAllowsOneScreenshotPerInterval() {
        var now = 10_000L
        val t = Throttle(700) { now }
        assertEquals(0L, t.waitMs()); t.mark()
        now += 200; assertEquals(500L, t.waitMs())
        now += 500; assertEquals(0L, t.waitMs())
        t.mark(); t.reset(); assertEquals(0L, t.waitMs())
    }

    @Test fun screenTrackerNeedsTwoEqualResultsToChange() {
        val t = ScreenTracker()
        assertFalse(t.observe("s1")); assertTrue(t.observe("s1")); assertEquals("s1", t.current)
        assertFalse(t.observe(null))             // one odd frame: ignored
        assertFalse(t.observe("s1"))
        assertFalse(t.observe(null)); assertTrue(t.observe(null)); assertNull(t.current)
        assertTrue(t.settled)
    }

    @Test fun recognisedTextIsReadInRows() {
        val blocks = listOf(
            TextBlock("Settings", Box(800, 105, 1000, 145)), TextBlock("Play", Box(100, 100, 300, 150)),
            TextBlock("Quit", Box(100, 400, 300, 450)), TextBlock("بازی", Box(100, 600, 300, 650)), TextBlock("شروع", Box(800, 600, 1000, 650)),
        )
        assertEquals(listOf("Play", "Settings", "Quit", "شروع", "بازی"), ReadingOrder.sort(blocks).map { it.text })
    }

    @Test fun plannerShowsThisScreensAndEveryScreenLabelsOnly() {
        val g = GameSection(
            listOf(GameScreen("s1", "0000000000000000", "Menu", "landscape"), GameScreen("s2", "ffffffffffffffff", "Map", "landscape")),
            listOf(
                RegionLabel("r1", 0.4, 0.8, 0.2, 0.1, "Play", screen = "s1", orientation = "landscape"),
                RegionLabel("r2", 0.0, 0.0, 0.1, 0.1, "Back", orientation = "landscape"),
                RegionLabel("r3", 0.5, 0.5, 0.1, 0.1, "Zoom", screen = "s2", orientation = "landscape"),
                RegionLabel("r4", 0.5, 0.5, 0.1, 0.1, "Portrait only", orientation = "portrait"),
            ),
        )
        assertEquals(listOf("r2", "r1"), RegionPlanner.place(g, "s1", phoneLand, emptyList(), 24).map { it.first.id })
        assertEquals(listOf("r2"), RegionPlanner.place(g, null, phoneLand, emptyList(), 24).map { it.first.id })
        // Kept off the status bar.
        val bar = Box(0, 0, 2400, 60)
        assertEquals(60, RegionPlanner.place(g, null, phoneLand, listOf(bar), 24).single().second.top)
        assertEquals("s2", RegionPlanner.recognise(g, -1L xor 0x3L, "landscape")?.id)
        assertNull(RegionPlanner.recognise(g, 0x00000000FFFFFFFFL, "landscape"))
        assertNull(RegionPlanner.recognise(g, null, "landscape"))
    }

    // ---------- the "game" section of .hlabels ----------
    private val gamePack = """
        {"format":"hamdel-labels","version":1,"pack":{"name":"Game"},
         "targets":[{"platform":"android","app":"com.example.game","labels":[],
           "game":{"version":1,
             "screens":[{"id":"s1","name":"منوی اصلی","hash":"8f3a01c2d4e5b6a7","orientation":"landscape"}],
             "regions":[
               {"id":"r1","screen":"s1","x":0.42,"y":0.8,"w":0.16,"h":0.08,"orientation":"landscape","label":"شروع","role":"button"},
               {"id":"r2","x":0.05,"y":0.6,"w":0.2,"h":0.3,"label":"حرکت","hint":"دسته","drag":{"directions":["up","down","left","right"],"durationMs":800}}]}}]}
    """.trimIndent()

    private fun ok(text: String): Pack = (HLabelsParser.parse(text) as ParseResult.Ok).pack
    private fun problems(text: String) = (HLabelsParser.parse(text) as ParseResult.Invalid).problems

    @Test fun parsesRegionLabelsAndRoundTrips() {
        val p = ok(gamePack)
        val g = p.targets.single().game!!
        assertEquals(2, p.regionCount)
        assertEquals(0, p.labelCount)
        assertEquals("منوی اصلی", g.screens.single().name)
        assertEquals(Drag(Drag.DIRECTIONS, 800), g.regions[1].drag)
        assertNull(g.regions[1].screen)
        val again = ok(p.toJsonString())
        assertEquals(p.targets, again.targets)
    }

    @Test fun packsWithoutGameAreWrittenExactlyAsBefore() {
        val p = Pack.empty("x").upsert("android", "com.x", Label(mapOf("resourceId" to "a"), "پخش"))
        assertFalse(p.toJsonString().contains("game"))
        assertNull(ok(p.toJsonString()).targets.single().game)
    }

    @Test fun badRegionLabelsAreReportedInPersian() {
        val bad = gamePack.replace("\"x\":0.42", "\"x\":0.95").replace("\"screen\":\"s1\",\"x\"", "\"screen\":\"nope\",\"x\"")
            .replace("8f3a01c2d4e5b6a7", "xyz").replace("\"durationMs\":800", "\"durationMs\":5")
        val paths = problems(bad).map { it.path }
        assertTrue(paths.toString(), paths.contains("targets[0].game.screens[0].hash"))
        assertTrue(paths.toString(), paths.contains("targets[0].game.regions[0].x"))
        assertTrue(paths.toString(), paths.contains("targets[0].game.regions[0].screen"))
        assertTrue(paths.toString(), paths.contains("targets[0].game.regions[1].drag"))
        assertTrue(problems(bad).first().fa.contains("com.example.game"))
    }

    @Test fun newerGameSectionsAndUnknownGameFieldsAreIgnoredNotRejected() {
        val newer = gamePack.replace("\"game\":{\"version\":1", "\"game\":{\"version\":7,\"future\":{\"x\":1}")
        assertNull(ok(newer).targets.single().game)
        val extra = gamePack.replace("\"label\":\"شروع\"", "\"label\":\"شروع\",\"shape\":\"circle\"")
            .replace("\"game\":{\"version\":1", "\"game\":{\"version\":1,\"futureList\":[]")
        assertEquals(2, ok(extra).regionCount)
        // Unknown fields outside the game section are still errors (unchanged version-1 rules).
        assertTrue(problems(gamePack.replace("\"game\":{", "\"gaem\":{\"a\":1},\"game\":{")).any { it.path == "targets[0].gaem" })
    }

    @Test fun editingRegionsKeepsScreensTidy() {
        var g = ok(gamePack).targets.single().game!!
        assertEquals("r3", g.newRegionId()); assertEquals("s2", g.newScreenId())
        g = g.upsertRegion(g.regions[0].copy(label = "Start"))
        assertEquals("Start", g.regions[0].label)
        g = g.removeRegion("r1")
        assertTrue(g.screens.isEmpty())          // no label uses s1 any more
        val p = Pack.empty().withGame("android", "com.example.game", g.removeRegion("r2"))
        assertTrue(p.targets.isEmpty())          // nothing left for this app
    }

    @Test fun importMergesScreensByFingerprintAndSkipsDuplicates() {
        val theirs = ok(gamePack)
        val mine = Pack.empty().withGame("android", "com.example.game", GameSection(
            listOf(GameScreen("s1", "0000000000000000", "Other")),
            listOf(RegionLabel("r1", 0.05, 0.6, 0.2, 0.3, "Move"))))
        val r = Merger.merge(mine, theirs)
        val g = r.pack.targets.single().game!!
        assertEquals(2, g.screens.size)                       // their s1 has another hash: kept under a new id
        val theirScreen = g.screens.first { it.hash == "8f3a01c2d4e5b6a7" }
        assertEquals("s2", theirScreen.id)
        assertEquals(theirScreen.id, g.regions.first { it.label == "شروع" }.screen)
        assertEquals(1, r.regionsAdded); assertEquals(1, r.regionsKept)  // "حرکت" is at the same place as my "Move"
        val twice = Merger.merge(r.pack, theirs)
        assertEquals(0, twice.regionsAdded); assertEquals(1, twice.regionsDuplicate)
    }

    // ---------- storage ----------
    private fun store(dir: File) = LabelStore(File(dir, LabelStore.FILE_NAME), File(dir, LabelStore.VERSION_FILE))

    @Test fun storageVersion1IsMigratedUnchangedAndGameLabelsSurviveReopen() {
        assertEquals(2, StorageMigrations.CURRENT)
        val v1 = """{"format":"hamdel-labels","version":1,"pack":{"name":"a"},"targets":[{"platform":"android","app":"com.x","labels":[{"match":{"resourceId":"a"},"label":"پخش"}]}]}"""
        assertEquals(v1, StorageMigrations.migrate(v1, 1))
        val dir = tmp.newFolder()
        File(dir, LabelStore.FILE_NAME).writeText(v1)
        File(dir, LabelStore.VERSION_FILE).writeText("1")
        val s = store(dir)
        assertEquals("پخش", s.pack.targets.single().labels.single().label)
        s.update { it.withGame("android", "com.x", GameSection(regions = listOf(RegionLabel("r1", 0.1, 0.2, 0.3, 0.1, "شلیک")))) }
        assertEquals("2", File(dir, LabelStore.VERSION_FILE).readText())
        val again = store(dir).pack.targets.single()
        assertEquals("پخش", again.labels.single().label)
        assertEquals("شلیک", again.game!!.regions.single().label)
    }

    @Test fun gameOnlyTargetIsKeptAndCounted() {
        val p = Pack.empty().withGame("android", "com.g", GameSection(regions = listOf(RegionLabel("r1", 0.1, 0.1, 0.1, 0.1, "A"))))
        assertNotNull(p.target("android", "com.g"))
        assertEquals(1, p.regionCount)
        assertTrue(p.toJsonString().contains("\"labels\": []"))
    }
}
