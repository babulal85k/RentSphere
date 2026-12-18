package com.rentsphere.app.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.AdminPermissionCatalog
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.ui.common.RentSphereStatusPill
import com.rentsphere.app.ui.common.StatusTone
import com.rentsphere.app.ui.theme.ErrorRed
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AdminNavItem(
    val id: String,
    val group: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

enum class ReportingPeriod(val label: String, val daysBack: Int?) {
    ALL_TIME("All Time", null),
    TODAY("Today", 1),
    LAST_7_DAYS("7 Days", 7),
    LAST_30_DAYS("30 Days", 30),
    LAST_90_DAYS("90 Days", 90);

    fun computeRangeMs(nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val d = daysBack ?: return 0L to 0L
        return (nowMs - d * 24L * 3600L * 1000L) to nowMs
    }
}

fun formatAdminInrFromPaise(paise: Long): String {
    val rupees = paise / 100.0
    return if (paise % 100L == 0L) "₹${paise / 100L}" else String.format(Locale.US, "₹%.2f", rupees)
}

fun formatAdminTimestamp(ms: Long): String {
    if (ms <= 0L) return "Never"
    return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(ms))
}

/**
 * Responsive Premium Light SaaS Shell for both Super Admin and Admin Consoles.
 * - Desktop / Tablet (>= 840dp): Permanent collapsible left sidebar + Top header with breadcrumbs, search, alerts & profile.
 * - Mobile (< 840dp): Accessible ModalNavigationDrawer + compact Top bar + collapsible search.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminSaasShell(
    consoleTitle: String,
    roleBadgeText: String,
    roleBadgeTone: StatusTone,
    adminUser: UserProfile,
    navItems: List<AdminNavItem>,
    selectedNavId: String,
    onSelectNav: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    unreadNotificationsCount: Int,
    onOpenNotifications: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (isDesktopLayout: Boolean) -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var sidebarCollapsed by remember { mutableStateOf(false) }
    var showMobileSearch by remember { mutableStateOf(false) }
    var showProfileMenu by remember { mutableStateOf(false) }

    val activeItem = navItems.firstOrNull { it.id == selectedNavId } ?: navItems.firstOrNull()

    val isDesktop = LocalConfiguration.current.screenWidthDp >= 840

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {

        if (isDesktop) {
            Row(modifier = Modifier.fillMaxSize()) {
                // Collapsible Left Sidebar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(if (sidebarCollapsed) 76.dp else 252.dp)
                        .fillMaxHeight()
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        AdminSidebarContent(
                            consoleTitle = consoleTitle,
                            roleBadgeText = roleBadgeText,
                            roleBadgeTone = roleBadgeTone,
                            navItems = navItems,
                            selectedNavId = selectedNavId,
                            collapsed = sidebarCollapsed,
                            onToggleCollapse = { sidebarCollapsed = !sidebarCollapsed },
                            onSelectNav = onSelectNav,
                            onLogout = onLogout,
                            modifier = Modifier.weight(1f)
                        )
                        VerticalDivider(color = MaterialTheme.colorScheme.outline)
                    }
                }

                // Main Workspace Column
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    AdminWorkspaceTopBar(
                        consoleTitle = consoleTitle,
                        activeBreadcrumb = activeItem?.label ?: "Overview",
                        adminUser = adminUser,
                        roleBadgeText = roleBadgeText,
                        isDesktop = true,
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        showMobileSearch = false,
                        onToggleMobileSearch = {},
                        unreadNotificationsCount = unreadNotificationsCount,
                        onOpenDrawer = {},
                        onOpenNotifications = onOpenNotifications,
                        onRefresh = onRefresh,
                        showProfileMenu = showProfileMenu,
                        onToggleProfileMenu = { showProfileMenu = it },
                        onOpenSettings = onOpenSettings,
                        onLogout = onLogout
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        content(true)
                    }
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(284.dp)
                    ) {
                        AdminSidebarContent(
                            consoleTitle = consoleTitle,
                            roleBadgeText = roleBadgeText,
                            roleBadgeTone = roleBadgeTone,
                            navItems = navItems,
                            selectedNavId = selectedNavId,
                            collapsed = false,
                            onToggleCollapse = { scope.launch { drawerState.close() } },
                            onSelectNav = { id ->
                                onSelectNav(id)
                                scope.launch { drawerState.close() }
                            },
                            onLogout = {
                                scope.launch { drawerState.close() }
                                onLogout()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            ) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Column {
                            AdminWorkspaceTopBar(
                                consoleTitle = consoleTitle,
                                activeBreadcrumb = activeItem?.label ?: "Overview",
                                adminUser = adminUser,
                                roleBadgeText = roleBadgeText,
                                isDesktop = false,
                                searchQuery = searchQuery,
                                onSearchQueryChange = onSearchQueryChange,
                                showMobileSearch = showMobileSearch,
                                onToggleMobileSearch = { showMobileSearch = !showMobileSearch },
                                unreadNotificationsCount = unreadNotificationsCount,
                                onOpenDrawer = { scope.launch { drawerState.open() } },
                                onOpenNotifications = onOpenNotifications,
                                onRefresh = onRefresh,
                                showProfileMenu = showProfileMenu,
                                onToggleProfileMenu = { showProfileMenu = it },
                                onOpenSettings = onOpenSettings,
                                onLogout = onLogout
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        content(false)
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminSidebarContent(
    consoleTitle: String,
    roleBadgeText: String,
    roleBadgeTone: StatusTone,
    navItems: List<AdminNavItem>,
    selectedNavId: String,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onSelectNav: (String) -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val grouped = remember(navItems) { navItems.groupBy { it.group } }

    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 12.dp, horizontal = if (collapsed) 8.dp else 12.dp)
    ) {
        // Brand Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.SpaceBetween
        ) {
            if (!collapsed) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.AdminPanelSettings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            consoleTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        RentSphereStatusPill(text = roleBadgeText, tone = roleBadgeTone)
                    }
                }
            }
            IconButton(onClick = onToggleCollapse, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (collapsed) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.ChevronLeft,
                    contentDescription = if (collapsed) "Expand sidebar" else "Collapse sidebar",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outline)

        // Navigation Items
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            grouped.forEach { (groupName, groupItems) ->
                if (!collapsed) {
                    item(key = "hdr_$groupName") {
                        Text(
                            groupName.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 4.dp)
                        )
                    }
                }
                items(groupItems, key = { it.id }) { item ->
                    val selected = item.id == selectedNavId
                    Surface(
                        onClick = { onSelectNav(item.id) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (collapsed) 0.dp else 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
                        ) {
                            Icon(
                                item.icon,
                                contentDescription = item.label,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            if (!collapsed) {
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    item.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (item.badgeCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            item.badgeCount.coerceAtMost(99).toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

        // Sign Out Footer
        Surface(
            onClick = onLogout,
            shape = RoundedCornerShape(10.dp),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (collapsed) 0.dp else 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign Out", tint = ErrorRed, modifier = Modifier.size(20.dp))
                if (!collapsed) {
                    Spacer(Modifier.width(12.dp))
                    Text("Sign Out", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = ErrorRed)
                }
            }
        }
    }
}

@Composable
private fun AdminWorkspaceTopBar(
    consoleTitle: String,
    activeBreadcrumb: String,
    adminUser: UserProfile,
    roleBadgeText: String,
    isDesktop: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    showMobileSearch: Boolean,
    onToggleMobileSearch: () -> Unit,
    unreadNotificationsCount: Int,
    onOpenDrawer: () -> Unit,
    onOpenNotifications: () -> Unit,
    onRefresh: () -> Unit,
    showProfileMenu: Boolean,
    onToggleProfileMenu: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isDesktop) {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Rounded.Menu, contentDescription = "Open navigation menu", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }

                // Breadcrumbs
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            consoleTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            activeBreadcrumb,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        activeBreadcrumb,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isDesktop) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search records...", style = MaterialTheme.typography.bodySmall) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.width(240.dp)
                    )
                } else {
                    IconButton(onClick = onToggleMobileSearch) {
                        Icon(
                            if (showMobileSearch) Icons.Rounded.SearchOff else Icons.Rounded.Search,
                            contentDescription = "Toggle search",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh live data", tint = MaterialTheme.colorScheme.primary)
                }

                IconButton(onClick = onOpenNotifications) {
                    BadgedBox(
                        badge = {
                            if (unreadNotificationsCount > 0) {
                                Badge(
                                    containerColor = ErrorRed,
                                    contentColor = Color.White
                                ) {
                                    Text(unreadNotificationsCount.coerceAtMost(99).toString())
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Notifications, contentDescription = "Notifications", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }

                // Admin Profile Chip + Menu
                Box {
                    Surface(
                        onClick = { onToggleProfileMenu(true) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    adminUser.fullName.take(1).uppercase().ifBlank { "A" },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (isDesktop) {
                                Column {
                                    Text(
                                        adminUser.fullName.ifBlank { "Admin" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        roleBadgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = showProfileMenu,
                        onDismissRequest = { onToggleProfileMenu(false) },
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(adminUser.fullName.ifBlank { "Administrator" }, fontWeight = FontWeight.Bold)
                                    Text(adminUser.effectiveEmail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = {
                                onToggleProfileMenu(false)
                                onOpenSettings()
                            },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) }
                        )
                        DropdownMenuItem(
                            text = { Text("Account & Settings") },
                            onClick = {
                                onToggleProfileMenu(false)
                                onOpenSettings()
                            },
                            leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        DropdownMenuItem(
                            text = { Text("Sign Out", color = ErrorRed, fontWeight = FontWeight.SemiBold) },
                            onClick = {
                                onToggleProfileMenu(false)
                                onLogout()
                            },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = ErrorRed) }
                        )
                    }
                }
            }

            if (!isDesktop && showMobileSearch) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search users, listings, bookings, logs...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.background,
                        unfocusedContainerColor = MaterialTheme.colorScheme.background,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SaasReportingPeriodBar(
    selectedPeriod: ReportingPeriod,
    onSelectPeriod: (ReportingPeriod) -> Unit,
    isLoading: Boolean = false,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(ReportingPeriod.entries) { period ->
                    FilterChip(
                        selected = selectedPeriod == period,
                        onClick = { onSelectPeriod(period) },
                        label = { Text(period.label, style = MaterialTheme.typography.labelSmall) },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(32.dp)
                    )
                }
            }
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Sync, contentDescription = "Sync backend stats", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun SaasKpiCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = cardModifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(accent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SaasBookingBreakdownCard(
    breakdown: Map<String, Int>,
    modifier: Modifier = Modifier
) {
    val total = breakdown.values.sum().coerceAtLeast(1)
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Booking Status Breakdown",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (breakdown.isEmpty()) {
                Text(
                    "No bookings recorded in the selected reporting period.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                breakdown.entries.sortedByDescending { it.value }.forEach { (status, count) ->
                    val frac = (count.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    val barColor = when {
                        status.contains("COMPLETED") || status == "ACTIVE_IN_USE" -> SuccessGreen
                        status.contains("DISPUTE") || status.contains("FAILED") || status.contains("CANCEL") || status.contains("DECLINED") -> ErrorRed
                        status.contains("PENDING") || status.contains("RETURN") -> WarningAmber
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                status.replace('_', ' '),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "$count (${(frac * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LinearProgressIndicator(
                            progress = { frac },
                            color = barColor,
                            trackColor = MaterialTheme.colorScheme.background,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive 12-category RBAC Permission Matrix Editor.
 * Super Admin-reserved codes (CONFIG_MANAGE, ADMINS_MANAGE) are locked out for normal admin assignments.
 */
@Composable
fun SaasPermissionMatrixEditor(
    selectedPermissions: Set<String>,
    onTogglePermission: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val grouped = remember { AdminPermissionCatalog.all.groupBy { it.category } }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AdminPermissionCatalog.categories.forEach { category ->
            val defs = grouped[category].orEmpty()
            Card(
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        category,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    defs.forEach { perm ->
                        val isSuperAdminReserved = perm.code == "CONFIG_MANAGE" || perm.code == "ADMINS_MANAGE"
                        val checked = selectedPermissions.contains(perm.code) && !isSuperAdminReserved
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !isSuperAdminReserved,
                                onCheckedChange = { onTogglePermission(perm.code, it) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    perm.name + if (isSuperAdminReserved) " (Super Admin Only)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSuperAdminReserved) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    perm.description,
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
