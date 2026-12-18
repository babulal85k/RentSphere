package com.rentsphere.app.ui.taker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.BookingLifecycleMapper
import com.rentsphere.app.ui.common.BookingLifecycleStepper
import com.rentsphere.app.ui.common.RentSphereEmptyState
import com.rentsphere.app.ui.common.RentSphereStatusPill
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.util.RazorpayCheckoutManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatPaiseAsInr(paise: Long): String {
    val rupees = paise / 100.0
    return if (paise % 100L == 0L) "₹${paise / 100L}" else String.format(Locale.US, "₹%.2f", rupees)
}

private fun formatEpoch(ms: Long): String {
    if (ms <= 0L) return "Pending"
    return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(ms))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CartAndCheckoutDialog(
    user: UserProfile,
    cartItems: List<CartItem>,
    initialPinCode: String,
    onValidateCart: suspend (String) -> Result<ValidatedCartSummary>,
    onUpdateQuantity: (CartItem, Int) -> Unit,
    onRemoveCartItem: (String) -> Unit,
    onCreateCheckout: suspend (paymentMethod: String, pinCode: String, address: String, idempotencyKey: String) -> Result<CheckoutOrderRecord>,
    onCreateCheckoutPaymentOrder: suspend (checkoutId: String, paymentMethod: String, paymentChannel: String) -> Result<Map<String, Any>>,
    onVerifyPayment: suspend (paymentId: String, gatewayOrderId: String, gatewayPaymentId: String, gatewaySignature: String) -> Result<Map<String, Any>>,
    onExpireCheckout: suspend (checkoutId: String, reason: String) -> Result<Unit>,
    onDismiss: () -> Unit,
    onGoToBookings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var destinationPin by remember { mutableStateOf(initialPinCode.ifBlank { user.pinCode }) }
    var deliveryAddress by remember { mutableStateOf(user.address) }
    var selectedPaymentMethod by remember { mutableStateOf(PaymentMethod.ONLINE_ESCROW) }
    var selectedChannel by remember { mutableStateOf("UPI") }

    var isValidating by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var validationSummary by remember { mutableStateOf<ValidatedCartSummary?>(null) }

    var isSubmittingCheckout by remember { mutableStateOf(false) }
    var checkoutError by remember { mutableStateOf<String?>(null) }
    var activeIdempotencyKey by remember(cartItems.size) { mutableStateOf(UUID.randomUUID().toString()) }

    var completedCheckout by remember { mutableStateOf<CheckoutOrderRecord?>(null) }
    var createdOrderData by remember { mutableStateOf<Map<String, Any>?>(null) }
    var paymentStepStatus by remember { mutableStateOf<String?>(null) }
    var paymentVerified by remember { mutableStateOf(false) }
    var isVerifyingPayment by remember { mutableStateOf(false) }

    suspend fun runValidation() {
        if (cartItems.isEmpty()) {
            validationSummary = ValidatedCartSummary(allValid = false, empty = true)
            validationError = null
            return
        }
        isValidating = true
        validationError = null
        onValidateCart(destinationPin.trim())
            .onSuccess { validationSummary = it }
            .onFailure { validationError = it.localizedMessage ?: "Failed to validate cart." }
        isValidating = false
    }

    LaunchedEffect(cartItems, destinationPin) {
        runValidation()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ShoppingCart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Rental Cart & Checkout", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (completedCheckout != null) "Checkout ${completedCheckout!!.id}"
                        else "${cartItems.size} item(s) • Server-validated multi-owner checkout",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))

            val checkoutRecord = completedCheckout
            if (checkoutRecord != null) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.12f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Checkout Created Atomically", fontWeight = FontWeight.Bold, color = SuccessGreen)
                                }
                                Text("Parent Checkout ID: ${checkoutRecord.id}", style = MaterialTheme.typography.bodySmall)
                                Text("Linked Bookings (${checkoutRecord.bookingIds.size}): ${checkoutRecord.bookingIds.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                                Text("Distinct Owners: ${checkoutRecord.ownerIds.size} (Each owner approves independently)", style = MaterialTheme.typography.bodySmall)
                                Text("Total Payable: ${formatPaiseAsInr(checkoutRecord.totalPayablePaise)} (Deposit ${formatPaiseAsInr(checkoutRecord.totalDepositPaise)})", fontWeight = FontWeight.SemiBold)
                                Text("Status: ${checkoutRecord.status}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (checkoutRecord.paymentMethod != "CASH_ON_DELIVERY" && createdOrderData != null) {
                        val orderMap = createdOrderData!!
                        val payId = (orderMap["paymentId"] as? String).orEmpty()
                        val orderId = (orderMap["gatewayOrderId"] as? String).orEmpty()
                        val keyId = (orderMap["keyId"] as? String).orEmpty()
                        val amountPaise = (orderMap["amountPaise"] as? Number)?.toLong() ?: checkoutRecord.totalPayablePaise
                        val disclosure = (orderMap["disclosure"] as? String).orEmpty()
                        item {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text("Razorpay Secure Checkout", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    }
                                    Text("Order ID: $orderId • Payable: ${formatPaiseAsInr(amountPaise)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text("Payment Ref: $payId", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (disclosure.isNotBlank()) {
                                        Text(disclosure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (paymentStepStatus != null) {
                                        Text(
                                            paymentStepStatus!!,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (paymentVerified) SuccessGreen else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (!paymentVerified) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    val activity = context.findActivity()
                                                    if (activity == null) {
                                                        paymentStepStatus = "Unable to access host screen to open Razorpay."
                                                        return@Button
                                                    }
                                                    paymentStepStatus = "Opening Razorpay Checkout..."
                                                    RazorpayCheckoutManager.launchCheckout(
                                                        activity = activity,
                                                        request = RazorpayCheckoutManager.CheckoutLaunchRequest(
                                                            internalPaymentId = payId,
                                                            keyId = keyId,
                                                            gatewayOrderId = orderId,
                                                            amountPaise = amountPaise,
                                                            description = "RentSphere Checkout #${checkoutRecord.id.take(10)}",
                                                            prefillName = user.fullName,
                                                            prefillEmail = user.effectiveEmail,
                                                            prefillPhone = user.effectivePhone,
                                                            preferredMethod = selectedChannel
                                                        ),
                                                        onSuccess = { payload ->
                                                            scope.launch {
                                                                isVerifyingPayment = true
                                                                paymentStepStatus = "Verifying Razorpay signature with server..."
                                                                onVerifyPayment(
                                                                    payId,
                                                                    payload.gatewayOrderId,
                                                                    payload.gatewayPaymentId,
                                                                    payload.gatewaySignature
                                                                ).onSuccess { res ->
                                                                    paymentVerified = true
                                                                    paymentStepStatus = "Payment verified & captured (${res["status"] ?: "CAPTURED"})."
                                                                }.onFailure { err ->
                                                                    paymentStepStatus = "Server verification failed: ${err.localizedMessage}"
                                                                }
                                                                isVerifyingPayment = false
                                                            }
                                                        },
                                                        onError = { _, msg ->
                                                            paymentStepStatus = msg
                                                        }
                                                    )
                                                },
                                                enabled = !isVerifyingPayment && orderId.isNotBlank(),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                if (isVerifyingPayment) {
                                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Verifying...")
                                                } else {
                                                    Text("Pay ${formatPaiseAsInr(amountPaise)} with Razorpay")
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        onExpireCheckout(checkoutRecord.id, "Borrower cancelled pending payment")
                                                            .onSuccess {
                                                                paymentStepStatus = "Unpaid checkout expired & stock released."
                                                            }
                                                            .onFailure {
                                                                paymentStepStatus = it.localizedMessage
                                                            }
                                                    }
                                                },
                                                enabled = !isVerifyingPayment
                                            ) {
                                                Text("Cancel")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                onDismiss()
                                onGoToBookings()
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("View My Bookings & Timeline", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else if (cartItems.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RentSphereEmptyState(
                        icon = Icons.Rounded.ShoppingCartCheckout,
                        title = "Your rental cart is empty",
                        description = "Open any item to select rental dates, quantity, and Add to Cart."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isValidating) {
                        item {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    if (!validationError.isNullOrBlank()) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(validationError!!, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { scope.launch { runValidation() } }) { Text("Retry") }
                                }
                            }
                        }
                    }

                    val groups = validationSummary?.ownerGroups.orEmpty()
                    if (groups.isNotEmpty()) {
                        groups.forEach { group ->
                            item(key = "hdr_${group.ownerId}") {
                                Text(
                                    "Owner: ${group.ownerName.ifBlank { group.ownerId }} • Group Total ${formatPaiseAsInr(group.subtotalPayablePaise)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(group.lines, key = { it.cartItemId.ifBlank { it.itemId } }) { line ->
                                val rawItem = cartItems.find { it.id == line.cartItemId || it.itemId == line.itemId }
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (line.isValid) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(line.itemTitle.ifBlank { rawItem?.itemTitle ?: "Item" }, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                            if (rawItem != null) {
                                                IconButton(onClick = { onRemoveCartItem(rawItem.id) }, modifier = Modifier.size(28.dp)) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                        Text(
                                            "${formatEpoch(line.requestedStartAt)} → ${formatEpoch(line.requestedEndAt)} • ${line.deliveryMethod}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Qty:", style = MaterialTheme.typography.labelMedium)
                                            Spacer(Modifier.width(6.dp))
                                            OutlinedIconButton(
                                                onClick = { if (rawItem != null && rawItem.quantity > 1) onUpdateQuantity(rawItem, rawItem.quantity - 1) },
                                                enabled = rawItem != null && rawItem.quantity > 1,
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease quantity", modifier = Modifier.size(14.dp))
                                            }
                                            Text("  ${line.quantity}  ", fontWeight = FontWeight.Bold)
                                            OutlinedIconButton(
                                                onClick = { if (rawItem != null && rawItem.quantity < 50) onUpdateQuantity(rawItem, rawItem.quantity + 1) },
                                                enabled = rawItem != null && rawItem.quantity < 50,
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = "Increase quantity", modifier = Modifier.size(14.dp))
                                            }
                                            Spacer(Modifier.weight(1f))
                                            line.pricing?.let { p ->
                                                Text(formatPaiseAsInr(p.grandTotalPaise), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        if (!line.isValid && !line.failureReason.isNullOrBlank()) {
                                            Text(
                                                "Blocked: ${line.failureReason}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(cartItems, key = { it.id }) { line ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(line.itemTitle, fontWeight = FontWeight.Bold)
                                        Text("Qty: ${line.quantity} • ${line.numberOfPeriods} periods", style = MaterialTheme.typography.bodySmall)
                                    }
                                    IconButton(onClick = { onRemoveCartItem(line.id) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                                    }
                                }
                            }
                        }
                    }

                    // Delivery address & PIN
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Delivery Address & PIN Code", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    value = destinationPin,
                                    onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) destinationPin = it },
                                    label = { Text("Delivery PIN Code") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = deliveryAddress,
                                    onValueChange = { deliveryAddress = it },
                                    label = { Text("Full Street Address / Landmark") },
                                    maxLines = 2,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Payment Mode
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Payment Method & Deposit Disclosure", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                PaymentMethod.entries.forEach { method ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().clickable { selectedPaymentMethod = method }
                                    ) {
                                        RadioButton(selected = selectedPaymentMethod == method, onClick = { selectedPaymentMethod = method })
                                        Column {
                                            Text(method.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                            Text(method.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                if (selectedPaymentMethod == PaymentMethod.ONLINE_ESCROW) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("UPI", "CARD_AUTH_HOLD").forEach { ch ->
                                            FilterChip(
                                                selected = selectedChannel == ch,
                                                onClick = { selectedChannel = ch },
                                                label = { Text(if (ch == "UPI") "UPI / Collected Deposit" else "Card Hold") }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Server totals summary
                    validationSummary?.let { summary ->
                        item {
                            Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Authoritative Server Breakdown", fontWeight = FontWeight.Bold)
                                    CheckoutRow("Rental Charges", formatPaiseAsInr(summary.totalRentalChargePaise))
                                    if (summary.totalDiscountsPaise > 0L) {
                                        CheckoutRow("Discounts", "-${formatPaiseAsInr(summary.totalDiscountsPaise)}")
                                    }
                                    CheckoutRow("Delivery Fees", formatPaiseAsInr(summary.totalDeliveryFeePaise))
                                    CheckoutRow("Taxes (GST)", formatPaiseAsInr(summary.totalTaxesPaise))
                                    CheckoutRow("Refundable Deposits", formatPaiseAsInr(summary.totalDepositPaise))
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    CheckoutRow("Total Payable", formatPaiseAsInr(summary.totalPayablePaise), bold = true)
                                }
                            }
                        }
                    }

                    if (!checkoutError.isNullOrBlank()) {
                        item {
                            Text(checkoutError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                val canPlace = !isValidating && !isSubmittingCheckout && (validationSummary?.allValid == true)
                Button(
                    onClick = {
                        scope.launch {
                            isSubmittingCheckout = true
                            checkoutError = null
                            val res = onCreateCheckout(
                                selectedPaymentMethod.id,
                                destinationPin.trim(),
                                deliveryAddress.trim(),
                                activeIdempotencyKey
                            )
                            res.onSuccess { order ->
                                completedCheckout = order
                                onCreateCheckoutPaymentOrder(
                                    order.id,
                                    selectedPaymentMethod.id,
                                    if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "COD" else selectedChannel
                                ).onSuccess { payData ->
                                    createdOrderData = payData
                                }.onFailure { err ->
                                    paymentStepStatus = "Checkout created; payment order pending: ${err.localizedMessage}"
                                }
                            }.onFailure { err ->
                                checkoutError = err.localizedMessage ?: "Checkout failed."
                            }
                            isSubmittingCheckout = false
                        }
                    },
                    enabled = canPlace,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    if (isSubmittingCheckout) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Reserving Inventory...", fontWeight = FontWeight.Bold)
                    } else {
                        Text(
                            if (validationSummary?.allValid == true) "Confirm Multi-Item Checkout (${formatPaiseAsInr(validationSummary!!.totalPayablePaise)})"
                            else "Resolve Blocked Cart Items to Checkout",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckoutRow(label: String, value: String, bold: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingDetailsAndTimelineDialog(
    booking: BookingRequest,
    observeDeposit: (String) -> Flow<SecurityDepositRecord?> = { flowOf(null) },
    observeReturnRequests: (String) -> Flow<List<ReturnRequestRecord>> = { flowOf(emptyList()) },
    observeInspection: (String) -> Flow<ReturnInspectionRecord?> = { flowOf(null) },
    onLoadTimeline: suspend (String) -> Result<List<BookingEventRecord>>,
    onCancelBooking: suspend (bookingId: String, reason: String) -> Result<Unit>,
    onCreatePaymentOrder: suspend (bookingId: String, paymentMethod: String, paymentChannel: String) -> Result<Map<String, Any>>,
    onVerifyPayment: suspend (paymentId: String, gatewayOrderId: String, gatewayPaymentId: String, gatewaySignature: String) -> Result<Map<String, Any>>,
    onRespondToInspection: (suspend (inspectionId: String, decision: String, notes: String) -> Result<Map<String, Any>>)? = null,
    onOpenDispute: ((BookingRequest) -> Unit)? = null,
    onOpenSupport: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val depositRecord by remember(booking.id) { observeDeposit(booking.id) }.collectAsState(initial = null)
    val returnRequests by remember(booking.id) { observeReturnRequests(booking.id) }.collectAsState(initial = emptyList())
    val inspection by remember(booking.id) { observeInspection(booking.id) }.collectAsState(initial = null)

    var timelineEvents by remember { mutableStateOf<List<BookingEventRecord>>(emptyList()) }
    var isLoadingTimeline by remember { mutableStateOf(true) }
    var timelineError by remember { mutableStateOf<String?>(null) }

    var actionStatus by remember { mutableStateOf<String?>(null) }
    var isProcessingAction by remember { mutableStateOf(false) }

    var showCancelConfirm by remember { mutableStateOf(false) }
    var cancelReason by remember { mutableStateOf("") }

    var createdOrder by remember { mutableStateOf<Map<String, Any>?>(null) }
    var bookingPaymentChannel by remember { mutableStateOf("UPI") }

    suspend fun loadTimeline() {
        isLoadingTimeline = true
        timelineError = null
        onLoadTimeline(booking.id)
            .onSuccess { timelineEvents = it }
            .onFailure { timelineError = it.localizedMessage ?: "Failed to load booking timeline." }
        isLoadingTimeline = false
    }

    LaunchedEffect(booking.id) {
        loadTimeline()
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
                            Text(booking.itemTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                            Text("Booking #${booking.id.take(10)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Booking Lifecycle",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            RentSphereStatusPill(
                                text = booking.status.displayTitle,
                                tone = BookingLifecycleMapper.statusTone(booking.status)
                            )
                        }
                        BookingLifecycleStepper(status = booking.status)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        if (!booking.checkoutId.isNullOrBlank()) {
                            Text("Checkout Batch: ${booking.checkoutId}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Rental Window: ${booking.formattedStartDate} → ${booking.formattedEndDate}", style = MaterialTheme.typography.bodySmall)
                        Text("Quantity: ${booking.quantity} unit(s) • Return Method: ${booking.returnMethod}", style = MaterialTheme.typography.bodySmall)
                        if (!booking.destinationPinCode.isNullOrBlank()) {
                            Text("Destination PIN: ${booking.destinationPinCode} • ${booking.deliveryAddress}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "Logistics Tracking: ${booking.trackingNumber ?: "No external courier tracking assigned yet (manual state updated by host)"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (booking.status == BookingStatus.PENDING_PAYMENT || booking.status == BookingStatus.PAYMENT_FAILED) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("Pay with Razorpay", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "Total Payable: ₹${booking.grandTotalInr} (includes refundable deposit ₹${booking.refundableDepositInr})",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("UPI", "CARD", "NETBANKING").forEach { channel ->
                                    FilterChip(
                                        selected = bookingPaymentChannel == channel,
                                        onClick = { bookingPaymentChannel = channel },
                                        label = { Text(channel) }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    val activity = context.findActivity()
                                    if (activity == null) {
                                        actionStatus = "Unable to access host screen to open Razorpay."
                                        return@Button
                                    }
                                    scope.launch {
                                        isProcessingAction = true
                                        actionStatus = "Creating secure Razorpay order..."
                                        onCreatePaymentOrder(booking.id, "ONLINE_ESCROW", bookingPaymentChannel)
                                            .onSuccess { ord ->
                                                createdOrder = ord
                                                val payId = (ord["paymentId"] as? String).orEmpty()
                                                val ordId = (ord["gatewayOrderId"] as? String).orEmpty()
                                                val keyId = (ord["keyId"] as? String).orEmpty()
                                                val amountPaise = (ord["amountPaise"] as? Number)?.toLong() ?: (booking.grandTotalInr.toLong() * 100L)
                                                actionStatus = "Opening Razorpay Checkout..."
                                                RazorpayCheckoutManager.launchCheckout(
                                                    activity = activity,
                                                    request = RazorpayCheckoutManager.CheckoutLaunchRequest(
                                                        internalPaymentId = payId,
                                                        keyId = keyId,
                                                        gatewayOrderId = ordId,
                                                        amountPaise = amountPaise,
                                                        description = "Rental: ${booking.itemTitle}",
                                                        prefillName = booking.takerName,
                                                        prefillEmail = booking.takerEmail,
                                                        preferredMethod = bookingPaymentChannel
                                                    ),
                                                    onSuccess = { payload ->
                                                        scope.launch {
                                                            isProcessingAction = true
                                                            actionStatus = "Verifying Razorpay signature with server..."
                                                            onVerifyPayment(
                                                                payId,
                                                                payload.gatewayOrderId,
                                                                payload.gatewayPaymentId,
                                                                payload.gatewaySignature
                                                            ).onSuccess {
                                                                actionStatus = "Payment verified & captured successfully!"
                                                                loadTimeline()
                                                            }.onFailure { err ->
                                                                actionStatus = "Payment verification failed: ${err.localizedMessage}"
                                                            }
                                                            isProcessingAction = false
                                                        }
                                                    },
                                                    onError = { _, msg ->
                                                        actionStatus = msg
                                                        isProcessingAction = false
                                                    }
                                                )
                                            }
                                            .onFailure {
                                                actionStatus = it.localizedMessage ?: "Failed to create Razorpay order."
                                                isProcessingAction = false
                                            }
                                    }
                                },
                                enabled = !isProcessingAction,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isProcessingAction) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Processing Razorpay...")
                                } else {
                                    Text(if (createdOrder == null) "Pay ₹${booking.grandTotalInr} with Razorpay" else "Retry Razorpay Payment")
                                }
                            }
                            createdOrder?.let { ord ->
                                val ordId = (ord["gatewayOrderId"] as? String).orEmpty()
                                val disclosure = (ord["disclosure"] as? String).orEmpty()
                                if (ordId.isNotBlank()) {
                                    Text("Razorpay Order: $ordId", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (disclosure.isNotBlank()) {
                                    Text(disclosure, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Deposit Status Card
            item {
                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Security Deposit & Settlement Status", fontWeight = FontWeight.Bold)
                        val dep = depositRecord
                        if (dep != null) {
                            Text("Mode: ${dep.depositMode} • Status: ${dep.status}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text("Amount: ${formatPaiseAsInr(dep.amountPaise)} • Refunded: ${formatPaiseAsInr(dep.refundedAmountPaise)} • Deducted: ${formatPaiseAsInr(dep.deductedAmountPaise)}", style = MaterialTheme.typography.bodySmall)
                            if (dep.disclosure.isNotBlank()) {
                                Text(dep.disclosure, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            Text("Security Deposit: ₹${booking.refundableDepositInr} (${booking.paymentMethod})", style = MaterialTheme.typography.bodySmall)
                            Text("Tracked independently from rental revenue; released only after return verification.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Return & Inspection Outcome Card
            if (returnRequests.isNotEmpty() || inspection != null) {
                item {
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Return & Inspection Outcome", fontWeight = FontWeight.Bold)
                            returnRequests.firstOrNull()?.let { rr ->
                                Text("Latest Return Request: ${rr.status} (${rr.returnMethod})", style = MaterialTheme.typography.bodySmall)
                                Text("Requested Slot: ${rr.requestedDate} • ${rr.requestedTimeSlot}", style = MaterialTheme.typography.labelSmall)
                            }
                            inspection?.let { insp ->
                                val gradeText = insp.condition.ifBlank { insp.conditionGrade }
                                Text("After-Return Condition: $gradeText (${insp.status})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                if (insp.beforeCondition.isNotBlank()) {
                                    Text("Before Handover Condition: ${insp.beforeCondition}", style = MaterialTheme.typography.labelSmall)
                                }
                                if (insp.missingAccessories.isNotEmpty()) {
                                    Text("Missing Accessories: ${insp.missingAccessories.joinToString()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                                val claimAmt = maxOf(insp.claimAmountPaise, insp.deductionPaise)
                                if (claimAmt > 0L) {
                                    Text("Proposed Deduction: ${formatPaiseAsInr(claimAmt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                val noteText = insp.vendorNotes.ifBlank { insp.notes }
                                if (noteText.isNotBlank()) {
                                    Text("Inspector Notes: $noteText", style = MaterialTheme.typography.bodySmall)
                                }
                                if (insp.evidenceImages.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(insp.evidenceImages) { imgUrl ->
                                            AsyncImage(
                                                model = imgUrl,
                                                contentDescription = null,
                                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                    }
                                }
                                Text("Borrower Response: ${insp.borrowerResponse}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                if (insp.borrowerResponse == "PENDING" && onRespondToInspection != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    isProcessingAction = true
                                                    onRespondToInspection(insp.id, "ACCEPTED", "Accepted by borrower")
                                                        .onSuccess {
                                                            actionStatus = "Inspection accepted; proceeding to deposit settlement."
                                                            loadTimeline()
                                                        }
                                                        .onFailure { actionStatus = it.localizedMessage }
                                                    isProcessingAction = false
                                                }
                                            },
                                            enabled = !isProcessingAction,
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Accept") }
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    isProcessingAction = true
                                                    onRespondToInspection(insp.id, "CONTESTED", "Borrower contesting claim")
                                                        .onSuccess {
                                                            actionStatus = "Inspection contested. Open a dispute to submit counter-evidence."
                                                            onOpenDispute?.invoke(booking)
                                                        }
                                                        .onFailure { actionStatus = it.localizedMessage }
                                                    isProcessingAction = false
                                                }
                                            },
                                            enabled = !isProcessingAction,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Contest") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!actionStatus.isNullOrBlank()) {
                item {
                    Text(actionStatus!!, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
            }

            // Authoritative Timeline
            item {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Booking Event Timeline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { scope.launch { loadTimeline() } }) { Text("Refresh") }
                }
            }

            if (isLoadingTimeline) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            } else if (!timelineError.isNullOrBlank()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(timelineError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { loadTimeline() } }) { Text("Retry") }
                    }
                }
            } else if (timelineEvents.isEmpty()) {
                item {
                    Text("No timeline events recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(timelineEvents, key = { it.id.ifBlank { "${it.eventType}_${it.createdAt}" } }) { ev ->
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(ev.eventType, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                Text(ev.formattedDate, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(ev.summary, style = MaterialTheme.typography.bodySmall)
                            Text("Transition: ${ev.fromStatus ?: "NEW"} → ${ev.toStatus} (${ev.actorRole})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // Actions footer
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (booking.status in listOf(
                            BookingStatus.PENDING_PAYMENT,
                            BookingStatus.PAYMENT_FAILED,
                            BookingStatus.PENDING_APPROVAL,
                            BookingStatus.APPROVED_AWAITING_PICKUP
                        )
                    ) {
                        OutlinedButton(
                            onClick = { showCancelConfirm = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel Booking")
                        }
                    }
                    if (onOpenDispute != null && booking.status in listOf(
                            BookingStatus.ACTIVE_IN_USE,
                            BookingStatus.RETURN_REQUESTED,
                            BookingStatus.RETURN_SCHEDULED,
                            BookingStatus.RETURN_IN_TRANSIT,
                            BookingStatus.RETURN_RECEIVED,
                            BookingStatus.RETURN_INSPECTION_PENDING,
                            BookingStatus.RETURN_INSPECTED,
                            BookingStatus.DEPOSIT_SETTLEMENT_PENDING
                        )
                    ) {
                        OutlinedButton(
                            onClick = { onOpenDispute(booking) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Open Dispute")
                        }
                    }
                    FilledTonalButton(
                        onClick = onOpenSupport,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Need Help")
                    }
                }
            }
        }
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("Cancel Booking") },
            text = {
                OutlinedTextField(
                    value = cancelReason,
                    onValueChange = { cancelReason = it },
                    label = { Text("Cancellation reason") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isProcessingAction = true
                            onCancelBooking(booking.id, cancelReason.ifBlank { "Cancelled by borrower" })
                                .onSuccess {
                                    actionStatus = "Booking cancelled cleanly."
                                    loadTimeline()
                                }
                                .onFailure { actionStatus = it.localizedMessage }
                            isProcessingAction = false
                            showCancelConfirm = false
                        }
                    }
                ) { Text("Confirm Cancel") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) { Text("Back") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentsAndRefundsDialog(
    payments: List<PaymentRecord>,
    refunds: List<RefundRecord>,
    checkouts: List<CheckoutOrderRecord>,
    onReconcilePayment: suspend (String) -> Result<Map<String, Any>>,
    onReconcileRefund: suspend (String) -> Result<Map<String, Any>>,
    onExpireCheckout: suspend (String, String) -> Result<Unit>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var tabIndex by remember { mutableIntStateOf(0) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Payments, Refunds & Checkouts", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tabIndex) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Receipts (${payments.size})") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Refunds (${refunds.size})") })
                Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Checkouts (${checkouts.size})") })
            }

            if (!statusBanner.isNullOrBlank()) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(statusBanner!!, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (tabIndex) {
                    0 -> {
                        if (payments.isEmpty()) {
                            item { Text("No payment receipts recorded yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(payments, key = { it.id }) { pay ->
                                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Text(formatPaiseAsInr(pay.amountPaise), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            Badge { Text(pay.status) }
                                        }
                                        Text("Payment ID: ${pay.id}", style = MaterialTheme.typography.bodySmall)
                                        Text("Booking: ${pay.bookingId} • Method: ${pay.paymentMethod} (${pay.depositMode})", style = MaterialTheme.typography.bodySmall)
                                        if (!pay.gatewayOrderId.isNullOrBlank()) {
                                            Text("Order: ${pay.gatewayOrderId} • Gateway Ref: ${pay.gatewayPaymentId?.ifBlank { null } ?: "Pending"}", style = MaterialTheme.typography.labelSmall)
                                        }
                                        Text("Created: ${formatEpoch(pay.createdAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (pay.provider != "COD_OFFLINE" && !pay.gatewayPaymentId.isNullOrBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        onReconcilePayment(pay.id)
                                                            .onSuccess { statusBanner = "Payment ${pay.id} reconciled with provider." }
                                                            .onFailure { statusBanner = "Reconciliation failed: ${it.localizedMessage}" }
                                                    }
                                                }
                                            ) { Text("Reconcile Gateway Status") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (refunds.isEmpty()) {
                            item { Text("No refunds initiated yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(refunds, key = { it.id }) { ref ->
                                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Text(formatPaiseAsInr(ref.amountPaise), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            Badge { Text(ref.status) }
                                        }
                                        Text("Refund ID: ${ref.id} • Booking: ${ref.bookingId}", style = MaterialTheme.typography.bodySmall)
                                        if (ref.reason.isNotBlank()) {
                                            Text("Reason: ${ref.reason}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("Gateway Refund ID: ${ref.gatewayRefundId.ifBlank { "Awaiting gateway" }}", style = MaterialTheme.typography.labelSmall)
                                        if (ref.status == "PENDING") {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        onReconcileRefund(ref.id)
                                                            .onSuccess { statusBanner = "Refund ${ref.id} status updated." }
                                                            .onFailure { statusBanner = "Refund check failed: ${it.localizedMessage}" }
                                                    }
                                                }
                                            ) { Text("Verify Refund Status") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        if (checkouts.isEmpty()) {
                            item { Text("No multi-item checkouts found.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(checkouts, key = { it.id }) { chk ->
                                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Text("Checkout ${chk.id.take(10)}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                            Badge { Text(chk.status) }
                                        }
                                        Text("${chk.itemCount} item(s) across ${chk.ownerIds.size} owner(s) • Total ${formatPaiseAsInr(chk.totalPayablePaise)}", style = MaterialTheme.typography.bodySmall)
                                        Text("Bookings: ${chk.bookingIds.joinToString(", ")}", style = MaterialTheme.typography.labelSmall)
                                        if (chk.status == "PENDING_PAYMENT") {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        onExpireCheckout(chk.id, "Expired by borrower from receipts screen")
                                                            .onSuccess { statusBanner = "Checkout ${chk.id} expired and stock released." }
                                                            .onFailure { statusBanner = it.localizedMessage }
                                                    }
                                                }
                                            ) { Text("Expire & Release Reservation") }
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
}
