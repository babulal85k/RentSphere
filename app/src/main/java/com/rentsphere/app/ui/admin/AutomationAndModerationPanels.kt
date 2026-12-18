package com.rentsphere.app.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.AutomationAuditEntry
import com.rentsphere.app.data.model.GlobalAutomationConfigRecord
import com.rentsphere.app.data.model.ModerationQueueRecord
import com.rentsphere.app.data.model.OwnerAutoAcceptSettingsRecord
import com.rentsphere.app.ui.theme.ChampagneGold
import com.rentsphere.app.ui.theme.EmeraldSuccess
import com.rentsphere.app.ui.theme.MidnightNavy
import com.rentsphere.app.ui.theme.PureWhite
import com.rentsphere.app.ui.theme.SlateBlue
import com.rentsphere.app.ui.theme.WarmIvory
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// =========================================================================
// PHASE 1: SUPER ADMIN AUTOMATION & MODERATION CONTROL PANEL
// =========================================================================

@Composable
fun SuperAdminAutomationPanel(
    onLoadConfig: suspend () -> Result<GlobalAutomationConfigRecord>,
    onSaveConfig: suspend (GlobalAutomationConfigRecord) -> Result<GlobalAutomationConfigRecord>,
    onLoadAuditHistory: suspend () -> Result<List<AutomationAuditEntry>>
) {
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<GlobalAutomationConfigRecord?>(null) }
    var auditEntries by remember { mutableStateOf<List<AutomationAuditEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun refreshAll() {
        scope.launch {
            isLoading = true
            errorMessage = null
            onLoadConfig()
                .onSuccess { config = it }
                .onFailure { errorMessage = it.localizedMessage ?: "Failed to load automation config." }
            onLoadAuditHistory()
                .onSuccess { auditEntries = it }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) { refreshAll() }

    val activeConfig = config
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("super_admin_automation_panel"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Automation & Moderation",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Super Admin platform controls for product auto-approval, explicit content safety, and booking auto-accept availability.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { refreshAll() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh automation config")
                }
            }
        }

        if (isLoading && activeConfig == null) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (activeConfig != null) {
            feedbackMessage?.let { msg ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldSuccess.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldSuccess,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            errorMessage?.let { err ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AutomationToggleRow(
                            title = "Product Auto-Approval",
                            subtitle = "Automatically publish listings that pass mandatory checks & high-confidence safety verification.",
                            checked = activeConfig.productAutoApprovalEnabled,
                            testTag = "toggle_product_auto_approval",
                            onCheckedChange = { config = activeConfig.copy(productAutoApprovalEnabled = it) }
                        )
                        HorizontalDivider()
                        AutomationToggleRow(
                            title = "Booking Auto-Accept (Platform Availability)",
                            subtitle = "Allow owners to opt in to automatic acceptance of eligible bookings inside atomic transactions.",
                            checked = activeConfig.bookingAutoAcceptPlatformEnabled,
                            testTag = "toggle_booking_auto_accept_platform",
                            onCheckedChange = { config = activeConfig.copy(bookingAutoAcceptPlatformEnabled = it) }
                        )
                        HorizontalDivider()
                        AutomationToggleRow(
                            title = "Explicit Content Detection",
                            subtitle = "Scan listing photos, titles, and descriptions for explicit/prohibited content via backend moderation provider.",
                            checked = activeConfig.explicitContentDetectionEnabled,
                            testTag = "toggle_explicit_detection",
                            onCheckedChange = { config = activeConfig.copy(explicitContentDetectionEnabled = it) }
                        )
                        HorizontalDivider()
                        AutomationToggleRow(
                            title = "Automatic Rejection",
                            subtitle = "Automatically reject high-confidence prohibited listings instead of holding them in review.",
                            checked = activeConfig.automaticRejectionEnabled,
                            testTag = "toggle_auto_rejection",
                            onCheckedChange = { config = activeConfig.copy(automaticRejectionEnabled = it) }
                        )
                        HorizontalDivider()
                        AutomationToggleRow(
                            title = "Manual Review Queue",
                            subtitle = "Route uncertain classifications, provider outages, and incomplete listings to the Admin Moderation Queue.",
                            checked = activeConfig.manualReviewQueueEnabled,
                            testTag = "toggle_manual_review_queue",
                            onCheckedChange = { config = activeConfig.copy(manualReviewQueueEnabled = it) }
                        )
                        HorizontalDivider()
                        AutomationToggleRow(
                            title = "Notify Owners on Auto Decision",
                            subtitle = "Send structured notifications when listings are automatically approved, rejected, or queued.",
                            checked = activeConfig.notifyOnAutoDecision,
                            testTag = "toggle_notify_auto_decision",
                            onCheckedChange = { config = activeConfig.copy(notifyOnAutoDecision = it) }
                        )
                        HorizontalDivider()

                        // Confidence Threshold Slider
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Moderation Confidence Threshold",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${(activeConfig.moderationConfidenceThreshold * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "Classifications below this threshold are routed to Manual Review instead of automatic rejection.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = activeConfig.moderationConfidenceThreshold.toFloat(),
                                onValueChange = { v ->
                                    val snapped = ((v * 100f).roundToInt() / 100.0).coerceIn(0.50, 0.99)
                                    config = activeConfig.copy(moderationConfidenceThreshold = snapped)
                                },
                                valueRange = 0.50f..0.99f
                            )
                        }

                        // Provider selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Content Moderation Provider",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val providers = listOf(
                                    "GOOGLE_CLOUD_VISION_NL" to "Google Cloud Vision + NL",
                                    "OPENAI_MODERATION" to "OpenAI Moderation (Secret)",
                                    "MANUAL_ONLY" to "Manual Review Only"
                                )
                                items(providers) { (id, label) ->
                                    FilterChip(
                                        selected = activeConfig.moderationProvider == id,
                                        onClick = { config = activeConfig.copy(moderationProvider = id) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    isSaving = true
                                    feedbackMessage = null
                                    errorMessage = null
                                    onSaveConfig(activeConfig)
                                        .onSuccess { updated ->
                                            config = updated
                                            feedbackMessage = "Automation & Moderation settings saved and logged in audit trail."
                                            onLoadAuditHistory().onSuccess { auditEntries = it }
                                        }
                                        .onFailure {
                                            errorMessage = it.localizedMessage ?: "Failed to save settings."
                                        }
                                    isSaving = false
                                }
                            },
                            enabled = !isSaving,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("save_automation_config_btn")
                        ) {
                            if (isSaving) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = PureWhite)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Save Global Automation Settings", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Automation Audit History
            item {
                Text(
                    text = "Automation Audit History (${auditEntries.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (auditEntries.isEmpty()) {
                item {
                    Text(
                        text = "No automation audit events recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(auditEntries, key = { it.id.ifBlank { "${it.timestamp}_${it.action}" } }) { entry ->
                    val fmt = remember(entry.timestamp) {
                        if (entry.timestamp > 0L) {
                            SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(entry.timestamp))
                        } else ""
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.action,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = fmt,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = entry.summary,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Actor: ${entry.actorEmail.ifBlank { entry.actorUid }} (${entry.actorRole})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

// =========================================================================
// PHASE 7: ADMIN MODERATION QUEUE (PENDING, EXPLICIT, UNCERTAIN, REJECTED, APPEALS)
// =========================================================================

@Composable
fun AdminModerationQueuePanel(
    canModerate: Boolean,
    onLoadQueue: suspend (bucket: String) -> Result<List<ModerationQueueRecord>>,
    onReviewDecision: suspend (itemId: String, decision: String, reviewReason: String) -> Result<Unit>
) {
    val scope = rememberCoroutineScope()
    val buckets = listOf(
        "ALL" to "All Open",
        "PENDING" to "Pending",
        "FLAGGED_EXPLICIT" to "Flagged Explicit",
        "UNCERTAIN_AI" to "Uncertain AI",
        "REJECTED" to "Rejected",
        "APPEALS" to "Appeals"
    )
    var selectedBucket by remember { mutableStateOf("ALL") }
    var records by remember { mutableStateOf<List<ModerationQueueRecord>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var reviewTarget by remember { mutableStateOf<Pair<ModerationQueueRecord, String>?>(null) }
    var reviewReasonInput by remember { mutableStateOf("") }
    var isSubmittingReview by remember { mutableStateOf(false) }

    suspend fun fetchBucket(bucket: String, showSpinner: Boolean = true) {
        if (showSpinner) isLoading = true
        onLoadQueue(bucket)
            .onSuccess { records = it }
            .onFailure { statusMessage = it.localizedMessage ?: "Unable to load moderation queue." }
        isLoading = false
    }

    fun loadBucket(bucket: String, showSpinner: Boolean = true) {
        scope.launch { fetchBucket(bucket, showSpinner) }
    }

    LaunchedEffect(selectedBucket) { fetchBucket(selectedBucket, showSpinner = records.isEmpty()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("admin_moderation_queue_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("AI & Content Moderation Queue", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Review flagged explicit content, uncertain classifications, rejected listings, and owner appeals.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { loadBucket(selectedBucket) }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh queue")
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(buckets) { (key, label) ->
                FilterChip(
                    selected = selectedBucket == key,
                    onClick = { selectedBucket = key },
                    label = { Text(label) },
                    modifier = Modifier.testTag("mod_queue_filter_$key")
                )
            }
        }

        statusMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
            }
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (records.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No moderation records in this queue.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(records, key = { it.id }) { rec ->
                    var revealFlaggedImages by remember(rec.id) { mutableStateOf(rec.classification != "FLAGGED_EXPLICIT") }
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.itemTitle.ifBlank { rec.itemId }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${rec.itemCategory} • ${rec.moderationStatus} • ${rec.classification.ifBlank { rec.decision }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (rec.confidenceScore != null) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MidnightNavy.copy(alpha = 0.08f)
                                    ) {
                                        Text(
                                            text = "Score: ${(rec.confidenceScore * 100).roundToInt()}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            if (rec.reason.isNotBlank()) {
                                Text(
                                    text = "Moderation reason: ${rec.reason}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (rec.appealStatus == "PENDING" && rec.appealReason.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ChampagneGold.copy(alpha = 0.16f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Owner Appeal: ${rec.appealReason}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            // Safe image previews (flagged explicit images require explicit moderator reveal tap)
                            if (rec.imageUrls.isNotEmpty()) {
                                if (!revealFlaggedImages) {
                                    OutlinedButton(
                                        onClick = { revealFlaggedImages = true },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reveal flagged preview (${rec.imageUrls.size} photo(s))")
                                    }
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(rec.imageUrls.take(5)) { url ->
                                            AsyncImage(
                                                model = url,
                                                contentDescription = "Listing preview",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                                            )
                                        }
                                    }
                                }
                            }

                            if (canModerate) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            reviewReasonInput = "Verified safe and compliant by administrator."
                                            reviewTarget = rec to "APPROVE"
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Approve", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            reviewReasonInput = ""
                                            reviewTarget = rec to "REQUEST_CHANGES"
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Changes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            reviewReasonInput = ""
                                            reviewTarget = rec to "REJECT"
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Reject", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    reviewTarget?.let { (rec, decision) ->
        Dialog(
            onDismissRequest = { if (!isSubmittingReview) reviewTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Confirm $decision",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Listing: ${rec.itemTitle.ifBlank { rec.itemId }}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = reviewReasonInput,
                        onValueChange = { reviewReasonInput = it },
                        label = { Text("Audit review reason") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            enabled = !isSubmittingReview,
                            onClick = { reviewTarget = null }
                        ) {
                            Text("Cancel")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            enabled = !isSubmittingReview && (decision == "APPROVE" || reviewReasonInput.trim().length >= 5),
                            modifier = Modifier.testTag("mod_review_confirm_btn"),
                            onClick = {
                                scope.launch {
                                    isSubmittingReview = true
                                    onReviewDecision(rec.itemId, decision, reviewReasonInput)
                                        .onSuccess {
                                            statusMessage = "Recorded $decision for \"${rec.itemTitle}\" in audit log."
                                            reviewTarget = null
                                            onLoadQueue(selectedBucket).onSuccess { records = it }
                                        }
                                        .onFailure {
                                            statusMessage = it.localizedMessage ?: "Failed to record review decision."
                                        }
                                    isSubmittingReview = false
                                }
                            }
                        ) { Text("Confirm") }
                    }
                }
            }
        }
    }
}

// =========================================================================
// PHASE 4 & 5: OWNER STUDIO BOOKING AUTO-ACCEPT SETTINGS & APPEAL DIALOG
// =========================================================================

@Composable
fun OwnerAutoAcceptSettingsCard(
    ownerCategories: List<String>,
    onLoadSettings: suspend () -> Result<OwnerAutoAcceptSettingsRecord>,
    onSaveSettings: suspend (OwnerAutoAcceptSettingsRecord) -> Result<OwnerAutoAcceptSettingsRecord>
) {
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<OwnerAutoAcceptSettingsRecord?>(null) }
    var isExpanded by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        onLoadSettings().onSuccess { settings = it }
    }

    val current = settings ?: OwnerAutoAcceptSettingsRecord()
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (current.autoAcceptEnabled) EmeraldSuccess.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("owner_auto_accept_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Automatically accept eligible rental requests",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (!current.platformAutoAcceptEnabled) {
                            "Temporarily disabled platform-wide by administration."
                        } else if (current.autoAcceptEnabled) {
                            "ON • Checks stock, dates, KYC, serviceability & payment atomically."
                        } else {
                            "OFF • All incoming requests require your manual approval."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = current.autoAcceptEnabled,
                    enabled = !isSaving && current.platformAutoAcceptEnabled,
                    onCheckedChange = { nextEnabled ->
                        val updated = current.copy(autoAcceptEnabled = nextEnabled)
                        settings = updated
                        // Toggle saves immediately so owners can disable Auto-Accept without delay
                        scope.launch {
                            isSaving = true
                            onSaveSettings(updated)
                                .onSuccess {
                                    settings = it
                                    feedback = if (nextEnabled) "Auto-Accept enabled." else "Auto-Accept disabled immediately."
                                }
                                .onFailure {
                                    settings = current
                                    feedback = it.localizedMessage ?: "Failed to update Auto-Accept."
                                }
                            isSaving = false
                        }
                    },
                    modifier = Modifier.testTag("owner_auto_accept_switch")
                )
            }

            feedback?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = SlateBlue, fontWeight = FontWeight.SemiBold)
            }

            TextButton(
                onClick = { isExpanded = !isExpanded },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                modifier = Modifier.testTag("owner_auto_accept_configure_btn")
            ) {
                Text(if (isExpanded) "Hide Auto-Accept rules" else "Configure duration, notice, stock & delivery rules")
                Icon(
                    if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }

            if (isExpanded) {
                var minHoursText by remember(current.minRentalHours) { mutableStateOf(current.minRentalHours.toString()) }
                var maxHoursText by remember(current.maxRentalHours) { mutableStateOf(current.maxRentalHours.toString()) }
                var noticeText by remember(current.minNoticeHours) { mutableStateOf(current.minNoticeHours.toString()) }
                var bufferText by remember(current.minRemainingStockBuffer) { mutableStateOf(current.minRemainingStockBuffer.toString()) }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = minHoursText,
                        onValueChange = { minHoursText = it.filter(Char::isDigit) },
                        label = { Text("Min hrs") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxHoursText,
                        onValueChange = { maxHoursText = it.filter(Char::isDigit) },
                        label = { Text("Max hrs") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = noticeText,
                        onValueChange = { noticeText = it.filter(Char::isDigit) },
                        label = { Text("Min notice (hrs)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = bufferText,
                        onValueChange = { bufferText = it.filter(Char::isDigit) },
                        label = { Text("Stock buffer") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Allowed Fulfillment Methods", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val methods = listOf(
                        "CUSTOMER_PICKUP" to "Pickup",
                        "VENDOR_DELIVERY" to "Owner Delivery",
                        "COURIER_DELIVERY" to "Courier"
                    )
                    items(methods) { (code, label) ->
                        val selected = code in current.allowedDeliveryMethods
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = if (selected) {
                                    current.allowedDeliveryMethods - code
                                } else {
                                    current.allowedDeliveryMethods + code
                                }
                                if (next.isNotEmpty()) {
                                    settings = current.copy(allowedDeliveryMethods = next)
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }

                if (ownerCategories.isNotEmpty()) {
                    Text(
                        "Eligible Categories (leave empty for all)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ownerCategories.distinct()) { cat ->
                            val selected = cat in current.eligibleCategories
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) current.eligibleCategories - cat else current.eligibleCategories + cat
                                    settings = current.copy(eligibleCategories = next)
                                },
                                label = { Text(cat) }
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        val toSave = current.copy(
                            minRentalHours = minHoursText.toIntOrNull()?.coerceIn(1, 8760) ?: 24,
                            maxRentalHours = maxHoursText.toIntOrNull()?.coerceIn(1, 8760) ?: 720,
                            minNoticeHours = noticeText.toIntOrNull()?.coerceIn(0, 168) ?: 0,
                            minRemainingStockBuffer = bufferText.toIntOrNull()?.coerceIn(0, 50) ?: 0
                        )
                        scope.launch {
                            isSaving = true
                            onSaveSettings(toSave)
                                .onSuccess {
                                    settings = it
                                    feedback = "Auto-Accept rules saved."
                                }
                                .onFailure {
                                    feedback = it.localizedMessage ?: "Failed to save Auto-Accept rules."
                                }
                            isSaving = false
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("owner_auto_accept_save_btn")
                ) {
                    Text("Save Auto-Accept Rules", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun ListingAppealDialog(
    itemTitle: String,
    rejectionReason: String,
    onDismiss: () -> Unit,
    onSubmitAppeal: suspend (reason: String) -> Result<Unit>
) {
    val scope = rememberCoroutineScope()
    var appealText by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("Appeal Moderation Decision") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Listing: $itemTitle", fontWeight = FontWeight.SemiBold)
                if (rejectionReason.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = WarmIvory,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Moderation reason: $rejectionReason",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = appealText,
                    onValueChange = { appealText = it },
                    label = { Text("Explain why this listing complies with RentSphere policy") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("appeal_reason_input")
                )
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSubmitting && appealText.trim().length >= 10,
                onClick = {
                    scope.launch {
                        isSubmitting = true
                        errorMsg = null
                        onSubmitAppeal(appealText.trim())
                            .onSuccess { onDismiss() }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to submit appeal." }
                        isSubmitting = false
                    }
                },
                modifier = Modifier.testTag("appeal_submit_btn")
            ) { Text("Submit Appeal") }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) { Text("Cancel") }
        }
    )
}
