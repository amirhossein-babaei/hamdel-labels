package org.hamdel.labels.core

/**
 * What we know about one on-screen control. Plain data so it can be tested
 * without Android (the service fills it from an AccessibilityNodeInfo).
 */
data class NodeDescriptor(
    val packageName: String,
    val resourceId: String? = null,
    val className: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val indexPath: String? = null,
    /** Text of the nearest labeled neighbour (sibling or parent), to tell look-alike controls apart. */
    val nearText: String? = null,
) {
    fun asMap(): Map<String, String> = buildMap {
        resourceId?.let { put("resourceId", it) }
        className?.let { put("className", it) }
        text?.let { put("text", it) }
        contentDescription?.let { put("contentDescription", it) }
        indexPath?.let { put("indexPath", it) }
        nearText?.let { put("nearText", it) }
    }

    /** Identity of this control on screen (same fields as focus tracking); overlays and focus use it. */
    val key: String get() = listOf(packageName, resourceId, className, indexPath, text, contentDescription).joinToString("|")

    /** True when a screen reader has nothing to say about this control. */
    val isUnlabeled: Boolean get() = text.isNullOrBlank() && contentDescription.isNullOrBlank()

    /**
     * The match to store when the user labels this control: the strongest identifiers we have.
     * A resource id is the most stable key; without one we use class + position in the window
     * (+ its own text/description if any). The nearby text is stored too, as a tie-breaker.
     */
    fun toMatch(): Map<String, String> = buildMap {
        if (!resourceId.isNullOrEmpty()) {
            put("resourceId", resourceId)
            className?.let { put("className", it) }
        } else {
            className?.let { put("className", it) }
            indexPath?.let { put("indexPath", it) }
            if (!text.isNullOrBlank()) put("text", text)
            if (!contentDescription.isNullOrBlank()) put("contentDescription", contentDescription)
        }
        if (!nearText.isNullOrBlank()) put("nearText", nearText)
    }
}

object Matcher {
    /** Fields that only help to choose between matches; on their own they identify nothing. */
    val SOFT_FIELDS = setOf("nearText")
    /** Fields that can never identify a control on their own. */
    private val WEAK_ALONE = setOf("className", "nearText", "role")

    /**
     * Apps whose controls are never labeled or matched: the system UI (navigation bar,
     * accessibility button, quick settings), the Android system itself, and screen readers.
     */
    val BLOCKED_PACKAGES = setOf(
        "com.android.systemui", "android",
        "com.google.android.marvin.talkback", "com.android.talkback",
        "com.samsung.android.accessibility.talkback", "com.samsung.accessibility",
        "org.hamdel.labels",
    )

    /** True when [rule] really identifies one control: not empty and not only class name / nearby text. */
    fun isStrong(rule: Map<String, String>): Boolean =
        rule.any { (k, v) -> k !in WEAK_ALONE && v.isNotBlank() }

    /**
     * Number of fields matched, or -1 when any required field differs or the rule is too weak.
     * nearText is soft: equal adds a point, different does not exclude. Web-only fields never match on Android/Windows.
     */
    fun score(rule: Map<String, String>, node: Map<String, String>): Int {
        if (!isStrong(rule)) return -1
        var n = 0
        for ((k, v) in rule) {
            if (k == "selector" || k == "xpath") return -1
            if (k in SOFT_FIELDS) { if (node[k] == v) n++; continue }
            if (node[k] != v) return -1
            n++
        }
        return n
    }

    /** Why a saved label does not fire, or null when it is fine. */
    fun reviewReason(platform: String, app: String, label: Label): String? = when {
        platform == "android" && app in BLOCKED_PACKAGES -> REVIEW_SYSTEM
        !isStrong(label.match) -> REVIEW_WEAK
        else -> null
    }

    const val REVIEW_SYSTEM = "system"
    const val REVIEW_WEAK = "weak"

    /**
     * Best label for [node] in [pack] on [platform]; most specific wins, ties go to the earlier label.
     * The package must be the same; labels that need review (system UI, too weak) never match.
     */
    fun find(pack: Pack, platform: String, node: NodeDescriptor): Label? {
        if (platform == "android" && node.packageName in BLOCKED_PACKAGES) return null
        val t = pack.target(platform, node.packageName) ?: return null
        val m = node.asMap()
        var best: Label? = null; var bestScore = 0
        for (l in t.labels) {
            if (reviewReason(platform, t.app, l) != null) continue
            val s = score(l.match, m)
            if (s > bestScore) { best = l; bestScore = s }
        }
        return best
    }
}
