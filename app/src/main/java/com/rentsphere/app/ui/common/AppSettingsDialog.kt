package com.rentsphere.app.ui.common

import android.net.Uri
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
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.LocalThemeMode
import com.rentsphere.app.util.DeviceNotificationHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsDialog(
    user: UserProfile,
    currentThemeMode: AppThemeMode = LocalThemeMode.current,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onSubmitKyc: (docType: String, docNumber: String, docUrl: String) -> Unit = { _, _, _ -> },
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onUpdateLocation: (city: String, state: String, lat: Double, lng: Double) -> Unit = { _, _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onDeleteAccount: () -> Unit = {},
    onDismiss: () -> Unit,
    onLogout: () -> Unit
) {
    var alertsOnBooked by remember { mutableStateOf(true) }
    var alertsOnApproved by remember { mutableStateOf(true) }
    var alertsOnDelivered by remember { mutableStateOf(true) }
    var alertsOnRejected by remember { mutableStateOf(true) }

    var showKycDialog by remember { mutableStateOf(false) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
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
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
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
                            label = { Text(user.role.getLocalizedLabel(LocalAppLanguage.current).substringBefore(" ")) }
                        )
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
                        val locText = if (user.address.isNotBlank()) "${user.address}, ${user.city}, ${user.state}" else "${user.city}, ${user.state}"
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
                    if (user.email.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Email, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${"Email".tr()}: ${user.email}", style = MaterialTheme.typography.bodySmall)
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
                                "Verified ID: ${user.kycDocumentType.ifBlank { "Government ID" }} (${user.kycDocumentNumber.take(4)}****)",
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
                        onCheckedChange = { alertsOnBooked = it }
                    )
                    HorizontalDivider()
                    NotificationToggleRow(
                        title = "Booking Approval & Pickup OTP".tr(),
                        subtitle = "Handover OTP alert when booking is approved".tr(),
                        checked = alertsOnApproved,
                        onCheckedChange = { alertsOnApproved = it }
                    )
                    HorizontalDivider()
                    NotificationToggleRow(
                        title = "Delivery & Return OTP Updates".tr(),
                        subtitle = "Handover delivery confirmation & return OTP alert".tr(),
                        checked = alertsOnDelivered,
                        onCheckedChange = { alertsOnDelivered = it }
                    )
                    HorizontalDivider()
                    NotificationToggleRow(
                        title = "Decline & Refund Alerts".tr(),
                        subtitle = "Instant alert when booking is declined & refunded".tr(),
                        checked = alertsOnRejected,
                        onCheckedChange = { alertsOnRejected = it }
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
                                    title = "RentSphere Alert: Handover Ready",
                                    body = "Your Pickup OTP is 4821. Present this to the owner upon receiving the asset.",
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
                        "Deactivate your RentSphere account and delist all items. Your account will become inactive and you will be signed out. Historical transactions and identity records remain securely archived for regulatory and security compliance.",
                        style = MaterialTheme.typography.bodySmall,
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
                        Text("Deactivate / Delete My Account".tr())
                    }
                }
            }
        }
    }

    // KYC Submission Dialog
    if (showKycDialog) {
        var docType by remember { mutableStateOf(user.kycDocumentType.ifBlank { "Aadhaar Card" }) }
        var docNumber by remember { mutableStateOf(user.kycDocumentNumber) }
        var docUrl by remember { mutableStateOf(user.kycDocumentImageUrl) }
        val docTypes = listOf("Aadhaar Card", "PAN Card", "Passport", "Driving License")

        AlertDialog(
            onDismissRequest = { showKycDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Identity Verification (KYC)")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Submit official government ID to get KYC verified for borrowing and renting on RentSphere.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Text("Document Type", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        docTypes.forEachIndexed { index, type ->
                            SegmentedButton(
                                selected = docType == type,
                                onClick = { docType = type },
                                shape = SegmentedButtonDefaults.itemShape(index, docTypes.size)
                            ) {
                                Text(type.substringBefore(" "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = docNumber,
                        onValueChange = { docNumber = it },
                        label = { Text("$docType Number") },
                        placeholder = { Text("e.g. 1234-5678-9012") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Document Photo / Scan Proof", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SingleImagePickerButton(
                        buttonText = if (docUrl.isBlank()) "Upload ID Photo from Device" else "Replace ID Photo",
                        folder = "kyc_documents",
                        onUploadImage = onUploadImage,
                        onImageUploaded = { docUrl = it }
                    )

                    if (docUrl.isNotBlank()) {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = docUrl,
                                    contentDescription = "KYC Document Preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { docUrl = "" },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove photo", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = docUrl,
                        onValueChange = { docUrl = it },
                        label = { Text("Or Image Link (HTTPS)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        "🔒 Your sensitive credentials are encrypted and visible only to Platform Administrators during verification.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (docNumber.isNotBlank()) {
                            onSubmitKyc(docType, docNumber, docUrl)
                            showKycDialog = false
                        }
                    },
                    enabled = docNumber.isNotBlank()
                ) {
                    Text("Submit for Verification")
                }
            },
            dismissButton = {
                TextButton(onClick = { showKycDialog = false }) { Text("Cancel") }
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
        var editState by remember { mutableStateOf(user.state) }
        var editPinCode by remember { mutableStateOf("") }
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
                    Text("Deactivate Account", color = MaterialTheme.colorScheme.error)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Are you sure you want to delete/deactivate your account (${user.fullName})? Your account will become inactive immediately, your listings will be delisted, and you will be logged out.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "🔒 Security & Legal Notice: In accordance with financial regulations, anti-fraud policies, and platform safety rules, your transaction records and identity history will remain securely archived for security audit and dispute resolution.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "⚠️ Note: Accounts with active ongoing rentals or unresolved disputes cannot be deactivated until rentals are completed.",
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
                        Text("Deactivating...")
                    } else {
                        Text("Yes, Deactivate Account")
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
