package com.rentsphere.app

import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.rentsphere.app.data.model.*
import com.rentsphere.app.data.repository.AuthRepository
import com.rentsphere.app.data.repository.RentalRepository
import com.rentsphere.app.ui.auth.AuthScreen
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.RentSphereLogo
import com.rentsphere.app.ui.roles.AccountSuspendedScreen
import com.rentsphere.app.ui.roles.AdminCommandScreen
import com.rentsphere.app.ui.roles.RenterStudioScreen
import com.rentsphere.app.ui.roles.SuperAdminCommandScreen
import com.rentsphere.app.ui.taker.TakerHomeScreen
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import com.rentsphere.app.util.DeviceNotificationHelper
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DeviceNotificationHelper.initNotificationChannel(applicationContext)

        val authRepository = AuthRepository(context = applicationContext).apply {
            cachedActivity = this@MainActivity
        }
        val rentalRepository = RentalRepository(context = applicationContext)

        setContent {
            var currentThemeMode by remember { mutableStateOf(AppThemeMode.SYSTEM) }
            var currentLanguage by remember { mutableStateOf(AppLanguage.ENGLISH) }

            RentSphereTheme(themeMode = currentThemeMode, language = currentLanguage) {
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

                val authState by authRepository.authState.collectAsState()
                val currentUserState by authRepository.currentUserFlow.collectAsState(initial = null)
                val superAdminExists by authRepository.observeSuperAdminExists().collectAsState(initial = false)
                var isAuthLoading by remember { mutableStateOf(false) }
                var authError by remember { mutableStateOf<String?>(null) }

                val items by rentalRepository.observeItems().collectAsState(initial = emptyList())
                val activeUser = (authState as? RentSphereAuthState.Authenticated)?.user ?: currentUserState

                val bookings by remember(activeUser?.uid, activeUser?.role) {
                    if (activeUser != null) {
                        rentalRepository.observeBookingsForUser(activeUser)
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val ownerItems by remember(activeUser?.uid) {
                    if (activeUser != null) {
                        rentalRepository.observeItemsForOwner(activeUser.uid)
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val allAdminItems by remember(activeUser?.role) {
                    if (activeUser?.isAdminOrSuper == true) {
                        rentalRepository.observeAllItemsForAdmin()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val pendingKycUsers by remember(activeUser?.role) {
                    if (activeUser?.isAdminOrSuper == true) {
                        rentalRepository.observePendingKycUsers()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val allUsers by remember(activeUser?.role) {
                    if (activeUser?.isAdminOrSuper == true) {
                        rentalRepository.observeAllUsers()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val adminLogs by remember(activeUser?.role) {
                    if (activeUser?.role == UserRole.SUPER_ADMIN) {
                        rentalRepository.observeAdminActivityLogs()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val notifications by remember(activeUser?.phoneOrEmail) {
                    if (activeUser != null && activeUser.phoneOrEmail.isNotBlank()) {
                        rentalRepository.observeNotificationsForUser(activeUser.phoneOrEmail)
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

                val adminUserRecords by remember(activeUser?.role) {
                    if (activeUser?.isAdminOrSuper == true) {
                        rentalRepository.observeAdminUsers()
                    } else {
                        flowOf(emptyList())
                    }
                }.collectAsState(initial = emptyList())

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

                val allReviews by rentalRepository.observeAllReviews().collectAsState(initial = emptyList())

                // Permission Request on Android 13+ (API 33+)
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { isGranted ->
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

                // Real-time device notification for newly received rental alerts
                var lastNotifiedTimestamp by remember { mutableStateOf(System.currentTimeMillis()) }
                var isInitialNotificationsLoad by remember { mutableStateOf(true) }

                LaunchedEffect(notifications) {
                    if (isInitialNotificationsLoad) {
                        if (notifications.isNotEmpty()) {
                            lastNotifiedTimestamp = notifications.maxOfOrNull { it.timestamp } ?: System.currentTimeMillis()
                            isInitialNotificationsLoad = false
                        }
                    } else {
                        val newAlerts = notifications.filter { it.timestamp > lastNotifiedTimestamp }
                        if (newAlerts.isNotEmpty()) {
                            newAlerts.forEach { alert ->
                                DeviceNotificationHelper.showDeviceNotification(
                                    context = this@MainActivity,
                                    title = alert.subject,
                                    body = alert.body,
                                    eventType = alert.eventType
                                )
                            }
                            lastNotifiedTimestamp = newAlerts.maxOf { it.timestamp }
                        }
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                    when {
                        authState is RentSphereAuthState.Loading -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    RentSphereLogo(iconSize = 64.dp, showText = true, showTagline = true)
                                    Spacer(Modifier.height(20.dp))
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
                        activeUser == null -> {
                            AuthScreen(
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                isLoading = isAuthLoading,
                                errorMessage = authError,
                                superAdminExists = superAdminExists,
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
                                onGoogleLogin = { email, name, role, city, state ->
                                    scope.launch {
                                        isAuthLoading = true
                                        authError = null
                                        authRepository.signInWithGoogle(email, name, role, city, state)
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

                            val handleDeleteAccount: () -> Unit = {
                                scope.launch {
                                    rentalRepository.deleteOwnAccount(activeUser)
                                        .onSuccess {
                                            snackbarHostState.showSnackbar("Your account has been deactivated. Signed out successfully.")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to deactivate account")
                                        }
                                }
                            }

                        when (activeUser.role) {
                            UserRole.TAKER -> TakerHomeScreen(
                                user = activeUser,
                                allItems = items,
                                userBookings = bookings,
                                notifications = notifications,
                                reviewsForItem = { itemId -> allReviews.filter { it.itemId == itemId } },
                                onBookItem = { item, geoScope, days, delayStart, partner ->
                                    scope.launch {
                                        rentalRepository.createBooking(
                                            taker = activeUser,
                                            item = item,
                                            scope = geoScope,
                                            durationDays = days,
                                            delayStartDays = delayStart,
                                            deliveryPartner = partner
                                        ).onSuccess { created ->
                                            snackbarHostState.showSnackbar(
                                                "Booking confirmed! Notification alert sent. Handover OTP: ${created.pickupOtp}"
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
                                                "Booking placed with Cash on Delivery! Handover OTP: ${created.pickupOtp}"
                                            } else {
                                                "Booking confirmed in escrow! Handover OTP: ${created.pickupOtp}"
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
                                                snackbarHostState.showSnackbar("Early return initiated! Return OTP ready: ${booking.returnOtp}")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to initiate early return")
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
                                                snackbarHostState.showSnackbar("Thank you! Review published.")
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
                                onDeleteNotification = { notificationId ->
                                    scope.launch {
                                        rentalRepository.deleteNotification(notificationId)
                                    }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.phoneOrEmail)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onUpdateProfile = handleUpdateProfile,
                                onDeleteAccount = handleDeleteAccount,
                                onLogout = { authRepository.logout() }
                            )

                            UserRole.RENTER -> RenterStudioScreen(
                                user = activeUser,
                                incomingBookings = bookings,
                                ownerItems = ownerItems,
                                notifications = notifications,
                                reviewsForItem = { itemId -> allReviews.filter { it.itemId == itemId } },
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
                                            snackbarHostState.showSnackbar("Published \"$title\" to Moderation Queue")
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
                                                snackbarHostState.showSnackbar("Approved booking for ${target.itemTitle}. Handover OTP notification sent.")
                                            }
                                    }
                                },
                                onDeclineBooking = { target, reason ->
                                    scope.launch {
                                        rentalRepository.declineBooking(target, reason)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Booking declined & 100% escrow refunded.")
                                            }
                                    }
                                },
                                onVerifyOtp = { target, enteredOtp ->
                                    scope.launch {
                                        rentalRepository.verifyHandoverOtp(target, enteredOtp)
                                            .onSuccess { matched ->
                                                snackbarHostState.showSnackbar(
                                                    if (matched) "OTP verified! Handover status updated & notification sent."
                                                    else "Invalid 4-digit OTP. Please check with the Borrower."
                                                )
                                            }
                                    }
                                },
                                onAssignReturnPartner = { bookingId, partner ->
                                    scope.launch {
                                        rentalRepository.assignReturnDeliveryPartner(bookingId, partner)
                                            .onSuccess { tracking ->
                                                snackbarHostState.showSnackbar("Return assigned: ${partner.displayName} ($tracking)")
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
                                onDeleteNotification = { notificationId ->
                                    scope.launch {
                                        rentalRepository.deleteNotification(notificationId)
                                    }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.phoneOrEmail)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onUpdateProfile = handleUpdateProfile,
                                onDeleteAccount = handleDeleteAccount,
                                onLogout = { authRepository.logout() }
                            )

                            UserRole.ADMIN -> AdminCommandScreen(
                                adminUser = activeUser,
                                allItems = allAdminItems.filter { it.isInAdminArea(activeUser) },
                                allUsers = allUsers.filter { (it.role == UserRole.RENTER || it.role == UserRole.TAKER) && it.isInAdminArea(activeUser) },
                                pendingKycUsers = pendingKycUsers.filter { (it.role == UserRole.RENTER || it.role == UserRole.TAKER) && it.isInAdminArea(activeUser) },
                                disputedBookings = bookings.filter { it.status == BookingStatus.DISPUTED },
                                notifications = notifications,
                                reviewsForItem = { itemId -> allReviews.filter { it.itemId == itemId } },
                                onApproveKyc = { verifiedUser ->
                                    scope.launch {
                                        rentalRepository.approveUserKyc(verifiedUser, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("KYC approved for ${verifiedUser.fullName}!")
                                            }
                                    }
                                },
                                onRejectKyc = { rejectedUser, reason ->
                                    scope.launch {
                                        rentalRepository.rejectUserKyc(rejectedUser, reason, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("KYC declined for ${rejectedUser.fullName}.")
                                            }
                                    }
                                },
                                onApproveItem = { item ->
                                    scope.launch {
                                        rentalRepository.approveRentalItem(item.id, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Approved \"${item.title}\" for public search!")
                                            }
                                    }
                                },
                                onRejectItem = { item ->
                                    scope.launch {
                                        rentalRepository.rejectRentalItem(item.id, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Revoked/Declined listing for \"${item.title}\".")
                                            }
                                    }
                                },
                                onDeleteItem = { item ->
                                    scope.launch {
                                        rentalRepository.deleteRentalItem(item.id, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Permanently deleted \"${item.title}\".")
                                            }
                                    }
                                },
                                onBanUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.banUser(targetUser, reason, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("User \"${targetUser.fullName}\" has been suspended.")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to ban user")
                                            }
                                    }
                                },
                                onUnbanUser = { targetUser ->
                                    scope.launch {
                                        rentalRepository.unbanUser(targetUser, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Restored access for \"${targetUser.fullName}\".")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to unban user")
                                            }
                                    }
                                },
                                onReKycUser = { targetUser, reason ->
                                    scope.launch {
                                        rentalRepository.requestUserReKyc(targetUser, reason, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Re-KYC requested for \"${targetUser.fullName}\". Notification alert sent.")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to request Re-KYC")
                                            }
                                    }
                                },
                                onResolveDispute = { target, refundToTaker ->
                                    scope.launch {
                                        rentalRepository.resolveDispute(target.id, refundToTaker, actor = activeUser)
                                            .onSuccess {
                                                val action = if (refundToTaker) "Refunded deposit to Taker" else "Released deposit to Owner"
                                                snackbarHostState.showSnackbar(action)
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
                                onUploadImage = { uri: Uri, folder: String -> rentalRepository.uploadImage(uri, folder) },
                                onDeleteNotification = { notificationId ->
                                    scope.launch {
                                        rentalRepository.deleteNotification(notificationId)
                                    }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.phoneOrEmail)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onUpdateProfile = handleUpdateProfile,
                                onCreateUserAccount = { name, email, pass, phone, role, city, state, address, isKyc ->
                                    scope.launch {
                                        rentalRepository.createUserAccount(
                                            adminActor = activeUser,
                                            fullName = name,
                                            email = email,
                                            password = pass,
                                            phone = phone,
                                            role = role,
                                            city = city,
                                            state = state,
                                            address = address,
                                            isKycVerified = isKyc
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Provisioned new ${role.label} account for $name ($email)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to provision user account")
                                        }
                                    }
                                },
                                onDeleteAccount = handleDeleteAccount,
                                onLogout = { authRepository.logout() }
                            )

                            UserRole.SUPER_ADMIN -> SuperAdminCommandScreen(
                                superAdminUser = activeUser,
                                allUsers = allUsers,
                                allItems = allAdminItems,
                                pendingKycUsers = pendingKycUsers,
                                disputedBookings = bookings.filter { it.status == BookingStatus.DISPUTED },
                                allBookings = bookings,
                                adminLogs = adminLogs,
                                adminUserRecords = adminUserRecords,
                                dashboardStats = dashboardStats,
                                onRefreshDashboard = refreshAdminDashboard,
                                notifications = notifications,
                                reviewsForItem = { itemId -> allReviews.filter { it.itemId == itemId } },
                                onUpdateAdminPermissions = { targetAdmin, perms, level, area ->
                                    scope.launch {
                                        val roleKey = when (level.lowercase()) {
                                            "vendor_manager" -> AdminSystemRole.VENDOR_MANAGER
                                            "booking_manager" -> AdminSystemRole.BOOKING_MANAGER
                                            "finance_manager" -> AdminSystemRole.FINANCE_MANAGER
                                            "support_manager" -> AdminSystemRole.SUPPORT_MANAGER
                                            "trust_safety_manager" -> AdminSystemRole.TRUST_SAFETY_MANAGER
                                            "inventory_manager" -> AdminSystemRole.INVENTORY_MANAGER
                                            "support_agent" -> AdminSystemRole.SUPPORT_AGENT
                                            "verification_officer" -> AdminSystemRole.VERIFICATION_OFFICER
                                            else -> AdminSystemRole.PLATFORM_ADMIN
                                        }
                                        rentalRepository.assignAdminRoleViaCloudFunction(targetAdmin.uid, roleKey, area, perms)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Updated authority to [$roleKey] for ${targetAdmin.fullName}")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update permissions")
                                            }
                                    }
                                },
                                onPromoteAdmin = { targetUser, perms, level ->
                                    scope.launch {
                                        rentalRepository.promoteUserToAdmin(activeUser, targetUser, perms, level)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Elevated ${targetUser.fullName} to Platform Admin!")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to elevate user")
                                            }
                                    }
                                },
                                onCreateAdminWithKyc = { name, email, pass, phone, city, state, docType, docNum, docUrl, perms, level, area ->
                                    scope.launch {
                                        val roleKey = when (level.lowercase()) {
                                            "vendor_manager" -> AdminSystemRole.VENDOR_MANAGER
                                            "booking_manager" -> AdminSystemRole.BOOKING_MANAGER
                                            "finance_manager" -> AdminSystemRole.FINANCE_MANAGER
                                            "support_manager" -> AdminSystemRole.SUPPORT_MANAGER
                                            "trust_safety_manager" -> AdminSystemRole.TRUST_SAFETY_MANAGER
                                            "inventory_manager" -> AdminSystemRole.INVENTORY_MANAGER
                                            "support_agent" -> AdminSystemRole.SUPPORT_AGENT
                                            "verification_officer" -> AdminSystemRole.VERIFICATION_OFFICER
                                            else -> AdminSystemRole.PLATFORM_ADMIN
                                        }
                                        val dept = when (roleKey) {
                                            AdminSystemRole.VENDOR_MANAGER -> "Vendor Management"
                                            AdminSystemRole.FINANCE_MANAGER -> "Finance & Accounts"
                                            AdminSystemRole.BOOKING_MANAGER -> "Logistics & Bookings"
                                            AdminSystemRole.SUPPORT_MANAGER, AdminSystemRole.SUPPORT_AGENT -> "Customer Experience"
                                            AdminSystemRole.TRUST_SAFETY_MANAGER -> "Trust & Safety"
                                            AdminSystemRole.INVENTORY_MANAGER -> "Catalog Operations"
                                            AdminSystemRole.VERIFICATION_OFFICER -> "Identity & Compliance"
                                            else -> "Operations"
                                        }
                                        rentalRepository.createAdminViaCloudFunction(
                                            superAdminActor = activeUser,
                                            email = email,
                                            password = pass,
                                            fullName = name,
                                            role = roleKey,
                                            department = dept,
                                            phone = phone,
                                            city = city,
                                            state = state,
                                            assignedArea = area,
                                            documentType = docType,
                                            documentNumber = docNum,
                                            documentImageUrl = docUrl,
                                            permissions = perms
                                        )
                                            .onSuccess { admin ->
                                                snackbarHostState.showSnackbar("Provisioned Administrator ${admin.fullName} (${admin.role})!")
                                                refreshAdminDashboard()
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to provision administrator")
                                            }
                                    }
                                },
                                onDemoteAdmin = { targetAdmin ->
                                    scope.launch {
                                        rentalRepository.suspendAdminViaCloudFunction(targetAdmin.uid, suspend = true, "Revoked by Super Admin")
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Revoked admin credentials for ${targetAdmin.fullName}")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to revoke admin")
                                            }
                                    }
                                },
                                onBanAdmin = { targetAdmin, reason ->
                                    scope.launch {
                                        rentalRepository.suspendAdminViaCloudFunction(targetAdmin.uid, suspend = true, reason)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Suspended administrator ${targetAdmin.fullName} via Cloud Function")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to suspend admin")
                                            }
                                    }
                                },
                                onUnbanAdmin = { targetAdmin ->
                                    scope.launch {
                                        rentalRepository.suspendAdminViaCloudFunction(targetAdmin.uid, suspend = false, "Reactivated by Super Admin")
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Restored admin access for ${targetAdmin.fullName} via Cloud Function")
                                            }
                                            .onFailure {
                                                snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to restore admin")
                                            }
                                    }
                                },
                                onApproveKyc = { user ->
                                    scope.launch {
                                        rentalRepository.approveUserKyc(user, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("KYC approved for ${user.fullName}!")
                                            }
                                    }
                                },
                                onRejectKyc = { user, reason ->
                                    scope.launch {
                                        rentalRepository.rejectUserKyc(user, reason, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("KYC declined for ${user.fullName}.")
                                            }
                                    }
                                },
                                onReKycUser = { user, reason ->
                                    scope.launch {
                                        rentalRepository.requestUserReKyc(user, reason, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Re-KYC requested for ${user.fullName}")
                                            }
                                    }
                                },
                                onApproveItem = { item ->
                                    scope.launch {
                                        rentalRepository.approveRentalItem(item.id, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Approved \"${item.title}\" for public search!")
                                            }
                                    }
                                },
                                onRejectItem = { item ->
                                    scope.launch {
                                        rentalRepository.rejectRentalItem(item.id, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Revoked listing for \"${item.title}\"")
                                            }
                                    }
                                },
                                onDeleteItem = { item ->
                                    scope.launch {
                                        rentalRepository.deleteRentalItem(item.id, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Permanently deleted \"${item.title}\"")
                                            }
                                    }
                                },
                                onBanUser = { user, reason ->
                                    scope.launch {
                                        rentalRepository.banUser(user, reason, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Suspended user ${user.fullName}")
                                            }
                                    }
                                },
                                onUnbanUser = { user ->
                                    scope.launch {
                                        rentalRepository.unbanUser(user, actor = activeUser)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Restored access for ${user.fullName}")
                                            }
                                    }
                                },
                                onResolveDispute = { booking, refundToTaker ->
                                    scope.launch {
                                        rentalRepository.resolveDispute(booking.id, refundToTaker, actor = activeUser)
                                            .onSuccess {
                                                val action = if (refundToTaker) "Refunded deposit to Taker" else "Released deposit to Owner"
                                                snackbarHostState.showSnackbar(action)
                                            }
                                    }
                                },
                                onEditUserProfile = { targetUid, name, phone, role, city, state, area, kyc, level, perms ->
                                    scope.launch {
                                        rentalRepository.editUserProfileSuperAdmin(
                                            superAdminActor = activeUser,
                                            targetUid = targetUid,
                                            fullName = name,
                                            phoneOrEmail = phone,
                                            role = role,
                                            city = city,
                                            state = state,
                                            assignedArea = area,
                                            kycStatus = kyc,
                                            adminLevel = level,
                                            adminPermissions = perms
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Updated profile for $name")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update profile")
                                        }
                                    }
                                },
                                onDeleteUserAccount = { targetUser, onResult ->
                                    scope.launch {
                                        val result = rentalRepository.deleteUserAccount(
                                            superAdminActor = activeUser,
                                            targetUser = targetUser
                                        )
                                        result.onSuccess {
                                            snackbarHostState.showSnackbar("Permanently deleted account ${targetUser.fullName}")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to delete account")
                                        }
                                        onResult(result)
                                    }
                                },
                                onSuspendPlatformAccount = { targetUid, reason, onResult ->
                                    scope.launch {
                                        val result = rentalRepository.suspendPlatformAccount(targetUid, reason)
                                        result.onSuccess {
                                            snackbarHostState.showSnackbar("Suspended account ($targetUid)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to suspend account")
                                        }
                                        onResult(result)
                                    }
                                },
                                onBanPlatformAccount = { targetUid, reason, onResult ->
                                    scope.launch {
                                        val result = rentalRepository.banPlatformAccount(targetUid, reason)
                                        result.onSuccess {
                                            snackbarHostState.showSnackbar("Banned account ($targetUid)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to ban account")
                                        }
                                        onResult(result)
                                    }
                                },
                                onReactivatePlatformAccount = { targetUid, reason, onResult ->
                                    scope.launch {
                                        val result = rentalRepository.reactivatePlatformAccount(targetUid, reason)
                                        result.onSuccess {
                                            snackbarHostState.showSnackbar("Reactivated account ($targetUid)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to reactivate account")
                                        }
                                        onResult(result)
                                    }
                                },
                                onViewAccountDetails = { targetUid, onResult ->
                                    scope.launch {
                                        val result = rentalRepository.getPlatformAccountDetails(targetUid)
                                        onResult(result)
                                    }
                                },
                                onForceVerifyKyc = { targetUser ->
                                    scope.launch {
                                        rentalRepository.forceVerifyUserKyc(
                                            superAdminActor = activeUser,
                                            targetUser = targetUser
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("KYC force-verified for ${targetUser.fullName}")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to verify KYC")
                                        }
                                    }
                                },
                                onEditRentalItem = { itemId, title, cat, desc, rate, deposit, scopeType, city ->
                                    scope.launch {
                                        rentalRepository.editRentalItemSuperAdmin(
                                            superAdminActor = activeUser,
                                            itemId = itemId,
                                            title = title,
                                            category = cat,
                                            description = desc,
                                            dailyRate = rate,
                                            securityDeposit = deposit,
                                            maxSupportedScope = scopeType,
                                            city = city
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Updated catalog asset \"$title\"")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to update asset")
                                        }
                                    }
                                },
                                onOverrideBookingStatus = { booking, newStatus, notes ->
                                    scope.launch {
                                        rentalRepository.overrideBookingStatusSuperAdmin(
                                            superAdminActor = activeUser,
                                            booking = booking,
                                            newStatus = newStatus,
                                            notes = notes
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Booking updated to ${newStatus.displayTitle}")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to override booking")
                                        }
                                    }
                                },
                                onDeleteBooking = { bookingId, title ->
                                    scope.launch {
                                        rentalRepository.deleteBookingSuperAdmin(
                                            superAdminActor = activeUser,
                                            bookingId = bookingId,
                                            itemTitle = title
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Deleted booking record for \"$title\"")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to delete booking")
                                        }
                                    }
                                },
                                onDispatchBroadcast = { title, message ->
                                    scope.launch {
                                        val recipientEmails = allUsers.map { it.phoneOrEmail }.filter { it.isNotBlank() }
                                        rentalRepository.dispatchPlatformBroadcast(
                                            superAdminActor = activeUser,
                                            title = title,
                                            message = message,
                                            recipientEmails = recipientEmails
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Platform broadcast sent to ${recipientEmails.distinct().size} users!")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to dispatch broadcast")
                                        }
                                    }
                                },
                                onUploadImage = { uri: Uri, folder: String -> rentalRepository.uploadImage(uri, folder) },
                                onSubmitTicket = { cat, sub, msg ->
                                    scope.launch {
                                        rentalRepository.submitSupportTicket(activeUser, cat, sub, msg)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Support ticket submitted.")
                                            }
                                    }
                                },
                                onDeleteNotification = { notificationId ->
                                    scope.launch {
                                        rentalRepository.deleteNotification(notificationId)
                                    }
                                },
                                onClearAllNotifications = {
                                    scope.launch {
                                        rentalRepository.clearAllNotifications(activeUser.phoneOrEmail)
                                        DeviceNotificationHelper.clearAllDeviceNotifications(this@MainActivity)
                                        snackbarHostState.showSnackbar("All notifications cleared")
                                    }
                                },
                                currentThemeMode = currentThemeMode,
                                onThemeModeChange = { currentThemeMode = it },
                                currentLanguage = currentLanguage,
                                onLanguageChange = { currentLanguage = it },
                                onUpdateProfile = handleUpdateProfile,
                                onCreateUserAccount = { name, email, pass, phone, role, city, state, address, isKyc ->
                                    scope.launch {
                                        rentalRepository.createUserAccount(
                                            adminActor = activeUser,
                                            fullName = name,
                                            email = email,
                                            password = pass,
                                            phone = phone,
                                            role = role,
                                            city = city,
                                            state = state,
                                            address = address,
                                            isKycVerified = isKyc
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Provisioned new ${role.label} account for $name ($email)")
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(it.localizedMessage ?: "Failed to provision user account")
                                        }
                                    }
                                },
                                onDeleteAccount = handleDeleteAccount,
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
}
