package com.rentsphere.app

import com.rentsphere.app.data.model.BookingPricingSnapshot
import com.rentsphere.app.data.model.BookingStatus
import com.rentsphere.app.data.model.GeoScope
import com.rentsphere.app.data.model.IndianPinCodeDirectory
import com.rentsphere.app.data.model.ProductServiceabilityEngine
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.ServiceabilityStatus
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RentalModelsAndDomainTest {

    @Test
    fun dualRoleSingleUidSwitchesEffectiveRoleCleanly() {
        val baseUser = UserProfile(
            uid = "user_dual_001",
            fullName = "Arjun Rao",
            email = "arjun@example.com",
            role = UserRole.TAKER,
            activeRole = "TAKER",
            borrowerEnabled = true,
            renterEnabled = true
        )
        assertFalse(baseUser.isGuest)
        assertEquals(UserRole.TAKER, baseUser.effectiveRole)

        val switchedToOwner = baseUser.copy(activeRole = "RENTER")
        assertEquals("user_dual_001", switchedToOwner.uid)
        assertEquals(UserRole.RENTER, switchedToOwner.effectiveRole)

        // Admin role cannot be downgraded by activeRole string alone
        val adminUser = baseUser.copy(role = UserRole.ADMIN, activeRole = "TAKER")
        assertEquals(UserRole.ADMIN, adminUser.effectiveRole)
    }

    @Test
    fun guestProfileIsDetectedAndUnprivileged() {
        val guest = UserProfile.guest()
        assertTrue(guest.isGuest)
        assertEquals("", guest.uid)
        assertEquals(UserRole.TAKER, guest.effectiveRole)
        assertTrue(guest.borrowerEnabled)
        assertFalse(guest.renterEnabled)
    }

    @Test
    fun kycNumberMaskingNeverExposesPlaintextId() {
        val userWithRawId = UserProfile(
            uid = "u_kyc",
            kycDocumentNumber = "1234 5678 9012"
        )
        assertEquals("XXXXXXXX9012", userWithRawId.maskedKycNumber)
        assertFalse(userWithRawId.maskedKycNumber.contains("1234"))

        val userWithPreMasked = UserProfile(
            uid = "u_kyc_2",
            kycDocumentNumberMasked = "XXXXXX1234"
        )
        assertEquals("XXXXXX1234", userWithPreMasked.maskedKycNumber)
    }

    @Test
    fun bookingStatusCompletedCompatibilityIncludesLegacyReturnedState() {
        assertTrue(BookingStatus.COMPLETED.isCompletedState)
        assertTrue(BookingStatus.COMPLETED_RETURNED.isCompletedState)
        assertFalse(BookingStatus.ACTIVE_IN_USE.isCompletedState)
        assertFalse(BookingStatus.DEPOSIT_SETTLEMENT_PENDING.isCompletedState)
        assertFalse(BookingStatus.DISPUTED.isCompletedState)
    }

    @Test
    fun pricingSnapshotResolvesCanonicalAndLegacyPaiseFields() {
        val canonical = BookingPricingSnapshot(
            rentalChargePaise = 300_000L,
            securityDepositPaise = 200_000L,
            deliveryFeePaise = 15_000L,
            taxesPaise = 54_000L,
            discountsPaise = 10_000L,
            grandTotalPaise = 559_000L
        )
        assertEquals(54_000L, canonical.effectiveTaxesPaise)
        assertEquals(10_000L, canonical.effectiveDiscountsPaise)
        assertEquals(559_000L, canonical.effectiveGrandTotalPaise)
        assertEquals(5590.0, canonical.totalAmountInr, 0.001)

        val legacy = BookingPricingSnapshot(
            rentalChargePaise = 100_000L,
            taxPaise = 18_000L,
            discountPaise = 5_000L,
            totalAmountPaise = 113_000L
        )
        assertEquals(18_000L, legacy.effectiveTaxesPaise)
        assertEquals(5_000L, legacy.effectiveDiscountsPaise)
        assertEquals(113_000L, legacy.effectiveGrandTotalPaise)
    }

    @Test
    fun serviceabilityEvaluatorEnforcesStockPinCoverageAndMissingCoordinateSafety() {
        val item = RentalItem(
            id = "item_cam_1",
            title = "Sony A7 IV",
            isAvailable = true,
            inventoryStatus = "ACTIVE",
            totalStock = 3,
            underMaintenanceStock = 1,
            damagedUnavailableStock = 0,
            latitude = 19.0760,
            longitude = 72.8777,
            allowVendorDelivery = true,
            allowCustomerPickup = true,
            allowCourierDelivery = false,
            serviceablePinCodes = listOf("400001", "400002"),
            maxVendorDeliveryDistanceKm = 15.0,
            vendorDeliveryFeeInr = 199
        )

        // Deliverable by serviceable PIN
        val deliverable = ProductServiceabilityEngine.evaluate(
            item = item,
            customerPin = "400001",
            customerLat = 19.0800,
            customerLon = 72.8800,
            activeCommittedUnits = 1
        )
        assertEquals(ServiceabilityStatus.DELIVERABLE, deliverable.status)
        assertEquals(1, deliverable.availableQuantity)

        // Out-of-stock when all usable units (3 - 1 = 2) are committed
        val outOfStock = ProductServiceabilityEngine.evaluate(
            item = item,
            customerPin = "400001",
            customerLat = 19.0800,
            customerLon = 72.8800,
            activeCommittedUnits = 2
        )
        assertEquals(ServiceabilityStatus.UNAVAILABLE, outOfStock.status)
        assertEquals(0, outOfStock.availableQuantity)

        // Missing coordinates with pickup disabled must return UNKNOWN, never DELIVERABLE
        val unknownCoordsItem = item.copy(
            latitude = 0.0,
            longitude = 0.0,
            serviceablePinCodes = emptyList(),
            allowCustomerPickup = false,
            maxSupportedScope = GeoScope.HYPER_LOCAL
        )
        val unknownResult = ProductServiceabilityEngine.evaluate(
            item = unknownCoordsItem,
            customerPin = "110001",
            customerLat = 0.0,
            customerLon = 0.0
        )
        assertEquals(ServiceabilityStatus.UNKNOWN, unknownResult.status)
        assertFalse(unknownResult.isDeliverable)
    }

    @Test
    fun indianPinDirectoryResolvesPanIndiaLocationsBeyondDefaultPin() {
        val mumbai = IndianPinCodeDirectory.lookup("400001")
        val delhi = IndianPinCodeDirectory.lookup("110001")
        val kolkata = IndianPinCodeDirectory.lookup("700001")
        assertNotNull(mumbai)
        assertNotNull(delhi)
        assertNotNull(kolkata)
        assertEquals("Maharashtra", mumbai?.state)
        assertEquals("Delhi", delhi?.state)
        assertEquals("West Bengal", kolkata?.state)
    }
}
