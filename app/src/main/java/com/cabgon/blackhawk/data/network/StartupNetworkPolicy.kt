package com.cabgon.blackhawk.data.network

internal enum class StartupNetworkState { ONLINE, OFFLINE, UNKNOWN }

internal data class StartupNetworkStatus(
    val state: StartupNetworkState,
    val estimatedDownKbps: Int,
    val isLikelySlow: Boolean
)

internal sealed interface StartupNetworkSnapshot {
    data object NoActiveNetwork : StartupNetworkSnapshot
    data object CapabilitiesUnavailable : StartupNetworkSnapshot
    data class Capabilities(
        val hasInternetCapability: Boolean,
        val isValidated: Boolean,
        val estimatedDownKbps: Int
    ) : StartupNetworkSnapshot
}

/** Preserves the startup distinction between known offline and unresolved connectivity. */
internal object StartupNetworkPolicy {
    fun read(minimumUsableDownlinkKbps: Int, snapshot: () -> StartupNetworkSnapshot): StartupNetworkStatus = try {
        when (val network = snapshot()) {
            StartupNetworkSnapshot.NoActiveNetwork -> StartupNetworkStatus(StartupNetworkState.OFFLINE, 0, false)
            StartupNetworkSnapshot.CapabilitiesUnavailable -> StartupNetworkStatus(StartupNetworkState.UNKNOWN, 0, false)
            is StartupNetworkSnapshot.Capabilities -> {
                val validated = network.hasInternetCapability && network.isValidated
                StartupNetworkStatus(
                    state = when {
                        validated -> StartupNetworkState.ONLINE
                        network.hasInternetCapability -> StartupNetworkState.UNKNOWN
                        else -> StartupNetworkState.OFFLINE
                    },
                    estimatedDownKbps = network.estimatedDownKbps,
                    isLikelySlow = validated && network.estimatedDownKbps in 1 until minimumUsableDownlinkKbps
                )
            }
        }
    } catch (_: Exception) { StartupNetworkStatus(StartupNetworkState.UNKNOWN, 0, false) }
}
