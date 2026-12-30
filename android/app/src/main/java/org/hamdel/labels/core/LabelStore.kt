package org.hamdel.labels.core

import android.content.Context
import java.io.File

/**
 * Storage migrations for the private labels file.
 *
 * Rules (so every new version installs over the old one and keeps the user's labels):
 *  - The storage version only goes up. Each step has a migration that rewrites the
 *    old text into the new shape; nothing is ever dropped.
 *  - There is no destructive fallback: an unreadable file is renamed and kept, and
 *    the last good copy (.bak) is restored.
 */
object StorageMigrations {
    const val CURRENT = 2

    /** Migration from version (index + 1) to (index + 2). Add new steps at the end, never edit old ones. */
    private val steps: List<(String) -> String> = listOf(
        // 1 -> 2 (Game mode): targets may now carry an optional "game" section. Every version-1 file is already
        // a valid version-2 file, so the text is kept exactly as it is (nothing is rewritten or dropped).
        { text -> text },
    )

    /** Bring [text] stored with [fromVersion] up to [CURRENT]. A newer-than-known version is left untouched. */
    fun migrate(text: String, fromVersion: Int): String {
        if (fromVersion >= CURRENT) return text
        var t = text
        for (v in fromVersion until CURRENT) t = steps[v - 1](t)
        return t
    }
}

/** Keeps the user's own labels as one .hlabels file in private storage. */
class LabelStore internal constructor(private val file: File, private val versionFile: File) {
    private val listeners = mutableSetOf<() -> Unit>()
    private val backup = File(file.parentFile, file.name + ".bak")

    @Volatile
    var pack: Pack = load()
        private set

    private fun storedVersion(): Int = versionFile.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 1

    private fun read(f: File): Pack? {
        if (!f.exists()) return null
        val text = StorageMigrations.migrate(f.readText(Charsets.UTF_8), storedVersion())
        return (HLabelsParser.parse(text) as? ParseResult.Ok)?.pack
    }

    private fun load(): Pack {
        if (!file.exists()) return read(backup) ?: Pack.empty()
        read(file)?.let { return it }
        // Unreadable: keep it (never delete user data) and fall back to the last good copy.
        file.renameTo(File(file.parentFile, file.name + ".broken-" + System.currentTimeMillis()))
        return read(backup) ?: Pack.empty()
    }

    @Synchronized
    fun update(change: (Pack) -> Pack) {
        val next = change(pack)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(next.toJsonString(), Charsets.UTF_8)
        if (file.exists()) file.copyTo(backup, overwrite = true)
        if (!tmp.renameTo(file)) { file.writeText(next.toJsonString(), Charsets.UTF_8); tmp.delete() }
        versionFile.writeText(StorageMigrations.CURRENT.toString())
        pack = next
        listeners.toList().forEach { it() }
    }

    fun reload() { pack = load(); listeners.toList().forEach { it() } }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    companion object {
        const val FILE_NAME = "my-labels.hlabels"
        const val VERSION_FILE = "my-labels.storage-version"
        @Volatile private var instance: LabelStore? = null

        fun get(context: Context): LabelStore = instance ?: synchronized(this) {
            val dir = context.applicationContext.filesDir
            instance ?: LabelStore(File(dir, FILE_NAME), File(dir, VERSION_FILE)).also { instance = it }
        }

        /** For tests. */
        fun resetForTests() { instance = null }
    }
}
