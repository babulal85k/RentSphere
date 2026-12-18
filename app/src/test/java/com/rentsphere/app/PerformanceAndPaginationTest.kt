package com.rentsphere.app

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import coil3.request.bitmapConfig
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size
import com.rentsphere.app.data.model.GeoScope
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.ui.taker.BorrowerDiscoveryEngine
import com.rentsphere.app.ui.taker.BorrowerFilterState
import com.rentsphere.app.ui.taker.TakerHomeScreen
import com.rentsphere.app.ui.theme.AppThemeMode
import com.rentsphere.app.ui.theme.RentSphereTheme
import com.rentsphere.app.util.RentSphereImageRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class PerformanceAndPaginationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun buildSyntheticCatalog(count: Int): List<RentalItem> {
        val categories = listOf("Cameras", "Drones", "Audio", "Computers", "Tools", "Lighting")
        return (1..count).map { idx ->
            RentalItem(
                id = "perf_item_$idx",
                ownerId = "owner_${idx % 20}",
                ownerName = "Studio ${idx % 20}",
                title = "Pro Rental Gear #$idx",
                category = categories[idx % categories.size],
                dailyRateInr = 250 + (idx % 10) * 150,
                securityDepositInr = 1000,
                city = "Bengaluru",
                state = "Karnataka",
                pinCode = "560001",
                isAvailable = true,
                isApprovedByAdmin = true,
                moderationStatus = "APPROVED",
                inventoryStatus = "ACTIVE",
                totalStock = 3,
                imageUrl = "https://firebasestorage.googleapis.com/v0/b/rentsphere/o/items%2F$idx.webp?alt=media",
                thumbnailUrl = if (idx % 2 == 0) {
                    "https://firebasestorage.googleapis.com/v0/b/rentsphere/o/items%2Fthumb_$idx.webp?alt=media"
                } else {
                    ""
                },
                maxSupportedScope = GeoScope.CITY_WIDE
            )
        }
    }

    @Test
    fun imageRequestTiers_downsampleGridCardsAndPreserveFullResolutionForGallery() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val originalUrl = "https://firebasestorage.googleapis.com/v0/b/rentsphere/o/items%2Fhero.webp?alt=media"
        val thumbUrl = "https://firebasestorage.googleapis.com/v0/b/rentsphere/o/items%2Fthumb_hero.webp?alt=media"

        val itemWithThumb = RentalItem(id = "i1", imageUrl = originalUrl, thumbnailUrl = thumbUrl)
        val legacyItem = RentalItem(id = "i2", imageUrl = originalUrl, thumbnailUrl = "")

        assertEquals(thumbUrl, itemWithThumb.bestGridThumbnailUrl())
        assertEquals(originalUrl, legacyItem.bestGridThumbnailUrl())

        val gridReq = RentSphereImageRequests.gridThumbnail(context, itemWithThumb.bestGridThumbnailUrl())
        assertEquals(Precision.INEXACT, gridReq.precision)
        assertEquals(Bitmap.Config.RGB_565, gridReq.bitmapConfig)

        val detailReq = RentSphereImageRequests.detailHero(context, originalUrl)
        assertEquals(Precision.INEXACT, detailReq.precision)

        val galleryReq = RentSphereImageRequests.fullScreenOriginal(context, originalUrl, retryNonce = 1)
        assertEquals(Bitmap.Config.ARGB_8888, galleryReq.bitmapConfig)
        // Verify original size resolver is preserved (never downsampled for full-screen zoom)
        assertEquals(Size.ORIGINAL, kotlinx.coroutines.runBlocking { galleryReq.sizeResolver.size() })
        assertTrue(galleryReq.memoryCacheKey?.contains("orig_") == true)
    }

    @Test
    fun catalogEngine_handles500ItemsWithDeduplicationAndFastFiltering() {
        val items500 = buildSyntheticCatalog(500)
        // Simulate paginated pages with overlapping duplicate records
        val duplicated = items500 + items500.take(40)
        val deduped = BorrowerDiscoveryEngine.deduplicateById(duplicated)
        assertEquals(500, deduped.size)

        val startNs = System.nanoTime()
        val filtered = BorrowerDiscoveryEngine.applyFiltersAndSort(
            items = deduped,
            debouncedQuery = "Gear",
            filterState = BorrowerFilterState(selectedCategory = "Cameras"),
            serviceabilityMap = emptyMap(),
            customerPinCode = "",
            userLat = 0.0,
            userLon = 0.0
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue("Expected Cameras subset from 500 items", filtered.size in 80..90)
        assertTrue("Filtering 500 items should finish quickly (<250ms), took ${elapsedMs}ms", elapsedMs < 250L)
    }

    @Test
    fun borrowerGrid_renders100ProductsAndSwitchesCategoriesSmoothly() {
        val items100 = buildSyntheticCatalog(100)
        val borrower = UserProfile(
            uid = "perf_borrower_1",
            fullName = "Aarav Test",
            email = "aarav@rentsphere.in",
            role = UserRole.TAKER,
            activeRole = "TAKER",
            borrowerEnabled = true,
            city = "Bengaluru",
            state = "Karnataka",
            pinCode = "560001"
        )

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                TakerHomeScreen(
                    user = borrower,
                    allItems = items100,
                    userBookings = emptyList(),
                    notifications = emptyList(),
                    reviewsForItem = { emptyList() },
                    onBookItem = { _, _, _, _, _ -> },
                    onSubmitReview = { _, _, _ -> },
                    onSubmitTicket = { _, _, _ -> },
                    onLogout = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cameras").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Drones").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }
}
