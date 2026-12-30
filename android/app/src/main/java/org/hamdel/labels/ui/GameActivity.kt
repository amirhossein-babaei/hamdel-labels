package org.hamdel.labels.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.hamdel.labels.R
import org.hamdel.labels.core.Drag
import org.hamdel.labels.core.GameScreen
import org.hamdel.labels.core.GameSection
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.Prefs
import org.hamdel.labels.core.RegionLabel
import org.hamdel.labels.service.GameController
import org.hamdel.labels.service.LabelService

/**
 * Game mode dialogs (حالت بازی).
 *  - Menu (from "Label this" in a game): label a place on the screen (placement grid), edit the label you were on,
 *    read the screen, and "Game mode for this app".
 *  - Naming a place (after a grid cell was chosen, or to edit a saved one): name, hint, only on this screen or on
 *    every screen, the screen's name, and swipe actions for joysticks and sliders.
 */
class GameActivity : BaseActivity() {
    private lateinit var pkg: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        if (intent.getStringExtra(EXTRA_MODE) == MODE_NAME) showName() else showMenu()
    }

    private fun game(): GameSection? = LabelStore.get(this).pack.target("android", pkg)?.game

    // ---------- menu ----------

    private fun showMenu() {
        setContentView(R.layout.activity_game_menu)
        setFinishOnTouchOutside(true)
        val prefs = Prefs(this)
        val title = findViewById<TextView>(R.id.game_title)
        Ui.heading(title)
        val appName = Ui.appLabel(this, pkg)
        val hash = intent.getStringExtra(EXTRA_HASH)
        val screenId = intent.getStringExtra(EXTRA_SCREEN)
        val screenName = game()?.screen(screenId)?.let { it.name ?: getString(R.string.game_screen_unnamed) }
        val info = when {
            Build.VERSION.SDK_INT < 30 -> getString(R.string.game_menu_info_old, appName)
            screenName != null -> getString(R.string.game_menu_info_known, appName, screenName)
            hash != null -> getString(R.string.game_menu_info_unknown, appName)
            else -> getString(R.string.game_menu_info_old, appName)
        }
        findViewById<TextView>(R.id.game_info).text = info
        title.postDelayed({ title.announceForAccessibility(info) }, 300)

        findViewById<MaterialButton>(R.id.btn_place).setOnClickListener {
            val req = GameController.GridRequest(pkg, hash, intent.getStringExtra(EXTRA_ORIENTATION) ?: "portrait", screenId)
            finish()
            // Wait until this dialog is gone, so the grid lies over the game.
            LabelService.instance?.let { s -> android.os.Handler(mainLooper).postDelayed({ s.game.startGrid(req) }, GRID_DELAY_MS) }
        }
        val focused = intent.getStringExtra(EXTRA_REGION)?.let { id -> game()?.regions?.firstOrNull { it.id == id } }
        findViewById<MaterialButton>(R.id.btn_edit_focused).apply {
            visibility = if (focused != null) View.VISIBLE else View.GONE
            if (focused != null) {
                text = getString(R.string.game_edit_focused, focused.label)
                setOnClickListener {
                    startActivity(nameIntent(this@GameActivity, pkg, doubleArrayOf(focused.x, focused.y, focused.w, focused.h),
                        focused.orientation ?: intent.getStringExtra(EXTRA_ORIENTATION) ?: "portrait", hash, focused.screen, focused.id))
                    finish()
                }
            }
        }
        findViewById<MaterialButton>(R.id.btn_read).setOnClickListener {
            finish()
            LabelService.instance?.let { s -> android.os.Handler(mainLooper).postDelayed({ s.game.readScreen() }, GRID_DELAY_MS) }
        }
        findViewById<MaterialSwitch>(R.id.sw_game_app).apply {
            isChecked = pkg in prefs.gameApps
            text = getString(R.string.game_mode_for_app_named, appName)
            setOnCheckedChangeListener { _, on ->
                prefs.gameApps = if (on) prefs.gameApps + pkg else prefs.gameApps - pkg
                LabelService.instance?.scheduleScan(0)
            }
        }
        findViewById<MaterialButton>(R.id.btn_close).setOnClickListener { finish() }
    }

    // ---------- naming a place ----------

    private fun showName() {
        setContentView(R.layout.activity_region_dialog)
        setFinishOnTouchOutside(false)
        val title = findViewById<TextView>(R.id.region_title)
        Ui.heading(title)
        val f = intent.getDoubleArrayExtra(EXTRA_BOX)?.takeIf { it.size == 4 } ?: run { finish(); return }
        val orientation = intent.getStringExtra(EXTRA_ORIENTATION)
        val hash = intent.getStringExtra(EXTRA_HASH)
        val screenId = intent.getStringExtra(EXTRA_SCREEN)
        val g = game()
        val existing = intent.getStringExtra(EXTRA_REGION)?.let { id -> g?.regions?.firstOrNull { it.id == id } }
        val screen = g?.screen(existing?.screen ?: screenId)

        val appName = Ui.appLabel(this, pkg)
        val where = getString(R.string.region_where, percent(f[0] + f[2] / 2), percent(f[1] + f[3] / 2), appName)
        findViewById<TextView>(R.id.region_info).text = where
        // Said once, as the window's title when it opens (an extra announcement made TalkBack read it twice).
        setTitle(getString(R.string.region_title) + ". " + where)

        val labelField = findViewById<TextInputEditText>(R.id.input_region_label)
        val hintField = findViewById<TextInputEditText>(R.id.input_region_hint)
        val labelLayout = findViewById<TextInputLayout>(R.id.layout_region_label)
        val thisScreen = findViewById<CheckBox>(R.id.cb_this_screen)
        val screenNameLayout = findViewById<TextInputLayout>(R.id.layout_screen_name)
        val screenName = findViewById<TextInputEditText>(R.id.input_screen_name)
        val joystick = findViewById<CheckBox>(R.id.cb_joystick)
        val hold = findViewById<RadioGroup>(R.id.hold_group)

        // A place can belong to one screen only when the screen can be recognised (Android 11+, a fingerprint taken).
        val canTie = screen != null || hash != null
        thisScreen.isEnabled = canTie
        thisScreen.isChecked = canTie && (existing == null || existing.screen != null)
        if (!canTie) thisScreen.text = getString(R.string.region_every_screen_only)
        screenName.setText(screen?.name)
        fun syncScreenName() { screenNameLayout.visibility = if (thisScreen.isChecked) View.VISIBLE else View.GONE }
        syncScreenName()
        thisScreen.setOnCheckedChangeListener { _, _ -> syncScreenName() }

        existing?.let { labelField.setText(it.label); hintField.setText(it.hint) }
        val drag = existing?.drag
        joystick.isChecked = drag != null
        hold.check(when (drag?.durationMs ?: HOLD_MEDIUM) { in 0..HOLD_SHORT -> R.id.hold_short; in (HOLD_MEDIUM + 1)..Int.MAX_VALUE -> R.id.hold_long; else -> R.id.hold_medium })
        fun syncHold() { hold.visibility = if (joystick.isChecked) View.VISIBLE else View.GONE }
        syncHold()
        joystick.setOnCheckedChangeListener { _, _ -> syncHold() }

        findViewById<MaterialButton>(R.id.btn_region_cancel).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_region_delete).apply {
            visibility = if (existing != null) View.VISIBLE else View.GONE
            setOnClickListener {
                val e = existing ?: return@setOnClickListener
                LabelStore.get(this@GameActivity).update { p -> p.withGame("android", pkg, (p.target("android", pkg)?.game ?: GameSection()).removeRegion(e.id)) }
                Toast.makeText(this@GameActivity, getString(R.string.deleted_label, e.label), Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        findViewById<MaterialButton>(R.id.btn_region_save).setOnClickListener {
            val text = labelField.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                labelLayout.error = getString(R.string.error_empty_label)
                labelField.announceForAccessibility(getString(R.string.error_empty_label))
                labelField.requestFocus()
                return@setOnClickListener
            }
            val hint = hintField.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val sName = screenName.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val ms = when (hold.checkedRadioButtonId) { R.id.hold_short -> HOLD_SHORT; R.id.hold_long -> HOLD_LONG; else -> HOLD_MEDIUM }
            LabelStore.get(this).update { p ->
                var sec = p.target("android", pkg)?.game ?: GameSection()
                var sid: String? = null
                if (thisScreen.isChecked) {
                    val known = sec.screen(existing?.screen ?: screenId)
                    sid = when {
                        known != null -> { sec = sec.upsertScreen(known.copy(name = sName)); known.id }
                        hash != null -> sec.newScreenId().also { sec = sec.upsertScreen(GameScreen(it, hash, sName, orientation)) }
                        else -> null
                    }
                }
                val r = RegionLabel(
                    id = existing?.id ?: sec.newRegionId(), x = f[0], y = f[1], w = f[2], h = f[3], label = text,
                    screen = sid, orientation = if (existing != null) existing.orientation else orientation, hint = hint, role = existing?.role ?: "button",
                    drag = if (joystick.isChecked) Drag(Drag.DIRECTIONS, ms) else null,
                )
                // Same id = replaced in place; a screen no label uses any more is dropped.
                p.withGame("android", pkg, sec.upsertRegion(r).pruneScreens())
            }
            Toast.makeText(this, getString(R.string.saved_label, text), Toast.LENGTH_SHORT).show()
            if (Prefs(this).vibrate) Ui.vibrate(this)
            finish()
        }
        labelField.requestFocus()
    }

    private fun percent(v: Double): String {
        val n = (v * 100).toInt().coerceIn(0, 100)
        return if (resources.configuration.locales[0].language == "fa") org.hamdel.labels.core.HLabelsParser.faNum(n) else n.toString()
    }

    companion object {
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_HASH = "hash"
        private const val EXTRA_ORIENTATION = "orientation"
        private const val EXTRA_SCREEN = "screen"
        private const val EXTRA_REGION = "region"
        private const val EXTRA_BOX = "box"
        private const val MODE_MENU = "menu"
        private const val MODE_NAME = "name"
        private const val GRID_DELAY_MS = 600L
        const val HOLD_SHORT = 300
        const val HOLD_MEDIUM = 800
        const val HOLD_LONG = 2000

        fun menuIntent(context: Context, pkg: String, hashHex: String?, orientation: String, screenId: String?, focusedRegionId: String?): Intent =
            Intent(context, GameActivity::class.java).putExtra(EXTRA_MODE, MODE_MENU).putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_HASH, hashHex).putExtra(EXTRA_ORIENTATION, orientation).putExtra(EXTRA_SCREEN, screenId)
                .putExtra(EXTRA_REGION, focusedRegionId)
                .addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

        /** [box] = x, y, w, h as fractions of the screen. [regionId] set = edit that saved label. */
        fun nameIntent(context: Context, pkg: String, box: DoubleArray, orientation: String, hashHex: String?, screenId: String?, regionId: String?): Intent =
            Intent(context, GameActivity::class.java).putExtra(EXTRA_MODE, MODE_NAME).putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_BOX, box).putExtra(EXTRA_ORIENTATION, orientation).putExtra(EXTRA_HASH, hashHex)
                .putExtra(EXTRA_SCREEN, screenId).putExtra(EXTRA_REGION, regionId)
                .addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
