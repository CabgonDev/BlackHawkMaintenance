package com.cabgon.blackhawk.data.iads

import android.content.Context
import com.cabgon.blackhawk.util.AppLog
import com.google.firebase.storage.FirebaseStorage
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Gestión de caché local para Work Packages IADS.
 *
 * Implementa:
 * - Descarga bajo demanda desde Firebase Storage
 * - Política LRU (Least Recently Used) con límites
 * - Verificación de integridad SHA-256
 * - Limpieza automática
 */
object IadsWorkPackageCache {

    private const val TAG = "IADS_WP_CACHE"
    private const val CACHE_DIR = "iads_workpackages"

    // Límites de caché
    private const val MAX_CACHE_SIZE_MB = 500
    private const val MAX_CACHE_COUNT = 50
    private const val KEEP_AFTER_CLEANUP = 25

    /**
     * Obtiene el directorio de caché de work packages.
     */
    private fun getCacheDir(context: Context): File {
        val dir = File(context.filesDir, CACHE_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Obtiene un work package del caché si existe.
     * Actualiza el timestamp de último acceso.
     */
    fun getCached(context: Context, wpId: String): File? {
        val file = File(getCacheDir(context), "$wpId.pdf")
        if (file.exists()) {
            // Actualizar timestamp de último acceso
            file.setLastModified(System.currentTimeMillis())
            AppLog.d(TAG, "Cache hit for WP: $wpId")
            return file
        }
        AppLog.d(TAG, "Cache miss for WP: $wpId")
        return null
    }

    /**
     * Verifica si un work package está en caché.
     */
    fun isCached(context: Context, wpId: String): Boolean {
        return File(getCacheDir(context), "$wpId.pdf").exists()
    }

    /**
     * Descarga un work package y lo almacena en caché.
     * Si ya existe en caché con SHA-256 válido, retorna el archivo cacheado.
     *
     * @param onProgress Callback con progreso de descarga (0.0 - 1.0)
     */
    suspend fun downloadAndCache(
        context: Context,
        wp: IadsWorkPackageIndex.WorkPackage,
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {

        AppLog.d(TAG, "Downloading WP ${wp.wpNumber}: ${wp.fileName}")

        // Verificar caché primero
        val cached = getCached(context, wp.id)
        if (cached != null) {
            // Si hay SHA-256, verificar integridad
            if (wp.sha256 == null || verifySha256(cached, wp.sha256)) {
                AppLog.d(TAG, "Using cached version (integrity verified)")
                onProgress(1.0f)
                return@withContext cached
            } else {
                AppLog.w(TAG, "Cached file has invalid SHA-256, re-downloading")
                cached.delete()
            }
        }

        // Descargar de Firebase Storage
        val storage = FirebaseStorage.getInstance()
        val ref = storage.reference.child(wp.remotePath)

        val tempFile = File.createTempFile("iads_wp_", ".pdf", context.cacheDir)

        try {
            AppLog.d(TAG, "Downloading from Storage: ${wp.remotePath}")

            ref.getFile(tempFile)
                .addOnProgressListener { snapshot ->
                    val progress = snapshot.bytesTransferred.toFloat() /
                                 snapshot.totalByteCount.toFloat()
                    onProgress(progress)
                }
                .await()

            AppLog.d(TAG, "Download complete: ${tempFile.length()} bytes")

            // Verificar SHA-256 si está disponible
            if (wp.sha256 != null) {
                AppLog.d(TAG, "Verifying SHA-256...")
                if (!verifySha256(tempFile, wp.sha256)) {
                    tempFile.delete()
                    throw SecurityException("SHA-256 mismatch for ${wp.fileName}")
                }
                AppLog.d(TAG, "SHA-256 verified successfully")
            }

            // Mover a caché permanente
            val cachedFile = File(getCacheDir(context), "${wp.id}.pdf")
            if (cachedFile.exists()) {
                cachedFile.delete()
            }

            if (!tempFile.renameTo(cachedFile)) {
                // Si rename falla (diferentes filesystems), copiar
                tempFile.copyTo(cachedFile, overwrite = true)
                tempFile.delete()
            }

            AppLog.d(TAG, "Cached successfully: ${cachedFile.absolutePath}")

            // Limpiar caché si es necesario
            cleanCacheIfNeeded(context)

            onProgress(1.0f)
            cachedFile

        } catch (error: Exception) {
            AppLog.e(TAG, "Download failed for ${wp.fileName}", error)
            tempFile.delete()
            throw error
        }
    }

    /**
     * Verifica SHA-256 de un archivo.
     */
    private fun verifySha256(file: File, expectedSha256: String): Boolean {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                var read: Int
                while (input.read(buffer).also { read = it } > 0) {
                    digest.update(buffer, 0, read)
                }
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val matches = actualSha256.equals(expectedSha256, ignoreCase = true)

            if (!matches) {
                AppLog.w(TAG, "SHA-256 mismatch: expected=$expectedSha256, actual=$actualSha256")
            }

            return matches
        } catch (error: Exception) {
            AppLog.e(TAG, "SHA-256 verification failed", error)
            return false
        }
    }

    /**
     * Limpia el caché si excede los límites configurados.
     * Implementa política LRU (elimina los menos usados recientemente).
     */
    private fun cleanCacheIfNeeded(context: Context) {
        val cacheDir = getCacheDir(context)
        val files = cacheDir.listFiles() ?: return

        if (files.isEmpty()) return

        val totalSize = files.sumOf { it.length() }
        val totalSizeMB = totalSize / (1024 * 1024)

        val needsCleanup = totalSizeMB > MAX_CACHE_SIZE_MB || files.size > MAX_CACHE_COUNT

        if (needsCleanup) {
            AppLog.d(TAG, "Cache cleanup needed: ${files.size} files, ${totalSizeMB}MB")
            cleanByLRU(files, KEEP_AFTER_CLEANUP)
        }
    }

    /**
     * Limpia archivos usando política LRU.
     * Mantiene solo los más recientemente usados.
     */
    private fun cleanByLRU(files: Array<File>, keepCount: Int) {
        // Ordenar por último acceso (más antiguo primero)
        val sorted = files.sortedBy { it.lastModified() }

        val toDelete = sorted.take((files.size - keepCount).coerceAtLeast(0))

        var deletedCount = 0
        var deletedBytes = 0L

        for (file in toDelete) {
            val size = file.length()
            if (file.delete()) {
                deletedCount++
                deletedBytes += size
                AppLog.d(TAG, "Deleted from cache: ${file.name}")
            }
        }

        val deletedMB = deletedBytes / (1024 * 1024)
        AppLog.d(TAG, "Cleanup complete: deleted $deletedCount files, ${deletedMB}MB")
    }

    /**
     * Elimina un work package específico del caché.
     */
    fun remove(context: Context, wpId: String): Boolean {
        val file = File(getCacheDir(context), "$wpId.pdf")
        return if (file.exists()) {
            val deleted = file.delete()
            if (deleted) {
                AppLog.d(TAG, "Removed from cache: $wpId")
            }
            deleted
        } else {
            false
        }
    }

    /**
     * Elimina todos los work packages del caché.
     */
    fun clearAll(context: Context): Int {
        val cacheDir = getCacheDir(context)
        val files = cacheDir.listFiles() ?: return 0

        var deletedCount = 0
        for (file in files) {
            if (file.delete()) {
                deletedCount++
            }
        }

        AppLog.d(TAG, "Cleared all cache: $deletedCount files deleted")
        return deletedCount
    }

    /**
     * Obtiene estadísticas del caché.
     */
    fun getStats(context: Context): CacheStats {
        val cacheDir = getCacheDir(context)
        val files = cacheDir.listFiles() ?: emptyArray()

        val totalSize = files.sumOf { it.length() }
        val totalSizeMB = totalSize / (1024 * 1024)

        return CacheStats(
            fileCount = files.size,
            totalSizeBytes = totalSize,
            totalSizeMB = totalSizeMB,
            maxSizeMB = MAX_CACHE_SIZE_MB,
            maxCount = MAX_CACHE_COUNT,
            utilizationPercent = (totalSizeMB.toFloat() / MAX_CACHE_SIZE_MB * 100).toInt()
        )
    }

    data class CacheStats(
        val fileCount: Int,
        val totalSizeBytes: Long,
        val totalSizeMB: Long,
        val maxSizeMB: Int,
        val maxCount: Int,
        val utilizationPercent: Int
    )
}
