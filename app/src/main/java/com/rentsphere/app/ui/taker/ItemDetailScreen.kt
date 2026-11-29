package com.rentsphere.app.ui.taker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import com.rentsphere.app.ui.theme.TertiaryLight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(
    item: RentalItem,
    user: UserProfile,
    initialScope: GeoScope = GeoScope.HYPER_LOCAL,
    reviews: List<ItemReview>,
    onDismiss: () -> Unit,
    onConfirmBooking: (days: Int, delayStart: Int, partner: DeliveryPartner?, scope: GeoScope) -> Unit = { _, _, _, _ -> },
    onConfirmBookingAdv: ((durationMode: String, periods: Int, startMs: Long, endMs: Long, partner: DeliveryPartner?, scope: GeoScope, returnMethod: String, paymentMethod: String) -> Unit)? = null,
    onSubmitReview: (rating: Int, comment: String) -> Unit = { _, _ -> },
    onEditItem: (() -> Unit)? = null
) {
    BackHandler(onBack = onDismiss)

    val isOwner = (user.uid.isNotBlank() && user.uid == item.ownerId) || user.role == UserRole.ADMIN

    var selectedScope by remember { mutableStateOf(initialScope) }
    val isLocalScope = selectedScope == GeoScope.HYPER_LOCAL
    var selectedPaymentMethod by remember(selectedScope) {
        mutableStateOf(
            if (isLocalScope) PaymentMethod.CASH_ON_DELIVERY else PaymentMethod.ONLINE_ESCROW
        )
    }
    var selectedDurationMode by remember { mutableStateOf(RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) }
    var selectedReturnMethod by remember { mutableStateOf(ReturnMethod.VENDOR_PICKUP) }
    var rentalDays by remember { mutableIntStateOf(3) }
    var fixedHours by remember { mutableIntStateOf(48) }
    var delayStartDays by remember { mutableIntStateOf(0) }
    var selectedPartner by remember { mutableStateOf<DeliveryPartner?>(DeliveryPartner.BLUEDART_AIR) }

    val allImages = item.allDisplayImages()
    var selectedImageIndex by remember { mutableIntStateOf(0) }

    var isAddingReview by remember { mutableStateOf(false) }
    var reviewRating by remember { mutableIntStateOf(5) }
    var reviewComment by remember { mutableStateOf("") }

    val baseRentalPaise = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
        rentalDays * item.dailyRateInr * 100L
    } else {
        (fixedHours * item.dailyRateInr * 100L) / 24L
    }

    val discountPaise = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS && rentalDays >= 14) {
        (baseRentalPaise * 10L) / 100L
    } else if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS && rentalDays >= 7) {
        (baseRentalPaise * 5L) / 100L
    } else {
        0L
    }

    val netRentalChargePaise = baseRentalPaise - discountPaise
    val securityDepositPaise = item.securityDepositInr * 100L
    val deliveryFeePaise = selectedScope.logisticsFeeInr * 100L
    val taxPaise = (netRentalChargePaise * 18L) / 100L
    val totalEscrowPaise = netRentalChargePaise + securityDepositPaise + deliveryFeePaise + taxPaise
    val totalPayable = (totalEscrowPaise / 100L).toInt()
    val subtotal = (netRentalChargePaise / 100L).toInt()
    val damageShield = ((subtotal * 0.05).toInt())

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        item.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        if (isOwner) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Text(
                                    if (user.role == UserRole.ADMIN) "Admin Mode" else "Owner Mode",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                "₹${item.dailyRateInr}/day",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 6.dp,
                shadowElevation = 16.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            if (isOwner) "₹${item.dailyRateInr}/day" else "Total Escrow: ₹$totalPayable",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            if (isOwner) "Your Active Listing • Dep: ₹${item.securityDepositInr}"
                            else "$rentalDays days • ₹${item.securityDepositInr} deposit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isOwner && onEditItem != null) {
                        Button(
                            onClick = {
                                onEditItem()
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Edit Asset", fontWeight = FontWeight.Bold)
                        }
                    } else if (!isOwner) {
                        val isDurationValid = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
                            val minP = item.rentalSettings?.minimumPeriods ?: 1
                            val maxP = item.rentalSettings?.maximumPeriods ?: 30
                            rentalDays in minP..maxP
                        } else {
                            val minH = item.rentalSettings?.minimumDurationHours ?: 24
                            val maxH = item.rentalSettings?.maximumDurationHours ?: 720
                            fixedHours in minH..maxH
                        }
                        val canBook = item.isStockAvailable && isDurationValid

                        Button(
                            onClick = {
                                if (onConfirmBookingAdv != null) {
                                    val startMs = System.currentTimeMillis() + (delayStartDays * 24L * 3600L * 1000L)
                                    val agreedMs = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
                                        rentalDays * 24L * 3600L * 1000L
                                    } else {
                                        fixedHours * 3600L * 1000L
                                    }
                                    onConfirmBookingAdv(
                                        selectedDurationMode.name,
                                        rentalDays,
                                        startMs,
                                        startMs + agreedMs,
                                        selectedPartner,
                                        selectedScope,
                                        selectedReturnMethod.name,
                                        selectedPaymentMethod.id
                                    )
                                } else {
                                    onConfirmBooking(rentalDays, delayStartDays, selectedPartner, selectedScope)
                                }
                                onDismiss()
                            },
                            enabled = canBook,
                            shape = RoundedCornerShape(12.dp),
                            colors = if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) ButtonDefaults.buttonColors(containerColor = SuccessGreen) else ButtonDefaults.buttonColors(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) Icons.Rounded.Payments else Icons.Rounded.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    !item.isStockAvailable -> "Out of Stock"
                                    !isDurationValid -> "Duration Invalid"
                                    selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY -> "Rent (Cash on Delivery)"
                                    else -> "Rent & Get OTP"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Close")
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
            ) {
                // ==========================================
                // 1. MULTI-PHOTO VIEWER / CAROUSEL
                // ==========================================
                if (allImages.isNotEmpty()) {
                    val currentImageUrl = allImages.getOrElse(selectedImageIndex) { allImages.first() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        AsyncImage(
                            model = currentImageUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Top Badges
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Verified,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "RentSphere Verified",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            if (allImages.size > 1) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                                ) {
                                    Text(
                                        "${selectedImageIndex + 1} / ${allImages.size} Photos",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        // Recent Condition Badge
                        if (currentImageUrl == item.recentConditionImageUrl && item.recentConditionImageUrl.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    "📸 Recent Condition Verified",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    // Multi-Image Thumbnails
                    if (allImages.size > 1) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(items = allImages) { imgUrl: String ->
                                val index = allImages.indexOf(imgUrl)
                                val isSelected = index == selectedImageIndex
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable { selectedImageIndex = index }
                                ) {
                                    AsyncImage(
                                        model = imgUrl,
                                        contentDescription = "Thumbnail $index",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }

                // ==========================================
                // 2. CORE DETAILS & SPECIFICATIONS
                // ==========================================
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SuggestionChip(
                                onClick = {},
                                label = { Text(item.category) },
                                shape = RoundedCornerShape(8.dp)
                            )
                            SuggestionChip(
                                onClick = {},
                                label = { Text("Up to ${item.maxSupportedScope.title}") },
                                shape = RoundedCornerShape(8.dp)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(TertiaryLight.copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("★ ${item.rating}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = TertiaryLight)
                            Spacer(Modifier.width(4.dp))
                            Text("(${reviews.size} reviews)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

                    // Usable Stock & Duration Limits Strip
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                item.usableStock <= 0 -> MaterialTheme.colorScheme.errorContainer
                                item.usableStock == 1 -> MaterialTheme.colorScheme.tertiaryContainer
                                else -> MaterialTheme.colorScheme.primaryContainer
                            }
                        ) {
                            Text(
                                text = when {
                                    item.usableStock <= 0 -> "Out of Stock"
                                    item.usableStock == 1 -> "Only 1 unit remaining!"
                                    else -> "${item.usableStock} units available for rent"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    item.usableStock <= 0 -> MaterialTheme.colorScheme.onErrorContainer
                                    item.usableStock == 1 -> MaterialTheme.colorScheme.onTertiaryContainer
                                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        val minH = item.rentalSettings?.minimumDurationHours ?: 24
                        val maxD = (item.rentalSettings?.maximumDurationHours ?: 720) / 24
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "Min: ${minH}h • Max: ${maxD}d",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${item.city.ifBlank { "Local Area" }}, ${item.state}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Fulfillment & Delivery Coverage Card
                    Spacer(Modifier.height(10.dp))
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (item.allowVendorDelivery) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.LocalShipping, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "Vendor delivery up to ${item.maxVendorDeliveryDistanceKm.toInt()} km radius (Fee: ₹${item.vendorDeliveryFeeInr})",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            if (item.allowCustomerPickup) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "Customer store pickup: ${item.pickupAddress.ifBlank { item.city }} (PIN: ${item.pickupPinCode.ifBlank { "Verified" }})",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Owner Card
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.ownerName.ifBlank { "Verified Renter" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Verified Asset Host • RentSphere Member",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    "Verified",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text("About This Item", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        item.description.ifBlank { "No detailed description provided by owner. Feel free to contact the host upon booking." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.3
                    )

                    Spacer(Modifier.height(20.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(16.dp))

                    // ==========================================
                    // 3. ALL RENT OPTIONS & ESCROW CONFIGURATION
                    // ==========================================
                    Text("Rental Configuration & Options", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))

                    // A. GeoScope Selection
                    Text("1. Geographic Logistics Scope", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GeoScope.entries.forEach { scope ->
                            val isSelected = selectedScope == scope
                            val isSupported = scope.ordinal <= item.maxSupportedScope.ordinal
                            FilterChip(
                                selected = isSelected,
                                onClick = { if (isSupported) selectedScope = scope },
                                enabled = isSupported,
                                label = { Text(scope.title.substringBefore(" "), style = MaterialTheme.typography.labelSmall) },
                                leadingIcon = if (isSelected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                } else null,
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // B. Rental Duration Mode & Stepper
                    Text("2. Rental Duration Model", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RentalDurationMode.entries.forEach { mode ->
                            val isSelected = selectedDurationMode == mode
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedDurationMode = mode },
                                label = { Text(mode.title, style = MaterialTheme.typography.labelSmall) },
                                leadingIcon = if (isSelected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                } else null,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedIconButton(
                                onClick = { if (rentalDays > 1) rentalDays-- },
                                enabled = rentalDays > 1,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease periods")
                            }
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "$rentalDays Periods (× 24h)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${rentalDays * 24} hours total",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedIconButton(
                                onClick = { if (rentalDays < 30) rentalDays++ },
                                enabled = rentalDays < 30,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase periods")
                            }
                            Spacer(Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Rental: ₹$subtotal", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                if (discountPaise > 0L) {
                                    Text("Saved ₹${discountPaise / 100L}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedIconButton(
                                onClick = { if (fixedHours > 24) fixedHours -= 12 },
                                enabled = fixedHours > 24,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease hours")
                            }
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "$fixedHours Hours Exact",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${fixedHours / 24}d ${fixedHours % 24}h agreed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedIconButton(
                                onClick = { if (fixedHours < 720) fixedHours += 12 },
                                enabled = fixedHours < 720,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase hours")
                            }
                            Spacer(Modifier.weight(1f))
                            Text("Rental: ₹$subtotal", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // C. Return Method Selection
                    Text("3. Return Workflow Method", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    ReturnMethod.entries.forEach { method ->
                        val isSelected = selectedReturnMethod == method
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clickable { selectedReturnMethod = method }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedReturnMethod = method }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(method.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Text(method.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // D. Delay Start Options
                    Text("4. Handover Schedule", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            0 to "Start Today",
                            1 to "Tomorrow (+1d)",
                            2 to "In 2 Days (+2d)",
                            3 to "In 3 Days (+3d)"
                        ).forEach { (delay, label) ->
                            FilterChip(
                                selected = delayStartDays == delay,
                                onClick = { delayStartDays = delay },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // E. Delivery Partner Selection
                    Text("5. Handover & Delivery Partner", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    DeliveryPartner.entries.forEach { partner ->
                        val isSelected = selectedPartner == partner
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clickable { selectedPartner = partner }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedPartner = partner }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(partner.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${partner.serviceSpeed} • OTP Protected Handover",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // F. Payment Method Selection (Cash on Delivery for Local)
                    Text("6. Payment Settlement Mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    PaymentMethod.entries.forEach { method ->
                        val isCod = method == PaymentMethod.CASH_ON_DELIVERY
                        val isAllowed = !isCod || isLocalScope
                        val isSelected = selectedPaymentMethod == method && isAllowed
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clickable(enabled = isAllowed) {
                                    selectedPaymentMethod = method
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { if (isAllowed) selectedPaymentMethod = method },
                                    enabled = isAllowed
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            if (isCod) Icons.Rounded.Payments else Icons.Rounded.Shield,
                                            contentDescription = null,
                                            tint = if (isCod) SuccessGreen else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            method.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isAllowed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                                        )
                                        if (isCod && isLocalScope) {
                                            Spacer(Modifier.width(6.dp))
                                            Badge(
                                                containerColor = SuccessGreen.copy(alpha = 0.2f),
                                                contentColor = SuccessGreen
                                            ) { Text("Hyper-Local Special") }
                                        }
                                    }
                                    Text(
                                        if (!isAllowed) "Available exclusively for Hyper-Local handovers within 5 km"
                                        else method.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Escrow / Cash Breakdown Card
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "Cash on Delivery & Handover Summary"
                                else "Escrow Protection Summary",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("Payment Settlement", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "💵 Cash on Delivery (Pay at Handover)"
                                    else "🛡️ Prepaid Online Escrow",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) SuccessGreen else MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("Rental Charge (${if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) "$rentalDays × 24h" else "${fixedHours}h"})", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹$subtotal", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            if (discountPaise > 0L) {
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                    Text("Duration Period Discount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                                    Spacer(Modifier.weight(1f))
                                    Text("-₹${discountPaise / 100L}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("Applicable Taxes (GST 18%)", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹${taxPaise / 100L}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("${selectedScope.title} Logistics (${selectedPartner?.displayName?.substringBefore(" ") ?: "Standard"})", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹${selectedScope.logisticsFeeInr}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("100% Refundable Deposit (Commission Excluded)", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹${item.securityDepositInr}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 6.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "Payable on Delivery"
                                    else "Total Escrow Payable",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.weight(1f))
                                Text("₹$totalPayable", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                            }

                            Spacer(Modifier.height(14.dp))
                            if (isOwner && onEditItem != null) {
                                Button(
                                    onClick = {
                                        onEditItem()
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Edit Listing Details & Pricing", fontWeight = FontWeight.Bold)
                                }
                            } else if (!isOwner) {
                                Button(
                                    onClick = {
                                        if (onConfirmBookingAdv != null) {
                                            val startMs = System.currentTimeMillis() + (delayStartDays * 24L * 3600L * 1000L)
                                            val agreedMs = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
                                                rentalDays * 24L * 3600L * 1000L
                                            } else {
                                                fixedHours * 3600L * 1000L
                                            }
                                            onConfirmBookingAdv(
                                                selectedDurationMode.name,
                                                rentalDays,
                                                startMs,
                                                startMs + agreedMs,
                                                selectedPartner,
                                                selectedScope,
                                                selectedReturnMethod.name,
                                                selectedPaymentMethod.id
                                            )
                                        } else {
                                            onConfirmBooking(rentalDays, delayStartDays, selectedPartner, selectedScope)
                                        }
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) ButtonDefaults.buttonColors(containerColor = SuccessGreen) else ButtonDefaults.buttonColors(),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(
                                        if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) Icons.Rounded.Payments else Icons.Rounded.Shield,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "Book with Cash on Delivery & Get OTP"
                                        else "Pay Escrow & Generate Pickup OTP",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(16.dp))

                    // ==========================================
                    // 4. RATINGS & VERIFIED COMMENTS
                    // ==========================================
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Ratings & Reviews", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("★ ${item.rating} • ${reviews.size} verified borrower reviews", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = { isAddingReview = !isAddingReview },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.RateReview, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isAddingReview) "Cancel" else "Write Review", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (isAddingReview) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Leave a Rating & Comment", fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    (1..5).forEach { star ->
                                        Icon(
                                            imageVector = if (star <= reviewRating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                            contentDescription = "$star Stars",
                                            tint = TertiaryLight,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clickable { reviewRating = star }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = reviewComment,
                                    onValueChange = { reviewComment = it },
                                    label = { Text("Share feedback on item condition, durability, host handover...") },
                                    minLines = 3,
                                    maxLines = 5,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        if (reviewComment.isNotBlank()) {
                                            onSubmitReview(reviewRating, reviewComment)
                                            reviewComment = ""
                                            isAddingReview = false
                                        }
                                    },
                                    enabled = reviewComment.isNotBlank(),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Submit Verified Review")
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    if (reviews.isEmpty()) {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("No Reviews Yet", fontWeight = FontWeight.Bold)
                                Text(
                                    "Be the first borrower to rent and review this item!",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            reviews.forEach { review ->
                                Card(
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(review.authorName.ifBlank { "Verified Borrower" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                (1..5).forEach { star ->
                                                    Icon(
                                                        imageVector = if (star <= review.rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                        contentDescription = null,
                                                        tint = TertiaryLight,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                Spacer(Modifier.width(6.dp))
                                                Text(review.formattedDate, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        if (review.comment.isNotBlank()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                review.comment,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(60.dp))
                }
            }
        }
}
