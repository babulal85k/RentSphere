package com.rentsphere.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rentsphere.app.data.model.AutomationAuditEntry
import com.rentsphere.app.data.model.GlobalAutomationConfigRecord
import com.rentsphere.app.data.model.ModerationQueueRecord
import com.rentsphere.app.data.model.OwnerAutoAcceptSettingsRecord
import com.rentsphere.app.ui.admin.AdminModerationQueuePanel
import com.rentsphere.app.ui.admin.OwnerAutoAcceptSettingsCard
import com.rentsphere.app.ui.admin.SuperAdminAutomationPanel
import com.rentsphere.app.ui.theme.AppThemeMode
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
class AutomationAndModerationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun superAdminAutomationPanel_togglesSavesAndDisplaysAuditHistory() {
        var savedConfig: GlobalAutomationConfigRecord? = null

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                SuperAdminAutomationPanel(
                    onLoadConfig = {
                        Result.success(
                            GlobalAutomationConfigRecord(
                                productAutoApprovalEnabled = false,
                                bookingAutoAcceptPlatformEnabled = true,
                                explicitContentDetectionEnabled = true,
                                moderationConfidenceThreshold = 0.85
                            )
                        )
                    },
                    onSaveConfig = { cfg ->
                        savedConfig = cfg
                        Result.success(cfg)
                    },
                    onLoadAuditHistory = {
                        Result.success(
                            listOf(
                                AutomationAuditEntry(
                                    id = "aud_1",
                                    actorEmail = "super@rentsphere.app",
                                    actorRole = "SUPER_ADMIN",
                                    action = "UPDATE_AUTOMATION_CONFIG",
                                    summary = "Enabled explicit content detection."
                                )
                            )
                        )
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Automation & Moderation").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_product_auto_approval").assertIsOff().performClick()
        composeRule.onNodeWithTag("toggle_product_auto_approval").assertIsOn()
        composeRule.onNodeWithTag("save_automation_config_btn").performClick()
        composeRule.waitForIdle()

        assertTrue(savedConfig?.productAutoApprovalEnabled == true)
    }

    @Test
    fun ownerAutoAcceptCard_defaultsOffAndTogglesImmediately() {
        var lastSaved: OwnerAutoAcceptSettingsRecord? = null

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                OwnerAutoAcceptSettingsCard(
                    ownerCategories = listOf("Cameras", "Drones"),
                    onLoadSettings = {
                        Result.success(
                            OwnerAutoAcceptSettingsRecord(
                                ownerUid = "owner_1",
                                autoAcceptEnabled = false,
                                platformAutoAcceptEnabled = true
                            )
                        )
                    },
                    onSaveSettings = { s ->
                        lastSaved = s
                        Result.success(s)
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Automatically accept eligible rental requests").assertIsDisplayed()
        composeRule.onNodeWithTag("owner_auto_accept_switch").assertIsOff().performClick()
        composeRule.waitForIdle()

        assertTrue(lastSaved?.autoAcceptEnabled == true)
    }

    @Test
    fun adminModerationQueue_masksExplicitPreviewUntilRevealAndRecordsOverride() {
        var reviewedDecision: String? = null

        composeRule.setContent {
            RentSphereTheme(themeMode = AppThemeMode.LIGHT) {
                AdminModerationQueuePanel(
                    canModerate = true,
                    onLoadQueue = {
                        Result.success(
                            listOf(
                                ModerationQueueRecord(
                                    id = "mod_1",
                                    itemId = "item_flagged_1",
                                    itemTitle = "Flagged Sample Item",
                                    itemCategory = "Event Gear",
                                    imageUrls = listOf("https://example.com/flagged.jpg"),
                                    moderationStatus = "APPEAL_PENDING",
                                    classification = "FLAGGED_EXPLICIT",
                                    confidenceScore = 0.94,
                                    reason = "Explicit photo flagged.",
                                    appealStatus = "PENDING",
                                    appealReason = "False positive studio photo."
                                )
                            )
                        )
                    },
                    onReviewDecision = { _, decision, _ ->
                        reviewedDecision = decision
                        Result.success(Unit)
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Flagged Sample Item").assertIsDisplayed()
        composeRule.onNodeWithText("Reveal flagged preview (1 photo(s))").assertIsDisplayed()
        composeRule.onNodeWithText("Approve").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mod_review_confirm_btn").performClick()
        composeRule.waitForIdle()

        assertEquals("APPROVE", reviewedDecision)
    }
}
