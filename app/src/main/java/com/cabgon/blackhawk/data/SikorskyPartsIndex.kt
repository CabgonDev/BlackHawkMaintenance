package com.cabgon.blackhawk.data

import android.content.Context
import androidx.core.content.edit
import com.cabgon.blackhawk.content.releases.ContentReleaseStore
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.DownloadedFileCommit
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.util.Locale

data class SikorskyPartHit(
    val manualKey: String,
    val assetPath: String,
    val page: Int,
    val fig: Int?,
    val cagec: String?,
    val partNumber: String?,
    val nsn: String?,
    val description: String?,
    val score: Double? = null,
    val manualTitle: String? = null,
    val sourceRowId: Long? = null,
    val figureLabel: String? = null,
    val item: String? = null
)

/** The existing search contract, with a separate bundled database for each package. */
class SikorskyPartsIndex(
    private val db: SQLiteDatabase,
    private val pkg: Pkg = Pkg.SIKORSKY
) : Closeable {

    // Searches and closing share the same lock so view teardown never closes an active cursor.
    @Synchronized
    fun search(query: String, limit: Int = 25): List<SikorskyPartHit> {
        val raw = query.trim()
        if (raw.count { it.isLetterOrDigit() } < 3 || limit <= 0) return emptyList()

        val norm = normalizePn(raw)
        val upper = raw.uppercase(Locale.ROOT)
        if (norm.isNotBlank()) {
            queryExact(norm, limit).takeIf { it.isNotEmpty() }?.let { return it }
        }
        queryLike(norm, upper, limit).takeIf { it.isNotEmpty() }?.let { return it }
        return queryFts(raw, norm, limit)
    }

    private fun projection(score: String = "NULL"): String = buildString {
        append("p.manual, p.page, p.fig, p.cagec, p.pn_raw, p.nsn, p.desc, $score AS sc, p.id")
        append(if (pkg == Pkg.IADS) {
            ", m.wp, m.title, m.pages, p.fig_label, p.item"
        } else {
            ", NULL, NULL, NULL, NULL, NULL"
        })
    }

    private fun manualJoin(): String =
        if (pkg == Pkg.IADS) "JOIN manuals m ON m.manual = p.manual" else ""

    private fun queryExact(pnNorm: String, limit: Int): List<SikorskyPartHit> = queryHits(
        """
            SELECT ${projection()}
            FROM parts p ${manualJoin()}
            WHERE p.pn_norm = ?
            ORDER BY p.manual, p.page, p.id
            LIMIT ?
        """.trimIndent(),
        arrayOf(pnNorm, limit.toString())
    )

    private fun queryLike(pnNorm: String, rawUpper: String, limit: Int): List<SikorskyPartHit> {
        val conditions = if (pnNorm.isNotBlank()) {
            "(p.pn_norm LIKE '%' || ? || '%') OR (p.pn_raw LIKE '%' || ? || '%') OR (p.nsn LIKE '%' || ? || '%')"
        } else {
            "(p.pn_raw LIKE '%' || ? || '%') OR (p.nsn LIKE '%' || ? || '%')"
        }
        val args = if (pnNorm.isNotBlank()) {
            arrayOf(pnNorm, rawUpper, rawUpper, limit.toString())
        } else {
            arrayOf(rawUpper, rawUpper, limit.toString())
        }
        return queryHits(
            """
                SELECT ${projection()}
                FROM parts p ${manualJoin()}
                WHERE $conditions
                ORDER BY p.manual, p.page, p.id
                LIMIT ?
            """.trimIndent(), args
        )
    }

    private fun queryFts(raw: String, norm: String, limit: Int): List<SikorskyPartHit> {
        val safeRaw = raw
            .replace(Regex("[^A-Za-z0-9/_\\-\\s]"), " ")
            .replace(Regex("\\p{Cntrl}"), " ")
            .trim()
        if (safeRaw.isBlank()) return emptyList()

        val tokens = safeRaw.split(Regex("[\\s/\\\\:_-]+"))
            .map(String::trim).filter(String::isNotBlank).take(6)
        val quote = { value: String -> "\"${value.replace("\"", "\"\"")}\"" }
        val queries = buildList {
            if (norm.isNotBlank()) add(quote(norm))
            if (tokens.isNotEmpty()) add(tokens.joinToString(" AND ", transform = quote))
        }
        val sql = """
            SELECT ${projection("bm25(parts_fts)")}
            FROM parts_fts
            JOIN parts p ON p.id = parts_fts.rowid
            ${manualJoin()}
            WHERE parts_fts MATCH ?
            ORDER BY sc, p.manual, p.page, p.id
            LIMIT ?
        """.trimIndent()
        for (query in queries.distinct()) {
            queryHits(sql, arrayOf(query, limit.toString())).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return emptyList()
    }

    private fun queryHits(sql: String, args: Array<String>): List<SikorskyPartHit> = buildList {
        db.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                val manualKey = cursor.getString(0)
                val page = cursor.getInt(1)
                val path = when (pkg) {
                    Pkg.SIKORSKY -> manualKeyToAssetPath(manualKey)
                    Pkg.IADS -> manualKey.takeIf {
                        safeManualLogicalPath(Pkg.IADS, it) && page in 1..cursor.getInt(11)
                    }
                } ?: continue
                val wp = cursor.getStringOrNull(9)?.trim().orEmpty()
                val title = cursor.getStringOrNull(10)?.trim().orEmpty()
                val label = if (pkg == Pkg.IADS) {
                    listOfNotNull(wp.takeIf(String::isNotBlank)?.let { "WP $it" }, title.takeIf(String::isNotBlank))
                        .joinToString(" · ").ifBlank { null }
                } else null
                add(SikorskyPartHit(
                    manualKey = manualKey,
                    assetPath = path,
                    page = page,
                    fig = cursor.getIntOrNull(2),
                    cagec = cursor.getStringOrNull(3),
                    partNumber = cursor.getStringOrNull(4),
                    nsn = cursor.getStringOrNull(5),
                    description = cursor.getStringOrNull(6),
                    score = cursor.getDoubleOrNull(7),
                    sourceRowId = cursor.getLong(8),
                    manualTitle = label,
                    figureLabel = cursor.getStringOrNull(12),
                    item = cursor.getStringOrNull(13)
                ))
            }
        }
    }

    @Synchronized
    override fun close() {
        db.close()
    }

    companion object {
        private const val TAG = "SikorskyPartsIndex"
        private const val KEY_LAST_VERSION_CODE = "last_version_code"
        private const val KEY_LAST_INDEX_REVISION = "last_index_revision"

        @Synchronized
        fun openFromAssets(ctx: Context, pkg: Pkg = Pkg.SIKORSKY): SikorskyPartsIndex {
            ContentReleaseStore(ctx.filesDir).active(pkg)?.let { release ->
                return openValidated(release.partsIndex, pkg)
            }
            val packageName = pkg.name.lowercase(Locale.ROOT)
            val fileName = "${packageName}_parts_index.db"
            val target = File(ctx.filesDir, fileName)
            val prefs = ctx.getSharedPreferences("${packageName}_parts_index_prefs", Context.MODE_PRIVATE)
            val versionCode = getVersionCode(ctx)
            val revision = if (pkg == Pkg.SIKORSKY) 2L else 1L
            val shouldRefresh = prefs.getLong(KEY_LAST_VERSION_CODE, -1L) != versionCode ||
                prefs.getLong(KEY_LAST_INDEX_REVISION, -1L) != revision

            DownloadedFileCommit.recover(target)
            if (target.isFile && !shouldRefresh) {
                try {
                    return openValidated(target, pkg)
                } catch (error: Exception) {
                    AppLog.w(TAG, "Retained parts index is unavailable; restoring bundled content", error)
                }
            }

            val part = File.createTempFile("$fileName.", ".part", ctx.filesDir)
            try {
                ctx.assets.open("$packageName/index/$fileName").use { input ->
                    part.outputStream().use { output -> input.copyTo(output) }
                }
                openValidated(part, pkg).close()
                DownloadedFileCommit.commit(part, target)
                prefs.edit {
                    putLong(KEY_LAST_VERSION_CODE, versionCode)
                    putLong(KEY_LAST_INDEX_REVISION, revision)
                }
            } finally {
                part.delete()
            }
            return openValidated(target, pkg)
        }

        private fun openValidated(file: File, pkg: Pkg): SikorskyPartsIndex {
            val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                val index = SikorskyPartsIndex(db, pkg)
                // Prepare actual queries so incompatible columns or FTS implementations fail at open time.
                db.rawQuery("SELECT ${index.projection()} FROM parts p ${index.manualJoin()} LIMIT 1", null)
                    .use { it.moveToFirst() }
                db.rawQuery(
                    "SELECT p.id, bm25(parts_fts) FROM parts_fts JOIN parts p ON p.id = parts_fts.rowid WHERE parts_fts MATCH ? LIMIT 1",
                    arrayOf("\"indexvalidation\"")
                ).use { it.moveToFirst() }
                return index
            } catch (error: Exception) {
                db.close()
                throw error
            }
        }

        fun normalizePn(input: String): String = buildString {
            input.trim().uppercase(Locale.ROOT).forEach { ch ->
                if (ch in 'A'..'Z' || ch in '0'..'9') append(ch)
            }
        }

        private fun manualKeyToAssetPath(key: String): String? {
            return when (key.lowercase(Locale.ROOT)) {
                "maintenance_repair_parts_and_special" -> "sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf"
                "avionics_repair_parts_and_special" -> "sikorsky/manuals/AVIONICS REPAIR PARTS AND SPECIAL.pdf"
                "tm55_2835_208_23p" -> "sikorsky/manuals/tm55-2835-208-23p.pdf"
                else -> key.takeIf { safeManualLogicalPath(Pkg.SIKORSKY, it) }
            }
        }

        private fun safeManualLogicalPath(pkg: Pkg, path: String): Boolean =
            path.endsWith(".pdf", ignoreCase = true) &&
                runCatching { ManualCatalogStore.packageFor(path) == pkg }.getOrDefault(false)

        private fun getVersionCode(ctx: Context): Long {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            return info.longVersionCode
        }
    }
}

private fun android.database.Cursor.getStringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)
private fun android.database.Cursor.getIntOrNull(i: Int): Int? = if (isNull(i)) null else getInt(i)
private fun android.database.Cursor.getDoubleOrNull(i: Int): Double? = if (isNull(i)) null else getDouble(i)
