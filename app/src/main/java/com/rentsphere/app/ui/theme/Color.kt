package com.rentsphere.app.ui.theme

import androidx.compose.ui.graphics.Color

// =========================================================================
// RENTSPHERE — PREMIUM MINIMAL MARKETPLACE DESIGN TOKENS
// =========================================================================

// Core Brand & Editorial Tokens
val MidnightNavy = Color(0xFF17243A)
val SlateBlue = Color(0xFF526783)
val ChampagneGold = Color(0xFFC6A56A)
val WarmIvory = Color(0xFFF8F8F5)
val PureWhite = Color(0xFFFFFFFF)
val PrimaryTextInk = Color(0xFF1D2735)
val SecondaryTextSlate = Color(0xFF788392)
val HairlineBorder = Color(0xFFE8E9E7)
val EmeraldSuccess = Color(0xFF25845A)

// Primary: Midnight Navy (#17243A)
val PrimaryLight = MidnightNavy
val OnPrimaryLight = PureWhite
val PrimaryContainerLight = Color(0xFFEDF1F7)
val OnPrimaryContainerLight = MidnightNavy

val PrimaryDark = Color(0xFFC6D4EA)
val OnPrimaryDark = Color(0xFF0E1828)
val PrimaryContainerDark = Color(0xFF23344E)
val OnPrimaryContainerDark = Color(0xFFE6EDF7)

// Secondary: Slate Blue (#526783)
val SecondaryLight = SlateBlue
val OnSecondaryLight = PureWhite
val SecondaryContainerLight = Color(0xFFF0F3F7)
val OnSecondaryContainerLight = Color(0xFF334358)

val SecondaryDark = Color(0xFF9AB0CC)
val OnSecondaryDark = Color(0xFF132032)
val SecondaryContainerDark = Color(0xFF2A3B52)
val OnSecondaryContainerDark = Color(0xFFDEE7F2)

// Tertiary / Restrained Luxury Accent: Champagne Gold (#C6A56A)
val TertiaryLight = ChampagneGold
val OnTertiaryLight = MidnightNavy
val TertiaryContainerLight = Color(0xFFF6EFE2)
val OnTertiaryContainerLight = Color(0xFF5E4A24)

val TertiaryDark = Color(0xFFD9BE8A)
val OnTertiaryDark = Color(0xFF2D220D)
val TertiaryContainerDark = Color(0xFF47371B)
val OnTertiaryContainerDark = Color(0xFFF6EFE2)

// Light Marketplace Neutrals
val BackgroundLight = WarmIvory              // Warm Ivory #F8F8F5
val OnBackgroundLight = PrimaryTextInk       // Primary Text #1D2735
val SurfaceLight = PureWhite                 // Pure White #FFFFFF
val OnSurfaceLight = PrimaryTextInk          // Primary Text #1D2735
val SurfaceVariantLight = Color(0xFFF1F2EE)  // Soft warm neutral pill/tile fill
val OnSurfaceVariantLight = SecondaryTextSlate // Secondary Text #788392
val OutlineLight = HairlineBorder            // Subtle 1dp Border #E8E9E7
val OutlineVariantLight = HairlineBorder

// Dark Neutrals (Optional user toggle in Settings)
val BackgroundDark = Color(0xFF0E141E)
val OnBackgroundDark = Color(0xFFF4F5F2)
val SurfaceDark = Color(0xFF151E2C)
val OnSurfaceDark = Color(0xFFF4F5F2)
val SurfaceVariantDark = Color(0xFF1E2A3C)
val OnSurfaceVariantDark = Color(0xFFA2AEBE)
val OutlineDark = Color(0xFF2D3B4F)
val OutlineVariantDark = Color(0xFF233042)

// Semantic Status Tokens
val SuccessGreen = EmeraldSuccess
val SuccessContainerLight = Color(0xFFE6F4ED)
val WarningAmber = Color(0xFFB7791F)
val WarningContainerLight = Color(0xFFFEF3C7)
val ErrorRed = Color(0xFFC53030)
val ErrorContainerLight = Color(0xFFFDECEC)
val OnErrorContainerLight = Color(0xFF8A1F1F)

// Backward-compatible aliases used across shared screens
val GradientStart = MidnightNavy
val GradientEnd = SlateBlue
val BorderLight = HairlineBorder
val TextPrimaryLight = PrimaryTextInk
val TextSecondaryLight = SecondaryTextSlate
