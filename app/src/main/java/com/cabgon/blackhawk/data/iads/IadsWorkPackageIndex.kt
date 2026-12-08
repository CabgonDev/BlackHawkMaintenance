package com.cabgon.blackhawk.data.iads

import android.content.Context
import com.cabgon.blackhawk.util.AppLog
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Índice FTS de Work Packages IADS.
 *
 * Búsqueda local sobre 4611 documentos técnicos individuales.
 * Solo accesible vía Consultas (no aparece en sección Manuales).
 */
class IadsWorkPackageIndex private constructor(
    private val db: SQLiteDatabase
) : Closeable {

    data class WorkPackage(
        val id: String,
        val wpNumber: String,
        val wpName: String,
        val fileName: String,
        val category: String,
        val remotePath: String,
        val bytes: Long?,
        val sha256: String?,
        val snippet: String? = null
    ) {
        fun displayName(): String = "WP $wpNumber: $wpName"

        fun displayCategory(): String = when (category) {
            "Removal/Installation" -> "Removal/Installation"
            "Maintenance" -> "Maintenance"
            "General/Description" -> "General/Description"
            else -> category
        }
    }

    companion object {
        private const val TAG = "IADS_WP_INDEX"
        private const val DB_NAME = "iads_workpackages_fts.db"
        private const val ASSET_PATH = "iads/index/$DB_NAME"

        /**
         * Crea instancia del índice copiando desde assets si es necesario.
         */
        suspend fun create(context: Context): IadsWorkPackageIndex = withContext(Dispatchers.IO) {
            val dbFile = context.getDatabasePath(DB_NAME)

            // Copiar desde assets si no existe
            if (!dbFile.exists()) {
                AppLog.d(TAG, "Copying index from assets to ${dbFile.path}")
                try {
                    context.assets.open(ASSET_PATH).use { input ->
                        dbFile.parentFile?.mkdirs()
                        dbFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    AppLog.d(TAG, "Index copied successfully")
                } catch (error: Exception) {
                    AppLog.e(TAG, "Failed to copy index from assets", error)
                    throw error
                }
            }

            val db = SQLiteDatabase.openDatabase(
                dbFile.path,
                null,
                SQLiteDatabase.OPEN_READONLY
            )

            IadsWorkPackageIndex(db)
        }
    }

    /**
     * Búsqueda por texto libre usando FTS5.
     */
    suspend fun search(query: String, limit: Int = 50): List<WorkPackage> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        // Limpiar y preparar query
        val safeQuery = query
            .replace(Regex("[^A-Za-z0-9\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (safeQuery.isBlank()) return@withContext emptyList()

        // Tokenizar y filtrar stopwords
        val stopWords = setOf(
            "the", "a", "an", "and", "or", "to", "of", "in", "on", "for",
            "with", "without", "about", "is", "are", "was", "were"
        )

        val tokens = safeQuery
            .split(Regex("\\s+"))
            .map { it.lowercase(Locale.US) }
            .filter { it.length >= 2 && it !in stopWords }
            .take(10)

        if (tokens.isEmpty()) return@withContext emptyList()

        // Construir FTS query
        val ftsQuery = tokens.joinToString(" OR ") { "\"${it.replace("\"", "\"\"")}\"" }

        val sql = """
            SELECT
                id, wp_number, wp_name, file_name, category,
                remote_path, bytes, sha256,
                snippet(workpackages_fts, 2, '[', ']', '...', 20) AS snippet
            FROM workpackages_fts
            WHERE workpackages_fts MATCH ?
            ORDER BY rank
            LIMIT ?
        """.trimIndent()

        val results = mutableListOf<WorkPackage>()

        try {
            db.rawQuery(sql, arrayOf(ftsQuery, limit.toString())).use { cursor ->
                while (cursor.moveToNext()) {
                    results += WorkPackage(
                        id = cursor.getString(0),
                        wpNumber = cursor.getString(1),
                        wpName = cursor.getString(2),
                        fileName = cursor.getString(3),
                        category = cursor.getString(4),
                        remotePath = cursor.getString(5),
                        bytes = cursor.getLongOrNull(6),
                        sha256 = cursor.getStringOrNull(7),
                        snippet = cursor.getStringOrNull(8)
                    )
                }
            }
            AppLog.d(TAG, "Search for '$query' returned ${results.size} results")
        } catch (error: Exception) {
            AppLog.e(TAG, "Search failed for query: $query", error)
        }

        results
    }

    /**
     * Búsqueda exacta por número de WP.
     */
    suspend fun searchByWpNumber(wpNumber: String): WorkPackage? = withContext(Dispatchers.IO) {
        val cleanWpNumber = wpNumber.trim()
        if (cleanWpNumber.isEmpty()) return@withContext null

        val sql = """
            SELECT id, wp_number, wp_name, file_name, category,
                   remote_path, bytes, sha256
            FROM workpackages_fts
            WHERE wp_number = ?
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(sql, arrayOf(cleanWpNumber)).use { cursor ->
                if (cursor.moveToFirst()) {
                    return@withContext WorkPackage(
                        id = cursor.getString(0),
                        wpNumber = cursor.getString(1),
                        wpName = cursor.getString(2),
                        fileName = cursor.getString(3),
                        category = cursor.getString(4),
                        remotePath = cursor.getString(5),
                        bytes = cursor.getLongOrNull(6),
                        sha256 = cursor.getStringOrNull(7)
                    )
                }
            }
        } catch (error: Exception) {
            AppLog.e(TAG, "Search by WP number failed: $wpNumber", error)
        }

        null
    }

    /**
     * Búsqueda por categoría.
     */
    suspend fun searchByCategory(
        category: String,
        query: String? = null,
        limit: Int = 50
    ): List<WorkPackage> = withContext(Dispatchers.IO) {

        val sql = if (query.isNullOrBlank()) {
            """
                SELECT id, wp_number, wp_name, file_name, category,
                       remote_path, bytes, sha256, NULL AS snippet
                FROM workpackages_fts
                WHERE category = ?
                LIMIT ?
            """.trimIndent()
        } else {
            val tokens = query
                .replace(Regex("[^A-Za-z0-9\\s-]"), " ")
                .split(Regex("\\s+"))
                .filter { it.length >= 2 }
                .take(10)

            val ftsQuery = tokens.joinToString(" OR ") { "\"${it.replace("\"", "\"\"")}\"" }

            """
                SELECT id, wp_number, wp_name, file_name, category,
                       remote_path, bytes, sha256,
                       snippet(workpackages_fts, 2, '[', ']', '...', 20) AS snippet
                FROM workpackages_fts
                WHERE category = ? AND workpackages_fts MATCH ?
                ORDER BY rank
                LIMIT ?
            """.trimIndent()
        }

        val results = mutableListOf<WorkPackage>()

        try {
            val args = if (query.isNullOrBlank()) {
                arrayOf(category, limit.toString())
            } else {
                val tokens = query
                    .replace(Regex("[^A-Za-z0-9\\s-]"), " ")
                    .split(Regex("\\s+"))
                    .filter { it.length >= 2 }
                    .take(10)
                val ftsQuery = tokens.joinToString(" OR ") { "\"${it.replace("\"", "\"\"")}\"" }
                arrayOf(category, ftsQuery, limit.toString())
            }

            db.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    results += WorkPackage(
                        id = cursor.getString(0),
                        wpNumber = cursor.getString(1),
                        wpName = cursor.getString(2),
                        fileName = cursor.getString(3),
                        category = cursor.getString(4),
                        remotePath = cursor.getString(5),
                        bytes = cursor.getLongOrNull(6),
                        sha256 = cursor.getStringOrNull(7),
                        snippet = cursor.getStringOrNull(8)
                    )
                }
            }
        } catch (error: Exception) {
            AppLog.e(TAG, "Search by category failed: $category", error)
        }

        results
    }

    /**
     * Obtiene estadísticas del índice.
     */
    suspend fun getStats(): Map<String, Any> = withContext(Dispatchers.IO) {
        val stats = mutableMapOf<String, Any>()

        try {
            // Total de work packages
            db.rawQuery("SELECT COUNT(*) FROM workpackages_fts", null).use { cursor ->
                if (cursor.moveToFirst()) {
                    stats["total"] = cursor.getInt(0)
                }
            }

            // Por categoría
            db.rawQuery(
                "SELECT category, COUNT(*) FROM workpackages_fts GROUP BY category",
                null
            ).use { cursor ->
                val categories = mutableMapOf<String, Int>()
                while (cursor.moveToNext()) {
                    categories[cursor.getString(0)] = cursor.getInt(1)
                }
                stats["by_category"] = categories
            }
        } catch (error: Exception) {
            AppLog.e(TAG, "Failed to get stats", error)
        }

        stats
    }

    override fun close() {
        try {
            db.close()
        } catch (error: Exception) {
            AppLog.e(TAG, "Failed to close database", error)
        }
    }

    private fun android.database.Cursor.getLongOrNull(index: Int): Long? =
        if (isNull(index)) null else getLong(index)

    private fun android.database.Cursor.getStringOrNull(index: Int): String? =
        if (isNull(index)) null else getString(index)
}
