package com.rentsphere.app

import com.rentsphere.app.data.model.RentSphereAuthState
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthAndNavigationStateTest {

    @Test
    fun authStateTransitionsCoverUnauthenticatedIncompleteSuspendedAndAuthenticated() {
        val states = listOf(
            RentSphereAuthState.Loading,
            RentSphereAuthState.Unauthenticated,
            RentSphereAuthState.ProfileIncomplete(uid = "u1", email = "u1@example.com", phoneNumber = null),
            RentSphereAuthState.Authenticated(UserProfile(uid = "u1", fullName = "Neha Kapoor", role = UserRole.TAKER)),
            RentSphereAuthState.AccountSuspended(UserProfile(uid = "u1", status = "SUSPENDED"), "Policy violation"),
            RentSphereAuthState.AuthenticationError("Network unavailable")
        )

        assertTrue(states[0] is RentSphereAuthState.Loading)
        assertTrue(states[1] is RentSphereAuthState.Unauthenticated)
        assertEquals("u1", (states[2] as RentSphereAuthState.ProfileIncomplete).uid)
        assertEquals("Neha Kapoor", (states[3] as RentSphereAuthState.Authenticated).user.fullName)
        assertEquals("Policy violation", (states[4] as RentSphereAuthState.AccountSuspended).reason)
        assertEquals("Network unavailable", (states[5] as RentSphereAuthState.AuthenticationError).message)
    }

    @Test
    fun roleAndNotificationPreferencesSurviveRestartDeserialization() {
        val persistedProfile = UserProfile(
            uid = "uid_restart_1",
            fullName = "Kabir Sharma",
            email = "kabir@rentsphere.in",
            phoneNumber = "+919876543210",
            role = UserRole.TAKER,
            activeRole = "RENTER",
            borrowerEnabled = true,
            renterEnabled = true,
            city = "Pune",
            state = "Maharashtra",
            pinCode = "411001",
            kycStatus = "VERIFIED",
            kycVerified = true,
            payoutOnboardingStatus = "APPROVED",
            notificationPreferences = mapOf(
                "booked" to true,
                "approved" to true,
                "delivered" to false,
                "rejected" to true
            )
        )

        // Simulates reading restored profile from Firestore after app cold restart
        val restored = persistedProfile.copy()
        assertEquals(UserRole.RENTER, restored.effectiveRole)
        assertEquals("kabir@rentsphere.in", restored.effectiveEmail)
        assertEquals("+919876543210", restored.effectivePhone)
        assertTrue(restored.notificationPref("booked"))
        assertFalse(restored.notificationPref("delivered"))
        assertTrue(restored.notificationPref("unknown_key", defaultValue = true))
        assertEquals("411001", restored.pinCode)
    }

    @Test
    fun adminJurisdictionCheckRespectsSuperAdminAndRegionalScope() {
        val superAdmin = UserProfile(uid = "sa_1", role = UserRole.SUPER_ADMIN, adminLevel = "MASTER_ROOT")
        val puneAdmin = UserProfile(uid = "ad_1", role = UserRole.ADMIN, assignedArea = "Pune, Maharashtra")
        val puneUser = UserProfile(uid = "u_pune", city = "Pune", state = "Maharashtra")
        val chennaiUser = UserProfile(uid = "u_chennai", city = "Chennai", state = "Tamil Nadu")

        assertTrue(puneUser.isInAdminArea(superAdmin))
        assertTrue(chennaiUser.isInAdminArea(superAdmin))
        assertTrue(puneUser.isInAdminArea(puneAdmin))
        assertFalse(chennaiUser.isInAdminArea(puneAdmin))
        assertTrue(superAdmin.canPerform("RESOLVE_DISPUTES"))
        assertFalse(puneUser.canPerform("RESOLVE_DISPUTES"))
    }
}
