package com.cabgon.blackhawk.data.user

import com.cabgon.blackhawk.util.Roles
import java.util.Locale

internal object UserSessionPolicy {
    fun isApproved(profileUid: String?, authenticatedUid: String?, status: String?): Boolean =
        !profileUid.isNullOrBlank() && profileUid == authenticatedUid &&
            status?.trim()?.lowercase(Locale.ROOT) == "approved"

    fun canModerate(
        profileUid: String?,
        authenticatedUid: String?,
        status: String?,
        role: String?
    ): Boolean = isApproved(profileUid, authenticatedUid, status) &&
        Roles.isAtLeast(role, Roles.MODERATOR)
}
