package com.rentsphere.app.ui.roles

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.AdminFinancialReport
import com.rentsphere.app.data.model.PlatformConfigRecord
import com.rentsphere.app.data.model.SupportTicket
import com.rentsphere.app.ui.theme.SuccessGreen
import kotlinx.coroutines.launch

private fun formatAdminPaise(paise: Long): String = "₹${paise / 100L}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminSupportTicketsDialog(
    tickets: List<SupportTicket>,
    onUpdateTicket: suspend (ticketId: String, status: String, resolutionNotes: String) -> Result<Map<String, Any>>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var filterStatus by remember { mutableStateOf("ALL") }
    var editingTicket by remember { mutableStateOf<SupportTicket?>(null) }

    val filtered = remember(tickets, filterStatus) {
        if (filterStatus == "ALL") tickets else tickets.filter { it.status.equals(filterStatus, ignoreCase = true) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Support Ticket Governance", fontWeight = FontWeight.Bold)
                        Text("${tickets.count { it.status == "OPEN" || it.status == "IN_PROGRESS" }} active • ${tickets.size} total", style = MaterialTheme.typography.labelSmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL", "OPEN", "IN_PROGRESS", "RESOLVED").forEach { st ->
                        FilterChip(
                            selected = filterStatus == st,
                            onClick = { filterStatus = st },
                            label = { Text(st.replace('_', ' '), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                item {
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(24.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.SupportAgent, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(8.dp))
                            Text("No Support Tickets", fontWeight = FontWeight.Bold)
                            Text("All customer and owner support requests in this filter are clear.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { ticket ->
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ticket.subject.ifBlank { ticket.category }, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                AssistChip(onClick = {}, label = { Text(ticket.status) })
                            }
                            Text("From: ${ticket.authorName} (${ticket.authorEmail.ifBlank { ticket.authorId }}) • ${ticket.formattedTime}", style = MaterialTheme.typography.labelSmall)
                            Text(ticket.message, style = MaterialTheme.typography.bodySmall)
                            if (ticket.resolutionNotes.isNotBlank()) {
                                Text("Admin Notes: ${ticket.resolutionNotes}", style = MaterialTheme.typography.labelSmall, color = SuccessGreen)
                            }
                            Button(
                                onClick = { editingTicket = ticket },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Update Status / Respond")
                            }
                        }
                    }
                }
            }
        }
    }

    editingTicket?.let { t ->
        var nextStatus by remember(t.id) { mutableStateOf(if (t.status == "OPEN") "IN_PROGRESS" else "RESOLVED") }
        var notes by remember(t.id) { mutableStateOf(t.resolutionNotes) }
        var isSaving by remember { mutableStateOf(false) }
        var errMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isSaving) editingTicket = null },
            title = { Text("Update Ticket #${t.id.take(8)}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED").forEach { st ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = nextStatus == st, onClick = { nextStatus = st })
                            Text(st.replace('_', ' '), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Resolution Notes (logged in audit trail)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    errMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSaving = true
                        errMsg = null
                        scope.launch {
                            onUpdateTicket(t.id, nextStatus, notes.trim())
                                .onSuccess { editingTicket = null }
                                .onFailure { errMsg = it.localizedMessage ?: "Failed to update ticket" }
                            isSaving = false
                        }
                    },
                    enabled = !isSaving
                ) { Text(if (isSaving) "Saving..." else "Save Update") }
            },
            dismissButton = {
                TextButton(onClick = { editingTicket = null }, enabled = !isSaving) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun AdminFinancialReportDialog(
    onLoadReport: suspend () -> Result<AdminFinancialReport>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<AdminFinancialReport?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    suspend fun fetch() {
        isLoading = true
        errMsg = null
        onLoadReport()
            .onSuccess { report = it }
            .onFailure { errMsg = it.localizedMessage ?: "Failed to load financial report." }
        isLoading = false
    }

    LaunchedEffect(Unit) { fetch() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Platform Financial & Reconciliation Report") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (!errMsg.isNullOrBlank()) {
                    Text(errMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                } else {
                    val r = report ?: AdminFinancialReport()
                    Text("Captured Online Volume: ${formatAdminPaise(r.totalCapturedPaise)}", fontWeight = FontWeight.Bold, color = SuccessGreen)
                    Text("Verified Refunds Issued: ${formatAdminPaise(r.totalRefundedPaise)}", style = MaterialTheme.typography.bodySmall)
                    Text("Settled Owner Payouts: ${formatAdminPaise(r.settledPayoutsPaise)}", style = MaterialTheme.typography.bodySmall)
                    Text("Pending Owner Payouts: ${formatAdminPaise(r.pendingPayoutsPaise)}", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text("COD Expected: ${formatAdminPaise(r.codExpectedPaise)} • Collected: ${formatAdminPaise(r.codCollectedPaise)}", style = MaterialTheme.typography.bodySmall)
                    Text("Failed Payments: ${r.failedPaymentsCount} • Pending Refunds: ${r.pendingRefundsCount}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Open Disputes: ${r.openDisputesCount} (${formatAdminPaise(r.openDisputesEscrowPaise)} frozen)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (r.openDisputesCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { scope.launch { fetch() } }, enabled = !isLoading) { Text("Refresh") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun SuperAdminPlatformConfigDialog(
    onLoadConfig: suspend () -> Result<PlatformConfigRecord>,
    onSaveConfig: suspend (config: PlatformConfigRecord, reason: String) -> Result<PlatformConfigRecord>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    var feePercent by remember { mutableStateOf("10.0") }
    var taxPercent by remember { mutableStateOf("0.0") }
    var codLimit by remember { mutableStateOf("15000") }
    var categoriesCsv by remember { mutableStateOf("") }
    var citiesCsv by remember { mutableStateOf("") }
    var maintenanceMode by remember { mutableStateOf(false) }
    var changeReason by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        isLoading = true
        onLoadConfig()
            .onSuccess { cfg ->
                feePercent = cfg.platformFeePercent.toString()
                taxPercent = cfg.taxRatePercent.toString()
                codLimit = cfg.codMaxLimitInr.toString()
                categoriesCsv = cfg.allowedCategories.joinToString(", ")
                citiesCsv = cfg.serviceableCities.joinToString(", ")
                maintenanceMode = cfg.maintenanceMode
            }
            .onFailure { errMsg = it.localizedMessage ?: "Failed to fetch platform settings." }
        isLoading = false
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("Super Admin Platform Configuration") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(
                        value = feePercent,
                        onValueChange = { feePercent = it },
                        label = { Text("Platform Fee % (0 - 30)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = taxPercent,
                        onValueChange = { taxPercent = it },
                        label = { Text("Tax Rate % (0 - 28)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = codLimit,
                        onValueChange = { if (it.all(Char::isDigit)) codLimit = it },
                        label = { Text("COD Maximum Order Limit (₹)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = categoriesCsv,
                        onValueChange = { categoriesCsv = it },
                        label = { Text("Allowed Categories (comma-separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = citiesCsv,
                        onValueChange = { citiesCsv = it },
                        label = { Text("Serviceable Cities (comma-separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = maintenanceMode, onCheckedChange = { maintenanceMode = it })
                        Spacer(Modifier.width(8.dp))
                        Text("Maintenance Mode", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = changeReason,
                        onValueChange = { changeReason = it },
                        label = { Text("Audit Reason for Change *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                feedback?.let { Text(it, color = SuccessGreen, style = MaterialTheme.typography.bodySmall) }
                errMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cfg = PlatformConfigRecord(
                        platformFeePercent = feePercent.toDoubleOrNull() ?: 10.0,
                        taxRatePercent = taxPercent.toDoubleOrNull() ?: 0.0,
                        codMaxLimitInr = codLimit.toIntOrNull() ?: 15000,
                        allowedCategories = categoriesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                        serviceableCities = citiesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                        maintenanceMode = maintenanceMode
                    )
                    isSaving = true
                    errMsg = null
                    feedback = null
                    scope.launch {
                        onSaveConfig(cfg, changeReason.trim())
                            .onSuccess {
                                feedback = "Platform configuration saved & logged in immutable audit trail."
                                changeReason = ""
                            }
                            .onFailure { errMsg = it.localizedMessage ?: "Failed to save configuration." }
                        isSaving = false
                    }
                },
                enabled = !isLoading && !isSaving && changeReason.isNotBlank()
            ) { Text(if (isSaving) "Saving..." else "Save Config") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) { Text("Close") }
        }
    )
}
