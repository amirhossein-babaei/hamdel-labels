package org.hamdel.labels

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityHierarchyCheckResult
import com.google.android.apps.common.testing.accessibility.framework.uielement.AccessibilityHierarchyAndroid
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.ui.AboutActivity
import org.hamdel.labels.ui.ExportActivity
import org.hamdel.labels.ui.ImportActivity
import org.hamdel.labels.ui.LabelDialogActivity
import org.hamdel.labels.ui.LabelsActivity
import org.hamdel.labels.ui.MainActivity
import org.hamdel.labels.ui.SettingsActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "fa-w411dp-h891dp-xhdpi")
class UiTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun clean() {
        ctx.filesDir.listFiles()?.filter { it.name.startsWith("my-labels") }?.forEach { it.delete() }
        LabelStore.resetForTests()
    }

    @After fun reset() { LabelStore.resetForTests() }

    private fun allViews(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) allViews(v.getChildAt(i), out)
        return out
    }

    /** Every visible button/switch/field has a name, and every touch target is at least 48dp. */
    private fun assertAccessible(a: Activity) {
        val root = a.window.decorView
        val density = a.resources.displayMetrics.density
        val problems = mutableListOf<String>()
        for (v in allViews(root)) {
            if (!v.isShown) continue
            val idName = if (v.id != View.NO_ID) try { a.resources.getResourceEntryName(v.id) } catch (_: Exception) { "?" } else "?"
            val name = (v.contentDescription ?: (v as? TextView)?.text ?: (v as? EditText)?.hint)?.toString().orEmpty()
            val interactive = v.isClickable && (v is Button || v is CompoundButton)
            if (interactive && name.isBlank()) problems += "unnamed control $idName"
            if (interactive && v.height > 0 && (v.height / density < 47.5f || v.width / density < 47.5f))
                problems += "small target $idName ${v.width / density}x${v.height / density}dp"
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
        // Google Accessibility Test Framework checks
        val hierarchy = AccessibilityHierarchyAndroid.newBuilder(root).build()
        val errors = mutableListOf<String>()
        for (check in AccessibilityCheckPreset.getAccessibilityHierarchyChecksForPreset(AccessibilityCheckPreset.LATEST)) {
            val results: List<AccessibilityHierarchyCheckResult> = check.runCheckOnHierarchy(hierarchy)
            results.filter { it.type == AccessibilityCheckResultType.ERROR }.forEach {
                errors += "${check.javaClass.simpleName}: ${it.getMessage(Locale.ENGLISH)}"
            }
        }
        // Robolectric cannot render text pixels, so contrast checks are not meaningful here; others must pass.
        val real = errors.filterNot { it.startsWith("TextContrastCheck") || it.startsWith("ImageContrastCheck") }
        assertTrue(real.joinToString("\n"), real.isEmpty())
    }

    @Test fun homeIsAccessibleAndShowsServiceOff() {
        ActivityScenario.launch(MainActivity::class.java).onActivity { a ->
            assertEquals(a.getString(R.string.status_off), a.findViewById<TextView>(R.id.status_text).text.toString())
            assertTrue(a.findViewById<TextView>(R.id.label_count).text.contains("۰"))
            assertAccessible(a)
        }
    }

    @Test fun everyScreenIsAccessible() {
        LabelStore.get(ctx).update { it.upsert("android", "com.example.notes", Label(mapOf("resourceId" to "r"), "پخش", "hint")) }
        for (cls in listOf(LabelsActivity::class.java, ImportActivity::class.java, ExportActivity::class.java,
            SettingsActivity::class.java, AboutActivity::class.java, org.hamdel.labels.ui.DisclosureActivity::class.java,
            org.hamdel.labels.update.UpdateActivity::class.java)) {
            ActivityScenario.launch(cls).onActivity { assertAccessible(it) }
        }
        // "What's new" with the notes bundled in the app (no network in tests)
        org.hamdel.labels.update.ReleaseNotes.fetcher = { null }
        org.hamdel.labels.ui.WhatsNewActivity.runner = { it.run() }
        try {
            ActivityScenario.launch<org.hamdel.labels.ui.WhatsNewActivity>(org.hamdel.labels.ui.WhatsNewActivity.intent(ctx, true)).onActivity { assertAccessible(it) }
        } finally {
            org.hamdel.labels.update.ReleaseNotes.fetcher = { v -> org.hamdel.labels.update.ReleaseNotes.fetch(v) }
            org.hamdel.labels.ui.WhatsNewActivity.runner = { Thread(it).start() }
        }
    }

    @Test fun labelDialogSavesLabel() {
        val node = NodeDescriptor("com.example.notes", "com.example.notes:id/fab", "android.widget.ImageButton", indexPath = "0/3")
        ActivityScenario.launch<LabelDialogActivity>(LabelDialogActivity.intent(ctx, node)).onActivity { a ->
            assertAccessible(a)
            // Empty name shows an error and saves nothing
            a.findViewById<Button>(R.id.btn_save).performClick()
            assertEquals(0, LabelStore.get(ctx).pack.labelCount)
            a.findViewById<EditText>(R.id.input_label).setText("یادداشت تازه")
            a.findViewById<Button>(R.id.btn_save).performClick()
        }
        val p = LabelStore.get(ctx).pack
        assertEquals(1, p.labelCount)
        assertEquals("یادداشت تازه", p.targets[0].labels[0].label)
        assertEquals("button", p.targets[0].labels[0].role)
        assertEquals("com.example.notes:id/fab", p.targets[0].labels[0].match["resourceId"])
    }

    @Test fun importFromShareShowsPreviewAndConflicts() {
        LabelStore.get(ctx).update { it.upsert("android", "com.x", Label(mapOf("resourceId" to "a"), "قدیمی")) }
        val text = """{"format":"hamdel-labels","version":1,"pack":{"name":"Shared"},"targets":[
            {"platform":"android","app":"com.x","labels":[{"match":{"resourceId":"a"},"label":"تازه"},{"match":{"resourceId":"b"},"label":"دوم"}]}]}"""
        val i = Intent(ctx, ImportActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        ActivityScenario.launch<ImportActivity>(i).onActivity { a ->
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.preview_card).visibility)
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.conflict_section).visibility)
            assertAccessible(a)
            a.findViewById<Button>(R.id.btn_all_theirs).performClick()
            a.findViewById<Button>(R.id.btn_do_import).performClick()
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.result).visibility)
        }
        val labels = LabelStore.get(ctx).pack.targets[0].labels.map { it.label }
        assertEquals(listOf("تازه", "دوم"), labels)
    }

    @Test fun importInvalidShowsPersianErrorsAndChangesNothing() {
        val i = Intent(ctx, ImportActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, """{"format":"hamdel-labels","version":1,"pack":{"name":"x"},"targets":[{"platform":"android","app":"a","labels":[{"match":{},"label":""}]}]}""")
        ActivityScenario.launch<ImportActivity>(i).onActivity { a ->
            val err = a.findViewById<TextView>(R.id.errors)
            assertEquals(View.VISIBLE, err.visibility)
            assertTrue(err.text.toString(), err.text.contains("برچسب شماره‌ی ۱"))
        }
        assertEquals(0, LabelStore.get(ctx).pack.labelCount)
    }

    @Test fun labelsListShowsAndDeletes() {
        LabelStore.get(ctx).update { it.upsert("android", "com.example.notes", Label(mapOf("resourceId" to "r"), "پخش")) }
        ActivityScenario.launch(LabelsActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.list)
            list.measure(0, 0); list.layout(0, 0, 1000, 2000)
            assertEquals(2, list.adapter!!.itemCount)
            val del = list.getChildAt(1).findViewById<Button>(R.id.btn_delete)
            assertTrue(del.contentDescription.contains("پخش"))
        }
    }

    // ---------- game mode ----------
    @Test fun gameMenuIsAccessible() {
        val i = org.hamdel.labels.ui.GameActivity.menuIntent(ctx, "com.example.game", "8f3a01c2d4e5b6a7", "landscape", null, null)
        ActivityScenario.launch<org.hamdel.labels.ui.GameActivity>(i).onActivity { a ->
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.btn_place).visibility)
            assertEquals(View.GONE, a.findViewById<View>(R.id.btn_edit_focused).visibility)
            assertAccessible(a)
            // "Game mode for this app"
            a.findViewById<CompoundButton>(R.id.sw_game_app).isChecked = true
        }
        assertTrue("com.example.game" in org.hamdel.labels.core.Prefs(ctx).gameApps)
    }

    @Test fun namingAPlaceSavesARegionLabelOnThisScreen() {
        val box = doubleArrayOf(0.4, 0.8, 0.2, 0.1)
        val i = org.hamdel.labels.ui.GameActivity.nameIntent(ctx, "com.example.game", box, "landscape", "8f3a01c2d4e5b6a7", null, null)
        ActivityScenario.launch<org.hamdel.labels.ui.GameActivity>(i).onActivity { a ->
            assertAccessible(a)
            a.findViewById<Button>(R.id.btn_region_save).performClick()   // empty name: nothing saved
            assertEquals(0, LabelStore.get(ctx).pack.regionCount)
            a.findViewById<EditText>(R.id.input_region_label).setText("شروع بازی")
            a.findViewById<EditText>(R.id.input_screen_name).setText("منوی اصلی")
            a.findViewById<CompoundButton>(R.id.cb_joystick).isChecked = true
            a.findViewById<Button>(R.id.btn_region_save).performClick()
        }
        val g = LabelStore.get(ctx).pack.target("android", "com.example.game")!!.game!!
        val r = g.regions.single()
        assertEquals("شروع بازی", r.label)
        assertEquals(0.4, r.x, 1e-9); assertEquals(0.1, r.h, 1e-9)
        assertEquals("landscape", r.orientation)
        assertEquals(org.hamdel.labels.core.Drag(org.hamdel.labels.core.Drag.DIRECTIONS, 800), r.drag)
        val screen = g.screen(r.screen)!!
        assertEquals("8f3a01c2d4e5b6a7", screen.hash)
        assertEquals("منوی اصلی", screen.name)
        // Edit it from "My labels" and delete it: the screen goes too.
        val e = org.hamdel.labels.ui.GameActivity.nameIntent(ctx, "com.example.game", box, "landscape", null, r.screen, r.id)
        ActivityScenario.launch<org.hamdel.labels.ui.GameActivity>(e).onActivity { a ->
            assertEquals("شروع بازی", a.findViewById<EditText>(R.id.input_region_label).text.toString())
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.btn_region_delete).visibility)
            assertAccessible(a)
            a.findViewById<Button>(R.id.btn_region_delete).performClick()
        }
        assertTrue(LabelStore.get(ctx).pack.targets.isEmpty())
    }

    @Test fun labelsListShowsRegionLabels() {
        LabelStore.get(ctx).update { it.withGame("android", "com.example.game", org.hamdel.labels.core.GameSection(
            regions = listOf(org.hamdel.labels.core.RegionLabel("r1", 0.4, 0.8, 0.2, 0.1, "شلیک")))) }
        ActivityScenario.launch(LabelsActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.list)
            list.measure(0, 0); list.layout(0, 0, 1000, 2000)
            assertEquals(2, list.adapter!!.itemCount)
            assertTrue(list.getChildAt(1).findViewById<Button>(R.id.btn_edit).contentDescription.contains("شلیک"))
            assertAccessible(a)
        }
    }

    @Test fun aboutCopiesChannelLink() {
        ActivityScenario.launch(AboutActivity::class.java).onActivity { a ->
            a.findViewById<Button>(R.id.btn_copy_link).performClick()
            val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            assertEquals("https://t.me/Akademi_hamdel", cm.primaryClip!!.getItemAt(0).text.toString())
            a.findViewById<Button>(R.id.btn_open_tg).performClick()
            val started = shadowOf(a).nextStartedActivity
            assertEquals("tg://resolve?domain=Akademi_hamdel", started.data.toString())
        }
        ShadowLooper.idleMainLooper()
    }

    @Test fun aboutOpensAndCopiesProjectPage() {
        ActivityScenario.launch(AboutActivity::class.java).onActivity { a ->
            val url = "https://github.com/amirhossein-babaei/hamdel-labels"
            assertEquals(url, a.findViewById<TextView>(R.id.project_url).text.toString())
            a.findViewById<Button>(R.id.btn_copy_project).performClick()
            val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            assertEquals(url, cm.primaryClip!!.getItemAt(0).text.toString())
            a.findViewById<Button>(R.id.btn_open_project).performClick()
            assertEquals(url, shadowOf(a).nextStartedActivity.data.toString())
        }
        ShadowLooper.idleMainLooper()
    }

    @Test fun updateScreenShowsProgressAsText() {
        org.hamdel.labels.update.UpdateState.set(org.hamdel.labels.update.UpdateState.State.Downloading(4L * 1024 * 1024, 10L * 1024 * 1024, 1024.0 * 1024))
        ActivityScenario.launch(org.hamdel.labels.update.UpdateActivity::class.java).onActivity { a ->
            assertEquals("۴۰ درصد", a.findViewById<TextView>(R.id.upd_status).text.toString())
            assertEquals("۴٫۰ مگابایت از ۱۰٫۰ مگابایت", a.findViewById<TextView>(R.id.upd_bytes).text.toString())
            assertEquals("۶٫۰ مگابایت مانده", a.findViewById<TextView>(R.id.upd_left).text.toString())
            assertEquals("حدود ۶ ثانیه مانده", a.findViewById<TextView>(R.id.upd_eta).text.toString())
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.upd_cancel).visibility)
            assertAccessible(a)
        }
        org.hamdel.labels.update.UpdateState.set(org.hamdel.labels.update.UpdateState.State.Idle)
        ShadowLooper.idleMainLooper()
    }

    @Test fun labelsListMarksSystemUiLabelForReview() {
        LabelStore.get(ctx).update { it.upsert("android", "com.android.systemui", Label(mapOf("className" to "android.widget.ImageView", "indexPath" to "0/1"), "انتظار")) }
        ActivityScenario.launch(LabelsActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.list)
            list.measure(0, 0); list.layout(0, 0, 1000, 2000)
            val row = list.getChildAt(1)
            assertTrue(row.findViewById<TextView>(R.id.label_text).text.contains("نیاز به بررسی"))
            assertTrue(row.findViewById<TextView>(R.id.label_sub).text.contains("نوار سیستم"))
        }
        ActivityScenario.launch(MainActivity::class.java).onActivity { a ->
            assertTrue(a.findViewById<TextView>(R.id.label_count).text.contains("نیاز به بررسی"))
        }
    }

    @Test fun licencesScreenShowsEveryBundledLibraryAndIsAccessible() {
        ActivityScenario.launch(org.hamdel.labels.ui.LicensesActivity::class.java).onActivity { a ->
            val texts = allViews(a.window.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
            for (name in listOf("Tesseract4Android", "Leptonica", "libpng", "Independent JPEG Group", "tessdata_fast", "Apache License"))
                assertTrue(name, texts.contains(name))
            assertAccessible(a)
        }
        ActivityScenario.launch(AboutActivity::class.java).onActivity { a ->
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.btn_licenses).visibility)
        }
    }
}
