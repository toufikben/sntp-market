package dz.sntp.market.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpDimens
import kotlinx.coroutines.delay

/** Single source of truth for the store link: copy, QR and open all use it. */
const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=dz.sntp.market"

/**
 * The QR is a checked-in PNG generated offline from [PLAY_STORE_URL], so no
 * runtime QR library is needed and it stays sharp at every density.
 */
@Composable
fun StoreLinkCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    SntpCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                icon = Icons.Filled.Share,
                tint = SntpColors.DeepGreen,
                background = SntpColors.DeepGreen.copy(alpha = 0.10f),
                size = 40.dp,
                corner = 12.dp,
                iconSize = 20.dp,
            )
            Spacer(Modifier.size(SntpDimens.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.store_link_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.store_link_body),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(SntpDimens.md))
        // The QR is always on white, in both themes: a cream-on-teal code stops
        // scanning on half the phones that try it.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.store_qr),
                contentDescription = stringResource(R.string.store_link_qr),
                modifier = Modifier.size(170.dp),
            )
        }
        Spacer(Modifier.height(SntpDimens.md))
        // Stacked at large text: «نسخ الرابط» and «فتح المتجر» side by side are
        // wider than the card at 200%, and both labels were truncated to the
        // point of being unreadable.
        val largeText = LocalDensity.current.fontScale >= 1.3f
        val copyButton: @Composable (Modifier) -> Unit = { m ->
            SntpButton(
                text = stringResource(
                    if (copied) R.string.store_link_copied else R.string.store_link_copy,
                ),
                onClick = {
                    copyToClipboard(context, PLAY_STORE_URL)
                    copied = true
                    // API 33+ already shows its own clipboard confirmation.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        Toast.makeText(context, R.string.store_link_copied, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = m,
                style = SntpButtonStyle.Secondary,
            )
        }
        val openButton: @Composable (Modifier) -> Unit = { m ->
            SntpButton(
                text = stringResource(R.string.store_link_open),
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_STORE_URL)))
                    }.onFailure {
                        // A device with no Play Store and no browser used to
                        // give no feedback at all. Copying the URL is useful
                        // even when the link cannot be opened here.
                        copyToClipboard(context, PLAY_STORE_URL)
                        copied = true
                        Toast.makeText(context, R.string.store_link_copied, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = m,
            )
        }
        if (largeText) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                copyButton(Modifier.fillMaxWidth())
                openButton(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                copyButton(Modifier.weight(1f))
                openButton(Modifier.weight(1f))
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("SNTP store link", text))
}
