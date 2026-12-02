package com.cabgon.blackhawk.ui.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GalleryAuthorizationPolicyTest {
    private fun actor(role: String = "user", status: String = "approved", profileUid: String = "actor") =
        GalleryAuthorizationPolicy.Actor("actor", profileUid, role, status)

    @Test fun uploadsUseTheVerifiedRoleAndApproval() {
        assertEquals("pending_moderator", GalleryAuthorizationPolicy.initialStatus(actor()))
        assertEquals("pending_admin", GalleryAuthorizationPolicy.initialStatus(actor("moderator")))
        assertEquals("approved", GalleryAuthorizationPolicy.initialStatus(actor("admin")))
        assertEquals("approved", GalleryAuthorizationPolicy.initialStatus(actor("developer")))
        for (invalid in listOf(actor(status = "suspended"), actor(profileUid = "foreign"), actor("unknown"))) {
            assertThrows(SecurityException::class.java) { GalleryAuthorizationPolicy.initialStatus(invalid) }
        }
    }

    @Test fun moderationCannotSkipTheAdministratorStageOrReapproveFinalStates() {
        assertEquals("pending_admin", GalleryAuthorizationPolicy.approvedStatus(actor("moderator"), "pending_moderator"))
        assertEquals("approved", GalleryAuthorizationPolicy.approvedStatus(actor("admin"), "pending_moderator"))
        assertEquals("approved", GalleryAuthorizationPolicy.approvedStatus(actor("admin"), "pending_admin"))
        for ((reviewer, status) in listOf(
            actor() to "pending_moderator", actor("moderator") to "pending_admin",
            actor("admin") to "approved", actor("admin") to "rejected", actor("admin") to "deleting",
            actor("admin", status = "suspended") to "pending_moderator"
        )) {
            assertThrows(SecurityException::class.java) { GalleryAuthorizationPolicy.approvedStatus(reviewer, status) }
        }
    }

    @Test fun rejectionAndDeletionRespectTheirReviewTier() {
        GalleryAuthorizationPolicy.requireCanReject(actor("moderator"), "pending_moderator")
        GalleryAuthorizationPolicy.requireCanReject(actor("admin"), "pending_admin")
        GalleryAuthorizationPolicy.requireAdmin(actor("developer"))
        for (reviewer in listOf(actor(), actor("moderator"), actor("admin", status = "pending"))) {
            assertThrows(SecurityException::class.java) { GalleryAuthorizationPolicy.requireAdmin(reviewer) }
        }
        assertThrows(SecurityException::class.java) { GalleryAuthorizationPolicy.requireCanReject(actor("moderator"), "pending_admin") }
        assertThrows(SecurityException::class.java) { GalleryAuthorizationPolicy.requireCanReject(actor("admin"), "approved") }
    }
}
