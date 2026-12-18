package com.rentsphere.app.ui.taker

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size
import com.rentsphere.app.ui.theme.ChampagneGold
import com.rentsphere.app.ui.theme.MidnightNavy
import com.rentsphere.app.ui.theme.PureWhite
import com.rentsphere.app.ui.theme.WarmIvory
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure zoom/pan math and navigation guard helpers for [ProductPhotoGalleryViewer].
 * Exposed as a standalone object for deterministic unit testing.
 */
object GalleryZoomMath {
    const val MIN_SCALE: Float = 1f
    const val STANDARD_MAX_SCALE: Float = 4f
    const val INSPECTION_MAX_SCALE: Float = 5f
    const val STANDARD_DOUBLE_TAP_SCALE: Float = 2.5f
    const val INSPECTION_DOUBLE_TAP_SCALE: Float = 3f
    const val ZOOMED_THRESHOLD: Float = 1.02f

    fun clampScale(scale: Float, maxScale: Float = STANDARD_MAX_SCALE): Float {
        if (!scale.isFinite()) return MIN_SCALE
        return scale.coerceIn(MIN_SCALE, maxScale.coerceAtLeast(MIN_SCALE))
    }

    fun isZoomed(scale: Float): Boolean = scale > ZOOMED_THRESHOLD

    fun clampOffset(offset: Offset, containerSize: IntSize, scale: Float): Offset {
        if (scale <= MIN_SCALE || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (scale - 1f)) / 2f
        val maxY = (containerSize.height * (scale - 1f)) / 2f
        return Offset(
            x = offset.x.coerceIn(-maxX, maxX),
            y = offset.y.coerceIn(-maxY, maxY)
        )
    }

    /**
     * Computes target (scale, offset) for a double-tap gesture.
     * Zooms in centered toward the tapped point; returns to 1x fit-to-screen if already zoomed.
     */
    fun doubleTapTarget(
        currentScale: Float,
        tapOffset: Offset,
        containerSize: IntSize,
        targetZoomScale: Float = STANDARD_DOUBLE_TAP_SCALE,
        maxScale: Float = STANDARD_MAX_SCALE
    ): Pair<Float, Offset> {
        if (isZoomed(currentScale)) {
            return MIN_SCALE to Offset.Zero
        }
        val nextScale = clampScale(targetZoomScale, maxScale)
        if (containerSize.width <= 0 || containerSize.height <= 0) {
            return nextScale to Offset.Zero
        }
        val centerX = containerSize.width / 2f
        val centerY = containerSize.height / 2f
        val rawOffset = Offset(
            x = (centerX - tapOffset.x) * (nextScale - 1f),
            y = (centerY - tapOffset.y) * (nextScale - 1f)
        )
        return nextScale to clampOffset(rawOffset, containerSize, nextScale)
    }

    fun canGoPrevious(currentIndex: Int): Boolean = currentIndex > 0

    fun canGoNext(currentIndex: Int, totalCount: Int): Boolean =
        totalCount > 0 && currentIndex < totalCount - 1

    fun formatZoomLabel(scale: Float): String {
        val roundedTenths = (scale.coerceAtLeast(MIN_SCALE) * 10f).roundToInt()
        val whole = roundedTenths / 10
        val frac = roundedTenths % 10
        return "${whole}.${frac}x"
    }
}

@Immutable
data class GalleryPhotoState(
    val scale: Float = GalleryZoomMath.MIN_SCALE,
    val offset: Offset = Offset.Zero
)

/**
 * Fullscreen edge-to-edge modal hosting [ProductPhotoGalleryContent].
 * Preserves parent [ItemDetailScreen] state completely because the dialog overlays without
 * tearing down or navigating away from booking configuration.
 */
@Composable
fun ProductPhotoGalleryDialog(
    images: List<String>,
    initialIndex: Int,
    productTitle: String,
    recentConditionImageUrl: String = "",
    initialInspectionMode: Boolean = false,
    onPageChanged: (Int) -> Unit,
    onDismiss: () -> Unit,
    imageLoader: ImageLoader? = null
) {
    if (images.isEmpty()) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        ProductPhotoGalleryContent(
            images = images,
            initialIndex = initialIndex,
            productTitle = productTitle,
            recentConditionImageUrl = recentConditionImageUrl,
            initialInspectionMode = initialInspectionMode,
            onPageChanged = onPageChanged,
            onDismiss = onDismiss,
            imageLoader = imageLoader
        )
    }
}

/**
 * Interactive full-bleed RentSphere product photo viewer with:
 * - HorizontalPager swipe navigation (locked while zoomed to prevent accidental page changes)
 * - Two-finger pinch-to-zoom + clamped drag/pan when zoomed
 * - Double-tap zoom toggle + single-tap viewer controls visibility toggle
 * - Automatic zoom reset on page change
 * - Compact Midnight Navy / Warm Ivory / Champagne Gold controls with Previous/Next & thumbnail strip
 * - Optional Rental Product Inspection Mode (precision zoom presets 1x/2x/4x up to 5x)
 * - Memory-efficient Coil 3 loading, loading indicator, error state & per-image retry
 */
@Composable
fun ProductPhotoGalleryContent(
    images: List<String>,
    initialIndex: Int,
    productTitle: String,
    recentConditionImageUrl: String = "",
    initialInspectionMode: Boolean = false,
    onPageChanged: (Int) -> Unit = {},
    onDismiss: () -> Unit = {},
    imageLoader: ImageLoader? = null,
    modifier: Modifier = Modifier
) {
    if (images.isEmpty()) return

    val context = LocalContext.current
    val resolvedImageLoader = imageLoader ?: remember(context) { SingletonImageLoader.get(context) }
    val safeInitialIndex = initialIndex.coerceIn(0, images.lastIndex)

    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { images.size }
    )
    val thumbnailListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var showControls by rememberSaveable { mutableStateOf(true) }
    var inspectionMode by rememberSaveable { mutableStateOf(initialInspectionMode) }
    var currentScale by remember { mutableFloatStateOf(GalleryZoomMath.MIN_SCALE) }
    var currentOffset by remember { mutableStateOf(Offset.Zero) }
    var activeContainerSize by remember { mutableStateOf(IntSize.Zero) }

    val maxScale = if (inspectionMode) {
        GalleryZoomMath.INSPECTION_MAX_SCALE
    } else {
        GalleryZoomMath.STANDARD_MAX_SCALE
    }
    val doubleTapZoomScale = if (inspectionMode) {
        GalleryZoomMath.INSPECTION_DOUBLE_TAP_SCALE
    } else {
        GalleryZoomMath.STANDARD_DOUBLE_TAP_SCALE
    }
    val isCurrentZoomed = GalleryZoomMath.isZoomed(currentScale)

    // Sync active page back to ItemDetailScreen, reset zoom, and scroll active thumbnail into view
    LaunchedEffect(pagerState.currentPage) {
        currentScale = GalleryZoomMath.MIN_SCALE
        currentOffset = Offset.Zero
        onPageChanged(pagerState.currentPage)
        if (images.size > 1) {
            thumbnailListState.animateScrollToItem(
                index = (pagerState.currentPage - 1).coerceAtLeast(0)
            )
        }
    }

    // Smooth entry zoom when opening directly in Inspection Mode
    LaunchedEffect(initialInspectionMode) {
        if (initialInspectionMode && !GalleryZoomMath.isZoomed(currentScale)) {
            currentScale = 2f
            currentOffset = Offset.Zero
        }
    }

    val currentIndex = pagerState.currentPage.coerceIn(0, images.lastIndex)
    val currentImageUrl = images[currentIndex]
    val isRecentConditionPhoto = recentConditionImageUrl.isNotBlank() &&
        currentImageUrl == recentConditionImageUrl

    val configuration = LocalConfiguration.current
    val isCompactHeight = configuration.screenHeightDp < 500
    val isTabletWidth = configuration.screenWidthDp >= 600
    val thumbnailSize = when {
        isCompactHeight -> 44.dp
        isTabletWidth -> 64.dp
        else -> 54.dp
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MidnightNavy)
            .testTag("gallery_root")
            .semantics {
                stateDescription = "Zoom ${GalleryZoomMath.formatZoomLabel(currentScale)}"
            }
    ) {

        // ============================================================
        // 1. FULL-BLEED SWIPEABLE & ZOOMABLE PHOTO PAGER
        // ============================================================
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1, // Memory-efficient: only current + immediate neighbors
            userScrollEnabled = !isCurrentZoomed, // Prevent accidental page change while panning zoomed photo
            key = { index -> "${index}_${images[index]}" },
            modifier = Modifier
                .fillMaxSize()
                .testTag("gallery_pager")
        ) { pageIndex ->
            val isActivePage = pageIndex == pagerState.currentPage
            val pageScale = if (isActivePage) currentScale else GalleryZoomMath.MIN_SCALE
            val pageOffset = if (isActivePage) currentOffset else Offset.Zero

            ZoomableGalleryPage(
                imageUrl = images[pageIndex],
                contentDescription = "$productTitle, photo ${pageIndex + 1} of ${images.size}",
                scale = pageScale,
                offset = pageOffset,
                maxScale = maxScale,
                doubleTapScale = doubleTapZoomScale,
                imageLoader = resolvedImageLoader,
                onContainerSizeChanged = { size ->
                    if (isActivePage) activeContainerSize = size
                },
                onTransformChanged = { newScale, newOffset ->
                    if (isActivePage) {
                        currentScale = newScale
                        currentOffset = newOffset
                    }
                },
                onSingleTap = {
                    showControls = !showControls
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("gallery_page_$pageIndex")
            )
        }

        // Subtle floating restore button when controls are hidden so TalkBack / non-gesture users
        // can always exit immersive mode or close the viewer effortlessly.
        AnimatedVisibility(
            visible = !showControls,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MidnightNavy.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.22f))
                ) {
                    IconButton(
                        onClick = { showControls = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gallery_show_controls_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FullscreenExit,
                            contentDescription = "Show gallery controls",
                            tint = PureWhite
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = MidnightNavy.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.22f))
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gallery_immersive_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close photo gallery",
                            tint = PureWhite
                        )
                    }
                }
            }
        }

        // ============================================================
        // 2. COMPACT TOP OVERLAY BAR
        // ============================================================
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(180)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MidnightNavy.copy(alpha = 0.92f),
                                MidnightNavy.copy(alpha = 0.55f),
                                Color.Transparent
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(horizontal = 12.dp, vertical = if (isCompactHeight) 6.dp else 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Close button (48dp touch target)
                    Surface(
                        shape = CircleShape,
                        color = PureWhite.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.2f))
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("gallery_close_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close photo gallery",
                                tint = PureWhite
                            )
                        }
                    }

                    // Counter + compact title / factual condition badge
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MidnightNavy.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = "${currentIndex + 1} / ${images.size}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = WarmIvory,
                                maxLines = 1,
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .testTag("gallery_counter")
                                    .semantics {
                                        contentDescription = "Photo ${currentIndex + 1} of ${images.size}"
                                    }
                            )
                        }
                        if (!isCompactHeight && productTitle.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = if (isRecentConditionPhoto) {
                                    "Recent condition photo • $productTitle"
                                } else {
                                    productTitle
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = WarmIvory.copy(alpha = 0.84f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // Right actions: Inspection Mode toggle + Immersive fullscreen toggle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = {
                                val nextInspect = !inspectionMode
                                inspectionMode = nextInspect
                                if (nextInspect && !GalleryZoomMath.isZoomed(currentScale)) {
                                    currentScale = 2f
                                    currentOffset = Offset.Zero
                                } else if (!nextInspect && currentScale > GalleryZoomMath.STANDARD_MAX_SCALE) {
                                    currentScale = GalleryZoomMath.STANDARD_MAX_SCALE
                                    currentOffset = GalleryZoomMath.clampOffset(
                                        currentOffset,
                                        activeContainerSize,
                                        currentScale
                                    )
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = if (inspectionMode) ChampagneGold else PureWhite.copy(alpha = 0.12f),
                            border = BorderStroke(
                                1.dp,
                                if (inspectionMode) ChampagneGold else PureWhite.copy(alpha = 0.22f)
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("gallery_inspection_toggle")
                                .semantics {
                                    contentDescription = if (inspectionMode) {
                                        "Exit product inspection mode"
                                    } else {
                                        "Enable product inspection mode"
                                    }
                                    selected = inspectionMode
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ZoomIn,
                                    contentDescription = null,
                                    tint = if (inspectionMode) MidnightNavy else PureWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (inspectionMode) "Inspecting" else "Inspect",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (inspectionMode) MidnightNavy else PureWhite,
                                    maxLines = 1
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = PureWhite.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.2f))
                        ) {
                            IconButton(
                                onClick = { showControls = false },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("gallery_hide_controls_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = "Hide gallery controls",
                                    tint = PureWhite
                                )
                            }
                        }
                    }
                }
            }
        }

        // ============================================================
        // 3. COMPACT BOTTOM OVERLAY (INSPECTION HUD + PREV/NEXT + THUMBNAILS)
        // ============================================================
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MidnightNavy.copy(alpha = 0.72f),
                                MidnightNavy.copy(alpha = 0.95f)
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(
                        horizontal = 12.dp,
                        vertical = if (isCompactHeight) 6.dp else 10.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 6.dp else 8.dp)
            ) {
                // Optional Product Inspection Mode HUD (no fake damage labels)
                AnimatedVisibility(visible = inspectionMode) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MidnightNavy.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gallery_inspection_hud")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = ChampagneGold,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Inspect ports, screen & visible condition",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = WarmIvory,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = GalleryZoomMath.formatZoomLabel(currentScale),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ChampagneGold,
                                    modifier = Modifier.testTag("gallery_zoom_readout")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val presets = listOf(1f to "1x", 2f to "2x", 4f to "4x")
                                presets.forEach { (presetScale, label) ->
                                    val isPresetActive = abs(currentScale - presetScale) < 0.25f
                                    Surface(
                                        onClick = {
                                            currentScale = GalleryZoomMath.clampScale(presetScale, maxScale)
                                            currentOffset = if (currentScale <= GalleryZoomMath.MIN_SCALE) {
                                                Offset.Zero
                                            } else {
                                                GalleryZoomMath.clampOffset(
                                                    currentOffset,
                                                    activeContainerSize,
                                                    currentScale
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isPresetActive) ChampagneGold else PureWhite.copy(alpha = 0.1f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isPresetActive) ChampagneGold else PureWhite.copy(alpha = 0.22f)
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .weight(1f)
                                            .testTag("gallery_zoom_preset_$label")
                                            .semantics {
                                                contentDescription = "Zoom to $label"
                                                selected = isPresetActive
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPresetActive) MidnightNavy else WarmIvory
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    onClick = {
                                        currentScale = GalleryZoomMath.MIN_SCALE
                                        currentOffset = Offset.Zero
                                    },
                                    enabled = isCurrentZoomed,
                                    shape = RoundedCornerShape(10.dp),
                                    color = PureWhite.copy(alpha = if (isCurrentZoomed) 0.14f else 0.05f),
                                    border = BorderStroke(
                                        1.dp,
                                        PureWhite.copy(alpha = if (isCurrentZoomed) 0.28f else 0.1f)
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("gallery_zoom_reset_btn")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.RestartAlt,
                                            contentDescription = "Reset zoom",
                                            tint = if (isCurrentZoomed) WarmIvory else WarmIvory.copy(alpha = 0.35f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Reset",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isCurrentZoomed) WarmIvory else WarmIvory.copy(alpha = 0.35f),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Zoom indicator pill when zoomed outside Inspection Mode
                if (!inspectionMode && isCurrentZoomed) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            onClick = {
                                currentScale = GalleryZoomMath.MIN_SCALE
                                currentOffset = Offset.Zero
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MidnightNavy.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("gallery_quick_reset_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${GalleryZoomMath.formatZoomLabel(currentScale)} • Tap to reset",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = WarmIvory
                                )
                            }
                        }
                    }
                }

                // Navigation row: Previous + Horizontal Thumbnail Strip + Next
                if (images.size > 1) {
                    val canPrev = GalleryZoomMath.canGoPrevious(currentIndex)
                    val canNext = GalleryZoomMath.canGoNext(currentIndex, images.size)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Previous photo button (48dp touch target, disabled on first photo)
                        Surface(
                            shape = CircleShape,
                            color = PureWhite.copy(alpha = if (canPrev) 0.14f else 0.05f),
                            border = BorderStroke(
                                1.dp,
                                PureWhite.copy(alpha = if (canPrev) 0.28f else 0.1f)
                            )
                        ) {
                            IconButton(
                                onClick = {
                                    if (canPrev) {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(currentIndex - 1)
                                        }
                                    }
                                },
                                enabled = canPrev,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("gallery_prev_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = "Previous photo",
                                    tint = if (canPrev) PureWhite else PureWhite.copy(alpha = 0.32f)
                                )
                            }
                        }

                        // Bottom horizontal thumbnail strip with Champagne Gold selection indicator
                        LazyRow(
                            state = thumbnailListState,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("gallery_thumbnail_strip"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            itemsIndexed(
                                items = images,
                                key = { idx, url -> "thumb_${idx}_$url" }
                            ) { idx, thumbUrl ->
                                val isSelected = idx == currentIndex
                                val thumbPx = (thumbnailSize.value * 3f).roundToInt().coerceAtLeast(120)
                                val thumbRequest = remember(thumbUrl, thumbPx) {
                                    ImageRequest.Builder(context)
                                        .data(thumbUrl)
                                        .size(Size(thumbPx, thumbPx))
                                        .crossfade(true)
                                        .memoryCachePolicy(CachePolicy.ENABLED)
                                        .diskCachePolicy(CachePolicy.ENABLED)
                                        .build()
                                }

                                Box(
                                    modifier = Modifier
                                        .size(thumbnailSize)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PureWhite.copy(alpha = 0.08f))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) ChampagneGold else PureWhite.copy(alpha = 0.25f),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable(
                                            role = Role.Tab,
                                            onClickLabel = "View photo ${idx + 1}"
                                        ) {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(idx)
                                            }
                                        }
                                        .testTag("gallery_thumb_$idx")
                                        .semantics {
                                            contentDescription = "Photo ${idx + 1} of ${images.size}"
                                            selected = isSelected
                                            stateDescription = if (isSelected) "Selected" else "Not selected"
                                        }
                                ) {
                                    AsyncImage(
                                        model = thumbRequest,
                                        imageLoader = resolvedImageLoader,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        alpha = if (isSelected) 1f else 0.65f,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }

                        // Next photo button (48dp touch target, disabled on last photo)
                        Surface(
                            shape = CircleShape,
                            color = PureWhite.copy(alpha = if (canNext) 0.14f else 0.05f),
                            border = BorderStroke(
                                1.dp,
                                PureWhite.copy(alpha = if (canNext) 0.28f else 0.1f)
                            )
                        ) {
                            IconButton(
                                onClick = {
                                    if (canNext) {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(currentIndex + 1)
                                        }
                                    }
                                },
                                enabled = canNext,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("gallery_next_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Next photo",
                                    tint = if (canNext) PureWhite else PureWhite.copy(alpha = 0.32f)
                                )
                            }
                        }
                    }
                } else if (!inspectionMode) {
                    // Single-image subtle gesture hint
                    Text(
                        text = "Pinch or double-tap to zoom • Tap to hide controls",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarmIvory.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * Individual zoomable page with conflict-free gesture handling:
 * - Single-finger horizontal drag while unzoomed is NOT consumed -> [HorizontalPager] swipes naturally.
 * - Two-finger pinch always zooms smoothly and clamps pan offsets within bounds.
 * - Single-finger drag while zoomed pans cleanly and consumes events so pager never switches pages.
 * - Double-tap toggles fit-to-screen <-> zoomed view; single-tap toggles controls.
 */
@Composable
private fun ZoomableGalleryPage(
    imageUrl: String,
    contentDescription: String,
    scale: Float,
    offset: Offset,
    maxScale: Float,
    doubleTapScale: Float,
    imageLoader: ImageLoader,
    onContainerSizeChanged: (IntSize) -> Unit,
    onTransformChanged: (Float, Offset) -> Unit,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var retryNonce by remember(imageUrl) { mutableIntStateOf(0) }

    // Smooth visual animation for programmatic / double-tap scale changes
    val animatedScale by animateFloatAsState(
        targetValue = scale,
        animationSpec = tween(durationMillis = 120),
        label = "galleryZoomScale"
    )

    // Keep latest state readable inside pointerInput lambdas without restarting gesture detector mid-touch
    val latestScale = remember { mutableFloatStateOf(scale) }
    val latestOffset = remember { mutableStateOf(offset) }
    val latestMaxScale = remember { mutableFloatStateOf(maxScale) }
    val latestDoubleTapScale = remember { mutableFloatStateOf(doubleTapScale) }
    latestScale.floatValue = scale
    latestOffset.value = offset
    latestMaxScale.floatValue = maxScale
    latestDoubleTapScale.floatValue = doubleTapScale

    val imageRequest = remember(imageUrl, retryNonce) {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .crossfade(220)
            .memoryCacheKey("${imageUrl}_v${retryNonce}")
            .memoryCachePolicy(if (retryNonce > 0) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
    }

    Box(
        modifier = modifier
            .onSizeChanged { size ->
                containerSize = size
                onContainerSizeChanged(size)
            }
            .pointerInput(imageUrl) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        val (nextScale, nextOffset) = GalleryZoomMath.doubleTapTarget(
                            currentScale = latestScale.floatValue,
                            tapOffset = tapOffset,
                            containerSize = containerSize,
                            targetZoomScale = latestDoubleTapScale.floatValue,
                            maxScale = latestMaxScale.floatValue
                        )
                        onTransformChanged(nextScale, nextOffset)
                    }
                )
            }
            .pointerInput(imageUrl) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var gestureScale = latestScale.floatValue
                    var gestureOffset = latestOffset.value

                    do {
                        val event = awaitPointerEvent()
                        val pressedChanges = event.changes.filter { it.pressed }
                        val pointerCount = pressedChanges.size

                        if (pointerCount >= 2) {
                            // Two-finger pinch-to-zoom + centroid-aware pan
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)

                            val previousScale = gestureScale
                            val nextScale = GalleryZoomMath.clampScale(
                                previousScale * zoomChange,
                                latestMaxScale.floatValue
                            )
                            val scaleFactor = if (previousScale > 0f) nextScale / previousScale else 1f
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val centroidFromCenter = centroid - center
                            val adjustedOffset = if (nextScale <= GalleryZoomMath.MIN_SCALE) {
                                Offset.Zero
                            } else {
                                val raw = (gestureOffset - centroidFromCenter) * scaleFactor +
                                    centroidFromCenter + panChange
                                GalleryZoomMath.clampOffset(raw, containerSize, nextScale)
                            }

                            gestureScale = nextScale
                            gestureOffset = adjustedOffset
                            onTransformChanged(gestureScale, gestureOffset)

                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } else if (pointerCount == 1 && GalleryZoomMath.isZoomed(gestureScale)) {
                            // Single-finger drag/pan ONLY when zoomed; never conflicts with unzoomed pager swipe
                            val panChange = event.calculatePan()
                            if (panChange != Offset.Zero) {
                                gestureOffset = GalleryZoomMath.clampOffset(
                                    gestureOffset + panChange,
                                    containerSize,
                                    gestureScale
                                )
                                onTransformChanged(gestureScale, gestureOffset)
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    // Snap cleanly back to 1x fit-to-screen if barely zoomed
                    if (gestureScale < 1.04f && gestureScale != GalleryZoomMath.MIN_SCALE) {
                        onTransformChanged(GalleryZoomMath.MIN_SCALE, Offset.Zero)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        key(imageUrl, retryNonce) {
            SubcomposeAsyncImage(
                model = imageRequest,
                imageLoader = imageLoader,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit, // Preserves aspect ratio with zero unwanted cropping
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = animatedScale
                        scaleY = animatedScale
                        translationX = offset.x
                        translationY = offset.y
                    },
                loading = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("gallery_image_loading")
                    ) {
                        CircularProgressIndicator(
                            color = ChampagneGold,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Loading photo...",
                            style = MaterialTheme.typography.labelMedium,
                            color = WarmIvory.copy(alpha = 0.8f)
                        )
                    }
                },
                error = {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MidnightNavy.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, WarmIvory.copy(alpha = 0.2f)),
                        modifier = Modifier
                            .padding(24.dp)
                            .testTag("gallery_image_error")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BrokenImage,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Couldn't load this photo",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = WarmIvory,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Check your connection and try again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = WarmIvory.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { retryNonce++ },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ChampagneGold,
                                    contentColor = MidnightNavy
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("gallery_image_retry_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Retry",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            )
        }
    }
}
