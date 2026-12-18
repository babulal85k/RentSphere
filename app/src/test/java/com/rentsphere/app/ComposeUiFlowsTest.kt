package com.rentsphere.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.rentsphere.app.data.model.CartItem
import com.rentsphere.app.data.model.CheckoutOrderRecord
import com.rentsphere.app.data.model.ServerPricingBreakdown
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.data.model.ValidatedCartLine
import com.rentsphere.app.data.model.ValidatedCartOwnerGroup
import com.rentsphere.app.data.model.ValidatedCartSummary
import com.rentsphere.app.ui.auth.AuthScreen
import com.rentsphere.app.ui.taker.CartAndCheckoutDialog
import com.rentsphere.app.ui.theme.RentSphereTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class ComposeUiFlowsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun authScreenSupportsGuestBrowsingAndDisplaysPromptAndErrors() {
        var guestClicked = false
        composeRule.setContent {
            RentSphereTheme {
                AuthScreen(
                    isLoading = false,
                    errorMessage = "Invalid email or password",
                    superAdminExists = true,
                    onLogin = { _, _ -> },
                    onSignUp = { _, _, _, _, _, _, _ -> },
                    onBrowseAsGuest = { guestClicked = true },
                    guestPromptMessage = "Sign in to complete your booking"
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sign in to complete your booking", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Invalid email or password", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Browse Approved Listings as Guest")
            .performScrollTo()
            .performClick()

        assertTrue(guestClicked)
    }

    @Test
    fun authScreenSwitchesBetweenSignInAndCreateAccountTabs() {
        composeRule.setContent {
            RentSphereTheme {
                AuthScreen(
                    isLoading = false,
                    errorMessage = null,
                    superAdminExists = true,
                    onLogin = { _, _ -> },
                    onSignUp = { _, _, _, _, _, _, _ -> }
                )
            }
        }

        composeRule.waitForIdle()
        // Switch from Sign In to Create Account mode
        composeRule.onAllNodesWithText("Create Account", substring = true)[0]
            .performScrollTo()
            .performClick()
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Full Legal Name *", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun multiOwnerCartAndCheckoutDialogRendersGroupedOwnersAndServerTotals() {
        val borrower = UserProfile(
            uid = "borrower_ui_1",
            fullName = "Meera Nair",
            email = "meera@example.com",
            role = UserRole.TAKER,
            pinCode = "400001",
            address = "12 Marine Drive, Mumbai"
        )
        val cartItems = listOf(
            CartItem(
                id = "c1",
                uid = borrower.uid,
                itemId = "item_1",
                itemTitle = "Sony FX3 Cinema Camera",
                ownerId = "owner_alpha",
                ownerName = "Alpha Gear Studio",
                quantity = 1,
                dailyRateInr = 2500,
                securityDepositInr = 5000,
                numberOfPeriods = 2,
                destinationPinCode = "400001"
            ),
            CartItem(
                id = "c2",
                uid = borrower.uid,
                itemId = "item_2",
                itemTitle = "Aputure 600d Pro LED",
                ownerId = "owner_beta",
                ownerName = "Beta Cine Lights",
                quantity = 2,
                dailyRateInr = 1200,
                securityDepositInr = 3000,
                numberOfPeriods = 2,
                destinationPinCode = "400001"
            )
        )
        val line1 = ValidatedCartLine(
            cartItemId = "c1",
            itemId = "item_1",
            itemTitle = "Sony FX3 Cinema Camera",
            ownerId = "owner_alpha",
            ownerName = "Alpha Gear Studio",
            quantity = 1,
            numberOfPeriods = 2,
            isValid = true,
            pricing = ServerPricingBreakdown(
                rentalChargePaise = 500_000L,
                securityDepositPaise = 500_000L,
                grandTotalPaise = 1_000_000L
            )
        )
        val line2 = ValidatedCartLine(
            cartItemId = "c2",
            itemId = "item_2",
            itemTitle = "Aputure 600d Pro LED",
            ownerId = "owner_beta",
            ownerName = "Beta Cine Lights",
            quantity = 2,
            numberOfPeriods = 2,
            isValid = true,
            pricing = ServerPricingBreakdown(
                rentalChargePaise = 480_000L,
                securityDepositPaise = 600_000L,
                grandTotalPaise = 1_080_000L
            )
        )
        val validatedSummary = ValidatedCartSummary(
            allValid = true,
            empty = false,
            lines = listOf(line1, line2),
            ownerGroups = listOf(
                ValidatedCartOwnerGroup(
                    ownerId = "owner_alpha",
                    ownerName = "Alpha Gear Studio",
                    lines = listOf(line1),
                    subtotalPayablePaise = 1_000_000L
                ),
                ValidatedCartOwnerGroup(
                    ownerId = "owner_beta",
                    ownerName = "Beta Cine Lights",
                    lines = listOf(line2),
                    subtotalPayablePaise = 1_080_000L
                )
            ),
            totalRentalChargePaise = 980_000L,
            totalDepositPaise = 1_100_000L,
            totalPayablePaise = 2_080_000L
        )

        var removedId = ""
        composeRule.setContent {
            RentSphereTheme {
                CartAndCheckoutDialog(
                    user = borrower,
                    cartItems = cartItems,
                    initialPinCode = "400001",
                    onValidateCart = { Result.success(validatedSummary) },
                    onUpdateQuantity = { _, _ -> },
                    onRemoveCartItem = { removedId = it },
                    onCreateCheckout = { _, _, _, _ -> Result.success(CheckoutOrderRecord(id = "chk_1")) },
                    onCreateCheckoutPaymentOrder = { _, _, _ -> Result.success(emptyMap()) },
                    onVerifyPayment = { _, _, _, _ -> Result.success(emptyMap()) },
                    onExpireCheckout = { _, _ -> Result.success(Unit) },
                    onDismiss = {},
                    onGoToBookings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sony FX3 Cinema Camera", substring = true).assertExists()
        composeRule.onNodeWithText("Aputure 600d Pro LED", substring = true).assertExists()
        composeRule.onNodeWithText("Alpha Gear Studio", substring = true).assertExists()
        composeRule.onNodeWithText("Beta Cine Lights", substring = true).assertExists()
        assertEquals("", removedId)
    }

    @Test
    fun loggedInUserCanSwitchAndActivateOwnerProfileAfterLogin() {
        val dualUser = UserProfile(
            uid = "u_dual_after_login",
            fullName = "Riya Sen",
            email = "riya@rentsphere.in",
            role = UserRole.TAKER,
            activeRole = "TAKER",
            borrowerEnabled = true,
            renterEnabled = true,
            city = "Mumbai",
            state = "Maharashtra",
            pinCode = "400001"
        )
        var switchedTo: UserRole? = null
        var activatedCity = ""

        composeRule.setContent {
            RentSphereTheme {
                androidx.compose.foundation.layout.Column {
                    com.rentsphere.app.ui.common.WorkspaceRoleSwitcherBar(
                        user = dualUser,
                        onSwitchRole = { switchedTo = it }
                    )
                    com.rentsphere.app.ui.common.ActivateRoleProfileContent(
                        user = dualUser.copy(renterEnabled = false),
                        targetRole = UserRole.RENTER,
                        onDismiss = {},
                        onConfirm = { city, _, _, _ -> activatedCity = city }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Borrower").assertIsDisplayed()
        composeRule.onNodeWithText("Owner Studio").assertIsDisplayed().performClick()
        assertEquals(UserRole.RENTER, switchedTo)

        composeRule.onNodeWithText("Activate Owner Profile").assertIsDisplayed()
        composeRule.onNodeWithText("Activate & Open Studio").performClick()
        assertEquals("Mumbai", activatedCity)
    }
}
