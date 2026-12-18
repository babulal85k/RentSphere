package com.rentsphere.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rentsphere.app.data.model.*
import com.rentsphere.app.data.repository.AuthRepository
import com.rentsphere.app.data.repository.RentalRepository
import com.rentsphere.app.ui.admin.AdminOperatorConsoleScreen
import com.rentsphere.app.ui.admin.SuperAdminConsoleScreen
import com.rentsphere.app.ui.auth.AuthScreen
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.RentSphereLogo
import com.rentsphere.app.ui.roles.AccountSuspendedScreen
import com.rentsphere.app.ui.roles.RenterStudioScreen
import com.rentsphere.app.ui.taker.TakerHomeScreen
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.rentsphere.app.util.DeviceNotificationHelper
import com.rentsphere.app.util.RazorpayCheckoutManager
import com.rentsphere.app.util.RentSphereFirebaseMessagingService
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
    private val pendingNotificationRouteState = mutableStateOf<Pair<String, String>?>(null)
    private val pendingNotificationIntentState =
        mutableStateOf<com.rentsphere.app.ui.common.NotificationIntentPayload?>(null)

    private fun captureNotificationIntent(intent: Intent?) {
        val parsed = com.rentsphere.app.ui.common.NotificationNavigationRouter.parseIntentPayload(intent)
        if (parsed != null) {
            pendingNotificationIntentState.value = parsed
            pendingNotificationRouteState.value = parsed.eventType to parsed.effectiveEntityId
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureNotificationIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        captureNotificationIntent(intent)
        DeviceNotificationHelper.initNotificationChannel(applicationContext)
        // Razorpay Checkout preload is deferred until checkout launch to avoid cold-start WebView overhead

        val authRepository = AuthRepository(context = applicationContext).apply {
            cachedActivity = this@MainActivity
        }
        val rentalRepository = RentalRepository(context = applicationContext)

        setContent {
            var currentThemeMode by remember { mutableStateOf(AppThemeMode.LIGHT) }
            var currentLanguage by remember { mutableStateOf(AppLanguage.ENGLISH) }

            RentSphereTheme(themeMode = currentThemeMode, language = currentLanguage) {
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

                val authState by authRepository.authState.collectAsState()
                val currentUserState by authRepository.currentUserFlow.collectAsStateWithLifecycle(initialValue = null)
                var isAuthLoading by remember { mutableStateOf(false) }
                var authError by remember { mutableStateOf<String?>(null) }
                var showAuthForGuest by remember { mutableStateOf(false) }
                var guestAuthReason by remember { mutableStateOf<String?>(null) }

                val activeUser = (authState as? RentSphereAuthState.Authenticated)?.user ?: currentUserState
                val superAdminExists by remember(activeUser == null, showAuthForGuest) {
                    if (activeUser == null && showAuthForGuest) {
                        authRepository.observeSuperAdminExists()
                    } else {
                        flowOf(true)
                    }
                }.collectAsStateWithLifecycle(initialValue = true)
                var isEmailVerified by remember(activeUser?.uid) {
                    mutableStateOf(authRepository.isCurrentUserEmailVerified())
                }

                LaunchedEffect(activeUser?.uid) {
                    if (activeUser != null) {
                        showAuthForGuest = false
                        guestAuthReason = null
                        isEmailVerified = authRepository.isCurrentUserEmailVerified()
                        if (activeUser.uid.isNotBlank()) {
                            RentSphereFirebaseMessagingService.syncCurrentTokenWithBackend()
                        }
                    }
                }

                val effectiveRole = activeUser?.effectiveRole
                val activeUid = activeUser?.uid.orEmpty()
                val isBorrowerMode = activeUser != null && effectiveRole == UserRole.TAKER
                val isOwnerMode = activeUser != null && effectiveRole == UserRole.RENTER
                val isAdminMode = activeUser?.isAdminOrSuper == true

                var bookingsRefreshNonce by remember(activeUid, effectiveRole) { mutableIntStateOf(0) }
                val bookingsStreamState by remember(activeUid, effectiveRole, bookingsRefreshNonce) {
                    if (activeUser != null) {
                        rentalRepository.observeBookingsStateForUser(activeUser)
                    } else {
                        flowOf(BookingsStreamState(bookings = emptyList(), isLoading = false))
                    }
                }.collectAsStateWithLifecycle(
                    initialValue = BookingsStreamState(bookings = emptyList(), isLoading = activeUser != null)
                )
                val bookings = bookingsStreamState.bookings

                val ownerItems by remember(activeUid, isOwnerMode) {
                    if (isOwnerMode && activeUid.isNotBlank()) {
                        rentalRepository.observeItemsForOwner(activeUid)
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val allAdminItems by remember(isAdminMode) {
                    if (isAdminMode) {
                        rentalRepository.observeAllItemsForAdmin()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val allUsers by remember(isAdminMode) {
                    if (isAdminMode) {
                        rentalRepository.observeAllUsers()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                // Derived in-memory from allUsers (eliminates duplicate full-collection users snapshot listener)
                val pendingKycUsers = remember(allUsers) {
                    allUsers.filter {
                        !it.isSuperAdmin && it.role != UserRole.SUPER_ADMIN && it.adminLevel != "MASTER_ROOT" &&
                            !it.isActuallyVerified && (it.kycStatus == "PENDING" || it.kycStatus == "RE_KYC_REQUIRED" || it.kycDocumentNumber.isNotBlank())
                    }
                }

                val adminLogs by remember(activeUser?.role) {
                    if (activeUser?.role == UserRole.SUPER_ADMIN) {
                        rentalRepository.observeAdminActivityLogs()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                // UID-scoped real-time notification stream (lifecycle-aware; pauses in background)
                val notifications by remember(activeUid) {
                    if (activeUid.isNotBlank()) {
                        rentalRepository.observeNotificationsForUid(activeUid)
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val adminUserRecords by remember(isAdminMode) {
                    if (isAdminMode) {
                        rentalRepository.observeAdminUsers()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                var dashboardStats by remember { mutableStateOf(AdminDashboardStats()) }
                val refreshAdminDashboard: () -> Unit = {
                    scope.launch {
                        rentalRepository.getAdminDashboardStats()
                            .onSuccess { dashboardStats = it }
                            .onFailure {
                                val vendorsCount = allUsers.count { it.role == UserRole.RENTER }
                                val customersCount = allUsers.count { it.role == UserRole.TAKER }
                                val activeB = bookings.count { it.status == BookingStatus.ACTIVE_IN_USE || it.status == BookingStatus.APPROVED_AWAITING_PICKUP }
                                val pendingK = allUsers.count { it.role == UserRole.RENTER && it.kycStatus == "PENDING" }
                                val disputes = bookings.count { it.status == BookingStatus.DISPUTED }
                                dashboardStats = AdminDashboardStats(
                                    totalVendors = vendorsCount,
                                    totalCustomers = customersCount,
                                    activeBookings = activeB,
                                    pendingVendorApprovals = pendingK,
                                    openDisputes = disputes
                                )
                            }
                    }
                }

                LaunchedEffect(activeUser?.role) {
                    if (activeUser?.isAdminOrSuper == true) {
                        refreshAdminDashboard()
                    }
                }

                val allReviews by remember {
                    rentalRepository.observeAllReviews(limitCount = 60L)
                }.collectAsStateWithLifecycle(initialValue = emptyList())
                val reviewsByItemId = remember(allReviews) {
                    allReviews.groupBy { it.itemId }
                }

                val cartItems by remember(activeUid, isBorrowerMode) {
                    if (isBorrowerMode && activeUid.isNotBlank()) rentalRepository.observeCartItems(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val userPayments by remember(activeUid, isBorrowerMode) {
                    if (isBorrowerMode && activeUid.isNotBlank()) rentalRepository.observePaymentsForUser(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val userRefunds by remember(activeUid, isBorrowerMode) {
                    if (isBorrowerMode && activeUid.isNotBlank()) rentalRepository.observeRefundsForUser(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val userCheckouts by remember(activeUid, isBorrowerMode) {
                    if (isBorrowerMode && activeUid.isNotBlank()) rentalRepository.observeCheckoutsForUser(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val ownerSettlements by remember(activeUid, isOwnerMode) {
                    if (isOwnerMode && activeUid.isNotBlank()) rentalRepository.observeSettlementsForOwner(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val inventoryAuditLogs by remember(activeUid, isOwnerMode) {
                    if (isOwnerMode && activeUid.isNotBlank()) rentalRepository.observeInventoryAuditLogsForOwner(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val ownerDisputes by remember(activeUid, isOwnerMode) {
                    if (isOwnerMode && activeUid.isNotBlank()) rentalRepository.observeDisputesForOwner(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val ownerDamageClaims by remember(activeUid, isOwnerMode) {
                    if (isOwnerMode && activeUid.isNotBlank()) rentalRepository.observeDamageClaimsForOwner(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val borrowerDisputes by remember(activeUid, isBorrowerMode) {
                    if (isBorrowerMode && activeUid.isNotBlank()) rentalRepository.observeDisputesForBorrower(activeUid) else flowOf(emptyList())
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val adminDisputes by remember(isAdminMode) {
                    if (isAdminMode) {
                        rentalRepository.observeAllDisputesForAdmin()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val adminSupportTickets by remember(isAdminMode) {
                    if (isAdminMode) {
                        rentalRepository.observeSupportTicketsForAdmin()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                // Permission Request on Android 13+ (API 33+)
                var hasOsNotificationPermission by remember {
                    mutableStateOf(DeviceNotificationHelper.hasNotificationPermission(this@MainActivity))
                }
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { isGranted ->
                    hasOsNotificationPermission = isGranted || DeviceNotificationHelper.hasNotificationPermission(this@MainActivity)
                    if (isGranted) {
                        scope.launch {
                            snackbarHostState.showSnackbar("Device notifications enabled")
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        if (!DeviceNotificationHelper.hasNotificationPermission(this@MainActivity)) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                // Real-time device notification for newly received rental alerts (scoped per UID, deduplicated by alert.id)
                var lastNotifiedTimestamp by remember(activeUser?.uid) { mutableStateOf(System.currentTimeMillis()) }
                var isInitialNotificationsLoad by remember(activeUser?.uid) { mutableStateOf(true) }

                LaunchedEffect(activeUser?.uid, notifications) {
                    if (isInitialNotificationsLoad) {
                        lastNotifiedTimestamp = notifications.maxOfOrNull { it.timestamp } ?: System.currentTimeMillis()
                        isInitialNotificationsLoad = false
                    } else {
                        val newAlerts = notifications.filter { it.timestamp > lastNotifiedTimestamp }
                        if (newAlerts.isNotEmpty()) {
                            newAlerts.forEach { alert ->
                                DeviceNotificationHelper.showDeviceNotification(
                                    context = this@MainActivity,
                                    title = alert.subject,
                                    body = alert.body,
                                    eventType = alert.eventType,
                                    bookingId = alert.bookingId,
                                    relatedEntityType = alert.relatedEntityType,
                                    relatedEntityId = alert.effectiveEntityId,
                                    actionType = alert.actionType,
                                    targetRole = alert.targetRole,
                                    notificationKey = alert.id
                                )
                            }
                            lastNotifiedTimestamp = newAlerts.maxOf { it.timestamp }
                        }
                    }
                }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                    when {
                        authState is RentSphereAuthState.Loading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                com.rentsphere.app.ui.common.RentSphereCard(
                                    modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        RentSphereLogo(iconSize = 72.dp, showText = true, showTagline = true)
                                        androidx.compose.material3.LinearProgressIndicator(
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.fillMaxWidth(0.65f)
                                        )
                                        androidx.compose.material3.Text(
                                            "Securing your RentSphere session...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        authState is RentSphereAuthState.ProfileIncomplete -> {
                            LaunchedEffect(authState) {
                                val inc = authState as RentSphereAuthState.ProfileIncomplete
                                authRepository.getOrCreateUserProfile(
                                    uid = inc.uid,
                                    email = inc.email ?: "",
                                    phone = inc.phoneNumber ?: "",
                                    role = UserRole.TAKER
                                )
                            }
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        authState is RentSphereAuthState.AccountSuspended -> {
                            val suspended = authState as RentSphereAuthState.AccountSuspended
                            AccountSuspendedScreen(
                                user = suspended.user,
                                onLogout = { authRepository.logout() },
                                onSubmitTicket = { cat, sub, msg ->
                                    scope.launch {
                                        rentalRepository.submitSupportTicket(suspended.user, cat, sub, msg)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Support appeal submitted.")
                                            }
                                    }
                                }
                            )
                        }
                        activeUser == null && !showAuthForGuest -> {
                            val guestUser = remember { UserProfile.guest() }
                            TakerHomeScreen(
                                user = guestUser,
                                allItems = emptyList(),
                                userBookings = emptyList(),
                                notifications = emptyList(),
                                reviewsForItem = { itemId -> reviewsByItemId[itemId].orEmpty() },
                                onBookItem = { _, _, _, _, _ ->
                                    guestAuthReason = "Sign in or register to create a rental booking."
                                    showAuthForGuest = true
                                },
                                onBookItemAdv = { _, _, _, _, _, _, _, _, _, _ ->
                                    guestAuthReason = "Sign in or register to complete booking checkout."
                                    showAuthForGuest = true
                                },
                                onSubmitReview = { _, _, _ ->
                                    guestAuthReason = "Sign in to submit verified rental reviews."
                                    showAuthForGuest = true
                                },
                                onSubmitTicket = { _, _, _ ->
                                    guestAuthReason = "Sign in to open a support ticket."
                                    showAuthForGuest = true
                                },
                                onRequireAuth = { reason ->
                                    guestAuthReason = reason
                                    showAuthForGuest = true
                                },
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onCalculatePrice = { itemId, mode, startAt, endAt, periods, deliveryFeePaise, qty ->
                                    rentalRepository.calculateBookingPriceBackend(itemId, mode, startAt, endAt, periods, deliveryFeePaise, qty)
                                },
                                onLoadItemsPage = { cursor, useFallback ->
                                    rentalRepository.fetchApprovedItemsPage(
                                        pageSize = 16,
                                        lastDocument = cursor,
                                        useFallbackCursor = useFallback
                                    )
                                },
                                onLogout = {
                                    guestAuthReason = null
                                    showAuthForGuest = true
                                }
                            )
                        }
                        activeUser == null -> {
                            AuthScreen(
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                isLoading = isAuthLoading,
                                errorMessage = authError,
                                superAdminExists = superAdminExists,
                                onBrowseAsGuest = {
                                    guestAuthReason = null
                                    authError = null
                                    showAuthForGuest = false
                                },
                                guestPromptMessage = guestAuthReason,
                                onLogin = { identifier, password ->
                                    scope.launch {
                                        isAuthLoading = true
                                        authError = null
                                        authRepository.login(identifier, password)
                                            .onFailure { authError = it.localizedMessage ?: "Sign-in failed" }
                                        isAuthLoading = false
                                    }
                                },
                                onSignUp = { name, email, password, role, city, state, phone ->
                                    scope.launch {
                                        isAuthLoading = true
                                        authError = null
                                        authRepository.signUp(
                                            fullName = name.ifBlank { "RentSphere Member" },
                                            email = email,
                                            password = password,
                                            role = role,
                                            city = city,
                                            state = state,
                                            phoneNumber = phone
                                        ).onFailure { authError = it.localizedMessage ?: "Registration failed" }
                                        isAuthLoading = false
                                    }
                                },
                                onSendEmailOtp = { email ->
                                    authRepository.sendEmailVerificationOtp(email)
                                },
                                onVerifyEmailOtp = { email, otp ->
                                    authRepository.verifyEmailOtp(email, otp)
                                },
                                onSendPhoneOtp = { phone ->
                                    authRepository.sendPhoneVerificationOtp(phone, this@MainActivity)
                                },
                                onPhoneLogin = { phone, otp, name, role, city, state ->
                                    scope.launch {
                                        isAuthLoading = true
                                        authError = null
                                        authRepository.signInWithPhone(phone, otp, name, role, city, state)
                                            .onFailure { authError = it.localizedMessage ?: "Phone sign-in failed" }
                                        isAuthLoading = false
                                    }
                                },
                                onGoogleIdTokenLogin = { idToken, name, role, city, state ->
                                    scope.launch {
                                        isAuthLoading = true
                                        authError = null
                                        authRepository.signInWithGoogleIdToken(idToken, name, role, city, state)
                                            .onFailure { authError = it.localizedMessage ?: "Google sign-in failed" }
                                        isAuthLoading = false
                                    }
                                },
                                onSuperAdminRegister = { _, _, _, _ ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Self-registration is permanently disabled. Run the backend bootstrap script.")
                                    }
                                },
                                onSuperAdminLogin = { email, password, pin ->
                                    scope.launch {
                                        isAuthLoading = true
                                        authError = null
                                        authRepository.loginAdmin(email, password, pin)
                                            .onSuccess { admin ->
                                                snackbarHostState.showSnackbar("Welcome ${admin.fullName}! Privileged access granted.")
                                            }
                                            .onFailure {
                                                authError = it.localizedMessage ?: "Administrator authentication failed"
                                            }
                                        isAuthLoading = false
                                    }
                                },
                                onForgotPassword = { resetEmail ->
                                    scope.launch {
                                        authRepository.sendPasswordResetEmail(resetEmail)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Password recovery link sent to $resetEmail")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to send reset link")
                                            }
                                    }
                                }
                            )
                        }
                        activeUser.isAccountSuspended && !activeUser.isSuperAdmin -> {
                            AccountSuspendedScreen(
                                user = activeUser,
                                onLogout = { authRepository.logout() },
                                onSubmitTicket = { cat, sub, msg ->
                                    scope.launch {
                                        rentalRepository.submitSupportTicket(activeUser, cat, sub, msg)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Support appeal submitted.")
                                            }
                                    }
                                }
                            )
                        }
                        else -> {
                            val handleUpdateProfile: (String, String, String, String, String, String, String, String) -> Unit = { name, phone, email, city, state, address, bio, photoUrl ->
                                scope.launch {
                                    rentalRepository.updateUserProfile(
                                        uid = activeUser.uid,
                                        fullName = name,
                                        phoneNumber = phone,
                                        email = email,
                                        city = city,
                                        state = state,
                                        address = address,
                                        bio = bio,
                                        photoUrl = photoUrl
                                    ).onSuccess {
                                        snackbarHostState.showSnackbar("Profile details updated successfully!")
                                    }.onFailure {
                                        snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update profile")
                                    }
                                }
                            }

                            val handleUpdateProfileWithPin: (String, String, String, String, String, String, String, String, String, String) -> Unit = { name, phone, email, city, state, pinCode, district, address, bio, photoUrl ->
                                scope.launch {
                                    rentalRepository.updateUserProfile(
                                        uid = activeUser.uid,
                                        fullName = name,
                                        phoneNumber = phone,
                                        email = email,
                                        city = city,
                                        state = state,
                                        address = address,
                                        bio = bio,
                                        photoUrl = photoUrl,
                                        pinCode = pinCode,
                                        district = district
                                    ).onSuccess {
                                        snackbarHostState.showSnackbar("Profile details updated successfully!")
                                    }.onFailure {
                                        snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update profile")
                                    }
                                }
                            }

                            var isSwitchingRole by remember { mutableStateOf(false) }
                            val handleSwitchRole: (UserRole) -> Unit = { targetRole ->
                                if (!isSwitchingRole) {
                                    scope.launch {
                                        isSwitchingRole = true
                                        authRepository.switchActiveRole(targetRole)
                                            .onSuccess {
                                                val label = if (targetRole == UserRole.RENTER) "Owner Studio" else "Borrower Mode"
                                                snackbarHostState.showSnackbar("Switched workspace to $label")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Could not switch workspace role")
                                            }
                                        isSwitchingRole = false
                                    }
                                }
                            }
                            val handleActivateRoleWithDetails: (UserRole, String, String, String, String) -> Unit = { targetRole, city, state, pinCode, address ->
                                if (!isSwitchingRole) {
                                    scope.launch {
                                        isSwitchingRole = true
                                        authRepository.switchActiveRole(
                                            targetRole = targetRole,
                                            city = city,
                                            state = state,
                                            pinCode = pinCode,
                                            address = address
                                        ).onSuccess {
                                            val label = if (targetRole == UserRole.RENTER) "Owner Profile & Studio" else "Borrower Profile"
                                            snackbarHostState.showSnackbar("$label activated on your account!")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Could not activate workspace role")
                                        }
                                        isSwitchingRole = false
                                    }
                                }
                            }

                            val handleSaveNotificationPrefs: (Map<String, Boolean>) -> Unit = { prefs ->
                                scope.launch {
                                    rentalRepository.updateNotificationPreferences(activeUser, prefs)
                                        .onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to save notification settings")
                                        }
                                }
                            }

                            val handleSendEmailVerification: () -> Unit = {
                                scope.launch {
                                    authRepository.sendEmailVerification()
                                        .onSuccess {
                                            snackbarHostState.showSnackbar("Verification link sent to ${activeUser.effectiveEmail}")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to send verification email")
                                        }
                                }
                            }

                            val handleCheckEmailVerified: () -> Unit = {
                                scope.launch {
                                    authRepository.reloadEmailVerification()
                                        .onSuccess { verified ->
                                            isEmailVerified = verified
                                            snackbarHostState.showSnackbar(
                                                if (verified) "Email address verified!" else "Email not verified yet. Check your inbox."
                                            )
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Could not check verification status")
                                        }
                                }
                            }

                            val handleDeleteAccount: () -> Unit = {
                                scope.launch {
                                    rentalRepository.deleteOwnAccount(activeUser)
                                        .onSuccess {
                                            snackbarHostState.showSnackbar("Account closed and Auth credentials removed. Compliance records are lawfully retained.")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to process account deletion")
                                        }
                                }
                            }

                            // ================================================================
                            // CENTRALIZED ROLE-AWARE STRUCTURED NOTIFICATION DEEP NAVIGATION
                            // ================================================================
                            var pendingNotificationCommand by remember(activeUser.uid) {
                                mutableStateOf<com.rentsphere.app.ui.common.PendingNotificationCommand?>(null)
                            }
                            val notificationEntityLoader = remember(rentalRepository) {
                                object : com.rentsphere.app.ui.common.NotificationEntityLoader {
                                    override suspend fun fetchBooking(bookingId: String) =
                                        rentalRepository.fetchBookingById(bookingId)
                                    override suspend fun fetchListing(itemId: String) =
                                        rentalRepository.fetchItemById(itemId)
                                    override suspend fun fetchSupportTicket(ticketId: String) =
                                        rentalRepository.fetchSupportTicketById(ticketId)
                                    override suspend fun fetchUserProfile(uid: String) =
                                        rentalRepository.fetchUserProfileById(uid)
                                }
                            }

                            val handleOpenSafeFallback: (com.rentsphere.app.ui.common.SafeFallbackDestination) -> Unit = { fallback ->
                                when (fallback) {
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.BORROWER_BOOKINGS -> {
                                        if (activeUser.effectiveRole != UserRole.TAKER &&
                                            com.rentsphere.app.ui.common.NotificationNavigationRouter.canAccessBorrowerWorkspace(activeUser)
                                        ) {
                                            handleSwitchRole(UserRole.TAKER)
                                        }
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            destination = com.rentsphere.app.ui.common.NotificationNavDestination.OpenBorrowerBooking(bookingId = "")
                                        )
                                    }
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.OWNER_BOOKINGS -> {
                                        if (activeUser.effectiveRole != UserRole.RENTER &&
                                            com.rentsphere.app.ui.common.NotificationNavigationRouter.canAccessOwnerWorkspace(activeUser)
                                        ) {
                                            handleSwitchRole(UserRole.RENTER)
                                        }
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            destination = com.rentsphere.app.ui.common.NotificationNavDestination.OpenOwnerBooking(bookingId = "")
                                        )
                                    }
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.OWNER_LISTINGS -> {
                                        if (activeUser.effectiveRole != UserRole.RENTER &&
                                            com.rentsphere.app.ui.common.NotificationNavigationRouter.canAccessOwnerWorkspace(activeUser)
                                        ) {
                                            handleSwitchRole(UserRole.RENTER)
                                        }
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            destination = com.rentsphere.app.ui.common.NotificationNavDestination.OpenOwnerListing(itemId = "")
                                        )
                                    }
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.CUSTOMER_KYC -> {
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            destination = com.rentsphere.app.ui.common.NotificationNavDestination.OpenCustomerKyc(activeUser.uid)
                                        )
                                    }
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.SUPPORT_CENTER -> {
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            destination = com.rentsphere.app.ui.common.NotificationNavDestination.OpenSupportTicket(
                                                ticketId = "",
                                                isAdminView = com.rentsphere.app.ui.common.NotificationNavigationRouter.isAuthorizedAdmin(activeUser)
                                            )
                                        )
                                    }
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.ADMIN_DASHBOARD,
                                    com.rentsphere.app.ui.common.SafeFallbackDestination.NONE -> Unit
                                }
                            }

                            val handleOpenNotification: suspend (EmailNotification) -> com.rentsphere.app.ui.common.NotificationNavDestination.Unavailable? = { notification ->
                                val resolved = com.rentsphere.app.ui.common.NotificationNavigationRouter.authorizeAndResolve(
                                    notification = notification,
                                    currentUser = activeUser,
                                    loader = notificationEntityLoader
                                )
                                when (resolved) {
                                    is com.rentsphere.app.ui.common.NotificationNavDestination.Unavailable -> resolved
                                    is com.rentsphere.app.ui.common.NotificationNavDestination.OpenOwnerBooking,
                                    is com.rentsphere.app.ui.common.NotificationNavDestination.OpenOwnerListing -> {
                                        if (activeUser.effectiveRole != UserRole.RENTER &&
                                            com.rentsphere.app.ui.common.NotificationNavigationRouter.canAccessOwnerWorkspace(activeUser)
                                        ) {
                                            handleSwitchRole(UserRole.RENTER)
                                        }
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            notificationId = notification.id,
                                            destination = resolved
                                        )
                                        null
                                    }
                                    is com.rentsphere.app.ui.common.NotificationNavDestination.OpenBorrowerBooking -> {
                                        if (activeUser.effectiveRole != UserRole.TAKER &&
                                            com.rentsphere.app.ui.common.NotificationNavigationRouter.canAccessBorrowerWorkspace(activeUser)
                                        ) {
                                            handleSwitchRole(UserRole.TAKER)
                                        }
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            notificationId = notification.id,
                                            destination = resolved
                                        )
                                        null
                                    }
                                    else -> {
                                        pendingNotificationCommand = com.rentsphere.app.ui.common.PendingNotificationCommand(
                                            notificationId = notification.id,
                                            destination = resolved
                                        )
                                        null
                                    }
                                }
                            }

                            // Handle foreground & background FCM / OS notification taps via the same authorized router
                            LaunchedEffect(activeUser.uid, pendingNotificationIntentState.value) {
                                val payload = pendingNotificationIntentState.value ?: return@LaunchedEffect
                                pendingNotificationIntentState.value = null
                                pendingNotificationRouteState.value = null
                                if (payload.notificationId.isNotBlank()) {
                                    scope.launch {
                                        rentalRepository.markNotificationAsRead(payload.notificationId)
                                    }
                                }
                                val matchedInMemory = notifications.find { it.id == payload.notificationId }
                                val targetNotif = matchedInMemory ?: payload.toStubNotification(activeUser.uid)
                                val unavailable = handleOpenNotification(targetNotif)
                                if (unavailable != null) {
                                    val result = snackbarHostState.showSnackbar(
                                        message = unavailable.message,
                                        actionLabel = unavailable.safeFallback.actionLabel.ifBlank { null }
                                    )
                                    if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                        handleOpenSafeFallback(unavailable.safeFallback)
                                    }
                                }
                            }

                            val handleMarkNotifRead: (String) -> Unit = { notificationId ->
                                scope.launch {
                                    rentalRepository.markNotificationAsRead(notificationId)
                                }
                            }
                            val handleMarkAllNotifsRead: () -> Unit = {
                                scope.launch {
                                    rentalRepository.markAllNotificationsAsRead()
                                        .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to mark notifications read") }
                                }
                            }
                            val requestOsNotifPermission: (() -> Unit)? =
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                } else null

                        when (activeUser.effectiveRole) {
                            UserRole.TAKER -> TakerHomeScreen(
                                user = activeUser,
                                allItems = emptyList(),
                                userBookings = bookings,
                                notifications = notifications,
                                reviewsForItem = { itemId -> reviewsByItemId[itemId].orEmpty() },
                                onBookItem = { item, geoScope, days, delayStart, partner ->
                                    scope.launch {
                                        rentalRepository.createBooking(
                                            taker = activeUser,
                                            item = item,
                                            scope = geoScope,
                                            durationDays = days,
                                            delayStartDays = delayStart,
                                            deliveryPartner = partner
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar(
                                                "Booking request submitted! Awaiting owner approval."
                                            )
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(
                                                it.localizedMessage ?: "Could not create booking"
                                            )
                                        }
                                    }
                                },
                                onBookItemAdv = { item, geoScope, periods, delayStart, partner, mode, startMs, endMs, returnMethod, paymentMethod ->
                                    scope.launch {
                                        rentalRepository.createBooking(
                                            taker = activeUser,
                                            item = item,
                                            scope = geoScope,
                                            durationDays = periods,
                                            delayStartDays = delayStart,
                                            deliveryPartner = partner,
                                            durationMode = mode,
                                            numberOfPeriods = periods,
                                            requestedStartTimestamp = startMs,
                                            requestedEndTimestamp = endMs,
                                            returnMethod = returnMethod,
                                            paymentMethod = paymentMethod
                                        ).onSuccess { created ->
                                            val message = if (created.isCashOnDelivery) {
                                                "Booking reserved (Cash on Delivery)! Status: ${created.status.displayTitle}"
                                            } else {
                                                "Booking reserved! Status: ${created.status.displayTitle}"
                                            }
                                            snackbarHostState.showSnackbar(message)
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(
                                                it.localizedMessage ?: "Could not create booking"
                                            )
                                        }
                                    }
                                },
                                onExtendRental = { booking, extraDays, extraRate ->
                                    scope.launch {
                                        rentalRepository.extendRentalDuration(booking, extraDays, extraRate)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Rental extended by $extraDays days!")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Extension failed")
                                            }
                                    }
                                },
                                onRequestEarlyReturn = { booking, notes, proofUrl ->
                                    scope.launch {
                                        rentalRepository.requestEarlyReturn(booking, notes, proofUrl)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Return request submitted to owner! Check Booking Timeline for next steps.")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to initiate return request")
                                            }
                                    }
                                },
                                onRequestRecentPhoto = { booking ->
                                    scope.launch {
                                        rentalRepository.requestRecentItemPhoto(booking)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Condition photo requested from owner!")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Request failed")
                                            }
                                    }
                                },
                                onSubmitReview = { itemId, rating, comment ->
                                    scope.launch {
                                        rentalRepository.submitReview(itemId, activeUser, rating, comment)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Thank you! Verified review published.")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Review submission failed")
                                            }
                                    }
                                },
                                onSubmitTicket = { cat, sub, msg ->
                                    scope.launch {
                                        rentalRepository.submitSupportTicket(activeUser, cat, sub, msg)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Support ticket submitted.")
                                            }
                                    }
                                },
                                onSubmitKyc = { docType, docNumber, docUrl ->
                                    scope.launch {
                                        rentalRepository.submitUserKyc(
                                            uid = activeUser.uid,
                                            userEmail = activeUser.phoneOrEmail,
                                            userName = activeUser.fullName,
                                            documentType = docType,
                                            documentNumber = docNumber,
                                            documentImageUrl = docUrl
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("KYC submitted! Under review by Admin.")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to submit KYC")
                                        }
                                    }
                                },
                                onSubmitKycResult = { docType, docNumber, storagePath, mimeType, sizeBytes ->
                                    rentalRepository.submitUserKyc(
                                        uid = activeUser.uid,
                                        userEmail = activeUser.phoneOrEmail,
                                        userName = activeUser.fullName,
                                        documentType = docType,
                                        documentNumber = docNumber,
                                        documentImageUrl = storagePath,
                                        mimeType = mimeType,
                                        fileSizeBytes = sizeBytes
                                    ).onSuccess {
                                        snackbarHostState.showSnackbar("KYC submitted securely! Pending verification.")
                                    }
                                },
                                onUpdateLocation = { city, state, lat, lng ->
                                    scope.launch {
                                        rentalRepository.updateUserLocation(activeUser.uid, city, state, lat, lng)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Location updated to $city, $state")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update location")
                                            }
                                    }
                                },
                                onUploadImage = { uri: Uri, folder: String -> rentalRepository.uploadImage(uri, folder) },
                                onUploadKycDocument = { uri: Uri, docType: String, onProgress: (Float) -> Unit ->
                                    rentalRepository.uploadKycDocument(uri, docType, onProgress)
                                },
                                onDeleteNotification = { notificationId ->
                                    scope.launch {
                                        rentalRepository.deleteNotification(notificationId)
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to dismiss notification") }
                                    }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.uid)
                                            .onSuccess {
                                                DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                                snackbarHostState.showSnackbar("All notifications cleared")
                                            }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to clear notifications") }
                                    }
                                },
                                onMarkNotificationAsRead = { notificationId ->
                                    scope.launch {
                                        rentalRepository.markNotificationAsRead(notificationId)
                                    }
                                },
                                onMarkAllNotificationsAsRead = {
                                    scope.launch {
                                        rentalRepository.markAllNotificationsAsRead()
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to mark notifications read") }
                                    }
                                },
                                hasOsNotificationPermission = hasOsNotificationPermission,
                                onRequestNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                } else null,
                                onLoadOlderNotifications = { beforeTs ->
                                    rentalRepository.fetchOlderNotifications(activeUser.uid, beforeTs)
                                },
                                pendingNotificationRoute = pendingNotificationRouteState.value,
                                onConsumeNotificationRoute = { pendingNotificationRouteState.value = null },
                                pendingNotificationCommand = pendingNotificationCommand,
                                onConsumeNotificationCommand = { pendingNotificationCommand = null },
                                onOpenNotification = handleOpenNotification,
                                onOpenSafeFallback = handleOpenSafeFallback,
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onUpdateProfile = handleUpdateProfile,
                                onUpdateProfileWithPin = handleUpdateProfileWithPin,
                                onSwitchRole = handleSwitchRole,
                                onActivateRoleWithDetails = handleActivateRoleWithDetails,
                                isSwitchingRole = isSwitchingRole,
                                isEmailVerified = isEmailVerified,
                                onSendEmailVerification = handleSendEmailVerification,
                                onCheckEmailVerified = handleCheckEmailVerified,
                                onSaveNotificationPreferences = handleSaveNotificationPrefs,
                                onDeleteAccount = handleDeleteAccount,
                                cartItems = cartItems,
                                payments = userPayments,
                                refunds = userRefunds,
                                checkouts = userCheckouts,
                                onCalculatePrice = { itemId, mode, startAt, endAt, periods, deliveryFeePaise, qty ->
                                    rentalRepository.calculateBookingPriceBackend(itemId, mode, startAt, endAt, periods, deliveryFeePaise, qty)
                                },
                                onAddToCart = { item, qty, mode, periods, startMs, endMs, delivMethod, retMethod, scopeGeo, partner, pin, addr, instr ->
                                    scope.launch {
                                        rentalRepository.addToCart(
                                            user = activeUser,
                                            item = item,
                                            quantity = qty,
                                            durationMode = mode,
                                            numberOfPeriods = periods,
                                            requestedStartAt = startMs,
                                            requestedEndAt = endMs,
                                            deliveryMethod = delivMethod,
                                            returnMethod = retMethod,
                                            scope = scopeGeo,
                                            deliveryPartner = partner,
                                            destinationPinCode = pin,
                                            deliveryAddress = addr,
                                            instructions = instr
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Added \"${item.title}\" to cart")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to add to cart")
                                        }
                                    }
                                },
                                onAddToCartResult = { item, qty, mode, periods, startMs, endMs, delivMethod, retMethod, scopeGeo, partner, pin, addr, instr ->
                                    rentalRepository.addToCart(
                                        user = activeUser,
                                        item = item,
                                        quantity = qty,
                                        durationMode = mode,
                                        numberOfPeriods = periods,
                                        requestedStartAt = startMs,
                                        requestedEndAt = endMs,
                                        deliveryMethod = delivMethod,
                                        returnMethod = retMethod,
                                        scope = scopeGeo,
                                        deliveryPartner = partner,
                                        destinationPinCode = pin,
                                        deliveryAddress = addr,
                                        instructions = instr
                                    ).onSuccess {
                                        snackbarHostState.showSnackbar("Added \"${item.title}\" to shopping bag")
                                    }
                                },
                                onUpdateCartQuantity = { cartItem, newQty ->
                                    scope.launch {
                                        rentalRepository.updateCartItem(cartItem, quantity = newQty)
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Could not update quantity") }
                                    }
                                },
                                onRemoveCartItem = { cartItemId ->
                                    scope.launch {
                                        rentalRepository.removeFromCart(cartItemId)
                                            .onSuccess { snackbarHostState.showSnackbar("Removed from cart") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to remove item") }
                                    }
                                },
                                onValidateCart = { pin -> rentalRepository.validateCartBackend(pin) },
                                onCreateCheckout = { payMethod, pin, addr, idempKey ->
                                    rentalRepository.createCheckoutBackend(payMethod, pin, addr, idempKey)
                                },
                                onCreateCheckoutPaymentOrder = { chkId, payMethod, channel ->
                                    rentalRepository.createCheckoutPaymentOrderBackend(chkId, payMethod, channel)
                                },
                                onCreatePaymentOrder = { bookingId, payMethod, channel ->
                                    rentalRepository.createPaymentOrderBackend(bookingId, payMethod, channel)
                                },
                                onVerifyPayment = { payId, ordId, gwPayId, sig ->
                                    rentalRepository.verifyPaymentBackend(payId, ordId, gwPayId, sig)
                                },
                                onExpireCheckout = { chkId, reason ->
                                    rentalRepository.expireCheckoutBackend(chkId, reason)
                                },
                                onReconcilePayment = { payId -> rentalRepository.reconcilePaymentBackend(payId) },
                                onReconcileRefund = { refId -> rentalRepository.reconcileRefundBackend(refId) },
                                onLoadBookingTimeline = { bId -> rentalRepository.getBookingTimelineRecords(bId) },
                                onCancelBooking = { bId, reason -> rentalRepository.cancelBooking(bId, reason) },
                                onReportListing = { item, reason ->
                                    scope.launch {
                                        rentalRepository.submitSupportTicket(
                                            author = activeUser,
                                            category = "Listing Report",
                                            subject = "Report Listing: ${item.title} (${item.id})",
                                            message = "Reported item ${item.id} owned by ${item.ownerId}: $reason"
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Listing report submitted to moderation team.")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to submit report")
                                        }
                                    }
                                },
                                observeDepositForBooking = { bId -> rentalRepository.observeDepositForBooking(bId) },
                                observeReturnRequestsForBooking = { bId -> rentalRepository.observeReturnRequestsForBooking(bId) },
                                observeInspectionForBooking = { bId -> rentalRepository.observeInspectionForBooking(bId) },
                                onGenerateHandoverChallenge = { bId -> rentalRepository.generateHandoverChallenge(bId) },
                                onGenerateReturnChallenge = { rId -> rentalRepository.generateReturnChallenge(rId) },
                                userDisputes = borrowerDisputes,
                                onRespondToInspection = { inspId, dec, notes ->
                                    rentalRepository.respondToReturnInspectionBackend(inspId, dec, notes)
                                },
                                onCreateDispute = { bId, cat, reason, desc, amt, imgs ->
                                    val res = rentalRepository.createDisputeBackend(bId, cat, reason, desc, amt, imgs)
                                    res.onSuccess { snackbarHostState.showSnackbar("Dispute opened. Security deposit is frozen pending review.") }
                                    res
                                },
                                onSubmitDisputeEvidence = { dId, notes, imgs ->
                                    rentalRepository.submitDisputeEvidenceBackend(dId, notes, imgs)
                                },
                                onRespondToDispute = { dId, resp, imgs ->
                                    rentalRepository.respondToDisputeBackend(dId, resp, imgs)
                                },
                                onLoadItemsPage = { cursor, useFallback ->
                                    rentalRepository.fetchApprovedItemsPage(
                                        pageSize = 16,
                                        lastDocument = cursor,
                                        useFallbackCursor = useFallback
                                    )
                                },
                                bookingsLoading = bookingsStreamState.isLoading,
                                bookingsError = bookingsStreamState.errorMessage,
                                onRetryLoadBookings = { bookingsRefreshNonce += 1 },
                                onBookItemAdvResult = { item, geoScope, periods, delayStart, partner, mode, startMs, endMs, returnMethod, paymentMethod, idempKey ->
                                    rentalRepository.createBooking(
                                        taker = activeUser,
                                        item = item,
                                        scope = geoScope,
                                        durationDays = periods,
                                        delayStartDays = delayStart,
                                        deliveryPartner = partner,
                                        durationMode = mode,
                                        numberOfPeriods = periods,
                                        requestedStartTimestamp = startMs,
                                        requestedEndTimestamp = endMs,
                                        returnMethod = returnMethod,
                                        paymentMethod = paymentMethod,
                                        idempotencyKey = idempKey
                                    ).onSuccess { created ->
                                        bookingsRefreshNonce += 1
                                        val message = if (created.isCashOnDelivery) {
                                            "Booking #${created.id.take(6)} reserved (COD)! Status: ${created.status.displayTitle}"
                                        } else {
                                            "Booking #${created.id.take(6)} reserved! Status: ${created.status.displayTitle}"
                                        }
                                        scope.launch { snackbarHostState.showSnackbar(message) }
                                    }.onFailure { err ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                err.localizedMessage ?: "Could not create booking"
                                            )
                                        }
                                    }
                                },
                                onLogout = { authRepository.logout() }
                            )

                            UserRole.RENTER -> RenterStudioScreen(
                                user = activeUser,
                                incomingBookings = bookings,
                                ownerItems = ownerItems,
                                notifications = notifications,
                                reviewsForItem = { itemId -> reviewsByItemId[itemId].orEmpty() },
                                bookingsLoading = bookingsStreamState.isLoading,
                                bookingsError = bookingsStreamState.errorMessage,
                                onRetryLoadBookings = { bookingsRefreshNonce += 1 },
                                onPublishItem = { title, category, desc, rate, deposit, maxScope, images ->
                                    scope.launch {
                                        rentalRepository.publishItem(
                                            owner = activeUser,
                                            title = title,
                                            category = category,
                                            description = desc,
                                            dailyRateInr = rate,
                                            securityDepositInr = deposit,
                                            maxSupportedScope = maxScope,
                                            imageUrls = images
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Published \"$title\" to Moderation Queue (PENDING_REVIEW)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(
                                                it.localizedMessage ?: "Failed to publish item"
                                            )
                                        }
                                    }
                                },
                                onPublishItemFull = { draft ->
                                    scope.launch {
                                        rentalRepository.publishItem(
                                            owner = activeUser,
                                            title = draft.title,
                                            category = draft.category,
                                            description = draft.description,
                                            dailyRateInr = draft.dailyRateInr,
                                            securityDepositInr = draft.securityDepositInr,
                                            maxSupportedScope = draft.maxSupportedScope,
                                            imageUrls = draft.imageUrls,
                                            totalStock = draft.totalStock,
                                            brand = draft.brand,
                                            model = draft.model,
                                            condition = draft.condition,
                                            city = draft.city,
                                            state = draft.state,
                                            pinCode = draft.pinCode,
                                            pickupPinCode = draft.pickupPinCode
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Published \"${draft.title}\" to Moderation Queue (PENDING_REVIEW)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(
                                                it.localizedMessage ?: "Failed to publish item"
                                            )
                                        }
                                    }
                                },
                                onDeleteItem = { itemId ->
                                    scope.launch {
                                        rentalRepository.deleteRentalItem(itemId)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Asset deleted successfully.")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Could not delete listing")
                                            }
                                    }
                                },
                                onEditItem = { itemId, title, category, desc, rate, deposit, maxScope, images ->
                                    scope.launch {
                                        rentalRepository.updateRentalItem(
                                            itemId = itemId,
                                            title = title,
                                            category = category,
                                            description = desc,
                                            dailyRateInr = rate,
                                            securityDepositInr = deposit,
                                            maxSupportedScope = maxScope,
                                            imageUrls = images
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Asset changes saved successfully!")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to save item changes")
                                        }
                                    }
                                },
                                onEditItemFull = { updatedItem ->
                                    scope.launch {
                                        rentalRepository.updateRentalItem(
                                            itemId = updatedItem.id,
                                            title = updatedItem.title,
                                            category = updatedItem.category,
                                            description = updatedItem.description,
                                            dailyRateInr = updatedItem.dailyRateInr,
                                            securityDepositInr = updatedItem.securityDepositInr,
                                            maxSupportedScope = updatedItem.maxSupportedScope,
                                            imageUrls = updatedItem.imageUrls,
                                            totalStock = updatedItem.totalStock,
                                            underMaintenanceStock = updatedItem.underMaintenanceStock,
                                            damagedUnavailableStock = updatedItem.damagedUnavailableStock,
                                            inventoryLocation = updatedItem.inventoryLocation,
                                            inventoryStatus = updatedItem.inventoryStatus,
                                            allowCustomerPickup = updatedItem.allowCustomerPickup,
                                            allowVendorDelivery = updatedItem.allowVendorDelivery,
                                            allowCourierDelivery = updatedItem.allowCourierDelivery,
                                            maxVendorDeliveryDistanceKm = updatedItem.maxVendorDeliveryDistanceKm,
                                            vendorDeliveryFeeInr = updatedItem.vendorDeliveryFeeInr,
                                            pickupAddress = updatedItem.pickupAddress,
                                            pickupPinCode = updatedItem.pickupPinCode,
                                            serviceablePinCodes = updatedItem.serviceablePinCodes,
                                            serviceableDistricts = updatedItem.serviceableDistricts,
                                            serviceableStates = updatedItem.serviceableStates,
                                            allowDistrictWideDelivery = updatedItem.allowDistrictWideDelivery,
                                            allowStateWideDelivery = updatedItem.allowStateWideDelivery,
                                            rentalSettings = updatedItem.rentalSettings
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Asset inventory & coverage updated successfully!")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to save item changes")
                                        }
                                    }
                                },
                                onApproveBooking = { target ->
                                    scope.launch {
                                        rentalRepository.approveBooking(target)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Approved booking for ${target.itemTitle}. Awaiting handover.")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to approve booking")
                                            }
                                    }
                                },
                                onDeclineBooking = { target, reason ->
                                    scope.launch {
                                        rentalRepository.declineBooking(target, reason)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Booking declined & inventory reservation released.")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to decline booking")
                                            }
                                    }
                                },
                                onVerifyOtp = { target, enteredOtp ->
                                    scope.launch {
                                        rentalRepository.verifyHandoverOtp(target, enteredOtp)
                                            .onSuccess { matched ->
                                                snackbarHostState.showSnackbar(
                                                    if (matched) "OTP challenge verified on backend!"
                                                    else "Invalid OTP. Please check with the Borrower."
                                                )
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "OTP verification failed")
                                            }
                                    }
                                },
                                onAssignReturnPartner = { bookingId, partner ->
                                    scope.launch {
                                        rentalRepository.assignReturnDeliveryPartner(bookingId, partner)
                                            .onSuccess { tracking ->
                                                snackbarHostState.showSnackbar("Return pickup scheduled: ${partner.displayName} ($tracking)")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Could not schedule return")
                                            }
                                    }
                                },
                                onUploadRecentPhoto = { itemId, bookingId, url ->
                                    scope.launch {
                                        rentalRepository.uploadRecentItemPhoto(itemId, bookingId, url)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Recent condition photo uploaded & updated!")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to upload photo")
                                            }
                                    }
                                },
                                onSubmitTicket = { cat, sub, msg ->
                                    scope.launch {
                                        rentalRepository.submitSupportTicket(activeUser, cat, sub, msg)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Support ticket submitted.")
                                            }
                                    }
                                },
                                onSubmitKyc = { docType, docNumber, docUrl ->
                                    scope.launch {
                                        rentalRepository.submitUserKyc(
                                            uid = activeUser.uid,
                                            userEmail = activeUser.phoneOrEmail,
                                            userName = activeUser.fullName,
                                            documentType = docType,
                                            documentNumber = docNumber,
                                            documentImageUrl = docUrl
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("KYC submitted! Under review by Admin.")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to submit KYC")
                                        }
                                    }
                                },
                                onSubmitKycResult = { docType, docNumber, storagePath, mimeType, sizeBytes ->
                                    rentalRepository.submitUserKyc(
                                        uid = activeUser.uid,
                                        userEmail = activeUser.phoneOrEmail,
                                        userName = activeUser.fullName,
                                        documentType = docType,
                                        documentNumber = docNumber,
                                        documentImageUrl = storagePath,
                                        mimeType = mimeType,
                                        fileSizeBytes = sizeBytes
                                    ).onSuccess {
                                        snackbarHostState.showSnackbar("KYC submitted securely! Pending verification.")
                                    }
                                },
                                onUpdateLocation = { city, state, lat, lng ->
                                    scope.launch {
                                        rentalRepository.updateUserLocation(activeUser.uid, city, state, lat, lng)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Location updated to $city, $state")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update location")
                                            }
                                    }
                                },
                                onUploadImage = { uri: Uri, folder: String -> rentalRepository.uploadImage(uri, folder) },
                                onUploadKycDocument = { uri: Uri, docType: String, onProgress: (Float) -> Unit ->
                                    rentalRepository.uploadKycDocument(uri, docType, onProgress)
                                },
                                onDeleteNotification = { notificationId ->
                                    scope.launch {
                                        rentalRepository.deleteNotification(notificationId)
                                    }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.uid)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                onMarkNotificationAsRead = handleMarkNotifRead,
                                onMarkAllNotificationsAsRead = handleMarkAllNotifsRead,
                                hasOsNotificationPermission = hasOsNotificationPermission,
                                onRequestNotificationPermission = requestOsNotifPermission,
                                pendingNotificationCommand = pendingNotificationCommand,
                                onConsumeNotificationCommand = { pendingNotificationCommand = null },
                                onOpenNotification = handleOpenNotification,
                                onOpenSafeFallback = handleOpenSafeFallback,
                                onLoadOwnerAutoAcceptSettings = { rentalRepository.getOwnerAutoAcceptSettingsBackend() },
                                onSaveOwnerAutoAcceptSettings = { s -> rentalRepository.updateOwnerAutoAcceptSettingsBackend(s) },
                                onSubmitListingAppeal = { itemId, reason ->
                                    rentalRepository.submitListingAppealBackend(itemId, reason)
                                        .onSuccess {
                                            snackbarHostState.showSnackbar("Appeal submitted for administrator review.")
                                        }
                                },
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onUpdateProfile = handleUpdateProfile,
                                onUpdateProfileWithPin = handleUpdateProfileWithPin,
                                onSwitchRole = handleSwitchRole,
                                onActivateRoleWithDetails = handleActivateRoleWithDetails,
                                isSwitchingRole = isSwitchingRole,
                                isEmailVerified = isEmailVerified,
                                onSendEmailVerification = handleSendEmailVerification,
                                onCheckEmailVerified = handleCheckEmailVerified,
                                onSaveNotificationPreferences = handleSaveNotificationPrefs,
                                onDeleteAccount = handleDeleteAccount,
                                ownerSettlements = ownerSettlements,
                                inventoryAuditLogs = inventoryAuditLogs,
                                ownerDisputes = ownerDisputes,
                                ownerDamageClaims = ownerDamageClaims,
                                onUpdateInventoryBackend = { itemId, total, maint, damaged, status, reason ->
                                    rentalRepository.updateInventoryBackend(itemId, total, maint, damaged, status, reason)
                                },
                                onSubmitListingForReview = { itemId ->
                                    rentalRepository.submitListingForReview(itemId)
                                },
                                onUpdateDeliveryTracking = { bId, status, partnerName, trackingId, failureReason, notes ->
                                    rentalRepository.updateDeliveryTrackingBackend(
                                        bookingId = bId,
                                        deliveryStatus = status,
                                        assignedPartnerName = partnerName,
                                        trackingId = trackingId,
                                        failureReason = failureReason,
                                        notes = notes
                                    )
                                },
                                onFetchOwnerEarnings = {
                                    rentalRepository.calculateOwnerEarningsBackend(activeUser.uid)
                                },
                                onInitiateOwnerSettlement = { idempKey ->
                                    rentalRepository.initiateOwnerSettlementBackend(activeUser.uid, idempotencyKey = idempKey)
                                },
                                onReconcileOwnerSettlement = { settlementId ->
                                    rentalRepository.reconcileSettlementBackend(settlementId)
                                },
                                onSubmitPayoutOnboarding = { holder, acctNum, ifsc, upi ->
                                    rentalRepository.submitPayoutOnboardingBackend(holder, acctNum, ifsc, upi)
                                },
                                onConfirmHandover = { bId, qr, otp, cond, acc, imgs, serial, notes ->
                                    val res = rentalRepository.confirmHandoverBackend(bId, qr, otp, cond, acc, imgs, serial, notes)
                                    res.onSuccess {
                                        snackbarHostState.showSnackbar("Physical handover confirmed! Rental clock started.")
                                    }
                                    res
                                },
                                observeReturnRequestsForBooking = { bId -> rentalRepository.observeReturnRequestsForBooking(bId) },
                                observeInspectionForBooking = { bId -> rentalRepository.observeInspectionForBooking(bId) },
                                observeDepositForBooking = { bId -> rentalRepository.observeDepositForBooking(bId) },
                                onApproveReturnRequest = { rId -> rentalRepository.approveReturnRequestBackend(rId) },
                                onScheduleReturn = { rId, ts -> rentalRepository.scheduleReturnBackend(rId, ts) },
                                onConfirmReturnReceipt = { rId, qr, otp -> rentalRepository.confirmReturnReceiptBackend(rId, qr, otp) },
                                onSubmitReturnInspection = { rId, cond, missing, imgs, notes, claim ->
                                    rentalRepository.submitReturnInspectionBackend(rId, cond, missing, imgs, notes, claim)
                                },
                                onSettleSecurityDeposit = { bId -> rentalRepository.settleSecurityDepositBackend(bId) },
                                onCreateDispute = { bId, cat, reason, desc, amt, imgs ->
                                    rentalRepository.createDisputeBackend(bId, cat, reason, desc, amt, imgs)
                                },
                                onSubmitDisputeEvidence = { dId, notes, imgs ->
                                    rentalRepository.submitDisputeEvidenceBackend(dId, notes, imgs)
                                },
                                onRespondToDispute = { dId, resp, imgs ->
                                    rentalRepository.respondToDisputeBackend(dId, resp, imgs)
                                },
                                onLogout = { authRepository.logout() }
                            )

                            UserRole.ADMIN -> AdminOperatorConsoleScreen(
                                adminUser = activeUser,
                                allUsers = allUsers.filter { (it.role == UserRole.RENTER || it.role == UserRole.TAKER) && it.isInAdminArea(activeUser) },
                                allItems = allAdminItems.filter { it.isInAdminArea(activeUser) },
                                pendingKycUsers = pendingKycUsers.filter { (it.role == UserRole.RENTER || it.role == UserRole.TAKER) && it.isInAdminArea(activeUser) },
                                scopedBookings = bookings,
                                allDisputes = adminDisputes,
                                supportTickets = adminSupportTickets,
                                adminLogs = adminLogs,
                                notifications = notifications,
                                reviewsForItem = { itemId -> reviewsByItemId[itemId].orEmpty() },
                                onLoadFinancialReport = { startMs, endMs ->
                                    rentalRepository.getAdminFinancialReportBackend(startMs, endMs)
                                },
                                onLoadAuditLogs = { actionFilter, resultFilter ->
                                    rentalRepository.getAdminAuditLogsBackend(100, actionFilter, resultFilter)
                                },
                                onApproveKyc = { verifiedUser ->
                                    scope.launch {
                                        rentalRepository.approveUserKyc(verifiedUser, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("KYC approved for ${verifiedUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to approve KYC") }
                                    }
                                },
                                onRejectKyc = { rejectedUser, reason ->
                                    scope.launch {
                                        rentalRepository.rejectUserKyc(rejectedUser, reason, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("KYC rejected for ${rejectedUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to reject KYC") }
                                    }
                                },
                                onRequestReKyc = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.requestUserReKyc(targetUser, reason, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Triggered Re-KYC for ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to trigger Re-KYC") }
                                    }
                                },
                                onSuspendUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.suspendPlatformAccount(targetUser.uid, reason)
                                            .onSuccess { snackbarHostState.showSnackbar("Suspended ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Suspension denied or failed") }
                                    }
                                },
                                onBanUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.banPlatformAccount(targetUser.uid, reason)
                                            .onSuccess { snackbarHostState.showSnackbar("Banned ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Ban denied or failed") }
                                    }
                                },
                                onReactivateUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.reactivatePlatformAccount(targetUser.uid, reason)
                                            .onSuccess { snackbarHostState.showSnackbar("Reinstated ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Reactivation denied or failed") }
                                    }
                                },
                                onApproveItem = { item ->
                                    scope.launch {
                                        rentalRepository.approveRentalItem(item.id, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Approved \"${item.title}\" for public catalog.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Approval failed") }
                                    }
                                },
                                onRejectItem = { item ->
                                    scope.launch {
                                        rentalRepository.rejectRentalItem(item.id, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Rejected/suspended \"${item.title}\".") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Moderation failed") }
                                    }
                                },
                                onDeleteItem = { item ->
                                    scope.launch {
                                        rentalRepository.deleteRentalItem(item.id, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Deleted \"${item.title}\".") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Delete failed") }
                                    }
                                },
                                onSuspendItem = { item, reason ->
                                    rentalRepository.suspendRentalItem(item.id, reason, actor = activeUser)
                                },
                                onReactivateItem = { item, reason ->
                                    rentalRepository.reactivateRentalItem(item.id, reason, actor = activeUser)
                                },
                                onArchiveItem = { item, reason ->
                                    rentalRepository.archiveRentalItem(item.id, reason, actor = activeUser)
                                },
                                onPermanentDeleteItem = { item, reason ->
                                    rentalRepository.deleteRentalItem(item.id, actor = activeUser, itemTitle = item.title, reason = reason)
                                },
                                onLoadListingLifecycleSummary = { itemId ->
                                    rentalRepository.getListingLifecycleSummaryBackend(itemId)
                                },
                                onResolveDisputeRecord = { dId, dec, deduct, sum, settleAfter ->
                                    runCatching {
                                        val res = rentalRepository.resolveDisputeBackend(dId, dec, deduct, sum).getOrThrow()
                                        if (settleAfter) {
                                            val bId = (res["bookingId"] as? String).orEmpty()
                                            if (bId.isNotBlank()) {
                                                rentalRepository.settleSecurityDepositBackend(bId).getOrThrow()
                                            }
                                        }
                                        snackbarHostState.showSnackbar("Dispute resolved & recorded in audit trail.")
                                        Unit
                                    }
                                },
                                onUpdateSupportTicket = { tId, st, notes, assignee, internalNote ->
                                    rentalRepository.updateSupportTicketBackend(tId, st, notes, assignee, internalNote)
                                },
                                onDeleteNotification = { notificationId ->
                                    scope.launch { rentalRepository.deleteNotification(notificationId) }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.uid)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                onMarkNotificationAsRead = handleMarkNotifRead,
                                onMarkAllNotificationsAsRead = handleMarkAllNotifsRead,
                                hasOsNotificationPermission = hasOsNotificationPermission,
                                onRequestNotificationPermission = requestOsNotifPermission,
                                pendingNotificationCommand = pendingNotificationCommand,
                                onConsumeNotificationCommand = { pendingNotificationCommand = null },
                                onOpenNotification = handleOpenNotification,
                                onOpenSafeFallback = handleOpenSafeFallback,
                                onLoadModerationQueue = { bucket -> rentalRepository.getAdminModerationQueueBackend(bucket) },
                                onReviewModerationDecision = { itemId, decision, reason ->
                                    rentalRepository.reviewModerationDecisionBackend(itemId, decision, reason)
                                },
                                onUploadImage = { uri: Uri, folder: String -> rentalRepository.uploadImage(uri, folder) },
                                onUpdateProfile = handleUpdateProfile,
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                onLogout = { authRepository.logout() }
                            )

                            UserRole.SUPER_ADMIN -> SuperAdminConsoleScreen(
                                superAdminUser = activeUser,
                                allUsers = allUsers,
                                allItems = allAdminItems,
                                pendingKycUsers = pendingKycUsers,
                                allBookings = bookings,
                                allDisputes = adminDisputes,
                                supportTickets = adminSupportTickets,
                                adminUserRecords = adminUserRecords,
                                adminLogs = adminLogs,
                                dashboardStats = dashboardStats,
                                notifications = notifications,
                                reviewsForItem = { itemId -> reviewsByItemId[itemId].orEmpty() },
                                onRefreshDashboardWithRange = { startMs, endMs ->
                                    rentalRepository.getAdminDashboardStats(startMs, endMs).onSuccess {
                                        dashboardStats = it
                                    }
                                },
                                onLoadFinancialReport = { startMs, endMs ->
                                    rentalRepository.getAdminFinancialReportBackend(startMs, endMs)
                                },
                                onLoadAuditLogs = { actionFilter, resultFilter ->
                                    rentalRepository.getAdminAuditLogsBackend(120, actionFilter, resultFilter)
                                },
                                onRunSecurityHardeningMigration = { dryRun ->
                                    rentalRepository.runSecurityHardeningMigrationBackend(dryRun)
                                },
                                onLoadPlatformConfig = { rentalRepository.getPlatformConfigBackend() },
                                onSavePlatformConfig = { cfg, reason ->
                                    rentalRepository.updatePlatformConfigBackend(cfg, reason)
                                },
                                onInviteAdmin = { email, fullName, role, perms, area ->
                                    rentalRepository.inviteAdminBackend(email, fullName, role, perms, area)
                                },
                                onUpdateAdminPermissions = { targetUid, role, perms, area, reason, revokeSession ->
                                    rentalRepository.updateAdminPermissionsBackend(targetUid, role, perms, area, reason, revokeSession)
                                },
                                onRevokeAdminSession = { targetUid, reason ->
                                    rentalRepository.revokeAdminSessionBackend(targetUid, reason)
                                },
                                onSuspendAdmin = { targetAdmin, suspend, reason ->
                                    scope.launch {
                                        rentalRepository.suspendAdminViaCloudFunction(targetAdmin.uid, suspend, reason)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar(
                                                    if (suspend) "Suspended admin ${targetAdmin.email} & revoked sessions."
                                                    else "Reactivated admin ${targetAdmin.email}."
                                                )
                                            }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Admin status update failed") }
                                    }
                                },
                                onDemoteAdmin = { targetAdmin, _ ->
                                    scope.launch {
                                        rentalRepository.demoteAdminToUser(
                                            adminActor = activeUser,
                                            targetAdmin = UserProfile(uid = targetAdmin.uid, fullName = targetAdmin.fullName, email = targetAdmin.email)
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Demoted ${targetAdmin.email} to regular user.")
                                        }.onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Demotion failed") }
                                    }
                                },
                                onDeleteAdmin = { targetAdmin, reason ->
                                    scope.launch {
                                        rentalRepository.deleteUserAccount(
                                            superAdminActor = activeUser,
                                            targetUser = UserProfile(uid = targetAdmin.uid, fullName = targetAdmin.fullName, email = targetAdmin.email),
                                            reason = reason
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Deleted admin account ${targetAdmin.email}.")
                                        }.onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Delete admin failed") }
                                    }
                                },
                                onApproveKyc = { verifiedUser ->
                                    scope.launch {
                                        rentalRepository.approveUserKyc(verifiedUser, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("KYC approved for ${verifiedUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "KYC approval failed") }
                                    }
                                },
                                onRejectKyc = { rejectedUser, reason ->
                                    scope.launch {
                                        rentalRepository.rejectUserKyc(rejectedUser, reason, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("KYC rejected for ${rejectedUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "KYC rejection failed") }
                                    }
                                },
                                onRequestReKyc = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.requestUserReKyc(targetUser, reason, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Triggered Re-KYC for ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Re-KYC failed") }
                                    }
                                },
                                onSuspendUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.suspendPlatformAccount(targetUser.uid, reason)
                                            .onSuccess { snackbarHostState.showSnackbar("Suspended ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Suspend failed") }
                                    }
                                },
                                onBanUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.banPlatformAccount(targetUser.uid, reason)
                                            .onSuccess { snackbarHostState.showSnackbar("Banned ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Ban failed") }
                                    }
                                },
                                onReactivateUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.reactivatePlatformAccount(targetUser.uid, reason)
                                            .onSuccess { snackbarHostState.showSnackbar("Reinstated ${targetUser.fullName}.") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Reactivation failed") }
                                    }
                                },
                                onApproveItem = { item ->
                                    scope.launch {
                                        rentalRepository.approveRentalItem(item.id, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Approved \"${item.title}\".") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Approval failed") }
                                    }
                                },
                                onRejectItem = { item ->
                                    scope.launch {
                                        rentalRepository.rejectRentalItem(item.id, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Rejected/suspended \"${item.title}\".") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Moderation failed") }
                                    }
                                },
                                onDeleteItem = { item ->
                                    scope.launch {
                                        rentalRepository.deleteRentalItem(item.id, actor = activeUser)
                                            .onSuccess { snackbarHostState.showSnackbar("Deleted \"${item.title}\".") }
                                            .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Delete failed") }
                                    }
                                },
                                onSuspendItem = { item, reason ->
                                    rentalRepository.suspendRentalItem(item.id, reason, actor = activeUser)
                                },
                                onReactivateItem = { item, reason ->
                                    rentalRepository.reactivateRentalItem(item.id, reason, actor = activeUser)
                                },
                                onArchiveItem = { item, reason ->
                                    rentalRepository.archiveRentalItem(item.id, reason, actor = activeUser)
                                },
                                onPermanentDeleteItem = { item, reason ->
                                    rentalRepository.deleteRentalItem(item.id, actor = activeUser, itemTitle = item.title, reason = reason)
                                },
                                onLoadListingLifecycleSummary = { itemId ->
                                    rentalRepository.getListingLifecycleSummaryBackend(itemId)
                                },
                                onOverrideBookingStatus = { booking, newStatus, notes ->
                                    scope.launch {
                                        rentalRepository.overrideBookingStatusSuperAdmin(
                                            superAdminActor = activeUser,
                                            booking = booking,
                                            newStatus = newStatus,
                                            notes = notes
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Booking updated to ${newStatus.displayTitle}.")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Override failed")
                                        }
                                    }
                                },
                                onResolveDisputeRecord = { dId, dec, deduct, sum, settleAfter ->
                                    runCatching {
                                        val res = rentalRepository.resolveDisputeBackend(dId, dec, deduct, sum).getOrThrow()
                                        if (settleAfter) {
                                            val bId = (res["bookingId"] as? String).orEmpty()
                                            if (bId.isNotBlank()) {
                                                rentalRepository.settleSecurityDepositBackend(bId).getOrThrow()
                                            }
                                        }
                                        snackbarHostState.showSnackbar("Dispute resolved & logged.")
                                        Unit
                                    }
                                },
                                onUpdateSupportTicket = { tId, st, notes, assignee, internalNote ->
                                    rentalRepository.updateSupportTicketBackend(tId, st, notes, assignee, internalNote)
                                },
                                onDeleteNotification = { notificationId ->
                                    scope.launch { rentalRepository.deleteNotification(notificationId) }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.uid)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                onMarkNotificationAsRead = handleMarkNotifRead,
                                onMarkAllNotificationsAsRead = handleMarkAllNotifsRead,
                                hasOsNotificationPermission = hasOsNotificationPermission,
                                onRequestNotificationPermission = requestOsNotifPermission,
                                pendingNotificationCommand = pendingNotificationCommand,
                                onConsumeNotificationCommand = { pendingNotificationCommand = null },
                                onOpenNotification = handleOpenNotification,
                                onOpenSafeFallback = handleOpenSafeFallback,
                                onLoadAutomationConfig = { rentalRepository.getAutomationConfigBackend() },
                                onSaveAutomationConfig = { cfg -> rentalRepository.updateAutomationConfigBackend(cfg) },
                                onLoadAutomationAuditHistory = { rentalRepository.getAutomationAuditHistoryBackend() },
                                onLoadModerationQueue = { bucket -> rentalRepository.getAdminModerationQueueBackend(bucket) },
                                onReviewModerationDecision = { itemId, decision, reason ->
                                    rentalRepository.reviewModerationDecisionBackend(itemId, decision, reason)
                                },
                                onUploadImage = { uri: Uri, folder: String -> rentalRepository.uploadImage(uri, folder) },
                                onUpdateProfile = handleUpdateProfile,
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                onLogout = { authRepository.logout() }
                            )
                        }
                    }
                    }
                    }
                }
            }
        }
    }

    override fun onPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
        RazorpayCheckoutManager.dispatchPaymentSuccess(razorpayPaymentId, paymentData)
    }

    override fun onPaymentError(code: Int, response: String?, paymentData: PaymentData?) {
        RazorpayCheckoutManager.dispatchPaymentError(code, response, paymentData)
    }
}
