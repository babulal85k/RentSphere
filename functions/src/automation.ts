import * as admin from "firebase-admin";
import * as crypto from "crypto";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { ENFORCE_APP_CHECK } from "./appCheckConfig";

function getDb() {
  if (admin.apps.length === 0) {
    admin.initializeApp();
  }
  return admin.firestore();
}

// Optional server-side env/Secret Manager key for third-party moderation providers (never bundled in Android app).
// Read via process.env.MODERATION_API_KEY so projects without Secret Manager API enabled deploy cleanly
// using Google Cloud Vision SafeSearch + Natural Language via ADC, or manual fallback.
export const MODERATION_API_KEY_ENV = "MODERATION_API_KEY";

export const AUTOMATION_CONFIG_DOC = "automationConfig";
export const PLATFORM_SETTINGS_COLLECTION = "platformSettings";
export const MODERATION_RECORDS_COLLECTION = "moderationRecords";
export const OWNER_AUTOMATION_COLLECTION = "ownerAutomationSettings";
export const AUTOMATION_AUDIT_COLLECTION = "automationAuditLogs";
export const ADMIN_AUDIT_LOGS_COLLECTION = "adminAuditLogs";
export const ITEMS_COLLECTION = "items";
export const USERS_COLLECTION = "users";
export const ADMIN_USERS_COLLECTION = "adminUsers";
export const NOTIFICATIONS_COLLECTION = "notifications";
export const RATE_LIMITS_COLLECTION = "automationRateLimits";

export interface GlobalAutomationConfig {
  productAutoApprovalEnabled: boolean;
  bookingAutoAcceptPlatformEnabled: boolean;
  explicitContentDetectionEnabled: boolean;
  automaticRejectionEnabled: boolean;
  manualReviewQueueEnabled: boolean;
  moderationConfidenceThreshold: number; // 0.50 .. 0.99
  notifyOnAutoDecision: boolean;
  moderationProvider: "GOOGLE_CLOUD_VISION_NL" | "OPENAI_MODERATION" | "MANUAL_ONLY";
  updatedAt: number;
  updatedBy: string;
}

export const DEFAULT_AUTOMATION_CONFIG: GlobalAutomationConfig = {
  productAutoApprovalEnabled: false, // Safe opt-in default until Super Admin enables
  bookingAutoAcceptPlatformEnabled: true,
  explicitContentDetectionEnabled: true,
  automaticRejectionEnabled: true,
  manualReviewQueueEnabled: true,
  moderationConfidenceThreshold: 0.85,
  notifyOnAutoDecision: true,
  moderationProvider: "GOOGLE_CLOUD_VISION_NL",
  updatedAt: 0,
  updatedBy: "system",
};

export interface OwnerAutoAcceptSettings {
  ownerUid: string;
  autoAcceptEnabled: boolean; // Default OFF
  eligibleCategories: string[]; // Empty = all categories
  eligibleItemIds: string[]; // Empty = all owner items
  minRentalHours: number;
  maxRentalHours: number;
  minNoticeHours: number;
  minRemainingStockBuffer: number;
  allowedDeliveryMethods: string[];
  updatedAt: number;
}

export const DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS: Omit<OwnerAutoAcceptSettings, "ownerUid"> = {
  autoAcceptEnabled: false,
  eligibleCategories: [],
  eligibleItemIds: [],
  minRentalHours: 24,
  maxRentalHours: 720,
  minNoticeHours: 0,
  minRemainingStockBuffer: 0,
  allowedDeliveryMethods: ["CUSTOMER_PICKUP", "VENDOR_DELIVERY", "COURIER_DELIVERY"],
  updatedAt: 0,
};

export type ModerationOutcome = "SAFE" | "HIGH_CONFIDENCE_PROHIBITED" | "UNCERTAIN";
export type ProductAutomationDecision = "AUTO_APPROVED" | "AUTO_REJECTED" | "MANUAL_REVIEW";

export interface ContentModerationResult {
  outcome: ModerationOutcome;
  provider: string;
  providerStatus: "OK" | "UNAVAILABLE" | "DISABLED" | "EMULATOR_FIXTURE";
  classification: string;
  categoriesFlagged: string[];
  /** Exact score supplied by the moderation provider, or null when provider is discrete/unavailable. Never fabricated. */
  confidenceScore: number | null;
  reason: string;
  imageFindings: Array<{ url: string; classification: string; adult?: string; violence?: string; racy?: string }>;
}

const VALID_LISTING_CATEGORIES = new Set([
  "CAMERAS",
  "COMPUTERS",
  "DRONES",
  "ELECTRONICS",
  "TOOLS",
  "GAMING",
  "AUDIO",
  "APPLIANCES",
  "VEHICLES",
  "EVENT GEAR",
  "OUTDOOR",
  "SPORTS",
  "MUSICAL INSTRUMENTS",
  "MEDICAL EQUIPMENT",
  "BOOKS & EDUCATION",
  "CLOTHING & FASHION",
  "HOME & OFFICE",
  "OTHER",
]);

// High-precision prohibited goods/explicit service patterns (avoids false positives on medical, clothing, books, electronics)
const STRICT_PROHIBITED_PATTERNS: Array<{ category: string; regex: RegExp; reason: string }> = [
  {
    category: "EXPLICIT_SEXUAL_CONTENT",
    regex: /\b(pornograph\w*|xxx\s*(video|film|content|escort)|nude\s*(photo|video|escort|massage)|explicit\s+sex(ual)?|adult\s+escort|sex\s+toy|vibrator\s+adult|erotic\s+service|onlyfans\s+content)\b/i,
    reason: "Explicit sexual content or adult services are prohibited on RentSphere.",
  },
  {
    category: "WEAPONS_EXPLOSIVES",
    regex: /\b(live\s+ammunition|assault\s+rifle|handgun\s+for\s+rent|firearm\s+rental|illegal\s+weapon|improvised\s+explosive|c4\s+explosive)\b/i,
    reason: "Firearms, ammunition, and explosives are strictly prohibited on RentSphere.",
  },
  {
    category: "ILLICIT_SUBSTANCES",
    regex: /\b(cocaine|heroin|methamphetamine|mdma\s+pills|illegal\s+drugs\s+for\s+sale|narcotic\s+supply)\b/i,
    reason: "Controlled or illicit substances are prohibited on RentSphere.",
  },
  {
    category: "COUNTERFEIT_IDENTITY",
    regex: /\b(fake\s+aadhaar|fake\s+passport|forged\s+pan\s+card|stolen\s+credit\s+card)\b/i,
    reason: "Forged identity documents or stolen financial instruments are strictly prohibited.",
  },
];

// Ambiguous / borderline terms that warrant human review instead of automatic rejection (prevents false positives)
const BORDERLINE_REVIEW_PATTERNS: Array<{ category: string; regex: RegExp; reason: string }> = [
  {
    category: "BORDERLINE_RESTRICTED",
    regex: /\b(replica\s+gun|airsoft\s+rifle|tactical\s+knife|lingerie\s+shoot|boudoir\s+shoot|unmarked\s+medication)\b/i,
    reason: "Listing contains borderline or restricted terminology that requires administrator verification.",
  },
];

function requireAuthUid(request: any): string {
  const uid = request.auth?.uid;
  if (!uid || typeof uid !== "string") {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  return uid;
}

async function verifyActiveAdmin(
  request: any,
  requiredPermissions?: string | string[]
): Promise<{ uid: string; email: string; role: string; permissions: string[] }> {
  const uid = requireAuthUid(request);
  const token = request.auth?.token || {};
  const hasAdminClaim =
    token.admin === true ||
    token.superAdmin === true ||
    token.role === "admin" ||
    token.role === "super_admin";
  if (!hasAdminClaim) {
    throw new HttpsError("permission-denied", "Verified administrator claims are required.");
  }

  const db = getDb();
  const adminSnap = await db.collection(ADMIN_USERS_COLLECTION).doc(uid).get();
  if (!adminSnap.exists) {
    throw new HttpsError("permission-denied", "Administrator profile not found.");
  }
  const adminData = adminSnap.data()!;
  if (adminData.status !== "ACTIVE") {
    throw new HttpsError("permission-denied", "Administrator account is not active.");
  }

  const role = String(adminData.role || (token.superAdmin ? "super_admin" : "admin")).toLowerCase();
  const permissions: string[] = Array.isArray(adminData.permissions)
    ? adminData.permissions.map((p: any) => String(p).toUpperCase())
    : [];

  if (requiredPermissions && role !== "super_admin") {
    const reqList = Array.isArray(requiredPermissions) ? requiredPermissions : [requiredPermissions];
    const allowed =
      permissions.includes("ALL_ACCESS") ||
      reqList.some((p) => permissions.includes(p.toUpperCase()));
    if (!allowed) {
      throw new HttpsError("permission-denied", `Missing required admin permission (${reqList.join(" or ")}).`);
    }
  }

  return {
    uid,
    email: String(adminData.email || token.email || uid),
    role,
    permissions,
  };
}

async function verifySuperAdminOnly(request: any): Promise<{ uid: string; email: string; role: string }> {
  const caller = await verifyActiveAdmin(request);
  const token = request.auth?.token || {};
  const isSuper = caller.role === "super_admin" && (token.superAdmin === true || token.role === "super_admin");
  if (!isSuper) {
    throw new HttpsError("permission-denied", "Only an active Super Admin can modify global automation settings.");
  }
  return caller;
}

async function enforceRateLimit(uid: string, action: string, maxPerWindow: number, windowMs: number): Promise<void> {
  const db = getDb();
  const key = `${uid}_${action}`;
  const ref = db.collection(RATE_LIMITS_COLLECTION).doc(key);
  const now = Date.now();
  await db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const data = snap.exists ? snap.data()! : null;
    const windowStart = typeof data?.windowStart === "number" ? data.windowStart : 0;
    const count = typeof data?.count === "number" ? data.count : 0;
    if (now - windowStart > windowMs) {
      tx.set(ref, { uid, action, windowStart: now, count: 1, updatedAt: now });
    } else if (count >= maxPerWindow) {
      throw new HttpsError("resource-exhausted", "Too many requests. Please wait before retrying.");
    } else {
      tx.update(ref, { count: count + 1, updatedAt: now });
    }
  });
}

export async function loadGlobalAutomationConfig(): Promise<GlobalAutomationConfig> {
  const db = getDb();
  const snap = await db.collection(PLATFORM_SETTINGS_COLLECTION).doc(AUTOMATION_CONFIG_DOC).get();
  if (!snap.exists) {
    return { ...DEFAULT_AUTOMATION_CONFIG };
  }
  const d = snap.data()!;
  const threshold =
    typeof d.moderationConfidenceThreshold === "number" && Number.isFinite(d.moderationConfidenceThreshold)
      ? Math.min(0.99, Math.max(0.5, d.moderationConfidenceThreshold))
      : DEFAULT_AUTOMATION_CONFIG.moderationConfidenceThreshold;
  const provider =
    d.moderationProvider === "OPENAI_MODERATION" || d.moderationProvider === "MANUAL_ONLY"
      ? d.moderationProvider
      : "GOOGLE_CLOUD_VISION_NL";
  return {
    productAutoApprovalEnabled: d.productAutoApprovalEnabled === true,
    bookingAutoAcceptPlatformEnabled: d.bookingAutoAcceptPlatformEnabled !== false,
    explicitContentDetectionEnabled: d.explicitContentDetectionEnabled !== false,
    automaticRejectionEnabled: d.automaticRejectionEnabled !== false,
    manualReviewQueueEnabled: d.manualReviewQueueEnabled !== false,
    moderationConfidenceThreshold: threshold,
    notifyOnAutoDecision: d.notifyOnAutoDecision !== false,
    moderationProvider: provider,
    updatedAt: typeof d.updatedAt === "number" ? d.updatedAt : 0,
    updatedBy: typeof d.updatedBy === "string" ? d.updatedBy : "system",
  };
}

export async function loadOwnerAutoAcceptSettings(ownerUid: string): Promise<OwnerAutoAcceptSettings> {
  const db = getDb();
  const snap = await db.collection(OWNER_AUTOMATION_COLLECTION).doc(ownerUid).get();
  if (!snap.exists) {
    return { ownerUid, ...DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS };
  }
  const d = snap.data()!;
  return {
    ownerUid,
    autoAcceptEnabled: d.autoAcceptEnabled === true,
    eligibleCategories: Array.isArray(d.eligibleCategories)
      ? d.eligibleCategories.map((c: any) => String(c).trim()).filter(Boolean)
      : [],
    eligibleItemIds: Array.isArray(d.eligibleItemIds)
      ? d.eligibleItemIds.map((id: any) => String(id).trim()).filter(Boolean)
      : [],
    minRentalHours: typeof d.minRentalHours === "number" ? Math.max(1, Math.min(8760, d.minRentalHours)) : 24,
    maxRentalHours: typeof d.maxRentalHours === "number" ? Math.max(1, Math.min(8760, d.maxRentalHours)) : 720,
    minNoticeHours: typeof d.minNoticeHours === "number" ? Math.max(0, Math.min(168, d.minNoticeHours)) : 0,
    minRemainingStockBuffer: typeof d.minRemainingStockBuffer === "number"
      ? Math.max(0, Math.min(50, Math.floor(d.minRemainingStockBuffer)))
      : 0,
    allowedDeliveryMethods: Array.isArray(d.allowedDeliveryMethods) && d.allowedDeliveryMethods.length > 0
      ? d.allowedDeliveryMethods.map((m: any) => String(m).trim().toUpperCase())
      : [...DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS.allowedDeliveryMethods],
    updatedAt: typeof d.updatedAt === "number" ? d.updatedAt : 0,
  };
}

async function writeAutomationAuditLog(params: {
  actorUid: string;
  actorEmail: string;
  actorRole: string;
  action: string;
  targetId: string;
  targetType: string;
  summary: string;
  previousState?: Record<string, any> | null;
  newState?: Record<string, any> | null;
  metadata?: Record<string, any>;
}): Promise<void> {
  const db = getDb();
  const now = Date.now();
  const entry = {
    actorUid: params.actorUid,
    actorId: params.actorUid,
    actorEmail: params.actorEmail,
    actorRole: params.actorRole,
    action: params.action,
    targetId: params.targetId,
    targetType: params.targetType,
    summary: params.summary,
    previousState: params.previousState || null,
    newState: params.newState || null,
    metadata: params.metadata || {},
    result: "SUCCESS",
    timestamp: now,
    createdAt: now,
  };
  await Promise.all([
    db.collection(AUTOMATION_AUDIT_COLLECTION).add(entry),
    db.collection(ADMIN_AUDIT_LOGS_COLLECTION).add(entry),
  ]);
}

// ============================================================================
// PHASE 3: EXPLICIT CONTENT DETECTION ADAPTER (MULTI-PROVIDER, HONEST SCORES)
// ============================================================================

async function getGoogleAccessToken(): Promise<string | null> {
  try {
    const credential = admin.app().options.credential;
    if (credential && typeof (credential as any).getAccessToken === "function") {
      const tokenObj = await (credential as any).getAccessToken();
      if (tokenObj?.access_token) return String(tokenObj.access_token);
    }
  } catch {
    // Fallback to GCE metadata server when running in Cloud Run / Functions v2
  }
  try {
    const resp = await fetch(
      "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token",
      { headers: { "Metadata-Flavor": "Google" } }
    );
    if (resp.ok) {
      const json: any = await resp.json();
      if (json?.access_token) return String(json.access_token);
    }
  } catch {
    // Not running on GCP metadata environment
  }
  return null;
}

async function runGoogleCloudModeration(
  combinedText: string,
  imageUrls: string[],
  threshold: number
): Promise<ContentModerationResult> {
  const accessToken = await getGoogleAccessToken();
  if (!accessToken) {
    return {
      outcome: "UNCERTAIN",
      provider: "GOOGLE_CLOUD_VISION_NL",
      providerStatus: "UNAVAILABLE",
      classification: "PROVIDER_UNAVAILABLE",
      categoriesFlagged: [],
      confidenceScore: null,
      reason: "Automated moderation credentials unavailable; routed to manual review.",
      imageFindings: [],
    };
  }

  const flaggedCategories = new Set<string>();
  const imageFindings: Array<{ url: string; classification: string; adult?: string; violence?: string; racy?: string }> = [];
  let highestNumericConfidence: number | null = null;
  let highConfidenceProhibited = false;
  let uncertainFlag = false;
  let nlSucceeded = false;
  let visionSucceeded = false;
  const projectId = process.env.GCLOUD_PROJECT || process.env.GCP_PROJECT || "rentsphere-9a9a2";
  const gcpHeaders = {
    "Authorization": `Bearer ${accessToken}`,
    "Content-Type": "application/json",
    "x-goog-user-project": projectId,
  };

  // 1. Google Cloud Natural Language moderateText API (returns exact 0..1 confidence floats)
  try {
    const nlResp = await fetch("https://language.googleapis.com/v1/documents:moderateText", {
      method: "POST",
      headers: gcpHeaders,
      body: JSON.stringify({
        document: {
          type: "PLAIN_TEXT",
          content: combinedText.slice(0, 4000),
        },
      }),
    });
    if (nlResp.ok) {
      nlSucceeded = true;
      const nlData: any = await nlResp.json();
      const categories: any[] = Array.isArray(nlData?.moderationCategories) ? nlData.moderationCategories : [];
      const monitored = new Set([
        "Sexual",
        "Violent",
        "Firearms & Weapons",
        "Illicit Drugs",
        "Toxic",
        "Profanity",
        "Insult",
      ]);
      for (const cat of categories) {
        const name = String(cat.name || "");
        const conf = typeof cat.confidence === "number" ? cat.confidence : null;
        if (!monitored.has(name) || conf === null) continue;
        if (highestNumericConfidence === null || conf > highestNumericConfidence) {
          highestNumericConfidence = conf;
        }
        if (conf >= threshold && (name === "Sexual" || name === "Violent" || name === "Firearms & Weapons" || name === "Illicit Drugs")) {
          highConfidenceProhibited = true;
          flaggedCategories.add(`NL_${name.toUpperCase().replace(/[^A-Z0-9]+/g, "_")}`);
        } else if (conf >= Math.max(0.45, threshold - 0.30)) {
          uncertainFlag = true;
          flaggedCategories.add(`NL_REVIEW_${name.toUpperCase().replace(/[^A-Z0-9]+/g, "_")}`);
        }
      }
    } else {
      console.warn(`[Moderation] Cloud Natural Language moderateText returned HTTP ${nlResp.status}`);
      uncertainFlag = true;
      flaggedCategories.add("TEXT_SCAN_INCOMPLETE");
    }
  } catch (err) {
    console.warn("[Moderation] Cloud Natural Language moderateText request failed:", err instanceof Error ? err.message : String(err));
    uncertainFlag = true;
    flaggedCategories.add("TEXT_SCAN_INCOMPLETE");
  }

  // 2. Google Cloud Vision SafeSearch Detection (official discrete likelihood tiers: VERY_UNLIKELY..VERY_LIKELY)
  // Fetch bytes directly in Cloud Functions so Firebase Storage tokenized URLs never fail Vision's external fetcher.
  const validHttpsImages = imageUrls.filter((u) => /^https:\/\//i.test(u)).slice(0, 5);
  if (validHttpsImages.length > 0) {
    try {
      const visionRequests = await Promise.all(
        validHttpsImages.map(async (url) => {
          try {
            const imgResp = await fetch(url, { signal: AbortSignal.timeout(6000) });
            if (imgResp.ok) {
              const buf = Buffer.from(await imgResp.arrayBuffer());
              if (buf.length > 0 && buf.length <= 5 * 1024 * 1024) {
                return {
                  image: { content: buf.toString("base64") },
                  features: [{ type: "SAFE_SEARCH_DETECTION" }],
                };
              }
            }
          } catch {
            // Fall through to imageUri when direct byte fetch times out
          }
          return {
            image: { source: { imageUri: url } },
            features: [{ type: "SAFE_SEARCH_DETECTION" }],
          };
        })
      );

      const visionResp = await fetch("https://vision.googleapis.com/v1/images:annotate", {
        method: "POST",
        headers: gcpHeaders,
        body: JSON.stringify({ requests: visionRequests }),
      });
      if (visionResp.ok) {
        visionSucceeded = true;
        const visionData: any = await visionResp.json();
        const responses: any[] = Array.isArray(visionData?.responses) ? visionData.responses : [];
        responses.forEach((resp, idx) => {
          const url = validHttpsImages[idx] || "";
          const ss = resp?.safeSearchAnnotation;
          if (!ss || resp?.error) {
            uncertainFlag = true;
            flaggedCategories.add("IMAGE_SCAN_INCOMPLETE");
            imageFindings.push({ url, classification: "UNREADABLE_IMAGE" });
            return;
          }
          const adult = String(ss.adult || "UNKNOWN");
          const violence = String(ss.violence || "UNKNOWN");
          const racy = String(ss.racy || "UNKNOWN");
          if (adult === "VERY_LIKELY" || adult === "LIKELY" || violence === "VERY_LIKELY") {
            highConfidenceProhibited = true;
            flaggedCategories.add(adult === "VERY_LIKELY" || adult === "LIKELY" ? "EXPLICIT_IMAGE_ADULT" : "EXPLICIT_IMAGE_VIOLENCE");
            imageFindings.push({ url, classification: "HIGH_CONFIDENCE_PROHIBITED", adult, violence, racy });
          } else if (adult === "POSSIBLE" || violence === "LIKELY" || racy === "VERY_LIKELY") {
            uncertainFlag = true;
            flaggedCategories.add("UNCERTAIN_IMAGE_SAFE_SEARCH");
            imageFindings.push({ url, classification: "UNCERTAIN", adult, violence, racy });
          } else {
            imageFindings.push({ url, classification: "SAFE", adult, violence, racy });
          }
        });
      } else {
        console.warn(`[Moderation] Cloud Vision SafeSearch returned HTTP ${visionResp.status}`);
        uncertainFlag = true;
        flaggedCategories.add("IMAGE_SCAN_INCOMPLETE");
      }
    } catch (err) {
      console.warn("[Moderation] Cloud Vision SafeSearch request failed:", err instanceof Error ? err.message : String(err));
      uncertainFlag = true;
      flaggedCategories.add("IMAGE_SCAN_INCOMPLETE");
    }
  } else {
    visionSucceeded = true;
  }

  const anyProviderSucceeded = nlSucceeded || (validHttpsImages.length > 0 && visionSucceeded);
  if (!anyProviderSucceeded) {
    return {
      outcome: "UNCERTAIN",
      provider: "GOOGLE_CLOUD_VISION_NL",
      providerStatus: "UNAVAILABLE",
      classification: "PROVIDER_UNAVAILABLE",
      categoriesFlagged: [],
      confidenceScore: null,
      reason: "Google Cloud Vision / Natural Language API not enabled or unreachable; routed to manual review.",
      imageFindings,
    };
  }

  if (highConfidenceProhibited) {
    return {
      outcome: "HIGH_CONFIDENCE_PROHIBITED",
      provider: "GOOGLE_CLOUD_VISION_NL",
      providerStatus: "OK",
      classification: "FLAGGED_EXPLICIT",
      categoriesFlagged: Array.from(flaggedCategories),
      confidenceScore: highestNumericConfidence,
      reason: `Prohibited or explicit content detected (${Array.from(flaggedCategories).join(", ")}).`,
      imageFindings,
    };
  }
  if (uncertainFlag) {
    return {
      outcome: "UNCERTAIN",
      provider: "GOOGLE_CLOUD_VISION_NL",
      providerStatus: "OK",
      classification: "UNCERTAIN_AI",
      categoriesFlagged: Array.from(flaggedCategories),
      confidenceScore: highestNumericConfidence,
      reason: "Automated moderation returned an uncertain or incomplete classification; queued for administrator review.",
      imageFindings,
    };
  }
  return {
    outcome: "SAFE",
    provider: "GOOGLE_CLOUD_VISION_NL",
    providerStatus: "OK",
    classification: "SAFE",
    categoriesFlagged: [],
    confidenceScore: highestNumericConfidence,
    reason: "Passed automated content safety verification.",
    imageFindings,
  };
}

async function runOpenAiModeration(
  combinedText: string,
  imageUrls: string[],
  threshold: number
): Promise<ContentModerationResult> {
  const apiKey = (process.env.MODERATION_API_KEY || "").trim();
  if (!apiKey) {
    return {
      outcome: "UNCERTAIN",
      provider: "OPENAI_MODERATION",
      providerStatus: "UNAVAILABLE",
      classification: "PROVIDER_UNAVAILABLE",
      categoriesFlagged: [],
      confidenceScore: null,
      reason: "MODERATION_API_KEY secret is not configured; routed to manual review.",
      imageFindings: [],
    };
  }

  const inputParts: any[] = [{ type: "text", text: combinedText.slice(0, 4000) }];
  imageUrls
    .filter((u) => /^https:\/\//i.test(u))
    .slice(0, 4)
    .forEach((url) => inputParts.push({ type: "image_url", image_url: { url } }));

  try {
    const resp = await fetch("https://api.openai.com/v1/moderations", {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${apiKey}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        model: "omni-moderation-latest",
        input: inputParts,
      }),
    });
    if (!resp.ok) {
      return {
        outcome: "UNCERTAIN",
        provider: "OPENAI_MODERATION",
        providerStatus: "UNAVAILABLE",
        classification: "PROVIDER_UNAVAILABLE",
        categoriesFlagged: [],
        confidenceScore: null,
        reason: `Moderation provider returned HTTP ${resp.status}; routed to manual review.`,
        imageFindings: [],
      };
    }
    const json: any = await resp.json();
    const res0 = Array.isArray(json?.results) ? json.results[0] : null;
    const scores: Record<string, number> = res0?.category_scores || {};
    const prohibitedKeys = ["sexual", "sexual/minors", "violence/graphic", "self-harm/instructions"];
    let maxScore: number | null = null;
    const flagged: string[] = [];
    let highRisk = false;
    let uncertain = false;

    for (const [k, rawScore] of Object.entries(scores)) {
      if (typeof rawScore !== "number") continue;
      if (maxScore === null || rawScore > maxScore) maxScore = rawScore;
      if (prohibitedKeys.includes(k) && rawScore >= threshold) {
        highRisk = true;
        flagged.push(k.toUpperCase());
      } else if (rawScore >= Math.max(0.45, threshold - 0.30)) {
        uncertain = true;
        flagged.push(`REVIEW_${k.toUpperCase()}`);
      }
    }

    if (highRisk) {
      return {
        outcome: "HIGH_CONFIDENCE_PROHIBITED",
        provider: "OPENAI_MODERATION",
        providerStatus: "OK",
        classification: "FLAGGED_EXPLICIT",
        categoriesFlagged: flagged,
        confidenceScore: maxScore,
        reason: `Prohibited explicit/unsafe content detected (${flagged.join(", ")}).`,
        imageFindings: [],
      };
    }
    if (uncertain || res0?.flagged === true) {
      return {
        outcome: "UNCERTAIN",
        provider: "OPENAI_MODERATION",
        providerStatus: "OK",
        classification: "UNCERTAIN_AI",
        categoriesFlagged: flagged,
        confidenceScore: maxScore,
        reason: "Moderation provider flagged listing for administrator verification.",
        imageFindings: [],
      };
    }
    return {
      outcome: "SAFE",
      provider: "OPENAI_MODERATION",
      providerStatus: "OK",
      classification: "SAFE",
      categoriesFlagged: [],
      confidenceScore: maxScore,
      reason: "Passed automated content safety verification.",
      imageFindings: [],
    };
  } catch {
    return {
      outcome: "UNCERTAIN",
      provider: "OPENAI_MODERATION",
      providerStatus: "UNAVAILABLE",
      classification: "PROVIDER_UNAVAILABLE",
      categoriesFlagged: [],
      confidenceScore: null,
      reason: "Moderation service temporarily unreachable; routed to manual review.",
      imageFindings: [],
    };
  }
}

export async function runContentModeration(params: {
  title: string;
  description: string;
  category: string;
  brand: string;
  model: string;
  imageUrls: string[];
  config: GlobalAutomationConfig;
}): Promise<ContentModerationResult> {
  const combinedText = [params.title, params.description, params.category, params.brand, params.model]
    .filter(Boolean)
    .join("\n");

  // 1. Deterministic prohibited-goods & explicit-service policy checks (always active regardless of external API)
  for (const rule of STRICT_PROHIBITED_PATTERNS) {
    if (rule.regex.test(combinedText)) {
      return {
        outcome: "HIGH_CONFIDENCE_PROHIBITED",
        provider: "RENTSPHERE_POLICY_ENGINE",
        providerStatus: "OK",
        classification: "FLAGGED_EXPLICIT",
        categoriesFlagged: [rule.category],
        confidenceScore: null, // Deterministic policy violation — do not fabricate an AI probability
        reason: rule.reason,
        imageFindings: [],
      };
    }
  }

  for (const rule of BORDERLINE_REVIEW_PATTERNS) {
    if (rule.regex.test(combinedText)) {
      return {
        outcome: "UNCERTAIN",
        provider: "RENTSPHERE_POLICY_ENGINE",
        providerStatus: "OK",
        classification: "UNCERTAIN_AI",
        categoriesFlagged: [rule.category],
        confidenceScore: null,
        reason: rule.reason,
        imageFindings: [],
      };
    }
  }

  if (!params.config.explicitContentDetectionEnabled || params.config.moderationProvider === "MANUAL_ONLY") {
    return {
      outcome: params.config.explicitContentDetectionEnabled ? "UNCERTAIN" : "SAFE",
      provider: params.config.moderationProvider,
      providerStatus: "DISABLED",
      classification: params.config.explicitContentDetectionEnabled ? "MANUAL_ONLY" : "CHECK_DISABLED",
      categoriesFlagged: [],
      confidenceScore: null,
      reason: params.config.explicitContentDetectionEnabled
        ? "External automated moderation set to manual-only mode."
        : "Explicit content detection disabled by Super Admin.",
      imageFindings: [],
    };
  }

  // 2. Local Firebase Emulator deterministic provider fixture (allows realistic Emulator tests without paid network calls)
  if (process.env.FUNCTIONS_EMULATOR === "true") {
    const joinedUrls = params.imageUrls.join(" ").toLowerCase();
    if (joinedUrls.includes("explicit_adult_test") || joinedUrls.includes("nsfw_explicit_test")) {
      return {
        outcome: "HIGH_CONFIDENCE_PROHIBITED",
        provider: "EMULATOR_VISION_FIXTURE",
        providerStatus: "EMULATOR_FIXTURE",
        classification: "FLAGGED_EXPLICIT",
        categoriesFlagged: ["EXPLICIT_IMAGE_ADULT"],
        confidenceScore: 0.96,
        reason: "Explicit adult photograph detected by image safety classifier.",
        imageFindings: params.imageUrls.map((url) => ({
          url,
          classification: url.toLowerCase().includes("explicit") ? "HIGH_CONFIDENCE_PROHIBITED" : "SAFE",
          adult: url.toLowerCase().includes("explicit") ? "VERY_LIKELY" : "VERY_UNLIKELY",
        })),
      };
    }
    if (joinedUrls.includes("uncertain_ai_test") || combinedText.toLowerCase().includes("uncertain_ai_fixture")) {
      return {
        outcome: "UNCERTAIN",
        provider: "EMULATOR_VISION_FIXTURE",
        providerStatus: "EMULATOR_FIXTURE",
        classification: "UNCERTAIN_AI",
        categoriesFlagged: ["UNCERTAIN_IMAGE_SAFE_SEARCH"],
        confidenceScore: 0.62,
        reason: "Image classification confidence is below auto-decision threshold; queued for administrator review.",
        imageFindings: params.imageUrls.map((url) => ({
          url,
          classification: "UNCERTAIN",
          adult: "POSSIBLE",
        })),
      };
    }
    if (joinedUrls.includes("provider_unavailable_test")) {
      return {
        outcome: "UNCERTAIN",
        provider: "GOOGLE_CLOUD_VISION_NL",
        providerStatus: "UNAVAILABLE",
        classification: "PROVIDER_UNAVAILABLE",
        categoriesFlagged: [],
        confidenceScore: null,
        reason: "Moderation provider unavailable; safely routed to manual review.",
        imageFindings: [],
      };
    }
    return {
      outcome: "SAFE",
      provider: "EMULATOR_VISION_FIXTURE",
      providerStatus: "EMULATOR_FIXTURE",
      classification: "SAFE",
      categoriesFlagged: [],
      confidenceScore: 0.04,
      reason: "Passed automated image and text content safety checks.",
      imageFindings: params.imageUrls.map((url) => ({
        url,
        classification: "SAFE",
        adult: "VERY_UNLIKELY",
        violence: "VERY_UNLIKELY",
      })),
    };
  }

  // 3. Production external Trust & Safety moderation provider
  if (params.config.moderationProvider === "OPENAI_MODERATION") {
    return runOpenAiModeration(combinedText, params.imageUrls, params.config.moderationConfidenceThreshold);
  }
  return runGoogleCloudModeration(combinedText, params.imageUrls, params.config.moderationConfidenceThreshold);
}

// ============================================================================
// PHASE 2: PRODUCT AUTO-APPROVAL ORCHESTRATOR
// ============================================================================

export async function evaluateProductListingSubmission(params: {
  itemId: string;
  itemData: Record<string, any>;
  ownerData: Record<string, any>;
  isAdminSubmitter?: boolean;
}): Promise<{
  decision: ProductAutomationDecision;
  moderationStatus: string;
  approvedByAdmin: boolean;
  isAvailable: boolean;
  reason: string;
  moderationRecordId: string;
  moderation: ContentModerationResult;
}> {
  const db = getDb();
  const config = await loadGlobalAutomationConfig();
  const item = params.itemData;
  const owner = params.ownerData;
  const now = Date.now();

  const title = String(item.title || "").trim();
  const description = String(item.description || "").trim();
  const category = String(item.category || "").trim();
  const imageUrls: string[] = Array.isArray(item.imageUrls)
    ? item.imageUrls.map((u: any) => String(u).trim()).filter(Boolean)
    : (item.imageUrl ? [String(item.imageUrl).trim()] : []);

  const validationIssues: string[] = [];
  let isDuplicate = false;

  // 1. Account & KYC verification check
  if (!params.isAdminSubmitter) {
    if (owner.status === "SUSPENDED" || owner.status === "BANNED" || owner.isBanned === true) {
      validationIssues.push("Owner account is not active.");
    }
    if (owner.kycVerified !== true || owner.kycStatus !== "VERIFIED") {
      validationIssues.push("Owner KYC verification is incomplete.");
    }
  }

  // 2. Listing completeness & quality checks (never blindly approve sparse/broken listings)
  if (title.length < 4) validationIssues.push("Title is too short for automatic approval.");
  if (description.length < 15) validationIssues.push("Description is too brief and requires manual review.");
  if (!VALID_LISTING_CATEGORIES.has(category.toUpperCase())) {
    validationIssues.push(`Unrecognized category "${category}" requires administrator verification.`);
  }
  if (imageUrls.length === 0) {
    validationIssues.push("At least one valid product photograph is required for automatic approval.");
  }
  const dailyRateInr = typeof item.dailyRateInr === "number" ? item.dailyRateInr : 0;
  const depositInr = typeof item.securityDepositInr === "number" ? item.securityDepositInr : -1;
  if (dailyRateInr <= 0 || depositInr < 0) {
    validationIssues.push("Invalid pricing or deposit fields.");
  }
  if (!item.city && !item.pinCode && !item.pickupPinCode) {
    validationIssues.push("Missing rental location or serviceability PIN code.");
  }
  if (!item.allowCustomerPickup && !item.allowVendorDelivery && !item.allowCourierDelivery) {
    validationIssues.push("No pickup or delivery fulfillment method enabled.");
  }

  // 3. Duplicate listing check (same owner, normalized title + category + city)
  const normTitle = title.toLowerCase().replace(/\s+/g, " ");
  const ownerItemsSnap = await db
    .collection(ITEMS_COLLECTION)
    .where("ownerId", "==", item.ownerId)
    .limit(50)
    .get();
  for (const doc of ownerItemsSnap.docs) {
    if (doc.id === params.itemId) continue;
    const d = doc.data();
    const otherTitle = String(d.title || "").trim().toLowerCase().replace(/\s+/g, " ");
    const otherCat = String(d.category || "").trim().toLowerCase();
    const otherStatus = String(d.moderationStatus || "");
    if (
      otherTitle === normTitle &&
      otherCat === category.toLowerCase() &&
      otherStatus !== "REJECTED" &&
      otherStatus !== "DELETED"
    ) {
      isDuplicate = true;
      validationIssues.push(`Potential duplicate of existing listing (${doc.id}).`);
      break;
    }
  }

  // 4. Content & image explicit-content moderation
  const moderation = await runContentModeration({
    title,
    description,
    category,
    brand: String(item.brand || ""),
    model: String(item.model || ""),
    imageUrls,
    config,
  });

  // 5. Decision matrix (APPROVE / REJECT / MANUAL_REVIEW)
  let decision: ProductAutomationDecision;
  let moderationStatus: string;
  let approvedByAdmin = false;
  let isAvailable = false;
  let reason: string;
  let queueBucket: string;

  if (moderation.outcome === "HIGH_CONFIDENCE_PROHIBITED") {
    if (config.automaticRejectionEnabled) {
      decision = "AUTO_REJECTED";
      moderationStatus = "REJECTED";
      approvedByAdmin = false;
      isAvailable = false;
      queueBucket = "FLAGGED_EXPLICIT";
      reason = moderation.reason;
    } else {
      decision = "MANUAL_REVIEW";
      moderationStatus = "PENDING_REVIEW";
      approvedByAdmin = false;
      isAvailable = false;
      queueBucket = "FLAGGED_EXPLICIT";
      reason = `Flagged for administrator review (auto-rejection disabled): ${moderation.reason}`;
    }
  } else if (moderation.outcome === "UNCERTAIN") {
    decision = "MANUAL_REVIEW";
    moderationStatus = "PENDING_REVIEW";
    approvedByAdmin = false;
    isAvailable = false;
    queueBucket = "UNCERTAIN_AI";
    reason = moderation.reason;
  } else if (validationIssues.length > 0 || isDuplicate) {
    decision = "MANUAL_REVIEW";
    moderationStatus = "PENDING_REVIEW";
    approvedByAdmin = false;
    isAvailable = false;
    queueBucket = "PENDING";
    reason = `Sent for manual review: ${validationIssues.join(" ")}`;
  } else if (config.productAutoApprovalEnabled) {
    decision = "AUTO_APPROVED";
    moderationStatus = "APPROVED";
    approvedByAdmin = true;
    isAvailable = true;
    queueBucket = "APPROVED";
    reason = "Automatically approved after passing mandatory validation and content safety checks.";
  } else {
    decision = "MANUAL_REVIEW";
    moderationStatus = "PENDING_REVIEW";
    approvedByAdmin = false;
    isAvailable = false;
    queueBucket = "PENDING";
    reason = "Listing submitted for administrator moderation review (Product Auto-Approval is OFF).";
  }

  // 6. Persist moderation record (private to owner & authorized admins)
  const modRef = db.collection(MODERATION_RECORDS_COLLECTION).doc();
  const recordData: Record<string, any> = {
    id: modRef.id,
    itemId: params.itemId,
    ownerId: item.ownerId,
    itemTitle: title,
    itemCategory: category,
    imageUrls,
    decision,
    queueBucket,
    moderationStatus,
    classification: moderation.classification,
    categoriesFlagged: moderation.categoriesFlagged,
    confidenceScore: moderation.confidenceScore,
    provider: moderation.provider,
    providerStatus: moderation.providerStatus,
    validationIssues,
    isDuplicate,
    reason,
    appealStatus: "NONE",
    appealReason: "",
    overriddenByAdmin: false,
    createdAt: now,
    updatedAt: now,
  };

  await db.runTransaction(async (tx) => {
    tx.set(modRef, recordData);
    tx.update(db.collection(ITEMS_COLLECTION).doc(params.itemId), {
      approvedByAdmin,
      isAvailable,
      moderationStatus,
      moderationReason: decision === "AUTO_APPROVED" ? "" : reason,
      moderationDecision: decision,
      moderationClassification: moderation.classification,
      moderationQueueBucket: queueBucket,
      moderationConfidenceScore: moderation.confidenceScore,
      moderationProvider: moderation.provider,
      latestModerationRecordId: modRef.id,
      approvalMode: decision === "AUTO_APPROVED" ? "AUTO" : "PENDING",
      ...(decision === "AUTO_APPROVED" ? { approvedAt: now, approvedBy: "SYSTEM_AUTOMATION" } : {}),
      updatedAt: now,
    });
  });

  // 7. Immutable audit record
  await writeAutomationAuditLog({
    actorUid: "SYSTEM_AUTOMATION",
    actorEmail: "automation@rentsphere.system",
    actorRole: "SYSTEM",
    action: `PRODUCT_${decision}`,
    targetId: params.itemId,
    targetType: "ITEM",
    summary: `${decision} for "${title}" (${moderation.classification}). ${reason}`,
    newState: {
      decision,
      moderationStatus,
      approvedByAdmin,
      classification: moderation.classification,
      confidenceScore: moderation.confidenceScore,
      provider: moderation.provider,
    },
  });

  // 8. Structured notifications to owner (respecting notifyOnAutoDecision)
  const ownerEmail = String(item.ownerEmail || owner.email || "").trim().toLowerCase();
  const shouldNotify =
    decision === "AUTO_REJECTED" ||
    config.notifyOnAutoDecision ||
    decision === "MANUAL_REVIEW";

  if (shouldNotify && item.ownerId) {
    const notifRef = db.collection(NOTIFICATIONS_COLLECTION).doc();
    if (decision === "AUTO_APPROVED") {
      await notifRef.set({
        id: notifRef.id,
        recipientUid: item.ownerId,
        recipientEmail: ownerEmail,
        subject: `Listing Automatically Approved: ${title}`,
        body: `Your listing "${title}" passed automated verification and is now live on the public marketplace.`,
        eventType: "LISTING_APPROVED",
        relatedEntityType: "LISTING",
        relatedEntityId: params.itemId,
        actionType: "OPEN_LISTING",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    } else if (decision === "AUTO_REJECTED") {
      await notifRef.set({
        id: notifRef.id,
        recipientUid: item.ownerId,
        recipientEmail: ownerEmail,
        subject: `Listing Automatically Rejected: ${title}`,
        body: `Your listing "${title}" was not published. Reason: ${reason} If you believe this was a mistake, you can submit an appeal from My Listed Assets.`,
        eventType: "LISTING_REJECTED",
        relatedEntityType: "LISTING",
        relatedEntityId: params.itemId,
        actionType: "OPEN_LISTING_REJECTION",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    } else {
      await notifRef.set({
        id: notifRef.id,
        recipientUid: item.ownerId,
        recipientEmail: ownerEmail,
        subject: `Listing Sent for Manual Review: ${title}`,
        body: `Your listing "${title}" has been queued for administrator review before publication. ${reason}`,
        eventType: "LISTING_SUBMITTED",
        relatedEntityType: "LISTING",
        relatedEntityId: params.itemId,
        actionType: "OPEN_LISTING",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    }
  }

  return {
    decision,
    moderationStatus,
    approvedByAdmin,
    isAvailable,
    reason,
    moderationRecordId: modRef.id,
    moderation,
  };
}

// ============================================================================
// PHASE 4: ATOMIC 11-POINT BOOKING AUTO-ACCEPT EVALUATOR
// ============================================================================

export interface AutoAcceptEvaluationResult {
  eligible: boolean;
  ownerHadAutoAcceptEnabled: boolean;
  reason: string;
}

/**
 * Pure, transaction-safe 11-point validation executed INSIDE the Firestore booking/payment transaction.
 * Guarantees double-booking prevention and never auto-accepts unpaid online bookings.
 */
export function evaluateBookingAutoAcceptConditions(params: {
  platformConfig: GlobalAutomationConfig;
  ownerSettings: OwnerAutoAcceptSettings;
  item: Record<string, any>;
  ownerData: Record<string, any>;
  borrowerData: Record<string, any>;
  booking: {
    takerId: string;
    ownerId: string;
    itemId: string;
    quantity: number;
    requestedStartAt: number;
    requestedEndAt: number;
    deliveryMethod: string;
    paymentMethod: string;
    paymentSatisfied: boolean;
    serviceabilityValid: boolean;
    pricingValid: boolean;
  };
  usableStock: number;
  overlappingReservedQty: number;
  now: number;
}): AutoAcceptEvaluationResult {
  const { platformConfig, ownerSettings, item, ownerData, borrowerData, booking, usableStock, overlappingReservedQty, now } = params;

  // 1. Platform & owner opt-in
  if (!platformConfig.bookingAutoAcceptPlatformEnabled) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: ownerSettings.autoAcceptEnabled,
      reason: "Booking Auto-Accept is currently disabled platform-wide by administration.",
    };
  }
  if (!ownerSettings.autoAcceptEnabled) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: false,
      reason: "Owner has Auto-Accept disabled.",
    };
  }

  // 2. Listing approved & active
  if (
    item.approvedByAdmin !== true ||
    item.isAvailable !== true ||
    item.moderationStatus === "SUSPENDED" ||
    item.moderationStatus === "ARCHIVED" ||
    item.moderationStatus === "REJECTED" ||
    item.inventoryStatus === "INACTIVE" ||
    item.inventoryStatus === "ARCHIVED"
  ) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Listing is not approved and active.",
    };
  }

  // 3. Item ownership verification
  if (!item.ownerId || item.ownerId !== booking.ownerId || item.ownerId !== ownerSettings.ownerUid) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Listing ownership mismatch.",
    };
  }
  if (ownerData.status === "SUSPENDED" || ownerData.status === "BANNED" || ownerData.isBanned === true) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Owner account is not active.",
    };
  }

  // Owner item & category scope filters
  if (ownerSettings.eligibleItemIds.length > 0 && !ownerSettings.eligibleItemIds.includes(booking.itemId)) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Item is not included in your Auto-Accept eligible items list.",
    };
  }
  if (ownerSettings.eligibleCategories.length > 0) {
    const itemCat = String(item.category || "").trim().toLowerCase();
    const allowedCats = ownerSettings.eligibleCategories.map((c) => c.toLowerCase());
    if (!allowedCats.includes(itemCat)) {
      return {
        eligible: false,
        ownerHadAutoAcceptEnabled: true,
        reason: `Category "${item.category}" is not enabled for Auto-Accept.`,
      };
    }
  }

  // 4. Requested dates & minimum notice period
  if (booking.requestedEndAt <= booking.requestedStartAt) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Invalid rental date range.",
    };
  }
  const noticeHours = (booking.requestedStartAt - now) / (3600 * 1000);
  if (ownerSettings.minNoticeHours > 0 && noticeHours < ownerSettings.minNoticeHours) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: `Booking starts in less than your ${ownerSettings.minNoticeHours}-hour minimum notice period.`,
    };
  }

  // 5 & 6. Usable stock & conflicting active reservations + owner buffer
  const remainingAfterBooking = usableStock - overlappingReservedQty - booking.quantity;
  if (remainingAfterBooking < 0) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Insufficient usable stock for the requested dates.",
    };
  }
  if (remainingAfterBooking < ownerSettings.minRemainingStockBuffer) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: `Booking would leave fewer than ${ownerSettings.minRemainingStockBuffer} buffer unit(s) available.`,
    };
  }

  // 7. Borrower account validity
  if (
    !booking.takerId ||
    booking.takerId === booking.ownerId ||
    borrowerData.status === "SUSPENDED" ||
    borrowerData.status === "BANNED" ||
    borrowerData.status === "DELETED" ||
    borrowerData.isBanned === true
  ) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Borrower account does not meet eligibility requirements.",
    };
  }

  // 8. KYC requirements where applicable
  if (item.requireBorrowerKyc === true && borrowerData.kycVerified !== true) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Borrower KYC verification is required for this listing.",
    };
  }

  // 9. Delivery / pickup serviceability & owner delivery restrictions
  if (!booking.serviceabilityValid) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Delivery or pickup serviceability check did not pass.",
    };
  }
  const methodUpper = String(booking.deliveryMethod || "").toUpperCase();
  if (
    ownerSettings.allowedDeliveryMethods.length > 0 &&
    !ownerSettings.allowedDeliveryMethods.includes(methodUpper)
  ) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: `Fulfillment method "${methodUpper}" requires manual owner approval.`,
    };
  }

  // 10. Rental duration & pricing validity
  if (!booking.pricingValid) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Pricing snapshot validation failed.",
    };
  }
  const durationHours = (booking.requestedEndAt - booking.requestedStartAt) / (3600 * 1000);
  if (durationHours < ownerSettings.minRentalHours || durationHours > ownerSettings.maxRentalHours) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: `Requested duration (${Math.round(durationHours)}h) is outside your Auto-Accept range (${ownerSettings.minRentalHours}h–${ownerSettings.maxRentalHours}h).`,
    };
  }

  // 11. Required payment or deposit conditions satisfied
  if (!booking.paymentSatisfied) {
    return {
      eligible: false,
      ownerHadAutoAcceptEnabled: true,
      reason: "Online payment/deposit capture is required before automatic acceptance.",
    };
  }

  return {
    eligible: true,
    ownerHadAutoAcceptEnabled: true,
    reason: "All eligibility, inventory, serviceability, and payment conditions satisfied.",
  };
}

// ============================================================================
// CALLABLE FUNCTIONS: SUPER ADMIN AUTOMATION, OWNER SETTINGS, APPEALS & QUEUE
// ============================================================================

export const getAutomationConfig = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    await verifyActiveAdmin(request, ["CONFIG_VIEW", "CONFIG_MANAGE", "VIEW_DASHBOARD", "LISTINGS_MODERATE"]);
    const config = await loadGlobalAutomationConfig();
    return { success: true, config };
  }
);

export const updateAutomationConfig = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const superAdmin = await verifySuperAdminOnly(request);
    await enforceRateLimit(superAdmin.uid, "updateAutomationConfig", 30, 60_000);

    const db = getDb();
    const prev = await loadGlobalAutomationConfig();
    const data = request.data || {};

    const nextThreshold =
      typeof data.moderationConfidenceThreshold === "number" && Number.isFinite(data.moderationConfidenceThreshold)
        ? Math.round(Math.min(0.99, Math.max(0.50, data.moderationConfidenceThreshold)) * 100) / 100
        : prev.moderationConfidenceThreshold;

    const rawProvider = typeof data.moderationProvider === "string"
      ? data.moderationProvider.trim().toUpperCase()
      : prev.moderationProvider;
    const nextProvider: GlobalAutomationConfig["moderationProvider"] =
      rawProvider === "OPENAI_MODERATION" || rawProvider === "MANUAL_ONLY"
        ? rawProvider
        : "GOOGLE_CLOUD_VISION_NL";

    const now = Date.now();
    const next: GlobalAutomationConfig = {
      productAutoApprovalEnabled:
        typeof data.productAutoApprovalEnabled === "boolean"
          ? data.productAutoApprovalEnabled
          : prev.productAutoApprovalEnabled,
      bookingAutoAcceptPlatformEnabled:
        typeof data.bookingAutoAcceptPlatformEnabled === "boolean"
          ? data.bookingAutoAcceptPlatformEnabled
          : prev.bookingAutoAcceptPlatformEnabled,
      explicitContentDetectionEnabled:
        typeof data.explicitContentDetectionEnabled === "boolean"
          ? data.explicitContentDetectionEnabled
          : prev.explicitContentDetectionEnabled,
      automaticRejectionEnabled:
        typeof data.automaticRejectionEnabled === "boolean"
          ? data.automaticRejectionEnabled
          : prev.automaticRejectionEnabled,
      manualReviewQueueEnabled:
        typeof data.manualReviewQueueEnabled === "boolean"
          ? data.manualReviewQueueEnabled
          : prev.manualReviewQueueEnabled,
      moderationConfidenceThreshold: nextThreshold,
      notifyOnAutoDecision:
        typeof data.notifyOnAutoDecision === "boolean"
          ? data.notifyOnAutoDecision
          : prev.notifyOnAutoDecision,
      moderationProvider: nextProvider,
      updatedAt: now,
      updatedBy: superAdmin.uid,
    };

    await db.collection(PLATFORM_SETTINGS_COLLECTION).doc(AUTOMATION_CONFIG_DOC).set(next, { merge: true });

    await writeAutomationAuditLog({
      actorUid: superAdmin.uid,
      actorEmail: superAdmin.email,
      actorRole: "SUPER_ADMIN",
      action: "UPDATE_AUTOMATION_CONFIG",
      targetId: AUTOMATION_CONFIG_DOC,
      targetType: "PLATFORM_CONFIG",
      summary: `Updated global Automation & Moderation settings (ProductAutoApprove=${next.productAutoApprovalEnabled}, BookingAutoAccept=${next.bookingAutoAcceptPlatformEnabled}, ExplicitDetection=${next.explicitContentDetectionEnabled}, Threshold=${next.moderationConfidenceThreshold}).`,
      previousState: prev as Record<string, any>,
      newState: next as Record<string, any>,
    });

    return { success: true, config: next };
  }
);

export const getAutomationAuditHistory = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    await verifyActiveAdmin(request, ["SECURITY_AUDIT", "VIEW_AUDIT_LOGS", "CONFIG_VIEW"]);
    const db = getDb();
    const limitVal = typeof request.data?.limit === "number"
      ? Math.max(1, Math.min(100, Math.floor(request.data.limit)))
      : 40;
    const snap = await db
      .collection(AUTOMATION_AUDIT_COLLECTION)
      .orderBy("timestamp", "desc")
      .limit(limitVal)
      .get();
    return {
      success: true,
      entries: snap.docs.map((d) => ({ id: d.id, ...d.data() })),
    };
  }
);

export const getOwnerAutoAcceptSettings = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    const [settings, globalConfig] = await Promise.all([
      loadOwnerAutoAcceptSettings(callerUid),
      loadGlobalAutomationConfig(),
    ]);
    // Never expose Super Admin moderation controls — return only owner settings + platform booking auto-accept availability
    return {
      success: true,
      settings,
      platformAutoAcceptEnabled: globalConfig.bookingAutoAcceptPlatformEnabled,
    };
  }
);

export const updateOwnerAutoAcceptSettings = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    await enforceRateLimit(callerUid, "updateOwnerAutoAccept", 30, 60_000);

    const db = getDb();
    const userDoc = await db.collection(USERS_COLLECTION).doc(callerUid).get();
    if (!userDoc.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }
    const userData = userDoc.data()!;
    if (userData.status === "SUSPENDED" || userData.status === "BANNED" || userData.isBanned === true) {
      throw new HttpsError("permission-denied", "Account is suspended or inactive.");
    }
    const isOwnerCapable = userData.renterEnabled === true || userData.role === "RENTER";
    if (!isOwnerCapable) {
      throw new HttpsError("permission-denied", "Enable Owner Studio capability before configuring Booking Auto-Accept.");
    }

    const prev = await loadOwnerAutoAcceptSettings(callerUid);
    const data = request.data || {};
    const minHours = typeof data.minRentalHours === "number"
      ? Math.max(1, Math.min(8760, Math.floor(data.minRentalHours)))
      : prev.minRentalHours;
    const maxHours = typeof data.maxRentalHours === "number"
      ? Math.max(minHours, Math.min(8760, Math.floor(data.maxRentalHours)))
      : Math.max(minHours, prev.maxRentalHours);
    const minNotice = typeof data.minNoticeHours === "number"
      ? Math.max(0, Math.min(168, Math.floor(data.minNoticeHours)))
      : prev.minNoticeHours;
    const buffer = typeof data.minRemainingStockBuffer === "number"
      ? Math.max(0, Math.min(50, Math.floor(data.minRemainingStockBuffer)))
      : prev.minRemainingStockBuffer;

    const allowedDelivery = Array.isArray(data.allowedDeliveryMethods)
      ? data.allowedDeliveryMethods
          .map((m: any) => String(m).trim().toUpperCase())
          .filter((m: string) => ["CUSTOMER_PICKUP", "VENDOR_DELIVERY", "COURIER_DELIVERY"].includes(m))
      : prev.allowedDeliveryMethods;
    if (allowedDelivery.length === 0) {
      throw new HttpsError("invalid-argument", "Select at least one allowed fulfillment method.");
    }

    const eligibleCategories = Array.isArray(data.eligibleCategories)
      ? data.eligibleCategories.map((c: any) => String(c).trim()).filter(Boolean).slice(0, 25)
      : prev.eligibleCategories;

    const eligibleItemIds = Array.isArray(data.eligibleItemIds)
      ? data.eligibleItemIds.map((id: any) => String(id).trim()).filter(Boolean).slice(0, 100)
      : prev.eligibleItemIds;

    const now = Date.now();
    const next: OwnerAutoAcceptSettings = {
      ownerUid: callerUid,
      autoAcceptEnabled:
        typeof data.autoAcceptEnabled === "boolean" ? data.autoAcceptEnabled : prev.autoAcceptEnabled,
      eligibleCategories,
      eligibleItemIds,
      minRentalHours: minHours,
      maxRentalHours: maxHours,
      minNoticeHours: minNotice,
      minRemainingStockBuffer: buffer,
      allowedDeliveryMethods: allowedDelivery,
      updatedAt: now,
    };

    await db.collection(OWNER_AUTOMATION_COLLECTION).doc(callerUid).set(next, { merge: true });

    await writeAutomationAuditLog({
      actorUid: callerUid,
      actorEmail: String(userData.email || request.auth?.token?.email || callerUid),
      actorRole: "RENTER",
      action: "UPDATE_OWNER_AUTO_ACCEPT",
      targetId: callerUid,
      targetType: "OWNER_AUTOMATION",
      summary: `Owner ${next.autoAcceptEnabled ? "enabled" : "disabled"} Booking Auto-Accept (min=${minHours}h, max=${maxHours}h, notice=${minNotice}h, buffer=${buffer}).`,
      previousState: prev as Record<string, any>,
      newState: next as Record<string, any>,
    });

    return { success: true, settings: next };
  }
);

export const submitListingAppeal = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    await enforceRateLimit(callerUid, "submitListingAppeal", 10, 3_600_000);

    const itemId = typeof request.data?.itemId === "string" ? request.data.itemId.trim() : "";
    const appealReason = typeof request.data?.reason === "string" ? request.data.reason.trim().slice(0, 800) : "";
    if (!itemId) throw new HttpsError("invalid-argument", "itemId is required.");
    if (appealReason.length < 10) {
      throw new HttpsError("invalid-argument", "Provide a clear appeal explanation (at least 10 characters).");
    }

    const db = getDb();
    const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
    const itemSnap = await itemRef.get();
    if (!itemSnap.exists) throw new HttpsError("not-found", "Listing not found.");
    const item = itemSnap.data()!;
    if (item.ownerId !== callerUid) {
      throw new HttpsError("permission-denied", "Only the listing owner can appeal this moderation decision.");
    }
    if (item.moderationStatus !== "REJECTED" && item.moderationStatus !== "CHANGES_REQUESTED") {
      throw new HttpsError("failed-precondition", "Only rejected or change-requested listings can be appealed.");
    }

    const appealCount = typeof item.appealCount === "number" ? item.appealCount : 0;
    if (appealCount >= 3) {
      throw new HttpsError("resource-exhausted", "Maximum appeal limit reached for this listing.");
    }

    const now = Date.now();
    const modRecordId = typeof item.latestModerationRecordId === "string" ? item.latestModerationRecordId : "";

    await db.runTransaction(async (tx) => {
      tx.update(itemRef, {
        moderationStatus: "APPEAL_PENDING",
        moderationQueueBucket: "APPEALS",
        approvedByAdmin: false,
        isAvailable: false,
        appealStatus: "PENDING",
        appealReason,
        appealSubmittedAt: now,
        appealCount: appealCount + 1,
        updatedAt: now,
      });
      if (modRecordId) {
        tx.set(
          db.collection(MODERATION_RECORDS_COLLECTION).doc(modRecordId),
          {
            queueBucket: "APPEALS",
            moderationStatus: "APPEAL_PENDING",
            appealStatus: "PENDING",
            appealReason,
            appealSubmittedAt: now,
            updatedAt: now,
          },
          { merge: true }
        );
      }
    });

    await writeAutomationAuditLog({
      actorUid: callerUid,
      actorEmail: String(request.auth?.token?.email || callerUid),
      actorRole: "RENTER",
      action: "SUBMIT_LISTING_APPEAL",
      targetId: itemId,
      targetType: "ITEM",
      summary: `Owner appealed moderation rejection for "${item.title || itemId}".`,
      newState: { appealStatus: "PENDING", appealReason },
    });

    return { success: true, itemId, appealStatus: "PENDING", moderationStatus: "APPEAL_PENDING" };
  }
);

export const getAdminModerationQueue = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    await verifyActiveAdmin(request, ["LISTINGS_VIEW", "LISTINGS_MODERATE", "MODERATE_ITEMS"]);
    const db = getDb();
    const bucket = typeof request.data?.bucket === "string" ? request.data.bucket.trim().toUpperCase() : "ALL";
    const limitVal = typeof request.data?.limit === "number"
      ? Math.max(1, Math.min(100, Math.floor(request.data.limit)))
      : 50;

    const snap = await db
      .collection(MODERATION_RECORDS_COLLECTION)
      .orderBy("updatedAt", "desc")
      .limit(limitVal)
      .get();

    const records = snap.docs
      .map((d) => ({ id: d.id, ...d.data() } as Record<string, any>))
      .filter((r) => {
        if (bucket === "ALL") return r.moderationStatus !== "APPROVED";
        if (bucket === "PENDING") return r.queueBucket === "PENDING" && r.moderationStatus === "PENDING_REVIEW";
        if (bucket === "FLAGGED_EXPLICIT") return r.queueBucket === "FLAGGED_EXPLICIT" || r.classification === "FLAGGED_EXPLICIT";
        if (bucket === "UNCERTAIN_AI") return r.queueBucket === "UNCERTAIN_AI" || r.classification === "UNCERTAIN_AI";
        if (bucket === "REJECTED") return r.moderationStatus === "REJECTED";
        if (bucket === "APPEALS") return r.appealStatus === "PENDING" || r.moderationStatus === "APPEAL_PENDING";
        return true;
      });

    return { success: true, records };
  }
);

export const reviewModerationDecision = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const adminCaller = await verifyActiveAdmin(request, ["LISTINGS_MODERATE", "MODERATE_ITEMS"]);
    const itemId = typeof request.data?.itemId === "string" ? request.data.itemId.trim() : "";
    const decision = typeof request.data?.decision === "string" ? request.data.decision.trim().toUpperCase() : "";
    const reviewReason = typeof request.data?.reviewReason === "string" ? request.data.reviewReason.trim().slice(0, 600) : "";

    if (!itemId) throw new HttpsError("invalid-argument", "itemId is required.");
    if (!["APPROVE", "REJECT", "REQUEST_CHANGES"].includes(decision)) {
      throw new HttpsError("invalid-argument", "decision must be APPROVE, REJECT, or REQUEST_CHANGES.");
    }
    if ((decision === "REJECT" || decision === "REQUEST_CHANGES") && reviewReason.length < 5) {
      throw new HttpsError("invalid-argument", "A review reason is required when rejecting or requesting changes.");
    }

    const db = getDb();
    const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
    const itemSnap = await itemRef.get();
    if (!itemSnap.exists) throw new HttpsError("not-found", "Listing not found.");
    const item = itemSnap.data()!;

    // Owner cannot manually approve their own listing even if they also hold an admin account
    if (decision === "APPROVE" && item.ownerId === adminCaller.uid) {
      throw new HttpsError("permission-denied", "Listing owners cannot manually approve their own listings.");
    }

    const now = Date.now();
    const nextApproved = decision === "APPROVE";
    const nextModStatus =
      decision === "APPROVE"
        ? "APPROVED"
        : decision === "REQUEST_CHANGES"
          ? "CHANGES_REQUESTED"
          : "REJECTED";
    const prevState = {
      moderationStatus: item.moderationStatus || "",
      approvedByAdmin: item.approvedByAdmin === true,
      moderationDecision: item.moderationDecision || "",
    };

    const modRecordId = typeof item.latestModerationRecordId === "string" ? item.latestModerationRecordId : "";

    await db.runTransaction(async (tx) => {
      tx.update(itemRef, {
        approvedByAdmin: nextApproved,
        isAvailable: nextApproved,
        moderationStatus: nextModStatus,
        moderationReason: nextApproved ? "" : reviewReason,
        moderationQueueBucket: nextApproved ? "APPROVED" : "REJECTED",
        approvalMode: "MANUAL_ADMIN",
        moderatedBy: adminCaller.uid,
        moderatedAt: now,
        ...(item.appealStatus === "PENDING" ? { appealStatus: nextApproved ? "UPHELD_APPROVED" : "DENIED" } : {}),
        updatedAt: now,
      });

      if (modRecordId) {
        tx.set(
          db.collection(MODERATION_RECORDS_COLLECTION).doc(modRecordId),
          {
            moderationStatus: nextModStatus,
            queueBucket: nextApproved ? "APPROVED" : "REJECTED",
            overriddenByAdmin: true,
            reviewedByAdminUid: adminCaller.uid,
            reviewedByAdminEmail: adminCaller.email,
            reviewReason: reviewReason || "Approved by administrator.",
            reviewedAt: now,
            ...(item.appealStatus === "PENDING" ? { appealStatus: nextApproved ? "UPHELD_APPROVED" : "DENIED" } : {}),
            updatedAt: now,
          },
          { merge: true }
        );
      }
    });

    await writeAutomationAuditLog({
      actorUid: adminCaller.uid,
      actorEmail: adminCaller.email,
      actorRole: adminCaller.role.toUpperCase(),
      action: `ADMIN_MODERATION_OVERRIDE_${decision}`,
      targetId: itemId,
      targetType: "ITEM",
      summary: `Administrator ${decision} listing "${item.title || itemId}". ${reviewReason || "Approved for public marketplace."}`,
      previousState: prevState,
      newState: { moderationStatus: nextModStatus, approvedByAdmin: nextApproved, reviewReason },
    });

    // Notify owner with structured routing payload
    if (item.ownerId) {
      const notifRef = db.collection(NOTIFICATIONS_COLLECTION).doc();
      await notifRef.set({
        id: notifRef.id,
        recipientUid: item.ownerId,
        recipientEmail: String(item.ownerEmail || "").toLowerCase(),
        subject: nextApproved
          ? `Listing Approved: ${item.title || itemId}`
          : decision === "REQUEST_CHANGES"
            ? `Listing Changes Requested: ${item.title || itemId}`
            : `Listing Rejected: ${item.title || itemId}`,
        body: nextApproved
          ? `An administrator approved your listing "${item.title || itemId}" for the public marketplace.`
          : `Administrator review (${nextModStatus}) for "${item.title || itemId}". Reason: ${reviewReason}`,
        eventType: nextApproved ? "LISTING_APPROVED" : "LISTING_REJECTED",
        relatedEntityType: "LISTING",
        relatedEntityId: itemId,
        actionType: nextApproved ? "OPEN_LISTING" : "OPEN_LISTING_REJECTION",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    }

    return {
      success: true,
      itemId,
      decision,
      moderationStatus: nextModStatus,
      approvedByAdmin: nextApproved,
    };
  }
);

export function computeModerationIdempotencyHash(parts: string[]): string {
  return crypto.createHash("sha256").update(parts.join("|")).digest("hex").slice(0, 24);
}

/**
 * Atomic post-payment Auto-Accept evaluation for online paid bookings whose payment was just captured.
 * Runs in a Firestore transaction so concurrent bookings or owner toggle-off are strictly serialized.
 */
export async function tryAutoAcceptCapturedBooking(bookingId: string): Promise<{
  autoAccepted: boolean;
  skippedReason: string;
}> {
  const db = getDb();
  const bookingRef = db.collection("bookings").doc(bookingId);
  const resRef = db.collection("inventoryReservations").doc(bookingId);

  const txOutcome = await db.runTransaction(async (tx) => {
    const bDoc = await tx.get(bookingRef);
    if (!bDoc.exists) return { autoAccepted: false, skippedReason: "", notify: false, booking: null as any };
    const b = bDoc.data()!;
    if (b.status !== "PENDING_APPROVAL" || b.paymentStatus !== "CAPTURED") {
      return { autoAccepted: false, skippedReason: "", notify: false, booking: b };
    }

    const [itemDoc, ownerDoc, borrowerDoc, autoCfgDoc, ownerAutoDoc, resDoc] = await Promise.all([
      tx.get(db.collection(ITEMS_COLLECTION).doc(b.itemId)),
      tx.get(db.collection(USERS_COLLECTION).doc(b.ownerId)),
      tx.get(db.collection(USERS_COLLECTION).doc(b.takerId)),
      tx.get(db.collection(PLATFORM_SETTINGS_COLLECTION).doc(AUTOMATION_CONFIG_DOC)),
      tx.get(db.collection(OWNER_AUTOMATION_COLLECTION).doc(b.ownerId)),
      tx.get(resRef),
    ]);

    if (!itemDoc.exists || !ownerDoc.exists || !borrowerDoc.exists) {
      return { autoAccepted: false, skippedReason: "Missing item or participant record.", notify: false, booking: b };
    }
    const item = itemDoc.data()!;
    const ownerData = ownerDoc.data()!;
    const borrowerData = borrowerDoc.data()!;

    const rawCfg = autoCfgDoc.exists ? autoCfgDoc.data()! : {};
    const platformConfig: GlobalAutomationConfig = {
      ...DEFAULT_AUTOMATION_CONFIG,
      productAutoApprovalEnabled: rawCfg.productAutoApprovalEnabled === true,
      bookingAutoAcceptPlatformEnabled: rawCfg.bookingAutoAcceptPlatformEnabled !== false,
    };
    const rawOwnerAuto = ownerAutoDoc.exists ? ownerAutoDoc.data()! : {};
    const ownerSettings: OwnerAutoAcceptSettings = {
      ownerUid: b.ownerId,
      ...DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS,
      autoAcceptEnabled: rawOwnerAuto.autoAcceptEnabled === true,
      eligibleCategories: Array.isArray(rawOwnerAuto.eligibleCategories) ? rawOwnerAuto.eligibleCategories : [],
      eligibleItemIds: Array.isArray(rawOwnerAuto.eligibleItemIds) ? rawOwnerAuto.eligibleItemIds : [],
      minRentalHours: typeof rawOwnerAuto.minRentalHours === "number" ? rawOwnerAuto.minRentalHours : 24,
      maxRentalHours: typeof rawOwnerAuto.maxRentalHours === "number" ? rawOwnerAuto.maxRentalHours : 720,
      minNoticeHours: typeof rawOwnerAuto.minNoticeHours === "number" ? rawOwnerAuto.minNoticeHours : 0,
      minRemainingStockBuffer: typeof rawOwnerAuto.minRemainingStockBuffer === "number" ? rawOwnerAuto.minRemainingStockBuffer : 0,
      allowedDeliveryMethods:
        Array.isArray(rawOwnerAuto.allowedDeliveryMethods) && rawOwnerAuto.allowedDeliveryMethods.length > 0
          ? rawOwnerAuto.allowedDeliveryMethods
          : [...DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS.allowedDeliveryMethods],
    };

    const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
    const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
    const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
    const usableStock = Math.max(0, totalStock - maintenance - damaged);
    const now = Date.now();

    const activeSnap = await tx.get(
      db.collection("bookings")
        .where("itemId", "==", b.itemId)
        .where("status", "in", ["PENDING_PAYMENT", "PENDING_APPROVAL", "APPROVED_AWAITING_PICKUP", "READY_FOR_HANDOVER", "ACTIVE_IN_USE"])
    );
    let overlappingOtherQty = 0;
    const bStart = b.requestedStartAt || now;
    const bEnd = b.requestedEndAt || bStart + (b.rentalDurationMs || 86400000);
    activeSnap.forEach((doc) => {
      if (doc.id === bookingId) return;
      const other = doc.data();
      if (other.status === "PENDING_PAYMENT" && typeof other.reservationExpiresAt === "number" && other.reservationExpiresAt <= now) {
        return;
      }
      const oStart = other.actualHandoverAt || other.requestedStartAt || 0;
      const oEnd = other.rentalDueAt || other.requestedEndAt || oStart + (other.rentalDurationMs || 86400000);
      if (bStart < oEnd && bEnd > oStart) {
        overlappingOtherQty += typeof other.quantity === "number" ? other.quantity : 1;
      }
    });

    const evalRes = evaluateBookingAutoAcceptConditions({
      platformConfig,
      ownerSettings,
      item,
      ownerData,
      borrowerData,
      booking: {
        takerId: b.takerId,
        ownerId: b.ownerId,
        itemId: b.itemId,
        quantity: typeof b.quantity === "number" ? b.quantity : 1,
        requestedStartAt: bStart,
        requestedEndAt: bEnd,
        deliveryMethod: String(b.deliveryMethod || "VENDOR_DELIVERY"),
        paymentMethod: String(b.paymentMethod || "ONLINE_ESCROW"),
        paymentSatisfied: true,
        serviceabilityValid: true,
        pricingValid: true,
      },
      usableStock,
      overlappingReservedQty: overlappingOtherQty,
      now,
    });

    if (evalRes.eligible) {
      tx.update(bookingRef, {
        status: "APPROVED_AWAITING_PICKUP",
        approvalMode: "AUTO",
        autoAcceptEvaluated: true,
        autoAccepted: true,
        autoAcceptSkippedReason: "",
        approvedAt: now,
        approvedBy: "SYSTEM_AUTO_ACCEPT",
        updatedAt: now,
      });
      if (resDoc.exists) {
        tx.update(resRef, { status: "CONFIRMED", confirmedAt: now, updatedAt: now });
      }
      const evRef = db.collection("bookingEvents").doc();
      tx.set(evRef, {
        id: evRef.id,
        bookingId,
        itemId: b.itemId,
        takerId: b.takerId,
        ownerId: b.ownerId,
        actorUid: "SYSTEM_AUTO_ACCEPT",
        actorRole: "SYSTEM",
        eventType: "BOOKING_AUTO_ACCEPTED",
        fromStatus: "PENDING_APPROVAL",
        toStatus: "APPROVED_AWAITING_PICKUP",
        summary: `Automatically accepted paid booking for "${b.itemTitle || b.itemId}".`,
        createdAt: now,
      });
      return { autoAccepted: true, skippedReason: "", notify: true, booking: b };
    }

    if (evalRes.ownerHadAutoAcceptEnabled) {
      tx.update(bookingRef, {
        autoAcceptEvaluated: true,
        autoAccepted: false,
        autoAcceptSkippedReason: evalRes.reason,
        updatedAt: now,
      });
      return { autoAccepted: false, skippedReason: evalRes.reason, notify: true, booking: b };
    }

    return { autoAccepted: false, skippedReason: "", notify: false, booking: b };
  });

  if (txOutcome.notify && txOutcome.booking) {
    const b = txOutcome.booking;
    const now = Date.now();
    if (txOutcome.autoAccepted) {
      const ownerNotif = db.collection(NOTIFICATIONS_COLLECTION).doc();
      const borrowerNotif = db.collection(NOTIFICATIONS_COLLECTION).doc();
      await Promise.all([
        ownerNotif.set({
          id: ownerNotif.id,
          bookingId,
          recipientUid: b.ownerId,
          recipientEmail: b.ownerEmail || "",
          subject: `Paid Booking Auto-Accepted: ${b.itemTitle || bookingId}`,
          body: `Payment was verified and "${b.itemTitle || bookingId}" was automatically accepted per your Auto-Accept rules.`,
          eventType: "BOOKED",
          relatedEntityType: "BOOKING",
          relatedEntityId: bookingId,
          actionType: "OPEN_OWNER_BOOKING",
          targetRole: "RENTER",
          timestamp: now,
          isRead: false,
        }),
        borrowerNotif.set({
          id: borrowerNotif.id,
          bookingId,
          recipientUid: b.takerId,
          recipientEmail: b.takerEmail || "",
          subject: `Booking Automatically Approved: ${b.itemTitle || bookingId}`,
          body: `Payment captured and your booking for "${b.itemTitle || bookingId}" is automatically approved and ready for handover.`,
          eventType: "BOOKING_APPROVED",
          relatedEntityType: "BOOKING",
          relatedEntityId: bookingId,
          actionType: "OPEN_BORROWER_BOOKING",
          targetRole: "TAKER",
          timestamp: now,
          isRead: false,
        }),
      ]);
    } else if (txOutcome.skippedReason) {
      const ownerNotif = db.collection(NOTIFICATIONS_COLLECTION).doc();
      await ownerNotif.set({
        id: ownerNotif.id,
        bookingId,
        recipientUid: b.ownerId,
        recipientEmail: b.ownerEmail || "",
        subject: `Manual Approval Required: ${b.itemTitle || bookingId}`,
        body: `Payment was captured for "${b.itemTitle || bookingId}", but Auto-Accept was skipped: ${txOutcome.skippedReason}`,
        eventType: "BOOKED",
        relatedEntityType: "BOOKING",
        relatedEntityId: bookingId,
        actionType: "OPEN_OWNER_BOOKING",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    }
  }

  return { autoAccepted: txOutcome.autoAccepted, skippedReason: txOutcome.skippedReason };
}
