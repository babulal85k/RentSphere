package com.rentsphere.app.ui.common

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.IndianPinCodeDirectory
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.data.repository.RentalRepository
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.LocalThemeMode
import com.rentsphere.app.util.DeviceNotificationHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsDialog(
    user: UserProfile,
    currentThemeMode: AppThemeMode = LocalThemeMode.current,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onSubmitKyc: (docType: String, docNumber: String, docUrl: String) -> Unit = { _, _, _ -> },
    onSubmitKycResult: (suspend (docType: String, docNumber: String, storagePath: String, mimeType: String, sizeBytes: Long) -> Result<Unit>)? = null,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onUploadKycDocument: (suspend (Uri, String, (Float) -> Unit) -> Result<RentalRepository.KycUploadResult>)? = null,
    onUpdateLocation: (city: String, state: String, lat: Double, lng: Double) -> Unit = { _, _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onUpdateProfileWithPin: ((name: String, phone: String, email: String, city: String, state: String, pinCode: String, district: String, address: String, bio: String, photoUrl: String) -> Unit)? = null,
    onSwitchRole: ((UserRole) -> Unit)? = null,
    isEmailVerified: Boolean = true,
    onSendEmailVerification: (() -> Unit)? = null,
    onCheckEmailVerified: (() -> Unit)? = null,
    onSaveNotificationPreferences: ((Map<String, Boolean>) -> Unit)? = null,
    onDeleteAccount: () -> Unit = {},
    onDismiss: () -> Unit,
    onLogout: () -> Unit
) {
    var alertsOnBooked by remember(user.uid, user.notificationPreferences) {
        mutableStateOf(user.notificationPref("booked", true))
    }
    var alertsOnApproved by remember(user.uid, user.notificationPreferences) {
        mutableStateOf(user.notificationPref("approved", true))
    }
    var alertsOnDelivered by remember(user.uid, user.notificationPreferences) {
        mutableStateOf(user.notificationPref("delivered", true))
    }
    var alertsOnRejected by remember(user.uid, user.notificationPreferences) {
        mutableStateOf(user.notificationPref("rejected", true))
    }

    fun persistPrefs(
        booked: Boolean = alertsOnBooked,
        approved: Boolean = alertsOnApproved,
        delivered: Boolean = alertsOnDelivered,
        rejected: Boolean = alertsOnRejected
    ) {
        onSaveNotificationPreferences?.invoke(
            mapOf(
                "booked" to booked,
                "approved" to approved,
                "delivered" to delivered,
                "rejected" to rejected
            )
        )
    }

    var showKycDialog by remember { mutableStateOf(false) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "RentSphere Settings".tr(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            // User Profile Summary Card
            Card(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (user.photoUrl.isNotBlank()) {
                            AsyncImage(
                                model = user.photoUrl,
                                contentDescription = "Profile Picture",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(Modifier.width(12.dp))
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = user.fullName.take(1).uppercase().ifBlank { "U" },
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(user.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            val displayId = user.effectiveEmail.ifBlank { user.effectivePhone }
                            if (displayId.isNotBlank()) {
                                Text(displayId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        AssistChip(
                            onClick = {},
                            label = { Text(user.effectiveRole.getLocalizedLabel(LocalAppLanguage.current).substringBefore(" ")) }
                        )
                    }

                    if (!user.isAdminOrSuper && !user.isGuest && onSwitchRole != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Active Workspace Mode (Single Account)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = user.effectiveRole == UserRole.TAKER,
                                onClick = {
                                    if (user.effectiveRole != UserRole.TAKER) {
                                        onSwitchRole(UserRole.TAKER)
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(0, 2)
                            ) {
                                Text("Borrower", fontWeight = FontWeight.SemiBold)
                            }
                            SegmentedButton(
                                selected = user.effectiveRole == UserRole.RENTER,
                                onClick = {
                                    if (user.effectiveRole != UserRole.RENTER) {
                                        onSwitchRole(UserRole.RENTER)
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(1, 2)
                            ) {
                                Text("Owner Studio", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (user.bio.isNotBlank()) {
                        Text(
                            text = "\"${user.bio}\"",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // Location & Physical Address
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        val locBase = listOfNotNull(
                            user.address.takeIf { it.isNotBlank() },
                            user.city.takeIf { it.isNotBlank() },
                            user.state.takeIf { it.isNotBlank() }
                        ).joinToString(", ").ifBlank { "Not set" }
                        val locText = if (user.pinCode.isNotBlank()) "$locBase (${user.pinCode})" else locBase
                        Text("${"Location".tr()}: $locText", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { showLocationDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Change".tr())
                        }
                    }

                    // Contact phone & email
                    if (user.phoneNumber.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${"Phone".tr()}: ${user.phoneNumber}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (user.effectiveEmail.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Email, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "${"Email".tr()}: ${user.effectiveEmail}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            if (isEmailVerified) {
                                Text(
                                    "Verified",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            } else if (onSendEmailVerification != null) {
                                TextButton(
                                    onClick = onSendEmailVerification,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("Verify", style = MaterialTheme.typography.labelSmall)
                                }
                                if (onCheckEmailVerified != null) {
                                    TextButton(
                                        onClick = onCheckEmailVerified,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("Check", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    // Edit Profile Button
                    Button(
                        onClick = { showEditProfileDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit Profile & Add Details".tr())
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val isVerified = user.isActuallyVerified
                        val statusText = when {
                            user.kycStatus == "RE_KYC_REQUIRED" -> "Re-KYC Verification Required".tr()
                            isVerified -> "KYC Verified Member".tr()
                            user.kycStatus == "PENDING" -> "KYC Under Admin Review".tr()
                            user.kycStatus == "REJECTED" -> "KYC Verification Rejected".tr()
                            else -> "KYC Verification Incomplete".tr()
                        }
                        val statusColor = when {
                            user.kycStatus == "RE_KYC_REQUIRED" -> MaterialTheme.colorScheme.error
                            isVerified -> MaterialTheme.colorScheme.secondary
                            user.kycStatus == "PENDING" -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.error
                        }
                        val statusIcon = when {
                            user.kycStatus == "RE_KYC_REQUIRED" -> Icons.Rounded.Warning
                            isVerified -> Icons.Rounded.Verified
                            user.kycStatus == "PENDING" -> Icons.Rounded.HourglassTop
                            else -> Icons.Rounded.Pending
                        }

                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor
                        )
                    }

                    if (!user.isActuallyVerified) {
                        if (user.kycRejectionReason.isNotBlank()) {
                            Text(
                                if (user.kycStatus == "RE_KYC_REQUIRED") "Admin Re-KYC Notice: ${user.kycRejectionReason}"
                                else "Rejection Reason: ${user.kycRejectionReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Button(
                            onClick = { showKycDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Badge, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    user.kycStatus == "RE_KYC_REQUIRED" -> "Complete Re-KYC Verification".tr()
                                    user.kycStatus == "PENDING" -> "Update KYC Submission".tr()
                                    else -> "Submit KYC Identity Proof".tr()
                                }
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Verified ID: ${user.kycDocumentType.ifBlank { "Government ID" }} (${user.maskedKycNumber})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { showKycDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Re-verify / Update ID".tr(), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            // In-App Notification Alerts
            Text("In-App Notification Alerts".tr(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    NotificationToggleRow(
                        title = "Booking Requests & Escrow Alerts".tr(),
                        subtitle = "Alert breakdown when item is booked or requested".tr(),
                        checked = alertsOnBooked,
                        onCheckedChange = {
                            alertsOnBooked = it
                            persistPrefs(booked = it)
                        }
                    )
                    HorizontalDivider()
                    NotificationToggleRow(
                        title = "Booking Approval & Pickup OTP".tr(),
                        subtitle = "Handover OTP alert when booking is approved".tr(),
                        checked = alertsOnApproved,
                        onCheckedChange = {
                            alertsOnApproved = it
                            persistPrefs(approved = it)
                        }
                    )
                    HorizontalDivider()
                    NotificationToggleRow(
                        title = "Delivery & Return OTP Updates".tr(),
                        subtitle = "Handover delivery confirmation & return OTP alert".tr(),
                        checked = alertsOnDelivered,
                        onCheckedChange = {
                            alertsOnDelivered = it
                            persistPrefs(delivered = it)
                        }
                    )
                    HorizontalDivider()
                    NotificationToggleRow(
                        title = "Decline & Refund Alerts".tr(),
                        subtitle = "Instant alert when booking is declined & refunded".tr(),
                        checked = alertsOnRejected,
                        onCheckedChange = {
                            alertsOnRejected = it
                            persistPrefs(rejected = it)
                        }
                    )
                    HorizontalDivider()
                    val context = LocalContext.current
                    var testSent by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Device Push Notifications".tr(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (DeviceNotificationHelper.hasNotificationPermission(context)) "Active & enabled on this Android device".tr()
                                else "Permission needed for heads-up alerts".tr(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (DeviceNotificationHelper.hasNotificationPermission(context)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                DeviceNotificationHelper.showDeviceNotification(
                                    context = context,
                                    title = "RentSphere Push Notifications Active",
                                    body = "Booking approvals, payment receipts, and return status updates will appear here.",
                                    eventType = "TEST"
                                )
                                testSent = true
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (testSent) "Sent!" else "Test Alert", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Theme Selection
            Text("Appearance".tr(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = listOf(
                    AppThemeMode.SYSTEM to "System".tr(),
                    AppThemeMode.LIGHT to "Light".tr(),
                    AppThemeMode.DARK to "Dark".tr()
                )
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = currentThemeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size)
                    ) { Text(label) }
                }
            }

            // About & Legal
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("RentSphere Native v1.0.0", fontWeight = FontWeight.SemiBold)
                    Text("Escrow Protection • Multi-Tier Logistics • Handover OTP", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Logout Action
            OutlinedButton(
                onClick = onLogout,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign Out of Account".tr())
            }

            // Danger Zone: Account Deletion
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Danger Zone".tr(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        "Permanently close your account, unpublish listings, scrub personal contact details, and revoke Firebase Auth login credentials. Financial ledgers, active disputes, and compliance audit references are lawfully retained where required.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "External deletion portal: https://rentsphere.in/account-deletion (or support@rentsphere.in)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showDeleteAccountDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Request Account Deletion".tr())
                    }
                }
            }
        }
    }

    // KYC Submission Dialog (Private UID-scoped upload + progress + server-verified submission)
    if (showKycDialog) {
        val kycContext = LocalContext.current
        val kycScope = rememberCoroutineScope()
        var docType by remember {
            mutableStateOf(
                when (user.kycDocumentType.trim()) {
                    "PAN Card" -> "PAN Card"
                    "Passport" -> "Passport"
                    "Driving License", "Driving Licence" -> "Driving Licence"
                    else -> "Aadhaar Card"
                }
            )
        }
        var docNumber by remember { mutableStateOf("") }
        var uploadedStoragePath by remember { mutableStateOf(user.kycDocumentStoragePath.ifBlank { user.kycDocumentImageUrl }) }
        var uploadedMimeType by remember { mutableStateOf("image/jpeg") }
        var uploadedSizeBytes by remember { mutableLongStateOf(0L) }
        var localPreviewUri by remember { mutableStateOf<Uri?>(null) }
        var isUploadingDoc by remember { mutableStateOf(false) }
        var uploadProgress by remember { mutableFloatStateOf(0f) }
        var isSubmittingKyc by remember { mutableStateOf(false) }
        var kycError by remember { mutableStateOf<String?>(null) }
        var showKycSourceSheet by remember { mutableStateOf(false) }
        var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
        val docTypes = listOf("Aadhaar Card", "PAN Card", "Passport", "Driving Licence")

        fun startPrivateKycUpload(uri: Uri) {
            kycScope.launch {
                isUploadingDoc = true
                uploadProgress = 0.05f
                kycError = null

                val uploadOutcome: Result<RentalRepository.KycUploadResult> = if (onUploadKycDocument != null) {
                    onUploadKycDocument(uri, docType) { pct ->
                        uploadProgress = pct.coerceIn(0f, 1f)
                    }
                } else if (onUploadImage != null) {
                    onUploadImage(uri, "kyc_documents").map { pathOrUrl ->
                        RentalRepository.KycUploadResult(
                            storagePath = pathOrUrl,
                            mimeType = "image/jpeg",
                            sizeBytes = 0L
                        )
                    }
                } else {
                    Result.failure(IllegalStateException("KYC upload service unavailable."))
                }

                uploadOutcome
                    .onSuccess { res ->
                        uploadedStoragePath = res.storagePath
                        uploadedMimeType = res.mimeType
                        uploadedSizeBytes = res.sizeBytes
                        localPreviewUri = uri
                        uploadProgress = 1f
                        kycError = null
                    }
                    .onFailure { err ->
                        // Never mark uploaded on failure
                        uploadedStoragePath = ""
                        localPreviewUri = null
                        uploadProgress = 0f
                        kycError = err.localizedMessage ?: "Failed to upload KYC document. Please retry."
                    }
                isUploadingDoc = false
            }
        }

        val kycCameraLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.TakePicture()
        ) { success ->
            val uri = pendingCameraUri
            if (success && uri != null) {
                startPrivateKycUpload(uri)
            }
        }

        val kycGalleryLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) {
                startPrivateKycUpload(uri)
            }
        }

        val kycPdfLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                startPrivateKycUpload(uri)
            }
        }

        if (showKycSourceSheet) {
            ModalBottomSheet(
                onDismissRequest = { showKycSourceSheet = false },
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Select KYC Document Source", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = {
                            showKycSourceSheet = false
                            try {
                                val uri = createTempImageUri(kycContext)
                                pendingCameraUri = uri
                                kycCameraLauncher.launch(uri)
                            } catch (e: Exception) {
                                kycError = "Unable to launch camera: ${e.localizedMessage}"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Take Photo with Camera")
                    }
                    OutlinedButton(
                        onClick = {
                            showKycSourceSheet = false
                            kycGalleryLauncher.launch("image/*")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Choose Image from Gallery (JPEG/PNG/WebP)")
                    }
                    OutlinedButton(
                        onClick = {
                            showKycSourceSheet = false
                            kycPdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Upload Official PDF Document (Max 5 MB)")
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        AlertDialog(
            onDismissRequest = {
                if (!isUploadingDoc && !isSubmittingKyc) showKycDialog = false
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Identity Verification (KYC)")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Submit official government ID to get KYC verified for borrowing and renting on RentSphere.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (user.maskedKycNumber.isNotBlank()) {
                        Text(
                            "Currently on file: ${user.kycDocumentType.ifBlank { "ID" }} (${user.maskedKycNumber}) • Status: ${user.kycStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text("Document Type", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        docTypes.forEachIndexed { index, type ->
                            SegmentedButton(
                                selected = docType == type,
                                enabled = !isUploadingDoc && !isSubmittingKyc,
                                onClick = { docType = type; kycError = null },
                                shape = SegmentedButtonDefaults.itemShape(index, docTypes.size)
                            ) {
                                Text(
                                    when (type) {
                                        "Driving Licence" -> "DL"
                                        else -> type.substringBefore(" ")
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = docNumber,
                        onValueChange = { docNumber = it; kycError = null },
                        enabled = !isSubmittingKyc,
                        label = { Text("$docType Number *") },
                        placeholder = {
                            Text(
                                when (docType) {
                                    "PAN Card" -> "e.g. ABCDE1234F"
                                    "Passport" -> "e.g. K1234567"
                                    "Driving Licence" -> "e.g. KA0120201234567"
                                    else -> "12-digit Aadhaar number"
                                }
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Private Document Proof (Image or PDF, max 5 MB) *", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(
                        onClick = { showKycSourceSheet = true },
                        enabled = !isUploadingDoc && !isSubmittingKyc && (onUploadKycDocument != null || onUploadImage != null),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isUploadingDoc) "Uploading privately (${(uploadProgress * 100).toInt()}%)..."
                            else if (uploadedStoragePath.isBlank()) "Upload $docType (Camera / Gallery / PDF)"
                            else "Upload New $docType File"
                        )
                    }

                    if (isUploadingDoc) {
                        LinearProgressIndicator(
                            progress = { uploadProgress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (uploadedStoragePath.isNotBlank() && !isUploadingDoc) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (uploadedMimeType == "application/pdf") Icons.Rounded.PictureAsPdf else Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Uploaded privately to your UID folder",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val sizeKb = if (uploadedSizeBytes > 0L) " • ${uploadedSizeBytes / 1024} KB" else ""
                                        Text(
                                            "$uploadedMimeType$sizeKb",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            uploadedStoragePath = ""
                                            localPreviewUri = null
                                            uploadedSizeBytes = 0L
                                        },
                                        enabled = !isSubmittingKyc
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove uploaded file", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                                if (localPreviewUri != null && uploadedMimeType != "application/pdf") {
                                    AsyncImage(
                                        model = localPreviewUri,
                                        contentDescription = "Uploaded KYC document preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                }
                            }
                        }
                    }

                    if (!kycError.isNullOrBlank()) {
                        Text(
                            kycError ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Text(
                        "Stored in private UID-scoped Cloud Storage with no public download links. Only the masked last 4 digits are kept for display.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val compact = docNumber.trim().replace(" ", "").uppercase()
                        val validFormat = when (docType) {
                            "Aadhaar Card" -> compact.replace("-", "").matches(Regex("^[0-9]{12}$"))
                            "PAN Card" -> compact.matches(Regex("^[A-Z]{5}[0-9]{4}[A-Z]{1}$"))
                            "Passport" -> compact.matches(Regex("^[A-Z0-9]{6,12}$"))
                            else -> compact.replace("-", "").length in 6..20
                        }
                        if (!validFormat) {
                            kycError = "Please enter a valid $docType number."
                            return@Button
                        }
                        val validPath = uploadedStoragePath.startsWith("kyc_documents/${user.uid}/") ||
                            uploadedStoragePath.startsWith("kyc/${user.uid}/") ||
                            uploadedStoragePath.startsWith("https://") ||
                            uploadedStoragePath.startsWith("http://127.0.0.1:") ||
                            uploadedStoragePath.startsWith("http://10.0.2.2:")
                        if (!validPath) {
                            kycError = "Please upload your $docType file to private Cloud Storage first."
                            return@Button
                        }

                        if (onSubmitKycResult != null) {
                            kycScope.launch {
                                isSubmittingKyc = true
                                kycError = null
                                onSubmitKycResult(
                                    docType,
                                    docNumber.trim(),
                                    uploadedStoragePath.trim(),
                                    uploadedMimeType,
                                    uploadedSizeBytes
                                )
                                    .onSuccess {
                                        showKycDialog = false
                                    }
                                    .onFailure { err ->
                                        // Keep dialog open so user sees exact failure and can retry
                                        kycError = err.localizedMessage ?: "Failed to submit KYC. Please retry."
                                    }
                                isSubmittingKyc = false
                            }
                        } else {
                            onSubmitKyc(docType, docNumber.trim(), uploadedStoragePath.trim())
                            showKycDialog = false
                        }
                    },
                    enabled = !isUploadingDoc && !isSubmittingKyc && docNumber.isNotBlank() && uploadedStoragePath.isNotBlank()
                ) {
                    if (isSubmittingKyc) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Submitting...")
                    } else {
                        Text("Submit for Verification")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isUploadingDoc && !isSubmittingKyc,
                    onClick = { showKycDialog = false }
                ) { Text("Cancel") }
            }
        )
    }

    // Set Current Location Dialog
    if (showLocationDialog) {
        var newCity by remember { mutableStateOf(user.city) }
        var newState by remember { mutableStateOf(user.state) }
        var pinCodeInput by remember { mutableStateOf("") }
        var detectedFromPin by remember { mutableStateOf<String?>(null) }
        val quickLocations = listOf(
            Triple("Bengaluru", "Karnataka", 12.9716 to 77.5946),
            Triple("Mumbai", "Maharashtra", 19.0760 to 72.8777),
            Triple("Delhi NCR", "Delhi", 28.6139 to 77.2090),
            Triple("Hyderabad", "Telangana", 17.3850 to 78.4867),
            Triple("Chennai", "Tamil Nadu", 13.0827 to 80.2707)
        )

        AlertDialog(
            onDismissRequest = { showLocationDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Set Current Location")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Setting your accurate location configures Hyper-Local (5km) and City-Wide (40km) rental search radius and courier delivery rates.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    // Auto-city PIN detector
                    OutlinedTextField(
                        value = pinCodeInput,
                        onValueChange = {
                            if (it.length <= 6 && it.all { c -> c.isDigit() }) {
                                pinCodeInput = it
                                if (it.length == 6) {
                                    val info = IndianPinCodeDirectory.lookup(it)
                                    if (info != null) {
                                        newCity = info.city
                                        newState = info.state
                                        detectedFromPin = "${info.city}, ${info.state}"
                                    }
                                } else {
                                    detectedFromPin = null
                                }
                            }
                        },
                        label = { Text("Area PIN Code (Auto-detects City)") },
                        placeholder = { Text("Enter 6 digits e.g. 560001, 110001, 400001") },
                        leadingIcon = { Icon(Icons.Rounded.PinDrop, null, tint = MaterialTheme.colorScheme.primary) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (detectedFromPin != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.LocationCity, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "📍 Auto-detected City: $detectedFromPin",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Text("Quick City Selection:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        quickLocations.take(3).forEachIndexed { index, triple ->
                            SegmentedButton(
                                selected = newCity.equals(triple.first, ignoreCase = true),
                                onClick = {
                                    newCity = triple.first
                                    newState = triple.second
                                    detectedFromPin = null
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, 3)
                            ) {
                                Text(triple.first.substringBefore(" "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = newCity,
                        onValueChange = { newCity = it },
                        label = { Text("City") },
                        placeholder = { Text("e.g. Pune, Jaipur, Kolkata") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = newState,
                        onValueChange = { newState = it },
                        label = { Text("State / Region") },
                        placeholder = { Text("e.g. Maharashtra, Rajasthan") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newCity.isNotBlank() && newState.isNotBlank()) {
                            val preset = quickLocations.find { it.first.equals(newCity, ignoreCase = true) }
                            val lat = preset?.third?.first ?: 12.9716
                            val lng = preset?.third?.second ?: 77.5946
                            onUpdateLocation(newCity, newState, lat, lng)
                            showLocationDialog = false
                        }
                    },
                    enabled = newCity.isNotBlank() && newState.isNotBlank()
                ) {
                    Text("Save Location")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Edit Profile & Add Details Dialog
    if (showEditProfileDialog) {
        var editName by remember { mutableStateOf(user.fullName) }
        var editPhone by remember { mutableStateOf(user.phoneNumber.ifBlank { if (!user.phoneOrEmail.contains("@")) user.phoneOrEmail else "" }) }
        var editEmail by remember { mutableStateOf(user.email.ifBlank { if (user.phoneOrEmail.contains("@")) user.phoneOrEmail else "" }) }
        var editCity by remember { mutableStateOf(user.city) }
        var editDistrict by remember { mutableStateOf(user.district) }
        var editState by remember { mutableStateOf(user.state) }
        var editPinCode by remember { mutableStateOf(user.pinCode) }
        var editAddress by remember { mutableStateOf(user.address) }
        var editBio by remember { mutableStateOf(user.bio) }
        var editPhotoUrl by remember { mutableStateOf(user.photoUrl) }
        var editError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Edit Profile & Details")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (editError != null) {
                        Text(editError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    // Avatar preview & upload
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (editPhotoUrl.isNotBlank()) {
                            AsyncImage(
                                model = editPhotoUrl,
                                contentDescription = "Profile Preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp).clip(CircleShape)
                            )
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            SingleImagePickerButton(
                                buttonText = if (editPhotoUrl.isBlank()) "Upload Profile Picture" else "Change Photo",
                                folder = "avatars",
                                onUploadImage = onUploadImage,
                                onImageUploaded = { editPhotoUrl = it }
                            )
                            if (editPhotoUrl.isNotBlank()) {
                                TextButton(
                                    onClick = { editPhotoUrl = "" },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text("Remove Photo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Full Name *") },
                        placeholder = { Text("Your name") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editPhone,
                        onValueChange = { editPhone = it },
                        label = { Text("Phone Number") },
                        placeholder = { Text("+91 9876543210") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editEmail,
                        onValueChange = { editEmail = it },
                        label = { Text("Email Address") },
                        placeholder = { Text("user@example.com") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editPinCode,
                        onValueChange = {
                            if (it.length <= 6 && it.all { c -> c.isDigit() }) {
                                editPinCode = it
                                if (it.length == 6) {
                                    IndianPinCodeDirectory.lookup(it)?.let { info ->
                                        editCity = info.city
                                        editDistrict = info.district
                                        editState = info.state
                                    }
                                }
                            }
                        },
                        label = { Text("Area PIN Code (Auto-fills City & State)") },
                        placeholder = { Text("e.g. 560001, 110001, 400001") },
                        leadingIcon = { Icon(Icons.Rounded.PinDrop, null, tint = MaterialTheme.colorScheme.primary) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editCity,
                            onValueChange = { editCity = it },
                            label = { Text("City *") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editState,
                            onValueChange = { editState = it },
                            label = { Text("State *") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = editAddress,
                        onValueChange = { editAddress = it },
                        label = { Text("Street Address / Area") },
                        placeholder = { Text("e.g. #42, 5th Cross, Indiranagar") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editBio,
                        onValueChange = { editBio = it },
                        label = { Text("About Me / Bio") },
                        placeholder = { Text("Brief bio or rental preferences...") },
                        maxLines = 3,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editName.isBlank()) {
                            editError = "Full name cannot be empty."
                            return@Button
                        }
                        if (editCity.isBlank() || editState.isBlank()) {
                            editError = "City and state are required."
                            return@Button
                        }
                        if (editPinCode.isNotBlank() && !editPinCode.trim().matches(Regex("^[1-9][0-9]{5}$"))) {
                            editError = "PIN code must be a valid 6-digit Indian PIN."
                            return@Button
                        }
                        if (onUpdateProfileWithPin != null) {
                            onUpdateProfileWithPin(
                                editName.trim(),
                                editPhone.trim(),
                                editEmail.trim(),
                                editCity.trim(),
                                editState.trim(),
                                editPinCode.trim(),
                                editDistrict.trim(),
                                editAddress.trim(),
                                editBio.trim(),
                                editPhotoUrl.trim()
                            )
                        } else {
                            onUpdateProfile(
                                editName.trim(),
                                editPhone.trim(),
                                editEmail.trim(),
                                editCity.trim(),
                                editState.trim(),
                                editAddress.trim(),
                                editBio.trim(),
                                editPhotoUrl.trim()
                            )
                        }
                        showEditProfileDialog = false
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save Changes")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Delete Account Confirmation Dialog
    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isDeletingAccount) showDeleteAccountDialog = false
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete RentSphere Account", color = MaterialTheme.colorScheme.error)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Confirm permanent closure of (${user.fullName}). Your Firebase Auth sign-in credentials will be deleted, your personal profile details scrubbed, and all active listings unpublished immediately.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "🔒 Lawful Retention Policy: In accordance with Indian tax, anti-fraud, and dispute regulations, historical booking records, payment/deposit ledgers, and compliance audit logs remain securely retained even after account deletion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "⚠️ Blocked if Obligations Exist: Accounts with ongoing rentals, unsettled deposits, or open disputes cannot be deleted until resolved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDeletingAccount = true
                        onDeleteAccount()
                        showDeleteAccountDialog = false
                        isDeletingAccount = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp),
                    enabled = !isDeletingAccount
                ) {
                    if (isDeletingAccount) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onError, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Deleting...")
                    } else {
                        Text("Yes, Delete Account")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteAccountDialog = false },
                    enabled = !isDeletingAccount
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun NotificationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
