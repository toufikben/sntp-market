package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.theme.SntpColors

private data class Page(val title: Int, val body: Int)

private val PAGES = listOf(
    Page(R.string.onboard_title_1, R.string.onboard_body_1),
    Page(R.string.onboard_title_2, R.string.onboard_body_2),
    Page(R.string.onboard_title_3, R.string.onboard_body_3),
)

/**
 * Three short screens shown only on first launch. Kept dependency-free (no
 * pager library) and readable at large text sizes: the page is a plain column
 * and the three dots are decoration, never the only way to know where you are.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val current = PAGES[page]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SntpColors.Sand)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(
            onClick = onDone,
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(stringResource(R.string.onboard_skip), color = SntpColors.TextSecondary)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = SntpColors.DeepGreen,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Text(
                text = stringResource(current.title),
                style = MaterialTheme.typography.titleLarge,
                color = SntpColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(current.body),
                style = MaterialTheme.typography.bodyLarge,
                color = SntpColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Page ${page + 1}/${PAGES.size}" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(PAGES.size) { index ->
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(if (index == page) 10.dp else 7.dp)
                        .clip(CircleShape)
                        .background(
                            if (index == page) SntpColors.DeepGreen else SntpColors.Divider,
                        ),
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (page > 0) {
                TextButton(
                    onClick = { page -= 1 },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.back), color = SntpColors.TextSecondary)
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            TextButton(
                onClick = {
                    if (page == PAGES.lastIndex) onDone() else page += 1
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    stringResource(if (page == PAGES.lastIndex) R.string.onboard_start else R.string.onboard_next),
                    color = SntpColors.DeepGreen,
                )
            }
        }
    }
}
