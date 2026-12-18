package com.rentsphere.app.ui.auth

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.rentsphere.app.R
import com.rentsphere.app.data.model.UserRole
import com.rentsphere.app.data.repository.AuthRepository
import com.rentsphere.app.ui.common.AppLanguage
import com.rentsphere.app.ui.common.AppStrings
import com.rentsphere.app.ui.common.LocalAppLanguage
import com.rentsphere.app.ui.common.RentSphereLogo
import com.rentsphere.app.ui.common.TopBarLanguageToggle
import com.rentsphere.app.ui.common.tr
import com.rentsphere.app.ui.theme.SuccessGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AuthMode {
    LOGIN,
    REGISTER,
    PHONE_LOGIN
}

@Composable
fun AuthScreen(
    currentLanguage: AppLanguage = LocalAppLanguage.current,
    onLanguageChange: (AppLanguage) -> Unit = {},
    isLoading: Boolean,
    errorMessage: String?,
    superAdminExists: Boolean = false,
    onLogin: (identifier: String, password: String) -> Unit,
    onSignUp: (name: String, email: String, password: String, role: UserRole, city: String, state: String, phone: String) -> Unit,
    onSendEmailOtp: suspend (email: String) -> Result<String> = { Result.failure(Exception("Not implemented")) },
    onVerifyEmailOtp: suspend (email: String, otp: String) -> Result<Boolean> = { _, _ -> Result.failure(Exception("Not implemented")) },
    onSendPhoneOtp: suspend (phone: String) -> Result<String> = { Result.failure(Exception("Not implemented")) },
    onPhoneLogin: (phone: String, enteredOtp: String, name: String, role: UserRole, city: String, state: String) -> Unit = { _, _, _, _, _, _ -> },
    onGoogleIdTokenLogin: (idToken: String, displayName: String, role: UserRole, city: String, state: String) -> Unit = { _, _, _, _, _ -> },
    onBrowseAsGuest: (() -> Unit)? = null,
    guestPromptMessage: String? = null,
    onSuperAdminRegister: (name: String, email: String, password: String, securityPin: String) -> Unit = { _, _, _, _ -> },
    onSuperAdminLogin: (email: String, password: String, securityPin: String) -> Unit = { _, _, _ -> },
    onForgotPassword: (email: String) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var currentMode by remember { mutableStateOf(AuthMode.LOGIN) }

    // Login Form State
    var loginIdentifier by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var isLoginPasswordVisible by remember { mutableStateOf(false) }

    // Registration Form State
    var regFullName by remember { mutableStateOf("") }
    var regEmail by remember { mutableStateOf("") }
    var regPhone by remember { mutableStateOf("") }
    var regPassword by remember { mutableStateOf("") }
    var regConfirmPassword by remember { mutableStateOf("") }
    var isRegPasswordVisible by remember { mutableStateOf(false) }
    var isRegConfirmVisible by remember { mutableStateOf(false) }
    var regCity by remember { mutableStateOf("") }
    var regState by remember { mutableStateOf("") }
    var regRole by remember { mutableStateOf(UserRole.TAKER) }
    var regAcceptedTerms by remember { mutableStateOf(false) }
    var regPhoneOnlyMode by remember { mutableStateOf(false) }

    // Phone Auth State
    var phoneInput by remember { mutableStateOf("") }
    var phoneOtpInput by remember { mutableStateOf("") }
    var phoneNameInput by remember { mutableStateOf("") }
    var isPhoneOtpSent by remember { mutableStateOf(false) }
    var isSendingPhoneOtp by remember { mutableStateOf(false) }
    var phoneAuthError by remember { mutableStateOf<String?>(null) }
    var phoneResendCountdown by remember { mutableIntStateOf(0) }

    // Email OTP Registration Dialog State
    var showEmailOtpDialog by remember { mutableStateOf(false) }
    var emailOtpInput by remember { mutableStateOf("") }
    var emailOtpError by remember { mutableStateOf<String?>(null) }
    var isSendingEmailOtp by remember { mutableStateOf(false) }
    var emailResendCountdown by remember { mutableIntStateOf(0) }

    // Google Credential Manager State
    var isGoogleSignInRunning by remember { mutableStateOf(false) }
    var socialAuthError by remember { mutableStateOf<String?>(null) }

    // Dialog States
    var showForgotPasswordDialog by remember { mutableStateOf(false) }
    var forgotPasswordEmail by remember { mutableStateOf("") }
    var showTermsDialog by remember { mutableStateOf(false) }

    // Super Admin Terminal State
    var showSuperAdminPortal by remember { mutableStateOf(false) }
    var superAdminEmail by remember { mutableStateOf("") }
    var superAdminPassword by remember { mutableStateOf("") }
    var superAdminPin by remember { mutableStateOf("") }
    var superAdminPortalError by remember { mutableStateOf<String?>(null) }

    // Validation
    val isLoginIdentifierValid = remember(loginIdentifier) {
        AuthRepository.isValidEmail(loginIdentifier) || AuthRepository.isValidPhone(loginIdentifier)
    }
    val isLoginPasswordValid = remember(loginPassword) { loginPassword.isNotBlank() }

    val isRegEmailValid = remember(regEmail) { AuthRepository.isValidEmail(regEmail) }
    val isRegPhoneValid = remember(regPhone) { regPhone.isBlank() || AuthRepository.isValidPhone(regPhone) }
    val isRegPasswordValid = remember(regPassword) { regPassword.length >= 6 }
    val doPasswordsMatch = remember(regPassword, regConfirmPassword) {
        regPassword.isNotBlank() && regPassword == regConfirmPassword
    }

    // Timer Tickers for Cooldowns
    LaunchedEffect(phoneResendCountdown) {
        if (phoneResendCountdown > 0) {
            delay(1000L)
            phoneResendCountdown -= 1
        }
    }
    LaunchedEffect(emailResendCountdown) {
        if (emailResendCountdown > 0) {
            delay(1000L)
            emailResendCountdown -= 1
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(padding)
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // Top Header & Language Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TopBarLanguageToggle(
                        currentLanguage = currentLanguage,
                        onLanguageChange = onLanguageChange
                    )
                }

                Spacer(Modifier.height(10.dp))

                // RentSphere Branding & Logo
                var logoTapCount by remember { mutableIntStateOf(0) }
                RentSphereLogo(
                    modifier = Modifier.clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        logoTapCount++
                        if (logoTapCount >= 5) {
                            logoTapCount = 0
                            superAdminPortalError = null
                            showSuperAdminPortal = true
                        }
                    },
                    iconSize = 72.dp,
                    showText = true,
                    showTagline = true
                )

                Spacer(Modifier.height(18.dp))

                // Elevated Premium White Authentication Card with Hairline Border
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        // Top Mode Switcher (Sign In vs Create Account)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = currentMode == AuthMode.LOGIN || currentMode == AuthMode.PHONE_LOGIN,
                                onClick = { currentMode = AuthMode.LOGIN },
                                shape = SegmentedButtonDefaults.itemShape(0, 2)
                            ) {
                                Text(
                                    "Sign In".tr(currentLanguage),
                                    fontWeight = if (currentMode != AuthMode.REGISTER) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                            SegmentedButton(
                                selected = currentMode == AuthMode.REGISTER,
                                onClick = { currentMode = AuthMode.REGISTER },
                                shape = SegmentedButtonDefaults.itemShape(1, 2)
                            ) {
                                Text(
                                    "Create Account".tr(currentLanguage),
                                    fontWeight = if (currentMode == AuthMode.REGISTER) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        if (!guestPromptMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        guestPromptMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }

                        if (!socialAuthError.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                            ) {
                                Text(
                                    socialAuthError ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        // ==========================================
                        // 1. LOGIN SCREEN CONTENT
                        // ==========================================
                        AnimatedVisibility(
                            visible = currentMode == AuthMode.LOGIN,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    "Welcome Back".tr(currentLanguage),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Sign in to access your rentals, listings and security deposits.".tr(currentLanguage),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                // Email or Phone Input
                                OutlinedTextField(
                                    value = loginIdentifier,
                                    onValueChange = { loginIdentifier = it },
                                    label = { Text("Email or Mobile Number".tr(currentLanguage)) },
                                    placeholder = { Text("name@domain.com or +91 9876543210") },
                                    leadingIcon = {
                                        Icon(
                                            if (loginIdentifier.contains("@")) Icons.Rounded.Email else Icons.Rounded.PhoneAndroid,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = if (loginIdentifier.any { it.isDigit() } && !loginIdentifier.contains("@")) KeyboardType.Phone else KeyboardType.Email,
                                        imeAction = ImeAction.Next
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Password Input with Show/Hide Toggle
                                OutlinedTextField(
                                    value = loginPassword,
                                    onValueChange = { loginPassword = it },
                                    label = { Text("Password".tr(currentLanguage)) },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = { isLoginPasswordVisible = !isLoginPasswordVisible }) {
                                            Icon(
                                                imageVector = if (isLoginPasswordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (isLoginPasswordVisible) "Hide password" else "Show password"
                                            )
                                        }
                                    },
                                    visualTransformation = if (isLoginPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            focusManager.clearFocus()
                                            if (isLoginIdentifierValid && isLoginPasswordValid && !isLoading) {
                                                onLogin(loginIdentifier, loginPassword)
                                            }
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Forgot Password Link
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                    TextButton(
                                        onClick = {
                                            forgotPasswordEmail = if (loginIdentifier.contains("@")) loginIdentifier.trim() else ""
                                            showForgotPasswordDialog = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            "Forgot Password?".tr(currentLanguage),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                // Error Banner
                                if (errorMessage != null) {
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Rounded.ErrorOutline,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = errorMessage,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }

                                // Sign In Button
                                Button(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onLogin(loginIdentifier, loginPassword)
                                    },
                                    enabled = !isLoading && isLoginIdentifierValid && isLoginPasswordValid,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.5.dp
                                        )
                                    } else {
                                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Sign In".tr(currentLanguage), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                }

                                Spacer(Modifier.height(6.dp))

                                // Alternative Options Divider
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HorizontalDivider(modifier = Modifier.weight(1f))
                                    Text(
                                        if (currentLanguage == AppLanguage.HINDI) "  या इनके साथ जारी रखें  " else "  OR CONTINUE WITH  ",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider(modifier = Modifier.weight(1f))
                                }

                                // Social & Phone Sign-In Buttons
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                isGoogleSignInRunning = true
                                                socialAuthError = null
                                                try {
                                                    val credentialManager = CredentialManager.create(context)
                                                    val googleIdOption = GetGoogleIdOption.Builder()
                                                        .setFilterByAuthorizedAccounts(false)
                                                        .setServerClientId(context.getString(R.string.default_web_client_id))
                                                        .setAutoSelectEnabled(false)
                                                        .build()
                                                    val request = GetCredentialRequest.Builder()
                                                        .addCredentialOption(googleIdOption)
                                                        .build()
                                                    val response = credentialManager.getCredential(
                                                        context = context,
                                                        request = request
                                                    )
                                                    val cred = response.credential
                                                    if (cred is CustomCredential &&
                                                        cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                                    ) {
                                                        val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                                                        onGoogleIdTokenLogin(
                                                            googleCred.idToken,
                                                            googleCred.displayName ?: "",
                                                            UserRole.TAKER,
                                                            "",
                                                            ""
                                                        )
                                                    } else {
                                                        socialAuthError = "Unsupported credential type returned by Google."
                                                    }
                                                } catch (_: GetCredentialCancellationException) {
                                                    socialAuthError = "Google sign-in was cancelled."
                                                } catch (_: NoCredentialException) {
                                                    socialAuthError = "No Google account available on this device. Add a Google account or use Email / Phone OTP."
                                                } catch (e: Exception) {
                                                    socialAuthError = e.localizedMessage ?: "Google sign-in failed."
                                                } finally {
                                                    isGoogleSignInRunning = false
                                                }
                                            }
                                        },
                                        enabled = !isLoading && !isGoogleSignInRunning,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (isGoogleSignInRunning) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(
                                                Icons.Rounded.AccountCircle,
                                                contentDescription = "Google",
                                                tint = Color(0xFF4285F4),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text("Google", fontWeight = FontWeight.SemiBold)
                                    }

                                    OutlinedButton(
                                        onClick = { currentMode = AuthMode.PHONE_LOGIN },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Rounded.PhoneAndroid,
                                            contentDescription = "Phone OTP",
                                            tint = SuccessGreen,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (currentLanguage == AppLanguage.HINDI) "फ़ोन ओटीपी" else "Phone OTP", fontWeight = FontWeight.SemiBold)
                                    }
                                }

                                // Create Account Prompt
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (currentLanguage == AppLanguage.HINDI) "खाता नहीं है?" else "Don't have an account?",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(onClick = { currentMode = AuthMode.REGISTER }) {
                                        Text(
                                            "Create Account".tr(currentLanguage),
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }

                        // ==========================================
                        // 2. PHONE OTP LOGIN SCREEN CONTENT
                        // ==========================================
                        AnimatedVisibility(
                            visible = currentMode == AuthMode.PHONE_LOGIN,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { currentMode = AuthMode.LOGIN }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                    }
                                    Column {
                                        Text("Phone OTP Sign-In", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("Instant passwordless mobile authentication", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                OutlinedTextField(
                                    value = phoneInput,
                                    onValueChange = { phoneInput = it },
                                    label = { Text("10-Digit Mobile Number") },
                                    placeholder = { Text("e.g. 9876543210") },
                                    leadingIcon = { Icon(Icons.Rounded.Phone, null, tint = SuccessGreen) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (!isPhoneOtpSent) {
                                    Button(
                                        onClick = {
                                            coroutineScope.launch {
                                                isSendingPhoneOtp = true
                                                phoneAuthError = null
                                                onSendPhoneOtp(phoneInput)
                                                    .onSuccess {
                                                        isSendingPhoneOtp = false
                                                        isPhoneOtpSent = true
                                                        phoneResendCountdown = AuthRepository.OTP_COOLDOWN_SECONDS
                                                    }
                                                    .onFailure {
                                                        isSendingPhoneOtp = false
                                                        phoneAuthError = it.localizedMessage ?: "Failed to dispatch SMS OTP"
                                                    }
                                            }
                                        },
                                        enabled = phoneInput.filter { it.isDigit() }.length >= 10 && !isSendingPhoneOtp,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().height(50.dp)
                                    ) {
                                        if (isSendingPhoneOtp) {
                                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Send Verification OTP", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = phoneOtpInput,
                                        onValueChange = { if (it.length <= 6) phoneOtpInput = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Enter 6-Digit SMS Code") },
                                        placeholder = { Text("123456") },
                                        leadingIcon = { Icon(Icons.Rounded.Pin, null, tint = MaterialTheme.colorScheme.primary) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            if (phoneResendCountdown > 0) "Resend in ${phoneResendCountdown}s" else "Didn't receive code?",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        TextButton(
                                            onClick = {
                                                coroutineScope.launch {
                                                    phoneAuthError = null
                                                    onSendPhoneOtp(phoneInput)
                                                        .onSuccess {
                                                            phoneResendCountdown = AuthRepository.OTP_COOLDOWN_SECONDS
                                                        }
                                                        .onFailure { phoneAuthError = it.localizedMessage }
                                                }
                                            },
                                            enabled = phoneResendCountdown == 0
                                        ) {
                                            Text("Resend OTP", fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            onPhoneLogin(phoneInput, phoneOtpInput, phoneNameInput, UserRole.TAKER, "", "")
                                        },
                                        enabled = phoneOtpInput.length == 6 && !isLoading,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().height(50.dp)
                                    ) {
                                        if (isLoading) {
                                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        } else {
                                            Text("Verify & Continue", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                if (phoneAuthError != null) {
                                    Text(
                                        phoneAuthError ?: "",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        // ==========================================
                        // 3. REGISTRATION SCREEN CONTENT
                        // ==========================================
                        AnimatedVisibility(
                            visible = currentMode == AuthMode.REGISTER,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    "Create Account",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Join RentSphere's verified peer-to-peer equipment rental community.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                // Phone-only registration toggle
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = !regPhoneOnlyMode,
                                        onClick = { regPhoneOnlyMode = false },
                                        label = { Text("Email & Password") },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterChip(
                                        selected = regPhoneOnlyMode,
                                        onClick = { regPhoneOnlyMode = true },
                                        label = { Text("Phone Only") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // Full Name
                                OutlinedTextField(
                                    value = regFullName,
                                    onValueChange = { regFullName = it },
                                    label = { Text("Full Legal Name *") },
                                    leadingIcon = { Icon(Icons.Rounded.Badge, null, tint = MaterialTheme.colorScheme.primary) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (!regPhoneOnlyMode) {
                                    // Email Address
                                    OutlinedTextField(
                                        value = regEmail,
                                        onValueChange = { regEmail = it },
                                        label = { Text("Email Address *") },
                                        leadingIcon = { Icon(Icons.Rounded.Email, null, tint = MaterialTheme.colorScheme.primary) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Phone Number (Optional with Email)
                                    OutlinedTextField(
                                        value = regPhone,
                                        onValueChange = { regPhone = it },
                                        label = { Text("Mobile Number (Optional)") },
                                        placeholder = { Text("+91 9876543210") },
                                        leadingIcon = { Icon(Icons.Rounded.Phone, null) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Password
                                    OutlinedTextField(
                                        value = regPassword,
                                        onValueChange = { regPassword = it },
                                        label = { Text("Password (Min 6 Characters) *") },
                                        leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary) },
                                        trailingIcon = {
                                            IconButton(onClick = { isRegPasswordVisible = !isRegPasswordVisible }) {
                                                Icon(
                                                    if (isRegPasswordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = null
                                                )
                                            }
                                        },
                                        visualTransformation = if (isRegPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Confirm Password
                                    OutlinedTextField(
                                        value = regConfirmPassword,
                                        onValueChange = { regConfirmPassword = it },
                                        label = { Text("Confirm Password *") },
                                        leadingIcon = { Icon(Icons.Rounded.LockReset, null, tint = MaterialTheme.colorScheme.primary) },
                                        trailingIcon = {
                                            IconButton(onClick = { isRegConfirmVisible = !isRegConfirmVisible }) {
                                                Icon(
                                                    if (isRegConfirmVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = null
                                                )
                                            }
                                        },
                                        visualTransformation = if (isRegConfirmVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                        supportingText = {
                                            if (regConfirmPassword.isNotBlank() && !doPasswordsMatch) {
                                                Text("Passwords do not match", color = MaterialTheme.colorScheme.error)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    // Phone Number (Required for Phone Only)
                                    OutlinedTextField(
                                        value = regPhone,
                                        onValueChange = { regPhone = it },
                                        label = { Text("10-Digit Mobile Number *") },
                                        placeholder = { Text("9876543210") },
                                        leadingIcon = { Icon(Icons.Rounded.Phone, null, tint = SuccessGreen) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                // Role Selection (Single UID enables both Borrower & Owner)
                                Text(
                                    "Starting Workspace Mode (One account unlocks both):",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    RoleCard(
                                        title = "Borrower",
                                        subtitle = "Rent Gear • Switch Anytime",
                                        icon = Icons.Rounded.ShoppingBag,
                                        selected = regRole == UserRole.TAKER,
                                        onClick = { regRole = UserRole.TAKER },
                                        modifier = Modifier.weight(1f)
                                    )
                                    RoleCard(
                                        title = "Owner",
                                        subtitle = "List Assets • Switch Anytime",
                                        icon = Icons.Rounded.Storefront,
                                        selected = regRole == UserRole.RENTER,
                                        onClick = { regRole = UserRole.RENTER },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // Terms & Conditions Acceptance Checkbox
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { regAcceptedTerms = !regAcceptedTerms }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = regAcceptedTerms,
                                        onCheckedChange = { regAcceptedTerms = it }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "I agree to the RentSphere Terms of Service and Privacy Policy.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                // Submit Registration Button
                                val isRegSubmitEnabled = if (!regPhoneOnlyMode) {
                                    !isLoading && regFullName.isNotBlank() && isRegEmailValid && isRegPasswordValid && doPasswordsMatch && regAcceptedTerms
                                } else {
                                    !isLoading && regFullName.isNotBlank() && regPhone.filter { it.isDigit() }.length >= 10 && regAcceptedTerms
                                }

                                Button(
                                    onClick = {
                                        focusManager.clearFocus()
                                        if (regPhoneOnlyMode) {
                                            phoneInput = regPhone
                                            phoneNameInput = regFullName
                                            currentMode = AuthMode.PHONE_LOGIN
                                            coroutineScope.launch {
                                                isSendingPhoneOtp = true
                                                phoneAuthError = null
                                                onSendPhoneOtp(regPhone)
                                                    .onSuccess {
                                                        isSendingPhoneOtp = false
                                                        isPhoneOtpSent = true
                                                        phoneResendCountdown = AuthRepository.OTP_COOLDOWN_SECONDS
                                                    }
                                                    .onFailure {
                                                        isSendingPhoneOtp = false
                                                        phoneAuthError = it.localizedMessage
                                                    }
                                            }
                                        } else {
                                            // Trigger Email Verification OTP
                                            coroutineScope.launch {
                                                isSendingEmailOtp = true
                                                emailOtpError = null
                                                onSendEmailOtp(regEmail)
                                                    .onSuccess {
                                                        isSendingEmailOtp = false
                                                        emailOtpInput = ""
                                                        emailResendCountdown = AuthRepository.OTP_COOLDOWN_SECONDS
                                                        showEmailOtpDialog = true
                                                    }
                                                    .onFailure {
                                                        isSendingEmailOtp = false
                                                        emailOtpError = it.localizedMessage
                                                        showEmailOtpDialog = true
                                                    }
                                            }
                                        }
                                    },
                                    enabled = isRegSubmitEnabled,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth().height(52.dp)
                                ) {
                                    if (isLoading || isSendingEmailOtp) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (regPhoneOnlyMode) "Verify Phone & Register" else "Verify Email & Register",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                    }
                                }

                                // Back to Sign In Link
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Already have an account?", style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { currentMode = AuthMode.LOGIN }) {
                                        Text("Sign In", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                if (onBrowseAsGuest != null) {
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = onBrowseAsGuest,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Browse Approved Listings as Guest", fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Footer Links: Terms of Service & Privacy Policy
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showTermsDialog = true }) {
                        Text(
                            "Terms of Service & Privacy Policy",
                            style = MaterialTheme.typography.labelSmall,
                            textDecoration = TextDecoration.Underline,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Escrow & Security Trust Badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "100% Refundable Escrow Shield • OTP Physical Handover",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // =========================================================================
    // 1. EMAIL VERIFICATION OTP MODAL DIALOG
    // =========================================================================
    if (showEmailOtpDialog) {
        var isVerifying by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showEmailOtpDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MarkEmailRead, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Verify Email Address", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "We dispatched a 6-digit verification code to $regEmail. Enter it below to activate your account:",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    OutlinedTextField(
                        value = emailOtpInput,
                        onValueChange = { if (it.length <= 6) emailOtpInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("6-Digit OTP Code") },
                        placeholder = { Text("e.g. 123456") },
                        leadingIcon = { Icon(Icons.Rounded.Pin, null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (emailOtpError != null) {
                        Text(emailOtpError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (emailResendCountdown > 0) "Resend code in ${emailResendCountdown}s" else "Didn't receive code?",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = {
                                coroutineScope.launch {
                                    emailOtpError = null
                                    onSendEmailOtp(regEmail)
                                        .onSuccess {
                                            emailResendCountdown = AuthRepository.OTP_COOLDOWN_SECONDS
                                            emailOtpError = "Fresh verification code sent!"
                                        }
                                        .onFailure { emailOtpError = it.localizedMessage }
                                }
                            },
                            enabled = emailResendCountdown == 0
                        ) {
                            Text("Resend Code", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch {
                            isVerifying = true
                            emailOtpError = null
                            onVerifyEmailOtp(regEmail, emailOtpInput)
                                .onSuccess {
                                    isVerifying = false
                                    showEmailOtpDialog = false
                                    onSignUp(regFullName, regEmail, regPassword, regRole, regCity, regState, regPhone)
                                }
                                .onFailure {
                                    isVerifying = false
                                    emailOtpError = it.localizedMessage ?: "Invalid verification code"
                                }
                        }
                    },
                    enabled = emailOtpInput.length == 6 && !isVerifying
                ) {
                    if (isVerifying) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Confirm & Create Account")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmailOtpDialog = false }) { Text("Cancel") }
            }
        )
    }

    // =========================================================================
    // 2. TERMS & PRIVACY POLICY DIALOG
    // =========================================================================
    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Gavel, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("RentSphere Platform Policies", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("1. Escrow Protection & Security Deposits", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "All security deposits are held in 100% protected escrow. Deposits are strictly excluded from platform commissions and returned immediately upon verified return receipt.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Text("2. Physical Handover Verification", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "The rental clock starts exclusively after physical handover dual verification (independent QR challenge + separate hashed OTP). Rental clocks stop strictly upon return receipt.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Text("3. Condition & Fair Wear Policy", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Normal wear and tear incurs zero damage deduction. Any claim for damages requires verified photographic proof submitted during return inspection.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Text("4. Identity & Privacy", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Passkeys, OTPs, and passwords are never exposed or stored in plaintext. Administrative privileges are strictly backend-enforced via Firebase custom claims.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTermsDialog = false }) { Text("Close") }
            }
        )
    }

    // =========================================================================
    // 4. SUPER ADMIN ROOT MASTER SECURITY GATEWAY
    // =========================================================================
    if (showSuperAdminPortal) {
        AlertDialog(
            onDismissRequest = { showSuperAdminPortal = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Admin Security Gateway", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text("Privileged Administrator Authentication", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Strict Security Enforced: Requires Firebase Auth, verified custom claims, active status, and TOTP MFA.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                    OutlinedTextField(
                        value = superAdminEmail,
                        onValueChange = { superAdminEmail = it },
                        label = { Text("Administrator Email") },
                        leadingIcon = { Icon(Icons.Rounded.Email, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = superAdminPassword,
                        onValueChange = { superAdminPassword = it },
                        label = { Text("Password") },
                        leadingIcon = { Icon(Icons.Rounded.Key, null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = superAdminPin,
                        onValueChange = { superAdminPin = it },
                        label = { Text("TOTP MFA Code (Authenticator App)") },
                        placeholder = { Text("e.g. 123456") },
                        leadingIcon = { Icon(Icons.Rounded.LockClock, null, tint = MaterialTheme.colorScheme.tertiary) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!superAdminExists) {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Notice: Initial Super Admin account must be established via the trusted backend bootstrap tool before first login.",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (superAdminPortalError != null) {
                        Text(superAdminPortalError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (superAdminEmail.isBlank() || !superAdminEmail.contains("@")) {
                            superAdminPortalError = "Please enter a valid administrator email address."
                            return@Button
                        }
                        if (superAdminPassword.isBlank()) {
                            superAdminPortalError = "Password cannot be empty."
                            return@Button
                        }
                        showSuperAdminPortal = false
                        onSuperAdminLogin(superAdminEmail, superAdminPassword, superAdminPin)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    Text("Verify & Authenticate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSuperAdminPortal = false }) { Text("Cancel") }
            }
        )
    }

    // =========================================================================
    // 5. FORGOT PASSWORD DIALOG
    // =========================================================================
    if (showForgotPasswordDialog) {
        var resetSent by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showForgotPasswordDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LockReset, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Reset Password", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column {
                    if (resetSent) {
                        Text(
                            "If an account exists for $forgotPasswordEmail, a password recovery link has been dispatched to your inbox.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            "Enter your account email to receive a password recovery link:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = forgotPasswordEmail,
                            onValueChange = { forgotPasswordEmail = it },
                            label = { Text("Account Email") },
                            leadingIcon = { Icon(Icons.Rounded.Email, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                if (resetSent) {
                    TextButton(onClick = { showForgotPasswordDialog = false }) { Text("Done") }
                } else {
                    Button(
                        onClick = {
                            onForgotPassword(forgotPasswordEmail)
                            resetSent = true
                        },
                        enabled = AuthRepository.isValidEmail(forgotPasswordEmail)
                    ) {
                        Text("Send Link")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgotPasswordDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun RoleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ),
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                title,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
