package org.hamdel.labels.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import org.hamdel.labels.BuildConfig
import org.hamdel.labels.R
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.service.LabelService
import java.io.File

/** Export all labels or one app's labels; share (e.g. to Telegram) or save as a file. */
class ExportActivity : BaseActivity() {
    private val appIds = mutableMapOf<Int, Pair<String, String>>()
    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { it.write(selected().toJsonString().toByteArray(Charsets.UTF_8)) }
            Ui.notify(findViewById(R.id.export_group), getString(R.string.saved_file))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_export)
        enableUp()
        Ui.heading(findViewById(R.id.export_title))
        val group = findViewById<RadioGroup>(R.id.export_group)
        val pack = LabelStore.get(this).pack
        pack.targets.forEach { t ->
            val rb = RadioButton(this)
            rb.id = android.view.View.generateViewId()
            val name = if (t.platform == "android") Ui.appLabel(this, t.app) else t.app
            rb.text = getString(R.string.export_one_app, name, (t.labels.size + (t.game?.regions?.size ?: 0)).toString())
            rb.minHeight = (48 * resources.displayMetrics.density).toInt()
            rb.textSize = 18f
            appIds[rb.id] = t.platform to t.app
            group.addView(rb)
        }
        group.check(R.id.export_all)
        findViewById<TextView>(R.id.export_empty).visibility = if (pack.labelCount + pack.regionCount == 0) android.view.View.VISIBLE else android.view.View.GONE
        findViewById<MaterialButton>(R.id.btn_share).setOnClickListener { share() }
        findViewById<MaterialButton>(R.id.btn_save).setOnClickListener { saver.launch(fileName()) }
    }

    private fun selected(): Pack {
        val p = LabelStore.get(this).pack
        val id = findViewById<RadioGroup>(R.id.export_group).checkedRadioButtonId
        return appIds[id]?.let { (pl, app) -> p.onlyApp(pl, app) } ?: p
    }

    private fun fileName(): String {
        val id = findViewById<RadioGroup>(R.id.export_group).checkedRadioButtonId
        val base = appIds[id]?.second?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "my-labels"
        return "$base.hlabels"
    }

    private fun share() {
        val dir = File(cacheDir, "export").apply { mkdirs() }
        val f = File(dir, fileName())
        f.writeText(selected().toJsonString(), Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, f.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.share_with)))
    }
}

class SettingsActivity : BaseActivity() {

    /** Copy the game mode diagnostic log (after the user saw what is in it). */
    private fun copyDiag(v: android.view.View) {
        val am = getSystemService(ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        val header = listOf(
            "Hamdel Labels ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}",
            "service running: ${org.hamdel.labels.service.LabelService.instance != null}, screen reader (touch exploration): ${am.isTouchExplorationEnabled}",
            "game mode: ${prefs.gameMode}, auto detect: ${prefs.gameAutoDetect}, game apps: ${prefs.gameApps.joinToString()}, tap: ${prefs.gameTapMs} ms, announce touch: ${prefs.announceTouchResult}",
        )
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Hamdel Labels game mode log", org.hamdel.labels.service.GameDiag.dump(header)))
        Ui.notify(v, getString(R.string.diag_copied))
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) { findViewById<MaterialSwitch>(R.id.sw_notification).isChecked = false; prefs.notificationAction = false }
        LabelService.instance?.refreshNotification()
    }
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        enableUp()
        prefs = Prefs(this)
        listOf(R.id.h_speech, R.id.h_feedback, R.id.h_game, R.id.h_look, R.id.h_language, R.id.h_updates).forEach { Ui.heading(findViewById(it)) }

        val speech = findViewById<RadioGroup>(R.id.speech_group)
        speech.check(if (prefs.appVoice) R.id.speech_tts else R.id.speech_talkback)
        speech.setOnCheckedChangeListener { _, id ->
            prefs.speechMode = if (id == R.id.speech_tts) Prefs.SPEECH_TTS else Prefs.SPEECH_TALKBACK
            LabelService.instance?.scheduleScan(0) // put overlays up, or take them down
        }

        val delay = findViewById<RadioGroup>(R.id.delay_group)
        delay.check(when { prefs.speechDelayMs <= 300 -> R.id.delay_short; prefs.speechDelayMs >= 700 -> R.id.delay_long; else -> R.id.delay_normal })
        delay.setOnCheckedChangeListener { _, id ->
            prefs.speechDelayMs = when (id) { R.id.delay_short -> Prefs.DELAY_CHOICES[0]; R.id.delay_long -> Prefs.DELAY_CHOICES[2]; else -> Prefs.DELAY_CHOICES[1] }
        }
        bindSwitch(R.id.sw_auto_update, prefs.autoUpdateCheck) { prefs.autoUpdateCheck = it }
        findViewById<MaterialButton>(R.id.btn_check_updates).setOnClickListener { org.hamdel.labels.update.UpdateUi.checkNow(this, it) }
        findViewById<MaterialButton>(R.id.btn_app_changes).setOnClickListener { startActivity(WhatsNewActivity.intent(this, fromSettings = true)) }
        bindSwitch(R.id.sw_hint, prefs.speakHint) { prefs.speakHint = it; LabelService.instance?.scheduleScan(0) }
        bindSwitch(R.id.sw_vibrate, prefs.vibrate) { prefs.vibrate = it }
        bindSwitch(R.id.sw_game_mode, prefs.gameMode) { prefs.gameMode = it; LabelService.instance?.scheduleScan(0) }
        bindSwitch(R.id.sw_game_auto, prefs.gameAutoDetect) { prefs.gameAutoDetect = it; LabelService.instance?.scheduleScan(0) }
        bindSwitch(R.id.sw_game_announce, prefs.announceGameScreens) { prefs.announceGameScreens = it }
        bindSwitch(R.id.sw_captions, prefs.captions) { prefs.captions = it }
        val tap = findViewById<RadioGroup>(R.id.tap_group)
        val tapIds = listOf(60 to R.id.tap_60, 120 to R.id.tap_120, 200 to R.id.tap_200, 300 to R.id.tap_300)
        tap.check(tapIds.minByOrNull { kotlin.math.abs(it.first - prefs.gameTapMs) }!!.second)
        tap.setOnCheckedChangeListener { _, id -> tapIds.firstOrNull { it.second == id }?.let { prefs.gameTapMs = it.first } }
        bindSwitch(R.id.sw_touch_result, prefs.announceTouchResult) { prefs.announceTouchResult = it }
        // The log has bits of game text and the list of game apps: say so, and where to send it, before copying.
        findViewById<MaterialButton>(R.id.btn_copy_diag).setOnClickListener { v ->
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.diag_confirm_title)
                .setMessage(R.string.diag_confirm)
                .setPositiveButton(R.string.diag_copy) { _, _ -> copyDiag(v) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        bindSwitch(R.id.sw_notification, prefs.notificationAction) {
            prefs.notificationAction = it
            if (it && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else LabelService.instance?.refreshNotification()
        }

        val theme = findViewById<RadioGroup>(R.id.theme_group)
        theme.check(when (prefs.theme) { "light" -> R.id.theme_light; "dark" -> R.id.theme_dark; "contrast" -> R.id.theme_contrast; else -> R.id.theme_system })
        theme.setOnCheckedChangeListener { _, id ->
            val t = when (id) { R.id.theme_light -> "light"; R.id.theme_dark -> "dark"; R.id.theme_contrast -> "contrast"; else -> "system" }
            if (t != prefs.theme) { prefs.theme = t; Ui.applyNightMode(t); recreate() }
        }

        val lang = findViewById<RadioGroup>(R.id.lang_group)
        lang.check(if (prefs.language == "en") R.id.lang_en else R.id.lang_fa)
        lang.setOnCheckedChangeListener { _, id ->
            val l = if (id == R.id.lang_en) "en" else "fa"
            if (l != prefs.language) {
                prefs.language = l
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(l))
            }
        }
    }

    private fun bindSwitch(id: Int, value: Boolean, set: (Boolean) -> Unit) {
        val s = findViewById<MaterialSwitch>(id)
        s.isChecked = value
        s.setOnCheckedChangeListener { _, c -> set(c) }
    }
}

class AboutActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        enableUp()
        Ui.heading(findViewById(R.id.about_title))
        findViewById<TextView>(R.id.about_version).text = getString(R.string.version_x, BuildConfig.VERSION_NAME)
        findViewById<MaterialButton>(R.id.btn_copy_link).setOnClickListener { Ui.copyChannelLink(it) }
        findViewById<MaterialButton>(R.id.btn_open_tg).setOnClickListener { Ui.openTelegram(this) }
        Ui.heading(findViewById(R.id.project_heading))
        findViewById<TextView>(R.id.project_url).text = Ui.PROJECT_URL
        findViewById<MaterialButton>(R.id.btn_open_project).setOnClickListener { Ui.openProject(this) }
        findViewById<MaterialButton>(R.id.btn_copy_project).setOnClickListener { Ui.copyProjectLink(it) }
        findViewById<MaterialButton>(R.id.btn_licenses).setOnClickListener { startActivity(Intent(this, LicensesActivity::class.java)) }
        Ui.animateIn(listOf(findViewById(R.id.about_card)))
    }
}

/**
 * Licences of the libraries bundled in the app (THIRD_PARTY_NOTICES.md, copied into the APK at build time).
 * One text view per paragraph and the titles as headings, so a screen reader can move through it piece by piece.
 */
class LicensesActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableUp()
        setTitle(R.string.licenses_title)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val list = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        val text = try { assets.open(NOTICES).bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
        for (block in paragraphs(text)) {
            val tv = TextView(this)
            tv.setPadding(0, pad / 2, 0, pad / 2)
            if (block.startsWith("#")) {
                tv.text = block.trimStart('#', ' ')
                tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                Ui.heading(tv)
            } else {
                tv.text = block
                tv.textDirection = android.view.View.TEXT_DIRECTION_LOCALE
            }
            list.addView(tv)
        }
        setContentView(android.widget.ScrollView(this).apply { addView(list) })
    }

    companion object {
        const val NOTICES = "THIRD_PARTY_NOTICES.md"

        /** Blank-line separated blocks; a fenced licence text is split at its own blank lines too. Markers dropped. */
        fun paragraphs(md: String): List<String> = md.replace("\r", "").split(Regex("\n\\s*\n"))
            .map { b -> b.lines().filterNot { it.trim() == "```" || it.trim().startsWith("<!--") }.joinToString("\n").trim() }
            .filter { it.isNotEmpty() }
    }
}
