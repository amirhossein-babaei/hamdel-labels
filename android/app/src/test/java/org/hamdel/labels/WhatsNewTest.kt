package org.hamdel.labels

import android.content.Context
import android.content.DialogInterface
import android.text.Spanned
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.ui.MainActivity
import org.hamdel.labels.ui.Markdown
import org.hamdel.labels.ui.SettingsActivity
import org.hamdel.labels.ui.WhatsNewActivity
import org.hamdel.labels.update.ReleaseNotes
import org.hamdel.labels.update.Snooze
import org.hamdel.labels.update.UpdateInfo
import org.hamdel.labels.update.UpdateUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** 0.1.2: "What's new" screen, Markdown rendering, and the update dialog with "Later". */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "fa-w411dp-h891dp-xhdpi")
class WhatsNewTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val md = """
        ## تازه‌های نسخه

        ### بخش اول

        - مورد **مهم** یک
        - مورد دو با [پیوند](https://example.org/a)
        - مورد سه https://github.com/x/y

        یک پاراگراف *کج* و `کد`.

        [کانال تلگرام](https://t.me/Akademi_hamdel)

        <!-- english -->

        ---

        ## What's new

        1. First
        2. Second
    """.trimIndent()

    @Before fun clean() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        LabelStore.resetForTests()
        WhatsNewActivity.runner = { it.run() }
    }

    @After fun reset() {
        ReleaseNotes.fetcher = { v -> ReleaseNotes.fetch(v) }
        WhatsNewActivity.runner = { Thread(it).start() }
        UpdateUi.allowInTests = false
        LabelStore.resetForTests()
    }

    // ---------- Markdown ----------
    @Test fun markdownBlocksAndInlineFormatting() {
        val blocks = Markdown.parse(Markdown.forLanguage(md, "fa"))
        assertEquals(2, (blocks[0] as Markdown.Block.Heading).level)
        assertEquals(3, (blocks[1] as Markdown.Block.Heading).level)
        val list = blocks[2] as Markdown.Block.ListBlock
        assertFalse(list.ordered); assertEquals(3, list.items.size)
        assertTrue(list.items[0].any { it.bold && it.text == "مهم" })
        assertEquals("https://example.org/a", list.items[1].first { it.url != null }.url)
        assertEquals("https://github.com/x/y", list.items[2].first { it.url != null }.url)
        val p = blocks[3] as Markdown.Block.Paragraph
        assertTrue(p.runs.any { it.italic && it.text == "کج" }); assertTrue(p.runs.any { it.code && it.text == "کد" })
        assertEquals("https://t.me/Akademi_hamdel", (blocks[4] as Markdown.Block.Paragraph).runs.single().url)
        assertEquals(5, blocks.size) // the English part is not in the Persian view
        val en = Markdown.parse(Markdown.forLanguage(md, "en"))
        assertEquals("What's new", Markdown.plain((en[0] as Markdown.Block.Heading).runs))
        assertTrue((en[1] as Markdown.Block.ListBlock).ordered)
        assertTrue(Markdown.parse("a\n\n---\n\nb").contains(Markdown.Block.Rule))
    }

    @Test fun bundledNotesOfThisVersionAreInTheApk() {
        val notes = ReleaseNotes.bundled(ctx, BuildConfig.VERSION_NAME)
        assertNotNull(notes)
        assertTrue(notes!!.contains("<!-- english -->"))
        assertTrue(Markdown.parse(Markdown.forLanguage(notes, "fa")).first() is Markdown.Block.Heading)
    }

    // ---------- What's new screen ----------
    private fun all(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out); return out
    }

    private fun info(v: View): AccessibilityNodeInfoCompat {
        val i = AccessibilityNodeInfoCompat.obtain()
        ViewCompat.onInitializeAccessibilityNodeInfo(v, i)
        return i
    }

    @Test fun firstStartShowsNotesFromGitHubWithHeadingsListsAndLinks() {
        ReleaseNotes.fetcher = { md }
        ActivityScenario.launch(MainActivity::class.java).onActivity { a ->
            assertEquals(WhatsNewActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        }
        ActivityScenario.launch<WhatsNewActivity>(WhatsNewActivity.intent(ctx, false)).onActivity { a ->
            assertEquals(a.getString(R.string.whats_new_title), a.title.toString())
            val title = a.findViewById<TextView>(R.id.wn_title)
            val faVersion = BuildConfig.VERSION_NAME.map { c -> if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else if (c == '.') '٫' else c }.joinToString("")
            assertTrue(title.text.toString(), title.text.contains(faVersion) || title.text.contains(BuildConfig.VERSION_NAME))
            assertTrue(info(title).isHeading)
            assertEquals(a.getString(R.string.whats_new_from_github), a.findViewById<TextView>(R.id.wn_status).text.toString())
            val body = a.findViewById<LinearLayout>(R.id.wn_body)
            val views = all(body)
            val headings = views.filterIsInstance<TextView>().filter { info(it).isHeading }.map { it.text.toString() }
            assertEquals(listOf("تازه‌های نسخه", "بخش اول"), headings)
            val listBox = views.first { info(it).collectionInfo != null }
            assertEquals(3, info(listBox).collectionInfo!!.rowCount)
            val items = (listBox as ViewGroup)
            assertEquals(1, info(items.getChildAt(1)).collectionItemInfo!!.rowIndex)
            assertTrue((items.getChildAt(1) as TextView).text.toString().startsWith("مورد دو"))
            val links = views.filterIsInstance<TextView>().flatMap { tv -> (tv.text as? Spanned)?.getSpans(0, tv.text.length, URLSpan::class.java)?.toList() ?: emptyList() }
            assertTrue(links.any { it.url == "https://example.org/a" })
            val tg = views.filterIsInstance<Button>().single { it.text.toString() == "کانال تلگرام" }
            tg.performClick()
            assertEquals("https://t.me/Akademi_hamdel", shadowOf(a).nextStartedActivity.data.toString())
            assertFalse(views.filterIsInstance<TextView>().any { it.text.contains("What's new") })
            a.findViewById<Button>(R.id.wn_got_it).performClick()
            assertTrue(a.isFinishing)
        }
        assertEquals(BuildConfig.VERSION_CODE.toLong(), Prefs(ctx).notesSeenVersion)
        assertFalse(WhatsNewActivity.shouldShow(ctx))
        ActivityScenario.launch(MainActivity::class.java).onActivity { a ->
            val next = shadowOf(a).nextStartedActivity
            assertTrue(next == null || next.component?.className != WhatsNewActivity::class.java.name)
        }
    }

    @Test fun offlineShowsTheCopyInsideTheApp() {
        ReleaseNotes.fetcher = { null }
        ActivityScenario.launch<WhatsNewActivity>(WhatsNewActivity.intent(ctx, true)).onActivity { a ->
            assertEquals(a.getString(R.string.whats_new_from_app), a.findViewById<TextView>(R.id.wn_status).text.toString())
            assertEquals(a.getString(R.string.app_changes), a.title.toString())
            assertTrue(a.findViewById<LinearLayout>(R.id.wn_body).childCount > 3)
        }
    }

    @Test fun settingsHasAppChanges() {
        ActivityScenario.launch(SettingsActivity::class.java).onActivity { a ->
            val b = a.findViewById<Button>(R.id.btn_app_changes)
            assertEquals("تغییرات برنامه", b.text.toString())
            b.performClick()
            val i = shadowOf(a).nextStartedActivity
            assertEquals(WhatsNewActivity::class.java.name, i.component!!.className)
            assertTrue(i.getBooleanExtra(WhatsNewActivity.EXTRA_FROM_SETTINGS, false))
            assertTrue(a.findViewById<android.widget.RadioButton>(R.id.speech_talkback).isChecked)
        }
    }

    // ---------- update dialog: Update / Later ----------
    private val info = UpdateInfo("0.1.3", 103, md, "https://example.org/a.apk", "HamdelLabels-0.1.3.apk", 5_000_000, "a".repeat(64), null)

    @Test fun updateDialogHasUpdateAndLaterAndLaterSnoozes() {
        Prefs(ctx).notesSeenVersion = BuildConfig.VERSION_CODE.toLong()
        ActivityScenario.launch(MainActivity::class.java).onActivity { a ->
            val d = UpdateUi.showDialog(a, info)
            val update = d.getButton(DialogInterface.BUTTON_POSITIVE); val later = d.getButton(DialogInterface.BUTTON_NEGATIVE)
            assertEquals("به‌روزرسانی", update.text.toString()); assertEquals("بعداً", later.text.toString())
            assertTrue(d.findViewById<TextView>(R.id.upd_dialog_intro)!!.text.contains("۰٫۱٫۳"))
            later.performClick()
            ShadowLooper.idleMainLooper()
            assertEquals(103L, Prefs(ctx).snoozedVersion)
            // The automatic check does not offer the same version again within a day...
            UpdateUi.allowInTests = true
            Prefs(ctx).lastUpdateCheck = 0
            val before = ShadowDialog.getLatestDialog()
            UpdateUi.autoCheck(a, checker = { info }, async = { it.run() })
            ShadowLooper.idleMainLooper()
            assertTrue(ShadowDialog.getLatestDialog() === before)
            // ...but a newer version is offered at once.
            Prefs(ctx).lastUpdateCheck = 0
            UpdateUi.autoCheck(a, checker = { info.copy(versionName = "0.1.4", versionCode = 104) }, async = { it.run() })
            ShadowLooper.idleMainLooper()
            val shown = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(shown.isShowing && shown !== before)
            shown.dismiss()
        }
    }

    @Test fun snoozeLastsOneDayForTheSameVersionOnly() {
        val now = 10L * Snooze.DAY_MS
        assertFalse(Snooze.shouldOffer(103, 103, now - 1000, now))
        assertTrue(Snooze.shouldOffer(103, 103, now - Snooze.DAY_MS, now))
        assertTrue(Snooze.shouldOffer(104, 103, now - 1000, now))
        assertTrue(Snooze.shouldOffer(103, 0, 0, now))
        assertNull(null)
    }
}
