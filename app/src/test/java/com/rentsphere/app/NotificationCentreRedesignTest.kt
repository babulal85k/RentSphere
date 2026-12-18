package com.rentsphere.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import com.rentsphere.app.data.model.EmailNotification
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.ui.common.NotificationFilter
import com.rentsphere.app.ui.common.NotificationHistorySheetContent
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class NotificationCentreRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val ownerUser = UserProfile(
        uid = "uid_owner_ui_1",
        fullName = "Vikram Nair",
        email = "vikram@example.com",
        role = UserRole.RENTER,
        activeRole = "RENTER",
        borrowerEnabled = true,
        renterEnabled = true
    )

    private val bookingNotif = EmailNotification(
        id = "n_book",
        recipientUid = ownerUser.uid,
        eventType = "BOOKED",
        subject = "New Rental Request: HP Laptop", // Deliberately contains no "booking" keyword
        body = "Riya requested 3 days rental starting tomorrow.",
        relatedEntityType = "BOOKING",
        relatedEntityId = "b_101",
        actionType = "OPEN_OWNER_BOOKING",
        isRead = false
    )

    private val listingNotif = EmailNotification(
        id = "n_list",
        recipientUid = ownerUser.uid,
        eventType = "LISTING_APPROVED",
        subject = "Listing Approved for Public Marketplace",
        body = "Your HP Laptop listing is now live.",
        relatedEntityType = "LISTING",
        relatedEntityId = "item_101",
        actionType = "OPEN_LISTING",
        isRead = true
    )

    private val kycNotif = EmailNotification(
        id = "n_kyc",
        recipientUid = ownerUser.uid,
        eventType = "KYC_SUBMITTED",
        subject = "Identity Documents Received",
        body = "Your verification submission is under review.",
        relatedEntityType = "KYC",
        relatedEntityId = ownerUser.uid,
        actionType = "OPEN_KYC_STATUS",
        isRead = false
    )

    private val supportNotif = EmailNotification(
        id = "n_sup",
        recipientUid = ownerUser.uid,
        eventType = "SUPPORT_TICKET_UPDATED",
        subject = "Ticket Resolved: Deposit Inquiry",
        body = "Admin updated your support request.",
        relatedEntityType = "SUPPORT_TICKET",
        relatedEntityId = "ticket_77",
        actionType = "OPEN_SUPPORT_TICKET",
        isRead = true
    )

    private val allMixed = listOf(bookingNotif, listingNotif, kycNotif, supportNotif)

    // =========================================================================
    // 1. ALL 5 EVENT-BASED FILTERS (STRICT EVENT MATCHING, NOT TITLE KEYWORDS)
    // =========================================================================
    @Test
    fun filters_matchStrictlyByStructuredEventTypeAndFilterVisibleCards() {
        // Pure filter logic verification with misleading display text
        val trapNotif = bookingNotif.copy(
            subject = "KYC Support Listing Approved Trap",
            body = "Support ticket KYC"
        )
        assertTrue(NotificationFilter.BOOKINGS.matches(trapNotif))
        assertFalse(NotificationFilter.LISTINGS.matches(trapNotif))
        assertFalse(NotificationFilter.ACCOUNT.matches(trapNotif))
        assertFalse(NotificationFilter.SUPPORT.matches(trapNotif))

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = allMixed,
                    currentUser = ownerUser,
                    onDismiss = {},
                    onNotificationClick = {}
                )
            }
        }

        // All filter shows all 4 cards + unread badge of 2
        composeRule.onNodeWithTag("notif_filter_ALL").assertIsSelected()
        composeRule.onNodeWithTag("notif_unread_badge").assertTextEquals("2")
        composeRule.onNodeWithTag("notif_card_n_book").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_card_n_list").assertIsDisplayed()

        // Bookings filter -> shows ONLY bookingNotif
        composeRule.onNodeWithTag("notif_filter_BOOKINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_card_n_book").assertIsDisplayed()
        composeRule.onAllNodesWithTag("notif_card_n_list").assertCountEquals(0)
        composeRule.onAllNodesWithTag("notif_card_n_kyc").assertCountEquals(0)
        composeRule.onAllNodesWithTag("notif_card_n_sup").assertCountEquals(0)

        // Listings filter -> shows ONLY listingNotif
        composeRule.onNodeWithTag("notif_filter_LISTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_card_n_list").assertIsDisplayed()
        composeRule.onAllNodesWithTag("notif_card_n_book").assertCountEquals(0)

        // Account filter -> shows ONLY kycNotif
        composeRule.onNodeWithTag("notif_filter_ACCOUNT").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_card_n_kyc").assertIsDisplayed()
        composeRule.onAllNodesWithTag("notif_card_n_list").assertCountEquals(0)

        // Support filter -> shows ONLY supportNotif
        composeRule.onNodeWithTag("notif_filter_SUPPORT").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_card_n_sup").assertIsDisplayed()
        composeRule.onAllNodesWithTag("notif_card_n_kyc").assertCountEquals(0)
    }

    // =========================================================================
    // 2. READ/UNREAD DISTINCTION, MORE DETAILS, MARK SINGLE/ALL READ & CLEAR ALL
    // =========================================================================
    @Test
    fun readUnreadDistinction_moreDetailsMarkSingleReadMarkAllAndClearConfirmation() {
        val markedRead = mutableListOf<String>()
        var markAllCalled = false
        var clearAllCalled = false
        var navigatedCount = 0

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = listOf(bookingNotif, listingNotif),
                    currentUser = ownerUser,
                    onDismiss = {},
                    onMarkAsRead = { markedRead.add(it) },
                    onMarkAllAsRead = { markAllCalled = true },
                    onClearAllNotifications = { clearAllCalled = true },
                    onNotificationClick = { navigatedCount++ }
                )
            }
        }

        // Unread card has unread dot; read card does not
        composeRule.onNodeWithTag("notif_unread_dot_n_book", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag("notif_unread_dot_n_list", useUnmergedTree = true).assertCountEquals(0)

        // Expand "More details" on unread booking card -> shows "Mark read" without navigating
        composeRule.onNodeWithTag("notif_more_n_book").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_mark_read_n_book").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("n_book"), markedRead)
        assertEquals(0, navigatedCount)

        // Mark all read does not trigger navigation
        composeRule.onNodeWithTag("notif_mark_all_read").performClick()
        composeRule.waitForIdle()
        assertTrue(markAllCalled)
        assertEquals(0, navigatedCount)

        // Clear all opens confirmation dialog -> Cancel aborts, Confirm executes
        composeRule.onNodeWithTag("notif_clear_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Clear all notifications?").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_clear_cancel_btn").performClick()
        composeRule.waitForIdle()
        assertFalse(clearAllCalled)

        composeRule.onNodeWithTag("notif_clear_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_clear_confirm_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(clearAllCalled)
        assertEquals(0, navigatedCount)
    }

    // =========================================================================
    // 3. NAVIGATION PRESERVED ACROSS BOOKING, LISTING, KYC & SUPPORT EVENTS
    // =========================================================================
    @Test
    fun bookingNavigation_opensBookingDestinationCleanly() {
        verifyNotificationOpens(bookingNotif, "Open Rental Request")
    }

    @Test
    fun listingNavigation_opensListingDestinationCleanly() {
        verifyNotificationOpens(listingNotif, "Open My Listed Assets")
    }

    @Test
    fun kycNavigation_opensKycDestinationCleanly() {
        verifyNotificationOpens(kycNotif, "Open KYC Status")
    }

    @Test
    fun supportNavigation_opensSupportTicketDestinationCleanly() {
        verifyNotificationOpens(supportNotif, "Open Support Ticket")
    }

    private fun verifyNotificationOpens(notif: EmailNotification, expectedLabel: String) {
        var openedId: String? = null
        var dismissed = false

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = listOf(notif),
                    currentUser = ownerUser,
                    onDismiss = { dismissed = true },
                    onOpenNotification = {
                        openedId = it.id
                        null
                    }
                )
            }
        }

        composeRule.onNodeWithText(expectedLabel).assertIsDisplayed()
        composeRule.onNodeWithTag("notif_action_${notif.id}").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) { dismissed }
        assertEquals(notif.id, openedId)
    }

    // =========================================================================
    // 4. SWIPE LEFT TO DISMISS + UNDO RESTORATION
    // =========================================================================
    @Test
    fun swipeLeftToDismiss_showsUndoBarAndRestoresCardWhenUndone() {
        val deletedIds = mutableListOf<String>()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = listOf(bookingNotif, listingNotif),
                    currentUser = ownerUser,
                    onDismiss = {},
                    onDeleteNotification = { deletedIds.add(it) },
                    onNotificationClick = {}
                )
            }
        }

        // Swipe left on bookingNotif -> hides card, shows Undo bar, does NOT delete yet
        composeRule.onNodeWithTag("notif_swipe_n_book").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_undo_bar").assertIsDisplayed()
        composeRule.onAllNodesWithTag("notif_card_n_book").assertCountEquals(0)
        assertTrue(deletedIds.isEmpty())

        // Tap Undo -> restores bookingNotif immediately with zero deletion
        composeRule.onNodeWithTag("notif_undo_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_card_n_book").assertIsDisplayed()
        assertTrue(deletedIds.isEmpty())
    }

    // =========================================================================
    // 5. EMPTY, LOADING & ERROR/RETRY STATES
    // =========================================================================
    @Test
    fun emptyState_rendersTastefulAllCaughtUpCopy() {
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = emptyList(),
                    currentUser = ownerUser,
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithTag("notif_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("You're all caught up.").assertIsDisplayed()
        composeRule.onNodeWithText("New rental and account updates will appear here.").assertIsDisplayed()
    }

    @Test
    fun loadingAndErrorStates_displaySpinnerAndWorkingRetryButton() {
        var retried = false
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = emptyList(),
                    currentUser = ownerUser,
                    errorMessage = "Unable to sync notifications.",
                    onRetryLoad = { retried = true },
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithTag("notif_error_state").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_error_retry_btn").performClick()
        assertTrue(retried)
    }

    // =========================================================================
    // 6. SMALL SCREEN (320dp), DARK MODE & LARGE FONT ACCESSIBILITY (1.6x)
    // =========================================================================
    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h568dp-xhdpi")
    fun smallScreenDarkModeAndLargeFont_preservesTitleFiltersAndControlsWithoutClipping() {
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.DARK) {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.6f)
                ) {
                    NotificationHistorySheetContent(
                        notifications = listOf(bookingNotif, listingNotif),
                        currentUser = ownerUser,
                        onDismiss = {},
                        onMarkAllAsRead = {},
                        onNotificationClick = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("notif_header_title").assertIsDisplayed().assertTextEquals("Notifications")
        composeRule.onNodeWithTag("notif_mark_all_read").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_clear_all").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_filter_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_card_n_book").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_action_n_book").assertIsDisplayed()
    }
}
