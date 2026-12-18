package com.rentsphere.app.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.*
import com.rentsphere.app.ui.taker.ItemDetailScreen
import com.rentsphere.app.ui.taker.NearbyRentersEngine
import com.rentsphere.app.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Permission-Scoped Admin Operator Console.
 * Every navigation item and action strictly respects the authenticated Admin's granted permissions
 * and operational scope (assignedArea). Super Admin controls (Admin Directory, Platform Config,
 * Root Booking Overrides) are NEVER exposed here and are independently blocked by Cloud Functions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminOperatorConsoleScreen(
    adminUser: UserProfile,
    allUsers: List<UserProfile>,
    allItems: List<RentalItem>,
    pendingKycUsers: List<UserProfile>,
    scopedBookings: List<BookingRequest>,
    allDisputes: List<DisputeRecord>,
    supportTickets: List<SupportTicket>,
    adminLogs: List<AdminActivityLog>,
    notifications: List<EmailNotification>,
    reviewsForItem: (String) -> List<ItemReview>,
    onLoadFinancialReport: suspend (startDateMs: Long, endDateMs: Long) -> Result<AdminFinancialReport>,
    onLoadAuditLogs: suspend (actionFilter: String, resultFilter: String) -> Result<List<AdminAuditEntry>>,
    onApproveKyc: (UserProfile) -> Unit,
    onRejectKyc: (UserProfile, reason: String) -> Unit,
    onRequestReKyc: (UserProfile, reason: String) -> Unit,
    onSuspendUser: (UserProfile, reason: String) -> Unit,
    onBanUser: (UserProfile, reason: String) -> Unit,
    onReactivateUser: (UserProfile, reason: String) -> Unit,
    onApproveItem: (RentalItem) -> Unit,
    onRejectItem: (RentalItem) -> Unit,
    onDeleteItem: (RentalItem) -> Unit,
    onSuspendItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onReactivateItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onArchiveItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onPermanentDeleteItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onLoadListingLifecycleSummary: (suspend (itemId: String) -> Result<ListingLifecycleSummary>)? = null,
    onResolveDisputeRecord: suspend (disputeId: String, decision: String, deductionPaise: Long, summary: String, settleAfter: Boolean) -> Result<Unit>,
    onUpdateSupportTicket: suspend (ticketId: String, status: String, resolutionNotes: String, assignedAdminUid: String, internalNote: String) -> Result<Map<String, Any>>,
    onDeleteNotification: (String) -> Unit,
    onClearAllNotifications: () -> Unit,
    onMarkNotificationAsRead: ((String) -> Unit)? = null,
    onMarkAllNotificationsAsRead: (() -> Unit)? = null,
    hasOsNotificationPermission: Boolean = true,
    onRequestNotificationPermission: (() -> Unit)? = null,
    pendingNotificationCommand: com.rentsphere.app.ui.common.PendingNotificationCommand? = null,
    onConsumeNotificationCommand: (() -> Unit)? = null,
    onOpenNotification: (suspend (EmailNotification) -> com.rentsphere.app.ui.common.NotificationNavDestination.Unavailable?)? = null,
    onOpenSafeFallback: ((com.rentsphere.app.ui.common.SafeFallbackDestination) -> Unit)? = null,
    onLoadModerationQueue: (suspend (bucket: String) -> Result<List<ModerationQueueRecord>>)? = null,
    onReviewModerationDecision: (suspend (itemId: String, decision: String, reviewReason: String) -> Result<Unit>)? = null,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit,
    currentThemeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Granular RBAC capability checks (mirrored & enforced server-side in Cloud Functions)
    val canViewUsers = AdminPermissionCatalog.hasAnyPermission(adminUser, "USERS_VIEW", "USERS_MANAGE")
    val canManageUsers = AdminPermissionCatalog.hasPermission(adminUser, "USERS_MANAGE")
    val canViewOwners = AdminPermissionCatalog.hasAnyPermission(adminUser, "OWNERS_VIEW", "OWNERS_VERIFY")
    val canVerifyKyc = AdminPermissionCatalog.hasPermission(adminUser, "OWNERS_VERIFY")
    val canViewListings = AdminPermissionCatalog.hasAnyPermission(adminUser, "LISTINGS_VIEW", "LISTINGS_MODERATE")
    val canModerateListings = AdminPermissionCatalog.hasPermission(adminUser, "LISTINGS_MODERATE")
    val canViewStores = AdminPermissionCatalog.hasAnyPermission(adminUser, "STORES_VIEW", "STORES_MANAGE")
    val canViewBookings = AdminPermissionCatalog.hasAnyPermission(adminUser, "BOOKINGS_VIEW", "BOOKINGS_MANAGE")
    val canViewSupport = AdminPermissionCatalog.hasAnyPermission(adminUser, "SUPPORT_VIEW", "SUPPORT_MANAGE")
    val canManageSupport = AdminPermissionCatalog.hasPermission(adminUser, "SUPPORT_MANAGE")
    val canViewFinance = AdminPermissionCatalog.hasAnyPermission(adminUser, "REPORTS_VIEW", "PAYMENTS_VIEW")
    val canExportFinance = AdminPermissionCatalog.hasPermission(adminUser, "REPORTS_EXPORT")
    val canViewAudit = AdminPermissionCatalog.hasPermission(adminUser, "SECURITY_AUDIT")

    val pendingListingsCount = remember(allItems) { allItems.count { !it.isApprovedByAdmin } }
    val assignedTicketsCount = remember(supportTickets, adminUser.uid) {
        supportTickets.count {
            (it.status == "OPEN" || it.status == "IN_PROGRESS") &&
                (it.assignedAdminUid.isBlank() || it.assignedAdminUid == adminUser.uid)
        }
    }
    val openDisputesCount = remember(allDisputes) { allDisputes.count { it.status != "RESOLVED" } }
    val stores = remember(allItems) { NearbyRentersEngine.buildNearbyRenters(allItems, 0.0, 0.0, null) }

    val navItems = remember(
        canViewUsers, canViewOwners, canViewListings, canViewStores,
        canViewBookings, canViewSupport, canViewFinance, canViewAudit,
        pendingKycUsers.size, pendingListingsCount, assignedTicketsCount, openDisputesCount
    ) {
        buildList {
            add(AdminNavItem("workspace", "Overview", "My Workspace", Icons.Rounded.SpaceDashboard))
            if (canViewListings) add(AdminNavItem("listings", "Queues", "Listing Review Queue", Icons.Rounded.Inventory2, pendingListingsCount))
            if (canViewListings && onLoadModerationQueue != null) add(AdminNavItem("moderation", "Queues", "AI Moderation Queue", Icons.Rounded.Policy, pendingListingsCount))
            if (canViewOwners) add(AdminNavItem("owners", "Queues", "KYC & Verifications", Icons.Rounded.VerifiedUser, pendingKycUsers.size))
            if (canViewSupport) add(AdminNavItem("support", "Queues", "Support Tickets", Icons.Rounded.SupportAgent, assignedTicketsCount))
            if (canViewSupport || canViewBookings) add(AdminNavItem("disputes", "Queues", "Disputes & Complaints", Icons.Rounded.Gavel, openDisputesCount))
            if (canViewBookings) add(AdminNavItem("bookings", "Operations", "Booking Issues", Icons.Rounded.EventNote))
            if (canViewUsers) add(AdminNavItem("users", "Operations", "Users", Icons.Rounded.People))
            if (canViewStores) add(AdminNavItem("stores", "Operations", "Stores", Icons.Rounded.Store))
            if (canViewFinance) add(AdminNavItem("finance", "Insights", "Financial Summary", Icons.Rounded.AccountBalanceWallet))
            if (canViewAudit) add(AdminNavItem("security", "Insights", "Audit Activity", Icons.Rounded.History))
        }
    }

    var selectedNav by remember { mutableStateOf("workspace") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedPeriod by remember { mutableStateOf(ReportingPeriod.LAST_30_DAYS) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    var showNotifications by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }
    var inspectingUser by remember { mutableStateOf<UserProfile?>(null) }
    var arbitratingDispute by remember { mutableStateOf<DisputeRecord?>(null) }
    var editingTicket by remember { mutableStateOf<SupportTicket?>(null) }

    var financialReport by remember { mutableStateOf<AdminFinancialReport?>(null) }
    var isLoadingFinance by remember { mutableStateOf(false) }
    var financeError by remember { mutableStateOf<String?>(null) }

    var auditEntries by remember { mutableStateOf<List<AdminAuditEntry>>(emptyList()) }
    var isLoadingAudit by remember { mutableStateOf(false) }
    var auditFilter by remember { mutableStateOf("ALL") }

    fun loadFinance(period: ReportingPeriod = selectedPeriod) {
        if (!canViewFinance) return
        scope.launch {
            isLoadingFinance = true
            financeError = null
            val (startMs, endMs) = period.computeRangeMs()
            onLoadFinancialReport(startMs, endMs)
                .onSuccess { financialReport = it }
                .onFailure { financeError = it.localizedMessage ?: "Access denied or report unavailable." }
            isLoadingFinance = false
        }
    }

    fun loadAudit(filter: String = auditFilter) {
        if (!canViewAudit) return
        scope.launch {
            isLoadingAudit = true
            onLoadAuditLogs(if (filter == "ALL" || filter == "DENIED") "" else filter, if (filter == "DENIED") "DENIED" else "")
                .onSuccess { auditEntries = it }
            isLoadingAudit = false
        }
    }

    LaunchedEffect(selectedNav, selectedPeriod) {
        if (selectedNav == "finance" && canViewFinance) loadFinance(selectedPeriod)
        if (selectedNav == "security" && canViewAudit) loadAudit(auditFilter)
    }

    selectedDetailItem?.let { detail ->
        ItemDetailScreen(
            item = detail,
            user = adminUser,
            reviews = reviewsForItem(detail.id),
            onDismiss = { selectedDetailItem = null },
            onEditItem = null
        )
        return
    }

    AdminSaasShell(
        consoleTitle = "RentSphere Admin",
        roleBadgeText = adminUser.adminLevel.ifBlank { "ADMIN" },
        roleBadgeTone = StatusTone.SECONDARY,
        adminUser = adminUser,
        navItems = navItems,
        selectedNavId = selectedNav,
        onSelectNav = { selectedNav = it },
        searchQuery = searchQuery,
        onSearchQueryChange = { searchQuery = it },
        unreadNotificationsCount = notifications.size,
        onOpenNotifications = { showNotifications = true },
        onOpenSettings = { showSettings = true },
        onRefresh = {
            if (selectedNav == "finance") loadFinance(selectedPeriod)
            if (selectedNav == "security") loadAudit(auditFilter)
            statusBanner = "Workspace refreshed for scope: ${adminUser.effectiveAdminArea}."
        },
        onLogout = onLogout
    ) { isDesktop ->
        Column(modifier = Modifier.fillMaxSize()) {
            statusBanner?.let { banner ->
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(banner, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            when (selectedNav) {
                "moderation" -> if (canViewListings && onLoadModerationQueue != null && onReviewModerationDecision != null) {
                    AdminModerationQueuePanel(
                        canModerate = canModerateListings,
                        onLoadQueue = onLoadModerationQueue,
                        onReviewDecision = onReviewModerationDecision
                    )
                }
                "workspace" -> AdminOperatorWorkspaceHome(
                    adminUser = adminUser,
                    isDesktop = isDesktop,
                    pendingKycCount = if (canViewOwners) pendingKycUsers.size else null,
                    pendingListingsCount = if (canViewListings) pendingListingsCount else null,
                    assignedTicketsCount = if (canViewSupport) assignedTicketsCount else null,
                    bookingIssuesCount = if (canViewBookings || canViewSupport) openDisputesCount + scopedBookings.count { it.status == BookingStatus.PAYMENT_FAILED || it.isOverdue } else null,
                    assignedTickets = if (canViewSupport) supportTickets.filter { it.status == "OPEN" || it.status == "IN_PROGRESS" }.take(6) else emptyList(),
                    recentActivity = if (canViewAudit) adminLogs.take(6) else emptyList(),
                    onNavigate = { selectedNav = it },
                    onOpenTicket = { if (canManageSupport) editingTicket = it }
                )

                "listings" -> if (canViewListings) {
                    AdminListingModerationModule(
                        items = allItems,
                        searchQuery = searchQuery,
                        canModerate = canModerateListings,
                        canViewBookings = canViewBookings,
                        canViewDisputes = canViewSupport || canViewBookings,
                        onInspectItem = { selectedDetailItem = it },
                        onApproveItem = onApproveItem,
                        onRejectItem = onRejectItem,
                        onSuspendItem = onSuspendItem,
                        onReactivateItem = onReactivateItem,
                        onArchiveItem = onArchiveItem,
                        onPermanentDeleteItem = onPermanentDeleteItem ?: { item, _ ->
                            onDeleteItem(item)
                            Result.success(Unit)
                        },
                        onLoadListingLifecycleSummary = onLoadListingLifecycleSummary,
                        onViewRelatedBookings = if (canViewBookings) { item ->
                            searchQuery = item.title
                            selectedNav = "bookings"
                        } else null,
                        onViewRelatedDisputes = if (canViewSupport || canViewBookings) { item ->
                            searchQuery = item.title
                            selectedNav = "disputes"
                        } else null,
                        onStatusMessage = { statusBanner = it }
                    )
                }

                "owners" -> if (canViewOwners) {
                    AdminOwnersKycModule(
                        owners = allUsers.filter { it.role == UserRole.RENTER || it.renterEnabled },
                        pendingKycUsers = pendingKycUsers,
                        searchQuery = searchQuery,
                        canVerifyKyc = canVerifyKyc,
                        onApproveKyc = onApproveKyc,
                        onRejectKyc = onRejectKyc,
                        onRequestReKyc = onRequestReKyc
                    )
                }

                "support" -> if (canViewSupport) {
                    AdminSupportModule(
                        tickets = supportTickets,
                        searchQuery = searchQuery,
                        onEditTicket = { if (canManageSupport) editingTicket = it }
                    )
                }

                "disputes" -> if (canViewSupport || canViewBookings) {
                    AdminDisputesModule(
                        disputes = allDisputes,
                        searchQuery = searchQuery,
                        onArbitrateDispute = { if (canManageSupport) arbitratingDispute = it }
                    )
                }

                "bookings" -> if (canViewBookings) {
                    AdminBookingsModule(
                        bookings = scopedBookings,
                        searchQuery = searchQuery,
                        canOverride = false, // Root booking status overrides are reserved for Super Admin
                        onOverrideClick = {}
                    )
                }

                "users" -> if (canViewUsers) {
                    AdminUsersModule(
                        users = allUsers.filter { !it.isAdminOrSuper },
                        allBookings = scopedBookings,
                        allItems = allItems,
                        searchQuery = searchQuery,
                        canManageUsers = canManageUsers,
                        onInspectUser = { inspectingUser = it },
                        onSuspendUser = onSuspendUser,
                        onBanUser = onBanUser,
                        onReactivateUser = onReactivateUser
                    )
                }

                "stores" -> if (canViewStores) {
                    AdminStoresModule(
                        stores = stores,
                        searchQuery = searchQuery,
                        onInspectItem = { selectedDetailItem = it }
                    )
                }

                "finance" -> if (canViewFinance) {
                    AdminFinanceModule(
                        report = financialReport,
                        selectedPeriod = selectedPeriod,
                        isLoading = isLoadingFinance,
                        errorMessage = financeError,
                        canExport = canExportFinance,
                        onSelectPeriod = { selectedPeriod = it },
                        onRefresh = { loadFinance(selectedPeriod) },
                        onExportCsv = { rep ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val summary = "Gross=${rep.grossBookingVolumePaise / 100.0},Revenue=${rep.platformRevenuePaise / 100.0},Refunded=${rep.totalRefundedPaise / 100.0}"
                            cm?.setPrimaryClip(ClipData.newPlainText("RentSphere Finance Summary", summary))
                            statusBanner = "Financial summary copied to clipboard."
                        }
                    )
                }

                "security" -> if (canViewAudit) {
                    AdminAuditSecurityModule(
                        entries = auditEntries,
                        fallbackLogs = adminLogs,
                        selectedFilter = auditFilter,
                        isLoading = isLoadingAudit,
                        searchQuery = searchQuery,
                        onSelectFilter = {
                            auditFilter = it
                            loadAudit(it)
                        },
                        onRefresh = { loadAudit(auditFilter) }
                    )
                }
            }
        }
    }

    inspectingUser?.let { u ->
        UserDetailHistoryDialog(
            user = u,
            bookings = scopedBookings.filter { it.takerId == u.uid || it.ownerId == u.uid },
            listings = allItems.filter { it.ownerId == u.uid },
            onDismiss = { inspectingUser = null }
        )
    }

    arbitratingDispute?.let { dsp ->
        AdminDisputeArbitrationDialog(
            dispute = dsp,
            onResolve = onResolveDisputeRecord,
            onDismiss = { arbitratingDispute = null }
        )
    }

    editingTicket?.let { t ->
        SupportTicketActionDialog(
            ticket = t,
            currentAdminUid = adminUser.uid,
            availableAdmins = emptyList(),
            onDismiss = { editingTicket = null },
            onSave = { status, resolution, assigneeUid, internalNote ->
                scope.launch {
                    onUpdateSupportTicket(t.id, status, resolution, assigneeUid, internalNote)
                        .onSuccess {
                            statusBanner = "Updated ticket #${t.id.take(8)} to $status."
                            editingTicket = null
                        }
                        .onFailure { statusBanner = it.localizedMessage ?: "Failed to update ticket." }
                }
            }
        )
    }

    // Structured role-verified notification deep navigation for Admin Console
    LaunchedEffect(pendingNotificationCommand?.nonce) {
        val cmd = pendingNotificationCommand ?: return@LaunchedEffect
        when (val dest = cmd.destination) {
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminKycReview -> {
                showNotifications = false
                if (canViewOwners) {
                    selectedNav = "owners"
                    val resolvedUser = dest.targetUser
                        ?: pendingKycUsers.find { it.uid == dest.targetUid }
                        ?: allUsers.find { it.uid == dest.targetUid }
                    if (resolvedUser != null) {
                        searchQuery = resolvedUser.fullName.ifBlank { resolvedUser.uid }
                        inspectingUser = resolvedUser
                    } else if (dest.targetUid.isNotBlank()) {
                        searchQuery = dest.targetUid
                    }
                } else {
                    statusBanner = "KYC verification permission is not enabled for your admin role."
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminListingModeration -> {
                showNotifications = false
                if (canViewListings) {
                    selectedNav = "listings"
                    val resolvedItem = dest.item ?: allItems.find { it.id == dest.itemId }
                    if (resolvedItem != null) {
                        searchQuery = resolvedItem.title
                        selectedDetailItem = resolvedItem
                    } else if (dest.itemId.isNotBlank()) {
                        searchQuery = dest.itemId
                    }
                } else {
                    statusBanner = "Listing moderation permission is not enabled for your admin role."
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminBooking -> {
                showNotifications = false
                if (canViewBookings) {
                    selectedNav = "bookings"
                    if (dest.bookingId.isNotBlank()) {
                        searchQuery = dest.bookingId
                        statusBanner = "Focused booking #${dest.bookingId.take(10)}"
                    }
                } else {
                    statusBanner = "Bookings access permission is not enabled for your admin role."
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminDispute -> {
                showNotifications = false
                if (canViewSupport || canViewBookings) {
                    selectedNav = "disputes"
                    val match = allDisputes.find { it.id == dest.entityId || it.bookingId == dest.entityId }
                    if (match != null) {
                        arbitratingDispute = match
                    } else if (dest.entityId.isNotBlank()) {
                        searchQuery = dest.entityId
                    }
                } else {
                    statusBanner = "Dispute arbitration permission is not enabled for your admin role."
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenSupportTicket -> {
                showNotifications = false
                if (canViewSupport) {
                    selectedNav = "support"
                    val match = dest.ticket ?: supportTickets.find { it.id == dest.ticketId }
                    if (match != null) {
                        editingTicket = match
                    } else if (dest.ticketId.isNotBlank()) {
                        searchQuery = dest.ticketId
                    }
                } else {
                    statusBanner = "Support ticket permission is not enabled for your admin role."
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenCustomerKyc -> {
                showNotifications = false
                showSettings = true
                onConsumeNotificationCommand?.invoke()
            }
            else -> Unit
        }
    }

    if (showNotifications) {
        NotificationHistoryDialog(
            notifications = notifications,
            currentUser = adminUser,
            onDismiss = { showNotifications = false },
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = onClearAllNotifications,
            onMarkAsRead = onMarkNotificationAsRead,
            onMarkAllAsRead = onMarkAllNotificationsAsRead,
            hasOsNotificationPermission = hasOsNotificationPermission,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onOpenNotification = onOpenNotification,
            onOpenSafeFallback = onOpenSafeFallback
        )
    }

    if (showSettings) {
        AppSettingsDialog(
            user = adminUser,
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            onUploadImage = onUploadImage,
            onUpdateProfile = onUpdateProfile,
            onDismiss = { showSettings = false },
            onLogout = {
                showSettings = false
                onLogout()
            }
        )
    }
}

@Composable
private fun AdminOperatorWorkspaceHome(
    adminUser: UserProfile,
    isDesktop: Boolean,
    pendingKycCount: Int?,
    pendingListingsCount: Int?,
    assignedTicketsCount: Int?,
    bookingIssuesCount: Int?,
    assignedTickets: List<SupportTicket>,
    recentActivity: List<AdminActivityLog>,
    onNavigate: (String) -> Unit,
    onOpenTicket: (SupportTicket) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Scope & Granted Permissions Banner
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Assigned Operational Scope: ${adminUser.effectiveAdminArea}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "Role: ${adminUser.adminLevel.ifBlank { "ADMIN" }} • Active Permissions: ${adminUser.adminPermissions.size} granted. All actions are verified server-side.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Permission-Scoped Task Queue KPIs
        item {
            val cards = buildList<@Composable (Modifier) -> Unit> {
                if (pendingKycCount != null) {
                    add { m -> SaasKpiCard("Pending KYC", "$pendingKycCount", "Identity reviews", Icons.Rounded.VerifiedUser, WarningAmber, m) { onNavigate("owners") } }
                }
                if (pendingListingsCount != null) {
                    add { m -> SaasKpiCard("Listing Review Queue", "$pendingListingsCount", "Awaiting moderation", Icons.Rounded.Inventory2, MaterialTheme.colorScheme.primary, m) { onNavigate("listings") } }
                }
                if (assignedTicketsCount != null) {
                    add { m -> SaasKpiCard("Support Tickets", "$assignedTicketsCount", "Assigned / open", Icons.Rounded.SupportAgent, MaterialTheme.colorScheme.secondary, m) { onNavigate("support") } }
                }
                if (bookingIssuesCount != null) {
                    add { m -> SaasKpiCard("Booking Issues", "$bookingIssuesCount", "Disputes & alerts", Icons.Rounded.Warning, ErrorRed, m) { onNavigate("disputes") } }
                }
            }

            if (cards.isEmpty()) {
                RentSphereEmptyState(
                    icon = Icons.Rounded.Lock,
                    title = "No operational queues assigned",
                    description = "Contact your Super Admin to assign RBAC permissions for your role."
                )
            } else if (isDesktop) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    cards.forEach { card -> card(Modifier.weight(1f)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    cards.chunked(2).forEach { rowCards ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowCards.forEach { card -> card(Modifier.weight(1f)) }
                            if (rowCards.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (assignedTickets.isNotEmpty()) {
            item {
                RentSphereSectionHeader(
                    title = "Active Support & Complaint Queue",
                    countBadge = assignedTickets.size,
                    actionLabel = "View All",
                    onActionClick = { onNavigate("support") }
                )
            }
            items(assignedTickets, key = { "wk_tkt_${it.id}" }) { ticket ->
                Card(
                    onClick = { onOpenTicket(ticket) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ticket.subject.ifBlank { ticket.category }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Text("From ${ticket.authorName} • ${ticket.formattedTime}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        RentSphereStatusPill(text = ticket.status, tone = StatusTone.WARNING)
                    }
                }
            }
        }

        if (recentActivity.isNotEmpty()) {
            item {
                RentSphereSectionHeader(
                    title = "Recent Audit Activity",
                    actionLabel = "Full Trail",
                    onActionClick = { onNavigate("security") }
                )
            }
            items(recentActivity, key = { "wk_log_${it.id}" }) { log ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(log.action, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Text(log.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(log.formattedTimestamp, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
