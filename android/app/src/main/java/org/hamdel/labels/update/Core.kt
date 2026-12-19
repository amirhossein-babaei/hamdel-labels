package org.hamdel.labels.update

import org.hamdel.labels.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** The one place for where updates come from. The repository itself is set in project.json at the repo root. */
object UpdateConfig {
    /** owner/name on GitHub, from project.json (via BuildConfig). */
    val REPO: String = BuildConfig.PROJECT_REPO
    const val API_BASE = "https://api.github.com"
    val PROJECT_URL: String get() = "https://github.com/$REPO"
    const val PACKAGE = "org.hamdel.labels"
    /** Automatic checks run at most this often. */
    const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    /** Largest APK we accept, so a wrong file cannot fill the phone. */
    const val MAX_APK_BYTES = 200L * 1024 * 1024
}

/** Version names are major.minor.patch; versionCode = major*10000 + minor*100 + patch (same rule as the build). */
object Versions {
    fun nameFromTag(tag: String): String = tag.trim().removePrefix("v").removePrefix("V")

    fun codeOf(name: String): Long? {
        val m = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)$").matchEntire(nameFromTag(name)) ?: return null
        val (ma, mi, pa) = m.destructured
        if (mi.toInt() >= 100 || pa.toInt() >= 100) return null
        return ma.toLong() * 10000 + mi.toInt() * 100 + pa.toInt()
    }

    fun isNewer(candidateName: String, currentCode: Long): Boolean = (codeOf(candidateName) ?: -1) > currentCode
}

data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val sha256: String,
    val pageUrl: String?,
)

class UpdateException(val kind: Kind, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Kind { NETWORK, NOT_FOUND, BAD_RELEASE, INSECURE }
}

/** HTTPS only. Plain http is allowed for 127.0.0.1/localhost only when a test turns it on. */
object Net {
    @Volatile var allowLocalHttpForTests = false
    var connectTimeoutMs = 15_000
    var readTimeoutMs = 30_000

    fun checkUrl(u: URL) {
        val local = u.host == "127.0.0.1" || u.host == "localhost"
        if (u.protocol != "https" && !(allowLocalHttpForTests && local && u.protocol == "http"))
            throw UpdateException(UpdateException.Kind.INSECURE, "Only https is allowed: $u")
    }

    /** Opens [url], following up to 5 redirects by hand so every hop is checked for https. */
    fun open(url: String, headers: Map<String, String> = emptyMap(), connectMs: Int = connectTimeoutMs, readMs: Int = readTimeoutMs): HttpURLConnection {
        var u = URL(url)
        repeat(6) {
            checkUrl(u)
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.setRequestProperty("User-Agent", "HamdelLabels/${BuildConfig.VERSION_NAME}")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = c.getHeaderField("Location") ?: throw UpdateException(UpdateException.Kind.NETWORK, "Redirect without location")
                c.disconnect()
                u = URL(u, loc)
                return@repeat
            }
            return c
        }
        throw UpdateException(UpdateException.Kind.NETWORK, "Too many redirects")
    }

    fun readSmall(c: HttpURLConnection, max: Int): String {
        val s: InputStream = c.inputStream
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = s.read(buf); if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Response too large")
        }
        s.close()
        return out.toString("UTF-8")
    }
}

/** Reads the latest GitHub release of [repo] and picks out the APK and its .sha256 file. */
class UpdateChecker(private val apiBase: String = UpdateConfig.API_BASE, private val repo: String = UpdateConfig.REPO) {
    companion object {
        /** Fixed asset name used for the permanent ".../releases/latest/download/HamdelLabels.apk" link. */
        const val FIXED_APK = "HamdelLabels.apk"
    }

    /** The latest release, or null when it is not newer than [currentCode]. */
    fun check(currentCode: Long): UpdateInfo? {
        val info = latest()
        return if (info.versionCode > currentCode) info else null
    }

    fun latest(): UpdateInfo {
        val c = try {
            Net.open("$apiBase/repos/$repo/releases/latest", mapOf("Accept" to "application/vnd.github+json"))
        } catch (e: UpdateException) { throw e } catch (e: IOException) {
            throw UpdateException(UpdateException.Kind.NETWORK, "Could not reach GitHub", e)
        }
        if (c.responseCode == 404) throw UpdateException(UpdateException.Kind.NOT_FOUND, "No release published yet")
        if (c.responseCode != 200) throw UpdateException(UpdateException.Kind.NETWORK, "HTTP ${c.responseCode}")
        val info = parse(Net.readSmall(c, 2_000_000))
        val sha = fetchSha(info.second)
        return info.first.copy(sha256 = sha)
    }

    /** Parses the release JSON; returns the info (without checksum yet) and the .sha256 file url. */
    fun parse(json: String): Pair<UpdateInfo, String> {
        val o = try { JSONObject(json) } catch (e: Exception) { throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Bad release data", e) }
        val name = Versions.nameFromTag(o.optString("tag_name"))
        val code = Versions.codeOf(name) ?: throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Bad version tag")
        val assets = o.optJSONArray("assets") ?: throw UpdateException(UpdateException.Kind.BAD_RELEASE, "No files")
        var apk: JSONObject? = null; var sha: JSONObject? = null
        val list = (0 until assets.length()).map { assets.getJSONObject(it) }
        // Since 0.1.2 a release carries both the versioned names and fixed "latest" names; either is accepted.
        // Each APK is paired only with its own checksum file (<apk name>.sha256).
        val candidates = listOf("HamdelLabels-$name.apk", FIXED_APK) +
            list.map { it.optString("name") }.filter { it.startsWith("HamdelLabels-") && it.endsWith(".apk") }
        for (cand in candidates.distinct()) {
            val a = list.firstOrNull { it.optString("name") == cand } ?: continue
            val s = list.firstOrNull { it.optString("name") == "$cand.sha256" } ?: continue
            apk = a; sha = s; break
        }
        if (apk == null || sha == null) throw UpdateException(UpdateException.Kind.BAD_RELEASE, "APK or checksum missing")
        val size = apk.optLong("size", -1)
        if (size <= 0 || size > UpdateConfig.MAX_APK_BYTES) throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Bad size")
        val notes = o.optString("body").trim().take(4000)
        return UpdateInfo(name, code, notes, apk.getString("browser_download_url"), apk.getString("name"), size, "",
            o.optString("html_url").takeIf { it.startsWith("https://") }) to sha.getString("browser_download_url")
    }

    private fun fetchSha(url: String): String {
        val c = Net.open(url)
        if (c.responseCode != 200) throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Checksum file HTTP ${c.responseCode}")
        return Checksums.parseShaFile(Net.readSmall(c, 4096)) ?: throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Bad checksum file")
    }
}

object Checksums {
    /** First 64-hex token of a "hash  filename" line, lower case; null when there is none. */
    fun parseShaFile(text: String): String? =
        text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase(Locale.ROOT)?.takeIf { Regex("^[0-9a-f]{64}$").matches(it) }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s -> val b = ByteArray(65536); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/** Downloads one file with resume (HTTP Range), retries on network errors, progress and cancel. */
class Downloader(
    private val maxRetries: Int = 4,
    private val retryDelayMs: Long = 2000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Listener {
        fun onProgress(done: Long, total: Long, bytesPerSecond: Double)
        fun onRetry(attempt: Int, error: Exception) {}
    }

    class Cancelled : IOException("cancelled")

    fun partFile(dest: File) = File(dest.path + ".part")

    fun download(url: String, dest: File, expectedSize: Long, cancel: AtomicBoolean, listener: Listener): File {
        val part = partFile(dest)
        var attempt = 0
        while (true) {
            if (cancel.get()) { part.delete(); throw Cancelled() }
            try { fetch(url, part, expectedSize, cancel, listener); break }
            catch (c: Cancelled) { part.delete(); throw c }
            catch (e: UpdateException) { if (e.kind == UpdateException.Kind.INSECURE || e.kind == UpdateException.Kind.BAD_RELEASE) { part.delete(); throw e } else if (++attempt > maxRetries) throw e else waitRetry(attempt, e, cancel, listener, part) }
            catch (e: IOException) { if (++attempt > maxRetries) throw UpdateException(UpdateException.Kind.NETWORK, "Download failed", e) else waitRetry(attempt, e, cancel, listener, part) }
        }
        if (expectedSize > 0 && part.length() != expectedSize) { part.delete(); throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Wrong size") }
        dest.delete()
        if (!part.renameTo(dest)) { part.copyTo(dest, true); part.delete() }
        return dest
    }

    private fun waitRetry(attempt: Int, e: Exception, cancel: AtomicBoolean, l: Listener, part: File) {
        l.onRetry(attempt, e)
        val until = clock() + retryDelayMs * attempt
        while (clock() < until) { if (cancel.get()) { part.delete(); throw Cancelled() }; Thread.sleep(50) }
    }

    private fun fetch(url: String, part: File, expectedSize: Long, cancel: AtomicBoolean, l: Listener) {
        var have = if (part.exists()) part.length() else 0L
        if (expectedSize in 1..have) { if (have == expectedSize) return; part.delete(); have = 0 }
        val headers = if (have > 0) mapOf("Range" to "bytes=$have-") else emptyMap()
        val c = Net.open(url, headers)
        val code = c.responseCode
        val append: Boolean
        when (code) {
            206 -> append = true
            200 -> { append = false; have = 0 }
            416 -> { part.delete(); throw IOException("Range not satisfiable") }
            else -> throw IOException("HTTP $code")
        }
        val len = c.getHeaderFieldLong("Content-Length", -1)
        val total = if (expectedSize > 0) expectedSize else if (len >= 0) have + len else -1
        if (total > UpdateConfig.MAX_APK_BYTES) throw UpdateException(UpdateException.Kind.BAD_RELEASE, "Too large")
        val start = clock(); val startDone = have
        var done = have; var lastReport = 0L
        c.inputStream.use { input ->
            java.io.FileOutputStream(part, append).use { out ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    if (cancel.get()) throw Cancelled()
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (total > 0 && done > total) throw UpdateException(UpdateException.Kind.BAD_RELEASE, "More data than expected")
                    val now = clock()
                    if (now - lastReport >= 250) {
                        lastReport = now
                        val secs = (now - start).coerceAtLeast(1) / 1000.0
                        l.onProgress(done, total, (done - startDone) / secs)
                    }
                }
                out.fd.sync()
            }
        }
        if (total > 0 && done < total) throw IOException("Connection ended early")
        val secs = (clock() - start).coerceAtLeast(1) / 1000.0
        l.onProgress(done, total, (done - startDone) / secs)
    }
}

/** What we know about a downloaded APK (read by PackageManager on the phone, by apksig in tests). */
data class ArchiveInfo(val packageName: String, val versionCode: Long, val certSha256: Set<String>)

fun interface ArchiveReader { fun read(file: File): ArchiveInfo? }

/** The four checks before installing. Any failure: the file is deleted and nothing is installed. */
object ApkCheck {
    enum class Problem { CHECKSUM, UNREADABLE, PACKAGE, CERTIFICATE, VERSION }

    fun verify(file: File, expectedSha: String, reader: ArchiveReader, ownCerts: Set<String>, currentCode: Long,
               expectedPackage: String = UpdateConfig.PACKAGE): Problem? {
        if (!file.exists() || Checksums.sha256(file) != expectedSha.lowercase(Locale.ROOT)) return Problem.CHECKSUM
        val a = try { reader.read(file) } catch (_: Exception) { null } ?: return Problem.UNREADABLE
        if (a.packageName != expectedPackage) return Problem.PACKAGE
        if (ownCerts.isEmpty() || a.certSha256.isEmpty() || a.certSha256.map { it.lowercase() }.toSet() != ownCerts.map { it.lowercase() }.toSet())
            return Problem.CERTIFICATE
        if (a.versionCode <= currentCode) return Problem.VERSION
        return null
    }

    /** Verify and delete the file on any failure. */
    fun verifyOrDelete(file: File, expectedSha: String, reader: ArchiveReader, ownCerts: Set<String>, currentCode: Long): Problem? {
        val p = verify(file, expectedSha, reader, ownCerts, currentCode)
        if (p != null) file.delete()
        return p
    }
}

/** Progress text in Persian (Persian digits) or English. Pure, so it is unit-tested. */
object ProgressText {
    private const val MB = 1024.0 * 1024.0
    private val FA = "۰۱۲۳۴۵۶۷۸۹"

    fun digits(s: String, lang: String) = if (lang == "fa") s.map { if (it in '0'..'9') FA[it - '0'] else if (it == '.') '٫' else it }.joinToString("") else s

    fun mb(bytes: Long, lang: String) = digits(String.format(Locale.ROOT, "%.1f", bytes / MB), lang)

    fun percent(done: Long, total: Long): Int = if (total <= 0) 0 else ((done * 100) / total).toInt().coerceIn(0, 100)

    fun percentText(done: Long, total: Long, lang: String) =
        if (lang == "fa") "${digits(percent(done, total).toString(), lang)} درصد" else "${percent(done, total)}%"

    fun ofText(done: Long, total: Long, lang: String) =
        if (lang == "fa") "${mb(done, lang)} مگابایت از ${mb(total, lang)} مگابایت" else "${mb(done, lang)} MB of ${mb(total, lang)} MB"

    fun remainingText(done: Long, total: Long, lang: String): String {
        val left = (total - done).coerceAtLeast(0)
        return if (lang == "fa") "${mb(left, lang)} مگابایت مانده" else "${mb(left, lang)} MB left"
    }

    /** Estimated time left; null while the speed is unknown. */
    fun etaText(done: Long, total: Long, bytesPerSecond: Double, lang: String): String? {
        if (bytesPerSecond <= 1 || total <= 0) return null
        val secs = Math.ceil((total - done).coerceAtLeast(0) / bytesPerSecond).toLong()
        val m = secs / 60; val s = secs % 60
        return if (lang == "fa") when {
            secs < 5 -> "چند ثانیه مانده"
            m == 0L -> "حدود ${digits(s.toString(), lang)} ثانیه مانده"
            s == 0L -> "حدود ${digits(m.toString(), lang)} دقیقه مانده"
            else -> "حدود ${digits(m.toString(), lang)} دقیقه و ${digits(s.toString(), lang)} ثانیه مانده"
        } else when {
            secs < 5 -> "a few seconds left"
            m == 0L -> "about $s seconds left"
            s == 0L -> "about $m minutes left"
            else -> "about $m min $s s left"
        }
    }

    /** One line for the screen reader / notification. */
    fun summary(done: Long, total: Long, bytesPerSecond: Double, lang: String) =
        listOfNotNull(percentText(done, total, lang), ofText(done, total, lang), etaText(done, total, bytesPerSecond, lang))
            .joinToString(if (lang == "fa") "، " else ", ")
}

/** Announces progress only when it crosses each [step]% (10, 20, ... 90), never more often. */
class ProgressAnnouncer(private val step: Int = 10) {
    private var last = 0
    fun next(percent: Int): Int? {
        val mark = (percent / step) * step
        if (mark in step until 100 && mark > last) { last = mark; return mark }
        return null
    }
    fun reset() { last = 0 }
}

/** "Later" in the update dialog: the same version is not offered again for a day; a newer one is. */
object Snooze {
    const val DAY_MS = 24L * 60 * 60 * 1000

    fun shouldOffer(versionCode: Long, snoozedVersion: Long, snoozedAt: Long, now: Long): Boolean =
        !(versionCode == snoozedVersion && now - snoozedAt in 0 until DAY_MS)
}

/** Release notes of one version: from its GitHub release, or the copy inside the app. */
object ReleaseNotes {
    /** Replaceable in tests; null result = not available. */
    @Volatile var fetcher: (String) -> String? = { v -> fetch(v) }

    /** Body (Markdown) of the GitHub release for tag v[version], or null on any failure. */
    fun fetch(version: String, apiBase: String = UpdateConfig.API_BASE, repo: String = UpdateConfig.REPO): String? = try {
        val c = Net.open("$apiBase/repos/$repo/releases/tags/v$version", mapOf("Accept" to "application/vnd.github+json"), 6000, 8000)
        if (c.responseCode != 200) null
        else JSONObject(Net.readSmall(c, 1_000_000)).optString("body").trim().takeIf { it.isNotEmpty() }
    } catch (_: Exception) { null }

    /** The notes bundled in the APK (assets/release-notes/<version>.md), or null. */
    fun bundled(context: android.content.Context, version: String): String? = try {
        context.assets.open("release-notes/$version.md").use { it.readBytes().toString(Charsets.UTF_8) }.trim().takeIf { it.isNotEmpty() }
    } catch (_: Exception) { null }
}
