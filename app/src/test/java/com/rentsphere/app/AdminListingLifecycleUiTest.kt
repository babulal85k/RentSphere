package com.rentsphere.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.rentsphere.app.data.model.ListingLifecycleSummary
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.ui.admin.AdminListingModerationModule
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
class AdminListingLifecycleUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val approvedItem = RentalItem(
        id = "itm_approved",
        title = "Sony A7 IV Camera",
        category = "Cameras",
        ownerName = "Rohan Studio",
        city = "Bengaluru",
        dailyRateInr = 1500,
        securityDepositInr = 5000,
        isApprovedByAdmin = true,
        isAvailable = true,
        moderationStatus = "APPROVED",
        inventoryStatus = "ACTIVE"
    )

    private val suspendedItem = RentalItem(
        id = "itm_suspended",
        title = "DJI Mini 4 Pro",
        category = "Drones",
        ownerName = "Aero Gear",
        city = "Mumbai",
        dailyRateInr = 1800,
        securityDepositInr = 6000,
        isApprovedByAdmin = false,
        isAvailable = false,
        moderationStatus = "SUSPENDED",
        moderationReason = "Pending blade safety check",
        inventoryStatus = "INACTIVE"
    )

    private val archivedItem = RentalItem(
        id = "itm_archived",
        title = "Canon 5D Legacy",
        category = "Cameras",
        ownerName = "Lens Hub",
        city = "Delhi",
        dailyRateInr = 900,
        securityDepositInr = 3000,
        isApprovedByAdmin = false,
        isAvailable = false,
        moderationStatus = "ARCHIVED",
        inventoryStatus = "ARCHIVED"
    )

    @Test
    fun adminListingModule_showsExplicitLifecycleActionsAndStatusBadgesInsteadOfRemove() {
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                AdminListingModerationModule(
                    items = listOf(approvedItem, suspendedItem, archivedItem),
                    searchQuery = "",
                    canModerate = true,
                    onInspectItem = {},
                    onApproveItem = {},
                    onRejectItem = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Ambiguous "Remove" button must no longer exist
        assertEquals(0, composeRule.onAllNodesWithText("Remove").fetchSemanticsNodes().size)

        // Status badges displayed accurately
        composeRule.onNodeWithText("Approved").assertIsDisplayed()
        composeRule.onNodeWithText("Suspended").assertIsDisplayed()
        composeRule.onNodeWithText("Archived").assertIsDisplayed()

        // Explicit lifecycle actions exist
        composeRule.onNodeWithTag("listing_suspend_itm_approved").assertIsDisplayed()
        composeRule.onNodeWithTag("listing_archive_itm_approved").assertIsDisplayed()
        composeRule.onNodeWithTag("listing_delete_itm_approved").assertIsDisplayed()
        composeRule.onNodeWithTag("listing_reactivate_itm_suspended").assertIsDisplayed()
    }

    @Test
    fun permanentDelete_displaysBlockerCountsAndAllowsViewingRelatedRecordsOrSuspending() {
        var viewedBookingsForId: String? = null
        var suspendedId: String? = null
        var suspendReasonCaptured = ""

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                AdminListingModerationModule(
                    items = listOf(approvedItem),
                    searchQuery = "",
                    canModerate = true,
                    canViewBookings = true,
                    canViewDisputes = true,
                    onInspectItem = {},
                    onApproveItem = {},
                    onRejectItem = {},
                    onLoadListingLifecycleSummary = {
                        Result.success(
                            ListingLifecycleSummary(
                                itemId = approvedItem.id,
                                activeBookingsCount = 2,
                                pendingRequestsCount = 1,
                                openDisputesCount = 1,
                                outstandingSettlementsCount = 1,
                                canPermanentlyDelete = false,
                                recommendedAction = "SUSPEND",
                                summaryReason = "Permanent deletion blocked: 2 active booking(s), 1 pending request(s), 1 open dispute(s), 1 outstanding settlement(s)."
                            )
                        )
                    },
                    onSuspendItem = { item, reason ->
                        suspendedId = item.id
                        suspendReasonCaptured = reason
                        Result.success(Unit)
                    },
                    onViewRelatedBookings = { viewedBookingsForId = it.id }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listing_delete_itm_approved").performClick()
        composeRule.waitForIdle()

        // Shows exact structured blocker counts
        composeRule.onNodeWithTag("listing_deletion_blockers_card").assertIsDisplayed()
        composeRule.onNodeWithText("• Active bookings: 2").assertIsDisplayed()
        composeRule.onNodeWithText("• Pending requests: 1").assertIsDisplayed()
        composeRule.onNodeWithText("• Open disputes: 1").assertIsDisplayed()
        composeRule.onNodeWithText("• Outstanding settlements: 1").assertIsDisplayed()

        // Switch directly to Suspend Instead and verify audit reason enforcement
        composeRule.onNodeWithTag("listing_blocker_suspend_instead").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listing_lifecycle_confirm_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("listing_lifecycle_reason_input")
            .performTextInput("Suspending pending active rental safety review")
        composeRule.onNodeWithTag("listing_lifecycle_confirm_btn").performClick()
        composeRule.waitForIdle()

        assertEquals(approvedItem.id, suspendedId)
        assertTrue(suspendReasonCaptured.contains("safety review"))

        // Re-open Permanent Delete to verify View Bookings navigation action
        composeRule.onNodeWithTag("listing_delete_itm_approved").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listing_blocker_view_bookings").performClick()
        composeRule.waitForIdle()
        assertEquals(approvedItem.id, viewedBookingsForId)
    }
}
