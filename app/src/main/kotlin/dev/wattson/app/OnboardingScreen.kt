package dev.wattson.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wattson.login.EcoFlowLoginClient
import dev.wattson.login.LoginResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which top-level pane the onboarding flow is showing. */
private enum class OnboardingPane {
    LoginForm,
    UserIdFallback,
    PermissionRationale,
}

/**
 * Full onboarding flow per the returned design (docs/design/UI/onboarding-login.html):
 * login form (frames 01-03), User ID fallback (frame 04), permission rationale
 * (frame 05). Calls [onOnboarded] after the user taps Continue on frame 05, at
 * which point the caller requests runtime permissions and starts the service.
 */
@Composable
fun OnboardingScreen(
    userIdStore: UserIdStore,
    onOnboarded: () -> Unit,
) {
    val colors = LocalWattsonColors.current
    var currentPane by rememberSaveable { mutableStateOf(OnboardingPane.LoginForm) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AnimatedContent(
            targetState = currentPane,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "onboarding-pane",
        ) { pane ->
            when (pane) {
                OnboardingPane.LoginForm -> LoginFormPane(
                    colors = colors,
                    onLoginSuccess = { userId ->
                        userIdStore.save(userId)
                        currentPane = OnboardingPane.PermissionRationale
                    },
                    onSwitchToUserIdFallback = { currentPane = OnboardingPane.UserIdFallback },
                )
                OnboardingPane.UserIdFallback -> UserIdFallbackPane(
                    colors = colors,
                    onSaved = { userId ->
                        userIdStore.save(userId)
                        currentPane = OnboardingPane.PermissionRationale
                    },
                    onBack = { currentPane = OnboardingPane.LoginForm },
                )
                OnboardingPane.PermissionRationale -> PermissionRationalePane(
                    colors = colors,
                    onContinue = onOnboarded,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Frames 01 / 02 / 03: login form (ready, busy, error)
// ---------------------------------------------------------------------------

private sealed interface LoginFormState {
    data object Ready : LoginFormState
    data object Loading : LoginFormState
    data class Error(val message: String) : LoginFormState
}

@Composable
private fun LoginFormPane(
    colors: WattsonColors,
    onLoginSuccess: (userId: String) -> Unit,
    onSwitchToUserIdFallback: () -> Unit,
) {
    // Composition-scoped on purpose, and a known v1 trade-off: rotating mid-login
    // cancels the in-flight call and resets the form to Ready, so the user re-taps.
    // A once-per-install screen does not earn ViewModel machinery for that edge;
    // revisit if on-device testing shows it biting.
    val coroutineScope = rememberCoroutineScope()

    // Plain remember on purpose: credentials and transient form state must never be
    // written into the saved-instance-state Bundle (rememberSaveable would persist
    // the password in plain text across process death).
    var emailOrPhone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var formState by remember { mutableStateOf<LoginFormState>(LoginFormState.Ready) }

    val isLoading = formState is LoginFormState.Loading
    val loginEnabled = emailOrPhone.isNotBlank() && password.isNotBlank() && !isLoading

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        AppMark(colors = colors)

        Text(
            text = "Your EcoFlow gear, live over Bluetooth. No cloud, no signal needed.",
            color = colors.muted,
            fontSize = 14.sp,
            lineHeight = 21.7.sp,
            modifier = Modifier.padding(top = 14.dp, bottom = 28.dp, end = 48.dp),
        )

        WattsonInputField(
            label = "Email or phone",
            value = emailOrPhone,
            onValueChange = { emailOrPhone = it },
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            placeholder = "you@camper.life",
            colors = colors,
            // Autofill: lets password managers (Bitwarden etc.) recognize this as a
            // login form; without content types Compose exposes nothing to autofill.
            contentType = ContentType.EmailAddress + ContentType.Username,
        )

        Spacer(modifier = Modifier.height(14.dp))

        WattsonPasswordField(
            label = "Password",
            value = password,
            onValueChange = { password = it },
            enabled = !isLoading,
            passwordVisible = passwordVisible,
            onTogglePasswordVisible = { passwordVisible = !passwordVisible },
            colors = colors,
        )

        Spacer(modifier = Modifier.height(14.dp))

        (formState as? LoginFormState.Error)?.let { errorState ->
            ErrorNote(message = errorState.message, colors = colors)
            Spacer(modifier = Modifier.height(14.dp))
        }

        PrimaryButton(
            text = when {
                isLoading -> "Logging in to EcoFlow..."
                formState is LoginFormState.Error -> "Try again"
                else -> "Log in"
            },
            onClick = {
                coroutineScope.launch {
                    formState = LoginFormState.Loading
                    val result = withContext(Dispatchers.IO) {
                        EcoFlowLoginClient(HttpJsonPoster::post)
                            .login(emailOrPhone.trim(), password)
                    }
                    when (result) {
                        is LoginResult.Success -> onLoginSuccess(result.userId)
                        is LoginResult.Failure -> formState = LoginFormState.Error(result.reason)
                    }
                }
            },
            enabled = loginEnabled,
            loading = isLoading,
            colors = colors,
        )

        Text(
            text = if (isLoading) {
                // Deliberate copy deviation from the design's "api.ecoflow.com": the
                // client tries the EU host first, so the literal hostname would lie.
                "Contacting EcoFlow · fetching User ID..."
            } else {
                "Signed in once. We fetch your account User ID, then forget your credentials. " +
                    "Everything after this lives on this phone, fully offline."
            },
            color = colors.muted,
            fontSize = 12.5.sp,
            lineHeight = 19.4.sp,
            modifier = Modifier.padding(top = 14.dp),
        )

        Spacer(modifier = Modifier.weight(1f))

        AltPathRow(
            enabled = !isLoading,
            onClick = onSwitchToUserIdFallback,
            colors = colors,
        )

        FooterLine(colors = colors)

        Spacer(modifier = Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Frame 04: User ID fallback
// ---------------------------------------------------------------------------

@Composable
private fun UserIdFallbackPane(
    colors: WattsonColors,
    onSaved: (userId: String) -> Unit,
    onBack: () -> Unit,
) {
    // Plain remember on purpose: the User ID is an account identifier and stays
    // out of the saved-instance-state Bundle; UserIdStore is its encrypted home.
    var userId by remember { mutableStateOf("") }
    val saveEnabled = userId.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        TextButton(
            onClick = onBack,
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(
                // The leading arrow matches the design's back affordance glyph.
                text = "← Back to login",
                color = colors.muted,
                fontFamily = WattsonMono,
                fontSize = 11.sp,
                letterSpacing = 0.14.sp,
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = "Paste your User ID",
            color = colors.foregroundStrong,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.33).sp,
        )

        Text(
            text = "For when you already have the ID from somewhere else, or when the EcoFlow " +
                "login API isn't reachable. We use it to derive the device pairing key on this phone.",
            color = colors.muted,
            fontSize = 13.5.sp,
            lineHeight = 20.9.sp,
            modifier = Modifier.padding(top = 12.dp, bottom = 24.dp, end = 32.dp),
        )

        WattsonInputField(
            label = "EcoFlow User ID",
            value = userId,
            onValueChange = { userId = it },
            enabled = true,
            placeholder = "1234567890123456789",
            colors = colors,
        )

        Spacer(modifier = Modifier.height(14.dp))

        PrimaryButton(
            text = "Save User ID",
            onClick = { onSaved(userId.trim()) },
            enabled = saveEnabled,
            loading = false,
            colors = colors,
        )

        Text(
            text = "Stored locally on this phone only. No login call to EcoFlow happens on this path.",
            color = colors.muted,
            fontSize = 12.5.sp,
            lineHeight = 19.4.sp,
            modifier = Modifier.padding(top = 14.dp),
        )

        Spacer(modifier = Modifier.weight(1f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .border(width = 1.dp, color = colors.border, shape = RoundedCornerShape(14.dp))
                .background(colors.surface1, shape = RoundedCornerShape(14.dp))
                .padding(12.dp),
        ) {
            Text(
                text = "Where to find it: EcoFlow app, Profile, tap the avatar; the User ID is copied to the clipboard.",
                color = colors.muted,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
            )
        }

        FooterLine(colors = colors)

        Spacer(modifier = Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Frame 05: permission rationale
// ---------------------------------------------------------------------------

@Composable
private fun PermissionRationalePane(
    colors: WattsonColors,
    onContinue: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(modifier = Modifier.height(30.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(color = colors.positive.copy(alpha = 0.14f), shape = CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(14.dp)
                    .background(colors.positive, shape = CircleShape),
            ) {
                Text(
                    text = "✓",
                    color = colors.background,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "SIGNED IN",
                color = colors.positive,
                fontFamily = WattsonMono,
                fontSize = 11.sp,
                letterSpacing = 0.16.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 18.dp),
        ) {
            Box(
                modifier = Modifier
                    .background(color = colors.accent.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "Step 2 of 2",
                    color = colors.accent,
                    fontFamily = WattsonMono,
                    fontSize = 11.sp,
                    letterSpacing = 0.18.sp,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "FINAL SETUP",
                color = colors.accent,
                fontFamily = WattsonMono,
                fontSize = 11.sp,
                letterSpacing = 0.18.sp,
            )
        }

        Text(
            text = "Keep the connection\nalive while you drive.",
            color = colors.foregroundStrong,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 30.7.sp,
            letterSpacing = (-0.52).sp,
            modifier = Modifier.padding(bottom = 16.dp),
        )

        Text(
            text = "Android cuts background apps to save battery. To keep reading your EcoFlow gear " +
                "with the screen off, Wattson needs to run a small persistent notification.",
            color = colors.muted,
            fontSize = 14.5.sp,
            lineHeight = 22.5.sp,
            modifier = Modifier.padding(bottom = 22.dp),
        )

        PermissionItem(
            icon = WattsonIcons.Bluetooth,
            title = "Bluetooth · nearby devices",
            description = "To talk to your Delta 3 Plus and alternator charger",
            colors = colors,
        )

        Spacer(modifier = Modifier.height(10.dp))

        PermissionItem(
            icon = WattsonIcons.Bell,
            title = "Notifications",
            description = "One persistent tile · no alerts, no badges, no ads",
            colors = colors,
        )

        Spacer(modifier = Modifier.height(24.dp))

        PrimaryButton(
            text = "Continue",
            onClick = onContinue,
            enabled = true,
            loading = false,
            colors = colors,
        )

        Text(
            text = "Granted once · revocable in Settings anytime",
            color = colors.subtle,
            fontFamily = WattsonMono,
            fontSize = 12.sp,
            letterSpacing = 0.06.sp,
            modifier = Modifier
                .padding(top = 14.dp)
                .align(Alignment.CenterHorizontally),
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    colors: WattsonColors,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 1.dp, color = colors.border, shape = RoundedCornerShape(14.dp))
            .background(colors.surface1, shape = RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .background(colors.surface3, shape = RoundedCornerShape(8.dp)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                color = colors.foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = description,
                color = colors.muted,
                fontFamily = WattsonMono,
                fontSize = 11.sp,
                lineHeight = 15.95.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Shared primitives
// ---------------------------------------------------------------------------

@Composable
private fun AppMark(colors: WattsonColors) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(colors.accent, colors.markGradientEnd),
                    ),
                ),
        ) {
            Text(
                text = "W",
                color = colors.accentInk,
                fontFamily = WattsonMono,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "Wattson",
            color = colors.foreground,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.33).sp,
        )
    }
}

@Composable
private fun WattsonInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    placeholder: String,
    colors: WattsonColors,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    contentType: ContentType? = null,
) {
    Column {
        Text(
            text = label.uppercase(),
            color = colors.muted,
            fontFamily = WattsonMono,
            fontSize = 11.sp,
            letterSpacing = 0.12.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            placeholder = { Text(placeholder, color = colors.subtle, fontSize = 16.sp) },
            singleLine = true,
            keyboardOptions = keyboardOptions,
            shape = RoundedCornerShape(14.dp),
            colors = wattsonTextFieldColors(colors),
            textStyle = TextStyle(fontSize = 16.sp, color = colors.foreground),
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (contentType != null) {
                        Modifier.semantics { this.contentType = contentType }
                    } else {
                        Modifier
                    },
                ),
        )
    }
}

@Composable
private fun WattsonPasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    passwordVisible: Boolean,
    onTogglePasswordVisible: () -> Unit,
    colors: WattsonColors,
) {
    Column {
        Text(
            text = label.uppercase(),
            color = colors.muted,
            fontFamily = WattsonMono,
            fontSize = 11.sp,
            letterSpacing = 0.12.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            placeholder = { Text("••••••••", color = colors.subtle, fontSize = 16.sp) },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
            colors = wattsonTextFieldColors(colors),
            textStyle = TextStyle(fontSize = 16.sp, color = colors.foreground),
            trailingIcon = {
                TextButton(onClick = onTogglePasswordVisible, enabled = enabled) {
                    Text(
                        text = if (passwordVisible) "HIDE" else "SHOW",
                        color = if (enabled) colors.muted else colors.subtle,
                        fontFamily = WattsonMono,
                        fontSize = 11.sp,
                        letterSpacing = 0.12.sp,
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                // Autofill: marks this as the password half of the login form.
                .semantics { contentType = ContentType.Password },
        )
    }
}

@Composable
private fun wattsonTextFieldColors(colors: WattsonColors) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = colors.accent,
    unfocusedBorderColor = colors.border,
    disabledBorderColor = colors.border,
    focusedContainerColor = colors.surface3,
    unfocusedContainerColor = colors.surface2,
    disabledContainerColor = colors.surface2,
    focusedTextColor = colors.foreground,
    unfocusedTextColor = colors.foreground,
    disabledTextColor = colors.muted,
    cursorColor = colors.accent,
    focusedLabelColor = colors.muted,
    unfocusedLabelColor = colors.muted,
    focusedPlaceholderColor = colors.subtle,
    unfocusedPlaceholderColor = colors.subtle,
)

@Composable
private fun ErrorNote(message: String, colors: WattsonColors) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 1.dp, color = colors.errorDim, shape = RoundedCornerShape(14.dp))
            .background(color = colors.errorDim.copy(alpha = 0.4f), shape = RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = message,
            color = colors.error,
            fontSize = 13.sp,
            lineHeight = 19.5.sp,
        )
    }
}

@Composable
private fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    loading: Boolean,
    colors: WattsonColors,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent,
            contentColor = colors.accentInk,
            disabledContainerColor = colors.surface3,
            disabledContentColor = colors.muted,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = colors.muted,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Text(
            text = text,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            letterSpacing = 0.15.sp,
        )
    }
}

@Composable
private fun AltPathRow(
    enabled: Boolean,
    onClick: () -> Unit,
    colors: WattsonColors,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "I already know my User ID",
                color = if (enabled) colors.foreground else colors.subtle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "›",
                color = if (enabled) colors.muted else colors.subtle,
                fontFamily = WattsonMono,
                fontSize = 14.sp,
            )
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
}

@Composable
private fun FooterLine(colors: WattsonColors) {
    Text(
        text = "Offline-first · No telemetry · v0.1",
        color = colors.subtle,
        fontFamily = WattsonMono,
        fontSize = 10.sp,
        letterSpacing = 0.18.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
    )
}
