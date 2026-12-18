package com.rentsphere.app.ui.taker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.theme.ChampagneGold
import com.rentsphere.app.ui.theme.MidnightNavy
import com.rentsphere.app.ui.theme.PureWhite
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.ui.theme.TertiaryLight
import com.rentsphere.app.ui.theme.WarmIvory
import com.rentsphere.app.util.RentSphereImageRequests
import kotlinx.coroutines.launch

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
    onConfirmBookingResult: (suspend (durationMode: String, periods: Int, startMs: Long, endMs: Long, partner: DeliveryPartner?, scope: GeoScope, returnMethod: String, paymentMethod: String, idempotencyKey: String) -> Result<BookingRequest>)? = null,
    onSubmitReview: (rating: Int, comment: String) -> Unit = { _, _ -> },
    onRequireAuth: ((reason: String) -> Unit)? = null,
    onEditItem: (() -> Unit)? = null,
    initialPinCode: String = user.pinCode,
    onCalculatePrice: (suspend (itemId: String, durationMode: String, startAt: Long, endAt: Long, periods: Int, deliveryFeePaise: Long, qty: Int) -> Result<ServerPricingBreakdown>)? = null,
    onAddToCart: ((quantity: Int, durationMode: String, periods: Int, startMs: Long, endMs: Long, deliveryMethod: String, returnMethod: String, scope: GeoScope, partner: DeliveryPartner?, pinCode: String, address: String, instructions: String) -> Unit)? = null,
    onAddToCartResult: (suspend (quantity: Int, durationMode: String, periods: Int, startMs: Long, endMs: Long, deliveryMethod: String, returnMethod: String, scope: GeoScope, partner: DeliveryPartner?, pinCode: String, address: String, instructions: String) -> Result<Unit>)? = null,
    onReportListing: ((reason: String) -> Unit)? = null
) {
    BackHandler(onBack = onDismiss)
    val detailScope = rememberCoroutineScope()
    var isAddingToCart by remember { mutableStateOf(false) }
    var cartActionMessage by remember { mutableStateOf<String?>(null) }
    var cartActionError by remember { mutableStateOf<String?>(null) }
    var bookingAttemptIdempotencyKey by remember(item.id) { mutableStateOf(java.util.UUID.randomUUID().toString()) }

    val isOwner = (user.uid.isNotBlank() && user.uid == item.ownerId) || user.role == UserRole.ADMIN

    var selectedScope by remember { mutableStateOf(initialScope) }
    val isLocalScope = selectedScope == GeoScope.HYPER_LOCAL
    var selectedPaymentMethod by remember(selectedScope) {
        mutableStateOf(
            if (isLocalScope) PaymentMethod.CASH_ON_DELIVERY else PaymentMethod.ONLINE_ESCROW
        )
    }
    var selectedDeliveryMethod by remember(selectedScope) {
        mutableStateOf(
            when {
                isLocalScope && item.allowCustomerPickup -> "CUSTOMER_PICKUP"
                item.allowVendorDelivery -> "VENDOR_DELIVERY"
                else -> "COURIER_DELIVERY"
            }
        )
    }
    var selectedDurationMode by remember { mutableStateOf(RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) }
    var selectedReturnMethod by remember { mutableStateOf(ReturnMethod.VENDOR_PICKUP) }
    var rentalDays by rememberSaveable(item.id) { mutableIntStateOf(3) }
    var fixedHours by rememberSaveable(item.id) { mutableIntStateOf(48) }
    var delayStartDays by rememberSaveable(item.id) { mutableIntStateOf(0) }
    var customStartMillis by rememberSaveable(item.id) { mutableStateOf<Long?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var quantity by rememberSaveable(item.id) { mutableIntStateOf(1) }
    var deliveryPinCode by rememberSaveable(item.id) { mutableStateOf(initialPinCode.ifBlank { user.pinCode }) }
    var deliveryAddress by rememberSaveable(item.id) { mutableStateOf(user.address) }
    var deliveryInstructions by rememberSaveable(item.id) { mutableStateOf("") }
    var selectedPartner by remember { mutableStateOf<DeliveryPartner?>(DeliveryPartner.BLUEDART_AIR) }

    val allImages = remember(item.id, item.recentConditionImageUrl, item.imageUrl, item.imageUrls) {
        item.allDisplayImages()
    }
    var selectedImageIndex by rememberSaveable(item.id) { mutableIntStateOf(0) }
    var showGalleryFullscreen by rememberSaveable(item.id) { mutableStateOf(false) }
    var openGalleryInInspectionMode by rememberSaveable(item.id) { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var reportReason by remember { mutableStateOf("") }
    var isSubmittingBooking by remember { mutableStateOf(false) }

    var isAddingReview by remember { mutableStateOf(false) }
    var reviewRating by remember { mutableIntStateOf(5) }
    var reviewComment by remember { mutableStateOf("") }

    val effectiveStartMs = customStartMillis ?: (System.currentTimeMillis() + (delayStartDays * 24L * 3600L * 1000L))
    val agreedMs = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
        rentalDays * 24L * 3600L * 1000L
    } else {
        fixedHours * 3600L * 1000L
    }
    val effectiveEndMs = effectiveStartMs + agreedMs

    val deliveryFeePaise = if (selectedDeliveryMethod == "CUSTOMER_PICKUP") 0L else {
        when (selectedScope) {
            GeoScope.HYPER_LOCAL -> 0L
            GeoScope.CITY_WIDE -> maxOf(149, item.vendorDeliveryFeeInr) * 100L
            GeoScope.STATE_LEVEL -> 399 * 100L
            GeoScope.NATIONAL -> 799 * 100L
        }
    }

    var serverPricing by remember { mutableStateOf<ServerPricingBreakdown?>(null) }
    LaunchedEffect(
        item.id,
        selectedDurationMode,
        rentalDays,
        fixedHours,
        effectiveStartMs,
        deliveryFeePaise,
        quantity
    ) {
        onCalculatePrice?.invoke(
            item.id,
            selectedDurationMode.name,
            effectiveStartMs,
            effectiveEndMs,
            rentalDays,
            deliveryFeePaise,
            quantity
        )?.onSuccess { serverPricing = it }
    }

    val unitBaseRentalPaise = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) {
        rentalDays * item.dailyRateInr * 100L
    } else {
        (fixedHours * item.dailyRateInr * 100L) / 24L
    }
    val unitDiscountPaise = if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS && rentalDays >= 30) {
        (unitBaseRentalPaise * 20L) / 100L
    } else if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS && rentalDays >= 7) {
        (unitBaseRentalPaise * 10L) / 100L
    } else {
        0L
    }

    val rentalChargePaise = serverPricing?.rentalChargePaise ?: (unitBaseRentalPaise * quantity)
    val discountPaise = serverPricing?.discountsPaise ?: (unitDiscountPaise * quantity)
    val netRentalChargePaise = maxOf(0L, rentalChargePaise - discountPaise)
    val securityDepositPaise = serverPricing?.securityDepositPaise ?: (item.securityDepositInr * 100L * quantity)
    val activeDeliveryFeePaise = serverPricing?.deliveryFeePaise ?: deliveryFeePaise
    val taxPaise = serverPricing?.taxesPaise ?: (((netRentalChargePaise + activeDeliveryFeePaise) * 18L) / 100L)
    val totalPayablePaise = serverPricing?.grandTotalPaise ?: (netRentalChargePaise + securityDepositPaise + activeDeliveryFeePaise + taxPaise)
    val totalPayable = (totalPayablePaise / 100L).toInt()
    val subtotal = (netRentalChargePaise / 100L).toInt()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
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
                            if (!isOwner && onReportListing != null) {
                                IconButton(
                                    onClick = {
                                        if (user.isGuest) {
                                            onRequireAuth?.invoke("Sign in to report a listing.")
                                        } else {
                                            showReportDialog = true
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.Flag, contentDescription = "Report Listing")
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
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        },
        bottomBar = {
            Surface(
                tonalElevation = 0.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isOwner) "₹${item.dailyRateInr}/day" else "Total: ₹$totalPayable",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            if (isOwner) "Your Active Listing • Dep: ₹${item.securityDepositInr}"
                            else "${quantity}u × ${rentalDays}d • Dep ₹${securityDepositPaise / 100L}",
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
                        val canBook = item.isStockAvailable && isDurationValid && quantity <= item.usableStock && !isSubmittingBooking

                        if (onAddToCart != null || onAddToCartResult != null) {
                            OutlinedButton(
                                onClick = {
                                    if (user.isGuest) {
                                        onRequireAuth?.invoke("Sign in or create an account to save items to your cart.")
                                        return@OutlinedButton
                                    }
                                    if (isAddingToCart) return@OutlinedButton
                                    val suspendHandler = onAddToCartResult
                                    if (suspendHandler != null) {
                                        detailScope.launch {
                                            isAddingToCart = true
                                            cartActionError = null
                                            cartActionMessage = null
                                            suspendHandler(
                                                quantity,
                                                selectedDurationMode.name,
                                                rentalDays,
                                                effectiveStartMs,
                                                effectiveEndMs,
                                                selectedDeliveryMethod,
                                                selectedReturnMethod.name,
                                                selectedScope,
                                                selectedPartner,
                                                deliveryPinCode,
                                                deliveryAddress,
                                                deliveryInstructions
                                            )
                                                .onSuccess { cartActionMessage = "Added to your shopping bag" }
                                                .onFailure { err -> cartActionError = err.localizedMessage ?: "Unable to add item to cart." }
                                            isAddingToCart = false
                                        }
                                    } else {
                                        onAddToCart?.invoke(
                                            quantity,
                                            selectedDurationMode.name,
                                            rentalDays,
                                            effectiveStartMs,
                                            effectiveEndMs,
                                            selectedDeliveryMethod,
                                            selectedReturnMethod.name,
                                            selectedScope,
                                            selectedPartner,
                                            deliveryPinCode,
                                            deliveryAddress,
                                            deliveryInstructions
                                        )
                                    }
                                },
                                enabled = !isAddingToCart && (user.isGuest || canBook),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                            ) {
                                if (isAddingToCart) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.AddShoppingCart, contentDescription = "Add to Cart", modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Button(
                            onClick = {
                                if (user.isGuest) {
                                    onRequireAuth?.invoke("Sign in or create a free RentSphere account to book equipment.")
                                    return@Button
                                }
                                if (isSubmittingBooking) return@Button
                                isSubmittingBooking = true
                                cartActionError = null
                                cartActionMessage = null
                                if (onConfirmBookingResult != null) {
                                    detailScope.launch {
                                        val res = onConfirmBookingResult(
                                            selectedDurationMode.name,
                                            rentalDays,
                                            effectiveStartMs,
                                            effectiveEndMs,
                                            selectedPartner,
                                            selectedScope,
                                            selectedReturnMethod.name,
                                            selectedPaymentMethod.id,
                                            bookingAttemptIdempotencyKey
                                        )
                                        isSubmittingBooking = false
                                        res.onSuccess {
                                            bookingAttemptIdempotencyKey = java.util.UUID.randomUUID().toString()
                                        }.onFailure { err ->
                                            cartActionError = err.localizedMessage ?: "Could not complete booking. Please try again."
                                        }
                                    }
                                } else {
                                    if (onConfirmBookingAdv != null) {
                                        onConfirmBookingAdv(
                                            selectedDurationMode.name,
                                            rentalDays,
                                            effectiveStartMs,
                                            effectiveEndMs,
                                            selectedPartner,
                                            selectedScope,
                                            selectedReturnMethod.name,
                                            selectedPaymentMethod.id
                                        )
                                    } else {
                                        onConfirmBooking(rentalDays, delayStartDays, selectedPartner, selectedScope)
                                    }
                                    onDismiss()
                                }
                            },
                            enabled = !isSubmittingBooking && (user.isGuest || canBook),
                            shape = RoundedCornerShape(12.dp),
                            colors = if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY && !user.isGuest) ButtonDefaults.buttonColors(containerColor = SuccessGreen) else ButtonDefaults.buttonColors(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            if (isSubmittingBooking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Booking...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(
                                    if (user.isGuest) Icons.Rounded.Lock else if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) Icons.Rounded.Payments else Icons.Rounded.Shield,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when {
                                        user.isGuest -> "Sign In to Rent"
                                        !item.isStockAvailable -> "Out of Stock"
                                        !isDurationValid -> "Duration Invalid"
                                        selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY -> "Book COD"
                                        else -> "Book Now"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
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
                    val safeIndex = selectedImageIndex.coerceIn(0, allImages.lastIndex)
                    val heroPagerState = rememberPagerState(
                        initialPage = safeIndex,
                        pageCount = { allImages.size }
                    )

                    LaunchedEffect(heroPagerState.currentPage) {
                        if (selectedImageIndex != heroPagerState.currentPage) {
                            selectedImageIndex = heroPagerState.currentPage
                        }
                    }
                    LaunchedEffect(safeIndex) {
                        if (heroPagerState.currentPage != safeIndex) {
                            heroPagerState.scrollToPage(safeIndex)
                        }
                    }

                    val currentImageUrl = allImages.getOrElse(safeIndex) { allImages.first() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(276.dp)
                            .background(MidnightNavy)
                    ) {
                        val detailContext = LocalContext.current
                        HorizontalPager(
                            state = heroPagerState,
                            beyondViewportPageCount = 1,
                            key = { idx -> "${idx}_${allImages[idx]}" },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("detail_hero_pager")
                        ) { pageIdx ->
                            val heroUrl = allImages[pageIdx]
                            val heroRequest = remember(heroUrl) {
                                RentSphereImageRequests.detailHero(detailContext, heroUrl)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Open full screen photo gallery"
                                    ) {
                                        selectedImageIndex = pageIdx
                                        openGalleryInInspectionMode = false
                                        showGalleryFullscreen = true
                                    }
                                    .testTag("detail_hero_image_$pageIdx")
                            ) {
                                AsyncImage(
                                    model = heroRequest,
                                    contentDescription = "${item.title}, photo ${pageIdx + 1} of ${allImages.size}. Tap to view full screen.",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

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
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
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

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MidnightNavy.copy(alpha = 0.82f),
                                border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    "${safeIndex + 1} / ${allImages.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = WarmIvory,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Recent Condition Badge (factual listing metadata only)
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

                        // Direct Inspection Mode entry pill
                        Surface(
                            onClick = {
                                openGalleryInInspectionMode = true
                                showGalleryFullscreen = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MidnightNavy.copy(alpha = 0.86f),
                            border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .heightIn(min = 38.dp)
                                .testTag("detail_inspect_photos_btn")
                                .semantics {
                                    contentDescription = "Inspect product photos in zoom mode"
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ZoomIn,
                                    contentDescription = null,
                                    tint = ChampagneGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Inspect",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PureWhite
                                )
                            }
                        }
                    }

                    // Multi-Image Thumbnails
                    if (allImages.size > 1) {
                        val thumbStripContext = LocalContext.current
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(WarmIvory)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(
                                items = allImages,
                                key = { idx, url -> "detail_thumb_${idx}_$url" },
                                contentType = { _, _ -> "detail_thumb" }
                            ) { index, imgUrl ->
                                val isSelected = index == safeIndex
                                val thumbRequest = remember(imgUrl) {
                                    RentSphereImageRequests.squareThumbnail(thumbStripContext, imgUrl, 160)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) ChampagneGold else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable(
                                            role = Role.Tab,
                                            onClickLabel = "Select photo ${index + 1}"
                                        ) {
                                            selectedImageIndex = index
                                            detailScope.launch {
                                                heroPagerState.animateScrollToPage(index)
                                            }
                                        }
                                        .testTag("detail_thumb_$index")
                                        .semantics {
                                            contentDescription = "Thumbnail ${index + 1} of ${allImages.size}"
                                            selected = isSelected
                                        }
                                ) {
                                    AsyncImage(
                                        model = thumbRequest,
                                        contentDescription = null,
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

                    Spacer(Modifier.height(10.dp))
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val specs = listOfNotNull(
                                item.brand.takeIf { it.isNotBlank() }?.let { "Brand: $it" },
                                item.model.takeIf { it.isNotBlank() }?.let { "Model: $it" },
                                "Condition: ${item.condition}",
                                "Available Stock: ${item.usableStock} / ${item.totalStock} unit(s)"
                            ).joinToString(" • ")
                            Text(specs, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text("Cancellation Policy: ${item.cancellationPolicy}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Damage & Deposit Policy: ${item.damagePolicy}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Spacer(Modifier.height(20.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(16.dp))

                    // ==========================================
                    // 3. ALL RENT OPTIONS & PRICING CONFIGURATION
                    // ==========================================
                    Text("Rental Configuration & Options", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))

                    // Quantity Selector
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Quantity", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text("${item.usableStock} unit(s) available", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedIconButton(
                            onClick = { if (quantity > 1) quantity-- },
                            enabled = quantity > 1,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Decrease quantity")
                        }
                        Text("  $quantity  ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedIconButton(
                            onClick = { if (quantity < item.usableStock.coerceAtLeast(1) && quantity < 50) quantity++ },
                            enabled = quantity < item.usableStock.coerceAtLeast(1) && quantity < 50,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Increase quantity")
                        }
                    }

                    // Delivery vs Pickup Method Selector
                    Text("Fulfillment Method", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val options = listOfNotNull(
                            if (item.allowVendorDelivery) "VENDOR_DELIVERY" to "Owner Delivery" else null,
                            if (item.allowCourierDelivery) "COURIER_DELIVERY" to "Courier Delivery" else null,
                            if (item.allowCustomerPickup) "CUSTOMER_PICKUP" to "Store Pickup (Free)" else null
                        )
                        items(options) { (code, label) ->
                            FilterChip(
                                selected = selectedDeliveryMethod == code,
                                onClick = { selectedDeliveryMethod = code },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    if (selectedDeliveryMethod != "CUSTOMER_PICKUP") {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = deliveryPinCode,
                                onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) deliveryPinCode = it },
                                label = { Text("Delivery PIN") },
                                singleLine = true,
                                modifier = Modifier.weight(0.38f)
                            )
                            OutlinedTextField(
                                value = deliveryAddress,
                                onValueChange = { deliveryAddress = it },
                                label = { Text("Delivery Street Address") },
                                singleLine = true,
                                modifier = Modifier.weight(0.62f)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = deliveryInstructions,
                        onValueChange = { deliveryInstructions = it },
                        label = { Text("Additional Instructions (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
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

                    // D. Start Date Calendar & Preset Schedule
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("4. Handover Schedule & Calendar", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { showDatePicker = true }) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pick Calendar Date", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            listOf(
                                0 to "Start Today",
                                1 to "Tomorrow (+1d)",
                                2 to "In 2 Days (+2d)",
                                3 to "In 3 Days (+3d)"
                            )
                        ) { (delay, label) ->
                            FilterChip(
                                selected = customStartMillis == null && delayStartDays == delay,
                                onClick = {
                                    customStartMillis = null
                                    delayStartDays = delay
                                },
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

                    // Payment & Deposit Breakdown Card
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "Cash on Delivery & Handover Summary"
                                else "Authoritative Pricing & Deposit Summary",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("Payment Settlement", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "Cash on Delivery (Pay at Handover)"
                                    else "Online Payment (Collected Deposit)",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) SuccessGreen else MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("Rental Charge (${quantity}u × ${if (selectedDurationMode == RentalDurationMode.TWENTY_FOUR_HOUR_PERIODS) "$rentalDays × 24h" else "${fixedHours}h"})", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹${rentalChargePaise / 100L}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            if (discountPaise > 0L) {
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                    Text("Duration Volume Discount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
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
                                Text("Logistics (${selectedDeliveryMethod.replace('_', ' ')})", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹${activeDeliveryFeePaise / 100L}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text("Refundable Security Deposit", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text("₹${securityDepositPaise / 100L}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 6.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) "Payable on Delivery"
                                    else "Total Payable",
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
                                if (cartActionError != null) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                cartActionError ?: "",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (onAddToCartResult != null) {
                                                TextButton(
                                                    enabled = !isAddingToCart,
                                                    onClick = {
                                                        detailScope.launch {
                                                            isAddingToCart = true
                                                            cartActionError = null
                                                            onAddToCartResult(
                                                                quantity,
                                                                selectedDurationMode.name,
                                                                rentalDays,
                                                                effectiveStartMs,
                                                                effectiveEndMs,
                                                                selectedDeliveryMethod,
                                                                selectedReturnMethod.name,
                                                                selectedScope,
                                                                selectedPartner,
                                                                deliveryPinCode,
                                                                deliveryAddress,
                                                                deliveryInstructions
                                                            )
                                                                .onSuccess { cartActionMessage = "Added to your shopping bag" }
                                                                .onFailure { err -> cartActionError = err.localizedMessage ?: "Retry failed." }
                                                            isAddingToCart = false
                                                        }
                                                    }
                                                ) { Text("Retry") }
                                            }
                                        }
                                    }
                                } else if (cartActionMessage != null) {
                                    Text(
                                        cartActionMessage ?: "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    if (onAddToCart != null || onAddToCartResult != null) {
                                        OutlinedButton(
                                            enabled = !isAddingToCart && (user.isGuest || (item.isStockAvailable && quantity <= item.usableStock)),
                                            onClick = {
                                                if (user.isGuest) {
                                                    onRequireAuth?.invoke("Sign in or register to save items to cart.")
                                                    return@OutlinedButton
                                                }
                                                if (isAddingToCart) return@OutlinedButton
                                                val suspendHandler = onAddToCartResult
                                                if (suspendHandler != null) {
                                                    detailScope.launch {
                                                        isAddingToCart = true
                                                        cartActionError = null
                                                        cartActionMessage = null
                                                        suspendHandler(
                                                            quantity,
                                                            selectedDurationMode.name,
                                                            rentalDays,
                                                            effectiveStartMs,
                                                            effectiveEndMs,
                                                            selectedDeliveryMethod,
                                                            selectedReturnMethod.name,
                                                            selectedScope,
                                                            selectedPartner,
                                                            deliveryPinCode,
                                                            deliveryAddress,
                                                            deliveryInstructions
                                                        )
                                                            .onSuccess { cartActionMessage = "Added to your shopping bag" }
                                                            .onFailure { err -> cartActionError = err.localizedMessage ?: "Unable to add item to cart." }
                                                        isAddingToCart = false
                                                    }
                                                } else {
                                                    onAddToCart?.invoke(
                                                        quantity,
                                                        selectedDurationMode.name,
                                                        rentalDays,
                                                        effectiveStartMs,
                                                        effectiveEndMs,
                                                        selectedDeliveryMethod,
                                                        selectedReturnMethod.name,
                                                        selectedScope,
                                                        selectedPartner,
                                                        deliveryPinCode,
                                                        deliveryAddress,
                                                        deliveryInstructions
                                                    )
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) {
                                            if (isAddingToCart) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Adding...", fontWeight = FontWeight.Bold)
                                            } else {
                                                Icon(Icons.Rounded.AddShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Add to Cart", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            if (user.isGuest) {
                                                onRequireAuth?.invoke("Sign in or register to create a rental booking.")
                                                return@Button
                                            }
                                            if (isSubmittingBooking) return@Button
                                            isSubmittingBooking = true
                                            cartActionError = null
                                            cartActionMessage = null
                                            if (onConfirmBookingResult != null) {
                                                detailScope.launch {
                                                    val res = onConfirmBookingResult(
                                                        selectedDurationMode.name,
                                                        rentalDays,
                                                        effectiveStartMs,
                                                        effectiveEndMs,
                                                        selectedPartner,
                                                        selectedScope,
                                                        selectedReturnMethod.name,
                                                        selectedPaymentMethod.id,
                                                        bookingAttemptIdempotencyKey
                                                    )
                                                    isSubmittingBooking = false
                                                    res.onSuccess {
                                                        bookingAttemptIdempotencyKey = java.util.UUID.randomUUID().toString()
                                                    }.onFailure { err ->
                                                        cartActionError = err.localizedMessage ?: "Could not complete booking. Please try again."
                                                    }
                                                }
                                            } else {
                                                if (onConfirmBookingAdv != null) {
                                                    onConfirmBookingAdv(
                                                        selectedDurationMode.name,
                                                        rentalDays,
                                                        effectiveStartMs,
                                                        effectiveEndMs,
                                                        selectedPartner,
                                                        selectedScope,
                                                        selectedReturnMethod.name,
                                                        selectedPaymentMethod.id
                                                    )
                                                } else {
                                                    onConfirmBooking(rentalDays, delayStartDays, selectedPartner, selectedScope)
                                                }
                                                onDismiss()
                                            }
                                        },
                                        enabled = user.isGuest || !isSubmittingBooking,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY && !user.isGuest) ButtonDefaults.buttonColors(containerColor = SuccessGreen) else ButtonDefaults.buttonColors(),
                                        modifier = Modifier.weight(1.2f).height(48.dp)
                                    ) {
                                        if (isSubmittingBooking) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Booking...", fontWeight = FontWeight.Bold)
                                        } else {
                                            Icon(
                                                if (user.isGuest) Icons.Rounded.Lock else if (selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY) Icons.Rounded.Payments else Icons.Rounded.Shield,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                when {
                                                    user.isGuest -> "Sign In"
                                                    selectedPaymentMethod == PaymentMethod.CASH_ON_DELIVERY -> "Book COD"
                                                    else -> "Book Now"
                                                },
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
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
                            onClick = {
                                if (user.isGuest) {
                                    onRequireAuth?.invoke("Sign in to write verified rental reviews.")
                                } else {
                                    isAddingReview = !isAddingReview
                                }
                            },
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

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = effectiveStartMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { chosen ->
                            if (chosen >= System.currentTimeMillis() - 86_400_000L) {
                                customStartMillis = chosen
                            }
                        }
                        showDatePicker = false
                    }
                ) { Text("Select Start Date") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showGalleryFullscreen && allImages.isNotEmpty()) {
        ProductPhotoGalleryDialog(
            images = allImages,
            initialIndex = selectedImageIndex,
            productTitle = item.title,
            recentConditionImageUrl = item.recentConditionImageUrl,
            initialInspectionMode = openGalleryInInspectionMode,
            onPageChanged = { newIndex -> selectedImageIndex = newIndex },
            onDismiss = {
                showGalleryFullscreen = false
                openGalleryInInspectionMode = false
            }
        )
    }

    if (showReportDialog) {
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report Listing") },
            text = {
                OutlinedTextField(
                    value = reportReason,
                    onValueChange = { reportReason = it },
                    label = { Text("Describe policy violation, inaccurate photos, or safety concern") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (reportReason.isNotBlank()) {
                            onReportListing?.invoke(reportReason.trim())
                            reportReason = ""
                            showReportDialog = false
                        }
                    },
                    enabled = reportReason.isNotBlank()
                ) { Text("Submit Report") }
            },
            dismissButton = {
                TextButton(onClick = { showReportDialog = false }) { Text("Cancel") }
            }
        )
    }
}
