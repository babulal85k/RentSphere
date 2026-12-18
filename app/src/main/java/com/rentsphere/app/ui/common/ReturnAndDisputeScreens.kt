package com.rentsphere.app.ui.common

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.theme.SuccessGreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private fun formatPaiseRupees(paise: Long): String {
    val rupees = paise / 100
    return "₹$rupees"
}

/**
 * Shared Dispute Centre dialog for Borrowers, Owners, and Admins.
 * Displays active and resolved disputes, immutable evidence logs, opposing-party responses,
 * and actions to submit additional photo/note evidence or create a new dispute.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisputeCentreDialog(
    currentUid: String,
    disputes: List<DisputeRecord>,
    bookings: List<BookingRequest>,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onCreateDispute: (suspend (bookingId: String, category: String, reason: String, description: String, disputedAmountPaise: Long, evidenceImages: List<String>) -> Result<Map<String, Any>>),
    onSubmitEvidence: (suspend (disputeId: String, notes: String, evidenceImages: List<String>) -> Result<Map<String, Any>>),
    onRespondToDispute: (suspend (disputeId: String, response: String, evidenceImages: List<String>) -> Result<Map<String, Any>>),
    initialBookingForNewDispute: BookingRequest? = null,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var showCreateForBooking by remember { mutableStateOf(initialBookingForNewDispute) }
    var activeEvidenceDispute by remember { mutableStateOf<DisputeRecord?>(null) }
    var activeResponseDispute by remember { mutableStateOf<DisputeRecord?>(null) }

    val eligibleBookingsForDispute = remember(bookings, disputes) {
        val openBookingIds = disputes.filter { it.status != "RESOLVED" }.map { it.bookingId }.toSet()
        bookings.filter { b ->
            b.id !in openBookingIds && b.status in listOf(
                BookingStatus.ACTIVE_IN_USE,
                BookingStatus.RETURN_REQUESTED,
                BookingStatus.RETURN_SCHEDULED,
                BookingStatus.RETURN_IN_TRANSIT,
                BookingStatus.RETURN_RECEIVED,
                BookingStatus.RETURN_INSPECTION_PENDING,
                BookingStatus.RETURN_INSPECTED,
                BookingStatus.DEPOSIT_SETTLEMENT_PENDING
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Column {
                            Text("Dispute & Claim Centre", fontWeight = FontWeight.Bold)
                            Text("${disputes.size} total • Deposits locked while unresolved", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (eligibleBookingsForDispute.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Open a Booking Dispute", fontWeight = FontWeight.Bold)
                            Text(
                                "Contest damage claims, missing parts, overdue attribution, or item issues. Disputed deposits cannot be deducted without admin arbitration.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(eligibleBookingsForDispute, key = { it.id }) { eligible ->
                                    FilledTonalButton(onClick = { showCreateForBooking = eligible }) {
                                        Text("${eligible.itemTitle.take(18)} (${eligible.status.displayTitle})")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (disputes.isEmpty()) {
                item {
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(24.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("No Disputes Recorded", fontWeight = FontWeight.Bold)
                            Text("Disputes raised by either party and their admin arbitration records will appear here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                items(disputes, key = { it.id }) { dsp ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (dsp.status == "RESOLVED") MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    dsp.itemTitle.ifBlank { "Booking #${dsp.bookingId.take(8)}" },
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                AssistChip(onClick = {}, label = { Text(dsp.status) })
                            }
                            Text("Category: ${dsp.category} • Disputed: ${formatPaiseRupees(dsp.disputedAmountPaise)} • ${dsp.formattedDate}", style = MaterialTheme.typography.labelSmall)
                            Text("Reason: ${dsp.reason}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            if (dsp.description.isNotBlank() && dsp.description != dsp.reason) {
                                Text(dsp.description, style = MaterialTheme.typography.bodySmall)
                            }
                            if (dsp.borrowerResponse.isNotBlank()) {
                                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
                                    Text("Borrower Response: ${dsp.borrowerResponse}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                                }
                            }
                            if (dsp.ownerResponse.isNotBlank()) {
                                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
                                    Text("Owner Response: ${dsp.ownerResponse}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                                }
                            }
                            if (dsp.evidenceImages.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(dsp.evidenceImages) { img ->
                                        AsyncImage(
                                            model = img,
                                            contentDescription = null,
                                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                }
                            }
                            if (dsp.evidenceEntries.isNotEmpty()) {
                                Text("Evidence Trail (${dsp.evidenceEntries.size}):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                dsp.evidenceEntries.forEach { ev ->
                                    Text("• [${ev.submittedByRole}] ${ev.notes} (${ev.evidenceImages.size} photo(s))", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (dsp.status == "RESOLVED") {
                                Surface(shape = RoundedCornerShape(8.dp), color = SuccessGreen.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Resolution: ${dsp.resolutionDecision}", fontWeight = FontWeight.Bold, color = SuccessGreen, style = MaterialTheme.typography.labelMedium)
                                        Text(
                                            "Approved Deduction: ${formatPaiseRupees(dsp.approvedDeductionPaise)} • Refund Eligible: ${formatPaiseRupees(dsp.refundToBorrowerPaise)}",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                        if (dsp.resolutionSummary.isNotBlank()) {
                                            Text(dsp.resolutionSummary, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { activeEvidenceDispute = dsp },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Add Evidence")
                                    }
                                    if (dsp.raisedByUid != currentUid) {
                                        Button(
                                            onClick = { activeResponseDispute = dsp },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text("Respond")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    showCreateForBooking?.let { booking ->
        CreateDisputeDialog(
            booking = booking,
            onUploadImage = onUploadImage,
            onSubmit = { cat, reason, desc, amtPaise, imgs ->
                onCreateDispute(booking.id, cat, reason, desc, amtPaise, imgs)
            },
            onDismiss = { showCreateForBooking = null }
        )
    }

    activeEvidenceDispute?.let { dsp ->
        var notes by remember { mutableStateOf("") }
        val uploadedImgs = remember { mutableStateListOf<String>() }
        var isSubmitting by remember { mutableStateOf(false) }
        var errMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isSubmitting) activeEvidenceDispute = null },
            title = { Text("Add Dispute Evidence") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Evidence Description *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MultipleImagePickerButton(
                        buttonText = "Upload Photos (${uploadedImgs.size})",
                        folder = "dispute_evidence",
                        onUploadImage = onUploadImage,
                        onImagesUploaded = { urls -> urls.forEach { if (!uploadedImgs.contains(it)) uploadedImgs.add(it) } }
                    )
                    errMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSubmitting = true
                        errMsg = null
                        scope.launch {
                            onSubmitEvidence(dsp.id, notes.trim(), uploadedImgs.toList())
                                .onSuccess { activeEvidenceDispute = null }
                                .onFailure { errMsg = it.localizedMessage ?: "Failed to add evidence" }
                            isSubmitting = false
                        }
                    },
                    enabled = notes.isNotBlank() && !isSubmitting
                ) { Text(if (isSubmitting) "Submitting..." else "Submit") }
            },
            dismissButton = {
                TextButton(onClick = { activeEvidenceDispute = null }, enabled = !isSubmitting) { Text("Cancel") }
            }
        )
    }

    activeResponseDispute?.let { dsp ->
        var respText by remember { mutableStateOf("") }
        val uploadedImgs = remember { mutableStateListOf<String>() }
        var isSubmitting by remember { mutableStateOf(false) }
        var errMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isSubmitting) activeResponseDispute = null },
            title = { Text("Formal Dispute Response") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = respText,
                        onValueChange = { respText = it },
                        label = { Text("Your Response *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MultipleImagePickerButton(
                        buttonText = "Attach Supporting Photos (${uploadedImgs.size})",
                        folder = "dispute_evidence",
                        onUploadImage = onUploadImage,
                        onImagesUploaded = { urls -> urls.forEach { if (!uploadedImgs.contains(it)) uploadedImgs.add(it) } }
                    )
                    errMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSubmitting = true
                        errMsg = null
                        scope.launch {
                            onRespondToDispute(dsp.id, respText.trim(), uploadedImgs.toList())
                                .onSuccess { activeResponseDispute = null }
                                .onFailure { errMsg = it.localizedMessage ?: "Failed to submit response" }
                            isSubmitting = false
                        }
                    },
                    enabled = respText.isNotBlank() && !isSubmitting
                ) { Text(if (isSubmitting) "Sending..." else "Send Response") }
            },
            dismissButton = {
                TextButton(onClick = { activeResponseDispute = null }, enabled = !isSubmitting) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun CreateDisputeDialog(
    booking: BookingRequest,
    initialAmountPaise: Long = (booking.refundableDepositInr.coerceAtLeast(0)) * 100L,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onSubmit: suspend (category: String, reason: String, description: String, disputedAmountPaise: Long, evidenceImages: List<String>) -> Result<Map<String, Any>>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val categories = listOf("DAMAGE_CLAIM", "MISSING_PARTS", "LATE_FEE", "ITEM_NOT_AS_DESCRIBED", "RETURN_DELAY", "OTHER")
    var category by remember { mutableStateOf(categories.first()) }
    var reason by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var disputedRupees by remember { mutableStateOf((initialAmountPaise / 100L).toString()) }
    val photos = remember { mutableStateListOf<String>() }
    var isSubmitting by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("Open Dispute: ${booking.itemTitle}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Deposit Cap: ₹${booking.refundableDepositInr}. Automatic deposit deduction pauses until arbitration.", style = MaterialTheme.typography.labelSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.replace('_', ' '), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Summary Reason *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = disputedRupees,
                    onValueChange = { if (it.all(Char::isDigit)) disputedRupees = it },
                    label = { Text("Disputed Amount (₹, max ${booking.refundableDepositInr})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Detailed Explanation") },
                    modifier = Modifier.fillMaxWidth()
                )
                MultipleImagePickerButton(
                    buttonText = "Upload Dispute Evidence (${photos.size})",
                    folder = "dispute_evidence",
                    onUploadImage = onUploadImage,
                    onImagesUploaded = { urls -> urls.forEach { if (!photos.contains(it)) photos.add(it) } }
                )
                errMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amtPaise = (disputedRupees.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 100L
                    isSubmitting = true
                    errMsg = null
                    scope.launch {
                        onSubmit(category, reason.trim(), description.trim(), amtPaise, photos.toList())
                            .onSuccess { onDismiss() }
                            .onFailure { errMsg = it.localizedMessage ?: "Failed to open dispute." }
                        isSubmitting = false
                    }
                },
                enabled = reason.isNotBlank() && !isSubmitting
            ) { Text(if (isSubmitting) "Opening..." else "Open Dispute") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) { Text("Cancel") }
        }
    )
}

/**
 * Full Owner Return & Inspection Workflow dialog:
 * - Approve pending return request
 * - Schedule pickup/drop-off window
 * - Confirm physical return receipt (Return OTP + QR Token)
 * - Submit persistent return inspection (before vs after condition, missing parts, damage claim & photos)
 * - Settle security deposit via backend settlement engine (respecting active dispute locks)
 */
@Composable
fun OwnerReturnWorkflowDialog(
    booking: BookingRequest,
    observeReturnRequests: (String) -> Flow<List<ReturnRequestRecord>> = { flowOf(emptyList()) },
    observeInspection: (String) -> Flow<ReturnInspectionRecord?> = { flowOf(null) },
    observeDeposit: (String) -> Flow<SecurityDepositRecord?> = { flowOf(null) },
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onApproveReturnRequest: suspend (returnRequestId: String) -> Result<Map<String, Any>>,
    onScheduleReturn: suspend (returnRequestId: String, scheduledTimestamp: Long) -> Result<Map<String, Any>>,
    onConfirmReturnReceipt: suspend (returnRequestId: String, qrToken: String, enteredOtp: String) -> Result<Map<String, Any>>,
    onSubmitReturnInspection: suspend (returnRequestId: String, condition: String, missingAccessories: List<String>, evidenceImages: List<String>, vendorNotes: String, claimAmountPaise: Long) -> Result<Map<String, Any>>,
    onSettleSecurityDeposit: suspend (bookingId: String) -> Result<Map<String, Any>>,
    onOpenDispute: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val returnRequests by remember(booking.id) { observeReturnRequests(booking.id) }.collectAsState(initial = emptyList())
    val inspection by remember(booking.id) { observeInspection(booking.id) }.collectAsState(initial = null)
    val deposit by remember(booking.id) { observeDeposit(booking.id) }.collectAsState(initial = null)

    val latestReq = returnRequests.firstOrNull()
    var returnOtpInput by remember { mutableStateOf("") }
    var returnQrInput by remember { mutableStateOf("") }

    val inspectionConditions = listOf("same_condition", "normal_wear", "minor_damage", "major_damage", "missing_parts")
    var selectedCondition by remember { mutableStateOf("same_condition") }
    var missingAccessoriesText by remember { mutableStateOf("") }
    var claimRupeesText by remember { mutableStateOf("0") }
    var vendorNotes by remember { mutableStateOf("") }
    val claimPhotos = remember { mutableStateListOf<String>() }

    var isBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Return & Deposit Workflow: ${booking.itemTitle}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Booking Status: ${booking.status.displayTitle} • Deposit: ₹${booking.refundableDepositInr}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                deposit?.let { dep ->
                    Text("Deposit Ledger: ${dep.depositMode} • Status: ${dep.status}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }

                if (latestReq != null) {
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Return Request #${latestReq.id.take(8)} • ${latestReq.status}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            Text("Method: ${latestReq.returnMethod} • Slot: ${latestReq.requestedDate} (${latestReq.requestedTimeSlot})", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (latestReq.status == "PENDING") {
                        Button(
                            onClick = {
                                isBusy = true; errorMessage = null; statusMessage = null
                                scope.launch {
                                    onApproveReturnRequest(latestReq.id)
                                        .onSuccess { statusMessage = "Return request approved." }
                                        .onFailure { errorMessage = it.localizedMessage }
                                    isBusy = false
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Approve Return Request") }
                    }

                    if (latestReq.status == "PENDING" || latestReq.status == "APPROVED") {
                        OutlinedButton(
                            onClick = {
                                isBusy = true; errorMessage = null; statusMessage = null
                                scope.launch {
                                    onScheduleReturn(latestReq.id, System.currentTimeMillis() + 3600_000L)
                                        .onSuccess { statusMessage = "Return pickup/drop-off scheduled." }
                                        .onFailure { errorMessage = it.localizedMessage }
                                    isBusy = false
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Schedule Return Slot Now (+1h)") }
                    }

                    if (latestReq.status in listOf("PENDING", "APPROVED", "SCHEDULED", "IN_TRANSIT")) {
                        HorizontalDivider()
                        Text("Confirm Return Receipt (Stops Rental Clock)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        OutlinedTextField(
                            value = returnOtpInput,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) returnOtpInput = it },
                            label = { Text("Borrower 6-digit Return OTP") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = returnQrInput,
                            onValueChange = { returnQrInput = it.trim() },
                            label = { Text("Return QR Challenge Token") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                isBusy = true; errorMessage = null; statusMessage = null
                                scope.launch {
                                    onConfirmReturnReceipt(latestReq.id, returnQrInput, returnOtpInput)
                                        .onSuccess {
                                            returnOtpInput = ""
                                            returnQrInput = ""
                                            statusMessage = "Return receipt verified. Proceed to condition inspection."
                                        }
                                        .onFailure { errorMessage = it.localizedMessage }
                                    isBusy = false
                                }
                            },
                            enabled = returnOtpInput.length == 6 && returnQrInput.isNotBlank() && !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Verify Return OTP/QR & Confirm Receipt") }
                    }

                    if (latestReq.status == "RECEIVED" && inspection == null) {
                        HorizontalDivider()
                        Text("Submit Return Condition Inspection", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(inspectionConditions) { cond ->
                                FilterChip(
                                    selected = selectedCondition == cond,
                                    onClick = {
                                        selectedCondition = cond
                                        if (cond == "same_condition" || cond == "normal_wear") claimRupeesText = "0"
                                    },
                                    label = { Text(cond.replace('_', ' '), style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        if (selectedCondition == "minor_damage" || selectedCondition == "major_damage" || selectedCondition == "missing_parts") {
                            OutlinedTextField(
                                value = claimRupeesText,
                                onValueChange = { if (it.all(Char::isDigit)) claimRupeesText = it },
                                label = { Text("Proposed Damage Claim (₹, max ₹${booking.refundableDepositInr})") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = missingAccessoriesText,
                                onValueChange = { missingAccessoriesText = it },
                                label = { Text("Missing Accessories (comma-separated)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = vendorNotes,
                            onValueChange = { vendorNotes = it },
                            label = { Text("Inspection Notes *") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        MultipleImagePickerButton(
                            buttonText = "Upload Return Evidence Photos (${claimPhotos.size})",
                            folder = "damage_claims",
                            onUploadImage = onUploadImage,
                            onImagesUploaded = { urls -> urls.forEach { if (!claimPhotos.contains(it)) claimPhotos.add(it) } }
                        )
                        Button(
                            onClick = {
                                val claimPaise = (claimRupeesText.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 100L
                                val missing = missingAccessoriesText.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                isBusy = true; errorMessage = null; statusMessage = null
                                scope.launch {
                                    onSubmitReturnInspection(latestReq.id, selectedCondition, missing, claimPhotos.toList(), vendorNotes.trim(), claimPaise)
                                        .onSuccess { statusMessage = "Inspection saved permanently." }
                                        .onFailure { errorMessage = it.localizedMessage }
                                    isBusy = false
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save Inspection Record") }
                    }
                } else {
                    Text("No active return request created by borrower yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                inspection?.let { insp ->
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Recorded Inspection: ${insp.condition.ifBlank { insp.conditionGrade }} (${insp.status})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            if (insp.beforeCondition.isNotBlank()) {
                                Text("Before Handover: ${insp.beforeCondition} • Borrower Response: ${insp.borrowerResponse}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (insp.claimAmountPaise > 0L) {
                                Text("Claim Proposed: ${formatPaiseRupees(insp.claimAmountPaise)}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            }
                            if (insp.vendorNotes.isNotBlank() || insp.notes.isNotBlank()) {
                                Text("Notes: ${insp.vendorNotes.ifBlank { insp.notes }}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                if (booking.status == BookingStatus.DISPUTED) {
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Dispute Active — Deposit Settlement Paused", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                            Text("Automatic deposit deductions are disabled until platform admin arbitration completes.", style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = onOpenDispute) { Text("Open Dispute Centre") }
                        }
                    }
                } else if (booking.status == BookingStatus.RETURN_INSPECTED || booking.status == BookingStatus.DEPOSIT_SETTLEMENT_PENDING) {
                    Button(
                        onClick = {
                            isBusy = true; errorMessage = null; statusMessage = null
                            scope.launch {
                                onSettleSecurityDeposit(booking.id)
                                    .onSuccess { statusMessage = "Deposit settlement processed on backend." }
                                    .onFailure { errorMessage = it.localizedMessage }
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (isBusy) "Processing Settlement..." else "Settle Security Deposit & Release Stock") }
                }

                statusMessage?.let { Text(it, color = SuccessGreen, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
                errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Close") }
        }
    )
}

/**
 * Admin Arbitration dialog invoking `resolveDispute` + optional `settleSecurityDeposit`.
 */
@Composable
fun AdminDisputeArbitrationDialog(
    dispute: DisputeRecord,
    onResolve: suspend (disputeId: String, decision: String, approvedDeductionPaise: Long, resolutionSummary: String, settleAfter: Boolean) -> Result<Unit>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val decisions = listOf("FULL_REFUND_TO_BORROWER", "PARTIAL_DEDUCTION", "FULL_CLAIM_TO_OWNER", "DISMISSED")
    var selectedDecision by remember { mutableStateOf(decisions.first()) }
    var deductionRupees by remember { mutableStateOf((dispute.claimedAmountPaise / 100L).toString()) }
    var summary by remember { mutableStateOf("") }
    var settleImmediately by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("Arbitrate Dispute #${dispute.id.take(8)}") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Booking: ${dispute.bookingId} • Claimed: ${formatPaiseRupees(dispute.claimedAmountPaise)}", style = MaterialTheme.typography.labelSmall)
                Text("Reason: ${dispute.reason}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                decisions.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedDecision == d, onClick = { selectedDecision = d })
                        Text(d.replace('_', ' '), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (selectedDecision == "PARTIAL_DEDUCTION") {
                    OutlinedTextField(
                        value = deductionRupees,
                        onValueChange = { if (it.all(Char::isDigit)) deductionRupees = it },
                        label = { Text("Approved Deduction (₹)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Arbitration Audit Summary *") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = settleImmediately, onCheckedChange = { settleImmediately = it })
                    Text("Execute deposit refund / settlement right after resolution", style = MaterialTheme.typography.labelSmall)
                }
                errorMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val deductPaise = if (selectedDecision == "PARTIAL_DEDUCTION") {
                        (deductionRupees.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 100L
                    } else 0L
                    isSaving = true
                    errorMsg = null
                    scope.launch {
                        onResolve(dispute.id, selectedDecision, deductPaise, summary.trim(), settleImmediately)
                            .onSuccess { onDismiss() }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to resolve dispute" }
                        isSaving = false
                    }
                },
                enabled = summary.isNotBlank() && !isSaving
            ) { Text(if (isSaving) "Saving..." else "Confirm Verdict") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) { Text("Cancel") }
        }
    )
}
