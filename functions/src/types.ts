export type AdminRole =
  | "super_admin"
  | "platform_admin"
  | "vendor_manager"
  | "booking_manager"
  | "finance_manager"
  | "support_manager"
  | "trust_safety_manager"
  | "inventory_manager"
  | "support_agent"
  | "verification_officer";

export const ALL_ROLES: AdminRole[] = [
  "super_admin",
  "platform_admin",
  "vendor_manager",
  "booking_manager",
  "finance_manager",
  "support_manager",
  "trust_safety_manager",
  "inventory_manager",
  "support_agent",
  "verification_officer",
];

export interface AdminPermissionDefinition {
  code: string;
  category: string;
  name: string;
  description: string;
}

export const ADMIN_PERMISSION_CATALOG: AdminPermissionDefinition[] = [
  { code: "USERS_VIEW", category: "Users", name: "View Users", description: "View customer profiles and account history" },
  { code: "USERS_MANAGE", category: "Users", name: "Manage Users", description: "Suspend, ban, or reactivate user accounts" },
  { code: "OWNERS_VIEW", category: "Owners", name: "View Owners", description: "View owner accounts and verification records" },
  { code: "OWNERS_VERIFY", category: "Owners", name: "Verify Owner KYC", description: "Approve or reject KYC submissions and trigger Re-KYC" },
  { code: "LISTINGS_VIEW", category: "Listings", name: "View Listings", description: "Inspect all marketplace listings and review queues" },
  { code: "LISTINGS_MODERATE", category: "Listings", name: "Moderate Listings", description: "Approve, reject, suspend, or remove listings" },
  { code: "STORES_VIEW", category: "Stores", name: "View Stores", description: "View owner storefront directories and performance" },
  { code: "STORES_MANAGE", category: "Stores", name: "Manage Stores", description: "Manage store status and payout onboarding review" },
  { code: "BOOKINGS_VIEW", category: "Bookings", name: "View Bookings", description: "Search and investigate booking timelines and events" },
  { code: "BOOKINGS_MANAGE", category: "Bookings", name: "Manage Bookings", description: "Review cancellations and coordinate booking disputes" },
  { code: "PAYMENTS_VIEW", category: "Payments", name: "View Payments", description: "Inspect verified payment records and transaction statuses" },
  { code: "REFUNDS_MANAGE", category: "Refunds", name: "Manage Refunds", description: "Initiate or reconcile verified deposit and payment refunds" },
  { code: "SUPPORT_VIEW", category: "Support", name: "View Support", description: "View customer tickets and dispute queues" },
  { code: "SUPPORT_MANAGE", category: "Support", name: "Manage Support", description: "Assign tickets, post internal notes, and resolve disputes" },
  { code: "REPORTS_VIEW", category: "Reports", name: "View Reports", description: "Access verified financial summaries and analytics" },
  { code: "REPORTS_EXPORT", category: "Reports", name: "Export Reports", description: "Export verified financial and compliance summaries" },
  { code: "CONFIG_VIEW", category: "Configuration", name: "View Configuration", description: "Read platform fees, categories, and service zones" },
  { code: "CONFIG_MANAGE", category: "Configuration", name: "Manage Configuration", description: "Modify platform configuration and policies (Super Admin)" },
  { code: "ADMINS_VIEW", category: "Administrators", name: "View Admins", description: "View administrator directory and assigned scopes" },
  { code: "ADMINS_MANAGE", category: "Administrators", name: "Manage Admins", description: "Invite, suspend, or update administrator permissions (Super Admin)" },
  { code: "SECURITY_AUDIT", category: "Security", name: "View Audit Logs", description: "Read immutable audit logs and security alerts" },
  { code: "SECURITY_SESSIONS", category: "Security", name: "Manage Sessions", description: "Revoke administrator refresh tokens and review security events" },
];

export const PERMISSION_LEGACY_ALIASES: Record<string, string[]> = {
  USERS_VIEW: ["VIEW_DASHBOARD", "BAN_USERS"],
  USERS_MANAGE: ["BAN_USERS"],
  OWNERS_VIEW: ["MANAGE_VENDORS", "APPROVE_KYC", "VIEW_DASHBOARD"],
  OWNERS_VERIFY: ["APPROVE_KYC", "REQUEST_RE_KYC", "MANAGE_VENDORS"],
  LISTINGS_VIEW: ["MODERATE_INVENTORY", "MODERATE_ITEMS", "VIEW_DASHBOARD"],
  LISTINGS_MODERATE: ["MODERATE_INVENTORY", "MODERATE_ITEMS"],
  STORES_VIEW: ["MANAGE_VENDORS", "VIEW_DASHBOARD"],
  STORES_MANAGE: ["MANAGE_VENDORS"],
  BOOKINGS_VIEW: ["MANAGE_BOOKINGS", "OVERRIDE_BOOKING", "VIEW_DASHBOARD"],
  BOOKINGS_MANAGE: ["MANAGE_BOOKINGS", "OVERRIDE_BOOKING"],
  PAYMENTS_VIEW: ["MANAGE_FINANCE", "VIEW_COMMISSIONS", "REPORTS_VIEW"],
  REFUNDS_MANAGE: ["MANAGE_FINANCE", "PROCESS_PAYOUTS"],
  SUPPORT_VIEW: ["SUPPORT_TICKETS", "RESOLVE_DISPUTES"],
  SUPPORT_MANAGE: ["SUPPORT_TICKETS", "RESOLVE_DISPUTES"],
  REPORTS_VIEW: ["MANAGE_FINANCE", "VIEW_COMMISSIONS", "PAYMENTS_VIEW"],
  REPORTS_EXPORT: ["MANAGE_FINANCE", "REPORTS_VIEW"],
  CONFIG_VIEW: ["VIEW_DASHBOARD"],
  CONFIG_MANAGE: ["ALL_ACCESS"],
  ADMINS_VIEW: ["MANAGE_ADMINS", "ASSIGN_ROLES"],
  ADMINS_MANAGE: ["MANAGE_ADMINS", "ASSIGN_ROLES", "SUSPEND_ADMINS"],
  SECURITY_AUDIT: ["VIEW_AUDIT_LOGS"],
  SECURITY_SESSIONS: ["SUSPEND_ADMINS", "MANAGE_ADMINS"],
  // Reverse legacy mappings so legacy checks also match canonical codes
  BAN_USERS: ["USERS_MANAGE"],
  APPROVE_KYC: ["OWNERS_VERIFY"],
  REQUEST_RE_KYC: ["OWNERS_VERIFY"],
  MANAGE_VENDORS: ["OWNERS_VIEW", "STORES_MANAGE"],
  MODERATE_INVENTORY: ["LISTINGS_MODERATE"],
  MODERATE_ITEMS: ["LISTINGS_MODERATE"],
  MANAGE_BOOKINGS: ["BOOKINGS_MANAGE"],
  OVERRIDE_BOOKING: ["BOOKINGS_MANAGE"],
  MANAGE_FINANCE: ["PAYMENTS_VIEW", "REFUNDS_MANAGE", "REPORTS_VIEW"],
  PROCESS_PAYOUTS: ["REFUNDS_MANAGE"],
  RESOLVE_DISPUTES: ["SUPPORT_MANAGE"],
  SUPPORT_TICKETS: ["SUPPORT_MANAGE", "SUPPORT_VIEW"],
  VIEW_AUDIT_LOGS: ["SECURITY_AUDIT"],
  MANAGE_ADMINS: ["ADMINS_MANAGE"],
  ASSIGN_ROLES: ["ADMINS_MANAGE"],
  SUSPEND_ADMINS: ["ADMINS_MANAGE", "SECURITY_SESSIONS"],
};

export const ROLE_PERMISSIONS: Record<AdminRole, string[]> = {
  super_admin: [
    "ALL_ACCESS",
    "USERS_VIEW", "USERS_MANAGE",
    "OWNERS_VIEW", "OWNERS_VERIFY",
    "LISTINGS_VIEW", "LISTINGS_MODERATE",
    "STORES_VIEW", "STORES_MANAGE",
    "BOOKINGS_VIEW", "BOOKINGS_MANAGE",
    "PAYMENTS_VIEW", "REFUNDS_MANAGE",
    "SUPPORT_VIEW", "SUPPORT_MANAGE",
    "REPORTS_VIEW", "REPORTS_EXPORT",
    "CONFIG_VIEW", "CONFIG_MANAGE",
    "ADMINS_VIEW", "ADMINS_MANAGE",
    "SECURITY_AUDIT", "SECURITY_SESSIONS",
    "MANAGE_ADMINS",
    "ASSIGN_ROLES",
    "SUSPEND_ADMINS",
    "VIEW_DASHBOARD",
    "VIEW_AUDIT_LOGS",
    "MANAGE_VENDORS",
    "APPROVE_KYC",
    "MANAGE_BOOKINGS",
    "OVERRIDE_BOOKING",
    "MANAGE_FINANCE",
    "PROCESS_PAYOUTS",
    "RESOLVE_DISPUTES",
    "MODERATE_INVENTORY",
    "BAN_USERS",
    "SUPPORT_TICKETS",
  ],
  platform_admin: [
    "VIEW_DASHBOARD",
    "USERS_VIEW", "USERS_MANAGE",
    "OWNERS_VIEW", "OWNERS_VERIFY",
    "LISTINGS_VIEW", "LISTINGS_MODERATE",
    "STORES_VIEW", "STORES_MANAGE",
    "BOOKINGS_VIEW", "BOOKINGS_MANAGE",
    "PAYMENTS_VIEW", "REFUNDS_MANAGE",
    "SUPPORT_VIEW", "SUPPORT_MANAGE",
    "REPORTS_VIEW", "SECURITY_AUDIT",
    "VIEW_AUDIT_LOGS",
    "MANAGE_VENDORS",
    "APPROVE_KYC",
    "MANAGE_BOOKINGS",
    "OVERRIDE_BOOKING",
    "MANAGE_FINANCE",
    "PROCESS_PAYOUTS",
    "RESOLVE_DISPUTES",
    "MODERATE_INVENTORY",
    "BAN_USERS",
    "SUPPORT_TICKETS",
  ],
  vendor_manager: [
    "VIEW_DASHBOARD",
    "OWNERS_VIEW", "OWNERS_VERIFY",
    "STORES_VIEW", "STORES_MANAGE",
    "LISTINGS_VIEW", "SECURITY_AUDIT",
    "MANAGE_VENDORS",
    "APPROVE_KYC",
    "REQUEST_RE_KYC",
    "VIEW_AUDIT_LOGS",
  ],
  booking_manager: [
    "VIEW_DASHBOARD",
    "BOOKINGS_VIEW", "BOOKINGS_MANAGE",
    "SUPPORT_VIEW", "SUPPORT_MANAGE",
    "MANAGE_BOOKINGS",
    "OVERRIDE_BOOKING",
    "RESOLVE_DISPUTES",
  ],
  finance_manager: [
    "VIEW_DASHBOARD",
    "PAYMENTS_VIEW", "REFUNDS_MANAGE",
    "REPORTS_VIEW", "REPORTS_EXPORT",
    "MANAGE_FINANCE",
    "PROCESS_PAYOUTS",
    "VIEW_COMMISSIONS",
  ],
  support_manager: [
    "VIEW_DASHBOARD",
    "SUPPORT_VIEW", "SUPPORT_MANAGE",
    "BOOKINGS_VIEW",
    "SUPPORT_TICKETS",
    "RESOLVE_DISPUTES",
  ],
  trust_safety_manager: [
    "VIEW_DASHBOARD",
    "USERS_VIEW", "USERS_MANAGE",
    "OWNERS_VERIFY", "SUPPORT_MANAGE", "SECURITY_AUDIT",
    "BAN_USERS",
    "RESOLVE_DISPUTES",
    "APPROVE_KYC",
    "REQUEST_RE_KYC",
  ],
  inventory_manager: [
    "VIEW_DASHBOARD",
    "LISTINGS_VIEW", "LISTINGS_MODERATE",
    "STORES_VIEW",
    "MODERATE_INVENTORY",
  ],
  support_agent: [
    "VIEW_DASHBOARD",
    "SUPPORT_VIEW", "SUPPORT_MANAGE",
    "SUPPORT_TICKETS",
  ],
  verification_officer: [
    "VIEW_DASHBOARD",
    "OWNERS_VIEW", "OWNERS_VERIFY",
    "APPROVE_KYC",
    "REQUEST_RE_KYC",
  ],
};

export const ROLE_DEPARTMENTS: Record<AdminRole, string> = {
  super_admin: "Executive",
  platform_admin: "Operations",
  vendor_manager: "Vendor Management",
  booking_manager: "Logistics & Bookings",
  finance_manager: "Finance & Accounts",
  support_manager: "Customer Experience",
  trust_safety_manager: "Trust & Safety",
  inventory_manager: "Catalog Operations",
  support_agent: "Customer Experience",
  verification_officer: "Identity & Compliance",
};

export type AdminAccountStatus =
  | "ACTIVE"
  | "SUSPENDED"
  | "DELETION_PENDING"
  | "DELETED"
  | "DELETION_FAILED";

export type DeletionState =
  | "active"
  | "deletion_pending"
  | "deleted"
  | "deletion_failed";

export interface AdminUserRecord {
  uid: string;
  email: string;
  fullName: string;
  role: AdminRole;
  department: string;
  permissions: string[];
  status: AdminAccountStatus;
  mfaEnrolled: boolean;
  createdAt: number;
  updatedAt: number;
  lastLoginAt: number;
  createdBy: string;
  deletionState?: DeletionState;
  deletionStartedAt?: number;
  deletedAt?: number;
  deletedBy?: string;
  deletionReason?: string;
  deletionErrorStage?: string;
  deletionErrorMessage?: string;
}

export type PlatformAccountType = "customer" | "vendor" | "admin" | "staff";
export type PlatformAccountStatus = "ACTIVE" | "SUSPENDED" | "BANNED" | "DELETION_PENDING" | "DELETED";

export interface PlatformAccountSummary {
  uid: string;
  fullName: string;
  email: string;
  phoneNumber: string;
  accountType: PlatformAccountType;
  status: PlatformAccountStatus;
  kycStatus: string;
  kycVerified: boolean;
  role: string;
  city: string;
  state: string;
  createdAt: number;
  updatedAt: number;
  lastLoginAt?: number;
  isBanned?: boolean;
  banReason?: string;
  suspensionReason?: string;
}

export interface PlatformAccountDetails extends PlatformAccountSummary {
  authDisabled: boolean;
  emailVerified: boolean;
  customClaims?: Record<string, any>;
  activeListingsCount?: number;
  activeBookingsCount?: number;
  adminLevel?: string;
  adminPermissions?: string[];
  deletionState?: string;
}

export interface AdminAuditLog {
  id: string;
  adminId: string;
  adminEmail: string;
  adminRole: string;
  action: string;
  targetId: string;
  targetType: string;
  details: string;
  previousState?: Record<string, any> | null;
  newState?: Record<string, any> | null;
  result?: "SUCCESS" | "DENIED" | "FAILED";
  correlationId?: string;
  metadata?: Record<string, any>;
  timestamp: number;
}

export interface PlatformSettingsBootstrap {
  bootstrapCompleted: boolean;
  superAdminUid: string;
  superAdminEmail: string;
  completedAt: number;
  platformVersion: string;
}

export interface AdminDashboardStats {
  totalVendors: number;
  totalCustomers: number;
  totalStores?: number;
  activeListings?: number;
  pendingListings?: number;
  totalBookings?: number;
  activeBookings: number;
  bookingStatusBreakdown?: Record<string, number>;
  pendingVendorApprovals: number;
  totalPlatformCommission: number;
  grossBookingVolumePaise?: number;
  platformRevenuePaise?: number;
  totalRefundedPaise?: number;
  pendingPaymentsCount?: number;
  pendingPayouts: number;
  openDisputes: number;
  openSupportTickets?: number;
  securityAlertsCount?: number;
  periodStartMs?: number;
  periodEndMs?: number;
  retrievedAt: number;
}

// =========================================================================
// RENTAL ENGINE TYPES (FINALIZED WORKFLOWS)
// =========================================================================

export type RentalDurationMode = "fixed_date_time" | "twenty_four_hour_periods";

export type ReturnMethod = "vendor_pickup" | "rentsphere_pickup" | "customer_drop_off";

export type InspectionCondition =
  | "same_condition"
  | "normal_wear"
  | "minor_damage"
  | "major_damage"
  | "missing_parts";

export interface ProductRentalSettings {
  supportedDurationModes: RentalDurationMode[];
  defaultDurationMode: RentalDurationMode;
  minimumDurationHours: number;
  maximumDurationHours: number;
  minimumPeriods: number;
  maximumPeriods: number;
  bufferHours: number;
  supportedReturnMethods: ReturnMethod[];
  hourlyRatePaise?: number;
  dailyRatePaise: number;
  weeklyRatePaise?: number;
  monthlyRatePaise?: number;
  securityDepositPaise: number;
  gracePeriodMinutes: number;
  hourlyLateFeePaise: number;
  minimumAdvanceBookingHours?: number;
  maximumAdvanceBookingDays?: number;
}

export type ServiceabilityStatus = "deliverable" | "pickup_only" | "unavailable" | "unknown";

export interface ServiceabilityResult {
  status: ServiceabilityStatus;
  reason: string;
  straightLineDistanceKm: number | null;
  isDistanceEstimated: boolean;
  availableQuantity: number;
  isDeliverable: boolean;
  isPickupAvailable: boolean;
  estimatedDeliveryHours?: number;
  deliveryFeePaise?: number;
}

export interface ItemInventoryCoverageConfig {
  totalStock: number;
  underMaintenanceStock: number;
  damagedUnavailableStock: number;
  inventoryLocation?: string;
  inventoryStatus?: "ACTIVE" | "INACTIVE" | "ARCHIVED";
  allowCustomerPickup?: boolean;
  allowVendorDelivery?: boolean;
  allowCourierDelivery?: boolean;
  maxVendorDeliveryDistanceKm?: number;
  vendorDeliveryFeeInr?: number;
  freeDeliveryThresholdInr?: number;
  estimatedDeliveryHours?: number;
  pickupAddress?: string;
  pickupPinCode?: string;
  deliveryRestrictions?: string[];
  serviceablePinCodes?: string[];
  serviceableDistricts?: string[];
  serviceableStates?: string[];
  allowDistrictWideDelivery?: boolean;
  allowStateWideDelivery?: boolean;
}

export interface BookingPricingSnapshot {
  durationMode: RentalDurationMode;
  agreedDurationMs: number;
  numberOfPeriods?: number;
  rentalChargePaise: number;
  securityDepositPaise: number;
  deliveryFeePaise: number;
  taxesPaise: number;
  platformCommissionPaise: number; // strictly excludes security deposit
  discountsPaise: number;
  grandTotalPaise: number;
  currency: "INR";
  calculatedAt: number;
}

export interface HandoverChallenge {
  bookingId: string;
  qrToken: string;
  otpHash: string;
  salt: string;
  expiresAt: number;
  maxAttempts: number;
  attemptCount: number;
  isUsed: boolean;
  createdAt: number;
}

export interface HandoverRecord {
  id: string;
  bookingId: string;
  vendorId: string;
  customerId: string;
  handoverType: string;
  verifiedBy: string;
  qrVerified: boolean;
  otpVerified: boolean;
  customerConfirmed: boolean;
  handoverAt: number;
  productCondition: string;
  accessories: string[];
  evidenceImages: string[];
  status: "completed";
  createdAt: number;
}

export interface ReturnChallenge {
  bookingId: string;
  returnRequestId: string;
  qrToken: string;
  otpHash: string;
  salt: string;
  expiresAt: number;
  maxAttempts: number;
  attemptCount: number;
  isUsed: boolean;
  createdAt: number;
}

export interface ReturnRequest {
  id: string;
  bookingId: string;
  customerId: string;
  vendorId: string;
  returnMethod: ReturnMethod;
  requestedDate: string;
  requestedTimeSlot: string;
  pickupLocation: string;
  customerNotes: string;
  assignedStaffId?: string;
  assignedStaffName?: string;
  status:
    | "PENDING"
    | "APPROVED"
    | "SCHEDULED"
    | "IN_TRANSIT"
    | "RECEIVED"
    | "INSPECTED"
    | "COMPLETED";
  createdAt: number;
  approvedAt?: number;
  scheduledAt?: number;
  pickupConfirmedAt?: number;
  returnReceivedAt?: number;
  responsibleDelayParty?: "CUSTOMER" | "VENDOR" | "PLATFORM";
}

export interface ReturnInspection {
  id: string;
  bookingId: string;
  returnRequestId: string;
  takerId?: string;
  customerId?: string;
  ownerId?: string;
  vendorId?: string;
  inspectedBy: string;
  handoverRecordId?: string;
  beforeCondition?: string;
  condition: InspectionCondition;
  conditionGrade?: string;
  evidenceImages: string[];
  missingAccessories: string[];
  vendorNotes: string;
  notes?: string;
  claimAmountPaise: number;
  deductionPaise?: number;
  borrowerResponse?: "PENDING" | "ACCEPTED" | "CONTESTED";
  borrowerResponseNotes?: string;
  borrowerRespondedAt?: number;
  status: "PASSED" | "CLAIM_OPENED" | "DISPUTED" | "RESOLVED";
  inspectedAt: number;
  createdAt?: number;
}

export interface DisputeEvidenceEntry {
  id: string;
  submittedByUid: string;
  submittedByRole: "TAKER" | "RENTER" | "ADMIN";
  notes: string;
  evidenceImages: string[];
  createdAt: number;
}

export interface DisputeRecord {
  id: string;
  bookingId: string;
  itemId: string;
  itemTitle?: string;
  takerId: string;
  customerId: string;
  ownerId: string;
  vendorId: string;
  returnRequestId?: string;
  inspectionId?: string;
  claimId?: string;
  raisedByUid: string;
  raisedByRole: "TAKER" | "RENTER" | "ADMIN";
  category:
    | "DAMAGE_CLAIM"
    | "MISSING_PARTS"
    | "LATE_FEE"
    | "ITEM_NOT_AS_DESCRIBED"
    | "RETURN_DELAY"
    | "OTHER";
  reason: string;
  description: string;
  claimedAmountPaise: number;
  disputedAmountPaise: number;
  evidenceImages: string[];
  evidenceEntries: DisputeEvidenceEntry[];
  borrowerResponse?: string;
  ownerResponse?: string;
  respondedAt?: number;
  status: "OPEN" | "UNDER_REVIEW" | "AWAITING_EVIDENCE" | "RESOLVED";
  resolutionDecision?:
    | "FULL_REFUND_TO_BORROWER"
    | "PARTIAL_DEDUCTION"
    | "FULL_CLAIM_TO_OWNER"
    | "DISMISSED";
  approvedDeductionPaise?: number;
  refundToBorrowerPaise?: number;
  resolutionSummary?: string;
  resolvedBy?: string;
  resolvedAt?: number;
  createdAt: number;
  updatedAt: number;
}

export interface LedgerEntry {
  id: string;
  bookingId: string;
  type:
    | "RENTAL_ESCROW_HOLD"
    | "SECURITY_DEPOSIT_HOLD"
    | "DEPOSIT_REFUND"
    | "DAMAGE_DEDUCTION"
    | "VENDOR_PAYOUT"
    | "PLATFORM_FEE";
  amountPaise: number;
  sourceUid: string;
  destinationUid: string;
  status: "PENDING" | "COMPLETED" | "REVERSED";
  referenceId: string;
  notes: string;
  createdAt: number;
}
