package org.hamdel.labels

import org.hamdel.labels.core.Label
import org.hamdel.labels.core.LabelStore
import org.hamdel.labels.core.StorageMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Upgrade safety: labels survive restarts, broken files and storage versions. */
class StoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(dir: File) = LabelStore(File(dir, LabelStore.FILE_NAME), File(dir, LabelStore.VERSION_FILE))

    @Test fun labelsSurviveReopen() {
        val dir = tmp.newFolder()
        store(dir).update { it.upsert("android", "com.x", Label(mapOf("resourceId" to "a"), "پخش")) }
        assertEquals("پخش", store(dir).pack.targets[0].labels[0].label)
        assertEquals(StorageMigrations.CURRENT.toString(), File(dir, LabelStore.VERSION_FILE).readText())
    }

    @Test fun brokenFileIsKeptAndLastGoodCopyRestored() {
        val dir = tmp.newFolder()
        val s = store(dir)
        s.update { it.upsert("android", "com.x", Label(mapOf("resourceId" to "a"), "یک")) }
        s.update { it.upsert("android", "com.x", Label(mapOf("resourceId" to "b"), "دو")) }
        File(dir, LabelStore.FILE_NAME).writeText("{half written")
        val reopened = store(dir)
        assertEquals(1, reopened.pack.labelCount)           // restored from .bak (state before last write)
        assertTrue(dir.listFiles()!!.any { it.name.startsWith(LabelStore.FILE_NAME + ".broken-") && it.readText() == "{half written" })
    }

    @Test fun migrationsAreNoOpAtCurrentAndKeepNewer() {
        val text = """{"format":"hamdel-labels","version":1,"pack":{"name":"a"},"targets":[]}"""
        assertEquals(text, StorageMigrations.migrate(text, StorageMigrations.CURRENT))
        assertEquals(text, StorageMigrations.migrate(text, StorageMigrations.CURRENT + 5))
    }

    @Test fun versionCodeScheme() {
        // major*10000 + minor*100 + patch, as in app/build.gradle.kts
        val parts = BuildConfig.VERSION_NAME.split(".").map { it.toInt() }
        assertEquals(parts[0] * 10000 + parts[1] * 100 + parts[2], BuildConfig.VERSION_CODE)
    }
}
