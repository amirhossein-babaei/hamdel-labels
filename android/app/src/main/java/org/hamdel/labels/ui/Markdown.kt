package org.hamdel.labels.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.BulletSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.divider.MaterialDivider

/**
 * A small Markdown reader for release notes: headings, paragraphs, bullet and numbered lists,
 * horizontal rules, **bold**, *italic*, `code`, [links](https://...) and bare https links.
 * Parsing is plain Kotlin (unit-tested); [MarkdownViews] turns the blocks into accessible native views.
 */
object Markdown {
    data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val url: String? = null)

    sealed class Block {
        data class Heading(val level: Int, val runs: List<Run>) : Block()
        data class Paragraph(val runs: List<Run>) : Block()
        data class ListBlock(val ordered: Boolean, val items: List<List<Run>>, val start: Int = 1) : Block()
        object Rule : Block()
    }

    private val HEADING = Regex("^(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    private val RULE = Regex("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$")
    private val BULLET = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val ORDERED = Regex("^(\\s*)(\\d{1,4})[.)]\\s+(.*)$")
    private val COMMENT = Regex("^\\s*<!--.*-->\\s*$")

    fun parse(md: String): List<Block> {
        val out = ArrayList<Block>()
        val para = StringBuilder()
        var items: MutableList<StringBuilder>? = null
        var ordered = false
        var start = 1
        fun flushPara() { if (para.isNotBlank()) out += Block.Paragraph(inline(para.toString().trim())); para.clear() }
        fun flushList() { items?.let { l -> out += Block.ListBlock(ordered, l.map { inline(it.toString().trim()) }, start) }; items = null }
        for (raw in md.replace("\r\n", "\n").split("\n")) {
            val line = raw.trimEnd()
            if (COMMENT.matches(line)) continue
            if (line.isBlank()) { flushPara(); flushList(); continue }
            val h = HEADING.matchEntire(line)
            if (h != null) { flushPara(); flushList(); out += Block.Heading(h.groupValues[1].length, inline(h.groupValues[2])); continue }
            if (RULE.matches(line)) { flushPara(); flushList(); out += Block.Rule; continue }
            val b = BULLET.matchEntire(line); val o = ORDERED.matchEntire(line)
            if (b != null || o != null) {
                flushPara()
                val isOrdered = o != null && b == null
                if (items != null && ordered != isOrdered) flushList()
                if (items == null) { items = ArrayList(); ordered = isOrdered; start = o?.groupValues?.get(2)?.toIntOrNull() ?: 1 }
                items!!.add(StringBuilder(if (o != null && b == null) o.groupValues[3] else b!!.groupValues[2]))
                continue
            }
            val cur = items
            if (cur != null && raw.startsWith(" ")) { cur.last().append(' ').append(line.trim()); continue }
            flushList()
            if (para.isNotEmpty()) para.append(' ')
            para.append(line.trim())
        }
        flushPara(); flushList()
        return out
    }

    private val INLINE = Regex(
        "\\*\\*(.+?)\\*\\*|__(.+?)__|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|`([^`]+)`|(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?!\\*)|(https?://[^\\s)<>]+[^\\s)<>.,;:!?،؛])"
    )

    /** Inline formatting of one line or paragraph. */
    fun inline(s: String, bold: Boolean = false, italic: Boolean = false): List<Run> {
        val out = ArrayList<Run>()
        var i = 0
        for (m in INLINE.findAll(s)) {
            if (m.range.first > i) out += Run(s.substring(i, m.range.first), bold, italic)
            val g = m.groupValues
            when {
                g[1].isNotEmpty() -> out += inline(g[1], true, italic)
                g[2].isNotEmpty() -> out += inline(g[2], true, italic)
                g[3].isNotEmpty() -> out += inline(g[3], bold, italic).map { it.copy(url = g[4]) }
                g[5].isNotEmpty() -> out += Run(g[5], bold, italic, code = true)
                g[6].isNotEmpty() -> out += inline(g[6], bold, true)
                g[7].isNotEmpty() -> out += Run(g[7], bold, italic, url = g[7])
            }
            i = m.range.last + 1
        }
        if (i < s.length) out += Run(s.substring(i), bold, italic)
        return merge(out)
    }

    private fun merge(runs: List<Run>): List<Run> {
        val out = ArrayList<Run>()
        for (r in runs) {
            if (r.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.copy(text = "") == r.copy(text = "")) out[out.size - 1] = last.copy(text = last.text + r.text) else out += r
        }
        return out
    }

    fun plain(runs: List<Run>) = runs.joinToString("") { it.text }

    /**
     * Release notes hold Persian first, then English after a line `<!-- english -->`.
     * Returns the part for [lang] (Persian part when there is no marker).
     */
    fun forLanguage(md: String, lang: String): String {
        val lines = md.replace("\r\n", "\n").split("\n")
        val at = lines.indexOfFirst { it.trim().equals("<!-- english -->", ignoreCase = true) }
        if (at < 0) return md.trim()
        val fa = lines.subList(0, at).joinToString("\n").trim().removeSuffix("---").trim()
        val en = lines.subList(at + 1, lines.size).joinToString("\n").trim().removePrefix("---").trim()
        return if (lang == "en" && en.isNotBlank()) en else fa
    }
}

/** Builds accessible native views from Markdown blocks. */
object MarkdownViews {
    fun render(context: Context, container: LinearLayout, md: String) {
        container.removeAllViews()
        for (b in Markdown.parse(md)) container.addView(view(context, b))
    }

    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    private fun spans(runs: List<Markdown.Run>): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        for (r in runs) {
            val s = sb.length
            sb.append(r.text)
            val e = sb.length
            if (r.bold && r.italic) sb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            else if (r.bold) sb.setSpan(StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            else if (r.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (r.code) sb.setSpan(TypefaceSpan("monospace"), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (r.url != null) sb.setSpan(URLSpan(r.url), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private fun text(c: Context, attr: Int, runs: List<Markdown.Run>): TextView {
        val tv = TextView(c)
        val ta = TypedValue()
        if (c.theme.resolveAttribute(attr, ta, true)) tv.setTextAppearance(ta.resourceId)
        tv.text = spans(runs)
        tv.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        tv.textAlignment = View.TEXT_ALIGNMENT_TEXT_START
        tv.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (runs.any { it.url != null }) {
            tv.movementMethod = LinkMovementMethod.getInstance(); tv.linksClickable = true
            tv.minHeight = dp(c, 48) // a text with links is a touch target
        }
        return tv
    }

    private fun view(c: Context, b: Markdown.Block): View = when (b) {
        is Markdown.Block.Heading -> text(c, when (b.level) {
            1 -> com.google.android.material.R.attr.textAppearanceHeadlineSmall
            2 -> com.google.android.material.R.attr.textAppearanceTitleLarge
            else -> com.google.android.material.R.attr.textAppearanceTitleMedium
        }, b.runs).also {
            ViewCompat.setAccessibilityHeading(it, true)
            it.setPadding(0, dp(c, if (b.level <= 2) 20 else 14), 0, dp(c, 6))
        }
        is Markdown.Block.Paragraph -> {
            val only = b.runs.singleOrNull()
            if (only?.url != null) linkButton(c, only.text, only.url)
            else text(c, com.google.android.material.R.attr.textAppearanceBodyLarge, b.runs).also { it.setPadding(0, dp(c, 4), 0, dp(c, 8)) }
        }
        is Markdown.Block.ListBlock -> list(c, b)
        Markdown.Block.Rule -> MaterialDivider(c).also {
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(c, 12); bottomMargin = dp(c, 12) }
        }
    }

    private fun linkButton(c: Context, label: String, url: String): View = MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).also {
        it.text = label
        it.minHeight = dp(c, 56)
        it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        it.setOnClickListener { _ -> try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { } }
    }

    /** A list the screen reader knows is a list ("list, 4 items"); bullets are drawn, not spoken. */
    private fun list(c: Context, b: Markdown.Block.ListBlock): View {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        box.setPadding(0, dp(c, 2), 0, dp(c, 8))
        val n = b.items.size
        ViewCompat.setAccessibilityDelegate(box, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.setCollectionInfo(AccessibilityNodeInfoCompat.CollectionInfoCompat.obtain(n, 1, false))
            }
        })
        val fa = c.resources.configuration.locales[0].language == "fa"
        b.items.forEachIndexed { i, runs ->
            val sb = spans(runs)
            if (b.ordered) {
                val num = (b.start + i).toString()
                sb.insert(0, (if (fa) org.hamdel.labels.update.ProgressText.digits(num, "fa") else num) + ". ")
            } else sb.setSpan(BulletSpan(dp(c, 10)), 0, sb.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            val tv = text(c, com.google.android.material.R.attr.textAppearanceBodyLarge, runs)
            tv.text = sb
            tv.setPadding(dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 4))
            ViewCompat.setAccessibilityDelegate(tv, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.setCollectionItemInfo(AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(i, 1, 0, 1, false))
                }
            })
            box.addView(tv)
        }
        return box
    }
}
