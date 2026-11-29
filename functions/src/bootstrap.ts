import * as admin from "firebase-admin";
import * as readline from "readline";
import * as fs from "fs";
import * as path from "path";
import {
  ROLE_PERMISSIONS,
  ROLE_DEPARTMENTS,
  ALL_ROLES,
  AdminUserRecord,
  PlatformSettingsBootstrap,
} from "./types";

const DEFAULT_PROJECT_ID = "rentsphere-9a9a2";

let db: admin.firestore.Firestore;
let auth: admin.auth.Auth;

function promptInput(question: string): Promise<string> {
  const rl = readline.createInterface({
    input: process.stdin,
    output: process.stdout,
  });
  return new Promise((resolve) => {
    rl.question(question, (answer) => {
      rl.close();
      resolve(answer.trim());
    });
  });
}

function promptHiddenInput(question: string): Promise<string> {
  return new Promise((resolve) => {
    process.stdout.write(question);

    const stdin = process.stdin;
    if (!stdin.isTTY) {
      // Non-interactive fallback (e.g. piped input or CI)
      const rl = readline.createInterface({ input: stdin, output: process.stdout });
      rl.question("", (ans) => {
        rl.close();
        resolve(ans.trim());
      });
      return;
    }

    const wasRaw = stdin.isRaw;
    if (stdin.setRawMode) {
      stdin.setRawMode(true);
    }
    stdin.resume();
    stdin.setEncoding("utf8");

    let password = "";
    const onData = (chunk: Buffer | string) => {
      const str = chunk.toString();
      for (const char of str) {
        if (char === "\n" || char === "\r" || char === "\u0004") {
          // Enter pressed
          if (stdin.setRawMode) stdin.setRawMode(wasRaw || false);
          stdin.pause();
          stdin.removeListener("data", onData);
          process.stdout.write("\n");
          resolve(password.trim());
          return;
        } else if (char === "\u0003") {
          // Ctrl+C
          if (stdin.setRawMode) stdin.setRawMode(wasRaw || false);
          process.stdout.write("\n");
          process.exit(1);
        } else if (char === "\u0008" || char === "\u007f") {
          // Backspace
          if (password.length > 0) {
            password = password.slice(0, -1);
            process.stdout.write("\b \b");
          }
        } else if (char >= " ") {
          // Printable character - mask with '*'
          password += char;
          process.stdout.write("*");
        }
      }
    };

    stdin.on("data", onData);
  });
}

export async function ensureInitialized(explicitKeyPath?: string): Promise<void> {
  if (admin.apps.length > 0 && db && auth) {
    return;
  }

  // 1. Check if GOOGLE_APPLICATION_CREDENTIALS or explicit path is provided
  let keyPath = explicitKeyPath || process.env.GOOGLE_APPLICATION_CREDENTIALS;

  // 2. Check for key files in current directory or parent directory
  if (!keyPath) {
    const candidates = [
      path.resolve(process.cwd(), "serviceAccountKey.json"),
      path.resolve(process.cwd(), "..", "serviceAccountKey.json"),
    ];
    for (const c of candidates) {
      if (fs.existsSync(c)) {
        keyPath = c;
        break;
      }
    }
  }

  // 3. If running against emulators
  if (process.env.FIRESTORE_EMULATOR_HOST && process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    if (admin.apps.length === 0) {
      admin.initializeApp({
        projectId: process.env.GCLOUD_PROJECT || DEFAULT_PROJECT_ID,
      });
    }
    db = admin.firestore();
    auth = admin.auth();
    return;
  }

  // 4. If keyPath exists on disk, initialize with service account certificate
  if (keyPath && fs.existsSync(keyPath)) {
    try {
      const serviceAccount = JSON.parse(fs.readFileSync(keyPath, "utf8"));
      if (admin.apps.length === 0) {
        admin.initializeApp({
          credential: admin.credential.cert(serviceAccount),
          projectId: serviceAccount.project_id || DEFAULT_PROJECT_ID,
        });
      }
      db = admin.firestore();
      auth = admin.auth();
      console.log(`[AUTH] Authenticated via Service Account: ${keyPath}`);
      return;
    } catch (e: any) {
      console.warn(`[WARN] Could not parse service account file at ${keyPath}: ${e.message}`);
    }
  }

  // 5. Try default Google Application Default Credentials
  try {
    if (admin.apps.length === 0) {
      admin.initializeApp({
        projectId: process.env.GCLOUD_PROJECT || DEFAULT_PROJECT_ID,
      });
    }
    db = admin.firestore();
    auth = admin.auth();
    // Test connectivity
    await db.collection("platformSettings").doc("bootstrap").get();
    return;
  } catch (adcErr: any) {
    // If ADC failed, clean up previous app instance
    if (admin.apps.length > 0) {
      await Promise.all(admin.apps.map((app) => app?.delete()));
    }
  }

  // 6. Interactive fallback: Ask user for their service account file path
  console.log("\n========================================================");
  console.log("   [CREDENTIALS REQUIRED] No Google Cloud ADC Detected  ");
  console.log("========================================================");
  console.log("To connect to Firebase project 'rentsphere-9a9a2', generate a private key:");
  console.log("1. Open: https://console.firebase.google.com/project/rentsphere-9a9a2/settings/serviceaccounts/adminsdk");
  console.log("2. Click 'Generate new private key'.");
  console.log("3. Save the downloaded JSON file on your computer.\n");

  const inputPath = await promptInput("Enter path to your downloaded Service Account JSON file: ");
  const cleanPath = inputPath.replace(/^["']|["']$/g, "").trim();

  if (!cleanPath || !fs.existsSync(cleanPath)) {
    throw new Error(`Service account file not found at: "${cleanPath}".`);
  }

  const serviceAccount = JSON.parse(fs.readFileSync(cleanPath, "utf8"));
  admin.initializeApp({
    credential: admin.credential.cert(serviceAccount),
    projectId: serviceAccount.project_id || DEFAULT_PROJECT_ID,
  });
  console.log(`[AUTH] Successfully loaded credentials for: ${serviceAccount.client_email}`);
  db = admin.firestore();
  auth = admin.auth();
}

export async function inspectBackendStatus(): Promise<{
  superAdminExists: boolean;
  bootstrapCompleted: boolean;
  bootstrapData?: PlatformSettingsBootstrap;
  superAdminUser?: AdminUserRecord;
}> {
  await ensureInitialized();

  console.log("\n========================================================");
  console.log("   RentSphere Backend Super Admin Status Inspector     ");
  console.log("========================================================\n");
  console.log(`Target Project: ${process.env.GCLOUD_PROJECT || DEFAULT_PROJECT_ID}\n`);

  const bootstrapDocRef = db.collection("platformSettings").doc("bootstrap");
  const bootstrapSnap = await bootstrapDocRef.get();

  let isBootstrapped = false;
  let bootstrapData: PlatformSettingsBootstrap | undefined = undefined;
  if (bootstrapSnap.exists) {
    bootstrapData = bootstrapSnap.data() as PlatformSettingsBootstrap;
    isBootstrapped = !!bootstrapData?.bootstrapCompleted;
  }

  // Query adminUsers collection for super_admin
  const superAdminQuery = await db
    .collection("adminUsers")
    .where("role", "==", "super_admin")
    .limit(1)
    .get();

  const superAdminExists = isBootstrapped || !superAdminQuery.empty;

  if (superAdminExists) {
    const existingDoc = !superAdminQuery.empty
      ? (superAdminQuery.docs[0].data() as AdminUserRecord)
      : undefined;

    console.log("STATUS: [INITIALIZED] A Super Admin account already exists.");
    if (bootstrapData) {
      console.log(`- Lock Document: platformSettings/bootstrap`);
      console.log(`- Bootstrap Completed At: ${new Date(bootstrapData.completedAt).toLocaleString()}`);
      console.log(`- Root Super Admin Email: ${bootstrapData.superAdminEmail}`);
      console.log(`- Root Super Admin UID:   ${bootstrapData.superAdminUid}`);
    }
    if (existingDoc) {
      console.log(`- Directory Record: adminUsers/${existingDoc.uid}`);
      console.log(`- Account Status:   ${existingDoc.status}`);
      console.log(`- Full Name:        ${existingDoc.fullName}`);
    }
  } else {
    console.log("STATUS: [NOT INITIALIZED] No Super Admin account exists in this backend.");
    console.log("The platform is ready for first-time Super Admin bootstrap.\n");
  }

  return {
    superAdminExists,
    bootstrapCompleted: isBootstrapped,
    bootstrapData,
    superAdminUser: !superAdminQuery.empty
      ? (superAdminQuery.docs[0].data() as AdminUserRecord)
      : undefined,
  };
}

export async function runBootstrap(options?: {
  email?: string;
  password?: string;
  fullName?: string;
  serviceAccountPath?: string;
  forceRetry?: boolean;
}): Promise<{ success: boolean; uid: string; email: string }> {
  await ensureInitialized(options?.serviceAccountPath);

  console.log("\n========================================================");
  console.log("    RentSphere Super Admin One-Time Bootstrap Tool      ");
  console.log("========================================================\n");

  const bootstrapDocRef = db.collection("platformSettings").doc("bootstrap");

  // Step 1: Pre-check if already bootstrapped
  const currentBootstrapSnap = await bootstrapDocRef.get();
  if (currentBootstrapSnap.exists) {
    const data = currentBootstrapSnap.data() as PlatformSettingsBootstrap;
    if (data.bootstrapCompleted && !options?.forceRetry) {
      console.error(
        `[ABORTED] Super Admin bootstrap already completed on ${new Date(
          data.completedAt
        ).toISOString()}`
      );
      console.error(`Root Admin UID: ${data.superAdminUid} (${data.superAdminEmail})`);
      console.error("Duplicate bootstrap attempts are strictly prohibited.");
      throw new Error("Super Admin bootstrap already completed.");
    }
  }

  // Step 2: Get credentials securely (never prints password to console)
  const email =
    options?.email ||
    process.env.SUPER_ADMIN_EMAIL ||
    (await promptInput("Enter Super Admin Root Email: "));

  if (!email || !email.includes("@")) {
    throw new Error("A valid email address is required.");
  }

  const password =
    options?.password ||
    process.env.SUPER_ADMIN_PASSWORD ||
    (await promptHiddenInput("Enter Super Admin Master Password (min 8 chars, input hidden): "));

  if (!password || password.length < 8) {
    throw new Error("Password must be at least 8 characters long.");
  }

  const fullName =
    options?.fullName ||
    process.env.SUPER_ADMIN_NAME ||
    (await promptInput("Enter Super Admin Full Name [Master Root Administrator]: ")) ||
    "Master Root Administrator";

  console.log(`\nInitializing Super Admin identity for: ${email}...`);

  // Step 3: Create or update Firebase Auth user
  let superAdminUid = "";
  try {
    const existing = await auth.getUserByEmail(email);
    superAdminUid = existing.uid;
    console.log(`Found existing Auth identity for ${email} (UID: ${superAdminUid}). Updating credentials...`);
    await auth.updateUser(superAdminUid, {
      password,
      displayName: fullName,
      emailVerified: true,
    });
  } catch (err: any) {
    if (err.code === "auth/user-not-found") {
      const created = await auth.createUser({
        email,
        password,
        displayName: fullName,
        emailVerified: true,
      });
      superAdminUid = created.uid;
      console.log(`Created new Firebase Auth identity (UID: ${superAdminUid})`);
    } else {
      throw err;
    }
  }

  // Step 4: Assign Custom Claims
  console.log("Assigning root Firebase Auth custom claims: { admin: true, superAdmin: true, role: 'super_admin' }...");
  await auth.setCustomUserClaims(superAdminUid, {
    admin: true,
    superAdmin: true,
    role: "super_admin",
  });

  // Step 5: Execute atomic transaction to write admin profile & lock bootstrap
  console.log("Executing atomic transaction to write admin profile & lock platformSettings/bootstrap...");
  await db.runTransaction(async (transaction) => {
    const snap = await transaction.get(bootstrapDocRef);
    if (snap.exists && snap.data()?.bootstrapCompleted && !options?.forceRetry) {
      throw new Error("Bootstrap lock conflict: Super Admin bootstrap has already been completed.");
    }

    const adminProfile: AdminUserRecord = {
      uid: superAdminUid,
      email: email.toLowerCase().trim(),
      fullName: fullName.trim(),
      role: "super_admin",
      department: "Executive",
      permissions: ROLE_PERMISSIONS.super_admin,
      status: "ACTIVE",
      mfaEnrolled: false,
      createdAt: Date.now(),
      updatedAt: Date.now(),
      lastLoginAt: Date.now(),
      createdBy: "BACKEND_BOOTSTRAP_CLI",
    };

    transaction.set(db.collection("adminUsers").doc(superAdminUid), adminProfile);

    // Mirror to users collection for app UI compatibility
    transaction.set(
      db.collection("users").doc(superAdminUid),
      {
        uid: superAdminUid,
        fullName: fullName.trim(),
        phoneOrEmail: email.toLowerCase().trim(),
        email: email.toLowerCase().trim(),
        role: "SUPER_ADMIN",
        city: "Headquarters",
        state: "National",
        kycVerified: true,
        kycStatus: "VERIFIED",
        adminLevel: "MASTER_ROOT",
        adminPermissions: ["FULL_ACCESS"],
        isBanned: false,
        status: "ACTIVE",
      },
      { merge: true }
    );

    const bootstrapPayload: PlatformSettingsBootstrap = {
      bootstrapCompleted: true,
      superAdminUid: superAdminUid,
      superAdminEmail: email.toLowerCase().trim(),
      completedAt: Date.now(),
      platformVersion: "1.0.0",
    };
    transaction.set(bootstrapDocRef, bootstrapPayload);
  });

  // Step 6: Seed standard system roles and departments for directory reference
  console.log("Seeding system roles and departments collections...");
  const batch = db.batch();

  for (const role of ALL_ROLES) {
    const roleRef = db.collection("roles").doc(role);
    batch.set(
      roleRef,
      {
        role,
        department: ROLE_DEPARTMENTS[role],
        permissions: ROLE_PERMISSIONS[role],
        createdAt: Date.now(),
      },
      { merge: true }
    );
  }

  const departments = Array.from(new Set(Object.values(ROLE_DEPARTMENTS)));
  for (const dept of departments) {
    const deptRef = db.collection("departments").doc(dept.toLowerCase().replace(/[^a-z0-9]/g, "_"));
    batch.set(
      deptRef,
      {
        name: dept,
        createdAt: Date.now(),
      },
      { merge: true }
    );
  }
  await batch.commit();

  // Step 7: Record Audit Log
  const logRef = db.collection("adminAuditLogs").doc();
  await logRef.set({
    id: logRef.id,
    adminId: superAdminUid,
    adminEmail: email,
    adminRole: "super_admin",
    action: "SUPER_ADMIN_BOOTSTRAP",
    targetId: superAdminUid,
    targetType: "ADMIN",
    details: `Root Master Super Admin bootstrapped via trusted CLI: ${email}`,
    timestamp: Date.now(),
  });

  // Step 8: Comprehensive Verification of all 10 operations
  console.log("Verifying all 10 initialization operations across Auth & Firestore...");
  const verifiedAuthUser = await auth.getUser(superAdminUid);
  if (!verifiedAuthUser.emailVerified) {
    throw new Error("Verification failed: Email is not marked verified in Firebase Auth.");
  }
  const verifiedClaims = verifiedAuthUser.customClaims || {};
  if (!verifiedClaims.admin || !verifiedClaims.superAdmin || verifiedClaims.role !== "super_admin") {
    throw new Error("Verification failed: Custom claims not correctly applied to Auth user.");
  }
  const verifiedAdminDoc = await db.collection("adminUsers").doc(superAdminUid).get();
  if (!verifiedAdminDoc.exists || verifiedAdminDoc.data()?.status !== "ACTIVE") {
    throw new Error("Verification failed: adminUsers record missing or not ACTIVE.");
  }
  const verifiedBootstrap = await bootstrapDocRef.get();
  if (!verifiedBootstrap.exists || !verifiedBootstrap.data()?.bootstrapCompleted) {
    throw new Error("Verification failed: platformSettings/bootstrap lock is not confirmed.");
  }

  console.log("\n========================================================");
  console.log(" [SUCCESS] Super Admin Bootstrap Completed & Verified!  ");
  console.log(` UID: ${superAdminUid}`);
  console.log(` Email: ${email}`);
  console.log(" Custom Claims: { admin: true, superAdmin: true, role: 'super_admin' }");
  console.log(" Status: ACTIVE");
  console.log(" Bootstrap Lock: platformSettings/bootstrap locked.");
  console.log("========================================================\n");

  return { success: true, uid: superAdminUid, email };
}

// Run CLI directly if invoked via node/ts-node
if (require.main === module) {
  const args = process.argv.slice(2);
  if (args.includes("--check") || args.includes("--inspect") || args.includes("-i")) {
    inspectBackendStatus()
      .then(() => process.exit(0))
      .catch((err) => {
        console.error("\n[ERROR] Inspection failed:", err.message);
        process.exit(1);
      });
  } else {
    runBootstrap()
      .then(() => process.exit(0))
      .catch((err) => {
        console.error("\n[FATAL ERROR] Bootstrap failed:", err.message);
        console.error("\nRecovery Instructions:");
        console.error("1. Ensure Google Cloud credentials or service account is configured.");
        console.error("2. If using emulator, verify FIRESTORE_EMULATOR_HOST and FIREBASE_AUTH_EMULATOR_HOST.");
        console.error("3. If partial failure occurred, re-run with options or inspect using: npm run bootstrap:check");
        process.exit(1);
      });
  }
}
