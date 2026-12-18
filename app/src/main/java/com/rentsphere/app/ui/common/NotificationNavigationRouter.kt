package com.rentsphere.app.ui.common

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AssignmentReturn
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.ui.graphics.vector.ImageVector
import com.rentsphere.app.data.model.BookingRequest
import com.rentsphere.app.data.model.EmailNotification
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.SupportTicket
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.util.DeviceNotificationHelper

/**
 * Structured entity lookup abstraction used by [NotificationNavigationRouter] to fetch fresh
 * authoritative records from Firestore/Repository (and easily mocked in unit/UI tests).
 */
interface NotificationEntityLoader {
    suspend fun fetchBooking(bookingId: String): Result<BookingRequest?>
    suspend fun fetchListing(itemId: String): Result<RentalItem?>
    suspend fun fetchSupportTicket(ticketId: String): Result<SupportTicket?>
    suspend fun fetchUserProfile(uid: String): Result<UserProfile?>
}

enum class BookingFocusSection {
    DETAILS,
    INCOMING_REQUEST,
    DECLINE_REASON,
    RETURN_WORKFLOW,
    COMPLETED,
    DISPUTE
}

enum class SafeFallbackDestination(val actionLabel: String) {
    BORROWER_BOOKINGS("Open Bookings"),
    OWNER_BOOKINGS("Open Rental Requests"),
    OWNER_LISTINGS("Open My Listed Assets"),
    CUSTOMER_KYC("Open KYC Status"),
    SUPPORT_CENTER("Open Help & Support"),
    ADMIN_DASHBOARD("Open Admin Console"),
    NONE("")
}

/**
 * Authoritative, role-verified navigation target resolved strictly from structured notification fields
 * + fresh backend ownership/role validation. Never derived from display title/body keyword matching.
 */
sealed class NotificationNavDestination {
    data class OpenBorrowerBooking(
        val bookingId: String,
        val booking: BookingRequest? = null,
        val focusSection: BookingFocusSection = BookingFocusSection.DETAILS
    ) : NotificationNavDestination()

    data class OpenOwnerBooking(
        val bookingId: String,
        val booking: BookingRequest? = null,
        val focusSection: BookingFocusSection = BookingFocusSection.INCOMING_REQUEST
    ) : NotificationNavDestination()

    data class OpenOwnerListing(
        val itemId: String,
        val item: RentalItem? = null,
        val showRejectionReason: Boolean = false
    ) : NotificationNavDestination()

    data class OpenCustomerKyc(
        val targetUid: String
    ) : NotificationNavDestination()

    data class OpenAdminKycReview(
        val targetUid: String,
        val targetUser: UserProfile? = null
    ) : NotificationNavDestination()

    data class OpenAdminListingModeration(
        val itemId: String,
        val item: RentalItem? = null
    ) : NotificationNavDestination()

    data class OpenAdminBooking(
        val bookingId: String,
        val booking: BookingRequest? = null
    ) : NotificationNavDestination()

    data class OpenAdminDispute(
        val entityId: String
    ) : NotificationNavDestination()

    data class OpenSupportTicket(
        val ticketId: String,
        val ticket: SupportTicket? = null,
        val isAdminView: Boolean = false
    ) : NotificationNavDestination()

    data class Unavailable(
        val message: String,
        val safeFallback: SafeFallbackDestination
    ) : NotificationNavDestination()
}

/**
 * Unique, consumable command delivered from MainActivity to the active workspace screen.
 * Using a monotonically increasing [nonce] ensures repeated taps or re-navigating while already
 * on the destination screen still focuses the exact requested entity without creating duplicate screens.
 */
data class PendingNotificationCommand(
    val nonce: Long = System.nanoTime(),
    val notificationId: String = "",
    val destination: NotificationNavDestination
)

data class NotificationActionPresentation(
    val label: String,
    val icon: ImageVector,
    val hasStructuredDestination: Boolean = true
)

/**
 * Structured payload extracted from foreground or background FCM / local notification Intents.
 */
data class NotificationIntentPayload(
    val notificationId: String = "",
    val eventType: String = "",
    val relatedEntityType: String = "",
    val relatedEntityId: String = "",
    val bookingId: String = "",
    val actionType: String = "",
    val targetRole: String = ""
) {
    val effectiveEntityId: String get() = relatedEntityId.ifBlank { bookingId }

    fun toStubNotification(recipientUid: String): EmailNotification = EmailNotification(
        id = notificationId,
        recipientUid = recipientUid,
        eventType = eventType,
        relatedEntityType = relatedEntityType,
        relatedEntityId = effectiveEntityId,
        bookingId = bookingId,
        actionType = actionType,
        targetRole = targetRole
    )
}

object NotificationNavigationRouter {

    /**
     * Parses both foreground local notification extras (`EXTRA_*`) and background FCM system tray
     * data extras (`eventType`, `relatedEntityType`, `relatedEntityId`, `bookingId`, `actionType`,
     * `targetRole`, `notificationId`) into a structured [NotificationIntentPayload].
     */
    fun parseIntentPayload(intent: Intent?): NotificationIntentPayload? {
        if (intent == null) return null
        val eventType = intent.getStringExtra(DeviceNotificationHelper.EXTRA_NOTIFICATION_TYPE)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("eventType")?.trim().orEmpty() }
        val bookingId = intent.getStringExtra(DeviceNotificationHelper.EXTRA_BOOKING_ID)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("bookingId")?.trim().orEmpty() }
        val entityType = intent.getStringExtra(DeviceNotificationHelper.EXTRA_ENTITY_TYPE)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("relatedEntityType")?.trim().orEmpty() }
        val entityId = intent.getStringExtra(DeviceNotificationHelper.EXTRA_ENTITY_ID)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("relatedEntityId")?.trim().orEmpty() }
            .ifBlank { bookingId }
        val actionType = intent.getStringExtra(DeviceNotificationHelper.EXTRA_ACTION_TYPE)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("actionType")?.trim().orEmpty() }
        val targetRole = intent.getStringExtra(DeviceNotificationHelper.EXTRA_TARGET_ROLE)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("targetRole")?.trim().orEmpty() }
        val notificationId = intent.getStringExtra(DeviceNotificationHelper.EXTRA_NOTIFICATION_ID)
            ?.trim().orEmpty()
            .ifBlank { intent.getStringExtra("notificationId")?.trim().orEmpty() }

        if (eventType.isBlank() && entityId.isBlank() && entityType.isBlank() && actionType.isBlank()) {
            return null
        }
        return NotificationIntentPayload(
            notificationId = notificationId,
            eventType = eventType,
            relatedEntityType = entityType,
            relatedEntityId = entityId,
            bookingId = bookingId,
            actionType = actionType,
            targetRole = targetRole
        )
    }

    /**
     * Determines primary CTA label & icon strictly from structured fields (`eventType`,
     * `actionType`, `relatedEntityType`, and `currentUser` role) — never from display subject/body text.
     */
    fun resolveActionPresentation(
        notification: EmailNotification,
        currentUser: UserProfile? = null
    ): NotificationActionPresentation {
        val event = notification.eventType.trim().uppercase()
        val action = notification.actionType.trim().uppercase()
        val entityType = notification.relatedEntityType.trim().uppercase()
        val isAdminUser = currentUser != null && isAuthorizedAdmin(currentUser)

        return when {
            action == "OPEN_KYC_REVIEW" ||
                (event in setOf("KYC_SUBMITTED", "KYC_APPROVED", "KYC_REJECTED", "RE_KYC") &&
                    isAdminUser &&
                    notification.effectiveEntityId.isNotBlank() &&
                    notification.effectiveEntityId != currentUser?.uid) ->
                NotificationActionPresentation("Review KYC Record", Icons.Rounded.VerifiedUser)

            event in setOf("KYC_SUBMITTED", "KYC_APPROVED", "KYC_REJECTED", "RE_KYC") ||
                entityType == "KYC" ||
                action == "OPEN_KYC_STATUS" ->
                NotificationActionPresentation("Open KYC Status", Icons.Rounded.VerifiedUser)

            event == "LISTING_APPROVED" || action == "OPEN_LISTING" ->
                NotificationActionPresentation("Open My Listed Assets", Icons.Rounded.Inventory2)

            event == "LISTING_REJECTED" || action == "OPEN_LISTING_REJECTION" ->
                NotificationActionPresentation("View Rejection Reason", Icons.Rounded.Inventory2)

            entityType == "LISTING" || entityType == "ITEM" ->
                NotificationActionPresentation(
                    if (isAdminUser) "Open Listing Moderation" else "Open My Listed Assets",
                    Icons.Rounded.Inventory2
                )

            event in setOf("BOOKED", "NEW_BOOKING_REQUEST") || action == "OPEN_OWNER_BOOKING" ->
                NotificationActionPresentation("Open Rental Request", Icons.Rounded.CalendarMonth)

            event == "BOOKING_APPROVED" ->
                NotificationActionPresentation("View Approved Booking", Icons.Rounded.CheckCircle)

            event == "BOOKING_DECLINED" ->
                NotificationActionPresentation("View Decline Reason", Icons.Rounded.ErrorOutline)

            event in setOf("RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_INSPECTED") ||
                action == "OPEN_RETURN_WORKFLOW" ->
                NotificationActionPresentation("Open Return Workflow", Icons.Rounded.AssignmentReturn)

            event in setOf("RETURN_COMPLETED", "RETURN_RECEIVED") ->
                NotificationActionPresentation("View Completed Booking", Icons.Rounded.CheckCircle)

            event in setOf("SUPPORT_TICKET_UPDATED", "SUPPORT_UPDATE") ||
                entityType == "SUPPORT_TICKET" ||
                action == "OPEN_SUPPORT_TICKET" ->
                NotificationActionPresentation("Open Support Ticket", Icons.Rounded.SupportAgent)

            event in setOf("DISPUTE_OPENED", "DISPUTE_RESOLVED", "DISPUTE_UPDATE") ||
                entityType == "DISPUTE" ||
                action == "OPEN_DISPUTE" ->
                NotificationActionPresentation("Open Dispute", Icons.Rounded.ReportProblem)

            entityType == "BOOKING" ||
                notification.bookingId.isNotBlank() ||
                action in setOf("OPEN_BOOKING", "OPEN_BORROWER_BOOKING") ||
                event in setOf("APPROVED", "REJECTED", "CANCELLED", "DELIVERED", "PAYMENT_CAPTURED", "REFUND_COMPLETED", "BOOKING_UPDATE", "OVERDUE_REMINDER", "RETURN_REMINDER") ->
                NotificationActionPresentation("Open Booking Details", Icons.AutoMirrored.Rounded.ArrowForward)

            else ->
                NotificationActionPresentation("View Related Update", Icons.AutoMirrored.Rounded.ArrowForward)
        }
    }

    /**
     * Authorizes access and loads fresh entity data from [loader] before producing a concrete
     * [NotificationNavDestination]. Guarantees:
     * - Cross-account recipient spoofing is rejected.
     * - Booking, Listing, KYC, and Support Ticket ownership/admin permissions are verified.
     * - Deleted/missing records return [NotificationNavDestination.Unavailable] with a safe destination.
     */
    suspend fun authorizeAndResolve(
        notification: EmailNotification,
        currentUser: UserProfile,
        loader: NotificationEntityLoader
    ): NotificationNavDestination {
        // 1. Authenticate caller and verify notification recipient ownership
        if (currentUser.uid.isBlank() || currentUser.isGuest) {
            return NotificationNavDestination.Unavailable(
                message = "Please sign in to view this notification.",
                safeFallback = SafeFallbackDestination.NONE
            )
        }
        if (notification.recipientUid.isNotBlank() && notification.recipientUid != currentUser.uid) {
            return NotificationNavDestination.Unavailable(
                message = "You do not have permission to open another account's notification.",
                safeFallback = safeDefaultFor(currentUser)
            )
        }

        val event = notification.eventType.trim().uppercase()
        val action = notification.actionType.trim().uppercase()
        val entityType = notification.relatedEntityType.trim().uppercase()
        val entityId = notification.effectiveEntityId.trim()
        val isAdmin = isAuthorizedAdmin(currentUser)

        // 2. LISTING EVENTS (LISTING_APPROVED / LISTING_REJECTED)
        if (event in setOf("LISTING_APPROVED", "LISTING_REJECTED") ||
            entityType in setOf("LISTING", "ITEM") ||
            action in setOf("OPEN_LISTING", "OPEN_LISTING_REJECTION")
        ) {
            val showRejection = event == "LISTING_REJECTED" || action == "OPEN_LISTING_REJECTION"
            if (entityId.isBlank()) {
                // Historical pre-migration listing notifications lacked relatedEntityId
                return if (canAccessOwnerWorkspace(currentUser)) {
                    NotificationNavDestination.OpenOwnerListing(
                        itemId = "",
                        item = null,
                        showRejectionReason = showRejection
                    )
                } else if (isAdmin && hasListingModerationAccess(currentUser)) {
                    NotificationNavDestination.OpenAdminListingModeration(itemId = "", item = null)
                } else {
                    NotificationNavDestination.Unavailable(
                        message = "You do not have access to owner listing management.",
                        safeFallback = safeDefaultFor(currentUser)
                    )
                }
            }

            val itemResult = loader.fetchListing(entityId)
            if (itemResult.isFailure) {
                return NotificationNavDestination.Unavailable(
                    message = "Unable to access this listing right now. You may not have permission.",
                    safeFallback = if (canAccessOwnerWorkspace(currentUser)) {
                        SafeFallbackDestination.OWNER_LISTINGS
                    } else safeDefaultFor(currentUser)
                )
            }
            val item = itemResult.getOrNull()
                ?: return NotificationNavDestination.Unavailable(
                    message = "This listing is no longer available or has been deleted.",
                    safeFallback = if (canAccessOwnerWorkspace(currentUser)) {
                        SafeFallbackDestination.OWNER_LISTINGS
                    } else safeDefaultFor(currentUser)
                )

            return when {
                item.ownerId == currentUser.uid && canAccessOwnerWorkspace(currentUser) ->
                    NotificationNavDestination.OpenOwnerListing(
                        itemId = item.id,
                        item = item,
                        showRejectionReason = showRejection
                    )
                isAdmin && hasListingModerationAccess(currentUser) ->
                    NotificationNavDestination.OpenAdminListingModeration(
                        itemId = item.id,
                        item = item
                    )
                else ->
                    NotificationNavDestination.Unavailable(
                        message = "You do not have permission to manage this listing.",
                        safeFallback = safeDefaultFor(currentUser)
                    )
            }
        }

        // 3. KYC EVENTS (KYC_SUBMITTED / KYC_APPROVED / KYC_REJECTED / RE_KYC)
        if (event in setOf("KYC_SUBMITTED", "KYC_APPROVED", "KYC_REJECTED", "RE_KYC") ||
            entityType == "KYC" ||
            action in setOf("OPEN_KYC_STATUS", "OPEN_KYC_REVIEW")
        ) {
            val targetUid = entityId.ifBlank { currentUser.uid }
            val wantsAdminReview = action == "OPEN_KYC_REVIEW" ||
                (isAdmin && targetUid != currentUser.uid)

            if (wantsAdminReview) {
                if (!isAdmin || !hasKycReviewAccess(currentUser)) {
                    return NotificationNavDestination.Unavailable(
                        message = "Administrator KYC review permission is required for this record.",
                        safeFallback = SafeFallbackDestination.CUSTOMER_KYC
                    )
                }
                val targetUserRes = loader.fetchUserProfile(targetUid)
                if (targetUserRes.isFailure) {
                    return NotificationNavDestination.Unavailable(
                        message = "Unable to load the requested KYC record.",
                        safeFallback = SafeFallbackDestination.ADMIN_DASHBOARD
                    )
                }
                val targetUser = targetUserRes.getOrNull()
                    ?: return NotificationNavDestination.Unavailable(
                        message = "This user's KYC record is no longer available.",
                        safeFallback = SafeFallbackDestination.ADMIN_DASHBOARD
                    )
                return NotificationNavDestination.OpenAdminKycReview(
                    targetUid = targetUser.uid,
                    targetUser = targetUser
                )
            }

            // Customer viewing their own KYC status
            if (targetUid != currentUser.uid) {
                return NotificationNavDestination.Unavailable(
                    message = "You can only view your own KYC verification status.",
                    safeFallback = SafeFallbackDestination.CUSTOMER_KYC
                )
            }
            return NotificationNavDestination.OpenCustomerKyc(targetUid = currentUser.uid)
        }

        // 4. SUPPORT TICKET EVENTS (SUPPORT_TICKET_UPDATED / SUPPORT_UPDATE)
        if (event in setOf("SUPPORT_TICKET_UPDATED", "SUPPORT_UPDATE") ||
            entityType == "SUPPORT_TICKET" ||
            action == "OPEN_SUPPORT_TICKET"
        ) {
            if (entityId.isBlank()) {
                return NotificationNavDestination.OpenSupportTicket(
                    ticketId = "",
                    ticket = null,
                    isAdminView = isAdmin && hasSupportAccess(currentUser)
                )
            }
            val ticketRes = loader.fetchSupportTicket(entityId)
            if (ticketRes.isFailure) {
                return NotificationNavDestination.Unavailable(
                    message = "You do not have permission to view this support ticket.",
                    safeFallback = SafeFallbackDestination.SUPPORT_CENTER
                )
            }
            val ticket = ticketRes.getOrNull()
                ?: return NotificationNavDestination.Unavailable(
                    message = "This support ticket is no longer available.",
                    safeFallback = SafeFallbackDestination.SUPPORT_CENTER
                )

            return when {
                ticket.authorId == currentUser.uid ->
                    NotificationNavDestination.OpenSupportTicket(
                        ticketId = ticket.id,
                        ticket = ticket,
                        isAdminView = false
                    )
                isAdmin && hasSupportAccess(currentUser) ->
                    NotificationNavDestination.OpenSupportTicket(
                        ticketId = ticket.id,
                        ticket = ticket,
                        isAdminView = true
                    )
                else ->
                    NotificationNavDestination.Unavailable(
                        message = "You do not have permission to open this support ticket.",
                        safeFallback = SafeFallbackDestination.SUPPORT_CENTER
                    )
            }
        }

        // 5. DISPUTE EVENTS
        if (event in setOf("DISPUTE_OPENED", "DISPUTE_RESOLVED", "DISPUTE_UPDATE") ||
            entityType == "DISPUTE" ||
            action == "OPEN_DISPUTE"
        ) {
            if (isAdmin && hasDisputeAccess(currentUser)) {
                return NotificationNavDestination.OpenAdminDispute(entityId = entityId)
            }
            if (entityId.isNotBlank()) {
                val bookingRes = loader.fetchBooking(entityId)
                val booking = bookingRes.getOrNull()
                if (booking != null) {
                    return routeAuthorizedBooking(booking, currentUser, BookingFocusSection.DISPUTE)
                }
            }
            return NotificationNavDestination.Unavailable(
                message = "Dispute details are unavailable or you do not have access.",
                safeFallback = safeDefaultFor(currentUser)
            )
        }

        // 6. BOOKING & RETURN EVENTS
        val isBookingEvent = event in setOf(
            "BOOKED", "NEW_BOOKING_REQUEST", "BOOKING_APPROVED", "BOOKING_DECLINED",
            "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_COMPLETED", "RETURN_RECEIVED",
            "RETURN_INSPECTED", "CANCELLED", "DELIVERED", "APPROVED", "REJECTED",
            "PAYMENT_CAPTURED", "REFUND_COMPLETED", "BOOKING_UPDATE", "OVERDUE_REMINDER", "RETURN_REMINDER"
        ) || entityType == "BOOKING" || notification.bookingId.isNotBlank() ||
            action in setOf("OPEN_BOOKING", "OPEN_OWNER_BOOKING", "OPEN_BORROWER_BOOKING", "OPEN_RETURN_WORKFLOW")

        if (isBookingEvent) {
            val focusSection = when (event) {
                "BOOKED", "NEW_BOOKING_REQUEST" -> BookingFocusSection.INCOMING_REQUEST
                "BOOKING_DECLINED", "REJECTED" -> BookingFocusSection.DECLINE_REASON
                "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_INSPECTED", "RETURN_REMINDER" -> BookingFocusSection.RETURN_WORKFLOW
                "RETURN_COMPLETED", "RETURN_RECEIVED" -> BookingFocusSection.COMPLETED
                else -> BookingFocusSection.DETAILS
            }

            if (entityId.isBlank()) {
                // Historical pre-migration booking notifications lacked bookingId
                val preferOwner = action == "OPEN_OWNER_BOOKING" ||
                    notification.targetRole.equals("RENTER", ignoreCase = true) ||
                    event in setOf("BOOKED", "NEW_BOOKING_REQUEST", "RETURN_REQUESTED")
                return when {
                    preferOwner && canAccessOwnerWorkspace(currentUser) ->
                        NotificationNavDestination.OpenOwnerBooking(
                            bookingId = "",
                            booking = null,
                            focusSection = focusSection
                        )
                    canAccessBorrowerWorkspace(currentUser) ->
                        NotificationNavDestination.OpenBorrowerBooking(
                            bookingId = "",
                            booking = null,
                            focusSection = focusSection
                        )
                    isAdmin && hasBookingAccess(currentUser) ->
                        NotificationNavDestination.OpenAdminBooking(bookingId = "", booking = null)
                    else ->
                        NotificationNavDestination.Unavailable(
                            message = "This booking reference is incomplete.",
                            safeFallback = safeDefaultFor(currentUser)
                        )
                }
            }

            val bookingRes = loader.fetchBooking(entityId)
            if (bookingRes.isFailure) {
                return NotificationNavDestination.Unavailable(
                    message = "You do not have permission to view this booking.",
                    safeFallback = safeBookingFallbackFor(currentUser, event, notification.targetRole)
                )
            }
            val booking = bookingRes.getOrNull()
                ?: return NotificationNavDestination.Unavailable(
                    message = "This booking record is no longer available.",
                    safeFallback = safeBookingFallbackFor(currentUser, event, notification.targetRole)
                )

            return routeAuthorizedBooking(booking, currentUser, focusSection)
        }

        return NotificationNavDestination.Unavailable(
            message = "This notification does not link to a specific record.",
            safeFallback = safeDefaultFor(currentUser)
        )
    }

    private fun routeAuthorizedBooking(
        booking: BookingRequest,
        currentUser: UserProfile,
        focusSection: BookingFocusSection
    ): NotificationNavDestination {
        return when {
            booking.ownerId == currentUser.uid && canAccessOwnerWorkspace(currentUser) ->
                NotificationNavDestination.OpenOwnerBooking(
                    bookingId = booking.id,
                    booking = booking,
                    focusSection = focusSection
                )
            booking.takerId == currentUser.uid && canAccessBorrowerWorkspace(currentUser) ->
                NotificationNavDestination.OpenBorrowerBooking(
                    bookingId = booking.id,
                    booking = booking,
                    focusSection = focusSection
                )
            isAuthorizedAdmin(currentUser) && hasBookingAccess(currentUser) ->
                NotificationNavDestination.OpenAdminBooking(
                    bookingId = booking.id,
                    booking = booking
                )
            else ->
                NotificationNavDestination.Unavailable(
                    message = "You do not have permission to view another user's booking.",
                    safeFallback = safeDefaultFor(currentUser)
                )
        }
    }

    fun isAuthorizedAdmin(user: UserProfile): Boolean {
        return (user.role == UserRole.ADMIN || user.role == UserRole.SUPER_ADMIN || user.isSuperAdmin) &&
            !user.isBanned &&
            !user.isDeactivated &&
            !user.status.equals("SUSPENDED", ignoreCase = true) &&
            !user.status.equals("BANNED", ignoreCase = true)
    }

    fun canAccessOwnerWorkspace(user: UserProfile): Boolean {
        return user.renterEnabled ||
            user.role == UserRole.RENTER ||
            user.activeRole.equals("RENTER", ignoreCase = true)
    }

    fun canAccessBorrowerWorkspace(user: UserProfile): Boolean {
        return user.borrowerEnabled ||
            user.role == UserRole.TAKER ||
            user.activeRole.equals("TAKER", ignoreCase = true)
    }

    fun hasKycReviewAccess(user: UserProfile): Boolean {
        if (user.role == UserRole.SUPER_ADMIN || user.isSuperAdmin) return true
        val perms = user.adminPermissions.map { it.uppercase() }.toSet()
        return perms.isEmpty() ||
            "ALL_ACCESS" in perms ||
            "APPROVE_KYC" in perms ||
            "RE_KYC" in perms ||
            "OWNERS_VERIFY" in perms ||
            "USERS_VIEW" in perms
    }

    fun hasListingModerationAccess(user: UserProfile): Boolean {
        if (user.role == UserRole.SUPER_ADMIN || user.isSuperAdmin) return true
        val perms = user.adminPermissions.map { it.uppercase() }.toSet()
        return perms.isEmpty() ||
            "ALL_ACCESS" in perms ||
            "MODERATE_ITEMS" in perms ||
            "LISTINGS_APPROVE" in perms ||
            "LISTINGS_VIEW" in perms
    }

    fun hasBookingAccess(user: UserProfile): Boolean {
        if (user.role == UserRole.SUPER_ADMIN || user.isSuperAdmin) return true
        val perms = user.adminPermissions.map { it.uppercase() }.toSet()
        return perms.isEmpty() ||
            "ALL_ACCESS" in perms ||
            "MANAGE_BOOKINGS" in perms ||
            "BOOKINGS_VIEW" in perms ||
            "RESOLVE_DISPUTES" in perms
    }

    fun hasSupportAccess(user: UserProfile): Boolean {
        if (user.role == UserRole.SUPER_ADMIN || user.isSuperAdmin) return true
        val perms = user.adminPermissions.map { it.uppercase() }.toSet()
        return perms.isEmpty() ||
            "ALL_ACCESS" in perms ||
            "SUPPORT_MANAGE" in perms ||
            "SUPPORT_TICKETS" in perms ||
            "SUPPORT_VIEW" in perms ||
            "RESOLVE_DISPUTES" in perms
    }

    fun hasDisputeAccess(user: UserProfile): Boolean {
        if (user.role == UserRole.SUPER_ADMIN || user.isSuperAdmin) return true
        val perms = user.adminPermissions.map { it.uppercase() }.toSet()
        return perms.isEmpty() ||
            "ALL_ACCESS" in perms ||
            "RESOLVE_DISPUTES" in perms ||
            "BOOKINGS_MANAGE" in perms
    }

    private fun safeBookingFallbackFor(
        user: UserProfile,
        event: String,
        targetRole: String
    ): SafeFallbackDestination {
        if (isAuthorizedAdmin(user)) return SafeFallbackDestination.ADMIN_DASHBOARD
        val preferOwner = targetRole.equals("RENTER", ignoreCase = true) ||
            event in setOf("BOOKED", "NEW_BOOKING_REQUEST", "RETURN_REQUESTED")
        return when {
            preferOwner && canAccessOwnerWorkspace(user) -> SafeFallbackDestination.OWNER_BOOKINGS
            canAccessBorrowerWorkspace(user) -> SafeFallbackDestination.BORROWER_BOOKINGS
            canAccessOwnerWorkspace(user) -> SafeFallbackDestination.OWNER_BOOKINGS
            else -> SafeFallbackDestination.NONE
        }
    }

    private fun safeDefaultFor(user: UserProfile): SafeFallbackDestination = when {
        isAuthorizedAdmin(user) -> SafeFallbackDestination.ADMIN_DASHBOARD
        user.activeRole.equals("RENTER", ignoreCase = true) || user.role == UserRole.RENTER ->
            SafeFallbackDestination.OWNER_BOOKINGS
        else -> SafeFallbackDestination.BORROWER_BOOKINGS
    }
}
