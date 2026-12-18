/**
 * Centralized Firebase App Check enforcement configuration for Cloud Functions v2 callables.
 *
 * Security rule:
 * - Enable App Check enforcement (ENFORCE_APP_CHECK=true in Firebase runtime environment)
 *   ONLY AFTER Play Integrity attestation is configured in Firebase Console and validated
 *   on staging/production Android clients.
 * - Automatically disabled in the local Firebase Functions Emulator so automated tests
 *   and security-rule verification run without bypassing real Auth or Firestore rules.
 */
export const ENFORCE_APP_CHECK: boolean =
  process.env.ENFORCE_APP_CHECK === "true" && process.env.FUNCTIONS_EMULATOR !== "true";
