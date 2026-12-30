package org.hamdel.labels.core

/** How to resolve a label that exists in both packs with different text. */
enum class Resolution { KEEP_MINE, TAKE_THEIRS, KEEP_BOTH }

data class Conflict(
    val platform: String,
    val app: String,
    val mine: Label,
    val theirs: Label,
) {
    val id: String get() = "$platform|${normApp(platform, app)}|${mine.matchKey}"
}

data class MergeResult(
    val pack: Pack,
    val added: Int,
    val replaced: Int,
    val kept: Int,
    val both: Int,
    val duplicates: Int,
    /** Game mode: labels on screen positions added / skipped because mine differ / exact duplicates. */
    val regionsAdded: Int = 0,
    val regionsKept: Int = 0,
    val regionsDuplicate: Int = 0,
)

object Merger {
    /** List the conflicts that importing [theirs] into [mine] would create. */
    fun conflicts(mine: Pack, theirs: Pack): List<Conflict> {
        val out = mutableListOf<Conflict>()
        for (tt in theirs.targets) {
            val t = mine.target(tt.platform, tt.app) ?: continue
            for (tl in tt.labels) {
                val ex = t.labels.firstOrNull { it.matchKey == tl.matchKey } ?: continue
                if (!sameContent(ex, tl)) out += Conflict(tt.platform, tt.app, ex, tl)
            }
        }
        return out
    }

    private fun sameContent(a: Label, b: Label) =
        a.label == b.label && (a.hint ?: "") == (b.hint ?: "") && (a.role ?: "") == (b.role ?: "")

    /**
     * Merge [theirs] into [mine]. [choose] decides each conflict; defaults to keeping mine.
     */
    fun merge(mine: Pack, theirs: Pack, choose: (Conflict) -> Resolution = { Resolution.KEEP_MINE }): MergeResult {
        var added = 0; var replaced = 0; var kept = 0; var both = 0; var dups = 0
        var rAdded = 0; var rKept = 0; var rDups = 0
        val targets = mine.targets.map { it.copy(labels = it.labels.toMutableList()) }.toMutableList()
        for (tt in theirs.targets) {
            var idx = targets.indexOfFirst { it.platform == tt.platform && normApp(it.platform, it.app) == normApp(tt.platform, tt.app) }
            if (idx < 0) { targets += Target(tt.platform, tt.app, tt.appVersion, mutableListOf()); idx = targets.size - 1 }
            tt.game?.let { g ->
                val (merged, a, kd) = GameSection.merge(targets[idx].game, g)
                targets[idx] = targets[idx].copy(game = merged.takeUnless { it.isEmpty })
                rAdded += a; rKept += kd.first; rDups += kd.second
            }
            val labels = targets[idx].labels as MutableList<Label>
            for (tl in tt.labels) {
                val ei = labels.indexOfFirst { it.matchKey == tl.matchKey }
                if (ei < 0) { labels += tl; added++; continue }
                val ex = labels[ei]
                if (sameContent(ex, tl)) { dups++; continue }
                when (choose(Conflict(tt.platform, tt.app, ex, tl))) {
                    Resolution.TAKE_THEIRS -> { labels[ei] = tl; replaced++ }
                    Resolution.KEEP_BOTH -> { labels += tl; both++ }
                    Resolution.KEEP_MINE -> kept++
                }
            }
        }
        val pack = Pack(mine.info.copy(updated = nowIso()), targets.map { it.copy(labels = it.labels.toList()) })
        return MergeResult(pack, added, replaced, kept, both, dups, rAdded, rKept, rDups)
    }
}
