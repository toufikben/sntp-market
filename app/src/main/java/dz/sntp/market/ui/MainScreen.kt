package dz.sntp.market.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dz.sntp.market.R
import dz.sntp.market.data.model.MarketStatus
import dz.sntp.market.data.model.Shop
import dz.sntp.market.data.model.Source
import dz.sntp.market.data.model.VoteMessage
import dz.sntp.market.notify.Notifier
import dz.sntp.market.notify.Scheduler
import dz.sntp.market.ui.components.BrandMark
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape
import dz.sntp.market.ui.theme.SntpTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PRIVACY_URL = "https://toufikben.github.io/sntp-market/privacy.html"

@Composable
fun MainScreen(vm: MainViewModel = rememberMainViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    /**
     * The hours to attach to a vote: only ones a trader actually confirmed.
     *
     * On a seed or unknown state the card shows the *usual* schedule, and the
     * server adopts the newest vote's hours as the confirmed window. Sending them
     * meant a trader tapping "open" at 09:00 attached the timetable's 07:00, which
     * then came back as an observation — the seed guess laundered into a fact by
     * one tap. The trader reports a state, not a schedule, so nothing is attached
     * unless the hours already came from a confirmed source.
     */
    fun observedHours(): Pair<String?, String?> =
        if (ui.state.source == Source.ADMIN || ui.state.status != MarketStatus.UNKNOWN) {
            ui.state.opensAtLocal to ui.state.closesAtLocal
        } else {
            null to null
        }

    // A vote needs a GPS fix. Nothing asked for the permission, so the first tap
    // on a vote button always ended in "we need your location" with no way to
    // give it. The tap is remembered and replayed once the user answers.
    var pendingVote by remember { mutableStateOf<String?>(null) }
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val status = pendingVote
        pendingVote = null
        if (granted && status != null) {
            val (opens, closes) = observedHours()
            vm.vote(status, opens, closes, null)
        } else if (!granted) {
            // The trader tapped "open", the system asked, they refused, and the tap
            // vanished in silence. The vote path already has a message for exactly
            // this case, so say it instead of looking like a dead button.
            vm.showToast(VoteMessage.NEED_LOCATION)
        }
    }

    fun voteWithPermission(status: String) {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fine || coarse) {
            val (opens, closes) = observedHours()
            vm.vote(status, opens, closes, null)
        } else {
            pendingVote = status
            locationPermission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
    }

    // From Android 13 the notification permission is not granted at install, and
    // nothing ever asked for it: the switch said "on", the worker ran every
    // morning, and the notification was silently dropped. Asking here is the
    // difference between the product existing and not.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // A refusal must turn the switch off instead of leaving it on over a
        // worker whose output the system discards — and it is recorded as our
        // gate, not the user's choice, so granting it in system settings later
        // brings the switch back on by itself.
        //
        // "Granted" is not the end of the story either: the app toggle and the
        // channel can still be off, and `notify()` on those posts nothing silently.
        if (granted && Notifier.canNotify(context)) {
            vm.setNotifications(true)
        } else {
            vm.gateNotificationsOff()
            if (granted) openNotificationSettings(context)
        }
    }

    /**
     * The switch, with the permission states Android actually has — not the two
     * the naive version assumed.
     *
     * There are three: never asked, refused once (the dialog will still appear),
     * and refused for good. In the third state Android answers a request instantly
     * with "no" and shows nothing, so the switch flipped back on its own and read
     * as broken. There is exactly one place the answer can be changed then, and the
     * app has to say so and go there.
     */
    fun setNotificationsWithPermission(enabled: Boolean) {
        if (!enabled) {
            vm.setNotifications(false)
            return
        }

        val needsAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED

        if (!needsAsk) {
            // The permission is only one of the switches. The app toggle and the
            // channel's importance can still be off, in which case turning this on
            // would promise an alert the system discards — send the user to the one
            // page that can change them instead of flipping a dead switch.
            if (!Notifier.canNotify(context)) {
                vm.gateNotificationsOff()
                openNotificationSettings(context)
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_notify_blocked),
                    Toast.LENGTH_LONG,
                ).show()
                return
            }
            vm.setNotifications(true)
            return
        }

        scope.launch {
            // `shouldShowRequestPermissionRationale` is false both before the first
            // request and after a permanent refusal; the stored "asked" flag is what
            // tells those two apart.
            val canStillAsk = (context as? Activity)
                ?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(
                        it, Manifest.permission.POST_NOTIFICATIONS
                    )
                } ?: true

            if (canStillAsk || vm.permissionNeverAsked()) {
                vm.markPermissionAsked()
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                // Off to system settings. Marked as gated so that coming back with
                // the permission granted turns the switch on by itself — there is no
                // callback for a change made in the system's own screen.
                vm.gateNotificationsOff()
                openNotificationSettings(context)
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_notify_blocked),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val dark = when (ui.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }

    // Channel + daily job must exist before the first morning. Keyed on the
    // setting, not on Unit: the DataStore read that fills notifyEnabled finishes
    // after first composition, so a Unit-keyed effect ran once with the default
    // true and re-scheduled the worker for a user who had switched notifications
    // off. The switch then came up off while the daily job ran anyway.
    LaunchedEffect(ui.notifyEnabled, ui.onboarded, ui.booted) {
        // The intro is shown before the first network load. Asking for POST_NOTIFICATIONS
        // here used to put the system dialog on top of the intro on first launch.
        if (!ui.booted || !ui.onboarded) return@LaunchedEffect
        Notifier.ensureChannel(context)
        if (!ui.notifyEnabled) {
            Scheduler.cancel(context)
            return@LaunchedEffect
        }

        // Android 13+ grants no notification permission at install. The switch
        // defaults to on and the morning notification is the whole product, so ask
        // — but only once ever: Android answers a repeat request without showing
        // anything, which would look like a broken switch rather than a refusal.
        val needsAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED

        if (needsAsk && vm.permissionNeverAsked()) {
            vm.markPermissionAsked()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (needsAsk) {
            // Already asked before and still not granted: the user said no, or
            // revoked it in system settings. Leaving the switch on would promise a
            // notification that the system drops, so bring it in line with reality —
            // and mark it as ours, so granting it in settings later restores it.
            vm.gateNotificationsOff()
        } else {
            // Permission is there, but the notification can still be undeliverable:
            // the app-level toggle in Settings and the channel's own importance are
            // separate switches, and `notify()` on a blocked one posts nothing
            // without an error. The switch used to stay on over all of them, so the
            // screen promised a 05:00 alert that the system discarded.
            if (!Notifier.canNotify(context)) {
                vm.gateNotificationsOff()
                return@LaunchedEffect
            }
            // ensure, not schedule: on every launch this effect runs, and
            // re-enqueueing would cancel a run that is due this minute.
            Scheduler.ensureMorning(context, ui.notifyHour, ui.notifyMinute)
        }
    }

    // The market shuts at noon. An app opened at 07:00 and returned to at 14:00
    // kept showing the morning state with no warning: nothing refreshed outside
    // the ViewModel's first load, a manual tap, or a vote.
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshIfStale()

                // Re-anchor the daily job. Each periodic run is measured from when
                // the previous one actually ran, so a run delayed by Doze or by the
                // battery killer moves every run after it: the 05:00 notification
                // drifts to 07:00 over a few weeks. Re-enqueueing resets the anchor.
                vm.reanchorMorningIfSafe()

                // The permission may have been granted while the user was away in
                // system settings — the one exit from the blocked state. Nothing
                // tells us when that happens, so it is checked on every return.
                // Full deliverability, not just the permission: a channel the user
                // muted in Settings would otherwise re-enable a switch over a
                // notification the system drops.
                vm.restoreNotificationsIfGated(Notifier.canNotify(context))
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }

    SntpTheme(darkTheme = dark) {
        if (!ui.booted) {
            LoadingScreen()
        } else if (!ui.onboarded) {
            // Intro needs no network: show it as soon as local prefs are read,
            // instead of making a first-time user wait for six server calls.
            OnboardingScreen(onDone = vm::markOnboarded)
        } else if (ui.loading) {
            LoadingScreen()
        } else {
            MainContent(ui = ui, vm = vm, onVote = ::voteWithPermission, onNotifyToggle = ::setNotificationsWithPermission)
        }
    }
}

@Composable
private fun MainContent(
    ui: UiState,
    vm: MainViewModel,
    onVote: (String) -> Unit,
    onNotifyToggle: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val pickerScope = rememberCoroutineScope()
    // Which shop number the user is unlocking right now (null = no dialog).
    var adShop by remember { mutableStateOf<Shop?>(null) }
    // The open shop page lives in the view model now (`ui.openShopId`), not in
    // a `remember` here: an offer card and a follow notification must be able
    // to open a shop, and neither of them is a child of this composable.
    val shopIndex = remember(ui.shops) { ui.shops.associateBy { it.id } }

    // The photo is read and re-encoded off the main thread inside the view model;
    // here we only hand over the bytes. A null read (a cloud provider that hands
    // back a URI the process cannot open) must surface as a message, not a crash.
    //
    // Declared here, not in MainScreen, because the dialog that launches it lives
    // in this composable: the first version referenced a launcher from the parent
    // scope and did not compile.
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pickerScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
            }
            vm.onPhotoPicked(bytes)
        }
    }

    Box(Modifier.fillMaxSize().background(SntpColors.Sand)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            MarketTopBar(
                ui = ui,
                onOpenSettings = { vm.setShowSettings(true) },
                onOpenAccount = { vm.openAccount() },
                onSelectMarket = vm::selectMarket,
            )

            Box(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = ui.tab,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    },
                    label = "tab",
                ) { tab ->
                    when (tab) {
                        0 -> TodayTab(ui, vm, onVote)
                        1 -> ScrollTab {
                            WeekSection(
                                week = ui.week,
                                forecasts = ui.forecasts,
                                onForecast = { vm.openForecast(it) },
                                isPro = ui.isPro,
                                isTrader = ui.isTrader,
                                onTraderRequired = { vm.requestTraderSignIn() },
                            )
                        }
                        2 -> ScrollTab {
                            ShopsSection(
                                shops = ui.shops,
                                isPro = ui.isPro,
                                unlocked = ui.unlockedShops,
                                onUnlock = { adShop = it },
                                onOpenShop = { vm.openShop(it.id) },
                                onAddShop = { vm.showAddShop(true) },
                                isTrader = ui.isTrader,
                                onTraderRequired = { vm.requestTraderSignIn() },
                            )
                            if (!ui.isPro) {
                                Spacer(Modifier.height(18.dp))
                                SponsorSlot(sponsor = ui.sponsors.firstOrNull { it.slot == 1 })
                            }
                        }
                        3 -> ScrollTab {
                            HistorySection(ui.history, ui.historyCached, ui.configured)
                            if (!ui.isPro) {
                                Spacer(Modifier.height(18.dp))
                                SponsorSlot(sponsor = ui.sponsors.firstOrNull { it.slot == 2 })
                            }
                        }
                        4 -> ScrollTab {
                            AdsScreen(
                                ui.adItems,
                                ui.adsUnreachable,
                                onRefresh = { vm.refresh() },
                                adminRequests = ui.pendingAdRequests,
                                onActivateAd = { vm.activateAdRequest(it) },
                                onRejectAd = { vm.rejectAdRequest(it) },
                                // Same index the shop page resolves against, so
                                // tapping a shop on an offer card and tapping it
                                // in the directory arrive at the same page.
                                shops = ui.shops,
                                onOpenShop = { vm.openShop(it.id) },
                            )
                        }
                    }
                }
            }

            SntpBottomBar(selected = ui.tab, onSelect = vm::selectTab)
        }

        // The shop page is a full-screen surface above the tabs, not a row inside
        // the column: it must cover the bottom bar too, and it must not steal the
        // height of the tab content while it is closed.
        // The page is resolved by id, not by a captured object: after a presence
        // tap the list is refreshed, and the page must show the NEW state without
        // the owner closing and reopening it. An id that no longer resolves (the
        // shop was deleted, or the market switched) closes the page instead of
        // leaving an empty surface over the tabs.
        val openShop = ui.openShopId?.let { shopIndex[it] }
        // A page whose shop vanished (deleted from another device, or the market
        // switched under it) would otherwise be a blank surface with a back
        // arrow and no content, sitting over the tabs until the user guesses.
        LaunchedEffect(ui.openShopId, shopIndex) {
            if (ui.openShopId != null && openShop == null && ui.shops.isNotEmpty()) {
                vm.closeShop()
            }
        }
        if (openShop != null) {
            // System back closes the page. Without this it left the activity and
            // the trader lost the list he was reading.
            BackHandler { vm.closeShop() }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(SntpColors.Sand)
                    // The surface is drawn above the tab bar, but a Box with only a
                    // background does not consume touches: a tap on the empty part
                    // of the page reached the tab bar underneath and switched tabs
                    // while the shop page stayed on screen.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                ShopDetailScreen(
                    shop = openShop,
                    onBack = { vm.closeShop() },
                    unlocked = ui.isPro || ui.unlockedShops.contains(openShop.id),
                    // The rewarded sheet is the only path to a free number, so
                    // the detail page opens the same one instead of printing it.
                    onUnlock = { adShop = openShop },
                    onClaim = {
                        vm.closeShop()
                        vm.showClaimShop(openShop.id, openShop.name)
                    },
                    isTrader = ui.isTrader,
                    onTraderRequired = { vm.requestTraderSignIn() },
                    ownShop = openShop.mine,
                    onRequestAd = { vm.requestAd(openShop.id) },
                    isPro = ui.isPro,
                    freeBoostClaimed = ui.freeBoostClaimed,
                    onClaimFreeBoost = { vm.claimFreeBoost(openShop.id) },
                    onFreeBoostProRequired = { vm.setShowUpgrade(true) },
                    boostPrices = ui.prices.filterKeys {
                        it in dz.sntp.market.data.billing.BillingManager.ONE_TIME_SKUS
                    },
                    onBuyBoost = { sku ->
                        (context as? android.app.Activity)?.let { vm.buyAdBoost(it, sku, openShop.id) }
                    },
                    onDeleteShop = {
                        vm.closeShop()
                        vm.deleteMyShop(openShop.id)
                    },
                    presenceBusy = ui.presenceBusy,
                    hoursBusy = ui.hoursBusy,
                    onTogglePresence = { open -> vm.toggleShopPresence(openShop.id, open) },
                    onSaveShopHours = { hours -> vm.saveShopHours(openShop.id, hours) },
                    onUpgrade = { vm.setShowUpgrade(true) },
                )
            }
        }

        // Settings is a page, not a tab: it covers the whole screen, including the
        // bar. It used to sit inside the tab area, so the bottom bar stayed
        // visible and kept a tab highlighted for a screen that was not that tab.
        //
        // It is composed AFTER the shop page on purpose: both are full-screen
        // surfaces, and in a Box the later child draws on top. The guest gate on
        // a shop row sets showSettings without closing the page, so with this
        // block first the settings page opened BEHIND the shop and a guest who
        // tapped «ادّعِ ملكية المحل» saw nothing happen.
        if (ui.showSettings) {
            BackHandler { vm.setShowSettings(false) }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(SntpColors.Sand)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                ScrollTab {
                    SettingsSection(
                        notifyEnabled = ui.notifyEnabled,
                        notifyHour = ui.notifyHour,
                        notifyMinute = ui.notifyMinute,
                        themeMode = ui.themeMode,
                        reputation = ui.reputation,
                        versionName = ui.versionName,
                        tier = ui.tier,
                        onNotifyToggle = onNotifyToggle,
                        onNotifyTime = { h, m -> vm.setNotificationsTime(h, m) },
                        onThemeMode = vm::setThemeMode,
                        onOpenBattery = { openBatterySettings(context) },
                        onPrivacy = { openUrl(context, PRIVACY_URL) },
                        onUpgrade = { vm.setShowUpgrade(true) },
                        onFeedback = { vm.showFeedback(true) },
                        onDeleteAccount = { vm.requestDeleteAccount() },
                        onClose = { vm.setShowSettings(false) },
                        traderEmail = ui.traderEmail,
                        traderConfirmed = ui.traderConfirmed,
                        traderPendingEmail = ui.traderPendingEmail,
                        traderBusy = ui.traderBusy,
                        traderResult = ui.traderResult,
                        showTraderAccount = true,
                        onLogoutTrader = { vm.logoutTrader() },
                        onResendConfirmation = { vm.resendTraderConfirmation() },
                        onOpenAccount = { vm.openAccount() },
                    )
                }
            }
        }

        PasswordResetDialog(
            visible = ui.passwordResetOpen,
            busy = ui.passwordResetBusy,
            result = ui.passwordResetResult,
            onSubmit = { vm.completePasswordReset(it) },
            onDismiss = { vm.dismissPasswordReset() },
        )

        // Account last: a lock on the shop page can open it while the page and
        // Settings are both still composed, and this one has to be on top.
        if (ui.showAccount) {
            BackHandler { vm.closeAccount() }
            // The page is full-screen, so a tap on its empty area must not reach
            // the bar underneath and switch tabs behind it.
            Box(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                TraderAuthScreen(
                    signedIn = ui.traderEmail != null,
                    confirmed = ui.traderConfirmed,
                    pendingEmail = ui.traderPendingEmail,
                    busy = ui.traderBusy,
                    result = ui.traderResult,
                    onSubmit = { e, p, register ->
                        if (register) vm.registerTrader(e, p) else vm.loginTrader(e, p)
                    },
                    onRecover = { vm.recoverTraderPassword(it) },
                    onResend = { email -> vm.resendTraderConfirmation() },
                    onClearResult = vm::clearTraderResult,
                    onDismiss = { vm.closeAccount() },
                )
            }
        }

        ForecastDialog(
            day = ui.forecastDay,
            result = ui.forecastResult,
            sending = ui.forecastSending,
            onSubmit = { status, opens, closes -> vm.submitForecast(status, opens, closes) },
            onDismiss = { vm.openForecast(null) },
        )

        if (ui.showFeedback) {
            FeedbackDialog(
                result = ui.feedbackResult,
                sending = ui.feedbackSending,
                onSubmit = { kind, text -> vm.submitFeedback(kind, text) },
                onDismiss = { vm.showFeedback(false) },
            )
        }

        AddShopDialog(
            visible = ui.showAddShop,
            result = ui.addShopResult,
            sending = ui.addShopSending,
            claiming = ui.claimingShopName ?: ui.claimingShop,
            onPickPhoto = { photoPicker.launch("image/*") },
            onUseLocation = { vm.useCurrentLocationForShop() },
            onSubmit = { name, category, phone -> vm.submitShop(name, category, phone) },
            onDismiss = { vm.showAddShop(false) },
        )

        if (ui.confirmDeleteAccount) {
            AlertDialog(
                onDismissRequest = vm::cancelDeleteAccount,
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(SntpShape.sheet),
                title = { Text(stringResource(R.string.settings_delete_account)) },
                text = { Text(stringResource(R.string.settings_delete_confirm)) },
                confirmButton = {
                    TextButton(onClick = vm::confirmDeleteAccount) {
                        Text(
                            stringResource(R.string.settings_delete_account),
                            color = SntpColors.Closed,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = vm::cancelDeleteAccount) {
                        Text(stringResource(R.string.cancel), color = SntpColors.TextSecondary)
                    }
                },
            )
        }

        // Deleting is a network round-trip that can fail, and the old flow showed
        // nothing at all: the dialog closed, the settings page stayed, and the
        // account was either gone (unconfirmed) or still there (unmentioned).
        if (ui.deletingAccount) {
            AlertDialog(
                onDismissRequest = {},
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(SntpShape.sheet),
                title = { Text(stringResource(R.string.settings_delete_account)) },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = SntpColors.DeepGreen,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.settings_delete_working))
                    }
                },
                confirmButton = {},
            )
        }

        if (ui.accountDeleted) {
            AlertDialog(
                onDismissRequest = vm::finishDeleteAccount,
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(SntpShape.sheet),
                title = { Text(stringResource(R.string.settings_delete_done_title)) },
                text = { Text(stringResource(R.string.settings_delete_done_body)) },
                confirmButton = {
                    TextButton(onClick = vm::finishDeleteAccount) {
                        Text(stringResource(R.string.done), fontWeight = FontWeight.Bold)
                    }
                },
            )
        }

        if (ui.deleteAccountFailed) {
            AlertDialog(
                onDismissRequest = vm::dismissDeleteError,
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(SntpShape.sheet),
                title = { Text(stringResource(R.string.settings_delete_failed_title)) },
                // The identity is kept on purpose, so the delete can be retried:
                // dropping it would have hidden the server rows forever.
                text = { Text(stringResource(R.string.settings_delete_failed_body)) },
                confirmButton = {
                    TextButton(onClick = vm::dismissDeleteError) {
                        Text(stringResource(R.string.ok), fontWeight = FontWeight.Bold)
                    }
                },
            )
        }

        UpgradeSheet(
            visible = ui.showUpgrade,
            billingReady = ui.billingReady,
            buyError = ui.buyError,
            prices = ui.prices,
            tier = ui.tier,
            activeSku = ui.activeSku,
            onDismiss = { vm.setShowUpgrade(false) },
            onBuy = { sku -> vm.buy(context as? android.app.Activity, sku) },
        )

        adShop?.let { shop ->
            RewardedDialog(
                shop = shop,
                sponsor = ui.sponsors.firstOrNull { it.slot == 3 },
                onContinue = {
                    vm.unlockShop(shop.id)
                    adShop = null
                },
                onDismiss = { adShop = null },
            )
        }

        // Last child of the screen on purpose: every full-page surface above
        // (shop, Settings) is drawn in the same Box, and only the last one is
        // guaranteed visible. A toast that explains why a lock opened Settings
        // is worthless underneath the Settings page.
        ui.toast?.let { msg ->
            ToastBanner(
                message = msg,
                onDismiss = vm::clearToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            )
        }
    }
}

/**
 * Brand, market and the one settings door. The market name is the switcher when
 * more than one market is configured; a bare text button used to be the only
 * hint that other markets existed.
 */
@Composable
private fun MarketTopBar(
    ui: UiState,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit = {},
    onSelectMarket: (String) -> Unit,
) {
    val context = LocalContext.current
    val language = dz.sntp.market.util.appLanguage(context)
    val settingsLabel = stringResource(R.string.open_settings)
    val accountLabel = stringResource(R.string.open_account)
    // At 200% the brand and the area need two lines each; capping them at one
    // cut the app's own name down to «س...» in the header of every screen.
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val headerLines = if (largeText) 2 else 1

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        // At 200 % the header is four lines tall. Centring the brand mark against
        // that put the tile beside the address line, away from the name it stands
        // for; it now sits on the first line with the title.
        verticalAlignment = if (largeText) Alignment.Top else Alignment.CenterVertically,
    ) {
        BrandMark(size = 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (ui.markets.size > 1) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .heightIn(min = 48.dp)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { expanded = true }
                            .padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = ui.currentMarket?.name(language)
                                ?: stringResource(R.string.market_name),
                            style = MaterialTheme.typography.titleMedium,
                            color = SntpColors.TextPrimary,
                            fontWeight = FontWeight.Black,
                            maxLines = headerLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = SntpColors.DeepGreen,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        ui.markets.forEach { m ->
                            DropdownMenuItem(
                                text = { Text(m.name(language)) },
                                onClick = {
                                    expanded = false
                                    onSelectMarket(m.slug)
                                },
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = ui.currentMarket?.name(language)
                        ?: stringResource(R.string.market_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Black,
                    maxLines = headerLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.market_area),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
                maxLines = headerLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        // Account is a first-class door, not a row buried in Settings: the
        // acceptance rule is two taps from the bar to the sign-up form.
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, SntpColors.Divider, CircleShape)
                .clickable(role = Role.Button, onClick = onOpenAccount)
                .semantics { contentDescription = accountLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (ui.traderEmail != null || ui.traderPendingEmail != null) {
                    Icons.Filled.AccountCircle
                } else {
                    // `material-icons-core` has no PersonAdd; Person is the
                    // account door in both states, the colour carries the state.
                    Icons.Filled.Person
                },
                contentDescription = null,
                tint = SntpColors.DeepGreen,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, SntpColors.Divider, CircleShape)
                .clickable(role = Role.Button, onClick = onOpenSettings)
                .semantics { contentDescription = settingsLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = null,
                tint = SntpColors.DeepGreen,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TodayTab(ui: UiState, vm: MainViewModel, onVote: (String) -> Unit) {
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        // `refreshing`, not `loading`: `loading` swaps the entire screen for the
        // skeleton and is only set on the first read, so binding the indicator to
        // it meant a pull, a resume-refresh and the Refresh button all ran with
        // no visible sign — the trader pulled, nothing moved, pulled again.
        isRefreshing = ui.refreshing,
        onRefresh = { vm.refresh() },
        modifier = Modifier.fillMaxSize(),
    ) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        StatusCard(ui, onProRequired = { vm.setShowUpgrade(true) })
        Spacer(Modifier.height(14.dp))
        DetailRows(ui)
        Spacer(Modifier.height(14.dp))
        VoteSection(
            voting = ui.voting,
            pending = ui.pendingVotes,
            onVote = onVote,
            myVoteStatus = ui.myVoteStatus,
            myVoteCutoff = ui.myVoteCutoff,
            isTrader = ui.isTrader,
            onRegisterTrader = { vm.requestTraderSignIn() },
        )
        Spacer(Modifier.height(14.dp))
        SntpButton(
            text = stringResource(R.string.refresh),
            onClick = { vm.refresh() },
            modifier = Modifier.fillMaxWidth(),
            style = SntpButtonStyle.Secondary,
            icon = Icons.Filled.Refresh,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.settings_disclaimer),
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(28.dp))
    }
    }
}

@Composable
private fun ScrollTab(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        content()
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun LoadingScreen() {
    // A skeleton in the shape of the screen it precedes, not a spinner over a
    // blank page: the trader's first sight of the app should already look like
    // the answer - hero on top, details under it - and settle into place when
    // the state arrives instead of swapping a void for a card.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SntpColors.Sand)
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .width(150.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SntpColors.Divider.copy(alpha = 0.55f)),
            )
        }
        Spacer(Modifier.height(22.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(SntpColors.BrandBar.copy(alpha = 0.20f)),
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(SntpColors.Divider.copy(alpha = 0.45f)),
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(86.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(SntpColors.Divider.copy(alpha = 0.35f)),
        )
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                color = SntpColors.DeepGreen,
                strokeWidth = 3.dp,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.loading),
                style = MaterialTheme.typography.bodyMedium,
                color = SntpColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(34.dp))
    }
}

@Composable
private fun SntpBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val items: List<Pair<Int, ImageVector>> = listOf(
        R.string.tab_today to Icons.Filled.Home,
        R.string.tab_week to Icons.Filled.DateRange,
        R.string.tab_shops to Icons.Filled.ShoppingCart,
        R.string.tab_history to Icons.Filled.List,
        R.string.tab_offers to Icons.Filled.Star,
    )
    // At 200 % the five full words no longer fit five equal columns: they ran
    // edge to edge and read as one sentence. The short forms say the same thing
    // in the same place; the screen reader and the selected tab keep the full
    // name.
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val shortItems: List<Int> = listOf(
        R.string.tab_today_short,
        R.string.tab_week_short,
        R.string.tab_shops_short,
        R.string.tab_history_short,
        R.string.tab_offers_short,
    )
    // A hand-built bar instead of NavigationBar: the Material bar is a fixed
    // 80dp, so at 200% font scale its labels are clipped to the icon. This one
    // wraps its content and grows, which is the only behaviour that survives the
    // accessibility font sizes this app is tested at.
    Surface(color = SntpColors.BrandBar, contentColor = SntpColors.TextOnDark) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            items.forEachIndexed { index, (labelRes, icon) ->
                val active = index == selected
                val tint = if (active) SntpColors.Amber else SntpColors.TextOnDark.copy(alpha = 0.62f)
                // The caption may be abbreviated at large text sizes; the
                // announcement is always the full tab name.
                val fullLabel = stringResource(labelRes)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .selectable(
                            selected = active,
                            onClick = { onSelect(index) },
                            role = Role.Tab,
                        )
                        .semantics { contentDescription = fullLabel }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    TabBarLabel(
                        text = stringResource(if (largeText) shortItems[index] else labelRes),
                        tint = tint,
                        bold = active,
                    )
                }
            }
        }
    }
}

/**
 * One bottom-bar caption, kept on a single line at every font scale.
 *
 * These labels are single Arabic words with no space to break at, so past 150 %
 * they wrapped mid-word — «العرو / ض» — and the only navigation in the app became
 * unreadable. The word is measured and the size reduced only until it fits one
 * line, with a floor: an icon alone would lose its label, and shrinking a word
 * further would stop being text a person can read.
 */
@Composable
private fun TabBarLabel(text: String, tint: Color, bold: Boolean) {
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.labelSmall
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth
        val size = remember(text, widthPx, base, fontScale) {
            var candidate = base.fontSize.value
            while (candidate > 8f) {
                val measured = measurer.measure(
                    text = AnnotatedString(text),
                    style = base.copy(fontSize = candidate.sp),
                    maxLines = 1,
                    softWrap = false,
                )
                if (measured.size.width <= widthPx) break
                candidate -= 0.5f
            }
            candidate.sp
        }
        Text(
            text = text,
            style = base.copy(fontSize = size),
            color = tint,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ToastBanner(message: VoteMessage, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val textRes = when (message) {
        VoteMessage.SENT -> R.string.vote_sent
        VoteMessage.QUEUED -> R.string.vote_queued
        VoteMessage.NEED_LOCATION -> R.string.vote_need_location
        VoteMessage.TOO_FAR -> R.string.vote_too_far
        VoteMessage.ALREADY_VOTED -> R.string.vote_already
        VoteMessage.RATE_LIMITED -> R.string.vote_rate_limited
        // "Retry" is what a button says, not what a failed vote says. A permanent
        // refusal (device blocked, market unknown) was never queued, so inviting a
        // retry promised an action that could not work.
        VoteMessage.FAILED -> R.string.vote_failed
        VoteMessage.AD_REQUESTED -> R.string.ad_request_sent
        VoteMessage.AD_REQUEST_PENDING -> R.string.ad_request_pending
        VoteMessage.AD_REQUEST_FAILED -> R.string.ad_request_failed
        VoteMessage.FREE_BOOST_GRANTED -> R.string.free_boost_granted
        VoteMessage.FREE_BOOST_ALREADY -> R.string.free_boost_already
        VoteMessage.FREE_BOOST_PRO_REQUIRED -> R.string.free_boost_pro_required
        VoteMessage.FREE_BOOST_FAILED -> R.string.free_boost_failed
        VoteMessage.BILLING_FAILED -> R.string.billing_failed
        VoteMessage.BILLING_PENDING -> R.string.billing_pending
        VoteMessage.VOTE_CLOSED -> R.string.vote_window_closed
        VoteMessage.DAY_SETTLED -> R.string.vote_settled
        VoteMessage.TRADER_REQUIRED -> R.string.trader_required_toast
        VoteMessage.TRADER_SIGN_IN -> R.string.trader_signin_toast
        VoteMessage.SHOP_DELETED -> R.string.shop_deleted_toast
        VoteMessage.SHOP_DELETE_FAILED -> R.string.shop_delete_failed
        VoteMessage.SHOP_OPEN_CONFIRMED -> R.string.shop_presence_open_done
        VoteMessage.SHOP_CLOSED_CONFIRMED -> R.string.shop_presence_closed_done
        VoteMessage.SHOP_PRESENCE_TOO_SOON -> R.string.shop_presence_too_soon
        VoteMessage.SHOP_PRESENCE_FAILED -> R.string.shop_presence_failed
        VoteMessage.SHOP_HOURS_SAVED -> R.string.shop_hours_saved
        VoteMessage.SHOP_HOURS_FAILED -> R.string.shop_hours_failed
    }
    val (icon, foreground, background) = when (message) {
        VoteMessage.SENT -> Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.QUEUED -> Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.NEED_LOCATION ->
            Triple(Icons.Filled.LocationOn, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.TOO_FAR ->
            Triple(Icons.Filled.LocationOn, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.ALREADY_VOTED ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.RATE_LIMITED ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.AD_REQUESTED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.AD_REQUEST_PENDING ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.AD_REQUEST_FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.FREE_BOOST_GRANTED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.FREE_BOOST_ALREADY ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.FREE_BOOST_PRO_REQUIRED ->
            Triple(Icons.Filled.Star, SntpColors.AmberDark, SntpColors.Amber.copy(alpha = 0.16f))
        VoteMessage.FREE_BOOST_FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.BILLING_FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.BILLING_PENDING ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.VOTE_CLOSED ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.DAY_SETTLED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.TRADER_REQUIRED ->
            Triple(Icons.Filled.Person, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.TRADER_SIGN_IN ->
            Triple(Icons.Filled.Person, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.SHOP_DELETED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.SHOP_DELETE_FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.SHOP_OPEN_CONFIRMED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.SHOP_CLOSED_CONFIRMED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.SHOP_PRESENCE_TOO_SOON ->
            Triple(Icons.Filled.Info, SntpColors.Unknown, SntpColors.UnknownBg)
        VoteMessage.SHOP_PRESENCE_FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
        VoteMessage.SHOP_HOURS_SAVED ->
            Triple(Icons.Filled.CheckCircle, SntpColors.Open, SntpColors.OpenBg)
        VoteMessage.SHOP_HOURS_FAILED ->
            Triple(Icons.Filled.Warning, SntpColors.Closed, SntpColors.ClosedBg)
    }
    LaunchedEffect(message) {
        delay(4000)
        onDismiss()
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, SntpColors.Divider),
        shadowElevation = 10.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(
                icon = icon,
                tint = foreground,
                background = background,
                size = 38.dp,
                corner = 12.dp,
                iconSize = 20.dp,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(textRes),
                style = MaterialTheme.typography.bodyMedium,
                color = SntpColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/**
 * The notification page for this app. Android 13+ lets the user withdraw the
 * permission permanently, and from then on the in-app request does nothing; this
 * screen is the only place it can be granted again.
 */
private fun openNotificationSettings(context: android.content.Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
    }
    runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Takes the user where they can exempt this app from the battery killer — the
 * single setting that decides whether the 05:00 notification arrives at all on
 * Xiaomi, Oppo and Huawei.
 *
 * The first intent used to be ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, which
 * needs the REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission declared in the
 * manifest. It is not declared — and it is a Play-restricted permission that
 * requires a declaration form — so the call always threw SecurityException, was
 * swallowed by the runCatching below, and the user landed on the app-info page:
 * a screen with no battery exemption on most OEMs, from a button promising one.
 *
 * ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS opens the exemption list itself and
 * needs no permission, which is exactly the trade this wants.
 */
private fun openBatterySettings(context: android.content.Context) {
    val intents = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        })
    }
    for (i in intents) {
        if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
