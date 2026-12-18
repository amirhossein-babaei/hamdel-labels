package org.hamdel.labels

import org.hamdel.labels.core.HLabelsParser
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.Merger
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.ParseResult
import org.hamdel.labels.core.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoreTest {
    private val sample = """
        {"format":"hamdel-labels","version":1,
         "pack":{"name":"Test","author":"Team Hamdel","language":"fa"},
         "targets":[{"platform":"android","app":"com.example.notes","labels":[
            {"match":{"resourceId":"com.example.notes:id/fab"},"label":"یادداشت تازه","role":"button"},
            {"match":{"className":"android.widget.ImageButton","indexPath":"0/1/2"},"label":"منو"}]}]}
    """.trimIndent()

    private fun ok(text: String): Pack = (HLabelsParser.parse(text) as ParseResult.Ok).pack
    private fun problems(text: String) = (HLabelsParser.parse(text) as ParseResult.Invalid).problems

    @Test fun parsesValidPack() {
        val p = ok(sample)
        assertEquals("Test", p.info.name)
        assertEquals(2, p.labelCount)
        assertEquals("یادداشت تازه", p.targets[0].labels[0].label)
    }

    @Test fun roundTripKeepsEverything() {
        val p = ok(sample)
        val again = ok(p.toJsonString())
        assertEquals(p.targets, again.targets)
        assertEquals(p.info.name, again.info.name)
    }

    @Test fun acceptsBom() { ok("\uFEFF" + sample) }

    @Test fun samplePacksInRepoAreValid() {
        val dir = listOf(File("../../packs"), File("../packs"), File("packs")).firstOrNull { it.isDirectory } ?: return
        val files = dir.listFiles { f -> f.name.endsWith(".hlabels") }!!
        assertTrue(files.isNotEmpty())
        files.forEach { assertTrue(it.name, HLabelsParser.parse(it.readText()) is ParseResult.Ok) }
    }

    @Test fun rejectsBadJsonInPersian() {
        val p = problems("{not json")
        assertTrue(p[0].fa.contains("JSON"))
    }

    @Test fun rejectsWrongFormatAndVersion() {
        val p = problems("""{"format":"x","version":2,"pack":{"name":"a"},"targets":[]}""")
        assertEquals(setOf("format", "version"), p.map { it.path }.toSet())
    }

    @Test fun reportsEmptyLabelWithNumberAndApp() {
        val p = problems("""{"format":"hamdel-labels","version":1,"pack":{"name":"a"},"targets":[
            {"platform":"android","app":"com.x","labels":[{"match":{"resourceId":"a"},"label":"ok"},{"match":{"resourceId":"b"},"label":"  "}]}]}""")
        assertEquals(1, p.size)
        assertTrue(p[0].fa, p[0].fa.contains("۲") && p[0].fa.contains("com.x"))
    }

    @Test fun rejectsEmptyMatchUnknownFieldsAndBadPath() {
        val p = problems("""{"format":"hamdel-labels","version":1,"pack":{"name":"a"},"targets":[
            {"platform":"ios","app":"com.x","labels":[{"match":{},"label":"a"},{"match":{"foo":"1"},"label":"b"},
             {"match":{"indexPath":"1/a"},"label":"c"}]}]}""")
        val paths = p.map { it.path }
        assertTrue(paths.contains("targets[0].platform"))
        assertTrue(paths.contains("targets[0].labels[0].match"))
        assertTrue(paths.contains("targets[0].labels[1].match.foo"))
        assertTrue(paths.contains("targets[0].labels[2].match.indexPath"))
    }

    @Test fun matcherPrefersMostSpecificAndRequiresAllFields() {
        val p = ok(sample)
        val fab = NodeDescriptor("com.example.notes", resourceId = "com.example.notes:id/fab", className = "android.widget.ImageButton", indexPath = "0/0")
        assertEquals("یادداشت تازه", Matcher.find(p, "android", fab)?.label)
        val menu = NodeDescriptor("com.example.notes", className = "android.widget.ImageButton", indexPath = "0/1/2")
        assertEquals("منو", Matcher.find(p, "android", menu)?.label)
        val other = NodeDescriptor("com.example.notes", className = "android.widget.ImageButton", indexPath = "0/1/3")
        assertNull(Matcher.find(p, "android", other))
        assertNull(Matcher.find(p, "android", fab.copy(packageName = "com.other")))
        // App name is case-insensitive
        assertNotNull(Matcher.find(p, "android", fab.copy(packageName = "COM.EXAMPLE.NOTES")))
    }

    @Test fun matcherTieGoesToEarlierLabel() {
        val p = Pack.empty()
            .upsert("android", "a", Label(mapOf("text" to "x"), "first"))
            .upsert("android", "a", Label(mapOf("className" to "B"), "second"))
        assertEquals("first", Matcher.find(p, "android", NodeDescriptor("a", text = "x", className = "B"))?.label)
    }

    @Test fun toMatchUsesResourceIdWhenPresent() {
        assertEquals(mapOf("resourceId" to "r", "className" to "c"), NodeDescriptor("p", "r", "c", indexPath = "0/1").toMatch())
        assertEquals(mapOf("className" to "c", "indexPath" to "0/1"), NodeDescriptor("p", null, "c", indexPath = "0/1").toMatch())
    }

    @Test fun mergeAddsNewAndCountsDuplicates() {
        val mine = ok(sample)
        val r = Merger.merge(mine, ok(sample))
        assertEquals(0, r.added); assertEquals(2, r.duplicates); assertEquals(2, r.pack.labelCount)
        val other = Pack.empty().upsert("web", "www.example.com", Label(mapOf("selector" to "#a"), "A"))
        val r2 = Merger.merge(mine, other)
        assertEquals(1, r2.added); assertEquals(2, r2.pack.targets.size)
    }

    @Test fun mergeConflictChoices() {
        val mine = ok(sample)
        val theirs = Pack.empty().upsert("android", "com.example.notes", Label(mapOf("resourceId" to "com.example.notes:id/fab"), "افزودن"))
        assertEquals(1, Merger.conflicts(mine, theirs).size)
        val keep = Merger.merge(mine, theirs) { Resolution.KEEP_MINE }
        assertEquals("یادداشت تازه", keep.pack.targets[0].labels[0].label); assertEquals(1, keep.kept)
        val take = Merger.merge(mine, theirs) { Resolution.TAKE_THEIRS }
        assertEquals("افزودن", take.pack.targets[0].labels[0].label); assertEquals(2, take.pack.labelCount)
        val both = Merger.merge(mine, theirs) { Resolution.KEEP_BOTH }
        assertEquals(3, both.pack.labelCount)
        // mine stays first, so it is the one spoken
        val fab = NodeDescriptor("com.example.notes", resourceId = "com.example.notes:id/fab")
        assertEquals("یادداشت تازه", Matcher.find(both.pack, "android", fab)?.label)
    }

    @Test fun exportOneApp() {
        val p = ok(sample).upsert("web", "example.com", Label(mapOf("selector" to "#x"), "X"))
        val one = p.onlyApp("android", "com.example.notes")
        assertEquals(1, one.targets.size)
        assertTrue(HLabelsParser.parse(one.toJsonString()) is ParseResult.Ok)
    }

    @Test fun removeLastLabelDropsTarget() {
        var p = Pack.empty().upsert("android", "a", Label(mapOf("text" to "x"), "X"))
        p = p.remove("android", "a", p.targets[0].labels[0])
        assertEquals(0, p.targets.size)
    }
}
