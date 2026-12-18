package dz.sntp.market.data.repo

import dz.sntp.market.data.auth.SessionProvider
import dz.sntp.market.data.local.Prefs
import dz.sntp.market.data.model.Entitlement
import dz.sntp.market.data.model.Tier
import dz.sntp.market.util.IsoTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One place that answers "what did this device pay for". Three sources feed it:
  * Play (renewing), the first-100-shop-owner promo (lifetime, server-granted),
  * and admin.
 *
 * The promo claim is deliberately server-side: if the limit were checked here,
 * every install would think it was number one.
 */
class EntitlementRepository(
    private val prefs: Prefs,
    private val market: MarketRepository,
    private val session: SessionProvider? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun current(): Entitlement = withContext(Dispatchers.IO) {
        prefs.entitlement().effective()
    }

    /**
     * Asks the server, then tries the promo once. Returns null when nothing
     * changed, so callers keep the cached value. A free answer never downgrades
     * a locally stored Play purchase.
     */
    suspend fun syncFromServer(): Entitlement? = withContext(Dispatchers.IO) {
        if (!market.isConfigured) return@withContext null

        val device = prefs.deviceId
        val local = prefs.entitlement().effective()

        when (val existing = ask("my_entitlement", device)) {
            is Answer.Found -> {
                save(existing.e)
                // What is actually stored now — save() may have refused the write.
                return@withContext prefs.entitlement().effective()
            }
            // No server session or a transport failure. Trying the promo now would
            // burn the device's single attempt on a connection problem, so wait.
            Answer.Unreachable -> return@withContext null
            Answer.Empty -> Unit
        }

        // A paying subscriber must not take a free lifetime seat: the server would
        // hand back the paid row unchanged, but the seat counter still moves.
        if (local.isPro) return@withContext null
        if (prefs.promoAttempted()) return@withContext null

        // The offer belongs to shop owners, not to whoever installed the app.
        // The server refuses a non-owner too (and consumes no seat); asking here
        // first keeps a guest from spending the install's single promo attempt on
        // an answer that was always going to be empty.
        if (!isOwner()) return@withContext null

        when (val claimed = ask("claim_promo", device)) {
            is Answer.Found -> {
                // Only now is the attempt really spent: the server answered.
                prefs.setPromoAttempted()
                save(claimed.e)
                prefs.entitlement().effective()
            }
            Answer.Empty -> {
                // Answered, and there is no row: the 100 seats are gone.
                prefs.setPromoAttempted()
                null
            }
            Answer.Unreachable -> null
        }
    }

    /**
     * True when this account owns an active shop. Deliberately NOT `is_trader`:
     * a claimant whose shop was approved through the review queue keeps
     * role='user' while owning a live shop, and `owns_shop` is the same test the
     * server applies inside claim_promo — so client and server cannot disagree
     * about who qualifies for a seat.
     */
    private suspend fun isOwner(): Boolean {
        val bearer = session?.ensureIdentity()?.getOrNull() ?: return false
        val body = """{"p_device_id":"${prefs.deviceId.filter { it.isLetterOrDigit() }}"}"""
        return market.rpc("owns_shop", body, bearer).getOrNull()?.trim() == "true"
    }

    /**
     * A Play purchase is verified by the server before any entitlement is
     * stored. Local parsing of the SKU used to grant Pro from a screenshot or a
     * modified build; only the backend, holding the Play service account, can
     * confirm the token and record it in `purchases`.
     */
    /**
     * Verifies a one-time ad boost purchase server-side (verify + consume +
     * campaign grant in one call). True only when the server granted it.
     */
    suspend fun verifyAdBoost(sku: String, token: String, shopId: String): Boolean =
        withContext(Dispatchers.IO) {
            val owner = session ?: return@withContext false
            val bearer = owner.ensureIdentity().getOrNull() ?: return@withContext false
            if (!market.isConfigured || shopId.isBlank()) return@withContext false
            val safeToken = token.filter { it.isLetterOrDigit() || it in ".-_~" }
            val body = """{"token":"$safeToken","sku":"$sku","shop_id":"$shopId"}"""
            market.postFunction("verify-purchase", body, bearer).isSuccess
        }

    /**
     * Returns the stored entitlement plus whether the SERVER verified this
     * purchase. The pair matters: when the server keeps a pre-existing
     * promo/admin grant instead of the Play row, the stored source is not
     * "play" — deriving verification from it withheld the Play
     * acknowledgement for a purchase the server had accepted, leaving it
     * inside the three-day refund window forever.
     */
    suspend fun grantFromPlay(sku: String, token: String? = null): Pair<Entitlement, Boolean> =
        withContext(Dispatchers.IO) {
            val previous = prefs.entitlement()
            if (!token.isNullOrBlank() && session != null && market.isConfigured) {
                val bearer = session.ensureIdentity().getOrNull()
                if (bearer != null) {
                    val safeToken = token.filter { it.isLetterOrDigit() || it in ".-_~" }
                    val body = """{"token":"$safeToken","sku":"${sku.filter { it.isLetterOrDigit() || it in "._-" }}"}"""
                    val result = market.postFunction("verify-purchase", body, bearer)
                    if (result.isSuccess) {
                        // Server accepted and recorded the purchase — but its
                        // own grant row may legitimately be a KEPT promo/admin
                        // lifetime grant (grantPlayPurchase refuses to demote
                        // it). Persisting the verdict-derived Play entitlement
                        // would overwrite that lifetime row with an expiring
                        // one. So: store the token+SKU pair only alongside a
                        // real Play grant; when the server kept another
                        // source, syncFromServer re-reads THAT row as-is.
                        val granted = parsePlayGrant(result.getOrThrow())
                        if (granted != null && granted.expiresAtMs > 0L) {
                            save(granted)
                            prefs.setPlayEntitlement(granted, token, sku)
                        }
                        syncFromServer()
                        return@withContext current() to true
                    }
                }
            }
            // No token (free restore of an already-known purchase) or no server:
            // keep the locally stored state, but never invent a new entitlement.
            previous.effective() to false
        }

    /**
     * The server's verify verdict: `{granted, tier, expires_at}` (epoch ms).
     * Requires granted=true exactly, and callers additionally require a
     * positive expiry before persisting: expires=0 means "never expires" in
     * this model, which a Play row must never claim.
     */
    private fun parsePlayGrant(body: String): Entitlement? = runCatching {
        val obj = json.parseToJsonElement(body).jsonObject
        if (obj["granted"]?.jsonPrimitive?.content != "true") return null
        val tier = obj["tier"]?.jsonPrimitive?.text() ?: return null
        val expires = obj["expires_at"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        Entitlement.fromServer(tier = tier, source = "play", expiresAtMs = expires)
            .takeIf { it.tier != Tier.FREE }
    }.getOrNull()

    private sealed interface Answer {
        data class Found(val e: Entitlement) : Answer
        /** The server replied with an empty set. */
        data object Empty : Answer
        /** Network, timeout, or auth problem — nothing was decided. */
        data object Unreachable : Answer
    }

    private suspend fun ask(fn: String, device: String): Answer {
        // Both functions now derive the device from auth.uid(). Sending the anon
        // key here would be refused (and rightly so), so establish identity first.
        val bearer = session?.ensureIdentity()?.getOrNull() ?: return Answer.Unreachable
        val body = """{"p_device_id":"${device.filter { it.isLetterOrDigit() }}"}"""
        val result = market.rpc(fn, body, bearer)

        val raw = result.getOrElse { return Answer.Unreachable }
        // A body we cannot parse is not an answer. It used to fall through to
        // Empty, and for `claim_promo` Empty means "the 100 owner seats are gone" — so a
        // truncated or HTML error page burned the device's single promo attempt on
        // a response that never said anything about seats. Unreachable is the
        // honest classification: nothing was decided.
        val element = runCatching { json.parseToJsonElement(raw) }.getOrNull()
            ?: return Answer.Unreachable
        val row = runCatching { element.jsonArray.firstOrNull()?.jsonObject }.getOrNull()
            ?: return Answer.Empty
        return runCatching {
            val e = Entitlement.fromServer(
                tier = row["tier"]?.jsonPrimitive?.text(),
                source = row["source"]?.jsonPrimitive?.text(),
                expiresAtMs = parseTime(row["expires_at"]?.jsonPrimitive?.text()),
            )
            // A Play row without a parseable expiry is not a lifetime grant:
            // expiresAtMs 0 reads as "never expires" for promo/admin, so a
            // Play verdict that omitted its date (or garbled it) would become
            // permanent Pro. Nothing was decided — Unreachable, not Found.
            if (e.source == "play" && e.expiresAtMs <= 0L) {
                Answer.Unreachable
            } else if (e.tier == Tier.FREE) {
                Answer.Empty
            } else {
                Answer.Found(e)
            }
        }.getOrElse { Answer.Unreachable }
    }

    private fun parseTime(iso: String?): Long = IsoTime.toEpochMs(iso)

    private suspend fun save(e: Entitlement) {
        if (e.tier == Tier.FREE) return
        // A live Play subscription outranks anything the server can say. The
        // server has no verified Play row at all (verification is not wired up),
        // so what it answers for a paying device is either an older promo grant or
        // an admin one. Letting that overwrite the local Play row dropped the
        // paying relationship from the device while the charge kept coming, and
        // the next restore() then re-dated the period from scratch.
        val local = prefs.entitlement()
        if (local.source == "play" && !local.isExpired()) {
            // Refuse non-Play overwrites outright, and Play writes that are
            // not newer: a renewal verified elsewhere (second device, web
            // restore) carries a later expiry and must be able to land.
            if (e.source != "play") return
            if (local.expiresAtMs >= e.expiresAtMs && local.expiresAtMs > 0L) return
        }
        prefs.setEntitlement(e)
    }
}

private fun JsonPrimitive.text(): String? = if (this is JsonNull) null else content
