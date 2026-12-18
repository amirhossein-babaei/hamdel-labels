package org.hamdel.labels

import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Pack
import org.hamdel.labels.service.FocusLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Labels must only fire on the control they were made for. */
class MatchSafetyTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun pack(app: String, vararg labels: Label) = labels.fold(Pack.empty()) { p, l -> p.upsert("android", app, l) }

    @Test fun classNameAloneOrEmptyNeverMatches() {
        val p = pack("com.a", Label(mapOf("className" to "android.widget.Button"), "x"),
            Label(mapOf("className" to "android.widget.Button", "nearText" to "y"), "y"))
        assertNull(Matcher.find(p, "android", NodeDescriptor("com.a", className = "android.widget.Button", nearText = "y")))
        assertFalse(Matcher.isStrong(emptyMap()))
        assertFalse(Matcher.isStrong(mapOf("className" to "B")))
        assertFalse(Matcher.isStrong(mapOf("resourceId" to " ")))
        assertTrue(Matcher.isStrong(mapOf("className" to "B", "indexPath" to "0/1")))
    }

    @Test fun samePackageRequired() {
        val p = pack("com.a", Label(mapOf("resourceId" to "com.a:id/go"), "برو"))
        assertEquals("برو", Matcher.find(p, "android", NodeDescriptor("com.a", "com.a:id/go"))?.label)
        assertNull(Matcher.find(p, "android", NodeDescriptor("com.b", "com.a:id/go")))
    }

    @Test fun nearTextIsATieBreakerNotARequirement() {
        val p = pack("com.a",
            Label(mapOf("className" to "B", "indexPath" to "0/1", "nearText" to "علی"), "پیام به علی"),
            Label(mapOf("className" to "B", "indexPath" to "0/1", "nearText" to "مریم"), "پیام به مریم"))
        assertEquals("پیام به مریم", Matcher.find(p, "android", NodeDescriptor("com.a", className = "B", indexPath = "0/1", nearText = "مریم"))?.label)
        assertEquals("پیام به علی", Matcher.find(p, "android", NodeDescriptor("com.a", className = "B", indexPath = "0/1", nearText = "?"))?.label)
    }

    @Test fun toMatchStoresStrongestIdentifiers() {
        val d = NodeDescriptor("com.a", null, "android.widget.ImageButton", indexPath = "0/2/1", nearText = "پیام‌ها")
        assertEquals(mapOf("className" to "android.widget.ImageButton", "indexPath" to "0/2/1", "nearText" to "پیام‌ها"), d.toMatch())
        assertTrue(Matcher.isStrong(d.toMatch()))
        val withId = NodeDescriptor("com.a", "com.a:id/send", "android.widget.ImageButton", indexPath = "0/2/1")
        assertEquals(mapOf("resourceId" to "com.a:id/send", "className" to "android.widget.ImageButton"), withId.toMatch())
    }

    @Test fun upgradeFrom010FlagsSystemUiAndWeakLabelsButKeepsThem() {
        val dir = tmp.newFolder()
        // A labels file exactly as 0.1.0 wrote it: one wrong label on the accessibility button, one weak, one good.
        File(dir, LabelStore.FILE_NAME).writeText("""{"format":"hamdel-labels","version":1,"pack":{"name":"My labels"},"targets":[
          {"platform":"android","app":"com.android.systemui","labels":[{"match":{"className":"android.widget.ImageView","indexPath":"0/1"},"label":"انتظار","role":null}]},
          {"platform":"android","app":"com.a","labels":[{"match":{"className":"android.widget.Button"},"label":"ضعیف"},
                                                        {"match":{"resourceId":"com.a:id/go","className":"B"},"label":"برو"}]}]}""".replace(",\"role\":null", ""))
        File(dir, LabelStore.VERSION_FILE).writeText("1")
        val store = LabelStore(File(dir, LabelStore.FILE_NAME), File(dir, LabelStore.VERSION_FILE))
        assertEquals(3, store.pack.labelCount) // nothing deleted
        val flagged = store.pack.targets.flatMap { t -> t.labels.mapNotNull { Matcher.reviewReason(t.platform, t.app, it) } }
        assertEquals(listOf(Matcher.REVIEW_SYSTEM, Matcher.REVIEW_WEAK), flagged)
        assertNull(Matcher.find(store.pack, "android", NodeDescriptor("com.android.systemui", className = "android.widget.ImageView", indexPath = "0/1")))
        assertNull(Matcher.find(store.pack, "android", NodeDescriptor("com.a", className = "android.widget.Button")))
        assertEquals("برو", Matcher.find(store.pack, "android", NodeDescriptor("com.a", "com.a:id/go", "B"))?.label)
    }

    @Test fun focusLogicDedupesAndPicksTargets() {
        var now = 0L
        val f = FocusLogic("org.hamdel.labels", clock = { now })
        val d = NodeDescriptor("com.a", "com.a:id/go", "B")
        val p = pack("com.a", Label(d.toMatch(), "برو"))
        assertEquals("برو", f.onFocus(d, 1, null, emptySet(), p, true).speak)
        now = 500; assertNull(f.onFocus(d, 1, null, emptySet(), p, true).speak)
        now = 1600; assertEquals("برو", f.onFocus(d, 1, null, emptySet(), p, true).speak)
        assertFalse(f.isTarget("com.android.systemui", 1, null, emptySet()))
        assertFalse(f.isTarget("com.kb", 1, "com.kb", emptySet()))
        assertFalse(f.isTarget("com.a", FocusLogic.WINDOW_INPUT_METHOD, null, emptySet()))
        assertTrue(f.isTarget("com.a", null, null, emptySet()))
    }
}
