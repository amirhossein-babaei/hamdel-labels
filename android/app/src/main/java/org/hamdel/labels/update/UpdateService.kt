package org.hamdel.labels.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.hamdel.labels.R
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.ui.Ui
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Downloads an update in the foreground (with a progress notification), then verifies it. */
class UpdateService : Service() {
    private val cancel = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null
    private var lastNotify = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) { cancel.set(true); if (worker == null) stopSelf(); return START_NOT_STICKY }
        val info = UpdateState.info ?: run { stopSelf(); return START_NOT_STICKY }
        startInForeground(notification(getString(R.string.upd_starting), 0, 0))
        if (worker?.isAlive == true) return START_NOT_STICKY
        cancel.set(false)
        worker = Thread({ run(info) }, "hamdel-update").also { it.start() }
        return START_NOT_STICKY
    }

    private fun lang() = Prefs(this).language
    private fun ctx(): Context = Ui.localizedContext(this, lang())

    private fun run(info: UpdateInfo) {
        val dir = updatesDir(this)
        val dest = File(dir, "HamdelLabels-${info.versionName}.apk")
        try {
            UpdateState.set(UpdateState.State.Downloading(0, info.apkSize, 0.0))
            Downloader().download(info.apkUrl, dest, info.apkSize, cancel, object : Downloader.Listener {
                override fun onProgress(done: Long, total: Long, bytesPerSecond: Double) {
                    UpdateState.set(UpdateState.State.Downloading(done, total, bytesPerSecond))
                    val now = System.currentTimeMillis()
                    if (now - lastNotify > 1000 || done == total) {
                        lastNotify = now
                        notifyProgress(ProgressText.summary(done, total, bytesPerSecond, lang()), done, total)
                    }
                }
                override fun onRetry(attempt: Int, error: Exception) {
                    val s = UpdateState.state
                    if (s is UpdateState.State.Downloading) UpdateState.set(s.copy(retrying = true))
                    notifyProgress(ctx().getString(R.string.upd_retrying), 0, 0)
                }
            })
            UpdateState.set(UpdateState.State.Verifying)
            val problem = ApkCheck.verifyOrDelete(dest, info.sha256, PlatformArchiveReader(this),
                PlatformArchiveReader.ownCerts(this), PlatformArchiveReader.ownVersionCode(this))
            if (problem != null) {
                UpdateState.set(UpdateState.State.Failed(ctx().getString(R.string.upd_fake), retry = false))
            } else if (!Installer.canInstall(this)) {
                UpdateState.set(UpdateState.State.NeedsPermission(dest))
            } else {
                Installer.install(this, dest)
            }
        } catch (_: Downloader.Cancelled) {
            UpdateState.set(UpdateState.State.Cancelled)
        } catch (e: UpdateException) {
            val msg = if (e.kind == UpdateException.Kind.BAD_RELEASE || e.kind == UpdateException.Kind.INSECURE) R.string.upd_fake else R.string.upd_network_error
            UpdateState.set(UpdateState.State.Failed(ctx().getString(msg), retry = e.kind == UpdateException.Kind.NETWORK))
        } catch (e: Exception) {
            UpdateState.set(UpdateState.State.Failed(ctx().getString(R.string.upd_network_error), retry = true))
        } finally {
            worker = null
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startInForeground(n: android.app.Notification) {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
    }

    private fun notifyProgress(text: String, done: Long, total: Long) {
        try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(text, done, total)) }
        catch (_: SecurityException) { }
    }

    private fun notification(text: String, done: Long, total: Long): android.app.Notification {
        val c = ctx()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, c.getString(R.string.upd_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 3, Intent(this, UpdateActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancelPi = PendingIntent.getService(this, 4, Intent(this, UpdateService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val pct = ProgressText.percent(done, total)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(c.getString(R.string.upd_downloading_title, UpdateState.info?.versionName ?: ""))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(100, pct, total <= 0)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(R.drawable.ic_delete, c.getString(R.string.cancel), cancelPi)
            .build()
    }

    companion object {
        const val ACTION_CANCEL = "org.hamdel.labels.update.CANCEL"
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 11

        fun updatesDir(context: Context) = File(context.filesDir, "updates").apply { mkdirs() }

        fun start(context: Context, info: UpdateInfo) {
            UpdateState.info = info
            val i = Intent(context, UpdateService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, UpdateService::class.java).setAction(ACTION_CANCEL))
        }
    }
}
