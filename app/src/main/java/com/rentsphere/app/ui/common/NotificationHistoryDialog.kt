package com.rentsphere.app.ui.common

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.EmailNotification
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.ui.theme.BackgroundDark
import com.rentsphere.app.ui.theme.ChampagneGold
import com.rentsphere.app.ui.theme.EmeraldSuccess
import com.rentsphere.app.ui.theme.HairlineBorder
import com.rentsphere.app.ui.theme.MidnightNavy
import com.rentsphere.app.ui.theme.OutlineDark
import com.rentsphere.app.ui.theme.PrimaryTextInk
import com.rentsphere.app.ui.theme.PureWhite
import com.rentsphere.app.ui.theme.SecondaryTextSlate
import com.rentsphere.app.ui.theme.SlateBlue
import com.rentsphere.app.ui.theme.SurfaceDark
import com.rentsphere.app.ui.theme.WarmIvory
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Restrained Error Crimson specified by the Premium Minimal Notification Centre identity
private val NotificationErrorCrimson = Color(0xFFB54747)

/**
 * Structured event-based notification categories.
 * Filters strictly using [EmailNotification.eventType], [EmailNotification.relatedEntityType],
 * [EmailNotification.actionType], and [EmailNotification.bookingId] — never display text keywords.
 */
enum class NotificationFilter(val label: String) {
    ALL("All"),
    BOOKINGS("Bookings"),
    LISTINGS("Listings"),
    ACCOUNT("Account"),
    SUPPORT("Support");

    fun matches(notification: EmailNotification): Boolean {
        if (this == ALL) return true
        val event = notification.eventType.trim().uppercase()
        val entityType = notification.relatedEntityType.trim().uppercase()
        val action = notification.actionType.trim().uppercase()

        val isListing = entityType in setOf("LISTING", "ITEM") ||
            event in setOf("LISTING_APPROVED", "LISTING_REJECTED", "LISTING_SUSPENDED", "LISTING_SUBMITTED") ||
            action in setOf("OPEN_LISTING", "OPEN_LISTING_REJECTION")

        val isAccount = entityType in setOf("KYC", "USER", "ACCOUNT") ||
            event in setOf(
                "KYC_SUBMITTED", "KYC_APPROVED", "KYC_REJECTED", "RE_KYC",
                "ACCOUNT_SUSPENDED", "ACCOUNT_DELETED", "ROLE_SWITCHED", "SECURITY_ALERT"
            ) ||
            action in setOf("OPEN_KYC_STATUS", "OPEN_KYC_REVIEW")

        val isSupport = entityType == "SUPPORT_TICKET" ||
            event in setOf("SUPPORT_TICKET_UPDATED", "SUPPORT_UPDATE", "TICKET_CREATED") ||
            action == "OPEN_SUPPORT_TICKET"

        val isBooking = !isListing && !isAccount && !isSupport && (
            entityType in setOf("BOOKING", "PAYMENT", "DISPUTE") ||
                notification.bookingId.isNotBlank() ||
                action in setOf(
                    "OPEN_BOOKING", "OPEN_OWNER_BOOKING", "OPEN_BORROWER_BOOKING",
                    "OPEN_RETURN_WORKFLOW", "OPEN_DISPUTE"
                ) ||
                event in setOf(
                    "BOOKED", "NEW_BOOKING_REQUEST", "BOOKING_APPROVED", "BOOKING_DECLINED",
                    "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_COMPLETED", "RETURN_RECEIVED",
                    "RETURN_INSPECTED", "CANCELLED", "DELIVERED", "APPROVED", "REJECTED",
                    "PAYMENT_CAPTURED", "REFUND_COMPLETED", "BOOKING_UPDATE",
                    "OVERDUE_REMINDER", "RETURN_REMINDER",
                    "DISPUTE_OPENED", "DISPUTE_RESOLVED", "DISPUTE_UPDATE"
                )
            )

        return when (this) {
            ALL -> true
            BOOKINGS -> isBooking
            LISTINGS -> isListing
            ACCOUNT -> isAccount
            SUPPORT -> isSupport
        }
    }
}

@Immutable
private data class NotificationCentreColors(
    val sheetBg: Color,
    val cardBg: Color,
    val cardUnreadBorder: Color,
    val cardReadBorder: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val navyAccent: Color,
    val slateAccent: Color,
    val champagneAccent: Color,
    val successAccent: Color,
    val errorAccent: Color,
    val dragHandle: Color,
    val chipUnselectedBg: Color,
    val chipSelectedBg: Color,
    val chipSelectedText: Color,
    val actionBtnBg: Color,
    val actionBtnText: Color,
    val divider: Color
)

@Composable
private fun rememberNotificationCentreColors(): NotificationCentreColors {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(isDark) {
        if (isDark) {
            NotificationCentreColors(
                sheetBg = BackgroundDark,
                cardBg = SurfaceDark,
                cardUnreadBorder = ChampagneGold.copy(alpha = 0.55f),
                cardReadBorder = OutlineDark,
                primaryText = Color(0xFFF4F5F2),
                secondaryText = Color(0xFFA2AEBE),
                navyAccent = Color(0xFFC6D4EA),
                slateAccent = Color(0xFF9AB0CC),
                champagneAccent = ChampagneGold,
                successAccent = Color(0xFF3FB984),
                errorAccent = Color(0xFFE06C6C),
                dragHandle = Color(0xFF3E4E65),
                chipUnselectedBg = SurfaceDark,
                chipSelectedBg = ChampagneGold,
                chipSelectedText = MidnightNavy,
                actionBtnBg = Color(0xFF23344E),
                actionBtnText = Color(0xFFF4F5F2),
                divider = OutlineDark
            )
        } else {
            NotificationCentreColors(
                sheetBg = WarmIvory,
                cardBg = PureWhite,
                cardUnreadBorder = MidnightNavy.copy(alpha = 0.24f),
                cardReadBorder = HairlineBorder,
                primaryText = PrimaryTextInk,
                secondaryText = SecondaryTextSlate,
                navyAccent = MidnightNavy,
                slateAccent = SlateBlue,
                champagneAccent = ChampagneGold,
                successAccent = EmeraldSuccess,
                errorAccent = NotificationErrorCrimson,
                dragHandle = Color(0xFFD0D4D9),
                chipUnselectedBg = PureWhite,
                chipSelectedBg = MidnightNavy,
                chipSelectedText = PureWhite,
                actionBtnBg = MidnightNavy,
                actionBtnText = PureWhite,
                divider = HairlineBorder
            )
        }
    }
}

private data class EventVisualStyle(
    val accent: Color,
    val icon: ImageVector,
    val label: String
)

private fun resolveEventVisualStyle(
    item: EmailNotification,
    colors: NotificationCentreColors
): EventVisualStyle {
    val event = item.eventType.trim().uppercase()
    val entityType = item.relatedEntityType.trim().uppercase()
    return when {
        event in setOf("BOOKED", "NEW_BOOKING_REQUEST") ->
            EventVisualStyle(colors.navyAccent, Icons.Rounded.CalendarMonth, event)

        event in setOf("LISTING_APPROVED", "BOOKING_APPROVED", "RETURN_COMPLETED", "APPROVED", "KYC_APPROVED") ->
            EventVisualStyle(colors.successAccent, Icons.Rounded.CheckCircleOutline, event)

        event in setOf("LISTING_REJECTED", "BOOKING_DECLINED", "KYC_REJECTED", "REJECTED", "CANCELLED") ->
            EventVisualStyle(colors.errorAccent, Icons.Rounded.ErrorOutline, event)

        event in setOf("KYC_SUBMITTED", "RE_KYC", "ACCOUNT_SUSPENDED", "ACCOUNT_DELETED", "SECURITY_ALERT") ||
            entityType == "KYC" ->
            EventVisualStyle(colors.slateAccent, Icons.Rounded.VerifiedUser, event.ifBlank { "KYC" })

        event in setOf("SUPPORT_TICKET_UPDATED", "SUPPORT_UPDATE", "TICKET_CREATED", "DISPUTE_OPENED", "DISPUTE_RESOLVED", "DISPUTE_UPDATE") ||
            entityType in setOf("SUPPORT_TICKET", "DISPUTE") ->
            EventVisualStyle(colors.champagneAccent, Icons.Rounded.SupportAgent, event.ifBlank { "SUPPORT" })

        event in setOf("RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_RECEIVED", "RETURN_INSPECTED", "DELIVERED") ->
            EventVisualStyle(colors.slateAccent, Icons.Rounded.LocalShipping, event)

        else ->
            EventVisualStyle(colors.slateAccent, Icons.Rounded.NotificationsNone, event.ifBlank { "UPDATE" })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationHistoryDialog(
    notifications: List<EmailNotification>,
    onDismiss: () -> Unit,
    currentUser: UserProfile? = null,
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    onMarkAsRead: ((String) -> Unit)? = null,
    onMarkAllAsRead: (() -> Unit)? = null,
    hasOsNotificationPermission: Boolean = true,
    onRequestNotificationPermission: (() -> Unit)? = null,
    hasMoreHistory: Boolean = false,
    isLoadingMoreHistory: Boolean = false,
    onLoadMoreHistory: (() -> Unit)? = null,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onRetryLoad: (() -> Unit)? = null,
    onOpenNotification: (suspend (EmailNotification) -> NotificationNavDestination.Unavailable?)? = null,
    onOpenSafeFallback: ((SafeFallbackDestination) -> Unit)? = null,
    onNotificationClick: ((EmailNotification) -> Unit)? = null
) {
    val colors = rememberNotificationCentreColors()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetBg,
        contentColor = colors.primaryText,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.dragHandle)
                )
            }
        }
    ) {
        NotificationHistorySheetContent(
            notifications = notifications,
            onDismiss = onDismiss,
            currentUser = currentUser,
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = onClearAllNotifications,
            onMarkAsRead = onMarkAsRead,
            onMarkAllAsRead = onMarkAllAsRead,
            hasOsNotificationPermission = hasOsNotificationPermission,
            onRequestNotificationPermission = onRequestNotificationPermission,
            hasMoreHistory = hasMoreHistory,
            isLoadingMoreHistory = isLoadingMoreHistory,
            onLoadMoreHistory = onLoadMoreHistory,
            isLoading = isLoading,
            errorMessage = errorMessage,
            onRetryLoad = onRetryLoad,
            onOpenNotification = onOpenNotification,
            onOpenSafeFallback = onOpenSafeFallback,
            onNotificationClick = onNotificationClick
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationHistorySheetContent(
    notifications: List<EmailNotification>,
    onDismiss: () -> Unit,
    currentUser: UserProfile? = null,
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    onMarkAsRead: ((String) -> Unit)? = null,
    onMarkAllAsRead: (() -> Unit)? = null,
    hasOsNotificationPermission: Boolean = true,
    onRequestNotificationPermission: (() -> Unit)? = null,
    hasMoreHistory: Boolean = false,
    isLoadingMoreHistory: Boolean = false,
    onLoadMoreHistory: (() -> Unit)? = null,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onRetryLoad: (() -> Unit)? = null,
    onOpenNotification: (suspend (EmailNotification) -> NotificationNavDestination.Unavailable?)? = null,
    onOpenSafeFallback: ((SafeFallbackDestination) -> Unit)? = null,
    onNotificationClick: ((EmailNotification) -> Unit)? = null
) {
    val colors = rememberNotificationCentreColors()
    val scope = rememberCoroutineScope()

    var selectedFilter by rememberSaveable { mutableStateOf(NotificationFilter.ALL) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var openingNotificationId by remember { mutableStateOf<String?>(null) }
    var hasNavigatedInSession by remember { mutableStateOf(false) }
    var unavailableNotice by remember { mutableStateOf<NotificationNavDestination.Unavailable?>(null) }

    // Swipe/button dismiss with Undo support (commits deletion after timeout, next dismiss, or sheet exit)
    var pendingUndoItem by remember { mutableStateOf<EmailNotification?>(null) }
    val pendingUndoRef = rememberUpdatedState(pendingUndoItem)
    val onDeleteRef = rememberUpdatedState(onDeleteNotification)

    fun stageDismissWithUndo(item: EmailNotification) {
        // Commit any previous pending dismissal before staging a new one
        pendingUndoItem?.let { prev ->
            if (prev.id != item.id) {
                onDeleteNotification(prev.id)
            }
        }
        unavailableNotice = null
        pendingUndoItem = item
    }

    LaunchedEffect(pendingUndoItem?.id) {
        val staged = pendingUndoItem ?: return@LaunchedEffect
        delay(4_000L)
        if (pendingUndoItem?.id == staged.id) {
            pendingUndoItem = null
            onDeleteNotification(staged.id)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingUndoRef.value?.let { staged ->
                onDeleteRef.value(staged.id)
            }
        }
    }

    val visibleNotifications = remember(notifications, pendingUndoItem?.id) {
        val stagedId = pendingUndoItem?.id
        if (stagedId == null) notifications else notifications.filterNot { it.id == stagedId }
    }

    val filteredNotifications = remember(visibleNotifications, selectedFilter) {
        visibleNotifications.filter { selectedFilter.matches(it) }
    }

    val totalUnreadCount = remember(visibleNotifications) {
        visibleNotifications.count { !it.isRead }
    }

    val canNavigate = onOpenNotification != null || onNotificationClick != null

    fun triggerNotificationOpen(item: EmailNotification) {
        if (!canNavigate) return
        // Single-flight guard: prevent duplicate navigation from rapid or nested taps
        if (openingNotificationId != null || hasNavigatedInSession) return

        // Non-blocking read-state update: only once per unread notification; failure never blocks navigation
        if (!item.isRead) {
            runCatching { onMarkAsRead?.invoke(item.id) }
        }

        val asyncHandler = onOpenNotification
        if (asyncHandler != null) {
            openingNotificationId = item.id
            unavailableNotice = null
            scope.launch {
                val unavailable = runCatching { asyncHandler(item) }.getOrElse { err ->
                    NotificationNavDestination.Unavailable(
                        message = err.localizedMessage ?: "Unable to open this notification right now.",
                        safeFallback = SafeFallbackDestination.NONE
                    )
                }
                openingNotificationId = null
                if (unavailable == null) {
                    hasNavigatedInSession = true
                    onDismiss()
                } else {
                    unavailableNotice = unavailable
                }
            }
        } else {
            hasNavigatedInSession = true
            onDismiss()
            onNotificationClick?.invoke(item)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.sheetBg)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .testTag("notif_centre_root")
    ) {
        // ============================================================
        // 1. CLEAN HEADER (ZERO TRUNCATION EVEN ON NARROW SCREENS)
        // ============================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.navyAccent.copy(alpha = 0.09f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsNone,
                        contentDescription = null,
                        tint = colors.navyAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Notifications",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                    maxLines = 1,
                    modifier = Modifier.testTag("notif_header_title")
                )
                if (totalUnreadCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.navyAccent
                    ) {
                        Text(
                            text = "$totalUnreadCount",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.chipSelectedText,
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("notif_unread_badge")
                        )
                    }
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("notif_sheet_close_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close notifications",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Compact secondary utility bar for Mark all read & Clear all (never squeezes title)
        if (visibleNotifications.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (totalUnreadCount > 0) {
                        "$totalUnreadCount unread of ${visibleNotifications.size}"
                    } else {
                        "${visibleNotifications.size} update${if (visibleNotifications.size == 1) "" else "s"}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (totalUnreadCount > 0 && onMarkAllAsRead != null) {
                        TextButton(
                            onClick = onMarkAllAsRead,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .testTag("notif_mark_all_read")
                        ) {
                            Text(
                                text = "Mark all read",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.navyAccent,
                                maxLines = 1
                            )
                        }
                    }
                    TextButton(
                        onClick = { showClearConfirm = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .testTag("notif_clear_all")
                    ) {
                        Text(
                            text = "Clear all",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.errorAccent,
                            maxLines = 1
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(6.dp))
        }

        // ============================================================
        // 2. EVENT-BASED HORIZONTAL FILTER BAR
        // ============================================================
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .testTag("notif_filter_bar"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(NotificationFilter.entries, key = { it.name }) { filter ->
                val isSelected = selectedFilter == filter
                val filterUnread = remember(visibleNotifications, filter) {
                    visibleNotifications.count { !it.isRead && filter.matches(it) }
                }

                Surface(
                    onClick = { selectedFilter = filter },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) colors.chipSelectedBg else colors.chipUnselectedBg,
                    border = if (isSelected) null else BorderStroke(1.dp, colors.cardReadBorder),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .testTag("notif_filter_${filter.name}")
                        .semantics {
                            selected = isSelected
                            contentDescription = if (filterUnread > 0) {
                                "${filter.label} filter, $filterUnread unread"
                            } else {
                                "${filter.label} filter"
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) colors.chipSelectedText else colors.primaryText,
                            maxLines = 1
                        )
                        if (filterUnread > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (isSelected) colors.chipSelectedText.copy(alpha = 0.2f)
                                        else colors.champagneAccent.copy(alpha = 0.22f)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "$filterUnread",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) colors.chipSelectedText else colors.navyAccent
                                )
                            }
                        }
                    }
                }
            }
        }

        // ============================================================
        // 3. OPTIONAL OS PERMISSION, UNDO, & UNAVAILABLE RECORD BANNERS
        // ============================================================
        if (!hasOsNotificationPermission) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.cardBg,
                border = BorderStroke(1.dp, colors.champagneAccent.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = null,
                        tint = colors.champagneAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Device push alerts are off",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText
                        )
                        Text(
                            text = "Updates still appear here in-app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                    }
                    if (onRequestNotificationPermission != null) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = onRequestNotificationPermission,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Enable",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.navyAccent
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = pendingUndoItem != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            if (pendingUndoItem != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MidnightNavy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("notif_undo_bar")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Notification dismissed",
                            style = MaterialTheme.typography.bodySmall,
                            color = PureWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { pendingUndoItem = null },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("notif_undo_btn")
                        ) {
                            Text(
                                text = "Undo",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ChampagneGold
                            )
                        }
                    }
                }
            }
        }

        unavailableNotice?.let { notice ->
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.cardBg,
                border = BorderStroke(1.dp, colors.errorAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notif_unavailable_banner")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = colors.errorAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = notice.message,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.primaryText,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (notice.safeFallback != SafeFallbackDestination.NONE && onOpenSafeFallback != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val fallback = notice.safeFallback
                                    unavailableNotice = null
                                    hasNavigatedInSession = true
                                    onDismiss()
                                    onOpenSafeFallback(fallback)
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, colors.navyAccent.copy(alpha = 0.35f)),
                                modifier = Modifier.testTag("notif_safe_fallback_btn")
                            ) {
                                Text(
                                    text = notice.safeFallback.actionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.navyAccent
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = colors.navyAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // ============================================================
        // 4. BODY: LOADING / ERROR / EMPTY / FILTERED FEED
        // ============================================================
        when {
            isLoading && visibleNotifications.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 44.dp)
                        .testTag("notif_loading_state"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = colors.navyAccent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Loading notifications...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText
                    )
                }
            }

            !errorMessage.isNullOrBlank() && visibleNotifications.isEmpty() -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardBg,
                    border = BorderStroke(1.dp, colors.errorAccent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                        .testTag("notif_error_state")
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = colors.errorAccent,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primaryText,
                            textAlign = TextAlign.Center
                        )
                        if (onRetryLoad != null) {
                            Button(
                                onClick = onRetryLoad,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.actionBtnBg,
                                    contentColor = colors.actionBtnText
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("notif_error_retry_btn")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            visibleNotifications.isEmpty() -> {
                NotificationEmptyState(colors = colors)
            }

            filteredNotifications.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp)
                        .testTag("notif_filter_empty_state"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FilterListOff,
                        contentDescription = null,
                        tint = colors.secondaryText,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "No ${selectedFilter.label.lowercase()} notifications",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText
                    )
                    TextButton(
                        onClick = { selectedFilter = NotificationFilter.ALL },
                        modifier = Modifier.testTag("notif_reset_filter_btn")
                    ) {
                        Text(
                            text = "Show all notifications",
                            color = colors.navyAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .testTag("notif_list")
                ) {
                    items(filteredNotifications, key = { it.id }) { item ->
                        val isOpening = openingNotificationId == item.id
                        val isBusyAny = openingNotificationId != null

                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { targetValue ->
                                if (targetValue == SwipeToDismissBoxValue.EndToStart && !isOpening) {
                                    stageDismissWithUndo(item)
                                    true
                                } else {
                                    false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = !isOpening,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.errorAccent.copy(alpha = 0.14f))
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Dismiss",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.errorAccent
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Dismiss notification",
                                            tint = colors.errorAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag("notif_swipe_${item.id}")
                        ) {
                            PremiumNotificationCard(
                                item = item,
                                currentUser = currentUser,
                                colors = colors,
                                isOpening = isOpening,
                                isNavigationEnabled = canNavigate && !isBusyAny,
                                onMarkSingleRead = if (!item.isRead && onMarkAsRead != null) {
                                    { runCatching { onMarkAsRead(item.id) } }
                                } else null,
                                onDelete = {
                                    unavailableNotice = null
                                    onDeleteNotification(item.id)
                                },
                                onOpen = { triggerNotificationOpen(item) }
                            )
                        }
                    }

                    if (hasMoreHistory && onLoadMoreHistory != null) {
                        item(key = "load_more_notifs") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMoreHistory) {
                                    CircularProgressIndicator(
                                        color = colors.navyAccent,
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    OutlinedButton(
                                        onClick = onLoadMoreHistory,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, colors.cardReadBorder)
                                    ) {
                                        Text(
                                            text = "Load older notifications",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.primaryText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Clear All Confirmation Dialog (never triggers navigation)
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = colors.cardBg,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    tint = colors.errorAccent
                )
            },
            title = {
                Text(
                    text = "Clear all notifications?",
                    color = colors.primaryText,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "This removes all notifications from your inbox. Your bookings, listings, and account records will not be affected.",
                    color = colors.secondaryText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingUndoItem = null
                        onClearAllNotifications()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.errorAccent,
                        contentColor = PureWhite
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("notif_clear_confirm_btn")
                ) {
                    Text("Clear All", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
                    modifier = Modifier.testTag("notif_clear_cancel_btn")
                ) {
                    Text("Cancel", color = colors.secondaryText)
                }
            }
        )
    }
}

@Composable
private fun NotificationEmptyState(colors: NotificationCentreColors) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp)
            .testTag("notif_empty_state"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(colors.navyAccent.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.champagneAccent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsNone,
                    contentDescription = null,
                    tint = colors.navyAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "You're all caught up.",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.primaryText,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "New rental and account updates will appear here.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Backward-compatible helper delegating strictly to structured [NotificationNavigationRouter].
 * Never matches on display subject/body keywords.
 */
fun resolveNotificationTarget(
    item: EmailNotification,
    currentUser: UserProfile? = null
): Pair<String, ImageVector> {
    val presentation = NotificationNavigationRouter.resolveActionPresentation(item, currentUser)
    return presentation.label to presentation.icon
}

@Composable
private fun PremiumNotificationCard(
    item: EmailNotification,
    currentUser: UserProfile?,
    colors: NotificationCentreColors,
    isOpening: Boolean,
    isNavigationEnabled: Boolean,
    onMarkSingleRead: (() -> Unit)?,
    onDelete: () -> Unit,
    onOpen: () -> Unit
) {
    var isExpanded by remember(item.id) { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    val visual = remember(item.eventType, item.relatedEntityType, colors) {
        resolveEventVisualStyle(item, colors)
    }

    val actionPresentation = remember(
        item.eventType,
        item.actionType,
        item.relatedEntityType,
        item.effectiveEntityId,
        currentUser?.uid,
        currentUser?.role
    ) {
        NotificationNavigationRouter.resolveActionPresentation(item, currentUser)
    }

    Card(
        onClick = {
            if (isNavigationEnabled) {
                onOpen()
            } else if (!isOpening) {
                isExpanded = !isExpanded
            }
        },
        enabled = !isOpening,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.cardBg),
        border = BorderStroke(
            width = 1.dp,
            color = if (!item.isRead) colors.cardUnreadBorder else colors.cardReadBorder
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("notif_card_${item.id}")
            .semantics {
                contentDescription = "${if (!item.isRead) "Unread notification: " else "Read notification: "}${item.subject}. ${actionPresentation.label}"
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            // Top Row: Small event icon + Event meta & Title + Unread indicator + Compact dismiss
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(visual.accent.copy(alpha = 0.11f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.accent,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!item.isRead) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.champagneAccent)
                                    .testTag("notif_unread_dot_${item.id}")
                            )
                        }
                        Text(
                            text = visual.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = visual.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "• ${item.formattedTime}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryText,
                            maxLines = 1
                        )
                    }

                    Spacer(Modifier.height(3.dp))

                    Text(
                        text = item.subject,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (!item.isRead) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (!item.isRead) colors.primaryText else colors.primaryText.copy(alpha = 0.82f),
                        maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Compact dismiss button (never triggers navigation)
                IconButton(
                    onClick = onDelete,
                    enabled = !isOpening,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("notif_delete_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss notification",
                        tint = colors.secondaryText.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Short body preview
            if (item.body.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = MaterialTheme.typography.bodySmall.lineHeight * 1.2
                )
            }

            // Expandable More details utility row (never triggers navigation)
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    HorizontalDivider(color = colors.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onMarkSingleRead != null) {
                            TextButton(
                                onClick = onMarkSingleRead,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("notif_mark_read_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Done,
                                    contentDescription = null,
                                    tint = colors.navyAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Mark read",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.navyAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString("${item.subject}\n\n${item.body}"))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("notif_copy_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = colors.secondaryText,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Copy",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.secondaryText
                                )
                            }

                            TextButton(
                                onClick = { isExpanded = false },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("notif_less_${item.id}")
                            ) {
                                Text(
                                    text = "Less",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.slateAccent,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ExpandLess,
                                    contentDescription = null,
                                    tint = colors.slateAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Primary Action CTA + compact More details toggle
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isNavigationEnabled || isOpening) {
                    Button(
                        onClick = onOpen,
                        enabled = isNavigationEnabled && !isOpening,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.actionBtnBg,
                            contentColor = colors.actionBtnText
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .testTag("notif_action_${item.id}")
                    ) {
                        if (isOpening) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = colors.actionBtnText
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Opening...",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        } else {
                            Text(
                                text = actionPresentation.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                if (!isExpanded) {
                    TextButton(
                        onClick = { isExpanded = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("notif_more_${item.id}")
                            .semantics {
                                contentDescription = "More details for ${item.subject}"
                            }
                    ) {
                        Text(
                            text = "More details",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.slateAccent,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = colors.slateAccent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}
