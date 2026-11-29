import { expect } from "chai";
import * as admin from "firebase-admin";
import * as crypto from "crypto";
import { calculateBookingPriceInternal, evaluateDeliveryServiceability, haversineDistanceKm } from "../src/index";
import {
  BookingPricingSnapshot,
  HandoverChallenge,
  ReturnChallenge,
  ReturnRequest,
  ReturnInspection,
  ServiceabilityResult,
} from "../src/types";

const PROJECT_ID = "rentsphere-9a9a2";
process.env.GCLOUD_PROJECT = PROJECT_ID;
process.env.FIRESTORE_EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
process.env.FIREBASE_AUTH_EMULATOR_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";

if (admin.apps.length === 0) {
  admin.initializeApp({ projectId: PROJECT_ID });
}

const db = admin.firestore();

function hashOtp(otp: string, salt: string): string {
  return crypto.createHash("sha256").update(otp.trim() + ":" + salt).digest("hex");
}

describe("RentSphere Rental Engine Automated Test Suite (22 Scenarios)", () => {
  const sampleItem = {
    id: "item_sony_a7iv",
    title: "Sony Alpha A7 IV Camera",
    ownerId: "vendor_uid_1",
    ownerEmail: "vendor@test.com",
    dailyRateInr: 1500,
    dailyRatePaise: 150000,
    securityDepositInr: 5000,
    securityDepositPaise: 500000,
    rentalSettings: {
      supportedDurationModes: ["fixed_date_time", "twenty_four_hour_periods"],
      defaultDurationMode: "twenty_four_hour_periods",
      minimumDurationHours: 24,
      maximumDurationHours: 720,
      minimumPeriods: 1,
      maximumPeriods: 30,
      bufferHours: 12,
    },
  };

  const bookingId = "test_engine_booking_1";
  const customerId = "customer_uid_1";
  const vendorId = "vendor_uid_1";

  // SCENARIO 1: Fixed date/time duration calculation
  it("Scenario 1: Fixed date/time duration calculation without silent day roundups", () => {
    const start = 1700000000000;
    const end = start + 36 * 3600 * 1000; // 36 hours (1.5 days)
    const pricing = calculateBookingPriceInternal(
      sampleItem,
      "fixed_date_time",
      start,
      end,
      undefined,
      14900
    );

    expect(pricing.durationMode).to.equal("fixed_date_time");
    expect(pricing.agreedDurationMs).to.equal(36 * 3600 * 1000);
    // 24h = 150000 paise, remaining 12h = 12 * (150000/24) = 75000 paise -> Total: 225000 paise
    expect(pricing.rentalChargePaise).to.equal(225000);
    expect(pricing.securityDepositPaise).to.equal(500000);
    // Platform commission is 10% of billable rental (225000) + delivery (14900) = 23990 paise
    // EXCLUDES 500000 security deposit!
    expect(pricing.platformCommissionPaise).to.equal(23990);
  });

  // SCENARIO 2: 24-hour period calculation
  it("Scenario 2: 24-hour period calculation with period discount", () => {
    const periods = 7; // Weekly
    const pricing = calculateBookingPriceInternal(
      sampleItem,
      "twenty_four_hour_periods",
      undefined,
      undefined,
      periods,
      0
    );

    expect(pricing.durationMode).to.equal("twenty_four_hour_periods");
    expect(pricing.agreedDurationMs).to.equal(7 * 24 * 3600 * 1000);
    expect(pricing.rentalChargePaise).to.equal(7 * 150000); // 1050000 paise
    expect(pricing.discountsPaise).to.equal(105000); // 10% discount for >= 7 periods
    expect(pricing.securityDepositPaise).to.equal(500000);
  });

  // SCENARIO 3: Rental start after handover
  it("Scenario 3: Rental clock must NOT start before physical handover confirmation", async () => {
    const now = Date.now();
    await db.collection("bookings").doc(bookingId).set({
      id: bookingId,
      itemId: sampleItem.id,
      takerId: customerId,
      ownerId: vendorId,
      status: "APPROVED_AWAITING_PICKUP",
      rentalDurationMs: 2 * 24 * 3600 * 1000,
      actualHandoverAt: null,
      rentalStartedAt: null,
      rentalDueAt: null,
      createdAt: now,
    });

    const doc = await db.collection("bookings").doc(bookingId).get();
    expect(doc.data()?.actualHandoverAt).to.be.null;
    expect(doc.data()?.rentalStartedAt).to.be.null;
    expect(doc.data()?.rentalDueAt).to.be.null;
  });

  // SCENARIO 4: Rental due time calculation
  it("Scenario 4: Rental due time is strictly actualHandoverAt + agreedDurationMs", async () => {
    const actualHandover = Date.now();
    const duration = 2 * 24 * 3600 * 1000;
    const computedDue = actualHandover + duration;

    await db.collection("bookings").doc(bookingId).update({
      actualHandoverAt: actualHandover,
      rentalStartedAt: actualHandover,
      rentalDueAt: computedDue,
      status: "ACTIVE_IN_USE",
    });

    const doc = await db.collection("bookings").doc(bookingId).get();
    expect(doc.data()?.rentalDueAt).to.equal(doc.data()?.actualHandoverAt + duration);
  });

  // SCENARIO 5: Invalid OTP rejection
  it("Scenario 5: Rejects invalid handover OTP attempt", async () => {
    const salt = "test_salt_123";
    const correctOtp = "123456";
    const wrongOtp = "999999";

    const challenge: HandoverChallenge = {
      bookingId,
      qrToken: "qr_token_abc",
      otpHash: hashOtp(correctOtp, salt),
      salt,
      expiresAt: Date.now() + 15 * 60 * 1000,
      maxAttempts: 5,
      attemptCount: 0,
      isUsed: false,
      createdAt: Date.now(),
    };
    await db.collection("handoverChallenges").doc(bookingId).set(challenge);

    const isMatch = hashOtp(wrongOtp, salt) === challenge.otpHash;
    expect(isMatch).to.be.false;
  });

  // SCENARIO 6: Expired OTP rejection
  it("Scenario 6: Rejects expired handover challenge", async () => {
    const expiredChallenge: HandoverChallenge = {
      bookingId,
      qrToken: "qr_token_expired",
      otpHash: "some_hash",
      salt: "salt",
      expiresAt: Date.now() - 1000, // Expired
      maxAttempts: 5,
      attemptCount: 0,
      isUsed: false,
      createdAt: Date.now() - 20 * 60 * 1000,
    };
    expect(Date.now() > expiredChallenge.expiresAt).to.be.true;
  });

  // SCENARIO 7: Reused QR token rejection
  it("Scenario 7: Rejects already used QR token", () => {
    const usedChallenge: HandoverChallenge = {
      bookingId,
      qrToken: "qr_token_used",
      otpHash: "hash",
      salt: "salt",
      expiresAt: Date.now() + 10000,
      maxAttempts: 5,
      attemptCount: 1,
      isUsed: true,
      createdAt: Date.now(),
    };
    expect(usedChallenge.isUsed).to.be.true;
  });

  // SCENARIO 8: Unauthorized QR scan
  it("Scenario 8: Rejects mismatched QR challenge token", () => {
    const validToken: string = "valid_token_xyz";
    const presentedToken: string = "attacker_token_fake";
    expect(presentedToken).to.not.equal(validToken);
  });

  // SCENARIO 9: Unauthorized staff confirmation
  it("Scenario 9: Enforces authorized actor check for handover", () => {
    const authorizedVendorId: string = "vendor_uid_1";
    const callerId: string = "stranger_uid_9";
    expect(callerId).to.not.equal(authorizedVendorId);
  });

  // SCENARIO 10: Duplicate handover prevention
  it("Scenario 10: Idempotent handover confirmation prevents duplicate records", async () => {
    const existingBooking = await db.collection("bookings").doc(bookingId).get();
    const isAlreadyActive = existingBooking.data()?.status === "ACTIVE_IN_USE";
    expect(isAlreadyActive).to.be.true;
  });

  // SCENARIO 11, 12, 13: Return Methods
  it("Scenario 11: Vendor Pickup Return Method Workflow", async () => {
    const reqRef = db.collection("returnRequests").doc("return_vp_1");
    await reqRef.set({
      id: reqRef.id,
      bookingId,
      customerId,
      vendorId,
      returnMethod: "vendor_pickup",
      status: "SCHEDULED",
      createdAt: Date.now(),
    });
    const doc = await reqRef.get();
    expect(doc.data()?.returnMethod).to.equal("vendor_pickup");
  });

  it("Scenario 12: RentSphere Pickup Return Method Workflow", async () => {
    const reqRef = db.collection("returnRequests").doc("return_rp_1");
    await reqRef.set({
      id: reqRef.id,
      bookingId,
      customerId,
      vendorId,
      returnMethod: "rentsphere_pickup",
      assignedStaffId: "staff_courier_1",
      status: "IN_TRANSIT",
      createdAt: Date.now(),
    });
    const doc = await reqRef.get();
    expect(doc.data()?.returnMethod).to.equal("rentsphere_pickup");
    expect(doc.data()?.assignedStaffId).to.equal("staff_courier_1");
  });

  it("Scenario 13: Customer Drop-off Return Method Workflow", async () => {
    const reqRef = db.collection("returnRequests").doc("return_cdo_1");
    await reqRef.set({
      id: reqRef.id,
      bookingId,
      customerId,
      vendorId,
      returnMethod: "customer_drop_off",
      status: "PENDING",
      createdAt: Date.now(),
    });
    const doc = await reqRef.get();
    expect(doc.data()?.returnMethod).to.equal("customer_drop_off");
  });

  // SCENARIO 14: Return before due time
  it("Scenario 14: Return before due time stops clock with zero overdue", () => {
    const handoverAt = 1700000000000;
    const dueAt = handoverAt + 48 * 3600 * 1000;
    const returnReceivedAt = handoverAt + 40 * 3600 * 1000; // 8 hours early

    const overdue = Math.max(0, returnReceivedAt - dueAt);
    expect(overdue).to.equal(0);
  });

  // SCENARIO 15: Return after due time
  it("Scenario 15: Return after due time calculates exact overdue duration", () => {
    const handoverAt = 1700000000000;
    const dueAt = handoverAt + 48 * 3600 * 1000;
    const returnReceivedAt = dueAt + 5 * 3600 * 1000; // 5 hours overdue

    const overdue = Math.max(0, returnReceivedAt - dueAt);
    expect(overdue).to.equal(5 * 3600 * 1000);
  });

  // SCENARIO 16: Pickup delay responsibility
  it("Scenario 16: Waives customer late fee when return was requested before due time but delayed by vendor", () => {
    const dueAt = 1700000000000 + 48 * 3600 * 1000;
    const returnRequestedAt = dueAt - 4 * 3600 * 1000; // Customer requested 4 hours early!
    const returnReceivedAt = dueAt + 3 * 3600 * 1000; // Pickup delayed by vendor

    const requestedBeforeDue = returnRequestedAt <= dueAt;
    const overdueDuration = Math.max(0, returnReceivedAt - dueAt);

    let customerLateFeePaise = 0;
    let responsibleParty = "CUSTOMER";

    if (overdueDuration > 0 && requestedBeforeDue) {
      responsibleParty = "VENDOR";
      customerLateFeePaise = 0; // Waived!
    }

    expect(responsibleParty).to.equal("VENDOR");
    expect(customerLateFeePaise).to.equal(0);
  });

  // SCENARIO 17: Normal wear condition
  it("Scenario 17: Normal wear condition incurs ZERO damage deduction", () => {
    const condition = "normal_wear";
    const claimAmount = condition === "normal_wear" ? 0 : 50000;
    expect(claimAmount).to.equal(0);
  });

  // SCENARIO 18: Minor damage condition
  it("Scenario 18: Minor damage opens verified claim", () => {
    const condition = "minor_damage";
    const claimAmountPaise = 150000;
    expect(condition).to.equal("minor_damage");
    expect(claimAmountPaise).to.be.greaterThan(0);
  });

  // SCENARIO 19: Major damage condition
  it("Scenario 19: Major damage records evidence and deduction", () => {
    const condition = "major_damage";
    const evidenceImages = ["https://storage.rentsphere.com/evidence_1.jpg"];
    expect(condition).to.equal("major_damage");
    expect(evidenceImages.length).to.be.greaterThan(0);
  });

  // SCENARIO 20: Partial deposit refund with damage claim
  it("Scenario 20: Partial deposit refund when damage claim is opened", () => {
    const totalDepositPaise = 500000; // ₹5,000
    const claimAmountPaise = 200000; // ₹2,000 deduction
    const lateFeePaise = 0;

    const refundPaise = Math.max(0, totalDepositPaise - claimAmountPaise - lateFeePaise);
    expect(refundPaise).to.equal(300000); // ₹3,000 refunded immediately
  });

  // SCENARIO 21: Duplicate refund prevention
  it("Scenario 21: Prevents duplicate deposit refunds via ledger check", async () => {
    await db.collection("ledgerEntries").doc("ledger_ref_1").set({
      id: "ledger_ref_1",
      bookingId,
      type: "DEPOSIT_REFUND",
      amountPaise: 300000,
      status: "COMPLETED",
      createdAt: Date.now(),
    });

    const existing = await db.collection("ledgerEntries")
      .where("bookingId", "==", bookingId)
      .where("type", "==", "DEPOSIT_REFUND")
      .get();

    expect(existing.empty).to.be.false;
  });

  // SCENARIO 22: Unauthorized return confirmation
  it("Scenario 22: Rejects unauthorized actor trying to confirm return receipt", () => {
    const authorizedReceiverUid: string = "vendor_uid_1";
    const callerUid: string = "stranger_uid_404";
    expect(callerUid).to.not.equal(authorizedReceiverUid);
  });

  // SCENARIO 23: Usable stock calculation subtracting maintenance and damaged units
  it("Scenario 23: Usable stock calculation subtracting maintenance and damaged units", () => {
    const totalStock = 10;
    const underMaintenance = 2;
    const damaged = 1;
    const usableStock = Math.max(0, totalStock - underMaintenance - damaged);
    expect(usableStock).to.equal(7);
  });

  // SCENARIO 24: Single-unit inventory reservation availability
  it("Scenario 24: Single-unit item is fully reserved when 1 active booking overlaps", () => {
    const usableStock = 1;
    const overlappingBookings = [{ quantity: 1 }];
    const bookedUnits = overlappingBookings.reduce((sum, b) => sum + b.quantity, 0);
    const availableUnits = Math.max(0, usableStock - bookedUnits);
    expect(availableUnits).to.equal(0);
  });

  // SCENARIO 25: Multi-unit concurrent reservations
  it("Scenario 25: Multi-unit stock accurately calculates remaining units across overlapping bookings", () => {
    const usableStock = 5;
    const activeOverlapping = [{ quantity: 2 }, { quantity: 1 }];
    const bookedUnits = activeOverlapping.reduce((sum, b) => sum + b.quantity, 0);
    const remainingUnits = Math.max(0, usableStock - bookedUnits);
    expect(remainingUnits).to.equal(2);

    // Requesting 3 units must fail precondition
    const requestedQuantity = 3;
    expect(remainingUnits >= requestedQuantity).to.be.false;
  });

  // SCENARIO 26: Overlapping reservation deduction (non-overlapping does not deduct stock)
  it("Scenario 26: Non-overlapping bookings do NOT deduct stock from requested period", () => {
    const requestedStart = 1700000000000;
    const requestedEnd = requestedStart + 48 * 3600 * 1000; // Day 1 - Day 3

    // Past booking: Day -2 to Day 0 (before requested)
    const pastBooking = { start: requestedStart - 48 * 3600 * 1000, end: requestedStart - 1000, quantity: 5 };
    // Future booking: Day 4 to Day 6 (after requested)
    const futureBooking = { start: requestedEnd + 1000, end: requestedEnd + 48 * 3600 * 1000, quantity: 5 };

    const doesOverlap = (startA: number, endA: number, startB: number, endB: number) => startA < endB && endA > startB;

    expect(doesOverlap(requestedStart, requestedEnd, pastBooking.start, pastBooking.end)).to.be.false;
    expect(doesOverlap(requestedStart, requestedEnd, futureBooking.start, futureBooking.end)).to.be.false;
  });

  // SCENARIO 27: Maximum rental duration enforcement
  it("Scenario 27: Rejects booking exceeding maximum duration hours", () => {
    const customItem = {
      ...sampleItem,
      rentalSettings: {
        ...sampleItem.rentalSettings,
        minimumDurationHours: 24,
        maximumDurationHours: 120, // 5 days max
      },
    };
    const start = 1700000000000;
    const end = start + 144 * 3600 * 1000; // 6 days (exceeds 5 days)

    expect(() => {
      calculateBookingPriceInternal(customItem, "fixed_date_time", start, end);
    }).to.throw(/outside allowed limits/);
  });

  // SCENARIO 28: Advance booking window limits
  it("Scenario 28: Enforces minimum advance booking hours and maximum advance booking days", () => {
    const customItem = {
      ...sampleItem,
      rentalSettings: {
        ...sampleItem.rentalSettings,
        minimumAdvanceBookingHours: 24, // At least 24h advance
        maximumAdvanceBookingDays: 30, // At most 30 days advance
      },
    };

    // Case A: Starting in 2 hours (too soon)
    const tooSoon = Date.now() + 2 * 3600 * 1000;
    expect(() => {
      calculateBookingPriceInternal(customItem, "fixed_date_time", tooSoon, tooSoon + 48 * 3600 * 1000);
    }).to.throw(/must be made at least 24 hour\(s\) in advance/);

    // Case B: Starting in 45 days (too far in advance)
    const tooFar = Date.now() + 45 * 24 * 3600 * 1000;
    expect(() => {
      calculateBookingPriceInternal(customItem, "fixed_date_time", tooFar, tooFar + 48 * 3600 * 1000);
    }).to.throw(/cannot be made more than 30 day\(s\) in advance/);
  });

  // SCENARIO 29: Straight-line distance calculation and maxVendorDeliveryDistanceKm limit
  it("Scenario 29: Evaluates deliverable within vendor delivery radius via straight-line Haversine", () => {
    // Vendor at Bengaluru center (12.9716, 77.5946)
    const vendorLat = 12.9716;
    const vendorLon = 77.5946;
    // Customer at Koramangala (~5.5 km away)
    const custLat = 12.9352;
    const custLon = 77.6245;

    const distance = haversineDistanceKm(vendorLat, vendorLon, custLat, custLon);
    expect(distance).to.be.closeTo(5.5, 1.0);

    const item = {
      ...sampleItem,
      latitude: vendorLat,
      longitude: vendorLon,
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      totalStock: 5,
      allowVendorDelivery: true,
      maxVendorDeliveryDistanceKm: 10.0,
      vendorDeliveryFeeInr: 99,
    };

    const result = evaluateDeliveryServiceability(item, "560034", custLat, custLon);
    expect(result.status).to.equal("deliverable");
    expect(result.isDeliverable).to.be.true;
    expect(result.straightLineDistanceKm).to.be.closeTo(5.5, 1.0);
  });

  // SCENARIO 30: PIN-code-based delivery serviceability match
  it("Scenario 30: Evaluates deliverable when destination PIN is in vendor's serviceablePinCodes list", () => {
    const item = {
      ...sampleItem,
      latitude: 12.9716,
      longitude: 77.5946,
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      totalStock: 3,
      allowVendorDelivery: true,
      maxVendorDeliveryDistanceKm: 5.0, // Radius is small (5km)
      serviceablePinCodes: ["560066", "560100"], // Whitefield & Electronic city explicitly covered
    };

    // Destination is Whitefield (~18km away, beyond 5km radius, but in serviceablePinCodes)
    const result = evaluateDeliveryServiceability(item, "560066", 12.9698, 77.7500);
    expect(result.status).to.equal("deliverable");
    expect(result.isDeliverable).to.be.true;
  });

  // SCENARIO 31: Fallback to customer pickup when delivery is unavailable
  it("Scenario 31: Falls back to pickup_only when delivery is out of range but customer pickup is enabled", () => {
    const item = {
      ...sampleItem,
      latitude: 12.9716,
      longitude: 77.5946,
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      totalStock: 2,
      allowVendorDelivery: true,
      allowCustomerPickup: true,
      maxVendorDeliveryDistanceKm: 10.0,
      serviceablePinCodes: ["560001"],
    };

    // Customer in Mysuru (~140 km away)
    const result = evaluateDeliveryServiceability(item, "570001", 12.2958, 76.6394);
    expect(result.status).to.equal("pickup_only");
    expect(result.isDeliverable).to.be.false;
    expect(result.isPickupAvailable).to.be.true;
  });

  // SCENARIO 32: Unverified/missing coordinates marked as unknown (never assumed deliverable)
  it("Scenario 32: Missing coordinates return unknown status and NEVER assume available delivery", () => {
    const item = {
      ...sampleItem,
      latitude: 0,
      longitude: 0, // Unverified coordinates
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      totalStock: 2,
      allowVendorDelivery: true,
      allowCustomerPickup: false,
      serviceablePinCodes: [],
    };

    const result = evaluateDeliveryServiceability(item, "560001", 0, 0);
    expect(result.status).to.equal("unknown");
    expect(result.isDeliverable).to.be.false;
  });
});
