package com.cabgon.blackhawk.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

internal object StartupNetworkReader {
    fun read(context: Context, minimumUsableDownlinkKbps: Int): StartupNetworkStatus =
        StartupNetworkPolicy.read(minimumUsableDownlinkKbps) {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork
            if (network == null) StartupNetworkSnapshot.NoActiveNetwork else {
                val capabilities = manager.getNetworkCapabilities(network)
                if (capabilities == null) StartupNetworkSnapshot.CapabilitiesUnavailable else {
                    val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    StartupNetworkSnapshot.Capabilities(
                        hasInternetCapability = hasInternet,
                        isValidated = hasInternet && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                        estimatedDownKbps = capabilities.linkDownstreamBandwidthKbps
                    )
                }
            }
        }
}
