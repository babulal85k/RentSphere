package com.rentsphere.app.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.*
import com.rentsphere.app.ui.taker.ItemDetailScreen
import com.rentsphere.app.ui.taker.NearbyRentersEngine
import com.rentsphere.app.ui.theme.*
import com.rentsphere.app.util.RentSphereImageRequests
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuperAdminConsoleScreen(
    superAdminUser: UserProfile,
    allUsers: List<UserProfile>,
    allItems: List<RentalItem>,
    pendingKycUsers: List<UserProfile>,
    allBookings: List<BookingRequest>,
    allDisputes: List<DisputeRecord>,
    supportTickets: List<SupportTicket>,
    adminUserRecords: List<AdminUserRecord>,
    adminLogs: List<AdminActivityLog>,
    dashboardStats: AdminDashboardStats,
    notifications: List<EmailNotification>,
    reviewsForItem: (String) -> List<ItemReview>,
    onRefreshDashboardWithRange: suspend (startDateMs: Long, endDateMs: Long) -> Result<AdminDashboardStats>,
    onLoadFinancialReport: suspend (startDateMs: Long, endDateMs: Long) -> Result<AdminFinancialReport>,
    onLoadAuditLogs: suspend (actionFilter: String, resultFilter: String) -> Result<List<AdminAuditEntry>>,
    onRunSecurityHardeningMigration: (suspend (dryRun: Boolean) -> Result<Map<String, Any>>)? = null,
    onLoadPlatformConfig: suspend () -> Result<PlatformConfigRecord>,
    onSavePlatformConfig: suspend (PlatformConfigRecord, reason: String) -> Result<PlatformConfigRecord>,
    onInviteAdmin: suspend (email: String, fullName: String, role: String, permissions: List<String>, assignedArea: String) -> Result<Map<String, Any>>,
    onUpdateAdminPermissions: suspend (targetUid: String, role: String, permissions: List<String>, assignedArea: String, reason: String, revokeSession: Boolean) -> Result<Map<String, Any>>,
    onRevokeAdminSession: suspend (targetUid: String, reason: String) -> Result<Map<String, Any>>,
    onSuspendAdmin: (AdminUserRecord, suspend: Boolean, reason: String) -> Unit,
    onDemoteAdmin: (AdminUserRecord, reason: String) -> Unit,
    onDeleteAdmin: (AdminUserRecord, reason: String) -> Unit,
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
    onOverrideBookingStatus: (BookingRequest, BookingStatus, reason: String) -> Unit,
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
    onLoadAutomationConfig: (suspend () -> Result<GlobalAutomationConfigRecord>)? = null,
    onSaveAutomationConfig: (suspend (GlobalAutomationConfigRecord) -> Result<GlobalAutomationConfigRecord>)? = null,
    onLoadAutomationAuditHistory: (suspend () -> Result<List<AutomationAuditEntry>>)? = null,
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

    var selectedNav by remember { mutableStateOf("overview") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedPeriod by remember { mutableStateOf(ReportingPeriod.ALL_TIME) }
    var liveStats by remember(dashboardStats) { mutableStateOf(dashboardStats) }
    var isRefreshingStats by remember { mutableStateOf(false) }

    var showNotifications by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }
    var arbitratingDispute by remember { mutableStateOf<DisputeRecord?>(null) }

    // Financial report state
    var financialReport by remember { mutableStateOf<AdminFinancialReport?>(null) }
    var isLoadingFinance by remember { mutableStateOf(false) }
    var financeError by remember { mutableStateOf<String?>(null) }

    // Audit logs state
    var auditEntries by remember { mutableStateOf<List<AdminAuditEntry>>(emptyList()) }
    var isLoadingAudit by remember { mutableStateOf(false) }
    var auditFilter by remember { mutableStateOf("ALL") }

    // Platform config state
    var platformConfig by remember { mutableStateOf<PlatformConfigRecord?>(null) }
    var isLoadingConfig by remember { mutableStateOf(false) }
    var configFeedback by remember { mutableStateOf<String?>(null) }

    // Action modals
    var showInviteAdminDialog by remember { mutableStateOf(false) }
    var editingAdminRecord by remember { mutableStateOf<AdminUserRecord?>(null) }
    var inspectingUser by remember { mutableStateOf<UserProfile?>(null) }
    var overridingBooking by remember { mutableStateOf<BookingRequest?>(null) }
    var editingTicket by remember { mutableStateOf<SupportTicket?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    fun refreshStatsForPeriod(period: ReportingPeriod) {
        scope.launch {
            isRefreshingStats = true
            val (startMs, endMs) = period.computeRangeMs()
            onRefreshDashboardWithRange(startMs, endMs).onSuccess { liveStats = it }
            isRefreshingStats = false
        }
    }

    fun loadFinance(period: ReportingPeriod = selectedPeriod) {
        scope.launch {
            isLoadingFinance = true
            financeError = null
            val (startMs, endMs) = period.computeRangeMs()
            onLoadFinancialReport(startMs, endMs)
                .onSuccess { financialReport = it }
                .onFailure { financeError = it.localizedMessage ?: "Failed to load financial report." }
            isLoadingFinance = false
        }
    }

    fun loadAudit(filter: String = auditFilter) {
        scope.launch {
            isLoadingAudit = true
            val actionFilter = when (filter) {
                "ADMIN" -> "ADMIN"
                "CONFIG" -> "CONFIG"
                else -> ""
            }
            val resultFilter = if (filter == "DENIED") "DENIED" else ""
            onLoadAuditLogs(actionFilter, resultFilter).onSuccess { auditEntries = it }
            isLoadingAudit = false
        }
    }

    fun loadConfig() {
        scope.launch {
            isLoadingConfig = true
            onLoadPlatformConfig().onSuccess { platformConfig = it }
            isLoadingConfig = false
        }
    }

    LaunchedEffect(selectedNav, selectedPeriod) {
        when (selectedNav) {
            "overview" -> refreshStatsForPeriod(selectedPeriod)
            "finance" -> loadFinance(selectedPeriod)
            "security" -> loadAudit(auditFilter)
            "config" -> if (platformConfig == null) loadConfig()
        }
    }

    val pendingListingsCount = remember(allItems) { allItems.count { !it.isApprovedByAdmin } }
    val openDisputesCount = remember(allDisputes) { allDisputes.count { it.status != "RESOLVED" } }
    val openTicketsCount = remember(supportTickets) { supportTickets.count { it.status == "OPEN" || it.status == "IN_PROGRESS" } }
    val stores = remember(allItems) { NearbyRentersEngine.buildNearbyRenters(allItems, 0.0, 0.0, null) }

    val navItems = remember(
        pendingKycUsers.size,
        pendingListingsCount,
        openDisputesCount,
        openTicketsCount,
        adminUserRecords.size
    ) {
        listOf(
            AdminNavItem("overview", "Overview", "Dashboard", Icons.Rounded.Dashboard),
            AdminNavItem("users", "Marketplace", "Users & Borrowers", Icons.Rounded.People),
            AdminNavItem("owners", "Marketplace", "Owners & KYC", Icons.Rounded.VerifiedUser, pendingKycUsers.size),
            AdminNavItem("listings", "Marketplace", "Listing Moderation", Icons.Rounded.Inventory2, pendingListingsCount),
            AdminNavItem("moderation", "Marketplace", "AI Moderation Queue", Icons.Rounded.Policy, pendingListingsCount),
            AdminNavItem("stores", "Marketplace", "Stores", Icons.Rounded.Store),
            AdminNavItem("bookings", "Operations", "Bookings", Icons.Rounded.EventNote),
            AdminNavItem("finance", "Operations", "Payments & Refunds", Icons.Rounded.AccountBalanceWallet),
            AdminNavItem("disputes", "Operations", "Disputes", Icons.Rounded.Gavel, openDisputesCount),
            AdminNavItem("support", "Operations", "Support Tickets", Icons.Rounded.SupportAgent, openTicketsCount),
            AdminNavItem("admins", "Governance", "Admin Directory & RBAC", Icons.Rounded.AdminPanelSettings),
            AdminNavItem("automation", "Governance", "Automation & Moderation", Icons.Rounded.AutoMode),
            AdminNavItem("config", "Governance", "Platform Configuration", Icons.Rounded.Tune),
            AdminNavItem("security", "Governance", "Audit Logs & Security", Icons.Rounded.Security)
        )
    }

    // Full-screen drill-downs
    selectedDetailItem?.let { detail ->
        ItemDetailScreen(
            item = detail,
            user = superAdminUser,
            reviews = reviewsForItem(detail.id),
            onDismiss = { selectedDetailItem = null },
            onEditItem = null
        )
        return
    }

    AdminSaasShell(
        consoleTitle = "RentSphere Control",
        roleBadgeText = "SUPER ADMIN",
        roleBadgeTone = StatusTone.PRIMARY,
        adminUser = superAdminUser,
        navItems = navItems,
        selectedNavId = selectedNav,
        onSelectNav = { selectedNav = it },
        searchQuery = searchQuery,
        onSearchQueryChange = { searchQuery = it },
        unreadNotificationsCount = notifications.size,
        onOpenNotifications = { showNotifications = true },
        onOpenSettings = { showSettings = true },
        onRefresh = {
            refreshStatsForPeriod(selectedPeriod)
            if (selectedNav == "finance") loadFinance(selectedPeriod)
            if (selectedNav == "security") loadAudit(auditFilter)
            if (selectedNav == "config") loadConfig()
        },
        onLogout = onLogout
    ) { isDesktop ->
        Column(modifier = Modifier.fillMaxSize()) {
            statusBanner?.let { banner ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(banner, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            when (selectedNav) {
                "automation" -> if (onLoadAutomationConfig != null && onSaveAutomationConfig != null && onLoadAutomationAuditHistory != null) {
                    SuperAdminAutomationPanel(
                        onLoadConfig = onLoadAutomationConfig,
                        onSaveConfig = onSaveAutomationConfig,
                        onLoadAuditHistory = onLoadAutomationAuditHistory
                    )
                }
                "moderation" -> if (onLoadModerationQueue != null && onReviewModerationDecision != null) {
                    AdminModerationQueuePanel(
                        canModerate = true,
                        onLoadQueue = onLoadModerationQueue,
                        onReviewDecision = onReviewModerationDecision
                    )
                }
                "overview" -> SuperAdminOverviewModule(
                    stats = liveStats,
                    selectedPeriod = selectedPeriod,
                    isRefreshing = isRefreshingStats,
                    allUsersCount = allUsers.size,
                    borrowersCount = allUsers.count { it.role == UserRole.TAKER || it.borrowerEnabled },
                    ownersCount = allUsers.count { it.role == UserRole.RENTER || it.renterEnabled },
                    storesCount = stores.size,
                    activeListingsCount = allItems.count { it.isApprovedByAdmin },
                    pendingListingsCount = pendingListingsCount,
                    allBookings = allBookings,
                    pendingKycCount = pendingKycUsers.size,
                    openTicketsCount = openTicketsCount,
                    openDisputesCount = openDisputesCount,
                    recentLogs = adminLogs.take(8),
                    isDesktop = isDesktop,
                    onSelectPeriod = { selectedPeriod = it },
                    onRefresh = { refreshStatsForPeriod(selectedPeriod) },
                    onNavigate = { selectedNav = it }
                )

                "users" -> AdminUsersModule(
                    users = allUsers.filter { !it.isAdminOrSuper },
                    allBookings = allBookings,
                    allItems = allItems,
                    searchQuery = searchQuery,
                    canManageUsers = true,
                    onInspectUser = { inspectingUser = it },
                    onSuspendUser = onSuspendUser,
                    onBanUser = onBanUser,
                    onReactivateUser = onReactivateUser
                )

                "owners" -> AdminOwnersKycModule(
                    owners = allUsers.filter { it.role == UserRole.RENTER || it.renterEnabled },
                    pendingKycUsers = pendingKycUsers,
                    searchQuery = searchQuery,
                    canVerifyKyc = true,
                    onApproveKyc = onApproveKyc,
                    onRejectKyc = onRejectKyc,
                    onRequestReKyc = onRequestReKyc
                )

                "listings" -> AdminListingModerationModule(
                    items = allItems,
                    searchQuery = searchQuery,
                    canModerate = true,
                    canViewBookings = true,
                    canViewDisputes = true,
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
                    onViewRelatedBookings = { item ->
                        searchQuery = item.title
                        selectedNav = "bookings"
                    },
                    onViewRelatedDisputes = { item ->
                        searchQuery = item.title
                        selectedNav = "disputes"
                    },
                    onStatusMessage = { statusBanner = it }
                )

                "stores" -> AdminStoresModule(
                    stores = stores,
                    searchQuery = searchQuery,
                    onInspectItem = { selectedDetailItem = it }
                )

                "bookings" -> AdminBookingsModule(
                    bookings = allBookings,
                    searchQuery = searchQuery,
                    canOverride = true,
                    onOverrideClick = { overridingBooking = it }
                )

                "finance" -> AdminFinanceModule(
                    report = financialReport,
                    selectedPeriod = selectedPeriod,
                    isLoading = isLoadingFinance,
                    errorMessage = financeError,
                    canExport = true,
                    onSelectPeriod = { selectedPeriod = it },
                    onRefresh = { loadFinance(selectedPeriod) },
                    onExportCsv = { rep ->
                        val csv = buildFinancialCsv(rep)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("RentSphere Financial Report CSV", csv))
                        statusBanner = "Verified financial CSV copied to clipboard (${rep.recentPayments.size} payments, ${rep.recentRefunds.size} refunds)."
                    }
                )

                "disputes" -> AdminDisputesModule(
                    disputes = allDisputes,
                    searchQuery = searchQuery,
                    onArbitrateDispute = { arbitratingDispute = it }
                )

                "support" -> AdminSupportModule(
                    tickets = supportTickets,
                    searchQuery = searchQuery,
                    onEditTicket = { editingTicket = it }
                )

                "admins" -> SuperAdminDirectoryModule(
                    currentUid = superAdminUser.uid,
                    admins = adminUserRecords,
                    searchQuery = searchQuery,
                    onInviteClick = { showInviteAdminDialog = true },
                    onEditPermissions = { editingAdminRecord = it },
                    onRevokeSession = { target ->
                        scope.launch {
                            onRevokeAdminSession(target.uid, "Manual session revocation by Super Admin")
                                .onSuccess { statusBanner = "Revoked all active sessions for ${target.email}." }
                                .onFailure { statusBanner = it.localizedMessage ?: "Failed to revoke session." }
                        }
                    },
                    onSuspendToggle = { target, suspend ->
                        onSuspendAdmin(target, suspend, if (suspend) "Suspended via Super Admin Directory" else "Reactivated via Super Admin Directory")
                    },
                    onDemote = { target -> onDemoteAdmin(target, "Demoted via Super Admin Directory") },
                    onDelete = { target -> onDeleteAdmin(target, "Deleted via Super Admin Directory") }
                )

                "config" -> SuperAdminConfigModule(
                    config = platformConfig,
                    isLoading = isLoadingConfig,
                    feedback = configFeedback,
                    onReload = { loadConfig() },
                    onSave = { updatedCfg, reason ->
                        scope.launch {
                            onSavePlatformConfig(updatedCfg, reason)
                                .onSuccess {
                                    platformConfig = it
                                    configFeedback = "Platform configuration saved & logged in immutable audit trail."
                                }
                                .onFailure {
                                    configFeedback = it.localizedMessage ?: "Failed to save configuration."
                                }
                        }
                    }
                )

                "security" -> AdminAuditSecurityModule(
                    entries = auditEntries,
                    fallbackLogs = adminLogs,
                    selectedFilter = auditFilter,
                    isLoading = isLoadingAudit,
                    searchQuery = searchQuery,
                    onSelectFilter = {
                        auditFilter = it
                        loadAudit(it)
                    },
                    onRefresh = { loadAudit(auditFilter) },
                    onRunSecurityHardeningMigration = onRunSecurityHardeningMigration
                )
            }
        }
    }

    // Invite Admin Modal (Super Admin Only)
    if (showInviteAdminDialog) {
        InviteAdminDialog(
            onDismiss = { showInviteAdminDialog = false },
            onSubmit = { email, fullName, role, perms, area ->
                scope.launch {
                    onInviteAdmin(email, fullName, role, perms, area)
                        .onSuccess { res ->
                            val hasLink = res["recoveryLinkGenerated"] == true
                            statusBanner = if (hasLink) {
                                "Invited $fullName ($email) as $role. Password setup link generated securely."
                            } else {
                                "Invited $fullName ($email) as $role. Admin can sign in via Password Reset."
                            }
                            showInviteAdminDialog = false
                        }
                        .onFailure { statusBanner = it.localizedMessage ?: "Failed to invite administrator." }
                }
            }
        )
    }

    // Edit Admin RBAC Permissions Modal (Super Admin Only)
    editingAdminRecord?.let { target ->
        EditAdminPermissionsDialog(
            admin = target,
            onDismiss = { editingAdminRecord = null },
            onSave = { role, perms, area, reason, revokeSession ->
                scope.launch {
                    onUpdateAdminPermissions(target.uid, role, perms, area, reason, revokeSession)
                        .onSuccess {
                            statusBanner = "Updated RBAC permissions for ${target.email} ($role, ${perms.size} permissions)."
                            editingAdminRecord = null
                        }
                        .onFailure { statusBanner = it.localizedMessage ?: "Failed to update permissions." }
                }
            }
        )
    }

    // User Detail & History Modal
    inspectingUser?.let { u ->
        UserDetailHistoryDialog(
            user = u,
            bookings = allBookings.filter { it.takerId == u.uid || it.ownerId == u.uid },
            listings = allItems.filter { it.ownerId == u.uid },
            onDismiss = { inspectingUser = null }
        )
    }

    // Booking Override Modal (Super Admin Only)
    overridingBooking?.let { b ->
        BookingOverrideDialog(
            booking = b,
            onDismiss = { overridingBooking = null },
            onConfirm = { newStatus, reason ->
                onOverrideBookingStatus(b, newStatus, reason)
                overridingBooking = null
            }
        )
    }

    // Support Ticket Governance Modal (with Internal Notes & Assignment)
    editingTicket?.let { t ->
        SupportTicketActionDialog(
            ticket = t,
            currentAdminUid = superAdminUser.uid,
            availableAdmins = adminUserRecords.filter { !it.isSuspended },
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

    // Structured role-verified notification deep navigation for Super Admin Console
    LaunchedEffect(pendingNotificationCommand?.nonce) {
        val cmd = pendingNotificationCommand ?: return@LaunchedEffect
        when (val dest = cmd.destination) {
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminKycReview -> {
                showNotifications = false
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
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminListingModeration -> {
                showNotifications = false
                selectedNav = "listings"
                val resolvedItem = dest.item ?: allItems.find { it.id == dest.itemId }
                if (resolvedItem != null) {
                    searchQuery = resolvedItem.title
                    selectedDetailItem = resolvedItem
                } else if (dest.itemId.isNotBlank()) {
                    searchQuery = dest.itemId
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminBooking -> {
                showNotifications = false
                selectedNav = "bookings"
                if (dest.bookingId.isNotBlank()) {
                    searchQuery = dest.bookingId
                    statusBanner = "Focused booking #${dest.bookingId.take(10)}"
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenAdminDispute -> {
                showNotifications = false
                selectedNav = "disputes"
                val match = allDisputes.find { it.id == dest.entityId || it.bookingId == dest.entityId }
                if (match != null) {
                    arbitratingDispute = match
                } else if (dest.entityId.isNotBlank()) {
                    searchQuery = dest.entityId
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenSupportTicket -> {
                showNotifications = false
                selectedNav = "support"
                val match = dest.ticket ?: supportTickets.find { it.id == dest.ticketId }
                if (match != null) {
                    editingTicket = match
                } else if (dest.ticketId.isNotBlank()) {
                    searchQuery = dest.ticketId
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
            currentUser = superAdminUser,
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
            user = superAdminUser,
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

    arbitratingDispute?.let { dsp ->
        AdminDisputeArbitrationDialog(
            dispute = dsp,
            onResolve = onResolveDisputeRecord,
            onDismiss = { arbitratingDispute = null }
        )
    }
}

private fun buildFinancialCsv(rep: AdminFinancialReport): String {
    val sb = StringBuilder()
    sb.appendLine("Metric,Amount_INR")
    sb.appendLine("Gross Booking Volume,${rep.grossBookingVolumePaise / 100.0}")
    sb.appendLine("Platform Revenue (Verified Ledger),${rep.platformRevenuePaise / 100.0}")
    sb.appendLine("Online Captured,${rep.totalCapturedPaise / 100.0}")
    sb.appendLine("Refunds Processed,${rep.totalRefundedPaise / 100.0}")
    sb.appendLine("Pending Transactions,${rep.pendingTransactionsPaise / 100.0}")
    sb.appendLine("Owner Payouts Settled,${rep.settledPayoutsPaise / 100.0}")
    sb.appendLine("Owner Payouts Pending,${rep.pendingPayoutsPaise / 100.0}")
    sb.appendLine("COD Collected,${rep.codCollectedPaise / 100.0}")
    sb.appendLine()
    sb.appendLine("Recent Payments: id,bookingId,amountInr,status,method,reference")
    rep.recentPayments.forEach { p ->
        sb.appendLine("${p.id},${p.bookingId},${p.amountPaise / 100.0},${p.status},${p.paymentMethod},${p.providerReference}")
    }
    return sb.toString()
}

@Composable
private fun SuperAdminOverviewModule(
    stats: AdminDashboardStats,
    selectedPeriod: ReportingPeriod,
    isRefreshing: Boolean,
    allUsersCount: Int,
    borrowersCount: Int,
    ownersCount: Int,
    storesCount: Int,
    activeListingsCount: Int,
    pendingListingsCount: Int,
    allBookings: List<BookingRequest>,
    pendingKycCount: Int,
    openTicketsCount: Int,
    openDisputesCount: Int,
    recentLogs: List<AdminActivityLog>,
    isDesktop: Boolean,
    onSelectPeriod: (ReportingPeriod) -> Unit,
    onRefresh: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val breakdown = remember(stats.bookingStatusBreakdown, allBookings) {
        if (stats.bookingStatusBreakdown.isNotEmpty()) stats.bookingStatusBreakdown
        else allBookings.groupingBy { it.status.name }.eachCount()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SaasReportingPeriodBar(
                selectedPeriod = selectedPeriod,
                onSelectPeriod = onSelectPeriod,
                isLoading = isRefreshing,
                onRefresh = onRefresh
            )
        }

        // Row 1: Platform Growth KPIs
        item {
            if (isDesktop) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SaasKpiCard("Borrowers", "${maxOf(stats.totalCustomers, borrowersCount)}", "$allUsersCount total users", Icons.Rounded.People, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { onNavigate("users") }
                    SaasKpiCard("Owners", "${maxOf(stats.totalVendors, ownersCount)}", "$pendingKycCount KYC pending", Icons.Rounded.Storefront, MaterialTheme.colorScheme.secondary, Modifier.weight(1f)) { onNavigate("owners") }
                    SaasKpiCard("Stores", "${maxOf(stats.totalStores, storesCount)}", "Verified storefronts", Icons.Rounded.Store, SuccessGreen, Modifier.weight(1f)) { onNavigate("stores") }
                    SaasKpiCard("Active Listings", "${maxOf(stats.activeListings, activeListingsCount)}", "$pendingListingsCount pending review", Icons.Rounded.Inventory2, WarningAmber, Modifier.weight(1f)) { onNavigate("listings") }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SaasKpiCard("Borrowers", "${maxOf(stats.totalCustomers, borrowersCount)}", "$allUsersCount users", Icons.Rounded.People, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { onNavigate("users") }
                        SaasKpiCard("Owners", "${maxOf(stats.totalVendors, ownersCount)}", "$pendingKycCount KYC", Icons.Rounded.Storefront, MaterialTheme.colorScheme.secondary, Modifier.weight(1f)) { onNavigate("owners") }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SaasKpiCard("Stores", "${maxOf(stats.totalStores, storesCount)}", "Active stores", Icons.Rounded.Store, SuccessGreen, Modifier.weight(1f)) { onNavigate("stores") }
                        SaasKpiCard("Active Listings", "${maxOf(stats.activeListings, activeListingsCount)}", "$pendingListingsCount pending", Icons.Rounded.Inventory2, WarningAmber, Modifier.weight(1f)) { onNavigate("listings") }
                    }
                }
            }
        }

        // Row 2: Bookings, Financial Summaries, Support & Security
        item {
            if (isDesktop) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SaasKpiCard("Total Bookings", "${maxOf(stats.totalBookings, allBookings.size)}", "${stats.activeBookings} active", Icons.Rounded.EventNote, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { onNavigate("bookings") }
                    SaasKpiCard("Verified Volume", formatAdminInrFromPaise(stats.grossBookingVolumePaise), "Platform rev: ${formatAdminInrFromPaise(stats.platformRevenuePaise)}", Icons.Rounded.AccountBalanceWallet, SuccessGreen, Modifier.weight(1f)) { onNavigate("finance") }
                    SaasKpiCard("Support & Disputes", "${openTicketsCount + openDisputesCount}", "$openTicketsCount tickets • $openDisputesCount disputes", Icons.Rounded.SupportAgent, WarningAmber, Modifier.weight(1f)) { onNavigate("support") }
                    SaasKpiCard("Security Alerts", "${stats.securityAlertsCount}", "Denied/revoked events", Icons.Rounded.Security, ErrorRed, Modifier.weight(1f)) { onNavigate("security") }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SaasKpiCard("Total Bookings", "${maxOf(stats.totalBookings, allBookings.size)}", "${stats.activeBookings} active", Icons.Rounded.EventNote, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { onNavigate("bookings") }
                        SaasKpiCard("Verified Volume", formatAdminInrFromPaise(stats.grossBookingVolumePaise), "Rev ${formatAdminInrFromPaise(stats.platformRevenuePaise)}", Icons.Rounded.AccountBalanceWallet, SuccessGreen, Modifier.weight(1f)) { onNavigate("finance") }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SaasKpiCard("Support / Disputes", "${openTicketsCount + openDisputesCount}", "$openTicketsCount tkt • $openDisputesCount dsp", Icons.Rounded.SupportAgent, WarningAmber, Modifier.weight(1f)) { onNavigate("support") }
                        SaasKpiCard("Security Alerts", "${stats.securityAlertsCount}", "Audit alerts", Icons.Rounded.Security, ErrorRed, Modifier.weight(1f)) { onNavigate("security") }
                    }
                }
            }
        }

        // Booking Status Breakdown
        item {
            SaasBookingBreakdownCard(breakdown = breakdown)
        }

        // Recent Administrative Activity
        item {
            RentSphereSectionHeader(
                title = "Recent Administrative Activity",
                subtitle = "Immutable backend-recorded actions",
                actionLabel = "View Audit Log",
                onActionClick = { onNavigate("security") }
            )
        }
        if (recentLogs.isEmpty()) {
            item {
                RentSphereEmptyState(
                    icon = Icons.Rounded.History,
                    title = "No recent audit events",
                    description = "All privileged operations are automatically logged with server timestamps."
                )
            }
        } else {
            items(recentLogs, key = { it.id }) { log ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(log.action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text(log.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${log.adminName} • ${log.formattedTimestamp}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminUsersModule(
    users: List<UserProfile>,
    allBookings: List<BookingRequest>,
    allItems: List<RentalItem>,
    searchQuery: String,
    canManageUsers: Boolean,
    onInspectUser: (UserProfile) -> Unit,
    onSuspendUser: (UserProfile, String) -> Unit,
    onBanUser: (UserProfile, String) -> Unit,
    onReactivateUser: (UserProfile, String) -> Unit
) {
    var roleFilter by remember { mutableStateOf("ALL") }
    var actionTarget by remember { mutableStateOf<Pair<UserProfile, String>?>(null) }
    var actionReason by remember { mutableStateOf("") }

    val filtered = remember(users, roleFilter, searchQuery) {
        val q = searchQuery.trim()
        users.filter { u ->
            val roleOk = when (roleFilter) {
                "BORROWERS" -> u.role == UserRole.TAKER || u.borrowerEnabled
                "OWNERS" -> u.role == UserRole.RENTER || u.renterEnabled
                "RESTRICTED" -> u.isBanned || u.isAccountSuspended
                else -> true
            }
            val searchOk = q.isBlank() ||
                u.fullName.contains(q, true) ||
                u.effectiveEmail.contains(q, true) ||
                u.city.contains(q, true) ||
                u.uid.contains(q, true)
            roleOk && searchOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL" to "All (${users.size})", "BORROWERS" to "Borrowers", "OWNERS" to "Owners", "RESTRICTED" to "Suspended/Banned").forEach { (key, label) ->
                    item(key = key) {
                        FilterChip(selected = roleFilter == key, onClick = { roleFilter = key }, label = { Text(label) })
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                RentSphereEmptyState(
                    icon = Icons.Rounded.PeopleOutline,
                    title = "No matching users",
                    description = "Adjust your search or role filter."
                )
            }
        } else {
            items(filtered, key = { it.uid }) { user ->
                val bookingCount = allBookings.count { it.takerId == user.uid || it.ownerId == user.uid }
                val listingCount = allItems.count { it.ownerId == user.uid }
                Card(
                    onClick = { onInspectUser(user) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(user.fullName.ifBlank { "Unnamed User" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${user.effectiveEmail.ifBlank { user.effectivePhone }} • ${user.city}, ${user.state}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RentSphereStatusPill(
                                text = when {
                                    user.isBanned -> "BANNED"
                                    user.isAccountSuspended -> "SUSPENDED"
                                    else -> "ACTIVE"
                                },
                                tone = when {
                                    user.isBanned || user.isAccountSuspended -> StatusTone.ERROR
                                    else -> StatusTone.SUCCESS
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RentSphereStatusPill(text = user.role.name, tone = StatusTone.PRIMARY)
                            RentSphereStatusPill(text = "KYC: ${user.kycStatus}", tone = if (user.isActuallyVerified) StatusTone.SUCCESS else StatusTone.WARNING)
                            RentSphereStatusPill(text = "$bookingCount bookings • $listingCount listings", tone = StatusTone.NEUTRAL)
                        }
                        if (canManageUsers) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onInspectUser(user) }) { Text("History") }
                                if (user.isBanned || user.isAccountSuspended) {
                                    Button(onClick = { actionTarget = user to "REACTIVATE" }) { Text("Reinstate") }
                                } else {
                                    OutlinedButton(onClick = { actionTarget = user to "SUSPEND" }) { Text("Suspend") }
                                    OutlinedButton(
                                        onClick = { actionTarget = user to "BAN" },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
                                    ) { Text("Ban") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    actionTarget?.let { (u, act) ->
        AlertDialog(
            onDismissRequest = { actionTarget = null; actionReason = "" },
            title = { Text("Confirm ${act.lowercase().replaceFirstChar { it.uppercase() }}: ${u.fullName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This sensitive action is enforced on the backend and recorded in the immutable audit log.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = actionReason,
                        onValueChange = { actionReason = it },
                        label = { Text("Audit Reason *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val r = actionReason.trim()
                        when (act) {
                            "SUSPEND" -> onSuspendUser(u, r)
                            "BAN" -> onBanUser(u, r)
                            "REACTIVATE" -> onReactivateUser(u, r)
                        }
                        actionTarget = null
                        actionReason = ""
                    },
                    enabled = actionReason.trim().length >= 3
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { actionTarget = null; actionReason = "" }) { Text("Cancel") }
            }
        )
    }
}

@Composable
internal fun AdminOwnersKycModule(
    owners: List<UserProfile>,
    pendingKycUsers: List<UserProfile>,
    searchQuery: String,
    canVerifyKyc: Boolean,
    onApproveKyc: (UserProfile) -> Unit,
    onRejectKyc: (UserProfile, String) -> Unit,
    onRequestReKyc: (UserProfile, String) -> Unit
) {
    var rejectTarget by remember { mutableStateOf<Pair<UserProfile, Boolean>?>(null) } // Boolean: isReKyc
    var reasonInput by remember { mutableStateOf("") }

    val q = searchQuery.trim()
    val filteredPending = remember(pendingKycUsers, q) {
        if (q.isBlank()) pendingKycUsers
        else pendingKycUsers.filter { it.fullName.contains(q, true) || it.effectiveEmail.contains(q, true) }
    }
    val filteredOwners = remember(owners, q) {
        if (q.isBlank()) owners
        else owners.filter { it.fullName.contains(q, true) || it.effectiveEmail.contains(q, true) || it.city.contains(q, true) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            RentSphereSectionHeader(
                title = "Pending KYC Verification Queue",
                countBadge = filteredPending.size,
                subtitle = "Server-enforced identity approval before publishing listings or payouts"
            )
        }
        if (filteredPending.isEmpty()) {
            item {
                RentSphereEmptyState(
                    icon = Icons.Rounded.VerifiedUser,
                    title = "KYC Queue Clear",
                    description = "No pending identity verification requests right now."
                )
            }
        } else {
            items(filteredPending, key = { "kyc_${it.uid}" }) { u ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(u.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${u.effectiveEmail} • Doc: ${u.kycDocumentType.ifBlank { "ID" }} (${u.kycDocumentNumber.takeLast(4).padStart(8, '*')})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RentSphereStatusPill(text = "PENDING", tone = StatusTone.WARNING)
                        }
                        if (canVerifyKyc) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onApproveKyc(u) }) { Text("Approve KYC") }
                                OutlinedButton(
                                    onClick = { rejectTarget = u to false },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
                                ) { Text("Reject") }
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            RentSphereSectionHeader(title = "Verified & Registered Owners", countBadge = filteredOwners.size)
        }
        items(filteredOwners, key = { "own_${it.uid}" }) { owner ->
            Card(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(owner.fullName.ifBlank { owner.effectiveEmail }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("${owner.city}, ${owner.state} • Payout: ${owner.payoutOnboardingStatus.ifBlank { "NOT_SUBMITTED" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    RentSphereStatusPill(
                        text = if (owner.isActuallyVerified) "VERIFIED" else owner.kycStatus,
                        tone = if (owner.isActuallyVerified) StatusTone.SUCCESS else StatusTone.WARNING
                    )
                    if (canVerifyKyc && owner.isActuallyVerified) {
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = { rejectTarget = owner to true }) { Text("Re-KYC") }
                    }
                }
            }
        }
    }

    rejectTarget?.let { (u, isReKyc) ->
        AlertDialog(
            onDismissRequest = { rejectTarget = null; reasonInput = "" },
            title = { Text(if (isReKyc) "Trigger Re-KYC for ${u.fullName}" else "Reject KYC for ${u.fullName}") },
            text = {
                OutlinedTextField(
                    value = reasonInput,
                    onValueChange = { reasonInput = it },
                    label = { Text("Reason *") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isReKyc) onRequestReKyc(u, reasonInput.trim())
                        else onRejectKyc(u, reasonInput.trim())
                        rejectTarget = null
                        reasonInput = ""
                    },
                    enabled = reasonInput.trim().length >= 3
                ) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null; reasonInput = "" }) { Text("Cancel") } }
        )
    }
}

private enum class AdminListingLifecycleAction(
    val title: String,
    val buttonLabel: String,
    val description: String,
    val isDestructive: Boolean
) {
    SUSPEND(
        title = "Suspend Listing",
        buttonLabel = "Confirm Suspend",
        description = "Immediately stops new bookings and hides this listing from public discovery while preserving all existing bookings, payments, deposits, and disputes.",
        isDestructive = false
    ),
    ARCHIVE(
        title = "Archive Listing",
        buttonLabel = "Confirm Archive",
        description = "Removes this listing from the public marketplace and blocks new bookings while preserving listing details, historical booking references, financial records, and audit logs.",
        isDestructive = false
    ),
    REACTIVATE(
        title = "Reactivate Listing",
        buttonLabel = "Confirm Reactivate",
        description = "Restores this listing to Approved status in the public marketplace after verifying owner KYC and inventory stock on the backend.",
        isDestructive = false
    ),
    PERMANENT_DELETE(
        title = "Permanent Delete",
        buttonLabel = "Delete Permanently",
        description = "Permanently deletes this listing only if backend validation confirms zero active/pending bookings, zero open disputes, zero outstanding payments/deposits/settlements, and zero retention records.",
        isDestructive = true
    )
}

@Composable
internal fun AdminListingModerationModule(
    items: List<RentalItem>,
    searchQuery: String,
    canModerate: Boolean,
    canViewBookings: Boolean = true,
    canViewDisputes: Boolean = true,
    onInspectItem: (RentalItem) -> Unit,
    onApproveItem: (RentalItem) -> Unit,
    onRejectItem: (RentalItem) -> Unit,
    onSuspendItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onReactivateItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onArchiveItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onPermanentDeleteItem: (suspend (RentalItem, reason: String) -> Result<Unit>)? = null,
    onLoadListingLifecycleSummary: (suspend (itemId: String) -> Result<ListingLifecycleSummary>)? = null,
    onViewRelatedBookings: ((RentalItem) -> Unit)? = null,
    onViewRelatedDisputes: ((RentalItem) -> Unit)? = null,
    onStatusMessage: ((String) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val listContext = LocalContext.current
    var statusFilter by remember { mutableStateOf("ALL") }
    var activeDialog by remember { mutableStateOf<Pair<RentalItem, AdminListingLifecycleAction>?>(null) }
    var reasonInput by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var isLoadingSummary by remember { mutableStateOf(false) }
    var lifecycleSummary by remember { mutableStateOf<ListingLifecycleSummary?>(null) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var inlineFeedback by remember { mutableStateOf<String?>(null) }

    val pendingCount = remember(items) {
        items.count { it.effectiveModerationStatus == "PENDING_REVIEW" || it.effectiveModerationStatus == "CHANGES_REQUESTED" }
    }
    val approvedCount = remember(items) {
        items.count { it.isApprovedByAdmin && it.effectiveModerationStatus == "APPROVED" }
    }
    val suspendedCount = remember(items) { items.count { it.isSuspendedListing } }
    val archivedCount = remember(items) { items.count { it.isArchivedListing } }
    val rejectedCount = remember(items) { items.count { it.effectiveModerationStatus == "REJECTED" } }

    val filtered = remember(items, statusFilter, searchQuery) {
        val q = searchQuery.trim()
        items.filter { item ->
            val stOk = when (statusFilter) {
                "PENDING" -> item.effectiveModerationStatus == "PENDING_REVIEW" || item.effectiveModerationStatus == "CHANGES_REQUESTED"
                "APPROVED" -> item.isApprovedByAdmin && item.effectiveModerationStatus == "APPROVED"
                "SUSPENDED" -> item.isSuspendedListing
                "ARCHIVED" -> item.isArchivedListing
                "REJECTED" -> item.effectiveModerationStatus == "REJECTED"
                else -> true
            }
            val searchOk = q.isBlank() ||
                item.title.contains(q, true) ||
                item.category.contains(q, true) ||
                item.ownerName.contains(q, true) ||
                item.city.contains(q, true)
            stOk && searchOk
        }
    }

    LaunchedEffect(activeDialog) {
        val target = activeDialog ?: return@LaunchedEffect
        val (item, action) = target
        lifecycleSummary = null
        dialogError = null
        if (action == AdminListingLifecycleAction.PERMANENT_DELETE && onLoadListingLifecycleSummary != null) {
            isLoadingSummary = true
            onLoadListingLifecycleSummary(item.id)
                .onSuccess { lifecycleSummary = it }
                .onFailure { dialogError = it.localizedMessage }
            isLoadingSummary = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_listing_moderation_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "listing_filters", contentType = "filter_bar") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "f_all", contentType = "chip") {
                    FilterChip(
                        selected = statusFilter == "ALL",
                        onClick = { statusFilter = "ALL" },
                        label = { Text("All (${items.size})") }
                    )
                }
                item(key = "f_pending", contentType = "chip") {
                    FilterChip(
                        selected = statusFilter == "PENDING",
                        onClick = { statusFilter = "PENDING" },
                        label = { Text("Pending Review ($pendingCount)") }
                    )
                }
                item(key = "f_approved", contentType = "chip") {
                    FilterChip(
                        selected = statusFilter == "APPROVED",
                        onClick = { statusFilter = "APPROVED" },
                        label = { Text("Approved ($approvedCount)") }
                    )
                }
                item(key = "f_suspended", contentType = "chip") {
                    FilterChip(
                        selected = statusFilter == "SUSPENDED",
                        onClick = { statusFilter = "SUSPENDED" },
                        label = { Text("Suspended ($suspendedCount)") }
                    )
                }
                item(key = "f_archived", contentType = "chip") {
                    FilterChip(
                        selected = statusFilter == "ARCHIVED",
                        onClick = { statusFilter = "ARCHIVED" },
                        label = { Text("Archived ($archivedCount)") }
                    )
                }
                item(key = "f_rejected", contentType = "chip") {
                    FilterChip(
                        selected = statusFilter == "REJECTED",
                        onClick = { statusFilter = "REJECTED" },
                        label = { Text("Rejected ($rejectedCount)") }
                    )
                }
            }
        }

        if (!inlineFeedback.isNullOrBlank()) {
            item(key = "listing_feedback", contentType = "feedback") {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(inlineFeedback.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { inlineFeedback = null }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "listing_empty", contentType = "empty") {
                RentSphereEmptyState(
                    icon = Icons.Rounded.Inventory2,
                    title = "No listings in this queue",
                    description = "No listings match the selected lifecycle status or search filter."
                )
            }
        } else {
            items(filtered, key = { it.id }, contentType = { "admin_listing_card" }) { item ->
                val badgeTone = when (item.effectiveModerationStatus) {
                    "APPROVED" -> if (item.isApprovedByAdmin) StatusTone.SUCCESS else StatusTone.WARNING
                    "SUSPENDED" -> StatusTone.WARNING
                    "ARCHIVED" -> StatusTone.NEUTRAL
                    "REJECTED" -> StatusTone.ERROR
                    else -> StatusTone.WARNING
                }
                Card(
                    onClick = { onInspectItem(item) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_listing_card_${item.id}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val img = item.bestGridThumbnailUrl()
                            if (img.isNotBlank()) {
                                val thumbReq = remember(img) {
                                    RentSphereImageRequests.squareThumbnail(listContext, img, 160)
                                }
                                AsyncImage(
                                    model = thumbReq,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.background)
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${item.category} • Owner: ${item.ownerName} • ${item.city}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("₹${item.dailyRateInr}/day • Deposit ₹${item.securityDepositInr} • Stock ${item.usableStock}/${item.totalStock}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                            RentSphereStatusPill(
                                text = item.lifecycleBadgeLabel,
                                tone = badgeTone
                            )
                        }

                        if (item.moderationReason.isNotBlank() && (item.isSuspendedListing || item.isArchivedListing || item.effectiveModerationStatus == "REJECTED")) {
                            Text(
                                text = "Reason: ${item.moderationReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (canModerate) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!item.isApprovedByAdmin && !item.isSuspendedListing && !item.isArchivedListing) {
                                    item(key = "act_approve", contentType = "btn") {
                                        Button(
                                            onClick = { onApproveItem(item) },
                                            shape = RoundedCornerShape(10.dp)
                                        ) { Text("Approve") }
                                    }
                                    item(key = "act_reject", contentType = "btn") {
                                        OutlinedButton(
                                            onClick = { onRejectItem(item) },
                                            shape = RoundedCornerShape(10.dp)
                                        ) { Text("Reject") }
                                    }
                                }
                                if (item.isSuspendedListing || item.isArchivedListing) {
                                    item(key = "act_reactivate", contentType = "btn") {
                                        Button(
                                            onClick = {
                                                reasonInput = "Listing verified safe for marketplace reactivation."
                                                activeDialog = item to AdminListingLifecycleAction.REACTIVATE
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("listing_reactivate_${item.id}")
                                        ) { Text("Reactivate") }
                                    }
                                }
                                if (!item.isSuspendedListing && !item.isArchivedListing) {
                                    item(key = "act_suspend", contentType = "btn") {
                                        OutlinedButton(
                                            onClick = {
                                                reasonInput = ""
                                                activeDialog = item to AdminListingLifecycleAction.SUSPEND
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("listing_suspend_${item.id}")
                                        ) { Text("Suspend") }
                                    }
                                }
                                if (!item.isArchivedListing) {
                                    item(key = "act_archive", contentType = "btn") {
                                        OutlinedButton(
                                            onClick = {
                                                reasonInput = ""
                                                activeDialog = item to AdminListingLifecycleAction.ARCHIVE
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("listing_archive_${item.id}")
                                        ) { Text("Archive") }
                                    }
                                }
                                item(key = "act_delete", contentType = "btn") {
                                    OutlinedButton(
                                        onClick = {
                                            reasonInput = ""
                                            activeDialog = item to AdminListingLifecycleAction.PERMANENT_DELETE
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("listing_delete_${item.id}")
                                    ) { Text("Permanent Delete") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeDialog?.let { (item, action) ->
        val summary = lifecycleSummary
        val isBlockedDelete = action == AdminListingLifecycleAction.PERMANENT_DELETE &&
            summary != null && !summary.canPermanentlyDelete

        Dialog(
            onDismissRequest = { if (!isProcessing) activeDialog = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = action.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (action.isDestructive) ErrorRed else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Listing: ${item.title} (${item.lifecycleBadgeLabel})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = action.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (action == AdminListingLifecycleAction.PERMANENT_DELETE && isLoadingSummary) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Validating bookings, disputes, payments, and settlements on backend...", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (isBlockedDelete && summary != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("listing_deletion_blockers_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Permanent deletion is blocked by protected records",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text("• Active bookings: ${summary.activeBookingsCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                Text("• Pending requests: ${summary.pendingRequestsCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                Text("• Open disputes: ${summary.openDisputesCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                Text("• Outstanding settlements: ${summary.outstandingSettlementsCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                if (summary.outstandingPaymentsCount > 0 || summary.outstandingDepositsCount > 0) {
                                    Text(
                                        "• Pending payments / held deposits: ${summary.outstandingPaymentsCount + summary.outstandingDepositsCount}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                if (summary.completedBookingsCount > 0 || summary.legalRetentionRecordsCount > 0) {
                                    Text(
                                        "• Completed / financial retention records: ${maxOf(summary.completedBookingsCount, summary.legalRetentionRecordsCount)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                if (summary.summaryReason.isNotBlank()) {
                                    Text(
                                        text = summary.summaryReason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    if (canViewBookings && onViewRelatedBookings != null && (summary.activeBookingsCount + summary.pendingRequestsCount + summary.completedBookingsCount > 0)) {
                                        OutlinedButton(
                                            onClick = {
                                                activeDialog = null
                                                onViewRelatedBookings(item)
                                            },
                                            modifier = Modifier.testTag("listing_blocker_view_bookings")
                                        ) { Text("View Bookings") }
                                    }
                                    if (canViewDisputes && onViewRelatedDisputes != null && summary.openDisputesCount > 0) {
                                        OutlinedButton(
                                            onClick = {
                                                activeDialog = null
                                                onViewRelatedDisputes(item)
                                            },
                                            modifier = Modifier.testTag("listing_blocker_view_disputes")
                                        ) { Text("View Disputes") }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!item.isSuspendedListing) {
                                        Button(
                                            onClick = {
                                                reasonInput = ""
                                                activeDialog = item to AdminListingLifecycleAction.SUSPEND
                                            },
                                            modifier = Modifier.testTag("listing_blocker_suspend_instead")
                                        ) { Text("Suspend Instead") }
                                    }
                                    if (!item.isArchivedListing) {
                                        OutlinedButton(
                                            onClick = {
                                                reasonInput = ""
                                                activeDialog = item to AdminListingLifecycleAction.ARCHIVE
                                            },
                                            modifier = Modifier.testTag("listing_blocker_archive_instead")
                                        ) { Text("Archive Instead") }
                                    }
                                }
                            }
                        }
                    }

                    if (!dialogError.isNullOrBlank() && !isBlockedDelete) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = dialogError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (!isBlockedDelete) {
                        OutlinedTextField(
                            value = reasonInput,
                            onValueChange = { reasonInput = it },
                            label = { Text("Audit reason (minimum 5 characters)") },
                            singleLine = false,
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("listing_lifecycle_reason_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            enabled = !isProcessing,
                            onClick = { activeDialog = null }
                        ) { Text("Close") }

                        if (!isBlockedDelete) {
                            Spacer(Modifier.width(8.dp))
                            Button(
                                enabled = !isProcessing && !isLoadingSummary && reasonInput.trim().length >= 5,
                                colors = if (action.isDestructive) {
                                    ButtonDefaults.buttonColors(containerColor = ErrorRed)
                                } else {
                                    ButtonDefaults.buttonColors()
                                },
                                modifier = Modifier.testTag("listing_lifecycle_confirm_btn"),
                                onClick = {
                                    scope.launch {
                                        isProcessing = true
                                        dialogError = null
                                        val cleanReason = reasonInput.trim()
                                        val result: Result<Unit> = when (action) {
                                            AdminListingLifecycleAction.SUSPEND ->
                                                onSuspendItem?.invoke(item, cleanReason)
                                                    ?: Result.failure(IllegalStateException("Suspend handler unavailable."))
                                            AdminListingLifecycleAction.ARCHIVE ->
                                                onArchiveItem?.invoke(item, cleanReason)
                                                    ?: Result.failure(IllegalStateException("Archive handler unavailable."))
                                            AdminListingLifecycleAction.REACTIVATE ->
                                                onReactivateItem?.invoke(item, cleanReason)
                                                    ?: Result.failure(IllegalStateException("Reactivate handler unavailable."))
                                            AdminListingLifecycleAction.PERMANENT_DELETE ->
                                                onPermanentDeleteItem?.invoke(item, cleanReason)
                                                    ?: Result.failure(IllegalStateException("Delete handler unavailable."))
                                        }
                                        result.onSuccess {
                                            val msg = when (action) {
                                                AdminListingLifecycleAction.SUSPEND -> "Suspended \"${item.title}\". New bookings blocked; existing records preserved."
                                                AdminListingLifecycleAction.ARCHIVE -> "Archived \"${item.title}\". Removed from marketplace; historical records retained."
                                                AdminListingLifecycleAction.REACTIVATE -> "Reactivated \"${item.title}\" for public discovery."
                                                AdminListingLifecycleAction.PERMANENT_DELETE -> "Permanently deleted \"${item.title}\"."
                                            }
                                            inlineFeedback = msg
                                            onStatusMessage?.invoke(msg)
                                            activeDialog = null
                                        }.onFailure { err ->
                                            if (err is ListingDeletionBlockedException) {
                                                lifecycleSummary = err.summary
                                            }
                                            dialogError = err.localizedMessage ?: "Lifecycle action failed."
                                        }
                                        isProcessing = false
                                    }
                                }
                            ) {
                                Text(if (isProcessing) "Working..." else action.buttonLabel)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminStoresModule(
    stores: List<com.rentsphere.app.ui.taker.NearbyRenterProfile>,
    searchQuery: String,
    onInspectItem: (RentalItem) -> Unit
) {
    val filtered = remember(stores, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) stores
        else stores.filter { it.ownerName.contains(q, true) || it.city.contains(q, true) || it.pinCode.contains(q, true) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            RentSphereSectionHeader(title = "Verified Marketplace Storefronts", countBadge = filtered.size)
        }
        if (filtered.isEmpty()) {
            item {
                RentSphereEmptyState(icon = Icons.Rounded.Store, title = "No stores found", description = "Stores appear automatically as owners publish listings.")
            }
        } else {
            items(filtered, key = { it.ownerId }) { store ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(store.ownerName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${store.city}, ${store.state} ${store.pinCode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RentSphereStatusPill(text = "★ ${"%.1f".format(Locale.US, store.averageRating)}", tone = StatusTone.WARNING)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RentSphereStatusPill(text = "${store.itemCount} listings • From ₹${store.lowestDailyRateInr}/d", tone = StatusTone.PRIMARY)
                            if (store.supportsDelivery) RentSphereStatusPill(text = "Delivery", tone = StatusTone.SECONDARY)
                            if (store.supportsPickup) RentSphereStatusPill(text = "Pickup", tone = StatusTone.NEUTRAL)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(store.items, key = { "st_${it.id}" }) { itm ->
                                AssistChip(onClick = { onInspectItem(itm) }, label = { Text("${itm.title.take(20)} (₹${itm.dailyRateInr})") })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminBookingsModule(
    bookings: List<BookingRequest>,
    searchQuery: String,
    canOverride: Boolean,
    onOverrideClick: (BookingRequest) -> Unit
) {
    var filterStatus by remember { mutableStateOf("ALL") }
    val filtered = remember(bookings, filterStatus, searchQuery) {
        val q = searchQuery.trim()
        bookings.filter { b ->
            val stOk = when (filterStatus) {
                "ACTIVE" -> b.status == BookingStatus.ACTIVE_IN_USE || b.status == BookingStatus.APPROVED_AWAITING_PICKUP || b.status == BookingStatus.READY_FOR_HANDOVER
                "PENDING" -> b.status == BookingStatus.PENDING_APPROVAL || b.status == BookingStatus.PENDING_PAYMENT
                "DISPUTED" -> b.status == BookingStatus.DISPUTED
                "COMPLETED" -> b.status == BookingStatus.COMPLETED || b.status == BookingStatus.COMPLETED_RETURNED
                else -> true
            }
            val qOk = q.isBlank() || b.id.contains(q, true) || b.itemTitle.contains(q, true) || b.takerName.contains(q, true) || b.ownerEmail.contains(q, true)
            stOk && qOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL" to "All (${bookings.size})", "PENDING" to "Pending", "ACTIVE" to "Active", "DISPUTED" to "Disputed", "COMPLETED" to "Completed").forEach { (k, lbl) ->
                    item(key = k) { FilterChip(selected = filterStatus == k, onClick = { filterStatus = k }, label = { Text(lbl) }) }
                }
            }
        }
        if (filtered.isEmpty()) {
            item { RentSphereEmptyState(icon = Icons.Rounded.EventNote, title = "No bookings found", description = "No bookings match the selected filter.") }
        } else {
            items(filtered, key = { it.id }) { b ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(b.itemTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("#${b.id.take(10)} • Borrower: ${b.takerName} • ₹${b.grandTotalInr}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RentSphereStatusPill(text = b.status.displayTitle, tone = BookingLifecycleMapper.statusTone(b.status))
                        }
                        BookingLifecycleStepper(status = b.status)
                        Text("${b.formattedStartDate} → ${b.formattedEndDate} • Payment: ${b.paymentStatus}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (canOverride) {
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { onOverrideClick(b) }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Audited Status Override")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminFinanceModule(
    report: AdminFinancialReport?,
    selectedPeriod: ReportingPeriod,
    isLoading: Boolean,
    errorMessage: String?,
    canExport: Boolean,
    onSelectPeriod: (ReportingPeriod) -> Unit,
    onRefresh: () -> Unit,
    onExportCsv: (AdminFinancialReport) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SaasReportingPeriodBar(
                selectedPeriod = selectedPeriod,
                onSelectPeriod = onSelectPeriod,
                isLoading = isLoading,
                onRefresh = onRefresh
            )
        }
        if (isLoading && report == null) {
            item { RentSphereLoadingState("Loading verified payment & ledger records...") }
        } else if (!errorMessage.isNullOrBlank()) {
            item { RentSphereErrorState(message = errorMessage, onRetry = onRefresh) }
        } else if (report != null) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SaasKpiCard("Gross Booking Value", formatAdminInrFromPaise(report.grossBookingVolumePaise), "Captured + COD collected", Icons.Rounded.Payments, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    SaasKpiCard("Platform Revenue", formatAdminInrFromPaise(report.platformRevenuePaise), "Verified ledger entries", Icons.Rounded.TrendingUp, SuccessGreen, Modifier.weight(1f))
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SaasKpiCard("Refunds Processed", formatAdminInrFromPaise(report.totalRefundedPaise), "${report.pendingRefundsCount} pending refunds", Icons.Rounded.Replay, WarningAmber, Modifier.weight(1f))
                    SaasKpiCard("Pending Transactions", formatAdminInrFromPaise(report.pendingTransactionsPaise), "${report.pendingTransactionsCount} pending • ${report.failedPaymentsCount} failed", Icons.Rounded.HourglassTop, ErrorRed, Modifier.weight(1f))
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Reconciliation Breakdown", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (canExport) {
                                OutlinedButton(onClick = { onExportCsv(report) }) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Export CSV")
                                }
                            }
                        }
                        Text("Online Captured: ${formatAdminInrFromPaise(report.totalCapturedPaise)}", style = MaterialTheme.typography.bodySmall)
                        Text("Owner Payouts Settled: ${formatAdminInrFromPaise(report.settledPayoutsPaise)} • Pending: ${formatAdminInrFromPaise(report.pendingPayoutsPaise)}", style = MaterialTheme.typography.bodySmall)
                        Text("COD Expected: ${formatAdminInrFromPaise(report.codExpectedPaise)} • Collected: ${formatAdminInrFromPaise(report.codCollectedPaise)}", style = MaterialTheme.typography.bodySmall)
                        Text("Open Disputes Held: ${report.openDisputesCount} (${formatAdminInrFromPaise(report.openDisputesEscrowPaise)})", style = MaterialTheme.typography.bodySmall, color = ErrorRed)
                    }
                }
            }
            item {
                RentSphereSectionHeader(title = "Verified Payment Records", countBadge = report.recentPayments.size)
            }
            if (report.recentPayments.isEmpty()) {
                item { RentSphereEmptyState(icon = Icons.Rounded.ReceiptLong, title = "No payment transactions", description = "No payment records found in this reporting period.") }
            } else {
                items(report.recentPayments, key = { it.id }) { p ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${formatAdminInrFromPaise(p.amountPaise)} • ${p.paymentMethod}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                Text("Booking #${p.bookingId.take(10)} • Ref: ${p.providerReference.ifBlank { p.id.take(10) }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(formatAdminTimestamp(p.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RentSphereStatusPill(
                                text = p.status,
                                tone = when (p.status) {
                                    "CAPTURED" -> StatusTone.SUCCESS
                                    "FAILED" -> StatusTone.ERROR
                                    else -> StatusTone.WARNING
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminDisputesModule(
    disputes: List<DisputeRecord>,
    searchQuery: String,
    onArbitrateDispute: (DisputeRecord) -> Unit
) {
    val filtered = remember(disputes, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) disputes
        else disputes.filter { it.bookingId.contains(q, true) || it.reason.contains(q, true) || it.status.contains(q, true) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            RentSphereSectionHeader(
                title = "Booking & Deposit Disputes",
                countBadge = filtered.size,
                subtitle = "Tap any dispute to open arbitration & settlement workflow"
            )
        }
        if (filtered.isEmpty()) {
            item { RentSphereEmptyState(icon = Icons.Rounded.Gavel, title = "No active disputes", description = "All bookings and security deposits are clear.") }
        } else {
            items(filtered, key = { it.id }) { d ->
                Card(
                    onClick = { onArbitrateDispute(d) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Dispute #${d.id.take(8)} • Booking #${d.bookingId.take(8)}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            RentSphereStatusPill(text = d.status, tone = if (d.status == "RESOLVED") StatusTone.SUCCESS else StatusTone.ERROR)
                        }
                        Text(d.reason, style = MaterialTheme.typography.bodySmall)
                        Text("Disputed Amount: ${formatAdminInrFromPaise(d.disputedAmountPaise)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminSupportModule(
    tickets: List<SupportTicket>,
    searchQuery: String,
    onEditTicket: (SupportTicket) -> Unit
) {
    var statusFilter by remember { mutableStateOf("ALL") }
    val filtered = remember(tickets, statusFilter, searchQuery) {
        val q = searchQuery.trim()
        tickets.filter { t ->
            val stOk = statusFilter == "ALL" || t.status.equals(statusFilter, true)
            val qOk = q.isBlank() || t.subject.contains(q, true) || t.message.contains(q, true) || t.authorName.contains(q, true)
            stOk && qOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "OPEN", "IN_PROGRESS", "RESOLVED").forEach { st ->
                    item(key = st) { FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st.replace('_', ' ')) }) }
                }
            }
        }
        if (filtered.isEmpty()) {
            item { RentSphereEmptyState(icon = Icons.Rounded.SupportAgent, title = "No support tickets", description = "Support queue is clear for this filter.") }
        } else {
            items(filtered, key = { it.id }) { ticket ->
                Card(
                    onClick = { onEditTicket(ticket) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(ticket.subject.ifBlank { ticket.category }, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            RentSphereStatusPill(
                                text = ticket.status,
                                tone = when (ticket.status) {
                                    "RESOLVED", "CLOSED" -> StatusTone.SUCCESS
                                    "IN_PROGRESS" -> StatusTone.PRIMARY
                                    else -> StatusTone.WARNING
                                }
                            )
                        }
                        Text("From: ${ticket.authorName} (${ticket.authorEmail}) • ${ticket.formattedTime}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(ticket.message, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (ticket.resolutionNotes.isNotBlank()) {
                            Text("Resolution: ${ticket.resolutionNotes}", style = MaterialTheme.typography.labelSmall, color = SuccessGreen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuperAdminDirectoryModule(
    currentUid: String,
    admins: List<AdminUserRecord>,
    searchQuery: String,
    onInviteClick: () -> Unit,
    onEditPermissions: (AdminUserRecord) -> Unit,
    onRevokeSession: (AdminUserRecord) -> Unit,
    onSuspendToggle: (AdminUserRecord, Boolean) -> Unit,
    onDemote: (AdminUserRecord) -> Unit,
    onDelete: (AdminUserRecord) -> Unit
) {
    val filtered = remember(admins, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) admins
        else admins.filter { it.fullName.contains(q, true) || it.email.contains(q, true) || it.role.contains(q, true) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Administrator Directory & RBAC", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Last active Super Admin is cryptographically protected from suspension or removal.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RentSpherePrimaryButton(text = "Invite Admin", icon = Icons.Rounded.PersonAdd, onClick = onInviteClick)
            }
        }

        items(filtered, key = { it.uid }) { admin ->
            val isSelfOrSuper = admin.uid == currentUid || admin.isSuperAdmin
            Card(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (admin.isSuperAdmin) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(admin.fullName.ifBlank { admin.email }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${admin.email} • ${admin.department}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Last Login: ${formatAdminTimestamp(admin.lastLoginAt)} • Permissions: ${admin.permissions.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        RentSphereStatusPill(
                            text = if (admin.isSuperAdmin) "SUPER ADMIN" else admin.status,
                            tone = when {
                                admin.isSuperAdmin -> StatusTone.PRIMARY
                                admin.isSuspended -> StatusTone.ERROR
                                else -> StatusTone.SUCCESS
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RentSphereStatusPill(text = admin.role.replace('_', ' ').uppercase(), tone = StatusTone.SECONDARY)
                        if (admin.assignedArea.isNotBlank()) {
                            RentSphereStatusPill(text = "Scope: ${admin.assignedArea}", tone = StatusTone.NEUTRAL)
                        }
                    }
                    if (!isSelfOrSuper) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { OutlinedButton(onClick = { onEditPermissions(admin) }) { Text("RBAC Matrix") } }
                            item { OutlinedButton(onClick = { onRevokeSession(admin) }) { Text("Revoke Session") } }
                            item {
                                OutlinedButton(onClick = { onSuspendToggle(admin, !admin.isSuspended) }) {
                                    Text(if (admin.isSuspended) "Activate" else "Suspend")
                                }
                            }
                            item { OutlinedButton(onClick = { onDemote(admin) }) { Text("Demote") } }
                            item {
                                OutlinedButton(
                                    onClick = { onDelete(admin) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
                                ) { Text("Delete") }
                            }
                        }
                    } else {
                        Text("Protected Root Super Admin Account", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SuperAdminConfigModule(
    config: PlatformConfigRecord?,
    isLoading: Boolean,
    feedback: String?,
    onReload: () -> Unit,
    onSave: (PlatformConfigRecord, reason: String) -> Unit
) {
    val current = config ?: PlatformConfigRecord()
    var feePercent by remember(current) { mutableStateOf(current.platformFeePercent.toString()) }
    var taxPercent by remember(current) { mutableStateOf(current.taxRatePercent.toString()) }
    var codLimit by remember(current) { mutableStateOf(current.codMaxLimitInr.toString()) }
    var categoriesCsv by remember(current) { mutableStateOf(current.allowedCategories.joinToString(", ")) }
    var citiesCsv by remember(current) { mutableStateOf(current.serviceableCities.joinToString(", ")) }
    var pinsCsv by remember(current) { mutableStateOf(current.serviceablePinCodes.joinToString(", ")) }
    var zonesCsv by remember(current) { mutableStateOf(current.deliveryZones.joinToString(", ")) }
    var cancelPolicy by remember(current) { mutableStateOf(current.cancellationPolicyText) }
    var damagePolicy by remember(current) { mutableStateOf(current.damagePolicyText) }
    var approvedTpl by remember(current) { mutableStateOf(current.notificationTemplates["bookingApproved"].orEmpty()) }
    var returnTpl by remember(current) { mutableStateOf(current.notificationTemplates["returnReminder"].orEmpty()) }
    var maintenanceMode by remember(current) { mutableStateOf(current.maintenanceMode) }
    var reason by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            RentSphereSectionHeader(
                title = "Platform Configuration & Policies",
                subtitle = "Super Admin only — persisted in platformSettings/globalConfig with full before/after audit diff",
                actionLabel = "Reload",
                onActionClick = onReload
            )
        }
        if (isLoading && config == null) {
            item { RentSphereLoadingState("Loading platform configuration...") }
        } else {
            item {
                RentSphereCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Commercial & Commission Settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(value = feePercent, onValueChange = { feePercent = it }, label = { Text("Commission % (0-30)") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = taxPercent, onValueChange = { taxPercent = it }, label = { Text("Tax % (0-28)") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = codLimit, onValueChange = { if (it.all(Char::isDigit)) codLimit = it }, label = { Text("COD Maximum Order Limit (₹)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = maintenanceMode, onCheckedChange = { maintenanceMode = it })
                            Spacer(Modifier.width(8.dp))
                            Text("Enable Maintenance Mode", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            item {
                RentSphereCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Categories, Delivery Zones & Service PINs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = categoriesCsv, onValueChange = { categoriesCsv = it }, label = { Text("Allowed Categories (comma-separated)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = citiesCsv, onValueChange = { citiesCsv = it }, label = { Text("Serviceable Cities (comma-separated)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = pinsCsv, onValueChange = { pinsCsv = it }, label = { Text("Priority Service PIN Codes (6-digit, comma-separated)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = zonesCsv, onValueChange = { zonesCsv = it }, label = { Text("Delivery Zones (HYPER_LOCAL, CITY_WIDE, STATE_LEVEL, NATIONAL)") }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item {
                RentSphereCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Platform Policies & Notification Templates", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = cancelPolicy, onValueChange = { cancelPolicy = it }, label = { Text("Cancellation Policy") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = damagePolicy, onValueChange = { damagePolicy = it }, label = { Text("Damage & Deposit Policy") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = approvedTpl, onValueChange = { approvedTpl = it }, label = { Text("Notification Template: Booking Approved") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = returnTpl, onValueChange = { returnTpl = it }, label = { Text("Notification Template: Return Reminder") }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item {
                RentSphereCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Audit Reason for Configuration Change *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        feedback?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SuccessGreen, fontWeight = FontWeight.SemiBold) }
                        RentSpherePrimaryButton(
                            text = "Save Platform Configuration",
                            icon = Icons.Rounded.Save,
                            enabled = reason.trim().length >= 3,
                            onClick = {
                                onSave(
                                    PlatformConfigRecord(
                                        platformFeePercent = feePercent.toDoubleOrNull() ?: 10.0,
                                        taxRatePercent = taxPercent.toDoubleOrNull() ?: 0.0,
                                        codMaxLimitInr = codLimit.toIntOrNull() ?: 15000,
                                        allowedCategories = categoriesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                        serviceableCities = citiesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                        serviceablePinCodes = pinsCsv.split(",").map { it.trim() }.filter { it.length == 6 && it.all(Char::isDigit) },
                                        deliveryZones = zonesCsv.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() },
                                        cancellationPolicyText = cancelPolicy.trim(),
                                        damagePolicyText = damagePolicy.trim(),
                                        notificationTemplates = mapOf(
                                            "bookingApproved" to approvedTpl.trim(),
                                            "returnReminder" to returnTpl.trim()
                                        ),
                                        maintenanceMode = maintenanceMode
                                    ),
                                    reason.trim()
                                )
                                reason = ""
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminAuditSecurityModule(
    entries: List<AdminAuditEntry>,
    fallbackLogs: List<AdminActivityLog>,
    selectedFilter: String,
    isLoading: Boolean,
    searchQuery: String,
    onSelectFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onRunSecurityHardeningMigration: (suspend (dryRun: Boolean) -> Result<Map<String, Any>>)? = null
) {
    val scope = rememberCoroutineScope()
    var isRunningMigration by remember { mutableStateOf(false) }
    var showApplyMigrationConfirm by remember { mutableStateOf(false) }
    var migrationSummary by remember { mutableStateOf<String?>(null) }
    var migrationError by remember { mutableStateOf<String?>(null) }

    fun executeMigration(dryRun: Boolean) {
        val runner = onRunSecurityHardeningMigration ?: return
        scope.launch {
            isRunningMigration = true
            migrationError = null
            runner(dryRun)
                .onSuccess { data ->
                    @Suppress("UNCHECKED_CAST")
                    val report = data["report"] as? Map<String, Any?> ?: emptyMap()
                    val mode = report["mode"]?.toString() ?: if (dryRun) "DRY_RUN" else "APPLY"
                    val planned = (report["totalPlannedWrites"] as? Number)?.toInt() ?: 0
                    val applied = (report["totalAppliedWrites"] as? Number)?.toInt() ?: 0
                    val otpRemoved = (report["plaintextOtpFieldsRemoved"] as? Number)?.toInt() ?: 0
                    val forgedDetected = (report["unauthorizedAdminFlagsDetected"] as? Number)?.toInt() ?: 0
                    val forgedSanitized = (report["unauthorizedAdminFlagsSanitized"] as? Number)?.toInt() ?: 0
                    @Suppress("UNCHECKED_CAST")
                    val reviewsStats = report["reviewsStatusBackfill"] as? Map<String, Any?> ?: emptyMap()
                    val reviewsPlanned = (reviewsStats["plannedUpdates"] as? Number)?.toInt() ?: 0
                    @Suppress("UNCHECKED_CAST")
                    val stockStats = report["itemsStockAudit"] as? Map<String, Any?> ?: emptyMap()
                    val stockAnomalies = (stockStats["anomalies"] as? List<*>)?.size ?: 0

                    migrationSummary = buildString {
                        append("Mode: $mode • Planned Writes: $planned • Applied Writes: $applied\n")
                        append("Legacy Plaintext OTP Fields Found: $otpRemoved • Legacy Reviews Missing Status: $reviewsPlanned\n")
                        append("Unauthorized Admin Flags: $forgedDetected detected ($forgedSanitized sanitized) • Stock Anomalies: $stockAnomalies")
                    }
                    onRefresh()
                }
                .onFailure { err ->
                    migrationError = err.localizedMessage ?: "Migration execution failed."
                }
            isRunningMigration = false
        }
    }

    val displayList = remember(entries, fallbackLogs, searchQuery) {
        val base = if (entries.isNotEmpty()) entries else fallbackLogs.map {
            AdminAuditEntry(
                id = it.id,
                adminId = it.adminId,
                adminEmail = it.adminEmail.ifBlank { it.adminName },
                adminRole = it.adminRole.ifBlank { "ADMIN" },
                action = it.action,
                targetId = it.targetId.ifBlank { it.targetName },
                targetType = it.targetType.ifBlank { "PLATFORM" },
                details = it.details,
                result = "SUCCESS",
                timestamp = it.timestamp
            )
        }
        val q = searchQuery.trim()
        if (q.isBlank()) base
        else base.filter { it.action.contains(q, true) || it.adminEmail.contains(q, true) || it.details.contains(q, true) || it.targetId.contains(q, true) }
    }

    if (showApplyMigrationConfirm) {
        AlertDialog(
            onDismissRequest = { showApplyMigrationConfirm = false },
            title = { Text("Apply Security Data Hardening?") },
            text = {
                Text(
                    "This non-destructive backend migration runs on Firebase Admin SDK to:\n" +
                        "• Remove legacy plaintext pickupOtp / returnOtp fields from bookings\n" +
                        "• Backfill missing status='APPROVED' on legacy reviews\n" +
                        "• Backfill canonical permissions on legacy adminUsers\n" +
                        "• Sanitize spoofed user admin flags lacking an active adminUsers record\n\n" +
                        "All existing user/booking records are preserved and an immutable audit entry is recorded."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showApplyMigrationConfirm = false
                        executeMigration(dryRun = false)
                    }
                ) { Text("Apply Now") }
            },
            dismissButton = {
                TextButton(onClick = { showApplyMigrationConfirm = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onRunSecurityHardeningMigration != null) {
            item(key = "security_hardening_migration_card") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Database Security Hardening Migration", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            "Super Admin only — executes directly via Firebase Cloud Functions without local credentials. Run Dry-Run first to inspect legacy plaintext OTPs, review statuses, and admin flags.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                enabled = !isRunningMigration,
                                onClick = { executeMigration(dryRun = true) }
                            ) {
                                Text(if (isRunningMigration) "Running..." else "Run Dry-Run Audit")
                            }
                            Button(
                                enabled = !isRunningMigration,
                                onClick = { showApplyMigrationConfirm = true }
                            ) {
                                Text("Apply Hardening")
                            }
                        }
                        if (migrationSummary != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    migrationSummary!!,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (migrationError != null) {
                            Text(
                                migrationError!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = ErrorRed
                            )
                        }
                    }
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ALL" to "All Logs", "DENIED" to "Denied / Security", "ADMIN" to "Admin Changes", "CONFIG" to "Config Changes").forEach { (k, lbl) ->
                        item(key = k) { FilterChip(selected = selectedFilter == k, onClick = { onSelectFilter(k) }, label = { Text(lbl) }) }
                    }
                }
                IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh logs") }
            }
        }
        if (isLoading && displayList.isEmpty()) {
            item { RentSphereLoadingState("Loading immutable audit trail...") }
        } else if (displayList.isEmpty()) {
            item { RentSphereEmptyState(icon = Icons.Rounded.Security, title = "No matching audit records", description = "All privileged mutations are automatically recorded by Cloud Functions.") }
        } else {
            items(displayList, key = { it.id }) { log ->
                val isSecurityAlert = log.result == "DENIED" || log.action.contains("UNAUTHORIZED") || log.action.contains("REVOKE") || log.action.contains("SUSPEND")
                Card(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isSecurityAlert) ErrorRed.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(log.action, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            RentSphereStatusPill(
                                text = log.result,
                                tone = if (log.result == "DENIED" || log.result == "FAILED") StatusTone.ERROR else StatusTone.SUCCESS
                            )
                        }
                        Text(log.details, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Actor: ${log.adminEmail} (${log.adminRole}) • Target: ${log.targetType}/${log.targetId.take(12)} • ${formatAdminTimestamp(log.timestamp)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (log.correlationId.isNotBlank()) {
                            Text("Correlation ID: ${log.correlationId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InviteAdminDialog(
    onDismiss: () -> Unit,
    onSubmit: (email: String, fullName: String, role: String, permissions: List<String>, assignedArea: String) -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var assignedArea by remember { mutableStateOf("All India") }
    var selectedRole by remember { mutableStateOf(AdminSystemRole.PLATFORM_ADMIN) }
    var selectedPerms by remember {
        mutableStateOf(
            setOf("USERS_VIEW", "OWNERS_VIEW", "LISTINGS_VIEW", "LISTINGS_MODERATE", "BOOKINGS_VIEW", "SUPPORT_VIEW", "SUPPORT_MANAGE")
        )
    }

    val roles = listOf(
        AdminSystemRole.PLATFORM_ADMIN,
        AdminSystemRole.VENDOR_MANAGER,
        AdminSystemRole.BOOKING_MANAGER,
        AdminSystemRole.FINANCE_MANAGER,
        AdminSystemRole.SUPPORT_MANAGER,
        AdminSystemRole.TRUST_SAFETY_MANAGER,
        AdminSystemRole.INVENTORY_MANAGER,
        AdminSystemRole.SUPPORT_AGENT,
        AdminSystemRole.VERIFICATION_OFFICER
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite Administrator (RBAC)") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("No plaintext passwords are stored or logged. Invited admins receive a secure account recovery link.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Full Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Work Email *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = assignedArea, onValueChange = { assignedArea = it }, label = { Text("Operational Scope (City / State / All India)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Role Preset", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(roles) { r ->
                        FilterChip(selected = selectedRole == r, onClick = { selectedRole = r }, label = { Text(r.replace('_', ' ')) })
                    }
                }
                Text("12-Category Permission Matrix", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                SaasPermissionMatrixEditor(
                    selectedPermissions = selectedPerms,
                    onTogglePermission = { code, checked ->
                        selectedPerms = if (checked) selectedPerms + code else selectedPerms - code
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(email.trim(), fullName.trim(), selectedRole, selectedPerms.toList(), assignedArea.trim()) },
                enabled = email.contains("@") && fullName.trim().length >= 2 && selectedPerms.isNotEmpty()
            ) { Text("Send Secure Invite") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EditAdminPermissionsDialog(
    admin: AdminUserRecord,
    onDismiss: () -> Unit,
    onSave: (role: String, permissions: List<String>, assignedArea: String, reason: String, revokeSession: Boolean) -> Unit
) {
    var selectedRole by remember(admin.uid) { mutableStateOf(admin.role) }
    var selectedPerms by remember(admin.uid) { mutableStateOf(admin.permissions.toSet()) }
    var assignedArea by remember(admin.uid) { mutableStateOf(admin.assignedArea.ifBlank { "All India" }) }
    var reason by remember { mutableStateOf("") }
    var revokeSession by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit RBAC: ${admin.fullName}") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(value = assignedArea, onValueChange = { assignedArea = it }, label = { Text("Operational Scope") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                SaasPermissionMatrixEditor(
                    selectedPermissions = selectedPerms,
                    onTogglePermission = { code, checked ->
                        selectedPerms = if (checked) selectedPerms + code else selectedPerms - code
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = revokeSession, onCheckedChange = { revokeSession = it })
                    Text("Revoke active tokens to enforce immediately", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Audit Reason *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(selectedRole, selectedPerms.toList(), assignedArea.trim(), reason.trim(), revokeSession) },
                enabled = reason.trim().length >= 3
            ) { Text("Save Permissions") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun UserDetailHistoryDialog(
    user: UserProfile,
    bookings: List<BookingRequest>,
    listings: List<RentalItem>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(user.fullName.ifBlank { user.effectiveEmail }) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("UID: ${user.uid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Email: ${user.effectiveEmail} • Phone: ${user.effectivePhone.ifBlank { "N/A" }}", style = MaterialTheme.typography.bodySmall)
                Text("Location: ${user.city}, ${user.state} ${user.pinCode}", style = MaterialTheme.typography.bodySmall)
                Text("KYC: ${user.kycStatus} • Verified: ${user.isActuallyVerified}", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Text("Bookings (${bookings.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                if (bookings.isEmpty()) Text("No booking history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                bookings.take(6).forEach { b ->
                    Text("• ${b.itemTitle} (${b.status.displayTitle}) • ₹${b.grandTotalInr}", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Text("Listings (${listings.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                if (listings.isEmpty()) Text("No listings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listings.take(6).forEach { itm ->
                    Text("• ${itm.title} (₹${itm.dailyRateInr}/d) • ${if (itm.isApprovedByAdmin) "Approved" else "Pending"}", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun BookingOverrideDialog(
    booking: BookingRequest,
    onDismiss: () -> Unit,
    onConfirm: (BookingStatus, String) -> Unit
) {
    val allowed = listOf(
        BookingStatus.APPROVED_AWAITING_PICKUP,
        BookingStatus.ACTIVE_IN_USE,
        BookingStatus.RETURN_REQUESTED,
        BookingStatus.DISPUTED,
        BookingStatus.CANCELLED,
        BookingStatus.COMPLETED
    )
    var selected by remember { mutableStateOf(booking.status) }
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audited Status Override") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Financial ledger records cannot be edited via status override. Both parties will be notified.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(allowed) { st ->
                        FilterChip(selected = selected == st, onClick = { selected = st }, label = { Text(st.displayTitle, style = MaterialTheme.typography.labelSmall) })
                    }
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Mandatory Audit Reason *") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected, reason.trim()) }, enabled = reason.trim().length >= 5) { Text("Apply Override") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun SupportTicketActionDialog(
    ticket: SupportTicket,
    currentAdminUid: String,
    availableAdmins: List<AdminUserRecord>,
    onDismiss: () -> Unit,
    onSave: (status: String, resolutionNotes: String, assignedAdminUid: String, internalNote: String) -> Unit
) {
    var status by remember(ticket.id) { mutableStateOf(ticket.status.ifBlank { "OPEN" }) }
    var resolutionNotes by remember(ticket.id) { mutableStateOf(ticket.resolutionNotes) }
    var internalNote by remember(ticket.id) { mutableStateOf("") }
    var assignedUid by remember(ticket.id) { mutableStateOf(ticket.assignedAdminUid.ifBlank { currentAdminUid }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ticket: ${ticket.subject.ifBlank { ticket.category }}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(ticket.message, style = MaterialTheme.typography.bodySmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED").forEach { st ->
                        item(key = st) { FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.replace('_', ' ')) }) }
                    }
                }
                if (availableAdmins.isNotEmpty()) {
                    Text("Assign To", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableAdmins, key = { it.uid }) { adm ->
                            FilterChip(selected = assignedUid == adm.uid, onClick = { assignedUid = adm.uid }, label = { Text(adm.fullName.ifBlank { adm.email }) })
                        }
                    }
                }
                OutlinedTextField(value = resolutionNotes, onValueChange = { resolutionNotes = it }, label = { Text("Customer-Visible Resolution Note") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = internalNote, onValueChange = { internalNote = it }, label = { Text("Admin-Only Internal Note (Private)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onSave(status, resolutionNotes.trim(), assignedUid, internalNote.trim()) }) { Text("Save Ticket") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
