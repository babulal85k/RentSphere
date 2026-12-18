package com.rentsphere.app.ui.taker

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.DocumentSnapshot
import com.rentsphere.app.data.model.*
import com.rentsphere.app.data.repository.RentalRepository
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.AppSettingsDialog
import com.rentsphere.app.ui.common.DisputeCentreDialog
import com.rentsphere.app.ui.common.HelpSupportDialog
import com.rentsphere.app.ui.common.ItemReviewsDialog
import com.rentsphere.app.ui.common.LocalAppLanguage
import com.rentsphere.app.ui.common.NotificationHistoryDialog
import com.rentsphere.app.ui.common.RentSphereEmptyState
import com.rentsphere.app.ui.common.RentSphereErrorState
import com.rentsphere.app.ui.theme.MidnightNavy
import com.rentsphere.app.ui.theme.PureWhite
import com.rentsphere.app.ui.theme.RentSphereSpacing
import com.rentsphere.app.ui.theme.SlateBlue
import com.rentsphere.app.ui.theme.SuccessGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TakerHomeScreen(
    user: UserProfile,
    allItems: List<RentalItem>,
    userBookings: List<BookingRequest> = emptyList(),
    notifications: List<EmailNotification> = emptyList(),
    reviewsForItem: (String) -> List<ItemReview> = { emptyList() },
    onBookItem: (RentalItem, GeoScope, Int, Int, DeliveryPartner?) -> Unit,
    onBookItemAdv: ((RentalItem, GeoScope, Int, Int, DeliveryPartner?, String, Long, Long, String, String) -> Unit)? = null,
    onExtendRental: (BookingRequest, Int, Int) -> Unit = { _, _, _ -> },
    onRequestEarlyReturn: (BookingRequest, String, String?) -> Unit = { _, _, _ -> },
    onRequestRecentPhoto: (BookingRequest) -> Unit = {},
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onUploadKycDocument: (suspend (Uri, String, (Float) -> Unit) -> Result<RentalRepository.KycUploadResult>)? = null,
    onSubmitReview: (String, Int, String) -> Unit = { _, _, _ -> },
    onSubmitTicket: (String, String, String) -> Unit = { _, _, _ -> },
    onSubmitKyc: (String, String, String) -> Unit = { _, _, _ -> },
    onSubmitKycResult: (suspend (docType: String, docNumber: String, storagePath: String, mimeType: String, sizeBytes: Long) -> Result<Unit>)? = null,
    onUpdateLocation: (String, String, Double, Double) -> Unit = { _, _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onUpdateProfileWithPin: ((name: String, phone: String, email: String, city: String, state: String, pinCode: String, district: String, address: String, bio: String, photoUrl: String) -> Unit)? = null,
    onSwitchRole: ((UserRole) -> Unit)? = null,
    onActivateRoleWithDetails: ((UserRole, String, String, String, String) -> Unit)? = null,
    isSwitchingRole: Boolean = false,
    onRequireAuth: ((String) -> Unit)? = null,
    isEmailVerified: Boolean = true,
    onSendEmailVerification: (() -> Unit)? = null,
    onCheckEmailVerified: (() -> Unit)? = null,
    onSaveNotificationPreferences: ((Map<String, Boolean>) -> Unit)? = null,
    onDeleteAccount: () -> Unit = {},
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    onMarkNotificationAsRead: ((String) -> Unit)? = null,
    onMarkAllNotificationsAsRead: (() -> Unit)? = null,
    hasOsNotificationPermission: Boolean = true,
    onRequestNotificationPermission: (() -> Unit)? = null,
    onLoadOlderNotifications: (suspend (beforeTimestamp: Long) -> Result<List<EmailNotification>>)? = null,
    pendingNotificationRoute: Pair<String, String>? = null,
    onConsumeNotificationRoute: (() -> Unit)? = null,
    pendingNotificationCommand: com.rentsphere.app.ui.common.PendingNotificationCommand? = null,
    onConsumeNotificationCommand: (() -> Unit)? = null,
    onOpenNotification: (suspend (EmailNotification) -> com.rentsphere.app.ui.common.NotificationNavDestination.Unavailable?)? = null,
    onOpenSafeFallback: ((com.rentsphere.app.ui.common.SafeFallbackDestination) -> Unit)? = null,
    currentThemeMode: com.rentsphere.app.ui.theme.AppThemeMode = com.rentsphere.app.ui.theme.LocalThemeMode.current,
    onThemeModeChange: (com.rentsphere.app.ui.theme.AppThemeMode) -> Unit = {},
    currentLanguage: AppLanguage = LocalAppLanguage.current,
    onLanguageChange: (AppLanguage) -> Unit = {},
    cartItems: List<CartItem> = emptyList(),
    payments: List<PaymentRecord> = emptyList(),
    refunds: List<RefundRecord> = emptyList(),
    checkouts: List<CheckoutOrderRecord> = emptyList(),
    onCalculatePrice: (suspend (itemId: String, durationMode: String, startAt: Long, endAt: Long, periods: Int, deliveryFeePaise: Long, qty: Int) -> Result<ServerPricingBreakdown>)? = null,
    onAddToCart: ((item: RentalItem, quantity: Int, durationMode: String, periods: Int, startMs: Long, endMs: Long, deliveryMethod: String, returnMethod: String, scope: GeoScope, partner: DeliveryPartner?, pinCode: String, address: String, instructions: String) -> Unit)? = null,
    onAddToCartResult: (suspend (item: RentalItem, quantity: Int, durationMode: String, periods: Int, startMs: Long, endMs: Long, deliveryMethod: String, returnMethod: String, scope: GeoScope, partner: DeliveryPartner?, pinCode: String, address: String, instructions: String) -> Result<Unit>)? = null,
    onUpdateCartQuantity: (CartItem, Int) -> Unit = { _, _ -> },
    onRemoveCartItem: (String) -> Unit = {},
    onValidateCart: (suspend (String) -> Result<ValidatedCartSummary>)? = null,
    onCreateCheckout: (suspend (paymentMethod: String, pinCode: String, address: String, idempotencyKey: String) -> Result<CheckoutOrderRecord>)? = null,
    onCreateCheckoutPaymentOrder: (suspend (checkoutId: String, paymentMethod: String, paymentChannel: String) -> Result<Map<String, Any>>)? = null,
    onCreatePaymentOrder: (suspend (bookingId: String, paymentMethod: String, paymentChannel: String) -> Result<Map<String, Any>>)? = null,
    onVerifyPayment: (suspend (paymentId: String, gatewayOrderId: String, gatewayPaymentId: String, gatewaySignature: String) -> Result<Map<String, Any>>)? = null,
    onExpireCheckout: (suspend (checkoutId: String, reason: String) -> Result<Unit>)? = null,
    onReconcilePayment: (suspend (String) -> Result<Map<String, Any>>)? = null,
    onReconcileRefund: (suspend (String) -> Result<Map<String, Any>>)? = null,
    onLoadBookingTimeline: (suspend (String) -> Result<List<BookingEventRecord>>)? = null,
    onCancelBooking: (suspend (bookingId: String, reason: String) -> Result<Unit>)? = null,
    onReportListing: ((item: RentalItem, reason: String) -> Unit)? = null,
    observeDepositForBooking: (String) -> kotlinx.coroutines.flow.Flow<SecurityDepositRecord?> = { kotlinx.coroutines.flow.flowOf(null) },
    observeReturnRequestsForBooking: (String) -> kotlinx.coroutines.flow.Flow<List<ReturnRequestRecord>> = { kotlinx.coroutines.flow.flowOf(emptyList()) },
    observeInspectionForBooking: (String) -> kotlinx.coroutines.flow.Flow<ReturnInspectionRecord?> = { kotlinx.coroutines.flow.flowOf(null) },
    onGenerateHandoverChallenge: (suspend (bookingId: String) -> Result<Map<String, Any>>)? = null,
    onGenerateReturnChallenge: (suspend (returnRequestId: String) -> Result<Map<String, Any>>)? = null,
    userDisputes: List<DisputeRecord> = emptyList(),
    onRespondToInspection: (suspend (inspectionId: String, decision: String, notes: String) -> Result<Map<String, Any>>)? = null,
    onCreateDispute: (suspend (bookingId: String, category: String, reason: String, description: String, disputedAmountPaise: Long, evidenceImages: List<String>) -> Result<Map<String, Any>>)? = null,
    onSubmitDisputeEvidence: (suspend (disputeId: String, notes: String, evidenceImages: List<String>) -> Result<Map<String, Any>>)? = null,
    onRespondToDispute: (suspend (disputeId: String, response: String, evidenceImages: List<String>) -> Result<Map<String, Any>>)? = null,
    onLoadItemsPage: (suspend (lastDocument: DocumentSnapshot?, useFallbackCursor: Boolean) -> Result<RentalRepository.PaginatedItemsPage>)? = null,
    bookingsLoading: Boolean = false,
    bookingsError: String? = null,
    onRetryLoadBookings: (() -> Unit)? = null,
    onBookItemAdvResult: (suspend (RentalItem, GeoScope, Int, Int, DeliveryPartner?, String, Long, Long, String, String, String) -> Result<BookingRequest>)? = null,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Fixed Bottom Navigation state (0: Home, 1: Stores, 2: Bookings, 3: Profile) with BackHandler
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val currentNav = when (selectedTab) {
        1 -> BorrowerNavDestination.STORES
        2 -> BorrowerNavDestination.BOOKINGS
        3 -> BorrowerNavDestination.PROFILE
        else -> BorrowerNavDestination.HOME
    }

    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    // Debounced search + Material 3 ModalBottomSheet filters + dismissible Editorial Banner
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var debouncedSearchQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(searchQuery) {
        delay(280L)
        debouncedSearchQuery = searchQuery
    }

    var filterState by remember { mutableStateOf(BorrowerFilterState()) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var isEditorialBannerDismissed by rememberSaveable { mutableStateOf(false) }

    // Scroll restoration across tabs & config changes
    val homeGridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    // Cursor-based Firestore pagination state
    var paginatedItems by remember { mutableStateOf<List<RentalItem>>(emptyList()) }
    var lastCursor by remember { mutableStateOf<DocumentSnapshot?>(null) }
    var usedFallbackCursor by remember { mutableStateOf(false) }
    var hasMorePages by remember { mutableStateOf(true) }
    var isInitialLoading by remember { mutableStateOf(onLoadItemsPage != null && allItems.isEmpty()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf<String?>(null) }

    fun loadFirstPage(showPullRefresh: Boolean = false) {
        val loader = onLoadItemsPage ?: return
        scope.launch {
            if (showPullRefresh) {
                isRefreshing = true
            } else if (paginatedItems.isEmpty() && allItems.isEmpty()) {
                isInitialLoading = true
            }
            catalogError = null
            loader(null, false)
                .onSuccess { page ->
                    paginatedItems = BorrowerDiscoveryEngine.deduplicateById(page.items)
                    lastCursor = page.lastDocument
                    usedFallbackCursor = page.usedFallbackCursor
                    hasMorePages = page.hasMore
                }
                .onFailure { err ->
                    catalogError = err.localizedMessage ?: "Unable to load rental catalog. Please try again."
                }
            isInitialLoading = false
            isRefreshing = false
        }
    }

    fun loadNextPage() {
        val loader = onLoadItemsPage ?: return
        if (isLoadingMore || !hasMorePages || lastCursor == null) return
        scope.launch {
            isLoadingMore = true
            loader(lastCursor, usedFallbackCursor)
                .onSuccess { page ->
                    paginatedItems = BorrowerDiscoveryEngine.deduplicateById(paginatedItems + page.items)
                    lastCursor = page.lastDocument
                    usedFallbackCursor = page.usedFallbackCursor
                    hasMorePages = page.hasMore
                }
                .onFailure { err ->
                    if (paginatedItems.isEmpty()) {
                        catalogError = err.localizedMessage ?: "Failed to load more rentals."
                    }
                }
            isLoadingMore = false
        }
    }

    LaunchedEffect(onLoadItemsPage != null) {
        if (onLoadItemsPage != null) {
            loadFirstPage(showPullRefresh = false)
        }
    }

    // Deduplicated authoritative catalog in O(N) without duplicating full-collection listeners
    val effectiveCatalog = remember(paginatedItems, allItems, onLoadItemsPage != null) {
        if (onLoadItemsPage != null && paginatedItems.isNotEmpty()) {
            paginatedItems
        } else if (paginatedItems.isEmpty()) {
            BorrowerDiscoveryEngine.deduplicateById(allItems)
        } else {
            val map = LinkedHashMap<String, RentalItem>(paginatedItems.size + allItems.size)
            for (item in paginatedItems) {
                if (item.id.isNotBlank()) map[item.id] = item
            }
            for (live in allItems) {
                if (live.id.isNotBlank() && !map.containsKey(live.id)) {
                    map[live.id] = live
                }
            }
            map.values.toList()
        }
    }

    // Automatic next-page cursor fetch when scrolling near the end of the grid
    LaunchedEffect(homeGridState, hasMorePages, isLoadingMore, onLoadItemsPage != null) {
        if (onLoadItemsPage == null) return@LaunchedEffect
        snapshotFlow {
            val info = homeGridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = info.totalItemsCount
            total > 0 && lastVisible >= total - 4
        }
            .distinctUntilChanged()
            .collect { nearBottom ->
                if (nearBottom && hasMorePages && !isLoadingMore) {
                    loadNextPage()
                }
            }
    }

    // Persistent per-UID Wishlist IDs
    var wishlistedIds by remember(user.uid) {
        mutableStateOf(BorrowerWishlistStore.load(context, user.uid))
    }

    // Modals & dialogs
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }
    var selectedStoreProfile by remember { mutableStateOf<NearbyRenterProfile?>(null) }
    var reviewItemTarget by remember { mutableStateOf<RentalItem?>(null) }
    var openReviewInWriteMode by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var showCartDialog by remember { mutableStateOf(false) }
    var showPaymentsDialog by remember { mutableStateOf(false) }
    var detailBookingTarget by remember { mutableStateOf<BookingRequest?>(null) }
    var showDisputeCentre by remember { mutableStateOf(false) }
    var disputeTargetBooking by remember { mutableStateOf<BookingRequest?>(null) }

    // Actual user location (never hardcodes default PIN 560001)
    var customerPinCode by remember(user.uid, user.pinCode) { mutableStateOf(user.pinCode.trim()) }
    var liveUserLat by remember(user.uid, user.latitude) { mutableStateOf(user.latitude) }
    var liveUserLon by remember(user.uid, user.longitude) { mutableStateOf(user.longitude) }
    var liveUserCity by remember(user.uid, user.city) { mutableStateOf(user.city) }
    var liveUserState by remember(user.uid, user.state) { mutableStateOf(user.state) }
    var showPinSelectorDialog by remember { mutableStateOf(false) }

    val selectedScope = remember(filterState.maxRadiusKm) {
        BorrowerDiscoveryEngine.computeRadiusScope(filterState.maxRadiusKm)
    }

    val availableCategories = remember(effectiveCatalog) {
        BorrowerCategoryTaxonomy.buildCategories(effectiveCatalog)
    }

    val serviceabilityMap = remember(effectiveCatalog, customerPinCode, liveUserLat, liveUserLon, liveUserCity, liveUserState) {
        effectiveCatalog.associate { item ->
            item.id to ProductServiceabilityEngine.evaluate(
                item = item,
                customerPin = customerPinCode,
                customerLat = liveUserLat,
                customerLon = liveUserLon,
                customerDistrict = liveUserCity,
                customerState = liveUserState
            )
        }
    }

    val filteredItems = remember(
        effectiveCatalog,
        debouncedSearchQuery,
        filterState,
        serviceabilityMap,
        customerPinCode,
        liveUserLat,
        liveUserLon
    ) {
        BorrowerDiscoveryEngine.applyFiltersAndSort(
            items = effectiveCatalog,
            debouncedQuery = debouncedSearchQuery,
            filterState = filterState,
            serviceabilityMap = serviceabilityMap,
            customerPinCode = customerPinCode,
            userLat = liveUserLat,
            userLon = liveUserLon
        )
    }

    val discoverySections = remember(
        filteredItems,
        effectiveCatalog,
        serviceabilityMap,
        customerPinCode,
        liveUserLat,
        liveUserLon
    ) {
        BorrowerDiscoveryEngine.buildDiscoverySections(
            filteredItems = filteredItems,
            allLoadedItems = effectiveCatalog,
            serviceabilityMap = serviceabilityMap,
            customerPinCode = customerPinCode,
            userLat = liveUserLat,
            userLon = liveUserLon
        )
    }

    val searchSuggestions = remember(searchQuery, effectiveCatalog, availableCategories) {
        BorrowerDiscoveryEngine.buildSearchSuggestions(
            query = searchQuery,
            items = effectiveCatalog,
            categories = availableCategories
        )
    }

    val featuredBannerPhoto = remember(discoverySections.curatedForYou) {
        discoverySections.curatedForYou
            .firstOrNull { it.allDisplayImages().isNotEmpty() }
            ?.allDisplayImages()
            ?.firstOrNull()
    }

    val maxCatalogPriceInr = remember(effectiveCatalog) {
        effectiveCatalog.maxOfOrNull { it.dailyRateInr }?.coerceAtLeast(1000) ?: 5000
    }

    val localityLabel = remember(customerPinCode, liveUserCity, liveUserState) {
        val lookup = IndianPinCodeDirectory.lookup(customerPinCode)
        when {
            lookup != null -> "${lookup.city}, ${lookup.state}"
            liveUserCity.isNotBlank() && liveUserState.isNotBlank() -> "$liveUserCity, $liveUserState"
            liveUserCity.isNotBlank() -> liveUserCity
            else -> ""
        }
    }

    var selectedBookingFilter by rememberSaveable { mutableStateOf("All") }
    val bookingFilters = listOf("All", "Pending", "Active", "Returns", "Completed", "Declined", "Disputed")

    val activeBookingsCount = remember(userBookings) {
        userBookings.count {
            it.status == BookingStatus.ACTIVE_IN_USE ||
                it.status == BookingStatus.APPROVED_AWAITING_PICKUP ||
                it.status == BookingStatus.READY_FOR_HANDOVER ||
                it.status == BookingStatus.PENDING_APPROVAL ||
                it.status == BookingStatus.PENDING_PAYMENT ||
                it.status == BookingStatus.RETURN_REQUESTED ||
                it.status == BookingStatus.RETURN_SCHEDULED ||
                it.status == BookingStatus.RETURN_IN_TRANSIT ||
                it.status == BookingStatus.RETURN_RECEIVED ||
                it.status == BookingStatus.RETURN_INSPECTION_PENDING ||
                it.status == BookingStatus.RETURN_INSPECTED ||
                it.status == BookingStatus.DEPOSIT_SETTLEMENT_PENDING
        }
    }

    val unreadNotificationsCount = remember(notifications) {
        notifications.count { !it.isRead }
    }

    val displayedBookings = remember(userBookings, selectedBookingFilter) {
        when (selectedBookingFilter) {
            "Pending" -> userBookings.filter {
                it.status == BookingStatus.PENDING_APPROVAL ||
                    it.status == BookingStatus.PENDING_PAYMENT ||
                    it.status == BookingStatus.PAYMENT_FAILED
            }
            "Active" -> userBookings.filter {
                it.status == BookingStatus.ACTIVE_IN_USE ||
                    it.status == BookingStatus.APPROVED_AWAITING_PICKUP ||
                    it.status == BookingStatus.READY_FOR_HANDOVER
            }
            "Returns" -> userBookings.filter {
                it.status == BookingStatus.RETURN_REQUESTED ||
                    it.status == BookingStatus.RETURN_SCHEDULED ||
                    it.status == BookingStatus.RETURN_IN_TRANSIT ||
                    it.status == BookingStatus.RETURN_RECEIVED ||
                    it.status == BookingStatus.RETURN_INSPECTION_PENDING ||
                    it.status == BookingStatus.RETURN_INSPECTED ||
                    it.status == BookingStatus.DEPOSIT_SETTLEMENT_PENDING
            }
            "Completed" -> userBookings.filter {
                it.status == BookingStatus.COMPLETED ||
                    it.status == BookingStatus.COMPLETED_RETURNED
            }
            "Declined" -> userBookings.filter {
                it.status == BookingStatus.DECLINED ||
                    it.status == BookingStatus.CANCELLED ||
                    it.status == BookingStatus.EXPIRED
            }
            "Disputed" -> userBookings.filter { it.status == BookingStatus.DISPUTED }
            else -> userBookings
        }
    }

    val wishlistedItems = remember(effectiveCatalog, wishlistedIds) {
        effectiveCatalog.filter { wishlistedIds.contains(it.id) }
    }

    // Full-screen Item Detail route
    val detailItem = selectedDetailItem
    if (detailItem != null) {
        ItemDetailScreen(
            item = detailItem,
            user = user,
            initialScope = selectedScope,
            reviews = reviewsForItem(detailItem.id),
            onDismiss = { selectedDetailItem = null },
            onConfirmBooking = { days, delayStart, partner, scopeChoice ->
                onBookItem(detailItem, scopeChoice, days, delayStart, partner)
                selectedDetailItem = null
                selectedBookingFilter = "All"
                selectedTab = 2
            },
            onConfirmBookingAdv = { mode, periods, startMs, endMs, partner, scopeChoice, returnMethod, paymentMethod ->
                if (onBookItemAdv != null) {
                    onBookItemAdv(detailItem, scopeChoice, periods, 0, partner, mode, startMs, endMs, returnMethod, paymentMethod)
                } else {
                    onBookItem(detailItem, scopeChoice, periods, 0, partner)
                }
                selectedDetailItem = null
                selectedBookingFilter = "All"
                selectedTab = 2
            },
            onConfirmBookingResult = onBookItemAdvResult?.let { submitFn ->
                { mode, periods, startMs, endMs, partner, scopeChoice, returnMethod, paymentMethod, idempKey ->
                    submitFn(detailItem, scopeChoice, periods, 0, partner, mode, startMs, endMs, returnMethod, paymentMethod, idempKey)
                        .onSuccess {
                            selectedDetailItem = null
                            selectedBookingFilter = "All"
                            selectedTab = 2
                            onRetryLoadBookings?.invoke()
                        }
                }
            },
            onSubmitReview = { rating, comment ->
                onSubmitReview(detailItem.id, rating, comment)
            },
            onRequireAuth = onRequireAuth,
            initialPinCode = customerPinCode,
            onCalculatePrice = onCalculatePrice,
            onAddToCart = onAddToCart?.let { handler ->
                { qty, mode, periods, startMs, endMs, delivMethod, retMethod, scopeChoice, partner, pin, addr, instr ->
                    handler(detailItem, qty, mode, periods, startMs, endMs, delivMethod, retMethod, scopeChoice, partner, pin, addr, instr)
                }
            },
            onAddToCartResult = onAddToCartResult?.let { handler ->
                { qty, mode, periods, startMs, endMs, delivMethod, retMethod, scopeChoice, partner, pin, addr, instr ->
                    handler(detailItem, qty, mode, periods, startMs, endMs, delivMethod, retMethod, scopeChoice, partner, pin, addr, instr)
                }
            },
            onReportListing = onReportListing?.let { handler ->
                { reason -> handler(detailItem, reason) }
            }
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BorrowerCompactHeader(
                user = user,
                cartCount = if (user.isGuest) 0 else cartItems.size,
                unreadNotificationsCount = if (user.isGuest) 0 else unreadNotificationsCount,
                onCartClick = {
                    if (user.isGuest) {
                        onRequireAuth?.invoke("Sign in to access your shopping bag and checkout.")
                    } else {
                        showCartDialog = true
                    }
                },
                onNotificationsClick = {
                    if (user.isGuest) {
                        onRequireAuth?.invoke("Sign in to view notifications and booking alerts.")
                    } else {
                        showNotifications = true
                    }
                },
                onProfileClick = { selectedTab = 3 }
            )
        },
        bottomBar = {
            BorrowerBottomNavigationBar(
                currentDestination = currentNav,
                activeBookingsCount = if (user.isGuest) 0 else activeBookingsCount,
                onNavigate = { destination ->
                    when (destination) {
                        BorrowerNavDestination.HOME -> selectedTab = 0
                        BorrowerNavDestination.STORES -> selectedTab = 1
                        BorrowerNavDestination.BOOKINGS -> {
                            if (user.isGuest) {
                                onRequireAuth?.invoke("Sign in to view your bookings, payment receipts, and handover codes.")
                            } else {
                                selectedTab = 2
                            }
                        }
                        BorrowerNavDestination.PROFILE -> selectedTab = 3
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when (selectedTab) {
                0 -> {
                    val showEditorialShelves = debouncedSearchQuery.isBlank() && !filterState.hasActiveRefinements

                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = {
                            if (onLoadItemsPage != null) {
                                loadFirstPage(showPullRefresh = true)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = homeGridState,
                            contentPadding = PaddingValues(bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (user.isReKycRequired) {
                                item(
                                    key = "re_kyc_alert",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "re_kyc_alert"
                                ) {
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = RentSphereSpacing.lg, vertical = 6.dp)
                                            .clickable { showSettings = true }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    "Re-KYC Verification Required",
                                                    fontWeight = FontWeight.SemiBold,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                Text(
                                                    user.kycRejectionReason.ifBlank { "Tap to update your verification documents." },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                            }
                                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                        }
                                    }
                                }
                            }

                            item(
                                key = "search_location_header",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = "search_location_header"
                            ) {
                                BorrowerSearchAndLocationBar(
                                    searchQuery = searchQuery,
                                    onSearchQueryChange = { searchQuery = it },
                                    suggestions = searchSuggestions,
                                    onSuggestionClick = { suggestion ->
                                        when (suggestion.kind) {
                                            SearchSuggestionKind.CATEGORY -> {
                                                filterState = filterState.copy(selectedCategory = suggestion.label)
                                                searchQuery = ""
                                                debouncedSearchQuery = ""
                                            }
                                            SearchSuggestionKind.PRODUCT -> {
                                                suggestion.item?.let { selectedDetailItem = it }
                                            }
                                        }
                                    },
                                    activeFilterCount = filterState.activeFilterCount,
                                    onOpenFilters = { showFilterSheet = true },
                                    customerPinCode = customerPinCode,
                                    localityLabel = localityLabel,
                                    onChangeLocationClick = { showPinSelectorDialog = true }
                                )
                            }

                            if (showEditorialShelves && !isEditorialBannerDismissed) {
                                item(
                                    key = "editorial_banner",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "editorial_banner"
                                ) {
                                    BorrowerEditorialBanner(
                                        featuredPhotoUrl = featuredBannerPhoto,
                                        onExploreClick = {
                                            scope.launch {
                                                val target = (homeGridState.layoutInfo.totalItemsCount - 1).coerceIn(0, 6)
                                                homeGridState.animateScrollToItem(target)
                                            }
                                        },
                                        onDismiss = { isEditorialBannerDismissed = true }
                                    )
                                }
                            }

                            item(
                                key = "category_tiles",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = "category_tiles"
                            ) {
                                BorrowerCategoryStrip(
                                    categories = availableCategories,
                                    selectedCategory = filterState.selectedCategory,
                                    onSelectCategory = { cat ->
                                        filterState = filterState.copy(selectedCategory = cat)
                                    }
                                )
                            }

                            if (isInitialLoading && effectiveCatalog.isEmpty()) {
                                item(
                                    key = "skeleton_header",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "section_header"
                                ) {
                                    BorrowerSectionHeader(
                                        title = "Explore all rentals",
                                        subtitle = "Loading verified marketplace catalog..."
                                    )
                                }
                                items(
                                    count = 6,
                                    key = { "skeleton_$it" },
                                    contentType = { "skeleton_card" }
                                ) { idx ->
                                    ProductSkeletonCard(
                                        modifier = Modifier.padding(
                                            start = if (idx % 2 == 0) RentSphereSpacing.lg else 0.dp,
                                            end = if (idx % 2 == 1) RentSphereSpacing.lg else 0.dp
                                        )
                                    )
                                }
                            } else if (catalogError != null && effectiveCatalog.isEmpty()) {
                                item(
                                    key = "catalog_error",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "catalog_error"
                                ) {
                                    Box(modifier = Modifier.padding(RentSphereSpacing.lg)) {
                                        RentSphereErrorState(
                                            message = catalogError ?: "Could not load rentals.",
                                            onRetry = { loadFirstPage(showPullRefresh = false) }
                                        )
                                    }
                                }
                            } else {
                                if (showEditorialShelves) {
                                    if (discoverySections.curatedForYou.isNotEmpty()) {
                                        item(
                                            key = "shelf_curated",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "horizontal_shelf"
                                        ) {
                                            DiscoveryHorizontalShelf(
                                                title = "Curated for you",
                                                subtitle = "Verified, high-craft equipment ready to rent",
                                                items = discoverySections.curatedForYou,
                                                serviceabilityMap = serviceabilityMap,
                                                customerPinCode = customerPinCode,
                                                wishlistedIds = wishlistedIds,
                                                onToggleWishlist = { id ->
                                                    wishlistedIds = BorrowerWishlistStore.toggle(context, user.uid, id)
                                                },
                                                onItemClick = { selectedDetailItem = it }
                                            )
                                        }
                                    }

                                    if (discoverySections.popularNearby.size > 1) {
                                        item(
                                            key = "shelf_popular_nearby",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "horizontal_shelf"
                                        ) {
                                            DiscoveryHorizontalShelf(
                                                title = "Popular rentals nearby",
                                                subtitle = if (localityLabel.isNotBlank()) "Around $localityLabel" else "Top requested rentals",
                                                items = discoverySections.popularNearby,
                                                serviceabilityMap = serviceabilityMap,
                                                customerPinCode = customerPinCode,
                                                wishlistedIds = wishlistedIds,
                                                onToggleWishlist = { id ->
                                                    wishlistedIds = BorrowerWishlistStore.toggle(context, user.uid, id)
                                                },
                                                onItemClick = { selectedDetailItem = it }
                                            )
                                        }
                                    }

                                    if (discoverySections.availableToday.isNotEmpty()) {
                                        item(
                                            key = "shelf_available_today",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "horizontal_shelf"
                                        ) {
                                            DiscoveryHorizontalShelf(
                                                title = "Available today",
                                                subtitle = "Ready for same-day pickup or 24h dispatch",
                                                items = discoverySections.availableToday,
                                                serviceabilityMap = serviceabilityMap,
                                                customerPinCode = customerPinCode,
                                                wishlistedIds = wishlistedIds,
                                                onToggleWishlist = { id ->
                                                    wishlistedIds = BorrowerWishlistStore.toggle(context, user.uid, id)
                                                },
                                                onItemClick = { selectedDetailItem = it },
                                                onSeeAllClick = {
                                                    filterState = filterState.copy(availableTodayOnly = true)
                                                }
                                            )
                                        }
                                    }

                                    if (discoverySections.recentlyListed.size > 1) {
                                        item(
                                            key = "shelf_recently_listed",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "horizontal_shelf"
                                        ) {
                                            DiscoveryHorizontalShelf(
                                                title = "Recently listed",
                                                subtitle = "Newest approved gear on RentSphere",
                                                items = discoverySections.recentlyListed,
                                                serviceabilityMap = serviceabilityMap,
                                                customerPinCode = customerPinCode,
                                                wishlistedIds = wishlistedIds,
                                                onToggleWishlist = { id ->
                                                    wishlistedIds = BorrowerWishlistStore.toggle(context, user.uid, id)
                                                },
                                                onItemClick = { selectedDetailItem = it },
                                                onSeeAllClick = {
                                                    filterState = filterState.copy(sortOption = BorrowerSortOption.NEWEST)
                                                }
                                            )
                                        }
                                    }

                                    if (discoverySections.nearbyStores.isNotEmpty()) {
                                        item(
                                            key = "shelf_nearby_stores",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "stores_shelf"
                                        ) {
                                            NearbyStoresHorizontalShelf(
                                                stores = discoverySections.nearbyStores,
                                                onStoreClick = { selectedStoreProfile = it },
                                                onSeeAllStores = { selectedTab = 1 }
                                            )
                                        }
                                    }
                                }

                                item(
                                    key = "explore_all_header",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "section_header"
                                ) {
                                    BorrowerSectionHeader(
                                        title = if (debouncedSearchQuery.isNotBlank()) {
                                            "Results for \"$debouncedSearchQuery\""
                                        } else if (filterState.selectedCategory != "All") {
                                            filterState.selectedCategory
                                        } else {
                                            "Explore all rentals"
                                        },
                                        subtitle = "${discoverySections.exploreAll.size} verified ${if (discoverySections.exploreAll.size == 1) "listing" else "listings"}",
                                        actionLabel = if (filterState.hasActiveRefinements || debouncedSearchQuery.isNotBlank()) "Clear" else null,
                                        onActionClick = if (filterState.hasActiveRefinements || debouncedSearchQuery.isNotBlank()) {
                                            {
                                                filterState = BorrowerFilterState()
                                                searchQuery = ""
                                                debouncedSearchQuery = ""
                                            }
                                        } else null
                                    )
                                }

                                if (discoverySections.exploreAll.isEmpty()) {
                                    item(
                                        key = "empty_grid",
                                        span = { GridItemSpan(maxLineSpan) },
                                        contentType = "empty_state"
                                    ) {
                                        Box(modifier = Modifier.padding(horizontal = RentSphereSpacing.lg, vertical = 12.dp)) {
                                            RentSphereEmptyState(
                                                icon = Icons.Rounded.SearchOff,
                                                title = if (effectiveCatalog.isEmpty()) "No approved rentals yet" else "No matching rentals",
                                                description = if (effectiveCatalog.isEmpty()) {
                                                    "Approved listings from verified owners will appear here as soon as they are published."
                                                } else {
                                                    "Try clearing your search or adjusting filters in the filter sheet."
                                                },
                                                actionLabel = if (filterState.hasActiveRefinements || searchQuery.isNotBlank()) "Reset Filters" else null,
                                                onAction = if (filterState.hasActiveRefinements || searchQuery.isNotBlank()) {
                                                    {
                                                        filterState = BorrowerFilterState()
                                                        searchQuery = ""
                                                        debouncedSearchQuery = ""
                                                    }
                                                } else null
                                            )
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = discoverySections.exploreAll,
                                        key = { _, item -> "grid_${item.id}" },
                                        contentType = { _, _ -> "product_card" }
                                    ) { idx, item ->
                                        PremiumProductCard(
                                            item = item,
                                            serviceability = serviceabilityMap[item.id],
                                            customerPinCode = customerPinCode,
                                            isWishlistedProvider = { wishlistedIds.contains(item.id) },
                                            onToggleWishlist = {
                                                wishlistedIds = BorrowerWishlistStore.toggle(context, user.uid, item.id)
                                            },
                                            onClick = { selectedDetailItem = item },
                                            modifier = Modifier.padding(
                                                start = if (idx % 2 == 0) RentSphereSpacing.lg else 0.dp,
                                                end = if (idx % 2 == 1) RentSphereSpacing.lg else 0.dp
                                            ),
                                            imageContext = context
                                        )
                                    }

                                    if (onLoadItemsPage != null && (isLoadingMore || hasMorePages)) {
                                        item(
                                            key = "pagination_footer",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "pagination_footer"
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isLoadingMore) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(24.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MidnightNavy
                                                    )
                                                } else if (hasMorePages) {
                                                    OutlinedButton(
                                                        onClick = { loadNextPage() },
                                                        shape = RoundedCornerShape(10.dp),
                                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                                    ) {
                                                        Text("Load more rentals", color = SlateBlue)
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

                1 -> {
                    NearbyRentersTab(
                        items = effectiveCatalog,
                        userLat = liveUserLat,
                        userLon = liveUserLon,
                        userCity = liveUserCity,
                        userState = liveUserState,
                        userPinCode = customerPinCode,
                        onLocationDetected = { resolved ->
                            liveUserLat = resolved.latitude
                            liveUserLon = resolved.longitude
                            if (resolved.city.isNotBlank()) liveUserCity = resolved.city
                            if (resolved.state.isNotBlank()) liveUserState = resolved.state
                            if (resolved.pinCode.isNotBlank()) customerPinCode = resolved.pinCode
                            if (!user.isGuest) {
                                onUpdateLocation(
                                    liveUserCity.ifBlank { user.city },
                                    liveUserState.ifBlank { user.state },
                                    resolved.latitude,
                                    resolved.longitude
                                )
                            }
                        },
                        onSelectItem = { item -> selectedDetailItem = item }
                    )
                }

                2 -> {
                    PullToRefreshBox(
                        isRefreshing = bookingsLoading && userBookings.isNotEmpty(),
                        onRefresh = { onRetryLoadBookings?.invoke() },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(items = bookingFilters, key = { "bfilter_$it" }, contentType = { "booking_filter" }) { filter ->
                                    val count = when (filter) {
                                        "All" -> userBookings.size
                                        "Pending" -> userBookings.count {
                                            it.status == BookingStatus.PENDING_APPROVAL ||
                                                it.status == BookingStatus.PENDING_PAYMENT ||
                                                it.status == BookingStatus.PAYMENT_FAILED
                                        }
                                        "Active" -> userBookings.count {
                                            it.status == BookingStatus.ACTIVE_IN_USE ||
                                                it.status == BookingStatus.APPROVED_AWAITING_PICKUP ||
                                                it.status == BookingStatus.READY_FOR_HANDOVER
                                        }
                                        "Returns" -> userBookings.count {
                                            it.status == BookingStatus.RETURN_REQUESTED ||
                                                it.status == BookingStatus.RETURN_SCHEDULED ||
                                                it.status == BookingStatus.RETURN_IN_TRANSIT ||
                                                it.status == BookingStatus.RETURN_RECEIVED ||
                                                it.status == BookingStatus.RETURN_INSPECTION_PENDING ||
                                                it.status == BookingStatus.RETURN_INSPECTED ||
                                                it.status == BookingStatus.DEPOSIT_SETTLEMENT_PENDING
                                        }
                                        "Completed" -> userBookings.count {
                                            it.status == BookingStatus.COMPLETED ||
                                                it.status == BookingStatus.COMPLETED_RETURNED
                                        }
                                        "Declined" -> userBookings.count {
                                            it.status == BookingStatus.DECLINED ||
                                                it.status == BookingStatus.CANCELLED ||
                                                it.status == BookingStatus.EXPIRED
                                        }
                                        "Disputed" -> userBookings.count { it.status == BookingStatus.DISPUTED }
                                        else -> 0
                                    }
                                    FilterChip(
                                        selected = selectedBookingFilter == filter,
                                        onClick = { selectedBookingFilter = filter },
                                        label = { Text("$filter ($count)", style = MaterialTheme.typography.labelMedium) },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MidnightNavy,
                                            selectedLabelColor = PureWhite
                                        )
                                    )
                                }
                            }

                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (!bookingsError.isNullOrBlank()) {
                                    item(key = "bookings_error_banner", contentType = "error_state") {
                                        RentSphereErrorState(
                                            message = bookingsError,
                                            onRetry = { onRetryLoadBookings?.invoke() }
                                        )
                                    }
                                } else if (bookingsLoading && userBookings.isEmpty()) {
                                    item(key = "bookings_loading", contentType = "loading_state") {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                CircularProgressIndicator(color = MidnightNavy)
                                                Text(
                                                    "Loading your bookings...",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                } else if (displayedBookings.isEmpty()) {
                                    item(key = "bookings_empty", contentType = "empty_state") {
                                        if (userBookings.isEmpty()) {
                                            RentSphereEmptyState(
                                                icon = Icons.Rounded.ShoppingBag,
                                                title = "No Bookings Yet",
                                                description = "Browse verified cameras, drones, audio, tools, and electronics available near you.",
                                                actionLabel = "Explore Rentals",
                                                onAction = { selectedTab = 0 }
                                            )
                                        } else {
                                            RentSphereEmptyState(
                                                icon = Icons.Rounded.SearchOff,
                                                title = "No $selectedBookingFilter Bookings",
                                                description = "There are no bookings matching the \"$selectedBookingFilter\" filter.",
                                                actionLabel = "View All Bookings",
                                                onAction = { selectedBookingFilter = "All" }
                                            )
                                        }
                                    }
                                } else {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Key, contentDescription = null, tint = SlateBlue, modifier = Modifier.size(22.dp))
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Verified Handover & Receipts", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                                Text(
                                                    "Tap any booking to inspect timeline events, OTP handover codes, or deposit status.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (!user.isGuest) {
                                                Column(horizontalAlignment = Alignment.End) {
                                                    TextButton(onClick = { showPaymentsDialog = true }) {
                                                        Text("Receipts", color = SlateBlue)
                                                    }
                                                    TextButton(onClick = {
                                                        disputeTargetBooking = null
                                                        showDisputeCentre = true
                                                    }) {
                                                        val openCnt = userDisputes.count { it.status != "RESOLVED" }
                                                        Text(if (openCnt > 0) "Disputes ($openCnt)" else "Disputes", color = SlateBlue)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                items(items = displayedBookings, key = { it.id }) { booking: BookingRequest ->
                                    TakerBookingCard(
                                        booking = booking,
                                        onOpenDetails = { detailBookingTarget = booking },
                                        onExtend = { days ->
                                            onExtendRental(booking, days, booking.rentalSubtotalInr / booking.durationDays.coerceAtLeast(1))
                                        },
                                        onRequestEarlyReturn = { notes, proofUrl ->
                                            onRequestEarlyReturn(booking, notes, proofUrl)
                                        },
                                        onRequestRecentPhoto = {
                                            onRequestRecentPhoto(booking)
                                        },
                                        onUploadImage = onUploadImage,
                                        observeReturnRequestsForBooking = observeReturnRequestsForBooking,
                                        onGenerateHandoverChallenge = onGenerateHandoverChallenge,
                                        onGenerateReturnChallenge = onGenerateReturnChallenge,
                                        onWriteReview = {
                                            val target = effectiveCatalog.find { it.id == booking.itemId } ?: RentalItem(
                                                id = booking.itemId,
                                                title = booking.itemTitle,
                                                ownerId = booking.ownerId
                                            )
                                            openReviewInWriteMode = true
                                            reviewItemTarget = target
                                        }
                                    )
                                }
                            }
                        }
                        }
                    }
                }

                3 -> {
                    BorrowerProfileTab(
                        user = user,
                        customerPinCode = customerPinCode,
                        wishlistedItems = wishlistedItems,
                        cartCount = if (user.isGuest) 0 else cartItems.size,
                        paymentsCount = payments.size,
                        disputesCount = userDisputes.size,
                        currentLanguage = currentLanguage,
                        onLanguageChange = onLanguageChange,
                        onSwitchRole = onSwitchRole,
                        onActivateRoleWithDetails = onActivateRoleWithDetails,
                        isSwitchingRole = isSwitchingRole,
                        onOpenSettings = { showSettings = true },
                        onOpenCart = {
                            if (user.isGuest) {
                                onRequireAuth?.invoke("Sign in to access your shopping bag.")
                            } else {
                                showCartDialog = true
                            }
                        },
                        onOpenReceipts = { showPaymentsDialog = true },
                        onOpenDisputes = {
                            disputeTargetBooking = null
                            showDisputeCentre = true
                        },
                        onOpenHelp = { showHelp = true },
                        onChangeLocation = { showPinSelectorDialog = true },
                        onOpenItem = { selectedDetailItem = it },
                        onSignInOrLogout = {
                            if (user.isGuest) {
                                onRequireAuth?.invoke("Sign in or create an account to book and list rentals.")
                            } else {
                                onLogout()
                            }
                        }
                    )
                }
            }
        }
    }

    if (showFilterSheet) {
        BorrowerFiltersBottomSheet(
            currentState = filterState,
            availableCategories = availableCategories,
            maxCatalogPriceInr = maxCatalogPriceInr,
            onApply = { filterState = it },
            onReset = { filterState = BorrowerFilterState() },
            onDismiss = { showFilterSheet = false }
        )
    }

    selectedStoreProfile?.let { store ->
        ModalBottomSheet(
            onDismissRequest = { selectedStoreProfile = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            StoreProfileSheetContent(
                renter = store,
                onSelectItem = { item ->
                    selectedStoreProfile = null
                    selectedDetailItem = item
                },
                onClose = { selectedStoreProfile = null }
            )
        }
    }

    if (showPinSelectorDialog) {
        var tempPin by remember(customerPinCode) { mutableStateOf(customerPinCode) }
        val pinPreview = remember(tempPin) { IndianPinCodeDirectory.lookup(tempPin) }
        AlertDialog(
            onDismissRequest = { showPinSelectorDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delivery Location PIN", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter a 6-digit Indian PIN code to check accurate delivery and pickup serviceability.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = tempPin,
                        onValueChange = { input -> tempPin = input.filter { it.isDigit() }.take(6) },
                        label = { Text("6-Digit PIN Code") },
                        placeholder = { Text("e.g., 560001") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pinPreview != null) {
                        Text(
                            "${pinPreview.city}, ${pinPreview.state}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SuccessGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else if (tempPin.length == 6 && !IndianPinCodeDirectory.isValid(tempPin)) {
                        Text(
                            "Enter a valid 6-digit Indian PIN code.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = IndianPinCodeDirectory.isValid(tempPin),
                    colors = ButtonDefaults.buttonColors(containerColor = MidnightNavy, contentColor = PureWhite),
                    onClick = {
                        customerPinCode = tempPin
                        val info = IndianPinCodeDirectory.lookup(tempPin)
                        if (info != null) {
                            liveUserCity = info.city
                            liveUserState = info.state
                        }
                        showPinSelectorDialog = false
                    }
                ) {
                    Text("Apply PIN")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (customerPinCode.isNotBlank()) {
                        TextButton(onClick = {
                            customerPinCode = ""
                            showPinSelectorDialog = false
                        }) {
                            Text("Clear")
                        }
                    }
                    TextButton(onClick = { showPinSelectorDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    if (showCartDialog && !user.isGuest) {
        CartAndCheckoutDialog(
            user = user,
            cartItems = cartItems,
            initialPinCode = customerPinCode,
            onValidateCart = onValidateCart ?: { Result.success(ValidatedCartSummary()) },
            onUpdateQuantity = onUpdateCartQuantity,
            onRemoveCartItem = onRemoveCartItem,
            onCreateCheckout = onCreateCheckout ?: { _, _, _, _ -> Result.failure(IllegalStateException("Checkout unavailable")) },
            onCreateCheckoutPaymentOrder = onCreateCheckoutPaymentOrder ?: { _, _, _ -> Result.failure(IllegalStateException("Payment unavailable")) },
            onVerifyPayment = onVerifyPayment ?: { _, _, _, _ -> Result.failure(IllegalStateException("Verification unavailable")) },
            onExpireCheckout = onExpireCheckout ?: { _, _ -> Result.success(Unit) },
            onDismiss = { showCartDialog = false },
            onGoToBookings = { selectedTab = 2 }
        )
    }

    if (showPaymentsDialog && !user.isGuest) {
        PaymentsAndRefundsDialog(
            payments = payments,
            refunds = refunds,
            checkouts = checkouts,
            onReconcilePayment = onReconcilePayment ?: { Result.success(emptyMap()) },
            onReconcileRefund = onReconcileRefund ?: { Result.success(emptyMap()) },
            onExpireCheckout = onExpireCheckout ?: { _, _ -> Result.success(Unit) },
            onDismiss = { showPaymentsDialog = false }
        )
    }

    detailBookingTarget?.let { targetBooking ->
        BookingDetailsAndTimelineDialog(
            booking = targetBooking,
            observeDeposit = observeDepositForBooking,
            observeReturnRequests = observeReturnRequestsForBooking,
            observeInspection = observeInspectionForBooking,
            onLoadTimeline = onLoadBookingTimeline ?: { Result.success(emptyList()) },
            onCancelBooking = onCancelBooking ?: { _, _ -> Result.failure(IllegalStateException("Cancellation unavailable")) },
            onCreatePaymentOrder = onCreatePaymentOrder ?: { _, _, _ -> Result.failure(IllegalStateException("Payment unavailable")) },
            onVerifyPayment = onVerifyPayment ?: { _, _, _, _ -> Result.failure(IllegalStateException("Verification unavailable")) },
            onRespondToInspection = onRespondToInspection,
            onOpenDispute = if (onCreateDispute != null) {
                { b ->
                    detailBookingTarget = null
                    disputeTargetBooking = b
                    showDisputeCentre = true
                }
            } else null,
            onOpenSupport = {
                detailBookingTarget = null
                showHelp = true
            },
            onDismiss = { detailBookingTarget = null }
        )
    }

    if (showDisputeCentre && !user.isGuest) {
        DisputeCentreDialog(
            currentUid = user.uid,
            disputes = userDisputes,
            bookings = userBookings,
            onUploadImage = onUploadImage,
            onCreateDispute = onCreateDispute ?: { _, _, _, _, _, _ -> Result.failure(IllegalStateException("Disputes unavailable")) },
            onSubmitEvidence = onSubmitDisputeEvidence ?: { _, _, _ -> Result.failure(IllegalStateException("Dispute evidence unavailable")) },
            onRespondToDispute = onRespondToDispute ?: { _, _, _ -> Result.failure(IllegalStateException("Dispute response unavailable")) },
            initialBookingForNewDispute = disputeTargetBooking,
            onDismiss = {
                showDisputeCentre = false
                disputeTargetBooking = null
            }
        )
    }

    reviewItemTarget?.let { item ->
        ItemReviewsDialog(
            item = item,
            user = user,
            reviews = reviewsForItem(item.id),
            initialWriteMode = openReviewInWriteMode,
            onDismiss = {
                reviewItemTarget = null
                openReviewInWriteMode = false
            },
            onSubmitReview = { rating, comment ->
                onSubmitReview(item.id, rating, comment)
            }
        )
    }

    if (showSettings && !user.isGuest) {
        AppSettingsDialog(
            user = user,
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            onSubmitKyc = onSubmitKyc,
            onSubmitKycResult = onSubmitKycResult,
            onUploadImage = onUploadImage,
            onUploadKycDocument = onUploadKycDocument,
            onUpdateLocation = onUpdateLocation,
            onUpdateProfile = onUpdateProfile,
            onUpdateProfileWithPin = onUpdateProfileWithPin,
            onSwitchRole = onSwitchRole,
            isEmailVerified = isEmailVerified,
            onSendEmailVerification = onSendEmailVerification,
            onCheckEmailVerified = onCheckEmailVerified,
            onSaveNotificationPreferences = onSaveNotificationPreferences,
            onDeleteAccount = onDeleteAccount,
            onDismiss = { showSettings = false },
            onLogout = onLogout
        )
    }

    var focusedSupportTicket by remember { mutableStateOf<SupportTicket?>(null) }

    if (showHelp) {
        HelpSupportDialog(
            user = user,
            focusedTicket = focusedSupportTicket,
            onDismiss = {
                showHelp = false
                focusedSupportTicket = null
            },
            onSubmitTicket = onSubmitTicket
        )
    }

    // Structured, role-verified deep navigation from in-app notification or foreground/background FCM tap
    LaunchedEffect(pendingNotificationCommand?.nonce) {
        val cmd = pendingNotificationCommand ?: return@LaunchedEffect
        when (val dest = cmd.destination) {
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenBorrowerBooking -> {
                showNotifications = false
                selectedTab = 2
                selectedBookingFilter = when (dest.focusSection) {
                    com.rentsphere.app.ui.common.BookingFocusSection.DISPUTE -> "Disputed"
                    com.rentsphere.app.ui.common.BookingFocusSection.COMPLETED -> "Completed"
                    else -> {
                        val bStatus = dest.booking?.status
                        when (bStatus) {
                            BookingStatus.PENDING_PAYMENT, BookingStatus.PENDING_APPROVAL -> "Pending"
                            BookingStatus.COMPLETED, BookingStatus.COMPLETED_RETURNED, BookingStatus.CANCELLED, BookingStatus.DECLINED -> "Completed"
                            BookingStatus.DISPUTED -> "Disputed"
                            else -> "Active"
                        }
                    }
                }
                val resolvedBooking = dest.booking ?: userBookings.find { it.id == dest.bookingId }
                if (resolvedBooking != null) {
                    detailBookingTarget = resolvedBooking
                }
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenCustomerKyc -> {
                showNotifications = false
                showSettings = true
                onConsumeNotificationCommand?.invoke()
            }
            is com.rentsphere.app.ui.common.NotificationNavDestination.OpenSupportTicket -> {
                if (!dest.isAdminView) {
                    showNotifications = false
                    focusedSupportTicket = dest.ticket
                    showHelp = true
                    onConsumeNotificationCommand?.invoke()
                }
            }
            else -> Unit
        }
    }

    // Legacy pair route compatibility fallback
    LaunchedEffect(pendingNotificationRoute) {
        val route = pendingNotificationRoute ?: return@LaunchedEffect
        if (pendingNotificationCommand == null) {
            val targetBookingId = route.second
            if (targetBookingId.isNotBlank()) {
                selectedTab = 2
                userBookings.find { it.id == targetBookingId }?.let { detailBookingTarget = it }
            }
        }
        onConsumeNotificationRoute?.invoke()
    }

    var olderNotifications by remember(user.uid) { mutableStateOf<List<EmailNotification>>(emptyList()) }
    var isLoadingOlderNotifs by remember { mutableStateOf(false) }
    var hasMoreNotifs by remember(user.uid, notifications.size) { mutableStateOf(notifications.size >= 50) }
    val combinedNotifications = remember(notifications, olderNotifications) {
        (notifications + olderNotifications).distinctBy { it.id }.sortedByDescending { it.timestamp }
    }

    if (showNotifications) {
        NotificationHistoryDialog(
            notifications = combinedNotifications,
            currentUser = user,
            onDismiss = { showNotifications = false },
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = {
                olderNotifications = emptyList()
                onClearAllNotifications()
            },
            onMarkAsRead = onMarkNotificationAsRead,
            onMarkAllAsRead = onMarkAllNotificationsAsRead,
            hasOsNotificationPermission = hasOsNotificationPermission,
            onRequestNotificationPermission = onRequestNotificationPermission,
            hasMoreHistory = hasMoreNotifs && onLoadOlderNotifications != null,
            isLoadingMoreHistory = isLoadingOlderNotifs,
            onLoadMoreHistory = if (onLoadOlderNotifications != null) {
                {
                    val oldestTs = combinedNotifications.minOfOrNull { it.timestamp } ?: System.currentTimeMillis()
                    scope.launch {
                        isLoadingOlderNotifs = true
                        onLoadOlderNotifications(oldestTs)
                            .onSuccess { page ->
                                olderNotifications = (olderNotifications + page).distinctBy { it.id }
                                hasMoreNotifs = page.size >= 25
                            }
                        isLoadingOlderNotifs = false
                    }
                }
            } else null,
            onOpenNotification = onOpenNotification,
            onOpenSafeFallback = onOpenSafeFallback,
            onNotificationClick = if (onOpenNotification == null) {
                { notification ->
                    val event = notification.eventType.trim().uppercase()
                    when (event) {
                        "KYC_SUBMITTED", "KYC_APPROVED", "KYC_REJECTED", "RE_KYC" -> showSettings = true
                        "SUPPORT_TICKET_UPDATED", "SUPPORT_UPDATE" -> showHelp = true
                        else -> {
                            selectedTab = 2
                            val bid = notification.effectiveEntityId
                            if (bid.isNotBlank()) {
                                userBookings.find { it.id == bid }?.let { detailBookingTarget = it }
                            }
                        }
                    }
                }
            } else null
        )
    }
}
