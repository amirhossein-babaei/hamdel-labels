package org.hamdel.labels.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Data model for the .hlabels format, version 1 (see spec/HLABELS_SPEC.md), with the optional "game" section (Game.kt). */

val MATCH_FIELDS = listOf(
    "resourceId", "className", "text", "contentDescription", "indexPath",
    "automationId", "windowClass", "controlType", "selector", "xpath", "nearText"
)
val PLATFORMS = listOf("android", "windows", "web")

data class PackInfo(
    val name: String,
    val description: String? = null,
    val author: String? = null,
    val language: String? = null,
    val created: String? = null,
    val updated: String? = null,
)

data class Label(
    val match: Map<String, String>,
    val label: String,
    val hint: String? = null,
    val role: String? = null,
) {
    val matchKey: String get() = matchKeyOf(match)
}

data class Target(
    val platform: String,
    val app: String,
    val appVersion: String? = null,
    val labels: List<Label> = emptyList(),
    /** Game mode: screens and labels on screen positions (optional; Android only for now). */
    val game: GameSection? = null,
) {
    /** Nothing left to keep for this app. */
    val isEmpty: Boolean get() = labels.isEmpty() && (game == null || game.isEmpty)
}

data class Pack(
    val info: PackInfo,
    val targets: List<Target> = emptyList(),
) {
    val labelCount: Int get() = targets.sumOf { it.labels.size }

    /** Labels on screen positions (game mode). */
    val regionCount: Int get() = targets.sumOf { it.game?.regions?.size ?: 0 }

    /** Replace the game section of an app ([game] empty = remove it). */
    fun withGame(platform: String, app: String, game: GameSection): Pack {
        val t = target(platform, app) ?: Target(platform, app)
        return withTarget(t.copy(game = game.takeUnless { it.isEmpty }))
    }

    fun target(platform: String, app: String): Target? =
        targets.firstOrNull { it.platform == platform && normApp(platform, it.app) == normApp(platform, app) }

    fun withTarget(t: Target): Pack {
        val idx = targets.indexOfFirst { it.platform == t.platform && normApp(t.platform, it.app) == normApp(t.platform, t.app) }
        val list = targets.toMutableList()
        if (t.isEmpty) { if (idx >= 0) list.removeAt(idx) }
        else if (idx >= 0) list[idx] = t else list.add(t)
        return copy(info = info.copy(updated = nowIso()), targets = list)
    }

    /** Add or replace the label with the same match on that app. */
    fun upsert(platform: String, app: String, label: Label): Pack {
        val t = target(platform, app) ?: Target(platform, app)
        val labels = t.labels.toMutableList()
        val i = labels.indexOfFirst { it.matchKey == label.matchKey }
        if (i >= 0) labels[i] = label else labels.add(label)
        return withTarget(t.copy(labels = labels))
    }

    fun remove(platform: String, app: String, label: Label): Pack {
        val t = target(platform, app) ?: return this
        return withTarget(t.copy(labels = t.labels.filterNot { it == label }))
    }

    fun replace(platform: String, app: String, old: Label, new: Label): Pack {
        val t = target(platform, app) ?: return this
        return withTarget(t.copy(labels = t.labels.map { if (it == old) new else it }))
    }

    /** Pack holding only one app (per-app export). */
    fun onlyApp(platform: String, app: String): Pack =
        copy(targets = listOfNotNull(target(platform, app)))

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("format", FORMAT)
        o.put("version", VERSION)
        val p = JSONObject().put("name", info.name)
        info.description?.let { p.put("description", it) }
        info.author?.let { p.put("author", it) }
        info.language?.let { p.put("language", it) }
        info.created?.let { p.put("created", it) }
        info.updated?.let { p.put("updated", it) }
        o.put("pack", p)
        val ts = JSONArray()
        for (t in targets) {
            val tj = JSONObject().put("platform", t.platform).put("app", t.app)
            t.appVersion?.let { tj.put("appVersion", it) }
            val ls = JSONArray()
            for (l in t.labels) {
                val m = JSONObject()
                for ((k, v) in l.match) m.put(k, v)
                val lj = JSONObject().put("match", m).put("label", l.label)
                l.hint?.let { lj.put("hint", it) }
                l.role?.let { lj.put("role", it) }
                ls.put(lj)
            }
            tj.put("labels", ls)
            t.game?.takeUnless { it.isEmpty }?.let { tj.put("game", it.toJson()) }
            ts.put(tj)
        }
        o.put("targets", ts)
        return o
    }

    fun toJsonString(): String = toJson().toString(2) + "\n"

    companion object {
        const val FORMAT = "hamdel-labels"
        const val VERSION = 1

        fun empty(name: String = "My labels", language: String = "fa"): Pack {
            val now = nowIso()
            return Pack(PackInfo(name = name, language = language, created = now, updated = now))
        }
    }
}

fun matchKeyOf(m: Map<String, String>): String =
    m.filterValues { it.isNotEmpty() }.toSortedMap().entries.joinToString("\u0001") { it.key + "=" + it.value }

fun normApp(platform: String, app: String): String {
    var a = app.trim().lowercase(Locale.ROOT)
    if (platform == "web") a = a.removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("www.")
    if (platform == "windows") a = a.removeSuffix(".exe")
    return a
}

fun nowIso(): String {
    val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
    f.timeZone = TimeZone.getTimeZone("UTC")
    return f.format(Date())
}

/** One validation problem, with Persian and English text. */
data class Problem(val path: String, val fa: String, val en: String) {
    fun text(persian: Boolean) = if (persian) fa else en
}

sealed class ParseResult {
    data class Ok(val pack: Pack) : ParseResult()
    data class Invalid(val problems: List<Problem>) : ParseResult()
}

object HLabelsParser {
    private const val FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
    fun faNum(n: Int): String = n.toString().map { if (it in '0'..'9') FA_DIGITS[it - '0'] else it }.joinToString("")

    fun parse(text: String): ParseResult {
        val src = text.removePrefix("\uFEFF")
        if (src.isBlank()) return ParseResult.Invalid(listOf(Problem("", "فایل خالی است.", "The file is empty.")))
        val root: Any? = try { JSONTokener(src).nextValue() } catch (e: JSONException) { null }
        if (root !is JSONObject) return ParseResult.Invalid(listOf(Problem("",
            "این فایل JSON درستی نیست و خوانده نشد. شاید ناقص دانلود شده یا فایل برچسب همدل نیست.",
            "This file is not valid JSON. It may be incomplete or not a Hamdel Labels file.")))
        val problems = validate(root)
        if (problems.isNotEmpty()) return ParseResult.Invalid(problems)
        return ParseResult.Ok(build(root))
    }

    private fun JSONObject.keyList(): List<String> = keys().asSequence().toList()

    fun validate(d: JSONObject): List<Problem> {
        val e = mutableListOf<Problem>()
        if (d.opt("format") != Pack.FORMAT) e += Problem("format",
            "این فایل برچسب همدل نیست (فیلد format باید «hamdel-labels» باشد).",
            "Not a Hamdel Labels file (format must be \"hamdel-labels\").")
        val v = d.opt("version")
        if (!(v is Number && v.toDouble() == 1.0)) e += Problem("version",
            "نسخه‌ی فایل پشتیبانی نمی‌شود. فقط نسخه‌ی ۱ خوانده می‌شود.", "Unsupported file version. Only version 1 is supported.")
        for (k in d.keyList()) if (k !in listOf("format", "version", "pack", "targets"))
            e += Problem(k, "فیلد ناشناخته «$k» در فایل هست.", "Unknown field \"$k\".")
        val pack = d.opt("pack")
        if (pack !is JSONObject) e += Problem("pack", "بخش اطلاعات بسته (pack) نیست.", "The pack section is missing.")
        else {
            val name = pack.opt("name")
            if (name !is String || name.isBlank()) e += Problem("pack.name", "بسته نام ندارد.", "The pack has no name.")
            for (k in pack.keyList()) {
                if (k !in listOf("name", "description", "author", "language", "created", "updated"))
                    e += Problem("pack.$k", "فیلد ناشناخته «$k» در اطلاعات بسته.", "Unknown pack field \"$k\".")
                else if (pack.opt(k) !is String) e += Problem("pack.$k", "فیلد «$k» در اطلاعات بسته باید متن باشد.", "Pack field \"$k\" must be text.")
            }
        }
        val targets = d.opt("targets")
        if (targets !is JSONArray) {
            e += Problem("targets", "فهرست برنامه‌ها (targets) نیست.", "The targets list is missing.")
            return e
        }
        for (ti in 0 until targets.length()) {
            val tn = faNum(ti + 1); val tp = "targets[$ti]"
            val t = targets.opt(ti)
            if (t !is JSONObject) { e += Problem(tp, "برنامه‌ی شماره‌ی $tn درست نیست.", "Target ${ti + 1} is not an object."); continue }
            val app = (t.opt("app") as? String).orEmpty()
            for (k in t.keyList()) if (k !in listOf("platform", "app", "appVersion", "labels", "game"))
                e += Problem("$tp.$k", "فیلد ناشناخته «$k» در برنامه‌ی شماره‌ی $tn.", "Unknown field \"$k\" in target ${ti + 1}.")
            if (t.opt("platform") !in PLATFORMS) e += Problem("$tp.platform",
                "سکوی برنامه‌ی شماره‌ی $tn باید android یا windows یا web باشد.", "Target ${ti + 1} platform must be android, windows or web.")
            if (app.isBlank()) e += Problem("$tp.app", "برنامه‌ی شماره‌ی $tn نام برنامه یا دامنه ندارد.", "Target ${ti + 1} has no app name or domain.")
            if (t.has("appVersion") && t.opt("appVersion") !is String) e += Problem("$tp.appVersion",
                "نسخه‌ی برنامه‌ی شماره‌ی $tn باید متن باشد.", "Target ${ti + 1} appVersion must be text.")
            val labels = t.opt("labels")
            val appFa = app.ifBlank { tn }; val appEn = app.ifBlank { "target ${ti + 1}" }
            if (t.has("game")) e += GameSection.validate(t.opt("game"), "$tp.game", " در برنامه‌ی $appFa", " in $appEn")
            if (labels !is JSONArray) { e += Problem("$tp.labels", "برنامه‌ی $appFa فهرست برچسب ندارد.", "Target $appEn has no labels list."); continue }
            for (li in 0 until labels.length()) {
                val ln = faNum(li + 1); val lp = "$tp.labels[$li]"
                val where = " در برنامه‌ی $appFa"; val whereEn = " in $appEn"
                val l = labels.opt(li)
                if (l !is JSONObject) { e += Problem(lp, "برچسب شماره‌ی $ln$where درست نیست.", "Label ${li + 1}$whereEn is not an object."); continue }
                for (k in l.keyList()) if (k !in listOf("match", "label", "hint", "role"))
                    e += Problem("$lp.$k", "فیلد ناشناخته «$k» در برچسب شماره‌ی $ln$where.", "Unknown field \"$k\" in label ${li + 1}$whereEn.")
                val text = l.opt("label")
                if (text !is String || text.isBlank()) e += Problem("$lp.label", "برچسب شماره‌ی $ln$where متن ندارد.", "Label ${li + 1}$whereEn has no text.")
                for (k in listOf("hint", "role")) if (l.has(k) && l.opt(k) !is String)
                    e += Problem("$lp.$k", "فیلد «$k» در برچسب شماره‌ی $ln$where باید متن باشد.", "Field \"$k\" in label ${li + 1}$whereEn must be text.")
                val m = l.opt("match")
                if (m !is JSONObject || m.length() == 0) {
                    e += Problem("$lp.match", "برچسب شماره‌ی $ln$where مشخص نمی‌کند روی کدام کنترل است (match خالی است).",
                        "Label ${li + 1}$whereEn does not say which control it is for (empty match).")
                    continue
                }
                for (k in m.keyList()) {
                    if (k !in MATCH_FIELDS) e += Problem("$lp.match.$k", "فیلد ناشناخته «$k» در مشخصات برچسب شماره‌ی $ln$where.", "Unknown match field \"$k\" in label ${li + 1}$whereEn.")
                    else if (m.opt(k) !is String) e += Problem("$lp.match.$k", "مقدار «$k» در برچسب شماره‌ی $ln$where باید متن باشد.", "Match field \"$k\" in label ${li + 1}$whereEn must be text.")
                }
                val ip = m.opt("indexPath")
                if (ip is String && !Regex("^[0-9]+(/[0-9]+)*$").matches(ip)) e += Problem("$lp.match.indexPath",
                    "مسیر indexPath در برچسب شماره‌ی $ln$where باید مثل 0/2/1 باشد.", "indexPath in label ${li + 1}$whereEn must look like 0/2/1.")
            }
        }
        return e
    }

    private fun build(d: JSONObject): Pack {
        val p = d.getJSONObject("pack")
        fun JSONObject.s(k: String): String? = if (has(k)) getString(k) else null
        val info = PackInfo(p.getString("name"), p.s("description"), p.s("author"), p.s("language"), p.s("created"), p.s("updated"))
        val ts = d.getJSONArray("targets")
        val targets = (0 until ts.length()).map { i ->
            val t = ts.getJSONObject(i)
            val ls = t.getJSONArray("labels")
            Target(t.getString("platform"), t.getString("app"), t.s("appVersion"), (0 until ls.length()).map { j ->
                val l = ls.getJSONObject(j)
                val m = l.getJSONObject("match")
                Label(m.keys().asSequence().associateWith { m.getString(it) }, l.getString("label"), l.s("hint"), l.s("role"))
            }, t.optJSONObject("game")?.let { GameSection.build(it) }?.takeUnless { it.isEmpty })
        }
        return Pack(info, targets)
    }
}
