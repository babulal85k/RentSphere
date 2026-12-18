package com.rentsphere.app.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.BookingStatus
import com.rentsphere.app.ui.theme.*

enum class StatusTone {
    PRIMARY,
    SECONDARY,
    SUCCESS,
    WARNING,
    ERROR,
    NEUTRAL
}

@Composable
fun RentSphereCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    contentPadding: PaddingValues = PaddingValues(RentSphereSpacing.lg),
    content: @Composable ColumnScope.() -> Unit
) {
    val cardShape = RoundedCornerShape(16.dp)
    val cardBorder = BorderStroke(1.dp, borderColor)
    val cardColors = CardDefaults.cardColors(containerColor = containerColor)
    val cardElevation = CardDefaults.cardElevation(defaultElevation = RentSphereElevation.card)

    if (onClick != null) {
        Card(
            onClick = onClick,
            shape = cardShape,
            border = cardBorder,
            colors = cardColors,
            elevation = cardElevation,
            modifier = modifier
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Card(
            shape = cardShape,
            border = cardBorder,
            colors = cardColors,
            elevation = cardElevation,
            modifier = modifier
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

@Composable
fun RentSpherePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    icon: ImageVector? = null
) {
    Button(
        onClick = onClick,
        enabled = enabled && !isLoading,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = modifier.heightIn(min = RentSphereSpacing.minTouchTarget)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun RentSphereOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier.heightIn(min = RentSphereSpacing.minTouchTarget)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun RentSphereTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    isError: Boolean = false,
    supportingText: String? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder) }) else null,
        leadingIcon = if (leadingIcon != null) ({
            Icon(leadingIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }) else null,
        isError = isError,
        supportingText = if (!supportingText.isNullOrBlank()) ({ Text(supportingText) }) else null,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun RentSphereStatusPill(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val (bg, fg) = when (tone) {
        StatusTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
        StatusTone.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        StatusTone.SUCCESS -> SuccessContainerLight to SuccessGreen
        StatusTone.WARNING -> WarningContainerLight to WarningAmber
        StatusTone.ERROR -> ErrorContainerLight to ErrorRed
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RentSphereSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    countBadge: Int? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (countBadge != null) {
                    RentSphereStatusPill(text = countBadge.toString(), tone = StatusTone.PRIMARY)
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (actionLabel != null && onActionClick != null) {
            TextButton(onClick = onActionClick) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun RentSphereLoadingState(
    message: String = "Loading...",
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun RentSphereEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    RentSphereCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                RentSpherePrimaryButton(text = actionLabel, onClick = onAction)
            }
        }
    }
}

@Composable
fun RentSphereErrorState(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    RentSphereCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = ErrorContainerLight.copy(alpha = 0.55f),
        borderColor = ErrorRed.copy(alpha = 0.35f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = "Error", tint = ErrorRed)
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = OnErrorContainerLight,
                modifier = Modifier.weight(1f)
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text("Retry", fontWeight = FontWeight.Bold, color = ErrorRed)
                }
            }
        }
    }
}

/**
 * Authoritative visual Booking Lifecycle Stepper strictly driven by backend BookingStatus.
 * Never mutates or overrides backend state.
 */
object BookingLifecycleMapper {
    val standardSteps: List<String> = listOf("Booked", "Approved", "Handover", "Active", "Return", "Done")

    fun activeStepIndex(status: BookingStatus): Int = when (status) {
        BookingStatus.PENDING_PAYMENT, BookingStatus.PENDING_APPROVAL -> 0
        BookingStatus.APPROVED_AWAITING_PICKUP -> 1
        BookingStatus.READY_FOR_HANDOVER -> 2
        BookingStatus.ACTIVE_IN_USE -> 3
        BookingStatus.RETURN_REQUESTED,
        BookingStatus.RETURN_SCHEDULED,
        BookingStatus.RETURN_IN_TRANSIT,
        BookingStatus.RETURN_RECEIVED,
        BookingStatus.RETURN_INSPECTION_PENDING,
        BookingStatus.RETURN_INSPECTED,
        BookingStatus.DEPOSIT_SETTLEMENT_PENDING -> 4
        BookingStatus.COMPLETED, BookingStatus.COMPLETED_RETURNED -> 5
        BookingStatus.DECLINED,
        BookingStatus.CANCELLED,
        BookingStatus.PAYMENT_FAILED,
        BookingStatus.EXPIRED,
        BookingStatus.DISPUTED -> -1
    }

    fun statusTone(status: BookingStatus): StatusTone = when (status) {
        BookingStatus.COMPLETED, BookingStatus.COMPLETED_RETURNED, BookingStatus.ACTIVE_IN_USE -> StatusTone.SUCCESS
        BookingStatus.APPROVED_AWAITING_PICKUP, BookingStatus.READY_FOR_HANDOVER -> StatusTone.PRIMARY
        BookingStatus.PENDING_PAYMENT,
        BookingStatus.PENDING_APPROVAL,
        BookingStatus.RETURN_REQUESTED,
        BookingStatus.RETURN_SCHEDULED,
        BookingStatus.RETURN_IN_TRANSIT,
        BookingStatus.RETURN_RECEIVED,
        BookingStatus.RETURN_INSPECTION_PENDING,
        BookingStatus.RETURN_INSPECTED,
        BookingStatus.DEPOSIT_SETTLEMENT_PENDING -> StatusTone.WARNING
        BookingStatus.DECLINED,
        BookingStatus.CANCELLED,
        BookingStatus.PAYMENT_FAILED,
        BookingStatus.EXPIRED,
        BookingStatus.DISPUTED -> StatusTone.ERROR
    }
}

@Composable
fun BookingLifecycleStepper(
    status: BookingStatus,
    modifier: Modifier = Modifier
) {
    val activeIdx = BookingLifecycleMapper.activeStepIndex(status)
    val steps = BookingLifecycleMapper.standardSteps

    if (activeIdx < 0) {
        val (label, icon) = when (status) {
            BookingStatus.DISPUTED -> "Dispute Under Arbitration" to Icons.Rounded.Gavel
            BookingStatus.PAYMENT_FAILED -> "Payment Failed — Retry Required" to Icons.Rounded.ErrorOutline
            BookingStatus.DECLINED -> "Declined by Owner" to Icons.Rounded.Cancel
            BookingStatus.CANCELLED -> "Booking Cancelled" to Icons.Rounded.Block
            BookingStatus.EXPIRED -> "Reservation Expired" to Icons.Rounded.TimerOff
            else -> status.displayTitle to Icons.Rounded.Info
        }
        RentSphereStatusPill(
            text = label,
            tone = StatusTone.ERROR,
            icon = icon,
            modifier = modifier.semantics { contentDescription = "Booking status: $label" }
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "Booking stage ${activeIdx + 1} of ${steps.size}: ${status.displayTitle}"
            },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            steps.forEachIndexed { idx, _ ->
                val isCompleted = idx < activeIdx || status.isCompletedState
                val isCurrent = idx == activeIdx && !status.isCompletedState
                val dotColor = when {
                    isCompleted -> SuccessGreen
                    isCurrent -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outline
                }

                Box(
                    modifier = Modifier
                        .size(if (isCurrent) 14.dp else 11.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (isCompleted) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(8.dp))
                    }
                }

                if (idx < steps.lastIndex) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(2.5.dp)
                            .background(if (idx < activeIdx) SuccessGreen else MaterialTheme.colorScheme.outline)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            steps.forEachIndexed { idx, label ->
                val isHighlighted = idx <= activeIdx
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (idx == activeIdx) FontWeight.Bold else FontWeight.Normal,
                    color = if (isHighlighted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
