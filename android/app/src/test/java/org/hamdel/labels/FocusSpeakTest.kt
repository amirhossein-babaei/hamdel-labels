package org.hamdel.labels

import android.content.Context
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.service.FocusLogic
import org.hamdel.labels.service.LabelService
import org.hamdel.labels.service.Speaker
import org.hamdel.labels.service.TtsSpeaker
import org.hamdel.labels.ui.LabelDialogActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

/** The 0.1.1 fix: a label is spoken when the screen reader lands on the control, and "Label this" names the right control. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "fa")
class FocusSpeakTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val app = "com.example.chat"
    private val waitBtn = NodeDescriptor(app, null, "android.widget.ImageButton", indexPath = "0", nearText = "پیام‌ها")

    class FakeSpeaker : Speaker {
        val spoken = mutableListOf<String>(); var stops = 0
        override fun speak(text: String) { spoken += text }
        override fun stop() { stops++ }
    }

    @Before fun clean() {
        ctx.filesDir.listFiles()?.filter { it.name.startsWith("my-labels") }?.forEach { it.delete() }
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        // These tests cover the app's own voice (optional since 0.1.2); OverlayTest covers the screen reader mode.
        Prefs(ctx).migrate(); Prefs(ctx).speechMode = Prefs.SPEECH_TTS
        LabelStore.resetForTests()
        LabelStore.get(ctx).update { it.upsert("android", app, Label(waitBtn.toMatch(), "انتظار")) }
    }

    private val started = mutableListOf<LabelService>()

    @After fun reset() { started.forEach { it.onDestroy() }; LabelStore.resetForTests() }

    private fun service(speaker: Speaker): LabelService =
        Robolectric.buildService(LabelService::class.java).create().get().also { it.setUp(speaker); started += it }

    private fun node(pkg: String, cls: String): AccessibilityNodeInfo {
        val n = AccessibilityNodeInfo.obtain()
        n.packageName = pkg; n.className = cls
        return n
    }

    private fun focusEvent(n: AccessibilityNodeInfo): AccessibilityEvent {
        @Suppress("DEPRECATION")
        val e = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        e.packageName = n.packageName
        shadowOf(e).setSourceNode(n)
        return e
    }

    @Test fun focusEventOnMatchingNodeSpeaksLabelAfterScreenReader() {
        val sp = FakeSpeaker(); val s = service(sp)
        val n = node(app, "android.widget.ImageButton")
        // nearText differs here (no sibling in this hand-made node): it is only a tie-breaker, so it still matches.
        s.onAccessibilityEvent(focusEvent(n))
        assertTrue("not spoken before the delay, so the screen reader goes first", sp.spoken.isEmpty())
        ShadowLooper.idleMainLooper(Prefs.DEFAULT_DELAY_MS.toLong() + 50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(listOf("انتظار"), sp.spoken)
    }

    @Test fun sameLabelTwiceWithinOneSecondIsSpokenOnce() {
        val sp = FakeSpeaker(); val s = service(sp)
        val n = node(app, "android.widget.ImageButton")
        s.onAccessibilityEvent(focusEvent(n)); ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS)
        s.onAccessibilityEvent(focusEvent(n)); ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(1, sp.spoken.size)
    }

    @Test fun movingAwayStopsPendingSpeech() {
        val sp = FakeSpeaker(); val s = service(sp)
        s.onAccessibilityEvent(focusEvent(node(app, "android.widget.ImageButton")))
        s.onAccessibilityEvent(focusEvent(node(app, "android.widget.TextView"))) // user swiped on before the delay
        ShadowLooper.idleMainLooper(1000, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue(sp.spoken.isEmpty())
        assertTrue(sp.stops >= 1)
    }

    @Test fun realTextToSpeechSpeaksPersianOnAccessibilityStream() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("fa-IR"))
        val s = service(TtsSpeaker(ctx) { "fa" })
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        shadowOf(tts).onInitListener.onInit(TextToSpeech.SUCCESS)
        s.onAccessibilityEvent(focusEvent(node(app, "android.widget.ImageButton")))
        ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(listOf("انتظار"), shadowOf(tts).spokenTextList)
        assertEquals("fa", shadowOf(tts).currentLanguage?.language)
    }

    @Test fun accessibilityButtonNeverBecomesTheTarget() {
        val s = service(FakeSpeaker())
        s.handleFocus(waitBtn, FocusLogic.WINDOW_APPLICATION)
        // The user then moves to the accessibility button (system UI) to press it.
        s.handleFocus(NodeDescriptor("com.android.systemui", "com.android.systemui:id/accessibility_button", "android.widget.ImageView", indexPath = "0/1"), FocusLogic.WINDOW_SYSTEM)
        // A floating accessibility menu drawn by another package as an accessibility overlay.
        s.handleFocus(NodeDescriptor("com.vendor.a11ymenu", null, "android.widget.ImageView", indexPath = "0"), FocusLogic.WINDOW_ACCESSIBILITY_OVERLAY)
        // Our own app, and the keyboard.
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, "com.kb/.Ime")
        s.handleFocus(NodeDescriptor("org.hamdel.labels", null, "android.widget.Button", indexPath = "0"), FocusLogic.WINDOW_APPLICATION)
        s.handleFocus(NodeDescriptor("com.kb", null, "android.widget.Button", indexPath = "0/4"), FocusLogic.WINDOW_APPLICATION)
        assertEquals(waitBtn, s.lastTarget)
        assertTrue("com.vendor.a11ymenu" in Prefs(ctx).systemWindowPackages)
        val i = LabelService.buildLabelIntent(ctx)
        assertNotNull(i)
        assertEquals(app, i!!.getStringExtra("pkg"))
    }

    @Test fun systemUiLabelFrom010IsNotSpokenOnTheAccessibilityButton() {
        // What 0.1.0 saved by mistake: a label on the accessibility button in the system UI.
        val bad = NodeDescriptor("com.android.systemui", null, "android.widget.ImageView", indexPath = "0/1")
        LabelStore.get(ctx).update { it.upsert("android", "com.android.systemui", Label(bad.toMatch(), "انتظار")) }
        val sp = FakeSpeaker(); val s = service(sp)
        s.handleFocus(bad, FocusLogic.WINDOW_SYSTEM)
        s.handleFocus(bad, null)
        ShadowLooper.idleMainLooper(1000, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue(sp.spoken.isEmpty())
    }

    @Test fun dialogShowsAndSpeaksWhichAppAndControl() {
        val node = NodeDescriptor(app, "$app:id/wait", "android.widget.ImageButton", nearText = "پیام‌ها")
        ActivityScenario.launch<LabelDialogActivity>(LabelDialogActivity.intent(ctx, node)).onActivity { a ->
            val info = a.findViewById<TextView>(R.id.dialog_info).text.toString()
            assertTrue(info, info.contains("دکمه‌ی تصویری") && info.contains(app) && info.contains("wait") && info.contains("پیام‌ها"))
            assertTrue(a.title.toString().contains("دکمه‌ی تصویری"))
            assertTrue(a.findViewById<Button>(R.id.btn_save).isEnabled)
        }
    }

    @Test fun dialogRefusesSystemUi() {
        val node = NodeDescriptor("com.android.systemui", null, "android.widget.ImageView", indexPath = "0/1")
        ActivityScenario.launch<LabelDialogActivity>(LabelDialogActivity.intent(ctx, node)).onActivity { a ->
            assertFalse(a.findViewById<Button>(R.id.btn_save).isEnabled)
        }
        assertEquals(1, LabelStore.get(ctx).pack.labelCount) // only the label from setUp
    }
}
