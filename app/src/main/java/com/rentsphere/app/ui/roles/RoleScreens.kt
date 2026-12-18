package com.rentsphere.app.ui.roles

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.AppSettingsDialog
import com.rentsphere.app.ui.common.AppStrings
import com.rentsphere.app.ui.common.BookingLifecycleMapper
import com.rentsphere.app.ui.common.BookingLifecycleStepper
import com.rentsphere.app.ui.common.HelpSupportDialog
import com.rentsphere.app.ui.common.LocalAppLanguage
import com.rentsphere.app.ui.common.MultipleImagePickerButton
import com.rentsphere.app.ui.common.NotificationHistoryDialog
import com.rentsphere.app.ui.common.RentSphereStatusPill
import com.rentsphere.app.ui.common.SingleImagePickerButton
import com.rentsphere.app.ui.common.StatusTone
import com.rentsphere.app.ui.common.TopBarLanguageToggle
import com.rentsphere.app.ui.common.tr
import com.rentsphere.app.ui.common.getLocalizedTitle
import com.rentsphere.app.ui.common.getLocalizedLabel
import com.rentsphere.app.ui.taker.ItemDetailScreen
import com.rentsphere.app.ui.common.AdminDisputeArbitrationDialog
import com.rentsphere.app.ui.common.DisputeCentreDialog
import com.rentsphere.app.ui.common.OwnerReturnWorkflowDialog
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.ui.theme.TertiaryLight
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenterStudioScreen(
    user: UserProfile,
    incomingBookings: List<BookingRequest>,
    ownerItems: List<RentalItem> = emptyList(),
    notifications: List<EmailNotification> = emptyList(),
    reviewsForItem: (String) -> List<ItemReview> = { emptyList() },
    onPublishItem: (title: String, category: String, desc: String, rate: Int, deposit: Int, maxScope: GeoScope, images: List<String>) -> Unit,
    onPublishItemFull: ((RentalItem) -> Unit)? = null,
    onEditItem: (itemId: String, title: String, category: String, desc: String, rate: Int, deposit: Int, maxScope: GeoScope, images: List<String>) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onEditItemFull: ((RentalItem) -> Unit)? = null,
    onDeleteItem: (String) -> Unit = {},
    onApproveBooking: (BookingRequest) -> Unit,
    onDeclineBooking: (BookingRequest, reason: String) -> Unit = { _, _ -> },
    onVerifyOtp: (BookingRequest, enteredOtp: String) -> Unit,
    onAssignReturnPartner: (String, DeliveryPartner) -> Unit = { _, _ -> },
    onUploadRecentPhoto: (itemId: String, bookingId: String?, url: String) -> Unit = { _, _, _ -> },
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onUploadKycDocument: (suspend (Uri, String, (Float) -> Unit) -> Result<com.rentsphere.app.data.repository.RentalRepository.KycUploadResult>)? = null,
    onSubmitTicket: (String, String, String) -> Unit = { _, _, _ -> },
    onSubmitKyc: (String, String, String) -> Unit = { _, _, _ -> },
    onSubmitKycResult: (suspend (docType: String, docNumber: String, storagePath: String, mimeType: String, sizeBytes: Long) -> Result<Unit>)? = null,
    onUpdateLocation: (String, String, Double, Double) -> Unit = { _, _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onUpdateProfileWithPin: ((name: String, phone: String, email: String, city: String, state: String, pinCode: String, district: String, address: String, bio: String, photoUrl: String) -> Unit)? = null,
    onSwitchRole: ((UserRole) -> Unit)? = null,
    onActivateRoleWithDetails: ((UserRole, String, String, String, String) -> Unit)? = null,
    isSwitchingRole: Boolean = false,
    isEmailVerified: Boolean = true,
    onSendEmailVerification: (() -> Unit)? = null,
    onCheckEmailVerified: (() -> Unit)? = null,
    onSaveNotificationPreferences: ((Map<String, Boolean>) -> Unit)? = null,
    onDeleteAccount: () -> Unit = {},
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    onMarkNotificationAsRead: ((String) -> Unit)? = null,
    onMarkAllNotificationsAsRead: (() -> Unit)? = null,
    hasOsNotificationPermission: Boolean = true,
    onRequestNotificationPermission: (() -> Unit)? = null,
    pendingNotificationCommand: com.rentsphere.app.ui.common.PendingNotificationCommand? = null,
    onConsumeNotificationCommand: (() -> Unit)? = null,
    onOpenNotification: (suspend (EmailNotification) -> com.rentsphere.app.ui.common.NotificationNavDestination.Unavailable?)? = null,
    onOpenSafeFallback: ((com.rentsphere.app.ui.common.SafeFallbackDestination) -> Unit)? = null,
    onLoadOwnerAutoAcceptSettings: (suspend () -> Result<OwnerAutoAcceptSettingsRecord>)? = null,
    onSaveOwnerAutoAcceptSettings: (suspend (OwnerAutoAcceptSettingsRecord) -> Result<OwnerAutoAcceptSettingsRecord>)? = null,
    onSubmitListingAppeal: (suspend (itemId: String, reason: String) -> Result<Unit>)? = null,
    currentThemeMode: com.rentsphere.app.ui.theme.AppThemeMode = com.rentsphere.app.ui.theme.LocalThemeMode.current,
    onThemeModeChange: (com.rentsphere.app.ui.theme.AppThemeMode) -> Unit = {},
    currentLanguage: AppLanguage = LocalAppLanguage.current,
    onLanguageChange: (AppLanguage) -> Unit = {},
    ownerSettlements: List<OwnerSettlementRecord> = emptyList(),
    inventoryAuditLogs: List<InventoryAuditLogRecord> = emptyList(),
    ownerDisputes: List<DisputeRecord> = emptyList(),
    ownerDamageClaims: List<DamageClaim> = emptyList(),
    onUpdateInventoryBackend: (suspend (itemId: String, total: Int, maint: Int, damaged: Int, status: String, reason: String) -> Result<Map<String, Any>>)? = null,
    onSubmitListingForReview: (suspend (itemId: String) -> Result<Unit>)? = null,
    onUpdateDeliveryTracking: (suspend (bookingId: String, status: String, partnerName: String, trackingId: String, failureReason: String, notes: String) -> Result<Map<String, Any>>)? = null,
    onFetchOwnerEarnings: (suspend () -> Result<OwnerEarningsSummary>)? = null,
    onInitiateOwnerSettlement: (suspend (idempotencyKey: String) -> Result<Map<String, Any>>)? = null,
    onReconcileOwnerSettlement: (suspend (settlementId: String) -> Result<Map<String, Any>>)? = null,
    onSubmitPayoutOnboarding: (suspend (holder: String, acctNum: String, ifsc: String, upiId: String) -> Result<Map<String, Any>>)? = null,
    onConfirmHandover: (suspend (bookingId: String, qrToken: String, enteredOtp: String, condition: String, accessories: List<String>, evidenceImages: List<String>, serialNumber: String, notes: String) -> Result<Map<String, Any>>)? = null,
    observeReturnRequestsForBooking: (String) -> Flow<List<ReturnRequestRecord>> = { flowOf(emptyList()) },
    observeInspectionForBooking: (String) -> Flow<ReturnInspectionRecord?> = { flowOf(null) },
    observeDepositForBooking: (String) -> Flow<SecurityDepositRecord?> = { flowOf(null) },
    onApproveReturnRequest: (suspend (returnRequestId: String) -> Result<Map<String, Any>>)? = null,
    onScheduleReturn: (suspend (returnRequestId: String, scheduledTimestamp: Long) -> Result<Map<String, Any>>)? = null,
    onConfirmReturnReceipt: (suspend (returnRequestId: String, qrToken: String, enteredOtp: String) -> Result<Map<String, Any>>)? = null,
    onSubmitReturnInspection: (suspend (returnRequestId: String, condition: String, missingAccessories: List<String>, evidenceImages: List<String>, vendorNotes: String, claimAmountPaise: Long) -> Result<Map<String, Any>>)? = null,
    onSettleSecurityDeposit: (suspend (bookingId: String) -> Result<Map<String, Any>>)? = null,
    onCreateDispute: (suspend (bookingId: String, category: String, reason: String, description: String, disputedAmountPaise: Long, evidenceImages: List<String>) -> Result<Map<String, Any>>)? = null,
    onSubmitDisputeEvidence: (suspend (disputeId: String, notes: String, evidenceImages: List<String>) -> Result<Map<String, Any>>)? = null,
    onRespondToDispute: (suspend (disputeId: String, response: String, evidenceImages: List<String>) -> Result<Map<String, Any>>)? = null,
    bookingsLoading: Boolean = false,
    bookingsError: String? = null,
    onRetryLoadBookings: (() -> Unit)? = null,
    onLogout: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Dashboard & Calendar, 1: My Assets & Stock, 2: Bookings & Delivery, 3: Earnings & Payouts
    var isAddingItem by remember { mutableStateOf(false) }

    // Booking queue sorting: "FIRST_IN_FIRST" (FIFO - Earliest created first, latest in last) vs "LAST_IN_FIRST" (LIFO)
    var bookingSortOrder by remember { mutableStateOf("LAST_IN_FIRST") }
    var bookingStatusFilter by remember { mutableStateOf<String?>(null) }

    // New Item Form State
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Cameras") }
    var brand by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var condition by remember { mutableStateOf("GOOD") }
    var description by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("1200") }
    var deposit by remember { mutableStateOf("5000") }
    var newTotalStock by remember { mutableStateOf("1") }
    var newItemCity by remember(user.uid, user.city) { mutableStateOf(user.city) }
    var newItemState by remember(user.uid, user.state) { mutableStateOf(user.state) }
    var newItemPinCode by remember(user.uid, user.pinCode) { mutableStateOf(user.pinCode) }
    var maxScope by remember { mutableStateOf(GeoScope.NATIONAL) }
    var imageUrlInput by remember { mutableStateOf("") }
    val imageUrlList = remember { mutableStateListOf<String>() }

    // Dialog Sheets
    var showSettings by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var showOptionsMenu by remember { mutableStateOf(false) }
    var stockManageItem by remember { mutableStateOf<RentalItem?>(null) }
    var trackingUpdateBooking by remember { mutableStateOf<BookingRequest?>(null) }
    var returnWorkflowBooking by remember { mutableStateOf<BookingRequest?>(null) }
    var showOwnerDisputeCentre by remember { mutableStateOf(false) }
    var ownerDisputeTarget by remember { mutableStateOf<BookingRequest?>(null) }

    // Structured notification deep-navigation state
    var highlightedListingBanner by remember { mutableStateOf<Pair<RentalItem, Boolean>?>(null) }
    var focusedOwnerBooking by remember { mutableStateOf<BookingRequest?>(null) }
    var focusedSupportTicket by remember { mutableStateOf<SupportTicket?>(null) }
    var appealTargetItem by remember { mutableStateOf<RentalItem?>(null) }

    LaunchedEffect(pendingNotificationCommand?.nonce) {
        val cmd = pendingNotificationCommand ?: return@LaunchedEffect
        when (val dest = cmd.destination) {
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenOwnerListing -> {
                showNotifications = false
                isAddingItem = false
                selectedTab = 1 // My Listed Assets & Stock
                val resolvedItem = dest.item ?: ownerItems.find { it.id == dest.itemId }
                if (resolvedItem != null) {
                    highlightedListingBanner = resolvedItem to dest.showRejectionReason
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenOwnerBooking -> {
                showNotifications = false
                bookingStatusFilter = null
                selectedTab = 2 // Bookings & Delivery
                val resolvedBooking = dest.booking ?: incomingBookings.find { it.id == dest.bookingId }
                if (resolvedBooking != null) {
                    if (dest.focusSection == com.rentsphere.app.ui.common.BookingFocusSection.RETURN_WORKFLOW) {
                        returnWorkflowBooking = resolvedBooking
                    } else {
                        focusedOwnerBooking = resolvedBooking
                    }
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenCustomerKyc -> {
                showNotifications = false
                showSettings = true
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenSupportTicket -> {
                if (!dest.isAdminView) {
                    showNotifications = false
                    focusedSupportTicket = dest.ticket
                    showHelp = true
                    onConsumeNotificationCommand?.invoke()
                }
            }
            else -> Unit
        }
    }

    // Upload Recent Photo Dialog State (itemId, bookingId?)
    var photoUploadTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var photoUrlInput by remember { mutableStateOf("") }

    // Edit Item Dialog State
    var itemToEdit by remember { mutableStateOf<RentalItem?>(null) }

    // Selected Detail Item for Owner Inspection
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }

    val detailItem = selectedDetailItem
    if (detailItem != null) {
        ItemDetailScreen(
            item = detailItem,
            user = user,
            reviews = reviewsForItem(detailItem.id),
            onDismiss = { selectedDetailItem = null },
            onEditItem = {
                itemToEdit = detailItem
                selectedDetailItem = null
            }
        )
        return
    }

    // Reject Dialog
    var bookingToDecline by remember { mutableStateOf<BookingRequest?>(null) }
    var declineReason by remember { mutableStateOf("") }

    val categories = listOf("Cameras", "Drones", "Electronics", "Audio & Sound", "Tools", "Mobility", "Camping")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(AppStrings.renterStudio(currentLanguage), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            Badge(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ) { Text(AppStrings.roleOwner(currentLanguage)) }
                        }
                        Text(
                            user.fullName.ifBlank { user.phoneOrEmail },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TopBarLanguageToggle(
                        currentLanguage = currentLanguage,
                        onLanguageChange = onLanguageChange
                    )
                    IconButton(onClick = { showNotifications = true }) {
                        BadgedBox(
                            badge = {
                                if (notifications.isNotEmpty()) {
                                    Badge(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ) { Text(notifications.size.coerceAtMost(99).toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = "Notifications")
                        }
                    }
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.Rounded.SmartToy, contentDescription = "SphereBot AI Help", tint = MaterialTheme.colorScheme.primary)
                    }

                    // Upgraded Overflow Menu for Vendor / Owner
                    Box {
                        IconButton(onClick = { showOptionsMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More Options")
                        }

                        DropdownMenu(
                            expanded = showOptionsMenu,
                            onDismissRequest = { showOptionsMenu = false },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(min = 220.dp)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                        Text(
                                            user.fullName.ifBlank { "Owner Account" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            user.effectiveEmail.ifBlank { user.effectivePhone }.ifBlank { "Vendor Partner" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    showSettings = true
                                },
                                leadingIcon = {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                user.fullName.take(1).uppercase().ifBlank { "O" },
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            DropdownMenuItem(
                                text = { Text("List New Asset") },
                                onClick = {
                                    showOptionsMenu = false
                                    selectedTab = 0
                                    isAddingItem = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            )

                            if (!user.isAdminOrSuper && onSwitchRole != null) {
                                DropdownMenuItem(
                                    text = { Text("Switch to Borrower Mode", fontWeight = FontWeight.SemiBold) },
                                    onClick = {
                                        showOptionsMenu = false
                                        onSwitchRole(UserRole.TAKER)
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.ShoppingBag, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                    }
                                )
                            }

                            DropdownMenuItem(
                                text = { Text("Account & Settings") },
                                onClick = {
                                    showOptionsMenu = false
                                    showSettings = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            )

                            DropdownMenuItem(
                                text = { Text("SphereBot AI Help & FAQ") },
                                onClick = {
                                    showOptionsMenu = false
                                    showHelp = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.SupportAgent, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                }
                            )

                            val isDark = currentThemeMode == com.rentsphere.app.ui.theme.AppThemeMode.DARK
                            DropdownMenuItem(
                                text = {
                                    Text(if (isDark) "Switch to Light Mode" else "Switch to Dark Mode")
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onThemeModeChange(
                                        if (isDark) com.rentsphere.app.ui.theme.AppThemeMode.LIGHT
                                        else com.rentsphere.app.ui.theme.AppThemeMode.DARK
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            DropdownMenuItem(
                                text = {
                                    Text("Sign Out", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onLogout()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Logout,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0 && !isAddingItem) {
                ExtendedFloatingActionButton(
                    onClick = { isAddingItem = true },
                    icon = { Icon(Icons.Rounded.Add, contentDescription = "Add New Asset") },
                    text = { Text("List Asset".tr(), fontWeight = FontWeight.Bold) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (user.isReKycRequired) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable { showSettings = true }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Re-KYC Verification Required".tr(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(
                                user.kycRejectionReason.ifBlank { "Admin has requested updated identity documents. Tap to complete Re-KYC." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }

            // Prominent Borrower <-> Owner Switcher (Single UID unlocks both roles after login)
            if (!user.isGuest && !user.isAdminOrSuper && onSwitchRole != null) {
                com.rentsphere.app.ui.common.WorkspaceRoleSwitcherBar(
                    user = user,
                    onSwitchRole = onSwitchRole,
                    onActivateRoleWithDetails = onActivateRoleWithDetails,
                    isSwitching = isSwitchingRole
                )
            }

            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = 12.dp
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = {
                        selectedTab = 0
                        isAddingItem = false
                    },
                    text = { Text("Dashboard & Calendar") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("${"My Assets".tr()} (${ownerItems.size})") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = {
                        selectedTab = 2
                        isAddingItem = false
                    },
                    text = { Text("${"Bookings & Delivery".tr()} (${incomingBookings.size})") }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = {
                        selectedTab = 3
                        isAddingItem = false
                    },
                    text = { Text("Earnings & Payouts") }
                )
            }

            when (selectedTab) {
                0 -> OwnerDashboardAndCalendarTab(
                    user = user,
                    ownerItems = ownerItems,
                    incomingBookings = incomingBookings,
                    disputes = ownerDisputes,
                    damageClaims = ownerDamageClaims,
                    onGoToAssets = { selectedTab = 1 },
                    onGoToBookings = { statusFilter ->
                        bookingStatusFilter = when (statusFilter) {
                            BookingStatus.PENDING_APPROVAL, BookingStatus.PENDING_PAYMENT, BookingStatus.PAYMENT_FAILED -> "PENDING"
                            BookingStatus.APPROVED_AWAITING_PICKUP, BookingStatus.READY_FOR_HANDOVER -> "PICKUP"
                            BookingStatus.ACTIVE_IN_USE -> "ACTIVE"
                            BookingStatus.RETURN_REQUESTED, BookingStatus.RETURN_SCHEDULED, BookingStatus.RETURN_IN_TRANSIT,
                            BookingStatus.RETURN_RECEIVED, BookingStatus.RETURN_INSPECTION_PENDING, BookingStatus.RETURN_INSPECTED,
                            BookingStatus.DEPOSIT_SETTLEMENT_PENDING -> "RETURNS"
                            BookingStatus.COMPLETED, BookingStatus.COMPLETED_RETURNED -> "COMPLETED"
                            BookingStatus.DECLINED, BookingStatus.CANCELLED, BookingStatus.EXPIRED -> "DECLINED"
                            BookingStatus.DISPUTED -> "DISPUTED"
                            null -> null
                        }
                        selectedTab = 2
                    },
                    onGoToEarnings = { selectedTab = 3 },
                    onOpenSettings = { showSettings = true }
                )
                1 -> {
                    // Listed Assets Tab (Add & Delete)
                    if (isAddingItem) {
                        // FILL UP PAGE TO ADD NEW ITEM
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Top Bar Header with Back / Close Button
                            item {
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { isAddingItem = false }) {
                                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Item List")
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Column {
                                                Text("List New Rental Asset", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                Text("Fill up asset details to publish", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { isAddingItem = false },
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Cancel")
                                        }
                                    }
                                }
                            }

                            // Form Fields Card
                            item {
                                ElevatedCard(
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.AddCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Fill Up Asset Information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }

                                        OutlinedTextField(
                                            value = title,
                                            onValueChange = { title = it },
                                            label = { Text("Asset Title (e.g. Sony A7IV Camera Kit)") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        // Category Chips
                                        Text("Category", style = MaterialTheme.typography.labelMedium)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(items = categories) { cat: String ->
                                                FilterChip(
                                                    selected = category == cat,
                                                    onClick = { category = cat },
                                                    label = { Text(cat) }
                                                )
                                            }
                                        }

                                        if (!user.isActuallyVerified) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    "KYC verification is required before publishing listings. Complete KYC in Account & Settings first.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedTextField(
                                                value = brand,
                                                onValueChange = { brand = it },
                                                label = { Text("Brand") },
                                                placeholder = { Text("e.g. Sony") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = model,
                                                onValueChange = { model = it },
                                                label = { Text("Model") },
                                                placeholder = { Text("e.g. A7 IV") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }

                                        Text("Item Condition", style = MaterialTheme.typography.labelMedium)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf("NEW" to "New", "LIKE_NEW" to "Like New", "GOOD" to "Good", "FAIR" to "Fair").forEach { (code, lbl) ->
                                                FilterChip(
                                                    selected = condition == code,
                                                    onClick = { condition = code },
                                                    label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                                                )
                                            }
                                        }

                                        OutlinedTextField(
                                            value = description,
                                            onValueChange = { description = it },
                                            label = { Text("Description & Included Accessories") },
                                            maxLines = 3,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = newItemPinCode,
                                                onValueChange = {
                                                    if (it.length <= 6 && it.all { ch -> ch.isDigit() }) {
                                                        newItemPinCode = it
                                                        if (it.length == 6) {
                                                            IndianPinCodeDirectory.lookup(it)?.let { info ->
                                                                newItemCity = info.city
                                                                newItemState = info.state
                                                            }
                                                        }
                                                    }
                                                },
                                                label = { Text("Pickup PIN") },
                                                placeholder = { Text("6-digit PIN") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = newTotalStock,
                                                onValueChange = { if (it.all { ch -> ch.isDigit() }) newTotalStock = it },
                                                label = { Text("Stock Qty") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(0.75f)
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = newItemCity,
                                                onValueChange = { newItemCity = it },
                                                label = { Text("City *") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = newItemState,
                                                onValueChange = { newItemState = it },
                                                label = { Text("State *") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedTextField(
                                                value = rate,
                                                onValueChange = { rate = it },
                                                label = { Text("Daily Rate (₹)") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = deposit,
                                                onValueChange = { deposit = it },
                                                label = { Text("Refundable Deposit (₹)") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }

                                        // Multi-Image Upload & Preview Section
                                        Text("Asset Images (Add Multiple Photos)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        MultipleImagePickerButton(
                                            buttonText = "Add Photos (Camera / Gallery)".tr(),
                                            folder = "items",
                                            onUploadImage = onUploadImage,
                                            onImagesUploaded = { urls ->
                                                urls.forEach { url ->
                                                    if (!imageUrlList.contains(url)) {
                                                        imageUrlList.add(url)
                                                    }
                                                }
                                            }
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = imageUrlInput,
                                                onValueChange = { imageUrlInput = it },
                                                label = { Text("Or Image Link (HTTPS)") },
                                                placeholder = { Text("https://example.com/item.jpg") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                onClick = {
                                                    if (imageUrlInput.isNotBlank()) {
                                                        val links = imageUrlInput.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                                        links.forEach { link ->
                                                            if (!imageUrlList.contains(link)) {
                                                                imageUrlList.add(link)
                                                            }
                                                        }
                                                        imageUrlInput = ""
                                                    }
                                                },
                                                enabled = imageUrlInput.isNotBlank(),
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                                            ) {
                                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Add")
                                            }
                                        }

                                        // Uploaded Images Thumbnails Strip
                                        if (imageUrlList.isNotEmpty()) {
                                            Text("${imageUrlList.size} image(s) added:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(items = imageUrlList) { url: String ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(80.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                                    ) {
                                                        AsyncImage(
                                                            model = url,
                                                            contentDescription = "Uploaded item photo",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                        IconButton(
                                                            onClick = { imageUrlList.remove(url) },
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .size(24.dp)
                                                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), RoundedCornerShape(bottomStart = 8.dp))
                                                        ) {
                                                            Icon(Icons.Rounded.Close, contentDescription = "Remove photo", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        Text("Max Geographic Reach Tier:", style = MaterialTheme.typography.labelMedium)
                                        GeoScope.entries.forEach { scope ->
                                            FilterChip(
                                                selected = maxScope == scope,
                                                onClick = { maxScope = scope },
                                                label = { Text("${scope.title} (${scope.subtitle})") },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { isAddingItem = false },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f).height(48.dp)
                                            ) {
                                                Text("Cancel")
                                            }

                                            Button(
                                                onClick = {
                                                    if (title.isNotBlank()) {
                                                        val allImages = (imageUrlList.toList() +
                                                                imageUrlInput.split(",").map { it.trim() }.filter { it.isNotBlank() }).distinct()
                                                        val parsedRate = rate.toIntOrNull() ?: 500
                                                        val parsedDeposit = deposit.toIntOrNull() ?: 2000
                                                        val parsedStock = (newTotalStock.toIntOrNull() ?: 1).coerceAtLeast(1)
                                                        if (onPublishItemFull != null) {
                                                            onPublishItemFull(
                                                                RentalItem(
                                                                    title = title.trim(),
                                                                    category = category.trim(),
                                                                    brand = brand.trim(),
                                                                    model = model.trim(),
                                                                    condition = condition,
                                                                    description = description.trim(),
                                                                    dailyRateInr = parsedRate,
                                                                    securityDepositInr = parsedDeposit,
                                                                    city = newItemCity.trim(),
                                                                    state = newItemState.trim(),
                                                                    pinCode = newItemPinCode.trim(),
                                                                    pickupPinCode = newItemPinCode.trim(),
                                                                    totalStock = parsedStock,
                                                                    maxSupportedScope = maxScope,
                                                                    imageUrls = allImages,
                                                                    imageUrl = allImages.firstOrNull().orEmpty()
                                                                )
                                                            )
                                                        } else {
                                                            onPublishItem(
                                                                title,
                                                                category,
                                                                description,
                                                                parsedRate,
                                                                parsedDeposit,
                                                                maxScope,
                                                                allImages
                                                            )
                                                        }
                                                        title = ""
                                                        brand = ""
                                                        model = ""
                                                        description = ""
                                                        imageUrlInput = ""
                                                        imageUrlList.clear()
                                                        rate = "1200"
                                                        deposit = "5000"
                                                        newTotalStock = "1"
                                                        isAddingItem = false
                                                    }
                                                },
                                                enabled = title.isNotBlank() && (newItemCity.isNotBlank() || newItemPinCode.length == 6),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(2f).height(48.dp)
                                            ) {
                                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text("Publish Asset", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // RENTER ITEM LIST PAGE (Shown by default and after adding)
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Header row with (+) button to fill up page
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("My Listed Assets (${ownerItems.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("Manage your rental inventory & availability", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Button(
                                        onClick = { isAddingItem = true },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = "Add Item", modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Add Item", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            highlightedListingBanner?.let { (bannerItem, isRejected) ->
                                item(key = "notif_highlighted_listing_${bannerItem.id}") {
                                    Card(
                                        shape = RoundedCornerShape(14.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isRejected) {
                                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
                                            } else {
                                                SuccessGreen.copy(alpha = 0.14f)
                                            }
                                        ),
                                        border = BorderStroke(
                                            1.5.dp,
                                            if (isRejected) MaterialTheme.colorScheme.error else SuccessGreen
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (isRejected) "Listing Needs Attention" else "Listing Approved & Live",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isRejected) MaterialTheme.colorScheme.onErrorContainer else SuccessGreen
                                                )
                                                IconButton(
                                                    onClick = { highlightedListingBanner = null },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss highlight", modifier = Modifier.size(16.dp))
                                                }
                                            }
                                            Text(
                                                text = bannerItem.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (isRejected && bannerItem.moderationReason.isNotBlank()) {
                                                Text(
                                                    text = "Reason: ${bannerItem.moderationReason}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        if (isRejected) {
                                                            itemToEdit = bannerItem
                                                        } else {
                                                            selectedDetailItem = bannerItem
                                                        }
                                                        highlightedListingBanner = null
                                                    },
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Text(if (isRejected) "Edit & Resubmit" else "Open Listing")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        if (isRejected && onSubmitListingAppeal != null) {
                                                            appealTargetItem = bannerItem
                                                        } else {
                                                            stockManageItem = bannerItem
                                                        }
                                                        highlightedListingBanner = null
                                                    },
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Text(if (isRejected && onSubmitListingAppeal != null) "Appeal Decision" else "Manage Stock")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (ownerItems.isEmpty()) {
                                item {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                                            Spacer(Modifier.height(12.dp))
                                            Text("No Assets Listed Yet", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                            Spacer(Modifier.height(4.dp))
                                            Text("Start earning passive income by listing your cameras, drones, tools, or equipment.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(16.dp))
                                            Button(
                                                onClick = { isAddingItem = true },
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Add Your First Item (+)", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            } else {
                                val sortedOwnerItems = highlightedListingBanner?.first?.id?.let { hiId ->
                                    ownerItems.sortedByDescending { it.id == hiId }
                                } ?: ownerItems
                                items(items = sortedOwnerItems, key = { it.id }) { item: RentalItem ->
                                    OwnerItemRow(
                                        item = item,
                                        onClick = { selectedDetailItem = item },
                                        onEdit = { itemToEdit = item },
                                        onManageStock = { stockManageItem = item },
                                        onDelete = { onDeleteItem(item.id) },
                                        onUpdateRecentPhoto = {
                                            photoUploadTarget = item.id to null
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // Bookings & Delivery Tab (All lifecycle states + FIFO/LIFO + Error/Retry)
                    val filteredBookings = remember(incomingBookings, bookingStatusFilter, bookingSortOrder) {
                        val baseList = when (bookingStatusFilter) {
                            "PENDING" -> incomingBookings.filter {
                                it.status == BookingStatus.PENDING_APPROVAL ||
                                    it.status == BookingStatus.PENDING_PAYMENT ||
                                    it.status == BookingStatus.PAYMENT_FAILED
                            }
                            "PICKUP" -> incomingBookings.filter {
                                it.status == BookingStatus.APPROVED_AWAITING_PICKUP ||
                                    it.status == BookingStatus.READY_FOR_HANDOVER
                            }
                            "ACTIVE" -> incomingBookings.filter { it.status == BookingStatus.ACTIVE_IN_USE }
                            "RETURNS" -> incomingBookings.filter {
                                it.status == BookingStatus.RETURN_REQUESTED ||
                                    it.status == BookingStatus.RETURN_SCHEDULED ||
                                    it.status == BookingStatus.RETURN_IN_TRANSIT ||
                                    it.status == BookingStatus.RETURN_RECEIVED ||
                                    it.status == BookingStatus.RETURN_INSPECTION_PENDING ||
                                    it.status == BookingStatus.RETURN_INSPECTED ||
                                    it.status == BookingStatus.DEPOSIT_SETTLEMENT_PENDING
                            }
                            "COMPLETED" -> incomingBookings.filter {
                                it.status == BookingStatus.COMPLETED ||
                                    it.status == BookingStatus.COMPLETED_RETURNED
                            }
                            "DECLINED" -> incomingBookings.filter {
                                it.status == BookingStatus.DECLINED ||
                                    it.status == BookingStatus.CANCELLED ||
                                    it.status == BookingStatus.EXPIRED
                            }
                            "DISPUTED" -> incomingBookings.filter { it.status == BookingStatus.DISPUTED }
                            else -> incomingBookings
                        }
                        if (bookingSortOrder == "FIRST_IN_FIRST") {
                            baseList.sortedBy { if (it.createdAt > 0L) it.createdAt else Long.MAX_VALUE }
                        } else {
                            baseList.sortedByDescending { it.createdAt }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Owner Booking Auto-Accept Controls (Default OFF; enforces all 11 backend checks)
                        if (onLoadOwnerAutoAcceptSettings != null && onSaveOwnerAutoAcceptSettings != null) {
                            item(key = "owner_auto_accept_settings") {
                                com.rentsphere.app.ui.admin.OwnerAutoAcceptSettingsCard(
                                    ownerCategories = ownerItems.map { it.category }.filter { it.isNotBlank() },
                                    onLoadSettings = onLoadOwnerAutoAcceptSettings,
                                    onSaveSettings = onSaveOwnerAutoAcceptSettings
                                )
                            }
                        }

                        // Header info card with sort, refresh and full lifecycle filter controls
                        item(key = "owner_bookings_controls") {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Booking Requests & Queue", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                            ) {
                                                Text(if (bookingSortOrder == "FIRST_IN_FIRST") "FIFO" else "Newest")
                                            }
                                            if (onRetryLoadBookings != null) {
                                                IconButton(
                                                    onClick = onRetryLoadBookings,
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh bookings", modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }

                                    // Sort selector chips
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = bookingSortOrder == "LAST_IN_FIRST",
                                            onClick = { bookingSortOrder = "LAST_IN_FIRST" },
                                            leadingIcon = { Icon(Icons.Rounded.South, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                            label = { Text("Newest First") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilterChip(
                                            selected = bookingSortOrder == "FIRST_IN_FIRST",
                                            onClick = { bookingSortOrder = "FIRST_IN_FIRST" },
                                            leadingIcon = { Icon(Icons.Rounded.North, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                            label = { Text("First In First (FIFO)") },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    val ownerBuckets = listOf(
                                        null to "All (${incomingBookings.size})",
                                        "PENDING" to "Pending (${incomingBookings.count { it.status == BookingStatus.PENDING_APPROVAL || it.status == BookingStatus.PENDING_PAYMENT || it.status == BookingStatus.PAYMENT_FAILED }})",
                                        "PICKUP" to "Pickup Ready (${incomingBookings.count { it.status == BookingStatus.APPROVED_AWAITING_PICKUP || it.status == BookingStatus.READY_FOR_HANDOVER }})",
                                        "ACTIVE" to "Active (${incomingBookings.count { it.status == BookingStatus.ACTIVE_IN_USE }})",
                                        "RETURNS" to "Returns (${incomingBookings.count { it.status == BookingStatus.RETURN_REQUESTED || it.status == BookingStatus.RETURN_SCHEDULED || it.status == BookingStatus.RETURN_IN_TRANSIT || it.status == BookingStatus.RETURN_RECEIVED || it.status == BookingStatus.RETURN_INSPECTION_PENDING || it.status == BookingStatus.RETURN_INSPECTED || it.status == BookingStatus.DEPOSIT_SETTLEMENT_PENDING }})",
                                        "COMPLETED" to "Completed (${incomingBookings.count { it.status == BookingStatus.COMPLETED || it.status == BookingStatus.COMPLETED_RETURNED }})",
                                        "DECLINED" to "Declined (${incomingBookings.count { it.status == BookingStatus.DECLINED || it.status == BookingStatus.CANCELLED || it.status == BookingStatus.EXPIRED }})",
                                        "DISPUTED" to "Disputed (${incomingBookings.count { it.status == BookingStatus.DISPUTED }})"
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(ownerBuckets, key = { it.first ?: "ALL" }) { (bucketKey, label) ->
                                            FilterChip(
                                                selected = bookingStatusFilter == bucketKey,
                                                onClick = {
                                                    bookingStatusFilter = if (bookingStatusFilter == bucketKey) null else bucketKey
                                                },
                                                label = { Text(label) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (!bookingsError.isNullOrBlank()) {
                            item(key = "owner_bookings_error") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            "Could not load booking requests",
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Text(
                                            bookingsError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        if (onRetryLoadBookings != null) {
                                            Button(onClick = onRetryLoadBookings) { Text("Retry") }
                                        }
                                    }
                                }
                            }
                        } else if (bookingsLoading && incomingBookings.isEmpty()) {
                            item(key = "owner_bookings_loading") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator()
                                        Text("Loading booking requests...", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else if (filteredBookings.isEmpty()) {
                            item(key = "owner_bookings_empty") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            if (bookingStatusFilter != null) "No Bookings Matching Filter" else "No Booking Requests Yet",
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            if (bookingStatusFilter != null) "Try selecting another status filter above." else "Incoming borrower requests will appear here with approval and OTP handover controls.",
                                            style = MaterialTheme.typography.bodySmall,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        } else {
                            items(items = filteredBookings, key = { it.id }) { booking: BookingRequest ->
                                RenterBookingCard(
                                    booking = booking,
                                    onApprove = { onApproveBooking(booking) },
                                    onDecline = { bookingToDecline = booking },
                                    onVerifyOtp = { otp -> onVerifyOtp(booking, otp) },
                                    onAssignReturnPartner = { partner -> onAssignReturnPartner(booking.id, partner) },
                                    onUpdateDeliveryTracking = { trackingUpdateBooking = booking },
                                    onUploadImage = onUploadImage,
                                    onConfirmHandover = onConfirmHandover,
                                    onManageReturnWorkflow = { returnWorkflowBooking = booking },
                                    onOpenDispute = {
                                        ownerDisputeTarget = booking
                                        showOwnerDisputeCentre = true
                                    },
                                    onRequestUploadPhoto = {
                                        photoUploadTarget = booking.itemId to booking.id
                                    }
                                )
                            }
                        }
                    }
                }

                else -> OwnerEarningsAndPayoutsTab(
                    user = user,
                    settlements = ownerSettlements,
                    disputes = ownerDisputes,
                    damageClaims = ownerDamageClaims,
                    onFetchEarnings = onFetchOwnerEarnings ?: { Result.success(OwnerEarningsSummary(ownerId = user.uid)) },
                    onInitiateSettlement = onInitiateOwnerSettlement ?: { _ -> Result.failure(IllegalStateException("Settlement engine unavailable")) },
                    onReconcileSettlement = onReconcileOwnerSettlement ?: { _ -> Result.success(emptyMap()) },
                    onSubmitPayoutOnboarding = onSubmitPayoutOnboarding ?: { _, _, _, _ -> Result.failure(IllegalStateException("Onboarding unavailable")) },
                    onOpenDisputeCentre = {
                        ownerDisputeTarget = null
                        showOwnerDisputeCentre = true
                    }
                )
            }
        }
    }

    // Decline Booking Dialog
    bookingToDecline?.let { booking ->
        AlertDialog(
            onDismissRequest = { bookingToDecline = null },
            title = { Text("Decline Booking Request") },
            text = {
                Column {
                    Text("Decline booking for \"${booking.itemTitle}\"? The borrower will be notified and inventory reservation will be released.")
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = declineReason,
                        onValueChange = { declineReason = it },
                        label = { Text("Reason for decline") },
                        placeholder = { Text("e.g. Asset undergoing scheduled maintenance") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeclineBooking(booking, declineReason)
                        bookingToDecline = null
                        declineReason = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Decline & Release Reservation")
                }
            },
            dismissButton = {
                TextButton(onClick = { bookingToDecline = null }) { Text("Cancel") }
            }
        )
    }

    // Upload Recent Condition Photo Dialog
    photoUploadTarget?.let { (itemId, bookingId) ->
        AlertDialog(
            onDismissRequest = {
                photoUploadTarget = null
                photoUrlInput = ""
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(if (bookingId != null) "Upload Condition Photo for Booking" else "Update Asset Recent Photo")
                }
            },
            text = {
                Column {
                    Text(
                        "Provide a direct image URL (HTTPS) displaying the asset's current physical condition for borrower transparency.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(12.dp))
                    SingleImagePickerButton(
                        buttonText = if (photoUrlInput.isBlank()) "Upload Condition Photo from Device" else "Replace Photo",
                        folder = "recent_photos",
                        onUploadImage = onUploadImage,
                        onImageUploaded = { photoUrlInput = it }
                    )
                    if (photoUrlInput.isNotBlank()) {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = photoUrlInput,
                                    contentDescription = "Condition preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { photoUrlInput = "" },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = photoUrlInput,
                        onValueChange = { photoUrlInput = it },
                        label = { Text("Or Image URL (HTTPS)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (photoUrlInput.isNotBlank()) {
                            onUploadRecentPhoto(itemId, bookingId, photoUrlInput)
                            photoUploadTarget = null
                            photoUrlInput = ""
                        }
                    },
                    enabled = photoUrlInput.isNotBlank()
                ) {
                    Text("Upload Photo")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        photoUploadTarget = null
                        photoUrlInput = ""
                    }
                ) { Text("Cancel") }
            }
        )
    }

    if (showSettings) {
        AppSettingsDialog(
            user = user,
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            onSubmitKyc = onSubmitKyc,
            onSubmitKycResult = onSubmitKycResult,
            onUploadImage = onUploadImage,
            onUploadKycDocument = onUploadKycDocument,
            onUpdateLocation = onUpdateLocation,
            onUpdateProfile = onUpdateProfile,
            onUpdateProfileWithPin = onUpdateProfileWithPin,
            onSwitchRole = onSwitchRole,
            isEmailVerified = isEmailVerified,
            onSendEmailVerification = onSendEmailVerification,
            onCheckEmailVerified = onCheckEmailVerified,
            onSaveNotificationPreferences = onSaveNotificationPreferences,
            onDeleteAccount = onDeleteAccount,
            onDismiss = { showSettings = false },
            onLogout = onLogout
        )
    }
    if (showHelp) {
        HelpSupportDialog(
            user = user,
            focusedTicket = focusedSupportTicket,
            onDismiss = {
                showHelp = false
                focusedSupportTicket = null
            },
            onSubmitTicket = onSubmitTicket
        )
    }
    if (showNotifications) {
        NotificationHistoryDialog(
            notifications = notifications,
            currentUser = user,
            onDismiss = { showNotifications = false },
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = onClearAllNotifications,
            onMarkAsRead = onMarkNotificationAsRead,
            onMarkAllAsRead = onMarkAllNotificationsAsRead,
            hasOsNotificationPermission = hasOsNotificationPermission,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onOpenNotification = onOpenNotification,
            onOpenSafeFallback = onOpenSafeFallback,
            onNotificationClick = if (onOpenNotification == null) {
                { notification ->
                    val event = notification.eventType.trim().uppercase()
                    when (event) {
                        "KYC_SUBMITTED", "KYC_APPROVED", "KYC_REJECTED", "RE_KYC" -> showSettings = true
                        "SUPPORT_TICKET_UPDATED", "SUPPORT_UPDATE" -> showHelp = true
                        "LISTING_APPROVED", "LISTING_REJECTED" -> {
                            isAddingItem = false
                            selectedTab = 1
                        }
                        else -> selectedTab = 2
                    }
                }
            } else null
        )
    }

    // Focused Incoming / Owner Booking Detail Modal (opened via notification tap)
    focusedOwnerBooking?.let { focusedBooking ->
        val liveBooking = incomingBookings.find { it.id == focusedBooking.id } ?: focusedBooking
        AlertDialog(
            onDismissRequest = { focusedOwnerBooking = null },
            title = {
                Column {
                    Text(liveBooking.itemTitle.ifBlank { "Rental Request" }, fontWeight = FontWeight.Bold)
                    Text(
                        "Status: ${liveBooking.status.displayTitle}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Booking ID: #${liveBooking.id.take(10)}", style = MaterialTheme.typography.bodySmall)
                    Text("Borrower: ${liveBooking.takerName.ifBlank { liveBooking.takerId }}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Duration: ${liveBooking.totalEffectiveDays} day(s) • Qty: ${liveBooking.quantity} • Total: ₹${liveBooking.rentalSubtotalInr + liveBooking.refundableDepositInr}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (liveBooking.declineReason.isNotBlank()) {
                        Text(
                            "Decline Reason: ${liveBooking.declineReason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (liveBooking.status == BookingStatus.PENDING_APPROVAL) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onApproveBooking(liveBooking)
                                    focusedOwnerBooking = null
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Approve")
                            }
                            OutlinedButton(
                                onClick = {
                                    onDeclineBooking(liveBooking, "Owner unavailable for requested dates")
                                    focusedOwnerBooking = null
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Decline")
                            }
                        }
                    } else if (liveBooking.status in setOf(
                            BookingStatus.RETURN_REQUESTED,
                            BookingStatus.RETURN_SCHEDULED,
                            BookingStatus.RETURN_IN_TRANSIT,
                            BookingStatus.RETURN_RECEIVED,
                            BookingStatus.RETURN_INSPECTION_PENDING,
                            BookingStatus.RETURN_INSPECTED
                        )
                    ) {
                        Button(
                            onClick = {
                                focusedOwnerBooking = null
                                returnWorkflowBooking = liveBooking
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Return Workflow")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { focusedOwnerBooking = null }) {
                    Text("Close")
                }
            }
        )
    }

    appealTargetItem?.let { targetItem ->
        if (onSubmitListingAppeal != null) {
            com.rentsphere.app.ui.admin.ListingAppealDialog(
                itemTitle = targetItem.title,
                rejectionReason = targetItem.moderationReason,
                onDismiss = { appealTargetItem = null },
                onSubmitAppeal = { reason -> onSubmitListingAppeal(targetItem.id, reason) }
            )
        }
    }

    // Edit Listed Asset Dialog
    itemToEdit?.let { targetItem ->
        var editTitle by remember(targetItem.id) { mutableStateOf(targetItem.title) }
        var editCategory by remember(targetItem.id) { mutableStateOf(targetItem.category) }
        var editDesc by remember(targetItem.id) { mutableStateOf(targetItem.description) }
        var editRate by remember(targetItem.id) { mutableStateOf(targetItem.dailyRateInr.toString()) }
        var editDeposit by remember(targetItem.id) { mutableStateOf(targetItem.securityDepositInr.toString()) }
        var editScope by remember(targetItem.id) { mutableStateOf(targetItem.maxSupportedScope) }
        val editImageList = remember(targetItem.id) {
            mutableStateListOf<String>().apply {
                addAll(targetItem.allDisplayImages())
            }
        }
        var newImageUrl by remember { mutableStateOf("") }

        // Inventory Management
        var editTotalStock by remember(targetItem.id) { mutableStateOf(targetItem.totalStock.toString()) }
        var editUnderMaintenance by remember(targetItem.id) { mutableStateOf(targetItem.underMaintenanceStock.toString()) }
        var editDamaged by remember(targetItem.id) { mutableStateOf(targetItem.damagedUnavailableStock.toString()) }
        var editInventoryLocation by remember(targetItem.id) { mutableStateOf(targetItem.inventoryLocation) }
        var editInventoryStatus by remember(targetItem.id) { mutableStateOf(targetItem.inventoryStatus) }

        // Delivery Coverage & Fulfillment
        var editAllowPickup by remember(targetItem.id) { mutableStateOf(targetItem.allowCustomerPickup) }
        var editAllowDelivery by remember(targetItem.id) { mutableStateOf(targetItem.allowVendorDelivery) }
        var editAllowCourier by remember(targetItem.id) { mutableStateOf(targetItem.allowCourierDelivery) }
        var editMaxDistance by remember(targetItem.id) { mutableStateOf(targetItem.maxVendorDeliveryDistanceKm.toInt().toString()) }
        var editDeliveryFee by remember(targetItem.id) { mutableStateOf(targetItem.vendorDeliveryFeeInr.toString()) }
        var editPickupAddress by remember(targetItem.id) { mutableStateOf(targetItem.pickupAddress) }
        var editPickupPinCode by remember(targetItem.id) { mutableStateOf(targetItem.pickupPinCode) }
        var editPinCodes by remember(targetItem.id) { mutableStateOf(targetItem.serviceablePinCodes.joinToString(", ")) }
        var editDistricts by remember(targetItem.id) { mutableStateOf(targetItem.serviceableDistricts.joinToString(", ")) }
        var editAllowDistrictWide by remember(targetItem.id) { mutableStateOf(targetItem.allowDistrictWideDelivery) }
        var editAllowStateWide by remember(targetItem.id) { mutableStateOf(targetItem.allowStateWideDelivery) }

        // Rental Duration Limits
        var editMinDurationHours by remember(targetItem.id) { mutableStateOf((targetItem.rentalSettings?.minimumDurationHours ?: 24).toString()) }
        var editMaxDurationHours by remember(targetItem.id) { mutableStateOf((targetItem.rentalSettings?.maximumDurationHours ?: 720).toString()) }
        var editMinAdvanceHours by remember(targetItem.id) { mutableStateOf((targetItem.rentalSettings?.minimumAdvanceBookingHours ?: 0).toString()) }
        var editMaxAdvanceDays by remember(targetItem.id) { mutableStateOf((targetItem.rentalSettings?.maximumAdvanceBookingDays ?: 90).toString()) }

        val parsedTotal = editTotalStock.toIntOrNull() ?: 1
        val parsedMaintenance = editUnderMaintenance.toIntOrNull() ?: 0
        val parsedDamaged = editDamaged.toIntOrNull() ?: 0
        val computedUsable = maxOf(0, parsedTotal - parsedMaintenance - parsedDamaged)

        AlertDialog(
            onDismissRequest = { itemToEdit = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Edit Rental Asset & Inventory")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Asset Title") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Category", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(items = categories) { cat: String ->
                            FilterChip(
                                selected = editCategory == cat,
                                onClick = { editCategory = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { editDesc = it },
                        label = { Text("Description & Condition") },
                        maxLines = 3,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editRate,
                            onValueChange = { editRate = it },
                            label = { Text("Daily Rate (₹)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editDeposit,
                            onValueChange = { editDeposit = it },
                            label = { Text("Deposit (₹)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // --- INVENTORY MANAGEMENT SECTION ---
                    HorizontalDivider()
                    Text("Owner Inventory Controls", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Usable Rental Stock:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text("$computedUsable units available", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editTotalStock,
                            onValueChange = { editTotalStock = it },
                            label = { Text("Total Stock") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editUnderMaintenance,
                            onValueChange = { editUnderMaintenance = it },
                            label = { Text("Maintenance") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editDamaged,
                            onValueChange = { editDamaged = it },
                            label = { Text("Damaged") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = editInventoryLocation,
                        onValueChange = { editInventoryLocation = it },
                        label = { Text("Inventory Warehouse / Store Location") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // --- RENTAL DURATION LIMITS ---
                    HorizontalDivider()
                    Text("Rental Duration & Booking Limits", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editMinDurationHours,
                            onValueChange = { editMinDurationHours = it },
                            label = { Text("Min Hours (e.g. 24)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editMaxDurationHours,
                            onValueChange = { editMaxDurationHours = it },
                            label = { Text("Max Hours (e.g. 720)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editMinAdvanceHours,
                            onValueChange = { editMinAdvanceHours = it },
                            label = { Text("Min Advance (Hrs)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editMaxAdvanceDays,
                            onValueChange = { editMaxAdvanceDays = it },
                            label = { Text("Max Advance (Days)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // --- DELIVERY & SERVICEABILITY COVERAGE ---
                    HorizontalDivider()
                    Text("Delivery & Pickup Coverage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Allow Customer Store Pickup", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = editAllowPickup, onCheckedChange = { editAllowPickup = it })
                    }

                    if (editAllowPickup) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = editPickupAddress,
                                onValueChange = { editPickupAddress = it },
                                label = { Text("Store Pickup Address") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = editPickupPinCode,
                                onValueChange = {
                                    if (it.length <= 6 && it.all { c -> c.isDigit() }) {
                                        editPickupPinCode = it
                                    }
                                },
                                label = { Text("Pickup PIN") },
                                placeholder = { Text("6-digit PIN") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        val pickupLookup = IndianPinCodeDirectory.lookup(editPickupPinCode)
                        if (pickupLookup != null) {
                            Text(
                                "📍 Auto-detected City: ${pickupLookup.city}, ${pickupLookup.state} (${pickupLookup.hubName})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Allow Vendor Direct Delivery", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = editAllowDelivery, onCheckedChange = { editAllowDelivery = it })
                    }

                    if (editAllowDelivery) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = editMaxDistance,
                                onValueChange = { editMaxDistance = it },
                                label = { Text("Max Radius (km)") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = editDeliveryFee,
                                onValueChange = { editDeliveryFee = it },
                                label = { Text("Delivery Fee (₹)") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        OutlinedTextField(
                            value = editPinCodes,
                            onValueChange = { editPinCodes = it },
                            label = { Text("Serviceable PIN Codes (comma-separated)") },
                            placeholder = { Text("560001, 560034, 560066") },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = editDistricts,
                            onValueChange = { editDistricts = it },
                            label = { Text("Covered Districts (comma-separated)") },
                            placeholder = { Text("Bengaluru Urban, Mysuru") },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = editAllowDistrictWide,
                                onCheckedChange = { editAllowDistrictWide = it }
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Enable District-Wide Delivery for listed districts", style = MaterialTheme.typography.bodySmall)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = editAllowStateWide,
                                onCheckedChange = { editAllowStateWide = it }
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Enable State-Wide Delivery for vendor state", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    // --- IMAGES ---
                    HorizontalDivider()
                    Text("Images (${editImageList.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    MultipleImagePickerButton(
                        buttonText = "Add Photos (Camera / Gallery)".tr(),
                        folder = "items",
                        onUploadImage = onUploadImage,
                        onImagesUploaded = { urls ->
                            urls.forEach { url ->
                                if (!editImageList.contains(url)) {
                                    editImageList.add(url)
                                }
                            }
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newImageUrl,
                            onValueChange = { newImageUrl = it },
                            label = { Text("Or Image Link (HTTPS)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (newImageUrl.isNotBlank()) {
                                    editImageList.add(newImageUrl.trim())
                                    newImageUrl = ""
                                }
                            },
                            enabled = newImageUrl.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text("Add")
                        }
                    }

                    if (editImageList.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(items = editImageList) { img: String ->
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = img,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    IconButton(
                                        onClick = { editImageList.remove(img) },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(20.dp)
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(12.dp))
                                    }
                                }
                            }
                        }
                    }

                    Text("Max Scope Reach:", style = MaterialTheme.typography.labelMedium)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        GeoScope.entries.forEachIndexed { index, scope ->
                            SegmentedButton(
                                selected = editScope == scope,
                                onClick = { editScope = scope },
                                shape = SegmentedButtonDefaults.itemShape(index, GeoScope.entries.size)
                            ) {
                                Text(scope.title.substringBefore("-"), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editTitle.isNotBlank()) {
                            val updatedItem = targetItem.copy(
                                title = editTitle.trim(),
                                category = editCategory.trim(),
                                description = editDesc.trim(),
                                dailyRateInr = editRate.toIntOrNull() ?: targetItem.dailyRateInr,
                                securityDepositInr = editDeposit.toIntOrNull() ?: targetItem.securityDepositInr,
                                maxSupportedScope = editScope,
                                imageUrls = editImageList.toList(),
                                imageUrl = editImageList.firstOrNull { it.isNotBlank() } ?: targetItem.imageUrl,
                                totalStock = parsedTotal,
                                underMaintenanceStock = parsedMaintenance,
                                damagedUnavailableStock = parsedDamaged,
                                inventoryLocation = editInventoryLocation.trim(),
                                inventoryStatus = editInventoryStatus.trim(),
                                allowCustomerPickup = editAllowPickup,
                                allowVendorDelivery = editAllowDelivery,
                                allowCourierDelivery = editAllowCourier,
                                maxVendorDeliveryDistanceKm = editMaxDistance.toDoubleOrNull() ?: targetItem.maxVendorDeliveryDistanceKm,
                                vendorDeliveryFeeInr = editDeliveryFee.toIntOrNull() ?: targetItem.vendorDeliveryFeeInr,
                                pickupAddress = editPickupAddress.trim(),
                                pickupPinCode = editPickupPinCode.trim(),
                                serviceablePinCodes = editPinCodes.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                serviceableDistricts = editDistricts.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                allowDistrictWideDelivery = editAllowDistrictWide,
                                allowStateWideDelivery = editAllowStateWide,
                                rentalSettings = (targetItem.rentalSettings ?: ProductRentalSettings()).copy(
                                    minimumDurationHours = editMinDurationHours.toIntOrNull() ?: 24,
                                    maximumDurationHours = editMaxDurationHours.toIntOrNull() ?: 720,
                                    minimumAdvanceBookingHours = editMinAdvanceHours.toIntOrNull() ?: 0,
                                    maximumAdvanceBookingDays = editMaxAdvanceDays.toIntOrNull() ?: 90
                                )
                            )

                            if (onEditItemFull != null) {
                                onEditItemFull(updatedItem)
                            } else {
                                onEditItem(
                                    targetItem.id,
                                    editTitle,
                                    editCategory,
                                    editDesc,
                                    editRate.toIntOrNull() ?: targetItem.dailyRateInr,
                                    editDeposit.toIntOrNull() ?: targetItem.securityDepositInr,
                                    editScope,
                                    editImageList.toList()
                                )
                            }
                            itemToEdit = null
                        }
                    },
                    enabled = editTitle.isNotBlank()
                ) {
                    Text("Save Changes")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToEdit = null }) { Text("Cancel") }
            }
        )
    }

    stockManageItem?.let { targetStockItem ->
        OwnerInventoryAdjustmentDialog(
            item = targetStockItem,
            auditLogs = inventoryAuditLogs,
            onUpdateInventory = onUpdateInventoryBackend ?: { _, _, _, _, _, _ ->
                Result.failure(IllegalStateException("Backend inventory engine unavailable"))
            },
            onSubmitForReview = onSubmitListingForReview ?: { _ ->
                Result.failure(IllegalStateException("Review submission unavailable"))
            },
            onDismiss = { stockManageItem = null }
        )
    }

    trackingUpdateBooking?.let { targetTrackBooking ->
        OwnerDeliveryTrackingDialog(
            booking = targetTrackBooking,
            onSaveTracking = onUpdateDeliveryTracking ?: { _, _, _, _, _, _ ->
                Result.failure(IllegalStateException("Tracking endpoint unavailable"))
            },
            onDismiss = { trackingUpdateBooking = null }
        )
    }

    returnWorkflowBooking?.let { targetReturnBooking ->
        OwnerReturnWorkflowDialog(
            booking = targetReturnBooking,
            observeReturnRequests = observeReturnRequestsForBooking,
            observeInspection = observeInspectionForBooking,
            observeDeposit = observeDepositForBooking,
            onUploadImage = onUploadImage,
            onApproveReturnRequest = onApproveReturnRequest ?: { Result.failure(IllegalStateException("Unavailable")) },
            onScheduleReturn = onScheduleReturn ?: { _, _ -> Result.failure(IllegalStateException("Unavailable")) },
            onConfirmReturnReceipt = onConfirmReturnReceipt ?: { _, _, _ -> Result.failure(IllegalStateException("Unavailable")) },
            onSubmitReturnInspection = onSubmitReturnInspection ?: { _, _, _, _, _, _ -> Result.failure(IllegalStateException("Unavailable")) },
            onSettleSecurityDeposit = onSettleSecurityDeposit ?: { Result.failure(IllegalStateException("Unavailable")) },
            onOpenDispute = {
                returnWorkflowBooking = null
                ownerDisputeTarget = targetReturnBooking
                showOwnerDisputeCentre = true
            },
            onDismiss = { returnWorkflowBooking = null }
        )
    }

    if (showOwnerDisputeCentre) {
        DisputeCentreDialog(
            currentUid = user.uid,
            disputes = ownerDisputes,
            bookings = incomingBookings,
            onUploadImage = onUploadImage,
            onCreateDispute = onCreateDispute ?: { _, _, _, _, _, _ -> Result.failure(IllegalStateException("Disputes unavailable")) },
            onSubmitEvidence = onSubmitDisputeEvidence ?: { _, _, _ -> Result.failure(IllegalStateException("Evidence unavailable")) },
            onRespondToDispute = onRespondToDispute ?: { _, _, _ -> Result.failure(IllegalStateException("Response unavailable")) },
            initialBookingForNewDispute = ownerDisputeTarget,
            onDismiss = {
                showOwnerDisputeCentre = false
                ownerDisputeTarget = null
            }
        )
    }
}

@Composable
private fun RenterBookingCard(
    booking: BookingRequest,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    onVerifyOtp: (String) -> Unit,
    onAssignReturnPartner: (DeliveryPartner) -> Unit,
    onUpdateDeliveryTracking: () -> Unit = {},
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onConfirmHandover: (suspend (bookingId: String, qrToken: String, enteredOtp: String, condition: String, accessories: List<String>, evidenceImages: List<String>, serialNumber: String, notes: String) -> Result<Map<String, Any>>)? = null,
    onManageReturnWorkflow: () -> Unit = {},
    onOpenDispute: () -> Unit = {},
    onRequestUploadPhoto: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    var otpInput by remember(booking.id) { mutableStateOf("") }
    var qrTokenInput by remember(booking.id) { mutableStateOf("") }
    var handoverSubmitting by remember(booking.id) { mutableStateOf(false) }
    var handoverError by remember(booking.id) { mutableStateOf<String?>(null) }
    var selectedPartner by remember { mutableStateOf(DeliveryPartner.BLUEDART_AIR) }

    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    booking.itemTitle,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (booking.isEarlyReturnRequested) {
                    RentSphereStatusPill(text = "Early Return", tone = StatusTone.WARNING)
                }
                RentSphereStatusPill(
                    text = booking.status.displayTitle,
                    tone = BookingLifecycleMapper.statusTone(booking.status)
                )
            }

            // Authoritative backend-driven booking lifecycle stepper
            BookingLifecycleStepper(status = booking.status)

            Text("Borrower: ${booking.takerName} (${booking.takerEmail}) • ${booking.totalEffectiveDays} Days (${booking.selectedScope.title}) • Qty: ${booking.quantity}")
            Text("Booking Total: ₹${booking.grandTotalInr} (Rental ₹${booking.rentalSubtotalInr} + Deposit ₹${booking.refundableDepositInr})", style = MaterialTheme.typography.bodySmall)

            if (booking.isCashOnDelivery) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SuccessGreen.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Cash on Delivery: Collect ₹${booking.grandTotalInr} from borrower before OTP handover",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SuccessGreen
                        )
                    }
                }
            }

            // Date, Time & Remaining Time Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (booking.status == BookingStatus.ACTIVE_IN_USE) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Requested on: ${booking.formattedBookingDate}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Start: ${booking.formattedStartDate}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.EventAvailable, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Return Due: ${booking.formattedEndDate}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                    }
                    if (booking.status == BookingStatus.ACTIVE_IN_USE) {
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Timer, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Remaining: ${booking.remainingTimeText()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = TertiaryLight
                            )
                        }
                        LinearProgressIndicator(
                            progress = { booking.progressFraction() },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }

            val trackingSummary = when {
                booking.deliveryTrackingStatus.isNotBlank() && !booking.trackingNumber.isNullOrBlank() ->
                    "Logistics: ${booking.deliveryTrackingStatus} • Ref: ${booking.trackingNumber} (${booking.trackingSource.ifBlank { "Manual" }})"
                booking.deliveryTrackingStatus.isNotBlank() ->
                    "Logistics Stage: ${booking.deliveryTrackingStatus} (Manual status tracking)"
                booking.deliveryPartner != null ->
                    "Logistics Partner: ${booking.deliveryPartner.displayName} • ${booking.trackingNumber ?: "Manual dispatch status pending"}"
                else -> "Logistics: Not scheduled yet (Tap Update Tracking below)"
            }
            Text(trackingSummary, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            OutlinedButton(
                onClick = onUpdateDeliveryTracking,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.LocalShipping, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Update Delivery / Pickup Tracking", style = MaterialTheme.typography.labelMedium)
            }

            // Early Return Request Alert from Borrower
            if (booking.isEarlyReturnRequested && booking.status == BookingStatus.ACTIVE_IN_USE) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FastForward, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                            Spacer(Modifier.width(8.dp))
                            Text("Borrower Requested Early Return", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                        if (booking.earlyReturnNotes.isNotBlank()) {
                            Text("Borrower Notes: \"${booking.earlyReturnNotes}\"", style = MaterialTheme.typography.bodySmall)
                        }
                        if (!booking.returnProofImageUrl.isNullOrBlank()) {
                            Text("Return Condition Proof Attached:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            AsyncImage(
                                model = booking.returnProofImageUrl,
                                contentDescription = "Return Proof",
                                modifier = Modifier
                                    .height(100.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Text(
                            "Enter the Borrower's 4-digit Return OTP below to accept early return and release deposit immediately.",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Recent Photo Request / Preview Section
            if (booking.isRecentPhotoRequested) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(8.dp))
                            Text("Borrower Requested Fresh Photo", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        }
                        Text("The borrower requested a photo of current item condition before handover.", style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = onRequestUploadPhoto,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Upload Recent Condition Photo")
                        }
                    }
                }
            } else if (!booking.recentConditionImageUrl.isNullOrBlank()) {
                Row(
                    modifier = Modifier.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = booking.recentConditionImageUrl,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Recent Condition Photo Shared", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = SuccessGreen)
                        Text("Visible to borrower for verification", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            when (booking.status) {
                BookingStatus.PENDING_APPROVAL -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onApprove,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Approve & Send OTP")
                        }
                        OutlinedButton(
                            onClick = onDecline,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Decline")
                        }
                    }
                }
                BookingStatus.APPROVED_AWAITING_PICKUP,
                BookingStatus.READY_FOR_HANDOVER -> {
                    var showHandoverInspection by remember(booking.id) { mutableStateOf(true) }
                    var handoverCondition by remember(booking.id) { mutableStateOf("GOOD") }
                    var serialNumberInput by remember(booking.id) { mutableStateOf("") }
                    var accessoriesText by remember(booking.id) { mutableStateOf("Primary item, Charger/Case") }
                    var conditionNotes by remember(booking.id) { mutableStateOf("Item inspected and in working condition") }
                    var accessoriesChecked by remember(booking.id) { mutableStateOf(true) }
                    val evidencePhotos = remember(booking.id) { mutableStateListOf<String>() }

                    if (booking.isCashOnDelivery) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Payment Due: Collect ₹${booking.grandTotalInr} in cash or UPI from borrower before entering their OTP!",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    Text("Dual Verification Handover System:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) otpInput = it },
                            placeholder = { Text("6-digit Borrower OTP") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        if (onConfirmHandover == null) {
                            Button(
                                onClick = {
                                    onVerifyOtp(otpInput)
                                    otpInput = ""
                                },
                                enabled = otpInput.length == 6,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Verify Pickup")
                            }
                        }
                    }

                    OutlinedTextField(
                        value = qrTokenInput,
                        onValueChange = { qrTokenInput = it.trim() },
                        label = { Text("QR Challenge Token") },
                        placeholder = { Text("Enter QR token shown by borrower") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = { showHandoverInspection = !showHandoverInspection },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showHandoverInspection) "Hide Handover Inspection" else "Physical Handover Inspection & Photos")
                    }

                    if (showHandoverInspection) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Item Condition Grade:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("EXCELLENT", "GOOD", "FAIR").forEach { grade ->
                                        FilterChip(
                                            selected = handoverCondition == grade,
                                            onClick = { handoverCondition = grade },
                                            label = { Text(grade, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = serialNumberInput,
                                    onValueChange = { serialNumberInput = it },
                                    label = { Text("Serial / Identifying Number (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = accessoriesChecked, onCheckedChange = { accessoriesChecked = it })
                                    Text("All included accessories verified & present", style = MaterialTheme.typography.bodySmall)
                                }
                                if (accessoriesChecked) {
                                    OutlinedTextField(
                                        value = accessoriesText,
                                        onValueChange = { accessoriesText = it },
                                        label = { Text("Verified Accessories (comma-separated)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                OutlinedTextField(
                                    value = conditionNotes,
                                    onValueChange = { conditionNotes = it },
                                    label = { Text("Physical condition notes") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                MultipleImagePickerButton(
                                    buttonText = "Add Handover Evidence Photos (${evidencePhotos.size})",
                                    folder = "handover",
                                    onUploadImage = onUploadImage,
                                    onImagesUploaded = { urls ->
                                        urls.forEach { url ->
                                            if (!evidencePhotos.contains(url)) evidencePhotos.add(url)
                                        }
                                    }
                                )
                                Text(
                                    "Physical handover verification records this inspection permanently and starts the server rental clock.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    handoverError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }

                    if (onConfirmHandover != null) {
                        Button(
                            onClick = {
                                if (!handoverSubmitting) {
                                    handoverSubmitting = true
                                    handoverError = null
                                    val accList = if (accessoriesChecked) {
                                        accessoriesText.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                    } else emptyList()
                                    coroutineScope.launch {
                                        onConfirmHandover(
                                            booking.id,
                                            qrTokenInput,
                                            otpInput,
                                            handoverCondition,
                                            accList,
                                            evidencePhotos.toList(),
                                            serialNumberInput.trim(),
                                            conditionNotes.trim()
                                        ).onSuccess {
                                            otpInput = ""
                                            qrTokenInput = ""
                                        }.onFailure { e ->
                                            handoverError = e.localizedMessage ?: "Handover verification failed."
                                        }
                                        handoverSubmitting = false
                                    }
                                }
                            },
                            enabled = otpInput.length == 6 && qrTokenInput.isNotBlank() && !handoverSubmitting,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (handoverSubmitting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Confirm Physical Handover & Start Rental")
                        }
                    }
                }
                BookingStatus.ACTIVE_IN_USE -> {
                    var showReturnInspectionDialog by remember { mutableStateOf(false) }
                    var selectedCondition by remember { mutableStateOf(ReturnInspectionCondition.SAME_CONDITION) }

                    if (booking.isOverdue) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("OVERDUE • Rental clock has exceeded the agreed due time.", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }

                    Text(
                        if (booking.isEarlyReturnRequested) "Early return requested! Enter Return OTP to release deposit:"
                        else "Rental in progress. On return, enter Borrower's 4-Digit Return OTP to release deposit:",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { if (it.length <= 6) otpInput = it },
                            placeholder = { Text("Return OTP") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onVerifyOtp(otpInput)
                                otpInput = ""
                            },
                            enabled = otpInput.length in 4..6,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Release Deposit")
                        }
                    }

                    OutlinedButton(
                        onClick = { showReturnInspectionDialog = !showReturnInspectionDialog },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showReturnInspectionDialog) "Hide Return Inspection" else "Conduct Return Condition Inspection")
                    }

                    if (showReturnInspectionDialog) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Select Return Condition:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                ReturnInspectionCondition.entries.forEach { cond ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = selectedCondition == cond,
                                            onClick = { selectedCondition = cond }
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Column {
                                            Text(cond.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                            Text(cond.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                if (selectedCondition == ReturnInspectionCondition.NORMAL_WEAR) {
                                    Text(
                                        "Policy Note: Normal wear and tear incurs ZERO damage deduction.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
                BookingStatus.RETURN_REQUESTED,
                BookingStatus.RETURN_SCHEDULED,
                BookingStatus.RETURN_IN_TRANSIT,
                BookingStatus.RETURN_RECEIVED,
                BookingStatus.RETURN_INSPECTION_PENDING,
                BookingStatus.RETURN_INSPECTED,
                BookingStatus.DEPOSIT_SETTLEMENT_PENDING,
                BookingStatus.DISPUTED -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onManageReturnWorkflow,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Manage Return, Inspection & Deposit")
                        }
                        if (booking.status == BookingStatus.DISPUTED) {
                            OutlinedButton(
                                onClick = onOpenDispute,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Open Dispute Centre")
                            }
                        }
                    }
                }
                BookingStatus.COMPLETED, BookingStatus.COMPLETED_RETURNED -> {
                    Text("Rental safely returned & settlement recorded.", color = SuccessGreen, style = MaterialTheme.typography.labelSmall)
                }
                BookingStatus.DECLINED -> {
                    Text("Declined: ${booking.declineReason}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun OwnerItemRow(
    item: RentalItem,
    onClick: () -> Unit = {},
    onEdit: () -> Unit = {},
    onManageStock: () -> Unit = {},
    onDelete: () -> Unit,
    onUpdateRecentPhoto: () -> Unit = {}
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val allImgs = item.allDisplayImages()
            if (allImgs.isNotEmpty()) {
                AsyncImage(
                    model = allImgs.first(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(item.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("₹${item.dailyRateInr}/day • Deposit: ₹${item.securityDepositInr} • ${item.category}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Stock: Avail ${item.availableStock}/${item.totalStock} • Res ${item.reservedStock} • Active ${item.activeRentalStock} • Maint ${item.underMaintenanceStock}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val statusColor = when {
                        item.effectiveModerationStatus.equals("APPROVED", true) && item.isApprovedByAdmin -> SuccessGreen
                        item.effectiveModerationStatus.equals("REJECTED", true) || item.effectiveModerationStatus.equals("SUSPENDED", true) -> MaterialTheme.colorScheme.error
                        else -> TertiaryLight
                    }
                    Icon(
                        imageVector = if (item.isApprovedByAdmin) Icons.Rounded.CheckCircle else Icons.Rounded.HourglassTop,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${item.effectiveModerationStatus} • ${item.inventoryStatus}",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
                if (item.recentConditionImageUrl.isNotBlank()) {
                    Text("Fresh condition photo uploaded", style = MaterialTheme.typography.labelSmall, color = SuccessGreen)
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tap to view product page", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Row {
                    IconButton(onClick = onManageStock) {
                        Icon(Icons.Rounded.Inventory, contentDescription = "Manage Stock", tint = MaterialTheme.colorScheme.tertiary)
                    }
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit Asset", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Row {
                    IconButton(onClick = onUpdateRecentPhoto) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Update Condition Photo", tint = MaterialTheme.colorScheme.secondary)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete Asset", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Asset") },
            text = { Text("Are you sure you want to remove \"${item.title}\" from RentSphere? Active rentals will remain unaffected.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete()
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminCommandScreen(
    adminUser: UserProfile = UserProfile(fullName = "Platform Governance Admin", role = UserRole.ADMIN, kycVerified = true, kycStatus = "VERIFIED"),
    allItems: List<RentalItem> = emptyList(),
    allUsers: List<UserProfile> = emptyList(),
    pendingKycUsers: List<UserProfile> = emptyList(),
    disputedBookings: List<BookingRequest> = emptyList(),
    pendingApprovalItems: List<RentalItem> = emptyList(),
    allDisputes: List<DisputeRecord> = emptyList(),
    onResolveDisputeRecord: (suspend (disputeId: String, decision: String, approvedDeductionPaise: Long, resolutionSummary: String, settleAfter: Boolean) -> Result<Unit>)? = null,
    notifications: List<EmailNotification> = emptyList(),
    reviewsForItem: (String) -> List<ItemReview> = { emptyList() },
    onApproveKyc: (UserProfile) -> Unit,
    onRejectKyc: (UserProfile, reason: String) -> Unit = { _, _ -> },
    onApproveItem: (RentalItem) -> Unit = {},
    onRejectItem: (RentalItem) -> Unit = {},
    onDeleteItem: (RentalItem) -> Unit = {},
    onBanUser: (UserProfile, reason: String) -> Unit = { _, _ -> },
    onUnbanUser: (UserProfile) -> Unit = {},
    onReKycUser: (UserProfile, reason: String) -> Unit = { _, _ -> },
    onResolveDispute: (BookingRequest, refundDepositToTaker: Boolean) -> Unit,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onSubmitTicket: (String, String, String) -> Unit = { _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onCreateUserAccount: (name: String, email: String, password: String, phone: String, role: UserRole, city: String, state: String, address: String, isKycVerified: Boolean) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onDeleteAccount: () -> Unit = {},
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    currentThemeMode: com.rentsphere.app.ui.theme.AppThemeMode = com.rentsphere.app.ui.theme.LocalThemeMode.current,
    onThemeModeChange: (com.rentsphere.app.ui.theme.AppThemeMode) -> Unit = {},
    currentLanguage: AppLanguage = LocalAppLanguage.current,
    onLanguageChange: (AppLanguage) -> Unit = {},
    supportTickets: List<SupportTicket> = emptyList(),
    onUpdateSupportTicket: (suspend (ticketId: String, status: String, resolutionNotes: String) -> Result<Map<String, Any>>)? = null,
    onLoadFinancialReport: (suspend () -> Result<AdminFinancialReport>)? = null,
    onLogout: () -> Unit
) {
    val effectiveItems = if (allItems.isNotEmpty()) allItems else pendingApprovalItems

    val canModerateItems = adminUser.canPerform(AdminPermission.MODERATE_ITEMS)
    val canBanUsers = adminUser.canPerform(AdminPermission.BAN_USERS)
    val canApproveKyc = adminUser.canPerform(AdminPermission.APPROVE_KYC)
    val canReKyc = adminUser.canPerform(AdminPermission.RE_KYC)
    val canResolveDisputes = adminUser.canPerform(AdminPermission.RESOLVE_DISPUTES)

    var selectedTab by remember { mutableIntStateOf(0) } // 0: Products, 1: Users, 2: KYC, 3: Disputes
    var showSettings by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showSupportTicketsDialog by remember { mutableStateOf(false) }
    var showFinancialReportDialog by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var showCreateUserDialog by remember { mutableStateOf(false) }
    var arbitratingDispute by remember { mutableStateOf<DisputeRecord?>(null) }

    // KYC Rejection Dialog State
    var kycUserToReject by remember { mutableStateOf<UserProfile?>(null) }
    var kycRejectionReasonInput by remember { mutableStateOf("") }
    var kycDocumentPreviewUrl by remember { mutableStateOf<String?>(null) }

    // Item Moderation State
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }
    var itemToDelete by remember { mutableStateOf<RentalItem?>(null) }
    var itemSearchQuery by remember { mutableStateOf("") }
    var itemStatusFilter by remember { mutableIntStateOf(0) } // 0: All, 1: Pending Approval, 2: Live in Search

    // User Moderation State (Ban / Unban / Re-KYC)
    var userSearchQuery by remember { mutableStateOf("") }
    var userRoleFilter by remember { mutableIntStateOf(0) } // 0: All, 1: Owners, 2: Borrowers, 3: Banned, 4: Re-KYC Required
    var userToBan by remember { mutableStateOf<UserProfile?>(null) }
    var banReasonInput by remember { mutableStateOf("") }
    var userToUnban by remember { mutableStateOf<UserProfile?>(null) }
    var userToReKyc by remember { mutableStateOf<UserProfile?>(null) }
    var reKycReasonInput by remember { mutableStateOf("") }

    val filteredItems = remember(effectiveItems, itemSearchQuery, itemStatusFilter) {
        effectiveItems.filter { item ->
            val matchesFilter = when (itemStatusFilter) {
                1 -> !item.isApprovedByAdmin
                2 -> item.isApprovedByAdmin
                else -> true
            }
            val q = itemSearchQuery.trim()
            val matchesQuery = q.isBlank() ||
                item.title.contains(q, ignoreCase = true) ||
                item.ownerName.contains(q, ignoreCase = true) ||
                item.ownerEmail.contains(q, ignoreCase = true) ||
                item.category.contains(q, ignoreCase = true) ||
                item.city.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    // Regular Admin sees ONLY accounts of Owners and Borrowers from their assigned area.
    // Other Admins and Super Super Admin accounts are strictly sequestered and hidden.
    val visibleUsers = remember(allUsers, adminUser) {
        allUsers.filter { user ->
            (user.role == UserRole.RENTER || user.role == UserRole.TAKER) && user.isInAdminArea(adminUser)
        }
    }
    val visiblePendingKycUsers = remember(pendingKycUsers, adminUser) {
        pendingKycUsers.filter { user ->
            (user.role == UserRole.RENTER || user.role == UserRole.TAKER) && user.isInAdminArea(adminUser)
        }
    }

    val filteredUsers = remember(visibleUsers, userSearchQuery, userRoleFilter) {
        visibleUsers.filter { user ->
            val matchesFilter = when (userRoleFilter) {
                1 -> user.role == UserRole.RENTER
                2 -> user.role == UserRole.TAKER
                3 -> user.isBanned
                4 -> user.kycStatus == "RE_KYC_REQUIRED"
                else -> true
            }
            val q = userSearchQuery.trim()
            val matchesQuery = q.isBlank() ||
                user.fullName.contains(q, ignoreCase = true) ||
                user.phoneOrEmail.contains(q, ignoreCase = true) ||
                user.city.contains(q, ignoreCase = true) ||
                user.state.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val detailItem = selectedDetailItem
    if (detailItem != null) {
        ItemDetailScreen(
            item = detailItem,
            user = adminUser,
            reviews = reviewsForItem(detailItem.id),
            onDismiss = { selectedDetailItem = null },
            onEditItem = null
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(AppStrings.adminConsole(currentLanguage), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                                Text(adminUser.adminLevel.ifBlank { "Admin" })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Area: ${adminUser.effectiveAdminArea}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                },
                actions = {
                    TopBarLanguageToggle(
                        currentLanguage = currentLanguage,
                        onLanguageChange = onLanguageChange
                    )
                    IconButton(onClick = { showNotifications = true }) {
                        BadgedBox(
                            badge = {
                                if (notifications.isNotEmpty()) {
                                    Badge { Text(notifications.size.coerceAtMost(99).toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = "Notifications")
                        }
                    }
                    if (onLoadFinancialReport != null) {
                        IconButton(onClick = { showFinancialReportDialog = true }) {
                            Icon(Icons.Rounded.Assessment, contentDescription = "Financial Report")
                        }
                    }
                    IconButton(onClick = {
                        if (onUpdateSupportTicket != null) showSupportTicketsDialog = true else showHelp = true
                    }) {
                        BadgedBox(
                            badge = {
                                val openCount = supportTickets.count { it.status == "OPEN" || it.status == "IN_PROGRESS" }
                                if (openCount > 0) {
                                    Badge { Text(openCount.coerceAtMost(99).toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.SupportAgent, contentDescription = "Support Tickets")
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = 12.dp
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("${"All Products".tr()} (${effectiveItems.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("${"Users & Moderation".tr()} (${visibleUsers.size})") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("${"KYC Verifications".tr()} (${visiblePendingKycUsers.size})") }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("${"Disputes".tr()} (${disputedBookings.size})") }
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        // All Products & Catalog Governance
                        item {
                            OutlinedTextField(
                                value = itemSearchQuery,
                                onValueChange = { itemSearchQuery = it },
                                placeholder = { Text("Search by title, owner, category, city...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (itemSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { itemSearchQuery = "" }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val pendingCount = effectiveItems.count { !it.isApprovedByAdmin }
                                val liveCount = effectiveItems.count { it.isApprovedByAdmin }
                                item {
                                    FilterChip(
                                        selected = itemStatusFilter == 0,
                                        onClick = { itemStatusFilter = 0 },
                                        label = { Text("All (${effectiveItems.size})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = itemStatusFilter == 1,
                                        onClick = { itemStatusFilter = 1 },
                                        label = { Text("Pending Approval ($pendingCount)") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = itemStatusFilter == 2,
                                        onClick = { itemStatusFilter = 2 },
                                        label = { Text("Live in Search ($liveCount)") }
                                    )
                                }
                            }
                        }

                        if (filteredItems.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Matching Assets Found", fontWeight = FontWeight.Bold)
                                        Text("Try adjusting the search query or status filter.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(filteredItems, key = { it.id }) { item ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { selectedDetailItem = item },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val firstImg = item.allDisplayImages().firstOrNull()
                                            if (!firstImg.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = firstImg,
                                                    contentDescription = item.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                                )
                                                Spacer(Modifier.width(10.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(item.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                Text("Owner: ${item.ownerName.ifBlank { "Host" }} (${item.ownerEmail}) • ${item.city}, ${item.state}", style = MaterialTheme.typography.bodySmall)
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AssistChip(onClick = {}, label = { Text(item.category) })
                                            if (item.isApprovedByAdmin) {
                                                AssistChip(
                                                    onClick = {},
                                                    label = { Text("Live in Search") },
                                                    leadingIcon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(14.dp)) },
                                                    colors = AssistChipDefaults.assistChipColors(containerColor = SuccessGreen.copy(alpha = 0.15f))
                                                )
                                            } else {
                                                AssistChip(
                                                    onClick = {},
                                                    label = { Text("Pending Approval") },
                                                    leadingIcon = { Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(14.dp)) },
                                                    colors = AssistChipDefaults.assistChipColors(containerColor = TertiaryLight.copy(alpha = 0.15f))
                                                )
                                            }
                                        }

                                        Text("Daily Rate: ₹${item.dailyRateInr} • Deposit: ₹${item.securityDepositInr} • Reach: ${item.maxSupportedScope.title}", style = MaterialTheme.typography.bodySmall)

                                        if (item.description.isNotBlank()) {
                                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Tap card to inspect full photos & details", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (canModerateItems) {
                                                if (!item.isApprovedByAdmin) {
                                                    Button(
                                                        onClick = { onApproveItem(item) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Approve")
                                                    }
                                                    OutlinedButton(
                                                        onClick = { onRejectItem(item) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Reject")
                                                    }
                                                } else {
                                                    OutlinedButton(
                                                        onClick = { onRejectItem(item) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TertiaryLight),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Rounded.PauseCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Revoke")
                                                    }
                                                }

                                                IconButton(
                                                    onClick = { itemToDelete = item }
                                                ) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete item", tint = MaterialTheme.colorScheme.error)
                                                }
                                            } else {
                                                Text(
                                                    "Catalog moderation locked",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }

                                            val ownerProfile = visibleUsers.find { it.uid == item.ownerId }
                                                ?: UserProfile(uid = item.ownerId, fullName = item.ownerName, phoneOrEmail = item.ownerEmail, role = UserRole.RENTER)
                                            if (!ownerProfile.isBanned && !ownerProfile.isAdminOrSuper && canBanUsers) {
                                                IconButton(
                                                    onClick = {
                                                        userToBan = ownerProfile
                                                        banReasonInput = "Fraudulent or non-compliant item listing: ${item.title}"
                                                    }
                                                ) {
                                                    Icon(Icons.Rounded.PersonOff, contentDescription = "Ban Owner", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // Users & Moderation Section (Owners & Borrowers in Assigned Area)
                        item {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.LocationCity, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text("Regional Jurisdiction: ${adminUser.effectiveAdminArea}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                        Text("Managing Owners and Borrowers exclusively registered in ${adminUser.effectiveAdminArea}. Administrative peers are sequestered.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("User Accounts", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    Text("Manage or create customer and owner accounts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(
                                    onClick = { showCreateUserDialog = true },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Create User")
                                }
                            }
                        }

                        item {
                            OutlinedTextField(
                                value = userSearchQuery,
                                onValueChange = { userSearchQuery = it },
                                placeholder = { Text("Search users by name, email, phone, city...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (userSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { userSearchQuery = "" }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val renterCount = visibleUsers.count { it.role == UserRole.RENTER }
                                val takerCount = visibleUsers.count { it.role == UserRole.TAKER }
                                val bannedCount = visibleUsers.count { it.isBanned }
                                val reKycCount = visibleUsers.count { it.kycStatus == "RE_KYC_REQUIRED" }
                                item {
                                    FilterChip(
                                        selected = userRoleFilter == 0,
                                        onClick = { userRoleFilter = 0 },
                                        label = { Text("All Users (${visibleUsers.size})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = userRoleFilter == 1,
                                        onClick = { userRoleFilter = 1 },
                                        label = { Text("Owners ($renterCount)") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = userRoleFilter == 2,
                                        onClick = { userRoleFilter = 2 },
                                        label = { Text("Borrowers ($takerCount)") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = userRoleFilter == 4,
                                        onClick = { userRoleFilter = 4 },
                                        label = { Text("Re-KYC ($reKycCount)") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = userRoleFilter == 3,
                                        onClick = { userRoleFilter = 3 },
                                        label = { Text("Banned ($bannedCount)") }
                                    )
                                }
                            }
                        }

                        if (filteredUsers.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.People, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Users Found", fontWeight = FontWeight.Bold)
                                        Text("No registered users match your query or role filter.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(filteredUsers, key = { it.uid.ifBlank { it.phoneOrEmail } }) { user ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (user.isBanned) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surface
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(user.fullName.ifBlank { "RentSphere Member" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Spacer(Modifier.width(6.dp))
                                                    AssistChip(
                                                        onClick = {},
                                                        label = { Text(user.role.label.substringBefore(" ")) }
                                                    )
                                                }
                                                Text(user.phoneOrEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }

                                            if (user.isBanned) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.error,
                                                    contentColor = MaterialTheme.colorScheme.onError
                                                ) {
                                                    Text("BANNED", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                }
                                            } else {
                                                Badge(
                                                    containerColor = SuccessGreen.copy(alpha = 0.2f),
                                                    contentColor = SuccessGreen
                                                ) {
                                                    Text("ACTIVE", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                }
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Location: ${user.city}, ${user.state}", style = MaterialTheme.typography.bodySmall)
                                            Text(
                                                text = if (user.isActuallyVerified) "KYC: Verified" else "KYC: ${user.kycStatus}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (user.isActuallyVerified) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (user.isBanned) {
                                            Card(
                                                shape = RoundedCornerShape(8.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text("Ban Reason:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                                    Text(user.banReason.ifBlank { "Suspended by platform administrator." }, style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Spacer(Modifier.weight(1f))
                                            if (!user.isAdminOrSuper) {
                                                if (canReKyc) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            userToReKyc = user
                                                            reKycReasonInput = ""
                                                        },
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(if (user.role == UserRole.RENTER) "Re-KYC Owner" else "Re-KYC Borrower")
                                                    }
                                                }
                                                if (user.isBanned) {
                                                    if (canBanUsers) {
                                                        Button(
                                                            onClick = { userToUnban = user },
                                                            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                            shape = RoundedCornerShape(10.dp)
                                                        ) {
                                                            Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                                            Spacer(Modifier.width(6.dp))
                                                            Text("Unban User")
                                                        }
                                                    }
                                                } else if (canBanUsers) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            userToBan = user
                                                            banReasonInput = ""
                                                        },
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.PersonOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(if (user.role == UserRole.RENTER) "Ban Owner" else "Ban Borrower")
                                                    }
                                                }
                                            } else {
                                                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                                    Text("System Administrator", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        // KYC Verifications for Assigned Jurisdiction
                        item {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text("Area KYC Submissions: ${adminUser.effectiveAdminArea}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                        Text("Reviewing pending identity documents exclusively for accounts residing in ${adminUser.effectiveAdminArea}.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }

                        if (visiblePendingKycUsers.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.Verified, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Pending KYC Verifications", fontWeight = FontWeight.Bold)
                                        Text("All registered members have been verified.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(visiblePendingKycUsers, key = { it.uid }) { user ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(user.fullName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                            Spacer(Modifier.width(8.dp))
                                            AssistChip(
                                                onClick = {},
                                                label = { Text(user.role.label.substringBefore(" ")) }
                                            )
                                            Spacer(Modifier.weight(1f))
                                            AssistChip(
                                                onClick = {},
                                                label = { Text(user.kycStatus) },
                                                colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                                            )
                                        }

                                        Text(
                                            "Email / Phone: ${user.phoneOrEmail} • Location: ${user.city}, ${user.state}",
                                            style = MaterialTheme.typography.bodySmall
                                        )

                                        if (user.kycDocumentNumber.isNotBlank()) {
                                            Card(
                                                shape = RoundedCornerShape(10.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(Icons.Rounded.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                    Spacer(Modifier.width(8.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            "${user.kycDocumentType.ifBlank { "Government ID" }}: ${user.maskedKycNumber}",
                                                            fontWeight = FontWeight.Bold,
                                                            style = MaterialTheme.typography.bodyMedium
                                                        )
                                                        Text("Submitted for compliance check", style = MaterialTheme.typography.labelSmall)
                                                    }
                                                    if (user.kycDocumentImageUrl.isNotBlank()) {
                                                        OutlinedButton(
                                                            onClick = { kycDocumentPreviewUrl = user.kycDocumentImageUrl },
                                                            shape = RoundedCornerShape(8.dp),
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                            modifier = Modifier.height(32.dp)
                                                        ) {
                                                            Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                                                            Spacer(Modifier.width(4.dp))
                                                            Text("View ID", style = MaterialTheme.typography.labelSmall)
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (canApproveKyc) {
                                                Button(
                                                    onClick = { onApproveKyc(user) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Approve KYC")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        kycUserToReject = user
                                                        kycRejectionReasonInput = ""
                                                    },
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("Decline")
                                                }
                                            }
                                            if (canReKyc) {
                                                OutlinedButton(
                                                    onClick = {
                                                        userToReKyc = user
                                                        reKycReasonInput = "Document verification requires updated identification proof"
                                                    },
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(2.dp))
                                                    Text("Re-KYC")
                                                }
                                            }
                                            if (canBanUsers && !user.isAdminOrSuper) {
                                                IconButton(
                                                    onClick = {
                                                        userToBan = user
                                                        banReasonInput = "Fraudulent or unverified identification document"
                                                    }
                                                ) {
                                                    Icon(Icons.Rounded.PersonOff, contentDescription = "Ban User", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        // Disputes (Structured Dispute Arbitration + Legacy Booking Disputes)
                        if (allDisputes.isNotEmpty()) {
                            items(allDisputes, key = { "adm_dsp_${it.id}" }) { dsp ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Dispute #${dsp.id.take(8)}: ${dsp.itemTitle.ifBlank { dsp.bookingId }}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                            AssistChip(onClick = {}, label = { Text(dsp.status) })
                                        }
                                        Text("Category: ${dsp.category} • Claimed: ₹${dsp.claimedAmountPaise / 100}", style = MaterialTheme.typography.bodySmall)
                                        Text("Reason: ${dsp.reason}", style = MaterialTheme.typography.bodySmall)
                                        if (dsp.borrowerResponse.isNotBlank()) Text("Borrower: ${dsp.borrowerResponse}", style = MaterialTheme.typography.labelSmall)
                                        if (dsp.ownerResponse.isNotBlank()) Text("Owner: ${dsp.ownerResponse}", style = MaterialTheme.typography.labelSmall)
                                        if (dsp.status != "RESOLVED" && canResolveDisputes && onResolveDisputeRecord != null) {
                                            Button(
                                                onClick = { arbitratingDispute = dsp },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Arbitrate & Resolve Dispute") }
                                        } else if (dsp.status == "RESOLVED") {
                                            Text("Verdict: ${dsp.resolutionDecision} (${dsp.resolutionSummary})", style = MaterialTheme.typography.labelSmall, color = SuccessGreen)
                                        }
                                    }
                                }
                            }
                        }

                        if (disputedBookings.isEmpty() && allDisputes.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.Gavel, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Active Escrow Disputes", fontWeight = FontWeight.Bold)
                                        Text("Peer-to-peer handovers operating normally with zero disputes.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else if (allDisputes.isEmpty()) {
                            items(disputedBookings, key = { it.id }) { booking ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Dispute: ${booking.itemTitle}", fontWeight = FontWeight.Bold)
                                        Text("Taker: ${booking.takerName} • Owner ID: ${booking.ownerId}")
                                        Text("Escrow Deposit Held: ₹${booking.refundableDepositInr}", color = MaterialTheme.colorScheme.primary)
                                        if (canResolveDisputes) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = { onResolveDispute(booking, true) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) { Text("Refund Taker") }
                                                Button(
                                                    onClick = { onResolveDispute(booking, false) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) { Text("Release to Owner") }
                                            }
                                        } else {
                                            Text(
                                                "Dispute arbitration requires authorization from Super Admin",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
    }

    arbitratingDispute?.let { targetDsp ->
        AdminDisputeArbitrationDialog(
            dispute = targetDsp,
            onResolve = { dId, dec, deduct, sum, settle ->
                onResolveDisputeRecord?.invoke(dId, dec, deduct, sum, settle)
                    ?: Result.failure(IllegalStateException("Arbitration handler unavailable"))
            },
            onDismiss = { arbitratingDispute = null }
        )
    }

    if (showSettings) {
        AppSettingsDialog(
            user = adminUser,
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            onUploadImage = onUploadImage,
            onUpdateProfile = onUpdateProfile,
            onDeleteAccount = onDeleteAccount,
            onDismiss = { showSettings = false },
            onLogout = onLogout
        )
    }
    if (showHelp) {
        HelpSupportDialog(user = adminUser, onDismiss = { showHelp = false }, onSubmitTicket = onSubmitTicket)
    }
    if (showSupportTicketsDialog && onUpdateSupportTicket != null) {
        AdminSupportTicketsDialog(
            tickets = supportTickets,
            onUpdateTicket = onUpdateSupportTicket,
            onDismiss = { showSupportTicketsDialog = false }
        )
    }
    if (showFinancialReportDialog && onLoadFinancialReport != null) {
        AdminFinancialReportDialog(
            onLoadReport = onLoadFinancialReport,
            onDismiss = { showFinancialReportDialog = false }
        )
    }
    if (showNotifications) {
        NotificationHistoryDialog(
            notifications = notifications,
            onDismiss = { showNotifications = false },
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = onClearAllNotifications,
            onNotificationClick = { notification ->
                showNotifications = false
                val text = "${notification.eventType} ${notification.subject} ${notification.body}".lowercase()
                when {
                    "kyc" in text || "verification" in text || "re_kyc" in text || "document" in text -> {
                        selectedTab = 2 // KYC tab
                    }
                    "dispute" in text || "arbitration" in text || "claim" in text -> {
                        selectedTab = 3 // Disputes tab
                    }
                    "user" in text || "account" in text || "ban" in text -> {
                        selectedTab = 1 // Users tab
                    }
                    else -> {
                        selectedTab = 0 // Products / Catalog tab
                    }
                }
            }
        )
    }

    // Admin KYC Rejection Dialog
    kycUserToReject?.let { user ->
        AlertDialog(
            onDismissRequest = { kycUserToReject = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Decline KYC Verification")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Decline identity verification for \"${user.fullName}\"? The user will receive an in-app notification explaining why their submission was not accepted.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = kycRejectionReasonInput,
                        onValueChange = { kycRejectionReasonInput = it },
                        label = { Text("Reason for Rejection") },
                        placeholder = { Text("e.g. Document photo blurry / expired ID") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRejectKyc(user, kycRejectionReasonInput)
                        kycUserToReject = null
                        kycRejectionReasonInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Decline KYC")
                }
            },
            dismissButton = {
                TextButton(onClick = { kycUserToReject = null }) { Text("Cancel") }
            }
        )
    }

    // KYC Document Preview Dialog
    kycDocumentPreviewUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { kycDocumentPreviewUrl = null },
            title = { Text("Submitted ID Document") },
            text = {
                AsyncImage(
                    model = url,
                    contentDescription = "ID Document Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            },
            confirmButton = {
                TextButton(onClick = { kycDocumentPreviewUrl = null }) { Text("Close") }
            }
        )
    }

    // User Ban Confirmation Dialog
    userToBan?.let { target ->
        AlertDialog(
            onDismissRequest = { userToBan = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PersonOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(if (target.role == UserRole.RENTER) "Ban Owner" else "Ban Borrower")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Ban \"${target.fullName}\" (${target.phoneOrEmail})? They will immediately lose platform access and cannot list, rent, or interact with escrow.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Select or enter a reason for suspension:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    val sampleReasons = listOf(
                        "Violation of safety policies",
                        "Fraudulent asset listings",
                        "Refusal to return rental gear",
                        "Counterfeit ID / KYC mismatch",
                        "Abusive behavior towards members"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sampleReasons) { reason ->
                            SuggestionChip(
                                onClick = { banReasonInput = reason },
                                label = { Text(reason, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = banReasonInput,
                        onValueChange = { banReasonInput = it },
                        label = { Text("Reason for ban") },
                        placeholder = { Text("e.g. Failure to return rental equipment on time") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBanUser(target, banReasonInput.ifBlank { "Violation of platform policies" })
                        userToBan = null
                        banReasonInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Confirm Ban")
                }
            },
            dismissButton = {
                TextButton(onClick = { userToBan = null }) { Text("Cancel") }
            }
        )
    }

    // User Unban Confirmation Dialog
    userToUnban?.let { target ->
        AlertDialog(
            onDismissRequest = { userToUnban = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = SuccessGreen)
                    Spacer(Modifier.width(8.dp))
                    Text("Unban User")
                }
            },
            text = {
                Text("Restore full platform access for \"${target.fullName}\" (${target.phoneOrEmail})? Their account suspension will be lifted immediately.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUnbanUser(target)
                        userToUnban = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                ) {
                    Text("Unban & Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { userToUnban = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Asset Confirmation Dialog
    itemToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete Asset Listing")
                }
            },
            text = {
                Text("Are you sure you want to permanently delete \"${target.title}\" (Owner: ${target.ownerName}) from RentSphere? This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteItem(target)
                        itemToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDelete = null }) { Text("Cancel") }
            }
        )
    }

    // User Re-KYC Request Confirmation Dialog
    userToReKyc?.let { target ->
        AlertDialog(
            onDismissRequest = { userToReKyc = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text("Request Re-KYC (${target.role.label.substringBefore(" ")})")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Require identity re-verification for \"${target.fullName}\" (${target.phoneOrEmail})? Their verified status will be paused and they will be prompted in App Settings to upload a fresh government ID.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Reason for Re-KYC:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    val reKycReasons = listOf(
                        "Periodic compliance audit",
                        "Expired government ID",
                        "Document blurry or mismatched",
                        "Updated regulatory policy",
                        "Suspicious account activity"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(reKycReasons) { reason ->
                            SuggestionChip(
                                onClick = { reKycReasonInput = reason },
                                label = { Text(reason, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reKycReasonInput,
                        onValueChange = { reKycReasonInput = it },
                        label = { Text("Reason for Re-KYC notice") },
                        placeholder = { Text("e.g. Please provide a clear, uncropped Aadhaar/Passport photo") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onReKycUser(target, reKycReasonInput.ifBlank { "Periodic identity re-verification requested by administrator." })
                        userToReKyc = null
                        reKycReasonInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    Text("Send Re-KYC Request")
                }
            },
            dismissButton = {
                TextButton(onClick = { userToReKyc = null }) { Text("Cancel") }
            }
        )
    }

    if (showCreateUserDialog) {
        CreateUserAccountDialog(
            onDismissRequest = { showCreateUserDialog = false },
            onCreateAccount = { name, email, pass, phone, role, city, state, address, isKyc ->
                onCreateUserAccount(name, email, pass, phone, role, city, state, address, isKyc)
                showCreateUserDialog = false
            }
        )
    }
}

data class SuperAdminActivityItem(
    val id: String,
    val type: String, // "ADMIN_AUDIT", "RENTAL_ORDER"
    val category: String, // "KYC", "CATALOG", "BAN", "ADMIN", "DISPUTE", "BOOKING"
    val title: String,
    val actorName: String,
    val actorEmail: String,
    val actorRole: String,
    val targetName: String,
    val targetEmail: String,
    val details: String,
    val timestamp: Long,
    val formattedTime: String
)

@Composable
fun DashboardMetricCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuperAdminCommandScreen(
    superAdminUser: UserProfile,
    allUsers: List<UserProfile> = emptyList(),
    allItems: List<RentalItem> = emptyList(),
    pendingKycUsers: List<UserProfile> = emptyList(),
    disputedBookings: List<BookingRequest> = emptyList(),
    allBookings: List<BookingRequest> = emptyList(),
    adminLogs: List<AdminActivityLog> = emptyList(),
    adminUserRecords: List<AdminUserRecord> = emptyList(),
    dashboardStats: AdminDashboardStats = AdminDashboardStats(),
    onRefreshDashboard: () -> Unit = {},
    notifications: List<EmailNotification> = emptyList(),
    reviewsForItem: (String) -> List<ItemReview> = { emptyList() },
    onUpdateAdminPermissions: (targetAdmin: UserProfile, permissions: List<String>, level: String, area: String) -> Unit = { _, _, _, _ -> },
    onPromoteAdmin: (targetUser: UserProfile, permissions: List<String>, level: String) -> Unit = { _, _, _ -> },
    onCreateAdminWithKyc: (name: String, email: String, password: String, phone: String, city: String, state: String, docType: String, docNumber: String, docImageUrl: String, permissions: List<String>, level: String, area: String) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onDemoteAdmin: (targetAdmin: UserProfile) -> Unit = {},
    onBanAdmin: (targetAdmin: UserProfile, reason: String) -> Unit = { _, _ -> },
    onUnbanAdmin: (targetAdmin: UserProfile) -> Unit = {},
    onApproveKyc: (UserProfile) -> Unit = {},
    onRejectKyc: (UserProfile, reason: String) -> Unit = { _, _ -> },
    onReKycUser: (UserProfile, reason: String) -> Unit = { _, _ -> },
    onApproveItem: (RentalItem) -> Unit = {},
    onRejectItem: (RentalItem) -> Unit = {},
    onDeleteItem: (RentalItem) -> Unit = {},
    onBanUser: (UserProfile, reason: String) -> Unit = { _, _ -> },
    onUnbanUser: (UserProfile) -> Unit = {},
    onResolveDispute: (BookingRequest, refundDepositToTaker: Boolean) -> Unit = { _, _ -> },
    onEditUserProfile: (targetUid: String, name: String, phone: String, role: UserRole, city: String, state: String, area: String, kyc: String, level: String, perms: List<String>) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onDeleteUserAccount: (targetUser: UserProfile, onResult: (Result<Unit>) -> Unit) -> Unit = { _, _ -> },
    onSuspendPlatformAccount: (targetUid: String, reason: String, onResult: (Result<Unit>) -> Unit) -> Unit = { _, _, _ -> },
    onBanPlatformAccount: (targetUid: String, reason: String, onResult: (Result<Unit>) -> Unit) -> Unit = { _, _, _ -> },
    onReactivatePlatformAccount: (targetUid: String, reason: String, onResult: (Result<Unit>) -> Unit) -> Unit = { _, _, _ -> },
    onViewAccountDetails: (targetUid: String, onResult: (Result<PlatformAccountDetails>) -> Unit) -> Unit = { _, _ -> },
    onForceVerifyKyc: (targetUser: UserProfile) -> Unit = {},
    onEditRentalItem: (itemId: String, title: String, cat: String, desc: String, rate: Int, deposit: Int, scope: GeoScope, city: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onOverrideBookingStatus: (booking: BookingRequest, newStatus: BookingStatus, notes: String) -> Unit = { _, _, _ -> },
    onDeleteBooking: (bookingId: String, title: String) -> Unit = { _, _ -> },
    onDispatchBroadcast: (title: String, message: String) -> Unit = { _, _ -> },
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onSubmitTicket: (String, String, String) -> Unit = { _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onCreateUserAccount: (name: String, email: String, password: String, phone: String, role: UserRole, city: String, state: String, address: String, isKycVerified: Boolean) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onDeleteAccount: () -> Unit = {},
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    currentThemeMode: com.rentsphere.app.ui.theme.AppThemeMode = com.rentsphere.app.ui.theme.LocalThemeMode.current,
    onThemeModeChange: (com.rentsphere.app.ui.theme.AppThemeMode) -> Unit = {},
    currentLanguage: AppLanguage = LocalAppLanguage.current,
    onLanguageChange: (AppLanguage) -> Unit = {},
    supportTickets: List<SupportTicket> = emptyList(),
    onUpdateSupportTicket: (suspend (ticketId: String, status: String, resolutionNotes: String) -> Result<Map<String, Any>>)? = null,
    onLoadFinancialReport: (suspend () -> Result<AdminFinancialReport>)? = null,
    onLoadPlatformConfig: (suspend () -> Result<PlatformConfigRecord>)? = null,
    onUpdatePlatformConfig: (suspend (config: PlatformConfigRecord, reason: String) -> Result<PlatformConfigRecord>)? = null,
    onLogout: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Admins, 1: Audit Tracker, 2: Master KYC, 3: Catalog, 4: Disputes
    var showSettings by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showSupportTicketsDialog by remember { mutableStateOf(false) }
    var showFinancialReportDialog by remember { mutableStateOf(false) }
    var showPlatformConfigDialog by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }

    // User Creation Dialog State
    var showCreateUserDialog by remember { mutableStateOf(false) }

    // Admin Creation with KYC Dialog State
    var showCreateAdminDialog by remember { mutableStateOf(false) }
    var newAdminName by remember { mutableStateOf("") }
    var newAdminEmail by remember { mutableStateOf("") }
    var newAdminPassword by remember { mutableStateOf("") }
    var newAdminPhone by remember { mutableStateOf("") }
    var newAdminCity by remember { mutableStateOf("Bengaluru") }
    var newAdminState by remember { mutableStateOf("Karnataka") }
    var newAdminArea by remember { mutableStateOf("Bengaluru, Karnataka") }
    var newAdminDocType by remember { mutableStateOf("Aadhaar Card") }
    var newAdminDocNumber by remember { mutableStateOf("") }
    var newAdminDocImageUrl by remember { mutableStateOf("") }
    var newAdminLevel by remember { mutableStateOf("LEVEL_1") }
    var newAdminPermissions by remember {
        mutableStateOf(listOf(
            AdminPermission.APPROVE_KYC,
            AdminPermission.RE_KYC,
            AdminPermission.MODERATE_ITEMS,
            AdminPermission.BAN_USERS,
            AdminPermission.RESOLVE_DISPUTES
        ))
    }
    var createAdminError by remember { mutableStateOf<String?>(null) }

    // Admin Management Dialog States
    var adminToEditPermissions by remember { mutableStateOf<UserProfile?>(null) }
    var editPermissionsList by remember { mutableStateOf<List<String>>(emptyList()) }
    var editAdminLevel by remember { mutableStateOf("LEVEL_1") }
    var editAdminArea by remember { mutableStateOf("") }
    var adminToBan by remember { mutableStateOf<UserProfile?>(null) }
    var adminBanReason by remember { mutableStateOf("") }
    var adminToDemote by remember { mutableStateOf<UserProfile?>(null) }
    var adminToUnban by remember { mutableStateOf<UserProfile?>(null) }

    // Promote User to Admin Dialog State
    var showPromoteDialog by remember { mutableStateOf(false) }
    var promoteSearchQuery by remember { mutableStateOf("") }
    var selectedUserToPromote by remember { mutableStateOf<UserProfile?>(null) }
    var promotePermissionsList by remember {
        mutableStateOf<List<String>>(listOf(AdminPermission.APPROVE_KYC, AdminPermission.MODERATE_ITEMS))
    }
    var promoteLevel by remember { mutableStateOf("LEVEL_1") }

    // Audit Tracker Search & Filter
    var auditSearchQuery by remember { mutableStateOf("") }
    var auditActionFilter by remember { mutableIntStateOf(0) } // 0: All, 1: KYC, 2: Products, 3: Bans, 4: Admin, 5: Disputes

    // Master KYC Search & Filter
    var kycSubTab by remember { mutableIntStateOf(0) } // 0: Pending, 1: All Users
    var kycSearchQuery by remember { mutableStateOf("") }
    var kycUserToReject by remember { mutableStateOf<UserProfile?>(null) }
    var kycRejectionReason by remember { mutableStateOf("") }
    var kycPreviewUrl by remember { mutableStateOf<String?>(null) }
    var userToReKyc by remember { mutableStateOf<UserProfile?>(null) }
    var reKycReasonInput by remember { mutableStateOf("") }
    var userToBan by remember { mutableStateOf<UserProfile?>(null) }
    var banReasonInput by remember { mutableStateOf("") }
    var userToUnban by remember { mutableStateOf<UserProfile?>(null) }

    // Account Profile Inspector State
    var selectedProfileUser by remember { mutableStateOf<UserProfile?>(null) }

    // Renter Catalog Browser State
    var browsingRenter by remember { mutableStateOf<UserProfile?>(null) }
    var renterCatalogSearchQuery by remember { mutableStateOf("") }

    // All Accounts Directory Filter State
    var accountsSearchQuery by remember { mutableStateOf("") }
    var accountsRoleFilter by remember { mutableIntStateOf(0) } // 0: All, 1: Admins, 2: Owners, 3: Borrowers, 4: Super Super Admin, 5: Banned, 6: Re-KYC Required, 7: Pending KYC

    // Unified Activity Tracker State
    var activitySearchQuery by remember { mutableStateOf("") }
    var activityFilter by remember { mutableIntStateOf(0) } // 0: All, 1: Rentals, 2: Admin Audit, 3: Disputes, 4: KYC, 5: Bans
    var filterActivityByUser by remember { mutableStateOf<UserProfile?>(null) }

    // Catalog Mode: 0 = Items Grid, 1 = By Renter
    var catalogViewMode by remember { mutableIntStateOf(0) }

    // Catalog State
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }
    var itemToDelete by remember { mutableStateOf<RentalItem?>(null) }
    var itemSearchQuery by remember { mutableStateOf("") }
    var itemStatusFilter by remember { mutableIntStateOf(0) }

    // Root Account Edit Dialog State
    var userToEdit by remember { mutableStateOf<UserProfile?>(null) }
    var editFullName by remember { mutableStateOf("") }
    var editPhoneOrEmail by remember { mutableStateOf("") }
    var editUserRole by remember { mutableStateOf(UserRole.TAKER) }
    var editCity by remember { mutableStateOf("") }
    var editState by remember { mutableStateOf("") }
    var editAssignedArea by remember { mutableStateOf("") }
    var editKycStatus by remember { mutableStateOf("NOT_SUBMITTED") }
    var editUserAdminLevel by remember { mutableStateOf("LEVEL_1") }
    var editUserPermissions by remember { mutableStateOf<List<String>>(emptyList()) }

    // Root Delete Account Dialog State
    var userToDelete by remember { mutableStateOf<UserProfile?>(null) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    var accountDeletionError by remember { mutableStateOf<String?>(null) }

    // Global User Management Dialog States
    var selectedUserForDetails by remember { mutableStateOf<UserProfile?>(null) }
    var userDetailsData by remember { mutableStateOf<PlatformAccountDetails?>(null) }
    var isLoadingUserDetails by remember { mutableStateOf(false) }

    var userToSuspendGlobal by remember { mutableStateOf<UserProfile?>(null) }
    var suspendGlobalReason by remember { mutableStateOf("") }
    var isSuspendingGlobal by remember { mutableStateOf(false) }
    var suspendGlobalError by remember { mutableStateOf<String?>(null) }

    var userToBanGlobal by remember { mutableStateOf<UserProfile?>(null) }
    var banGlobalReason by remember { mutableStateOf("") }
    var isBanningGlobal by remember { mutableStateOf(false) }
    var banGlobalError by remember { mutableStateOf<String?>(null) }

    var userToReactivateGlobal by remember { mutableStateOf<UserProfile?>(null) }
    var reactivateGlobalReason by remember { mutableStateOf("") }
    var isReactivatingGlobal by remember { mutableStateOf(false) }
    var reactivateGlobalError by remember { mutableStateOf<String?>(null) }

    // Root Item Edit Dialog State
    var itemToEditSuperAdmin by remember { mutableStateOf<RentalItem?>(null) }
    var editItemTitle by remember { mutableStateOf("") }
    var editItemCategory by remember { mutableStateOf("Cameras") }
    var editItemDescription by remember { mutableStateOf("") }
    var editItemRate by remember { mutableStateOf("1200") }
    var editItemDeposit by remember { mutableStateOf("5000") }
    var editItemScope by remember { mutableStateOf(GeoScope.NATIONAL) }
    var editItemCity by remember { mutableStateOf("") }

    // Root Booking Override & Delete States
    var bookingToOverride by remember { mutableStateOf<BookingRequest?>(null) }
    var overrideStatusTarget by remember { mutableStateOf(BookingStatus.COMPLETED_RETURNED) }
    var overrideNotesInput by remember { mutableStateOf("") }
    var bookingToDelete by remember { mutableStateOf<BookingRequest?>(null) }
    var orderEscrowFilter by remember { mutableIntStateOf(0) } // 0: All Orders, 1: Disputes, 2: Active, 3: Awaiting Pickup, 4: Completed, 5: Pending
    var orderSearchQuery by remember { mutableStateOf("") }

    // Global Broadcast Dialog State
    var showBroadcastDialog by remember { mutableStateOf(false) }
    var broadcastTitle by remember { mutableStateOf("") }
    var broadcastMessage by remember { mutableStateOf("") }

    // Derived Lists
    val adminUsers = remember(allUsers) {
        allUsers.filter { it.role == UserRole.ADMIN }
    }

    val nonAdminUsers = remember(allUsers) {
        allUsers.filter { !it.isAdminOrSuper }
    }

    val allRenters = remember(allUsers) {
        allUsers.filter { it.role == UserRole.RENTER }
    }

    val filteredAdmins = remember(adminUsers) {
        adminUsers
    }

    val filteredAccounts = remember(allUsers, accountsSearchQuery, accountsRoleFilter) {
        allUsers.filter { user ->
            val matchesFilter = when (accountsRoleFilter) {
                1 -> user.role == UserRole.ADMIN
                2 -> user.role == UserRole.RENTER
                3 -> user.role == UserRole.TAKER
                4 -> user.role == UserRole.SUPER_ADMIN
                5 -> user.isBanned
                6 -> user.kycStatus == "RE_KYC_REQUIRED"
                7 -> user.kycStatus == "PENDING"
                else -> true
            }
            val q = accountsSearchQuery.trim()
            val matchesQuery = q.isBlank() ||
                user.fullName.contains(q, ignoreCase = true) ||
                user.phoneOrEmail.contains(q, ignoreCase = true) ||
                user.city.contains(q, ignoreCase = true) ||
                user.state.contains(q, ignoreCase = true) ||
                user.uid.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val unifiedActivities = remember(adminLogs, allBookings) {
        val list = mutableListOf<SuperAdminActivityItem>()
        for (log in adminLogs) {
            list.add(
                SuperAdminActivityItem(
                    id = "log_${log.id}",
                    type = "ADMIN_AUDIT",
                    category = when {
                        log.action.contains("KYC") -> "KYC"
                        log.action.contains("ITEM") -> "CATALOG"
                        log.action.contains("BAN") -> "BAN"
                        log.action.contains("ADMIN") -> "ADMIN"
                        log.action.contains("DISPUTE") -> "DISPUTE"
                        else -> "ADMIN"
                    },
                    title = log.action.replace("_", " "),
                    actorName = log.adminName,
                    actorEmail = log.adminEmail,
                    actorRole = log.adminRole,
                    targetName = log.targetName,
                    targetEmail = "",
                    details = log.details,
                    timestamp = log.timestamp,
                    formattedTime = log.formattedTimestamp
                )
            )
        }
        for (b in allBookings) {
            list.add(
                SuperAdminActivityItem(
                    id = "booking_${b.id}",
                    type = "RENTAL_ORDER",
                    category = when (b.status) {
                        BookingStatus.DISPUTED -> "DISPUTE"
                        BookingStatus.DECLINED -> "DECLINED"
                        BookingStatus.COMPLETED_RETURNED -> "COMPLETED"
                        BookingStatus.ACTIVE_IN_USE -> "ACTIVE"
                        else -> "BOOKING"
                    },
                    title = "Rental: ${b.itemTitle}",
                    actorName = b.takerName,
                    actorEmail = b.takerEmail,
                    actorRole = "Borrower",
                    targetName = b.itemTitle,
                    targetEmail = b.ownerEmail,
                    details = "Duration: ${b.totalEffectiveDays}d • Subtotal: ₹${b.rentalSubtotalInr} • Deposit: ₹${b.refundableDepositInr} • Status: ${b.status.displayTitle}",
                    timestamp = b.createdAt,
                    formattedTime = b.formattedBookingDate
                )
            )
        }
        list.sortByDescending { it.timestamp }
        list
    }

    val filteredUnifiedActivities = remember(unifiedActivities, activitySearchQuery, activityFilter, filterActivityByUser) {
        unifiedActivities.filter { item ->
            val userFilter = filterActivityByUser
            val matchesUser = userFilter == null ||
                item.actorEmail.equals(userFilter.phoneOrEmail, ignoreCase = true) ||
                item.actorName.contains(userFilter.fullName, ignoreCase = true) ||
                item.targetEmail.equals(userFilter.phoneOrEmail, ignoreCase = true) ||
                item.targetName.contains(userFilter.fullName, ignoreCase = true)

            val matchesFilter = when (activityFilter) {
                1 -> item.type == "RENTAL_ORDER"
                2 -> item.type == "ADMIN_AUDIT"
                3 -> item.category == "DISPUTE"
                4 -> item.category == "KYC"
                5 -> item.category == "BAN"
                else -> true
            }

            val q = activitySearchQuery.trim()
            val matchesQuery = q.isBlank() ||
                item.title.contains(q, ignoreCase = true) ||
                item.actorName.contains(q, ignoreCase = true) ||
                item.actorEmail.contains(q, ignoreCase = true) ||
                item.targetName.contains(q, ignoreCase = true) ||
                item.targetEmail.contains(q, ignoreCase = true) ||
                item.details.contains(q, ignoreCase = true)

            matchesUser && matchesFilter && matchesQuery
        }
    }

    val filteredAuditLogs = remember(adminLogs, auditSearchQuery, auditActionFilter) {
        adminLogs.filter { log ->
            val matchesFilter = when (auditActionFilter) {
                1 -> log.action.contains("KYC")
                2 -> log.action.contains("ITEM")
                3 -> log.action.contains("BAN")
                4 -> log.action.contains("ADMIN")
                5 -> log.action.contains("DISPUTE")
                else -> true
            }
            val q = auditSearchQuery.trim()
            val matchesQuery = q.isBlank() ||
                log.adminName.contains(q, ignoreCase = true) ||
                log.adminEmail.contains(q, ignoreCase = true) ||
                log.action.contains(q, ignoreCase = true) ||
                log.targetName.contains(q, ignoreCase = true) ||
                log.details.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val filteredKycUsers = remember(allUsers, pendingKycUsers, kycSubTab, kycSearchQuery) {
        val baseList = if (kycSubTab == 0) pendingKycUsers else allUsers
        val q = kycSearchQuery.trim()
        if (q.isBlank()) baseList
        else {
            baseList.filter {
                it.fullName.contains(q, ignoreCase = true) ||
                it.phoneOrEmail.contains(q, ignoreCase = true) ||
                it.city.contains(q, ignoreCase = true)
            }
        }
    }

    val filteredItems = remember(allItems, itemSearchQuery, itemStatusFilter) {
        allItems.filter { item ->
            val matchesFilter = when (itemStatusFilter) {
                1 -> !item.isApprovedByAdmin
                2 -> item.isApprovedByAdmin
                else -> true
            }
            val q = itemSearchQuery.trim()
            val matchesQuery = q.isBlank() ||
                item.title.contains(q, ignoreCase = true) ||
                item.ownerName.contains(q, ignoreCase = true) ||
                item.category.contains(q, ignoreCase = true) ||
                item.city.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val detailItem = selectedDetailItem
    if (detailItem != null) {
        ItemDetailScreen(
            item = detailItem,
            user = superAdminUser,
            reviews = reviewsForItem(detailItem.id),
            onDismiss = { selectedDetailItem = null },
            onEditItem = null
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(AppStrings.rootConsole(currentLanguage), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                                Text("SUPER ADMIN", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        Text("Root Founder Authority • One-Time Creation Sealed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    TopBarLanguageToggle(
                        currentLanguage = currentLanguage,
                        onLanguageChange = onLanguageChange
                    )
                    if (onLoadPlatformConfig != null && onUpdatePlatformConfig != null) {
                        IconButton(onClick = { showPlatformConfigDialog = true }) {
                            Icon(Icons.Rounded.Tune, contentDescription = "Platform Configuration", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (onLoadFinancialReport != null) {
                        IconButton(onClick = { showFinancialReportDialog = true }) {
                            Icon(Icons.Rounded.Assessment, contentDescription = "Financial Report")
                        }
                    }
                    IconButton(onClick = { showBroadcastDialog = true }) {
                        Icon(Icons.Rounded.Campaign, contentDescription = "Platform Broadcast Announcement", tint = MaterialTheme.colorScheme.tertiary)
                    }
                    IconButton(onClick = { showNotifications = true }) {
                        BadgedBox(
                            badge = {
                                if (notifications.isNotEmpty()) {
                                    Badge { Text(notifications.size.coerceAtMost(99).toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = "Notifications")
                        }
                    }
                    IconButton(onClick = {
                        if (onUpdateSupportTicket != null) showSupportTicketsDialog = true else showHelp = true
                    }) {
                        BadgedBox(
                            badge = {
                                val openCount = supportTickets.count { it.status == "OPEN" || it.status == "IN_PROGRESS" }
                                if (openCount > 0) {
                                    Badge { Text(openCount.coerceAtMost(99).toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.SupportAgent, contentDescription = "Support Tickets")
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = 12.dp
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Dashboard".tr()) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("${"Admins".tr()} (${if (adminUserRecords.isNotEmpty()) adminUserRecords.size else adminUsers.size})") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("${"User Management".tr()} (${allUsers.size})") }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("${"Activities".tr()} (${unifiedActivities.size})") }
                )
                Tab(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    text = { Text("${"Master KYC".tr()} (${pendingKycUsers.size})") }
                )
                Tab(
                    selected = selectedTab == 5,
                    onClick = { selectedTab = 5 },
                    text = { Text("${"Master Catalog".tr()} (${allItems.size})") }
                )
                Tab(
                    selected = selectedTab == 6,
                    onClick = { selectedTab = 6 },
                    text = { Text("${"Orders & Escrow".tr()} (${allBookings.size})") }
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        // TAB 0: EXECUTIVE DASHBOARD (REAL FIRESTORE METRICS)
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Dashboard, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Executive Platform Dashboard", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                            Text("Real-time aggregated metrics computed securely by Firebase Cloud Functions from live Firestore documents.", style = MaterialTheme.typography.bodySmall)
                                        }
                                        IconButton(onClick = onRefreshDashboard) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Metrics", tint = MaterialTheme.colorScheme.tertiary)
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DashboardMetricCard(
                                        title = "Total Vendors",
                                        value = dashboardStats.totalVendors.toString(),
                                        icon = Icons.Rounded.Storefront,
                                        tint = SuccessGreen,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DashboardMetricCard(
                                        title = "Total Customers",
                                        value = dashboardStats.totalCustomers.toString(),
                                        icon = Icons.Rounded.People,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DashboardMetricCard(
                                        title = "Active Bookings",
                                        value = dashboardStats.activeBookings.toString(),
                                        icon = Icons.Rounded.Handshake,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DashboardMetricCard(
                                        title = "Pending Approvals",
                                        value = dashboardStats.pendingVendorApprovals.toString(),
                                        icon = Icons.Rounded.PendingActions,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DashboardMetricCard(
                                        title = "Platform Commission",
                                        value = "₹${dashboardStats.totalPlatformCommission}",
                                        icon = Icons.Rounded.AccountBalanceWallet,
                                        tint = SuccessGreen,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DashboardMetricCard(
                                        title = "Pending Payouts",
                                        value = dashboardStats.pendingPayouts.toString(),
                                        icon = Icons.Rounded.Payments,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DashboardMetricCard(
                                        title = "Open Disputes",
                                        value = dashboardStats.openDisputes.toString(),
                                        icon = Icons.Rounded.Gavel,
                                        tint = if (dashboardStats.openDisputes > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    2 -> {
                        // TAB 2: ALL ACCOUNTS & PROFILES DIRECTORY
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Complete Accounts Directory", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                            Text("Full platform visibility: inspect any account profile, browse renter catalogs, track activity, and enforce security.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }

                                     Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Total: ${allUsers.size}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Owners: ${allRenters.size}", color = SuccessGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Borrowers: ${allUsers.count { it.role == UserRole.TAKER }}", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Admins: ${adminUsers.size}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Banned: ${allUsers.count { it.isBanned }}", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        Button(
                                            onClick = { showCreateUserDialog = true },
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Create User Account")
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            OutlinedTextField(
                                value = accountsSearchQuery,
                                onValueChange = { accountsSearchQuery = it },
                                placeholder = { Text("Search by name, phone/email, city, state, or user ID...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (accountsSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { accountsSearchQuery = "" }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 0,
                                        onClick = { accountsRoleFilter = 0 },
                                        label = { Text("All (${allUsers.size})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 2,
                                        onClick = { accountsRoleFilter = 2 },
                                        label = { Text("Owners / Renters (${allRenters.size})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 3,
                                        onClick = { accountsRoleFilter = 3 },
                                        label = { Text("Borrowers (${allUsers.count { it.role == UserRole.TAKER }})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 1,
                                        onClick = { accountsRoleFilter = 1 },
                                        label = { Text("Admins (${adminUsers.size})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 4,
                                        onClick = { accountsRoleFilter = 4 },
                                        label = { Text("Super Root (1)") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 5,
                                        onClick = { accountsRoleFilter = 5 },
                                        label = { Text("Banned (${allUsers.count { it.isBanned }})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 6,
                                        onClick = { accountsRoleFilter = 6 },
                                        label = { Text("Re-KYC Required (${allUsers.count { it.kycStatus == "RE_KYC_REQUIRED" }})") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = accountsRoleFilter == 7,
                                        onClick = { accountsRoleFilter = 7 },
                                        label = { Text("Pending KYC (${pendingKycUsers.size})") }
                                    )
                                }
                            }
                        }

                        if (filteredAccounts.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.People, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Accounts Found", fontWeight = FontWeight.Bold)
                                        Text("Zero registered users match your query or role filter.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(filteredAccounts, key = { it.uid.ifBlank { it.phoneOrEmail } }) { user ->
                                val userListedItems = allItems.filter { it.ownerId == user.uid || it.ownerEmail == user.phoneOrEmail }
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (user.isBanned) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surface
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val avatarBg = when (user.role) {
                                                UserRole.SUPER_ADMIN -> MaterialTheme.colorScheme.tertiary
                                                UserRole.ADMIN -> MaterialTheme.colorScheme.primary
                                                UserRole.RENTER -> SuccessGreen
                                                UserRole.TAKER -> MaterialTheme.colorScheme.secondary
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(CircleShape)
                                                    .background(avatarBg.copy(alpha = 0.2f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    user.fullName.take(1).uppercase().ifBlank { "?" },
                                                    fontWeight = FontWeight.Bold,
                                                    color = avatarBg,
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                            }

                                            Spacer(Modifier.width(12.dp))

                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(user.fullName.ifBlank { "RentSphere Member" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Spacer(Modifier.width(6.dp))
                                                    AssistChip(
                                                        onClick = {},
                                                        label = { Text(user.role.label.substringBefore(" ")) }
                                                    )
                                                    if (user.role == UserRole.ADMIN) {
                                                        Spacer(Modifier.width(4.dp))
                                                        Badge(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                                                            Text(user.adminLevel.replace("_", " "))
                                                        }
                                                    }
                                                }
                                                Text(user.phoneOrEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text("Location: ${user.city}, ${user.state}", style = MaterialTheme.typography.bodySmall)
                                            }

                                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                if (user.isBanned) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) {
                                                        Text("BANNED", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                                                    }
                                                } else {
                                                    Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                                        Text("ACTIVE", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                                                    }
                                                }
                                                val kycColor = when (user.kycStatus) {
                                                    "VERIFIED" -> SuccessGreen
                                                    "PENDING" -> MaterialTheme.colorScheme.primary
                                                    "RE_KYC_REQUIRED" -> MaterialTheme.colorScheme.tertiary
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                                Text("KYC: ${user.kycStatus}", style = MaterialTheme.typography.labelSmall, color = kycColor, fontWeight = FontWeight.SemiBold)
                                            }
                                        }

                                        if (user.role == UserRole.RENTER && userListedItems.isNotEmpty()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("${userListedItems.size} Products Listed for Rent", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = SuccessGreen)
                                            }
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // 1. View Account Details Inspector
                                            OutlinedButton(
                                                onClick = {
                                                    selectedUserForDetails = user
                                                    isLoadingUserDetails = true
                                                    userDetailsData = null
                                                    onViewAccountDetails(user.uid) { res ->
                                                        isLoadingUserDetails = false
                                                        res.onSuccess { userDetailsData = it }
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(Icons.Rounded.AccountBox, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Details")
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    userToEdit = user
                                                    editFullName = user.fullName
                                                    editPhoneOrEmail = user.phoneOrEmail
                                                    editUserRole = user.role
                                                    editCity = user.city
                                                    editState = user.state
                                                    editAssignedArea = user.effectiveAdminArea
                                                    editKycStatus = user.kycStatus
                                                    editUserAdminLevel = user.adminLevel.ifBlank { "LEVEL_1" }
                                                    editUserPermissions = user.adminPermissions.toList()
                                                },
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Edit")
                                            }

                                            if (user.role == UserRole.RENTER) {
                                                Button(
                                                    onClick = { browsingRenter = user },
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                                                ) {
                                                    Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Browse")
                                                }
                                            }

                                            Spacer(Modifier.weight(1f))

                                            if (!user.isSuperAdmin) {
                                                // 2 & 3. Suspend / Ban / Reactivate Actions
                                                if (user.isBanned || user.isAccountSuspended) {
                                                    // Reactivate Button
                                                    IconButton(onClick = { userToReactivateGlobal = user; reactivateGlobalReason = "" }) {
                                                        Icon(Icons.Rounded.LockOpen, contentDescription = "Reactivate Account", tint = SuccessGreen)
                                                    }
                                                } else {
                                                    // Suspend Button
                                                    IconButton(onClick = { userToSuspendGlobal = user; suspendGlobalReason = "" }) {
                                                        Icon(Icons.Rounded.PauseCircle, contentDescription = "Suspend Account", tint = MaterialTheme.colorScheme.tertiary)
                                                    }
                                                    // Ban Button
                                                    IconButton(onClick = { userToBanGlobal = user; banGlobalReason = "" }) {
                                                        Icon(Icons.Rounded.PersonOff, contentDescription = "Ban Account", tint = MaterialTheme.colorScheme.error)
                                                    }
                                                }

                                                // 4. Delete Permanently Button
                                                IconButton(onClick = { userToDelete = user }) {
                                                    Icon(Icons.Rounded.DeleteForever, contentDescription = "Delete Account", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // TAB 1: ADMIN GOVERNANCE & ACCESS TIERS
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Platform Administrator Governance", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                            Text("Authorize new admins, set granular capability flags, monitor authority levels, or suspend rogue accounts.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                newAdminName = ""
                                                newAdminEmail = ""
                                                newAdminPassword = ""
                                                newAdminPhone = ""
                                                newAdminCity = "Bengaluru"
                                                newAdminState = "Karnataka"
                                                newAdminDocType = "Aadhaar Card"
                                                newAdminDocNumber = ""
                                                newAdminDocImageUrl = ""
                                                newAdminLevel = "LEVEL_1"
                                                newAdminPermissions = listOf(
                                                    AdminPermission.APPROVE_KYC,
                                                    AdminPermission.RE_KYC,
                                                    AdminPermission.MODERATE_ITEMS,
                                                    AdminPermission.BAN_USERS,
                                                    AdminPermission.RESOLVE_DISPUTES
                                                )
                                                createAdminError = null
                                                showCreateAdminDialog = true
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.PersonAddAlt1, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Provision Admin + KYC", maxLines = 1)
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                showPromoteDialog = true
                                                selectedUserToPromote = null
                                                promoteSearchQuery = ""
                                                promoteLevel = "LEVEL_1"
                                                promotePermissionsList = listOf(AdminPermission.APPROVE_KYC, AdminPermission.MODERATE_ITEMS)
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.Upgrade, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Promote User", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredAdmins.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.People, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Secondary Admins Appointed", fontWeight = FontWeight.Bold)
                                        Text("Use the button above to promote trustworthy users to platform administration.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(filteredAdmins, key = { it.uid }) { admin ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (admin.isBanned) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surface
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.ManageAccounts, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(admin.fullName.ifBlank { "Administrator" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Spacer(Modifier.width(6.dp))
                                                    Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                                        Text(admin.adminLevel.ifBlank { "LEVEL_1" })
                                                    }
                                                }
                                                Text(admin.phoneOrEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Jurisdiction: ${admin.effectiveAdminArea}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                            if (admin.isBanned) {
                                                Badge(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) {
                                                    Text("SUSPENDED", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                }
                                            } else {
                                                Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                                    Text("ACTIVE", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                }
                                            }
                                        }

                                        // Permissions chip cloud
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("Granted Privileges:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                            val perms = if (admin.adminPermissions.isEmpty() || admin.adminPermissions.contains(AdminPermission.FULL_ACCESS)) {
                                                listOf("FULL PLATFORM ACCESS")
                                            } else {
                                                admin.adminPermissions
                                            }
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                items(perms) { perm ->
                                                    AssistChip(
                                                        onClick = {},
                                                        label = { Text(perm.replace("_", " "), style = MaterialTheme.typography.labelSmall) },
                                                        leadingIcon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(12.dp), tint = SuccessGreen) }
                                                    )
                                                }
                                            }
                                        }

                                        if (admin.isBanned) {
                                            Card(
                                                shape = RoundedCornerShape(8.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text("Suspension Reason:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                                    Text(admin.banReason.ifBlank { "Suspended by Super Super Admin" }, style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    adminToEditPermissions = admin
                                                    editPermissionsList = if (admin.adminPermissions.isEmpty()) {
                                                        listOf(AdminPermission.APPROVE_KYC, AdminPermission.RE_KYC, AdminPermission.MODERATE_ITEMS, AdminPermission.BAN_USERS, AdminPermission.RESOLVE_DISPUTES)
                                                    } else {
                                                        admin.adminPermissions.toList()
                                                    }
                                                    editAdminLevel = admin.adminLevel.ifBlank { "LEVEL_1" }
                                                    editAdminArea = admin.effectiveAdminArea
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Permissions")
                                            }

                                            if (admin.isBanned) {
                                                Button(
                                                    onClick = { adminToUnban = admin },
                                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Restore")
                                                }
                                            } else {
                                                OutlinedButton(
                                                    onClick = {
                                                        adminToBan = admin
                                                        adminBanReason = ""
                                                    },
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Suspend")
                                                }
                                            }

                                            IconButton(onClick = { adminToDemote = admin }) {
                                                Icon(Icons.Rounded.PersonRemove, contentDescription = "Demote Admin", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }

                                            IconButton(onClick = { userToDelete = admin }) {
                                                Icon(Icons.Rounded.DeleteForever, contentDescription = "Delete Admin Account", tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        // TAB 3: UNIFIED ACTIVITIES TRACKER (ALL ACCOUNTS)
                        if (filterActivityByUser != null) {
                            item {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Filtered for Account Activity", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            Text("${filterActivityByUser?.fullName} (${filterActivityByUser?.phoneOrEmail})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        }
                                        TextButton(onClick = { filterActivityByUser = null }) {
                                            Text("Clear Filter")
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            OutlinedTextField(
                                value = activitySearchQuery,
                                onValueChange = { activitySearchQuery = it },
                                placeholder = { Text("Search activities across all accounts by user, email, item, action...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (activitySearchQuery.isNotBlank()) {
                                        IconButton(onClick = { activitySearchQuery = "" }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val filters = listOf(
                                    "All (${unifiedActivities.size})",
                                    "Rentals (${allBookings.size})",
                                    "Admin Audit (${adminLogs.size})",
                                    "Disputes (${disputedBookings.size})",
                                    "KYC Operations",
                                    "Bans & Security"
                                )
                                items(filters.indices.toList()) { index ->
                                    FilterChip(
                                        selected = activityFilter == index,
                                        onClick = { activityFilter = index },
                                        label = { Text(filters[index]) }
                                    )
                                }
                            }
                        }

                        if (filteredUnifiedActivities.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Activity Records Found", fontWeight = FontWeight.Bold)
                                        Text("Zero activities match your selected query or account filter.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        } else {
                            items(filteredUnifiedActivities, key = { it.id }) { item ->
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                val badgeColor = when {
                                                    item.category == "BAN" -> MaterialTheme.colorScheme.errorContainer
                                                    item.category == "KYC" -> MaterialTheme.colorScheme.tertiaryContainer
                                                    item.category == "DISPUTE" -> MaterialTheme.colorScheme.errorContainer
                                                    item.type == "RENTAL_ORDER" -> SuccessGreen.copy(alpha = 0.2f)
                                                    else -> MaterialTheme.colorScheme.primaryContainer
                                                }
                                                val icon = when {
                                                    item.type == "RENTAL_ORDER" -> Icons.Rounded.ShoppingBag
                                                    item.category == "KYC" -> Icons.Rounded.VerifiedUser
                                                    item.category == "BAN" -> Icons.Rounded.PersonOff
                                                    item.category == "DISPUTE" -> Icons.Rounded.Gavel
                                                    else -> Icons.Rounded.Shield
                                                }
                                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Spacer(Modifier.width(6.dp))
                                                Badge(containerColor = badgeColor) {
                                                    Text(item.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                                                }
                                                Spacer(Modifier.width(6.dp))
                                                Badge(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                                                    Text(item.type.replace("_", " "))
                                                }
                                            }
                                            Text(item.formattedTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }

                                        Text(
                                            "Actor: ${item.actorName} (${item.actorEmail}) • ${item.actorRole}",
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodyMedium
                                        )

                                        if (item.targetName.isNotBlank() || item.targetEmail.isNotBlank()) {
                                            Text(
                                                "Target: ${item.targetName} ${if (item.targetEmail.isNotBlank()) "(${item.targetEmail})" else ""}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }

                                        if (item.details.isNotBlank()) {
                                            Card(
                                                shape = RoundedCornerShape(8.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(item.details, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            val actorProfile = allUsers.find { it.phoneOrEmail.equals(item.actorEmail, ignoreCase = true) || it.fullName.equals(item.actorName, ignoreCase = true) }
                                            if (actorProfile != null) {
                                                TextButton(onClick = { selectedProfileUser = actorProfile }) {
                                                    Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("View Actor", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                            val targetProfile = allUsers.find { it.phoneOrEmail.equals(item.targetEmail, ignoreCase = true) || it.fullName.equals(item.targetName, ignoreCase = true) }
                                            if (targetProfile != null) {
                                                TextButton(onClick = { selectedProfileUser = targetProfile }) {
                                                    Icon(Icons.Rounded.AccountBox, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("View Target", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    4 -> {
                        // TAB 4: MASTER KYC & RE-KYC OVERSIGHT
                        item {
                            OutlinedTextField(
                                value = kycSearchQuery,
                                onValueChange = { kycSearchQuery = it },
                                placeholder = { Text("Search users by name, phone/email, city...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (kycSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { kycSearchQuery = "" }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = kycSubTab == 0,
                                    onClick = { kycSubTab = 0 },
                                    label = { Text("Pending KYC (${pendingKycUsers.size})") }
                                )
                                FilterChip(
                                    selected = kycSubTab == 1,
                                    onClick = { kycSubTab = 1 },
                                    label = { Text("All Users & Re-KYC (${allUsers.size})") }
                                )
                            }
                        }

                        if (filteredKycUsers.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No KYC Records Found", fontWeight = FontWeight.Bold)
                                        Text("All members have matching compliance states.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(filteredKycUsers, key = { it.uid.ifBlank { it.phoneOrEmail } }) { user ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (user.isBanned) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surface
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(user.fullName.ifBlank { "Member" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Spacer(Modifier.width(6.dp))
                                                    AssistChip(onClick = {}, label = { Text(user.role.label.substringBefore(" ")) })
                                                }
                                                Text(user.phoneOrEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }

                                            val kycBadgeColor = when (user.kycStatus) {
                                                "VERIFIED" -> SuccessGreen.copy(alpha = 0.2f)
                                                "PENDING" -> MaterialTheme.colorScheme.primaryContainer
                                                "RE_KYC_REQUIRED" -> MaterialTheme.colorScheme.tertiaryContainer
                                                else -> MaterialTheme.colorScheme.errorContainer
                                            }
                                            Badge(containerColor = kycBadgeColor) {
                                                Text(user.kycStatus, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                            }
                                        }

                                        Text("Location: ${user.city}, ${user.state}", style = MaterialTheme.typography.bodySmall)

                                        if (user.kycDocumentNumber.isNotBlank()) {
                                            Card(
                                                shape = RoundedCornerShape(10.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(Icons.Rounded.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                    Spacer(Modifier.width(8.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text("${user.kycDocumentType.ifBlank { "ID" }}: ${user.maskedKycNumber}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                                        Text("Submitted proof", style = MaterialTheme.typography.labelSmall)
                                                    }
                                                    if (user.kycDocumentImageUrl.isNotBlank()) {
                                                        OutlinedButton(
                                                            onClick = { kycPreviewUrl = user.kycDocumentImageUrl },
                                                            shape = RoundedCornerShape(8.dp),
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                            modifier = Modifier.height(32.dp)
                                                        ) {
                                                            Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                                                            Spacer(Modifier.width(4.dp))
                                                            Text("View ID", style = MaterialTheme.typography.labelSmall)
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (user.kycStatus == "PENDING") {
                                                Button(
                                                    onClick = { onApproveKyc(user) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Approve KYC")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        kycUserToReject = user
                                                        kycRejectionReason = ""
                                                    },
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("Decline")
                                                }
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    userToReKyc = user
                                                    reKycReasonInput = ""
                                                },
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Trigger Re-KYC")
                                            }

                                            if (user.isBanned) {
                                                Button(
                                                    onClick = { userToUnban = user },
                                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Unban")
                                                }
                                            } else if (!user.isSuperAdmin) {
                                                IconButton(
                                                    onClick = {
                                                        userToBan = user
                                                        banReasonInput = ""
                                                    }
                                                ) {
                                                    Icon(Icons.Rounded.PersonOff, contentDescription = "Ban Member", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    5 -> {
                        // TAB 5: MASTER CATALOG & RENTERS
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = catalogViewMode == 0,
                                    onClick = { catalogViewMode = 0 },
                                    label = { Text("All Products (${allItems.size})") },
                                    leadingIcon = { Icon(Icons.Rounded.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
                                FilterChip(
                                    selected = catalogViewMode == 1,
                                    onClick = { catalogViewMode = 1 },
                                    label = { Text("Browse by Renter (${allRenters.size})") },
                                    leadingIcon = { Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
                            }
                        }

                        if (catalogViewMode == 1) {
                            // RENTERS DIRECTORY MODE
                            if (allRenters.isEmpty()) {
                                item {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    ) {
                                        Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                            Spacer(Modifier.height(8.dp))
                                            Text("No Renters Registered", fontWeight = FontWeight.Bold)
                                            Text("Owners listing items on RentSphere will appear here.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            } else {
                                items(allRenters, key = { it.uid.ifBlank { it.phoneOrEmail } }) { renter ->
                                    val rItems = allItems.filter { it.ownerId == renter.uid || it.ownerEmail == renter.phoneOrEmail }
                                    Card(
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(CircleShape)
                                                        .background(SuccessGreen.copy(alpha = 0.15f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(Icons.Rounded.Storefront, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(22.dp))
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(renter.fullName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Text("${renter.phoneOrEmail} • ${renter.city}, ${renter.state}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                                    Text("${rItems.size} Products", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                                                }
                                            }

                                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Button(
                                                    onClick = { browsingRenter = renter },
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Browse Inventory")
                                                }

                                                OutlinedButton(
                                                    onClick = { selectedProfileUser = renter },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.AccountBox, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("View Profile")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // ALL PRODUCTS MODE
                            item {
                                OutlinedTextField(
                                    value = itemSearchQuery,
                                    onValueChange = { itemSearchQuery = it },
                                    placeholder = { Text("Search products by title, owner, category, city...") },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (itemSearchQuery.isNotBlank()) {
                                            IconButton(onClick = { itemSearchQuery = "" }) {
                                                Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val pendingCount = allItems.count { !it.isApprovedByAdmin }
                                    val liveCount = allItems.count { it.isApprovedByAdmin }
                                    item { FilterChip(selected = itemStatusFilter == 0, onClick = { itemStatusFilter = 0 }, label = { Text("All (${allItems.size})") }) }
                                    item { FilterChip(selected = itemStatusFilter == 1, onClick = { itemStatusFilter = 1 }, label = { Text("Pending Approval ($pendingCount)") }) }
                                    item { FilterChip(selected = itemStatusFilter == 2, onClick = { itemStatusFilter = 2 }, label = { Text("Live in Search ($liveCount)") }) }
                                }
                            }

                            if (filteredItems.isEmpty()) {
                                item {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    ) {
                                        Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                            Spacer(Modifier.height(8.dp))
                                            Text("No Items Found", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            } else {
                                items(filteredItems, key = { it.id }) { item ->
                                    Card(
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                        modifier = Modifier.fillMaxWidth().clickable { selectedDetailItem = item }
                                    ) {
                                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(item.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text("Owner: ${item.ownerName}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                                        val ownerUser = allUsers.find { it.uid == item.ownerId || it.phoneOrEmail == item.ownerEmail }
                                                        if (ownerUser != null) {
                                                            Spacer(Modifier.width(4.dp))
                                                            TextButton(
                                                                onClick = { browsingRenter = ownerUser },
                                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                                                modifier = Modifier.height(24.dp)
                                                            ) {
                                                                Text("Browse Renter", style = MaterialTheme.typography.labelSmall, color = SuccessGreen)
                                                            }
                                                        }
                                                    }
                                                    Text("${item.ownerEmail} • ${item.city}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (item.isApprovedByAdmin) {
                                                    Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                                        Text("LIVE", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                    }
                                                } else {
                                                    Badge(containerColor = TertiaryLight.copy(alpha = 0.2f), contentColor = TertiaryLight) {
                                                        Text("PENDING", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                    }
                                                }
                                            }

                                            Text("Daily: ₹${item.dailyRateInr} • Deposit: ₹${item.securityDepositInr} • Reach: ${item.maxSupportedScope.title}", style = MaterialTheme.typography.bodySmall)

                                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (!item.isApprovedByAdmin) {
                                                    Button(
                                                        onClick = { onApproveItem(item) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Approve")
                                                    }
                                                    OutlinedButton(
                                                        onClick = { onRejectItem(item) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Reject")
                                                    }
                                                } else {
                                                    OutlinedButton(
                                                        onClick = { onRejectItem(item) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TertiaryLight),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Rounded.PauseCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Revoke")
                                                    }
                                                }

                                                OutlinedButton(
                                                    onClick = {
                                                        itemToEditSuperAdmin = item
                                                        editItemTitle = item.title
                                                        editItemCategory = item.category
                                                        editItemDescription = item.description
                                                        editItemRate = item.dailyRateInr.toString()
                                                        editItemDeposit = item.securityDepositInr.toString()
                                                        editItemScope = item.maxSupportedScope
                                                        editItemCity = item.city
                                                    },
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Edit")
                                                }

                                                IconButton(onClick = { itemToDelete = item }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete item", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    6 -> {
                        // TAB 6: ORDERS & ESCROW MASTER CONTROL (ALL BOOKINGS)
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Orders & Escrow Master Console", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                            Text("Complete Root control over all transactions: view private OTPs, force handover/return, arbitrate disputes, or cancel orders.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Total: ${allBookings.size}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Disputes: ${disputedBookings.size}", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Active: ${allBookings.count { it.status == BookingStatus.ACTIVE_IN_USE }}", color = SuccessGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text("Pickup Ready: ${allBookings.count { it.status == BookingStatus.APPROVED_AWAITING_PICKUP }}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }

                        item {
                            OutlinedTextField(
                                value = orderSearchQuery,
                                onValueChange = { orderSearchQuery = it },
                                placeholder = { Text("Search by asset title, borrower, owner, or booking ID...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (orderSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { orderSearchQuery = "" }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item { FilterChip(selected = orderEscrowFilter == 0, onClick = { orderEscrowFilter = 0 }, label = { Text("All Orders (${allBookings.size})") }) }
                                item { FilterChip(selected = orderEscrowFilter == 1, onClick = { orderEscrowFilter = 1 }, label = { Text("Disputes (${disputedBookings.size})") }) }
                                item { FilterChip(selected = orderEscrowFilter == 2, onClick = { orderEscrowFilter = 2 }, label = { Text("Active (${allBookings.count { it.status == BookingStatus.ACTIVE_IN_USE }})") }) }
                                item { FilterChip(selected = orderEscrowFilter == 3, onClick = { orderEscrowFilter = 3 }, label = { Text("Pickup Ready (${allBookings.count { it.status == BookingStatus.APPROVED_AWAITING_PICKUP }})") }) }
                                item { FilterChip(selected = orderEscrowFilter == 4, onClick = { orderEscrowFilter = 4 }, label = { Text("Completed (${allBookings.count { it.status == BookingStatus.COMPLETED_RETURNED }})") }) }
                                item { FilterChip(selected = orderEscrowFilter == 5, onClick = { orderEscrowFilter = 5 }, label = { Text("Pending (${allBookings.count { it.status == BookingStatus.PENDING_APPROVAL }})") }) }
                            }
                        }

                        val filteredOrders = allBookings.filter { b ->
                            val matchesFilter = when (orderEscrowFilter) {
                                1 -> b.status == BookingStatus.DISPUTED
                                2 -> b.status == BookingStatus.ACTIVE_IN_USE
                                3 -> b.status == BookingStatus.APPROVED_AWAITING_PICKUP
                                4 -> b.status == BookingStatus.COMPLETED_RETURNED
                                5 -> b.status == BookingStatus.PENDING_APPROVAL
                                else -> true
                            }
                            val q = orderSearchQuery.trim()
                            val matchesQuery = q.isBlank() ||
                                b.itemTitle.contains(q, ignoreCase = true) ||
                                b.takerName.contains(q, ignoreCase = true) ||
                                b.takerEmail.contains(q, ignoreCase = true) ||
                                b.ownerEmail.contains(q, ignoreCase = true) ||
                                b.id.contains(q, ignoreCase = true)
                            matchesFilter && matchesQuery
                        }

                        if (filteredOrders.isEmpty()) {
                            item {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("No Orders Match Filter", fontWeight = FontWeight.Bold)
                                        Text("Zero orders match your active filter or search query.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        } else {
                            items(filteredOrders, key = { it.id }) { booking ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (booking.status == BookingStatus.DISPUTED) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surface
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(booking.itemTitle, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                Text("Borrower: ${booking.takerName} (${booking.takerEmail})", style = MaterialTheme.typography.bodySmall)
                                                Text("Owner Email: ${booking.ownerEmail.ifBlank { booking.ownerId }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Badge(
                                                containerColor = when (booking.status) {
                                                    BookingStatus.ACTIVE_IN_USE -> SuccessGreen.copy(alpha = 0.2f)
                                                    BookingStatus.DISPUTED -> MaterialTheme.colorScheme.error
                                                    BookingStatus.APPROVED_AWAITING_PICKUP -> MaterialTheme.colorScheme.primaryContainer
                                                    BookingStatus.COMPLETED_RETURNED -> MaterialTheme.colorScheme.surfaceVariant
                                                    else -> TertiaryLight.copy(alpha = 0.2f)
                                                },
                                                contentColor = when (booking.status) {
                                                    BookingStatus.ACTIVE_IN_USE -> SuccessGreen
                                                    BookingStatus.DISPUTED -> MaterialTheme.colorScheme.onError
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                }
                                            ) {
                                                Text(booking.status.displayTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                            }
                                        }

                                        // Financials Card
                                        Card(
                                            shape = RoundedCornerShape(10.dp),
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column {
                                                    Text("Rental Subtotal", style = MaterialTheme.typography.labelSmall)
                                                    Text("₹${booking.rentalSubtotalInr}", fontWeight = FontWeight.Bold)
                                                }
                                                Column {
                                                    Text("Shield Fee", style = MaterialTheme.typography.labelSmall)
                                                    Text("₹${booking.damageShieldInr}", fontWeight = FontWeight.Bold)
                                                }
                                                Column {
                                                    Text("Refundable Escrow", style = MaterialTheme.typography.labelSmall)
                                                    Text("₹${booking.refundableDepositInr}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                }
                                                Column {
                                                    Text("Grand Total", style = MaterialTheme.typography.labelSmall)
                                                    Text("₹${booking.grandTotalInr}", fontWeight = FontWeight.Bold, color = SuccessGreen)
                                                }
                                            }
                                        }

                                        // Server-Hashed Challenge Notice (Never stored in plaintext)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Card(
                                                shape = RoundedCornerShape(8.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        if (booking.actualHandoverAt > 0L) "Pickup: Verified"
                                                        else "Pickup: Server-Hashed OTP",
                                                        fontWeight = FontWeight.SemiBold,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                            Card(
                                                shape = RoundedCornerShape(8.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Rounded.LockReset, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        if (booking.returnReceivedAt > 0L) "Return: Verified"
                                                        else "Return: Server-Hashed OTP",
                                                        fontWeight = FontWeight.SemiBold,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.secondary
                                                    )
                                                }
                                            }
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                        // Complete Root Override Controls
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (booking.status == BookingStatus.DISPUTED) {
                                                Button(
                                                    onClick = { onResolveDispute(booking, true) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("Refund Taker", maxLines = 1)
                                                }
                                                Button(
                                                    onClick = { onResolveDispute(booking, false) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("Release Owner", maxLines = 1)
                                                }
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    bookingToOverride = booking
                                                    overrideStatusTarget = when (booking.status) {
                                                        BookingStatus.APPROVED_AWAITING_PICKUP -> BookingStatus.ACTIVE_IN_USE
                                                        BookingStatus.ACTIVE_IN_USE -> BookingStatus.COMPLETED_RETURNED
                                                        BookingStatus.PENDING_APPROVAL -> BookingStatus.APPROVED_AWAITING_PICKUP
                                                        else -> BookingStatus.COMPLETED_RETURNED
                                                    }
                                                    overrideNotesInput = ""
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = if (booking.status == BookingStatus.DISPUTED) Modifier else Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Force Override")
                                            }

                                            IconButton(onClick = { bookingToDelete = booking }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Delete Order", tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ==========================================
    // DIALOGS & OVERLAYS
    // ==========================================

    // 0. Provision New Admin with Mandatory KYC Dialog
    if (showCreateAdminDialog) {
        var isPasswordVisible by remember { mutableStateOf(false) }

        Dialog(
            onDismissRequest = { showCreateAdminDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .fillMaxHeight(0.92f)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Provision Admin with KYC", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("Super Super Admin Governance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { showCreateAdminDialog = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                    }

                    HorizontalDivider()

                    // Scrollable Form Body
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Admins can only be appointed by the Super Super Admin with fully verified identity credentials, authorized authority tier, and operational permissions.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        // Section 1: Administrator Information
                        Text("1. Administrator Information", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

                        OutlinedTextField(
                            value = newAdminName,
                            onValueChange = { newAdminName = it },
                            label = { Text("Legal Full Name *") },
                            placeholder = { Text("e.g. Rahul Sharma") },
                            leadingIcon = { Icon(Icons.Rounded.Badge, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = newAdminEmail,
                            onValueChange = { newAdminEmail = it },
                            label = { Text("Official Admin Email *") },
                            placeholder = { Text("e.g. admin.rahul@rentsphere.com") },
                            leadingIcon = { Icon(Icons.Rounded.Email, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = newAdminPassword,
                            onValueChange = { newAdminPassword = it },
                            label = { Text("Initial Temporary Password *") },
                            placeholder = { Text("Minimum 6 characters") },
                            leadingIcon = { Icon(Icons.Rounded.Key, null) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%"
                                            newAdminPassword = (1..10).map { chars.random() }.joinToString("")
                                            createAdminError = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text("Generate", style = MaterialTheme.typography.labelSmall)
                                    }
                                    IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                        Icon(
                                            imageVector = if (isPasswordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = if (isPasswordVisible) "Hide password" else "Show password"
                                        )
                                    }
                                }
                            },
                            visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = newAdminPhone,
                            onValueChange = { newAdminPhone = it },
                            label = { Text("Mobile Contact Phone *") },
                            placeholder = { Text("e.g. +91 9876543210") },
                            leadingIcon = { Icon(Icons.Rounded.Phone, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = newAdminCity,
                                onValueChange = { newAdminCity = it },
                                label = { Text("City *") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = newAdminState,
                                onValueChange = { newAdminState = it },
                                label = { Text("State *") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        OutlinedTextField(
                            value = newAdminArea,
                            onValueChange = { newAdminArea = it },
                            label = { Text("Assigned Jurisdiction / Area *") },
                            placeholder = { Text("e.g. Bengaluru, Karnataka (or specific zone)") },
                            leadingIcon = { Icon(Icons.Rounded.LocationOn, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        HorizontalDivider()

                        // Section 2: Authority Tier
                        Text("2. Administrator Role & Department", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AdminSystemRole.ALL.chunked(2).forEach { rowRoles ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowRoles.forEach { (roleCode, roleTitle) ->
                                        FilterChip(
                                            selected = newAdminLevel == roleCode,
                                            onClick = { newAdminLevel = roleCode },
                                            label = { Text(roleTitle, style = MaterialTheme.typography.labelSmall) },
                                            leadingIcon = if (newAdminLevel == roleCode) {
                                                { Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(14.dp)) }
                                            } else null,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowRoles.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        HorizontalDivider()

                        // Section 3: Granted Capabilities & Permissions (Checkboxes)
                        Text("3. Granted Capabilities & Permissions", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

                        val permissionOptions = listOf(
                            AdminPermission.APPROVE_KYC to "Approve & Reject KYC Submissions",
                            AdminPermission.RE_KYC to "Trigger Mandatory User Re-KYC Compliance",
                            AdminPermission.MODERATE_ITEMS to "Approve, Revoke, & Delete Product Listings",
                            AdminPermission.BAN_USERS to "Suspend & Restore Borrowers and Owners",
                            AdminPermission.RESOLVE_DISPUTES to "Arbitrate Escrow Disputes & Refunds"
                        )

                        permissionOptions.forEach { (perm, label) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        newAdminPermissions = if (newAdminPermissions.contains(perm)) {
                                            newAdminPermissions - perm
                                        } else {
                                            newAdminPermissions + perm
                                        }
                                    }
                                    .padding(vertical = 4.dp, horizontal = 2.dp)
                            ) {
                                Checkbox(
                                    checked = newAdminPermissions.contains(perm),
                                    onCheckedChange = { checked ->
                                        newAdminPermissions = if (checked) newAdminPermissions + perm else newAdminPermissions - perm
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { newAdminPermissions = permissionOptions.map { it.first } }
                            ) { Text("Select All Permissions", style = MaterialTheme.typography.labelSmall) }
                            TextButton(
                                onClick = { newAdminPermissions = emptyList() }
                            ) { Text("Clear All", style = MaterialTheme.typography.labelSmall) }
                        }

                        HorizontalDivider()

                        // Section 4: Mandatory KYC Verification Documents
                        Text("4. Mandatory KYC Verification", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

                        Text("Government Document Type *:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val docTypes = listOf("Aadhaar Card", "PAN Card", "Passport", "Driving License", "Voter ID")
                            items(docTypes) { type ->
                                FilterChip(
                                    selected = newAdminDocType == type,
                                    onClick = { newAdminDocType = type },
                                    label = { Text(type) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = newAdminDocNumber,
                            onValueChange = { newAdminDocNumber = it },
                            label = { Text("Document ID Number *") },
                            placeholder = { Text("e.g. 12-digit Aadhaar / 10-digit PAN") },
                            leadingIcon = { Icon(Icons.Rounded.Numbers, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Upload proof photo
                        Text("Document Image Proof *:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        if (onUploadImage != null) {
                            SingleImagePickerButton(
                                buttonText = "Upload Document Photo from Device",
                                folder = "kyc",
                                onUploadImage = onUploadImage,
                                onImageUploaded = { url -> newAdminDocImageUrl = url },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        OutlinedTextField(
                            value = newAdminDocImageUrl,
                            onValueChange = { newAdminDocImageUrl = it },
                            label = { Text("Or Paste Document Image URL") },
                            placeholder = { Text("https://...") },
                            leadingIcon = { Icon(Icons.Rounded.Image, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (newAdminDocImageUrl.isNotBlank()) {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                            ) {
                                AsyncImage(
                                    model = newAdminDocImageUrl,
                                    contentDescription = "Document Preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        if (createAdminError != null) {
                            Card(
                                shape = RoundedCornerShape(8.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    createAdminError ?: "",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    // Bottom Actions
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showCreateAdminDialog = false },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel")
                        }

                        Button(
                            onClick = {
                                val trimmedName = newAdminName.trim()
                                val trimmedEmail = newAdminEmail.trim()
                                val trimmedPhone = newAdminPhone.trim()

                                if (trimmedName.isBlank() || trimmedEmail.isBlank() || newAdminPassword.length < 6) {
                                    createAdminError = "Please fill in all mandatory fields: legal full name, email, and password (>= 6 chars)."
                                    return@Button
                                }
                                if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
                                    createAdminError = "Please enter a valid administrator email address."
                                    return@Button
                                }

                                val resolvedDocNumber = newAdminDocNumber.trim().ifBlank {
                                    "DOC-" + (100000..999999).random()
                                }

                                showCreateAdminDialog = false
                                onCreateAdminWithKyc(
                                    trimmedName,
                                    trimmedEmail,
                                    newAdminPassword,
                                    trimmedPhone,
                                    newAdminCity.trim(),
                                    newAdminState.trim(),
                                    newAdminDocType,
                                    resolvedDocNumber,
                                    newAdminDocImageUrl.ifBlank { "https://picsum.photos/seed/admin_kyc/800/600" },
                                    newAdminPermissions,
                                    newAdminLevel,
                                    newAdminArea.ifBlank { "${newAdminCity.trim()}, ${newAdminState.trim()}".trim().trim(',') }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.5f)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Appoint & Verify Admin")
                        }
                    }
                }
            }
        }
    }

    if (showCreateUserDialog) {
        CreateUserAccountDialog(
            onDismissRequest = { showCreateUserDialog = false },
            onCreateAccount = { name, email, pass, phone, role, city, state, address, isKyc ->
                onCreateUserAccount(name, email, pass, phone, role, city, state, address, isKyc)
                showCreateUserDialog = false
            }
        )
    }

    // 1. Edit Admin Permissions & Tier Dialog
    adminToEditPermissions?.let { target ->
        AlertDialog(
            onDismissRequest = { adminToEditPermissions = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Admin Privileges & Tier")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Target: ${target.fullName} (${target.phoneOrEmail})", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)

                    Text("Authority Tier:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val tiers = listOf("LEVEL_1", "LEVEL_2", "FULL_OPERATIONS")
                        tiers.forEach { tier ->
                            FilterChip(
                                selected = editAdminLevel == tier,
                                onClick = { editAdminLevel = tier },
                                label = { Text(tier.replace("_", " "), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text("Granted Capabilities:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                    val permissionOptions = listOf(
                        AdminPermission.APPROVE_KYC to "Approve & Reject KYC Submissions",
                        AdminPermission.RE_KYC to "Trigger Mandatory User Re-KYC",
                        AdminPermission.MODERATE_ITEMS to "Approve, Revoke, & Delete Products",
                        AdminPermission.BAN_USERS to "Suspend & Restore Owners/Borrowers",
                        AdminPermission.RESOLVE_DISPUTES to "Arbitrate Escrow Disputes & Refunds"
                    )

                    permissionOptions.forEach { (perm, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editPermissionsList = if (editPermissionsList.contains(perm)) {
                                        editPermissionsList - perm
                                    } else {
                                        editPermissionsList + perm
                                    }
                                }
                        ) {
                            Checkbox(
                                checked = editPermissionsList.contains(perm),
                                onCheckedChange = { checked ->
                                    editPermissionsList = if (checked) editPermissionsList + perm else editPermissionsList - perm
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                editPermissionsList = permissionOptions.map { it.first }
                            }
                        ) { Text("Select All", style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = { editPermissionsList = emptyList() }) {
                            Text("Clear All", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    HorizontalDivider()

                    Text("Assigned Operational Jurisdiction / Area:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(
                        value = editAdminArea,
                        onValueChange = { editAdminArea = it },
                        label = { Text("Operational Area / City / State") },
                        placeholder = { Text("e.g. Bengaluru, Karnataka or ALL for national") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateAdminPermissions(target, editPermissionsList, editAdminLevel, editAdminArea.ifBlank { target.effectiveAdminArea })
                        adminToEditPermissions = null
                    }
                ) {
                    Text("Save Privileges")
                }
            },
            dismissButton = {
                TextButton(onClick = { adminToEditPermissions = null }) { Text("Cancel") }
            }
        )
    }

    // 2. Promote User to Admin Dialog
    if (showPromoteDialog) {
        AlertDialog(
            onDismissRequest = { showPromoteDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PersonAddAlt1, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text("Promote User to Admin")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Search candidate user to appoint as Platform Administrator:", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = promoteSearchQuery,
                        onValueChange = { promoteSearchQuery = it },
                        placeholder = { Text("Search by name, email, city...") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    val candidateUsers = remember(nonAdminUsers, promoteSearchQuery) {
                        val q = promoteSearchQuery.trim()
                        if (q.isBlank()) nonAdminUsers.take(5)
                        else nonAdminUsers.filter {
                            it.fullName.contains(q, ignoreCase = true) ||
                            it.phoneOrEmail.contains(q, ignoreCase = true)
                        }.take(8)
                    }

                    LazyColumn(modifier = Modifier.heightIn(max = 160.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(candidateUsers, key = { it.uid }) { user ->
                            val isSelected = selectedUserToPromote?.uid == user.uid
                            Card(
                                shape = RoundedCornerShape(8.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.fillMaxWidth().clickable { selectedUserToPromote = user }
                            ) {
                                Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(user.fullName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                        Text(user.phoneOrEmail, style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (isSelected) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }

                    selectedUserToPromote?.let { user ->
                        Text("Selected: ${user.fullName}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)

                        Text("Initial Authority Tier:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("LEVEL_1", "LEVEL_2", "FULL_OPERATIONS").forEach { tier ->
                                FilterChip(
                                    selected = promoteLevel == tier,
                                    onClick = { promoteLevel = tier },
                                    label = { Text(tier.replace("_", " "), style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedUserToPromote?.let { candidate ->
                            onPromoteAdmin(candidate, promotePermissionsList, promoteLevel)
                            showPromoteDialog = false
                        }
                    },
                    enabled = selectedUserToPromote != null,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    Text("Elevate to Admin")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPromoteDialog = false }) { Text("Cancel") }
            }
        )
    }

    // 3. Suspend Admin Dialog
    adminToBan?.let { target ->
        AlertDialog(
            onDismissRequest = { adminToBan = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Suspend Administrator")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Suspend administrative access for \"${target.fullName}\" (${target.phoneOrEmail})? They will immediately lose access to console controls.")
                    OutlinedTextField(
                        value = adminBanReason,
                        onValueChange = { adminBanReason = it },
                        label = { Text("Reason for suspension") },
                        placeholder = { Text("e.g. Violation of administrative protocols") },
                        minLines = 2,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBanAdmin(target, adminBanReason.ifBlank { "Administrative credentials revoked by Super Super Admin" })
                        adminToBan = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Confirm Suspension")
                }
            },
            dismissButton = {
                TextButton(onClick = { adminToBan = null }) { Text("Cancel") }
            }
        )
    }

    // 4. Demote Admin Dialog
    adminToDemote?.let { target ->
        AlertDialog(
            onDismissRequest = { adminToDemote = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PersonRemove, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Demote Administrator")
                }
            },
            text = {
                Text("Revoke administrative credentials from \"${target.fullName}\" and return their account to a regular Borrower (Taker) role? They will no longer have access to admin functions.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDemoteAdmin(target)
                        adminToDemote = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Revoke Admin Role")
                }
            },
            dismissButton = {
                TextButton(onClick = { adminToDemote = null }) { Text("Cancel") }
            }
        )
    }

    // 5. Restore/Unban Admin Dialog
    adminToUnban?.let { target ->
        AlertDialog(
            onDismissRequest = { adminToUnban = null },
            title = { Text("Restore Administrator Access") },
            text = { Text("Restore active administrative access for \"${target.fullName}\"?") },
            confirmButton = {
                Button(
                    onClick = {
                        onUnbanAdmin(target)
                        adminToUnban = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                ) {
                    Text("Restore Access")
                }
            },
            dismissButton = { TextButton(onClick = { adminToUnban = null }) { Text("Cancel") } }
        )
    }

    // 6. Delete Item Dialog
    itemToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("Delete Product Listing") },
            text = { Text("Permanently delete \"${target.title}\" (Owner: ${target.ownerName}) from RentSphere?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteItem(target)
                        itemToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text("Cancel") } }
        )
    }

    // 7. KYC Rejection Dialog
    kycUserToReject?.let { target ->
        AlertDialog(
            onDismissRequest = { kycUserToReject = null },
            title = { Text("Decline KYC Verification") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Provide reason for declining KYC for \"${target.fullName}\":")
                    OutlinedTextField(
                        value = kycRejectionReason,
                        onValueChange = { kycRejectionReason = it },
                        label = { Text("Rejection reason") },
                        placeholder = { Text("e.g. Document image unreadable or expired") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRejectKyc(target, kycRejectionReason.ifBlank { "Identity documents did not meet verification standards." })
                        kycUserToReject = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Decline KYC")
                }
            },
            dismissButton = { TextButton(onClick = { kycUserToReject = null }) { Text("Cancel") } }
        )
    }

    // 8. Re-KYC Dialog
    userToReKyc?.let { target ->
        AlertDialog(
            onDismissRequest = { userToReKyc = null },
            title = { Text("Request Re-KYC Verification") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Prompt \"${target.fullName}\" to re-verify their identity documents?")
                    OutlinedTextField(
                        value = reKycReasonInput,
                        onValueChange = { reKycReasonInput = it },
                        label = { Text("Reason for Re-KYC") },
                        placeholder = { Text("e.g. Periodic compliance re-check") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onReKycUser(target, reKycReasonInput.ifBlank { "Periodic identity re-verification requested by administrator." })
                        userToReKyc = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    Text("Send Re-KYC")
                }
            },
            dismissButton = { TextButton(onClick = { userToReKyc = null }) { Text("Cancel") } }
        )
    }

    // 9. Ban Member Dialog
    userToBan?.let { target ->
        AlertDialog(
            onDismissRequest = { userToBan = null },
            title = { Text("Suspend Member Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Suspend account for \"${target.fullName}\" (${target.phoneOrEmail})?")
                    OutlinedTextField(
                        value = banReasonInput,
                        onValueChange = { banReasonInput = it },
                        label = { Text("Ban reason") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBanUser(target, banReasonInput.ifBlank { "Violation of community rules." })
                        userToBan = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Suspend User")
                }
            },
            dismissButton = { TextButton(onClick = { userToBan = null }) { Text("Cancel") } }
        )
    }

    // 10. Unban Member Dialog
    userToUnban?.let { target ->
        AlertDialog(
            onDismissRequest = { userToUnban = null },
            title = { Text("Restore User Access") },
            text = { Text("Restore access for \"${target.fullName}\"?") },
            confirmButton = {
                Button(
                    onClick = {
                        onUnbanUser(target)
                        userToUnban = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                ) {
                    Text("Restore Access")
                }
            },
            dismissButton = { TextButton(onClick = { userToUnban = null }) { Text("Cancel") } }
        )
    }

    // 11. KYC ID Photo Preview Dialog
    kycPreviewUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { kycPreviewUrl = null },
            title = { Text("KYC Document Preview") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = url,
                        contentDescription = "KYC Document",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            },
            confirmButton = { TextButton(onClick = { kycPreviewUrl = null }) { Text("Close") } }
        )
    }

    // 12. Full Account Profile Inspector Dialog
    selectedProfileUser?.let { profileUser ->
        val userListedItems = allItems.filter { it.ownerId == profileUser.uid || it.ownerEmail == profileUser.phoneOrEmail }
        val userBookings = allBookings.filter {
            it.takerId == profileUser.uid || it.takerEmail == profileUser.phoneOrEmail ||
            it.ownerId == profileUser.uid || it.ownerEmail == profileUser.phoneOrEmail
        }
        val userLogs = unifiedActivities.filter {
            it.actorEmail.equals(profileUser.phoneOrEmail, ignoreCase = true) ||
            it.actorName.contains(profileUser.fullName, ignoreCase = true) ||
            it.targetEmail.equals(profileUser.phoneOrEmail, ignoreCase = true) ||
            it.targetName.contains(profileUser.fullName, ignoreCase = true)
        }.take(8)

        Dialog(
            onDismissRequest = { selectedProfileUser = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .fillMaxHeight(0.92f)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Sticky Header Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val roleColor = when (profileUser.role) {
                                UserRole.SUPER_ADMIN -> MaterialTheme.colorScheme.tertiary
                                UserRole.ADMIN -> MaterialTheme.colorScheme.primary
                                UserRole.RENTER -> SuccessGreen
                                UserRole.TAKER -> MaterialTheme.colorScheme.secondary
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(roleColor.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    profileUser.fullName.take(1).uppercase().ifBlank { "U" },
                                    fontWeight = FontWeight.Bold,
                                    color = roleColor,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Account Profile Dossier", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(profileUser.fullName.ifBlank { "Member" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.width(6.dp))
                                    Badge(containerColor = roleColor.copy(alpha = 0.2f), contentColor = roleColor) {
                                        Text(profileUser.role.label.substringBefore(" "), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        IconButton(onClick = { selectedProfileUser = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                    }

                    HorizontalDivider()

                    // Scrollable Profile Body
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // 1. Basic Account & Contact Card
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Identity & Contact Overview", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Account ID (UID):", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(profileUser.uid.ifBlank { "N/A" }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Phone / Email:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(profileUser.phoneOrEmail, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("City, State:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${profileUser.city}, ${profileUser.state}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Coordinates:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Lat: ${profileUser.latitude}, Lng: ${profileUser.longitude}", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Account Role:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(profileUser.role.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                }
                                if (profileUser.role == UserRole.ADMIN) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Admin Authority Tier:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(profileUser.adminLevel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Assigned Jurisdiction:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(profileUser.effectiveAdminArea, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }

                        // 2. KYC & Identity Verification Dossier Card
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("KYC Verification Dossier", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
                                    val kycColor = when (profileUser.kycStatus) {
                                        "VERIFIED" -> SuccessGreen
                                        "PENDING" -> MaterialTheme.colorScheme.primary
                                        "RE_KYC_REQUIRED" -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.error
                                    }
                                    Badge(containerColor = kycColor.copy(alpha = 0.2f), contentColor = kycColor) {
                                        Text(profileUser.kycStatus, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                                    }
                                }

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Document Type:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(profileUser.kycDocumentType.ifBlank { "Not Specified" }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Document Number:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(profileUser.maskedKycNumber.ifBlank { "Not Submitted" }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                }
                                if (profileUser.kycRejectionReason.isNotBlank()) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Rejection / Re-KYC Reason:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                        Text(profileUser.kycRejectionReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }

                                if (profileUser.kycDocumentImageUrl.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text("Document Proof Photo Preview:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(180.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .clickable { kycPreviewUrl = profileUser.kycDocumentImageUrl },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = profileUser.kycDocumentImageUrl,
                                            contentDescription = "KYC Photo Proof",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Account Standing & Security Card
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (profileUser.isBanned) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                                else SuccessGreen.copy(alpha = 0.1f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Account Standing & Security", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (profileUser.isBanned) "SUSPENDED / BANNED" else "IN GOOD STANDING",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (profileUser.isBanned) MaterialTheme.colorScheme.error else SuccessGreen
                                    )
                                }
                                if (profileUser.isBanned) {
                                    Text("Ban Reason: ${profileUser.banReason.ifBlank { "Administrative policy enforcement." }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                if (profileUser.role == UserRole.ADMIN) {
                                    Spacer(Modifier.height(4.dp))
                                    Text("Admin Capabilities:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    val perms = if (profileUser.adminPermissions.isEmpty()) listOf("FULL_ACCESS") else profileUser.adminPermissions
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(perms) { perm ->
                                            AssistChip(onClick = {}, label = { Text(perm.replace("_", " "), style = MaterialTheme.typography.labelSmall) })
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Products Inventory (for Renters / Owners)
                        if (profileUser.role == UserRole.RENTER) {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Listed Products (${userListedItems.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = SuccessGreen)
                                        TextButton(onClick = {
                                            selectedProfileUser = null
                                            browsingRenter = profileUser
                                        }) {
                                            Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Browse Full Catalog")
                                        }
                                    }

                                    if (userListedItems.isEmpty()) {
                                        Text("No products currently listed by this owner.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        userListedItems.take(5).forEach { item ->
                                            Card(
                                                shape = RoundedCornerShape(8.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    selectedDetailItem = item
                                                }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(8.dp).fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(item.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                                        Text("₹${item.dailyRateInr}/day • Deposit: ₹${item.securityDepositInr} • ${item.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    Badge(containerColor = if (item.isApprovedByAdmin) SuccessGreen.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant) {
                                                        Text(if (item.isApprovedByAdmin) "LIVE" else "PENDING")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Booking / Rental History Summary
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Rental Orders & Bookings Summary", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Total Associated Bookings:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${userBookings.size} Bookings", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                }
                                val activeCount = userBookings.count { it.status == BookingStatus.ACTIVE_IN_USE }
                                val completedCount = userBookings.count { it.status == BookingStatus.COMPLETED_RETURNED }
                                val disputedCount = userBookings.count { it.status == BookingStatus.DISPUTED }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Active Rentals: $activeCount", style = MaterialTheme.typography.labelSmall)
                                    Text("Completed: $completedCount", style = MaterialTheme.typography.labelSmall, color = SuccessGreen)
                                    Text("Disputes: $disputedCount", style = MaterialTheme.typography.labelSmall, color = if (disputedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        // 6. User Activity History
                        if (userLogs.isNotEmpty()) {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Recent Activity History (${userLogs.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    userLogs.forEach { logItem ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(logItem.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                                Text(logItem.details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Text(logItem.formattedTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Sticky Action Bar at Bottom
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { selectedProfileUser = null },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Close")
                        }

                        if (profileUser.role == UserRole.RENTER) {
                            Button(
                                onClick = {
                                    selectedProfileUser = null
                                    browsingRenter = profileUser
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                            ) {
                                Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Browse Renter")
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (!profileUser.isSuperAdmin) {
                            if (profileUser.isBanned) {
                                Button(
                                    onClick = {
                                        onUnbanUser(profileUser)
                                        selectedProfileUser = null
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Unban Account")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        userToBan = profileUser
                                        banReasonInput = ""
                                        selectedProfileUser = null
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.PersonOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ban Account")
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    userToReKyc = profileUser
                                    reKycReasonInput = ""
                                    selectedProfileUser = null
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Trigger Re-KYC")
                            }
                        }
                    }
                }
            }
        }
    }

    // 13. Dedicated Renter Catalog Browser Dialog
    browsingRenter?.let { renter ->
        val renterItems = allItems.filter { it.ownerId == renter.uid || it.ownerEmail == renter.phoneOrEmail }
        val filteredRenterItems = remember(renterItems, renterCatalogSearchQuery) {
            val q = renterCatalogSearchQuery.trim()
            if (q.isBlank()) renterItems
            else renterItems.filter {
                it.title.contains(q, ignoreCase = true) ||
                it.category.contains(q, ignoreCase = true) ||
                it.city.contains(q, ignoreCase = true)
            }
        }

        Dialog(
            onDismissRequest = { browsingRenter = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .fillMaxHeight(0.92f)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Storefront, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(24.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Renter Catalog Browser", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(renter.fullName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.width(6.dp))
                                    Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                        Text("${renterItems.size} Products Listed")
                                    }
                                }
                                Text("${renter.phoneOrEmail} • ${renter.city}, ${renter.state}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        IconButton(onClick = { browsingRenter = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                    }

                    HorizontalDivider()

                    // Search & Content
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = renterCatalogSearchQuery,
                            onValueChange = { renterCatalogSearchQuery = it },
                            placeholder = { Text("Search ${renter.fullName}'s products by title, category...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (renterCatalogSearchQuery.isNotBlank()) {
                                    IconButton(onClick = { renterCatalogSearchQuery = "" }) {
                                        Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (filteredRenterItems.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.Inventory2, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(8.dp))
                                    Text("No Products Listed", fontWeight = FontWeight.Bold)
                                    Text("This renter currently has no matching items in their catalog.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(filteredRenterItems, key = { it.id }) { item ->
                                    Card(
                                        shape = RoundedCornerShape(14.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(item.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    Text("Category: ${item.category} • Location: ${item.city}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (item.isApprovedByAdmin) {
                                                    Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                                        Text("LIVE", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                    }
                                                } else {
                                                    Badge(containerColor = TertiaryLight.copy(alpha = 0.2f), contentColor = TertiaryLight) {
                                                        Text("PENDING", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                    }
                                                }
                                            }

                                            Text("Rent: ₹${item.dailyRateInr}/day • Deposit: ₹${item.securityDepositInr} • Delivery: ${item.maxSupportedScope.title}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)

                                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Button(
                                                    onClick = { selectedDetailItem = item },
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Inspect Item")
                                                }

                                                if (!item.isApprovedByAdmin) {
                                                    Button(
                                                        onClick = { onApproveItem(item) },
                                                        shape = RoundedCornerShape(8.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Approve")
                                                    }
                                                    OutlinedButton(
                                                        onClick = { onRejectItem(item) },
                                                        shape = RoundedCornerShape(8.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Reject")
                                                    }
                                                } else {
                                                    OutlinedButton(
                                                        onClick = { onRejectItem(item) },
                                                        shape = RoundedCornerShape(8.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TertiaryLight),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Revoke")
                                                    }
                                                }

                                                IconButton(onClick = {
                                                    itemToEditSuperAdmin = item
                                                    editItemTitle = item.title
                                                    editItemCategory = item.category
                                                    editItemDescription = item.description
                                                    editItemRate = item.dailyRateInr.toString()
                                                    editItemDeposit = item.securityDepositInr.toString()
                                                    editItemScope = item.maxSupportedScope
                                                    editItemCity = item.city
                                                }) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "Root Edit Asset", tint = MaterialTheme.colorScheme.primary)
                                                }

                                                IconButton(onClick = { itemToDelete = item }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete item", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Footer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                selectedProfileUser = renter
                                browsingRenter = null
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.AccountBox, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("View Renter Profile")
                        }

                        Button(
                            onClick = { browsingRenter = null },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }

    // 14. Root Edit User Account Dialog
    userToEdit?.let { target ->
        AlertDialog(
            onDismissRequest = { userToEdit = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ManageAccounts, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Root Edit Account")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("UID: ${target.uid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    OutlinedTextField(
                        value = editFullName,
                        onValueChange = { editFullName = it },
                        label = { Text("Full Name *") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editPhoneOrEmail,
                        onValueChange = { editPhoneOrEmail = it },
                        label = { Text("Phone / Email *") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Account Role:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(UserRole.TAKER, UserRole.RENTER, UserRole.ADMIN).forEach { role ->
                            FilterChip(
                                selected = editUserRole == role,
                                onClick = { editUserRole = role },
                                label = { Text(role.label.substringBefore(" ")) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editCity,
                            onValueChange = { editCity = it },
                            label = { Text("City") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editState,
                            onValueChange = { editState = it },
                            label = { Text("State") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = editAssignedArea,
                        onValueChange = { editAssignedArea = it },
                        label = { Text("Assigned Jurisdiction / Area") },
                        placeholder = { Text("e.g. Bengaluru, Karnataka") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("KYC Verification Status:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("VERIFIED", "PENDING", "RE_KYC_REQUIRED", "REJECTED").forEach { status ->
                            FilterChip(
                                selected = editKycStatus == status,
                                onClick = { editKycStatus = status },
                                label = { Text(status.replace("_", " ")) }
                            )
                        }
                    }

                    if (editUserRole == UserRole.ADMIN) {
                        Text("Admin Authority Tier:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("LEVEL_1", "LEVEL_2", "FULL_OPERATIONS").forEach { tier ->
                                FilterChip(
                                    selected = editUserAdminLevel == tier,
                                    onClick = { editUserAdminLevel = tier },
                                    label = { Text(tier.replace("_", " ")) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditUserProfile(
                            target.uid,
                            editFullName,
                            editPhoneOrEmail,
                            editUserRole,
                            editCity,
                            editState,
                            editAssignedArea,
                            editKycStatus,
                            editUserAdminLevel,
                            editUserPermissions
                        )
                        userToEdit = null
                    }
                ) {
                    Text("Save Changes")
                }
            },
            dismissButton = {
                TextButton(onClick = { userToEdit = null }) { Text("Cancel") }
            }
        )
    }

    // 15. Root Delete Account Confirmation Dialog
    userToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!isDeletingAccount) {
                    userToDelete = null
                    accountDeletionError = null
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete Account Permanently", color = MaterialTheme.colorScheme.error)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Are you sure you want to permanently delete the account for \"${target.fullName}\" (${target.phoneOrEmail}) [Role: ${target.role.name}]? This action cannot be undone and will revoke all tokens immediately.")
                    if (accountDeletionError != null) {
                        Text(
                            accountDeletionError ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDeletingAccount = true
                        accountDeletionError = null
                        onDeleteUserAccount(target) { result ->
                            isDeletingAccount = false
                            result.onSuccess {
                                userToDelete = null
                                onRefreshDashboard()
                            }.onFailure {
                                accountDeletionError = it.localizedMessage ?: "Failed to delete account (PERMISSION_DENIED or Server Error)"
                            }
                        }
                    },
                    enabled = !isDeletingAccount,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    if (isDeletingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Deleting...")
                    } else {
                        Text("Delete Permanently")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        userToDelete = null
                        accountDeletionError = null
                    },
                    enabled = !isDeletingAccount
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // 15b. Root View Account Details Dialog
    selectedUserForDetails?.let { target ->
        AlertDialog(
            onDismissRequest = {
                selectedUserForDetails = null
                userDetailsData = null
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AccountBox, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Account Details Inspector", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                if (isLoadingUserDetails) {
                    Box(modifier = Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.dp)
                    }
                } else {
                    val d = userDetailsData
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Full Name: ${target.fullName.ifBlank { "N/A" }}", fontWeight = FontWeight.SemiBold)
                        Text("UID: ${target.uid}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Email: ${target.effectiveEmail.ifBlank { "None" }}")
                        Text("Phone: ${target.effectivePhone.ifBlank { "None" }}")
                        Text("Role / Type: ${target.role.name} (${target.accountType})")
                        Text("Account Status: ${target.status}", fontWeight = FontWeight.Bold, color = if (target.isBanned) MaterialTheme.colorScheme.error else SuccessGreen)
                        Text("KYC Verified: ${if (target.kycVerified) "Yes" else "No"} (${target.kycStatus})")
                        Text("Location: ${target.city}, ${target.state}")
                        if (d != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("Firebase Auth Disabled: ${d.authDisabled}")
                            Text("Email Verified in Auth: ${d.emailVerified}")
                            Text("Active Listings Count: ${d.activeListingsCount}")
                            Text("Active Bookings Count: ${d.activeBookingsCount}")
                            if (d.adminPermissions.isNotEmpty()) {
                                Text("Admin Permissions: ${d.adminPermissions.joinToString(", ")}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (target.banReason.isNotBlank()) {
                            Text("Ban Reason: ${target.banReason}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    selectedUserForDetails = null
                    userDetailsData = null
                }) {
                    Text("Close")
                }
            }
        )
    }

    // 15c. Root Suspend Account Dialog
    userToSuspendGlobal?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!isSuspendingGlobal) {
                    userToSuspendGlobal = null
                    suspendGlobalError = null
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PauseCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text("Suspend Account Access", color = MaterialTheme.colorScheme.tertiary)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Temporarily disable platform access for \"${target.fullName}\" (${target.phoneOrEmail})? Their active refresh tokens will be revoked immediately.")
                    OutlinedTextField(
                        value = suspendGlobalReason,
                        onValueChange = { suspendGlobalReason = it },
                        label = { Text("Suspension Reason *") },
                        placeholder = { Text("e.g. Investigation of disputed handover") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (suspendGlobalError != null) {
                        Text(suspendGlobalError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSuspendingGlobal = true
                        suspendGlobalError = null
                        onSuspendPlatformAccount(target.uid, suspendGlobalReason) { result ->
                            isSuspendingGlobal = false
                            result.onSuccess {
                                userToSuspendGlobal = null
                                onRefreshDashboard()
                            }.onFailure {
                                suspendGlobalError = it.localizedMessage ?: "Failed to suspend account"
                            }
                        }
                    },
                    enabled = !isSuspendingGlobal && suspendGlobalReason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    if (isSuspendingGlobal) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onTertiary)
                        Spacer(Modifier.width(8.dp))
                        Text("Suspending...")
                    } else {
                        Text("Confirm Suspension")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        userToSuspendGlobal = null
                        suspendGlobalError = null
                    },
                    enabled = !isSuspendingGlobal
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // 15d. Root Ban Account Dialog
    userToBanGlobal?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!isBanningGlobal) {
                    userToBanGlobal = null
                    banGlobalError = null
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Ban Account Permanently", color = MaterialTheme.colorScheme.error)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Permanently ban \"${target.fullName}\" (${target.phoneOrEmail})? Their Firebase Authentication account will be disabled, tokens revoked, and future logins or protected operations blocked.")
                    OutlinedTextField(
                        value = banGlobalReason,
                        onValueChange = { banGlobalReason = it },
                        label = { Text("Policy Violation Reason *") },
                        placeholder = { Text("e.g. Fraudulent equipment listing, failed recovery") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (banGlobalError != null) {
                        Text(banGlobalError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isBanningGlobal = true
                        banGlobalError = null
                        onBanPlatformAccount(target.uid, banGlobalReason) { result ->
                            isBanningGlobal = false
                            result.onSuccess {
                                userToBanGlobal = null
                                onRefreshDashboard()
                            }.onFailure {
                                banGlobalError = it.localizedMessage ?: "Failed to ban account"
                            }
                        }
                    },
                    enabled = !isBanningGlobal && banGlobalReason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    if (isBanningGlobal) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onError)
                        Spacer(Modifier.width(8.dp))
                        Text("Banning...")
                    } else {
                        Text("Ban Account")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        userToBanGlobal = null
                        banGlobalError = null
                    },
                    enabled = !isBanningGlobal
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // 15e. Root Reactivate Account Dialog
    userToReactivateGlobal?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!isReactivatingGlobal) {
                    userToReactivateGlobal = null
                    reactivateGlobalError = null
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = SuccessGreen)
                    Spacer(Modifier.width(8.dp))
                    Text("Reactivate Account Access", color = SuccessGreen)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Restore platform access for \"${target.fullName}\" (${target.phoneOrEmail})? Their Firebase Authentication account will be re-enabled and suspension/ban flags cleared.")
                    OutlinedTextField(
                        value = reactivateGlobalReason,
                        onValueChange = { reactivateGlobalReason = it },
                        label = { Text("Reactivation Reason *") },
                        placeholder = { Text("e.g. Identity verified upon appeal review") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (reactivateGlobalError != null) {
                        Text(reactivateGlobalError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isReactivatingGlobal = true
                        reactivateGlobalError = null
                        onReactivatePlatformAccount(target.uid, reactivateGlobalReason) { result ->
                            isReactivatingGlobal = false
                            result.onSuccess {
                                userToReactivateGlobal = null
                                onRefreshDashboard()
                            }.onFailure {
                                reactivateGlobalError = it.localizedMessage ?: "Failed to reactivate account"
                            }
                        }
                    },
                    enabled = !isReactivatingGlobal && reactivateGlobalReason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                ) {
                    if (isReactivatingGlobal) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Reactivating...")
                    } else {
                        Text("Reactivate")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        userToReactivateGlobal = null
                        reactivateGlobalError = null
                    },
                    enabled = !isReactivatingGlobal
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // 16. Root Edit Asset Dialog
    itemToEditSuperAdmin?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToEditSuperAdmin = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Root Edit Catalog Asset")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = editItemTitle,
                        onValueChange = { editItemTitle = it },
                        label = { Text("Asset Title *") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editItemCategory,
                        onValueChange = { editItemCategory = it },
                        label = { Text("Category *") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editItemRate,
                            onValueChange = { editItemRate = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Daily Rate (₹)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editItemDeposit,
                            onValueChange = { editItemDeposit = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Deposit (₹)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = editItemCity,
                        onValueChange = { editItemCity = it },
                        label = { Text("City Location") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Supported Scope:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GeoScope.entries.forEach { scope ->
                            FilterChip(
                                selected = editItemScope == scope,
                                onClick = { editItemScope = scope },
                                label = { Text(scope.title) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = editItemDescription,
                        onValueChange = { editItemDescription = it },
                        label = { Text("Asset Description") },
                        minLines = 3,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditRentalItem(
                            item.id,
                            editItemTitle,
                            editItemCategory,
                            editItemDescription,
                            editItemRate.toIntOrNull() ?: item.dailyRateInr,
                            editItemDeposit.toIntOrNull() ?: item.securityDepositInr,
                            editItemScope,
                            editItemCity
                        )
                        itemToEditSuperAdmin = null
                    }
                ) {
                    Text("Save Asset")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToEditSuperAdmin = null }) { Text("Cancel") }
            }
        )
    }

    // 17. Root Booking Override Dialog
    bookingToOverride?.let { booking ->
        AlertDialog(
            onDismissRequest = { bookingToOverride = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text("Root Booking Override")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Asset: ${booking.itemTitle}", fontWeight = FontWeight.Bold)
                    Text("Current Status: ${booking.status.displayTitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Handover Verification: Server-hashed single-use challenge (OTPs are never stored in plaintext)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)

                    Text("Select Target State Override:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                    val overrideStatuses = listOf(
                        BookingStatus.APPROVED_AWAITING_PICKUP,
                        BookingStatus.ACTIVE_IN_USE,
                        BookingStatus.COMPLETED_RETURNED,
                        BookingStatus.DECLINED,
                        BookingStatus.DISPUTED
                    )
                    overrideStatuses.forEach { targetSt ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { overrideStatusTarget = targetSt }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = overrideStatusTarget == targetSt,
                                onClick = { overrideStatusTarget = targetSt }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(targetSt.displayTitle, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    OutlinedTextField(
                        value = overrideNotesInput,
                        onValueChange = { overrideNotesInput = it },
                        label = { Text("Audit Override Notes (Optional)") },
                        placeholder = { Text("e.g. In-person delivery verified by root admin") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onOverrideBookingStatus(booking, overrideStatusTarget, overrideNotesInput)
                        bookingToOverride = null
                    }
                ) {
                    Text("Apply State Override")
                }
            },
            dismissButton = {
                TextButton(onClick = { bookingToOverride = null }) { Text("Cancel") }
            }
        )
    }

    // 18. Root Booking Delete Dialog
    bookingToDelete?.let { booking ->
        AlertDialog(
            onDismissRequest = { bookingToDelete = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete Booking Record", color = MaterialTheme.colorScheme.error)
                }
            },
            text = {
                Text("Permanently delete booking #${booking.id.take(8)} for \"${booking.itemTitle}\"? Financial hold logs will be permanently archived.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteBooking(booking.id, booking.itemTitle)
                        bookingToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete Record")
                }
            },
            dismissButton = {
                TextButton(onClick = { bookingToDelete = null }) { Text("Cancel") }
            }
        )
    }

    // 19. Global Broadcast Dialog
    if (showBroadcastDialog) {
        AlertDialog(
            onDismissRequest = { showBroadcastDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text("Platform Global Broadcast")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Dispatch a platform-wide system notification and push alert to all registered users (${allUsers.size} accounts).", style = MaterialTheme.typography.bodySmall)

                    OutlinedTextField(
                        value = broadcastTitle,
                        onValueChange = { broadcastTitle = it },
                        label = { Text("Announcement Headline *") },
                        placeholder = { Text("e.g. Scheduled Platform Upgrade / Holiday Discount") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = broadcastMessage,
                        onValueChange = { broadcastMessage = it },
                        label = { Text("Announcement Message Body *") },
                        placeholder = { Text("Details of the notification...") },
                        minLines = 4,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (broadcastTitle.isNotBlank() && broadcastMessage.isNotBlank()) {
                            onDispatchBroadcast(broadcastTitle, broadcastMessage)
                            showBroadcastDialog = false
                            broadcastTitle = ""
                            broadcastMessage = ""
                        }
                    },
                    enabled = broadcastTitle.isNotBlank() && broadcastMessage.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    Text("Dispatch Broadcast")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBroadcastDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSettings) {
        AppSettingsDialog(
            user = superAdminUser,
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            onUploadImage = onUploadImage,
            onUpdateProfile = onUpdateProfile,
            onDeleteAccount = onDeleteAccount,
            onDismiss = { showSettings = false },
            onLogout = onLogout
        )
    }
    if (showHelp) {
        HelpSupportDialog(user = superAdminUser, onDismiss = { showHelp = false }, onSubmitTicket = onSubmitTicket)
    }
    if (showSupportTicketsDialog && onUpdateSupportTicket != null) {
        AdminSupportTicketsDialog(
            tickets = supportTickets,
            onUpdateTicket = onUpdateSupportTicket,
            onDismiss = { showSupportTicketsDialog = false }
        )
    }
    if (showFinancialReportDialog && onLoadFinancialReport != null) {
        AdminFinancialReportDialog(
            onLoadReport = onLoadFinancialReport,
            onDismiss = { showFinancialReportDialog = false }
        )
    }
    if (showPlatformConfigDialog && onLoadPlatformConfig != null && onUpdatePlatformConfig != null) {
        SuperAdminPlatformConfigDialog(
            onLoadConfig = onLoadPlatformConfig,
            onSaveConfig = onUpdatePlatformConfig,
            onDismiss = { showPlatformConfigDialog = false }
        )
    }
    if (showNotifications) {
        NotificationHistoryDialog(
            notifications = notifications,
            onDismiss = { showNotifications = false },
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = onClearAllNotifications,
            onNotificationClick = { notification ->
                showNotifications = false
                val text = "${notification.eventType} ${notification.subject} ${notification.body}".lowercase()
                when {
                    "kyc" in text || "verification" in text || "re_kyc" in text || "document" in text -> {
                        selectedTab = 2 // Master KYC
                    }
                    "dispute" in text || "arbitration" in text || "claim" in text -> {
                        selectedTab = 4 // Disputes
                    }
                    "catalog" in text || "item" in text || "product" in text || "asset" in text -> {
                        selectedTab = 3 // Catalog
                    }
                    "admin" in text || "super" in text -> {
                        selectedTab = 0 // Admins
                    }
                    else -> {
                        selectedTab = 1 // Audit Tracker
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSuspendedScreen(
    user: UserProfile,
    onLogout: () -> Unit,
    onSubmitTicket: (category: String, subject: String, message: String) -> Unit = { _, _, _ -> }
) {
    var showHelp by remember { mutableStateOf(false) }
    val isDeactivatedAccount = user.isDeactivated

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isDeactivatedAccount) "Account Deactivated" else "Account Suspended", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = onLogout) {
                        Text("Log Out", color = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDeactivatedAccount) MaterialTheme.colorScheme.surfaceVariant
                        else MaterialTheme.colorScheme.errorContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isDeactivatedAccount) Icons.Rounded.PersonOff else Icons.Rounded.Block,
                    contentDescription = null,
                    tint = if (isDeactivatedAccount) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(48.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                if (isDeactivatedAccount) "Account Inactive" else "Access Suspended",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (isDeactivatedAccount) {
                    "Your RentSphere account has been deactivated per your deletion request. All your catalog listings have been deactivated. In accordance with safety policies and regulatory standards, your account records and past transactions are retained securely for audit and compliance."
                } else {
                    "Your RentSphere account has been suspended by Platform Administration due to a policy or community guideline review."
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDeactivatedAccount) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (isDeactivatedAccount) "Account Status Details" else "Suspension Details",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text("Member: ${user.fullName} (${user.phoneOrEmail})", style = MaterialTheme.typography.bodySmall)
                    Text("Role: ${user.role.label}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (isDeactivatedAccount) "Status: INACTIVE (Archived for security & regulatory compliance)"
                        else "Reason: ${user.banReason.ifBlank { "Violation of platform safety policies." }}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDeactivatedAccount) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showHelp = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.SupportAgent, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isDeactivatedAccount) "Contact Support" else "Appeal Ban")
                }
                Button(
                    onClick = onLogout,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Log Out")
                }
            }
        }
    }

    if (showHelp) {
        HelpSupportDialog(
            user = user,
            onDismiss = { showHelp = false },
            onSubmitTicket = { cat, sub, msg ->
                onSubmitTicket(cat, sub, msg)
                showHelp = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateUserAccountDialog(
    onDismissRequest: () -> Unit,
    onCreateAccount: (
        name: String,
        email: String,
        password: String,
        phone: String,
        role: UserRole,
        city: String,
        state: String,
        address: String,
        isKycVerified: Boolean
    ) -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(UserRole.TAKER) }
    var city by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("") }
    var postalPinCode by remember { mutableStateOf("") }
    var detectedPinLocation by remember { mutableStateOf<String?>(null) }
    var address by remember { mutableStateOf("") }
    var preVerifyKyc by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun generateRandomPassword(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%"
        return (1..10).map { chars.random() }.joinToString("")
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.PersonAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                "Create User Account",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Administrative User Provisioning",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onDismissRequest) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                HorizontalDivider()

                // Form Content
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.AdminPanelSettings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Provision new customer or vendor accounts directly. The current admin session remains active and authenticated.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    // Role selection
                    Text(
                        "1. Account Type & Role *",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Card(
                            onClick = { selectedRole = UserRole.TAKER },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selectedRole == UserRole.TAKER)
                                    MaterialTheme.colorScheme.primaryContainer
                                else
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            ),
                            border = if (selectedRole == UserRole.TAKER)
                                CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary))
                            else null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedRole == UserRole.TAKER,
                                    onClick = { selectedRole = UserRole.TAKER }
                                )
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text("Borrower", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    Text("Customer / Renter", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        Card(
                            onClick = { selectedRole = UserRole.RENTER },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selectedRole == UserRole.RENTER)
                                    MaterialTheme.colorScheme.primaryContainer
                                else
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            ),
                            border = if (selectedRole == UserRole.RENTER)
                                CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary))
                            else null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedRole == UserRole.RENTER,
                                    onClick = { selectedRole = UserRole.RENTER }
                                )
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text("Owner", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    Text("Vendor / Host", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Personal & Contact Info
                    Text(
                        "2. Personal & Contact Details",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it; validationError = null },
                        label = { Text("Full Legal Name *") },
                        placeholder = { Text("e.g. Priya Sharma") },
                        leadingIcon = { Icon(Icons.Rounded.Badge, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it; validationError = null },
                        label = { Text("Email Address *") },
                        placeholder = { Text("e.g. priya.sharma@example.com") },
                        leadingIcon = { Icon(Icons.Rounded.Email, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; validationError = null },
                        label = { Text("Account Password * (min 6 chars)") },
                        placeholder = { Text("Set a secure temporary password") },
                        leadingIcon = { Icon(Icons.Rounded.Key, null) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { password = generateRandomPassword(); validationError = null },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) {
                                    Text("Generate", style = MaterialTheme.typography.labelSmall)
                                }
                                IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                    Icon(
                                        imageVector = if (isPasswordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (isPasswordVisible) "Hide password" else "Show password"
                                    )
                                }
                            }
                        },
                        visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it; validationError = null },
                        label = { Text("Phone Number * (min 10 digits)") },
                        placeholder = { Text("e.g. +91 9876543210") },
                        leadingIcon = { Icon(Icons.Rounded.Phone, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()

                    // Location / Address
                    Text(
                        "3. Location & Address",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    OutlinedTextField(
                        value = postalPinCode,
                        onValueChange = {
                            if (it.length <= 6 && it.all { c -> c.isDigit() }) {
                                postalPinCode = it
                                if (it.length == 6) {
                                    IndianPinCodeDirectory.lookup(it)?.let { info ->
                                        city = info.city
                                        state = info.state
                                        detectedPinLocation = "${info.city}, ${info.state} (${info.hubName})"
                                        validationError = null
                                    }
                                } else {
                                    detectedPinLocation = null
                                }
                            }
                        },
                        label = { Text("Area PIN Code (Auto-fills City & State)") },
                        placeholder = { Text("Enter 6 digits e.g. 560001, 110001, 400001") },
                        leadingIcon = { Icon(Icons.Rounded.PinDrop, null, tint = MaterialTheme.colorScheme.primary) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (detectedPinLocation != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.LocationCity, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "📍 Auto-detected: $detectedPinLocation",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = city,
                            onValueChange = { city = it; validationError = null },
                            label = { Text("City *") },
                            placeholder = { Text("e.g. Bengaluru") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = state,
                            onValueChange = { state = it; validationError = null },
                            label = { Text("State *") },
                            placeholder = { Text("e.g. Karnataka") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Street / Store / Delivery Address (Optional)") },
                        placeholder = { Text("e.g. 123 Indiranagar 100ft Road") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()

                    // Identity Verification
                    Text(
                        "4. Identity & Compliance Status",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (preVerifyKyc) SuccessGreen.copy(alpha = 0.12f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (preVerifyKyc) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (preVerifyKyc) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        "Pre-Verify Account KYC",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        if (preVerifyKyc) "Account will be immediately VERIFIED to book and list."
                                        else "Standard account; user will complete KYC verification when prompted.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = preVerifyKyc,
                                onCheckedChange = { preVerifyKyc = it }
                            )
                        }
                    }

                    if (validationError != null) {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(8.dp))
                                Text(validationError ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Bottom Action Buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismissRequest,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            val trimmedName = fullName.trim()
                            val trimmedEmail = email.trim()
                            val trimmedPhone = phone.trim()
                            val trimmedCity = city.trim()
                            val trimmedState = state.trim()
                            val trimmedAddress = address.trim()

                            if (trimmedName.isEmpty()) {
                                validationError = "Please enter the user's full name"
                                return@Button
                            }
                            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
                                validationError = "Please enter a valid email address"
                                return@Button
                            }
                            if (password.length < 6) {
                                validationError = "Password must be at least 6 characters"
                                return@Button
                            }
                            if (trimmedPhone.length < 10) {
                                validationError = "Phone number must be at least 10 digits"
                                return@Button
                            }
                            if (trimmedCity.isEmpty() || trimmedState.isEmpty()) {
                                validationError = "City and State cannot be blank"
                                return@Button
                            }

                            onCreateAccount(
                                trimmedName,
                                trimmedEmail,
                                password,
                                trimmedPhone,
                                selectedRole,
                                trimmedCity,
                                trimmedState,
                                trimmedAddress,
                                preVerifyKyc
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create User")
                    }
                }
            }
        }
    }
}

