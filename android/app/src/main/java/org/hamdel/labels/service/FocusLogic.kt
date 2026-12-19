package org.hamdel.labels.service

import org.hamdel.labels.core.Matcher
import org.hamdel.labels.core.NodeDescriptor
import org.hamdel.labels.core.Pack

/**
 * The decisions the service makes on every focus change, kept free of Android so they can be tested:
 *  - which control "Label this" will name (the last one the user was on in a normal app window,
 *    never the accessibility button, the system UI, the keyboard, a screen reader or this app),
 *  - whether a saved label should be spoken now (not twice for the same control within [repeatWindowMs]).
 */
class FocusLogic(
    private val ownPackage: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val repeatWindowMs: Long = 1000L,
) {
    data class Result(
        /** Text to speak, or null. */
        val speak: String?,
        /** True when focus moved to a different control (stop anything still being spoken). */
        val focusChanged: Boolean,
        /** A package that drew a system/accessibility window; remember it and never label it. */
        val systemWindowPackage: String? = null,
    )

    /** The control "Label this" names. Set only from real app windows, before any trigger is pressed. */
    @Volatile var lastTarget: NodeDescriptor? = null
        private set

    private var lastFocusKey: String? = null
    private var lastSpokenKey: String? = null
    private var lastSpokenAt = 0L

    /** True when a control in this window/package may be labeled and may have labels spoken. */
    fun isTarget(pkg: String, windowType: Int?, imePackage: String?, systemPackages: Set<String>): Boolean {
        if (pkg == ownPackage || pkg in Matcher.BLOCKED_PACKAGES || pkg in systemPackages) return false
        if (imePackage != null && pkg == imePackage) return false
        return windowType == null || windowType == WINDOW_APPLICATION
    }

    /**
     * Called for each focus event. [speakAllowed] is false for keyboard-focus events while a screen
     * reader drives accessibility focus (both fire; we speak on one only).
     */
    fun onFocus(
        node: NodeDescriptor,
        windowType: Int?,
        imePackage: String?,
        systemPackages: Set<String>,
        pack: Pack,
        speakHint: Boolean,
        speakAllowed: Boolean = true,
    ): Result {
        val pkg = node.packageName
        val sysPkg = if ((windowType == WINDOW_SYSTEM || windowType == WINDOW_ACCESSIBILITY_OVERLAY) &&
            pkg != ownPackage && pkg !in Matcher.BLOCKED_PACKAGES && pkg !in systemPackages) pkg else null
        val key = focusKey(node)
        val changed = speakAllowed && key != lastFocusKey
        if (speakAllowed) lastFocusKey = key
        if (!isTarget(pkg, windowType, imePackage, systemPackages + listOfNotNull(sysPkg))) return Result(null, changed, sysPkg)
        lastTarget = node
        if (!speakAllowed) return Result(null, changed, sysPkg)
        val label = Matcher.find(pack, "android", node) ?: return Result(null, changed, sysPkg)
        val text = if (speakHint && !label.hint.isNullOrBlank()) "${label.label}. ${label.hint}" else label.label
        val spokenKey = "$pkg|${label.matchKey}|$text"
        val now = clock()
        if (spokenKey == lastSpokenKey && now - lastSpokenAt < repeatWindowMs) return Result(null, false, sysPkg)
        lastSpokenKey = spokenKey; lastSpokenAt = now
        return Result(text, changed, sysPkg)
    }

    private fun focusKey(n: NodeDescriptor) = n.key

    /** The user is on the label overlay of [node]: "Label this" must name that control. */
    fun focusedOverlayOf(node: NodeDescriptor) { lastTarget = node }

    companion object {
        // Same values as android.view.accessibility.AccessibilityWindowInfo.TYPE_*
        const val WINDOW_APPLICATION = 1
        const val WINDOW_INPUT_METHOD = 2
        const val WINDOW_SYSTEM = 3
        const val WINDOW_ACCESSIBILITY_OVERLAY = 4
    }
}
