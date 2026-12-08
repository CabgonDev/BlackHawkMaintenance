package com.cabgon.blackhawk.data

import android.content.Context
import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import com.cabgon.blackhawk.util.AppLog
import org.json.JSONObject

/**
 * Carga la lista de Work Packages IADS desde el manifest JSON en assets.
 *
 * Los 4,610 Work Packages IADS se descargan normalmente como parte del paquete,
 * pero NO se muestran en la sección de Manuales (UI oculta).
 * Solo son accesibles vía Consultas con búsqueda FTS.
 */
object IadsManualLoader {

    private const val TAG = "IADS_MANUAL_LOADER"
    private const val MANIFEST_PATH = "iads/iads_manuals_manifest.json"

    private var cachedManuals: List<ManualMeta>? = null

    /**
     * Carga la lista completa de 4,610 Work Packages IADS desde assets.
     *
     * El resultado se cachea en memoria para evitar parsear el JSON múltiples veces.
     *
     * @param context Context de la aplicación
     * @return Lista de ManualMeta con todos los Work Packages IADS
     */
    fun loadManuals(context: Context): List<ManualMeta> {
        // Retornar caché si ya está cargado
        cachedManuals?.let {
            AppLog.d(TAG, "Returning cached IADS manuals (${it.size} items)")
            return it
        }

        AppLog.d(TAG, "Loading IADS manuals from assets: $MANIFEST_PATH")

        try {
            // Leer JSON desde assets
            val json = context.assets.open(MANIFEST_PATH)
                .bufferedReader()
                .use { it.readText() }

            // Parsear JSON
            val manifest = JSONObject(json)
            val version = manifest.optInt("version", 1)
            val totalCount = manifest.optInt("totalCount", 0)
            val manualsArray = manifest.getJSONArray("manuals")

            AppLog.d(TAG, "Manifest version: $version, total count: $totalCount")

            // Convertir a lista de ManualMeta
            val manuals = mutableListOf<ManualMeta>()

            for (i in 0 until manualsArray.length()) {
                val item = manualsArray.getJSONObject(i)

                val id = item.getString("id")
                val wpNumber = item.getString("wpNumber")
                val title = item.getString("title")
                val fileName = item.getString("fileName")
                val remotePath = item.getString("remotePath")
                val sha256 = item.optString("sha256").takeIf { it.isNotEmpty() }

                // Crear ManualMeta con formato apropiado
                manuals.add(
                    ManualMeta(
                        title = "WP $wpNumber: $title",
                        remotePath = remotePath,
                        id = id,
                        localRelativePath = remotePath,
                        bytes = null,  // Se determinará al descargar
                        sha256 = sha256
                    )
                )
            }

            AppLog.d(TAG, "Successfully loaded ${manuals.size} IADS manuals")

            // Cachear resultado
            cachedManuals = manuals

            return manuals

        } catch (error: Exception) {
            AppLog.e(TAG, "Failed to load IADS manuals from assets", error)
            // Retornar lista vacía en caso de error
            return emptyList()
        }
    }

    /**
     * Limpia el caché de manuales cargados.
     * Útil para testing o si se necesita recargar por algún motivo.
     */
    fun clearCache() {
        cachedManuals = null
        AppLog.d(TAG, "IADS manuals cache cleared")
    }

    /**
     * Obtiene estadísticas de los manuales cargados.
     *
     * @param context Context de la aplicación
     * @return Mapa con estadísticas (total, por categoría, etc.)
     */
    fun getStats(context: Context): Map<String, Any> {
        val manuals = loadManuals(context)

        // Extraer categorías de los títulos o nombres de archivos
        val categories = mutableMapOf<String, Int>()

        for (manual in manuals) {
            val fileName = manual.remotePath.substringAfterLast("/")
            val category = when {
                fileName.startsWith("R") -> "Removal/Installation"
                fileName.startsWith("M") -> "Maintenance"
                fileName.startsWith("G") -> "General/Description"
                else -> "Other"
            }
            categories[category] = categories.getOrDefault(category, 0) + 1
        }

        return mapOf(
            "total" to manuals.size,
            "categories" to categories,
            "cached" to (cachedManuals != null)
        )
    }
}
