package dz.sntp.market.ui

import androidx.compose.runtime.Composable
import dz.sntp.market.data.model.AdRequest

/**
 * Public-flavor stub: the review queue does not exist in the store binary.
 * The real implementation lives in src/admin and is compiled only into the
 * admin flavor, so this is an absence by construction, not a hidden UI.
 */
@Composable
fun AdminQueueHost(
    requests: List<AdRequest>,
    onActivate: (Long) -> Unit,
    onReject: (Long) -> Unit,
) = Unit
