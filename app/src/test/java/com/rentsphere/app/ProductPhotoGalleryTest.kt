package com.rentsphere.app

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import com.rentsphere.app.data.model.GeoScope
import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.ui.taker.GalleryZoomMath
import com.rentsphere.app.ui.taker.ItemDetailScreen
import com.rentsphere.app.ui.taker.ProductPhotoGalleryContent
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
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class ProductPhotoGalleryTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val threeImages = listOf(
        "https://example.com/rentsphere/camera_front.jpg",
        "https://example.com/rentsphere/camera_ports.jpg",
        "https://example.com/rentsphere/camera_screen.jpg"
    )

    private fun buildTestImageLoader(
        failUntilAttempt: Int = 0,
        attemptCounter: AtomicInteger = AtomicInteger(0)
    ): ImageLoader {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return ImageLoader.Builder(context)
            .components {
                add(Fetcher.Factory<Any> { _, _, _ ->
                    Fetcher {
                        val attempt = attemptCounter.incrementAndGet()
                        if (attempt <= failUntilAttempt) {
                            throw IOException("Simulated network failure #$attempt")
                        }
                        ImageFetchResult(
                            image = ColorDrawable(Color.DKGRAY).asImage(),
                            isSampled = false,
                            dataSource = DataSource.MEMORY
                        )
                    }
                })
            }
            .build()
    }

    private fun sampleItem(images: List<String> = threeImages) = RentalItem(
        id = "item_gallery_test_1",
        ownerId = "owner_1",
        ownerName = "Precision Rentals",
        title = "MacBook Pro 16 M3 Max",
        category = "Computers",
        brand = "Apple",
        description = "Clean studio workstation for video editing.",
        dailyRateInr = 2200,
        securityDepositInr = 6000,
        imageUrl = images.firstOrNull().orEmpty(),
        imageUrls = images.drop(1),
        city = "Bengaluru",
        state = "Karnataka",
        pinCode = "560001",
        isAvailable = true,
        isApprovedByAdmin = true,
        moderationStatus = "APPROVED",
        totalStock = 2,
        availableStock = 2,
        allowVendorDelivery = true,
        allowCustomerPickup = true
    )

    private fun sampleBorrower() = UserProfile(
        uid = "borrower_gallery_1",
        fullName = "Aarav Mehta",
        email = "aarav@example.com",
        role = UserRole.TAKER,
        activeRole = "TAKER",
        borrowerEnabled = true,
        pinCode = "560001",
        city = "Bengaluru",
        state = "Karnataka"
    )

    // =========================================================================
    // 1. PURE ZOOM, PAN & BOUNDARY MATH UNIT TESTS
    // =========================================================================
    @Test
    fun galleryZoomMath_clampsScaleAndOffsetsAndDoubleTapCorrectly() {
        assertEquals(1f, GalleryZoomMath.clampScale(0.2f), 0.001f)
        assertEquals(4f, GalleryZoomMath.clampScale(9f), 0.001f)
        assertEquals(5f, GalleryZoomMath.clampScale(9f, GalleryZoomMath.INSPECTION_MAX_SCALE), 0.001f)
        assertEquals(1f, GalleryZoomMath.clampScale(Float.NaN), 0.001f)

        val size = IntSize(1000, 800)
        assertEquals(Offset.Zero, GalleryZoomMath.clampOffset(Offset(200f, 200f), size, 1f))
        val clamped = GalleryZoomMath.clampOffset(Offset(9999f, -9999f), size, 2f)
        assertEquals(500f, clamped.x, 0.01f)
        assertEquals(-400f, clamped.y, 0.01f)

        // Double tap from 1x zooms in; double tap while zoomed resets to 1x & Zero
        val (zoomedScale, zoomedOffset) = GalleryZoomMath.doubleTapTarget(
            currentScale = 1f,
            tapOffset = Offset(250f, 200f),
            containerSize = size
        )
        assertEquals(GalleryZoomMath.STANDARD_DOUBLE_TAP_SCALE, zoomedScale, 0.001f)
        assertTrue(zoomedOffset.x > 0f && zoomedOffset.y > 0f)

        val (resetScale, resetOffset) = GalleryZoomMath.doubleTapTarget(
            currentScale = zoomedScale,
            tapOffset = Offset(250f, 200f),
            containerSize = size
        )
        assertEquals(1f, resetScale, 0.001f)
        assertEquals(Offset.Zero, resetOffset)

        // First / middle / last navigation guards
        assertFalse(GalleryZoomMath.canGoPrevious(0))
        assertTrue(GalleryZoomMath.canGoPrevious(1))
        assertTrue(GalleryZoomMath.canGoNext(0, 3))
        assertTrue(GalleryZoomMath.canGoNext(1, 3))
        assertFalse(GalleryZoomMath.canGoNext(2, 3))
        assertFalse(GalleryZoomMath.canGoNext(0, 1))
    }

    // =========================================================================
    // 2. THREE-IMAGE NAVIGATION: FIRST, MIDDLE, LAST + PREV/NEXT + THUMBNAILS
    // =========================================================================
    @Test
    fun threeImageGallery_prevNextAndThumbnailsRespectFirstMiddleLastBounds() {
        var latestPage = -1
        var dismissed = false
        val loader = buildTestImageLoader()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                ProductPhotoGalleryContent(
                    images = threeImages,
                    initialIndex = 0,
                    productTitle = "MacBook Pro 16 M3 Max",
                    onPageChanged = { latestPage = it },
                    onDismiss = { dismissed = true },
                    imageLoader = loader
                )
            }
        }

        // First image (1 / 3): Previous disabled, Next enabled
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("1 / 3")
        composeRule.onNodeWithTag("gallery_prev_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("gallery_next_btn").assertIsEnabled()
        composeRule.onNodeWithTag("gallery_thumb_0").assertIsSelected()
        assertEquals(0, latestPage)

        // Move to middle image (2 / 3): Both enabled
        composeRule.onNodeWithTag("gallery_next_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("2 / 3")
        composeRule.onNodeWithTag("gallery_prev_btn").assertIsEnabled()
        composeRule.onNodeWithTag("gallery_next_btn").assertIsEnabled()
        composeRule.onNodeWithTag("gallery_thumb_1").assertIsSelected()
        assertEquals(1, latestPage)

        // Move to last image (3 / 3): Previous enabled, Next disabled
        composeRule.onNodeWithTag("gallery_next_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("3 / 3")
        composeRule.onNodeWithTag("gallery_prev_btn").assertIsEnabled()
        composeRule.onNodeWithTag("gallery_next_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("gallery_thumb_2").assertIsSelected()
        assertEquals(2, latestPage)

        // Tap first thumbnail -> jumps back to 1 / 3
        composeRule.onNodeWithTag("gallery_thumb_0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("1 / 3")
        composeRule.onNodeWithTag("gallery_prev_btn").assertIsNotEnabled()

        // Close button invokes dismiss
        composeRule.onNodeWithTag("gallery_close_btn").performClick()
        assertTrue(dismissed)
    }

    // =========================================================================
    // 3. SWIPE, DOUBLE-TAP ZOOM, DRAG WHILE ZOOMED & ZOOM RESET ON PAGE CHANGE
    // =========================================================================
    @Test
    fun galleryGestures_swipeZoomLockPanAndResetOnPageChange() {
        val loader = buildTestImageLoader()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                ProductPhotoGalleryContent(
                    images = threeImages,
                    initialIndex = 0,
                    productTitle = "MacBook Pro 16 M3 Max",
                    imageLoader = loader
                )
            }
        }

        // Swipe left advances 1 / 3 -> 2 / 3
        composeRule.onNodeWithTag("gallery_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("2 / 3")

        // Double-tap zooms image
        composeRule.onNodeWithTag("gallery_page_1").performTouchInput { doubleClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_quick_reset_chip").assertIsDisplayed()

        // Dragging/swiping while zoomed must NOT accidentally switch page!
        composeRule.onNodeWithTag("gallery_page_1").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("2 / 3")

        // Navigating via Next button resets zoom back to 1.0x on the new photo
        composeRule.onNodeWithTag("gallery_next_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("3 / 3")
        assertTrue(
            composeRule.onAllNodesWithTag("gallery_quick_reset_chip").fetchSemanticsNodes().isEmpty()
        )

        // Unzoomed swipe right navigates back 3 / 3 -> 2 / 3
        composeRule.onNodeWithTag("gallery_pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("2 / 3")
    }

    // =========================================================================
    // 4. PINCH-TO-ZOOM & SINGLE-TAP CONTROL VISIBILITY TOGGLE
    // =========================================================================
    @Test
    fun galleryGestures_pinchToZoomAndControlVisibilityToggle() {
        val loader = buildTestImageLoader()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                ProductPhotoGalleryContent(
                    images = threeImages,
                    initialIndex = 0,
                    productTitle = "Sony FX3 Cinema Camera",
                    imageLoader = loader
                )
            }
        }

        // Two-finger pinch zoom increases scale > 1x and shows reset chip
        composeRule.onNodeWithTag("gallery_page_0").performTouchInput {
            pinch(
                start0 = Offset(centerX - 40f, centerY),
                end0 = Offset(centerX - 180f, centerY),
                start1 = Offset(centerX + 40f, centerY),
                end1 = Offset(centerX + 180f, centerY)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_quick_reset_chip").assertIsDisplayed()

        // Hide controls via fullscreen toggle button
        composeRule.onNodeWithTag("gallery_hide_controls_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_show_controls_btn").assertIsDisplayed()

        // Restore controls
        composeRule.onNodeWithTag("gallery_show_controls_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_close_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_counter").assertIsDisplayed()
    }

    // =========================================================================
    // 5. IMAGE LOADING FAILURE & RETRY RECOVERY
    // =========================================================================
    @Test
    fun galleryImageFailure_displaysErrorStateAndRetriesSuccessfully() {
        val attempts = AtomicInteger(0)
        val flakyLoader = buildTestImageLoader(failUntilAttempt = 1, attemptCounter = attempts)

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                ProductPhotoGalleryContent(
                    images = listOf("https://example.com/rentsphere/flaky_photo.jpg"),
                    initialIndex = 0,
                    productTitle = "Flaky Photo Test",
                    imageLoader = flakyLoader
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("gallery_image_error").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Couldn't load this photo").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_image_retry_btn").assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("gallery_image_error").fetchSemanticsNodes().isEmpty()
        }
        assertTrue("Expected retry to execute second fetch attempt", attempts.get() >= 2)
    }

    // =========================================================================
    // 6. SINGLE-IMAGE LISTING & INSPECTION MODE PRESETS
    // =========================================================================
    @Test
    fun singleImageAndInspectionMode_rendersCleanlyWithoutFakeConditionClaims() {
        val loader = buildTestImageLoader()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                ProductPhotoGalleryContent(
                    images = listOf(threeImages.first()),
                    initialIndex = 0,
                    productTitle = "Canon RF 24-70mm f/2.8L",
                    imageLoader = loader
                )
            }
        }

        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("1 / 1")
        // Multi-image strip and prev/next omitted for single-image listing
        assertTrue(composeRule.onAllNodesWithTag("gallery_thumbnail_strip").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("gallery_prev_btn").fetchSemanticsNodes().isEmpty())

        // Enable Product Inspection Mode
        composeRule.onNodeWithTag("gallery_inspection_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_inspection_hud").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_zoom_readout").assertTextEquals("2.0x")

        // Switch zoom preset to 4x and then Reset to 1.0x
        composeRule.onNodeWithTag("gallery_zoom_preset_4x").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_zoom_readout").assertTextEquals("4.0x")

        composeRule.onNodeWithTag("gallery_zoom_reset_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_zoom_readout").assertTextEquals("1.0x")
    }

    // =========================================================================
    // 7. RESPONSIVE LANDSCAPE & TABLET VIEWPORT TESTS
    // =========================================================================
    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xhdpi")
    fun landscapePhoneViewport_keepsControlsAccessibleWithoutOverlap() {
        val loader = buildTestImageLoader()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                Box(Modifier.size(width = 800.dp, height = 360.dp)) {
                    ProductPhotoGalleryContent(
                        images = threeImages,
                        initialIndex = 1,
                        productTitle = "MacBook Pro 16 M3 Max",
                        imageLoader = loader
                    )
                }
            }
        }

        composeRule.onNodeWithTag("gallery_close_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("2 / 3").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_prev_btn").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("gallery_next_btn").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("gallery_thumbnail_strip").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h768dp-xhdpi")
    fun tabletViewport_rendersCompactControlsAndThumbnailsCleanly() {
        val loader = buildTestImageLoader()

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                Box(Modifier.size(width = 1024.dp, height = 768.dp)) {
                    ProductPhotoGalleryContent(
                        images = threeImages,
                        initialIndex = 2,
                        productTitle = "MacBook Pro 16 M3 Max",
                        imageLoader = loader
                    )
                }
            }
        }

        composeRule.onNodeWithTag("gallery_close_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("3 / 3").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_prev_btn").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("gallery_next_btn").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithTag("gallery_thumbnail_strip").assertIsDisplayed()
    }

    // =========================================================================
    // 8. ITEM DETAIL SCREEN INTEGRATION: PRESERVES BOOKING & CART WORKFLOWS
    // =========================================================================
    @Test
    fun itemDetailScreen_opensInteractiveGalleryAndPreservesBookingAndCartActions() {
        var addToCartCalled = false

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                ItemDetailScreen(
                    item = sampleItem(),
                    user = sampleBorrower(),
                    initialScope = GeoScope.CITY_WIDE,
                    reviews = emptyList(),
                    onDismiss = {},
                    onAddToCartResult = { _, _, _, _, _, _, _, _, _, _, _, _ ->
                        addToCartCalled = true
                        Result.success(Unit)
                    },
                    onReportListing = {}
                )
            }
        }

        // Verify Report Listing button, Inspect pill, Add to Cart and Book Now remain accessible
        composeRule.onNodeWithContentDescription("Report Listing").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_inspect_photos_btn").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add to Cart").assertIsDisplayed()
        composeRule.onAllNodesWithText("Book Now").onLast().assertIsDisplayed()

        // Tap Inspect pill -> opens fullscreen gallery directly in Inspection Mode
        composeRule.onNodeWithTag("detail_inspect_photos_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_inspection_hud").assertIsDisplayed()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("1 / 3")

        // Navigate to photo 2 and close gallery -> returns to ItemDetailScreen intact
        composeRule.onNodeWithTag("gallery_next_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gallery_counter").assertTextEquals("2 / 3")
        composeRule.onNodeWithTag("gallery_close_btn").performClick()
        composeRule.waitForIdle()

        // Verify synced counter on detail screen & Add to Cart + Book Now remain intact
        composeRule.onNodeWithText("2 / 3").assertIsDisplayed()
        composeRule.onAllNodesWithText("Book Now").onLast().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add to Cart").performClick()
        composeRule.waitForIdle()
        assertTrue("Add to Cart callback should remain wired and functional", addToCartCalled)
    }
}
