package com.rentsphere.app.ui.taker

import android.content.Context
import com.rentsphere.app.data.model.GeoAvailabilityEngine
import com.rentsphere.app.data.model.GeoScope
import com.rentsphere.app.data.model.ProductServiceability
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.ServiceabilityStatus

enum class BorrowerSortOption(val label: String) {
    RELEVANCE("Curated Relevance"),
    PRICE_LOW_HIGH("Price: Low to High"),
    PRICE_HIGH_LOW("Price: High to Low"),
    TOP_RATED("Highest Rated"),
    NEWEST("Recently Listed")
}

enum class BorrowerFulfilmentFilter(val label: String) {
    ALL("All Options"),
    DELIVERY("Delivery"),
    PICKUP("Store Pickup")
}

data class BorrowerFilterState(
    val selectedCategory: String = "All",
    val maxDailyPriceInr: Int? = null,
    val maxRadiusKm: Double? = null,
    val fulfilment: BorrowerFulfilmentFilter = BorrowerFulfilmentFilter.ALL,
    val availableTodayOnly: Boolean = false,
    val minRating: Double = 0.0,
    val sortOption: BorrowerSortOption = BorrowerSortOption.RELEVANCE
) {
    val activeFilterCount: Int
        get() {
            var count = 0
            if (selectedCategory != "All") count++
            if (maxDailyPriceInr != null) count++
            if (maxRadiusKm != null) count++
            if (fulfilment != BorrowerFulfilmentFilter.ALL) count++
            if (availableTodayOnly) count++
            if (minRating > 0.0) count++
            if (sortOption != BorrowerSortOption.RELEVANCE) count++
            return count
        }

    val hasActiveRefinements: Boolean
        get() = activeFilterCount > 0
}

enum class SearchSuggestionKind { CATEGORY, PRODUCT }

data class BorrowerSearchSuggestion(
    val id: String,
    val label: String,
    val subtitle: String,
    val kind: SearchSuggestionKind,
    val item: RentalItem? = null
)

data class BorrowerDiscoverySections(
    val curatedForYou: List<RentalItem> = emptyList(),
    val popularNearby: List<RentalItem> = emptyList(),
    val recentlyListed: List<RentalItem> = emptyList(),
    val availableToday: List<RentalItem> = emptyList(),
    val nearbyStores: List<NearbyRenterProfile> = emptyList(),
    val exploreAll: List<RentalItem> = emptyList()
)

object BorrowerCategoryTaxonomy {
    val coreCategories: List<String> = listOf(
        "Cameras",
        "Computers",
        "Drones",
        "Electronics",
        "Tools",
        "Gaming",
        "Audio",
        "Appliances",
        "Vehicles"
    )

    /**
     * Merges the core marketplace category taxonomy with any additional categories
     * dynamically configured in real approved Firestore inventory.
     */
    fun buildCategories(items: List<RentalItem>): List<String> {
        val seenLower = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        coreCategories.forEach { cat ->
            seenLower.add(cat.lowercase())
            result.add(cat)
        }
        items.map { it.category.trim() }
            .filter { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .sorted()
            .forEach { dynamicCat ->
                if (seenLower.add(dynamicCat.lowercase())) {
                    result.add(dynamicCat)
                }
            }
        return result
    }
}

object BorrowerDiscoveryEngine {

    /**
     * Strictly deduplicates approved listings by stable Firestore document ID while
     * preserving ordering.
     */
    fun deduplicateById(items: List<RentalItem>): List<RentalItem> {
        val map = LinkedHashMap<String, RentalItem>(items.size)
        for (item in items) {
            if (item.id.isNotBlank()) {
                map[item.id] = item
            }
        }
        return map.values.toList()
    }

    /**
     * Determines whether an item is genuinely bookable for the user's current serviceability state.
     * Unapproved, zero-stock, or explicitly unserviceable items (when a PIN is set) are never
     * presented as bookable.
     */
    fun isBookableForLocation(
        item: RentalItem,
        serviceability: ProductServiceability?,
        customerPinCode: String
    ): Boolean {
        if (!item.isStockAvailable) return false
        if (customerPinCode.isBlank()) return true
        val svc = serviceability ?: return true
        return svc.status == ServiceabilityStatus.DELIVERABLE ||
            svc.status == ServiceabilityStatus.PICKUP_ONLY
    }

    /**
     * Applies search query and all Material 3 ModalBottomSheet filters to real approved inventory.
     */
    fun applyFiltersAndSort(
        items: List<RentalItem>,
        debouncedQuery: String,
        filterState: BorrowerFilterState,
        serviceabilityMap: Map<String, ProductServiceability>,
        customerPinCode: String,
        userLat: Double,
        userLon: Double
    ): List<RentalItem> {
        val uniqueItems = deduplicateById(items)
        val q = debouncedQuery.trim()
        val hasUserCoords = userLat != 0.0 || userLon != 0.0

        val filtered = uniqueItems.filter { item ->
            val matchesQuery = q.isBlank() ||
                item.title.contains(q, ignoreCase = true) ||
                item.category.contains(q, ignoreCase = true) ||
                item.brand.contains(q, ignoreCase = true) ||
                item.model.contains(q, ignoreCase = true) ||
                item.city.contains(q, ignoreCase = true) ||
                item.ownerName.contains(q, ignoreCase = true) ||
                item.pinCode.contains(q, ignoreCase = true)

            val matchesCategory = filterState.selectedCategory.equals("All", ignoreCase = true) ||
                item.category.equals(filterState.selectedCategory, ignoreCase = true) ||
                item.category.contains(filterState.selectedCategory, ignoreCase = true)

            val matchesPrice = filterState.maxDailyPriceInr == null ||
                item.dailyRateInr <= filterState.maxDailyPriceInr

            val svc = serviceabilityMap[item.id]
            val matchesFulfilment = when (filterState.fulfilment) {
                BorrowerFulfilmentFilter.ALL -> true
                BorrowerFulfilmentFilter.DELIVERY -> {
                    val supportsDelivery = item.allowVendorDelivery || item.allowCourierDelivery
                    if (customerPinCode.isBlank() || svc == null) supportsDelivery
                    else svc.status == ServiceabilityStatus.DELIVERABLE
                }
                BorrowerFulfilmentFilter.PICKUP -> item.allowCustomerPickup
            }

            val matchesAvailableToday = !filterState.availableTodayOnly || (
                item.isStockAvailable &&
                    isBookableForLocation(item, svc, customerPinCode) &&
                    item.estimatedDeliveryHours <= 24
                )

            val matchesRating = filterState.minRating <= 0.0 ||
                (item.reviewCount > 0 && item.rating >= filterState.minRating)

            val matchesRadius = if (filterState.maxRadiusKm == null || !hasUserCoords) {
                true
            } else if (item.latitude != 0.0 || item.longitude != 0.0) {
                GeoAvailabilityEngine.distanceKm(userLat, userLon, item.latitude, item.longitude) <= filterState.maxRadiusKm
            } else {
                // Keep items matching same PIN/city when coordinates are absent
                customerPinCode.isNotBlank() && item.pinCode == customerPinCode
            }

            matchesQuery &&
                matchesCategory &&
                matchesPrice &&
                matchesFulfilment &&
                matchesAvailableToday &&
                matchesRating &&
                matchesRadius
        }

        return when (filterState.sortOption) {
            BorrowerSortOption.PRICE_LOW_HIGH -> filtered.sortedWith(
                compareBy<RentalItem> { !isBookableForLocation(it, serviceabilityMap[it.id], customerPinCode) }
                    .thenBy { it.dailyRateInr }
            )
            BorrowerSortOption.PRICE_HIGH_LOW -> filtered.sortedWith(
                compareBy<RentalItem> { !isBookableForLocation(it, serviceabilityMap[it.id], customerPinCode) }
                    .thenByDescending { it.dailyRateInr }
            )
            BorrowerSortOption.TOP_RATED -> filtered.sortedWith(
                compareBy<RentalItem> { !isBookableForLocation(it, serviceabilityMap[it.id], customerPinCode) }
                    .thenByDescending { if (it.reviewCount > 0) it.rating else 0.0 }
                    .thenByDescending { it.reviewCount }
            )
            BorrowerSortOption.NEWEST -> filtered.sortedWith(
                compareBy<RentalItem> { !isBookableForLocation(it, serviceabilityMap[it.id], customerPinCode) }
                    .thenByDescending { it.createdAt }
            )
            BorrowerSortOption.RELEVANCE -> filtered.sortedWith(
                compareBy<RentalItem> { item ->
                    val svc = serviceabilityMap[item.id]
                    when {
                        !item.isStockAvailable -> 3
                        svc?.status == ServiceabilityStatus.DELIVERABLE -> 0
                        svc?.status == ServiceabilityStatus.PICKUP_ONLY -> 1
                        customerPinCode.isBlank() -> 0
                        else -> 2
                    }
                }.thenByDescending { it.reviewCount }
                    .thenByDescending { it.rating }
                    .thenByDescending { it.createdAt }
            )
        }
    }

    /**
     * Builds structured discovery sections strictly backed by real eligible inventory.
     * Sections with zero eligible items remain empty so the UI never displays empty/fabricated shelves.
     */
    fun buildDiscoverySections(
        filteredItems: List<RentalItem>,
        allLoadedItems: List<RentalItem>,
        serviceabilityMap: Map<String, ProductServiceability>,
        customerPinCode: String,
        userLat: Double,
        userLon: Double
    ): BorrowerDiscoverySections {
        val eligible = filteredItems.filter { item ->
            isBookableForLocation(item, serviceabilityMap[item.id], customerPinCode)
        }

        val curated = eligible
            .sortedWith(
                compareByDescending<RentalItem> { it.allDisplayImages().isNotEmpty() }
                    .thenByDescending { it.reviewCount }
                    .thenByDescending { it.rating }
            )
            .take(8)

        val popularNearby = eligible
            .filter { item ->
                val svc = serviceabilityMap[item.id]
                svc?.status == ServiceabilityStatus.DELIVERABLE ||
                    svc?.status == ServiceabilityStatus.PICKUP_ONLY ||
                    customerPinCode.isBlank()
            }
            .sortedWith(
                compareBy<RentalItem> { item ->
                    if ((userLat != 0.0 || userLon != 0.0) && (item.latitude != 0.0 || item.longitude != 0.0)) {
                        GeoAvailabilityEngine.distanceKm(userLat, userLon, item.latitude, item.longitude)
                    } else {
                        Double.MAX_VALUE
                    }
                }.thenByDescending { it.reviewCount }
                    .thenByDescending { it.rating }
            )
            .take(8)

        val recentlyListed = eligible
            .sortedByDescending { it.createdAt }
            .take(8)

        val availableToday = eligible
            .filter { it.usableStock > 0 && it.estimatedDeliveryHours <= 24 }
            .sortedBy { it.dailyRateInr }
            .take(8)

        val nearbyStores = NearbyRentersEngine
            .buildNearbyRenters(
                items = deduplicateById(allLoadedItems).filter { it.isStockAvailable },
                userLat = userLat,
                userLon = userLon,
                maxRadiusKm = null
            )
            .take(6)

        return BorrowerDiscoverySections(
            curatedForYou = curated,
            popularNearby = popularNearby,
            recentlyListed = recentlyListed,
            availableToday = availableToday,
            nearbyStores = nearbyStores,
            exploreAll = filteredItems
        )
    }

    /**
     * Generates live product & category search suggestions for the compact search dropdown.
     */
    fun buildSearchSuggestions(
        query: String,
        items: List<RentalItem>,
        categories: List<String>,
        maxSuggestions: Int = 6
    ): List<BorrowerSearchSuggestion> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()

        val results = mutableListOf<BorrowerSearchSuggestion>()

        categories
            .filter { it.contains(q, ignoreCase = true) }
            .take(2)
            .forEach { cat ->
                val count = items.count { it.category.equals(cat, ignoreCase = true) && it.isStockAvailable }
                results.add(
                    BorrowerSearchSuggestion(
                        id = "cat_$cat",
                        label = cat,
                        subtitle = if (count > 0) "Category • $count available" else "Category",
                        kind = SearchSuggestionKind.CATEGORY
                    )
                )
            }

        deduplicateById(items)
            .filter { item ->
                item.title.contains(q, ignoreCase = true) ||
                    item.brand.contains(q, ignoreCase = true) ||
                    item.model.contains(q, ignoreCase = true) ||
                    item.city.contains(q, ignoreCase = true)
            }
            .take(maxSuggestions - results.size)
            .forEach { item ->
                val unit = formatBillingPeriodShort(item.pricingUnit)
                results.add(
                    BorrowerSearchSuggestion(
                        id = "prod_${item.id}",
                        label = item.title,
                        subtitle = "${item.category} • ₹${item.dailyRateInr}/$unit",
                        kind = SearchSuggestionKind.PRODUCT,
                        item = item
                    )
                )
            }

        return results.take(maxSuggestions)
    }

    fun formatBillingPeriodShort(pricingUnit: String): String {
        return when (pricingUnit.uppercase()) {
            "PER_HOUR", "HOURLY" -> "hr"
            "PER_WEEK", "WEEKLY" -> "wk"
            "PER_MONTH", "MONTHLY" -> "mo"
            else -> "day"
        }
    }

    fun computeRadiusScope(maxRadiusKm: Double?): GeoScope {
        return when {
            maxRadiusKm == null -> GeoScope.NATIONAL
            maxRadiusKm <= 5.0 -> GeoScope.HYPER_LOCAL
            maxRadiusKm <= 40.0 -> GeoScope.CITY_WIDE
            maxRadiusKm <= 500.0 -> GeoScope.STATE_LEVEL
            else -> GeoScope.NATIONAL
        }
    }
}

/**
 * Lightweight per-UID local persistence for Borrower Wishlist item IDs.
 * Survives app restarts for both guests and signed-in accounts without violating
 * Firestore users/{uid} strict security rules.
 */
object BorrowerWishlistStore {
    private const val PREFS_NAME = "rentsphere_borrower_wishlist"

    private fun keyFor(uid: String): String = "wishlist_${uid.ifBlank { "guest" }}"

    fun load(context: Context, uid: String): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(keyFor(uid), emptySet())?.toSet().orEmpty()
    }

    fun toggle(context: Context, uid: String, itemId: String): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = load(context, uid).toMutableSet()
        if (!current.add(itemId)) {
            current.remove(itemId)
        }
        prefs.edit().putStringSet(keyFor(uid), current).apply()
        return current
    }
}
