package org.hamdel.labels.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import com.google.android.material.button.MaterialButton
import org.hamdel.labels.R

/** Explains exactly what the accessibility service reads, before the user turns it on. */
class DisclosureActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_disclosure)
        enableUp()
        Ui.heading(findViewById(R.id.disclosure_title))
        findViewById<MaterialButton>(R.id.btn_agree).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); finish()
        }
        findViewById<MaterialButton>(R.id.btn_later).setOnClickListener { finish() }
    }
}
