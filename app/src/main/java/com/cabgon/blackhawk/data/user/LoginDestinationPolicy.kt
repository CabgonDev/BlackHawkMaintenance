package com.cabgon.blackhawk.data.user

internal object LoginDestinationPolicy {
    enum class Destination { VERIFY_UPDATE, MAIN, PACKAGE_SELECTION }

    fun destination(forceVerification: Boolean, hasSelectedPackage: Boolean): Destination = when {
        forceVerification -> Destination.VERIFY_UPDATE
        hasSelectedPackage -> Destination.MAIN
        else -> Destination.PACKAGE_SELECTION
    }
}
