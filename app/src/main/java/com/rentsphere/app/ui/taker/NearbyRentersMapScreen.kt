package com.rentsphere.app.ui.taker

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.GeoAvailabilityEngine
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.ui.common.RentSphereEmptyState
import com.rentsphere.app.ui.common.RentSphereStatusPill
import com.rentsphere.app.ui.common.StatusTone
import com.rentsphere.app.ui.theme.SuccessGreen
import com.rentsphere.app.ui.theme.TertiaryLight
import com.rentsphere.app.util.LocationServiceHelper
import com.rentsphere.app.util.RentSphereImageRequests
import com.rentsphere.app.util.ResolvedDeviceLocation
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Aggregated view of a verified Renter / Equipment Owner storefront.
 */
data class NearbyRenterProfile(
    val ownerId: String,
    val ownerName: String,
    val city: String,
    val state: String,
    val pinCode: String,
    val latitude: Double,
    val longitude: Double,
    val hasCoordinates: Boolean,
    val distanceKm: Double?,
    val averageRating: Double,
    val itemCount: Int,
    val lowestDailyRateInr: Int,
    val supportsDelivery: Boolean,
    val supportsPickup: Boolean,
    val items: List<RentalItem>
)

object NearbyRentersEngine {
    /**
     * Groups approved items by ownerId, calculates real Haversine straight-line distance
     * when both user and owner coordinates are valid, filters by maxRadiusKm (null = all),
     * and sorts strictly nearest-first (then highest rating).
     */
    fun buildNearbyRenters(
        items: List<RentalItem>,
        userLat: Double,
        userLon: Double,
        maxRadiusKm: Double? = null
    ): List<NearbyRenterProfile> {
        val hasUserCoords = userLat != 0.0 || userLon != 0.0
        return items
            .filter { it.ownerId.isNotBlank() }
            .groupBy { it.ownerId }
            .map { (ownerId, ownerItems) ->
                val primaryWithCoords = ownerItems.firstOrNull { it.latitude != 0.0 || it.longitude != 0.0 }
                val refItem = primaryWithCoords ?: ownerItems.first()
                val lat = primaryWithCoords?.latitude ?: 0.0
                val lon = primaryWithCoords?.longitude ?: 0.0
                val hasOwnerCoords = primaryWithCoords != null

                val distKm = if (hasUserCoords && hasOwnerCoords) {
                    GeoAvailabilityEngine.distanceKm(userLat, userLon, lat, lon)
                } else {
                    null
                }

                val avgRating = ownerItems.map { it.rating }.average().takeIf { !it.isNaN() } ?: 4.8
                val minRate = ownerItems.minOfOrNull { it.dailyRateInr } ?: 0

                NearbyRenterProfile(
                    ownerId = ownerId,
                    ownerName = refItem.ownerName.ifBlank { "Verified Owner" },
                    city = refItem.city,
                    state = refItem.state,
                    pinCode = refItem.pinCode,
                    latitude = lat,
                    longitude = lon,
                    hasCoordinates = hasOwnerCoords,
                    distanceKm = distKm,
                    averageRating = avgRating,
                    itemCount = ownerItems.size,
                    lowestDailyRateInr = minRate,
                    supportsDelivery = ownerItems.any { it.allowVendorDelivery || it.allowCourierDelivery },
                    supportsPickup = ownerItems.any { it.allowCustomerPickup },
                    items = ownerItems.sortedBy { it.dailyRateInr }
                )
            }
            .filter { renter ->
                if (maxRadiusKm == null || !hasUserCoords) {
                    true
                } else {
                    renter.distanceKm != null && renter.distanceKm <= maxRadiusKm
                }
            }
            .sortedWith(
                compareBy<NearbyRenterProfile> { it.distanceKm ?: Double.MAX_VALUE }
                    .thenByDescending { it.averageRating }
                    .thenByDescending { it.itemCount }
            )
    }
}

private enum class StoreBrowseSection {
    ALL_STORES,
    NEARBY
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyRentersTab(
    items: List<RentalItem>,
    userLat: Double,
    userLon: Double,
    userCity: String,
    userState: String,
    userPinCode: String,
    onLocationDetected: (ResolvedDeviceLocation) -> Unit,
    onSelectItem: (RentalItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeSection by remember { mutableStateOf(StoreBrowseSection.ALL_STORES) }
    var storeSearchQuery by remember { mutableStateOf("") }
    var selectedRadiusKm by remember { mutableStateOf<Double?>(null) }
    var isDetectingGps by remember { mutableStateOf(false) }
    var gpsStatusMessage by remember { mutableStateOf<String?>(null) }
    var selectedStoreProfile by remember { mutableStateOf<NearbyRenterProfile?>(null) }

    val hasLiveUserCoords = userLat != 0.0 || userLon != 0.0

    var autoRadiusInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(hasLiveUserCoords) {
        if (hasLiveUserCoords && !autoRadiusInitialized) {
            autoRadiusInitialized = true
            selectedRadiusKm = 40.0
        }
    }

    fun triggerGpsFetch() {
        scope.launch {
            isDetectingGps = true
            gpsStatusMessage = "Detecting live GPS location..."
            LocationServiceHelper.fetchCurrentLocation(context)
                .onSuccess { resolved ->
                    onLocationDetected(resolved)
                    gpsStatusMessage = listOfNotNull(
                        resolved.city.takeIf { it.isNotBlank() },
                        resolved.state.takeIf { it.isNotBlank() },
                        resolved.pinCode.takeIf { it.isNotBlank() }
                    ).joinToString(", ").ifBlank {
                        "GPS locked (${"%.4f".format(Locale.US, resolved.latitude)}, ${"%.4f".format(Locale.US, resolved.longitude)})"
                    }
                }
                .onFailure { err ->
                    gpsStatusMessage = err.localizedMessage ?: "Unable to fetch GPS location."
                }
            isDetectingGps = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            triggerGpsFetch()
        } else {
            gpsStatusMessage = "Location permission denied. Enable Location in App Settings for nearby distance."
        }
    }

    val allStores = remember(items, userLat, userLon, storeSearchQuery) {
        val base = NearbyRentersEngine.buildNearbyRenters(
            items = items,
            userLat = userLat,
            userLon = userLon,
            maxRadiusKm = null
        )
        val q = storeSearchQuery.trim()
        if (q.isBlank()) base
        else base.filter { store ->
            store.ownerName.contains(q, ignoreCase = true) ||
                store.city.contains(q, ignoreCase = true) ||
                store.state.contains(q, ignoreCase = true) ||
                store.pinCode.contains(q, ignoreCase = true) ||
                store.items.any { it.title.contains(q, ignoreCase = true) || it.category.contains(q, ignoreCase = true) }
        }
    }

    val nearbyRenters = remember(items, userLat, userLon, selectedRadiusKm) {
        NearbyRentersEngine.buildNearbyRenters(
            items = items,
            userLat = userLat,
            userLon = userLon,
            maxRadiusKm = selectedRadiusKm
        )
    }

    val radiusOptions: List<Pair<String, Double?>> = listOf(
        "5 km" to 5.0,
        "15 km" to 15.0,
        "40 km" to 40.0,
        "100 km" to 100.0,
        "All" to null
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Sub-navigation inside Browse by Store: All Stores vs Nearby
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isAllSelected = activeSection == StoreBrowseSection.ALL_STORES
                        Surface(
                            onClick = { activeSection = StoreBrowseSection.ALL_STORES },
                            shape = RoundedCornerShape(9.dp),
                            color = if (isAllSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
                            contentColor = if (isAllSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.Store, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "All Stores (${allStores.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isAllSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        val isNearbySelected = activeSection == StoreBrowseSection.NEARBY
                        Surface(
                            onClick = { activeSection = StoreBrowseSection.NEARBY },
                            shape = RoundedCornerShape(9.dp),
                            color = if (isNearbySelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
                            contentColor = if (isNearbySelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.NearMe, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Nearby (${nearbyRenters.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isNearbySelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }

        if (activeSection == StoreBrowseSection.ALL_STORES) {
            OutlinedTextField(
                value = storeSearchQuery,
                onValueChange = { storeSearchQuery = it },
                placeholder = { Text("Search stores by owner, city, PIN, or gear...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                trailingIcon = {
                    if (storeSearchQuery.isNotBlank()) {
                        IconButton(onClick = { storeSearchQuery = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (allStores.isEmpty()) {
                    item {
                        RentSphereEmptyState(
                            icon = Icons.Rounded.Storefront,
                            title = "No matching stores found",
                            description = "Try clearing your search or switch to 'Nearby' to explore verified rental stores around your location.",
                            actionLabel = if (storeSearchQuery.isNotBlank()) "Clear Search" else null,
                            onAction = if (storeSearchQuery.isNotBlank()) ({ storeSearchQuery = "" }) else null
                        )
                    }
                } else {
                    items(allStores, key = { "store_${it.ownerId}" }) { store ->
                        NearbyRenterCard(
                            renter = store,
                            onOpenStoreProfile = { selectedStoreProfile = store },
                            onSelectItem = onSelectItem
                        )
                    }
                }
            }
        } else {
            // Top Location + GPS Detection Card (Nearby section)
            Card(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (hasLiveUserCoords) SuccessGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = if (hasLiveUserCoords) SuccessGreen else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val locHeader = listOfNotNull(
                                userCity.takeIf { it.isNotBlank() },
                                userState.takeIf { it.isNotBlank() },
                                userPinCode.takeIf { it.isNotBlank() }
                            ).joinToString(", ").ifBlank { "Location not set" }
                            Text(
                                locHeader,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                gpsStatusMessage ?: if (hasLiveUserCoords) {
                                    "GPS active • ${nearbyRenters.size} nearby store(s)"
                                } else {
                                    "Tap 'Use GPS' to measure exact distances"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                if (LocationServiceHelper.hasLocationPermission(context)) {
                                    triggerGpsFetch()
                                } else {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            },
                            enabled = !isDetectingGps,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            if (isDetectingGps) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Locating", style = MaterialTheme.typography.labelSmall)
                            } else {
                                Icon(Icons.Rounded.GpsFixed, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Use GPS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Distance Radius Chips
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(radiusOptions) { (label, km) ->
                            FilterChip(
                                selected = selectedRadiusKm == km,
                                onClick = { selectedRadiusKm = km },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }

            // Nearby Renters / Stores List
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Nearby Stores (${nearbyRenters.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (selectedRadiusKm != null && hasLiveUserCoords) {
                            RentSphereStatusPill(
                                text = "Within ${selectedRadiusKm!!.toInt()} km",
                                tone = StatusTone.PRIMARY
                            )
                        }
                    }
                }

                if (nearbyRenters.isEmpty()) {
                    item {
                        RentSphereEmptyState(
                            icon = Icons.Rounded.LocationOff,
                            title = "No stores found in this radius",
                            description = "Try expanding the distance radius or switch to 'All' to see verified stores across India.",
                            actionLabel = if (selectedRadiusKm != null) "Show All Stores" else null,
                            onAction = if (selectedRadiusKm != null) ({ selectedRadiusKm = null }) else null
                        )
                    }
                } else {
                    items(nearbyRenters, key = { it.ownerId }) { renter ->
                        NearbyRenterCard(
                            renter = renter,
                            onOpenStoreProfile = { selectedStoreProfile = renter },
                            onSelectItem = onSelectItem
                        )
                    }
                }
            }
        }
    }

    val activeProfile = selectedStoreProfile
    if (activeProfile != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedStoreProfile = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            StoreProfileSheetContent(
                renter = activeProfile,
                onSelectItem = { item ->
                    selectedStoreProfile = null
                    onSelectItem(item)
                },
                onClose = { selectedStoreProfile = null }
            )
        }
    }
}

@Composable
fun StoreProfileSheetContent(
    renter: NearbyRenterProfile,
    onSelectItem: (RentalItem) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        renter.ownerName.take(1).uppercase(),
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        renter.ownerName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        Icons.Rounded.Verified,
                        contentDescription = "Verified store",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                val locationLine = listOfNotNull(
                    renter.city.takeIf { it.isNotBlank() },
                    renter.state.takeIf { it.isNotBlank() },
                    renter.pinCode.takeIf { it.isNotBlank() }
                ).joinToString(", ").ifBlank { "Verified Marketplace Store" }
                Text(
                    locationLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close store profile")
            }
        }

        // Store summary badges
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            RentSphereStatusPill(
                text = "★ ${"%.1f".format(Locale.US, renter.averageRating)}",
                tone = StatusTone.WARNING
            )
            RentSphereStatusPill(
                text = "${renter.itemCount} Listing(s)",
                tone = StatusTone.PRIMARY
            )
            if (renter.distanceKm != null) {
                RentSphereStatusPill(
                    text = "~${"%.1f".format(Locale.US, renter.distanceKm)} km",
                    tone = StatusTone.SUCCESS
                )
            }
            if (renter.supportsDelivery) {
                RentSphereStatusPill(text = "Delivery", tone = StatusTone.SECONDARY)
            }
            if (renter.supportsPickup) {
                RentSphereStatusPill(text = "Pickup", tone = StatusTone.NEUTRAL)
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        Text(
            "Store Catalog (From ₹${renter.lowestDailyRateInr}/day)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        val listContext = LocalContext.current
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(
                items = renter.items,
                key = { "profile_item_${it.id}" },
                contentType = { "store_profile_item" }
            ) { item ->
                Card(
                    onClick = { onSelectItem(item) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val thumb = item.bestGridThumbnailUrl()
                        if (thumb.isNotBlank()) {
                            val req = remember(thumb) {
                                RentSphereImageRequests.squareThumbnail(listContext, thumb, 160)
                            }
                            AsyncImage(
                                model = req,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${item.category} • Deposit ₹${item.securityDepositInr}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "₹${item.dailyRateInr}/day",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                if (item.isStockAvailable) "Available" else "Out of stock",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.isStockAvailable) SuccessGreen else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NearbyRenterCard(
    renter: NearbyRenterProfile,
    onOpenStoreProfile: () -> Unit,
    onSelectItem: (RentalItem) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStoreProfile)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            renter.ownerName.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            renter.ownerName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = TertiaryLight, modifier = Modifier.size(14.dp))
                        Text("%.1f".format(Locale.US, renter.averageRating), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                    val locationLine = listOfNotNull(
                        renter.city.takeIf { it.isNotBlank() },
                        renter.state.takeIf { it.isNotBlank() },
                        renter.pinCode.takeIf { it.isNotBlank() }
                    ).joinToString(", ").ifBlank { "Location not specified" }
                    Text(
                        locationLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (renter.distanceKm != null) {
                    RentSphereStatusPill(
                        text = "~${"%.1f".format(Locale.US, renter.distanceKm)} km",
                        tone = StatusTone.SUCCESS
                    )
                }
            }

            // Capabilities + starting price row + View Store action
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RentSphereStatusPill(
                    text = "${renter.itemCount} Asset(s) • ₹${renter.lowestDailyRateInr}/d",
                    tone = StatusTone.PRIMARY
                )
                if (renter.supportsDelivery) {
                    RentSphereStatusPill(text = "Delivery", tone = StatusTone.SECONDARY)
                }
                if (renter.supportsPickup) {
                    RentSphereStatusPill(text = "Pickup", tone = StatusTone.NEUTRAL)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onOpenStoreProfile,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 32.dp)
                ) {
                    Text("View Store", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }

            // Quick horizontal preview of this store's available items
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(renter.items, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(176.dp)
                            .clickable { onSelectItem(item) }
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val thumb = item.bestGridThumbnailUrl()
                            if (thumb.isNotBlank()) {
                                val cardContext = LocalContext.current
                                val req = remember(thumb) {
                                    RentSphereImageRequests.squareThumbnail(cardContext, thumb, 128)
                                }
                                AsyncImage(
                                    model = req,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "₹${item.dailyRateInr}/day",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
