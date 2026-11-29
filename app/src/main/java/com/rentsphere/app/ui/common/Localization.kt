package com.rentsphere.app.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class AppLanguage(val code: String, val title: String, val nativeLabel: String) {
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी")
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.ENGLISH }

/**
 * Clean segmented language selector [ EN | हिन्दी ] for top-of-page topbars and headers.
 */
@Composable
fun TopBarLanguageToggle(
    currentLanguage: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Translate,
                contentDescription = "Language",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(start = 6.dp, end = 2.dp)
                    .size(14.dp)
            )

            // English Option
            val isEn = currentLanguage == AppLanguage.ENGLISH
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isEn) MaterialTheme.colorScheme.primary else Color.Transparent,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onLanguageChange(AppLanguage.ENGLISH) }
            ) {
                Text(
                    text = "EN",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isEn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }

            // Hindi Option
            val isHi = currentLanguage == AppLanguage.HINDI
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isHi) MaterialTheme.colorScheme.primary else Color.Transparent,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onLanguageChange(AppLanguage.HINDI) }
            ) {
                Text(
                    text = "हिन्दी",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isHi) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/**
 * Dropdown menu language selector button for menus and compact actions.
 */
@Composable
fun TopBarLanguageDropdown(
    currentLanguage: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Translate,
                    contentDescription = "Language",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (currentLanguage == AppLanguage.HINDI) "हिन्दी" else "EN",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(14.dp)
        ) {
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "English",
                            fontWeight = if (currentLanguage == AppLanguage.ENGLISH) FontWeight.Bold else FontWeight.Normal,
                            color = if (currentLanguage == AppLanguage.ENGLISH) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        if (currentLanguage == AppLanguage.ENGLISH) {
                            Spacer(Modifier.width(12.dp))
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                onClick = {
                    onLanguageChange(AppLanguage.ENGLISH)
                    expanded = false
                }
            )
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "हिन्दी (Hindi)",
                            fontWeight = if (currentLanguage == AppLanguage.HINDI) FontWeight.Bold else FontWeight.Normal,
                            color = if (currentLanguage == AppLanguage.HINDI) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        if (currentLanguage == AppLanguage.HINDI) {
                            Spacer(Modifier.width(12.dp))
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                onClick = {
                    onLanguageChange(AppLanguage.HINDI)
                    expanded = false
                }
            )
        }
    }
}

/**
 * Multi-lingual string localization helper for RentSphere.
 */
object AppStrings {
    fun appName(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "रेंटस्फ़ेयर"
        AppLanguage.ENGLISH -> "RentSphere"
    }

    fun borrowerBadge(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "किरायेदार"
        AppLanguage.ENGLISH -> "Borrower"
    }

    fun ownerBadge(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "मालिक"
        AppLanguage.ENGLISH -> "Owner"
    }

    fun adminBadge(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "व्यवस्थापक"
        AppLanguage.ENGLISH -> "Admin"
    }

    fun superAdminBadge(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "सुपर एडमिन"
        AppLanguage.ENGLISH -> "Super Admin"
    }

    fun availableToRent(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "किराये के लिए उपलब्ध"
        AppLanguage.ENGLISH -> "Available to Rent"
    }

    fun myBookings(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "मेरी बुकिंग"
        AppLanguage.ENGLISH -> "My Bookings"
    }

    fun myListedAssets(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "मेरी संपत्तियां"
        AppLanguage.ENGLISH -> "My Listed Assets"
    }

    fun incomingBookings(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "बुकिंग और ओटीपी"
        AppLanguage.ENGLISH -> "Bookings & OTP"
    }

    fun searchPlaceholder(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "कैमरा, ड्रोन, इलेक्ट्रॉनिक्स, टूल्स खोजें..."
        AppLanguage.ENGLISH -> "Search cameras, drones, tools, city..."
    }

    fun codBadge(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "कैश ऑन डिलीवरी"
        AppLanguage.ENGLISH -> "Cash on Delivery"
    }

    fun filterAll(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "सभी"
        AppLanguage.ENGLISH -> "All"
    }

    fun filterActive(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "सक्रिय"
        AppLanguage.ENGLISH -> "Active"
    }

    fun filterPending(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "प्रतीक्षारत"
        AppLanguage.ENGLISH -> "Pending"
    }

    fun filterCompleted(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "पूर्ण"
        AppLanguage.ENGLISH -> "Completed"
    }

    fun filterDisputed(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "विवादित"
        AppLanguage.ENGLISH -> "Disputed"
    }

    fun rootMasterPortal(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "रूट मास्टर पोर्टल"
        AppLanguage.ENGLISH -> "Root Master Portal"
    }

    fun welcomeBack(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "वापसी पर स्वागत है!"
        AppLanguage.ENGLISH -> "Welcome to RentSphere"
    }

    fun signInSubtitle(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "किराये के लिए साइन इन करें"
        AppLanguage.ENGLISH -> "Rent premium cameras, drones, and gear"
    }

    fun emailOrPhone(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "ईमेल या फ़ोन नंबर"
        AppLanguage.ENGLISH -> "Email or Phone"
    }

    fun password(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "पासवर्ड"
        AppLanguage.ENGLISH -> "Password"
    }

    fun signIn(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "साइन इन करें"
        AppLanguage.ENGLISH -> "Sign In"
    }

    fun createAccount(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "नया खाता बनाएं"
        AppLanguage.ENGLISH -> "Create Account"
    }

    fun changeLanguage(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "भाषा बदलें"
        AppLanguage.ENGLISH -> "Language"
    }

    fun roleBorrower(lang: AppLanguage) = borrowerBadge(lang)
    fun roleOwner(lang: AppLanguage) = ownerBadge(lang)
    fun roleAdmin(lang: AppLanguage) = adminBadge(lang)
    fun roleSuperAdmin(lang: AppLanguage) = superAdminBadge(lang)
    fun tabAvailableToRent(lang: AppLanguage) = availableToRent(lang)
    fun tabMyBookings(lang: AppLanguage) = myBookings(lang)
    fun searchHint(lang: AppLanguage) = searchPlaceholder(lang)

    fun renterStudio(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "रेंटर स्टूडियो"
        AppLanguage.ENGLISH -> "Renter Studio"
    }

    fun adminConsole(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "व्यवस्थापक कंसोल"
        AppLanguage.ENGLISH -> "Admin Command Console"
    }

    fun rootConsole(lang: AppLanguage) = when (lang) {
        AppLanguage.HINDI -> "रूट मास्टर कंसोल"
        AppLanguage.ENGLISH -> "Root Master Console"
    }
}
