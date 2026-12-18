package com.rentsphere.app.ui.common

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.SupportTicket
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.ui.theme.SuccessGreen
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HelpChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val isBot: Boolean,
    val text: String,
    val timestamp: String = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date()),
    val actionType: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpSupportDialog(
    user: UserProfile,
    onDismiss: () -> Unit,
    onSubmitTicket: (category: String, subject: String, message: String) -> Unit,
    focusedTicket: SupportTicket? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) } // 0: SphereBot AI, 1: Borrower FAQ, 2: Owner FAQ, 3: Raise Ticket
    var ticketCategory by remember { mutableStateOf("Booking & Escrow") }
    var ticketSubject by remember { mutableStateOf("") }
    var ticketMessage by remember { mutableStateOf("") }
    var ticketSent by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            // Focused support ticket banner when opened via SUPPORT_TICKET_UPDATED notification
            if (focusedTicket != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Ticket #${focusedTicket.id.take(8)} • ${focusedTicket.category}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = focusedTicket.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (focusedTicket.subject.isNotBlank()) {
                            Text(
                                text = focusedTicket.subject,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (focusedTicket.message.isNotBlank()) {
                            Text(
                                text = focusedTicket.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (focusedTicket.resolutionNotes.isNotBlank()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Latest Support Update: ${focusedTicket.resolutionNotes}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.SmartToy,
                            contentDescription = "Bot",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "SphereBot",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Online 24/7",
                                style = MaterialTheme.typography.labelSmall,
                                color = SuccessGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            "RentSphere AI Help & Support",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            // Navigation Tabs
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("AI Assistant") },
                    icon = { Icon(Icons.Rounded.Forum, null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Borrower FAQ") },
                    icon = { Icon(Icons.Rounded.Info, null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Owner FAQ") },
                    icon = { Icon(Icons.Rounded.Storefront, null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("Raise Ticket") },
                    icon = { Icon(Icons.Rounded.ConfirmationNumber, null, modifier = Modifier.size(18.dp)) }
                )
            }

            // Body Content based on Tab
            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> SphereBotChatSection(
                        user = user,
                        onOpenTicketTab = { prefillSubject, prefillCategory ->
                            ticketSubject = prefillSubject
                            if (prefillCategory.isNotBlank()) ticketCategory = prefillCategory
                            selectedTab = 3
                        }
                    )
                    1 -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BorrowerGuideSection()
                    }
                    2 -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RenterGuideSection()
                    }
                    3 -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TicketSubmissionSection(
                            category = ticketCategory,
                            onCategoryChange = { ticketCategory = it },
                            subject = ticketSubject,
                            onSubjectChange = { ticketSubject = it },
                            message = ticketMessage,
                            onMessageChange = { ticketMessage = it },
                            isSent = ticketSent,
                            onSubmit = {
                                onSubmitTicket(ticketCategory, ticketSubject, ticketMessage)
                                ticketSent = true
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SphereBotChatSection(
    user: UserProfile,
    onOpenTicketTab: (subject: String, category: String) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current

    val initialGreeting = remember(user.fullName) {
        val name = user.fullName.ifBlank { "there" }
        HelpChatMessage(
            isBot = true,
            text = "Hello $name! 👋 I'm SphereBot, your RentSphere Assistant.\n\nHow can I help you today? You can ask me anything about security deposits, 4-digit handover OTPs, returns, delivery PIN coverage, 5% damage shield, or extending rentals."
        )
    }

    var messages by remember { mutableStateOf(listOf(initialGreeting)) }
    var inputText by remember { mutableStateOf("") }

    val quickChips = listOf(
        "💰 Deposit Refund",
        "🔑 4-Digit Handover OTP",
        "🚚 Delivery & PIN",
        "🛡️ 5% Damage Shield",
        "⏱️ Extend Rental",
        "📦 How to List Item",
        "⚠️ Defective Item / Dispute",
        "📄 KYC Verification",
        "🙋 Talk to Human Support"
    )

    fun sendUserQuery(query: String) {
        if (query.isBlank()) return
        val userMsg = HelpChatMessage(isBot = false, text = query)
        val botReply = evaluateSphereBotQuery(query, user)
        messages = messages + userMsg + botReply
        inputText = ""
        coroutineScope.launch {
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Message History
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                ChatBubble(
                    message = msg,
                    onActionClick = {
                        if (msg.actionType == "OPEN_TICKET") {
                            onOpenTicketTab("Helpdesk Ticket from SphereBot", "Booking & Escrow")
                        }
                    }
                )
            }
        }

        // Quick Suggestion Chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(quickChips) { chipText ->
                SuggestionChip(
                    onClick = { sendUserQuery(chipText) },
                    label = { Text(chipText, style = MaterialTheme.typography.labelSmall) },
                    shape = RoundedCornerShape(12.dp)
                )
            }
        }

        // Input Field & Send Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Ask SphereBot anything...") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(20.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    sendUserQuery(inputText)
                    focusManager.clearFocus()
                })
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    sendUserQuery(inputText)
                    focusManager.clearFocus()
                },
                enabled = inputText.isNotBlank(),
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send",
                    tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: HelpChatMessage,
    onActionClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isBot) Arrangement.Start else Arrangement.End
    ) {
        if (message.isBot) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.SmartToy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
        }

        Column(
            modifier = Modifier.widthIn(max = 280.dp),
            horizontalAlignment = if (message.isBot) Alignment.Start else Alignment.End
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (message.isBot) 4.dp else 16.dp,
                    bottomEnd = if (message.isBot) 16.dp else 4.dp
                ),
                color = if (message.isBot) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                else MaterialTheme.colorScheme.primary,
                tonalElevation = if (message.isBot) 1.dp else 0.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (message.isBot) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onPrimary
                    )

                    if (message.actionType == "OPEN_TICKET") {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = onActionClick,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.ConfirmationNumber, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Support Ticket Desk", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = message.timestamp,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

private fun evaluateSphereBotQuery(query: String, user: UserProfile): HelpChatMessage {
    val q = query.lowercase(Locale.ROOT)
    return when {
        q.contains("deposit") || q.contains("refund") || q.contains("escrow") || q.contains("money") -> {
            HelpChatMessage(
                isBot = true,
                text = "💰 Security Deposit & Escrow Refund:\n\nYour 100% refundable deposit is safely secured in escrow throughout the rental. Once you hand the item back to the owner and the Return OTP is validated, your deposit unlocks immediately and is credited to your payment method or UPI instantly."
            )
        }
        q.contains("handover") || q.contains("otp") || q.contains("pickup code") || q.contains("4 digit") || q.contains("four digit") -> {
            HelpChatMessage(
                isBot = true,
                text = "🔑 4-Digit Handover OTP:\n\nWhen a booking is approved, RentSphere creates a private 4-digit Pickup OTP. ⚠️ Important: Never share this OTP over phone, email, or chat! Only share it in person with the owner or courier AFTER you have inspected the equipment and confirmed it works properly."
            )
        }
        q.contains("return") || q.contains("hand back") -> {
            HelpChatMessage(
                isBot = true,
                text = "🔄 Item Return Process:\n\nWhen returning the gear, the owner inspects the unit and gives you a Return OTP confirmation. Once verified, the active booking marks 'Completed' and your security deposit unlocks instantly."
            )
        }
        q.contains("damage") || q.contains("shield") || q.contains("broken") || q.contains("accident") -> {
            HelpChatMessage(
                isBot = true,
                text = "🛡️ 5% Escrow Damage Shield:\n\nEvery booking includes a 5% platform damage shield. In the rare event of minor cosmetic or accidental damage during legitimate use, this fund helps cover repair fees alongside the deposit so disputes are resolved peacefully."
            )
        }
        q.contains("pin") || q.contains("delivery") || q.contains("courier") || q.contains("shipping") || q.contains("distance") || q.contains("location") -> {
            HelpChatMessage(
                isBot = true,
                text = "🚚 Delivery & PIN Code Coverage:\n\nRentSphere automatically calculates delivery serviceability using your 6-digit Indian PIN code and the vendor's location. If an item is deliverable, you can choose door-step courier delivery. If marked 'Pickup Only', you can collect it directly from the vendor's verified store."
            )
        }
        q.contains("extend") || q.contains("delay") || q.contains("more days") || q.contains("duration") -> {
            HelpChatMessage(
                isBot = true,
                text = "⏱️ Extending Rental Duration:\n\nNeed the gear longer? Open your Active Rentals card and tap 'Request Extension'. Select your new return date. The vendor is notified instantly to approve the extension."
            )
        }
        q.contains("dispute") || q.contains("defective") || q.contains("fake") || q.contains("scam") || q.contains("wrong") -> {
            HelpChatMessage(
                isBot = true,
                text = "⚠️ Defective Item / Dispute Protection:\n\nIf the asset does not match its description or does not power on: DO NOT provide the Handover OTP! Tap 'Raise Dispute' on your booking card right away. Our Admin team will arbitrate, cancel the booking, and refund your money in full."
            )
        }
        q.contains("kyc") || q.contains("aadhaar") || q.contains("pan") || q.contains("verify") || q.contains("identity") -> {
            HelpChatMessage(
                isBot = true,
                text = "📄 KYC Identity Verification:\n\nRentSphere requires government ID verification (Aadhaar, PAN, Passport, or Driving License) for member safety. Go to Settings > KYC to upload your document. Our team reviews submissions within minutes."
            )
        }
        q.contains("list") || q.contains("earn") || q.contains("owner") || q.contains("renter") || q.contains("equipment") || q.contains("asset") -> {
            HelpChatMessage(
                isBot = true,
                text = "📦 How to List Equipment as an Owner:\n\nSwitch to the Owner/Vendor tab and tap '+ Add Asset'. Upload crisp photos, set your daily rate, security deposit, pickup PIN code, and serviceable area. Once approved by Admin, your equipment goes live for customers to rent!"
            )
        }
        q.contains("human") || q.contains("agent") || q.contains("ticket") || q.contains("support") || q.contains("contact") || q.contains("call") || q.contains("representative") -> {
            HelpChatMessage(
                isBot = true,
                text = "🙋 Connect to RentSphere Support:\n\nOur human support and escrow logistics team is available 24/7. Tap below to raise a priority support ticket, and an agent will follow up within 30 minutes.",
                actionType = "OPEN_TICKET"
            )
        }
        else -> {
            HelpChatMessage(
                isBot = true,
                text = "I understand you're asking about: \"$query\".\n\nI can assist you with:\n• 💰 Deposit & Escrow Refunds\n• 🔑 4-Digit Handover & Return OTPs\n• 🚚 Delivery & PIN Code Coverage\n• 🛡️ 5% Escrow Damage Shield\n• ⏱️ Rental Extensions & Booking Dates\n• 📄 KYC Verification\n\nTap 'Raise Ticket' anytime if you would like our human team to assist directly!"
            )
        }
    }
}

@Composable
private fun BorrowerGuideSection() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FaqCard(
            question = "How does the 4-Digit Handover OTP protect me?",
            answer = "When your booking is approved, RentSphere generates a private 4-digit Pickup OTP. The owner or delivery partner only gets compensated once you verify the item in person and hand over this OTP."
        )
        FaqCard(
            question = "When is my security deposit refunded?",
            answer = "Your 100% refundable deposit is held in escrow throughout the rental. Once the asset is returned and the owner confirms the return OTP, the deposit is instantly unlocked and refunded to your account."
        )
        FaqCard(
            question = "Can I delay the start or extend my rental?",
            answer = "Yes! You can choose a delayed start during checkout (up to +7 days). If you need more time during the rental, you can request an extension via the active rental card."
        )
        FaqCard(
            question = "What if the item is defective or disputed?",
            answer = "If the received asset does not match the description, do not share the Pickup OTP. Tap 'Raise Dispute' in your booking card and our Admin governance team will arbitrate and refund your deposit."
        )
    }
}

@Composable
private fun RenterGuideSection() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FaqCard(
            question = "What is the 5% Escrow Damage Shield?",
            answer = "RentSphere automatically includes a 5% platform damage shield on every booking. In the rare event of damage, this fund backs repairs in addition to the security deposit."
        )
        FaqCard(
            question = "How do interstate shipments work?",
            answer = "For State-Level and National rentals, integrated delivery partners (Blue Dart, Delhivery, DTDC, Speed Post) generate a tracked waybill. Hand over the package only after checking the tracking slip."
        )
        FaqCard(
            question = "Why does my listing say 'Pending Admin Approval'?",
            answer = "To prevent spam and counterfeit gear, new listings enter a brief verification queue. Our Admin team validates specifications before making it discoverable."
        )
    }
}

@Composable
private fun TicketSubmissionSection(
    category: String,
    onCategoryChange: (String) -> Unit,
    subject: String,
    onSubjectChange: (String) -> Unit,
    message: String,
    onMessageChange: (String) -> Unit,
    isSent: Boolean,
    onSubmit: () -> Unit
) {
    if (isSent) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(8.dp))
                Text("Support Ticket Raised Successfully", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("Our 24/7 Escrow & Logistics team will review your inquiry within 30 minutes.", style = MaterialTheme.typography.bodySmall)
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Select Inquiry Category", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            val categories = listOf("Booking & Escrow", "Logistics & Delivery", "Damage & Dispute", "Account & KYC")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                categories.take(2).forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { onCategoryChange(cat) },
                        label = { Text(cat) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                categories.drop(2).forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { onCategoryChange(cat) },
                        label = { Text(cat) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            OutlinedTextField(
                value = subject,
                onValueChange = onSubjectChange,
                label = { Text("Subject / Booking Reference") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = message,
                onValueChange = onMessageChange,
                label = { Text("Describe the issue in detail...") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = onSubmit,
                enabled = subject.isNotBlank() && message.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.ConfirmationNumber, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Submit Support Ticket")
            }
        }
    }
}

@Composable
private fun FaqCard(question: String, answer: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(question, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(answer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
