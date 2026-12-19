package dz.sntp.market.data.repo

import android.content.Context
import dz.sntp.market.data.local.Prefs
import dz.sntp.market.data.model.AdItem
import dz.sntp.market.data.model.AdRequest
import dz.sntp.market.data.model.AnnouncementRow
import dz.sntp.market.data.model.ForecastRow
import dz.sntp.market.data.model.ForecastSummary
import dz.sntp.market.data.model.applyAnnouncement
import dz.sntp.market.data.model.summarizeForecast
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.filterLiveAds
import dz.sntp.market.data.model.Freshness
import dz.sntp.market.data.model.MarketState
import dz.sntp.market.data.model.MarketInfo
import dz.sntp.market.data.model.MarketStateDto
import dz.sntp.market.data.model.MarketStatus
import dz.sntp.market.data.model.Shop
import dz.sntp.market.data.model.ShopDto
import dz.sntp.market.data.model.Source
import dz.sntp.market.data.model.Sponsor
import dz.sntp.market.data.remote.SupabaseClient
import dz.sntp.market.data.seed.SntpSeed
import dz.sntp.market.util.IsoTime
import dz.sntp.market.util.MarketTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate

data class RepoConfig(
    val supabaseUrl: String,
    val anonKey: String,
    var marketSlug: String,
)

/**
 * Offers as the server answered: the live rows plus whether the question was
 * actually answered. An offline phone must not be told the market has no offers.
 */
data class AdFeed(
    val items: List<AdItem>,
    val unreachable: Boolean,
)

/**
 * Single source of truth for "what is the market doing".
 *
 * Rule that never bends: a value read from disk is never returned as if it were
 * live. Freshness is carried on every result, and the UI must show it.
 */
class MarketRepository(
    private val context: Context,
    val config: RepoConfig,
    private val prefs: Prefs,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val client = SupabaseClient(config.supabaseUrl, config.anonKey)

    /**
     * How long a state may be shown without a stale badge.
     *
     * Matches the first step of the server's freshness decay (full weight for 45
     * minutes, then 0.7, 0.4, and nothing after three hours). It used to be 20
     * minutes, which flagged a confirmation as stale while the consensus engine
     * still counted it at full strength — the app disagreed with its own source of
     * truth. The badge now appears exactly when the evidence starts to weaken.
     */
    private val freshWindowMs = 45 * 60 * 1000L

    val isConfigured: Boolean get() = client.isConfigured

    /**
     * The market this build reads and votes on.
     *
     * Exposed because the vote payload had `SntpSeed.MARKET_ID` hardcoded while
     * every read went through [config]. With the shipped value they coincide, so
     * the bug was invisible — but the moment the slug is pointed anywhere else
     * (a second market, a staging project), the app reads one market's state and
     * writes votes into another: the trader's observation is accepted, counted
     * into a consensus nobody is watching, and the screen he is looking at never
     * changes. One source for both directions.
     */
    val marketSlug: String get() = config.marketSlug

    /** Active market directory. Offline builds still show the seeded market. */
    suspend fun loadMarkets(): List<MarketInfo> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext listOf(seedMarketInfo(marketSlug))
        val body = client.get(
            "markets?select=slug,name_ar,name_fr,area_ar,area_fr,lat,lng,vote_radius_m,far_radius_m" +
                "&active=eq.true&order=slug.asc"
        ).getOrNull() ?: return@withContext listOf(seedMarketInfo(marketSlug))
        runCatching { json.decodeFromString<List<MarketInfo>>(body) }
            .getOrDefault(listOf(seedMarketInfo(marketSlug)))
            .ifEmpty { listOf(seedMarketInfo(marketSlug)) }
    }

    /**
     * Offline fallback identity. Only the seeded market may borrow SNTP's
     * name and coordinates: labelling any other slug with SNTP's centre put
     * that market's votes inside SNTP's radius (and its name in SNTP's
     * notifications) whenever the directory read failed. An unknown market
     * gets its own slug as its name and 0,0 — fail-safe far, never falsely
     * inside.
     */
    fun seedMarketInfo(slug: String = marketSlug): MarketInfo =
        if (slug == SntpSeed.MARKET_ID) {
            MarketInfo(
                slug = slug,
                nameAr = SntpSeed.MARKET_NAME_AR,
                nameFr = SntpSeed.MARKET_NAME_FR,
                lat = SntpSeed.LAT,
                lng = SntpSeed.LNG,
                voteRadiusM = SntpSeed.VOTE_RADIUS_M,
                farRadiusM = SntpSeed.FAR_RADIUS_M,
            )
        } else {
            MarketInfo(
                slug = slug,
                nameAr = slug,
                nameFr = slug,
                lat = 0.0,
                lng = 0.0,
                voteRadiusM = SntpSeed.VOTE_RADIUS_M,
                farRadiusM = SntpSeed.FAR_RADIUS_M,
            )
        }

    // ---------------------------------------------------------------- state

    suspend fun loadState(slug: String = marketSlug): MarketState = withContext(Dispatchers.IO) {
        val remote = fetchState(slug)
        if (remote != null) {
            val now = System.currentTimeMillis()
            // Reaching the server is not the same as the server knowing something
            // recent. If cron stalled or nobody has voted since yesterday, the row
            // is old and must carry the stale warning; marking it LIVE because the
            // HTTP call succeeded is exactly the confident lie this app exists to
            // avoid. The age comes from the server's own updated_at.
            //
            // A row with a missing or unparseable updated_at is not evidence of
            // freshness either: `ageMs` used to be null there and fell into the
            // LIVE branch, so an old schema, a null column or a garbled timestamp
            // produced "السوق مفتوح" with no caveat at all. No timestamp means no
            // proof of recency, which is STALE, not LIVE.
            val ageMs = IsoTime.toEpochMs(remote.updatedAt).takeIf { it > 0 }?.let { now - it }
            val freshness = if (ageMs != null && ageMs <= freshWindowMs) {
                Freshness.LIVE
            } else {
                Freshness.STALE
            }
            val domain = withUsualHours(remote.toDomain(freshness), cachedWeekOrSeed(slug))
            prefs.saveCachedState(
                json.encodeToString(MarketStateDto.serializer(), remote),
                now,
                slug,
            )
            return@withContext domain
        }

        val (cachedJson, cachedAt) = prefs.cachedState(slug)

        if (cachedJson != null) {
            val dto = runCatching {
                json.decodeFromString(MarketStateDto.serializer(), cachedJson)
            }.getOrNull()
            if (dto != null) {
                // The age that matters is the age of the server's information, not
                // the moment we happened to write the cache. Reading the row at
                // 07:00 that the server last touched at 05:00 and going offline left
                // the badge measuring from 07:00, so the evidence was always
                // reported fresher offline than online.
                val now = System.currentTimeMillis()
                val evidenceAge = IsoTime.toEpochMs(dto.updatedAt).takeIf { it > 0 }
                    ?.let { now - it }
                    ?: (now - cachedAt)
                // We are here because the server could not be asked, so the answer on
                // screen is a cached one either way. The age is the fact that decides
                // how it is labelled, and it is the *evidence* age — the row's own
                // updated_at — not the moment the cache was written.
                //
                // Two reasons to warn, and only one of them is about the connection:
                //   • the evidence is older than the window the server itself still
                //     counts at full weight → STALE, and that is the warning;
                //   • the evidence is current but we cannot refresh it → OFFLINE, which
                //     is worth saying because it is temporary and actionable (move to
                //     signal), and because it stops the user blaming the market for an
                //     app that is not updating.
                // CACHED is deliberately left with no warning: it means "inside the
                // window, read from disk", which is a fact about this process, not
                // about the market. Keying a banner on it made the home-screen widget
                // — which can never fetch, so it is never LIVE — print the stale
                // warning on every single redraw, in the warning colour, over a row
                // written three minutes earlier.
                val online = isOnline()
                val freshness = when {
                    evidenceAge > freshWindowMs -> Freshness.STALE
                    !online -> Freshness.OFFLINE
                    else -> Freshness.CACHED
                }
                return@withContext withUsualHours(
                    dto.toDomain(freshness),
                    cachedWeekOrSeed(slug),
                )
            }
        }

        val freshness = if (isOnline()) Freshness.STALE else Freshness.OFFLINE

        // Nothing at all: fall back to the seed schedule so the screen is never empty.
        seedState(freshness, slug)
    }

    /**
     * The last known state, read from disk with no network call. The home-screen
     * widget uses this: it must show the same freshness the app would show for the
     * same row, so the freshness rules live in exactly one place — here, shared
     * with [loadState]'s offline branch.
     *
     * It never returns [Freshness.LIVE], and that is not a defect — it cannot
     * fetch. It used to return STALE for everything past the window and CACHED
     * inside it, and the UI keyed the stale warning on `!= LIVE`, so the widget
     * carried «آخر معلومة معروفة — غير مؤكدة الآن» on every redraw no matter how
     * fresh the row was. The caveat is now keyed on [MarketState.caveat], which
     * reads STALE as the age warning and CACHED as nothing at all.
     *
     * Returns null when nothing has ever been cached, which is different from
     * "cached and unknown".
     */
    suspend fun cachedStateOnly(slug: String = marketSlug): MarketState? = withContext(Dispatchers.IO) {
        val (cachedJson, cachedAt) = prefs.cachedState(slug)
        val dto = cachedJson?.let {
            runCatching { json.decodeFromString(MarketStateDto.serializer(), it) }.getOrNull()
        } ?: return@withContext null

        val now = System.currentTimeMillis()
        val evidenceAge = IsoTime.toEpochMs(dto.updatedAt).takeIf { it > 0 }
            ?.let { now - it }
            ?: (now - cachedAt)
        val freshness = if (evidenceAge <= freshWindowMs) Freshness.CACHED else Freshness.STALE
        val week = prefs.cachedWeek(slug)?.let {
            runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(DaySchedule.serializer()), it
                )
            }.getOrNull()?.takeIf { it.isNotEmpty() }
        } ?: SntpSeed.week
        withUsualHours(dto.toDomain(freshness), week)
    }

    /**
     * An unknown state carries no hours, so the card printed "لا بيانات اليوم"
     * while the week tab one tap away knew today's usual window — and the offline
     * path, which falls back to the seed, showed that window. The same market had
     * two answers depending on the network.
     *
     * Filling the gap here keeps the label honest: the card words these hours
     * "المعتاد", never a confirmation. It lives in the repository rather than in
     * the screen so the widget, which reads only the cache, cannot disagree.
     */
    private fun withUsualHours(state: MarketState, week: List<DaySchedule>): MarketState {
        if (state.status != MarketStatus.UNKNOWN) return state
        if (state.opensAtLocal != null || state.closesAtLocal != null) return state
        val today = week.firstOrNull { it.day == MarketTime.isoDayNumber() } ?: return state
        if (today.open == null) return state
        return state.copy(opensAtLocal = today.open, closesAtLocal = today.close)
    }

    private suspend fun cachedWeekOrSeed(slug: String): List<DaySchedule> {
        val cached = prefs.cachedWeek(slug) ?: return SntpSeed.week
        return runCatching {
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(DaySchedule.serializer()), cached
            )
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: SntpSeed.week
    }

    private suspend fun fetchState(slug: String): MarketStateDto? {
        if (!isConfigured) return null
        val body = client.get(
            "market_state?market_slug=eq.$slug&select=*&limit=1"
        ).getOrNull() ?: return null

        return runCatching {
            val arr = json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(MarketStateDto.serializer()), body
            )
            arr.firstOrNull()
        }.getOrNull()
    }

    private fun seedState(freshness: Freshness, slug: String): MarketState {
        val iso = MarketTime.isoDayNumber()
        val day = SntpSeed.week.firstOrNull { it.day == iso }
        // A guessed schedule is not a state. Reporting "closed" from the usual
        // timetable is precisely the confident lie the product exists to avoid,
        // so the seed lands on UNKNOWN and the card prints the usual window.
        return MarketState(
            status = MarketStatus.UNKNOWN,
            opensAtLocal = day?.open,
            closesAtLocal = day?.close,
            reasonAr = day?.noteAr,
            reasonFr = day?.noteFr,
            confidence = 0.0,
            reportersCount = 0,
            source = Source.SEED,
            updatedAtEpochMs = null,
            freshness = freshness,
        )
    }

    // ----------------------------------------------------------------- week

    suspend fun loadWeek(slug: String = marketSlug): List<DaySchedule> = withContext(Dispatchers.IO) {
        val body = runCatching {
            client.get("market_schedule?market_slug=eq.$slug&select=*&order=day.asc").getOrNull()
        }.getOrNull()

        if (!body.isNullOrBlank()) {
            val parsed = runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(DaySchedule.serializer()), body
                )
            }.getOrNull()
            // A successful answer that parses is authoritative even when it
            // is empty: falling through to cache/seed presented the usual
            // timetable as this market's current week after the server had
            // deliberately emptied it. Only failures fall back.
            if (parsed != null) {
                // Always persist, empties included: a cleared cache must
                // stay cleared offline instead of resurrecting the previous
                // timetable from an older copy. ("[]" parses to emptyList,
                // and the cached readers below treat empty as no-cache.)
                prefs.saveCachedWeek(json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(DaySchedule.serializer()), parsed
                ), slug)
                return@withContext parsed
            }
        }

        val cached = prefs.cachedWeek(slug)
        if (cached != null) {
            runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(DaySchedule.serializer()), cached
                )
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        SntpSeed.week
    }

    // ---------------------------------------------------------------- shops

    /**
     * The directory as last written to disk, with no network attempt at all.
     *
     * [loadShops] is the read that refreshes the screen: it tries the server,
     * falls back to the same cache, and can take 18 seconds to fail. A cold
     * start needs the rows before that call is even made, so the first frame is
     * the market the phone already knows instead of a skeleton. Returns an empty
     * list when nothing was ever cached — different from "the directory is
     * empty", which is why the caller treats empty as "leave the old list".
     */
    suspend fun loadShopsFromCache(slug: String = marketSlug): List<Shop> =
        withContext(Dispatchers.IO) {
            val cached = prefs.cachedShops(slug) ?: return@withContext emptyList()
            runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(ShopDto.serializer()), cached
                )
            }.getOrNull()?.map(ShopDto::toDomain) ?: emptyList()
        }

    suspend fun loadShops(slug: String = marketSlug, bearer: String? = null): List<Shop> =
        withContext(Dispatchers.IO) {
        // shops_public, never the table: the view withholds owner_device
        // (an anon-readable device-link theft key) and computes `mine`
        // server-side instead. Requires the caller's JWT for auth.uid();
        // without one the rows still read, with mine=false for every shop.
        val body = runCatching {
            // Pro owners first inside the same city, then alphabetical: the
            // owner decided Pro buys a tiebreak over the alphabet, never a
            // removal - every active shop still reads. Paid placements stay
            // the separate, labelled layer (ad_items / sponsors).
            client.get(
                "shops_public?market_slug=eq.$slug&select=*" +
                    "&order=is_pro_shop.desc,name.asc",
                bearer,
            ).getOrNull()
        }.getOrNull()

        if (!body.isNullOrBlank()) {
            val parsed = runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(ShopDto.serializer()), body
                )
            }.getOrNull()
            // Successful-but-empty is authoritative (the directory really is
            // empty); seed shops with their phone numbers must not be
            // presented as current directory data after it empties.
            if (parsed != null) {
                // Persist empties too (see loadWeek): an authoritative empty
                // directory must not resurrect seed shops offline.
                prefs.saveCachedShops(json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(ShopDto.serializer()), parsed
                ), slug)
                return@withContext parsed.map { it.toDomain() }
            }
        }

        val cached = prefs.cachedShops(slug)
        if (cached != null) {
            runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(ShopDto.serializer()), cached
                )
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it.map(ShopDto::toDomain) }
        }
        SntpSeed.shops
    }

    // -------------------------------------------------------------- history

    /**
     * Day -> status map for the last [HISTORY_DAYS] days, for the calendar grid.
     *
     * The second value says the server could not be asked in this read — the map is
     * either the copy from disk or nothing at all. Without it the screen cannot tell
     * "this market has no record" from "I could not ask", and it printed
     * "لا سجل بعد" over a record that existed.
     */
    suspend fun loadHistory(slug: String = marketSlug): Pair<Map<String, String>, Boolean> = withContext(Dispatchers.IO) {
        // From the first day of the oldest month the calendar can show, not from
        // "today minus HISTORY_DAYS". The grid navigates by whole months, so a
        // cut-off in the middle of one (31 days before the 27th lands on the 27th
        // of the previous month) left that entire month openable while its earlier
        // days had never been fetched: they rendered as "no record", which is a
        // claim about the market made out of a missing query parameter. The floor
        // and the query are now the same date.
        val since = MarketTime.today()
            .minusDays(HISTORY_DAYS)
            .withDayOfMonth(1)
            .toString()
        val body = runCatching {
            client.get(
                "state_history?market_slug=eq.$slug&day=gte.$since&select=day,status&order=day.desc"
            ).getOrNull()
        }.getOrNull()

        val parsed = body?.let {
            runCatching {
                val arr = json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(HistoryRow.serializer()), it
                )
                arr.associate { row -> row.day to row.status }
            }.getOrNull()
        }

        if (parsed != null) {
            prefs.saveCachedHistory(json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(HistoryRow.serializer()),
                parsed.map { HistoryRow(it.key, it.value) },
            ), slug)
            return@withContext parsed to false
        }

        val cached = prefs.cachedHistory(slug)?.let {
            runCatching {
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(HistoryRow.serializer()), it
                )
            }.getOrNull()?.associate { row -> row.day to row.status }
        }

        // The flag means "this map did not come from the server", not "a copy was
        // found". Returning `false` when the fetch failed and nothing was cached
        // told the screen the empty map was a real answer, and the calendar printed
        // «لا سجل بعد» — "no record yet", a claim about the market — over what was
        // only a failed request. Nothing distinguishes the two in the data, so the
        // one bit has to describe the read, and the screen decides the wording
        // (the cache line when there is a copy, the offline line when there is not).
        (cached ?: emptyMap()) to true
    }

    // --------------------------------------------------------------- reports

    suspend fun postReport(
        payload: String,
        bearer: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (bearer == null) {
            // Legacy direct path has no JWT and therefore no server-side identity.
            // Only the gateway can supply that; refuse rather than let a vote reach
            // reports with a device_id the client chose.
            return@withContext Result.failure(
                IllegalStateException("vote requires an authenticated session"),
            )
        }
        client.postFunction("vote", payload, bearer)
    }

    /**
     * Live paid offers only. The client re-checks the campaign window and caps
     * the list at 10; RLS is necessary but never trusted as the only guard.
     *
     * Returns [AdFeed] rather than a bare list because "the request failed" and
     * "there are no offers" are different sentences to a trader: the first must
     * say so, the second is a normal empty state. Returning `emptyList()` for
     * both made a phone with no signal claim the market has no offers.
     */
    suspend fun loadAdItems(slug: String = marketSlug, bearer: String? = null): AdFeed =
        withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext AdFeed(emptyList(), unreachable = true)
        // PostgREST resolves the embed by the *target table* name. The FK is
        // ad_items.campaign_id -> ad_campaigns, so `campaigns!inner(...)`
        // matched no relationship and the request came back 400; the null was
        // swallowed by getOrNull() and the Ads tab was silently always empty.
        // The alias keeps the JSON key the DTO expects (`campaigns`).
        val head = "ad_items?select=*,campaigns:ad_campaigns!inner("
        val tail = ")&campaigns.active=eq.true&order=sort_order.asc,id.asc"
        // The `ad_items` and `ad_campaigns` policies are granted to
        // `authenticated` only, and auth is Anonymous Auth: every read must
        // carry the session JWT.
        var res = client.get(head + "market_slug,nationwide,starts_at,ends_at,active" + tail, bearer = bearer)
        val firstFailure = res.exceptionOrNull()
        if (res.isFailure && firstFailure is dz.sntp.market.data.remote.ApiException &&
            firstFailure.code == 400) {
            // `nationwide` arrives with supabase/admin/add-nationwide-ads.sql. On a
            // project where that has not run, selecting it fails the whole embed
            // with a 400, and the Ads tab would go blank instead of losing only
            // national reach. Retry the pre-VIP shape ONLY on that schema
            // mismatch: retrying on timeouts (the common failure on market 4G)
            // burned a second 18s call and turned a slow-but-honest unreachable
            // into a guaranteed one. The DTO defaults nationwide to false.
            android.util.Log.w("SNTP", "loadAdItems nationwide column missing, retrying legacy query")
            res = client.get(head + "market_slug,starts_at,ends_at,active" + tail, bearer = bearer)
        }
        val body = res.onFailure {
            // Class name too: a Kotlin NPE or a cancelled call carries a null
            // message, so logging only `message` printed «failed: null» and said
            // nothing about what went wrong.
            android.util.Log.w("SNTP", "loadAdItems failed: ${it::class.java.name}: ${it.message}")
        }.getOrNull() ?: return@withContext AdFeed(emptyList(), unreachable = true)
        // A body we cannot parse is not an authoritative empty feed: it is
        // "unreachable" in the contract's own terms. Defaulting to emptyList
        // here told the trader the market has no offers when the answer was
        // simply unreadable.
        val all = runCatching { json.decodeFromString<List<AdItem>>(body) }
            .onFailure { android.util.Log.w("SNTP", "loadAdItems decode: ${it.message}") }
            .getOrElse { return@withContext AdFeed(emptyList(), unreachable = true) }
        val live = filterLiveAds(all, java.time.Instant.now().toString(), slug)
        android.util.Log.i("SNTP", "loadAdItems rows=${all.size} live=${live.size}")
        AdFeed(live, unreachable = false)
    }

    /**
     * Trader consensus for the next seven local days, keyed by the day it
     * applies to. Days past their horizon are simply absent from the map.
     */
    suspend fun loadForecasts(days: Int = 7, slug: String = marketSlug): Map<LocalDate, ForecastSummary> =
        withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext emptyMap()
        val today = MarketTime.today()
        val last = today.plusDays(days.toLong())
        val body = client.get(
            "market_forecast?market_slug=eq.$slug" +
                "&applies_on=gte.$today&applies_on=lte.$last" +
                "&select=applies_on,user_id,status,opens_at,closes_at,updated_at" +
                "&order=applies_on.asc"
        ).getOrNull() ?: return@withContext emptyMap()

        val rows = runCatching {
            json.decodeFromString<List<ForecastDto>>(body)
        }.getOrDefault(emptyList())

        rows.groupBy { it.appliesOn }
            .mapNotNull { (day, group) ->
                val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return@mapNotNull null
                date to summarizeForecast(group.map { it.toRow() })
            }
            .toMap()
    }

    /** Admin announcements for today only; they override trader forecasts. */
    suspend fun loadAnnouncements(slug: String = marketSlug): Map<LocalDate, AnnouncementRow> =
        withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext emptyMap()
        val today = MarketTime.today()
        val body = client.get(
            "market_announcement?market_slug=eq.$slug&active=eq.true" +
                "&from_date=lte.$today&to_date=gte.$today" +
                "&select=from_date,to_date,status,opens_at,closes_at,reason_ar,reason_fr"
        ).getOrNull() ?: return@withContext emptyMap()
        val rows = runCatching {
            json.decodeFromString<List<AnnouncementDto>>(body)
        }.getOrDefault(emptyList())
        val out = mutableMapOf<LocalDate, AnnouncementRow>()
        for (r in rows) {
            val from = runCatching { LocalDate.parse(r.fromDate) }.getOrNull() ?: continue
            val to = runCatching { LocalDate.parse(r.toDate) }.getOrNull() ?: continue
            var d = from
            while (!d.isAfter(to)) {
                out[d] = AnnouncementRow(
                    status = r.status,
                    opensAt = r.opensAt,
                    closesAt = r.closesAt,
                    reasonAr = r.reasonAr,
                    reasonFr = r.reasonFr,
                )
                d = d.plusDays(1)
            }
        }
        out
    }

    /** Admin wins for a day; trader consensus is only the fallback. */
    fun mergeDay(
        forecasts: Map<LocalDate, ForecastSummary>,
        announcements: Map<LocalDate, AnnouncementRow>,
        day: LocalDate,
    ): ForecastSummary = applyAnnouncement(
        forecasts[day] ?: ForecastSummary(),
        announcements[day],
    )

    /** Edge function call, with the caller's JWT forwarded. */
    suspend fun postFunction(
        name: String,
        bodyJson: String,
        bearer: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        client.postFunction(name, bodyJson, bearer)
    }

    /** PostgREST RPC, used by the entitlement functions. */
    suspend fun rpc(
        name: String,
        bodyJson: String,
        bearer: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        client.post("rpc/$name", bodyJson, bearer)
    }

    // ------------------------------------------------------- advertiser ads
    // The request/activate cycle lives entirely behind edge functions:
    // request-ad verifies shop ownership from the JWT + linked device, and
    // admin-ads re-checks the admin role server-side before anything writes.

    /** True when the caller's profile carries the admin role. Decided by `is_admin()`. */
    suspend fun loadIsAdmin(session: String?): Boolean {
        if (!isConfigured || session.isNullOrBlank()) return false
        return rpc("is_admin", "{}", session).getOrNull()?.trim().equals("true")
    }

    /** True for a confirmed-email trader account. Decided by `is_trader()`. */
    suspend fun loadIsTrader(session: String?): Boolean {
        if (!isConfigured || session.isNullOrBlank()) return false
        return rpc("is_trader", "{}", session).getOrNull()?.trim().equals("true")
    }

    /** Permanently deletes the caller's own shop (server re-checks ownership). */
    suspend fun deleteMyShop(shopId: String, session: String?): Result<String> {
        if (!isConfigured || session.isNullOrBlank()) {
            return Result.failure(IllegalStateException("unavailable"))
        }
        require(shopId.matches(Regex("[A-Za-z0-9_-]+"))) { "bad shop id" }
        return rpc("delete_my_shop", "{\"p_shop_id\":\"$shopId\"}", session)
    }

    /** The caller's current trader vote for [day] ("open"/"closed"), or null. RLS scopes it to own rows. */
    suspend fun loadMyTraderVoteToday(session: String?, slug: String, day: String): String? {
        if (!isConfigured || session.isNullOrBlank()) return null
        val body = client.get(
            "trader_votes?market_slug=eq.$slug&day=eq.$day&select=status&limit=1",
            session,
        ).getOrNull() ?: return null
        return Regex("\"status\"\\s*:\\s*\"(open|closed)\"").find(body)?.groupValues?.get(1)
    }

    /** Asks for an ad for [shopId]. Server answers "already pending" on a second tap. */
    suspend fun requestAd(shopId: String, session: String?): Result<String> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        if (session.isNullOrBlank()) return Result.failure(IllegalStateException("no session"))
        // Shop ids are server-issued slugs (letters, digits, dashes): no JSON
        // escaping needed, and refusing anything else keeps the body honest.
        require(shopId.matches(Regex("[A-Za-z0-9_-]+"))) { "bad shop id" }
        val body = "{\"shop_id\":\"$shopId\"}"
        return postFunction("request-ad", body, session)
    }

    /** Pending advertiser requests, owner only. Empty for everyone else. */
    suspend fun loadPendingAdRequests(session: String?): List<AdRequest> {
        if (!isConfigured || session.isNullOrBlank()) return emptyList()
        val body = postFunction("admin-ads", "{\"action\":\"list\"}", session).getOrNull()
            ?: return emptyList()
        return runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString<List<AdRequest>>(body)
        }.getOrDefault(emptyList())
    }

    suspend fun activateAdRequest(id: Long, session: String?): Result<String> {
        if (!isConfigured || session.isNullOrBlank()) {
            return Result.failure(IllegalStateException("unavailable"))
        }
        return postFunction("admin-ads", "{\"action\":\"activate\",\"id\":$id}", session)
    }

    /**
     * Claims this month's automatic free market boost for an active Pro
     * subscriber. The server checks the entitlement itself and publishes the
     * 7-day campaign in the same call - no owner activation step. A replay
     * (already claimed this month, on this or another shop) still answers
     * success with `"replay":true`.
     */
    suspend fun claimFreeBoost(shopId: String, session: String?): Result<String> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        if (session.isNullOrBlank()) return Result.failure(IllegalStateException("no session"))
        require(shopId.matches(Regex("[A-Za-z0-9_-]+"))) { "bad shop id" }
        val body = "{\"shop_id\":\"$shopId\"}"
        return postFunction("claim-free-boost", body, session)
    }

    /**
     * The owner's one tap: "we are open" or "we are closed". The server decides
     * how long the word stands (until today's declared close, or 14h without
     * hours) and refuses a repeat of the same word inside 15 minutes, so the
     * button is not a nag. Returns `presence` and `presence_until`.
     */
    suspend fun heartbeatShop(shopId: String, open: Boolean, session: String?): Result<String> {
        if (!isConfigured || session.isNullOrBlank()) {
            return Result.failure(IllegalStateException("unavailable"))
        }
        require(shopId.matches(Regex("[A-Za-z0-9_-]+"))) { "bad shop id" }
        val body = "{\"p_shop_id\":\"$shopId\",\"p_state\":\"${if (open) "open" else "closed"}\"}"
        return rpc("shop_heartbeat", body, session)
    }

    /**
     * Replaces the owner's declared week wholesale. [hours] is serialised as
     * the seven-day array the server validates; it refuses half a window
     * (an open with no close) and any time that is not HH:mm.
     */
    suspend fun saveShopHours(
        shopId: String,
        hours: List<DaySchedule>,
        session: String?,
    ): Result<String> {
        if (!isConfigured || session.isNullOrBlank()) {
            return Result.failure(IllegalStateException("unavailable"))
        }
        require(shopId.matches(Regex("[A-Za-z0-9_-]+"))) { "bad shop id" }
        val days = hours.joinToString(",") { d ->
            val open = d.open?.let { "\"$it\"" } ?: "null"
            val close = d.close?.let { "\"$it\"" } ?: "null"
            "{\"day\":${d.day},\"open\":$open,\"close\":$close}"
        }
        val body = "{\"p_shop_id\":\"$shopId\",\"p_hours\":[$days]}"
        return rpc("shop_set_hours", body, session)
    }

    /**
     * Whether this month's free boost was already spent. RLS scopes the read
     * to the caller's own claim row; the period is the Africa/Algiers
     * calendar month, the same key the server grants on. Any failure reads
     * as "not claimed" - the claim call itself is the authority, and it
     * replays instead of double-granting.
     */
    suspend fun freeBoostClaimedThisMonth(session: String?): Boolean {
        if (!isConfigured || session.isNullOrBlank()) return false
        val period = LocalDate.now(MarketTime.ZONE)
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"))
        val body = client.get(
            "free_boost_claims?period=eq.$period&select=campaign_id&limit=1",
            session,
        ).getOrNull() ?: return false
        return body.isNotBlank() && body.trim() != "[]"
    }

    suspend fun rejectAdRequest(id: Long, session: String?): Result<String> {
        if (!isConfigured || session.isNullOrBlank()) {
            return Result.failure(IllegalStateException("unavailable"))
        }
        return postFunction("admin-ads", "{\"action\":\"reject\",\"id\":$id}", session)
    }

    // -------------------------------------------------------------- sponsors

    /** Paid placements, already filtered by RLS to active and unexpired. */
    suspend fun loadSponsors(): List<Sponsor> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext emptyList()
        val body = runCatching {
            client.get(
                // `id.asc` is a tie-breaker, not decoration. PostgREST gives no
                // order for equal keys, so two rows in the same slot (an overlap
                // the constraint below should have prevented, or a slot whose old
                // row was left `active`) came back in whatever order the planner
                // chose. The screen picks `firstOrNull { it.slot == 1 }`, so the
                // sponsor shown could change between two refreshes without a
                // single row being edited.
                "sponsors?select=id,slot,name,phone,url&order=slot.asc,id.asc"
            ).getOrNull()
        }.getOrNull() ?: return@withContext emptyList()

        runCatching {
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(Sponsor.serializer()), body
            )
        }.getOrDefault(emptyList())
    }

    /**
     * Whether the phone has internet that actually works, not merely a network
     * that claims to.
     *
     * `NET_CAPABILITY_INTERNET` is what a network *advertises*: a wifi access point
     * with a captive portal, a hotspot with no upstream, or the market's own
     * router with a dead uplink all report it. The fetch then fails, the evidence
     * is still inside the 45-minute window, and the card landed on CACHED — the
     * one freshness that draws no banner — so it printed «السوق مفتوح» as current
     * truth over a row read from disk with the server never reached. That is the
     * situation this app was built for: standing at the gate, wifi connected,
     * nothing getting through.
     *
     * `VALIDATED` is the system's own verdict that traffic reached the internet,
     * so a captive portal answers false here and the card says «لا اتصال» — which
     * is exactly what the trader is experiencing.
     */
    private fun isOnline(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            ?: return@runCatching false
        val net = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    /** A trusted shop number the user can call when the app cannot confirm anything. */
    suspend fun trustedPhone(): String? = loadShops().firstOrNull { it.hasPhone }?.phone

    companion object {
        /**
         * How far back the calendar reaches. Shared with [loadHistory]'s query so the
         * oldest month the grid opens and the oldest day it asked for are the same
         * date; they used to drift apart and the gap rendered as empty history.
         */
        // Matches the server retention window (purge_old_market_data keeps 30 days
        // of vote-level history, 31 days of daily snapshots): the History tab never
        // asks further back than the server still holds.
        const val HISTORY_DAYS = 31L
    }
}

private fun MarketStateDto.toDomain(freshness: Freshness) = MarketState(
    status = when (status.lowercase()) {
        "open" -> MarketStatus.OPEN
        "closed" -> MarketStatus.CLOSED
        else -> MarketStatus.UNKNOWN
    },
    opensAtLocal = opensAt,
    closesAtLocal = closesAt,
    reasonAr = reasonAr,
    reasonFr = reasonFr,
    confidence = confidence,
    reportersCount = reportersCount,
    source = when (source.lowercase()) {
        "admin" -> Source.ADMIN
        "traders" -> Source.TRADERS
        else -> Source.SEED
    },
    // The server's own `updated_at` is what "last update" means. There is no
    // stand-in for a missing value: null now means "no vote has ever been counted",
    // and substituting the local fetch time turned that into "confirmed 30 seconds
    // ago" — which is the opposite of the truth, and it is the fact the card uses
    // to decide between «لا بيانات اليوم» and «غير مؤكد». The fetch-time fallback
    // existed for caches written before the column existed, and those caches are
    // long gone.
    updatedAtEpochMs = IsoTime.toEpochMs(updatedAt).takeIf { it > 0 },
    freshness = freshness,
)

fun ShopDto.toDomain() = Shop(
    id = id,
    name = name,
    category = category,
    phone = phone,
    whatsapp = whatsapp,
    isVerified = isVerified,
    shopNumber = shopNumber,
    lat = lat,
    lng = lng,
    descriptionAr = descriptionAr,
    descriptionFr = descriptionFr,
    imagePath = imagePath,
    tags = tags,
    mine = mine,
    isProShop = isProShop,
    presence = presence,
    presenceUntil = presenceUntil,
    hours = hours,
)

@kotlinx.serialization.Serializable
private data class ForecastDto(
    @kotlinx.serialization.SerialName("applies_on") val appliesOn: String,
    @kotlinx.serialization.SerialName("user_id") val userId: String,
    @kotlinx.serialization.SerialName("status") val status: String,
    @kotlinx.serialization.SerialName("opens_at") val opensAt: String? = null,
    @kotlinx.serialization.SerialName("closes_at") val closesAt: String? = null,
    @kotlinx.serialization.SerialName("updated_at") val updatedAt: String = "",
) {
    fun toRow() = ForecastRow(
        userId = userId,
        status = status,
        opensAt = opensAt,
        closesAt = closesAt,
        updatedAt = updatedAt,
    )
}

@kotlinx.serialization.Serializable
private data class AnnouncementDto(
    @kotlinx.serialization.SerialName("from_date") val fromDate: String,
    @kotlinx.serialization.SerialName("to_date") val toDate: String,
    @kotlinx.serialization.SerialName("status") val status: String,
    @kotlinx.serialization.SerialName("opens_at") val opensAt: String? = null,
    @kotlinx.serialization.SerialName("closes_at") val closesAt: String? = null,
    @kotlinx.serialization.SerialName("reason_ar") val reasonAr: String? = null,
    @kotlinx.serialization.SerialName("reason_fr") val reasonFr: String? = null,
)
