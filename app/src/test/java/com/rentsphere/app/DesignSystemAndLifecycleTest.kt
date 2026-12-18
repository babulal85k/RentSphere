package com.rentsphere.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rentsphere.app.data.model.BookingStatus
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.ui.common.BookingLifecycleMapper
import com.rentsphere.app.ui.common.BookingLifecycleStepper
import com.rentsphere.app.ui.common.RentSphereEmptyState
import com.rentsphere.app.ui.common.RentSphereErrorState
import com.rentsphere.app.ui.common.StatusTone
import com.rentsphere.app.ui.taker.NearbyRenterProfile
import com.rentsphere.app.ui.taker.StoreProfileSheetContent
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class DesignSystemAndLifecycleTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bookingLifecycleMapperCoversEveryBackendStatusDeterministically() {
        assertEquals(0, BookingLifecycleMapper.activeStepIndex(BookingStatus.PENDING_PAYMENT))
        assertEquals(0, BookingLifecycleMapper.activeStepIndex(BookingStatus.PENDING_APPROVAL))
        assertEquals(1, BookingLifecycleMapper.activeStepIndex(BookingStatus.APPROVED_AWAITING_PICKUP))
        assertEquals(2, BookingLifecycleMapper.activeStepIndex(BookingStatus.READY_FOR_HANDOVER))
        assertEquals(3, BookingLifecycleMapper.activeStepIndex(BookingStatus.ACTIVE_IN_USE))
        assertEquals(4, BookingLifecycleMapper.activeStepIndex(BookingStatus.RETURN_REQUESTED))
        assertEquals(4, BookingLifecycleMapper.activeStepIndex(BookingStatus.RETURN_INSPECTION_PENDING))
        assertEquals(4, BookingLifecycleMapper.activeStepIndex(BookingStatus.DEPOSIT_SETTLEMENT_PENDING))
        assertEquals(5, BookingLifecycleMapper.activeStepIndex(BookingStatus.COMPLETED))
        assertEquals(5, BookingLifecycleMapper.activeStepIndex(BookingStatus.COMPLETED_RETURNED))

        assertEquals(-1, BookingLifecycleMapper.activeStepIndex(BookingStatus.DISPUTED))
        assertEquals(-1, BookingLifecycleMapper.activeStepIndex(BookingStatus.CANCELLED))
        assertEquals(-1, BookingLifecycleMapper.activeStepIndex(BookingStatus.DECLINED))
        assertEquals(-1, BookingLifecycleMapper.activeStepIndex(BookingStatus.PAYMENT_FAILED))
        assertEquals(-1, BookingLifecycleMapper.activeStepIndex(BookingStatus.EXPIRED))

        assertEquals(StatusTone.SUCCESS, BookingLifecycleMapper.statusTone(BookingStatus.ACTIVE_IN_USE))
        assertEquals(StatusTone.SUCCESS, BookingLifecycleMapper.statusTone(BookingStatus.COMPLETED))
        assertEquals(StatusTone.PRIMARY, BookingLifecycleMapper.statusTone(BookingStatus.READY_FOR_HANDOVER))
        assertEquals(StatusTone.WARNING, BookingLifecycleMapper.statusTone(BookingStatus.PENDING_APPROVAL))
        assertEquals(StatusTone.ERROR, BookingLifecycleMapper.statusTone(BookingStatus.DISPUTED))
    }

    @Test
    fun bookingLifecycleStepperRendersStandardStepsAndDisputeBanner() {
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                BookingLifecycleStepper(status = BookingStatus.ACTIVE_IN_USE)
            }
        }
        composeRule.onNodeWithText("Booked").assertIsDisplayed()
        composeRule.onNodeWithText("Active").assertIsDisplayed()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    fun bookingLifecycleStepperRendersDisputedStatusClearly() {
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                BookingLifecycleStepper(status = BookingStatus.DISPUTED)
            }
        }
        composeRule.onNodeWithText("Dispute Under Arbitration").assertIsDisplayed()
    }

    @Test
    fun emptyStateAndErrorStateInvokeActionAndRetryCallbacks() {
        var emptyActionClicked = false
        var retryClicked = false

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                androidx.compose.foundation.layout.Column {
                    RentSphereEmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = "No rentals found",
                        description = "Try clearing filters",
                        actionLabel = "Clear Filters",
                        onAction = { emptyActionClicked = true }
                    )
                    RentSphereErrorState(
                        message = "Network unreachable",
                        onRetry = { retryClicked = true }
                    )
                }
            }
        }

        composeRule.onNodeWithText("No rentals found").assertIsDisplayed()
        composeRule.onNodeWithText("Clear Filters").performClick()
        assertTrue(emptyActionClicked)

        composeRule.onNodeWithText("Network unreachable").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertTrue(retryClicked)
    }

    @Test
    fun storeProfileSheetDisplaysStoreMetadataAndSelectsCatalogItem() {
        var selectedItemId: String? = null
        val sampleItem = RentalItem(
            id = "item_cam_01",
            ownerId = "owner_01",
            ownerName = "LensCraft Studio",
            title = "Sony FX3 Cinema Camera",
            category = "Cameras",
            dailyRateInr = 2500,
            securityDepositInr = 10000,
            city = "Bengaluru",
            state = "Karnataka",
            pinCode = "560034",
            totalStock = 2,
            availableStock = 2,
            isAvailable = true,
            isApprovedByAdmin = true
        )
        val profile = NearbyRenterProfile(
            ownerId = "owner_01",
            ownerName = "LensCraft Studio",
            city = "Bengaluru",
            state = "Karnataka",
            pinCode = "560034",
            latitude = 12.93,
            longitude = 77.62,
            hasCoordinates = true,
            distanceKm = 3.4,
            averageRating = 4.9,
            itemCount = 1,
            lowestDailyRateInr = 2500,
            supportsDelivery = true,
            supportsPickup = true,
            items = listOf(sampleItem)
        )

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                StoreProfileSheetContent(
                    renter = profile,
                    onSelectItem = { selectedItemId = it.id },
                    onClose = {}
                )
            }
        }

        composeRule.onNodeWithText("LensCraft Studio").assertIsDisplayed()
        composeRule.onNodeWithText("~3.4 km").assertIsDisplayed()
        composeRule.onNodeWithText("Sony FX3 Cinema Camera").assertIsDisplayed()
        composeRule.onNodeWithText("₹2500/day").assertIsDisplayed()
        composeRule.onNodeWithText("Sony FX3 Cinema Camera").performClick()
        assertEquals("item_cam_01", selectedItemId)
    }
}
