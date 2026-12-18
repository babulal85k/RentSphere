package com.rentsphere.app.ui.roles

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.RentSphereEmptyState
import com.rentsphere.app.ui.common.RentSphereErrorState
import com.rentsphere.app.ui.common.RentSphereStatusPill
import com.rentsphere.app.ui.common.StatusTone
import com.rentsphere.app.ui.theme.SuccessGreen
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private fun formatOwnerPaise(paise: Long): String {
    val rupees = paise / 100.0
    return if (paise % 100L == 0L) "₹${paise / 100L}" else String.format(Locale.US, "₹%.2f", rupees)
}

private fun formatOwnerEpoch(ms: Long): String {
    if (ms <= 0L) return "Not recorded"
    return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(ms))
}

@Composable
fun OwnerDashboardAndCalendarTab(
    user: UserProfile,
    ownerItems: List<RentalItem>,
    incomingBookings: List<BookingRequest>,
    disputes: List<DisputeRecord>,
    damageClaims: List<DamageClaim>,
    onGoToAssets: () -> Unit,
    onGoToBookings: (BookingStatus?) -> Unit,
    onGoToEarnings: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val approvedCount = ownerItems.count { it.isApprovedByAdmin && it.effectiveModerationStatus.equals("APPROVED", true) }
    val pendingReviewCount = ownerItems.count { it.effectiveModerationStatus.equals("PENDING_REVIEW", true) || !it.isApprovedByAdmin }
    val newRequestsCount = incomingBookings.count { it.status == BookingStatus.PENDING_APPROVAL || it.status == BookingStatus.PENDING_PAYMENT }
    val pickupCount = incomingBookings.count { it.status == BookingStatus.APPROVED_AWAITING_PICKUP || it.status == BookingStatus.READY_FOR_HANDOVER }
    val activeCount = incomingBookings.count { it.status == BookingStatus.ACTIVE_IN_USE }
    val overdueCount = incomingBookings.count { it.status == BookingStatus.ACTIVE_IN_USE && it.isOverdue }
    val returnCount = incomingBookings.count {
        it.isEarlyReturnRequested ||
        it.status in listOf(
            BookingStatus.RETURN_REQUESTED,
            BookingStatus.RETURN_SCHEDULED,
            BookingStatus.RETURN_IN_TRANSIT,
            BookingStatus.RETURN_RECEIVED,
            BookingStatus.RETURN_INSPECTION_PENDING
        )
    }

    val calendarEntries = remember(incomingBookings) {
        incomingBookings
            .filter {
                it.status in listOf(
                    BookingStatus.PENDING_APPROVAL,
                    BookingStatus.APPROVED_AWAITING_PICKUP,
                    BookingStatus.READY_FOR_HANDOVER,
                    BookingStatus.ACTIVE_IN_USE,
                    BookingStatus.RETURN_REQUESTED,
                    BookingStatus.RETURN_SCHEDULED,
                    BookingStatus.RETURN_IN_TRANSIT
                )
            }
            .sortedBy {
                when (it.status) {
                    BookingStatus.ACTIVE_IN_USE -> it.computedEndTimestamp
                    else -> it.requestedStartTimestamp.takeIf { ts -> ts > 0L } ?: it.createdAt
                }
            }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!user.isActuallyVerified) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings)
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Owner KYC Incomplete", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text("Submit identity KYC in Account & Settings before publishing listings or requesting payouts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }

        item {
            Text("Owner Studio Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DashboardMetricCard("Assets Live", "$approvedCount / ${ownerItems.size}", Icons.Rounded.Inventory2, SuccessGreen, Modifier.weight(1f))
                DashboardMetricCard("Pending Review", "$pendingReviewCount", Icons.Rounded.HourglassTop, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DashboardMetricCard("New Requests", "$newRequestsCount", Icons.Rounded.NotificationsActive, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                DashboardMetricCard("Ready Handover", "$pickupCount", Icons.Rounded.QrCode2, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DashboardMetricCard("Active Rentals", "$activeCount", Icons.Rounded.Autorenew, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                DashboardMetricCard("Overdue", "$overdueCount", Icons.Rounded.Warning, MaterialTheme.colorScheme.error, Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DashboardMetricCard("Returns", "$returnCount", Icons.Rounded.LocalShipping, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                DashboardMetricCard("Disputes / Claims", "${disputes.size + damageClaims.size}", Icons.Rounded.Gavel, MaterialTheme.colorScheme.error, Modifier.weight(1f))
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onGoToAssets, modifier = Modifier.weight(1f)) {
                    Text("Manage Stock", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(onClick = { onGoToBookings(BookingStatus.PENDING_APPROVAL) }, modifier = Modifier.weight(1f)) {
                    Text("Approvals ($newRequestsCount)", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(onClick = onGoToEarnings, modifier = Modifier.weight(1f)) {
                    Text("Earnings", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        item {
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Rental Calendar & Upcoming Schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Chronological schedule of handovers, active return due dates, and pending approvals", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (calendarEntries.isEmpty()) {
            item {
                RentSphereEmptyState(
                    icon = Icons.Rounded.CalendarMonth,
                    title = "Schedule is clear",
                    description = "No scheduled handovers, pending approvals, or active returns right now."
                )
            }
        } else {
            items(calendarEntries, key = { "cal_${it.id}" }) { b ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (b.status == BookingStatus.ACTIVE_IN_USE && b.isOverdue) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outline
                    ),
                    colors = CardDefaults.cardColors(
                        containerColor = if (b.status == BookingStatus.ACTIVE_IN_USE && b.isOverdue) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth().clickable { onGoToBookings(b.status) }
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (b.status == BookingStatus.ACTIVE_IN_USE) Icons.Rounded.EventAvailable else Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = if (b.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(b.itemTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${b.takerName} • ${b.quantity} unit(s) • ${b.status.displayTitle}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                if (b.status == BookingStatus.ACTIVE_IN_USE) "Return Due: ${b.formattedEndDate}"
                                else "Scheduled: ${b.formattedStartDate} → ${b.formattedEndDate}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (b.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
fun OwnerInventoryAdjustmentDialog(
    item: RentalItem,
    auditLogs: List<InventoryAuditLogRecord>,
    onUpdateInventory: suspend (itemId: String, total: Int, maintenance: Int, damaged: Int, status: String, reason: String) -> Result<Map<String, Any>>,
    onSubmitForReview: suspend (itemId: String) -> Result<Unit>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var totalInput by remember(item.id) { mutableStateOf(item.totalStock.toString()) }
    var maintInput by remember(item.id) { mutableStateOf(item.underMaintenanceStock.toString()) }
    var damagedInput by remember(item.id) { mutableStateOf(item.damagedUnavailableStock.toString()) }
    var invStatus by remember(item.id) { mutableStateOf(item.inventoryStatus.ifBlank { "ACTIVE" }) }
    var reason by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val t = totalInput.toIntOrNull() ?: item.totalStock
    val m = maintInput.toIntOrNull() ?: item.underMaintenanceStock
    val d = damagedInput.toIntOrNull() ?: item.damagedUnavailableStock
    val projectedAvailable = maxOf(0, t - item.reservedStock - item.activeRentalStock - m - d)

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("Inventory & Moderation: ${item.title}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Moderation: ${item.effectiveModerationStatus}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        if (item.moderationReason.isNotBlank()) {
                            Text("Reviewer Note: ${item.moderationReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Text("Reserved Units: ${item.reservedStock} • Active Rentals: ${item.activeRentalStock}", style = MaterialTheme.typography.bodySmall)
                        Text("Projected Available Stock: $projectedAvailable", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }

                if (item.effectiveModerationStatus.equals("CHANGES_REQUESTED", true) ||
                    item.effectiveModerationStatus.equals("DRAFT", true)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isSaving = true
                                onSubmitForReview(item.id)
                                    .onSuccess { feedback = "Submitted listing for admin review (PENDING_REVIEW)." }
                                    .onFailure { feedback = it.localizedMessage }
                                isSaving = false
                            }
                        },
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Submit Listing for Moderation Review")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = totalInput,
                        onValueChange = { if (it.all { c -> c.isDigit() }) totalInput = it },
                        label = { Text("Total Stock") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maintInput,
                        onValueChange = { if (it.all { c -> c.isDigit() }) maintInput = it },
                        label = { Text("Maintenance") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = damagedInput,
                        onValueChange = { if (it.all { c -> c.isDigit() }) damagedInput = it },
                        label = { Text("Damaged") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Listing Operational Status", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ACTIVE", "INACTIVE").forEach { st ->
                        FilterChip(
                            selected = invStatus == st,
                            onClick = { invStatus = st },
                            label = { Text(st) }
                        )
                    }
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Adjustment reason (logged immutably)") },
                    placeholder = { Text("e.g. Sent 1 unit for lens calibration") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!feedback.isNullOrBlank()) {
                    Text(feedback!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }

                val itemLogs = auditLogs.filter { it.itemId == item.id }.take(5)
                if (itemLogs.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Recent Inventory Audit Logs", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    itemLogs.forEach { log ->
                        Text(
                            "• ${log.formattedDate}: ${log.action} — ${log.reason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        isSaving = true
                        feedback = null
                        onUpdateInventory(item.id, t, m, d, invStatus, reason.ifBlank { "Manual stock update" })
                            .onSuccess {
                                onDismiss()
                            }
                            .onFailure {
                                feedback = it.localizedMessage ?: "Inventory update rejected."
                            }
                        isSaving = false
                    }
                },
                enabled = !isSaving
            ) {
                Text(if (isSaving) "Saving..." else "Save Stock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) { Text("Close") }
        }
    )
}

@Composable
fun OwnerDeliveryTrackingDialog(
    booking: BookingRequest,
    onSaveTracking: suspend (bookingId: String, status: String, partnerName: String, trackingId: String, failureReason: String, notes: String) -> Result<Map<String, Any>>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val trackingStatuses = listOf(
        "PICKUP_SCHEDULED",
        "DISPATCHED",
        "IN_TRANSIT",
        "DELIVERED",
        "RETURN_PICKUP_SCHEDULED",
        "RETURN_IN_TRANSIT",
        "RETURN_DELIVERED",
        "DELIVERY_FAILED"
    )
    var selectedStatus by remember(booking.id) {
        mutableStateOf(booking.deliveryTrackingStatus.ifBlank { "PICKUP_SCHEDULED" })
    }
    var partnerName by remember(booking.id) { mutableStateOf(booking.deliveryPartner?.displayName ?: "") }
    var trackingId by remember(booking.id) { mutableStateOf(booking.trackingNumber ?: "") }
    var failureReason by remember(booking.id) { mutableStateOf(booking.deliveryFailureReason) }
    var notes by remember(booking.id) { mutableStateOf(booking.deliveryNotes) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("Logistics & Manual Delivery Tracking") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Record real courier AWB reference (if shipped via external carrier) or leave Tracking ID blank for manual owner-updated status.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Delivery / Return Stage", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(trackingStatuses) { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = st },
                            label = { Text(st.replace('_', ' '), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                OutlinedTextField(
                    value = partnerName,
                    onValueChange = { partnerName = it },
                    label = { Text("Carrier / Logistics Partner (Optional)") },
                    placeholder = { Text("e.g. Owner Self-Delivery, Blue Dart") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = trackingId,
                    onValueChange = { trackingId = it },
                    label = { Text("Real AWB / Tracking ID (Optional)") },
                    placeholder = { Text("Leave empty if manual handover") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedStatus == "DELIVERY_FAILED") {
                    OutlinedTextField(
                        value = failureReason,
                        onValueChange = { failureReason = it },
                        label = { Text("Failure Reason *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Dispatch / Pickup Notes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        isSaving = true
                        errorMsg = null
                        onSaveTracking(booking.id, selectedStatus, partnerName, trackingId, failureReason, notes)
                            .onSuccess { onDismiss() }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to update tracking" }
                        isSaving = false
                    }
                },
                enabled = !isSaving && (selectedStatus != "DELIVERY_FAILED" || failureReason.isNotBlank())
            ) {
                Text(if (isSaving) "Saving..." else "Save Logistics Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) { Text("Cancel") }
        }
    )
}

@Composable
fun OwnerEarningsAndPayoutsTab(
    user: UserProfile,
    settlements: List<OwnerSettlementRecord>,
    disputes: List<DisputeRecord>,
    damageClaims: List<DamageClaim>,
    onFetchEarnings: suspend () -> Result<OwnerEarningsSummary>,
    onInitiateSettlement: suspend (idempotencyKey: String) -> Result<Map<String, Any>>,
    onReconcileSettlement: suspend (settlementId: String) -> Result<Map<String, Any>>,
    onSubmitPayoutOnboarding: suspend (holderName: String, acctNum: String, ifsc: String, upiId: String) -> Result<Map<String, Any>>,
    onOpenDisputeCentre: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var earnings by remember { mutableStateOf<OwnerEarningsSummary?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var actionBanner by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var showOnboardingDialog by remember { mutableStateOf(false) }

    suspend fun loadEarnings() {
        isLoading = true
        errorMsg = null
        onFetchEarnings()
            .onSuccess { earnings = it }
            .onFailure { errorMsg = it.localizedMessage ?: "Could not load ledger earnings." }
        isLoading = false
    }

    LaunchedEffect(user.uid) {
        loadEarnings()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Ledger Earnings & Payouts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { scope.launch { loadEarnings() } }) { Text("Refresh") }
            }
        }

        if (isLoading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        } else if (!errorMsg.isNullOrBlank()) {
            item {
                RentSphereErrorState(
                    message = errorMsg!!,
                    onRetry = { scope.launch { loadEarnings() } }
                )
            }
        }

        if (!actionBanner.isNullOrBlank()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(actionBanner!!, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Connected-Account Payout Onboarding Status Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Connected Payout Onboarding", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        val obStatus = user.payoutOnboardingStatus.ifBlank { "NOT_SUBMITTED" }
                        RentSphereStatusPill(
                            text = obStatus,
                            tone = when (obStatus) {
                                "VERIFIED" -> StatusTone.SUCCESS
                                "REJECTED" -> StatusTone.ERROR
                                "PENDING_VERIFICATION" -> StatusTone.WARNING
                                else -> StatusTone.NEUTRAL
                            }
                        )
                    }
                    if (user.payoutBankSummary.isNotBlank()) {
                        Text("Account: ${user.payoutBankSummary}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (user.linkedPayoutAccountId.isNotBlank()) {
                        Text("Provider Connected ID: ${user.linkedPayoutAccountId}", style = MaterialTheme.typography.labelSmall, color = SuccessGreen, fontWeight = FontWeight.Bold)
                    } else {
                        Text(
                            "Payouts execute only after admin/provider verification of your bank/UPI onboarding details.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (user.payoutRejectionReason.isNotBlank()) {
                        Text("Rejection Reason: ${user.payoutRejectionReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedButton(
                        onClick = { showOnboardingDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (user.payoutOnboardingStatus == "VERIFIED") "Update Payout Details" else "Submit / Update Payout Onboarding")
                    }
                }
            }
        }

        earnings?.let { sum ->
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Immutable Financial Ledger Summary", fontWeight = FontWeight.Bold)
                        LedgerSummaryRow("Recognized Owner Payable", formatOwnerPaise(sum.recognizedPayablePaise))
                        LedgerSummaryRow("Gross Rental Collected", formatOwnerPaise(sum.grossRentalPaise))
                        LedgerSummaryRow("Platform Service Fees", formatOwnerPaise(sum.platformFeesPaise))
                        LedgerSummaryRow("Applicable Taxes", formatOwnerPaise(sum.taxesPaise))
                        LedgerSummaryRow("Pending Provider Payouts", formatOwnerPaise(sum.pendingSettlementPaise))
                        LedgerSummaryRow("Completed Payouts", formatOwnerPaise(sum.completedPayoutsPaise))
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        LedgerSummaryRow("Eligible for Settlement Now", formatOwnerPaise(sum.eligibleSettlementPaise), bold = true)

                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    isSubmitting = true
                                    onInitiateSettlement(UUID.randomUUID().toString())
                                        .onSuccess {
                                            actionBanner = "Settlement transfer initiated (${it["status"] ?: "PENDING_PROVIDER_CONFIRMATION"})."
                                            loadEarnings()
                                        }
                                        .onFailure { actionBanner = it.localizedMessage ?: "Could not initiate settlement." }
                                    isSubmitting = false
                                }
                            },
                            enabled = !isSubmitting && sum.eligibleSettlementPaise > 0L && user.linkedPayoutAccountId.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when {
                                    isSubmitting -> "Initiating Transfer..."
                                    user.linkedPayoutAccountId.isBlank() -> "Complete Connected-Account Onboarding for Payouts"
                                    sum.eligibleSettlementPaise <= 0L -> "No Eligible Payout Balance"
                                    else -> "Request Eligible Settlement (${formatOwnerPaise(sum.eligibleSettlementPaise)})"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        item {
            Text("Settlement History (${settlements.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        if (settlements.isEmpty()) {
            item {
                Text("No payouts settled yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(settlements, key = { it.id }) { stl ->
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(formatOwnerPaise(stl.amountPaise), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Badge { Text(stl.status) }
                        }
                        Text("Transfer ID: ${stl.providerTransferId} • Ref: ${stl.providerReference.ifBlank { "Pending" }}", style = MaterialTheme.typography.labelSmall)
                        Text("Created: ${formatOwnerEpoch(stl.createdAt)}${if (stl.settledAt > 0L) " • Settled: ${formatOwnerEpoch(stl.settledAt)}" else ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (stl.status == "PENDING_PROVIDER_CONFIRMATION") {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        onReconcileSettlement(stl.id)
                                            .onSuccess {
                                                actionBanner = "Settlement ${stl.id} status: ${it["gatewayStatus"] ?: "checked"}"
                                                loadEarnings()
                                            }
                                            .onFailure { actionBanner = it.localizedMessage }
                                    }
                                }
                            ) { Text("Reconcile Provider Status") }
                        }
                    }
                }
            }
        }

        item {
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Damage Claims & Disputes (${damageClaims.size + disputes.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onOpenDisputeCentre) {
                    Text("Dispute Centre")
                }
            }
        }
        if (disputes.isNotEmpty() || damageClaims.isNotEmpty()) {
            items(damageClaims, key = { "clm_${it.claimId}" }) { claim ->
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Damage Claim #${claim.claimId.take(8)} • ${claim.status}", fontWeight = FontWeight.Bold)
                        Text("Booking: ${claim.bookingId} • Claimed: ${formatOwnerPaise(claim.amountPaise)}", style = MaterialTheme.typography.bodySmall)
                        if (claim.reason.isNotBlank()) Text(claim.reason, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            items(disputes, key = { "dsp_${it.id}" }) { dsp ->
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Dispute #${dsp.id.take(8)} • ${dsp.status}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        Text("Booking: ${dsp.bookingId} • ${dsp.reason}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (showOnboardingDialog) {
        var holderName by remember { mutableStateOf(user.payoutAccountHolderName.ifBlank { user.fullName }) }
        var acctNum by remember { mutableStateOf("") }
        var ifsc by remember { mutableStateOf("") }
        var upi by remember { mutableStateOf("") }
        var obError by remember { mutableStateOf<String?>(null) }
        var isSubmittingOb by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isSubmittingOb) showOnboardingDialog = false },
            title = { Text("Payout Account Onboarding") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Provide bank account or UPI details. Full account numbers are masked before storage.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = holderName, onValueChange = { holderName = it }, label = { Text("Account Holder Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = acctNum, onValueChange = { if (it.all { c -> c.isDigit() }) acctNum = it }, label = { Text("Bank Account Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = ifsc, onValueChange = { ifsc = it.uppercase() }, label = { Text("IFSC Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = upi, onValueChange = { upi = it }, label = { Text("Or UPI ID (e.g. name@okaxis)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (!obError.isNullOrBlank()) {
                        Text(obError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isSubmittingOb = true
                            obError = null
                            onSubmitPayoutOnboarding(holderName, acctNum, ifsc, upi)
                                .onSuccess {
                                    actionBanner = "Payout onboarding submitted (${it["payoutOnboardingStatus"]}). Awaiting verification."
                                    showOnboardingDialog = false
                                }
                                .onFailure { obError = it.localizedMessage ?: "Validation error" }
                            isSubmittingOb = false
                        }
                    },
                    enabled = !isSubmittingOb
                ) { Text(if (isSubmittingOb) "Submitting..." else "Submit Onboarding") }
            },
            dismissButton = {
                TextButton(onClick = { showOnboardingDialog = false }, enabled = !isSubmittingOb) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun LedgerSummaryRow(label: String, value: String, bold: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}
