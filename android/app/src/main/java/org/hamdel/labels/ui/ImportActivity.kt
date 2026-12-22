package org.hamdel.labels.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import org.hamdel.labels.R
import org.hamdel.labels.core.Conflict
import org.hamdel.labels.core.HLabelsParser
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Merger
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.ParseResult
import org.hamdel.labels.core.Resolution

/** Import a .hlabels file from the file picker, "Open with" or a share. */
class ImportActivity : BaseActivity() {
    private var incoming: Pack? = null
    private var conflicts: List<Conflict> = emptyList()
    private val groups = mutableMapOf<String, RadioGroup>()

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) load(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_import)
        enableUp()
        Ui.heading(findViewById(R.id.import_title))
        findViewById<MaterialButton>(R.id.btn_pick).setOnClickListener { picker.launch(arrayOf("*/*")) }
        findViewById<MaterialButton>(R.id.btn_do_import).setOnClickListener { doImport() }
        findViewById<MaterialButton>(R.id.btn_all_mine).setOnClickListener { setAll(R.id.choice_mine) }
        findViewById<MaterialButton>(R.id.btn_all_theirs).setOnClickListener { setAll(R.id.choice_theirs) }
        findViewById<MaterialButton>(R.id.btn_all_both).setOnClickListener { setAll(R.id.choice_both) }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                  else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) load(uri)
        else if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { loadText(it) }
    }

    private fun load(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.use { s ->
                val bytes = s.readBytes()
                if (bytes.size > MAX_BYTES) null else String(bytes, Charsets.UTF_8)
            }
        } catch (_: Exception) { null }
        if (text == null) { showErrors(listOf(getString(R.string.error_read_file))); return }
        loadText(text)
    }

    private fun loadText(text: String) {
        val fa = resources.configuration.locales[0].language == "fa"
        when (val r = HLabelsParser.parse(text)) {
            is ParseResult.Invalid -> showErrors(r.problems.map { it.text(fa) })
            is ParseResult.Ok -> showPack(r.pack)
        }
    }

    private fun showErrors(lines: List<String>) {
        incoming = null
        findViewById<View>(R.id.preview_card).visibility = View.GONE
        val err = findViewById<TextView>(R.id.errors)
        err.visibility = View.VISIBLE
        err.text = getString(R.string.import_invalid) + "\n" + lines.take(30).joinToString("\n") { "• $it" }
        err.requestFocus()
        err.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
        if (org.hamdel.labels.core.Prefs(this).vibrate) Ui.vibrate(this)
    }

    private fun showPack(p: Pack) {
        incoming = p
        findViewById<TextView>(R.id.errors).visibility = View.GONE
        findViewById<View>(R.id.preview_card).visibility = View.VISIBLE
        val info = buildString {
            append(getString(R.string.pack_name, p.info.name))
            p.info.author?.let { append("\n").append(getString(R.string.pack_author, it)) }
            p.info.description?.let { append("\n").append(it) }
            append("\n").append(getString(R.string.pack_counts, p.labelCount.toString(), p.targets.size.toString()))
            if (p.regionCount > 0) append("\n").append(getString(R.string.pack_region_count, p.regionCount.toString()))
        }
        findViewById<TextView>(R.id.preview_text).text = info
        conflicts = Merger.conflicts(LabelStore.get(this).pack, p)
        val box = findViewById<LinearLayout>(R.id.conflicts)
        box.removeAllViews(); groups.clear()
        findViewById<View>(R.id.conflict_section).visibility = if (conflicts.isEmpty()) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.conflict_title).text = getString(R.string.conflicts_title, conflicts.size.toString())
        Ui.heading(findViewById(R.id.conflict_title))
        for (c in conflicts) {
            val card = layoutInflater.inflate(R.layout.row_conflict, box, false) as MaterialCardView
            card.findViewById<TextView>(R.id.conflict_text).text = getString(R.string.conflict_desc, c.app, c.mine.label, c.theirs.label)
            val g = card.findViewById<RadioGroup>(R.id.choice_group)
            g.contentDescription = getString(R.string.conflict_choice_for, c.mine.label)
            card.findViewById<RadioButton>(R.id.choice_mine).text = getString(R.string.keep_mine_x, c.mine.label)
            card.findViewById<RadioButton>(R.id.choice_theirs).text = getString(R.string.take_theirs_x, c.theirs.label)
            groups[c.id] = g
            box.addView(card)
        }
        findViewById<View>(R.id.preview_card).requestFocus()
    }

    private fun setAll(id: Int) { groups.values.forEach { it.check(id) } }

    private fun doImport() {
        val p = incoming ?: return
        val choices = conflicts.associate { c ->
            c.id to when (groups[c.id]?.checkedRadioButtonId) {
                R.id.choice_theirs -> Resolution.TAKE_THEIRS
                R.id.choice_both -> Resolution.KEEP_BOTH
                else -> Resolution.KEEP_MINE
            }
        }
        var summary = ""
        LabelStore.get(this).update { mine ->
            val r = Merger.merge(mine, p) { c -> choices[c.id] ?: Resolution.KEEP_MINE }
            summary = getString(R.string.import_done, r.added.toString(), r.replaced.toString(), r.kept.toString(), r.both.toString())
            if (r.regionsAdded + r.regionsKept + r.regionsDuplicate > 0)
                summary += " " + getString(R.string.import_regions_done, r.regionsAdded.toString(), r.regionsKept.toString())
            r.pack
        }
        incoming = null
        findViewById<View>(R.id.preview_card).visibility = View.GONE
        val res = findViewById<TextView>(R.id.result)
        res.visibility = View.VISIBLE
        res.text = summary
        Ui.notify(res, summary)
    }

    companion object { private const val MAX_BYTES = 5 * 1024 * 1024 }
}
