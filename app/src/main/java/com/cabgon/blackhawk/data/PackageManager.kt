package com.cabgon.blackhawk.data

import android.content.Context
import java.security.MessageDigest

object PackageManager {

    enum class Pkg { IADS, SIKORSKY }

    data class ManualMeta(
        val title: String,
        val remotePath: String,         // Firebase Storage path
        val id: String = stableId(remotePath),
        val localRelativePath: String = remotePath, // por defecto igual (manual_cache/<remotePath>)
        val bytes: Long? = null,
        val sha256: String? = null
    )

    fun manuals(pkg: Pkg): List<ManualMeta> = when (pkg) {
        Pkg.IADS -> emptyList()  // IADS no muestra manuales en UI - solo vía Consultas
        Pkg.SIKORSKY -> listOf(
            ManualMeta("Capítulo 1 Air Craft General", "sikorsky/manuals/Capitulo 1.pdf"),
            ManualMeta("Capítulo 2 Airframe", "sikorsky/manuals/Capitulo 2.pdf"),
            ManualMeta("Capítulo 3 Landing Gear", "sikorsky/manuals/Capitulo 3.pdf"),
            ManualMeta("Capítulo 4 Engine", "sikorsky/manuals/Capitulo 4.pdf"),
            ManualMeta("Capítulo 5 Rotor", "sikorsky/manuals/Capitulo 5.pdf"),
            ManualMeta("Capítulo 6 Drive", "sikorsky/manuals/Capitulo 6.pdf"),
            ManualMeta("Capítulo 7 Pneudraulic", "sikorsky/manuals/Capitulo 7.pdf"),
            ManualMeta("Capítulo 8 Instrument", "sikorsky/manuals/Capitulo 8.pdf"),
            ManualMeta("Capítulo 9 Electrical", "sikorsky/manuals/Capitulo 9.pdf"),
            ManualMeta("Capítulo 10 Fuel", "sikorsky/manuals/Capitulo 10.pdf"),
            ManualMeta("Capítulo 11 Flight", "sikorsky/manuals/Capitulo 11.pdf"),
            ManualMeta("Capítulo 12 Utility", "sikorsky/manuals/Capitulo 12.pdf"),
            ManualMeta("Capítulo 13 Environmental Control", "sikorsky/manuals/Capitulo 13.pdf"),
            ManualMeta("Capítulo 14 Hoist & Winches", "sikorsky/manuals/Capitulo 14.pdf"),
            ManualMeta("Capítulo 15 Auxiliary Power Plant", "sikorsky/manuals/Capitulo 15.pdf"),
            ManualMeta("Capítulo 16 Mission Equipment", "sikorsky/manuals/Capitulo 16.pdf"),
            ManualMeta("Capítulo 17 Emergency Equipment", "sikorsky/manuals/Capitulo 17.pdf"),
            ManualMeta("Capítulo 18 Ground Support Equipment", "sikorsky/manuals/Capitulo 18.pdf"),
            ManualMeta("Maintenance Repair, Parts & Special Tools", "sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf"),
            ManualMeta("Manual del Operador", "sikorsky/manuals/MANUAL DEL OPERADOR.pdf"),
            ManualMeta("Avionics Repair, Parts & Special Tools", "sikorsky/manuals/AVIONICS REPAIR PARTS AND SPECIAL.pdf"),
            ManualMeta("Apendix A References", "sikorsky/manuals/Appendix A.pdf"),
            ManualMeta("Apendix B Metric Conversion Charts", "sikorsky/manuals/Appendix B.pdf"),
            ManualMeta("Apendix C Special Tool", "sikorsky/manuals/Appendix C.pdf"),
            ManualMeta("Apendix D Expandable & Durable Item", "sikorsky/manuals/Appendix D.pdf"),
            ManualMeta("Apendix E Storage", "sikorsky/manuals/Appendix E.pdf"),
            ManualMeta("Apendix F Wiring", "sikorsky/manuals/Appendix F.pdf"),
            ManualMeta("Apendix G Weight & Balance", "sikorsky/manuals/Appendix G.pdf"),
            ManualMeta("Apendix H Illustrated List", "sikorsky/manuals/Appendix H.pdf")
        )
    }

    /**
     * Retorna la lista completa de manuales para descarga.
     *
     * Para IADS: retorna 4,610 Work Packages desde IadsManualLoader
     * Para Sikorsky: retorna los 29 capítulos de manuals()
     *
     * Esta función se usa en ManualUpdateManager para descargar el paquete completo.
     * Los manuales IADS se descargan pero NO se muestran en la UI.
     */
    fun manualsForDownload(context: Context, pkg: Pkg): List<ManualMeta> = when (pkg) {
        Pkg.IADS -> IadsManualLoader.loadManuals(context)
        Pkg.SIKORSKY -> manuals(pkg)
    }

    fun indexAssetPath(pkg: Pkg): String = when (pkg) {
        Pkg.IADS -> "iads/index/iads_workpackages_fts.db"
        Pkg.SIKORSKY -> "sikorsky/index/blackhawk_sikorsky_fts.db"
    }

    private fun stableId(input: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
