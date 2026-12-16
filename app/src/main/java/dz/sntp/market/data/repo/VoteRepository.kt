package dz.sntp.market.data.repo

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dz.sntp.market.data.auth.SessionProvider
import dz.sntp.market.data.integrity.IntegrityGateway
import dz.sntp.market.data.local.Prefs
import dz.sntp.market.data.model.Proximity
import dz.sntp.market.data.model.ReportDto
import dz.sntp.market.data.model.VoteMessage
import dz.sntp.market.data.model.VoteOutcome
import dz.sntp.market.data.remote.ApiException
import dz.sntp.market.data.model.MarketInfo
import dz.sntp.market.util.MarketTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.coroutines.resume

/**
 * Community voting. Three defences keep a single trader from inventing a state:
 * a real GPS fix inside the market radius, one vote per device every 20 minutes
 * (the market can open, fill and shut inside one day, so a daily limit froze the
 * screen at its morning value), and a server-side check we cannot bypass here.
 */
class VoteRepository(
    private val context: Context,
    private val marketRepository: MarketRepository,
    private val prefs: Prefs,
    private val session: SessionProvider,
    private val integrity: IntegrityGateway,
) {
    private val json = Json { encodeDefaults = true; explicitNulls = false }
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }

    /** One flush at a time: the screen and the morning worker both call it. */
    private val flushMutex = Mutex()

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun currentLocation(): Location? = withContext(Dispatchers.IO) {
        if (!hasLocationPermission()) return@withContext null
        // getCurrentLocation can simply never answer — no fix indoors, no network
        // for the fused provider's fallback. Without this guard the caller waits
        // for a location that is not coming, and the vote button stays disabled
        // (voting = true) until the process dies. The market is exactly where this
        // happens: a metal-roofed hall with no signal.
        val timeout = withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val cts = CancellationTokenSource()
                cont.invokeOnCancellation { runCatching { cts.cancel() } }
                runCatching {
                    fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                        .addOnSuccessListener { cont.resume(it) }
                        .addOnFailureListener { cont.resume(null) }
                }.onFailure { cont.resume(null) }
            }
        }
        // A late fix is useless once the vote was already refused, and the token
        // above is what stops the provider from continuing to work for it.
        return@withContext timeout
    }

    fun proximityTo(location: Location?, market: MarketInfo): Proximity = proximityTo(
        location?.latitude,
        location?.longitude,
        location?.accuracy ?: 0f,
        market,
    )

    suspend fun vote(
        status: String,
        opensAt: String? = null,
        closesAt: String? = null,
        reason: String? = null,
        market: MarketInfo = marketRepository.seedMarketInfo(),
    ): VoteOutcome = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val sinceLast = nowMs - prefs.lastVoteAt()
        // The 20-minute local cooldown spares a round trip for the GUEST
        // reports path (the server trigger enforces the same gap on
        // observation time). Trader votes go through trader-vote, which has
        // no such gap — one editable vote per day until cutoff — so this
        // check must NOT gate them (see traderVote below, which skips it).
        // A negative gap means the stored stamp is in the future (clock moved
        // forward and back): `sinceLast < cooldown` would then lock the user
        // out for the skew's duration, so skewed stamps fall through to the
        // server, which decides on observation time.
        if (sinceLast in 0 until VOTE_COOLDOWN_MS) {
            return@withContext VoteOutcome(false, false, VoteMessage.RATE_LIMITED)
        }

        // With no server configured there is nowhere to send a vote, and the
        // failure it produced was not an ApiException — a blank base URL makes
        // OkHttp throw on the malformed URL — so it fell into the "never lose the
        // observation" branch and was queued. The trader was told his vote would go
        // out when the network came back, and it never could: the queue drained
        // against the same empty URL every time. A build without a backend has to
        // say so, not accept work it cannot deliver.
        if (!marketRepository.isConfigured) {
            return@withContext VoteOutcome(false, false, VoteMessage.FAILED)
        }

        val identity = session.ensureIdentity()
        val bearer = identity.getOrNull()
        if (bearer == null) {
            return@withContext VoteOutcome(false, false, VoteMessage.FAILED)
        }
        // The integrity nonce is bound to the market it was minted for, so it has to
        // name the same market the payload and the radius check use. It used to
        // read the repository's current slug while the proximity check used the
        // passed-in market — two markets, one vote, and the server hashed a market
        // the fix was never measured against.
        val (integrityToken, nonce) = integrity.tokenAndNonce("vote", market.slug)
        if (integrityToken.isEmpty()) {
            return@withContext VoteOutcome(false, false, VoteMessage.FAILED)
        }

        val loc = currentLocation()
        val proximity = proximityTo(loc, market)
        // Only a fix inside *this* market may count for it. NEAR used to pass,
        // so a trader standing at Bab Ezzouar (4.2 km away) could still push a
        // vote into SNTP: two markets, one shared crowd, wrong answer on both.
        if (proximity != Proximity.INSIDE) {
            return@withContext VoteOutcome(
                false,
                false,
                if (proximity == Proximity.UNKNOWN) VoteMessage.NEED_LOCATION else VoteMessage.TOO_FAR,
            )
        }

        val payload = buildJsonObject {
            put("market_slug", market.slug)
            put("status", status)
            opensAt?.let { put("opens_at", it) }
            closesAt?.let { put("closes_at", it) }
            reason?.let { put("reason", it) }
            put("nonce", nonce)
            put("integrity_token", integrityToken)
            loc?.let {
                put("lat", it.latitude)
                put("lng", it.longitude)
                put("accuracy_m", it.accuracy.toDouble())
            }
            put("client_time", MarketTime.now().toString())
        }.toString()

        val result = marketRepository.postReport(payload, bearer = bearer)
        if (result.isSuccess) {
            prefs.setLastVoteAt(nowMs)
            prefs.setLastVoteDay(MarketTime.isoDay())
            VoteOutcome(true, false, VoteMessage.SENT)
        } else {
            val error = result.exceptionOrNull() as? ApiException
            val permanent = error?.isPermanent == true

            if (permanent) {
                // The server refused this vote for a reason retrying cannot fix
                // (rate limited, device blocked, market unknown). Queuing it would
                // promise the trader something that never happens.
                //
                // Only a real server-side rate limit starts our own cooldown. A
                // "device blocked" or "market unknown" refusal recorded nothing, so
                // starting the 20-minute clock would punish the user for a failure
                // that was not theirs and leave them unable to vote again.
                val message = when {
                    error?.mentions("trader account required") == true ->
                        VoteMessage.TRADER_REQUIRED
                    error?.mentions("rate limited") == true -> {
                        prefs.setLastVoteAt(nowMs)
                        VoteMessage.RATE_LIMITED
                    }
                    // The day settled early: a permanent, honest refusal - the
                    // answer is already overwhelming, never queue it.
                    error?.mentions("day settled") == true -> VoteMessage.DAY_SETTLED
                    else -> VoteMessage.FAILED
                }
                VoteOutcome(false, false, message)
            } else {
                // Never lose the trader's observation: it goes out on reconnect.
                PendingVotes.enqueue(context, payload)
                // And make "on reconnect" literal instead of "whenever the app
                // next opens": the worker waits for a connection on its own.
                dz.sntp.market.notify.PendingFlushWorker.enqueue(context)
                // Count the attempt locally too, so the button cannot be farmed offline.
                prefs.setLastVoteAt(nowMs)
                VoteOutcome(true, true, VoteMessage.QUEUED)
            }
        }
    }

    /**
     * A registered trader's vote: one current position per day, editable until
     * the market closes. Unlike the guest path there is no 20-minute cooldown
     * (editing is the point) and no offline queue in this phase - an offline
     * edit fails honestly instead of promising a replay the cutoff may have
     * passed by arrival time. Distance tiers mirror the server: inside the
     * market full weight, near reduced, remote within 20 km discounted,
     * beyond refused here before the round trip.
     */
    suspend fun traderVote(
        status: String,
        opensAt: String? = null,
        closesAt: String? = null,
        reason: String? = null,
        market: MarketInfo = marketRepository.seedMarketInfo(),
    ): VoteOutcome = withContext(Dispatchers.IO) {
        if (!marketRepository.isConfigured) {
            return@withContext VoteOutcome(false, false, VoteMessage.FAILED)
        }
        val bearer = session.ensureIdentity().getOrNull()
            ?: return@withContext VoteOutcome(false, false, VoteMessage.FAILED)
        val (integrityToken, nonce) = integrity.tokenAndNonce("vote", market.slug)
        if (integrityToken.isEmpty()) {
            return@withContext VoteOutcome(false, false, VoteMessage.FAILED)
        }
        val loc = currentLocation()
            ?: return@withContext VoteOutcome(false, false, VoteMessage.NEED_LOCATION)
        // The figure the server gates and weighs on: raw fix + the reported
        // accuracy clamped to [0, far_radius]. Comparing the raw distance here
        // let a trader whose ±3 km cell fix sat 1.1 km out pass locally and get
        // a 403 "too far" from the server — the button said yes, the answer
        // was no. Shared with the guest path so the two cannot drift again.
        val dist = distanceWithAccuracy(loc.latitude, loc.longitude, loc.accuracy, market)
        if (dist > REMOTE_MAX_M) {
            return@withContext VoteOutcome(false, false, VoteMessage.TOO_FAR)
        }
        val payload = buildJsonObject {
            put("market_slug", market.slug)
            put("status", status)
            opensAt?.let { put("opens_at", it) }
            closesAt?.let { put("closes_at", it) }
            reason?.let { put("reason", it) }
            put("nonce", nonce)
            put("integrity_token", integrityToken)
            put("lat", loc.latitude)
            put("lng", loc.longitude)
            put("accuracy_m", loc.accuracy.toDouble())
            put("client_time", MarketTime.now().toString())
        }.toString()

        val result = marketRepository.postFunction("trader-vote", payload, bearer)
        if (result.isSuccess) {
            prefs.setLastVoteDay(MarketTime.isoDay())
            VoteOutcome(true, false, VoteMessage.SENT)
        } else {
            val text = result.exceptionOrNull()?.message.orEmpty()
            val message = when {
                text.contains("voting closed") -> VoteMessage.VOTE_CLOSED
                text.contains("day settled") -> VoteMessage.DAY_SETTLED
                text.contains("trader account required") -> VoteMessage.TRADER_REQUIRED
                text.contains("rate limited") -> VoteMessage.RATE_LIMITED
                text.contains("too far") -> VoteMessage.TOO_FAR
                text.contains("location required") -> VoteMessage.NEED_LOCATION
                else -> VoteMessage.FAILED
            }
            VoteOutcome(false, false, message)
        }
    }

    /**
     * Sends everything recorded while the network was down. Items the server
     * rejects for good (stale, duplicate, blocked) are dropped rather than
     * requeued; only transport failures are retried.
     *
     * Guarded by a mutex because two callers reach it — a screen refresh and the
     * morning worker. Two flushes running together both read the same queue, both
     * post it, and the second replace() writes back a list that no longer matches
     * what was sent: the same vote goes twice (and is rejected as a repeat) while
     * a vote added mid-flush is overwritten and lost for good.
     */
    suspend fun flushPending(): Int = flushMutex.withLock {
        withContext(Dispatchers.IO) {
            val items = PendingVotes.drain(context)
            if (items.isEmpty()) return@withContext 0

            var sent = 0
            // The file is only read here, never truncated: the votes inside the
            // market were typed where there is no signal, so losing them to a
            // killed process is not recoverable for the trader.
            val done = mutableListOf<String>()
            // Queued votes carry a nonce minted at capture time. The server has
            // never seen it, so it is still valid on reconnect; re-minting would
            // break the binding between the token and the observation.
            val identity = session.ensureIdentity()
            val bearer = identity.getOrNull()
            if (bearer == null) return@withContext 0
            for (item in items) {
                val res = marketRepository.postReport(item, bearer = bearer)
                if (res.isSuccess) {
                    sent++
                    done += item
                } else if ((res.exceptionOrNull() as? ApiException)?.isPermanent == true) {
                    // Stale, blocked, unknown market: retrying can never succeed, and
                    // keeping it would leave the "waiting to send" counter stuck on a
                    // vote that is never going anywhere.
                    done += item
                }
            }

            // Remove only what is finished with, in one locked read-modify-write.
            //
            // A vote can be appended while this loop is posting. Draining the file
            // again and writing back a filtered copy left a window between that
            // read and the write in which an appended vote vanished unread — and
            // these votes were typed inside the market, where there is no signal to
            // record them a second time. `PendingVotes.remove` does the read and the
            // write under the same lock `enqueue` takes, so a concurrent append is
            // either seen (and kept) or lands on the new file.
            PendingVotes.remove(context, done)
            sent
        }
    }

    /**
     * The server's view of this device's score. Settings used to display a local
     * constant of 100 that never moved, while the screen claimed the number grows
     * when your votes match the consensus. It now grows there and is read here.
     * Returns null when the server cannot be asked; the cached value stays.
     */
    suspend fun syncReputation(): Int? = withContext(Dispatchers.IO) {
        if (!marketRepository.isConfigured) return@withContext null

        val payload = buildJsonObject {
            put("p_device_id", prefs.deviceId)
        }.toString()
        val raw = marketRepository.rpc("my_reputation", payload).getOrNull()
            ?: return@withContext null

        runCatching {
            val row = json.parseToJsonElement(raw).jsonArray.firstOrNull()?.jsonObject
                ?: return@runCatching null
            val rep = row["reputation"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: return@runCatching null
            prefs.setReputation(rep)
            rep
        }.getOrNull()
    }

    @Suppress("unused")
    private fun encodeReport(r: ReportDto) = json.encodeToString(ReportDto.serializer(), r)

    private companion object {
        /** Same gap the server enforces; a client that disagrees only gets errors. */
        const val VOTE_COOLDOWN_MS = 20 * 60 * 1000L

        /** Remote-trader ceiling, mirroring the server's trader_vote_weight tiers. */
        const val REMOTE_MAX_M = 20_000.0

        /**
         * How long to wait for a fix before telling the trader we could not place
         * them. Long enough for a cold GPS start, short enough that the button
         * comes back rather than hanging.
         */
        const val LOCATION_TIMEOUT_MS = 12_000L
    }
}
