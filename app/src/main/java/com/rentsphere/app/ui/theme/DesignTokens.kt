package com.rentsphere.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object RentSphereSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val section = 24.dp
    val minTouchTarget = 48.dp
    val searchBarHeight = 44.dp
    val editorialBannerMinHeight = 104.dp
    val editorialBannerMaxHeight = 120.dp
}

object RentSphereElevation {
    val none = 0.dp
    val card = 0.dp
    val raised = 1.dp
    val bar = 2.dp
    val modal = 6.dp
}

val RentSphereShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)
