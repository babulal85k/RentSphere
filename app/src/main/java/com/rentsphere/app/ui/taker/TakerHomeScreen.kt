package com.rentsphere.app.ui.taker

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.AppSettingsDialog
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.AppStrings
import com.rentsphere.app.ui.common.BookingLifecycleMapper
import com.rentsphere.app.ui.common.BookingLifecycleStepper
import com.rentsphere.app.ui.common.DisputeCentreDialog
import com.rentsphere.app.ui.common.HelpSupportDialog
import com.rentsphere.app.ui.common.ItemReviewsDialog
import com.rentsphere.app.ui.common.LocalAppLanguage
import com.rentsphere.app.ui.common.NotificationHistoryDialog
import com.rentsphere.app.ui.common.RentSphereEmptyState
import com.rentsphere.app.ui.common.RentSphereStatusPill
import com.rentsphere.app.ui.common.SingleImagePickerButton
import com.rentsphere.app.ui.common.StatusTone
import com.rentsphere.app.ui.common.TopBarLanguageToggle
import com.rentsphere.app.ui.common.getLocalizedName
import com.rentsphere.app.ui.common.getLocalizedTitle
import com.rentsphere.app.ui.common.tr
import com.rentsphere.app.ui.theme.RentSphereSpacing
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.ui.theme.TertiaryLight
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
@Composable
internal fun TakerBookingCard(
    booking: BookingRequest,
    onOpenDetails: () -> Unit = {},
    onExtend: (extraDays: Int) -> Unit,
    onRequestEarlyReturn: (notes: String, proofUrl: String?) -> Unit,
    onRequestRecentPhoto: () -> Unit,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    observeReturnRequestsForBooking: (String) -> kotlinx.coroutines.flow.Flow<List<ReturnRequestRecord>> = { kotlinx.coroutines.flow.flowOf(emptyList()) },
    onGenerateHandoverChallenge: (suspend (bookingId: String) -> Result<Map<String, Any>>)? = null,
    onGenerateReturnChallenge: (suspend (returnRequestId: String) -> Result<Map<String, Any>>)? = null,
    onWriteReview: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    var showExtendDialog by remember { mutableStateOf(false) }
    var showEarlyReturnDialog by remember { mutableStateOf(false) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }

    var pickupChallengeData by remember(booking.id) { mutableStateOf<Map<String, Any>?>(null) }
    var pickupChallengeLoading by remember(booking.id) { mutableStateOf(false) }
    var pickupChallengeError by remember(booking.id) { mutableStateOf<String?>(null) }

    var returnChallengeData by remember(booking.id) { mutableStateOf<Map<String, Any>?>(null) }
    var returnChallengeLoading by remember(booking.id) { mutableStateOf(false) }
    var returnChallengeError by remember(booking.id) { mutableStateOf<String?>(null) }

    val returnRequests by remember(booking.id) {
        observeReturnRequestsForBooking(booking.id)
    }.collectAsState(initial = emptyList())

    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails)
    ) {
        val curLang = LocalAppLanguage.current
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    booking.itemTitle,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (booking.isEarlyReturnRequested) {
                    RentSphereStatusPill(text = "Early Return".tr(), tone = StatusTone.WARNING)
                }
                RentSphereStatusPill(
                    text = booking.status.getLocalizedTitle(curLang),
                    tone = BookingLifecycleMapper.statusTone(booking.status)
                )
            }

            // Authoritative backend-driven booking lifecycle stepper
            BookingLifecycleStepper(status = booking.status)

            Text(
                "${"Duration".tr()}: ${booking.totalEffectiveDays} ${"days".tr()} (${booking.selectedScope.getLocalizedTitle(curLang)}) • Qty: ${booking.quantity}" +
                        if (booking.startDateDelayDays > 0) " • +${booking.startDateDelayDays}d" else "",
                style = MaterialTheme.typography.bodySmall
            )

            if (booking.isCashOnDelivery) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SuccessGreen.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (curLang == AppLanguage.HINDI) "कैश ऑन डिलीवरी: हैंडओवर पर होस्ट को नकद या यूपीआई द्वारा ₹${booking.grandTotalInr} का भुगतान करें"
                            else "Cash on Delivery: Pay ₹${booking.grandTotalInr} in cash or UPI to host upon handover",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SuccessGreen
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Online Payment (${booking.paymentStatus}) • Total ₹${booking.grandTotalInr} (Deposit tracked separately)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Date, Time & Remaining Time Badge Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (booking.status == BookingStatus.ACTIVE_IN_USE) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Booked on".tr()}: ${booking.formattedBookingDate}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Start".tr()}: ${booking.formattedStartDate}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.EventAvailable, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Due Date".tr()}: ${booking.formattedEndDate}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (booking.status == BookingStatus.ACTIVE_IN_USE) {
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Timer, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${"Remaining".tr()}: ${booking.remainingTimeText()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = TertiaryLight
                            )
                        }
                        LinearProgressIndicator(
                            progress = { booking.progressFraction() },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }

            // Logistics / Tracking Info
            booking.deliveryPartner?.let { partner ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocalShipping, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${partner.getLocalizedName(curLang)} • ${"Tracking".tr()}: ${booking.trackingNumber ?: "Awaiting Dispatch".tr()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Recent Asset Condition Photo / Request Section
            if (!booking.recentConditionImageUrl.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { previewImageUrl = booking.recentConditionImageUrl }
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = booking.recentConditionImageUrl,
                            contentDescription = "Recent condition",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Verified, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Recent Asset Condition Photo".tr(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                            Text("Tap to inspect current physical condition".tr(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else if (booking.isRecentPhotoRequested) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Recent condition photo requested from owner (Awaiting upload)".tr(),
                        style = MaterialTheme.typography.labelSmall,
                        color = TertiaryLight,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (booking.status == BookingStatus.PENDING_APPROVAL || booking.status == BookingStatus.APPROVED_AWAITING_PICKUP) {
                OutlinedButton(
                    onClick = onRequestRecentPhoto,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ask for Recent Image of Item".tr(), style = MaterialTheme.typography.labelSmall)
                }
            }

            // Handover Challenge & Actions
            when (booking.status) {
                BookingStatus.APPROVED_AWAITING_PICKUP,
                BookingStatus.READY_FOR_HANDOVER -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Secure Pickup Verification".tr(),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp
                                    )
                                    Text(
                                        "Generate a 15-minute one-time OTP & QR challenge at physical handover. Never stored in readable documents.".tr(),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            pickupChallengeData?.let { challenge ->
                                val otp = challenge["customerOtp"]?.toString().orEmpty()
                                val qrToken = challenge["qrToken"]?.toString().orEmpty()
                                val expiresAt = (challenge["expiresAt"] as? Number)?.toLong() ?: 0L
                                val expLabel = if (expiresAt > 0L) {
                                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(expiresAt))
                                } else ""
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            "${"Pickup Handover OTP".tr()}: $otp",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 18.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (qrToken.isNotBlank()) {
                                            Text(
                                                "QR Token: $qrToken",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        if (expLabel.isNotBlank()) {
                                            Text(
                                                "Valid until $expLabel (single-use, attempt-limited)".tr(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            pickupChallengeError?.let { err ->
                                Text(
                                    err,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            Button(
                                onClick = {
                                    if (onGenerateHandoverChallenge != null && !pickupChallengeLoading) {
                                        pickupChallengeLoading = true
                                        pickupChallengeError = null
                                        coroutineScope.launch {
                                            onGenerateHandoverChallenge(booking.id).onSuccess { data ->
                                                pickupChallengeData = data
                                            }.onFailure { e ->
                                                pickupChallengeError = e.localizedMessage ?: "Failed to generate pickup OTP."
                                            }
                                            pickupChallengeLoading = false
                                        }
                                    }
                                },
                                enabled = onGenerateHandoverChallenge != null && !pickupChallengeLoading,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (pickupChallengeLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    if (pickupChallengeData == null) "Generate Pickup OTP & QR".tr()
                                    else "Regenerate Pickup OTP & QR".tr()
                                )
                            }

                            Text(
                                "The rental clock will strictly start upon verified physical handover.".tr(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                BookingStatus.ACTIVE_IN_USE -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Rental Due Countdown banner
                            if (booking.isOverdue) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "OVERDUE • Return immediately to prevent additional late fees".tr(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "${"Due".tr()}: ${booking.formattedEndDate}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        booking.remainingTimeText(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (booking.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        booking.returnMethod.replace('_', ' '),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            val activeReturnReq = returnRequests.firstOrNull()
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.LockClock, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Return Handover Verification".tr(), fontWeight = FontWeight.Bold)
                                        Text(
                                            if (activeReturnReq != null) "Generate a temporary return OTP when handing the item back.".tr()
                                            else "Request a return when ready to generate a return OTP & QR challenge.".tr(),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }

                                returnChallengeData?.let { challenge ->
                                    val otp = challenge["customerReturnOtp"]?.toString().orEmpty()
                                    val qrToken = challenge["qrToken"]?.toString().orEmpty()
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                "${"Return Handover OTP".tr()}: $otp",
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                            if (qrToken.isNotBlank()) {
                                                Text("QR Token: $qrToken", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }

                                returnChallengeError?.let { err ->
                                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }

                                if (activeReturnReq != null && onGenerateReturnChallenge != null) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!returnChallengeLoading) {
                                                returnChallengeLoading = true
                                                returnChallengeError = null
                                                coroutineScope.launch {
                                                    onGenerateReturnChallenge(activeReturnReq.id).onSuccess { data ->
                                                        returnChallengeData = data
                                                    }.onFailure { e ->
                                                        returnChallengeError = e.localizedMessage ?: "Failed to generate return OTP."
                                                    }
                                                    returnChallengeLoading = false
                                                }
                                            }
                                        },
                                        enabled = !returnChallengeLoading,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (returnChallengeData == null) "Generate Return OTP & QR".tr() else "Regenerate Return OTP & QR".tr())
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showExtendDialog = true },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("+ Extend".tr())
                                }

                                if (!booking.isEarlyReturnRequested) {
                                    Button(
                                        onClick = { showEarlyReturnDialog = true },
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Return Early".tr())
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = { showEarlyReturnDialog = true },
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Early Return Active".tr())
                                    }
                                }
                            }

                            if (booking.isEarlyReturnRequested) {
                                Text(
                                    "Return request submitted. Verify return handover with the owner or partner to trigger inspection & ₹${booking.refundableDepositInr} deposit settlement.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                if (booking.earlyReturnNotes.isNotBlank()) {
                                    Text("Notes: ${booking.earlyReturnNotes}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                BookingStatus.COMPLETED, BookingStatus.COMPLETED_RETURNED -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Rental completed & deposit settlement processed.".tr(), color = SuccessGreen, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                "How was your experience with ${booking.itemTitle}? Leave a review to help the community.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(
                                onClick = onWriteReview,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Write Review & Rate Item".tr())
                            }
                        }
                    }
                }
                BookingStatus.PENDING_PAYMENT, BookingStatus.PAYMENT_FAILED -> {
                    OutlinedButton(
                        onClick = onOpenDetails,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Complete / Verify Payment Before Reservation Expiry")
                    }
                }
                BookingStatus.DECLINED -> {
                    Text(
                        "Declined: ${booking.declineReason.ifBlank { "Owner unavailable" }}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                else -> Unit
            }

            OutlinedButton(
                onClick = onOpenDetails,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Timeline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("View Details, Timeline & Deposit Status", style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    // Extend Duration Dialog
    if (showExtendDialog) {
        var extraDays by remember { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { showExtendDialog = false },
            title = { Text("Extend Rental Duration") },
            text = {
                Column {
                    Text("Need more time with ${booking.itemTitle}?")
                    Spacer(Modifier.height(12.dp))
                    Text("Additional Duration: +$extraDays Days", fontWeight = FontWeight.Bold)
                    Slider(
                        value = extraDays.toFloat(),
                        onValueChange = { extraDays = it.toInt() },
                        valueRange = 1f..7f,
                        steps = 5
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onExtend(extraDays)
                        showExtendDialog = false
                    }
                ) { Text("Confirm Extension") }
            },
            dismissButton = {
                TextButton(onClick = { showExtendDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Early Return Dialog
    if (showEarlyReturnDialog) {
        var notes by remember { mutableStateOf(booking.earlyReturnNotes) }
        var proofUrl by remember { mutableStateOf(booking.returnProofImageUrl ?: "") }

        AlertDialog(
            onDismissRequest = { showEarlyReturnDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FastForward, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Request Return Handover")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Submit a return request for \"${booking.itemTitle}\". A server-verified return challenge will be issued once scheduled.",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Return reason / notes (optional)") },
                        placeholder = { Text("e.g. Project concluded early") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Condition Photo Proof", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SingleImagePickerButton(
                        buttonText = if (proofUrl.isBlank()) "Upload Return Photo from Device" else "Replace Photo",
                        folder = "return_proofs",
                        onUploadImage = onUploadImage,
                        onImageUploaded = { proofUrl = it }
                    )

                    if (proofUrl.isNotBlank()) {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = proofUrl,
                                    contentDescription = "Return photo preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { proofUrl = "" },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove photo", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = proofUrl,
                        onValueChange = { proofUrl = it },
                        label = { Text("Or Image Link (HTTPS)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRequestEarlyReturn(notes, proofUrl.ifBlank { null })
                        showEarlyReturnDialog = false
                    }
                ) {
                    Text("Confirm Early Return")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEarlyReturnDialog = false }) { Text("Close") }
            }
        )
    }

    // Photo Preview Dialog
    previewImageUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { previewImageUrl = null },
            title = { Text("Asset Condition Photo") },
            text = {
                AsyncImage(
                    model = url,
                    contentDescription = "Condition preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            },
            confirmButton = {
                TextButton(onClick = { previewImageUrl = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun RentalItemCard(
    item: RentalItem,
    activeScope: GeoScope,
    serviceability: ProductServiceability = ProductServiceability(),
    onItemClick: () -> Unit,
    onRentClick: () -> Unit,
    onReviewsClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onItemClick)
    ) {
        Column {
            // Asset Image Carousel or Multi-Image Strip
            val allImages = item.allDisplayImages()
            var selectedImageIndex by remember { mutableIntStateOf(0) }

            if (allImages.isNotEmpty()) {
                val currentImage = allImages.getOrElse(selectedImageIndex) { allImages.first() }
                Box(modifier = Modifier.fillMaxWidth().height(196.dp)) {
                    AsyncImage(
                        model = currentImage,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )

                    // Floating Rating Pill (top-right)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clickable(onClick = onReviewsClick)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(14.dp))
                            Text(
                                "${item.rating}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "(${item.reviewCount})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Photo count badge
                    if (allImages.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                        ) {
                            Text(
                                "${selectedImageIndex + 1}/${allImages.size} Photos",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Multiple Images Thumbnails Strip
                if (allImages.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(items = allImages) { imgUrl: String ->
                            val isSelected = allImages.indexOf(imgUrl) == selectedImageIndex
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    if (isSelected) 2.dp else 1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                AsyncImage(
                                    model = imgUrl,
                                    contentDescription = "Item thumbnail",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clickable { selectedImageIndex = allImages.indexOf(imgUrl) }
                                )
                            }
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(16.dp)) {
                // Category & Reach Pills
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RentSphereStatusPill(text = item.category, tone = StatusTone.PRIMARY)
                    RentSphereStatusPill(text = "Up to ${item.maxSupportedScope.title}", tone = StatusTone.NEUTRAL)
                    if (allImages.isEmpty()) {
                        Spacer(Modifier.weight(1f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(onClick = onReviewsClick)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("${item.rating} (${item.reviewCount})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Inventory & Rental Duration Limits Strip
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val availQty = if (serviceability.availableQuantity > 0) serviceability.availableQuantity else item.usableStock
                    RentSphereStatusPill(
                        text = when {
                            availQty <= 0 -> "Out of Stock"
                            availQty == 1 -> "Only 1 unit left"
                            else -> "$availQty available"
                        },
                        tone = when {
                            availQty <= 0 -> StatusTone.ERROR
                            availQty == 1 -> StatusTone.WARNING
                            else -> StatusTone.SUCCESS
                        }
                    )

                    val minH = item.rentalSettings?.minimumDurationHours ?: 24
                    val maxD = (item.rentalSettings?.maximumDurationHours ?: 720) / 24
                    RentSphereStatusPill(
                        text = "Min ${minH}h • Max ${maxD}d",
                        tone = StatusTone.NEUTRAL
                    )
                }

                // Serviceability Status Banner
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        when (serviceability.status) {
                            ServiceabilityStatus.DELIVERABLE -> SuccessGreen.copy(alpha = 0.35f)
                            ServiceabilityStatus.PICKUP_ONLY -> TertiaryLight.copy(alpha = 0.35f)
                            ServiceabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                            ServiceabilityStatus.UNKNOWN -> MaterialTheme.colorScheme.outline
                        }
                    ),
                    color = when (serviceability.status) {
                        ServiceabilityStatus.DELIVERABLE -> SuccessGreen.copy(alpha = 0.08f)
                        ServiceabilityStatus.PICKUP_ONLY -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                        ServiceabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                        ServiceabilityStatus.UNKNOWN -> MaterialTheme.colorScheme.background
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (serviceability.status) {
                                ServiceabilityStatus.DELIVERABLE -> Icons.Rounded.LocalShipping
                                ServiceabilityStatus.PICKUP_ONLY -> Icons.Rounded.Storefront
                                ServiceabilityStatus.UNAVAILABLE -> Icons.Rounded.Block
                                ServiceabilityStatus.UNKNOWN -> Icons.Rounded.Info
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = when (serviceability.status) {
                                ServiceabilityStatus.DELIVERABLE -> SuccessGreen
                                ServiceabilityStatus.PICKUP_ONLY -> MaterialTheme.colorScheme.tertiary
                                ServiceabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
                                ServiceabilityStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = serviceability.reason.ifBlank { serviceability.status.label },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                val distNote = if (serviceability.straightLineDistanceKm != null) {
                    " • ~${"%.1f".format(java.util.Locale.US, serviceability.straightLineDistanceKm)} km"
                } else {
                    ""
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    Text(
                        "${item.ownerName} • ${item.city}, ${item.state}$distNote",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val curLang = LocalAppLanguage.current
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "₹${item.dailyRateInr}${"/day".tr()}",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            "${"Deposit".tr()}: ₹${item.securityDepositInr} • ${activeScope.getLocalizedTitle(curLang)}: ₹${activeScope.logisticsFeeInr}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = onRentClick,
                        enabled = item.isStockAvailable,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.heightIn(min = RentSphereSpacing.minTouchTarget)
                    ) {
                        Text(
                            if (item.isStockAvailable) "Rent Now".tr() else "Out of Stock".tr(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
