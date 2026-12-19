package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.theme.SntpColors
import kotlinx.coroutines.delay

/**
 * The trader account form, as a screen rather than a dialog.
 *
 * The dialog this replaces could not show the password (so every trader typed
 * it twice and half of them mistyped), printed one sentence for six different
 * failures, and had no way in from outside Settings. A trader who tapped "publish
 * your shop" was told he needed an account and shown switches.
 *
 * Four states, one screen:
 *  - [TraderAuthStep.WELCOME]    why an account is needed, with "create" first
 *  - [TraderAuthStep.REGISTER]   email + password + reveal + strength
 *  - [TraderAuthStep.LOGIN]      email + password + reveal + forgot, in place
 *  - [TraderAuthStep.CONFIRM_WAIT] the address, a resend that counts down, and
 *                                a way to fix a typo without restarting
 */
enum class TraderAuthStep { WELCOME, REGISTER, LOGIN, CONFIRM_WAIT }

/** The one-line verdict under the password field. */
internal fun passwordStrengthRes(password: String): Int = when {
    password.length < 6 -> R.string.trader_strength_weak
    password.length >= 10 && password.any { it.isDigit() } -> R.string.trader_strength_strong
    else -> R.string.trader_strength_ok
}

/** Cheap and local: the form must not let an obviously broken address through. */
internal fun looksLikeEmail(value: String): Boolean {
    val at = value.indexOf('@')
    if (at <= 0 || at != value.lastIndexOf('@')) return false
    val domain = value.substring(at + 1)
    return domain.length >= 3 && domain.contains('.') && !domain.startsWith('.') &&
        !domain.endsWith('.') && !value.any { it.isWhitespace() }
}

@Composable
fun TraderAuthScreen(
    signedIn: Boolean,
    confirmed: Boolean,
    pendingEmail: String?,
    busy: Boolean,
    result: String?,
    /** Opens straight on REGISTER (tests) instead of the welcome step. */
    startAtRegister: Boolean = false,
    /** `register == true` means «أنشئ حساباً», false means «سجّل الدخول». */
    onSubmit: (String, String, Boolean) -> Unit,
    onRecover: (String) -> Unit,
    onResend: (String) -> Unit,
    onClearResult: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Pending comes from the account state, not from this screen's memory: a
    // process death must not lose the address the confirmation went to.
    var step by remember(pendingEmail) {
        mutableStateOf(
            when {
                pendingEmail != null -> TraderAuthStep.CONFIRM_WAIT
                startAtRegister -> TraderAuthStep.REGISTER
                else -> TraderAuthStep.WELCOME
            }
        )
    }
    var email by remember(pendingEmail) { mutableStateOf(pendingEmail.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }

    // A fresh visit never inherits the previous attempt's verdict.
    LaunchedEffect(Unit) { onClearResult() }

    // A trader who confirms on another device and comes back signed-in has
    // nothing left to do here.
    LaunchedEffect(signedIn, confirmed) {
        if (signedIn && confirmed) onDismiss()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(SntpColors.Sand)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 22.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step == TraderAuthStep.LOGIN || step == TraderAuthStep.REGISTER) {
                    BackButton(onBack = {
                        onClearResult()
                        password = ""
                        step = TraderAuthStep.WELCOME
                    })
                } else {
                    Spacer(Modifier.width(4.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = SntpColors.DeepGreen,
                    )
                }
            }
            when (step) {
                TraderAuthStep.WELCOME -> Welcome(
                    onRegister = {
                        onClearResult()
                        step = TraderAuthStep.REGISTER
                    },
                    onLogin = {
                        onClearResult()
                        step = TraderAuthStep.LOGIN
                    },
                )

                TraderAuthStep.REGISTER, TraderAuthStep.LOGIN -> CredentialForm(
                    registerMode = step == TraderAuthStep.REGISTER,
                    email = email,
                    onEmail = { email = it },
                    password = password,
                    onPassword = { password = it },
                    revealed = revealed,
                    onToggleReveal = { revealed = !revealed },
                    busy = busy,
                    result = result,
                    onSubmit = { onSubmit(email.trim(), password, step == TraderAuthStep.REGISTER) },
                    onRecover = { onRecover(email.trim()) },
                )

                TraderAuthStep.CONFIRM_WAIT -> ConfirmWait(
                    email = email,
                    busy = busy,
                    result = result,
                    onChangeEmail = {
                        onClearResult()
                        email = ""
                        step = TraderAuthStep.REGISTER
                    },
                    onResend = { onResend(email.trim()) },
                )
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.back),
            tint = SntpColors.DeepGreen,
        )
    }
}

@Composable
private fun Welcome(onRegister: () -> Unit, onLogin: () -> Unit) {
    Spacer(Modifier.height(24.dp))
    Text(
        text = stringResource(R.string.trader_section_title),
        style = MaterialTheme.typography.headlineMedium,
        color = SntpColors.TextPrimary,
        fontWeight = FontWeight.Black,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        // Why, not that. A sentence that says what the account buys is a reason;
        // «التسجيل مطلوب» is a wall.
        text = stringResource(R.string.trader_welcome_reason),
        style = MaterialTheme.typography.bodyLarge,
        color = SntpColors.TextSecondary,
    )
    Spacer(Modifier.height(28.dp))
    SntpButton(
        text = stringResource(R.string.trader_create_account),
        onClick = onRegister,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(10.dp))
    SntpButton(
        text = stringResource(R.string.trader_have_account),
        onClick = onLogin,
        style = SntpButtonStyle.Secondary,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(20.dp))
    Text(
        text = stringResource(R.string.trader_hint),
        style = MaterialTheme.typography.labelSmall,
        color = SntpColors.TextSecondary,
    )
}

@Composable
private fun CredentialForm(
    registerMode: Boolean,
    email: String,
    onEmail: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    busy: Boolean,
    result: String?,
    onSubmit: () -> Unit,
    onRecover: () -> Unit,
) {
    val emailOk = looksLikeEmail(email)
    val passwordOk = password.length >= 6
    // The address is only judged once the user has typed enough to be wrong.
    val emailError = email.isNotEmpty() && !emailOk

    Spacer(Modifier.height(8.dp))
    Text(
        text = stringResource(
            if (registerMode) R.string.trader_create_account else R.string.trader_login,
        ),
        style = MaterialTheme.typography.headlineMedium,
        color = SntpColors.TextPrimary,
        fontWeight = FontWeight.Black,
    )
    if (registerMode) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.trader_register_hint),
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.TextSecondary,
        )
    }
    Spacer(Modifier.height(20.dp))
    OutlinedTextField(
        value = email,
        onValueChange = onEmail,
        label = { Text(stringResource(R.string.trader_email_label)) },
        singleLine = true,
        isError = emailError,
        supportingText = if (emailError) {
            { Text(stringResource(R.string.trader_email_invalid)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = password,
        onValueChange = onPassword,
        label = { Text(stringResource(R.string.trader_password_label)) },
        singleLine = true,
        // Typing a password blind is how a trader ends up locked out of his own
        // shop. The eye is the whole point of this field.
        visualTransformation = if (revealed) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            TextButton(onClick = onToggleReveal) {
                Text(
                    stringResource(
                        if (revealed) R.string.trader_hide_password
                        else R.string.trader_show_password,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
        supportingText = if (registerMode && password.isNotEmpty()) {
            {
                Text(
                    stringResource(
                        R.string.trader_strength,
                        stringResource(passwordStrengthRes(password)),
                    )
                )
            }
        } else if (registerMode) {
            { Text(stringResource(R.string.trader_password_short)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )

    ErrorLine(result)

    Spacer(Modifier.height(18.dp))
    SntpButton(
        text = stringResource(
            if (registerMode) R.string.trader_register_submit else R.string.trader_login_submit,
        ),
        onClick = onSubmit,
        enabled = !busy && emailOk && passwordOk,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    // In place, not behind a button and not on another screen: a trader who
    // cannot sign in is already lost, and making him navigate is how he leaves.
    TextButton(
        onClick = onRecover,
        enabled = !busy && emailOk,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.trader_forgot))
    }
}

@Composable
private fun ErrorLine(result: String?) {
    val text: String? = when {
        result == null -> null
        result.startsWith("auth_") -> stringResource(authErrorRes(result))
        result.startsWith("failed_") -> stringResource(authErrorResForLegacy(result))
        result == "recovered" -> stringResource(R.string.trader_recover_done)
        else -> null
    } ?: return
    Spacer(Modifier.height(10.dp))
    Text(
        text = text,
        color = if (result == "recovered") SntpColors.Open else SntpColors.Closed,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun ConfirmWait(
    email: String,
    busy: Boolean,
    result: String?,
    onChangeEmail: () -> Unit,
    onResend: () -> Unit,
) {
    // A resend button that stays live is a rate-limit trap: three taps and the
    // next real attempt is refused for an hour. Count down instead.
    var seconds by remember(result) { mutableIntStateOf(if (result == "resent") 60 else 0) }
    LaunchedEffect(result) {
        if (result != "resent") return@LaunchedEffect
        while (seconds > 0) {
            delay(1000)
            seconds -= 1
        }
    }
    Spacer(Modifier.height(20.dp))
    Text(
        text = stringResource(R.string.trader_pending_hint),
        style = MaterialTheme.typography.headlineSmall,
        color = SntpColors.TextPrimary,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(R.string.trader_confirm_sent, email),
        style = MaterialTheme.typography.bodyMedium,
        color = SntpColors.TextSecondary,
    )
    Spacer(Modifier.height(24.dp))
    SntpButton(
        text = if (seconds > 0) {
            stringResource(R.string.trader_resend_in, seconds)
        } else {
            stringResource(R.string.trader_resend)
        },
        onClick = onResend,
        enabled = !busy && seconds == 0,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    TextButton(onClick = onChangeEmail, enabled = !busy) {
        Text(stringResource(R.string.trader_changed_email))
    }
    if (result == "resent") {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.trader_resent_done),
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.Open,
        )
    }
    ErrorLine(result)
}
