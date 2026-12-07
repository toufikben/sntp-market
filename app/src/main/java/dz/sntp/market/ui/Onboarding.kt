package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.sntp.market.R
import dz.sntp.market.ui.components.BrandMark
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpDimens
import dz.sntp.market.ui.theme.SntpShape

private data class Page(val title: Int, val body: Int)

private val PAGES = listOf(
    Page(R.string.onboard_title_1, R.string.onboard_body_1),
    Page(R.string.onboard_title_2, R.string.onboard_body_2),
    Page(R.string.onboard_title_3, R.string.onboard_body_3),
    Page(R.string.onboard_title_4, R.string.onboard_body_4),
    Page(R.string.onboard_title_5, R.string.onboard_body_5),
)

/**
 * Five short screens shown only on first launch. Kept dependency-free (no
 * pager library) and readable at large text sizes: the page is a plain column,
 * the step label states where you are in words, and the dots are decoration
 * rather than the only indicator.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    // Survives rotation and the system reclaiming the activity: restarting the
    // intro from page one because the phone turned is not a state the user caused.
    var page by rememberSaveable { mutableIntStateOf(0) }
    // The brand is a long name and the skip button takes the right edge; at 200%
    // one line left «س...» as the header of the app's first screen.
    val headerLines = if (LocalDensity.current.fontScale >= 1.3f) 2 else 1
    val current = PAGES[page]
    val stepLabel = stringResource(R.string.onboard_step, page + 1, PAGES.size)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SntpColors.Sand)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = SntpDimens.lg, vertical = SntpDimens.sm),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 38.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                color = SntpColors.TextPrimary,
                fontWeight = FontWeight.Black,
                maxLines = headerLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            SntpButton(
                text = stringResource(R.string.onboard_skip),
                onClick = onDone,
                style = SntpButtonStyle.Ghost,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SntpShape.hero))
                    .background(
                        Brush.linearGradient(
                            listOf(SntpColors.DeepGreenDark, SntpColors.BrandBar),
                        )
                    ),
            ) {
                // The step number is a watermark, not content: the step is spelled
                // out in the pill, so a screen reader never has to guess what "1"
                // floating in the corner means.
                Text(
                    text = "${page + 1}",
                    fontSize = 132.sp,
                    fontWeight = FontWeight.Black,
                    color = SntpColors.TextOnDark.copy(alpha = 0.07f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 12.dp, y = (-30).dp),
                )
                Column(Modifier.padding(horizontal = 24.dp, vertical = 28.dp)) {
                    Text(
                        text = stepLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Amber,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(SntpDimens.sm))
                    Text(
                        text = stringResource(current.title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = SntpColors.TextOnDark,
                        fontWeight = FontWeight.Black,
                    )
                    Spacer(Modifier.height(SntpDimens.sm))
                    Text(
                        text = stringResource(current.body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = SntpColors.TextOnDark.copy(alpha = 0.84f),
                    )
                }
            }

            Spacer(Modifier.height(SntpDimens.xl))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = stepLabel },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(PAGES.size) { index ->
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .height(8.dp)
                            .width(if (index == page) 24.dp else 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (index == page) SntpColors.DeepGreen else SntpColors.Divider,
                            ),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SntpDimens.sm),
        ) {
            if (page > 0) {
                SntpButton(
                    text = stringResource(R.string.back),
                    onClick = { page -= 1 },
                    modifier = Modifier.weight(1f),
                    style = SntpButtonStyle.Secondary,
                )
            }
            SntpButton(
                text = stringResource(
                    if (page == PAGES.lastIndex) R.string.onboard_start else R.string.onboard_next,
                ),
                onClick = {
                    if (page == PAGES.lastIndex) onDone() else page += 1
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
