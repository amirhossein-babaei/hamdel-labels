package org.hamdel.labels.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import org.hamdel.labels.BuildConfig
import org.hamdel.labels.R
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.update.ProgressText
import org.hamdel.labels.update.ReleaseNotes

/**
 * "What's new": the release notes of the INSTALLED version, shown once after install or update
 * (until "Got it"), and from Settings > App changes at any time. Notes come from the GitHub release
 * of this version; without internet, the copy bundled in the app is shown. Rendered as native,
 * accessible views (headings for heading navigation, real lists, clickable links).
 */
class WhatsNewActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_whats_new)
        val fromSettings = intent.getBooleanExtra(EXTRA_FROM_SETTINGS, false)
        if (fromSettings) enableUp()
        setTitle(if (fromSettings) R.string.app_changes else R.string.whats_new_title)
        val lang = Prefs(this).language
        val title = findViewById<TextView>(R.id.wn_title)
        title.text = getString(R.string.whats_new_version, ProgressText.digits(BuildConfig.VERSION_NAME, lang))
        Ui.heading(title)
        findViewById<MaterialButton>(R.id.wn_got_it).setOnClickListener {
            Prefs(this).notesSeenVersion = BuildConfig.VERSION_CODE.toLong()
            finish()
        }
        load(lang)
    }

    private fun load(lang: String) {
        val version = BuildConfig.VERSION_NAME
        val app = applicationContext
        runner {
            val online = try { ReleaseNotes.fetcher(version) } catch (_: Exception) { null }
            val text = online ?: ReleaseNotes.bundled(app, version)
            runOnUiThread { if (!isFinishing && !isDestroyed) show(text, online != null, lang) }
        }
    }

    private fun show(md: String?, online: Boolean, lang: String) {
        val status = findViewById<TextView>(R.id.wn_status)
        val body = findViewById<LinearLayout>(R.id.wn_body)
        if (md.isNullOrBlank()) { status.setText(R.string.whats_new_empty); body.removeAllViews(); return }
        MarkdownViews.render(this, body, org.hamdel.labels.ui.Markdown.forLanguage(md, lang))
        status.setText(if (online) R.string.whats_new_from_github else R.string.whats_new_from_app)
        status.visibility = View.VISIBLE
    }

    companion object {
        const val EXTRA_FROM_SETTINGS = "from_settings"

        /** Replaceable in tests (run work on the calling thread). */
        @Volatile var runner: (Runnable) -> Unit = { Thread(it, "hamdel-notes").start() }

        fun intent(context: Context, fromSettings: Boolean): Intent =
            Intent(context, WhatsNewActivity::class.java).putExtra(EXTRA_FROM_SETTINGS, fromSettings)

        /** True on the first start of a version whose notes the user has not closed with "Got it" (also a fresh install). */
        fun shouldShow(context: Context): Boolean = Prefs(context).notesSeenVersion < BuildConfig.VERSION_CODE.toLong()
    }
}
