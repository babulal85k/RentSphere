package com.rentsphere.app

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rentsphere.app.data.model.BookingRequest
import com.rentsphere.app.data.model.BookingStatus
import com.rentsphere.app.data.model.EmailNotification
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.SupportTicket
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.ui.common.BookingFocusSection
import com.rentsphere.app.ui.common.NotificationEntityLoader
import com.rentsphere.app.ui.common.NotificationHistorySheetContent
import com.rentsphere.app.ui.common.NotificationNavDestination
import com.rentsphere.app.ui.common.NotificationNavigationRouter
import com.rentsphere.app.ui.common.SafeFallbackDestination
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import com.rentsphere.app.util.DeviceNotificationHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class NotificationNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val borrowerUser = UserProfile(
        uid = "uid_borrower_1",
        fullName = "Riya Sharma",
        email = "riya@example.com",
        role = UserRole.TAKER,
        activeRole = "TAKER",
        borrowerEnabled = true,
        renterEnabled = false
    )

    private val dualRoleOwnerUser = UserProfile(
        uid = "uid_owner_1",
        fullName = "Karan Verma",
        email = "karan@example.com",
        role = UserRole.TAKER,
        activeRole = "TAKER", // Currently browsing as Borrower, also owns listings!
        borrowerEnabled = true,
        renterEnabled = true
    )

    private val strangerUser = UserProfile(
        uid = "uid_stranger_99",
        fullName = "Other User",
        email = "stranger@example.com",
        role = UserRole.TAKER,
        activeRole = "TAKER",
        borrowerEnabled = true,
        renterEnabled = true
    )

    private val adminUser = UserProfile(
        uid = "uid_admin_1",
        fullName = "Admin Operator",
        email = "admin@rentsphere.app",
        role = UserRole.ADMIN,
        activeRole = "ADMIN",
        adminPermissions = listOf("APPROVE_KYC", "MODERATE_ITEMS", "MANAGE_BOOKINGS", "SUPPORT_MANAGE")
    )

    private val sampleBooking = BookingRequest(
        id = "booking_hp_101",
        itemId = "item_hp_laptop",
        itemTitle = "HP Laptop",
        takerId = borrowerUser.uid,
        takerName = borrowerUser.fullName,
        ownerId = dualRoleOwnerUser.uid,
        status = BookingStatus.PENDING_APPROVAL,
        declineReason = "Item reserved for studio shoot"
    )

    private val sampleListing = RentalItem(
        id = "item_hp_laptop",
        ownerId = dualRoleOwnerUser.uid,
        ownerName = dualRoleOwnerUser.fullName,
        title = "HP Laptop",
        moderationStatus = "APPROVED",
        moderationReason = "Missing serial number photo",
        isApprovedByAdmin = true
    )

    private val sampleTicket = SupportTicket(
        id = "ticket_555",
        authorId = borrowerUser.uid,
        authorName = borrowerUser.fullName,
        subject = "Deposit refund timing",
        message = "When is deposit released?",
        status = "RESOLVED",
        resolutionNotes = "Refund processed to original payment method."
    )

    private fun fakeLoader(
        bookings: Map<String, BookingRequest> = mapOf(sampleBooking.id to sampleBooking),
        listings: Map<String, RentalItem> = mapOf(sampleListing.id to sampleListing),
        tickets: Map<String, SupportTicket> = mapOf(sampleTicket.id to sampleTicket),
        users: Map<String, UserProfile> = mapOf(borrowerUser.uid to borrowerUser, dualRoleOwnerUser.uid to dualRoleOwnerUser),
        throwPermissionDeniedForIds: Set<String> = emptySet()
    ) = object : NotificationEntityLoader {
        override suspend fun fetchBooking(bookingId: String): Result<BookingRequest?> =
            if (bookingId in throwPermissionDeniedForIds) Result.failure(SecurityException("PERMISSION_DENIED"))
            else Result.success(bookings[bookingId])

        override suspend fun fetchListing(itemId: String): Result<RentalItem?> =
            if (itemId in throwPermissionDeniedForIds) Result.failure(SecurityException("PERMISSION_DENIED"))
            else Result.success(listings[itemId])

        override suspend fun fetchSupportTicket(ticketId: String): Result<SupportTicket?> =
            if (ticketId in throwPermissionDeniedForIds) Result.failure(SecurityException("PERMISSION_DENIED"))
            else Result.success(tickets[ticketId])

        override suspend fun fetchUserProfile(uid: String): Result<UserProfile?> =
            if (uid in throwPermissionDeniedForIds) Result.failure(SecurityException("PERMISSION_DENIED"))
            else Result.success(users[uid])
    }

    // =========================================================================
    // 1. STRUCTURED ROUTING ACROSS ALL EVENT TYPES & ROLES (ZERO KEYWORD MATCH)
    // =========================================================================
    @Test
    fun structuredRouter_routesAllEventTypesCorrectlyByRoleIgnoringDisplayText() = runTest {
        val loader = fakeLoader()

        // BOOKED / NEW_BOOKING_REQUEST: Owner opens exact incoming booking even when activeRole == TAKER
        val bookedForOwner = EmailNotification(
            id = "n_booked_owner",
            recipientUid = dualRoleOwnerUser.uid,
            eventType = "BOOKED",
            subject = "Misleading KYC Support Ticket Text", // Must be ignored!
            body = "Listing rejected keyword trap",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id,
            actionType = "OPEN_OWNER_BOOKING"
        )
        val ownerDest = NotificationNavigationRouter.authorizeAndResolve(bookedForOwner, dualRoleOwnerUser, loader)
        assertTrue(ownerDest is NotificationNavDestination.OpenOwnerBooking)
        ownerDest as NotificationNavDestination.OpenOwnerBooking
        assertEquals(sampleBooking.id, ownerDest.bookingId)
        assertEquals(BookingFocusSection.INCOMING_REQUEST, ownerDest.focusSection)

        // BOOKED for Borrower -> opens exact borrower booking
        val bookedForBorrower = bookedForOwner.copy(id = "n_booked_b", recipientUid = borrowerUser.uid)
        val borrowerBookedDest = NotificationNavigationRouter.authorizeAndResolve(bookedForBorrower, borrowerUser, loader)
        assertTrue(borrowerBookedDest is NotificationNavDestination.OpenBorrowerBooking)
        assertEquals(sampleBooking.id, (borrowerBookedDest as NotificationNavDestination.OpenBorrowerBooking).bookingId)

        // BOOKING_APPROVED -> borrower booking detail
        val approvedNotif = EmailNotification(
            id = "n_app",
            recipientUid = borrowerUser.uid,
            eventType = "BOOKING_APPROVED",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id,
            actionType = "OPEN_BORROWER_BOOKING"
        )
        val appDest = NotificationNavigationRouter.authorizeAndResolve(approvedNotif, borrowerUser, loader)
        assertTrue(appDest is NotificationNavDestination.OpenBorrowerBooking)
        assertEquals(BookingFocusSection.DETAILS, (appDest as NotificationNavDestination.OpenBorrowerBooking).focusSection)

        // BOOKING_DECLINED -> borrower booking with decline reason focus
        val declinedNotif = approvedNotif.copy(id = "n_dec", eventType = "BOOKING_DECLINED")
        val decDest = NotificationNavigationRouter.authorizeAndResolve(declinedNotif, borrowerUser, loader)
        assertTrue(decDest is NotificationNavDestination.OpenBorrowerBooking)
        assertEquals(BookingFocusSection.DECLINE_REASON, (decDest as NotificationNavDestination.OpenBorrowerBooking).focusSection)

        // LISTING_APPROVED -> Owner My Listed Assets with exact item highlighted (even while in Borrower mode)
        val listingApproved = EmailNotification(
            id = "n_list_app",
            recipientUid = dualRoleOwnerUser.uid,
            eventType = "LISTING_APPROVED",
            relatedEntityType = "LISTING",
            relatedEntityId = sampleListing.id,
            actionType = "OPEN_LISTING"
        )
        val listAppDest = NotificationNavigationRouter.authorizeAndResolve(listingApproved, dualRoleOwnerUser, loader)
        assertTrue(listAppDest is NotificationNavDestination.OpenOwnerListing)
        listAppDest as NotificationNavDestination.OpenOwnerListing
        assertEquals(sampleListing.id, listAppDest.itemId)
        assertFalse(listAppDest.showRejectionReason)

        // LISTING_REJECTED -> Owner My Listed Assets with showRejectionReason = true
        val listingRejected = listingApproved.copy(
            id = "n_list_rej",
            eventType = "LISTING_REJECTED",
            actionType = "OPEN_LISTING_REJECTION"
        )
        val listRejDest = NotificationNavigationRouter.authorizeAndResolve(listingRejected, dualRoleOwnerUser, loader)
        assertTrue(listRejDest is NotificationNavDestination.OpenOwnerListing)
        assertTrue((listRejDest as NotificationNavDestination.OpenOwnerListing).showRejectionReason)

        // KYC_SUBMITTED / KYC_APPROVED / KYC_REJECTED: Customer -> OpenCustomerKyc, Admin -> OpenAdminKycReview
        val kycForCustomer = EmailNotification(
            id = "n_kyc_cust",
            recipientUid = borrowerUser.uid,
            eventType = "KYC_APPROVED",
            relatedEntityType = "KYC",
            relatedEntityId = borrowerUser.uid,
            actionType = "OPEN_KYC_STATUS"
        )
        val custKycDest = NotificationNavigationRouter.authorizeAndResolve(kycForCustomer, borrowerUser, loader)
        assertTrue(custKycDest is NotificationNavDestination.OpenCustomerKyc)

        val kycForAdmin = EmailNotification(
            id = "n_kyc_admin",
            recipientUid = adminUser.uid,
            eventType = "KYC_SUBMITTED",
            relatedEntityType = "KYC",
            relatedEntityId = borrowerUser.uid,
            actionType = "OPEN_KYC_REVIEW"
        )
        val adminKycDest = NotificationNavigationRouter.authorizeAndResolve(kycForAdmin, adminUser, loader)
        assertTrue(adminKycDest is NotificationNavDestination.OpenAdminKycReview)
        assertEquals(borrowerUser.uid, (adminKycDest as NotificationNavDestination.OpenAdminKycReview).targetUid)

        // RETURN_REQUESTED -> Owner return workflow
        val returnReq = EmailNotification(
            id = "n_ret_req",
            recipientUid = dualRoleOwnerUser.uid,
            eventType = "RETURN_REQUESTED",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id,
            actionType = "OPEN_RETURN_WORKFLOW"
        )
        val retReqDest = NotificationNavigationRouter.authorizeAndResolve(returnReq, dualRoleOwnerUser, loader)
        assertTrue(retReqDest is NotificationNavDestination.OpenOwnerBooking)
        assertEquals(BookingFocusSection.RETURN_WORKFLOW, (retReqDest as NotificationNavDestination.OpenOwnerBooking).focusSection)

        // RETURN_COMPLETED -> Borrower completed booking
        val returnComp = EmailNotification(
            id = "n_ret_comp",
            recipientUid = borrowerUser.uid,
            eventType = "RETURN_COMPLETED",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id
        )
        val retCompDest = NotificationNavigationRouter.authorizeAndResolve(returnComp, borrowerUser, loader)
        assertTrue(retCompDest is NotificationNavDestination.OpenBorrowerBooking)
        assertEquals(BookingFocusSection.COMPLETED, (retCompDest as NotificationNavDestination.OpenBorrowerBooking).focusSection)

        // SUPPORT_TICKET_UPDATED -> Customer & Admin exact ticket
        val ticketNotif = EmailNotification(
            id = "n_ticket",
            recipientUid = borrowerUser.uid,
            eventType = "SUPPORT_TICKET_UPDATED",
            relatedEntityType = "SUPPORT_TICKET",
            relatedEntityId = sampleTicket.id,
            actionType = "OPEN_SUPPORT_TICKET"
        )
        val custTicketDest = NotificationNavigationRouter.authorizeAndResolve(ticketNotif, borrowerUser, loader)
        assertTrue(custTicketDest is NotificationNavDestination.OpenSupportTicket)
        assertFalse((custTicketDest as NotificationNavDestination.OpenSupportTicket).isAdminView)
        assertEquals(sampleTicket.id, custTicketDest.ticketId)

        val adminTicketDest = NotificationNavigationRouter.authorizeAndResolve(
            ticketNotif.copy(recipientUid = adminUser.uid),
            adminUser,
            loader
        )
        assertTrue(adminTicketDest is NotificationNavDestination.OpenSupportTicket)
        assertTrue((adminTicketDest as NotificationNavDestination.OpenSupportTicket).isAdminView)
    }

    // =========================================================================
    // 2. SECURITY: UNAUTHORIZED ENTITY ID, CROSS-ACCOUNT SPOOFING & DELETED RECORDS
    // =========================================================================
    @Test
    fun structuredRouter_blocksUnauthorizedEntitiesAndHandlesDeletedRecordsSafely() = runTest {
        val loader = fakeLoader()

        // Cross-account recipient UID spoof blocked
        val foreignNotif = EmailNotification(
            id = "n_spoof",
            recipientUid = borrowerUser.uid,
            eventType = "BOOKING_APPROVED",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id
        )
        val spoofDest = NotificationNavigationRouter.authorizeAndResolve(foreignNotif, strangerUser, loader)
        assertTrue(spoofDest is NotificationNavDestination.Unavailable)

        // Stranger holding a booking ID they do NOT own or participate in is blocked
        val unauthorizedBooking = EmailNotification(
            id = "n_unauth_b",
            recipientUid = strangerUser.uid,
            eventType = "BOOKING_APPROVED",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id
        )
        val unauthBookingDest = NotificationNavigationRouter.authorizeAndResolve(unauthorizedBooking, strangerUser, loader)
        assertTrue(unauthBookingDest is NotificationNavDestination.Unavailable)

        // Stranger holding another owner's listing ID is blocked
        val unauthorizedListing = EmailNotification(
            id = "n_unauth_l",
            recipientUid = strangerUser.uid,
            eventType = "LISTING_APPROVED",
            relatedEntityType = "LISTING",
            relatedEntityId = sampleListing.id
        )
        val unauthListingDest = NotificationNavigationRouter.authorizeAndResolve(unauthorizedListing, strangerUser, loader)
        assertTrue(unauthListingDest is NotificationNavDestination.Unavailable)

        // Stranger holding another user's support ticket ID is blocked
        val unauthorizedTicket = EmailNotification(
            id = "n_unauth_t",
            recipientUid = strangerUser.uid,
            eventType = "SUPPORT_TICKET_UPDATED",
            relatedEntityType = "SUPPORT_TICKET",
            relatedEntityId = sampleTicket.id
        )
        val unauthTicketDest = NotificationNavigationRouter.authorizeAndResolve(unauthorizedTicket, strangerUser, loader)
        assertTrue(unauthTicketDest is NotificationNavDestination.Unavailable)

        // Deleted/missing booking returns Unavailable + safe fallback
        val missingBooking = EmailNotification(
            id = "n_missing_b",
            recipientUid = borrowerUser.uid,
            eventType = "BOOKING_APPROVED",
            relatedEntityType = "BOOKING",
            relatedEntityId = "deleted_booking_404"
        )
        val missingDest = NotificationNavigationRouter.authorizeAndResolve(missingBooking, borrowerUser, loader)
        assertTrue(missingDest is NotificationNavDestination.Unavailable)
        missingDest as NotificationNavDestination.Unavailable
        assertEquals(SafeFallbackDestination.BORROWER_BOOKINGS, missingDest.safeFallback)

        // Deleted/missing listing returns Unavailable + safe OWNER_LISTINGS fallback
        val missingListing = EmailNotification(
            id = "n_missing_l",
            recipientUid = dualRoleOwnerUser.uid,
            eventType = "LISTING_APPROVED",
            relatedEntityType = "LISTING",
            relatedEntityId = "deleted_item_404"
        )
        val missingListDest = NotificationNavigationRouter.authorizeAndResolve(missingListing, dualRoleOwnerUser, loader)
        assertTrue(missingListDest is NotificationNavDestination.Unavailable)
        assertEquals(
            SafeFallbackDestination.OWNER_LISTINGS,
            (missingListDest as NotificationNavDestination.Unavailable).safeFallback
        )
    }

    // =========================================================================
    // 3. FOREGROUND & BACKGROUND FCM INTENT EXTRACTION
    // =========================================================================
    @Test
    fun parseIntentPayload_supportsBothForegroundExtrasAndBackgroundFcmDataKeys() {
        // Foreground local notification Intent (EXTRA_* keys)
        val fgIntent = Intent().apply {
            putExtra(DeviceNotificationHelper.EXTRA_NOTIFICATION_ID, "notif_fg_1")
            putExtra(DeviceNotificationHelper.EXTRA_NOTIFICATION_TYPE, "LISTING_APPROVED")
            putExtra(DeviceNotificationHelper.EXTRA_ENTITY_TYPE, "LISTING")
            putExtra(DeviceNotificationHelper.EXTRA_ENTITY_ID, "item_hp_laptop")
            putExtra(DeviceNotificationHelper.EXTRA_ACTION_TYPE, "OPEN_LISTING")
            putExtra(DeviceNotificationHelper.EXTRA_TARGET_ROLE, "RENTER")
        }
        val fgPayload = NotificationNavigationRouter.parseIntentPayload(fgIntent)
        assertNotNull(fgPayload)
        assertEquals("notif_fg_1", fgPayload!!.notificationId)
        assertEquals("LISTING_APPROVED", fgPayload.eventType)
        assertEquals("LISTING", fgPayload.relatedEntityType)
        assertEquals("item_hp_laptop", fgPayload.effectiveEntityId)
        assertEquals("OPEN_LISTING", fgPayload.actionType)

        // Background FCM system tray tap Intent (raw data keys delivered by Android)
        val bgIntent = Intent().apply {
            putExtra("notificationId", "notif_bg_2")
            putExtra("eventType", "BOOKED")
            putExtra("relatedEntityType", "BOOKING")
            putExtra("relatedEntityId", "booking_hp_101")
            putExtra("bookingId", "booking_hp_101")
            putExtra("actionType", "OPEN_OWNER_BOOKING")
            putExtra("targetRole", "RENTER")
        }
        val bgPayload = NotificationNavigationRouter.parseIntentPayload(bgIntent)
        assertNotNull(bgPayload)
        assertEquals("notif_bg_2", bgPayload!!.notificationId)
        assertEquals("BOOKED", bgPayload.eventType)
        assertEquals("BOOKING", bgPayload.relatedEntityType)
        assertEquals("booking_hp_101", bgPayload.effectiveEntityId)
        assertEquals("OPEN_OWNER_BOOKING", bgPayload.actionType)
    }

    // =========================================================================
    // 4. INTERACTIVE NOTIFICATION SHEET UI TESTS
    // =========================================================================
    @Test
    fun notificationCardInteractions_cardTapActionButtonMoreDetailsDeleteAndDuplicateGuard() {
        val unreadBooked = EmailNotification(
            id = "n1",
            recipientUid = dualRoleOwnerUser.uid,
            eventType = "BOOKED",
            subject = "New Rental Request: HP Laptop",
            body = "Riya requested to rent HP Laptop for 3 days.",
            relatedEntityType = "BOOKING",
            relatedEntityId = sampleBooking.id,
            actionType = "OPEN_OWNER_BOOKING",
            isRead = false
        )
        val alreadyReadListing = EmailNotification(
            id = "n2",
            recipientUid = dualRoleOwnerUser.uid,
            eventType = "LISTING_APPROVED",
            subject = "Listing Approved for Public Marketplace",
            body = "Your listing HP Laptop is now live.",
            relatedEntityType = "LISTING",
            relatedEntityId = sampleListing.id,
            actionType = "OPEN_LISTING",
            isRead = true
        )

        val openedIds = mutableListOf<String>()
        val markedReadIds = mutableListOf<String>()
        val deletedIds = mutableListOf<String>()
        var markAllReadCalled = false
        var dismissedCount = 0

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = listOf(unreadBooked, alreadyReadListing),
                    currentUser = dualRoleOwnerUser,
                    onDismiss = { dismissedCount++ },
                    onDeleteNotification = { deletedIds.add(it) },
                    onMarkAsRead = { id ->
                        markedReadIds.add(id)
                        // Simulate read-state network error to verify it never blocks navigation
                        throw RuntimeException("Simulated transient read update failure")
                    },
                    onMarkAllAsRead = { markAllReadCalled = true },
                    onOpenNotification = { item ->
                        openedIds.add(item.id)
                        delay(50)
                        null
                    }
                )
            }
        }

        // 1. "More details" expands content WITHOUT triggering navigation or dismissal
        composeRule.onNodeWithTag("notif_more_n1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_less_n1").assertIsDisplayed()
        assertTrue(openedIds.isEmpty())
        assertEquals(0, dismissedCount)

        // 2. "Mark all read" never triggers navigation
        composeRule.onNodeWithTag("notif_mark_all_read").performClick()
        composeRule.waitForIdle()
        assertTrue(markAllReadCalled)
        assertTrue(openedIds.isEmpty())

        // 3. Delete icon deletes ONLY n2 without triggering navigation
        composeRule.onNodeWithTag("notif_delete_n2").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("n2"), deletedIds)
        assertTrue(openedIds.isEmpty())

        // 4. Rapid duplicate tap on card + action button opens n1 ONCE, marks read ONCE, does NOT delete n1, and dismisses
        composeRule.onNodeWithTag("notif_card_n1").performClick()
        composeRule.onNodeWithTag("notif_action_n1").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) { dismissedCount > 0 }
        assertEquals(listOf("n1"), openedIds)
        assertEquals(listOf("n1"), markedReadIds)
        assertFalse(deletedIds.contains("n1"))
        assertEquals(1, dismissedCount)
    }

    @Test
    fun notificationActionButton_alreadyReadSkipsMarkReadAndUnavailableShowsSafeFallback() {
        val alreadyReadDeleted = EmailNotification(
            id = "n_read_missing",
            recipientUid = borrowerUser.uid,
            eventType = "BOOKING_APPROVED",
            subject = "Booking Approved: Deleted Item",
            body = "Old booking reference.",
            relatedEntityType = "BOOKING",
            relatedEntityId = "deleted_404",
            isRead = true
        )

        val markReadCalls = AtomicInteger(0)
        var chosenFallback: SafeFallbackDestination? = null
        var dismissed = false

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                NotificationHistorySheetContent(
                    notifications = listOf(alreadyReadDeleted),
                    currentUser = borrowerUser,
                    onDismiss = { dismissed = true },
                    onMarkAsRead = { markReadCalls.incrementAndGet() },
                    onOpenNotification = {
                        NotificationNavDestination.Unavailable(
                            message = "This booking record is no longer available.",
                            safeFallback = SafeFallbackDestination.BORROWER_BOOKINGS
                        )
                    },
                    onOpenSafeFallback = { chosenFallback = it }
                )
            }
        }

        // Tap primary action button -> does NOT re-mark already-read notification, shows clear unavailable banner
        composeRule.onNodeWithTag("notif_action_n_read_missing").performClick()
        composeRule.waitForIdle()
        assertEquals(0, markReadCalls.get())
        assertFalse(dismissed)
        composeRule.onNodeWithTag("notif_unavailable_banner").assertIsDisplayed()
        composeRule.onNodeWithText("This booking record is no longer available.").assertIsDisplayed()

        // Tap safe fallback button -> closes sheet & opens safe destination
        composeRule.onNodeWithTag("notif_safe_fallback_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(dismissed)
        assertEquals(SafeFallbackDestination.BORROWER_BOOKINGS, chosenFallback)
    }
}
