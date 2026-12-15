package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpTheme

/**
 * Locks the admin flavor behind a local PIN. First launch sets it (entered
 * twice); later launches ask. This is a possession lock for a borrowed phone,
 * never the authorization boundary - the server checks the admin role on
 * every request regardless of what this gate decided.
 */
@Composable
fun AdminPinGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var unlocked by remember { mutableStateOf(false) }
    if (unlocked) {
        content()
        return
    }
    val setup = !AdminPinStore.hasPin(context)
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // Guess hardening for the possession lock: five wrong attempts earn a
    // one-minute pause. The server role check remains the real boundary —
    // this only stops a borrowed phone from being brute-forced in seconds.
    var fails by remember { mutableIntStateOf(0) }
    var lockedUntil by remember { mutableLongStateOf(0L) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val locked = nowMs < lockedUntil
    LaunchedEffect(lockedUntil) {
        while (System.currentTimeMillis() < lockedUntil) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
        nowMs = System.currentTimeMillis()
    }

    SntpTheme(darkTheme = isSystemInDarkTheme()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SntpColors.Sand),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(
                        if (setup) R.string.admin_pin_setup_title else R.string.admin_pin_title,
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    color = SntpColors.TextPrimary,
                )
                Spacer(Modifier.height(18.dp))
                SntpCard {
                    Column {
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it.filter(Char::isDigit).take(12) },
                            label = { Text(stringResource(R.string.admin_pin_label)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (setup) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = confirm,
                                onValueChange = { confirm = it.filter(Char::isDigit).take(12) },
                                label = { Text(stringResource(R.string.admin_pin_confirm_label)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        error?.let {
                            Spacer(Modifier.height(10.dp))
                            Text(it, color = SntpColors.Closed, style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(16.dp))
                        if (locked) {
                            Text(
                                text = stringResource(R.string.admin_pin_locked),
                                color = SntpColors.Closed,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        SntpButton(
                            text = stringResource(
                                if (setup) R.string.admin_pin_save else R.string.admin_pin_unlock,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !locked,
                            onClick = {
                                when {
                                    pin.length < 4 -> error = context.getString(R.string.admin_pin_short)
                                    setup && pin != confirm ->
                                        error = context.getString(R.string.admin_pin_mismatch)
                                    setup -> {
                                        AdminPinStore.setPin(context, pin)
                                        fails = 0
                                        unlocked = true
                                    }
                                    AdminPinStore.verify(context, pin) -> {
                                        fails = 0
                                        unlocked = true
                                    }
                                    else -> {
                                        fails++
                                        if (fails >= 5) {
                                            lockedUntil = System.currentTimeMillis() + 60_000L
                                            fails = 0
                                            error = context.getString(R.string.admin_pin_locked)
                                        } else {
                                            error = context.getString(R.string.admin_pin_wrong)
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
