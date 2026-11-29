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
  name: string;
  description: string;
}

export const ROLE_PERMISSIONS: Record<AdminRole, string[]> = {
  super_admin: [
    "ALL_ACCESS",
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
    "MANAGE_VENDORS",
    "APPROVE_KYC",
    "REQUEST_RE_KYC",
    "VIEW_AUDIT_LOGS",
  ],
  booking_manager: [
    "VIEW_DASHBOARD",
    "MANAGE_BOOKINGS",
    "OVERRIDE_BOOKING",
    "RESOLVE_DISPUTES",
  ],
  finance_manager: [
    "VIEW_DASHBOARD",
    "MANAGE_FINANCE",
    "PROCESS_PAYOUTS",
    "VIEW_COMMISSIONS",
  ],
  support_manager: [
    "VIEW_DASHBOARD",
    "SUPPORT_TICKETS",
    "RESOLVE_DISPUTES",
  ],
  trust_safety_manager: [
    "VIEW_DASHBOARD",
    "BAN_USERS",
    "RESOLVE_DISPUTES",
    "APPROVE_KYC",
    "REQUEST_RE_KYC",
  ],
  inventory_manager: [
    "VIEW_DASHBOARD",
    "MODERATE_INVENTORY",
  ],
  support_agent: [
    "SUPPORT_TICKETS",
  ],
  verification_officer: [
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
  activeBookings: number;
  pendingVendorApprovals: number;
  totalPlatformCommission: number;
  pendingPayouts: number;
  openDisputes: number;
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
  inspectedBy: string;
  condition: InspectionCondition;
  evidenceImages: string[];
  missingAccessories: string[];
  vendorNotes: string;
  claimAmountPaise: number;
  status: "PASSED" | "CLAIM_OPENED" | "DISPUTED" | "RESOLVED";
  inspectedAt: number;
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
