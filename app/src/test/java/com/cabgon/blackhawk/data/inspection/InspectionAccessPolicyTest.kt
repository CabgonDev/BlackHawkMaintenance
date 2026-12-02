package com.cabgon.blackhawk.data.inspection

import org.junit.Assert.*
import org.junit.Test

class InspectionAccessPolicyTest {
    @Test fun userAndModeratorCanDeleteTheirOwnInspection() {
        assertTrue(InspectionAccessPolicy.canDelete("creator", "creator", "user"))
        assertTrue(InspectionAccessPolicy.canDelete("creator", "creator", "moderator"))
    }

    @Test fun userAndModeratorCannotDeleteAnotherUsersInspection() {
        assertFalse(InspectionAccessPolicy.canDelete("creator", "reader", "user"))
        assertFalse(InspectionAccessPolicy.canDelete("creator", "reader", "moderator"))
    }

    @Test fun adminAndDeveloperCanDeleteInspectionsFromAnyCreator() {
        assertTrue(InspectionAccessPolicy.canDelete("creator", "admin-uid", "admin"))
        assertTrue(InspectionAccessPolicy.canDelete("creator", "developer-uid", "developer"))
    }

    @Test fun missingCreatorDoesNotGrantAccessToARegularUser() {
        assertFalse(InspectionAccessPolicy.canDelete(null, "reader", "user"))
        assertFalse(InspectionAccessPolicy.canDelete("", "reader", "moderator"))
        assertTrue(InspectionAccessPolicy.canDelete(null, "admin-uid", "admin"))
    }

    @Test fun missingAuthenticationCannotUseACachedPrivilegedRole() {
        assertFalse(InspectionAccessPolicy.canDelete("creator", null, "admin"))
        assertFalse(InspectionAccessPolicy.canDelete("creator", " ", "developer"))
    }

    @Test fun unknownAndMissingRolesDoNotGrantPrivilege() {
        assertFalse(InspectionAccessPolicy.canDelete("creator", "reader", "superadmin"))
        assertFalse(InspectionAccessPolicy.canDelete("creator", "reader", null))
        assertTrue(InspectionAccessPolicy.canDelete("creator", "creator", null))
    }
}
