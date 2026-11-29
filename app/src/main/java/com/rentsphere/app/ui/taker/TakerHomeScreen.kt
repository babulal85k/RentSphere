package com.rentsphere.app.ui.taker

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.Logout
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
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.AppSettingsDialog
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.AppStrings
import com.rentsphere.app.ui.common.HelpSupportDialog
import com.rentsphere.app.ui.common.ItemReviewsDialog
import com.rentsphere.app.ui.common.LocalAppLanguage
import com.rentsphere.app.ui.common.NotificationHistoryDialog
import com.rentsphere.app.ui.common.SingleImagePickerButton
import com.rentsphere.app.ui.common.TopBarLanguageToggle
import com.rentsphere.app.ui.common.getLocalizedName
import com.rentsphere.app.ui.common.getLocalizedTitle
import com.rentsphere.app.ui.common.tr
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.ui.theme.TertiaryLight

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
    onSubmitReview: (String, Int, String) -> Unit = { _, _, _ -> },
    onSubmitTicket: (String, String, String) -> Unit = { _, _, _ -> },
    onSubmitKyc: (String, String, String) -> Unit = { _, _, _ -> },
    onUpdateLocation: (String, String, Double, Double) -> Unit = { _, _, _, _ -> },
    onUpdateProfile: (name: String, phone: String, email: String, city: String, state: String, address: String, bio: String, photoUrl: String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onDeleteAccount: () -> Unit = {},
    onDeleteNotification: (String) -> Unit = {},
    onClearAllNotifications: () -> Unit = {},
    currentThemeMode: com.rentsphere.app.ui.theme.AppThemeMode = com.rentsphere.app.ui.theme.LocalThemeMode.current,
    onThemeModeChange: (com.rentsphere.app.ui.theme.AppThemeMode) -> Unit = {},
    currentLanguage: AppLanguage = LocalAppLanguage.current,
    onLanguageChange: (AppLanguage) -> Unit = {},
    onLogout: () -> Unit
) {
    var selectedScope by remember { mutableStateOf(GeoScope.HYPER_LOCAL) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var sortByPriceAsc by remember { mutableStateOf<Boolean?>(null) } // null: default, true: low to high, false: high to low
    var selectedDetailItem by remember { mutableStateOf<RentalItem?>(null) }
    var itemToBook by remember { mutableStateOf<RentalItem?>(null) }
    var reviewItemTarget by remember { mutableStateOf<RentalItem?>(null) }
    var openReviewInWriteMode by remember { mutableStateOf(false) }

    // Dialog sheets
    var showSettings by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var showOptionsMenu by remember { mutableStateOf(false) }

    // Delivery Location PIN Selection
    var customerPinCode by remember { mutableStateOf("560001") }
    var showPinSelectorDialog by remember { mutableStateOf(false) }

    val categories = listOf("All", "Cameras", "Drones", "Electronics", "Audio & Sound", "Tools", "Mobility", "Camping")

    val filteredItems = remember(allItems, user, selectedScope, searchQuery, selectedCategory, sortByPriceAsc) {
        val tokens = searchQuery.trim().split("\\s+".toRegex()).filter { it.isNotBlank() }

        val list = allItems.filter { item ->
            val scopeMatch = GeoAvailabilityEngine.isEligibleForScope(item, user, selectedScope)
            val categoryMatch = selectedCategory == "All" || item.category.equals(selectedCategory, ignoreCase = true)

            val searchMatch = if (tokens.isEmpty()) {
                true
            } else {
                tokens.all { token ->
                    item.title.contains(token, ignoreCase = true) ||
                            item.category.contains(token, ignoreCase = true) ||
                            item.description.contains(token, ignoreCase = true) ||
                            item.city.contains(token, ignoreCase = true) ||
                            item.state.contains(token, ignoreCase = true) ||
                            item.ownerName.contains(token, ignoreCase = true)
                }
            }

            scopeMatch && categoryMatch && searchMatch
        }

        when (sortByPriceAsc) {
            true -> list.sortedBy { it.dailyRateInr }
            false -> list.sortedByDescending { it.dailyRateInr }
            null -> list
        }
    }

    val serviceabilityMap = remember(filteredItems, customerPinCode, user) {
        filteredItems.associate { item ->
            item.id to ProductServiceabilityEngine.evaluate(
                item = item,
                customerPin = customerPinCode,
                customerLat = user.latitude,
                customerLon = user.longitude,
                customerDistrict = user.city,
                customerState = user.state
            )
        }
    }

    val groupedProducts = remember(filteredItems, serviceabilityMap) {
        ProductServiceabilityEngine.sortAndGroupProducts(filteredItems, serviceabilityMap)
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0: Available to Rent, 1: My Bookings
    var selectedBookingFilter by remember { mutableStateOf("All") }
    val bookingFilters = listOf("All", "Active", "Pending", "Completed", "Disputed")

    val activeBookingsCount = remember(userBookings) {
        userBookings.count {
            it.status == BookingStatus.ACTIVE_IN_USE ||
            it.status == BookingStatus.APPROVED_AWAITING_PICKUP ||
            it.status == BookingStatus.PENDING_APPROVAL
        }
    }

    val displayedBookings = remember(userBookings, selectedBookingFilter) {
        when (selectedBookingFilter) {
            "Active" -> userBookings.filter {
                it.status == BookingStatus.ACTIVE_IN_USE ||
                it.status == BookingStatus.APPROVED_AWAITING_PICKUP
            }
            "Pending" -> userBookings.filter { it.status == BookingStatus.PENDING_APPROVAL }
            "Completed" -> userBookings.filter { it.status == BookingStatus.COMPLETED_RETURNED }
            "Disputed" -> userBookings.filter { it.status == BookingStatus.DISPUTED }
            else -> userBookings
        }
    }

    val detailItem = selectedDetailItem
    if (detailItem != null) {
        ItemDetailScreen(
            item = detailItem,
            user = user,
            initialScope = selectedScope,
            reviews = reviewsForItem(detailItem.id),
            onDismiss = { selectedDetailItem = null },
            onConfirmBooking = { days, delayStart, partner, scope ->
                onBookItem(detailItem, scope, days, delayStart, partner)
                selectedDetailItem = null
            },
            onConfirmBookingAdv = { mode, periods, startMs, endMs, partner, scope, returnMethod, paymentMethod ->
                if (onBookItemAdv != null) {
                    onBookItemAdv(detailItem, scope, periods, 0, partner, mode, startMs, endMs, returnMethod, paymentMethod)
                } else {
                    onBookItem(detailItem, scope, periods, 0, partner)
                }
                selectedDetailItem = null
            },
            onSubmitReview = { rating, comment ->
                onSubmitReview(detailItem.id, rating, comment)
            }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("RentSphere".tr(currentLanguage), fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.width(6.dp))
                            Badge(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ) { Text(AppStrings.roleBorrower(currentLanguage)) }
                        }
                        Text(
                            "${user.city}, ${user.state} • ${selectedScope.getLocalizedTitle(currentLanguage)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    TopBarLanguageToggle(
                        currentLanguage = currentLanguage,
                        onLanguageChange = onLanguageChange
                    )
                    // Notifications Tray Button with Live Count Badge
                    IconButton(onClick = { showNotifications = true }) {
                        BadgedBox(
                            badge = {
                                if (notifications.isNotEmpty()) {
                                    Badge(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ) { Text(notifications.size.coerceAtMost(99).toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = "Notifications")
                        }
                    }

                    // SphereBot 24/7 AI Assistant Shortcut
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.Rounded.SmartToy, contentDescription = "SphereBot AI Help", tint = MaterialTheme.colorScheme.primary)
                    }

                    // Upgraded Action Overflow Menu
                    Box {
                        IconButton(onClick = { showOptionsMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More Options")
                        }

                        DropdownMenu(
                            expanded = showOptionsMenu,
                            onDismissRequest = { showOptionsMenu = false },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(min = 220.dp)
                        ) {
                            // User Info Card Header
                            DropdownMenuItem(
                                text = {
                                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                        Text(
                                            user.fullName.ifBlank { "User Account" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            user.effectiveEmail.ifBlank { user.effectivePhone }.ifBlank { "Borrower Member" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    showSettings = true
                                },
                                leadingIcon = {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                user.fullName.take(1).uppercase().ifBlank { "U" },
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            // Delivery Location / PIN Selector
                            DropdownMenuItem(
                                text = { Text(if (currentLanguage == AppLanguage.HINDI) "डिलीवरी पिन ($customerPinCode)" else "Delivery PIN ($customerPinCode)") },
                                onClick = {
                                    showOptionsMenu = false
                                    showPinSelectorDialog = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.PinDrop, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            )

                            // Profile & App Settings
                            DropdownMenuItem(
                                text = { Text("Account & Settings".tr(currentLanguage)) },
                                onClick = {
                                    showOptionsMenu = false
                                    showSettings = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            )

                            // SphereBot AI & FAQ
                            DropdownMenuItem(
                                text = { Text("SphereBot AI Help & FAQ".tr(currentLanguage)) },
                                onClick = {
                                    showOptionsMenu = false
                                    showHelp = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.SupportAgent, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                }
                            )

                            // Theme Toggle Menu item
                            val isDark = currentThemeMode == com.rentsphere.app.ui.theme.AppThemeMode.DARK
                            DropdownMenuItem(
                                text = {
                                    Text(if (isDark) (if (currentLanguage == AppLanguage.HINDI) "लाइट मोड में बदलें" else "Switch to Light Mode") else (if (currentLanguage == AppLanguage.HINDI) "डार्क मोड में बदलें" else "Switch to Dark Mode"))
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onThemeModeChange(
                                        if (isDark) com.rentsphere.app.ui.theme.AppThemeMode.LIGHT
                                        else com.rentsphere.app.ui.theme.AppThemeMode.DARK
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            // Sign Out
                            DropdownMenuItem(
                                text = {
                                    Text("Sign Out".tr(currentLanguage), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onLogout()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Logout,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (user.isReKycRequired) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable { showSettings = true }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Re-KYC Verification Required", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(
                                user.kycRejectionReason.ifBlank { "Admin has requested updated identity documents. Tap to complete Re-KYC." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }

            // Primary Tabs: Available to Rent vs My Bookings
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier.fillMaxWidth()
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    text = { Text("${AppStrings.tabAvailableToRent(currentLanguage)} (${filteredItems.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (activeBookingsCount > 0) {
                                    Badge { Text("$activeBookingsCount") }
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Assignment, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    },
                    text = { Text("${AppStrings.tabMyBookings(currentLanguage)} (${userBookings.size})") }
                )
            }

            when (selectedTab) {
                0 -> {
                    // Delivery Location Banner ("Delivering to [PIN CODE]")
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPinSelectorDialog = true },
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (currentLanguage == AppLanguage.HINDI) "डिलीवरी स्थान: $customerPinCode" else "Delivering to $customerPinCode",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val pinLookup = IndianPinCodeDirectory.lookup(customerPinCode)
                            if (pinLookup != null) {
                                Text(
                                    " • ${pinLookup.city}, ${pinLookup.state}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "Change",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Delivery Location PIN Selection Dialog
                    if (showPinSelectorDialog) {
                        var tempPin by remember { mutableStateOf(customerPinCode) }
                        var pinSuggestions by remember { mutableStateOf(IndianPinCodeDirectory.search(customerPinCode, 5)) }

                        AlertDialog(
                            onDismissRequest = { showPinSelectorDialog = false },
                            icon = { Icon(Icons.Rounded.PinDrop, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            title = { Text("Select Delivery Location") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        "Enter your 6-digit Indian PIN code to evaluate real-time delivery coverage and store pickup options.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = tempPin,
                                        onValueChange = {
                                            if (it.length <= 6 && it.all { char -> char.isDigit() }) {
                                                tempPin = it
                                                pinSuggestions = IndianPinCodeDirectory.search(it, 5)
                                            }
                                        },
                                        label = { Text("6-Digit Indian PIN Code") },
                                        placeholder = { Text("e.g. 560001, 110001, 400001") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    val lookup = IndianPinCodeDirectory.lookup(tempPin)
                                    if (lookup != null) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    Icons.Rounded.LocationCity,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Column {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            "City: ",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        Text(
                                                            lookup.city,
                                                            fontWeight = FontWeight.Bold,
                                                            style = MaterialTheme.typography.titleMedium,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    Text(
                                                        "${lookup.district}, ${lookup.state} (${lookup.hubName})",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (pinSuggestions.isNotEmpty()) {
                                        Text("Quick Select Area:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(pinSuggestions) { pinInfo ->
                                                SuggestionChip(
                                                    onClick = {
                                                        tempPin = pinInfo.pinCode
                                                        customerPinCode = pinInfo.pinCode
                                                        showPinSelectorDialog = false
                                                    },
                                                    label = { Text("${pinInfo.pinCode} (${pinInfo.city})", style = MaterialTheme.typography.labelSmall) }
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        if (IndianPinCodeDirectory.isValid(tempPin)) {
                                            customerPinCode = tempPin
                                            showPinSelectorDialog = false
                                        }
                                    },
                                    enabled = IndianPinCodeDirectory.isValid(tempPin)
                                ) {
                                    Text("Apply PIN")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showPinSelectorDialog = false }) {
                                    Text("Cancel")
                                }
                            }
                        )
                    }

                    // Search Bar with Clean Pill Shape & TravelExplore Icon
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                AppStrings.searchHint(currentLanguage),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.TravelExplore,
                                    contentDescription = "Search & Explore",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        Icons.Rounded.Cancel,
                                        contentDescription = "Clear search",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )

                    // Category & Sort Controls Row with Improved Spacing
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(items = categories) { cat: String ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = cat },
                                    label = { Text(cat.tr(currentLanguage), style = MaterialTheme.typography.labelMedium) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        // Price Sorting Chip
                        AssistChip(
                            onClick = {
                                sortByPriceAsc = when (sortByPriceAsc) {
                                    null -> true
                                    true -> false
                                    false -> null
                                }
                            },
                            label = {
                                Text(
                                    when (sortByPriceAsc) {
                                        true -> "₹ Low-High"
                                        false -> "₹ High-Low"
                                        null -> "Sort: Default"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (sortByPriceAsc != null) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = when (sortByPriceAsc) {
                                        true -> Icons.Rounded.ArrowUpward
                                        false -> Icons.Rounded.ArrowDownward
                                        null -> Icons.Rounded.SwapVert
                                    },
                                    contentDescription = "Sort by price",
                                    tint = if (sortByPriceAsc != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (sortByPriceAsc != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                            )
                        )
                    }

                    // Geographic Scope Delivery Reach Section Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Delivery Radius",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "• ${selectedScope.subtitle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Geographic Scope Selector
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = GeoScope.entries.toList()) { scope: GeoScope ->
                            FilterChip(
                                selected = selectedScope == scope,
                                onClick = { selectedScope = scope },
                                label = { Text(scope.getLocalizedTitle(currentLanguage), style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (scope) {
                                            GeoScope.HYPER_LOCAL -> Icons.Rounded.NearMe
                                            GeoScope.CITY_WIDE -> Icons.Rounded.LocationCity
                                            GeoScope.STATE_LEVEL -> Icons.Rounded.LocalShipping
                                            GeoScope.NATIONAL -> Icons.Rounded.FlightTakeoff
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // If scope has no items, recommend expanding
                        if (filteredItems.isEmpty()) {
                            item {
                                if (selectedScope != GeoScope.NATIONAL) {
                                    val nextScope = GeoScope.entries[selectedScope.ordinal + 1]
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                                    ) {
                                        Column(modifier = Modifier.padding(16.dp)) {
                                            Text(
                                                "No items found in ${selectedScope.title}",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                "Expand to ${nextScope.title} (${nextScope.subtitle}) to find items with courier delivery.",
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Button(
                                                onClick = { selectedScope = nextScope },
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text("Expand to ${nextScope.title}")
                                            }
                                        }
                                    }
                                } else {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(Icons.Rounded.SearchOff, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                if (searchQuery.isNotBlank()) "No items match \"$searchQuery\""
                                                else "No items found in this category",
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text("Try adjusting your keywords, switching categories, or clearing filters.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (searchQuery.isNotBlank() || selectedCategory != "All") {
                                                Spacer(Modifier.height(12.dp))
                                                OutlinedButton(
                                                    onClick = {
                                                        searchQuery = ""
                                                        selectedCategory = "All"
                                                    },
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Text("Clear All Filters")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // Section A: Deliverable to Customer Location (Nearest Vendor straight-line first)
                            if (groupedProducts.deliverable.isNotEmpty()) {
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.LocalShipping, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "Deliverable to $customerPinCode",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Badge(containerColor = SuccessGreen.copy(alpha = 0.2f), contentColor = SuccessGreen) {
                                            Text("${groupedProducts.deliverable.size}")
                                        }
                                    }
                                }
                                items(items = groupedProducts.deliverable, key = { "deliv_${it.id}" }) { item: RentalItem ->
                                    RentalItemCard(
                                        item = item,
                                        activeScope = selectedScope,
                                        serviceability = serviceabilityMap[item.id] ?: ProductServiceability(),
                                        onItemClick = { selectedDetailItem = item },
                                        onRentClick = { selectedDetailItem = item },
                                        onReviewsClick = { selectedDetailItem = item }
                                    )
                                }
                            }

                            // Section B: Available for Customer Store Pickup
                            if (groupedProducts.pickupOnly.isNotEmpty()) {
                                item {
                                    Spacer(Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "Available for Customer Store Pickup",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
                                            Text("${groupedProducts.pickupOnly.size}")
                                        }
                                    }
                                }
                                items(items = groupedProducts.pickupOnly, key = { "pickup_${it.id}" }) { item: RentalItem ->
                                    RentalItemCard(
                                        item = item,
                                        activeScope = selectedScope,
                                        serviceability = serviceabilityMap[item.id] ?: ProductServiceability(),
                                        onItemClick = { selectedDetailItem = item },
                                        onRentClick = { selectedDetailItem = item },
                                        onReviewsClick = { selectedDetailItem = item }
                                    )
                                }
                            }

                            // Section C: Not Serviceable for Delivery to your PIN
                            if (groupedProducts.unavailable.isNotEmpty()) {
                                item {
                                    Spacer(Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.LocationOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "Other Items (Not Deliverable to $customerPinCode)",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Badge(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                                            Text("${groupedProducts.unavailable.size}")
                                        }
                                    }
                                }
                                items(items = groupedProducts.unavailable, key = { "unavail_${it.id}" }) { item: RentalItem ->
                                    RentalItemCard(
                                        item = item,
                                        activeScope = selectedScope,
                                        serviceability = serviceabilityMap[item.id] ?: ProductServiceability(),
                                        onItemClick = { selectedDetailItem = item },
                                        onRentClick = { selectedDetailItem = item },
                                        onReviewsClick = { selectedDetailItem = item }
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // My Bookings Tab
                    // Booking Filter Chips
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = bookingFilters) { filter ->
                            val count = when (filter) {
                                "All" -> userBookings.size
                                "Active" -> userBookings.count {
                                    it.status == BookingStatus.ACTIVE_IN_USE ||
                                    it.status == BookingStatus.APPROVED_AWAITING_PICKUP
                                }
                                "Pending" -> userBookings.count { it.status == BookingStatus.PENDING_APPROVAL }
                                "Completed" -> userBookings.count { it.status == BookingStatus.COMPLETED_RETURNED }
                                "Disputed" -> userBookings.count { it.status == BookingStatus.DISPUTED }
                                else -> 0
                            }
                            FilterChip(
                                selected = selectedBookingFilter == filter,
                                onClick = { selectedBookingFilter = filter },
                                label = { Text("$filter ($count)", style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (displayedBookings.isEmpty()) {
                            item {
                                if (userBookings.isEmpty()) {
                                    Card(
                                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                                        shape = RoundedCornerShape(20.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(72.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Rounded.ShoppingBag,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(36.dp)
                                                )
                                            }
                                            Text(
                                                "No Bookings Yet",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                "You haven't rented any equipment or assets yet. Browse available cameras, drones, tools, and electronics in your area.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Button(
                                                onClick = { selectedTab = 0 },
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text("Explore Available to Rent")
                                            }
                                        }
                                    }
                                } else {
                                    Card(
                                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Rounded.SearchOff, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("No $selectedBookingFilter Bookings", fontWeight = FontWeight.Bold)
                                            Text("There are no bookings matching the \"$selectedBookingFilter\" filter.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            OutlinedButton(
                                                onClick = { selectedBookingFilter = "All" },
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text("View All Bookings")
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            item {
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Escrow Protection & Handover OTP", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                            Text(
                                                "Provide your 4-digit Pickup OTP to the owner or courier only after physical handover inspection.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            items(items = displayedBookings, key = { it.id }) { booking: BookingRequest ->
                                TakerBookingCard(
                                    booking = booking,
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
                                    onWriteReview = {
                                        val target = allItems.find { it.id == booking.itemId } ?: RentalItem(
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
    }

    // Checkout Modal with Delay Start & Multi-Delivery Partner
    itemToBook?.let { item ->
        BookingEscrowBottomSheet(
            item = item,
            scope = selectedScope,
            onDismiss = { itemToBook = null },
            onConfirmBooking = { days, delayStart, partner ->
                onBookItem(item, selectedScope, days, delayStart, partner)
                itemToBook = null
            }
        )
    }

    // Reviews Dialog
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

    // Settings Sheet
    if (showSettings) {
        AppSettingsDialog(
            user = user,
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            onSubmitKyc = onSubmitKyc,
            onUploadImage = onUploadImage,
            onUpdateLocation = onUpdateLocation,
            onUpdateProfile = onUpdateProfile,
            onDeleteAccount = onDeleteAccount,
            onDismiss = { showSettings = false },
            onLogout = onLogout
        )
    }

    // Help & Support Sheet
    if (showHelp) {
        HelpSupportDialog(
            user = user,
            onDismiss = { showHelp = false },
            onSubmitTicket = onSubmitTicket
        )
    }

    // Notifications Tray
    if (showNotifications) {
        NotificationHistoryDialog(
            notifications = notifications,
            onDismiss = { showNotifications = false },
            onDeleteNotification = onDeleteNotification,
            onClearAllNotifications = onClearAllNotifications,
            onNotificationClick = { notification ->
                showNotifications = false
                val text = "${notification.eventType} ${notification.subject} ${notification.body}".lowercase()
                when {
                    "kyc" in text || "verification" in text || "document" in text -> {
                        showSettings = true
                    }
                    "ticket" in text || "support" in text || "help" in text -> {
                        showHelp = true
                    }
                    "dispute" in text || "arbitration" in text -> {
                        selectedTab = 1
                        selectedBookingFilter = "Disputed"
                    }
                    else -> {
                        selectedTab = 1
                        selectedBookingFilter = when {
                            "completed" in text || "return" in text -> "Completed"
                            "pending" in text -> "Pending"
                            else -> "Active"
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun TakerBookingCard(
    booking: BookingRequest,
    onExtend: (extraDays: Int) -> Unit,
    onRequestEarlyReturn: (notes: String, proofUrl: String?) -> Unit,
    onRequestRecentPhoto: () -> Unit,
    onUploadImage: (suspend (Uri, String) -> Result<String>)? = null,
    onWriteReview: () -> Unit = {}
) {
    var showExtendDialog by remember { mutableStateOf(false) }
    var showEarlyReturnDialog by remember { mutableStateOf(false) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        val curLang = LocalAppLanguage.current
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(booking.itemTitle, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                if (booking.isEarlyReturnRequested) {
                    AssistChip(
                        onClick = {},
                        label = { Text("Early Return".tr()) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                AssistChip(
                    onClick = {},
                    label = { Text(booking.status.getLocalizedTitle(curLang)) }
                )
            }

            Text(
                "${"Duration".tr()}: ${booking.totalEffectiveDays} ${"days".tr()} (${booking.selectedScope.getLocalizedTitle(curLang)})" +
                        if (booking.startDateDelayDays > 0) " • +${booking.startDateDelayDays}d" else "",
                style = MaterialTheme.typography.bodySmall
            )

            if (booking.isCashOnDelivery) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SuccessGreen.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (curLang == AppLanguage.HINDI) "कैश ऑन डिलीवरी: हैंडओवर पर होस्ट को नकद या यूपीआई द्वारा ₹${booking.grandTotalInr} का भुगतान करें"
                            else "Cash on Delivery: Pay ₹${booking.grandTotalInr} in cash or UPI to host upon handover",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SuccessGreen
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Escrow Protection Active".tr()} • ₹${booking.grandTotalInr} ${"Secured".tr()}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Date, Time & Remaining Time Badge Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (booking.status == BookingStatus.ACTIVE_IN_USE) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Booked on".tr()}: ${booking.formattedBookingDate}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Start".tr()}: ${booking.formattedStartDate}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.EventAvailable, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${"Due Date".tr()}: ${booking.formattedEndDate}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (booking.status == BookingStatus.ACTIVE_IN_USE) {
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Timer, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${"Remaining".tr()}: ${booking.remainingTimeText()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = TertiaryLight
                            )
                        }
                        LinearProgressIndicator(
                            progress = { booking.progressFraction() },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }

            // Logistics / Tracking Info
            booking.deliveryPartner?.let { partner ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocalShipping, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${partner.getLocalizedName(curLang)} • ${"Tracking".tr()}: ${booking.trackingNumber ?: "Awaiting Dispatch".tr()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Recent Asset Condition Photo / Request Section
            if (!booking.recentConditionImageUrl.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { previewImageUrl = booking.recentConditionImageUrl }
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = booking.recentConditionImageUrl,
                            contentDescription = "Recent condition",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Verified, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Recent Asset Condition Photo".tr(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                            Text("Tap to inspect current physical condition".tr(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else if (booking.isRecentPhotoRequested) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Recent condition photo requested from owner (Awaiting upload)".tr(),
                        style = MaterialTheme.typography.labelSmall,
                        color = TertiaryLight,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (booking.status == BookingStatus.PENDING_APPROVAL || booking.status == BookingStatus.APPROVED_AWAITING_PICKUP) {
                OutlinedButton(
                    onClick = onRequestRecentPhoto,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ask for Recent Image of Item".tr(), style = MaterialTheme.typography.labelSmall)
                }
            }

            // OTP Display & Actions
            when (booking.status) {
                BookingStatus.APPROVED_AWAITING_PICKUP -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("${"Pickup Handover OTP".tr()}: ${booking.pickupOtp}", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                    Text("Share with owner or delivery driver at physical handover".tr(), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "QR Challenge Token: ${booking.handoverChallengeToken?.take(10) ?: booking.id.take(8)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Dual Verification Active".tr(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                "The rental clock will strictly start upon verified physical handover.".tr(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                BookingStatus.ACTIVE_IN_USE -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Rental Due Countdown banner
                            if (booking.isOverdue) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "OVERDUE • Return immediately to prevent additional late fees".tr(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "${"Due".tr()}: ${booking.formattedEndDate}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        booking.remainingTimeText(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (booking.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        booking.returnMethod.replace('_', ' '),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LockClock, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${"Return Handover OTP".tr()}: ${booking.returnOtp}", fontWeight = FontWeight.Bold)
                                    Text("Share when returning item to release deposit".tr(), style = MaterialTheme.typography.bodySmall)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showExtendDialog = true },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("+ Extend".tr())
                                }

                                if (!booking.isEarlyReturnRequested) {
                                    Button(
                                        onClick = { showEarlyReturnDialog = true },
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Return Early".tr())
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = { showEarlyReturnDialog = true },
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Early Return Active".tr())
                                    }
                                }
                            }

                            if (booking.isEarlyReturnRequested) {
                                Text(
                                    if (curLang == AppLanguage.HINDI) "शीघ्र वापसी शुरू की गई! जमा राशि तुरंत वापस पाने के लिए वापसी के समय मालिक को ओटीपी ${booking.returnOtp} दें।"
                                    else "Early return initiated! Provide OTP ${booking.returnOtp} to owner during return to immediately release deposit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                if (booking.earlyReturnNotes.isNotBlank()) {
                                    Text("Notes: ${booking.earlyReturnNotes}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                BookingStatus.COMPLETED_RETURNED -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Rental completed & deposit released.".tr(), color = SuccessGreen, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                "How was your experience with ${booking.itemTitle}? Leave a review to help the community.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(
                                onClick = onWriteReview,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Write Review & Rate Item".tr())
                            }
                        }
                    }
                }
                BookingStatus.DECLINED -> {
                    Text(
                        "Declined: ${booking.declineReason.ifBlank { "Owner unavailable" }} • 100% deposit refunded",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                else -> Unit
            }
        }
    }

    // Extend Duration Dialog
    if (showExtendDialog) {
        var extraDays by remember { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { showExtendDialog = false },
            title = { Text("Extend Rental Duration") },
            text = {
                Column {
                    Text("Need more time with ${booking.itemTitle}?")
                    Spacer(Modifier.height(12.dp))
                    Text("Additional Duration: +$extraDays Days", fontWeight = FontWeight.Bold)
                    Slider(
                        value = extraDays.toFloat(),
                        onValueChange = { extraDays = it.toInt() },
                        valueRange = 1f..7f,
                        steps = 5
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onExtend(extraDays)
                        showExtendDialog = false
                    }
                ) { Text("Confirm Extension") }
            },
            dismissButton = {
                TextButton(onClick = { showExtendDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Early Return Dialog
    if (showEarlyReturnDialog) {
        var notes by remember { mutableStateOf(booking.earlyReturnNotes) }
        var proofUrl by remember { mutableStateOf(booking.returnProofImageUrl ?: "") }

        AlertDialog(
            onDismissRequest = { showEarlyReturnDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FastForward, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Early Return Handover")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "You can return \"${booking.itemTitle}\" right away even before the rental period expires.",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("Your Return Handover OTP:", style = MaterialTheme.typography.labelSmall)
                            Text(booking.returnOtp, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                            Text("Provide this to owner or delivery partner during return to release your ₹${booking.refundableDepositInr} deposit immediately.", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Return reason / notes (optional)") },
                        placeholder = { Text("e.g. Project concluded early") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Condition Photo Proof", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SingleImagePickerButton(
                        buttonText = if (proofUrl.isBlank()) "Upload Return Photo from Device" else "Replace Photo",
                        folder = "return_proofs",
                        onUploadImage = onUploadImage,
                        onImageUploaded = { proofUrl = it }
                    )

                    if (proofUrl.isNotBlank()) {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = proofUrl,
                                    contentDescription = "Return photo preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { proofUrl = "" },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove photo", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = proofUrl,
                        onValueChange = { proofUrl = it },
                        label = { Text("Or Image Link (HTTPS)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRequestEarlyReturn(notes, proofUrl.ifBlank { null })
                        showEarlyReturnDialog = false
                    }
                ) {
                    Text("Confirm Early Return")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEarlyReturnDialog = false }) { Text("Close") }
            }
        )
    }

    // Photo Preview Dialog
    previewImageUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { previewImageUrl = null },
            title = { Text("Asset Condition Photo") },
            text = {
                AsyncImage(
                    model = url,
                    contentDescription = "Condition preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            },
            confirmButton = {
                TextButton(onClick = { previewImageUrl = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun RentalItemCard(
    item: RentalItem,
    activeScope: GeoScope,
    serviceability: ProductServiceability = ProductServiceability(),
    onItemClick: () -> Unit,
    onRentClick: () -> Unit,
    onReviewsClick: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onItemClick)
    ) {
        Column {
            // Asset Image Carousel or Multi-Image Strip
            val allImages = item.allDisplayImages()
            var selectedImageIndex by remember { mutableIntStateOf(0) }

            if (allImages.isNotEmpty()) {
                val currentImage = allImages.getOrElse(selectedImageIndex) { allImages.first() }
                Box(modifier = Modifier.fillMaxWidth().height(180.dp)) {
                    AsyncImage(
                        model = currentImage,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )

                    // Photo count badge
                    if (allImages.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                        ) {
                            Text(
                                "${selectedImageIndex + 1}/${allImages.size} Photos",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Multiple Images Thumbnails Strip
                if (allImages.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(items = allImages) { imgUrl: String ->
                            val isSelected = allImages.indexOf(imgUrl) == selectedImageIndex
                            AsyncImage(
                                model = imgUrl,
                                contentDescription = "Item thumbnail",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedImageIndex = allImages.indexOf(imgUrl) }
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(16.dp)) {
                // Category & Rating Row
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = {},
                        label = { Text(item.category) },
                        shape = RoundedCornerShape(8.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    AssistChip(
                        onClick = {},
                        label = { Text("Up to ${item.maxSupportedScope.title}") },
                        shape = RoundedCornerShape(8.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(onClick = onReviewsClick)
                    ) {
                        Text("★ ${item.rating}", style = MaterialTheme.typography.labelLarge, color = TertiaryLight, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(4.dp))
                        Text("(${item.reviewCount})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (item.description.isNotBlank()) {
                    Text(
                        item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }

                // Inventory & Rental Duration Limits Strip
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val availQty = if (serviceability.availableQuantity > 0) serviceability.availableQuantity else item.usableStock
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when {
                            availQty <= 0 -> MaterialTheme.colorScheme.errorContainer
                            availQty == 1 -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        }
                    ) {
                        Text(
                            text = when {
                                availQty <= 0 -> "Out of Stock"
                                availQty == 1 -> "Only 1 unit left!"
                                else -> "$availQty units available"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                availQty <= 0 -> MaterialTheme.colorScheme.onErrorContainer
                                availQty == 1 -> MaterialTheme.colorScheme.onTertiaryContainer
                                else -> MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    val minH = item.rentalSettings?.minimumDurationHours ?: 24
                    val maxD = (item.rentalSettings?.maximumDurationHours ?: 720) / 24
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "Min ${minH}h • Max ${maxD}d",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // Serviceability Status Banner
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when (serviceability.status) {
                        ServiceabilityStatus.DELIVERABLE -> SuccessGreen.copy(alpha = 0.12f)
                        ServiceabilityStatus.PICKUP_ONLY -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                        ServiceabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                        ServiceabilityStatus.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (serviceability.status) {
                                ServiceabilityStatus.DELIVERABLE -> Icons.Rounded.LocalShipping
                                ServiceabilityStatus.PICKUP_ONLY -> Icons.Rounded.Storefront
                                ServiceabilityStatus.UNAVAILABLE -> Icons.Rounded.Block
                                ServiceabilityStatus.UNKNOWN -> Icons.Rounded.Info
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = when (serviceability.status) {
                                ServiceabilityStatus.DELIVERABLE -> SuccessGreen
                                ServiceabilityStatus.PICKUP_ONLY -> MaterialTheme.colorScheme.tertiary
                                ServiceabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
                                ServiceabilityStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = serviceability.reason.ifBlank { serviceability.status.label },
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                val distNote = if (serviceability.straightLineDistanceKm != null) {
                    " • ~${"%.1f".format(java.util.Locale.US, serviceability.straightLineDistanceKm)} km straight-line"
                } else {
                    ""
                }
                Text(
                    "${item.city}, ${item.state}$distNote • Owner: ${item.ownerName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val curLang = LocalAppLanguage.current
                    Column {
                        Text(
                            "₹${item.dailyRateInr} ${"/day".tr()}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            "${"Deposit".tr()}: ₹${item.securityDepositInr} • ${activeScope.getLocalizedTitle(curLang)}: ₹${activeScope.logisticsFeeInr}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onRentClick,
                        enabled = item.isStockAvailable,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (item.isStockAvailable) "Rent Now".tr() else "Out of Stock".tr(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookingEscrowBottomSheet(
    item: RentalItem,
    scope: GeoScope,
    onDismiss: () -> Unit,
    onConfirmBooking: (days: Int, delayStart: Int, partner: DeliveryPartner?) -> Unit
) {
    var days by remember { mutableIntStateOf(3) }
    var delayStartDays by remember { mutableIntStateOf(0) }
    var selectedPartner by remember {
        mutableStateOf<DeliveryPartner?>(
            if (scope == GeoScope.HYPER_LOCAL) DeliveryPartner.SHADOWFAX_LOCAL else DeliveryPartner.BLUEDART_AIR
        )
    }

    val subtotal = item.dailyRateInr * days
    val damageShield = (subtotal * 0.05).toInt()
    val totalPayable = subtotal + damageShield + scope.logisticsFeeInr + item.securityDepositInr

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            val curLang = LocalAppLanguage.current
            Text("Escrow Rental Checkout".tr(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(item.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))

            // Duration Slider
            Text("${"Rental Duration".tr()}: $days ${"days".tr()}", fontWeight = FontWeight.SemiBold)
            Slider(
                value = days.toFloat(),
                onValueChange = { days = it.toInt().coerceAtLeast(1) },
                valueRange = 1f..30f
            )

            // Start Delay Picker
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (delayStartDays == 0) "${"Rental Starts".tr()}: ${"Today".tr()}" else "${"Rental Starts".tr()}: +$delayStartDays ${"days".tr()}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 1, 2, 5).forEach { d ->
                        AssistChip(
                            onClick = { delayStartDays = d },
                            label = { Text(if (d == 0) "Today".tr() else "+${d}d") }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Multi-Delivery Partner Selection
            Text("Logistics & Return Delivery Partner".tr(), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            val availablePartners = if (scope == GeoScope.HYPER_LOCAL) {
                listOf(DeliveryPartner.SHADOWFAX_LOCAL, DeliveryPartner.DELHIVERY_EXPRESS)
            } else {
                listOf(DeliveryPartner.BLUEDART_AIR, DeliveryPartner.DELHIVERY_EXPRESS, DeliveryPartner.DTDC_SECURE, DeliveryPartner.SPEED_POST)
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(availablePartners) { partner ->
                    FilterChip(
                        selected = selectedPartner == partner,
                        onClick = { selectedPartner = partner },
                        label = { Text(partner.displayName.substringBefore(" ")) }
                    )
                }
            }

            val isLocal = scope == GeoScope.HYPER_LOCAL

            if (isLocal) {
                Spacer(Modifier.height(10.dp))
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.12f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, tint = SuccessGreen)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Cash on Delivery (COD) Enabled".tr(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = SuccessGreen)
                            Text(if (curLang == AppLanguage.HINDI) "स्थानीय हैंडओवर के लिए, आप डिलीवरी पर सीधे मालिक/कूरियर को नकद या यूपीआई द्वारा ₹$totalPayable का भुगतान कर सकते हैं।" else "For local handovers, you can pay ₹$totalPayable directly to the owner/courier in cash or UPI at delivery.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            PriceRow("Payment Mode".tr(), if (isLocal) "💵 Cash on Delivery (Pay at Handover)".tr() else "🛡️ Online Escrow".tr())
            PriceRow("${"Rental Subtotal".tr()} ($days ${"days".tr()} × ₹${item.dailyRateInr})", "₹$subtotal")
            PriceRow("5% Escrow Damage Shield".tr(), "₹$damageShield")
            PriceRow("${scope.getLocalizedTitle(curLang)} (${selectedPartner?.displayName?.substringBefore(" ") ?: "Standard".tr()})", "₹${scope.logisticsFeeInr}")
            PriceRow("100% Refundable Security Deposit".tr(), "₹${item.securityDepositInr}")
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            PriceRow(if (isLocal) "Total Payable on Delivery".tr() else "Total Escrow Hold".tr(), "₹$totalPayable", bold = true)

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onConfirmBooking(days, delayStartDays, selectedPartner) },
                shape = RoundedCornerShape(12.dp),
                colors = if (isLocal) ButtonDefaults.buttonColors(containerColor = SuccessGreen) else ButtonDefaults.buttonColors(),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(
                    if (isLocal) Icons.Rounded.Payments else Icons.Rounded.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isLocal) "Book with Cash on Delivery & Get OTP".tr()
                    else "Pay Escrow & Generate Pickup OTP".tr(),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun PriceRow(label: String, value: String, bold: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}
