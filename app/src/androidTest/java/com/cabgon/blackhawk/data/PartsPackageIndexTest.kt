package com.cabgon.blackhawk.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Bundled assets and isolated cache only; no sign-in, Firebase, network or production files. */
@RunWith(AndroidJUnit4::class)
class PartsPackageIndexTest {
    @Test fun iadsSearchFindsManuallyVerifiedRpstlRowsAcrossQueryFormats() = withIsolatedFiles { context ->
        SikorskyPartsIndex.openFromAssets(context, PackageManager.Pkg.IADS).use { index ->
            // Independently checked on physical PDF page 2, WP 2561, figure 00-6, item 5.
            val exact = index.search("SG9PC128SME1I", 500)
            val hit = requireNotNull(exact.firstOrNull { it.assetPath == MEMORY_MANUAL && it.page == 2 })
            assertEquals("SG9PC128SME1I", hit.partNumber)
            assertEquals("7025-01-590-8759", hit.nsn)
            assertEquals("1UUM8", hit.cagec)
            assertEquals("MEMORY CARD,PERSONA", hit.description)
            assertEquals("00-6", hit.figureLabel)
            assertEquals("5", hit.item)
            assertNotNull(hit.sourceRowId)
            assertTrue(hit.manualTitle.orEmpty().contains("2561"))

            val normalized = index.search("sg9pc-128 sme1i", 500)
            assertEquals(exact.map(::identity).toSet(), normalized.map(::identity).toSet())
            assertTrue(index.search("SG9PC", 500).any { identity(it) == identity(hit) })
            assertTrue(index.search("7025-01-590-8759", 500).any { identity(it) == identity(hit) })
            assertTrue(index.search("MEMORY CARD", 500).any { identity(it) == identity(hit) })

            // The connector row continues from page 5; the complete source row is on page 6.
            val connector = index.search("D38999/26WA35PN", 500).first {
                it.assetPath == CONNECTOR_MANUAL && it.item == "17"
            }
            assertEquals(6, connector.page)
            assertEquals("5935-01-190-7604", connector.nsn)
            assertEquals("CONNECTOR,PLUG,ELECTRICAL", connector.description)
            assertTrue(exact.all { it.assetPath.startsWith("iads/manuals/") })
        }
    }

    @Test fun bothPackagesKeepSeparateOfflineIndexesAfterReopening() = withIsolatedFiles { context ->
        repeat(2) {
            SikorskyPartsIndex.openFromAssets(context).use { sikorsky ->
                SikorskyPartsIndex.openFromAssets(context, PackageManager.Pkg.IADS).use { iads ->
                    val sikorskyHits = sikorsky.search("70000-00550-055", 500)
                    assertTrue(sikorskyHits.any { it.page == 35 && it.partNumber == "70000-00550-055" })
                    assertTrue(sikorskyHits.all { it.assetPath.startsWith("sikorsky/manuals/") })
                    val iadsHits = iads.search("MS21044N3", 500)
                    assertTrue(iadsHits.any {
                        it.assetPath == CONNECTOR_MANUAL && it.page == 5 && it.nsn == "5310-00-877-5797"
                    })
                    assertTrue(iadsHits.all { it.assetPath.startsWith("iads/manuals/") })
                    assertTrue(iads.search("70000", 500).all { it.assetPath.startsWith("iads/manuals/") })
                    assertTrue(sikorsky.search("MS21044N3", 500).all { it.assetPath.startsWith("sikorsky/manuals/") })
                }
            }
        }
        assertTrue(File(context.filesDir, "sikorsky_parts_index.db").length() > 0L)
        assertTrue(File(context.filesDir, "iads_parts_index.db").length() > 0L)
    }

    @Test fun paginationPreservesDifferentApplicabilityOrQuantity() = withIsolatedFiles { context ->
        SikorskyPartsIndex.openFromAssets(context, PackageManager.Pkg.IADS).use { index ->
            // Hand-checked adjacent PDF pages contain separate applicability/quantity variants.
            listOf(
                Triple("NAS1738B5-5", "iads/manuals/R00028-1-1520-237.pdf", setOf(6, 7)),
                Triple("38950-00912-102", "iads/manuals/R00123-1-1520-237.pdf", setOf(4, 5)),
                Triple("MS20470AD3-4", "iads/manuals/R00037-1-1520-237.pdf", setOf(8, 9)),
                Triple("11978", "iads/manuals/R00486-1-1520-237.pdf", setOf(7, 8))
            ).forEach { (partNumber, manual, pages) ->
                val actual = index.search(partNumber, 500).filter { it.assetPath == manual }.map { it.page }.toSet()
                assertTrue("Both source pages must remain searchable: $partNumber ($actual)", actual.containsAll(pages))
            }
        }
    }

    @Test fun damagedRetainedIadsIndexIsRecoveredFromTheBundledAsset() = withIsolatedFiles { context ->
        SikorskyPartsIndex.openFromAssets(context, PackageManager.Pkg.IADS).close()
        File(context.filesDir, "iads_parts_index.db").writeText("interrupted or damaged SQLite content")

        SikorskyPartsIndex.openFromAssets(context, PackageManager.Pkg.IADS).use { index ->
            assertTrue(index.search("SG9PC128SME1I").any { it.assetPath == MEMORY_MANUAL && it.page == 2 })
        }
    }

    @Test fun iadsRowsRequireTheirOwnManualAndAnInRangePhysicalPage() = withIsolatedFiles { context ->
        val file = File(context.filesDir, "invalid-parts.db")
        val database = SQLiteDatabase.openOrCreateDatabase(file, null)
        database.execSQL("CREATE TABLE parts(id INTEGER PRIMARY KEY, manual TEXT, page INTEGER, fig INTEGER, cagec TEXT, pn_raw TEXT, pn_norm TEXT, nsn TEXT, desc TEXT, item TEXT, wp TEXT, fig_label TEXT)")
        database.execSQL("CREATE TABLE manuals(manual TEXT PRIMARY KEY, wp TEXT, title TEXT, pages INTEGER)")
        val invalidPaths = listOf("sikorsky/manuals/other.pdf", "iads/manuals/../outside.pdf", "iads/manuals/missing.pdf")
        (invalidPaths + "iads/manuals/valid.pdf").forEachIndexed { index, path ->
            if (!path.endsWith("missing.pdf")) {
                database.execSQL("INSERT INTO manuals VALUES (?, '0001', 'Fixture manual', 2)", arrayOf(path))
            }
            database.execSQL(
                "INSERT INTO parts(id,manual,page,pn_raw,pn_norm) VALUES (?,?,?,?,?)",
                arrayOf<Any>(index + 1, path, if (path.endsWith("valid.pdf")) 3 else 1, "ABC123", "ABC123")
            )
        }
        database.execSQL("INSERT INTO parts(id,manual,page,pn_raw,pn_norm) VALUES (5,'iads/manuals/valid.pdf',2,'ABC123','ABC123')")
        SikorskyPartsIndex(database, PackageManager.Pkg.IADS).use { index ->
            val hits = index.search("ABC123")
            assertEquals(1, hits.size)
            assertEquals("iads/manuals/valid.pdf", hits.single().assetPath)
            assertEquals(2, hits.single().page)
            assertEquals(5L, hits.single().sourceRowId)
        }
    }

    private fun identity(hit: SikorskyPartHit) = "${hit.assetPath}:${hit.sourceRowId}"

    private fun withIsolatedFiles(test: (Context) -> Unit) {
        val target = ApplicationProvider.getApplicationContext<Context>()
        val fixtureId = UUID.randomUUID().toString()
        val directory = File(target.cacheDir, "parts-packages-$fixtureId").apply { mkdirs() }
        val preferences = mutableSetOf<String>()
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val fixtureName = "$name-qa-$fixtureId"
                preferences += fixtureName
                return target.getSharedPreferences(fixtureName, mode)
            }
        }
        try {
            test(context)
        } finally {
            preferences.forEach { target.deleteSharedPreferences(it) }
            directory.deleteRecursively()
        }
    }

    private companion object {
        const val MEMORY_MANUAL = "iads/manuals/R00006-1-1520-237.pdf"
        const val CONNECTOR_MANUAL = "iads/manuals/R00008-1-1520-237.pdf"
    }
}
