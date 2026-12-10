package com.cabgon.blackhawk.content.frequencies

import java.util.Locale

data class FrequenciesManifest(
    val schema: Int,
    val generatedAt: String,
    val items: List<FrequencyItem>
)

internal data class FrequenciesCounts(val frequencies: Int, val airports: Int)

internal fun FrequenciesManifest.availableCounts(): FrequenciesCounts {
    val available = items.filter { item ->
        listOfNotNull(item.freqMHz, item.freqKhz).any { it.isFinite() && it > 0 }
    }
    val icaoCodes = mutableSetOf<String>()
    val codedLocations = mutableSetOf<Triple<String, String, String>>()
    val uncodedLocations = mutableSetOf<Triple<String, String, String>>()
    for (item in available) {
        val icao = normalizeAirportField(item.icao)
        val airportName = normalizeAirportField(item.airportName)
        val location = Triple(airportName, normalizeAirportField(item.city), normalizeAirportField(item.state))
        if (icao.isNotEmpty()) {
            icaoCodes.add(icao)
            if (airportName.isNotEmpty()) codedLocations.add(location)
        } else if (airportName.isNotEmpty()) {
            uncodedLocations.add(location)
        }
    }
    return FrequenciesCounts(available.size, icaoCodes.size + uncodedLocations.count { it !in codedLocations })
}

private val airportWhitespace = Regex("\\s+")

private fun normalizeAirportField(value: String): String =
    value.trim().replace(airportWhitespace, " ").uppercase(Locale.ROOT)
        .takeUnless { it == "NULL" || it == "N/A" || it == "-" }.orEmpty()

data class FrequencyItem(
    val state: String,
    val city: String,
    val airportName: String,
    val icao: String,
    val iata: String?,
    val type: String,
    val callsign: String?,
    val freqMHz: Double?,
    val freqKhz: Double?,
    val ident: String?,
    val remarks: String?,
    val isEmergency: Boolean = false
) {
    fun displayFrequency(): String {
        val mhz = freqMHz?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.2f MHz", it) }
        val khz = freqKhz?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.2f kHz", it) }
        return mhz ?: khz ?: "-"
    }

    fun hasExtra(): Boolean =
        !ident.isNullOrBlank() || !remarks.isNullOrBlank()

    fun safeType(): String = type.trim()
    fun safeState(): String = state.trim()
    fun safeCity(): String = city.trim()
    fun safeAirport(): String = airportName.trim()
    fun safeIcao(): String = icao.trim()
}
