package org.hamdel.labels.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import org.hamdel.labels.R
import org.hamdel.labels.core.HLabelsParser
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.service.LabelService

class MainActivity : BaseActivity() {
    private val storeListener = { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // Prominent disclosure: the service is explained before the user is sent to turn it on.
        findViewById<MaterialButton>(R.id.btn_enable).setOnClickListener {
            if (LabelService.isRunning) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            else startActivity(Intent(this, DisclosureActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.btn_privacy).setOnClickListener { startActivity(Intent(this, DisclosureActivity::class.java)) }
        findViewById<MaterialButton>(R.id.btn_labels).setOnClickListener { startActivity(Intent(this, LabelsActivity::class.java)) }
        findViewById<MaterialButton>(R.id.btn_import).setOnClickListener { startActivity(Intent(this, ImportActivity::class.java)) }
        findViewById<MaterialButton>(R.id.btn_export).setOnClickListener { startActivity(Intent(this, ExportActivity::class.java)) }
        findViewById<MaterialButton>(R.id.btn_settings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<MaterialButton>(R.id.btn_about).setOnClickListener { startActivity(Intent(this, AboutActivity::class.java)) }
        Ui.heading(findViewById(R.id.title))
        Ui.heading(findViewById(R.id.howto_title))
        LabelStore.get(this).addListener(storeListener)
        if (savedInstanceState == null) {
            // First start of a new version (or a fresh install): show what changed; the update check waits for the next start.
            if (WhatsNewActivity.shouldShow(this)) startActivity(WhatsNewActivity.intent(this, fromSettings = false))
            else org.hamdel.labels.update.UpdateUi.autoCheck(this)
        }
        if (savedInstanceState == null) Ui.animateIn(listOf(
            findViewById(R.id.card_status), findViewById(R.id.card_howto), findViewById(R.id.card_menu)))
    }

    override fun onDestroy() { LabelStore.get(this).removeListener(storeListener); super.onDestroy() }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val on = LabelService.isRunning
        findViewById<TextView>(R.id.status_text).setText(if (on) R.string.status_on else R.string.status_off)
        findViewById<TextView>(R.id.status_detail).setText(if (on) R.string.status_on_detail else R.string.status_off_detail)
        findViewById<ImageView>(R.id.status_icon).setImageResource(if (on) R.drawable.ic_check else R.drawable.ic_warning)
        findViewById<MaterialButton>(R.id.btn_enable).setText(if (on) R.string.open_a11y_settings else R.string.enable_service)
        findViewById<MaterialCardView>(R.id.card_status).setCardBackgroundColor(
            getColor(if (on) R.color.status_on_bg else R.color.status_off_bg))
        val n = LabelStore.get(this).pack.let { it.labelCount + it.regionCount }
        val count = if (resources.configuration.locales[0].language == "fa") HLabelsParser.faNum(n) else n.toString()
        val review = reviewCount(this, LabelStore.get(this).pack)
        val reviewText = if (review == 0) "" else " " + getString(R.string.label_count_review,
            if (resources.configuration.locales[0].language == "fa") HLabelsParser.faNum(review) else review.toString())
        findViewById<TextView>(R.id.label_count).text = getString(R.string.label_count, count) + reviewText
    }
}
