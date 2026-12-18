package com.rentsphere.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rentsphere.app.data.model.BookingRequest
import com.rentsphere.app.data.model.BookingStatus
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.ui.roles.RenterStudioScreen
import com.rentsphere.app.ui.taker.TakerHomeScreen
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class BookingVisibilityAndParserTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val borrowerUser = UserProfile(
        uid = "borrower_vis_1",
        fullName = "Aarav Sharma",
        email = "aarav@rentsphere.test",
        role = UserRole.TAKER,
        activeRole = "TAKER",
        borrowerEnabled = true,
        city = "Bengaluru",
        state = "Karnataka",
        pinCode = "560001"
    )

    private val ownerUser = UserProfile(
        uid = "owner_vis_1",
        fullName = "Vikram Studio",
        email = "vikram@rentsphere.test",
        role = UserRole.RENTER,
        activeRole = "RENTER",
        borrowerEnabled = true,
        renterEnabled = true,
        kycVerified = true,
        kycStatus = "VERIFIED",
        city = "Bengaluru",
        state = "Karnataka",
        pinCode = "560001"
    )

    private val mixedBookings = listOf(
        BookingRequest(
            id = "b_pending",
            itemId = "i1",
            itemTitle = "Sony FX3 Pending",
            takerId = borrowerUser.uid,
            takerName = borrowerUser.fullName,
            ownerId = ownerUser.uid,
            status = BookingStatus.PENDING_APPROVAL,
            durationDays = 2,
            rentalSubtotalInr = 4400
        ),
        BookingRequest(
            id = "b_return",
            itemId = "i2",
            itemTitle = "DJI Mavic Return",
            takerId = borrowerUser.uid,
            takerName = borrowerUser.fullName,
            ownerId = ownerUser.uid,
            status = BookingStatus.RETURN_REQUESTED,
            durationDays = 3,
            rentalSubtotalInr = 5400
        ),
        BookingRequest(
            id = "b_completed",
            itemId = "i3",
            itemTitle = "Rode Mic Completed",
            takerId = borrowerUser.uid,
            takerName = borrowerUser.fullName,
            ownerId = ownerUser.uid,
            status = BookingStatus.COMPLETED,
            durationDays = 1,
            rentalSubtotalInr = 800
        ),
        BookingRequest(
            id = "b_declined",
            itemId = "i4",
            itemTitle = "Godox Light Declined",
            takerId = borrowerUser.uid,
            takerName = borrowerUser.fullName,
            ownerId = ownerUser.uid,
            status = BookingStatus.DECLINED,
            durationDays = 1,
            rentalSubtotalInr = 600
        )
    )

    @Test
    fun borrowerMyBookings_showsAllStatusesIncludingPendingReturnCompletedDeclined_andSurfacesErrors() {
        var retried = false
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                TakerHomeScreen(
                    user = borrowerUser,
                    allItems = emptyList(),
                    userBookings = mixedBookings,
                    notifications = emptyList(),
                    reviewsForItem = { emptyList() },
                    onBookItem = { _, _, _, _, _ -> },
                    onSubmitReview = { _, _, _ -> },
                    onSubmitTicket = { _, _, _ -> },
                    bookingsLoading = false,
                    bookingsError = "Permission denied while loading bookings.",
                    onRetryLoadBookings = { retried = true },
                    onLogout = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Switch to Bookings bottom nav tab
        composeRule.onNodeWithText("Bookings").performClick()
        composeRule.waitForIdle()

        // Filter counts include all 4 bookings across Pending, Returns, Completed, Declined
        composeRule.onNodeWithText("All (4)").assertIsDisplayed()
        composeRule.onNodeWithText("Pending (1)").assertIsDisplayed()
        // Error banner is explicitly shown (never silently hidden as "No Bookings Yet")
        composeRule.onNodeWithText("Permission denied while loading bookings.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertTrue(retried)
    }

    @Test
    fun ownerStudioBookings_countsModernCompletedAndReturnBookings_andSurfacesErrors() {
        var retried = false
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                RenterStudioScreen(
                    user = ownerUser,
                    incomingBookings = mixedBookings,
                    ownerItems = emptyList(),
                    notifications = emptyList(),
                    onPublishItem = { _, _, _, _, _, _, _ -> },
                    onApproveBooking = {},
                    onVerifyOtp = { _, _ -> },
                    bookingsLoading = false,
                    bookingsError = "Unable to load booking requests.",
                    onRetryLoadBookings = { retried = true },
                    onLogout = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Bookings & Delivery (4)").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("All (4)").assertIsDisplayed()
        composeRule.onNodeWithText("Pending (1)").assertIsDisplayed()
        composeRule.onNodeWithText("Could not load booking requests").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertTrue(retried)
    }
}
