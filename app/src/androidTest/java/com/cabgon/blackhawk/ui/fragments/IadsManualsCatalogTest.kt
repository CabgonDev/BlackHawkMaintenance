package com.cabgon.blackhawk.ui.fragments

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.content.releases.ContentReleaseSource
import com.cabgon.blackhawk.content.releases.ContentReleaseUpdater
import com.cabgon.blackhawk.content.releases.ReleasePointer
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.ui.widgets.ManualsTestActivity
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.util.Prefs
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** A new IADS release row is listed, searchable, and opens its logical manual route. */
@RunWith(AndroidJUnit4::class)
class IadsManualsCatalogTest {
    @Test fun releasedIadsManualAppearsFiltersAndOpensLogicalRoute() = withRelease { context, source ->
        runBlocking {
            val plan = requireNotNull(ContentReleaseUpdater.prepare(context, Pkg.IADS, source, 5101))
            ContentReleaseUpdater.install(context, plan) { _, _, _ -> }
        }
        val base = ApplicationProvider.getApplicationContext<Context>()
        val originalPackage = Prefs.getPackage(base)
        Prefs.setPackage(base, Pkg.IADS.name)
        try {
            val launch = Intent(base, ManualsTestActivity::class.java).putExtra(
                ManualsTestActivity.EXTRA_FILES_DIR, context.filesDir.absolutePath
            )
            ActivityScenario.launch<ManualsTestActivity>(launch).use { scenario ->
                await(scenario, "New release catalog should populate IADS Manuals") { activity ->
                    recycler(activity)?.adapter?.itemCount == 1
                }
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<EditText>(R.id.edtManualFilter).isShown)
                    assertEquals(1, recycler(activity)?.adapter?.itemCount)
                    activity.findViewById<EditText>(R.id.edtManualFilter).setText("WP2560")
                    assertEquals(1, recycler(activity)?.adapter?.itemCount)
                    assertEquals("1 de 1 manual", activity.findViewById<TextView>(R.id.txtManualsCount).text.toString())
                    activity.findViewById<EditText>(R.id.edtManualFilter).setText("missing")
                    assertEquals(0, recycler(activity)?.adapter?.itemCount)
                    assertEquals("0 de 1 manual", activity.findViewById<TextView>(R.id.txtManualsCount).text.toString())
                    activity.findViewById<EditText>(R.id.edtManualFilter).setText("Repair Tools")
                    assertEquals(1, recycler(activity)?.adapter?.itemCount)
                    requireNotNull(recycler(activity)).scrollToPosition(0)
                }
                await(scenario, "Filtered manual row should be laid out") { activity ->
                    recycler(activity)?.findViewHolderForAdapterPosition(0) != null
                }
                scenario.onActivity { activity ->
                    requireNotNull(recycler(activity)?.findViewHolderForAdapterPosition(0)).itemView.performClick()
                    assertEquals("iads/manuals/WP2560.pdf", activity.openedPdfIntent
                        ?.getStringExtra(PdfViewerActivity.EXTRA_ASSET_PATH))
                }
            }
        } finally {
            if (originalPackage == null) Prefs.clearPackage(base) else Prefs.setPackage(base, originalPackage)
            context.filesDir.parentFile?.deleteRecursively()
        }
    }

    private fun recycler(activity: ManualsTestActivity): RecyclerView? =
        findRecycler(activity.window.decorView)

    private fun findRecycler(view: View): RecyclerView? {
        if (view is RecyclerView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findRecycler(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun await(
        scenario: ActivityScenario<ManualsTestActivity>,
        message: String,
        condition: (ManualsTestActivity) -> Boolean
    ) {
        val deadline = SystemClock.uptimeMillis() + 15_000L
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            scenario.onActivity { ready = condition(it) }
            if (ready) return
            SystemClock.sleep(40)
        }
        fail(message)
    }

    private fun withRelease(block: (Context, FakeSource) -> Unit) {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val parent = File(base.cacheDir, "manuals-release-test-${UUID.randomUUID()}").apply { mkdirs() }
        val filesDir = File(parent, "files").apply { mkdirs() }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = filesDir }
        try { block(context, FakeSource(parent)) } finally { parent.deleteRecursively() }
    }

    private class FakeSource(private val root: File) : ContentReleaseSource {
        private val objects = linkedMapOf<String, File>()
        private lateinit var releasePointer: ReleasePointer

        init {
            val pdf = File(root, "wp2560.pdf")
            val document = PdfDocument()
            try {
                val page = document.startPage(PdfDocument.PageInfo.Builder(300, 400, 1).create())
                page.canvas.drawText("Repair Tools Manual", 20f, 32f, android.graphics.Paint())
                document.finishPage(page)
                pdf.outputStream().use(document::writeTo)
            } finally { document.close() }
            val hash = ContentOtaPolicy.sha256(pdf)
            objects["iads/manuals/objects/$hash.pdf"] = pdf
            objects["content/releases/iads/31/query.db"] = File(root, "query.db").also { file ->
                SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                    db.execSQL("CREATE VIRTUAL TABLE pages_fts USING fts5(text,page UNINDEXED,manual UNINDEXED)")
                    db.execSQL("INSERT INTO pages_fts VALUES('repair tools fixture',1,'iads/manuals/WP2560.pdf')")
                }
            }
            objects["content/releases/iads/31/parts.db"] = File(root, "parts.db").also { file ->
                SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                    db.execSQL("CREATE TABLE manuals(manual TEXT PRIMARY KEY,wp TEXT,title TEXT,pages INTEGER)")
                    db.execSQL("INSERT INTO manuals VALUES('iads/manuals/WP2560.pdf','2560','Repair Tools Manual',1)")
                    db.execSQL("CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT,page INTEGER,fig INTEGER,cagec TEXT,pn_raw TEXT,pn_norm TEXT,nsn TEXT,desc TEXT,item TEXT,fig_label TEXT)")
                    db.execSQL("INSERT INTO parts VALUES(1,'iads/manuals/WP2560.pdf',1,1,'CAGE','NEW-PN-2560','NEWPN2560','NSN','Fixture part','1','00-1')")
                    db.execSQL("CREATE VIRTUAL TABLE parts_fts USING fts5(pn_raw,pn_norm,nsn,desc,cagec,content='parts',content_rowid='id')")
                    db.execSQL("INSERT INTO parts_fts(parts_fts) VALUES('rebuild')")
                }
            }
            val catalog = File(root, "catalog.json").apply {
                writeText("""{"version":31,"package":"IADS","manuals":[{"remotePath":"iads/manuals/WP2560.pdf",
                    "title":"Repair Tools Manual","localRelativePath":"iads/objects/$hash.pdf","storagePath":"iads/manuals/objects/$hash.pdf",
                    "bytes":${pdf.length()},"sha256":"$hash","pages":1}]}""")
            }
            objects["content/releases/iads/31/catalog.json"] = catalog
            val manifest = File(root, "release.json").apply {
                fun artifact(name: String): String {
                    val path = "content/releases/iads/31/$name"; val file = objects.getValue(path)
                    return """{"storagePath":"$path","bytes":${file.length()},"sha256":"${ContentOtaPolicy.sha256(file)}"}"""
                }
                writeText("""{"schemaVersion":1,"package":"IADS","version":31,"minAppVersionCode":5101,
                    "catalog":${artifact("catalog.json")},"queryIndex":${artifact("query.db")},"partsIndex":${artifact("parts.db")}}""")
            }
            val path = "content/releases/iads/31/release.json"
            objects[path] = manifest
            releasePointer = ReleasePointer(31, path, manifest.length(), ContentOtaPolicy.sha256(manifest),
                objects.values.distinct().sumOf { it.length() })
        }

        override suspend fun pointer(pkg: Pkg): ReleasePointer? = releasePointer.takeIf { pkg == Pkg.IADS }
        override suspend fun download(storagePath: String, destination: File, progress: (Long, Long) -> Unit) {
            val source = requireNotNull(objects[storagePath])
            source.copyTo(destination, overwrite = true)
            progress(source.length(), source.length())
        }
    }
}
