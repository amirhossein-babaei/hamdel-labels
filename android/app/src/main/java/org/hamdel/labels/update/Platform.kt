package org.hamdel.labels.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.hamdel.labels.R
import java.io.File

/** Reads a downloaded APK with the phone's own PackageManager. */
class PlatformArchiveReader(private val context: Context) : ArchiveReader {
    override fun read(file: File): ArchiveInfo? {
        val pm = context.packageManager
        val info = archive(pm, file) ?: return null
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return ArchiveInfo(info.packageName, code, certs(info))
    }

    @Suppress("DEPRECATION")
    private fun archive(pm: PackageManager, f: File): PackageInfo? {
        if (Build.VERSION.SDK_INT >= 28) {
            val i = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES)
            if (i?.signingInfo != null) return i
        }
        return pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES)
    }

    companion object {
        fun digest(sigs: Array<Signature>?): Set<String> = sigs.orEmpty().map { Checksums.sha256(it.toByteArray()) }.toSet()

        @Suppress("DEPRECATION")
        fun certs(info: PackageInfo): Set<String> {
            if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.let { si ->
                // Current signers only (not past keys), for both the archive and the installed app.
                return digest(si.apkContentsSigners)
            }
            return digest(info.signatures)
        }

        /** Certificate digests of the running app. */
        @SuppressLint("PackageManagerGetSignatures")
        @Suppress("DEPRECATION")
        fun ownCerts(context: Context): Set<String> {
            val pm = context.packageManager
            return try {
                if (Build.VERSION.SDK_INT >= 28) certs(pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES))
                else digest(pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures)
            } catch (_: Exception) { emptySet() }
        }

        @Suppress("DEPRECATION")
        fun ownVersionCode(context: Context): Long {
            val i = context.packageManager.getPackageInfo(context.packageName, 0)
            return if (Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()
        }
    }
}

/** Installs a verified APK with a PackageInstaller session (or the older install screen as a fallback). */
object Installer {
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Opens "Install unknown apps" for this app only. */
    fun permissionIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
        else Intent(Settings.ACTION_SECURITY_SETTINGS)

    fun install(context: Context, apk: File) {
        try { installWithSession(context, apk) }
        catch (e: Exception) { installWithIntent(context, apk) }
    }

    private fun installWithSession(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, id, Intent(context, InstallResultReceiver::class.java), flags)
            session.commit(pi.intentSender)
        }
        UpdateState.set(UpdateState.State.Installing)
    }

    @Suppress("DEPRECATION")
    private fun installWithIntent(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
        context.startActivity(Intent(Intent.ACTION_INSTALL_PACKAGE).setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        UpdateState.set(UpdateState.State.Installing)
    }
}

/** Result of the install session: asks the user to confirm, or reports a failure. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                               else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> UpdateState.set(UpdateState.State.Idle)
            else -> UpdateState.set(UpdateState.State.Failed(context.getString(R.string.upd_install_failed), retry = true))
        }
    }
}
