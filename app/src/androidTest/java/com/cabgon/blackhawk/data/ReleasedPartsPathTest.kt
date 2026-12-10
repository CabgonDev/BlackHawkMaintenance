package com.cabgon.blackhawk.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** New SIKORSKY part manuals must not require another hardcoded basename in the APK. */
@RunWith(AndroidJUnit4::class)
class ReleasedPartsPathTest {
    @Test fun publishedLogicalPathIsSearchableAndUnsafeOrCrossPackagePathsAreIgnored() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "released-parts-${System.nanoTime()}.db")
        try {
            val db = SQLiteDatabase.openOrCreateDatabase(file, null)
            db.execSQL("CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT,page INTEGER,fig INTEGER,cagec TEXT,pn_raw TEXT,pn_norm TEXT,nsn TEXT,desc TEXT)")
            listOf(
                "sikorsky/manuals/New Repair Manual.pdf",
                "iads/manuals/R00001-1-1520-237.pdf",
                "sikorsky/manuals/../outside.pdf",
                "sikorsky/manuals/bad.txt",
            ).forEachIndexed { index, manual ->
                db.execSQL(
                    "INSERT INTO parts(id,manual,page,pn_raw,pn_norm,desc) VALUES(?,?,?,?,?,?)",
                    arrayOf<Any>(index + 1, manual, 2, "NEW-PN-7001", "NEWPN7001", "Newly published fixture component")
                )
            }
            SikorskyPartsIndex(db, PackageManager.Pkg.SIKORSKY).use { parts ->
                val hit = parts.search("NEW-PN-7001").single()
                assertEquals("sikorsky/manuals/New Repair Manual.pdf", hit.assetPath)
                assertEquals(2, hit.page)
                assertEquals("NEW-PN-7001", hit.partNumber)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun newIadsLogicalPdfCanContainDirectoriesAndSpacesWithoutDroppingItsPartRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "released-iads-parts-${System.nanoTime()}.db")
        try {
            val db = SQLiteDatabase.openOrCreateDatabase(file, null)
            db.execSQL("CREATE TABLE manuals(manual TEXT PRIMARY KEY,wp TEXT,title TEXT,pages INTEGER)")
            db.execSQL("CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT,page INTEGER,fig INTEGER,cagec TEXT,pn_raw TEXT,pn_norm TEXT,nsn TEXT,desc TEXT,item TEXT,fig_label TEXT)")
            listOf(
                "iads/manuals/revisions/New Repair Parts.pdf" to 2,
                "iads/manuals/revisions/Outside Page.pdf" to 4,
                "sikorsky/manuals/Other Package.pdf" to 2,
                "iads/manuals/../outside.pdf" to 2,
                "iads/manuals/Not PDF.txt" to 2,
            ).forEachIndexed { index, (manual, page) ->
                db.execSQL("INSERT INTO manuals VALUES(?,?,?,?)", arrayOf<Any>(manual, "2560", "New Repair Parts", 2))
                db.execSQL(
                    "INSERT INTO parts(id,manual,page,pn_raw,pn_norm) VALUES(?,?,?,?,?)",
                    arrayOf<Any>(index + 1, manual, page, "PN-NEW-2560", "PNNEW2560")
                )
            }
            SikorskyPartsIndex(db, PackageManager.Pkg.IADS).use { parts ->
                val hit = parts.search("PN-NEW-2560").single()
                assertEquals("iads/manuals/revisions/New Repair Parts.pdf", hit.assetPath)
                assertEquals(2, hit.page)
                assertEquals("WP 2560 · New Repair Parts", hit.manualTitle)
            }
        } finally { file.delete() }
    }
}
