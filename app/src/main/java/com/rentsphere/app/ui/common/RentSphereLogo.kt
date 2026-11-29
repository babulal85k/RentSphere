package com.rentsphere.app.ui.common

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rentsphere.app.ui.theme.GradientEnd
import com.rentsphere.app.ui.theme.GradientStart

@Composable
fun RentSphereLogo(
    modifier: Modifier = Modifier,
    iconSize: Dp = 64.dp,
    showText: Boolean = true,
    showTagline: Boolean = true
) {
    // Gentle animated orbit rotation
    val infiniteTransition = rememberInfiniteTransition(label = "logoOrbit")
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            // Ambient outer glow ring
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                Color.Transparent
                            )
                        )
                    )
            )

            // Orbit Ring Canvas
            val primaryColor = MaterialTheme.colorScheme.primary
            val tertiaryColor = MaterialTheme.colorScheme.tertiary
            Canvas(
                modifier = Modifier
                    .size(iconSize * 0.95f)
                    .rotate(orbitAngle)
            ) {
                // Orbit Ellipse 1
                drawCircle(
                    color = primaryColor.copy(alpha = 0.35f),
                    radius = size.minDimension / 2.2f,
                    style = Stroke(width = 2.dp.toPx())
                )
                // Orbit satellite node
                val radius = size.minDimension / 2.2f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    color = tertiaryColor,
                    radius = 3.5.dp.toPx(),
                    center = Offset(center.x + radius, center.y)
                )
            }

            // Central Sphere Emblem
            Box(
                modifier = Modifier
                    .size(iconSize * 0.65f)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(GradientStart, GradientEnd)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "RentSphere Emblem",
                    tint = Color.White,
                    modifier = Modifier.size(iconSize * 0.35f)
                )
            }
        }

        if (showText) {
            Spacer(Modifier.height(10.dp))
            val titleText = buildAnnotatedString {
                append("Rent")
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                    append("Sphere")
                }
            }
            Text(
                text = titleText,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp
            )

            if (showTagline) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Hyper-Local & Pan-India Rental Network",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
