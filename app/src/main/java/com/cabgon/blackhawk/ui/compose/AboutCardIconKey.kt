package com.cabgon.blackhawk.ui.compose

/**
 * Stable domain identifiers for the icons used by the About cards.
 *
 * The key is portable state. Android drawable resources are resolved by the
 * Compose renderer at the UI boundary.
 */
internal enum class AboutCardIconKey(val value: String) {
    ACCOUNT("account"),
    GENERALITIES("generalities"),
    FREQUENCIES("frequencies"),
    PACKAGES("packages"),
    MANUALS("manuals")
}
