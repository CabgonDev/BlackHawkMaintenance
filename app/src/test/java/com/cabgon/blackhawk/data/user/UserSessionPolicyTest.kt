package com.cabgon.blackhawk.data.user

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserSessionPolicyTest {
    @Test
    fun acceptsOnlyTheAuthenticatedApprovedProfile() {
        assertTrue(UserSessionPolicy.isApproved("uid-1", "uid-1", " APPROVED "))
        assertFalse(UserSessionPolicy.isApproved("uid-2", "uid-1", "approved"))
        assertFalse(UserSessionPolicy.isApproved("uid-1", "uid-1", "pending"))
        assertFalse(UserSessionPolicy.isApproved("", "uid-1", "approved"))
    }

    @Test
    fun moderationAccessRequiresApprovedMatchingProfileAndRole() {
        assertTrue(UserSessionPolicy.canModerate("uid-1", "uid-1", "approved", "moderator"))
        assertFalse(UserSessionPolicy.canModerate("uid-1", "uid-1", "suspended", "developer"))
        assertFalse(UserSessionPolicy.canModerate("uid-2", "uid-1", "approved", "admin"))
        assertFalse(UserSessionPolicy.canModerate("uid-1", "uid-1", "approved", "user"))
    }
}
