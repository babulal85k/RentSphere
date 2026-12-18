package com.rentsphere.app.data.model

import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

enum class UserRole(val label: String) {
    TAKER("Taker (Rent Items)"),
    RENTER("Renter (List & Earn)"),
    ADMIN("Platform Admin"),
    SUPER_ADMIN("Super Super Admin (Master Root)")
}

object AdminPermission {
    const val FULL_ACCESS = "FULL_ACCESS"
    const val APPROVE_KYC = "APPROVE_KYC"
    const val RE_KYC = "RE_KYC"
    const val MODERATE_ITEMS = "MODERATE_ITEMS"
    const val BAN_USERS = "BAN_USERS"
    const val RESOLVE_DISPUTES = "RESOLVE_DISPUTES"

    val ALL = listOf(
        APPROVE_KYC to "Approve KYC Verifications",
        RE_KYC to "Request User Re-KYC",
        MODERATE_ITEMS to "Approve / Reject / Delete Items",
        BAN_USERS to "Ban / Unban Borrowers & Owners",
        RESOLVE_DISPUTES to "Arbitrate Escrow Disputes"
    )
}

object AdminSystemRole {
    const val SUPER_ADMIN = "super_admin"
    const val PLATFORM_ADMIN = "platform_admin"
    const val VENDOR_MANAGER = "vendor_manager"
    const val BOOKING_MANAGER = "booking_manager"
    const val FINANCE_MANAGER = "finance_manager"
    const val SUPPORT_MANAGER = "support_manager"
    const val TRUST_SAFETY_MANAGER = "trust_safety_manager"
    const val INVENTORY_MANAGER = "inventory_manager"
    const val SUPPORT_AGENT = "support_agent"
    const val VERIFICATION_OFFICER = "verification_officer"

    val ALL = listOf(
        PLATFORM_ADMIN to "Platform Admin (Operations)",
        VENDOR_MANAGER to "Vendor Manager (Vendor Operations)",
        BOOKING_MANAGER to "Booking Manager (Logistics & Orders)",
        FINANCE_MANAGER to "Finance Manager (Payouts & Ledger)",
        SUPPORT_MANAGER to "Support Manager (Customer Experience)",
        TRUST_SAFETY_MANAGER to "Trust & Safety Manager (Risk & Policy)",
        INVENTORY_MANAGER to "Inventory Manager (Catalog & Assets)",
        SUPPORT_AGENT to "Support Agent (Helpdesk)",
        VERIFICATION_OFFICER to "Verification Officer (KYC Compliance)"
    )
}

data class AdminPermissionDef(
    val code: String,
    val category: String,
    val name: String,
    val description: String
)

object AdminPermissionCatalog {
    val categories: List<String> = listOf(
        "Users", "Owners", "Listings", "Stores", "Bookings", "Payments",
        "Refunds", "Support", "Reports", "Configuration", "Administrators", "Security"
    )

    val all: List<AdminPermissionDef> = listOf(
        AdminPermissionDef("USERS_VIEW", "Users", "View Users", "View user profiles & history"),
        AdminPermissionDef("USERS_MANAGE", "Users", "Manage Users", "Suspend, ban, or reinstate users"),
        AdminPermissionDef("OWNERS_VIEW", "Owners", "View Owners", "View owner profiles & KYC"),
        AdminPermissionDef("OWNERS_VERIFY", "Owners", "Verify KYC", "Approve/reject KYC & Re-KYC"),
        AdminPermissionDef("LISTINGS_VIEW", "Listings", "View Listings", "Inspect listings & queues"),
        AdminPermissionDef("LISTINGS_MODERATE", "Listings", "Moderate Listings", "Approve, reject, suspend listings"),
        AdminPermissionDef("STORES_VIEW", "Stores", "View Stores", "View storefront directory"),
        AdminPermissionDef("STORES_MANAGE", "Stores", "Manage Stores", "Manage store & payout review"),
        AdminPermissionDef("BOOKINGS_VIEW", "Bookings", "View Bookings", "Search & investigate bookings"),
        AdminPermissionDef("BOOKINGS_MANAGE", "Bookings", "Manage Bookings", "Review cancellations & disputes"),
        AdminPermissionDef("PAYMENTS_VIEW", "Payments", "View Payments", "Inspect verified payment records"),
        AdminPermissionDef("REFUNDS_MANAGE", "Refunds", "Manage Refunds", "Initiate & reconcile refunds"),
        AdminPermissionDef("SUPPORT_VIEW", "Support", "View Support", "View tickets & complaints"),
        AdminPermissionDef("SUPPORT_MANAGE", "Support", "Manage Support", "Assign tickets, notes & disputes"),
        AdminPermissionDef("REPORTS_VIEW", "Reports", "View Reports", "View verified financial reports"),
        AdminPermissionDef("REPORTS_EXPORT", "Reports", "Export Reports", "Export verified report summaries"),
        AdminPermissionDef("CONFIG_VIEW", "Configuration", "View Config", "View platform fees & zones"),
        AdminPermissionDef("CONFIG_MANAGE", "Configuration", "Manage Config", "Edit fees, zones & policies (Super Admin)"),
        AdminPermissionDef("ADMINS_VIEW", "Administrators", "View Admins", "View admin directory & scopes"),
        AdminPermissionDef("ADMINS_MANAGE", "Administrators", "Manage Admins", "Invite, edit & suspend admins (Super Admin)"),
        AdminPermissionDef("SECURITY_AUDIT", "Security", "View Audit Logs", "Inspect immutable audit logs"),
        AdminPermissionDef("SECURITY_SESSIONS", "Security", "Manage Sessions", "Revoke active admin sessions")
    )

    private val legacyAliases: Map<String, Set<String>> = mapOf(
        "USERS_VIEW" to setOf("VIEW_DASHBOARD", "BAN_USERS"),
        "USERS_MANAGE" to setOf("BAN_USERS"),
        "OWNERS_VIEW" to setOf("MANAGE_VENDORS", "APPROVE_KYC", "VIEW_DASHBOARD"),
        "OWNERS_VERIFY" to setOf("APPROVE_KYC", "REQUEST_RE_KYC", "MANAGE_VENDORS"),
        "LISTINGS_VIEW" to setOf("MODERATE_INVENTORY", "MODERATE_ITEMS", "VIEW_DASHBOARD"),
        "LISTINGS_MODERATE" to setOf("MODERATE_INVENTORY", "MODERATE_ITEMS"),
        "STORES_VIEW" to setOf("MANAGE_VENDORS", "VIEW_DASHBOARD"),
        "STORES_MANAGE" to setOf("MANAGE_VENDORS"),
        "BOOKINGS_VIEW" to setOf("MANAGE_BOOKINGS", "OVERRIDE_BOOKING", "VIEW_DASHBOARD"),
        "BOOKINGS_MANAGE" to setOf("MANAGE_BOOKINGS", "OVERRIDE_BOOKING"),
        "PAYMENTS_VIEW" to setOf("MANAGE_FINANCE", "VIEW_COMMISSIONS", "REPORTS_VIEW"),
        "REFUNDS_MANAGE" to setOf("MANAGE_FINANCE", "PROCESS_PAYOUTS"),
        "SUPPORT_VIEW" to setOf("SUPPORT_TICKETS", "RESOLVE_DISPUTES"),
        "SUPPORT_MANAGE" to setOf("SUPPORT_TICKETS", "RESOLVE_DISPUTES"),
        "REPORTS_VIEW" to setOf("MANAGE_FINANCE", "VIEW_COMMISSIONS", "PAYMENTS_VIEW"),
        "REPORTS_EXPORT" to setOf("MANAGE_FINANCE", "REPORTS_VIEW"),
        "CONFIG_VIEW" to setOf("VIEW_DASHBOARD"),
        "CONFIG_MANAGE" to setOf("ALL_ACCESS"),
        "ADMINS_VIEW" to setOf("MANAGE_ADMINS", "ASSIGN_ROLES"),
        "ADMINS_MANAGE" to setOf("MANAGE_ADMINS", "ASSIGN_ROLES", "SUSPEND_ADMINS"),
        "SECURITY_AUDIT" to setOf("VIEW_AUDIT_LOGS"),
        "SECURITY_SESSIONS" to setOf("SUSPEND_ADMINS", "MANAGE_ADMINS")
    )

    fun hasPermission(user: UserProfile, required: String): Boolean {
        if (user.role == UserRole.SUPER_ADMIN) return true
        val held = user.adminPermissions.map { it.uppercase() }.toSet()
        if (held.contains("ALL_ACCESS") || held.contains(required.uppercase())) return true
        val aliases = legacyAliases[required.uppercase()].orEmpty()
        return held.any { it in aliases }
    }

    fun hasAnyPermission(user: UserProfile, vararg required: String): Boolean {
        return required.any { hasPermission(user, it) }
    }
}

@IgnoreExtraProperties
data class AdminUserRecord(
    val uid: String = "",
    val email: String = "",
    val fullName: String = "",
    val role: String = AdminSystemRole.PLATFORM_ADMIN,
    val department: String = "Operations",
    val assignedArea: String = "",
    val permissions: List<String> = emptyList(),
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED
    val mfaEnrolled: Boolean = false,
    val sessionRevokedAt: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastLoginAt: Long = 0L,
    val createdBy: String = ""
) {
    @get:Exclude
    val isSuspended: Boolean
        get() = status.equals("SUSPENDED", ignoreCase = true)

    @get:Exclude
    val isSuperAdmin: Boolean
        get() = role == AdminSystemRole.SUPER_ADMIN
}

@IgnoreExtraProperties
data class AdminDashboardStats(
    val totalVendors: Int = 0,
    val totalCustomers: Int = 0,
    val totalStores: Int = 0,
    val activeListings: Int = 0,
    val pendingListings: Int = 0,
    val totalBookings: Int = 0,
    val activeBookings: Int = 0,
    val bookingStatusBreakdown: Map<String, Int> = emptyMap(),
    val pendingVendorApprovals: Int = 0,
    val totalPlatformCommission: Int = 0,
    val grossBookingVolumePaise: Long = 0L,
    val platformRevenuePaise: Long = 0L,
    val totalRefundedPaise: Long = 0L,
    val pendingPaymentsCount: Int = 0,
    val pendingPayouts: Int = 0,
    val openDisputes: Int = 0,
    val openSupportTickets: Int = 0,
    val securityAlertsCount: Int = 0,
    val periodStartMs: Long = 0L,
    val periodEndMs: Long = 0L,
    val retrievedAt: Long = System.currentTimeMillis()
)

@IgnoreExtraProperties
data class PlatformAccountRecord(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val accountType: String = "customer", // customer, vendor, admin, staff
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED, BANNED, DELETION_PENDING, DELETED
    val kycStatus: String = "NOT_SUBMITTED",
    val kycVerified: Boolean = false,
    val role: String = "TAKER",
    val city: String = "Bengaluru",
    val state: String = "Karnataka",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastLoginAt: Long = 0L,
    val isBanned: Boolean = false,
    val banReason: String = "",
    val suspensionReason: String = ""
) {
    @get:Exclude
    val isSuspended: Boolean
        get() = status.equals("SUSPENDED", ignoreCase = true)

    @get:Exclude
    val isBannedAccount: Boolean
        get() = status.equals("BANNED", ignoreCase = true) || isBanned

    @get:Exclude
    val isDeletedAccount: Boolean
        get() = status.equals("DELETED", ignoreCase = true) || status.equals("DELETION_PENDING", ignoreCase = true)

    @get:Exclude
    val isPlatformAdmin: Boolean
        get() = accountType == "admin" || role.contains("admin", ignoreCase = true)
}

@IgnoreExtraProperties
data class PlatformAccountDetails(
    val summary: PlatformAccountRecord = PlatformAccountRecord(),
    val authDisabled: Boolean = false,
    val emailVerified: Boolean = false,
    val customClaims: Map<String, Any> = emptyMap(),
    val activeListingsCount: Int = 0,
    val activeBookingsCount: Int = 0,
    val adminLevel: String = "",
    val adminPermissions: List<String> = emptyList(),
    val deletionState: String = ""
)


enum class GeoScope(
    val title: String,
    val subtitle: String,
    val maxDistanceKm: Double,
    val logisticsFeeInr: Int
) {
    HYPER_LOCAL("Hyper-Local", "Within 5 km • Same-day pickup", 5.0, 0),
    CITY_WIDE("City-Wide", "Within 40 km • Local courier", 40.0, 149),
    STATE_LEVEL("State-Level", "Within 500 km • Next-day road", 500.0, 399),
    NATIONAL("National", "Pan-India • Insured air express", 3500.0, 799)
}

enum class BookingStatus(val displayTitle: String) {
    PENDING_PAYMENT("Awaiting Payment"),
    PENDING_APPROVAL("Pending Approval"),
    APPROVED_AWAITING_PICKUP("Approved • Ready for Pickup"),
    READY_FOR_HANDOVER("Ready for Handover"),
    ACTIVE_IN_USE("Active • In Use"),
    RETURN_REQUESTED("Return Requested"),
    RETURN_SCHEDULED("Return Scheduled"),
    RETURN_IN_TRANSIT("Return In Transit"),
    RETURN_RECEIVED("Return Received"),
    RETURN_INSPECTION_PENDING("Inspection Pending"),
    RETURN_INSPECTED("Return Inspected"),
    DISPUTED("In Dispute Arbitration"),
    DEPOSIT_SETTLEMENT_PENDING("Deposit Settlement Pending"),
    COMPLETED("Completed"),
    COMPLETED_RETURNED("Completed • Returned"), // Legacy compatibility
    DECLINED("Declined & Refunded"),
    CANCELLED("Cancelled"),
    PAYMENT_FAILED("Payment Failed"),
    EXPIRED("Expired");

    @get:Exclude
    val isCompletedState: Boolean
        get() = this == COMPLETED || this == COMPLETED_RETURNED
}

enum class RentalDurationMode(val title: String) {
    FIXED_DATE_TIME("Exact Date & Time"),
    TWENTY_FOUR_HOUR_PERIODS("24-Hour Periods")
}

enum class ReturnMethod(val title: String, val description: String) {
    VENDOR_PICKUP("Vendor Pickup", "Vendor retrieves item directly from customer location"),
    RENTSPHERE_PICKUP("RentSphere Fleet Pickup", "RentSphere logistics rider collects the item"),
    CUSTOMER_DROP_OFF("Customer Drop-off", "Customer returns the item to vendor's store or designated hub")
}

enum class ReturnInspectionCondition(val title: String, val description: String) {
    SAME_CONDITION("Same Condition", "Item returned in pristine condition as handed over"),
    NORMAL_WEAR("Normal Wear & Tear", "Minor expected signs of use; zero damage deduction applied"),
    MINOR_DAMAGE("Minor Damage", "Superficial scratches/scuffs; claim opened with photo proof"),
    MAJOR_DAMAGE("Major Damage", "Structural or functional defects; full claim opened"),
    MISSING_PARTS("Missing Parts / Accessories", "Cable, charger or accessory missing; replacement deduction")
}

enum class PaymentMethod(val id: String, val title: String, val description: String) {
    CASH_ON_DELIVERY("CASH_ON_DELIVERY", "Cash on Delivery", "Pay cash directly at confirmed handover; collection & settlement tracked separately"),
    ONLINE_ESCROW("ONLINE_ESCROW", "Online Payment (UPI / Card)", "Verified payment gateway checkout; deposits refunded per return inspection")
}

@IgnoreExtraProperties
data class ProductRentalSettings(
    val supportedDurationModes: List<String> = listOf("fixed_date_time", "twenty_four_hour_periods"),
    val defaultDurationMode: String = "twenty_four_hour_periods",
    val minimumDurationHours: Int = 24,
    val maximumDurationHours: Int = 720,
    val minimumPeriods: Int = 1,
    val maximumPeriods: Int = 30,
    val bufferHours: Int = 12,
    val minimumAdvanceBookingHours: Int = 0,
    val maximumAdvanceBookingDays: Int = 90
)

@IgnoreExtraProperties
data class BookingPricingSnapshot(
    val durationMode: String = "twenty_four_hour_periods",
    val agreedDurationMs: Long = 0L,
    val numberOfPeriods: Int = 1,
    val rentalChargePaise: Long = 0L,
    val securityDepositPaise: Long = 0L,
    val deliveryFeePaise: Long = 0L,
    val taxesPaise: Long = 0L,
    val discountsPaise: Long = 0L,
    val grandTotalPaise: Long = 0L,
    val platformCommissionPaise: Long = 0L,
    val currency: String = "INR",
    val calculatedAt: Long = 0L,
    // Legacy compatibility aliases for reading older snapshots
    val rentalDurationMode: String = "",
    val taxPaise: Long = 0L,
    val discountPaise: Long = 0L,
    val totalAmountPaise: Long = 0L
) {
    @get:Exclude
    val effectiveTaxesPaise: Long get() = if (taxesPaise > 0L) taxesPaise else taxPaise
    @get:Exclude
    val effectiveDiscountsPaise: Long get() = if (discountsPaise > 0L) discountsPaise else discountPaise
    @get:Exclude
    val effectiveGrandTotalPaise: Long get() = if (grandTotalPaise > 0L) grandTotalPaise else totalAmountPaise
    @get:Exclude
    val rentalChargeInr: Double get() = rentalChargePaise / 100.0
    @get:Exclude
    val securityDepositInr: Double get() = securityDepositPaise / 100.0
    @get:Exclude
    val deliveryFeeInr: Double get() = deliveryFeePaise / 100.0
    @get:Exclude
    val taxInr: Double get() = effectiveTaxesPaise / 100.0
    @get:Exclude
    val discountInr: Double get() = effectiveDiscountsPaise / 100.0
    @get:Exclude
    val totalAmountInr: Double get() = effectiveGrandTotalPaise / 100.0
}

@IgnoreExtraProperties
data class HandoverRecord(
    val id: String = "",
    val bookingId: String = "",
    val vendorId: String = "",
    val customerId: String = "",
    val handoverType: String = "vendor_delivery",
    val verifiedBy: String = "",
    val qrVerified: Boolean = false,
    val otpVerified: Boolean = false,
    val customerConfirmed: Boolean = false,
    val handoverAt: Long = 0L,
    val productCondition: String = "",
    val accessories: List<String> = emptyList(),
    val evidenceImages: List<String> = emptyList(),
    val serialNumber: String = "",
    val notes: String = "",
    val status: String = "completed",
    val createdAt: Long = 0L
)

@IgnoreExtraProperties
data class ReturnRequest(
    val id: String = "",
    val bookingId: String = "",
    val customerId: String = "",
    val vendorId: String = "",
    val returnMethod: String = "vendor_pickup",
    val requestedDate: String = "",
    val requestedTimeSlot: String = "",
    val pickupLocation: String = "",
    val customerNotes: String = "",
    val assignedStaffId: String = "",
    val assignedStaffName: String = "",
    val status: String = "PENDING", // PENDING, APPROVED, SCHEDULED, IN_TRANSIT, RECEIVED, INSPECTED, COMPLETED
    val createdAt: Long = System.currentTimeMillis(),
    val approvedAt: Long = 0L,
    val scheduledAt: Long = 0L,
    val returnReceivedAt: Long = 0L,
    val responsibleDelayParty: String = ""
)

@IgnoreExtraProperties
data class ReturnInspection(
    val id: String = "",
    val bookingId: String = "",
    val returnRequestId: String = "",
    val inspectedBy: String = "",
    val condition: String = "same_condition",
    val evidenceImages: List<String> = emptyList(),
    val missingAccessories: List<String> = emptyList(),
    val vendorNotes: String = "",
    val claimAmountPaise: Long = 0L,
    val status: String = "PASSED", // PASSED, CLAIM_OPENED, DISPUTED, RESOLVED
    val inspectedAt: Long = System.currentTimeMillis()
)

@IgnoreExtraProperties
data class DamageClaim(
    val claimId: String = "",
    val bookingId: String = "",
    val customerId: String = "",
    val vendorId: String = "",
    val amountPaise: Long = 0L,
    val reason: String = "",
    val evidenceUrls: List<String> = emptyList(),
    val status: String = "OPEN", // OPEN, RESOLVED, DISPUTED, REJECTED
    val resolutionNotes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

enum class DeliveryPartner(
    val displayName: String,
    val serviceSpeed: String,
    val trackingPrefix: String
) {
    BLUEDART_AIR("Blue Dart Aviation", "1-2 Business Days • Insured Air", "BD-AIR"),
    DELHIVERY_EXPRESS("Delhivery Express", "2-3 Business Days • Surface Tracked", "DLV-EXP"),
    DTDC_SECURE("DTDC Secure Gold", "2-4 Business Days • High Value", "DTDC-SEC"),
    SHADOWFAX_LOCAL("Shadowfax Hyper", "Same-Day • Local Courier", "SFX-LOC"),
    SPEED_POST("India Post Speed Post", "3-5 Business Days • Pan-India", "SP-IND")
}

sealed interface RentSphereAuthState {
    data object Loading : RentSphereAuthState
    data object Unauthenticated : RentSphereAuthState
    data class Authenticated(val user: UserProfile) : RentSphereAuthState
    data class ProfileIncomplete(val uid: String, val email: String?, val phoneNumber: String?) : RentSphereAuthState
    data class AccountSuspended(val user: UserProfile, val reason: String) : RentSphereAuthState
    data class AuthenticationError(val message: String) : RentSphereAuthState
}

@IgnoreExtraProperties
data class UserProfile(
    val uid: String = "",
    val fullName: String = "",
    val phoneOrEmail: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val photoUrl: String = "",
    val accountType: String = "customer", // customer (TAKER), vendor (RENTER), admin
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED
    val preferredLanguage: String = "en",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val role: UserRole = UserRole.TAKER,
    val activeRole: String = "",
    val borrowerEnabled: Boolean = true,
    val renterEnabled: Boolean = false,
    val pinCode: String = "",
    val district: String = "",
    val city: String = "",
    val state: String = "",
    val address: String = "",
    val bio: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val kycVerified: Boolean = false,
    val kycStatus: String = "NOT_SUBMITTED", // NOT_SUBMITTED, PENDING, VERIFIED, REJECTED
    val kycDocumentType: String = "", // Aadhaar, PAN, Passport, Driving License
    val kycDocumentNumber: String = "",
    val kycDocumentNumberMasked: String = "",
    val kycSubmissionId: String = "",
    val kycReviewedAt: Long = 0L,
    val kycDocumentStoragePath: String = "",
    val kycDocumentImageUrl: String = "",
    val kycSubmittedTimestamp: Long = 0L,
    val kycRejectionReason: String = "",
    val deletionState: String = "",
    val deletionRequestId: String = "",
    val retentionPolicySummary: String = "",
    val isBanned: Boolean = false,
    val banReason: String = "",
    val borrowerPermissions: List<String> = emptyList(),
    val renterPermissions: List<String> = emptyList(),
    val notificationPreferences: Map<String, Boolean> = mapOf(
        "booked" to true,
        "approved" to true,
        "delivered" to true,
        "rejected" to true
    ),
    val adminPermissions: List<String> = emptyList(),
    val adminLevel: String = "LEVEL_1", // LEVEL_1, LEVEL_2, FULL_OPERATIONS, MASTER_ROOT
    val assignedArea: String = "", // Assigned Geographic Jurisdiction set by Super Super Admin
    val payoutOnboardingStatus: String = "NOT_SUBMITTED",
    val payoutAccountHolderName: String = "",
    val payoutBankSummary: String = "",
    val linkedPayoutAccountId: String = "",
    val payoutRejectionReason: String = ""
) {
    @get:Exclude
    val maskedKycNumber: String
        get() {
            val raw = kycDocumentNumberMasked.ifBlank { kycDocumentNumber }.replace(" ", "").trim()
            if (raw.isBlank()) return ""
            if (raw.contains("X", ignoreCase = true) || raw.contains("*")) return raw
            val clean = raw.replace("-", "")
            if (clean.length <= 4) return "XXXX"
            return "X".repeat(clean.length - 4) + clean.takeLast(4)
        }

    @get:Exclude
    val isGuest: Boolean
        get() = uid.isBlank()

    @get:Exclude
    val effectiveRole: UserRole
        get() = when {
            role == UserRole.SUPER_ADMIN -> UserRole.SUPER_ADMIN
            role == UserRole.ADMIN -> UserRole.ADMIN
            activeRole.equals("RENTER", ignoreCase = true) || activeRole.equals("OWNER", ignoreCase = true) -> UserRole.RENTER
            activeRole.equals("TAKER", ignoreCase = true) || activeRole.equals("BORROWER", ignoreCase = true) -> UserRole.TAKER
            else -> role
        }

    fun notificationPref(key: String, defaultValue: Boolean = true): Boolean =
        notificationPreferences[key] ?: defaultValue

    @get:Exclude
    val effectiveEmail: String
        get() = email.trim().ifBlank { if (phoneOrEmail.contains("@")) phoneOrEmail.trim() else "" }

    @get:Exclude
    val effectivePhone: String
        get() = phoneNumber.trim().ifBlank { if (!phoneOrEmail.contains("@")) phoneOrEmail.trim() else "" }

    @get:Exclude
    val effectiveIdentifier: String
        get() = phoneOrEmail.trim().ifBlank { effectiveEmail.ifBlank { effectivePhone } }

    @get:Exclude
    val isDeactivated: Boolean
        get() = status.equals("INACTIVE", ignoreCase = true) || status.equals("DELETED", ignoreCase = true)

    @get:Exclude
    val isAccountSuspended: Boolean
        get() = isBanned || status.equals("SUSPENDED", ignoreCase = true) || isDeactivated

    @get:Exclude
    val effectiveAdminArea: String
        get() = assignedArea.trim().ifBlank { city.trim().ifBlank { state.trim().ifBlank { "Unassigned" } } }

    @get:Exclude
    val isSuperAdmin: Boolean
        get() = role == UserRole.SUPER_ADMIN

    @get:Exclude
    val isAdminOrSuper: Boolean
        get() = role == UserRole.ADMIN || role == UserRole.SUPER_ADMIN

    @get:Exclude
    val isActuallyVerified: Boolean
        get() = role == UserRole.ADMIN || role == UserRole.SUPER_ADMIN || (kycVerified && kycStatus == "VERIFIED")

    @get:Exclude
    val isKycVerified: Boolean
        get() = isActuallyVerified

    @get:Exclude
    val isReKycRequired: Boolean
        get() = kycStatus == "RE_KYC_REQUIRED"

    fun canPerform(permission: String): Boolean {
        if (role == UserRole.SUPER_ADMIN) return true
        if (role != UserRole.ADMIN) return false
        if (adminPermissions.isEmpty() || adminPermissions.contains(AdminPermission.FULL_ACCESS)) return true
        return adminPermissions.contains(permission)
    }

    fun isInAdminArea(admin: UserProfile): Boolean {
        if (admin.role == UserRole.SUPER_ADMIN || admin.isSuperAdmin || admin.adminLevel == "MASTER_ROOT") {
            return true
        }
        val targetArea = admin.effectiveAdminArea.trim()
        if (targetArea.isBlank() ||
            targetArea.equals("ALL", ignoreCase = true) ||
            targetArea.equals("NATIONAL", ignoreCase = true) ||
            targetArea.equals("GLOBAL", ignoreCase = true) ||
            targetArea.equals("Unassigned", ignoreCase = true)
        ) {
            return true
        }

        val uCity = this.city.trim()
        val uState = this.state.trim()

        if (uCity.isNotBlank() && (uCity.equals(targetArea, ignoreCase = true) || targetArea.contains(uCity, ignoreCase = true) || uCity.contains(targetArea, ignoreCase = true))) {
            return true
        }
        if (uState.isNotBlank() && (uState.equals(targetArea, ignoreCase = true) || targetArea.contains(uState, ignoreCase = true) || uState.contains(targetArea, ignoreCase = true))) {
            return true
        }

        val areaDelimiters = Regex("[,/\\-;\\s]+")
        val areaWords = targetArea.split(areaDelimiters).map { it.lowercase().trim() }.filter { it.length >= 3 }
        val userWords = (uCity.split(areaDelimiters) + uState.split(areaDelimiters)).map { it.lowercase().trim() }.filter { it.length >= 3 }

        return areaWords.any { aWord -> userWords.any { uWord -> aWord == uWord || aWord.contains(uWord) || uWord.contains(aWord) } }
    }

    companion object {
        fun guest(): UserProfile = UserProfile(
            uid = "",
            fullName = "Guest Visitor",
            role = UserRole.TAKER,
            activeRole = "TAKER",
            borrowerEnabled = true,
            renterEnabled = false
        )
    }
}

@IgnoreExtraProperties
data class AdminActivityLog(
    val id: String = "",
    val adminId: String = "",
    val adminName: String = "",
    val adminEmail: String = "",
    val adminRole: String = "ADMIN", // ADMIN, SUPER_ADMIN
    val action: String = "", // APPROVE_KYC, RE_KYC_REQUEST, BAN_USER, UNBAN_USER, APPROVE_ITEM, REJECT_ITEM, DELETE_ITEM, RESOLVE_DISPUTE, UPDATE_ADMIN_PERMISSIONS, BAN_ADMIN, UNBAN_ADMIN, PROMOTE_ADMIN, DEMOTE_ADMIN
    val targetId: String = "",
    val targetName: String = "",
    val targetType: String = "", // USER, ITEM, BOOKING, ADMIN
    val details: String = "",
    val timestamp: Long = System.currentTimeMillis()
) {
    @get:Exclude
    val formattedTimestamp: String
        get() {
            val sdf = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }
}

@IgnoreExtraProperties
data class RentalItem(
    val id: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val ownerEmail: String = "",
    val title: String = "",
    val category: String = "Electronics",
    val brand: String = "",
    val model: String = "",
    val condition: String = "GOOD",
    val description: String = "",
    val pricingUnit: String = "PER_DAY",
    val dailyRateInr: Int = 0,
    val dailyRatePaise: Long = 0L,
    val securityDepositInr: Int = 0,
    val securityDepositPaise: Long = 0L,
    val city: String = "",
    val state: String = "",
    val pinCode: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val maxSupportedScope: GeoScope = GeoScope.CITY_WIDE,
    val isAvailable: Boolean = false,
    val isApprovedByAdmin: Boolean = false,
    val moderationStatus: String = "",
    val moderationReason: String = "",
    val rating: Double = 4.8,
    val reviewCount: Int = 5,
    val imageUrl: String = "",
    val imageUrls: List<String> = emptyList(),
    val thumbnailUrl: String = "",
    val thumbnailUrls: List<String> = emptyList(),
    val detailImageUrl: String = "",
    val recentConditionImageUrl: String = "",
    val recentConditionTimestamp: Long = 0L,
    val rentalSettings: ProductRentalSettings? = null,
    // Inventory Management (Server Authority)
    val totalStock: Int = 1,
    val reservedStock: Int = 0,
    val activeRentalStock: Int = 0,
    val underMaintenanceStock: Int = 0,
    val damagedUnavailableStock: Int = 0,
    val availableStock: Int = 1,
    val inventoryLocation: String = "",
    val inventoryStatus: String = "ACTIVE", // ACTIVE, INACTIVE, ARCHIVED
    // Delivery & Coverage Controls
    val allowCustomerPickup: Boolean = true,
    val allowVendorDelivery: Boolean = true,
    val allowCourierDelivery: Boolean = true,
    val maxVendorDeliveryDistanceKm: Double = 25.0,
    val vendorDeliveryFeeInr: Int = 99,
    val freeDeliveryThresholdInr: Int = 1500,
    val estimatedDeliveryHours: Int = 24,
    val pickupAddress: String = "",
    val pickupPinCode: String = "",
    val deliveryRestrictions: List<String> = emptyList(),
    val serviceablePinCodes: List<String> = emptyList(),
    val serviceableDistricts: List<String> = emptyList(),
    val serviceableStates: List<String> = emptyList(),
    val allowDistrictWideDelivery: Boolean = false,
    val allowStateWideDelivery: Boolean = false,
    val supportedReturnMethods: List<String> = listOf("VENDOR_PICKUP", "CUSTOMER_DROP_OFF"),
    val cancellationPolicy: String = "Flexible: Free cancellation 24h before handover",
    val damagePolicy: String = "Refundable security deposit covers verified physical damage",
    val suspendedBy: String = "",
    val suspendedReason: String = "",
    val suspendedAt: Long = 0L,
    val archivedBy: String = "",
    val archivedReason: String = "",
    val archivedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    @get:Exclude
    val effectiveModerationStatus: String
        get() = when {
            moderationStatus.equals("ARCHIVED", ignoreCase = true) ||
                inventoryStatus.equals("ARCHIVED", ignoreCase = true) -> "ARCHIVED"
            moderationStatus.equals("SUSPENDED", ignoreCase = true) -> "SUSPENDED"
            moderationStatus.isNotBlank() -> moderationStatus.uppercase(Locale.US)
            isApprovedByAdmin -> "APPROVED"
            else -> "PENDING_REVIEW"
        }

    @get:Exclude
    val isSuspendedListing: Boolean
        get() = effectiveModerationStatus == "SUSPENDED"

    @get:Exclude
    val isArchivedListing: Boolean
        get() = effectiveModerationStatus == "ARCHIVED"

    @get:Exclude
    val lifecycleBadgeLabel: String
        get() = when (effectiveModerationStatus) {
            "APPROVED" -> if (isApprovedByAdmin) "Approved" else "Pending Review"
            "SUSPENDED" -> "Suspended"
            "ARCHIVED" -> "Archived"
            "REJECTED" -> "Rejected"
            "CHANGES_REQUESTED" -> "Changes Requested"
            else -> "Pending Review"
        }

    @get:Exclude
    val usableStock: Int
        get() = maxOf(0, totalStock - reservedStock - activeRentalStock - underMaintenanceStock - damagedUnavailableStock)

    @get:Exclude
    val isStockAvailable: Boolean
        get() = isAvailable && isApprovedByAdmin &&
            effectiveModerationStatus.equals("APPROVED", ignoreCase = true) &&
            inventoryStatus.equals("ACTIVE", ignoreCase = true) &&
            usableStock > 0

    fun calculateAvailableQuantity(activeCommittedQuantity: Int): Int {
        return maxOf(0, usableStock - activeCommittedQuantity)
    }

    fun allDisplayImages(): List<String> {
        val list = mutableListOf<String>()
        if (recentConditionImageUrl.isNotBlank()) list.add(recentConditionImageUrl)
        if (imageUrl.isNotBlank() && imageUrl != recentConditionImageUrl) list.add(imageUrl)
        list.addAll(imageUrls.filter { it.isNotBlank() && it != imageUrl && it != recentConditionImageUrl })
        return list
    }

    /**
     * Preferred lightweight thumbnail URL for 2-column marketplace grid cards and shelves.
     * Uses backend/client-generated WebP thumbnail when available, falling back seamlessly
     * to existing primary listing URLs so legacy listings stay 100% compatible.
     */
    fun bestGridThumbnailUrl(): String {
        if (thumbnailUrl.isNotBlank()) return thumbnailUrl
        val firstThumb = thumbnailUrls.firstOrNull { it.isNotBlank() }
        if (!firstThumb.isNullOrBlank()) return firstThumb
        if (recentConditionImageUrl.isNotBlank()) return recentConditionImageUrl
        if (imageUrl.isNotBlank()) return imageUrl
        return imageUrls.firstOrNull { it.isNotBlank() }.orEmpty()
    }

    /**
     * Preferred medium-resolution URL for Product Detail hero previews, preserving
     * full original imageUrls for ProductPhotoGalleryViewer inspection zoom.
     */
    fun bestDetailPrimaryUrl(): String {
        if (detailImageUrl.isNotBlank()) return detailImageUrl
        return allDisplayImages().firstOrNull().orEmpty()
    }

    fun isInAdminArea(admin: UserProfile): Boolean {
        if (admin.role == UserRole.SUPER_ADMIN || admin.isSuperAdmin || admin.adminLevel == "MASTER_ROOT") {
            return true
        }
        val targetArea = admin.effectiveAdminArea.trim()
        if (targetArea.isBlank() ||
            targetArea.equals("ALL", ignoreCase = true) ||
            targetArea.equals("NATIONAL", ignoreCase = true) ||
            targetArea.equals("GLOBAL", ignoreCase = true) ||
            targetArea.equals("Unassigned", ignoreCase = true)
        ) {
            return true
        }
        val itemCity = this.city.trim()
        if (itemCity.isNotBlank() && (itemCity.equals(targetArea, ignoreCase = true) || targetArea.contains(itemCity, ignoreCase = true) || itemCity.contains(targetArea, ignoreCase = true))) {
            return true
        }
        val areaDelimiters = Regex("[,/\\-;\\s]+")
        val areaWords = targetArea.split(areaDelimiters).map { it.lowercase().trim() }.filter { it.length >= 3 }
        val itemWords = itemCity.split(areaDelimiters).map { it.lowercase().trim() }.filter { it.length >= 3 }
        return areaWords.any { aWord -> itemWords.any { iWord -> aWord == iWord || aWord.contains(iWord) || iWord.contains(aWord) } }
    }
}

/**
 * Server-authoritative listing lifecycle & deletion eligibility summary.
 * Contains privacy-safe aggregate counts only (zero other-user PII).
 */
data class ListingLifecycleSummary(
    val itemId: String = "",
    val activeBookingsCount: Int = 0,
    val pendingRequestsCount: Int = 0,
    val completedBookingsCount: Int = 0,
    val openDisputesCount: Int = 0,
    val outstandingPaymentsCount: Int = 0,
    val outstandingDepositsCount: Int = 0,
    val outstandingSettlementsCount: Int = 0,
    val legalRetentionRecordsCount: Int = 0,
    val totalBookingsCount: Int = 0,
    val canPermanentlyDelete: Boolean = false,
    val recommendedAction: String = "SUSPEND", // DELETE, SUSPEND, ARCHIVE
    val summaryReason: String = ""
) {
    val totalOutstandingFinancialCount: Int
        get() = outstandingSettlementsCount + outstandingPaymentsCount + outstandingDepositsCount
}

class ListingDeletionBlockedException(
    message: String,
    val summary: ListingLifecycleSummary
) : Exception(message)

/**
 * Explicit real-time bookings stream state so Firestore errors and permission denials
 * are surfaced honestly to the UI rather than silently collapsed into empty lists.
 */
data class BookingsStreamState(
    val bookings: List<BookingRequest> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isPermissionDenied: Boolean = false
)

@IgnoreExtraProperties
data class BookingRequest(
    val id: String = "",
    val itemId: String = "",
    val itemTitle: String = "",
    val takerId: String = "",
    val takerName: String = "",
    val takerEmail: String = "",
    val ownerId: String = "",
    val ownerEmail: String = "",
    val selectedScope: GeoScope = GeoScope.HYPER_LOCAL,
    val durationDays: Int = 1,
    val rentalSubtotalInr: Int = 0,
    val damageShieldInr: Int = 0,
    val logisticsFeeInr: Int = 0,
    val refundableDepositInr: Int = 0,
    val status: BookingStatus = BookingStatus.PENDING_APPROVAL,
    val handoverRecordId: String? = null,
    val deliveryPartner: DeliveryPartner? = null,
    val trackingNumber: String? = null,
    val returnDeliveryPartner: DeliveryPartner? = null,
    val returnTrackingNumber: String? = null,
    val startDateDelayDays: Int = 0,
    val extendedDays: Int = 0,
    val rentalStartTimestamp: Long = 0L,
    val rentalEndTimestamp: Long = 0L,
    val isEarlyReturnRequested: Boolean = false,
    val earlyReturnNotes: String = "",
    val returnProofImageUrl: String? = null,
    val isRecentPhotoRequested: Boolean = false,
    val recentConditionImageUrl: String? = null,
    val declineReason: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val durationMode: String = "TWENTY_FOUR_HOUR_PERIODS",
    val numberOfPeriods: Int = 1,
    val requestedStartTimestamp: Long = 0L,
    val requestedEndTimestamp: Long = 0L,
    val agreedDurationMs: Long = 0L,
    val actualHandoverAt: Long = 0L,
    val rentalDueAt: Long = 0L,
    val rentalStartedAt: Long = 0L,
    val actualRentalDurationMs: Long = 0L,
    val returnReceivedAt: Long = 0L,
    val overdueDurationMs: Long = 0L,
    val lateFeePaise: Long = 0L,
    val responsibleDelayParty: String = "NONE",
    val pricingSnapshot: BookingPricingSnapshot? = null,
    val returnMethod: String = "VENDOR_PICKUP",
    val returnStatus: String = "NOT_REQUESTED",
    val paymentMethod: String = "CASH_ON_DELIVERY",
    val quantity: Int = 1,
    val checkoutId: String? = null,
    val paymentStatus: String = "PENDING",
    val paymentId: String? = null,
    val deliveryMethod: String = "VENDOR_DELIVERY",
    val deliveryAddress: String = "",
    val destinationPinCode: String? = null,
    val activeReturnRequestId: String? = null,
    val cancellationReason: String = "",
    val deliveryTrackingStatus: String = "",
    val trackingSource: String = "",
    val deliveryProofImageUrl: String? = null,
    val deliveryFailureReason: String = "",
    val deliveryNotes: String = "",
    val deliveryUpdatedAt: Long = 0L,
    val reservationId: String = "",
    val reservationExpiresAt: Long = 0L,
    val handoverChallengeToken: String? = null
) {
    @get:Exclude
    val isCashOnDelivery: Boolean
        get() = paymentMethod == "CASH_ON_DELIVERY" || (selectedScope == GeoScope.HYPER_LOCAL && paymentMethod != "ONLINE_ESCROW")
    @get:Exclude
    val totalEffectiveDays: Int
        get() = durationDays + extendedDays

    @get:Exclude
    val grandTotalInr: Int
        get() = if (pricingSnapshot != null && pricingSnapshot.effectiveGrandTotalPaise > 0L) {
            (pricingSnapshot.effectiveGrandTotalPaise / 100L).toInt()
        } else {
            rentalSubtotalInr + damageShieldInr + logisticsFeeInr + refundableDepositInr
        }

    @get:Exclude
    val formattedBookingDate: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(createdAt))

    @get:Exclude
    val formattedStartDate: String
        get() {
            val startMillis = when {
                actualHandoverAt > 0L -> actualHandoverAt
                rentalStartTimestamp > 0L -> rentalStartTimestamp
                requestedStartTimestamp > 0L -> requestedStartTimestamp
                else -> createdAt + (startDateDelayDays * 24L * 3600L * 1000L)
            }
            return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(startMillis))
        }

    @get:Exclude
    val computedEndTimestamp: Long
        get() {
            if (rentalDueAt > 0L) return rentalDueAt
            val baseStart = if (rentalStartTimestamp > 0L) {
                rentalStartTimestamp
            } else {
                createdAt + (startDateDelayDays * 24L * 3600L * 1000L)
            }
            return if (rentalEndTimestamp > 0L) {
                rentalEndTimestamp
            } else {
                baseStart + (totalEffectiveDays * 24L * 3600L * 1000L)
            }
        }

    @get:Exclude
    val formattedEndDate: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(computedEndTimestamp))

    @get:Exclude
    val isHandoverCompleted: Boolean
        get() = actualHandoverAt > 0L

    @get:Exclude
    val isReturnReceived: Boolean
        get() = returnReceivedAt > 0L

    @get:Exclude
    val isOverdue: Boolean
        get() = rentalDueAt > 0L && returnReceivedAt == 0L && System.currentTimeMillis() > rentalDueAt

    /** Returns formatted remaining time string (e.g., "2d 5h remaining" or "Rental period expired") */
    fun remainingTimeText(currentMillis: Long = System.currentTimeMillis()): String {
        val diff = computedEndTimestamp - currentMillis
        if (diff <= 0) return "Rental period concluded"
        val totalHours = diff / (1000L * 3600L)
        val days = totalHours / 24L
        val hours = totalHours % 24L
        val mins = (diff / (1000L * 60L)) % 60L
        return when {
            days > 0 -> "${days}d ${hours}h remaining"
            hours > 0 -> "${hours}h ${mins}m remaining"
            else -> "${mins}m remaining"
        }
    }

    /** Returns fractional progress 0.0 to 1.0 of elapsed rental duration */
    fun progressFraction(currentMillis: Long = System.currentTimeMillis()): Float {
        val startMillis = when {
            actualHandoverAt > 0L -> actualHandoverAt
            rentalStartTimestamp > 0L -> rentalStartTimestamp
            else -> createdAt
        }
        val endMillis = computedEndTimestamp
        if (endMillis <= startMillis) return 1f
        val elapsed = currentMillis - startMillis
        return (elapsed.toFloat() / (endMillis - startMillis).toFloat()).coerceIn(0f, 1f)
    }
}

@IgnoreExtraProperties
data class PaymentRecord(
    val id: String = "",
    val bookingId: String = "",
    val takerId: String = "",
    val ownerId: String = "",
    val provider: String = "RAZORPAY",
    val gatewayOrderId: String? = null,
    val gatewayPaymentId: String? = null,
    val amountPaise: Long = 0L,
    val capturedAmountPaise: Long = 0L,
    val refundedAmountPaise: Long = 0L,
    val currency: String = "INR",
    val paymentMethod: String = "UPI",
    val depositMode: String = "COLLECTED_DEPOSIT",
    val status: String = "CREATED", // CREATED, PENDING, AUTHORIZED, CAPTURED, REFUND_PENDING, PARTIALLY_REFUNDED, REFUNDED, FAILED
    val refundStatus: String = "NONE",
    val providerReference: String? = null,
    val createdAt: Long = 0L,
    val capturedAt: Long = 0L,
    val updatedAt: Long = 0L
)

@IgnoreExtraProperties
data class RefundRecord(
    val id: String = "",
    val paymentId: String = "",
    val bookingId: String = "",
    val takerId: String = "",
    val ownerId: String = "",
    val gatewayRefundId: String = "",
    val amountPaise: Long = 0L,
    val currency: String = "INR",
    val reason: String = "",
    val status: String = "PENDING", // PENDING, PROCESSED, FAILED
    val createdAt: Long = 0L,
    val processedAt: Long = 0L
)

@IgnoreExtraProperties
data class SecurityDepositRecord(
    val id: String = "",
    val bookingId: String = "",
    val takerId: String = "",
    val ownerId: String = "",
    val amountPaise: Long = 0L,
    val depositMode: String = "COLLECTED_DEPOSIT", // AUTH_HOLD, COLLECTED_DEPOSIT, COD
    val isAuthHoldSupported: Boolean = false,
    val disclosure: String = "",
    val status: String = "PENDING",
    val refundedAmountPaise: Long = 0L,
    val deductedAmountPaise: Long = 0L
)

@IgnoreExtraProperties
data class OwnerSettlementRecord(
    val id: String = "",
    val ownerId: String = "",
    val linkedAccountId: String = "",
    val provider: String = "RAZORPAY",
    val providerTransferId: String = "",
    val providerReference: String = "",
    val amountPaise: Long = 0L,
    val status: String = "PENDING_PROVIDER_CONFIRMATION",
    val createdAt: Long = 0L,
    val settledAt: Long = 0L
)

@IgnoreExtraProperties
data class OwnerEarningsSummary(
    val ownerId: String = "",
    val grossRentalPaise: Long = 0L,
    val platformFeesPaise: Long = 0L,
    val taxesPaise: Long = 0L,
    val recognizedPayablePaise: Long = 0L,
    val pendingSettlementPaise: Long = 0L,
    val completedPayoutsPaise: Long = 0L,
    val eligibleSettlementPaise: Long = 0L
)

// ==========================================
// PHASE 9: CART, MULTI-OWNER CHECKOUT, TIMELINE & SERVER PRICING MODELS
// ==========================================

@IgnoreExtraProperties
data class CartItem(
    val id: String = "",
    val uid: String = "",
    val itemId: String = "",
    val itemTitle: String = "",
    val itemImageUrl: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val quantity: Int = 1,
    val dailyRateInr: Int = 0,
    val securityDepositInr: Int = 0,
    val durationMode: String = "TWENTY_FOUR_HOUR_PERIODS",
    val numberOfPeriods: Int = 3,
    val requestedStartAt: Long = System.currentTimeMillis(),
    val requestedEndAt: Long = System.currentTimeMillis() + (3L * 24L * 3600L * 1000L),
    val deliveryMethod: String = "VENDOR_DELIVERY",
    val returnMethod: String = "VENDOR_PICKUP",
    val selectedScope: String = "CITY_WIDE",
    val deliveryPartner: String? = null,
    val destinationPinCode: String = "",
    val deliveryAddress: String = "",
    val instructions: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class ServerPricingBreakdown(
    val durationMode: String = "twenty_four_hour_periods",
    val agreedDurationMs: Long = 0L,
    val numberOfPeriods: Int = 1,
    val rentalChargePaise: Long = 0L,
    val securityDepositPaise: Long = 0L,
    val deliveryFeePaise: Long = 0L,
    val taxesPaise: Long = 0L,
    val platformCommissionPaise: Long = 0L,
    val discountsPaise: Long = 0L,
    val grandTotalPaise: Long = 0L,
    val currency: String = "INR"
)

data class ValidatedCartLine(
    val cartItemId: String = "",
    val itemId: String = "",
    val itemTitle: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val quantity: Int = 1,
    val durationMode: String = "twenty_four_hour_periods",
    val numberOfPeriods: Int = 1,
    val requestedStartAt: Long = 0L,
    val requestedEndAt: Long = 0L,
    val deliveryMethod: String = "VENDOR_DELIVERY",
    val returnMethod: String = "vendor_pickup",
    val selectedScope: String = "CITY_WIDE",
    val destinationPinCode: String = "",
    val isValid: Boolean = false,
    val failureReason: String? = null,
    val pricing: ServerPricingBreakdown? = null
)

data class ValidatedCartOwnerGroup(
    val ownerId: String = "",
    val ownerName: String = "",
    val lines: List<ValidatedCartLine> = emptyList(),
    val subtotalPayablePaise: Long = 0L
)

data class ValidatedCartSummary(
    val allValid: Boolean = false,
    val empty: Boolean = true,
    val lines: List<ValidatedCartLine> = emptyList(),
    val ownerGroups: List<ValidatedCartOwnerGroup> = emptyList(),
    val totalRentalChargePaise: Long = 0L,
    val totalDiscountsPaise: Long = 0L,
    val totalDeliveryFeePaise: Long = 0L,
    val totalTaxesPaise: Long = 0L,
    val totalDepositPaise: Long = 0L,
    val totalPayablePaise: Long = 0L
)

@IgnoreExtraProperties
data class CheckoutOrderRecord(
    val id: String = "",
    val takerId: String = "",
    val bookingIds: List<String> = emptyList(),
    val ownerIds: List<String> = emptyList(),
    val itemCount: Int = 0,
    val paymentMethod: String = "ONLINE_ESCROW",
    val status: String = "PENDING_PAYMENT",
    val paymentStatus: String = "PENDING",
    val paymentId: String? = null,
    val totalPayablePaise: Long = 0L,
    val totalDepositPaise: Long = 0L,
    val destinationPinCode: String? = null,
    val deliveryAddress: String = "",
    val reservationExpiresAt: Long = 0L,
    val createdAt: Long = 0L
)

data class BookingEventRecord(
    val id: String = "",
    val bookingId: String = "",
    val eventType: String = "",
    val fromStatus: String? = null,
    val toStatus: String = "",
    val actorRole: String = "",
    val summary: String = "",
    val createdAt: Long = 0L
) {
    @get:Exclude
    val formattedDate: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(createdAt))
}

@IgnoreExtraProperties
data class ReturnRequestRecord(
    val id: String = "",
    val bookingId: String = "",
    val returnMethod: String = "",
    val requestedDate: String = "",
    val requestedTimeSlot: String = "",
    val pickupLocation: String = "",
    val customerNotes: String = "",
    val status: String = "PENDING",
    val createdAt: Long = 0L
)

@IgnoreExtraProperties
data class ReturnInspectionRecord(
    val id: String = "",
    val bookingId: String = "",
    val returnRequestId: String = "",
    val handoverRecordId: String = "",
    val beforeCondition: String = "",
    val condition: String = "",
    val conditionGrade: String = "",
    val evidenceImages: List<String> = emptyList(),
    val missingAccessories: List<String> = emptyList(),
    val vendorNotes: String = "",
    val notes: String = "",
    val claimAmountPaise: Long = 0L,
    val deductionPaise: Long = 0L,
    val borrowerResponse: String = "PENDING",
    val borrowerResponseNotes: String = "",
    val borrowerRespondedAt: Long = 0L,
    val inspectedBy: String = "",
    val inspectedAt: Long = 0L,
    val status: String = "",
    val createdAt: Long = 0L
)

@IgnoreExtraProperties
data class InventoryAuditLogRecord(
    val id: String = "",
    val itemId: String = "",
    val ownerId: String = "",
    val actorUid: String = "",
    val action: String = "",
    val reason: String = "",
    val createdAt: Long = 0L
) {
    @get:Exclude
    val formattedDate: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(createdAt))
}

@IgnoreExtraProperties
data class DisputeEvidenceEntry(
    val id: String = "",
    val submittedByUid: String = "",
    val submittedByRole: String = "",
    val notes: String = "",
    val evidenceImages: List<String> = emptyList(),
    val createdAt: Long = 0L
) {
    @get:Exclude
    val formattedDate: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(createdAt))
}

@IgnoreExtraProperties
data class DisputeRecord(
    val id: String = "",
    val bookingId: String = "",
    val itemId: String = "",
    val itemTitle: String = "",
    val takerId: String = "",
    val customerId: String = "",
    val ownerId: String = "",
    val vendorId: String = "",
    val returnRequestId: String = "",
    val inspectionId: String = "",
    val claimId: String = "",
    val raisedByUid: String = "",
    val raisedByRole: String = "",
    val category: String = "DAMAGE_CLAIM",
    val reason: String = "",
    val description: String = "",
    val claimedAmountPaise: Long = 0L,
    val disputedAmountPaise: Long = 0L,
    val evidenceImages: List<String> = emptyList(),
    val evidenceEntries: List<DisputeEvidenceEntry> = emptyList(),
    val borrowerResponse: String = "",
    val ownerResponse: String = "",
    val status: String = "OPEN",
    val resolutionDecision: String = "",
    val approvedDeductionPaise: Long = 0L,
    val refundToBorrowerPaise: Long = 0L,
    val resolutionSummary: String = "",
    val resolvedBy: String = "",
    val resolvedAt: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    @get:Exclude
    val formattedDate: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(createdAt))
}

@IgnoreExtraProperties
data class ItemReview(
    val id: String = "",
    val itemId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val rating: Int = 5,
    val comment: String = "",
    val timestamp: Long = System.currentTimeMillis()
) {
    @get:Exclude
    val formattedDate: String
        get() = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(timestamp))
}

typealias AppNotification = EmailNotification

@IgnoreExtraProperties
data class EmailNotification(
    val id: String = "",
    val recipientUid: String = "",
    val recipientEmail: String = "",
    val subject: String = "",
    val body: String = "",
    val eventType: String = "", // BOOKED, NEW_BOOKING_REQUEST, BOOKING_APPROVED, BOOKING_DECLINED, LISTING_APPROVED, LISTING_REJECTED, KYC_SUBMITTED, KYC_APPROVED, KYC_REJECTED, RETURN_REQUESTED, RETURN_COMPLETED, SUPPORT_TICKET_UPDATED
    val relatedEntityType: String = "", // BOOKING, LISTING, KYC, SUPPORT_TICKET, DISPUTE, USER, PAYMENT
    val relatedEntityId: String = "",
    val bookingId: String = "",
    val actionType: String = "", // OPEN_BOOKING, OPEN_OWNER_BOOKING, OPEN_BORROWER_BOOKING, OPEN_LISTING, OPEN_LISTING_REJECTION, OPEN_KYC_STATUS, OPEN_KYC_REVIEW, OPEN_RETURN_WORKFLOW, OPEN_SUPPORT_TICKET, OPEN_DISPUTE
    val targetRole: String = "", // TAKER, RENTER, ADMIN, SUPER_ADMIN
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
) {
    @get:Exclude
    val notificationId: String get() = id

    @get:Exclude
    val createdAt: Long get() = timestamp

    @get:Exclude
    val effectiveEntityId: String get() = relatedEntityId.ifBlank { bookingId }

    @get:Exclude
    val title: String get() = subject

    @get:Exclude
    val message: String get() = body

    @get:Exclude
    val formattedTime: String
        get() = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(timestamp))
}

@IgnoreExtraProperties
data class SupportTicket(
    val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorEmail: String = "",
    val authorRole: UserRole = UserRole.TAKER,
    val category: String = "General",
    val subject: String = "",
    val message: String = "",
    val bookingId: String = "",
    val status: String = "OPEN",
    val assignedAdminUid: String = "",
    val resolutionNotes: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val updatedAt: Long = 0L
) {
    @get:Exclude
    val formattedTime: String
        get() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(timestamp))
}

@IgnoreExtraProperties
data class PlatformConfigRecord(
    val platformFeePercent: Double = 10.0,
    val taxRatePercent: Double = 0.0,
    val codMaxLimitInr: Int = 15000,
    val allowedCategories: List<String> = listOf("Cameras", "Drones", "Electronics", "Audio & Sound", "Tools", "Mobility", "Camping"),
    val serviceableCities: List<String> = listOf("Bengaluru", "Mumbai", "Delhi", "Hyderabad", "Pune", "Chennai"),
    val serviceablePinCodes: List<String> = emptyList(),
    val deliveryZones: List<String> = listOf("HYPER_LOCAL", "CITY_WIDE", "STATE_LEVEL", "NATIONAL"),
    val cancellationPolicyText: String = "Free cancellation before owner approval or handover. Verified refunds are processed via payment gateway.",
    val damagePolicyText: String = "Security deposit deductions require documented return inspection evidence and allow borrower dispute arbitration.",
    val notificationTemplates: Map<String, String> = mapOf(
        "bookingApproved" to "Your booking has been approved by the owner. Prepare for secure handover.",
        "returnReminder" to "Your rental return window is approaching. Schedule return pickup or drop-off.",
        "refundProcessed" to "Your security deposit refund has been processed by the payment gateway."
    ),
    val maintenanceMode: Boolean = false,
    val updatedBy: String = "",
    val updatedAt: Long = 0L
)

@IgnoreExtraProperties
data class AdminPaymentSummary(
    val id: String = "",
    val bookingId: String = "",
    val amountPaise: Long = 0L,
    val status: String = "",
    val paymentMethod: String = "",
    val providerReference: String = "",
    val timestamp: Long = 0L
)

@IgnoreExtraProperties
data class AdminRefundSummary(
    val id: String = "",
    val bookingId: String = "",
    val amountPaise: Long = 0L,
    val status: String = "",
    val reason: String = "",
    val timestamp: Long = 0L
)

@IgnoreExtraProperties
data class AdminAuditEntry(
    val id: String = "",
    val adminId: String = "",
    val adminEmail: String = "",
    val adminRole: String = "",
    val action: String = "",
    val targetId: String = "",
    val targetType: String = "",
    val details: String = "",
    val result: String = "SUCCESS",
    val correlationId: String = "",
    val timestamp: Long = 0L
)

@IgnoreExtraProperties
data class AdminFinancialReport(
    val grossBookingVolumePaise: Long = 0L,
    val platformRevenuePaise: Long = 0L,
    val totalCapturedPaise: Long = 0L,
    val totalRefundedPaise: Long = 0L,
    val settledPayoutsPaise: Long = 0L,
    val pendingPayoutsPaise: Long = 0L,
    val pendingTransactionsPaise: Long = 0L,
    val pendingTransactionsCount: Int = 0,
    val codExpectedPaise: Long = 0L,
    val codCollectedPaise: Long = 0L,
    val failedPaymentsCount: Int = 0,
    val pendingRefundsCount: Int = 0,
    val openDisputesCount: Int = 0,
    val openDisputesEscrowPaise: Long = 0L,
    val recentPayments: List<AdminPaymentSummary> = emptyList(),
    val recentRefunds: List<AdminRefundSummary> = emptyList(),
    val periodStartMs: Long = 0L,
    val periodEndMs: Long = 0L,
    val generatedAt: Long = 0L
)

object GeoAvailabilityEngine {
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }

    fun isEligibleForScope(
        item: RentalItem,
        user: UserProfile,
        requestedScope: GeoScope
    ): Boolean {
        if (!item.isAvailable || !item.isApprovedByAdmin) return false
        if (item.maxSupportedScope.ordinal < requestedScope.ordinal) return false

        val dist = distanceKm(user.latitude, user.longitude, item.latitude, item.longitude)
        return when (requestedScope) {
            GeoScope.HYPER_LOCAL -> dist <= 5.0
            GeoScope.CITY_WIDE -> item.city.equals(user.city, ignoreCase = true) || dist <= 40.0
            GeoScope.STATE_LEVEL -> item.state.equals(user.state, ignoreCase = true) || dist <= 500.0
            GeoScope.NATIONAL -> true
        }
    }
}

enum class ServiceabilityStatus(val label: String, val badgeColor: String) {
    DELIVERABLE("Deliverable", "#10B981"),
    PICKUP_ONLY("Pickup Only", "#F59E0B"),
    UNAVAILABLE("Not Serviceable", "#EF4444"),
    UNKNOWN("Coverage Unknown", "#6B7280")
}

@IgnoreExtraProperties
data class ProductServiceability(
    val status: ServiceabilityStatus = ServiceabilityStatus.UNKNOWN,
    val reason: String = "",
    val straightLineDistanceKm: Double? = null,
    val isDistanceEstimated: Boolean = true,
    val availableQuantity: Int = 0,
    val isDeliverable: Boolean = false,
    val isPickupAvailable: Boolean = false,
    val deliveryPartner: String? = null,
    val estimatedDeliveryHours: Int = 24,
    val deliveryFeeInr: Int = 0
)

data class PinCodeInfo(
    val pinCode: String,
    val district: String,
    val state: String,
    val hubName: String,
    val city: String = district
)

object IndianPinCodeDirectory {
    private val PIN_REGEX = Regex("^[1-9][0-9]{5}$")

    val DIRECTORY = listOf(
        // Karnataka
        PinCodeInfo("560001", "Bengaluru Urban", "Karnataka", "Bengaluru GPO", "Bengaluru"),
        PinCodeInfo("560034", "Bengaluru Urban", "Karnataka", "Koramangala Hub", "Bengaluru"),
        PinCodeInfo("560038", "Bengaluru Urban", "Karnataka", "Indiranagar Hub", "Bengaluru"),
        PinCodeInfo("560066", "Bengaluru Urban", "Karnataka", "Whitefield Hub", "Bengaluru"),
        PinCodeInfo("560100", "Bengaluru Urban", "Karnataka", "Electronic City Hub", "Bengaluru"),
        PinCodeInfo("560004", "Bengaluru Urban", "Karnataka", "Basavanagudi Hub", "Bengaluru"),
        PinCodeInfo("560011", "Bengaluru Urban", "Karnataka", "Jayanagar Hub", "Bengaluru"),
        PinCodeInfo("560076", "Bengaluru Urban", "Karnataka", "Bannerghatta Hub", "Bengaluru"),
        PinCodeInfo("560092", "Bengaluru Urban", "Karnataka", "Hebbal Hub", "Bengaluru"),
        PinCodeInfo("560025", "Bengaluru Urban", "Karnataka", "Richmond Town Hub", "Bengaluru"),
        PinCodeInfo("562125", "Bengaluru Rural", "Karnataka", "Hosakote Hub", "Bengaluru Rural"),
        PinCodeInfo("570001", "Mysuru", "Karnataka", "Mysuru Head Post", "Mysuru"),
        PinCodeInfo("575001", "Mangaluru", "Karnataka", "Mangaluru Head Post", "Mangaluru"),
        PinCodeInfo("580001", "Dharwad", "Karnataka", "Hubballi-Dharwad Hub", "Hubballi"),
        PinCodeInfo("590001", "Belagavi", "Karnataka", "Belagavi Central", "Belagavi"),
        PinCodeInfo("577001", "Davanagere", "Karnataka", "Davanagere Head Post", "Davanagere"),
        PinCodeInfo("585101", "Kalaburagi", "Karnataka", "Kalaburagi Head Post", "Kalaburagi"),

        // Delhi NCR
        PinCodeInfo("110001", "Central Delhi", "Delhi", "Connaught Place Hub", "New Delhi"),
        PinCodeInfo("110016", "South Delhi", "Delhi", "Hauz Khas Hub", "New Delhi"),
        PinCodeInfo("110019", "South Delhi", "Delhi", "Kalkaji / Nehru Place", "New Delhi"),
        PinCodeInfo("110025", "South East Delhi", "Delhi", "Jamia Nagar / Okhla", "New Delhi"),
        PinCodeInfo("110029", "South Delhi", "Delhi", "Safdarjung Enclave Hub", "New Delhi"),
        PinCodeInfo("110034", "North West Delhi", "Delhi", "Pitampura Hub", "New Delhi"),
        PinCodeInfo("110058", "West Delhi", "Delhi", "Janakpuri Hub", "New Delhi"),
        PinCodeInfo("110085", "North West Delhi", "Delhi", "Rohini Hub", "New Delhi"),
        PinCodeInfo("110092", "East Delhi", "Delhi", "Laxmi Nagar Hub", "Delhi"),
        PinCodeInfo("122001", "Gurugram", "Haryana", "Gurugram Central Hub", "Gurugram"),
        PinCodeInfo("122002", "Gurugram", "Haryana", "DLF Cyber City Hub", "Gurugram"),
        PinCodeInfo("121001", "Faridabad", "Haryana", "Faridabad Central Hub", "Faridabad"),
        PinCodeInfo("201301", "Gautam Buddha Nagar", "Uttar Pradesh", "Noida Sector 16 Hub", "Noida"),
        PinCodeInfo("201304", "Gautam Buddha Nagar", "Uttar Pradesh", "Noida Sector 93 Hub", "Noida"),
        PinCodeInfo("201306", "Gautam Buddha Nagar", "Uttar Pradesh", "Greater Noida Hub", "Greater Noida"),
        PinCodeInfo("201001", "Ghaziabad", "Uttar Pradesh", "Ghaziabad GPO", "Ghaziabad"),

        // Maharashtra
        PinCodeInfo("400001", "Mumbai City", "Maharashtra", "Mumbai Fort Hub", "Mumbai"),
        PinCodeInfo("400050", "Mumbai Suburban", "Maharashtra", "Bandra West Hub", "Mumbai"),
        PinCodeInfo("400051", "Mumbai Suburban", "Maharashtra", "BKC Hub", "Mumbai"),
        PinCodeInfo("400053", "Mumbai Suburban", "Maharashtra", "Andheri West Hub", "Mumbai"),
        PinCodeInfo("400069", "Mumbai Suburban", "Maharashtra", "Andheri East Hub", "Mumbai"),
        PinCodeInfo("400076", "Mumbai Suburban", "Maharashtra", "Powai Hub", "Mumbai"),
        PinCodeInfo("400077", "Mumbai Suburban", "Maharashtra", "Ghatkopar East Hub", "Mumbai"),
        PinCodeInfo("400092", "Mumbai Suburban", "Maharashtra", "Borivali West Hub", "Mumbai"),
        PinCodeInfo("400601", "Thane", "Maharashtra", "Thane West Hub", "Thane"),
        PinCodeInfo("400703", "Thane", "Maharashtra", "Vashi Navi Mumbai", "Navi Mumbai"),
        PinCodeInfo("411001", "Pune", "Maharashtra", "Pune Station Hub", "Pune"),
        PinCodeInfo("411004", "Pune", "Maharashtra", "Deccan Gymkhana Hub", "Pune"),
        PinCodeInfo("411014", "Pune", "Maharashtra", "Viman Nagar Hub", "Pune"),
        PinCodeInfo("411028", "Pune", "Maharashtra", "Hadapsar Hub", "Pune"),
        PinCodeInfo("411057", "Pune", "Maharashtra", "Hinjawadi Infotech Hub", "Pune"),
        PinCodeInfo("422001", "Nashik", "Maharashtra", "Nashik GPO", "Nashik"),
        PinCodeInfo("431001", "Chhatrapati Sambhajinagar", "Maharashtra", "Aurangabad GPO", "Chhatrapati Sambhajinagar"),
        PinCodeInfo("440001", "Nagpur", "Maharashtra", "Nagpur GPO", "Nagpur"),
        PinCodeInfo("416001", "Kolhapur", "Maharashtra", "Kolhapur Head Post", "Kolhapur"),
        PinCodeInfo("403001", "North Goa", "Goa", "Panaji Central Hub", "Panaji"),
        PinCodeInfo("403601", "South Goa", "Goa", "Margao Head Post", "Margao"),

        // Telangana & Andhra Pradesh
        PinCodeInfo("500001", "Hyderabad", "Telangana", "Hyderabad GPO", "Hyderabad"),
        PinCodeInfo("500003", "Hyderabad", "Telangana", "Secunderabad Head Post", "Secunderabad"),
        PinCodeInfo("500034", "Hyderabad", "Telangana", "Banjara Hills Hub", "Hyderabad"),
        PinCodeInfo("500081", "Hyderabad", "Telangana", "HITEC City Hub", "Hyderabad"),
        PinCodeInfo("500084", "Hyderabad", "Telangana", "Kondapur Hub", "Hyderabad"),
        PinCodeInfo("506001", "Warangal", "Telangana", "Warangal Head Post", "Warangal"),
        PinCodeInfo("520001", "Krishna", "Andhra Pradesh", "Vijayawada Central", "Vijayawada"),
        PinCodeInfo("530001", "Visakhapatnam", "Andhra Pradesh", "Visakhapatnam GPO", "Visakhapatnam"),
        PinCodeInfo("522001", "Guntur", "Andhra Pradesh", "Guntur Head Post", "Guntur"),
        PinCodeInfo("517501", "Tirupati", "Andhra Pradesh", "Tirupati Central", "Tirupati"),

        // Tamil Nadu
        PinCodeInfo("600001", "Chennai", "Tamil Nadu", "Chennai Central Hub", "Chennai"),
        PinCodeInfo("600028", "Chennai", "Tamil Nadu", "R.A. Puram Hub", "Chennai"),
        PinCodeInfo("600034", "Chennai", "Tamil Nadu", "Nungambakkam Hub", "Chennai"),
        PinCodeInfo("600096", "Chennai", "Tamil Nadu", "OMR Tech Hub", "Chennai"),
        PinCodeInfo("600113", "Chennai", "Tamil Nadu", "Taramani Tech Park", "Chennai"),
        PinCodeInfo("641001", "Coimbatore", "Tamil Nadu", "Coimbatore Head Post", "Coimbatore"),
        PinCodeInfo("625001", "Madurai", "Tamil Nadu", "Madurai Head Post", "Madurai"),
        PinCodeInfo("620001", "Tiruchirappalli", "Tamil Nadu", "Trichy Central", "Tiruchirappalli"),
        PinCodeInfo("636001", "Salem", "Tamil Nadu", "Salem Head Post", "Salem"),

        // West Bengal
        PinCodeInfo("700001", "Kolkata", "West Bengal", "Kolkata GPO", "Kolkata"),
        PinCodeInfo("700019", "Kolkata", "West Bengal", "Ballygunge Hub", "Kolkata"),
        PinCodeInfo("700020", "Kolkata", "West Bengal", "Alipore Hub", "Kolkata"),
        PinCodeInfo("700091", "Kolkata", "West Bengal", "Salt Lake Sector V Hub", "Kolkata"),
        PinCodeInfo("700156", "North 24 Parganas", "West Bengal", "New Town Action Area Hub", "Kolkata"),
        PinCodeInfo("711101", "Howrah", "West Bengal", "Howrah Central", "Howrah"),
        PinCodeInfo("713201", "Paschim Bardhaman", "West Bengal", "Durgapur Central", "Durgapur"),
        PinCodeInfo("734001", "Darjeeling", "West Bengal", "Siliguri Head Post", "Siliguri"),

        // Gujarat
        PinCodeInfo("380001", "Ahmedabad", "Gujarat", "Ahmedabad GPO", "Ahmedabad"),
        PinCodeInfo("380015", "Ahmedabad", "Gujarat", "Satellite / Vastrapur Hub", "Ahmedabad"),
        PinCodeInfo("380054", "Ahmedabad", "Gujarat", "Bodakdev Hub", "Ahmedabad"),
        PinCodeInfo("382010", "Gandhinagar", "Gujarat", "Gandhinagar Sector 11", "Gandhinagar"),
        PinCodeInfo("390001", "Vadodara", "Gujarat", "Vadodara Central", "Vadodara"),
        PinCodeInfo("395001", "Surat", "Gujarat", "Surat Central", "Surat"),
        PinCodeInfo("360001", "Rajkot", "Gujarat", "Rajkot Central", "Rajkot"),

        // Rajasthan
        PinCodeInfo("302001", "Jaipur", "Rajasthan", "Jaipur Central Hub", "Jaipur"),
        PinCodeInfo("302017", "Jaipur", "Rajasthan", "Malviya Nagar Hub", "Jaipur"),
        PinCodeInfo("302020", "Jaipur", "Rajasthan", "Mansarovar Hub", "Jaipur"),
        PinCodeInfo("342001", "Jodhpur", "Rajasthan", "Jodhpur Head Post", "Jodhpur"),
        PinCodeInfo("313001", "Udaipur", "Rajasthan", "Udaipur City Hub", "Udaipur"),
        PinCodeInfo("324001", "Kota", "Rajasthan", "Kota Central", "Kota"),

        // Kerala
        PinCodeInfo("682001", "Ernakulam", "Kerala", "Kochi Marine Drive Hub", "Kochi"),
        PinCodeInfo("682030", "Ernakulam", "Kerala", "Kakkanad InfoPark Hub", "Kochi"),
        PinCodeInfo("695001", "Thiruvananthapuram", "Kerala", "Trivandrum GPO", "Thiruvananthapuram"),
        PinCodeInfo("673001", "Kozhikode", "Kerala", "Calicut Head Post", "Kozhikode"),
        PinCodeInfo("680001", "Thrissur", "Kerala", "Thrissur Head Post", "Thrissur"),

        // Uttar Pradesh & Uttarakhand
        PinCodeInfo("226001", "Lucknow", "Uttar Pradesh", "Lucknow GPO", "Lucknow"),
        PinCodeInfo("226010", "Lucknow", "Uttar Pradesh", "Gomti Nagar Hub", "Lucknow"),
        PinCodeInfo("208001", "Kanpur Nagar", "Uttar Pradesh", "Kanpur Central", "Kanpur"),
        PinCodeInfo("221001", "Varanasi", "Uttar Pradesh", "Varanasi Cantt Hub", "Varanasi"),
        PinCodeInfo("211001", "Prayagraj", "Uttar Pradesh", "Prayagraj Head Post", "Prayagraj"),
        PinCodeInfo("282001", "Agra", "Uttar Pradesh", "Agra Fort Hub", "Agra"),
        PinCodeInfo("248001", "Dehradun", "Uttarakhand", "Dehradun GPO", "Dehradun"),
        PinCodeInfo("249401", "Haridwar", "Uttarakhand", "Haridwar Central", "Haridwar"),

        // Bihar & Jharkhand
        PinCodeInfo("800001", "Patna", "Bihar", "Patna GPO", "Patna"),
        PinCodeInfo("834001", "Ranchi", "Jharkhand", "Ranchi GPO", "Ranchi"),
        PinCodeInfo("831001", "East Singhbhum", "Jharkhand", "Jamshedpur Central", "Jamshedpur"),
        PinCodeInfo("826001", "Dhanbad", "Jharkhand", "Dhanbad Central", "Dhanbad"),

        // Madhya Pradesh & Chhattisgarh
        PinCodeInfo("452001", "Indore", "Madhya Pradesh", "Indore GPO", "Indore"),
        PinCodeInfo("462001", "Bhopal", "Madhya Pradesh", "Bhopal GPO", "Bhopal"),
        PinCodeInfo("474001", "Gwalior", "Madhya Pradesh", "Gwalior Central", "Gwalior"),
        PinCodeInfo("482001", "Jabalpur", "Madhya Pradesh", "Jabalpur Head Post", "Jabalpur"),
        PinCodeInfo("492001", "Raipur", "Chhattisgarh", "Raipur GPO", "Raipur"),
        PinCodeInfo("490001", "Durg", "Chhattisgarh", "Bhilai Nagar Hub", "Bhilai"),

        // Punjab, Haryana & Chandigarh
        PinCodeInfo("160017", "Chandigarh", "Chandigarh", "Sector 17 Hub", "Chandigarh"),
        PinCodeInfo("141001", "Ludhiana", "Punjab", "Ludhiana Central", "Ludhiana"),
        PinCodeInfo("143001", "Amritsar", "Punjab", "Amritsar Head Post", "Amritsar"),
        PinCodeInfo("144001", "Jalandhar", "Punjab", "Jalandhar Central", "Jalandhar"),

        // Odisha & North East
        PinCodeInfo("751001", "Khurda", "Odisha", "Bhubaneswar GPO", "Bhubaneswar"),
        PinCodeInfo("753001", "Cuttack", "Odisha", "Cuttack Central", "Cuttack"),
        PinCodeInfo("781001", "Kamrup Metropolitan", "Assam", "Guwahati GPO", "Guwahati"),
        PinCodeInfo("793001", "East Khasi Hills", "Meghalaya", "Shillong GPO", "Shillong"),
        PinCodeInfo("795001", "Imphal West", "Manipur", "Imphal Central", "Imphal"),
        PinCodeInfo("796001", "Aizawl", "Mizoram", "Aizawl Head Post", "Aizawl"),
        PinCodeInfo("797001", "Kohima", "Nagaland", "Kohima Head Post", "Kohima"),
        PinCodeInfo("799001", "West Tripura", "Tripura", "Agartala GPO", "Agartala"),
        PinCodeInfo("791111", "Papum Pare", "Arunachal Pradesh", "Itanagar Central", "Itanagar"),
        PinCodeInfo("737101", "East Sikkim", "Sikkim", "Gangtok Head Post", "Gangtok")
    )

    fun isValid(pinCode: String): Boolean {
        return pinCode.trim().matches(PIN_REGEX)
    }

    fun lookupCity(pinCode: String): Pair<String, String>? {
        val info = lookup(pinCode) ?: return null
        return Pair(info.city, info.state)
    }

    fun lookup(pinCode: String): PinCodeInfo? {
        val clean = pinCode.trim()
        if (!isValid(clean)) return null
        val exact = DIRECTORY.firstOrNull { it.pinCode == clean }
        if (exact != null) return exact

        // 3-digit prefix lookup for accurate urban hubs & districts
        val prefix3 = clean.take(3)
        val p3Info = when (prefix3) {
            "110" -> PinCodeInfo(clean, "Central Delhi", "Delhi", "Delhi Central Hub", "New Delhi")
            "121" -> PinCodeInfo(clean, "Faridabad", "Haryana", "Faridabad Postal Circle", "Faridabad")
            "122" -> PinCodeInfo(clean, "Gurugram", "Haryana", "Gurugram Postal Circle", "Gurugram")
            "124" -> PinCodeInfo(clean, "Rohtak", "Haryana", "Rohtak Postal Circle", "Rohtak")
            "125" -> PinCodeInfo(clean, "Hisar", "Haryana", "Hisar Postal Circle", "Hisar")
            "131" -> PinCodeInfo(clean, "Sonipat", "Haryana", "Sonipat Postal Circle", "Sonipat")
            "132" -> PinCodeInfo(clean, "Karnal / Panipat", "Haryana", "Karnal Postal Circle", "Karnal")
            "133" -> PinCodeInfo(clean, "Ambala", "Haryana", "Ambala Postal Circle", "Ambala")
            "134" -> PinCodeInfo(clean, "Panchkula", "Haryana", "Panchkula Postal Circle", "Panchkula")
            "140" -> PinCodeInfo(clean, "SAS Nagar Mohali", "Punjab", "Mohali Postal Circle", "Mohali")
            "141" -> PinCodeInfo(clean, "Ludhiana", "Punjab", "Ludhiana Postal Circle", "Ludhiana")
            "143" -> PinCodeInfo(clean, "Amritsar", "Punjab", "Amritsar Postal Circle", "Amritsar")
            "144" -> PinCodeInfo(clean, "Jalandhar", "Punjab", "Jalandhar Postal Circle", "Jalandhar")
            "147" -> PinCodeInfo(clean, "Patiala", "Punjab", "Patiala Postal Circle", "Patiala")
            "151" -> PinCodeInfo(clean, "Bathinda", "Punjab", "Bathinda Postal Circle", "Bathinda")
            "160" -> PinCodeInfo(clean, "Chandigarh", "Chandigarh", "Chandigarh Circle", "Chandigarh")
            "171" -> PinCodeInfo(clean, "Shimla", "Himachal Pradesh", "Shimla Postal Circle", "Shimla")
            "173" -> PinCodeInfo(clean, "Solan", "Himachal Pradesh", "Solan Postal Circle", "Solan")
            "175" -> PinCodeInfo(clean, "Mandi", "Himachal Pradesh", "Mandi Postal Circle", "Mandi")
            "176" -> PinCodeInfo(clean, "Kangra", "Himachal Pradesh", "Dharamshala Circle", "Dharamshala")
            "180" -> PinCodeInfo(clean, "Jammu", "Jammu and Kashmir", "Jammu Postal Circle", "Jammu")
            "190" -> PinCodeInfo(clean, "Srinagar", "Jammu and Kashmir", "Srinagar Postal Circle", "Srinagar")
            "194" -> PinCodeInfo(clean, "Leh", "Ladakh", "Leh Ladakh Circle", "Leh")
            "201" -> PinCodeInfo(clean, "Noida / Ghaziabad", "Uttar Pradesh", "Noida / Ghaziabad Hub", "Noida")
            "202" -> PinCodeInfo(clean, "Aligarh", "Uttar Pradesh", "Aligarh Circle", "Aligarh")
            "208" -> PinCodeInfo(clean, "Kanpur", "Uttar Pradesh", "Kanpur Circle", "Kanpur")
            "211" -> PinCodeInfo(clean, "Prayagraj", "Uttar Pradesh", "Prayagraj Circle", "Prayagraj")
            "221" -> PinCodeInfo(clean, "Varanasi", "Uttar Pradesh", "Varanasi Circle", "Varanasi")
            "226" -> PinCodeInfo(clean, "Lucknow", "Uttar Pradesh", "Lucknow Circle", "Lucknow")
            "241" -> PinCodeInfo(clean, "Hardoi", "Uttar Pradesh", "Hardoi Circle", "Hardoi")
            "243" -> PinCodeInfo(clean, "Bareilly", "Uttar Pradesh", "Bareilly Circle", "Bareilly")
            "244" -> PinCodeInfo(clean, "Moradabad", "Uttar Pradesh", "Moradabad Circle", "Moradabad")
            "248" -> PinCodeInfo(clean, "Dehradun", "Uttarakhand", "Dehradun Circle", "Dehradun")
            "249" -> PinCodeInfo(clean, "Haridwar / Rishikesh", "Uttarakhand", "Haridwar Circle", "Haridwar")
            "262", "263" -> PinCodeInfo(clean, "Nainital / Haldwani", "Uttarakhand", "Kumaon Circle", "Haldwani")
            "271", "272", "273" -> PinCodeInfo(clean, "Gorakhpur", "Uttar Pradesh", "Gorakhpur Circle", "Gorakhpur")
            "281" -> PinCodeInfo(clean, "Mathura", "Uttar Pradesh", "Mathura Circle", "Mathura")
            "282" -> PinCodeInfo(clean, "Agra", "Uttar Pradesh", "Agra Circle", "Agra")
            "284" -> PinCodeInfo(clean, "Jhansi", "Uttar Pradesh", "Jhansi Circle", "Jhansi")
            "301" -> PinCodeInfo(clean, "Alwar", "Rajasthan", "Alwar Circle", "Alwar")
            "302" -> PinCodeInfo(clean, "Jaipur", "Rajasthan", "Jaipur Circle", "Jaipur")
            "305" -> PinCodeInfo(clean, "Ajmer", "Rajasthan", "Ajmer Circle", "Ajmer")
            "311" -> PinCodeInfo(clean, "Bhilwara", "Rajasthan", "Bhilwara Circle", "Bhilwara")
            "313" -> PinCodeInfo(clean, "Udaipur", "Rajasthan", "Udaipur Circle", "Udaipur")
            "324" -> PinCodeInfo(clean, "Kota", "Rajasthan", "Kota Circle", "Kota")
            "334" -> PinCodeInfo(clean, "Bikaner", "Rajasthan", "Bikaner Circle", "Bikaner")
            "342" -> PinCodeInfo(clean, "Jodhpur", "Rajasthan", "Jodhpur Circle", "Jodhpur")
            "360" -> PinCodeInfo(clean, "Rajkot", "Gujarat", "Rajkot Circle", "Rajkot")
            "364" -> PinCodeInfo(clean, "Bhavnagar", "Gujarat", "Bhavnagar Circle", "Bhavnagar")
            "370" -> PinCodeInfo(clean, "Kutch / Bhuj", "Gujarat", "Kutch Circle", "Bhuj")
            "380" -> PinCodeInfo(clean, "Ahmedabad", "Gujarat", "Ahmedabad Circle", "Ahmedabad")
            "382" -> PinCodeInfo(clean, "Gandhinagar", "Gujarat", "Gandhinagar Circle", "Gandhinagar")
            "390" -> PinCodeInfo(clean, "Vadodara", "Gujarat", "Vadodara Circle", "Vadodara")
            "395" -> PinCodeInfo(clean, "Surat", "Gujarat", "Surat Circle", "Surat")
            "400" -> PinCodeInfo(clean, "Mumbai", "Maharashtra", "Mumbai Postal Circle", "Mumbai")
            "401" -> PinCodeInfo(clean, "Thane / Palghar", "Maharashtra", "Thane Circle", "Thane")
            "403" -> PinCodeInfo(clean, "Goa", "Goa", "Goa Postal Circle", "Goa")
            "410", "411", "412" -> PinCodeInfo(clean, "Pune", "Maharashtra", "Pune Circle", "Pune")
            "413" -> PinCodeInfo(clean, "Solapur", "Maharashtra", "Solapur Circle", "Solapur")
            "414" -> PinCodeInfo(clean, "Ahmednagar", "Maharashtra", "Ahmednagar Circle", "Ahmednagar")
            "416" -> PinCodeInfo(clean, "Kolhapur", "Maharashtra", "Kolhapur Circle", "Kolhapur")
            "421" -> PinCodeInfo(clean, "Kalyan / Dombivli", "Maharashtra", "Kalyan Circle", "Kalyan")
            "422" -> PinCodeInfo(clean, "Nashik", "Maharashtra", "Nashik Circle", "Nashik")
            "431" -> PinCodeInfo(clean, "Chhatrapati Sambhajinagar", "Maharashtra", "Marathwada Circle", "Chhatrapati Sambhajinagar")
            "440", "441" -> PinCodeInfo(clean, "Nagpur", "Maharashtra", "Nagpur Circle", "Nagpur")
            "444" -> PinCodeInfo(clean, "Amravati", "Maharashtra", "Amravati Circle", "Amravati")
            "452" -> PinCodeInfo(clean, "Indore", "Madhya Pradesh", "Indore Circle", "Indore")
            "456" -> PinCodeInfo(clean, "Ujjain", "Madhya Pradesh", "Ujjain Circle", "Ujjain")
            "462" -> PinCodeInfo(clean, "Bhopal", "Madhya Pradesh", "Bhopal Circle", "Bhopal")
            "474" -> PinCodeInfo(clean, "Gwalior", "Madhya Pradesh", "Gwalior Circle", "Gwalior")
            "482" -> PinCodeInfo(clean, "Jabalpur", "Madhya Pradesh", "Jabalpur Circle", "Jabalpur")
            "490", "491" -> PinCodeInfo(clean, "Bhilai / Durg", "Chhattisgarh", "Durg Circle", "Bhilai")
            "492" -> PinCodeInfo(clean, "Raipur", "Chhattisgarh", "Raipur Circle", "Raipur")
            "495" -> PinCodeInfo(clean, "Bilaspur", "Chhattisgarh", "Bilaspur Circle", "Bilaspur")
            "500", "501" -> PinCodeInfo(clean, "Hyderabad", "Telangana", "Hyderabad Circle", "Hyderabad")
            "506" -> PinCodeInfo(clean, "Warangal", "Telangana", "Warangal Circle", "Warangal")
            "515" -> PinCodeInfo(clean, "Anantapur", "Andhra Pradesh", "Anantapur Circle", "Anantapur")
            "517" -> PinCodeInfo(clean, "Tirupati", "Andhra Pradesh", "Tirupati Circle", "Tirupati")
            "518" -> PinCodeInfo(clean, "Kurnool", "Andhra Pradesh", "Kurnool Circle", "Kurnool")
            "520" -> PinCodeInfo(clean, "Vijayawada", "Andhra Pradesh", "Vijayawada Circle", "Vijayawada")
            "522" -> PinCodeInfo(clean, "Guntur", "Andhra Pradesh", "Guntur Circle", "Guntur")
            "530" -> PinCodeInfo(clean, "Visakhapatnam", "Andhra Pradesh", "Visakhapatnam Circle", "Visakhapatnam")
            "533" -> PinCodeInfo(clean, "Kakinada / Rajahmundry", "Andhra Pradesh", "Godavari Circle", "Kakinada")
            "560" -> PinCodeInfo(clean, "Bengaluru", "Karnataka", "Bengaluru Urban Circle", "Bengaluru")
            "562" -> PinCodeInfo(clean, "Bengaluru Rural", "Karnataka", "Bengaluru Rural Circle", "Bengaluru Rural")
            "570" -> PinCodeInfo(clean, "Mysuru", "Karnataka", "Mysuru Circle", "Mysuru")
            "571" -> PinCodeInfo(clean, "Kodagu / Mandya", "Karnataka", "Southern Karnataka Circle", "Madikeri")
            "572" -> PinCodeInfo(clean, "Tumakuru", "Karnataka", "Tumakuru Circle", "Tumakuru")
            "573" -> PinCodeInfo(clean, "Hassan", "Karnataka", "Hassan Circle", "Hassan")
            "575" -> PinCodeInfo(clean, "Mangaluru", "Karnataka", "Dakshina Kannada Circle", "Mangaluru")
            "576" -> PinCodeInfo(clean, "Udupi", "Karnataka", "Udupi Circle", "Udupi")
            "577" -> PinCodeInfo(clean, "Shivamogga / Davanagere", "Karnataka", "Central Karnataka Circle", "Shivamogga")
            "580" -> PinCodeInfo(clean, "Hubballi-Dharwad", "Karnataka", "Hubballi-Dharwad Circle", "Hubballi")
            "581" -> PinCodeInfo(clean, "Uttara Kannada", "Karnataka", "Karwar Circle", "Karwar")
            "583" -> PinCodeInfo(clean, "Ballari / Vijayanagara", "Karnataka", "Ballari Circle", "Ballari")
            "585" -> PinCodeInfo(clean, "Kalaburagi", "Karnataka", "Kalaburagi Circle", "Kalaburagi")
            "590" -> PinCodeInfo(clean, "Belagavi", "Karnataka", "Belagavi Circle", "Belagavi")
            "600" -> PinCodeInfo(clean, "Chennai", "Tamil Nadu", "Chennai Central Circle", "Chennai")
            "603" -> PinCodeInfo(clean, "Kanchipuram / Chengalpattu", "Tamil Nadu", "Kanchipuram Circle", "Chengalpattu")
            "620" -> PinCodeInfo(clean, "Tiruchirappalli", "Tamil Nadu", "Trichy Circle", "Tiruchirappalli")
            "625" -> PinCodeInfo(clean, "Madurai", "Tamil Nadu", "Madurai Circle", "Madurai")
            "636" -> PinCodeInfo(clean, "Salem", "Tamil Nadu", "Salem Circle", "Salem")
            "641" -> PinCodeInfo(clean, "Coimbatore", "Tamil Nadu", "Coimbatore Circle", "Coimbatore")
            "670", "671" -> PinCodeInfo(clean, "Kannur / Kasaragod", "Kerala", "North Malabar Circle", "Kannur")
            "673" -> PinCodeInfo(clean, "Kozhikode", "Kerala", "Malabar Circle", "Kozhikode")
            "678" -> PinCodeInfo(clean, "Palakkad", "Kerala", "Palakkad Circle", "Palakkad")
            "680" -> PinCodeInfo(clean, "Thrissur", "Kerala", "Thrissur Circle", "Thrissur")
            "682" -> PinCodeInfo(clean, "Ernakulam / Kochi", "Kerala", "Kochi Circle", "Kochi")
            "686" -> PinCodeInfo(clean, "Kottayam", "Kerala", "Kottayam Circle", "Kottayam")
            "691" -> PinCodeInfo(clean, "Kollam", "Kerala", "Kollam Circle", "Kollam")
            "695" -> PinCodeInfo(clean, "Thiruvananthapuram", "Kerala", "South Kerala Circle", "Thiruvananthapuram")
            "700" -> PinCodeInfo(clean, "Kolkata", "West Bengal", "Kolkata Circle", "Kolkata")
            "711", "712" -> PinCodeInfo(clean, "Howrah / Hooghly", "West Bengal", "Howrah Circle", "Howrah")
            "713" -> PinCodeInfo(clean, "Durgapur / Asansol", "West Bengal", "Bardhaman Circle", "Durgapur")
            "734" -> PinCodeInfo(clean, "Darjeeling / Siliguri", "West Bengal", "North Bengal Circle", "Siliguri")
            "751" -> PinCodeInfo(clean, "Bhubaneswar", "Odisha", "Bhubaneswar Circle", "Bhubaneswar")
            "753" -> PinCodeInfo(clean, "Cuttack", "Odisha", "Cuttack Circle", "Cuttack")
            "769" -> PinCodeInfo(clean, "Rourkela / Sundargarh", "Odisha", "Rourkela Circle", "Rourkela")
            "781" -> PinCodeInfo(clean, "Guwahati", "Assam", "Guwahati Circle", "Guwahati")
            "786" -> PinCodeInfo(clean, "Dibrugarh", "Assam", "Upper Assam Circle", "Dibrugarh")
            "793" -> PinCodeInfo(clean, "Shillong", "Meghalaya", "Meghalaya Circle", "Shillong")
            "795" -> PinCodeInfo(clean, "Imphal", "Manipur", "Manipur Circle", "Imphal")
            "796" -> PinCodeInfo(clean, "Aizawl", "Mizoram", "Mizoram Circle", "Aizawl")
            "797" -> PinCodeInfo(clean, "Kohima / Dimapur", "Nagaland", "Nagaland Circle", "Kohima")
            "799" -> PinCodeInfo(clean, "Agartala", "Tripura", "Tripura Circle", "Agartala")
            "800" -> PinCodeInfo(clean, "Patna", "Bihar", "Patna Circle", "Patna")
            "812" -> PinCodeInfo(clean, "Bhagalpur", "Bihar", "Bhagalpur Circle", "Bhagalpur")
            "826" -> PinCodeInfo(clean, "Dhanbad", "Jharkhand", "Dhanbad Circle", "Dhanbad")
            "831" -> PinCodeInfo(clean, "Jamshedpur", "Jharkhand", "Jamshedpur Circle", "Jamshedpur")
            "834" -> PinCodeInfo(clean, "Ranchi", "Jharkhand", "Ranchi Circle", "Ranchi")
            "842" -> PinCodeInfo(clean, "Muzaffarpur", "Bihar", "Muzaffarpur Circle", "Muzaffarpur")
            "845" -> PinCodeInfo(clean, "Champaran", "Bihar", "North Bihar Circle", "Motihari")
            else -> null
        }
        if (p3Info != null) return p3Info

        // Broad 2-digit circle fallback ensures zero unmapped valid PIN codes in India
        return when (clean.take(2)) {
            "11" -> PinCodeInfo(clean, "Delhi", "Delhi", "Delhi Postal Circle", "New Delhi")
            "12", "13" -> PinCodeInfo(clean, "Haryana", "Haryana", "Haryana Postal Circle", "Haryana")
            "14", "15" -> PinCodeInfo(clean, "Punjab", "Punjab", "Punjab Postal Circle", "Punjab")
            "16" -> PinCodeInfo(clean, "Chandigarh", "Chandigarh", "Chandigarh Circle", "Chandigarh")
            "17" -> PinCodeInfo(clean, "Himachal Pradesh", "Himachal Pradesh", "Himachal Circle", "Himachal Pradesh")
            "18", "19" -> PinCodeInfo(clean, "Jammu & Kashmir / Ladakh", "Jammu and Kashmir", "J&K Circle", "Jammu")
            "20", "21", "22", "23", "24", "25", "26", "27", "28" -> PinCodeInfo(clean, "Uttar Pradesh", "Uttar Pradesh", "UP Postal Circle", "Uttar Pradesh")
            "30", "31", "32", "33", "34" -> PinCodeInfo(clean, "Rajasthan", "Rajasthan", "Rajasthan Postal Circle", "Rajasthan")
            "36", "37", "38", "39" -> PinCodeInfo(clean, "Gujarat", "Gujarat", "Gujarat Postal Circle", "Gujarat")
            "40", "41", "42", "43", "44" -> PinCodeInfo(clean, "Maharashtra", "Maharashtra", "Maharashtra Postal Circle", "Maharashtra")
            "45", "46", "47", "48" -> PinCodeInfo(clean, "Madhya Pradesh", "Madhya Pradesh", "MP Postal Circle", "Madhya Pradesh")
            "49" -> PinCodeInfo(clean, "Chhattisgarh", "Chhattisgarh", "Chhattisgarh Postal Circle", "Chhattisgarh")
            "50" -> PinCodeInfo(clean, "Telangana", "Telangana", "Telangana Postal Circle", "Hyderabad")
            "51", "52", "53" -> PinCodeInfo(clean, "Andhra Pradesh", "Andhra Pradesh", "Andhra Postal Circle", "Andhra Pradesh")
            "56", "57", "58", "59" -> PinCodeInfo(clean, "Karnataka", "Karnataka", "Karnataka Postal Circle", "Karnataka")
            "60", "61", "62", "63", "64" -> PinCodeInfo(clean, "Tamil Nadu", "Tamil Nadu", "Tamil Nadu Postal Circle", "Tamil Nadu")
            "67", "68", "69" -> PinCodeInfo(clean, "Kerala", "Kerala", "Kerala Postal Circle", "Kerala")
            "70", "71", "72", "73", "74" -> PinCodeInfo(clean, "West Bengal", "West Bengal", "Bengal Postal Circle", "Kolkata")
            "75", "76", "77" -> PinCodeInfo(clean, "Odisha", "Odisha", "Odisha Postal Circle", "Odisha")
            "78" -> PinCodeInfo(clean, "Assam", "Assam", "Assam Postal Circle", "Assam")
            "79" -> PinCodeInfo(clean, "North East", "North Eastern Region", "North East Postal Circle", "North East")
            "80", "81", "82", "84", "85" -> PinCodeInfo(clean, "Bihar & Jharkhand", "Bihar", "Bihar Postal Circle", "Bihar")
            "83" -> PinCodeInfo(clean, "Jharkhand", "Jharkhand", "Jharkhand Postal Circle", "Ranchi")
            else -> PinCodeInfo(clean, "India Area", "India", "India Post Delivery Hub", "India")
        }
    }

    fun search(query: String, limit: Int = 5): List<PinCodeInfo> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return DIRECTORY.take(limit)
        return DIRECTORY.filter {
            it.pinCode.startsWith(q) ||
                    it.city.lowercase(Locale.ROOT).contains(q) ||
                    it.district.lowercase(Locale.ROOT).contains(q) ||
                    it.state.lowercase(Locale.ROOT).contains(q) ||
                    it.hubName.lowercase(Locale.ROOT).contains(q)
        }.take(limit)
    }
}

object ProductServiceabilityEngine {
    fun evaluate(
        item: RentalItem,
        customerPin: String,
        customerLat: Double,
        customerLon: Double,
        customerDistrict: String = "",
        customerState: String = "",
        activeCommittedUnits: Int = 0
    ): ProductServiceability {
        // 1. Stock availability validation
        if (!item.isAvailable || !item.inventoryStatus.equals("ACTIVE", ignoreCase = true) || item.usableStock <= 0) {
            return ProductServiceability(
                status = ServiceabilityStatus.UNAVAILABLE,
                reason = "Item is out of stock or inactive for rental.",
                availableQuantity = 0,
                isDeliverable = false,
                isPickupAvailable = false
            )
        }

        val availableUnits = item.calculateAvailableQuantity(activeCommittedUnits)
        if (availableUnits <= 0) {
            return ProductServiceability(
                status = ServiceabilityStatus.UNAVAILABLE,
                reason = "All usable stock (${item.usableStock} units) is booked for the requested period.",
                availableQuantity = 0,
                isDeliverable = false,
                isPickupAvailable = false
            )
        }

        // 2. Verified Coordinates calculation
        val hasItemCoords = item.latitude != 0.0 && item.longitude != 0.0
        val hasCustomerCoords = customerLat != 0.0 && customerLon != 0.0
        val straightLineDistance = if (hasItemCoords && hasCustomerCoords) {
            GeoAvailabilityEngine.distanceKm(customerLat, customerLon, item.latitude, item.longitude)
        } else {
            null
        }

        val cleanPin = customerPin.trim()
        val isPinValid = IndianPinCodeDirectory.isValid(cleanPin)

        // 3. Evaluate Delivery Eligibility
        var isDeliverable = false
        var deliveryReason = ""
        var deliveryFee = item.vendorDeliveryFeeInr

        // A. Vendor Direct Delivery
        if (item.allowVendorDelivery) {
            if (straightLineDistance != null && straightLineDistance <= item.maxVendorDeliveryDistanceKm) {
                isDeliverable = true
                deliveryReason = "Vendor delivery available within ${item.maxVendorDeliveryDistanceKm.toInt()} km (~${"%.1f".format(Locale.US, straightLineDistance)} km straight-line distance)."
            } else if (isPinValid && item.serviceablePinCodes.any { it.trim() == cleanPin }) {
                isDeliverable = true
                deliveryReason = "Vendor covers PIN code $cleanPin directly."
            } else if (item.allowDistrictWideDelivery && customerDistrict.isNotBlank() &&
                item.serviceableDistricts.any { it.equals(customerDistrict.trim(), ignoreCase = true) }
            ) {
                isDeliverable = true
                deliveryReason = "District-wide vendor delivery available in $customerDistrict."
            } else if (item.allowStateWideDelivery && customerState.isNotBlank() &&
                item.serviceableStates.any { it.equals(customerState.trim(), ignoreCase = true) }
            ) {
                isDeliverable = true
                deliveryReason = "State-wide delivery available across $customerState."
            }
        }

        // B. Platform Courier Delivery (if vendor delivery did not cover)
        if (!isDeliverable && item.allowCourierDelivery && item.maxSupportedScope.ordinal >= GeoScope.CITY_WIDE.ordinal) {
            if (straightLineDistance != null && straightLineDistance <= item.maxSupportedScope.maxDistanceKm) {
                isDeliverable = true
                deliveryReason = "Insured courier shipping available via ${item.maxSupportedScope.title} (~${"%.1f".format(Locale.US, straightLineDistance)} km straight-line)."
                deliveryFee = item.maxSupportedScope.logisticsFeeInr
            }
        }

        if (isDeliverable) {
            return ProductServiceability(
                status = ServiceabilityStatus.DELIVERABLE,
                reason = deliveryReason,
                straightLineDistanceKm = straightLineDistance,
                isDistanceEstimated = true,
                availableQuantity = availableUnits,
                isDeliverable = true,
                isPickupAvailable = item.allowCustomerPickup,
                estimatedDeliveryHours = item.estimatedDeliveryHours,
                deliveryFeeInr = deliveryFee
            )
        }

        // 4. Fallback to Customer Pickup if delivery is not available
        if (item.allowCustomerPickup) {
            val distNote = if (straightLineDistance != null) {
                " (~${"%.1f".format(Locale.US, straightLineDistance)} km straight-line away)"
            } else {
                ""
            }
            return ProductServiceability(
                status = ServiceabilityStatus.PICKUP_ONLY,
                reason = "Delivery is unavailable to your destination, but customer store pickup is supported$distNote.",
                straightLineDistanceKm = straightLineDistance,
                isDistanceEstimated = true,
                availableQuantity = availableUnits,
                isDeliverable = false,
                isPickupAvailable = true
            )
        }

        // 5. Incomplete / unverified coordinates
        if (!hasItemCoords || !hasCustomerCoords) {
            return ProductServiceability(
                status = ServiceabilityStatus.UNKNOWN,
                reason = "Location coordinates unverified. Missing coverage data cannot be assumed deliverable.",
                straightLineDistanceKm = null,
                isDistanceEstimated = true,
                availableQuantity = availableUnits,
                isDeliverable = false,
                isPickupAvailable = false
            )
        }

        // 6. Completely unavailable
        return ProductServiceability(
            status = ServiceabilityStatus.UNAVAILABLE,
            reason = "No configured delivery or pickup method supports this location.",
            straightLineDistanceKm = straightLineDistance,
            isDistanceEstimated = true,
            availableQuantity = availableUnits,
            isDeliverable = false,
            isPickupAvailable = false
        )
    }

    data class DiscoveryGroups(
        val deliverable: List<RentalItem>,
        val pickupOnly: List<RentalItem>,
        val unavailable: List<RentalItem>
    )

    fun sortAndGroupProducts(
        items: List<RentalItem>,
        serviceabilityMap: Map<String, ProductServiceability>
    ): DiscoveryGroups {
        val deliverableList = mutableListOf<RentalItem>()
        val pickupList = mutableListOf<RentalItem>()
        val unavailableList = mutableListOf<RentalItem>()

        items.forEach { item ->
            val svc = serviceabilityMap[item.id] ?: ProductServiceability()
            when (svc.status) {
                ServiceabilityStatus.DELIVERABLE -> deliverableList.add(item)
                ServiceabilityStatus.PICKUP_ONLY -> pickupList.add(item)
                ServiceabilityStatus.UNAVAILABLE, ServiceabilityStatus.UNKNOWN -> unavailableList.add(item)
            }
        }

        // Sort deliverable items: nearest straight-line distance first, then rating
        val sortedDeliverable = deliverableList.sortedWith(
            compareBy<RentalItem> { item ->
                serviceabilityMap[item.id]?.straightLineDistanceKm ?: 99999.0
            }.thenByDescending { it.rating }
        )

        // Sort pickup-only items: nearest distance first
        val sortedPickup = pickupList.sortedWith(
            compareBy<RentalItem> { item ->
                serviceabilityMap[item.id]?.straightLineDistanceKm ?: 99999.0
            }.thenByDescending { it.rating }
        )

        return DiscoveryGroups(
            deliverable = sortedDeliverable,
            pickupOnly = sortedPickup,
            unavailable = unavailableList
        )
    }
}

// =========================================================================
// AUTOMATION, EXPLICIT CONTENT MODERATION & BOOKING AUTO-ACCEPT MODELS
// =========================================================================

@IgnoreExtraProperties
data class GlobalAutomationConfigRecord(
    val productAutoApprovalEnabled: Boolean = false,
    val bookingAutoAcceptPlatformEnabled: Boolean = true,
    val explicitContentDetectionEnabled: Boolean = true,
    val automaticRejectionEnabled: Boolean = true,
    val manualReviewQueueEnabled: Boolean = true,
    val moderationConfidenceThreshold: Double = 0.85,
    val notifyOnAutoDecision: Boolean = true,
    val moderationProvider: String = "GOOGLE_CLOUD_VISION_NL",
    val updatedAt: Long = 0L,
    val updatedBy: String = ""
)

@IgnoreExtraProperties
data class OwnerAutoAcceptSettingsRecord(
    val ownerUid: String = "",
    val autoAcceptEnabled: Boolean = false,
    val eligibleCategories: List<String> = emptyList(),
    val eligibleItemIds: List<String> = emptyList(),
    val minRentalHours: Int = 24,
    val maxRentalHours: Int = 720,
    val minNoticeHours: Int = 0,
    val minRemainingStockBuffer: Int = 0,
    val allowedDeliveryMethods: List<String> = listOf("CUSTOMER_PICKUP", "VENDOR_DELIVERY", "COURIER_DELIVERY"),
    val platformAutoAcceptEnabled: Boolean = true,
    val updatedAt: Long = 0L
)

@IgnoreExtraProperties
data class ModerationQueueRecord(
    val id: String = "",
    val itemId: String = "",
    val ownerId: String = "",
    val itemTitle: String = "",
    val itemCategory: String = "",
    val imageUrls: List<String> = emptyList(),
    val decision: String = "MANUAL_REVIEW",
    val queueBucket: String = "PENDING",
    val moderationStatus: String = "PENDING_REVIEW",
    val classification: String = "",
    val categoriesFlagged: List<String> = emptyList(),
    val confidenceScore: Double? = null,
    val provider: String = "",
    val providerStatus: String = "",
    val reason: String = "",
    val appealStatus: String = "NONE",
    val appealReason: String = "",
    val overriddenByAdmin: Boolean = false,
    val reviewReason: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@IgnoreExtraProperties
data class AutomationAuditEntry(
    val id: String = "",
    val actorUid: String = "",
    val actorEmail: String = "",
    val actorRole: String = "",
    val action: String = "",
    val targetId: String = "",
    val targetType: String = "",
    val summary: String = "",
    val timestamp: Long = 0L
)


