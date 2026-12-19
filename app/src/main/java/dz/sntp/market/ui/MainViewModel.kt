package dz.sntp.market.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dz.sntp.market.BuildConfig
import dz.sntp.market.SntpApp
import dz.sntp.market.data.billing.BillingManager
import dz.sntp.market.data.model.AdItem
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.Entitlement
import dz.sntp.market.data.model.ForecastSummary
import dz.sntp.market.data.model.Freshness
import dz.sntp.market.data.model.MarketState
import dz.sntp.market.data.model.MarketStatus
import dz.sntp.market.data.model.Shop
import dz.sntp.market.data.model.Source
import dz.sntp.market.data.model.Sponsor
import dz.sntp.market.data.model.Tier
import dz.sntp.market.data.model.VoteMessage
import dz.sntp.market.data.model.VoteOutcome
import dz.sntp.market.data.repo.AdFeed
import dz.sntp.market.data.repo.PendingVotes
import dz.sntp.market.data.remote.ApiException
import dz.sntp.market.notify.Notifier
import dz.sntp.market.notify.Scheduler
import dz.sntp.market.util.MarketTime
import dz.sntp.market.widget.StatusWidgetProvider
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val loading: Boolean = true,
    /**
     * A refresh is in flight over content that is already on screen.
     *
     * Deliberately separate from [loading]: `loading` swaps the whole screen for
     * the skeleton, which is only honest on the very first read. A pull, a
     * resume-refresh or the Refresh button keeps the rows visible and needs the
     * other signal — the pull indicator. Bound to `loading` it never appeared,
     * so the trader pulled, saw nothing move, and pulled again.
     */
    val refreshing: Boolean = false,
    val state: MarketState = MarketState.unknown(Freshness.CACHED),
    val week: List<DaySchedule> = emptyList(),
    val shops: List<Shop> = emptyList(),
    val adItems: List<AdItem> = emptyList(),
    /**
     * True when the offers request failed (no signal, server down). The tab must
     * say "unreachable", never "there are no offers": an empty list that came
     * from a dead connection read as a market with nothing to sell.
     */
    val adsUnreachable: Boolean = false,
    val forecasts: Map<String, ForecastSummary> = emptyMap(),
    val sponsors: List<Sponsor> = emptyList(),
    val history: Map<String, String> = emptyMap(),
    /**
     * True when [history] was not read from the server in this launch — either
     * because it came from disk, or because the fetch failed with nothing cached.
     * The screen needs both facts and the map cannot carry the difference.
     */
    val historyCached: Boolean = false,
    val pendingVotes: Int = 0,
    /** True when this device's profile carries the admin role - gates the review queue UI. */
    val isAdmin: Boolean = false,
    /** Advertiser ad requests awaiting the owner's activation. Admin only. */
    val pendingAdRequests: List<dz.sntp.market.data.model.AdRequest> = emptyList(),
    /** This install's stable device id, to recognise the caller's own shops. */
    val myDeviceId: String = "",
    /** Trader email account state (null email = guest). */
    val traderEmail: String? = null,
    val traderConfirmed: Boolean = false,
    val isTrader: Boolean = false,
    val traderBusy: Boolean = false,
    /** Last trader-auth outcome for the settings dialog: pending | signed | failed. */
    val traderResult: String? = null,
    /** Email awaiting inbox confirmation (no session yet, so claims are empty). */
    val traderPendingEmail: String? = null,
    /** A recovery deep link adopted a session: the reset-password dialog shows. */
    val passwordResetOpen: Boolean = false,
    /** The exact adopted recovery token the reset submit must act on. */
    val adoptedRecoveryToken: String? = null,
    val passwordResetBusy: Boolean = false,
    /** settled | failed — shown inside the reset dialog. */
    val passwordResetResult: String? = null,
    /** The trader's current vote for today ("open"/"closed"), null if none yet. */
    val myVoteStatus: String? = null,
    /** Today's vote cutoff label (market close, else 15:00), for the edit hint. */
    val myVoteCutoff: String? = null,
    val voting: Boolean = false,
    val toast: VoteMessage? = null,
    val configured: Boolean = false,
    val reputation: Int = 100,
    val notifyEnabled: Boolean = true,
    val notifyHour: Int = 5,
    /** Minute of the morning anchor. Persisted since the first release, never editable until now. */
    val notifyMinute: Int = 0,
    val themeMode: Int = 0,
    val tier: Tier = Tier.FREE,
    val isPro: Boolean = false,
    val billingReady: Boolean = false,
    val prices: Map<String, String> = emptyMap(),
    val buyError: Boolean = false,
    val showUpgrade: Boolean = false,
    /**
     * The SKU this device is actually paying for, when the subscription came from
     * Play. The sheet offers monthly and yearly and both map to PRO, so the tier
     * alone cannot say which row is the active one.
     */
    val activeSku: String? = null,
    /** This month's automatic Pro free boost is already spent (any shop). */
    val freeBoostClaimed: Boolean = false,
    /** The free-boost claim is on the wire; the button must not fire twice. */
    val freeBoostBusy: Boolean = false,
    /** A presence tap is on the wire. */
    val presenceBusy: Boolean = false,
    /** A week save is on the wire. */
    val hoursBusy: Boolean = false,
    val unlockedShops: Set<String> = emptySet(),
    /**
     * The shop whose page is open, by id. Lifted out of the screen on purpose:
     * while it lived in `MainScreen`'s `remember`, only the directory could
     * open a shop, so an offer card that knows its `shop_id` had no way to
     * reach the shop it belongs to.
     */
    val openShopId: String? = null,
    val tab: Int = 0,
    val markets: List<dz.sntp.market.data.model.MarketInfo> = emptyList(),
    val currentMarket: dz.sntp.market.data.model.MarketInfo? = null,
    val confirmDeleteAccount: Boolean = false,
    /** True while the delete request is on the wire, so it cannot be sent twice. */
    val deletingAccount: Boolean = false,
    /** The server confirmed the deletion; the app has to say so and start over. */
    val accountDeleted: Boolean = false,
    /** The server refused or was unreachable: nothing was deleted. */
    val deleteAccountFailed: Boolean = false,
    val showAddShop: Boolean = false,
    val showSettings: Boolean = false,
    /**
     * The account screen, opened by the toolbar button and by every lock that
     * asks for an account. It is a screen of its own now: the dialog it replaces
     * could not show the password, named one failure out of six, and was
     * unreachable from anywhere but Settings.
     */
    val showAccount: Boolean = false,
    val forecastDay: String? = null,
    val forecastResult: String? = null,
    /** True while the request is in flight, so the sheet cannot be submitted twice. */
    val forecastSending: Boolean = false,
    val showFeedback: Boolean = false,
    val feedbackResult: String? = null,
    val feedbackSending: Boolean = false,
    val addShopResult: String? = null,
    val addShopSending: Boolean = false,
    /** Shop being claimed, when the dialog is an ownership claim rather than a new shop. */
    val claimingShop: String? = null,
    /** Display name for the claim dialog heading (the id alone read as a UUID). */
    val claimingShopName: String? = null,
    /** Prepared WebP bytes for the claim, kept in memory only until submitted. */
    val pendingPhoto: Boolean = false,
    /** A fix the user accepted for the claim; null means "no pin". */
    val shopLat: Double? = null,
    val shopLng: Double? = null,
    val versionName: String = BuildConfig.VERSION_NAME,
    val onboarded: Boolean = true,
    /** False until local preferences have been read; avoids a one-frame flash of the main UI. */
    val booted: Boolean = false,
)

class MainViewModel : ViewModel() {

    private val app get() = SntpApp.instance
    private val repo get() = app.marketRepository
    private val votes get() = app.voteRepository
    private val prefs get() = app.prefs
    private val billing = BillingManager(app)

    /** Shop whose ad boost is being bought; set at tap time, consumed by the callback. */
    @Volatile
    private var pendingBoostShopId: String? = null

    /** Boosts already reported this process, so a replayed one complains once. */
    private val announcedBoostFailures: MutableSet<String> =
        java.util.Collections.synchronizedSet(mutableSetOf())

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        billing.onPurchased = { sku, token, onVerified ->
            if (sku in BillingManager.ONE_TIME_SKUS) {
                // Consumable ad boost: the server verifies + consumes + grants
                // the campaign. No entitlement tier changes locally.
                viewModelScope.launch {
                    // Persisted shop wins: the in-memory field dies with the
                    // process, and a relaunch replaying this purchase would
                    // otherwise verify a paid boost against no shop (or the
                    // wrong one after overlapping buys).
                    val shopId = prefs.pendingBoostShop() ?: pendingBoostShopId.orEmpty()
                    if (shopId.isBlank()) {
                        // Nothing to grant it against (prefs wiped, or the buy came
                        // from another device). Telling the user "billing failed" on
                        // every cold start, forever, would be a permanent complaint
                        // with no action behind it; the token stays owned and is
                        // replayed again next launch in case a shop shows up.
                        onVerified(false)
                        return@launch
                    }
                    // restore() replays an owned boost on every reconnect, so a
                    // token the server keeps rejecting would raise the same toast
                    // each time. One complaint per token per process is enough.
                    val announced = announcedBoostFailures.add(token)
                    val ok = app.entitlements.verifyAdBoost(sku, token, shopId)
                    // Clear the persisted shop ONLY on success: on a transient
                    // failure (offline, 5xx) Play redelivers the still-owned
                    // token on the next launch, and clearing here stranded it
                    // against no shop forever. A definitive server rejection
                    // also clears — retrying it can never succeed. Until the
                    // repository can distinguish the two, keep on ANY failure:
                    // a kept shop id is harmless (the verify call re-checks
                    // ownership server-side every time).
                    if (ok) {
                        pendingBoostShopId = null
                        runCatching { prefs.setPendingBoostShop(null) }
                    }
                    onVerified(ok)
                    if (ok) {
                        refresh()
                    } else if (announced) {
                        showToast(VoteMessage.BILLING_FAILED)
                    }
                }
            } else {
                viewModelScope.launch {
                    val (e, serverVerified) = app.entitlements.grantFromPlay(sku, token)
                    // Verification is what the server decided, not the stored
                    // source: a kept promo/admin grant must still acknowledge.
                    val verified = serverVerified && e.tier != Tier.FREE
                    onVerified(verified)
                    _ui.update { state ->
                        if (!verified) {
                            // Server verification or the entitlement write failed. Keep
                            // the sheet open so the user can retry; closing it while
                            // marking the SKU active locked them out of buying again.
                            state.copy(buyError = true)
                        } else {
                            state.copy(
                                tier = e.tier,
                                isPro = e.isPro,
                                showUpgrade = false,
                                activeSku = sku,
                                buyError = false,
                            )
                        }
                    }
                }
            }
        }
        billing.onBillingError = { kind ->
            if (kind == "pending") {
                showToast(VoteMessage.BILLING_PENDING)
            } else {
                _ui.update { it.copy(buyError = true) }
                showToast(VoteMessage.BILLING_FAILED)
            }
        }
        billing.connect()
        viewModelScope.launch {
            billing.ready.collect { ready ->
                _ui.update { it.copy(billingReady = ready) }
            }
        }
        viewModelScope.launch {
            billing.prices.collect { prices ->
                _ui.update { it.copy(prices = prices) }
            }
        }

        viewModelScope.launch {
            val stored = app.entitlements.current()
            // Only a *live* Play row has an active SKU. `current()` already turns an
            // expired entitlement into FREE, so the stored SKU has to be dropped with
            // it: keeping it marked a row "current" for a lapsed subscriber and
            // disabled every buy button, leaving them unable to resubscribe.
            val liveSku = if (stored.tier != Tier.FREE && stored.source == "play") {
                prefs.playSku()
            } else {
                null
            }
            _ui.update {
                it.copy(
                    notifyEnabled = prefs.notifyEnabled.first(),
                    notifyHour = prefs.notifyHour.first(),
                    notifyMinute = prefs.notifyMinute.first(),
                    themeMode = prefs.themeMode(),
                    tier = stored.tier,
                    isPro = stored.isPro,
                    activeSku = liveSku,
                    unlockedShops = prefs.unlockedShops(),
                    onboarded = prefs.onboarded(),
                    booted = true,
                )
            }
            // A confirmed-email session from before trader roles existed (or
            // from a confirmation link) earns the role here, once per cold
            // start: become_trader() is idempotent server-side and refuses
            // unconfirmed callers, so this can only lift, never demote.
            runCatching { app.auth.promoteConfirmedEmailIfNeeded() }
            refreshTraderState()
            // The server may know better (promo grant made on another install).
            runCatching { app.entitlements.syncFromServer() }.getOrNull()?.let { e ->
                // A server grant (promo or admin) is not a Play subscription, so no
                // Play row is current and the sheet must not claim one is. A live
                // Play row survives syncFromServer untouched — save() refuses to
                // overwrite it — and keeps its SKU.
                val sku = if (e.source == "play") _ui.value.activeSku else null
                _ui.update { it.copy(tier = e.tier, isPro = e.isPro, activeSku = sku) }
            }
            // Rows from disk before the first network call, so the screen opens
            // on the market the phone already knows. `refresh` then turns
            // `refreshing` on and replaces them with server truth.
            hydrateFromCache()
        }
        refresh(initial = true)
    }

    private var lastRefreshAt = 0L

    /**
     * Puts whatever is on disk on screen before the first network read starts.
     *
     * The gate used to be `loading`, and `loading` was only cleared by a refresh
     * that had already waited on six server calls with an 18-second timeout
     * each. On a weak signal inside the market that meant a skeleton for up to a
     * minute and a half, every cold start, over data the phone already had.
     *
     * Only the market state and the directory are hydrated: they are the two
     * reads that are cached to disk as they arrive, and the ones the first screen
     * actually draws. Everything else keeps its empty value and lands with the
     * refresh. The state comes back as CACHED/STALE, so the card's own caveat row
     * says how old it is — opening from disk must never look like a live answer.
     */
    private suspend fun hydrateFromCache() {
        // Nothing selected yet means the app opens on its configured market, the
        // same one the first refresh will choose. Reading the null slug here would
        // hydrate from a cache key no save ever writes.
        val slug = prefs.selectedMarket() ?: repo.marketSlug
        val cachedState = runCatching { repo.cachedStateOnly(slug) }.getOrNull()
        val cachedShops = runCatching { repo.loadShopsFromCache(slug) }.getOrNull()
        if (cachedState == null && cachedShops.isNullOrEmpty()) return
        _ui.update {
            it.copy(
                state = cachedState ?: it.state,
                shops = cachedShops?.takeIf { s -> s.isNotEmpty() } ?: it.shops,
                // The rows are real, so the skeleton is a lie the moment they
                // exist. `refreshing` is the honest flag from here on.
                loading = false,
            )
        }
    }

    /**
     * Called when the screen comes back to the foreground. The market can open and
     * shut inside one morning, so a state older than a few minutes is not worth
     * showing as current; the screen would otherwise lie from lunchtime onward.
     */
    fun refreshIfStale() {
        val age = System.currentTimeMillis() - lastRefreshAt
        if (age > RESUME_REFRESH_MS) refresh()
    }

    /**
     * The slug every write must name. Read from the market on screen, not from the
     * repository's mutable default: a refresh that switched markets while a
     * forecast was being typed would otherwise file the trader's vote under the
     * market he just left.
     */
    private fun currentSlug(): String =
        _ui.value.currentMarket?.slug ?: repo.marketSlug

    /**
     * Increments on every refresh. A refresh is six concurrent reads and a
     * sequence of state writes, so two of them overlap whenever the user resumes
     * the screen while a pull is still in flight — and the slower one used to win,
     * writing the previous market's rows back over the one just selected. Each
     * refresh now stamps its generation and drops its own results if a newer one
     * started while it was fetching.
     */
    private var refreshGeneration = 0

    fun refresh(initial: Boolean = false) {
        lastRefreshAt = System.currentTimeMillis()
        val generation = ++refreshGeneration
        viewModelScope.launch {
            if (initial && _ui.value.state.source == Source.SEED) {
                // Only a genuinely empty screen earns the skeleton. Rows that
                // came from disk are already drawn, and swapping them out for a
                // skeleton put the market the user was reading behind a spinner.
                _ui.update { it.copy(loading = true) }
            } else {
                _ui.update { it.copy(refreshing = true) }
            }
            // Cleared in a finally rather than at the last write: every
            // "a newer refresh owns the screen" path inside returns early, and
            // flags only cleared by the winning run stayed up forever when the
            // last refresh of a burst was itself superseded.
            try {
                // Pick up the market the user chose (widget and worker read the same key).
                val selected = prefs.selectedMarket()
                val markets = runCatching { repo.loadMarkets() }
                    .getOrDefault(listOf(repo.seedMarketInfo()))
                val chosen = markets.firstOrNull { it.slug == selected }
                    ?: markets.firstOrNull { it.slug == repo.marketSlug }
                    ?: markets.firstOrNull()
                    ?: repo.seedMarketInfo()
                // A newer refresh owns the screen now: applying this run's market
                // (config slug + UI) would rewrite the market the user just
                // selected, before the generation check further down ever ran.
                if (generation != refreshGeneration) return@launch
                repo.config.marketSlug = chosen.slug
                val slug = chosen.slug
                _ui.update { it.copy(markets = markets, currentMarket = chosen) }

                // Six independent calls were run one after another. Each has an 18-second
                // call timeout, and inside the market the signal is barely alive, so the
                // spinner could sit for a minute and a half while the trader stood at the
                // gate. They do not depend on each other: run them together.
                val state = async { repo.loadState(slug) }
                val week = async { repo.loadWeek(slug) }
                val shops = async {
                    // shops_public computes `mine` from auth.uid(): the read needs
                    // the real session JWT, established here on cold start rather
                    // than hoping another path cached one first.
                    val bearer = app.auth.ensureIdentity().getOrNull() ?: app.auth.bearer()
                    repo.loadShops(slug, bearer = bearer)
                }
                val sponsors = async { repo.loadSponsors() }
                val history = async { repo.loadHistory(slug) }
                // Offers are granted to `authenticated` only, so the read needs the
                // anonymous session JWT; without it the answer is 401 and the tab
                // shows the empty state forever.
                val ads = async {
                    // bearer() falls back to the anon key when no session exists
                    // yet, which silently 401'd this authenticated-only read on
                    // cold start. Establish identity first, fall back second.
                    val bearer = app.auth.ensureIdentity().getOrNull() ?: app.auth.bearer()
                    repo.loadAdItems(slug, bearer = bearer)
                }
                val forecasts = async { repo.loadForecasts(slug = slug) }
                val announcements = async { repo.loadAnnouncements(slug) }
                // Ask the server for the score it actually computed; the cached value
                // is only a fallback for the offline case.
                val rep = async { votes.syncReputation() ?: prefs.reputation() }

                val stateV = runCatching { state.await() }.getOrElse { _ui.value.state }
                val weekV = runCatching { week.await() }.getOrElse { _ui.value.week }
                val shopsV = runCatching { shops.await() }.getOrElse { _ui.value.shops }
                val sponsorsV = runCatching { sponsors.await() }.getOrElse { _ui.value.sponsors }
                // The fallback keeps the flag that came with the map it is keeping.
                // Holding the old rows while asserting `false` ("read from the server
                // just now") drew a stale archive with no caveat at all — the one thing
                // the flag exists to prevent.
                val historyV = runCatching { history.await() }
                    .getOrElse { _ui.value.history to _ui.value.historyCached }
                val repV = runCatching { rep.await() }.getOrElse { _ui.value.reputation }
                val adsV = runCatching { ads.await() }.getOrElse {
                    AdFeed(_ui.value.adItems, unreachable = true)
                }
                val forecastV = runCatching {
                    val days = forecasts.await()
                    val ann = announcements.await()
                    // Announcement-only days (ranges with no forecast rows) must
                    // reach the week screen too: mergeDay already handles a
                    // missing forecast map entry, but iterating days.keys alone
                    // dropped those days before it ever ran.
                    (days.keys + ann.keys).associate { key ->
                        key.toString() to repo.mergeDay(days, ann, key)
                    }
                }.getOrElse { emptyMap() }

                // The spec asks for a notification when the state changes, not only at
                // dawn. Compared against the last status this device saw, so a change
                // the user already saw does not push again, and only for real server
                // truth: a seed guess flipping to UNKNOWN is not news.
                // A newer refresh already owns the screen. Writing here would replace
                // the market it just selected with this run's older rows.
                if (generation != refreshGeneration) return@launch

                notifyStateChange(stateV, generation)

                // notifyStateChange suspends: a newer refresh may have started
                // meanwhile, and writing this run's rows over theirs is exactly
                // the stale-overwrite the guard exists to prevent.
                if (generation != refreshGeneration) return@launch

                _ui.update {
                    it.copy(
                        // A thrown call must never leave the app on the spinner forever;
                        // the fallbacks above keep the last good values on screen.
                        loading = false,
                        state = stateV,
                        week = weekV,
                        shops = shopsV,
                        sponsors = sponsorsV,
                        adItems = adsV.items,
                        adsUnreachable = adsV.unreachable,
                        forecasts = forecastV,
                        history = historyV.first,
                        historyCached = historyV.second,
                        pendingVotes = PendingVotes.count(app),
                        configured = repo.isConfigured,
                        reputation = repV,
                    )
                }
                // Anything queued while offline goes out on the next successful read.
                //
                // The flush changes the answer. Those votes are the trader's own
                // observations from inside the market, the server recomputes the state
                // the moment they land, and the read above happened *before* they were
                // sent — so the screen kept showing the pre-flush verdict while the
                // server already held his vote. He sees "غير مؤكد", concludes the app
                // lost it, taps again, and the 20-minute rule refuses him. Re-read
                // whenever something actually arrived.
                val sent = runCatching { votes.flushPending() }.getOrDefault(0)
                if (sent > 0 && generation == refreshGeneration) {
                    runCatching { repo.loadState(slug) }.getOrNull()?.let { fresh ->
                        if (generation != refreshGeneration) return@launch
                        notifyStateChange(fresh, generation)
                        if (generation != refreshGeneration) return@launch
                        _ui.update { it.copy(state = fresh) }
                    }
                    // The calendar is written by the same server function that recomputes
                    // the state, so a vote that just landed usually turns today's cell
                    // from empty into a real day. It was fetched before the flush and
                    // never refetched: the card said "مفتوح" while the history tab, one
                    // tap away, still drew today as "لا سجل" — the app contradicting
                    // itself about the same vote.
                    runCatching { repo.loadHistory(slug) }.getOrNull()?.let { fresh ->
                        if (generation != refreshGeneration) return@launch
                        _ui.update { it.copy(history = fresh.first, historyCached = fresh.second) }
                    }
                }
                // The counter above was read before the flush, so a queue that just
                // drained kept advertising "votes waiting to send" over an empty file.
                val left = PendingVotes.count(app)
                if (left != _ui.value.pendingVotes && generation == refreshGeneration) {
                    _ui.update { it.copy(pendingVotes = left) }
                }

                // The review queue exists only in the admin flavor, and only for
                // the admin profile. is_admin() is asked over RPC with the
                // caller's own JWT, and the pending list only loads when it answers
                // true - for everyone else RLS would return empty anyway, but
                // asking costs a round trip nobody needs. The public build never
                // asks at all: the queue UI is not compiled into it.
                val session = if (dz.sntp.market.BuildConfig.IS_ADMIN_APP) {
                    runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
                } else {
                    null
                }
                val admin = session != null && repo.loadIsAdmin(session)
                if (generation != refreshGeneration) return@launch
                _ui.update {
                    it.copy(
                        isAdmin = admin,
                        myDeviceId = prefs.deviceId,
                        pendingAdRequests = if (admin) it.pendingAdRequests else emptyList(),
                    )
                }
                if (admin) {
                    val pending = repo.loadPendingAdRequests(session)
                    if (generation == refreshGeneration) {
                        _ui.update { it.copy(pendingAdRequests = pending) }
                    }
                }

                // Trader identity rides the same session: email claims come from
                // the JWT itself, the role from is_trader() - asked only when an
                // email is actually present, so guests cost no round trip.
                val (traderEmail, traderConfirmed) = app.auth.traderClaims()
                val trader = if (traderEmail != null && traderConfirmed) {
                    val s = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
                    repo.loadIsTrader(s)
                } else {
                    false
                }
                if (generation == refreshGeneration) {
                    _ui.update {
                        it.copy(
                            traderEmail = traderEmail,
                            traderConfirmed = traderConfirmed,
                            isTrader = trader,
                        )
                    }
                }
                if (trader && generation == refreshGeneration) {
                    val voteSlug = slug
                    val s = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
                    val mine = repo.loadMyTraderVoteToday(s, voteSlug, MarketTime.isoDay())
                    // Both awaits above suspend: a newer refresh (market switch)
                    // may own the screen now, and its week/slug differ from this
                    // run's. Recheck before writing, over the captured slug.
                    if (generation != refreshGeneration) return@launch
                    val cutoff = _ui.value.week
                        .firstOrNull { it.day == MarketTime.today().dayOfWeek.value }
                        ?.close ?: "15:00"
                    _ui.update { it.copy(myVoteStatus = mine, myVoteCutoff = cutoff) }
                } else if (generation == refreshGeneration) {
                    _ui.update { it.copy(myVoteStatus = null, myVoteCutoff = null) }
                }

                // The widget shows the same cached row the screen does, so a refresh is
                // exactly when it needs redrawing. Its own 30-minute tick cannot know
                // that the app just learned something newer.
                runCatching { StatusWidgetProvider.updateAll(app) }
            } finally {
                // Only the owning run puts the indicator down: a superseded one
                // that cleared it would blink the spinner off under the refresh
                // that replaced it. `loading` goes with it: the first load can
                // itself be superseded (the user pulls or resumes before it
                // lands), and the run that replaced it never clears `loading` —
                // the screen then stayed on the skeleton over data already
                // fetched.
                if (generation == refreshGeneration) {
                    _ui.update { it.copy(refreshing = false, loading = false) }
                }
            }
        }
    }

    fun selectTab(index: Int) = _ui.update { it.copy(tab = index) }

    /**
     * Opens one shop's page from anywhere - the directory, an offer card, a
     * follow notification. Keeping the id (not the object) means the page is
     * resolved against the freshest list every recomposition, so a presence
     * tap inside the page redraws it instead of freezing the row it opened on.
     */
    fun openShop(id: String) = _ui.update { it.copy(openShopId = id) }

    fun closeShop() = _ui.update { it.copy(openShopId = null) }

    fun markOnboarded() {
        _ui.update { it.copy(onboarded = true) }
        viewModelScope.launch { runCatching { prefs.setOnboarded() } }
    }

    fun setShowSettings(show: Boolean) = _ui.update { it.copy(showSettings = show) }

    /**
     * Every "you need an account for this" lock lands here: the account screen
     * opens on its welcome step so a guest reads why before he is asked for a
     * password, and the toast says which action asked. One entry point so the
     * four locks cannot drift into three different arrivals.
     */
    fun requestTraderSignIn() {
        _ui.update {
            it.copy(
                showAccount = true,
                toast = VoteMessage.TRADER_SIGN_IN,
            )
        }
    }

    /** The toolbar's account button: the same screen, no toast. */
    fun openAccount() {
        _ui.update { it.copy(showAccount = true) }
    }

    fun closeAccount() = _ui.update { it.copy(showAccount = false) }

    fun openForecast(day: String?) = _ui.update {
        it.copy(forecastDay = day, forecastResult = null)
    }

    /**
     * Traders type the hour the way their keyboard hands it over: «٠٧:٠٠» on an
     * Arabic layout, «7:00», or «0700» with no colon. The server only takes strict
     * HH:mm, so the app normalises here instead of rejecting what the trader
     * actually typed. Returns null when the value cannot be an hour at all.
     */
    private fun normalizeHour(raw: String): String? {
        val ascii = buildString {
            for (ch in raw.trim()) {
                append(
                    when (ch) {
                        in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')
                        in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')
                        else -> ch
                    }
                )
            }
        }
        val m = Regex("^(\\d{1,2}):?(\\d{2})$").find(ascii) ?: return null
        val hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        val hh = if (hour < 10) "0$hour" else "$hour"
        val mm = if (minute < 10) "0$minute" else "$minute"
        return "$hh:$mm"
    }

    /**
     * One row per day. Re-sending for the same day replaces the caller's row
     * server-side, so editing never adds a voter to the count.
     */
    fun submitForecast(status: String, opensAt: String?, closesAt: String?) {
        val day = _ui.value.forecastDay ?: return
        if (_ui.value.forecastSending) return
        if (status != "open" && status != "closed") {
            _ui.update { it.copy(forecastResult = "bad_status") }
            return
        }
        val openHour = opensAt?.takeIf { it.isNotBlank() }?.let(::normalizeHour)
        val closeHour = closesAt?.takeIf { it.isNotBlank() }?.let(::normalizeHour)
        if (status == "open") {
            if (!opensAt.isNullOrBlank() && openHour == null) {
                _ui.update { it.copy(forecastResult = "bad_time") }
                return
            }
            if (!closesAt.isNullOrBlank() && closeHour == null) {
                _ui.update { it.copy(forecastResult = "bad_time") }
                return
            }
        }
        // Set before launching: two taps in the same frame would both pass the
        // guard if the flag only flipped once the coroutine started.
        _ui.update { it.copy(forecastSending = true) }
        viewModelScope.launch {
            try {
                val session = app.auth.ensureIdentity().getOrNull()
                if (session == null) {
                    _ui.update { it.copy(forecastResult = "offline") }
                    return@launch
                }
                val (token, nonce) = app.integrity.tokenAndNonce(
                    "submit_forecast",
                    currentSlug(),
                )
                if (token.isEmpty()) {
                    _ui.update { it.copy(forecastResult = "integrity_failed") }
                    return@launch
                }
                val q = "\""
                fun field(name: String, value: String) =
                    q + name + q + ":" + q + value + q
                val dayJson = buildString {
                    append("{")
                    append(field("date", day))
                    append(",")
                    append(field("status", status))
                    if (status == "open") {
                        openHour?.let { append(",").append(field("opens_at", it)) }
                        closeHour?.let { append(",").append(field("closes_at", it)) }
                    }
                    append("}")
                }
                val body = "{" +
                    field("market", currentSlug()) + "," +
                    field("nonce", nonce) + "," +
                    field("integrity_token", token) + "," +
                    q + "days" + q + ":[" + dayJson + "]}"
                val result = repo.postFunction("submit-forecast", body, session)
                // The dialog stays open on success and turns into a confirmation:
                // closing it silently left the trader with no proof the forecast
                // had been recorded at all. A guest's 403 names the account,
                // not the connection — say so in the dialog.
                val forecastFailure = when {
                    result.isSuccess -> "saved"
                    result.exceptionOrNull()?.message.orEmpty()
                        .contains("trader account required") -> "trader_required"
                    else -> "failed"
                }
                _ui.update { it.copy(forecastResult = forecastFailure) }
                if (result.isSuccess) refresh()
            } finally {
                _ui.update { it.copy(forecastSending = false) }
            }
        }
    }

    fun showAddShop(show: Boolean) = _ui.update {
        it.copy(
            showAddShop = show,
            addShopResult = null,
            claimingShop = null,
            claimingShopName = null,
            pendingPhoto = false,
            shopLat = null,
            shopLng = null,
        )
    }

    /** Claim an existing shop. Same queue, same review, but the row names the shop. */
    fun showClaimShop(shopId: String, shopName: String) = _ui.update {
        it.copy(
            showAddShop = true,
            addShopResult = null,
            claimingShop = shopId,
            claimingShopName = shopName,
            pendingPhoto = false,
            shopLat = null,
            shopLng = null,
        )
    }

    /**
     * The photo the user picked, already decoded, downscaled and re-encoded to
     * WebP — which is also what strips the EXIF GPS fix. Only a flag is kept in
     * the UI state; the bytes live in a field so the whole array is not copied
     * into every recomposition.
     */
    private var photoBytes: ByteArray? = null

    fun onPhotoPicked(bytes: ByteArray?) {
        if (bytes == null) {
            _ui.update { it.copy(addShopResult = "photo_failed") }
            return
        }
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                dz.sntp.market.data.media.ImageCompressor.prepare(bytes)
            }
            if (prepared == null) {
                photoBytes = null
                _ui.update { it.copy(pendingPhoto = false, addShopResult = "photo_failed") }
            } else {
                photoBytes = prepared
                _ui.update { it.copy(pendingPhoto = true, addShopResult = "photo_ready") }
            }
        }
    }

    /**
     * Uses the current fix as the shop's pin. A fix that is nowhere near the
     * market is refused rather than stored: it would put the shop on the map in
     * a different town and the moderator would have no way to tell.
     */
    fun useCurrentLocationForShop() {
        viewModelScope.launch {
            val market = _ui.value.currentMarket ?: repo.seedMarketInfo()
            val loc = runCatching { votes.currentLocation() }.getOrNull()
            if (loc == null) {
                _ui.update { it.copy(addShopResult = "incomplete_location") }
                return@launch
            }
            // The server checks the RAW fix against far_radius, with no accuracy
            // term, so the dialog must gate on the same number - see
            // withinShopRadius. Using proximityTo here refused pins the server
            // would have accepted.
            if (!dz.sntp.market.data.repo.withinShopRadius(loc.latitude, loc.longitude, market)) {
                _ui.update { it.copy(addShopResult = "bad_location") }
                return@launch
            }
            _ui.update {
                it.copy(shopLat = loc.latitude, shopLng = loc.longitude, addShopResult = null)
            }
        }
    }

    fun submitShop(
        name: String,
        category: String?,
        phone: String?,
        lat: Double? = _ui.value.shopLat,
        lng: Double? = _ui.value.shopLng,
    ) {
        val error = validateShopInput(name, lat, lng, phone)
        if (error != null) {
            _ui.update { it.copy(addShopResult = error) }
            return
        }
        if (_ui.value.addShopSending) return
        _ui.update { it.copy(addShopSending = true) }
        viewModelScope.launch {
            try {
                val session = app.auth.ensureIdentity().getOrNull()
                if (session == null) {
                    _ui.update { it.copy(addShopResult = "offline") }
                    return@launch
                }
                val (token, nonce) = app.integrity.tokenAndNonce(
                    "submit_shop",
                    currentSlug(),
                )
                if (token.isEmpty()) {
                    _ui.update { it.copy(addShopResult = "integrity_failed") }
                    return@launch
                }
                // The claim target comes from the state at submit time, not from a
                // captured value: the dialog can be reopened for a different shop
                // while the previous request is still in flight.
                val claimShop = _ui.value.claimingShop
                val photo = photoBytes
                val body = buildString {
                    append("{\"market\":\"").append(currentSlug()).append("\"")
                    append(",\"nonce\":\"").append(nonce).append("\"")
                    append(",\"integrity_token\":\"").append(token).append("\"")
                    append(",\"name\":\"").append(escapeJson(name)).append("\"")
                    category?.let { append(",\"category\":\"").append(escapeJson(it)).append("\"") }
                    phone?.let { append(",\"phone\":\"").append(escapeJson(it)).append("\"") }
                    claimShop?.let { append(",\"shopId\":\"").append(escapeJson(it)).append("\"") }
                    if (lat != null && lng != null) {
                        append(",\"lat\":").append(lat).append(",\"lng\":").append(lng)
                    }
                    photo?.let {
                        append(",\"image_base64\":\"").append(Base64.encodeToString(it, Base64.NO_WRAP)).append("\"")
                    }
                    append("}")
                }
                val result = repo.postFunction("submit-shop", body, session)
                if (result.isSuccess) photoBytes = null
                // A guest's 403 must say an account is required, not the
                // generic "check your connection" the dialog shows for
                // "failed" — the connection is fine, the identity is not.
                val failure = when {
                    result.isSuccess -> "pending"
                    result.exceptionOrNull()?.message.orEmpty()
                        .contains("trader account required") -> "trader_required"
                    // A capped session is told so. «تعذر الإرسال» would send the
                    // trader to retry a request the server already refused.
                    (result.exceptionOrNull() as? ApiException)?.code == 429 -> "limit"
                    else -> "failed"
                }
                _ui.update {
                    it.copy(
                        addShopResult = failure,
                        pendingPhoto = if (result.isSuccess) false else it.pendingPhoto,
                    )
                }
            } finally {
                _ui.update { it.copy(addShopSending = false) }
            }
        }
    }

    private fun escapeJson(value: String) = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")

    fun showFeedback(show: Boolean) = _ui.update {
        it.copy(showFeedback = show, feedbackResult = null)
    }

    fun submitFeedback(kind: String, text: String) {
        if (_ui.value.feedbackSending) return
        if (text.isBlank()) {
            // Not a failure: nothing was sent, and «تعذر الإرسال» would blame the
            // network for a field the trader simply left empty.
            _ui.update { it.copy(feedbackResult = "empty") }
            return
        }
        _ui.update { it.copy(feedbackSending = true) }
        viewModelScope.launch {
            try {
                val session = app.auth.ensureIdentity().getOrNull()
                if (session == null) {
                    _ui.update { it.copy(feedbackResult = "failed") }
                    return@launch
                }
                val q = "\""
                fun f(name: String, value: String) = q + name + q + ":" + q + value + q
                val body = "{" + f("market", currentSlug()) + "," +
                    f("kind", kind) + "," + f("text", escapeJson(text)) + "}"
                val result = repo.postFunction("submit-feedback", body, session)
                // A capped session is told so: «تعذر الإرسال» would blame the
                // network for a server that read the report and refused it.
                val limited = (result.exceptionOrNull() as? ApiException)?.code == 429
                _ui.update {
                    it.copy(
                        feedbackResult = when {
                            result.isSuccess -> "sent"
                            limited -> "limit"
                            else -> "failed"
                        },
                    )
                }
            } finally {
                _ui.update { it.copy(feedbackSending = false) }
            }
        }
    }

    /**
     * One tap on the owner's own shop page asks for an ad. The server copies
     * the shop's public fields into a pending request; nothing publishes until
     * the admin activates it, which is what stops the button being a free
     * billboard for whoever finds it.
     */
    fun requestAd(shopId: String) {
        viewModelScope.launch {
            val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
            val result = repo.requestAd(shopId, session)
            val errorText = result.exceptionOrNull()?.message.orEmpty()
            val message = when {
                result.isSuccess -> VoteMessage.AD_REQUESTED
                errorText.contains("already pending") || errorText.contains("409") ->
                    VoteMessage.AD_REQUEST_PENDING
                else -> VoteMessage.AD_REQUEST_FAILED
            }
            showToast(message)
        }
    }

    /** Owner only: publish a pending advertiser request. Re-checks admin server-side. */
    fun activateAdRequest(id: Long) {
        viewModelScope.launch {
            val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
            val result = repo.activateAdRequest(id, session)
            if (result.isFailure) showToast(VoteMessage.AD_REQUEST_FAILED)
            refresh()
        }
    }

    // ---------------------------------------------------------- trader auth

    /**
     * Turns a failed sign-up/sign-in into a code the form can name.
     *
     * Every one of these used to arrive as «تعذّرت العملية. تحقق من الاتصال»
     * (trader_failed), which sent a trader with a wrong password to check his
     * Wi-Fi, and told a man whose address was never confirmed to keep trying the
     * same password. GoTrue names the cause in the body; the code is only read
     * here, never shown.
     */
    private fun traderAuthOutcome(err: Throwable?): String {
        val api = err as? ApiException ?: return "auth_offline"
        val body = api.body.lowercase()
        // GoTrue's OAuth-style codes, then the older message-only answers.
        return when {
            body.contains("email_not_confirmed") ||
                body.contains("email not confirmed") -> "auth_unconfirmed"
            body.contains("invalid_credentials") ||
                body.contains("invalid login credentials") -> "auth_bad_credentials"
            body.contains("user_already_exists") ||
                body.contains("already registered") -> "auth_exists"
            body.contains("weak_password") ||
                body.contains("password should be") -> "auth_weak_password"
            body.contains("over_email_send_rate_limit") ||
                body.contains("rate_limit") || api.code == 429 -> "auth_rate"
            body.contains("email_address_invalid") ||
                body.contains("unable to validate email") -> "auth_bad_email"
            body.contains("signup_disabled") ||
                body.contains("email_provider_disabled") -> "auth_disabled"
            api.code >= 500 -> "auth_server"
            else -> "auth_server"
        }
    }

    fun registerTrader(email: String, password: String) {
        if (_ui.value.traderBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(traderBusy = true, traderResult = null) }
            val res = try {
                app.auth.registerTrader(email.trim(), password)
            } catch (e: Exception) {
                Result.failure(e)
            }
            val outcome = res.getOrNull() ?: traderAuthOutcome(res.exceptionOrNull())
            _ui.update {
                it.copy(
                    traderBusy = false,
                    traderResult = outcome,
                    traderPendingEmail = if (outcome == "pending") email.trim() else it.traderPendingEmail,
                )
            }
            refreshTraderState()
        }
    }

    fun loginTrader(email: String, password: String) {
        if (_ui.value.traderBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(traderBusy = true, traderResult = null) }
            val res = try {
                app.auth.loginTrader(email.trim(), password)
            } catch (e: Exception) {
                Result.failure(e)
            }
            val outcome = if (res.isSuccess) "signed" else traderAuthOutcome(res.exceptionOrNull())
            _ui.update {
                it.copy(
                    traderBusy = false,
                    traderResult = outcome,
                    traderPendingEmail = if (outcome == "signed") null else it.traderPendingEmail,
                )
            }
            refreshTraderState()
        }
    }

    fun logoutTrader() {
        viewModelScope.launch {
            app.auth.signOut()
            _ui.update {
                it.copy(
                    traderEmail = null,
                    traderConfirmed = false,
                    isTrader = false,
                    traderResult = null,
                    traderPendingEmail = null,
                    // Trader-scoped surfaces go with the identity: the
                    // my-vote banner and the free-boost receipt describe the
                    // account that just left.
                    myVoteStatus = null,
                    myVoteCutoff = null,
                    freeBoostClaimed = false,
                )
            }
        }
    }

    fun resendTraderConfirmation() {
        val email = _ui.value.traderEmail ?: _ui.value.traderPendingEmail ?: return
        viewModelScope.launch {
            val res = runCatching { app.auth.resendTraderConfirmation(email) }.getOrNull()
            _ui.update { it.copy(traderResult = traderOutcome(res)) }
        }
    }

    /**
     * Turns a resend/recover failure into something the trader can act on.
     * GoTrue answers 429 `over_email_send_rate_limit` when the hourly mail cap
     * is hit and 5xx (or 4xx `email_provider_disabled`) when the project itself
     * refuses to send. Both used to read «تحقق من الاتصال», which sent people
     * to their Wi-Fi for a server-side condition they cannot fix.
     */
    private fun traderOutcome(res: Result<Unit>?): String {
        val err = res?.exceptionOrNull()
        if (res?.isSuccess == true) return "resent"
        if (err == null) return "failed"
        val api = err as? ApiException
        val body = api?.body.orEmpty()
        return when {
            api == null -> "failed"
            api.code == 429 || body.contains("rate_limit") -> "failed_rate"
            body.contains("email_provider_disabled") -> "failed"
            api.code >= 500 -> "failed"
            else -> "failed_server"
        }
    }

    /**
     * Drops the outcome of a previous auth attempt. The auth dialog calls this
     * when it opens: `traderResult` outlives the dialog, so without it a form
     * the user had not submitted yet opened wearing the last attempt's verdict
     * («تعذّر الاتصال», «تم إرسال الرابط»).
     */
    fun clearTraderResult() {
        if (_ui.value.traderResult == null) return
        _ui.update { it.copy(traderResult = null) }
    }

    fun recoverTraderPassword(email: String) {
        viewModelScope.launch {
            val res = runCatching { app.auth.recoverTraderPassword(email.trim()) }.getOrNull()
            val ok = res?.isSuccess == true
            _ui.update { it.copy(traderResult = if (ok) "recovered" else traderOutcome(res)) }
        }
    }

    /**
     * A recovery/confirmation deep link landed: adopt its session (persist,
     * link device, promote trader), then either open the reset dialog
     * (type=recovery) or land signed-in. Cold-start promotion happens right
     * after first boot so legacy confirmed accounts earn the role too.
     */
    fun onAdoptedEmailSession(accessToken: String, refreshToken: String?, type: String?) {
        viewModelScope.launch {
            val verified = runCatching {
                app.auth.adoptEmailSession(accessToken, refreshToken)
            }.getOrNull()
            if (verified?.isSuccess != true) {
                showToast(VoteMessage.FAILED)
                return@launch
            }
            refreshTraderState()
            if (type == "recovery") {
                // Bind the reset submit to THIS adopted token: whatever
                // session is current at submit time must not be the one
                // whose password changes.
                _ui.update {
                    it.copy(
                        passwordResetOpen = true,
                        passwordResetResult = null,
                        adoptedRecoveryToken = accessToken,
                    )
                }
            }
            refresh()
        }
    }

    /** Completes a password reset on the adopted recovery session. */
    fun completePasswordReset(newPassword: String) {
        if (_ui.value.passwordResetBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(passwordResetBusy = true, passwordResetResult = null) }
            val adopted = _ui.value.adoptedRecoveryToken.orEmpty()
            if (adopted.isBlank()) {
                _ui.update {
                    it.copy(passwordResetBusy = false, passwordResetResult = "failed")
                }
                return@launch
            }
            val ok = runCatching { app.auth.completePasswordReset(adopted, newPassword) }
                .getOrNull()?.isSuccess == true
            _ui.update {
                it.copy(
                    passwordResetBusy = false,
                    passwordResetResult = if (ok) "settled" else "failed",
                )
            }
            if (ok) refreshTraderState()
        }
    }

    fun dismissPasswordReset() = _ui.update {
        it.copy(passwordResetOpen = false, adoptedRecoveryToken = null)
    }

    private suspend fun refreshTraderState() {
        val (email, confirmed) = app.auth.traderClaims()
        val (trader, boostClaimed) = if (email != null && confirmed) {
            val s = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
            // The free boost is a trader+Pro grant; only a confirmed trader
            // can hold a claim row, so only ask for a confirmed trader.
            repo.loadIsTrader(s) to repo.freeBoostClaimedThisMonth(s)
        } else {
            false to false
        }
        _ui.update {
            it.copy(
                traderEmail = email,
                traderConfirmed = confirmed,
                isTrader = trader,
                freeBoostClaimed = boostClaimed,
            )
        }
    }

    /**
     * Spends this month's automatic Pro free boost on [shopId]. The server
     * checks the entitlement and publishes the 7-day campaign in the same
     * call - nothing waits for the owner. A replay (already spent this
     * month) is still a success answer; it just must not promise a second ad.
     */
    fun claimFreeBoost(shopId: String) {
        if (_ui.value.freeBoostBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(freeBoostBusy = true) }
            try {
                val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
                val result = repo.claimFreeBoost(shopId, session)
                val body = result.getOrNull().orEmpty()
                val granted = result.isSuccess && body.contains("\"granted\"")
                val message = when {
                    granted && body.contains("\"replay\"") -> VoteMessage.FREE_BOOST_ALREADY
                    granted -> VoteMessage.FREE_BOOST_GRANTED
                    result.exceptionOrNull()?.message.orEmpty().contains("pro required") ->
                        VoteMessage.FREE_BOOST_PRO_REQUIRED
                    else -> VoteMessage.FREE_BOOST_FAILED
                }
                if (granted) _ui.update { it.copy(freeBoostClaimed = true) }
                if (message == VoteMessage.FREE_BOOST_PRO_REQUIRED) {
                    _ui.update { it.copy(showUpgrade = true) }
                }
                showToast(message)
                if (granted) refresh()
            } finally {
                _ui.update { it.copy(freeBoostBusy = false) }
            }
        }
    }

    /** Owner only: refuse a pending advertiser request. */
    fun rejectAdRequest(id: Long) {
        viewModelScope.launch {
            val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
            val result = repo.rejectAdRequest(id, session)
            if (result.isFailure) showToast(VoteMessage.AD_REQUEST_FAILED)
            refresh()
        }
    }

    /**
     * The owner's one tap: "we are open now" / "we are closed now". No
     * scheduled reminder: the owner decided presence lives until the declared
     * close, so one tap in the morning keeps the dot green all day.
     */
    fun toggleShopPresence(shopId: String, open: Boolean) {
        if (_ui.value.presenceBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(presenceBusy = true) }
            try {
                val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
                val result = repo.heartbeatShop(shopId, open, session)
                val message = when {
                    result.isSuccess && open -> VoteMessage.SHOP_OPEN_CONFIRMED
                    result.isSuccess -> VoteMessage.SHOP_CLOSED_CONFIRMED
                    result.exceptionOrNull()?.message.orEmpty().contains("pro required") ->
                        VoteMessage.FREE_BOOST_PRO_REQUIRED
                    result.exceptionOrNull()?.message.orEmpty().contains("too soon") ->
                        VoteMessage.SHOP_PRESENCE_TOO_SOON
                    else -> VoteMessage.SHOP_PRESENCE_FAILED
                }
                if (message == VoteMessage.FREE_BOOST_PRO_REQUIRED) {
                    _ui.update { it.copy(showUpgrade = true) }
                }
                showToast(message)
                if (result.isSuccess) refresh()
            } finally {
                _ui.update { it.copy(presenceBusy = false) }
            }
        }
    }

    /** Saves the owner's declared week. Any cleared day is cleared on the server too. */
    fun saveShopHours(shopId: String, hours: List<dz.sntp.market.data.model.DaySchedule>) {
        if (_ui.value.hoursBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(hoursBusy = true) }
            try {
                val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
                val result = repo.saveShopHours(shopId, hours, session)
                val message = when {
                    result.isSuccess -> VoteMessage.SHOP_HOURS_SAVED
                    result.exceptionOrNull()?.message.orEmpty().contains("pro required") ->
                        VoteMessage.FREE_BOOST_PRO_REQUIRED
                    else -> VoteMessage.SHOP_HOURS_FAILED
                }
                if (message == VoteMessage.FREE_BOOST_PRO_REQUIRED) {
                    _ui.update { it.copy(showUpgrade = true) }
                }
                showToast(message)
                if (result.isSuccess) refresh()
            } finally {
                _ui.update { it.copy(hoursBusy = false) }
            }
        }
    }

    /**
     * Permanently deletes the caller's own shop. The server re-checks
     * ownership inside delete_my_shop; success also drops any cached detail
     * state by refreshing the directory.
     */
    fun deleteMyShop(shopId: String) {
        viewModelScope.launch {
            val session = runCatching { app.auth.ensureIdentity().getOrNull() }.getOrNull()
            val result = repo.deleteMyShop(shopId, session)
            if (result.isSuccess) {
                showToast(VoteMessage.SHOP_DELETED)
                refresh()
            } else {
                showToast(VoteMessage.SHOP_DELETE_FAILED)
            }
        }
    }

    fun requestDeleteAccount() = _ui.update { it.copy(confirmDeleteAccount = true) }
    fun cancelDeleteAccount() = _ui.update { it.copy(confirmDeleteAccount = false) }

    /** Calls the server-side deletion; the local session is discarded only on success. */
    fun confirmDeleteAccount() {
        if (_ui.value.deletingAccount) return
        _ui.update { it.copy(confirmDeleteAccount = false, deletingAccount = true) }
        viewModelScope.launch {
            val result = runCatching { app.auth.deleteAccount() }
                .getOrElse { Result.failure(it) }
            if (result.isSuccess) {
                // Local remnants must not resurrect the deleted identity:
                // queued votes would flush under the next identity, and a
                // stored Play entitlement would keep Pro alive server-side
                // downgrades cannot reach (syncFromServer never downgrades).
                runCatching { PendingVotes.clear(app) }
                runCatching { prefs.setPlayEntitlement(Entitlement(), null, null) }
            }
            _ui.update {
                it.copy(
                    deletingAccount = false,
                    accountDeleted = result.isSuccess,
                    deleteAccountFailed = result.isFailure,
                )
            }
        }
    }

    /** Clears the failure panel; the settings row is right there to retry. */
    fun dismissDeleteError() = _ui.update { it.copy(deleteAccountFailed = false) }

    /**
     * Leaves the deleted account behind for good: the intro returns, the market
     * state is dropped and the next refresh signs in a fresh anonymous identity.
     * Without this the settings page simply closed and the trader stayed on a
     * screen that still showed the votes of an account that no longer existed.
     */
    fun finishDeleteAccount() {
        _ui.update {
            it.copy(
                accountDeleted = false,
                onboarded = false,
                showSettings = false,
                tab = 0,
                pendingVotes = 0,
                forecasts = emptyMap(),
                unlockedShops = emptySet(),
                isPro = false,
                tier = Tier.FREE,
                activeSku = null,
                traderEmail = null,
                traderPendingEmail = null,
                traderConfirmed = false,
                isTrader = false,
                myVoteStatus = null,
                myVoteCutoff = null,
                freeBoostClaimed = false,
            )
        }
        viewModelScope.launch {
            runCatching { prefs.clearOnboarded() }
            app.auth.reopenIdentity()
            refresh()
            StatusWidgetProvider.updateAll(app)
        }
    }

    /** Persist the choice, then refetch everything for that market. */
    fun selectMarket(slug: String) {
        if (_ui.value.currentMarket?.slug == slug) return
        viewModelScope.launch {
            prefs.setSelectedMarket(slug)
            refresh()
            StatusWidgetProvider.updateAll(app)
        }
    }

    fun vote(status: String, opensAt: String?, closesAt: String?, reason: String?) {
        if (_ui.value.voting) return
        val market = _ui.value.currentMarket ?: repo.seedMarketInfo()
        viewModelScope.launch {
            _ui.update { it.copy(voting = true) }
            // A throw here (a location SecurityException, an unexpected I/O fault)
            // used to leave voting = true for the rest of the session, which
            // disables both buttons with no way back short of restarting the app.
            // Traders vote through their account (one editable vote per day,
            // remote traders within 20 km at reduced weight); guests keep the
            // anonymous path unchanged.
            val outcome = runCatching {
                if (_ui.value.isTrader) {
                    votes.traderVote(status, opensAt, closesAt, reason, market)
                } else {
                    votes.vote(status, opensAt, closesAt, reason, market)
                }
            }.getOrElse { VoteOutcome(false, false, VoteMessage.FAILED) }
            _ui.update {
                it.copy(
                    voting = false,
                    toast = outcome.messageKind,
                    pendingVotes = PendingVotes.count(app),
                )
            }
            if (outcome.accepted && !outcome.queued) refresh()
        }
    }

    /**
     * The switch reflects whether a notification can actually arrive, not whether
     * a scheduler is registered. A refusal on Android 13+ must turn it off: the
     * worker would keep running and the system would keep discarding its output.
     */
    fun setNotifications(enabled: Boolean) {
        viewModelScope.launch {
            // An explicit choice by the user always wins over our own gate: once he
            // has touched the switch, the app must stop claiming it turned it off.
            prefs.setNotifyGated(false)
            prefs.setNotifyEnabled(enabled)
            _ui.update { it.copy(notifyEnabled = enabled) }
            if (enabled) {
                Scheduler.scheduleMorning(app, _ui.value.notifyHour, _ui.value.notifyMinute)
            } else {
                Scheduler.cancel(app)
            }
        }
    }

    /**
     * Moves the morning anchor. The row's subtitle, the stored preference and the
     * WorkManager job must change together: saving the hour without re-anchoring
     * would make the screen show 06:30 while the alarm kept firing at 05:00.
     */
    fun setNotificationsTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            val h = hour.coerceIn(0, 23)
            val m = minute.coerceIn(0, 59)
            prefs.setNotifyTime(h, m)
            _ui.update { it.copy(notifyHour = h, notifyMinute = m) }
            if (_ui.value.notifyEnabled) {
                Scheduler.scheduleMorning(app, h, m)
            }
        }
    }

    /**
     * Turns the switch off because the system will not deliver anything, and marks
     * it as our decision rather than the user's. The distinction is the whole point:
     * silence from this method is reversible the moment the permission comes back,
     * silence from the user is not.
     */
    fun gateNotificationsOff() {
        viewModelScope.launch {
            prefs.setNotifyEnabled(false)
            prefs.setNotifyGated(true)
            _ui.update { it.copy(notifyEnabled = false) }
            Scheduler.cancel(app)
        }
    }

    /**
     * Re-enables the morning notification if — and only if — the app, not the user,
     * had switched it off and the permission is now granted. Called when the screen
     * regains focus, because the way back is through system settings and there is no
     * callback for "the user allowed it there".
     */
    fun restoreNotificationsIfGated(canPost: Boolean) {
        if (!canPost) return
        viewModelScope.launch {
            if (!prefs.notifyGated()) return@launch
            prefs.setNotifyGated(false)
            prefs.setNotifyEnabled(true)
            _ui.update { it.copy(notifyEnabled = true) }
            Scheduler.scheduleMorning(app, _ui.value.notifyHour, _ui.value.notifyMinute)
        }
    }

    /**
     * Puts the daily job back on its hour after a resume, without ever cancelling
     * a run that is still owed today.
     *
     * WorkManager measures each periodic run from when the previous one actually
     * started, so a run delayed by Doze or the battery killer shifts every run
     * after it — 05:00 drifts to 07:00 over a few weeks. Only CANCEL_AND_REENQUEUE
     * resets that anchor (UPDATE keeps the original), and it cancels whatever is
     * pending, so it is safe in exactly two cases:
     *
     *   · before the hour — today's run is not due yet;
     *   · today's brief already went out — nothing is left to lose today.
     *
     * The guard used to be the first case alone, which is the case that almost
     * never happens: a trader opens this app when he wakes, i.e. after 05:00, so
     * the drift was corrected for nobody it affects.
     */
    fun reanchorMorningIfSafe() {
        viewModelScope.launch {
            if (!_ui.value.notifyEnabled) return@launch
            val hour = _ui.value.notifyHour
            val minute = _ui.value.notifyMinute
            val toldToday = runCatching { prefs.lastNotifiedDay() == MarketTime.isoDay() }
                .getOrDefault(false)
            if (toldToday || Scheduler.isBeforeTarget(hour, minute)) {
                Scheduler.scheduleMorning(app, hour, minute)
            }
        }
    }

    /** True while the app has never shown the system permission dialog. */
    suspend fun permissionNeverAsked(): Boolean = !prefs.notifyAsked()

    suspend fun markPermissionAsked() = prefs.setNotifyAsked()

    fun clearToast() = _ui.update { it.copy(toast = null) }

    /** Lets the screen report a refusal the vote path never got to see. */
    fun showToast(message: VoteMessage) = _ui.update { it.copy(toast = message) }

    /**
     * Pushes only on a real change of a confirmed state, and only once per change.
     * A user who went to sleep with "open" and wakes to "closed" should hear it
     * during the day, not wait for tomorrow's morning notification.
     */
    private suspend fun notifyStateChange(next: MarketState, generation: Int = -1) {
        if (next.source == Source.SEED) return      // seed is a guess, never news
        if (next.status == MarketStatus.UNKNOWN) return

        // Only a *live* answer is news. A state read from disk can be hours old —
        // the whole point of the stale badge — so pushing "the market just opened"
        // from it told a trader something that may have been true this morning and
        // is not the change it claims to be. The morning notification is the one
        // that may speak from cache, and it says so in its own subtext.
        if (next.freshness != Freshness.LIVE) return

        val key = when (next.status) {
            MarketStatus.OPEN -> "open"
            MarketStatus.CLOSED -> "closed"
            MarketStatus.UNKNOWN -> "unknown"
        }

        // First sight on this device: record it and stay quiet. Pushing here would
        // greet a brand-new user with a "changed" alert for a market they have
        // never seen before.
        val lastSeen = prefs.lastSeenStatus()
        if (lastSeen == null) {
            prefs.setLastSeenStatus(key)
            return
        }
        if (lastSeen == key) return

        // What the user was last told, which the morning worker also writes: a
        // dawn push already said "closed", so a later refresh finding "closed"
        // must not push a second time.
        //
        // This reads the *told* status, not the morning slot. Writing the slot
        // here marked the day as spent, so a change found at 02:00 silently
        // cancelled that morning's brief.
        val lastTold = prefs.lastToldStatus()
        // A superseded refresh must not emit (or record) a notification for a
        // market state it no longer owns.
        if (generation >= 0 && generation != refreshGeneration) return
        if (lastTold != key && prefs.notifyEnabled.first() && Notifier.canNotify(app)) {
            if (Notifier.showChange(app, next)) {
                prefs.setLastToldStatus(key)
            }
        }
        if (generation >= 0 && generation != refreshGeneration) return
        prefs.setLastSeenStatus(key)
    }

    fun setThemeMode(mode: Int) {
        viewModelScope.launch {
            prefs.setThemeMode(mode)
            _ui.update { it.copy(themeMode = mode) }
        }
    }

    fun setShowUpgrade(show: Boolean) = _ui.update {
        it.copy(showUpgrade = show, buyError = false)
    }.also { if (show) billing.connect() }

    fun buy(activity: android.app.Activity?, sku: String) {
        // A billing client whose connect budget was exhausted stays dead
        // until something asks again: every purchase attempt is that ask.
        billing.connect()
        if (activity == null) return
        // A failed launch used to be swallowed: the user tapped "subscribe" and
        // nothing happened at all. Surface it in the sheet instead.
        val error = billing.buy(activity, sku)
        _ui.update { it.copy(buyError = error != null) }
    }

    /**
     * Starts the Play flow for a one-time 7-day ad boost for [shopId]. The
     * purchase callback verifies + consumes server-side (see init); a launch
     * failure surfaces as a toast instead of silence.
     */
    fun buyAdBoost(activity: android.app.Activity?, sku: String, shopId: String) {
        if (activity == null) return
        pendingBoostShopId = shopId
        viewModelScope.launch { runCatching { prefs.setPendingBoostShop(shopId) } }
        val error = billing.buyOneTime(activity, sku)
        if (error != null) {
            pendingBoostShopId = null
            viewModelScope.launch { runCatching { prefs.setPendingBoostShop(null) } }
            showToast(VoteMessage.BILLING_FAILED)
        }
    }

    /**
     * Remember the unlock on disk, not only in memory. The dialog says the number
     * is now shown; it used to be forgotten on the next launch, so the user paid
     * attention for a number that came back locked.
     */
    fun unlockShop(id: String) {
        _ui.update { it.copy(unlockedShops = it.unlockedShops + id) }
        viewModelScope.launch { runCatching { prefs.unlockShop(id) } }
    }

    override fun onCleared() {
        billing.close()
        super.onCleared()
    }

    private companion object {
        /** Below this, a resume refresh would only add requests without new truth. */
        const val RESUME_REFRESH_MS = 5 * 60 * 1000L
    }
}

@Composable
fun rememberMainViewModel(): MainViewModel =
    androidx.lifecycle.viewmodel.compose.viewModel()
