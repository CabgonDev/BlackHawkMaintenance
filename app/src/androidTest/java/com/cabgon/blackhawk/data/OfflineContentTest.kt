package com.cabgon.blackhawk.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the production index opener and bundled SQLite asset without any network access. */
@RunWith(AndroidJUnit4::class)
class OfflineContentTest {
    @Test fun retainedPartsIndexFindsAKnownPartOfflineAfterOpeningAgain() {
        val target: Context = ApplicationProvider.getApplicationContext()
        val fixtureId = UUID.randomUUID().toString()
        val fixtureRoot = File(target.cacheDir, "offline-index-$fixtureId").apply { mkdirs() }
        val preferenceNames = mutableSetOf<String>()
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = fixtureRoot
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val fixtureName = "$name-qa-$fixtureId"
                preferenceNames += fixtureName
                return target.getSharedPreferences(fixtureName, mode)
            }
        }
        try {
            repeat(2) {
                SikorskyPartsIndex.openFromAssets(context).use { index ->
                    // Hand-checked from the retained asset's first row, not derived by the search code.
                    val hits = index.search("70000-00550-055")
                    assertEquals(1, hits.size)
                    assertEquals("70000-00550-055", hits.single().partNumber)
                    assertEquals(35, hits.single().page)
                    assertEquals("maintenance_repair_parts_and_special", hits.single().manualKey)
                    assertEquals("sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf", hits.single().assetPath)
                }
            }
            assertTrue(File(fixtureRoot, "sikorsky_parts_index.db").length() > 0L)
        } finally {
            preferenceNames.forEach { target.deleteSharedPreferences(it) }
            fixtureRoot.deleteRecursively()
        }
    }
}
