package com.rentsphere.app.ui.common

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rentsphere.app.data.model.UserProfile
import com.rentsphere.app.data.model.UserRole

/**
 * Prominent post-login Borrower <-> Owner workspace switcher displayed on both
 * Borrower Home and Owner Studio for every authenticated non-admin user.
 * If the target role is not yet activated on the user's account, opens a 1-step
 * activation dialog so any user can create/enable both roles on the same login.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceRoleSwitcherBar(
    user: UserProfile,
    onSwitchRole: (UserRole) -> Unit,
    onActivateRoleWithDetails: ((targetRole: UserRole, city: String, state: String, pinCode: String, address: String) -> Unit)? = null,
    isSwitching: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (user.isGuest || user.isAdminOrSuper) return

    var pendingActivationRole by remember { mutableStateOf<UserRole?>(null) }
    val activeRole = user.effectiveRole

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val borrowerSelected = activeRole == UserRole.TAKER
                Surface(
                    onClick = {
                        if (!isSwitching && !borrowerSelected) {
                            if (user.borrowerEnabled) {
                                onSwitchRole(UserRole.TAKER)
                            } else {
                                pendingActivationRole = UserRole.TAKER
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = if (borrowerSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = if (borrowerSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.ShoppingBag,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (user.borrowerEnabled) "Borrower" else "Create Borrower",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (borrowerSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                val ownerSelected = activeRole == UserRole.RENTER
                Surface(
                    onClick = {
                        if (!isSwitching && !ownerSelected) {
                            if (user.renterEnabled) {
                                onSwitchRole(UserRole.RENTER)
                            } else {
                                pendingActivationRole = UserRole.RENTER
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = if (ownerSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = if (ownerSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.Storefront,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (user.renterEnabled) "Owner Studio" else "Become Owner",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (ownerSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            if (isSwitching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }

    val roleToActivate = pendingActivationRole
    if (roleToActivate != null) {
        ActivateRoleProfileDialog(
            user = user,
            targetRole = roleToActivate,
            onDismiss = { pendingActivationRole = null },
            onConfirm = { city, state, pinCode, address ->
                pendingActivationRole = null
                if (onActivateRoleWithDetails != null) {
                    onActivateRoleWithDetails(roleToActivate, city, state, pinCode, address)
                } else {
                    onSwitchRole(roleToActivate)
                }
            }
        )
    }
}

@Composable
fun ActivateRoleProfileDialog(
    user: UserProfile,
    targetRole: UserRole,
    onDismiss: () -> Unit,
    onConfirm: (city: String, state: String, pinCode: String, address: String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        text = {
            ActivateRoleProfileContent(
                user = user,
                targetRole = targetRole,
                onDismiss = onDismiss,
                onConfirm = onConfirm
            )
        }
    )
}

@Composable
fun ActivateRoleProfileContent(
    user: UserProfile,
    targetRole: UserRole,
    onDismiss: () -> Unit,
    onConfirm: (city: String, state: String, pinCode: String, address: String) -> Unit
) {
    val isActivatingOwner = targetRole == UserRole.RENTER
    var city by remember(user.uid) { mutableStateOf(user.city) }
    var state by remember(user.uid) { mutableStateOf(user.state) }
    var pinCode by remember(user.uid) { mutableStateOf(user.pinCode) }
    var address by remember(user.uid) { mutableStateOf(user.address) }

    val pinValid = pinCode.isBlank() || pinCode.trim().matches(Regex("^[1-9][0-9]{5}$"))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (isActivatingOwner) Icons.Rounded.Storefront else Icons.Rounded.ShoppingBag,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                if (isActivatingOwner) "Activate Owner Profile" else "Activate Borrower Profile",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            if (isActivatingOwner) {
                "Enable Owner Studio on your existing RentSphere account to list equipment, manage inventory, and track earnings — no second account needed."
            } else {
                "Enable Borrower mode on your existing RentSphere account to browse, add items to cart, and book rentals anytime."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "Same login (${user.effectiveEmail.ifBlank { user.effectivePhone }})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        OutlinedTextField(
            value = city,
            onValueChange = { city = it },
            label = { Text("City") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state,
            onValueChange = { state = it },
            label = { Text("State") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = pinCode,
            onValueChange = { pinCode = it.filter { ch -> ch.isDigit() }.take(6) },
            label = { Text("6-Digit PIN Code (Optional)") },
            isError = !pinValid,
            supportingText = if (!pinValid) {
                { Text("Enter a valid 6-digit Indian PIN code") }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text(if (isActivatingOwner) "Pickup / Business Address" else "Delivery Address") },
            maxLines = 2,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = pinValid,
                onClick = { onConfirm(city.trim(), state.trim(), pinCode.trim(), address.trim()) }
            ) {
                Text(if (isActivatingOwner) "Activate & Open Studio" else "Activate & Browse")
            }
        }
    }
}
