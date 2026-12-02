package com.cabgon.blackhawk.data.user

import org.junit.Assert.*
import org.junit.Test

class PrivilegedScreenPolicyTest {
    @Test fun roleChangeClosesAdministrativeModulesEvenWithoutTags() {
        for (screen in listOf(
            "com.cabgon.blackhawk.ui.admin.AdminHomeFragment",
            "com.cabgon.blackhawk.ui.admin.users.UsersListFragment",
            "com.cabgon.blackhawk.ui.admin.users.UsersAdminFragment",
            "com.cabgon.blackhawk.ui.admin.gallery.AdminGalleryFragment",
            "com.cabgon.blackhawk.ui.admin.enruta.AdminEnRutaFragment",
            "com.cabgon.blackhawk.admin.frequencies.AdminFrequenciesFragment",
            "com.cabgon.blackhawk.admin.generalities.AdminGeneralitiesDraftFragment",
            "com.cabgon.blackhawk.admin.generalities.AdminGeneralitiesEditSectionFragment"
        )) {
            assertTrue(screen, PrivilegedScreenPolicy.shouldExit(true, true, screen, null))
            assertTrue(screen, PrivilegedScreenPolicy.shouldExit(false, false, screen, null))
            assertFalse(screen, PrivilegedScreenPolicy.shouldExit(false, true, screen, null))
        }
    }

    @Test fun legacyAdministrativeTagsAreRecognizedIndependentlyOfClassIdentity() {
        assertTrue(PrivilegedScreenPolicy.shouldExit(true, true, null, "AdminHome"))
        assertTrue(PrivilegedScreenPolicy.shouldExit(false, false, null, "AdminGalleryFragment"))
    }

    @Test fun unchangedRoleDoesNotClosePublicScreensButEveryRoleChangeRefreshesNavigation() {
        for (screen in listOf(
            "com.cabgon.blackhawk.ui.fragments.AiQueryFragment",
            "com.cabgon.blackhawk.ui.gallery.GalleryFragment",
            "com.cabgon.blackhawk.ui.gallery.GalleryViewerFragment",
            "com.cabgon.blackhawk.ui.enruta.EnRutaDetailFragment",
            "com.cabgon.blackhawk.content.generalities.GeneralitiesFragment"
        )) {
            assertFalse(screen, PrivilegedScreenPolicy.shouldExit(false, false, screen, null))
            assertTrue(screen, PrivilegedScreenPolicy.shouldExit(true, true, screen, null))
        }
        assertFalse(PrivilegedScreenPolicy.isPrivileged("com.cabgon.blackhawk.ui.administrator.PublicFragment", null))
        assertFalse(PrivilegedScreenPolicy.shouldExit(false, true, null, null))
    }

    @Test fun publicViewerCannotReturnToAnAdministrativeScreenAfterARoleChange() {
        val viewer = "com.cabgon.blackhawk.ui.gallery.GalleryViewerFragment"
        // The removed admin fragment may not be returned by FragmentManager.fragments.
        assertTrue(PrivilegedScreenPolicy.shouldExit(true, true, viewer, null))
        assertFalse(PrivilegedScreenPolicy.shouldExit(false, false, viewer, null))
        assertTrue(PrivilegedScreenPolicy.shouldExit(true, true, null, null))
    }
}
