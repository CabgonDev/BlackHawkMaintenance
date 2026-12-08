package com.cabgon.blackhawk.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Local fixtures only: no Firebase, authentication, downloads, or production files. */
@RunWith(AndroidJUnit4::class)
class IadsCatalogIntegrationTest {
    @Test fun legacyInstalledChaptersCannotHideBundledWorkPackages() = withIsolatedFiles { context ->
        val old = ManualCatalogStore.parseManifest(
            """{"version":1,"manuals":[{"path":"iads/manuals/Capitulo 1.pdf"}]}""".toByteArray(),
            PackageManager.Pkg.IADS
        )
        ManualCatalogStore.saveCatalog(context, PackageManager.Pkg.IADS, old)

        val manuals = ManualCatalogStore.resolveManuals(context, PackageManager.Pkg.IADS)

        assertEquals(4610, manuals.size)
        assertFalse(manuals.any { it.remotePath.endsWith("Capitulo 1.pdf") })
        assertTrue(manuals.all { it.bytes != null && it.bytes > 0L && it.sha256?.matches(Regex("[0-9a-f]{64}")) == true })
        assertEquals(manuals.size, manuals.map { it.remotePath }.toSet().size)
    }

    @Test fun viewerResolvesBundledIdAndCachePathFromStoragePath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manual = requireNotNull(ManualCatalogStore.resolveManual(
            context, PackageManager.Pkg.IADS, "iads/manuals/G00001-1-1520-237.pdf"
        ))
        assertEquals("3bfe2e189ba87da18d5f9cec", manual.id)
        assertEquals("iads/manuals/G00001-1-1520-237.pdf", manual.localRelativePath)
        assertNotNull(manual.bytes)
        assertNotNull(manual.sha256)
    }

    @Test fun startupDownloadsTheSameCompleteCatalogUsedByOfflineChecks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolved = ManualCatalogStore.resolveManuals(context, PackageManager.Pkg.IADS)

        assertEquals(4610, resolved.size)
        assertEquals(resolved, ManualUpdateManager.manualsForUpdate(context, PackageManager.Pkg.IADS, null))
    }

    @Test fun workpackageTitleDatabaseIsUnavailableUntilACompatibleIndexIsInstalled() = withIsolatedFiles { context ->
        val path = PackageManager.indexAssetPath(PackageManager.Pkg.IADS)
        val file = File(context.filesDir, path.substringAfterLast('/'))
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE VIRTUAL TABLE workpackages_fts USING fts5(title, wp_number)")
            db.execSQL("INSERT INTO workpackages_fts VALUES ('Rotor inspection', '0001')")
        }
        assertNull(RAGIndex.openFromFilesOrNull(context, path))

        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE VIRTUAL TABLE pages_fts USING fts5(text, page UNINDEXED, manual UNINDEXED)")
            db.execSQL("INSERT INTO pages_fts VALUES ('Rotor inspection procedure', 2, 'iads/manuals/G00001.pdf')")
        }
        requireNotNull(RAGIndex.openFromFilesOrNull(context, path)).use { index ->
            val result = index.searchEnglish("rotor inspection").single()
            assertEquals("iads/manuals/G00001.pdf", result.manual)
            assertEquals(2, result.page)
        }
    }

    private fun withIsolatedFiles(test: (Context) -> Unit) {
        val target = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(target.cacheDir, "iads-catalog-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = directory
        }
        try {
            test(context)
        } finally {
            directory.deleteRecursively()
        }
    }
}
