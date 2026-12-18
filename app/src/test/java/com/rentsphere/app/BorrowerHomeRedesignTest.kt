package com.rentsphere.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rentsphere.app.data.model.ProductServiceability
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.ServiceabilityStatus
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.data.repository.RentalRepository
import com.rentsphere.app.ui.taker.BorrowerCategoryTaxonomy
import com.rentsphere.app.ui.taker.BorrowerDiscoveryEngine
import com.rentsphere.app.ui.taker.BorrowerFilterState
import com.rentsphere.app.ui.taker.BorrowerFulfilmentFilter
import com.rentsphere.app.ui.taker.BorrowerSortOption
import com.rentsphere.app.ui.taker.SearchSuggestionKind
import com.rentsphere.app.ui.taker.TakerHomeScreen
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class BorrowerHomeRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleBorrower() = UserProfile(
        uid = "borrower_premium_1",
        fullName = "Ananya Rao",
        email = "ananya@example.com",
        role = UserRole.TAKER,
        activeRole = "TAKER",
        borrowerEnabled = true,
        renterEnabled = true,
        pinCode = "560001",
        city = "Bengaluru",
        state = "Karnataka",
        latitude = 12.9716,
        longitude = 77.5946
    )

    private fun sampleCatalog(): List<RentalItem> = listOf(
        RentalItem(
            id = "item_cam_1",
            ownerId = "owner_1",
            ownerName = "Lumiere Cinema Gear",
            title = "Sony FX3 Full-Frame Cinema Camera",
            category = "Cameras",
            brand = "Sony",
            dailyRateInr = 2400,
            securityDepositInr = 5000,
            city = "Bengaluru",
            state = "Karnataka",
            pinCode = "560001",
            latitude = 12.9721,
            longitude = 77.5933,
            isAvailable = true,
            isApprovedByAdmin = true,
            moderationStatus = "APPROVED",
            totalStock = 3,
            availableStock = 3,
            rating = 4.9,
            reviewCount = 14,
            estimatedDeliveryHours = 6,
            allowVendorDelivery = true,
            allowCustomerPickup = true,
            createdAt = 1_700_000_300_000L
        ),
        RentalItem(
            id = "item_drone_2",
            ownerId = "owner_2",
            ownerName = "AeroCraft Rentals",
            title = "DJI Mavic 3 Pro Fly More",
            category = "Drones",
            brand = "DJI",
            dailyRateInr = 1800,
            securityDepositInr = 4000,
            city = "Bengaluru",
            state = "Karnataka",
            pinCode = "560001",
            latitude = 12.9800,
            longitude = 77.6000,
            isAvailable = true,
            isApprovedByAdmin = true,
            moderationStatus = "APPROVED",
            totalStock = 2,
            availableStock = 2,
            rating = 4.7,
            reviewCount = 9,
            estimatedDeliveryHours = 12,
            allowVendorDelivery = false,
            allowCourierDelivery = false,
            allowCustomerPickup = true,
            createdAt = 1_700_000_200_000L
        ),
        RentalItem(
            id = "item_audio_3",
            ownerId = "owner_1",
            ownerName = "Lumiere Cinema Gear",
            title = "Sennheiser MKH 416 Boom Mic",
            category = "Audio",
            brand = "Sennheiser",
            dailyRateInr = 650,
            securityDepositInr = 1500,
            city = "Bengaluru",
            state = "Karnataka",
            pinCode = "560001",
            latitude = 12.9721,
            longitude = 77.5933,
            isAvailable = true,
            isApprovedByAdmin = true,
            moderationStatus = "APPROVED",
            totalStock = 4,
            availableStock = 4,
            rating = 4.5,
            reviewCount = 6,
            estimatedDeliveryHours = 48,
            allowVendorDelivery = true,
            allowCustomerPickup = true,
            createdAt = 1_700_000_100_000L
        )
    )

    @Test
    fun discoveryEngineDeduplicatesFiltersSortsAndSuggestsAccurately() {
        val catalog = sampleCatalog()
        val duplicated = catalog + catalog.first()
        val deduped = BorrowerDiscoveryEngine.deduplicateById(duplicated)
        assertEquals(3, deduped.size)

        val categories = BorrowerCategoryTaxonomy.buildCategories(
            catalog + catalog.first().copy(id = "item_custom", category = "Lighting")
        )
        assertTrue(categories.contains("Cameras"))
        assertTrue(categories.contains("Drones"))
        assertTrue(categories.contains("Lighting"))

        val svcMap = catalog.associate { item ->
            item.id to ProductServiceability(
                status = if (item.allowVendorDelivery) ServiceabilityStatus.DELIVERABLE else ServiceabilityStatus.PICKUP_ONLY
            )
        }

        // Price ceiling + Delivery only filter
        val deliveryUnder2500 = BorrowerDiscoveryEngine.applyFiltersAndSort(
            items = deduped,
            debouncedQuery = "",
            filterState = BorrowerFilterState(
                maxDailyPriceInr = 2500,
                fulfilment = BorrowerFulfilmentFilter.DELIVERY,
                sortOption = BorrowerSortOption.PRICE_LOW_HIGH
            ),
            serviceabilityMap = svcMap,
            customerPinCode = "560001",
            userLat = 12.9716,
            userLon = 77.5946
        )
        assertEquals(listOf("item_audio_3", "item_cam_1"), deliveryUnder2500.map { it.id })

        // Unserviceable item is never marked bookable
        val unserviceable = ProductServiceability(status = ServiceabilityStatus.UNAVAILABLE)
        assertFalse(BorrowerDiscoveryEngine.isBookableForLocation(catalog.first(), unserviceable, "560001"))

        // Search suggestions return both matching categories and products
        val suggestions = BorrowerDiscoveryEngine.buildSearchSuggestions("Cam", deduped, categories)
        assertTrue(suggestions.any { it.kind == SearchSuggestionKind.CATEGORY && it.label == "Cameras" })
        assertTrue(suggestions.any { it.kind == SearchSuggestionKind.PRODUCT && it.item?.id == "item_cam_1" })

        // Discovery sections only include real eligible items
        val sections = BorrowerDiscoveryEngine.buildDiscoverySections(
            filteredItems = deduped,
            allLoadedItems = deduped,
            serviceabilityMap = svcMap,
            customerPinCode = "560001",
            userLat = 12.9716,
            userLon = 77.5946
        )
        assertEquals(3, sections.curatedForYou.size)
        assertEquals(2, sections.availableToday.size) // Audio has 48h delivery -> excluded from availableToday
        assertEquals(2, sections.nearbyStores.size)
    }

    @Test
    fun homeScreenRendersMinimalHeaderEditorialBannerBottomNavAndProfileRoleSwitcher() {
        val borrower = sampleBorrower()
        val catalog = sampleCatalog()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                TakerHomeScreen(
                    user = borrower,
                    allItems = catalog,
                    onBookItem = { _, _, _, _, _ -> },
                    onSwitchRole = {},
                    onLogout = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Compact header wordmark & editorial banner displayed
        composeRule.onNodeWithText("RentSphere").assertIsDisplayed()
        composeRule.onNodeWithText("Own less. Experience more.").assertIsDisplayed()
        composeRule.onNodeWithText("560001 • Bengaluru, Karnataka").assertIsDisplayed()

        // Fixed 4-item bottom navigation
        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Stores").assertIsDisplayed()
        composeRule.onNodeWithText("Bookings").assertIsDisplayed()
        composeRule.onNodeWithText("Profile").assertIsDisplayed()

        // Large role switcher is NOT shown on Home; dismiss banner works cleanly
        composeRule.onAllNodesWithText("Switch Workspace").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Dismiss editorial banner").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Own less. Experience more.").assertCountEquals(0)

        // Open Material 3 ModalBottomSheet Filters
        composeRule.onNodeWithContentDescription("Open rental filters").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Filter & Sort").assertIsDisplayed()
        composeRule.onNodeWithText("Delivery radius").assertIsDisplayed()
        composeRule.onNodeWithText("Show Results").performClick()
        composeRule.waitForIdle()

        // Navigate to Profile tab and verify moved Role Switcher & account links
        composeRule.onNodeWithText("Profile").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ananya Rao").assertIsDisplayed()
        composeRule.onNodeWithText("Profile, KYC & Account Settings").assertIsDisplayed()
    }

    @Test
    fun homeScreenHandlesEmptyInventoryAndNetworkErrorRetryCleanly() {
        val borrower = sampleBorrower()
        var attempts = 0

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                TakerHomeScreen(
                    user = borrower,
                    allItems = emptyList(),
                    onBookItem = { _, _, _, _, _ -> },
                    onLoadItemsPage = { _, _ ->
                        attempts++
                        if (attempts == 1) {
                            Result.failure(RuntimeException("Network offline"))
                        } else {
                            Result.success(
                                RentalRepository.PaginatedItemsPage(
                                    items = emptyList(),
                                    lastDocument = null,
                                    hasMore = false
                                )
                            )
                        }
                    },
                    onLogout = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Network offline").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.waitForIdle()

        assertEquals(2, attempts)
        composeRule.onNodeWithText("No approved rentals yet").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi")
    fun compactPhoneViewportRendersHeaderSearchLocationAndCardsWithoutCrash() {
        val borrower = sampleBorrower()
        val catalog = sampleCatalog()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                TakerHomeScreen(
                    user = borrower,
                    allItems = catalog,
                    onBookItem = { _, _, _, _, _ -> },
                    onLogout = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("RentSphere").assertIsDisplayed()
        composeRule.onNodeWithText("Own less. Experience more.").assertIsDisplayed()
        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Profile").assertIsDisplayed()
    }
}
