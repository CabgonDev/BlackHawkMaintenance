package com.cabgon.blackhawk.ui.compose

import com.cabgon.blackhawk.BuildConfig

internal object ComposeSurfaceFlags {
    private val enabled = BuildConfig.COMPOSE_SURFACES.split(',').filter(String::isNotEmpty).toSet()

    fun isEnabled(surfaceId: String): Boolean = surfaceId in enabled
}
