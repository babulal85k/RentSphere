package com.rentsphere.app

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.admin.AdminOperatorConsoleScreen
import com.rentsphere.app.ui.admin.ReportingPeriod
import com.rentsphere.app.ui.admin.SaasPermissionMatrixEditor
import com.rentsphere.app.ui.admin.SuperAdminConsoleScreen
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
@Config(sdk = [34], qualifiers = "w1024dp-h800dp-xhdpi")
class AdminConsoleRbacAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun permissionCatalogEnforcesLeastPrivilegeAndLegacyCompatibility() {
        val superAdmin = UserProfile(uid = "sa1", role = UserRole.SUPER_ADMIN)
        val supportAgent = UserProfile(
            uid = "adm_sup",
            role = UserRole.ADMIN,
            adminPermissions = listOf("SUPPORT_VIEW", "SUPPORT_MANAGE")
        )
        val legacyFinance = UserProfile(
            uid = "adm_fin",
            role = UserRole.ADMIN,
            adminPermissions = listOf("MANAGE_FINANCE")
        )

        assertTrue(AdminPermissionCatalog.hasPermission(superAdmin, "CONFIG_MANAGE"))
        assertTrue(AdminPermissionCatalog.hasPermission(superAdmin, "ADMINS_MANAGE"))

        assertTrue(AdminPermissionCatalog.hasPermission(supportAgent, "SUPPORT_MANAGE"))
        assertFalse(AdminPermissionCatalog.hasPermission(supportAgent, "REPORTS_VIEW"))
        assertFalse(AdminPermissionCatalog.hasPermission(supportAgent, "USERS_MANAGE"))
        assertFalse(AdminPermissionCatalog.hasPermission(supportAgent, "ADMINS_MANAGE"))
        assertFalse(AdminPermissionCatalog.hasPermission(supportAgent, "CONFIG_MANAGE"))

        assertTrue(AdminPermissionCatalog.hasPermission(legacyFinance, "REPORTS_VIEW"))
        assertTrue(AdminPermissionCatalog.hasPermission(legacyFinance, "PAYMENTS_VIEW"))
        assertFalse(AdminPermissionCatalog.hasPermission(legacyFinance, "LISTINGS_MODERATE"))

        assertEquals(12, AdminPermissionCatalog.categories.size)
    }

    @Test
    fun reportingPeriodComputesAccurateTimeWindows() {
        val now = 1_750_000_000_000L
        assertEquals(0L to 0L, ReportingPeriod.ALL_TIME.computeRangeMs(now))
        val (start7d, end7d) = ReportingPeriod.LAST_7_DAYS.computeRangeMs(now)
        assertEquals(7L * 24L * 3600L * 1000L, end7d - start7d)
    }

    @Test
    fun desktopSuperAdminConsoleRendersSidebarAndAllGovernanceModules() {
        val superUser = UserProfile(
            uid = "sa_root",
            fullName = "Root Founder",
            email = "root@rentsphere.in",
            role = UserRole.SUPER_ADMIN
        )

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                SuperAdminConsoleScreen(
                    superAdminUser = superUser,
                    allUsers = emptyList(),
                    allItems = emptyList(),
                    pendingKycUsers = emptyList(),
                    allBookings = emptyList(),
                    allDisputes = emptyList(),
                    supportTickets = emptyList(),
                    adminUserRecords = listOf(
                        AdminUserRecord(uid = "sa_root", email = "root@rentsphere.in", fullName = "Root Founder", role = AdminSystemRole.SUPER_ADMIN)
                    ),
                    adminLogs = emptyList(),
                    dashboardStats = AdminDashboardStats(
                        totalCustomers = 42,
                        totalVendors = 14,
                        totalStores = 11,
                        activeListings = 28,
                        totalBookings = 65
                    ),
                    notifications = emptyList(),
                    reviewsForItem = { emptyList() },
                    onRefreshDashboardWithRange = { _, _ -> Result.success(AdminDashboardStats()) },
                    onLoadFinancialReport = { _, _ -> Result.success(AdminFinancialReport()) },
                    onLoadAuditLogs = { _, _ -> Result.success(emptyList()) },
                    onLoadPlatformConfig = { Result.success(PlatformConfigRecord()) },
                    onSavePlatformConfig = { cfg, _ -> Result.success(cfg) },
                    onInviteAdmin = { _, _, _, _, _ -> Result.success(emptyMap()) },
                    onUpdateAdminPermissions = { _, _, _, _, _, _ -> Result.success(emptyMap()) },
                    onRevokeAdminSession = { _, _ -> Result.success(emptyMap()) },
                    onSuspendAdmin = { _, _, _ -> },
                    onDemoteAdmin = { _, _ -> },
                    onDeleteAdmin = { _, _ -> },
                    onApproveKyc = {},
                    onRejectKyc = { _, _ -> },
                    onRequestReKyc = { _, _ -> },
                    onSuspendUser = { _, _ -> },
                    onBanUser = { _, _ -> },
                    onReactivateUser = { _, _ -> },
                    onApproveItem = {},
                    onRejectItem = {},
                    onDeleteItem = {},
                    onOverrideBookingStatus = { _, _, _ -> },
                    onResolveDisputeRecord = { _, _, _, _, _ -> Result.success(Unit) },
                    onUpdateSupportTicket = { _, _, _, _, _ -> Result.success(emptyMap()) },
                    onDeleteNotification = {},
                    onClearAllNotifications = {},
                    onUpdateProfile = { _, _, _, _, _, _, _, _ -> },
                    currentThemeMode = AppThemeMode.LIGHT,
                    onThemeModeChange = {},
                    onLogout = {}
                )
            }
        }

        composeRule.onAllNodesWithText("SUPER ADMIN").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Users & Borrowers").assertIsDisplayed()
        composeRule.onNodeWithText("Bookings").assertIsDisplayed()
        composeRule.onNodeWithText("Payments & Refunds").assertIsDisplayed()
    }

    @Test
    fun adminOperatorConsoleStrictlyHidesUnauthorizedAndSuperAdminModules() {
        val supportOnlyAdmin = UserProfile(
            uid = "adm_support_1",
            fullName = "Support Specialist",
            email = "support@rentsphere.in",
            role = UserRole.ADMIN,
            adminLevel = "SUPPORT_AGENT",
            assignedArea = "Bengaluru",
            adminPermissions = listOf("SUPPORT_VIEW", "SUPPORT_MANAGE")
        )

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                AdminOperatorConsoleScreen(
                    adminUser = supportOnlyAdmin,
                    allUsers = emptyList(),
                    allItems = emptyList(),
                    pendingKycUsers = emptyList(),
                    scopedBookings = emptyList(),
                    allDisputes = emptyList(),
                    supportTickets = listOf(
                        SupportTicket(id = "t1", authorName = "Aarav", subject = "Delivery ETA", message = "Checking status", status = "OPEN")
                    ),
                    adminLogs = emptyList(),
                    notifications = emptyList(),
                    reviewsForItem = { emptyList() },
                    onLoadFinancialReport = { _, _ -> Result.failure(Exception("Forbidden")) },
                    onLoadAuditLogs = { _, _ -> Result.failure(Exception("Forbidden")) },
                    onApproveKyc = {},
                    onRejectKyc = { _, _ -> },
                    onRequestReKyc = { _, _ -> },
                    onSuspendUser = { _, _ -> },
                    onBanUser = { _, _ -> },
                    onReactivateUser = { _, _ -> },
                    onApproveItem = {},
                    onRejectItem = {},
                    onDeleteItem = {},
                    onResolveDisputeRecord = { _, _, _, _, _ -> Result.success(Unit) },
                    onUpdateSupportTicket = { _, _, _, _, _ -> Result.success(emptyMap()) },
                    onDeleteNotification = {},
                    onClearAllNotifications = {},
                    onUpdateProfile = { _, _, _, _, _, _, _, _ -> },
                    currentThemeMode = AppThemeMode.LIGHT,
                    onThemeModeChange = {},
                    onLogout = {}
                )
            }
        }

        // Permitted sections ARE displayed
        composeRule.onAllNodesWithText("Support Tickets").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Assigned Operational Scope: Bengaluru").assertIsDisplayed()

        // Unauthorized & Super Admin controls are NEVER exposed
        composeRule.onAllNodesWithText("Admin Directory & RBAC").assertCountEquals(0)
        composeRule.onAllNodesWithText("Platform Configuration").assertCountEquals(0)
        composeRule.onAllNodesWithText("Financial Summary").assertCountEquals(0)
        composeRule.onAllNodesWithText("Audit Activity").assertCountEquals(0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
    fun mobileLayoutRendersAdminOperatorConsoleCleanly() {
        val listingsAdmin = UserProfile(
            uid = "adm_inv_1",
            fullName = "Catalog Reviewer",
            email = "catalog@rentsphere.in",
            role = UserRole.ADMIN,
            adminLevel = "INVENTORY_MANAGER",
            assignedArea = "Mumbai",
            adminPermissions = listOf("LISTINGS_VIEW", "LISTINGS_MODERATE")
        )

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                AdminOperatorConsoleScreen(
                    adminUser = listingsAdmin,
                    allUsers = emptyList(),
                    allItems = listOf(
                        RentalItem(id = "i1", title = "DJI Mavic 3", isApprovedByAdmin = false)
                    ),
                    pendingKycUsers = emptyList(),
                    scopedBookings = emptyList(),
                    allDisputes = emptyList(),
                    supportTickets = emptyList(),
                    adminLogs = emptyList(),
                    notifications = emptyList(),
                    reviewsForItem = { emptyList() },
                    onLoadFinancialReport = { _, _ -> Result.failure(Exception("Forbidden")) },
                    onLoadAuditLogs = { _, _ -> Result.failure(Exception("Forbidden")) },
                    onApproveKyc = {},
                    onRejectKyc = { _, _ -> },
                    onRequestReKyc = { _, _ -> },
                    onSuspendUser = { _, _ -> },
                    onBanUser = { _, _ -> },
                    onReactivateUser = { _, _ -> },
                    onApproveItem = {},
                    onRejectItem = {},
                    onDeleteItem = {},
                    onResolveDisputeRecord = { _, _, _, _, _ -> Result.success(Unit) },
                    onUpdateSupportTicket = { _, _, _, _, _ -> Result.success(emptyMap()) },
                    onDeleteNotification = {},
                    onClearAllNotifications = {},
                    onUpdateProfile = { _, _, _, _, _, _, _, _ -> },
                    currentThemeMode = AppThemeMode.LIGHT,
                    onThemeModeChange = {},
                    onLogout = {}
                )
            }
        }

        composeRule.onNodeWithText("Assigned Operational Scope: Mumbai").assertIsDisplayed()
        composeRule.onAllNodesWithText("Listing Review Queue").onFirst().assertIsDisplayed()
    }

    @Test
    fun permissionMatrixEditorLocksSuperAdminReservedPermissions() {
        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    SaasPermissionMatrixEditor(
                        selectedPermissions = setOf("USERS_VIEW", "CONFIG_MANAGE"),
                        onTogglePermission = { _, _ -> }
                    )
                }
            }
        }
        composeRule.onNodeWithText("Users").assertIsDisplayed()
        composeRule.onNodeWithText("Manage Config (Super Admin Only)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Manage Admins (Super Admin Only)").performScrollTo().assertIsDisplayed()
    }
}
