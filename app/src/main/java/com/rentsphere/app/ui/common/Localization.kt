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
import com.rentsphere.app.data.model.BookingStatus
import com.rentsphere.app.data.model.DeliveryPartner
import com.rentsphere.app.data.model.GeoScope
import com.rentsphere.app.data.model.UserRole

enum class AppLanguage(val code: String, val title: String, val nativeLabel: String) {
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी")
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.ENGLISH }

/**
 * Extension on String to quickly translate into the active LocalAppLanguage.
 */
@Composable
fun String.tr(): String = AppStrings.translate(this, LocalAppLanguage.current)

fun String.tr(lang: AppLanguage): String = AppStrings.translate(this, lang)

/**
 * Localized extensions for core domain models
 */
fun GeoScope.getLocalizedTitle(lang: AppLanguage): String = when (lang) {
    AppLanguage.HINDI -> when (this) {
        GeoScope.HYPER_LOCAL -> "हाइपर-लोकल (10 किमी)"
        GeoScope.CITY_WIDE -> "शहर-भर (50 किमी)"
        GeoScope.STATE_LEVEL -> "राज्य-स्तर (500 किमी)"
        GeoScope.NATIONAL -> "पूरे देश में (अखिल भारतीय)"
    }
    AppLanguage.ENGLISH -> this.title
}

fun GeoScope.getLocalizedSubtitle(lang: AppLanguage): String = when (lang) {
    AppLanguage.HINDI -> when (this) {
        GeoScope.HYPER_LOCAL -> "5 किमी के भीतर • उसी दिन पिकअप"
        GeoScope.CITY_WIDE -> "40 किमी के भीतर • स्थानीय कूरियर"
        GeoScope.STATE_LEVEL -> "500 किमी के भीतर • अगले दिन डिलीवरी"
        GeoScope.NATIONAL -> "पूरे भारत में • बीमाकृत एक्सप्रेस"
    }
    AppLanguage.ENGLISH -> this.subtitle
}

fun BookingStatus.getLocalizedTitle(lang: AppLanguage): String = when (lang) {
    AppLanguage.HINDI -> when (this) {
        BookingStatus.PENDING_PAYMENT -> "भुगतान प्रतीक्षारत"
        BookingStatus.PENDING_APPROVAL -> "स्वीकृति प्रतीक्षारत"
        BookingStatus.APPROVED_AWAITING_PICKUP -> "स्वीकृत • पिकअप के लिए तैयार"
        BookingStatus.READY_FOR_HANDOVER -> "हैंडओवर के लिए तैयार"
        BookingStatus.ACTIVE_IN_USE -> "सक्रिय • उपयोग में"
        BookingStatus.RETURN_REQUESTED -> "वापसी अनुरोधित"
        BookingStatus.RETURN_SCHEDULED -> "वापसी निर्धारित"
        BookingStatus.RETURN_IN_TRANSIT -> "वापसी मार्ग में"
        BookingStatus.RETURN_RECEIVED -> "वापसी प्राप्त"
        BookingStatus.RETURN_INSPECTION_PENDING -> "निरीक्षण लंबित"
        BookingStatus.RETURN_INSPECTED -> "वापसी निरीक्षण पूर्ण"
        BookingStatus.DISPUTED -> "विवाद मध्यस्थता में"
        BookingStatus.DEPOSIT_SETTLEMENT_PENDING -> "जमा निपटान लंबित"
        BookingStatus.COMPLETED -> "पूर्ण"
        BookingStatus.COMPLETED_RETURNED -> "पूर्ण • वापस किया गया"
        BookingStatus.DECLINED -> "अस्वीकृत और रिफंड किया गया"
        BookingStatus.CANCELLED -> "रद्द किया गया"
        BookingStatus.PAYMENT_FAILED -> "भुगतान विफल"
        BookingStatus.EXPIRED -> "समय समाप्त"
    }
    AppLanguage.ENGLISH -> this.displayTitle
}

fun UserRole.getLocalizedLabel(lang: AppLanguage): String = when (lang) {
    AppLanguage.HINDI -> when (this) {
        UserRole.TAKER -> "किरायेदार (सामान किराये पर लें)"
        UserRole.RENTER -> "मालिक (सामान लिस्ट करें और कमाएं)"
        UserRole.ADMIN -> "प्लेटफ़ॉर्म व्यवस्थापक"
        UserRole.SUPER_ADMIN -> "मास्टर रूट सुपर एडमिन"
    }
    AppLanguage.ENGLISH -> this.label
}

fun DeliveryPartner.getLocalizedName(lang: AppLanguage): String = when (lang) {
    AppLanguage.HINDI -> when (this) {
        DeliveryPartner.BLUEDART_AIR -> "ब्लूडार्ट एविएशन (एयर एक्सप्रेस)"
        DeliveryPartner.DELHIVERY_EXPRESS -> "डेल्हीवरी एक्सप्रेस (ट्रैक्ड)"
        DeliveryPartner.DTDC_SECURE -> "डीटीडीसी सिक्योर गोल्ड"
        DeliveryPartner.SHADOWFAX_LOCAL -> "शैडोफैक्स हाइपरलोकल"
        DeliveryPartner.SPEED_POST -> "भारतीय डाक स्पीड पोस्ट"
    }
    AppLanguage.ENGLISH -> this.displayName
}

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

    // Fast dictionary mapping English phrases to comprehensive Hindi translations
    private val HINDI_MAP: Map<String, String> = mapOf(
        // Core Branding & Titles
        "RentSphere" to "रेंटस्फ़ेयर",
        "Sign In" to "साइन इन करें",
        "Create Account" to "नया खाता बनाएं",
        "Welcome Back" to "वापसी पर स्वागत है",
        "Welcome to RentSphere" to "रेंटस्फ़ेयर में आपका स्वागत है",
        "Rent premium cameras, drones, and gear" to "प्रीमियम कैमरा, ड्रोन और उपकरण किराये पर लें",
        "Sign in to access your rentals, listings and security deposits." to "अपने किराये, लिस्टिंग और सुरक्षा जमा तक पहुँचने के लिए साइन इन करें।",
        "Email or Mobile Number" to "ईमेल या मोबाइल नंबर",
        "Email or Phone" to "ईमेल या फ़ोन नंबर",
        "Password" to "पासवर्ड",
        "Confirm Password" to "पासवर्ड की पुष्टि करें",
        "Full Name" to "पूरा नाम",
        "City" to "शहर",
        "State" to "राज्य",
        "Address" to "पता",
        "Mobile Phone Number" to "मोबाइल फ़ोन नंबर",
        "Select Role" to "भूमिका चुनें",
        "Forgot Password?" to "पासवर्ड भूल गए?",
        "Send OTP" to "ओटीपी भेजें",
        "Verify OTP" to "ओटीपी सत्यापित करें",
        "Resend OTP" to "ओटीपी दोबारा भेजें",
        "Continue with Phone OTP" to "फ़ोन ओटीपी से जारी रखें",
        "Continue with Google" to "गूगल से जारी रखें",
        "Don't have an account? Sign Up" to "खाता नहीं है? साइन अप करें",
        "Already have an account? Sign In" to "पहले से खाता है? साइन इन करें",
        "Reset Password" to "पासवर्ड रीसेट करें",
        "Send Reset Link" to "रीसेट लिंक भेजें",

        // Roles & Badges
        "Borrower" to "किरायेदार",
        "Owner" to "मालिक",
        "Admin" to "व्यवस्थापक",
        "Super Admin" to "सुपर एडमिन",
        "SUPER ADMIN" to "सुपर एडमिन",
        "Taker (Rent Items)" to "किरायेदार (सामान किराये पर लें)",
        "Renter (List & Earn)" to "मालिक (सामान लिस्ट करें और कमाएं)",
        "Platform Admin" to "प्लेटफ़ॉर्म व्यवस्थापक",
        "Super Super Admin (Master Root)" to "मास्टर रूट सुपर एडमिन",

        // Taker Home Tabs & Filters
        "Available to Rent" to "किराये के लिए उपलब्ध",
        "My Bookings" to "मेरी बुकिंग",
        "Search cameras, drones, tools, city..." to "कैमरा, ड्रोन, टूल्स, शहर खोजें...",
        "Delivering to" to "डिलीवरी स्थान",
        "Delivery PIN" to "डिलीवरी पिन कोड",
        "Select Delivery PIN Code" to "डिलीवरी पिन कोड चुनें",
        "All" to "सभी",
        "Cameras" to "कैमरा",
        "Drones" to "ड्रोन",
        "Electronics" to "इलेक्ट्रॉनिक्स",
        "Audio & Sound" to "ऑडियो और साउंड",
        "Tools" to "टूल्स और उपकरण",
        "Mobility" to "मोबिलिटी",
        "Camping" to "कैंपिंग और आउटडोर",
        "Per Day" to "प्रति दिन",
        "per day" to "प्रति दिन",
        "Per day" to "प्रति दिन",
        "/day" to "/दिन",
        "day" to "दिन",
        "days" to "दिन",
        "Deposit" to "सुरक्षा जमा",
        "Security Deposit" to "सुरक्षा जमा",
        "Rent Now" to "अभी किराये पर लें",
        "Book Item" to "सामान बुक करें",
        "View Details" to "विवरण देखें",
        "Instant Booking" to "त्वरित बुकिंग",
        "Cash on Delivery" to "कैश ऑन डिलीवरी",
        "Cash on Delivery (COD)" to "कैश ऑन डिलीवरी (सीओडी)",
        "Pay in Escrow (Card/UPI)" to "एस्क्रो भुगतान (कार्ड/यूपीआई)",
        "Rental Duration" to "किराये की अवधि",
        "Number of Days" to "दिनों की संख्या",
        "Delivery Logistics Partner" to "डिलीवरी लॉजिस्टिक्स पार्टनर",
        "Self Pickup & Return" to "स्वयं पिकअप और वापसी",
        "Confirm Booking" to "बुकिंग की पुष्टि करें",
        "Cancel" to "रद्द करें",
        "Close" to "बंद करें",
        "Save" to "सहेजें",
        "Submit" to "जमा करें",
        "Handover OTP" to "हैंडओवर ओटीपी",
        "Return OTP" to "वापसी ओटीपी",
        "Extend Rental" to "अवधि बढ़ाएं",
        "Early Return" to "शीघ्र वापसी",
        "Request Recent Photo" to "हालिया फोटो का अनुरोध करें",
        "Write Review" to "समीक्षा लिखें",
        "Help & FAQ" to "सहायता और सवाल",
        "SphereBot AI Help" to "SphereBot 24/7 सहायता",
        "SphereBot AI Help & FAQ" to "SphereBot 24/7 सहायता और सवाल",
        "Notifications" to "सूचनाएं",
        "Account & Settings" to "खाता और सेटिंग्स",
        "Sign Out" to "लॉग आउट करें",
        "Log Out" to "लॉग आउट करें",
        "Logout" to "लॉग आउट करें",

        // Booking Statuses
        "Pending" to "प्रतीक्षारत",
        "Active" to "सक्रिय",
        "Completed" to "पूर्ण",
        "Disputed" to "विवादित",
        "Declined" to "अस्वीकृत",
        "Pending Approval" to "स्वीकृति प्रतीक्षारत",
        "Approved • Ready for Pickup" to "स्वीकृत • पिकअप के लिए तैयार",
        "Active • In Use" to "सक्रिय • उपयोग में",
        "Completed • Returned" to "पूर्ण • वापस किया गया",
        "In Dispute Arbitration" to "विवाद मध्यस्थता में",
        "Declined & Refunded" to "अस्वीकृत और रिफंड किया गया",

        // Scopes
        "Hyper-Local" to "हाइपर-लोकल",
        "Within 5 km • Same-day pickup" to "5 किमी के भीतर • उसी दिन पिकअप",
        "City-Wide" to "शहर-भर",
        "Within 40 km • Local courier" to "40 किमी के भीतर • स्थानीय कूरियर",
        "State-Level" to "राज्य-स्तर",
        "Within 500 km • Next-day road" to "500 किमी के भीतर • अगले दिन डिलीवरी",
        "National" to "पूरे देश में",
        "Pan-India • Insured air express" to "पूरे भारत में • बीमाकृत एक्सप्रेस",

        // Renter Studio & Owner Portal
        "Renter Studio" to "रेंटर स्टूडियो",
        "My Listed Assets" to "मेरी संपत्तियां",
        "Bookings & OTP" to "बुकिंग और ओटीपी",
        "Add New Rental Asset" to "नया सामान जोड़ें",
        "+ Add Item" to "+ नया आइटम",
        "Add Item" to "आइटम जोड़ें",
        "Item Title" to "आइटम का शीर्षक",
        "Category" to "श्रेणी",
        "Description" to "विवरण",
        "Daily Rate (₹)" to "दैनिक दर (₹)",
        "Daily Rate" to "दैनिक दर",
        "Security Deposit (₹)" to "सुरक्षा जमा (₹)",
        "Supported Delivery Scope" to "समर्थित डिलीवरी दायरा",
        "Upload Photos" to "तस्वीरें अपलोड करें",
        "Publish to Catalog" to "कैटलॉग में प्रकाशित करें",
        "Approve" to "स्वीकार करें",
        "Decline" to "अस्वीकार करें",
        "Verify Handover OTP" to "हैंडओवर ओटीपी सत्यापित करें",
        "Verify Return OTP" to "वापसी ओटीपी सत्यापित करें",
        "Edit Item" to "आइटम संपादित करें",
        "Delete Item" to "आइटम हटाएं",

        // Admin & Super Admin Screens
        "Admin Command Console" to "व्यवस्थापक कंसोल",
        "Root Master Console" to "रूट मास्टर कंसोल",
        "Audit Tracker" to "ऑडिट ट्रैकर",
        "KYC Verification" to "केवाईसी सत्यापन",
        "Disputes" to "विवाद",
        "Users" to "उपयोगकर्ता",
        "Catalog" to "कैटलॉग",
        "Approve KYC" to "केवाईसी स्वीकृत करें",
        "Reject KYC" to "केवाईसी अस्वीकार करें",
        "Ban User" to "उपयोगकर्ता को बैन करें",
        "Unban User" to "बैन हटाएं",
        "Resolve Dispute" to "विवाद सुलझाएं",

        // Settings Dialog
        "Settings & Profile" to "सेटिंग्स और प्रोफ़ाइल",
        "Theme Preference" to "थीम प्राथमिकता",
        "Language" to "भाषा",
        "Light Mode" to "लाइट मोड",
        "Dark Mode" to "डार्क मोड",
        "System Default" to "सिस्टम डिफ़ॉल्ट",
        "KYC Verification Status" to "केवाईसी सत्यापन स्थिति",
        "Verified" to "सत्यापित",
        "Not Submitted" to "जमा नहीं किया गया",
        "Pending Review" to "समीक्षाधीन",
        "Submit KYC Documents" to "केवाईसी दस्तावेज़ जमा करें",
        "Update Profile" to "प्रोफ़ाइल अपडेट करें",
        "Danger Zone" to "महत्वपूर्ण क्षेत्र",
        "Delete Account" to "खाता हटाएं",
        "Are you sure you want to delete your account?" to "क्या आप वाकई अपना खाता हटाना चाहते हैं?",
        "This action is permanent and cannot be undone." to "यह कार्रवाई स्थायी है और इसे पूर्ववत नहीं किया जा सकता है।",

        // Additional Taker & Checkout Strings
        "Out of Stock" to "स्टॉक उपलब्ध नहीं है",
        "Escrow Rental Checkout" to "एस्क्रो रेंटल चेकआउट",
        "Logistics & Return Delivery Partner" to "लॉजिस्टिक्स और रिटर्न डिलीवरी पार्टनर",
        "Cash on Delivery (COD) Enabled" to "कैश ऑन डिलीवरी (सीओडी) उपलब्ध",
        "Payment Mode" to "भुगतान विधि",
        "💵 Cash on Delivery (Pay at Handover)" to "💵 कैश ऑन डिलीवरी (हैंडओवर पर भुगतान)",
        "🛡️ Online Escrow" to "🛡️ ऑनलाइन एस्क्रो",
        "5% Escrow Damage Shield" to "5% एस्क्रो क्षति सुरक्षा",
        "100% Refundable Security Deposit" to "100% वापसी योग्य सुरक्षा जमा",
        "Total Payable on Delivery" to "डिलीवरी पर कुल देय",
        "Total Escrow Hold" to "कुल एस्क्रो होल्ड राशि",
        "Book with Cash on Delivery & Get OTP" to "कैश ऑन डिलीवरी से बुक करें और ओटीपी पाएं",
        "Pay Escrow & Generate Pickup OTP" to "एस्क्रो भुगतान करें और पिकअप ओटीपी पाएं",
        "Early Return Active" to "शीघ्र वापसी सक्रिय",
        "Ask for Recent Image of Item" to "सामान की ताज़ा फोटो मांगें",
        "Recent Asset Condition Photo" to "सामान की ताज़ा स्थिति की तस्वीर",
        "Tap to inspect current physical condition" to "वर्तमान स्थिति देखने के लिए टैप करें",
        "Recent condition photo requested from owner (Awaiting upload)" to "मालिक से ताज़ा फोटो का अनुरोध किया गया है (अपलोड की प्रतीक्षा है)",
        "Dual Verification Active" to "दोहरी सत्यापन सक्रिय",
        "The rental clock will strictly start upon verified physical handover." to "किराये का समय सत्यापित हैंडओवर के बाद ही शुरू होगा।",
        "OVERDUE • Return immediately to prevent additional late fees" to "विलंबित • अतिरिक्त विलंब शुल्क से बचने के लिए तुरंत वापस करें",
        "Share with owner or delivery driver at physical handover" to "शारीरिक हैंडओवर पर मालिक या कूरियर को बताएं",
        "Share when returning item to release deposit" to "जमा राशि रिफंड पाने के लिए वापसी के समय यह ओटीपी बताएं",
        "+ Extend" to "+ अवधि बढ़ाएं",
        "Return Early" to "शीघ्र वापसी",
        "Rental completed & deposit released." to "किराया पूर्ण हुआ और सुरक्षा जमा वापस कर दी गई।",
        "Write Review & Rate Item" to "समीक्षा लिखें और रेटिंग दें",
        "Owner unavailable" to "मालिक उपलब्ध नहीं है",
        "100% deposit refunded" to "100% सुरक्षा जमा रिफंड की गई",
        "Awaiting Dispatch" to "डिस्पैच की प्रतीक्षा",
        "Today" to "आज",
        "Standard" to "मानक",
        "Tracking" to "ट्रैकिंग",
        "Duration" to "अवधि",
        "Booked on" to "बुकिंग दिनांक",
        "Start" to "शुरू",
        "Due Date" to "नियत दिनांक",
        "Due" to "अंतिम दिनांक",
        "Remaining" to "शेष समय",
        "Escrow Protection Active" to "एस्क्रो सुरक्षा सक्रिय",
        "Secured" to "सुरक्षित",
        "Add Photo" to "फोटो जोड़ें",
        "Select Photo Source" to "फोटो स्रोत चुनें",
        "Take Photo with Camera" to "कैमरा से फोटो खींचें",
        "Capture clear photo using device camera" to "डिवाइस कैमरे से स्पष्ट फोटो लें",
        "Choose from Gallery" to "गैलरी से चुनें",
        "Choose photos from device gallery" to "डिवाइस गैलरी से तस्वीरें चुनें",
        "Choose multiple photos from device gallery" to "डिवाइस गैलरी से कई तस्वीरें चुनें",
        "Upload Asset Photos (Camera or Gallery)" to "सामान की तस्वीरें जोड़ें (कैमरा या गैलरी)",
        "Upload Photo (Camera or Gallery)" to "तस्वीर जोड़ें (कैमरा या गैलरी)",
        "Add Image (Camera or Gallery)" to "तस्वीर जोड़ें (कैमरा या गैलरी)",
        "Add Photos (Camera / Gallery)" to "तस्वीरें जोड़ें (कैमरा / गैलरी)",

        // Additional Renter, Admin & SuperAdmin Strings
        "List Asset" to "सामान लिस्ट करें",
        "List New Asset" to "नया सामान लिस्ट करें",
        "+ List Asset" to "+ नया सामान लिस्ट करें",
        "All Products" to "सभी उत्पाद",
        "Users & Moderation" to "उपयोगकर्ता और मॉडरेशन",
        "KYC Verifications" to "केवाईसी सत्यापन",
        "Dashboard" to "डैशबोर्ड",
        "Admins" to "व्यवस्थापक",
        "User Management" to "उपयोगकर्ता प्रबंधन",
        "Activities" to "गतिविधियां",
        "Master KYC" to "मास्टर केवाईसी",
        "Master Catalog" to "मास्टर कैटलॉग",
        "Orders & Escrow" to "ऑर्डर और एस्क्रो",
        "Re-KYC Verification Required" to "पुनः केवाईसी सत्यापन आवश्यक",
        "Switch to Light Mode" to "लाइट मोड पर स्विच करें",
        "Switch to Dark Mode" to "डार्क मोड पर स्विच करें",

        // Additional Settings Strings
        "RentSphere Settings" to "रेंटस्फ़ेयर सेटिंग्स",
        "Location" to "स्थान",
        "Change" to "बदलें",
        "Phone" to "फ़ोन",
        "Email" to "ईमेल",
        "Edit Profile & Add Details" to "प्रोफ़ाइल संपादित करें",
        "KYC Verified Member" to "केवाईसी सत्यापित सदस्य",
        "KYC Under Admin Review" to "केवाईसी समीक्षाधीन",
        "KYC Verification Rejected" to "केवाईसी सत्यापन अस्वीकृत",
        "KYC Verification Incomplete" to "केवाईसी सत्यापन अधूरा",
        "Complete Re-KYC Verification" to "पुनः केवाईसी सत्यापन पूरा करें",
        "Update KYC Submission" to "केवाईसी सबमिशन अपडेट करें",
        "Submit KYC Identity Proof" to "केवाईसी पहचान प्रमाण जमा करें",
        "Re-verify / Update ID" to "पुनः सत्यापित / आईडी अपडेट करें",
        "In-App Notification Alerts" to "ऐप सूचना अलर्ट",
        "Booking Requests & Escrow Alerts" to "बुकिंग अनुरोध और एस्क्रो अलर्ट",
        "Alert breakdown when item is booked or requested" to "सामान बुक होने या अनुरोध पर सूचना",
        "Booking Approval & Pickup OTP" to "बुकिंग स्वीकृति और पिकअप ओटीपी",
        "Handover OTP alert when booking is approved" to "बुकिंग स्वीकृत होने पर हैंडओवर ओटीपी अलर्ट",
        "Delivery & Return OTP Updates" to "डिलीवरी और रिटर्न ओटीपी अपडेट",
        "Handover delivery confirmation & return OTP alert" to "डिलीवरी पुष्टि और रिटर्न ओटीपी सूचना",
        "Decline & Refund Alerts" to "अस्वीकृति और रिफंड अलर्ट",
        "Instant alert when booking is declined & refunded" to "बुकिंग अस्वीकृत व रिफंड होने पर तत्काल अलर्ट",
        "Device Push Notifications" to "डिवाइस पुश नोटिफ़िकेशन",
        "Active & enabled on this Android device" to "इस एंड्रॉइड डिवाइस पर सक्रिय और सक्षम",
        "Permission needed for heads-up alerts" to "अलर्ट के लिए अनुमति आवश्यक",
        "Appearance" to "दिखावट",
        "System" to "सिस्टम",
        "Light" to "लाइट",
        "Dark" to "डार्क",
        "Sign Out of Account" to "खाते से लॉग आउट करें",
        "Deactivate / Delete My Account" to "मेरा खाता निष्क्रिय / हटाएं"
    )

    fun translate(text: String, lang: AppLanguage): String {
        if (lang == AppLanguage.ENGLISH) return text
        return HINDI_MAP[text.trim()] ?: text
    }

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
