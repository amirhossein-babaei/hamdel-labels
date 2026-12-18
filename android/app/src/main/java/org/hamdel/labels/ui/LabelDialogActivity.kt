package org.hamdel.labels.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.hamdel.labels.R
import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.NodeDescriptor

/** Small dialog that asks for a name for one control. */
class LabelDialogActivity : BaseActivity() {
    private lateinit var node: NodeDescriptor

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_label_dialog)
        setFinishOnTouchOutside(false)
        val pkg = intent.getStringExtra(EXTRA_PKG)
        if (pkg == null) { finish(); return }
        node = NodeDescriptor(pkg, intent.getStringExtra(EXTRA_ID), intent.getStringExtra(EXTRA_CLASS),
            intent.getStringExtra(EXTRA_TEXT), intent.getStringExtra(EXTRA_DESC), intent.getStringExtra(EXTRA_PATH),
            intent.getStringExtra(EXTRA_NEAR))

        val title = findViewById<TextView>(R.id.dialog_title)
        Ui.heading(title)
        val appName = Ui.appLabel(this, pkg)
        // Never name the system UI, the accessibility button, a screen reader or this app.
        if (pkg in Matcher.BLOCKED_PACKAGES || pkg in org.hamdel.labels.core.Prefs(this).systemWindowPackages) {
            val msg = getString(R.string.dialog_blocked, appName)
            findViewById<TextView>(R.id.dialog_info).text = msg
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            title.announceForAccessibility(msg)
            title.postDelayed({ finish() }, 4000)
            findViewById<MaterialButton>(R.id.btn_save).isEnabled = false
            findViewById<MaterialButton>(R.id.btn_cancel).setOnClickListener { finish() }
            return
        }
        // Say and show exactly which app and which control is being named, before anything is saved.
        val target = targetText(this, node, appName)
        findViewById<TextView>(R.id.dialog_info).text = target
        setTitle(getString(R.string.dialog_info, kindName(this, node.className), appName))
        findViewById<TextView>(R.id.dialog_note).setText(
            if (node.isUnlabeled) R.string.dialog_unlabeled else R.string.dialog_has_label)
        title.postDelayed({ title.announceForAccessibility(target) }, 300)

        val labelField = findViewById<TextInputEditText>(R.id.input_label)
        val hintField = findViewById<TextInputEditText>(R.id.input_hint)
        val labelLayout = findViewById<TextInputLayout>(R.id.layout_label)
        val existing = Matcher.find(LabelStore.get(this).pack, "android", node)
        existing?.let { labelField.setText(it.label); hintField.setText(it.hint) }

        findViewById<MaterialButton>(R.id.btn_cancel).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_save).setOnClickListener {
            val text = labelField.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                labelLayout.error = getString(R.string.error_empty_label)
                labelField.announceForAccessibility(getString(R.string.error_empty_label))
                labelField.requestFocus()
                return@setOnClickListener
            }
            val hint = hintField.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val role = when {
                node.className?.contains("Button") == true -> "button"
                node.className?.contains("CheckBox") == true -> "checkbox"
                node.className?.contains("Switch") == true -> "switch"
                else -> null
            }
            val label = Label(node.toMatch(), text, hint, role)
            LabelStore.get(this).update { p ->
                val base = if (existing != null && existing.matchKey != label.matchKey) p.remove("android", pkg, existing) else p
                base.upsert("android", pkg, label)
            }
            Toast.makeText(this, getString(R.string.saved_label, text), Toast.LENGTH_SHORT).show()
            if (org.hamdel.labels.core.Prefs(this).vibrate) Ui.vibrate(this)
            finish()
        }
        labelField.requestFocus()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_ID = "rid"
        private const val EXTRA_CLASS = "cls"
        private const val EXTRA_TEXT = "txt"
        private const val EXTRA_DESC = "desc"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_NEAR = "near"

        /** "Button", "Image button", ... in the user's language; the raw class name when unknown. */
        fun kindName(context: Context, className: String?): String {
            val simple = className?.substringAfterLast('.') ?: return context.getString(R.string.control)
            return when (simple) {
                "Button", "MaterialButton", "AppCompatButton" -> context.getString(R.string.kind_button)
                "ImageButton", "AppCompatImageButton", "FloatingActionButton" -> context.getString(R.string.kind_image_button)
                "ImageView", "AppCompatImageView" -> context.getString(R.string.kind_image)
                "CheckBox", "AppCompatCheckBox", "MaterialCheckBox" -> context.getString(R.string.kind_checkbox)
                "Switch", "SwitchCompat", "MaterialSwitch" -> context.getString(R.string.kind_switch)
                "TextView", "AppCompatTextView" -> context.getString(R.string.kind_text)
                else -> simple
            }
        }

        /** Full description of the control being named: kind, app, and what identifies it. */
        fun targetText(context: Context, d: NodeDescriptor, appName: String): String {
            val parts = mutableListOf(context.getString(R.string.dialog_target, kindName(context, d.className), appName))
            d.resourceId?.let { parts += context.getString(R.string.dialog_detail_id, it.substringAfter(":id/")) }
            (d.text ?: d.contentDescription)?.let { parts += context.getString(R.string.dialog_detail_text, it) }
            d.nearText?.let { parts += context.getString(R.string.dialog_detail_near, it) }
            if (d.resourceId == null) d.indexPath?.let { parts += context.getString(R.string.dialog_detail_pos, it) }
            return parts.joinToString("\n")
        }

        fun intent(context: Context, d: NodeDescriptor): Intent = Intent(context, LabelDialogActivity::class.java)
            .putExtra(EXTRA_PKG, d.packageName).putExtra(EXTRA_ID, d.resourceId).putExtra(EXTRA_CLASS, d.className)
            .putExtra(EXTRA_TEXT, d.text).putExtra(EXTRA_DESC, d.contentDescription).putExtra(EXTRA_PATH, d.indexPath)
            .putExtra(EXTRA_NEAR, d.nearText)
            .addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
