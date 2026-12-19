package org.hamdel.labels.update

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.hamdel.labels.R
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.ui.BaseActivity
import org.hamdel.labels.ui.Ui

/**
 * The update screen: percent, "X MB of Y MB", MB left and time left as text (for deaf users),
 * a spoken update every 10% (not more, so it is not noisy), cancel, retry, and install.
 */
class UpdateActivity : BaseActivity() {
    private val announcer = ProgressAnnouncer(10)
    private val listener: (UpdateState.State) -> Unit = { show(it) }
    private var lastSpoken: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)
        enableUp()
        val title = findViewById<TextView>(R.id.upd_title)
        Ui.heading(title)
        title.text = getString(R.string.upd_downloading_title, UpdateState.info?.versionName ?: "")
        findViewById<MaterialButton>(R.id.upd_cancel).setOnClickListener {
            UpdateService.cancel(this)
            findViewById<MaterialButton>(R.id.upd_cancel).isEnabled = false
            findViewById<TextView>(R.id.upd_status).setText(R.string.upd_cancelling)
            speak(getString(R.string.upd_cancelling))
        }
        findViewById<View>(R.id.upd_bar).contentDescription = getString(R.string.upd_progress_desc)
        if (savedInstanceState == null && UpdateState.state !is UpdateState.State.Failed && UpdateState.info != null)
            speak(getString(R.string.upd_started, ProgressText.digits(UpdateState.info!!.versionName, lang())))
        findViewById<MaterialButton>(R.id.upd_retry).setOnClickListener {
            UpdateState.info?.let { announcer.reset(); UpdateService.start(this, it) }
        }
        findViewById<MaterialButton>(R.id.upd_permission).setOnClickListener {
            startActivity(Installer.permissionIntent(this))
        }
        findViewById<MaterialButton>(R.id.upd_install).setOnClickListener {
            val s = UpdateState.state
            if (s is UpdateState.State.NeedsPermission) installIfAllowed(s)
        }
    }

    override fun onResume() {
        super.onResume()
        UpdateState.listen(listener)
        val s = UpdateState.state
        // Back from "Install unknown apps": continue on its own if allowed now.
        if (s is UpdateState.State.NeedsPermission && Installer.canInstall(this)) installIfAllowed(s) else show(s)
    }

    override fun onPause() { UpdateState.unlisten(listener); super.onPause() }

    private fun installIfAllowed(s: UpdateState.State.NeedsPermission) {
        if (!Installer.canInstall(this)) { show(s); return }
        // Check again right before installing (the file could have changed on disk).
        val info = UpdateState.info
        val p = if (info == null) ApkCheck.Problem.CHECKSUM else ApkCheck.verifyOrDelete(s.apk, info.sha256,
            PlatformArchiveReader(this), PlatformArchiveReader.ownCerts(this), PlatformArchiveReader.ownVersionCode(this))
        if (p != null) { UpdateState.set(UpdateState.State.Failed(getString(R.string.upd_fake), false)); return }
        Installer.install(this, s.apk)
    }

    private fun lang() = Prefs(this).language

    private fun speak(text: String) {
        if (text == lastSpoken) return
        lastSpoken = text
        findViewById<View>(R.id.upd_status).announceForAccessibility(text)
    }

    private fun show(s: UpdateState.State) {
        val status = findViewById<TextView>(R.id.upd_status)
        val bar = findViewById<LinearProgressIndicator>(R.id.upd_bar)
        val bytes = findViewById<TextView>(R.id.upd_bytes)
        val left = findViewById<TextView>(R.id.upd_left)
        val eta = findViewById<TextView>(R.id.upd_eta)
        val help = findViewById<TextView>(R.id.upd_help)
        val cancel = findViewById<MaterialButton>(R.id.upd_cancel)
        val retry = findViewById<MaterialButton>(R.id.upd_retry)
        val perm = findViewById<MaterialButton>(R.id.upd_permission)
        val install = findViewById<MaterialButton>(R.id.upd_install)
        help.visibility = View.GONE; retry.visibility = View.GONE; perm.visibility = View.GONE; install.visibility = View.GONE
        cancel.visibility = View.GONE
        bytes.text = ""; left.text = ""; eta.text = ""
        val l = lang()
        when (s) {
            is UpdateState.State.Downloading -> {
                cancel.visibility = View.VISIBLE; cancel.isEnabled = true
                val pct = ProgressText.percent(s.done, s.total)
                status.text = if (s.retrying) getString(R.string.upd_retrying) else ProgressText.percentText(s.done, s.total, l)
                bar.isIndeterminate = false
                bar.setProgressCompat(pct, false)
                ViewCompat.setStateDescription(bar, ProgressText.percentText(s.done, s.total, l))
                bytes.text = ProgressText.ofText(s.done, s.total, l)
                left.text = ProgressText.remainingText(s.done, s.total, l)
                eta.text = ProgressText.etaText(s.done, s.total, s.bytesPerSecond, l) ?: ""
                announcer.next(pct)?.let { speak(ProgressText.summary(s.done, s.total, s.bytesPerSecond, l)) }
                if (s.retrying) speak(getString(R.string.upd_retrying))
            }
            UpdateState.State.Verifying -> { status.setText(R.string.upd_verifying); speak(getString(R.string.upd_verifying)) }
            is UpdateState.State.NeedsPermission -> {
                status.setText(R.string.upd_need_permission)
                help.visibility = View.VISIBLE; help.setText(R.string.upd_permission_help)
                perm.visibility = View.VISIBLE; install.visibility = View.VISIBLE
                speak(getString(R.string.upd_need_permission))
            }
            UpdateState.State.Installing -> { status.setText(R.string.upd_installing); speak(getString(R.string.upd_installing)) }
            is UpdateState.State.Failed -> {
                status.text = s.message
                if (s.retry) retry.visibility = View.VISIBLE
                speak(s.message)
            }
            UpdateState.State.Cancelled -> { status.setText(R.string.upd_cancelled); speak(getString(R.string.upd_cancelled)); retry.visibility = View.VISIBLE }
            UpdateState.State.Idle -> status.setText(R.string.upd_idle)
        }
    }
}

/** Checks for an update and shows the "new version" dialog. */
object UpdateUi {
    /** Tests turn this on to run the automatic check with a fake checker. */
    @Volatile var allowInTests = false

    /** Automatic check on app start: at most every few hours, silent on errors. */
    fun autoCheck(activity: Activity, checker: () -> UpdateInfo? = { UpdateChecker().check(PlatformArchiveReader.ownVersionCode(activity)) },
                  async: (Runnable) -> Unit = { Thread(it).start() }) {
        val prefs = Prefs(activity)
        if (!prefs.autoUpdateCheck) return
        if (android.os.Build.FINGERPRINT == "robolectric" && !allowInTests) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheck < UpdateConfig.CHECK_INTERVAL_MS) return
        if (UpdateState.state is UpdateState.State.Downloading) return
        prefs.lastUpdateCheck = now
        async(Runnable {
            val info = try { checker() } catch (_: Exception) { null }
            // A version the user put off with "Later" is offered again after a day, or when a newer one appears.
            if (info != null && Snooze.shouldOffer(info.versionCode, prefs.snoozedVersion, prefs.snoozedAt, System.currentTimeMillis()))
                activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) showDialog(activity, info) }
        })
    }

    /** "Check for updates" button: always checks and always says the result. */
    fun checkNow(activity: Activity, anchor: View) {
        Ui.notify(anchor, activity.getString(R.string.upd_checking))
        Prefs(activity).lastUpdateCheck = System.currentTimeMillis()
        val current = PlatformArchiveReader.ownVersionCode(activity)
        Thread {
            val result: Any? = try { UpdateChecker().check(current) } catch (e: UpdateException) { e } catch (e: Exception) { e }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when (result) {
                    is UpdateInfo -> showDialog(activity, result)
                    null -> Ui.notify(anchor, activity.getString(R.string.upd_latest))
                    is UpdateException -> Ui.notify(anchor, activity.getString(
                        if (result.kind == UpdateException.Kind.NOT_FOUND) R.string.upd_none_published else R.string.upd_check_failed))
                    else -> Ui.notify(anchor, activity.getString(R.string.upd_check_failed))
                }
            }
        }.start()
    }

    fun dialogMessage(activity: Activity, info: UpdateInfo): String {
        val l = Prefs(activity).language
        val size = if (l == "fa") "${ProgressText.mb(info.apkSize, l)} مگابایت" else "${ProgressText.mb(info.apkSize, l)} MB"
        return activity.getString(R.string.upd_dialog_intro, ProgressText.digits(info.versionName, l), size)
    }

    /**
     * "New version" dialog: title, version and size, the release notes (rendered, with headings and lists),
     * then two clear buttons: "Update" and "Later". "Later" (or closing the dialog) puts this version off for a day.
     */
    fun showDialog(activity: Activity, info: UpdateInfo): AlertDialog {
        val l = Prefs(activity).language
        val v = activity.layoutInflater.inflate(R.layout.dialog_update, null)
        v.findViewById<TextView>(R.id.upd_dialog_intro).text = dialogMessage(activity, info)
        Ui.heading(v.findViewById(R.id.upd_dialog_changes))
        val notes = info.notes.ifBlank { activity.getString(R.string.upd_no_notes) }
        org.hamdel.labels.ui.MarkdownViews.render(activity, v.findViewById(R.id.upd_dialog_notes), org.hamdel.labels.ui.Markdown.forLanguage(notes, l))
        var decided = false
        val d = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.upd_dialog_title, ProgressText.digits(info.versionName, l)))
            .setView(v)
            .setPositiveButton(R.string.upd_update) { _, _ ->
                decided = true
                UpdateService.start(activity, info)
                activity.startActivity(android.content.Intent(activity, UpdateActivity::class.java))
            }
            .setNegativeButton(R.string.upd_later) { _, _ -> decided = true; snooze(activity, info) }
            .setOnCancelListener { if (!decided) { decided = true; snooze(activity, info) } }
            .create()
        d.show()
        return d
    }

    fun snooze(activity: Activity, info: UpdateInfo) {
        val p = Prefs(activity)
        p.snoozedVersion = info.versionCode
        p.snoozedAt = System.currentTimeMillis()
        Ui.notify(activity.findViewById(android.R.id.content), activity.getString(R.string.upd_snoozed))
    }
}
