package org.hamdel.labels.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import org.hamdel.labels.R
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.Pack
import org.hamdel.labels.core.Prefs

/**
 * Why a label is switched off and needs review, or null. Labels saved on the system UI / accessibility
 * button (a 0.1.0 mistake) or with too little to identify a control are kept but never spoken.
 */
fun reviewReason(context: android.content.Context, platform: String, app: String, label: Label): String? =
    Matcher.reviewReason(platform, app, label)
        ?: if (platform == "android" && app in Prefs(context).systemWindowPackages) Matcher.REVIEW_SYSTEM else null

fun reviewCount(context: android.content.Context, pack: Pack): Int =
    pack.targets.sumOf { t -> t.labels.count { reviewReason(context, t.platform, t.app, it) != null } }

/** "My labels": every label, grouped by app, with search, edit and delete. */
class LabelsActivity : BaseActivity() {
    private sealed class Row {
        data class Header(val platform: String, val app: String, val title: String, val count: Int) : Row()
        data class Item(val platform: String, val app: String, val label: Label) : Row()
        /** Game mode: a label on a screen position. */
        data class Region(val app: String, val region: org.hamdel.labels.core.RegionLabel, val screenName: String?) : Row()
    }

    private val adapter = Adapter()
    private var query = ""
    private val storeListener = { runOnUiThread { rebuild() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_labels)
        enableUp()
        val list = findViewById<RecyclerView>(R.id.list)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        findViewById<TextInputEditText>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString()?.trim().orEmpty(); rebuild() }
        })
        LabelStore.get(this).addListener(storeListener)
        rebuild()
    }

    override fun onDestroy() { LabelStore.get(this).removeListener(storeListener); super.onDestroy() }

    private fun rebuild() {
        val rows = mutableListOf<Row>()
        val q = query.lowercase()
        for (t in LabelStore.get(this).pack.targets) {
            val title = if (t.platform == "android") Ui.appLabel(this, t.app) else t.app
            val items = t.labels.filter { q.isEmpty() || it.label.lowercase().contains(q) || title.lowercase().contains(q) ||
                    t.app.lowercase().contains(q) || (it.hint?.lowercase()?.contains(q) == true) }
            val regions = t.game?.regions.orEmpty().filter { q.isEmpty() || it.label.lowercase().contains(q) || title.lowercase().contains(q) ||
                    t.app.lowercase().contains(q) || (it.hint?.lowercase()?.contains(q) == true) }
            if (items.isEmpty() && regions.isEmpty()) continue
            rows += Row.Header(t.platform, t.app, title, items.size + regions.size)
            items.forEach { rows += Row.Item(t.platform, t.app, it) }
            regions.forEach { r -> rows += Row.Region(t.app, r, t.game?.screen(r.screen)?.let { it.name ?: getString(R.string.game_screen_unnamed) }) }
        }
        adapter.rows = rows
        adapter.notifyDataSetChanged()
        val empty = findViewById<TextView>(R.id.empty)
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        empty.setText(if (query.isEmpty()) R.string.no_labels else R.string.no_results)
    }

    private fun edit(row: Row.Item) {
        val v = LayoutInflater.from(this).inflate(R.layout.dialog_edit_label, null)
        val label = v.findViewById<TextInputEditText>(R.id.input_label)
        val hint = v.findViewById<TextInputEditText>(R.id.input_hint)
        label.setText(row.label.label); hint.setText(row.label.hint)
        AlertDialog.Builder(this)
            .setTitle(R.string.edit_label)
            .setView(v)
            .setPositiveButton(R.string.save) { _, _ ->
                val text = label.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) { Ui.notify(findViewById(R.id.list), getString(R.string.error_empty_label)); return@setPositiveButton }
                val h = hint.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                LabelStore.get(this).update { it.replace(row.platform, row.app, row.label, row.label.copy(label = text, hint = h)) }
                Ui.notify(findViewById(R.id.list), getString(R.string.saved_label, text))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun delete(row: Row.Item) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_label)
            .setMessage(getString(R.string.delete_confirm, row.label.label))
            .setPositiveButton(R.string.delete) { _, _ ->
                LabelStore.get(this).update { it.remove(row.platform, row.app, row.label) }
                Ui.notify(findViewById(R.id.list), getString(R.string.deleted_label, row.label.label))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteRegion(row: Row.Region) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_label)
            .setMessage(getString(R.string.delete_confirm, row.region.label))
            .setPositiveButton(R.string.delete) { _, _ ->
                LabelStore.get(this).update { p ->
                    p.withGame("android", row.app, (p.target("android", row.app)?.game ?: org.hamdel.labels.core.GameSection()).removeRegion(row.region.id))
                }
                Ui.notify(findViewById(R.id.list), getString(R.string.deleted_label, row.region.label))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Row> = emptyList()
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            val v = inf.inflate(if (viewType == 0) R.layout.row_app_header else R.layout.row_label, parent, false)
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val v = holder.itemView
            when (val r = rows[position]) {
                is Row.Header -> {
                    val t = v.findViewById<TextView>(R.id.header_title)
                    t.text = getString(R.string.app_header, r.title, r.count.toString())
                    Ui.heading(t)
                }
                is Row.Region -> {
                    val g = r.region
                    v.findViewById<TextView>(R.id.label_text).text = g.label
                    val sub = listOfNotNull(
                        getString(R.string.region_row_place, (((g.x + g.w / 2) * 100).toInt()).toString(), (((g.y + g.h / 2) * 100).toInt()).toString()),
                        r.screenName?.let { getString(R.string.region_row_screen, it) } ?: getString(R.string.region_row_every_screen),
                        g.hint,
                    ).joinToString(" · ")
                    v.findViewById<TextView>(R.id.label_sub).apply { text = sub; visibility = View.VISIBLE }
                    v.findViewById<MaterialButton>(R.id.btn_edit).apply {
                        contentDescription = getString(R.string.edit_named, g.label)
                        setOnClickListener {
                            startActivity(GameActivity.nameIntent(this@LabelsActivity, r.app, doubleArrayOf(g.x, g.y, g.w, g.h),
                                g.orientation ?: "portrait", null, g.screen, g.id))
                        }
                    }
                    v.findViewById<MaterialButton>(R.id.btn_delete).apply {
                        contentDescription = getString(R.string.delete_named, g.label)
                        setOnClickListener { deleteRegion(r) }
                    }
                }
                is Row.Item -> {
                    val review = reviewReason(this@LabelsActivity, r.platform, r.app, r.label)
                    v.findViewById<TextView>(R.id.label_text).text =
                        if (review == null) r.label.label else getString(R.string.review_tag, r.label.label)
                    val why = when (review) {
                        Matcher.REVIEW_SYSTEM -> getString(R.string.review_system)
                        Matcher.REVIEW_WEAK -> getString(R.string.review_weak)
                        else -> null
                    }
                    val sub = listOfNotNull(why, r.label.hint, r.label.match["resourceId"]?.substringAfter(":id/")
                        ?: r.label.match["selector"] ?: r.label.match["automationId"]).joinToString(" · ")
                    v.findViewById<TextView>(R.id.label_sub).apply { text = sub; visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE }
                    v.findViewById<MaterialButton>(R.id.btn_edit).apply {
                        contentDescription = getString(R.string.edit_named, r.label.label)
                        setOnClickListener { edit(r) }
                    }
                    v.findViewById<MaterialButton>(R.id.btn_delete).apply {
                        contentDescription = getString(R.string.delete_named, r.label.label)
                        setOnClickListener { delete(r) }
                    }
                }
            }
        }
    }
}
