package org.hamdel.labels

import com.android.apksig.ApkVerifier
import com.android.apksig.apk.ApkUtils
import com.android.apksig.util.DataSources
import org.hamdel.labels.update.ApkCheck
import org.hamdel.labels.update.ArchiveInfo
import org.hamdel.labels.update.ArchiveReader
import org.hamdel.labels.update.Checksums
import org.hamdel.labels.update.Downloader
import org.hamdel.labels.update.Net
import org.hamdel.labels.update.ProgressAnnouncer
import org.hamdel.labels.update.ProgressText
import org.hamdel.labels.update.UpdateChecker
import org.hamdel.labels.update.UpdateConfig
import org.hamdel.labels.update.UpdateException
import org.hamdel.labels.update.Versions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** In-app updates: versions, checksums, certificate checks, progress text, and a full run against a local fake GitHub. */
class UpdateTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---------- versions ----------
    @Test fun versionCodesFollowTheBuildRule() {
        assertEquals(101L, Versions.codeOf("v0.1.1"))
        assertEquals(10203L, Versions.codeOf("1.2.3"))
        assertNull(Versions.codeOf("v1.2"))
        assertNull(Versions.codeOf("1.100.0"))
        assertTrue(Versions.isNewer("v0.1.1", 100))
        assertFalse(Versions.isNewer("v0.1.1", 101))
        assertFalse(Versions.isNewer("v0.1.0", 101))
        assertTrue(Versions.isNewer("0.2.0", 199))
        assertEquals("amirhossein-babaei/hamdel-labels", UpdateConfig.REPO)
        assertEquals("https://github.com/amirhossein-babaei/hamdel-labels", UpdateConfig.PROJECT_URL)
    }

    // ---------- checksum ----------
    @Test fun checksumFileParsing() {
        val h = "a".repeat(64)
        assertEquals(h, Checksums.parseShaFile("$h  HamdelLabels-0.1.1.apk\n"))
        assertEquals(h, Checksums.parseShaFile(h.uppercase()))
        assertNull(Checksums.parseShaFile("not a hash"))
        assertNull(Checksums.parseShaFile(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Checksums.sha256("abc".toByteArray()))
    }

    // ---------- certificate / package / version checks with real signed APKs ----------
    /** Reads an APK with apksig (on the phone PackageManager does this). */
    private val apksigReader = ArchiveReader { f ->
        val r = ApkVerifier.Builder(f).setMinCheckedPlatformVersion(24).build().verify()
        if (!r.isVerified) null else {
            val m = ApkUtils.getAndroidManifest(DataSources.asDataSource(RandomAccessFile(f, "r")))
            ArchiveInfo(ApkUtils.getPackageNameFromBinaryAndroidManifest(m), ApkUtils.getLongVersionCodeFromBinaryAndroidManifest(
                ApkUtils.getAndroidManifest(DataSources.asDataSource(RandomAccessFile(f, "r")))),
                r.signerCertificates.map { Checksums.sha256(it.encoded) }.toSet())
        }
    }

    private fun fixture(name: String): File {
        val f = File(tmp.newFolder(), name)
        javaClass.getResourceAsStream("/apks/$name")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }

    /** The "running app" in these tests is signed with test key A. */
    private val ownCerts: Set<String> by lazy { apksigReader.read(fixture("test-a-100.apk"))!!.certSha256 }

    @Test fun sameKeyNewerVersionIsAccepted() {
        val f = fixture("test-a-102.apk")
        assertNull(ApkCheck.verify(f, Checksums.sha256(f), apksigReader, ownCerts, 101))
    }

    @Test fun differentKeyIsRejectedAndDeleted() {
        val f = fixture("test-b-102.apk")
        assertEquals(ApkCheck.Problem.CERTIFICATE, ApkCheck.verifyOrDelete(f, Checksums.sha256(f), apksigReader, ownCerts, 101))
        assertFalse(f.exists())
    }

    @Test fun otherPackageIsRejected() {
        val f = fixture("other-a-102.apk")
        assertEquals(ApkCheck.Problem.PACKAGE, ApkCheck.verify(f, Checksums.sha256(f), apksigReader, ownCerts, 101))
    }

    @Test fun notNewerIsRejected() {
        val f = fixture("test-a-100.apk")
        assertEquals(ApkCheck.Problem.VERSION, ApkCheck.verify(f, Checksums.sha256(f), apksigReader, ownCerts, 101))
    }

    @Test fun wrongChecksumOrDamagedFileIsRejected() {
        val f = fixture("test-a-102.apk")
        assertEquals(ApkCheck.Problem.CHECKSUM, ApkCheck.verify(f, "0".repeat(64), apksigReader, ownCerts, 101))
        f.appendBytes(byteArrayOf(1, 2, 3)) // damaged after the checksum was published
        val bad = tmp.newFile("bad.apk"); bad.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(ApkCheck.Problem.UNREADABLE, ApkCheck.verify(bad, Checksums.sha256(bad), apksigReader, ownCerts, 101))
        assertEquals(ApkCheck.Problem.CERTIFICATE, ApkCheck.verify(fixture("test-a-102.apk").also { }, Checksums.sha256(fixture("test-a-102.apk")), apksigReader, emptySet(), 101))
    }

    // ---------- progress text ----------
    @Test fun progressTextInPersianAndEnglish() {
        val mb = 1024L * 1024
        assertEquals("۴٫۲ مگابایت از ۱۰٫۵ مگابایت", ProgressText.ofText((4.2 * mb).toLong() + 1, (10.5 * mb).toLong(), "fa"))
        assertEquals("4.2 MB of 10.5 MB", ProgressText.ofText((4.2 * mb).toLong() + 1, (10.5 * mb).toLong(), "en"))
        assertEquals("۴۰ درصد", ProgressText.percentText(4 * mb, 10 * mb, "fa"))
        assertEquals("۶٫۰ مگابایت مانده", ProgressText.remainingText(4 * mb, 10 * mb, "fa"))
        assertEquals("حدود ۳ ثانیه مانده".replace("حدود ۳ ثانیه مانده", "چند ثانیه مانده"), ProgressText.etaText(7 * mb, 10 * mb, mb.toDouble(), "fa"))
        assertEquals("حدود ۳۰ ثانیه مانده", ProgressText.etaText(0, 30 * mb, mb.toDouble(), "fa"))
        assertEquals("حدود ۲ دقیقه و ۵ ثانیه مانده", ProgressText.etaText(0, 125 * mb, mb.toDouble(), "fa"))
        assertEquals("about 2 min 5 s left", ProgressText.etaText(0, 125 * mb, mb.toDouble(), "en"))
        assertNull(ProgressText.etaText(0, 10 * mb, 0.0, "fa"))
        assertEquals("۴۰ درصد، ۴٫۰ مگابایت از ۱۰٫۰ مگابایت، حدود ۶ ثانیه مانده", ProgressText.summary(4 * mb, 10 * mb, mb.toDouble(), "fa"))
    }

    @Test fun progressIsAnnouncedOnlyEveryTenPercent() {
        val a = ProgressAnnouncer(10)
        val said = (0..100).mapNotNull { a.next(it) }
        assertEquals(listOf(10, 20, 30, 40, 50, 60, 70, 80, 90), said)
        assertNull(a.next(95)); assertNull(a.next(55))
    }

    // ---------- integration: fake GitHub over local HTTP ----------
    private lateinit var server: MiniHttpServer
    private val apkBytes by lazy { javaClass.getResourceAsStream("/apks/test-a-102.apk")!!.readBytes() }
    private val big = ByteArray(3 * 1024 * 1024) { (it * 31 % 251).toByte() }
    private val dropOnce = AtomicBoolean(false)
    private val requests = AtomicInteger()
    private val rangeRequests = AtomicInteger()
    private var slowMs = 0L

    @Before fun startServer() {
        Net.allowLocalHttpForTests = true
        server = MiniHttpServer { ex ->
            requests.incrementAndGet()
            val path = ex.path
            val base = "http://127.0.0.1:${server.port}"
            when {
                path == "/repos/team/app/releases/latest" -> ex.send(200, """{"tag_name":"v0.1.2","name":"0.1.2","html_url":"https://github.com/team/app/releases/tag/v0.1.2",
                    "body":"- خواندن برچسب‌ها درست شد.","assets":[
                    {"name":"HamdelLabels-0.1.2.apk","size":${apkBytes.size},"browser_download_url":"$base/dl/redirect"},
                    {"name":"HamdelLabels-0.1.2.apk.sha256","size":90,"browser_download_url":"$base/dl/sha"}]}""".toByteArray())
                path == "/repos/team/none/releases/latest" -> ex.send(404, "{}".toByteArray())
                // 0.1.2+ releases: fixed "latest" names only (the versioned ones are tested above)
                path == "/repos/team/fixed/releases/latest" -> ex.send(200, """{"tag_name":"v0.1.3","body":"## x","assets":[
                    {"name":"hamdelLabels.nvda-addon","size":10,"browser_download_url":"$base/dl/x"},
                    {"name":"HamdelLabels.apk","size":${apkBytes.size},"browser_download_url":"$base/dl/apk"},
                    {"name":"HamdelLabels.apk.sha256","size":90,"browser_download_url":"$base/dl/sha"}]}""".toByteArray())
                path == "/repos/team/app/releases/tags/v0.1.2" -> ex.send(200, """{"tag_name":"v0.1.2","body":"## تازه‌ها\n\n- یک"}""".toByteArray())
                path == "/repos/team/app/releases/tags/v9.9.9" -> ex.send(404, "{}".toByteArray())
                path == "/dl/redirect" -> ex.send(302, ByteArray(0), mapOf("Location" to "/dl/apk"))
                path == "/dl/apk" -> ex.send(200, apkBytes)
                path == "/dl/sha" -> ex.send(200, "${Checksums.sha256(apkBytes)}  HamdelLabels-0.1.2.apk\n".toByteArray())
                path == "/dl/big" -> {
                    val range = ex.headers["range"]
                    val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    if (range != null) rangeRequests.incrementAndGet()
                    val h = mutableMapOf("Content-Length" to (big.size - from).toString())
                    if (from > 0) h["Content-Range"] = "bytes $from-${big.size - 1}/${big.size}"
                    ex.head(if (from > 0) 206 else 200, h)
                    var i = from
                    while (i < big.size) {
                        val n = minOf(64 * 1024, big.size - i)
                        ex.out.write(big, i, n); ex.out.flush(); i += n
                        if (slowMs > 0) Thread.sleep(slowMs)
                        if (from == 0 && i >= big.size / 2 && dropOnce.compareAndSet(true, false)) return@MiniHttpServer
                    }
                }
                else -> ex.send(404, ByteArray(0))
            }
        }
    }

    @After fun stopServer() { server.close(); Net.allowLocalHttpForTests = false }

    private val base get() = "http://127.0.0.1:${server.port}"

    @Test fun checkFindsNewerReleaseAndDownloadsVerifiedApk() {
        val info = UpdateChecker(base, "team/app").check(101)!!
        assertEquals("0.1.2", info.versionName); assertEquals(102L, info.versionCode)
        assertEquals(Checksums.sha256(apkBytes), info.sha256)
        assertTrue(info.notes.contains("برچسب"))
        assertNull(UpdateChecker(base, "team/app").check(102))
        val dest = File(tmp.newFolder(), "u.apk")
        val seen = mutableListOf<Long>()
        Downloader().download(info.apkUrl, dest, info.apkSize, AtomicBoolean(false), object : Downloader.Listener {
            override fun onProgress(done: Long, total: Long, bytesPerSecond: Double) { seen += done }
        })
        assertEquals(apkBytes.size.toLong(), seen.last())
        assertNull(ApkCheck.verify(dest, info.sha256, apksigReader, ownCerts, 101))
    }

    @Test fun fixedLatestAssetNamesAreAccepted() {
        val info = UpdateChecker(base, "team/fixed").check(102)!!
        assertEquals("HamdelLabels.apk", info.apkName)
        assertEquals(103L, info.versionCode)
        assertEquals(Checksums.sha256(apkBytes), info.sha256)
    }

    @Test fun bothNamesInOneReleasePreferTheVersionedPair() {
        val json = """{"tag_name":"v0.1.2","assets":[
            {"name":"HamdelLabels.apk","size":5,"browser_download_url":"https://x/fixed"},
            {"name":"HamdelLabels.apk.sha256","size":5,"browser_download_url":"https://x/fixed.sha"},
            {"name":"HamdelLabels-0.1.2.apk","size":5,"browser_download_url":"https://x/v"},
            {"name":"HamdelLabels-0.1.2.apk.sha256","size":5,"browser_download_url":"https://x/v.sha"}]}"""
        val (i, sha) = UpdateChecker("https://x", "a/b").parse(json)
        assertEquals("HamdelLabels-0.1.2.apk", i.apkName); assertEquals("https://x/v.sha", sha)
        // An APK without its own checksum file is never used.
        val half = """{"tag_name":"v0.1.2","assets":[
            {"name":"HamdelLabels.apk","size":5,"browser_download_url":"https://x/fixed"},
            {"name":"HamdelLabels-0.1.2.apk.sha256","size":5,"browser_download_url":"https://x/v.sha"}]}"""
        try { UpdateChecker("https://x", "a/b").parse(half); fail() } catch (e: UpdateException) { assertEquals(UpdateException.Kind.BAD_RELEASE, e.kind) }
    }

    @Test fun releaseNotesOfTheInstalledVersionComeFromItsTag() {
        assertEquals("## تازه‌ها\n\n- یک", org.hamdel.labels.update.ReleaseNotes.fetch("0.1.2", base, "team/app"))
        assertNull(org.hamdel.labels.update.ReleaseNotes.fetch("9.9.9", base, "team/app"))
        assertNull(org.hamdel.labels.update.ReleaseNotes.fetch("0.1.2", "http://127.0.0.1:1", "team/app"))
    }

    @Test fun noReleaseYetIsReported() {
        try { UpdateChecker(base, "team/none").check(101); fail() }
        catch (e: UpdateException) { assertEquals(UpdateException.Kind.NOT_FOUND, e.kind) }
    }

    @Test fun plainHttpIsRefusedOutsideTests() {
        Net.allowLocalHttpForTests = false
        try { UpdateChecker(base, "team/app").check(101); fail() }
        catch (e: UpdateException) { assertEquals(UpdateException.Kind.INSECURE, e.kind) }
    }

    @Test fun progressIsReportedAndCancelDeletesPartialFile() {
        slowMs = 20
        val dest = File(tmp.newFolder(), "big.apk")
        val cancel = AtomicBoolean(false)
        val progress = mutableListOf<Long>()
        val d = Downloader(clock = System::currentTimeMillis)
        try {
            d.download("$base/dl/big", dest, big.size.toLong(), cancel, object : Downloader.Listener {
                override fun onProgress(done: Long, total: Long, bytesPerSecond: Double) {
                    progress += done
                    assertEquals(big.size.toLong(), total)
                    if (done > big.size / 4) cancel.set(true)
                }
            })
            fail("should be cancelled")
        } catch (_: Downloader.Cancelled) { }
        assertTrue(progress.size >= 2)
        assertFalse(dest.exists()); assertFalse(d.partFile(dest).exists())
    }

    @Test fun networkDropResumesWithRange() {
        dropOnce.set(true)
        val dest = File(tmp.newFolder(), "big.apk")
        val retries = AtomicInteger()
        Downloader(retryDelayMs = 10).download("$base/dl/big", dest, big.size.toLong(), AtomicBoolean(false), object : Downloader.Listener {
            override fun onProgress(done: Long, total: Long, bytesPerSecond: Double) {}
            override fun onRetry(attempt: Int, error: Exception) { retries.incrementAndGet() }
        })
        assertEquals(1, retries.get())
        assertEquals(1, rangeRequests.get())
        assertEquals(Checksums.sha256(big), Checksums.sha256(dest))
    }
}
