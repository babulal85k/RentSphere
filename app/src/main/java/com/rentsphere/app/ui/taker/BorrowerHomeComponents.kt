package com.rentsphere.app.ui.taker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.rentsphere.app.data.model.*
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.WorkspaceRoleSwitcherBar
import com.rentsphere.app.ui.theme.*
import com.rentsphere.app.util.RentSphereImageRequests
import java.util.Locale

enum class BorrowerNavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
) {
    HOME("home", "Home", Icons.Rounded.Home, Icons.Rounded.Home),
    STORES("stores", "Stores", Icons.Rounded.Storefront, Icons.Rounded.Storefront),
    BOOKINGS("bookings", "Bookings", Icons.AutoMirrored.Rounded.ReceiptLong, Icons.AutoMirrored.Rounded.ReceiptLong),
    PROFILE("profile", "Profile", Icons.Rounded.PersonOutline, Icons.Rounded.Person)
}

// =========================================================================
// PHASE 3: COMPACT HEADER (WORDMARK + CART + NOTIFICATIONS + PROFILE)
// =========================================================================

@Composable
fun BorrowerCompactHeader(
    user: UserProfile,
    cartCount: Int,
    unreadNotificationsCount: Int,
    onCartClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = RentSphereSpacing.lg, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Restrained Editorial RentSphere Wordmark
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MidnightNavy,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "R",
                                color = ChampagneGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                    }
                    Text(
                        text = "RentSphere",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.4).sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Shopping Bag / Cart (48dp touch target)
                IconButton(
                    onClick = onCartClick,
                    modifier = Modifier
                        .size(RentSphereSpacing.minTouchTarget)
                        .semantics { contentDescription = "Shopping bag, $cartCount items" }
                ) {
                    BadgedBox(
                        badge = {
                            if (cartCount > 0) {
                                Badge(
                                    containerColor = MidnightNavy,
                                    contentColor = PureWhite
                                ) {
                                    Text(
                                        text = if (cartCount > 9) "9+" else "$cartCount",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ShoppingBag,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Notifications (48dp touch target)
                IconButton(
                    onClick = onNotificationsClick,
                    modifier = Modifier
                        .size(RentSphereSpacing.minTouchTarget)
                        .semantics { contentDescription = "Notifications, $unreadNotificationsCount unread" }
                ) {
                    BadgedBox(
                        badge = {
                            if (unreadNotificationsCount > 0) {
                                Badge(
                                    containerColor = ChampagneGold,
                                    contentColor = MidnightNavy
                                ) {
                                    Text(
                                        text = if (unreadNotificationsCount > 9) "9+" else "$unreadNotificationsCount",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Profile Avatar (48dp touch target)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(RentSphereSpacing.minTouchTarget)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Open profile",
                            onClick = onProfileClick
                        )
                        .semantics { contentDescription = "Profile and account settings" }
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(32.dp)
                    ) {
                        if (user.photoUrl.isNotBlank()) {
                            val headerContext = LocalContext.current
                            val avatarRequest = remember(user.photoUrl) {
                                RentSphereImageRequests.squareThumbnail(headerContext, user.photoUrl, 128)
                            }
                            AsyncImage(
                                model = avatarRequest,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (user.isGuest) "G" else user.fullName.trim().firstOrNull()?.uppercase() ?: "U",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

// =========================================================================
// PHASE 3: 44dp COMPACT SEARCH BAR WITH SUGGESTIONS & SINGLE-ROW LOCATION
// =========================================================================

@Composable
fun BorrowerSearchAndLocationBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    suggestions: List<BorrowerSearchSuggestion>,
    onSuggestionClick: (BorrowerSearchSuggestion) -> Unit,
    activeFilterCount: Int,
    onOpenFilters: () -> Unit,
    customerPinCode: String,
    localityLabel: String,
    onChangeLocationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var showSuggestions by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = RentSphereSpacing.lg, vertical = RentSphereSpacing.md),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 44dp Compact Search Bar
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RentSphereSpacing.searchBarHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = RentSphereSpacing.searchBarHeight)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search rentals",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search cameras, drones, audio, tools...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            onSearchQueryChange(it)
                            showSuggestions = it.isNotBlank()
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                showSuggestions = false
                                focusManager.clearFocus()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Search rental items and categories" }
                    )
                }

                if (searchQuery.isNotBlank()) {
                    IconButton(
                        onClick = {
                            onSearchQueryChange("")
                            showSuggestions = false
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(MaterialTheme.colorScheme.outline)
                )

                // Filter Trigger with Optional Count Indicator
                IconButton(
                    onClick = {
                        showSuggestions = false
                        focusManager.clearFocus()
                        onOpenFilters()
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .semantics {
                            contentDescription = if (activeFilterCount > 0) {
                                "Filters, $activeFilterCount active"
                            } else {
                                "Open rental filters"
                            }
                        }
                ) {
                    BadgedBox(
                        badge = {
                            if (activeFilterCount > 0) {
                                Badge(
                                    containerColor = MidnightNavy,
                                    contentColor = PureWhite
                                ) {
                                    Text("$activeFilterCount", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = if (activeFilterCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Live Product & Category Suggestions Dropdown
        if (showSuggestions && suggestions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    suggestions.forEachIndexed { index, suggestion ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = RentSphereSpacing.minTouchTarget)
                                .clickable {
                                    showSuggestions = false
                                    focusManager.clearFocus()
                                    onSuggestionClick(suggestion)
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (suggestion.kind == SearchSuggestionKind.CATEGORY) {
                                    Icons.Rounded.Category
                                } else {
                                    Icons.Rounded.Search
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestion.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = suggestion.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.NorthWest,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        if (index < suggestions.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }

        // Compact Single-Row Location Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Change delivery location",
                    onClick = onChangeLocationClick
                )
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.LocationOn,
                contentDescription = null,
                tint = SlateBlue,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (customerPinCode.isBlank()) {
                    "Set PIN code for delivery availability"
                } else {
                    buildString {
                        append(customerPinCode)
                        if (localityLabel.isNotBlank()) {
                            append(" • ")
                            append(localityLabel)
                        }
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (customerPinCode.isBlank()) "Select" else "Change",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

// =========================================================================
// PHASE 4: EDITORIAL BANNER (100-120dp, MIDNIGHT NAVY + CHAMPAGNE GOLD)
// =========================================================================

@Composable
fun BorrowerEditorialBanner(
    featuredPhotoUrl: String?,
    onExploreClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightNavy,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RentSphereSpacing.lg)
            .heightIn(
                min = RentSphereSpacing.editorialBannerMinHeight,
                max = RentSphereSpacing.editorialBannerMaxHeight
            )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "VERIFIED RENTALS",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneGold,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Own less. Experience more.",
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onExploreClick)
                            .padding(vertical = 2.dp)
                    ) {
                        Text(
                            text = "Explore catalog",
                            style = MaterialTheme.typography.labelMedium,
                            color = ChampagneGold,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = ChampagneGold,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                // Subtle high-quality product photograph from real inventory (or clean monogram frame)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF23334E),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.35f)),
                    modifier = Modifier.size(76.dp)
                ) {
                    if (!featuredPhotoUrl.isNullOrBlank()) {
                        val bannerContext = LocalContext.current
                        val bannerRequest = remember(featuredPhotoUrl) {
                            RentSphereImageRequests.squareThumbnail(bannerContext, featuredPhotoUrl, 240)
                        }
                        AsyncImage(
                            model = bannerRequest,
                            contentDescription = "Featured rental equipment",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = ChampagneGold.copy(alpha = 0.85f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            // Dismiss button (48dp accessible hit area anchored top-right)
            Box(
                contentAlignment = Alignment.TopEnd,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(40.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Dismiss banner",
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .padding(6.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MidnightNavy.copy(alpha = 0.72f),
                    modifier = Modifier.size(22.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss editorial banner",
                            tint = PureWhite.copy(alpha = 0.85f),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

// =========================================================================
// PHASE 4: COMPACT CATEGORY TILES
// =========================================================================

@Composable
fun BorrowerCategoryStrip(
    categories: List<String>,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val allList = remember(categories) { listOf("All") + categories }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = RentSphereSpacing.lg),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            items = allList,
            key = { "cat_tile_$it" },
            contentType = { "category_tile" }
        ) { category ->
            val selected = selectedCategory.equals(category, ignoreCase = true)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(72.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        role = Role.Tab,
                        onClick = { onSelectCategory(if (selected && category != "All") "All" else category) }
                    )
                    .padding(vertical = 4.dp)
                    .semantics { contentDescription = "$category category${if (selected) ", selected" else ""}" }
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MidnightNavy else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (selected) MidnightNavy else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = categoryIconFor(category),
                            contentDescription = null,
                            tint = if (selected) ChampagneGold else SlateBlue,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = category,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun categoryIconFor(category: String): ImageVector {
    return when (category.lowercase().trim()) {
        "all" -> Icons.Rounded.GridView
        "cameras", "camera", "photography" -> Icons.Rounded.PhotoCamera
        "computers", "laptops", "laptop" -> Icons.Rounded.LaptopMac
        "drones", "drone" -> Icons.Rounded.Flight
        "electronics", "gadgets" -> Icons.Rounded.Devices
        "tools", "power tools" -> Icons.Rounded.Build
        "gaming", "consoles" -> Icons.Rounded.SportsEsports
        "audio", "music", "speakers" -> Icons.Rounded.Headphones
        "appliances", "home" -> Icons.Rounded.Kitchen
        "vehicles", "bikes", "cars" -> Icons.Rounded.DirectionsCar
        "camping", "outdoor" -> Icons.Rounded.Terrain
        "lighting", "studio" -> Icons.Rounded.Lightbulb
        else -> Icons.Rounded.Inventory2
    }
}

// =========================================================================
// PHASE 5: EDITORIAL SECTION HEADER & TWO-COLUMN PRODUCT CARD
// =========================================================================

@Composable
fun BorrowerSectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RentSphereSpacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!actionLabel.isNullOrBlank() && onActionClick != null) {
            TextButton(
                onClick = onActionClick,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SlateBlue
                )
            }
        }
    }
}

@Composable
private fun WishlistHeartButton(
    isWishlistedProvider: () -> Boolean,
    onToggleWishlist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isWishlisted = isWishlistedProvider()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(RentSphereSpacing.minTouchTarget)
            .clickable(
                role = Role.Button,
                onClickLabel = if (isWishlisted) "Remove from wishlist" else "Save to wishlist",
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleWishlist
            )
    ) {
        Surface(
            shape = CircleShape,
            color = PureWhite.copy(alpha = 0.92f),
            border = BorderStroke(0.5.dp, HairlineBorder),
            modifier = Modifier.size(30.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isWishlisted) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isWishlisted) "Wishlisted" else "Add to wishlist",
                    tint = if (isWishlisted) MidnightNavy else SlateBlue,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun PremiumProductCard(
    item: RentalItem,
    serviceability: ProductServiceability?,
    customerPinCode: String,
    isWishlisted: Boolean = false,
    isWishlistedProvider: (() -> Boolean)? = null,
    onToggleWishlist: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageContext: Context? = null
) {
    val resolvedContext = imageContext ?: LocalContext.current
    val primaryImage = item.bestGridThumbnailUrl()
    val thumbnailRequest = remember(primaryImage) {
        if (primaryImage.isNotBlank()) {
            RentSphereImageRequests.gridThumbnail(resolvedContext, primaryImage)
        } else {
            null
        }
    }
    var imageFailed by remember(primaryImage) { mutableStateOf(false) }

    val isBookable = BorrowerDiscoveryEngine.isBookableForLocation(item, serviceability, customerPinCode)
    val availabilityLabel = when {
        !item.isStockAvailable -> "Out of stock"
        customerPinCode.isNotBlank() && serviceability?.status == ServiceabilityStatus.DELIVERABLE -> "Available"
        customerPinCode.isNotBlank() && serviceability?.status == ServiceabilityStatus.PICKUP_ONLY -> "Pickup only"
        customerPinCode.isNotBlank() && serviceability?.status == ServiceabilityStatus.UNAVAILABLE -> "Not serviceable"
        else -> "Available"
    }
    val availabilityPositive = item.isStockAvailable &&
        !(customerPinCode.isNotBlank() && serviceability?.status == ServiceabilityStatus.UNAVAILABLE)
    val billingUnit = BorrowerDiscoveryEngine.formatBillingPeriodShort(item.pricingUnit)

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "${item.title}, ${item.category}, ₹${item.dailyRateInr} per $billingUnit, $availabilityLabel"
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 4:3 Product Photography Frame (downsampled RGB_565 thumbnail request + clean error fallback)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (thumbnailRequest != null && !imageFailed) {
                    AsyncImage(
                        model = thumbnailRequest,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        onError = { imageFailed = true },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = categoryIconFor(item.category),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                // Minimal Wishlist Heart Toggle (isolated leaf read avoids grid-wide recomposition)
                WishlistHeartButton(
                    isWishlistedProvider = isWishlistedProvider ?: { isWishlisted },
                    onToggleWishlist = onToggleWishlist,
                    modifier = Modifier.align(Alignment.TopEnd)
                )

                // Restrained Availability Indicator Pill
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (availabilityPositive) PureWhite.copy(alpha = 0.94f) else Color(0xFFF3F4F2).copy(alpha = 0.95f),
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isBookable) EmeraldSuccess else SecondaryTextSlate
                                )
                        )
                        Text(
                            text = availabilityLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isBookable) PrimaryTextInk else SecondaryTextSlate,
                            maxLines = 1
                        )
                    }
                }
            }

            // Editorial Metadata Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.category.uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateBlue,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(2.dp))

                // Clear Price + Billing Period
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "₹${item.dailyRateInr}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "/$billingUnit",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 2.dp, bottom = 1.dp)
                    )
                }

                // Store / Owner & Genuine Rating
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.ownerName.ifBlank { item.city.ifBlank { "Verified Owner" } },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.reviewCount > 0 && item.rating > 0.0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f", item.rating),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DiscoveryHorizontalShelf(
    title: String,
    subtitle: String? = null,
    items: List<RentalItem>,
    serviceabilityMap: Map<String, ProductServiceability>,
    customerPinCode: String,
    wishlistedIds: Set<String>,
    onToggleWishlist: (String) -> Unit,
    onItemClick: (RentalItem) -> Unit,
    onSeeAllClick: (() -> Unit)? = null
) {
    if (items.isEmpty()) return
    val shelfContext = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BorrowerSectionHeader(
            title = title,
            subtitle = subtitle,
            actionLabel = if (onSeeAllClick != null) "See all" else null,
            onActionClick = onSeeAllClick
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = RentSphereSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = items,
                key = { "${title}_${it.id}" },
                contentType = { "shelf_product_card" }
            ) { item ->
                PremiumProductCard(
                    item = item,
                    serviceability = serviceabilityMap[item.id],
                    customerPinCode = customerPinCode,
                    isWishlistedProvider = { wishlistedIds.contains(item.id) },
                    onToggleWishlist = { onToggleWishlist(item.id) },
                    onClick = { onItemClick(item) },
                    modifier = Modifier.width(172.dp),
                    imageContext = shelfContext
                )
            }
        }
    }
}

@Composable
fun NearbyStoresHorizontalShelf(
    stores: List<NearbyRenterProfile>,
    onStoreClick: (NearbyRenterProfile) -> Unit,
    onSeeAllStores: () -> Unit
) {
    if (stores.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BorrowerSectionHeader(
            title = "Nearby stores",
            subtitle = "Verified equipment owners & studios",
            actionLabel = "All stores",
            onActionClick = onSeeAllStores
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = RentSphereSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = stores,
                key = { "store_shelf_${it.ownerId}" },
                contentType = { "store_shelf_card" }
            ) { store ->
                Card(
                    onClick = { onStoreClick(store) },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier.width(214.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = store.ownerName.firstOrNull()?.uppercase() ?: "S",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MidnightNavy
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = store.ownerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        if (store.city.isNotBlank()) append(store.city)
                                        if (store.distanceKm != null) {
                                            if (isNotEmpty()) append(" • ")
                                            append(String.format(Locale.US, "%.1f km", store.distanceKm))
                                        }
                                    }.ifBlank { "${store.itemCount} listings" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${store.itemCount} items • From ₹${store.lowestDailyRateInr}/day",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateBlue,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// PHASE 5/11: MINIMAL LOADING SKELETON CARD
// =========================================================================

@Composable
fun ProductSkeletonCard(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            Column(
                modifier = Modifier.padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
        }
    }
}

// =========================================================================
// PHASE 6: MATERIAL 3 MODAL BOTTOM SHEET FILTERS
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BorrowerFiltersBottomSheet(
    currentState: BorrowerFilterState,
    availableCategories: List<String>,
    maxCatalogPriceInr: Int,
    onApply: (BorrowerFilterState) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(currentState) { mutableStateOf(currentState) }
    val priceCeiling = maxOf(500, maxCatalogPriceInr).toFloat()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Filter & Sort",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        draft = BorrowerFilterState()
                        onReset()
                    }
                ) {
                    Text("Reset all", color = SlateBlue)
                }
            }

            // 1. Sort Order
            FilterGroupBlock(title = "Sort by") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(BorrowerSortOption.entries) { option ->
                        FilterChip(
                            selected = draft.sortOption == option,
                            onClick = { draft = draft.copy(sortOption = option) },
                            label = { Text(option.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // 2. Category
            FilterGroupBlock(title = "Category") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("All") + availableCategories) { category ->
                        FilterChip(
                            selected = draft.selectedCategory.equals(category, ignoreCase = true),
                            onClick = { draft = draft.copy(selectedCategory = category) },
                            label = { Text(category, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // 3. Rental Price Range
            FilterGroupBlock(
                title = "Max daily rental price",
                trailing = if (draft.maxDailyPriceInr == null) "Any" else "Up to ₹${draft.maxDailyPriceInr}/day"
            ) {
                Slider(
                    value = (draft.maxDailyPriceInr?.toFloat() ?: priceCeiling).coerceIn(100f, priceCeiling),
                    onValueChange = { value ->
                        val rounded = (value / 100f).toInt() * 100
                        draft = draft.copy(
                            maxDailyPriceInr = if (rounded >= priceCeiling.toInt()) null else maxOf(100, rounded)
                        )
                    },
                    valueRange = 100f..priceCeiling,
                    colors = SliderDefaults.colors(
                        thumbColor = MidnightNavy,
                        activeTrackColor = MidnightNavy,
                        inactiveTrackColor = HairlineBorder
                    )
                )
            }

            // 4. Delivery Radius
            FilterGroupBlock(title = "Delivery radius") {
                val radiusOptions = listOf(
                    null to "Any distance",
                    5.0 to "5 km",
                    15.0 to "15 km",
                    40.0 to "40 km",
                    100.0 to "100 km"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(radiusOptions) { (km, label) ->
                        FilterChip(
                            selected = draft.maxRadiusKm == km,
                            onClick = { draft = draft.copy(maxRadiusKm = km) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // 5. Pickup or Delivery
            FilterGroupBlock(title = "Fulfilment") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BorrowerFulfilmentFilter.entries.forEach { mode ->
                        FilterChip(
                            selected = draft.fulfilment == mode,
                            onClick = { draft = draft.copy(fulfilment = mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // 6. Minimum Rating
            FilterGroupBlock(title = "Minimum rating") {
                val ratings = listOf(0.0 to "Any", 4.0 to "4.0+", 4.5 to "4.5+")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ratings.forEach { (r, label) ->
                        FilterChip(
                            selected = draft.minRating == r,
                            onClick = { draft = draft.copy(minRating = r) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // 7. Availability Today Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = RentSphereSpacing.minTouchTarget),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Available today",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "In stock with dispatch or pickup within 24h",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = draft.availableTodayOnly,
                    onCheckedChange = { draft = draft.copy(availableTodayOnly = it) }
                )
            }

            Button(
                onClick = {
                    onApply(draft)
                    onDismiss()
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MidnightNavy,
                    contentColor = PureWhite
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = if (draft.activeFilterCount > 0) "Apply Filters (${draft.activeFilterCount})" else "Show Results",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun FilterGroupBlock(
    title: String,
    trailing: String? = null,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (!trailing.isNullOrBlank()) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateBlue,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        content()
    }
}

// =========================================================================
// PHASE 7: FIXED BOTTOM NAVIGATION BAR (HOME, STORES, BOOKINGS, PROFILE)
// =========================================================================

@Composable
fun BorrowerBottomNavigationBar(
    currentDestination: BorrowerNavDestination,
    activeBookingsCount: Int,
    onNavigate: (BorrowerNavDestination) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                BorrowerNavDestination.entries.forEach { destination ->
                    val selected = currentDestination == destination
                    NavigationBarItem(
                        selected = selected,
                        onClick = { onNavigate(destination) },
                        icon = {
                            if (destination == BorrowerNavDestination.BOOKINGS && activeBookingsCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge(
                                            containerColor = MidnightNavy,
                                            contentColor = PureWhite
                                        ) {
                                            Text(
                                                text = if (activeBookingsCount > 9) "9+" else "$activeBookingsCount",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.icon,
                                        contentDescription = destination.label
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = if (selected) destination.selectedIcon else destination.icon,
                                    contentDescription = destination.label
                                )
                            }
                        },
                        label = {
                            Text(
                                text = destination.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MidnightNavy,
                            selectedTextColor = MidnightNavy,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = SecondaryTextSlate,
                            unselectedTextColor = SecondaryTextSlate
                        )
                    )
                }
            }
        }
    }
}

// =========================================================================
// PHASE 7: PROFILE TAB (WITH MOVED BORROWER <-> OWNER ROLE SWITCHER)
// =========================================================================

@Composable
fun BorrowerProfileTab(
    user: UserProfile,
    customerPinCode: String,
    wishlistedItems: List<RentalItem>,
    cartCount: Int,
    paymentsCount: Int,
    disputesCount: Int,
    currentLanguage: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onSwitchRole: ((UserRole) -> Unit)?,
    onActivateRoleWithDetails: ((UserRole, String, String, String, String) -> Unit)?,
    isSwitchingRole: Boolean,
    onOpenSettings: () -> Unit,
    onOpenCart: () -> Unit,
    onOpenReceipts: () -> Unit,
    onOpenDisputes: () -> Unit,
    onOpenHelp: () -> Unit,
    onChangeLocation: () -> Unit,
    onOpenItem: (RentalItem) -> Unit,
    onSignInOrLogout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RentSphereSpacing.lg, vertical = RentSphereSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Account Summary Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MidnightNavy,
                    modifier = Modifier.size(54.dp)
                ) {
                    if (user.photoUrl.isNotBlank()) {
                        val profileContext = LocalContext.current
                        val profilePhotoRequest = remember(user.photoUrl) {
                            RentSphereImageRequests.squareThumbnail(profileContext, user.photoUrl, 192)
                        }
                        AsyncImage(
                            model = profilePhotoRequest,
                            contentDescription = "Profile photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (user.isGuest) "G" else user.fullName.firstOrNull()?.uppercase() ?: "U",
                                style = MaterialTheme.typography.titleLarge,
                                color = ChampagneGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (user.isGuest) "Guest Explorer" else user.fullName.ifBlank { "RentSphere Member" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (user.isGuest) "Sign in to rent, save favourites & list gear" else user.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!user.isGuest) {
                        Text(
                            text = if (user.isKycVerified) "KYC Verified" else "KYC: ${user.kycStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (user.isKycVerified) EmeraldSuccess else SlateBlue
                        )
                    }
                }
            }
        }

        // Workspace Role Switcher (Moved cleanly from Home header into Profile)
        if (!user.isGuest && !user.isAdminOrSuper && onSwitchRole != null) {
            WorkspaceRoleSwitcherBar(
                user = user,
                onSwitchRole = onSwitchRole,
                onActivateRoleWithDetails = onActivateRoleWithDetails,
                isSwitching = isSwitchingRole
            )
        }

        // Saved Wishlist Preview
        if (wishlistedItems.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saved Wishlist (${wishlistedItems.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(items = wishlistedItems, key = { "wish_${it.id}" }) { item ->
                        Card(
                            onClick = { onOpenItem(item) },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.width(154.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "₹${item.dailyRateInr}/${BorrowerDiscoveryEngine.formatBillingPeriodShort(item.pricingUnit)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Account & Marketplace Actions
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                ProfileActionRow(
                    icon = Icons.Rounded.LocationOn,
                    title = "Delivery Location",
                    subtitle = if (customerPinCode.isBlank()) "Select PIN code" else "PIN $customerPinCode",
                    onClick = onChangeLocation
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                ProfileActionRow(
                    icon = Icons.Rounded.ShoppingBag,
                    title = "Shopping Bag",
                    subtitle = if (cartCount > 0) "$cartCount items ready for checkout" else "Empty",
                    onClick = onOpenCart
                )
                if (!user.isGuest) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                    ProfileActionRow(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        title = "Payment Receipts & Refunds",
                        subtitle = "$paymentsCount verified records",
                        onClick = onOpenReceipts
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                    ProfileActionRow(
                        icon = Icons.Rounded.Gavel,
                        title = "Disputes & Inspections",
                        subtitle = if (disputesCount > 0) "$disputesCount records" else "No active disputes",
                        onClick = onOpenDisputes
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                    ProfileActionRow(
                        icon = Icons.Rounded.ManageAccounts,
                        title = "Profile, KYC & Account Settings",
                        subtitle = "Edit details, notifications, theme & privacy",
                        onClick = onOpenSettings
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                ProfileActionRow(
                    icon = Icons.Rounded.Translate,
                    title = "Language",
                    subtitle = if (currentLanguage == AppLanguage.HINDI) "हिन्दी (Tap for English)" else "English (Tap for हिन्दी)",
                    onClick = {
                        onLanguageChange(if (currentLanguage == AppLanguage.ENGLISH) AppLanguage.HINDI else AppLanguage.ENGLISH)
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                ProfileActionRow(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    title = "Help & Support",
                    subtitle = "Contact RentSphere support",
                    onClick = onOpenHelp
                )
            }
        }

        // Sign In or Logout Button
        OutlinedButton(
            onClick = onSignInOrLogout,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (user.isGuest) MidnightNavy else ErrorRed.copy(alpha = 0.5f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(
                imageVector = if (user.isGuest) Icons.AutoMirrored.Rounded.Login else Icons.AutoMirrored.Rounded.Logout,
                contentDescription = null,
                tint = if (user.isGuest) MidnightNavy else ErrorRed,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (user.isGuest) "Sign In / Create Account" else "Sign Out",
                color = if (user.isGuest) MidnightNavy else ErrorRed,
                style = MaterialTheme.typography.labelLarge
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ProfileActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = SlateBlue,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

