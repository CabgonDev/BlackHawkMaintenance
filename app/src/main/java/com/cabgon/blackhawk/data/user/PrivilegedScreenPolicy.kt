package com.cabgon.blackhawk.data.user

/** Class identity covers modules created before navigation assigned Fragment tags. */
internal object PrivilegedScreenPolicy {
    fun isPrivileged(className: String?, tag: String?): Boolean =
        tag?.startsWith("Admin") == true ||
            className?.startsWith("com.cabgon.blackhawk.ui.admin.") == true ||
            className?.startsWith("com.cabgon.blackhawk.admin.") == true

    fun shouldExit(roleChanged: Boolean, canModerate: Boolean, className: String?, tag: String?): Boolean =
        roleChanged || (!canModerate && isPrivileged(className, tag))
}
