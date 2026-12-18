package com.rentsphere.app.data.repository

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.*
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.functions.FirebaseFunctions
import com.rentsphere.app.data.model.*
import com.rentsphere.app.util.DeviceNotificationHelper
import com.rentsphere.app.util.RentSphereErrorHandler
import com.rentsphere.app.util.RentSphereFirebaseMessagingService
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.coroutines.resume
import kotlin.random.Random

class AuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val context: Context? = null
) {
    companion object {
        private const val TAG = "RentSphereDiagnostic"

        private val EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
        )

        fun isValidEmail(email: String): Boolean {
            return email.isNotBlank() && EMAIL_PATTERN.matcher(email.trim()).matches()
        }

        fun isValidPhone(phone: String): Boolean {
            val digits = phone.filter { it.isDigit() }
            return digits.length in 10..13
        }

        const val OTP_COOLDOWN_SECONDS = 60
    }

    private val usersCollection = db.collection("users")
    private val adminUsersCollection = db.collection("adminUsers")
    private val platformSettingsCollection = db.collection("platformSettings")
    private val functions = FirebaseFunctions.getInstance("us-central1")

    // Activity reference for PhoneAuth Play Integrity / reCAPTCHA
    var cachedActivity: Activity? = null

    // Phone Authentication transient state (In-memory only; zero Firestore persistence)
    private var activeVerificationId: String? = null
    private var resendingToken: PhoneAuthProvider.ForceResendingToken? = null
    private var autoVerifiedCredential: PhoneAuthCredential? = null

    // In-memory verification cache for pre-registration email OTP verification (Zero Firestore writes)
    private val pendingEmailOtps = ConcurrentHashMap<String, Pair<String, Long>>()

    // Centralized Authentication State
    private val _authState = MutableStateFlow<RentSphereAuthState>(
        if (auth.currentUser == null) RentSphereAuthState.Unauthenticated else RentSphereAuthState.Loading
    )
    val authState: StateFlow<RentSphereAuthState> = _authState.asStateFlow()

    // Resend OTP Cooldown tracker
    private var lastOtpSentTimestamp: Long = 0L

    init {
        // Startup check of existing Firebase session
        auth.addAuthStateListener { firebaseAuth ->
            val firebaseUser = firebaseAuth.currentUser
            if (firebaseUser == null) {
                _authState.value = RentSphereAuthState.Unauthenticated
            } else {
                _authState.value = RentSphereAuthState.Loading
                usersCollection.document(firebaseUser.uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            _authState.value = RentSphereAuthState.AuthenticationError(
                                error.localizedMessage ?: "Failed to retrieve user profile"
                            )
                            return@addSnapshotListener
                        }
                        if (snapshot == null || !snapshot.exists()) {
                            _authState.value = RentSphereAuthState.ProfileIncomplete(
                                uid = firebaseUser.uid,
                                email = firebaseUser.email,
                                phoneNumber = firebaseUser.phoneNumber
                            )
                        } else {
                            val profile = runCatching {
                                snapshot.toObject(UserProfile::class.java)?.let { u ->
                                    if (u.uid.isBlank()) u.copy(uid = firebaseUser.uid) else u
                                }
                            }.getOrNull()

                            if (profile != null) {
                                if (profile.isAccountSuspended) {
                                    val fallback = if (profile.isDeactivated) "Your account was deactivated upon request. Data is retained securely for audit and compliance."
                                    else "Your account has been suspended by RentSphere administration."
                                    _authState.value = RentSphereAuthState.AccountSuspended(
                                        user = profile,
                                        reason = profile.banReason.ifBlank { fallback }
                                    )
                                } else {
                                    _authState.value = RentSphereAuthState.Authenticated(profile)
                                }
                            } else {
                                _authState.value = RentSphereAuthState.ProfileIncomplete(
                                    uid = firebaseUser.uid,
                                    email = firebaseUser.email,
                                    phoneNumber = firebaseUser.phoneNumber
                                )
                            }
                        }
                    }
            }
        }
    }

    val currentUserFlow: Flow<UserProfile?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val firebaseUser = firebaseAuth.currentUser
            if (firebaseUser == null) {
                trySend(null)
            } else {
                usersCollection.document(firebaseUser.uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            trySend(null)
                            return@addSnapshotListener
                        }
                        val profile = runCatching {
                            snapshot?.toObject(UserProfile::class.java)?.let { user ->
                                if (user.uid.isBlank()) user.copy(uid = firebaseUser.uid) else user
                            }
                        }.getOrNull()
                        trySend(profile)
                    }
            }
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    /** Real-time flow tracking the active administrator profile from adminUsers collection */
    val currentAdminRecordFlow: Flow<AdminUserRecord?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val firebaseUser = firebaseAuth.currentUser
            if (firebaseUser == null) {
                trySend(null)
            } else {
                adminUsersCollection.document(firebaseUser.uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            trySend(null)
                            return@addSnapshotListener
                        }
                        val record = snapshot?.toObject(AdminUserRecord::class.java)
                        trySend(record)
                    }
            }
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    /** Real-time flow tracking whether the Super Admin has been established via platformSettings/bootstrap */
    fun observeSuperAdminExists(): Flow<Boolean> = callbackFlow {
        val registration = platformSettingsCollection.document("bootstrap")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(false)
                    return@addSnapshotListener
                }
                val exists = snapshot != null && snapshot.exists() && snapshot.getBoolean("bootstrapCompleted") == true
                trySend(exists)
            }
        awaitClose { registration.remove() }
    }

    suspend fun checkSuperAdminExists(): Boolean = runCatching {
        val doc = platformSettingsCollection.document("bootstrap").get().await()
        doc.exists() && doc.getBoolean("bootstrapCompleted") == true
    }.getOrDefault(false)

    // =========================================================================
    // OTP COOLDOWN & SECURITY HELPERS
    // =========================================================================

    fun canSendOtp(): Boolean {
        val elapsedSeconds = (System.currentTimeMillis() - lastOtpSentTimestamp) / 1000
        return elapsedSeconds >= OTP_COOLDOWN_SECONDS
    }

    fun getRemainingOtpCooldownSeconds(): Int {
        val elapsedSeconds = (System.currentTimeMillis() - lastOtpSentTimestamp) / 1000
        return if (elapsedSeconds < OTP_COOLDOWN_SECONDS) (OTP_COOLDOWN_SECONDS - elapsedSeconds).toInt() else 0
    }

    private fun markOtpSent() {
        lastOtpSentTimestamp = System.currentTimeMillis()
    }

    // =========================================================================
    // 1. EMAIL VERIFICATION WITH 6-DIGIT OTP (IN-MEMORY; ZERO FIRESTORE WRITES)
    // =========================================================================

    suspend fun sendEmailVerificationOtp(email: String): Result<String> = runCatching {
        val cleanEmail = email.trim().lowercase()
        require(isValidEmail(cleanEmail)) { "Please enter a valid email address." }

        if (!canSendOtp()) {
            throw IllegalStateException("Please wait ${getRemainingOtpCooldownSeconds()} seconds before requesting a new code.")
        }

        val otp = String.format("%06d", Random.nextInt(100000, 999999))
        val now = System.currentTimeMillis()
        val expiresAt = now + (10 * 60 * 1000) // 10 minutes

        pendingEmailOtps[cleanEmail] = Pair(otp, expiresAt)
        markOtpSent()

        logDiagnostic("EMAIL_OTP_GENERATED", details = "cleanEmail=$cleanEmail (stored in-memory; zero Firestore writes)")

        // Dispatch in-app notification & device alert
        val messageBody = "Your RentSphere account registration verification code is $otp. It is valid for 10 minutes. Do not share this code with anyone."
        dispatchVerificationAlert(
            recipient = cleanEmail,
            title = "RentSphere Account Verification Code",
            body = messageBody,
            eventType = "VERIFICATION_OTP"
        )

        otp
    }

    suspend fun verifyEmailOtp(email: String, enteredOtp: String): Result<Boolean> = runCatching {
        val cleanEmail = email.trim().lowercase()
        val entry = pendingEmailOtps[cleanEmail]
            ?: throw IllegalArgumentException("No pending verification found for $cleanEmail. Please request a new code.")

        val storedOtp = entry.first
        val expiresAt = entry.second

        if (System.currentTimeMillis() > expiresAt) {
            pendingEmailOtps.remove(cleanEmail)
            throw IllegalArgumentException("Verification code has expired. Please request a fresh code.")
        }

        if (enteredOtp.trim() != storedOtp) {
            throw IllegalArgumentException("Invalid verification code. Please check and try again.")
        }

        pendingEmailOtps.remove(cleanEmail)
        logDiagnostic("EMAIL_OTP_VERIFIED_SUCCESS", details = "cleanEmail=$cleanEmail verified successfully")
        true
    }

    // =========================================================================
    // 2. PHONE VERIFICATION & SIGN-IN WITH FIREBASE PHONE AUTHENTICATION
    // =========================================================================

    suspend fun sendPhoneVerificationOtp(
        phone: String,
        activity: Activity? = null
    ): Result<String> = suspendCancellableCoroutine { continuation ->
        val cleanPhone = formatPhoneNumber(phone)
        if (!isValidPhone(cleanPhone)) {
            val err = IllegalArgumentException("Please enter a valid 10-digit mobile phone number.")
            logDiagnosticError("PHONE_VALIDATION_FAILED", path = null, throwable = err)
            continuation.resume(Result.failure(err))
            return@suspendCancellableCoroutine
        }

        if (!canSendOtp()) {
            val err = IllegalStateException("Please wait ${getRemainingOtpCooldownSeconds()} seconds before requesting a new OTP.")
            continuation.resume(Result.failure(err))
            return@suspendCancellableCoroutine
        }

        val targetActivity = activity ?: cachedActivity ?: (context as? Activity)
        logDiagnostic("PHONE_VERIFY_REQUEST_INITIATE", details = "Phone: $cleanPhone, ActivityProvided: ${targetActivity != null}")

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                logDiagnostic("PHONE_VERIFICATION_AUTO_COMPLETED", details = "Instant verification or SMS auto-retrieval completed")
                autoVerifiedCredential = credential
                markOtpSent()
                if (continuation.isActive) {
                    continuation.resume(Result.success("AUTO_VERIFIED"))
                }
            }

            override fun onVerificationFailed(e: FirebaseException) {
                logDiagnosticError("PHONE_VERIFICATION_CALLBACK_FAILED", path = null, throwable = e)
                if (continuation.isActive) {
                    continuation.resume(Result.failure(Exception(mapAuthException(e))))
                }
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                logDiagnostic("PHONE_VERIFICATION_CODE_SENT", details = "verificationId received from Firebase Auth")
                activeVerificationId = verificationId
                resendingToken = token
                markOtpSent()

                val messageBody = "RentSphere verification SMS code sent to $cleanPhone."
                dispatchVerificationAlert(
                    recipient = cleanPhone,
                    title = "RentSphere Mobile Verification",
                    body = messageBody,
                    eventType = "PHONE_OTP"
                )

                if (continuation.isActive) {
                    continuation.resume(Result.success(verificationId))
                }
            }
        }

        try {
            val builder = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(cleanPhone)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setCallbacks(callbacks)

            if (targetActivity != null) {
                builder.setActivity(targetActivity)
            }

            if (resendingToken != null) {
                builder.setForceResendingToken(resendingToken!!)
            }

            PhoneAuthProvider.verifyPhoneNumber(builder.build())
            logDiagnostic("PHONE_VERIFY_CALL_DISPATCHED", details = "PhoneAuthProvider.verifyPhoneNumber invoked successfully")
        } catch (e: Throwable) {
            logDiagnosticError("PHONE_VERIFY_CALL_EXCEPTION", path = null, throwable = e)
            if (continuation.isActive) {
                continuation.resume(Result.failure(e))
            }
        }
    }

    suspend fun signInWithPhone(
        phone: String,
        enteredOtp: String,
        fullName: String = "",
        role: UserRole = UserRole.TAKER,
        city: String = "",
        state: String = ""
    ): Result<UserProfile> = runCatching {
        val cleanPhone = formatPhoneNumber(phone)
        logDiagnostic("PHONE_SIGN_IN_START", details = "Attempting phone sign-in for $cleanPhone")

        val credential = autoVerifiedCredential ?: run {
            val verificationId = activeVerificationId
                ?: throw IllegalStateException("Verification session not found. Please tap 'Send Verification OTP' first.")
            val trimmedOtp = enteredOtp.trim()
            require(trimmedOtp.length == 6) { "Please enter the 6-digit verification code received via SMS." }
            PhoneAuthProvider.getCredential(verificationId, trimmedOtp)
        }

        logDiagnostic("PHONE_SIGN_IN_FIREBASE_AUTH", details = "Executing auth.signInWithCredential")
        val authResult = try {
            auth.signInWithCredential(credential).await()
        } catch (e: Throwable) {
            logDiagnosticError("PHONE_SIGN_IN_CREDENTIAL_FAILED", path = null, throwable = e)
            throw Exception(mapAuthException(e))
        }

        val firebaseUser = authResult.user ?: auth.currentUser
            ?: throw IllegalStateException("Firebase user is null after phone sign-in.")
        val uid = firebaseUser.uid
        val verifiedPhone = firebaseUser.phoneNumber ?: cleanPhone

        logDiagnostic("PHONE_SIGN_IN_AUTHENTICATED", details = "User authenticated in Firebase Auth. UID: $uid")

        val profile = try {
            getOrCreateUserProfile(
                uid = uid,
                fullName = fullName.ifBlank { "Mobile Member (${verifiedPhone.takeLast(4)})" },
                email = firebaseUser.email ?: "",
                phone = verifiedPhone,
                photoUrl = firebaseUser.photoUrl?.toString() ?: "",
                role = role,
                city = city,
                state = state
            )
        } catch (e: Throwable) {
            logDiagnosticError("PHONE_PROFILE_CREATION_FAILED", path = "users/$uid", throwable = e)
            throw e
        }

        activeVerificationId = null
        autoVerifiedCredential = null

        if (profile.isAccountSuspended) {
            logDiagnostic("PHONE_USER_SUSPENDED", details = "UID $uid is marked suspended or deactivated")
            auth.signOut()
            val fallback = if (profile.isDeactivated) "Your account was deactivated upon request. Data is retained securely for audit and compliance."
            else "Your account has been suspended by RentSphere administration."
            val resolvedReason = profile.banReason.ifBlank { fallback }
            _authState.value = RentSphereAuthState.AccountSuspended(
                user = profile,
                reason = resolvedReason
            )
            throw IllegalStateException(resolvedReason)
        }

        _authState.value = RentSphereAuthState.Authenticated(profile)
        profile
    }

    suspend fun registerWithPhone(
        fullName: String,
        phone: String,
        enteredOtp: String,
        role: UserRole = UserRole.TAKER,
        city: String = "",
        state: String = ""
    ): Result<UserProfile> = runCatching {
        require(fullName.trim().isNotBlank()) { "Full legal name is required for registration." }
        signInWithPhone(phone, enteredOtp, fullName, role, city, state).getOrThrow()
    }

    // =========================================================================
    // 3. GOOGLE SIGN-IN (CREDENTIAL MANAGER ID TOKEN)
    // =========================================================================

    suspend fun signInWithGoogleCredential(
        credential: AuthCredential,
        displayName: String = "",
        role: UserRole = UserRole.TAKER,
        city: String = "",
        state: String = "",
        pinCode: String = ""
    ): Result<UserProfile> = runCatching {
        try {
            val result = auth.signInWithCredential(credential).await()
            val firebaseUser = result.user ?: error("Google user identity not found.")
            val uid = firebaseUser.uid
            val email = firebaseUser.email ?: ""
            val name = displayName.ifBlank { firebaseUser.displayName ?: email.substringBefore("@") }
            val photo = firebaseUser.photoUrl?.toString() ?: ""

            getOrCreateUserProfile(
                uid = uid,
                fullName = name,
                email = email,
                phone = firebaseUser.phoneNumber ?: "",
                photoUrl = photo,
                role = role,
                city = city,
                state = state,
                pinCode = pinCode
            )
        } catch (e: Throwable) {
            throw Exception(mapAuthException(e))
        }
    }

    suspend fun signInWithGoogleIdToken(
        idToken: String,
        displayName: String = "",
        role: UserRole = UserRole.TAKER,
        city: String = "",
        state: String = "",
        pinCode: String = ""
    ): Result<UserProfile> {
        require(idToken.isNotBlank()) { "Google ID token is required for federated sign-in." }
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        return signInWithGoogleCredential(
            credential = credential,
            displayName = displayName,
            role = role,
            city = city,
            state = state,
            pinCode = pinCode
        )
    }

    // =========================================================================
    // 4. PUBLIC SIGN-UP (EMAIL & PASSWORD)
    // =========================================================================

    suspend fun signUp(
        fullName: String,
        email: String,
        password: String,
        role: UserRole,
        city: String,
        state: String,
        phoneNumber: String = ""
    ): Result<UserProfile> = runCatching {
        val cleanEmail = email.trim().lowercase()
        require(isValidEmail(cleanEmail)) { "Please enter a valid email address." }
        require(password.length >= 6) { "Password must be at least 6 characters long." }

        require(role != UserRole.ADMIN) {
            "Platform Administrator accounts cannot be self-registered. They can only be provisioned by the Super Super Admin with verified KYC."
        }

        require(role != UserRole.SUPER_ADMIN) {
            "Super Super Admin accounts cannot be created from the public registration screen. Use the dedicated Root Master Portal."
        }

        try {
            val result = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val firebaseUser = result.user ?: error("User UID missing from Firebase Auth")
            val uid = firebaseUser.uid

            val cleanPhone = if (phoneNumber.isNotBlank()) formatPhoneNumber(phoneNumber) else ""

            val profile = getOrCreateUserProfile(
                uid = uid,
                fullName = fullName.trim().ifBlank { "RentSphere Member" },
                email = cleanEmail,
                phone = cleanPhone,
                photoUrl = "",
                role = role,
                city = city.trim(),
                state = state.trim()
            )

            // Attempt to dispatch Firebase email verification link
            runCatching { firebaseUser.sendEmailVerification() }

            profile
        } catch (e: Throwable) {
            throw Exception(mapAuthException(e))
        }
    }

    // =========================================================================
    // 5. LOGIN (EMAIL OR PHONE WITH PASSWORD)
    // =========================================================================

    suspend fun login(identifier: String, password: String): Result<Unit> = runCatching {
        val cleanId = identifier.trim()
        require(cleanId.isNotBlank()) { "Please enter your email or mobile number." }
        require(password.isNotBlank()) { "Password cannot be empty." }

        val targetEmail = if (cleanId.contains("@")) {
            require(isValidEmail(cleanId)) { "Please enter a valid email address." }
            cleanId.lowercase()
        } else {
            // Identifier is mobile phone number: instruct user to use Phone OTP rather than unauthenticated query
            throw IllegalArgumentException(
                "Mobile phone accounts sign in securely using SMS OTP. Please tap 'Continue with Phone OTP' below."
            )
        }

        try {
            logDiagnostic("LOGIN_EMAIL_PASSWORD_START", details = "Attempting email sign in for $targetEmail")
            auth.signInWithEmailAndPassword(targetEmail, password).await()
            logDiagnostic("LOGIN_EMAIL_PASSWORD_SUCCESS", details = "Email sign in succeeded for $targetEmail")
            Unit
        } catch (e: Throwable) {
            logDiagnosticError("LOGIN_EMAIL_PASSWORD_FAIL", path = null, throwable = e)
            throw Exception(mapAuthException(e))
        }
    }

    // =========================================================================
    // 6. ACCOUNT LINKING & DUPLICATE PREVENTION
    // =========================================================================

    suspend fun linkCredential(credential: AuthCredential): Result<UserProfile> = runCatching {
        val currentUser = auth.currentUser
            ?: throw IllegalStateException("No active authenticated session to link credentials to.")

        try {
            val linkResult = currentUser.linkWithCredential(credential).await()
            val user = linkResult.user ?: currentUser

            val updates = mutableMapOf<String, Any>(
                "updatedAt" to System.currentTimeMillis()
            )
            user.email?.let { if (it.isNotBlank()) updates["email"] = it.lowercase() }
            user.phoneNumber?.let { if (it.isNotBlank()) updates["phoneNumber"] = it }
            user.photoUrl?.let { if (it.toString().isNotBlank()) updates["photoUrl"] = it.toString() }

            usersCollection.document(currentUser.uid).set(updates, SetOptions.merge()).await()

            val snapshot = usersCollection.document(currentUser.uid).get().await()
            snapshot.toObject(UserProfile::class.java)?.copy(uid = currentUser.uid)
                ?: throw IllegalStateException("Could not retrieve profile after linking.")
        } catch (e: FirebaseAuthUserCollisionException) {
            throw IllegalStateException(
                "This credential is already registered to another RentSphere account. " +
                "Automatic account merging is disabled for security. Please sign in to that account first to manage linked credentials."
            )
        } catch (e: Throwable) {
            throw Exception(mapAuthException(e))
        }
    }

    suspend fun linkEmailPassword(email: String, password: String): Result<UserProfile> {
        val cleanEmail = email.trim().lowercase()
        require(isValidEmail(cleanEmail)) { "Please enter a valid email address." }
        require(password.length >= 6) { "Password must be at least 6 characters long." }
        val credential = EmailAuthProvider.getCredential(cleanEmail, password)
        return linkCredential(credential)
    }

    suspend fun linkGoogle(idToken: String, accessToken: String? = null): Result<UserProfile> {
        require(idToken.isNotBlank()) { "Google ID Token cannot be empty." }
        val credential = GoogleAuthProvider.getCredential(idToken, accessToken)
        return linkCredential(credential)
    }

    suspend fun linkPhone(verificationId: String, smsCode: String): Result<UserProfile> {
        require(verificationId.isNotBlank()) { "Verification session ID missing." }
        require(smsCode.length in 4..6) { "Please enter a valid verification code." }
        val credential = PhoneAuthProvider.getCredential(verificationId, smsCode.trim())
        return linkCredential(credential)
    }

    // =========================================================================
    // 7. FIRESTORE USER PROFILE PERSISTENCE (users/{uid})
    // =========================================================================

    suspend fun getOrCreateUserProfile(
        uid: String,
        fullName: String = "",
        email: String = "",
        phone: String = "",
        photoUrl: String = "",
        role: UserRole = UserRole.TAKER,
        city: String = "",
        state: String = "",
        pinCode: String = "",
        district: String = "",
        preferredLanguage: String = "en"
    ): UserProfile {
        val safeRole = if (role == UserRole.ADMIN || role == UserRole.SUPER_ADMIN) UserRole.TAKER else role
        val cleanEmail = email.trim().lowercase()
        val cleanPhone = if (phone.isNotBlank()) formatPhoneNumber(phone) else ""

        // Primary path: Backend-authoritative profile completion & dual-role initialization
        try {
            val payload = hashMapOf<String, Any>(
                "initialRole" to safeRole.name,
                "fullName" to fullName.trim(),
                "email" to cleanEmail,
                "phoneNumber" to cleanPhone,
                "city" to city.trim(),
                "district" to district.trim(),
                "state" to state.trim(),
                "pinCode" to pinCode.trim(),
                "photoUrl" to photoUrl.trim(),
                "preferredLanguage" to preferredLanguage
            )
            functions.getHttpsCallable("completeUserProfile").call(payload).await()
            val refreshed = usersCollection.document(uid).get().await()
                .toObject(UserProfile::class.java)?.copy(uid = uid)
            if (refreshed != null) {
                return refreshed
            }
        } catch (fnEx: Exception) {
            val isNotDeployed = fnEx is com.google.firebase.functions.FirebaseFunctionsException &&
                    fnEx.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND
            if (!isNotDeployed) {
                Log.w(TAG, "completeUserProfile callable notice: ${fnEx.message}")
            }
        }

        // Local/offline fallback if callable endpoint is unreachable during local development
        val docRef = usersCollection.document(uid)
        val snapshot = docRef.get().await()

        if (snapshot.exists()) {
            val existing = snapshot.toObject(UserProfile::class.java)?.copy(uid = uid)
            if (existing != null) {
                val updates = mutableMapOf<String, Any>(
                    "updatedAt" to System.currentTimeMillis()
                )
                if (existing.email.isBlank() && cleanEmail.isNotBlank()) updates["email"] = cleanEmail
                if (existing.phoneNumber.isBlank() && cleanPhone.isNotBlank()) updates["phoneNumber"] = cleanPhone
                if (existing.fullName.isBlank() && fullName.isNotBlank()) updates["fullName"] = fullName.trim()
                if (existing.photoUrl.isBlank() && photoUrl.isNotBlank()) updates["photoUrl"] = photoUrl.trim()
                if (updates.size > 1) {
                    docRef.set(updates, SetOptions.merge()).await()
                }
                return existing
            }
        }

        val identifier = cleanEmail.ifBlank { cleanPhone }
        val safeAccountType = if (safeRole == UserRole.RENTER) "vendor" else "customer"
        val now = System.currentTimeMillis()

        val newProfile = UserProfile(
            uid = uid,
            fullName = fullName.trim().ifBlank { "RentSphere Member" },
            email = cleanEmail,
            phoneNumber = cleanPhone,
            photoUrl = photoUrl.trim(),
            accountType = safeAccountType,
            status = "ACTIVE",
            preferredLanguage = preferredLanguage,
            createdAt = now,
            updatedAt = now,
            phoneOrEmail = identifier,
            role = safeRole,
            activeRole = safeRole.name,
            borrowerEnabled = true,
            renterEnabled = safeRole == UserRole.RENTER,
            borrowerPermissions = listOf("BROWSE", "BOOK", "REVIEW"),
            renterPermissions = if (safeRole == UserRole.RENTER) listOf("LIST_ASSET", "MANAGE_BOOKINGS") else emptyList(),
            city = city.trim(),
            district = district.trim(),
            state = state.trim(),
            pinCode = pinCode.trim(),
            kycVerified = false,
            kycStatus = "NOT_SUBMITTED"
        )
        docRef.set(newProfile, SetOptions.merge()).await()
        return newProfile
    }

    /**
     * Switches or activates the active workspace role (TAKER <-> RENTER) on the same authenticated UID
     * via the authoritative Cloud Function so role capability & history persist across restarts.
     */
    suspend fun switchActiveRole(
        targetRole: UserRole,
        city: String = "",
        state: String = "",
        pinCode: String = "",
        address: String = ""
    ): Result<UserProfile> = runCatching {
        val firebaseUser = auth.currentUser
            ?: throw IllegalStateException("Please sign in to switch between Borrower and Owner modes.")
        require(targetRole == UserRole.TAKER || targetRole == UserRole.RENTER) {
            "Only Borrower and Owner workspace roles can be switched."
        }

        val payload = hashMapOf<String, Any>("targetRole" to targetRole.name)
        if (city.isNotBlank()) payload["city"] = city.trim()
        if (state.isNotBlank()) payload["state"] = state.trim()
        if (pinCode.isNotBlank()) payload["pinCode"] = pinCode.trim()
        if (address.isNotBlank()) payload["address"] = address.trim()

        val result = try {
            functions.getHttpsCallable("switchActiveRole")
                .call(payload)
                .await()
        } catch (e: Throwable) {
            throw Exception(
                RentSphereErrorHandler.formatUserMessage(
                    operationName = "Switch Role",
                    throwable = e,
                    targetUid = firebaseUser.uid,
                    functionName = "switchActiveRole"
                )
            )
        }

        val dataMap = result.data as? Map<*, *>
        val success = dataMap?.get("success") as? Boolean ?: false
        if (!success) {
            throw IllegalStateException("Backend refused role switch request.")
        }

        val snapshot = usersCollection.document(firebaseUser.uid).get().await()
        val updated = snapshot.toObject(UserProfile::class.java)?.copy(uid = firebaseUser.uid)
            ?: throw IllegalStateException("Updated user profile could not be loaded.")
        _authState.value = RentSphereAuthState.Authenticated(updated)
        updated
    }

    suspend fun reloadEmailVerification(): Result<Boolean> = runCatching {
        val user = auth.currentUser ?: throw IllegalStateException("No active session.")
        user.reload().await()
        user.isEmailVerified
    }

    fun isCurrentUserEmailVerified(): Boolean = auth.currentUser?.isEmailVerified == true

    // =========================================================================
    // 8. DEDICATED SUPER ADMIN & PLATFORM ADMIN AUTHENTICATION
    // =========================================================================

    suspend fun loginAdmin(
        email: String,
        password: String,
        totpCode: String = ""
    ): Result<AdminUserRecord> = runCatching {
        val cleanEmail = email.trim().lowercase()
        require(isValidEmail(cleanEmail)) { "Please enter a valid administrator email address." }
        require(password.isNotBlank()) { "Administrator password cannot be empty." }

        val authResult = try {
            auth.signInWithEmailAndPassword(cleanEmail, password).await()
        } catch (e: Exception) {
            throw Exception(mapAuthException(e))
        }

        val firebaseUser = authResult.user
            ?: throw SecurityException("Authentication failed: No user identity found.")

        // Enforce Email Verification for privileged Admins
        if (!firebaseUser.isEmailVerified) {
            firebaseUser.reload().await()
            if (!firebaseUser.isEmailVerified) {
                auth.signOut()
                throw SecurityException("Access Blocked: Administrator email [${firebaseUser.email}] is not verified. Please verify your email first.")
            }
        }

        // Force refresh token to obtain verified custom claims
        val tokenResult = firebaseUser.getIdToken(true).await()
        val claims = tokenResult.claims

        val isAdminClaim = claims["admin"] as? Boolean ?: false
        if (!isAdminClaim) {
            auth.signOut()
            throw SecurityException("Access Denied: Account does not possess platform administrator privileges.")
        }

        // Verify Active Status via trusted backend Cloud Function (rejects suspended admins)
        val callable = functions.getHttpsCallable("verifyAdminAccess")
        val adminRecord = try {
            val functionResult = callable.call().await()
            val dataMap = functionResult.getData() as? Map<*, *>
            val adminMap = dataMap?.get("admin") as? Map<*, *>
                ?: throw SecurityException("Invalid response from administrator verification authority.")

            AdminUserRecord(
                uid = adminMap["uid"] as? String ?: firebaseUser.uid,
                email = adminMap["email"] as? String ?: cleanEmail,
                fullName = adminMap["fullName"] as? String ?: "Platform Administrator",
                role = adminMap["role"] as? String ?: AdminSystemRole.PLATFORM_ADMIN,
                department = adminMap["department"] as? String ?: "Operations",
                permissions = (adminMap["permissions"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                status = adminMap["status"] as? String ?: "ACTIVE",
                mfaEnrolled = adminMap["mfaEnrolled"] as? Boolean ?: false,
                createdAt = (adminMap["createdAt"] as? Number)?.toLong() ?: 0L,
                updatedAt = (adminMap["updatedAt"] as? Number)?.toLong() ?: 0L,
                lastLoginAt = (adminMap["lastLoginAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            )
        } catch (e: Exception) {
            val isNotDeployed = e is com.google.firebase.functions.FirebaseFunctionsException &&
                    e.code == com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND

            if (isNotDeployed) {
                Log.w(TAG, "verifyAdminAccess Cloud Function not deployed. Checking adminUsers/${firebaseUser.uid} directly...")
                val adminDoc = adminUsersCollection.document(firebaseUser.uid).get().await()
                if (adminDoc.exists()) {
                    val status = adminDoc.getString("status") ?: "ACTIVE"
                    if (status != "ACTIVE") {
                        auth.signOut()
                        throw SecurityException("Access Revoked: Administrator account is currently $status.")
                    }
                    val role = adminDoc.getString("role") ?: AdminSystemRole.PLATFORM_ADMIN
                    val name = adminDoc.getString("fullName") ?: "Platform Administrator"
                    val dept = adminDoc.getString("department") ?: "Operations"
                    val perms = (adminDoc.get("permissions") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                    AdminUserRecord(
                        uid = firebaseUser.uid,
                        email = cleanEmail,
                        fullName = name,
                        role = role,
                        department = dept,
                        permissions = perms,
                        status = status,
                        mfaEnrolled = false,
                        createdAt = adminDoc.getLong("createdAt") ?: 0L,
                        updatedAt = adminDoc.getLong("updatedAt") ?: 0L,
                        lastLoginAt = System.currentTimeMillis()
                    )
                } else {
                    auth.signOut()
                    throw SecurityException("Administrator profile not found in directory for UID [${firebaseUser.uid}].")
                }
            } else {
                auth.signOut()
                val parsed = RentSphereErrorHandler.parseAndLog("Verify Administrator Access", e, firebaseUser.uid, "verifyAdminAccess")
                throw SecurityException(parsed.userFriendlyMessage)
            }
        }

        if (adminRecord.isSuspended) {
            auth.signOut()
            throw SecurityException("Access Revoked: This administrator account is currently suspended.")
        }

        adminRecord
    }

    suspend fun loginSuperAdmin(
        email: String,
        password: String,
        totpCode: String = ""
    ): Result<AdminUserRecord> = runCatching {
        loginAdmin(email, password, totpCode).getOrThrow()
    }

    // =========================================================================
    // 9. PASSWORD RESET & LOGOUT
    // =========================================================================

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> = runCatching {
        val cleanEmail = email.trim().lowercase()
        require(isValidEmail(cleanEmail)) { "Please enter a valid email address." }

        try {
            auth.sendPasswordResetEmail(cleanEmail).await()
            Unit
        } catch (e: Throwable) {
            throw Exception(mapAuthException(e))
        }
    }

    suspend fun sendEmailVerification(): Result<Unit> = runCatching {
        val user = auth.currentUser ?: throw IllegalStateException("No active user session to send verification email.")
        user.sendEmailVerification().await()
    }

    fun logout() {
        RentSphereFirebaseMessagingService.unregisterCurrentTokenBeforeLogout {
            auth.signOut()
            _authState.value = RentSphereAuthState.Unauthenticated
        }
    }

    fun formatPhoneNumber(phone: String): String {
        val cleaned = phone.trim().replace(" ", "").replace("-", "")
        return if (!cleaned.startsWith("+")) {
            if (cleaned.length == 10) "+91$cleaned" else "+$cleaned"
        } else {
            cleaned
        }
    }

    private fun dispatchVerificationAlert(recipient: String, title: String, body: String, eventType: String) {
        val appContext = context ?: runCatching { FirebaseApp.getInstance().applicationContext }.getOrNull()
        if (appContext != null) {
            DeviceNotificationHelper.showDeviceNotification(
                context = appContext,
                title = title,
                body = body,
                eventType = eventType
            )
        }

        // System Firestore notifications are strictly backend-created via Cloud Functions.
    }

    private fun logDiagnostic(operationName: String, path: String? = null, details: String = "") {
        Log.d(
            TAG,
            "[DIAGNOSTIC] Operation: $operationName | Path: ${path ?: "N/A"} | Details: $details"
        )
    }

    private fun logDiagnosticError(
        operationName: String,
        path: String? = null,
        throwable: Throwable
    ) {
        val exceptionClass = throwable.javaClass.name
        val errorCode = when (throwable) {
            is FirebaseFirestoreException -> throwable.code.name
            is FirebaseAuthException -> throwable.errorCode
            else -> "UNKNOWN"
        }
        val errorMessage = throwable.message ?: "No error message"
        Log.e(
            TAG,
            """
            ====================================================
            [DIAGNOSTIC FAILURE REPORT]
            Operation: $operationName
            Firestore Path: ${path ?: "N/A (Non-Firestore)"}
            Exception Class: $exceptionClass
            Error Code: $errorCode
            Error Message: $errorMessage
            ====================================================
            """.trimIndent(),
            throwable
        )
    }

    private fun mapAuthException(e: Throwable): String {
        return when (e) {
            is FirebaseAuthInvalidUserException ->
                "No account found with this email/phone. Please create an account first."
            is FirebaseAuthWeakPasswordException ->
                "Password is too weak. Please use at least 6 characters with letters & numbers."
            is FirebaseAuthInvalidCredentialsException ->
                "Incorrect password or invalid format. Please verify your credentials."
            is FirebaseAuthUserCollisionException ->
                "An account with this email or phone already exists. Please sign in instead."
            is FirebaseNetworkException ->
                "Network connection error. Please check your internet connection and try again."
            else -> e.localizedMessage ?: "Authentication failed. Please try again."
        }
    }
}
