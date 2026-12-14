package dz.sntp.market.data.auth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The network operations [AuthManager] needs. Narrow on purpose: the tests drive
 * every branch without OkHttp, and the real implementation is four lines on top
 * of [dz.sntp.market.data.remote.SupabaseClient].
 */
interface AuthApi {
    fun signInAnonymously(): Result<String>
    fun refresh(refreshToken: String): Result<String>
    fun linkDevice(deviceId: String, bearer: String): Result<Unit>
    fun deleteAccount(bearer: String): Result<Unit>
    /** Raw auth response body; may or may not carry a session (confirmation pending). */
    fun signUpEmail(email: String, password: String): Result<String>
    fun signInEmail(email: String, password: String): Result<String>
    fun resendConfirmation(email: String): Result<Unit>
    fun recoverPassword(email: String): Result<Unit>
    /** Grants the trader role to a confirmed-email session. Best effort. */
    fun becomeTrader(bearer: String): Result<Unit>
    /** Merges the anonymous identity into the caller's email account. */
    fun mergeEmail(anonToken: String, bearer: String): Result<String>
}

/** Where the session lives between launches. */
interface IdentityStore {
    val deviceId: String
    suspend fun savedToken(): String?
    suspend fun savedRefresh(): String?
    suspend fun saveSession(token: String?, refreshToken: String?)
    suspend fun pendingAnonRefresh(): String?
    suspend fun savePendingAnonRefresh(refreshToken: String)
    suspend fun clearPendingAnonRefresh()
}

/**
 * Silent anonymous identity.
 *
 * The vote path is only trustworthy if a vote can be attributed to a stable
 * `auth.uid()`. A token held in memory alone made every relaunch a new user, so
 * reputation, entitlement and forecasts were thrown away each time the phone
 * was restarted. The session is therefore persisted, refreshed when expired, and
 * only replaced by a brand-new anonymous user when the refresh token itself is
 * dead.
 *
 * Nothing here throws: every failure degrades to the anon key, which still reads
 * public data. A vote without a real JWT is refused by the server, which is the
 * correct outcome — the alternative is a vote that looks successful and counts
 * for nobody.
 */
/** What the vote path needs from identity; keeps the repo off AuthManager's API. */
interface SessionProvider {
    suspend fun ensureIdentity(): Result<String>
    fun bearer(): String?
}

class AuthManager(
    private val api: AuthApi,
    private val store: IdentityStore,
    private val anonKey: String,
) : SessionProvider {
    @Volatile
    private var cached: String? = null

    /** After deletion no anon fallback: it would recreate the identity just erased. */
    @Volatile
    private var deleted = false

    private val mutex = Mutex()

    /** The token to send, or the anon key when no identity could be established. */
    override fun bearer(): String? =
        cached ?: if (deleted) null else anonKey.takeIf { it.isNotBlank() }

    /**
     * Establishes an identity once. Concurrent callers share the single in-flight
     * attempt instead of each creating a separate anonymous user — three parallel
     * screens asking for a token used to mean three accounts on one phone.
     */
    override suspend fun ensureIdentity(): Result<String> {
        if (deleted) return Result.failure(IllegalStateException("account deleted"))
        if (anonKey.isBlank()) return Result.failure(IllegalStateException("not configured"))
        cached?.let { return Result.success(it) }

        return mutex.withLock {
            cached?.let { return@withLock Result.success(it) }

            store.savedToken()?.let { saved ->
                // Supabase access tokens live one hour. Reusing an expired one
                // made every write fail 401, and the client classifies that as
                // permanent, so votes were dropped instead of queued. Refresh
                // before using it; an unparseable value is left alone for tests
                // and legacy stores.
                if (!isExpired(saved)) {
                    cached = saved
                    return@withLock Result.success(saved)
                }
                store.saveSession(null, store.savedRefresh())
            }

            store.savedRefresh()?.let { refreshToken ->
                val refreshed = api.refresh(refreshToken)
                if (refreshed.isSuccess) {
                    parseSession(refreshed.getOrThrow())?.let { (token, refresh) ->
                        persist(token, refresh)
                        return@withLock Result.success(token)
                    }
                }
                // The refresh token is dead: drop it so we do not retry a value
                // the server has already rejected on every future launch.
                store.saveSession(null, null)
            }

            val created = api.signInAnonymously()
            if (created.isFailure) {
                return@withLock Result.failure(
                    created.exceptionOrNull() ?: IllegalStateException("signup failed"),
                )
            }

            val session = parseSession(created.getOrThrow())
                ?: return@withLock Result.failure(IllegalStateException("malformed session"))

            persist(session.first, session.second)

            // Best effort: a failed link leaves a working identity that simply
            // cannot vote until the next launch retries it.
            runCatching { api.linkDevice(store.deviceId, session.first) }

            Result.success(session.first)
        }
    }

    /**
     * Deletes the account and all server-side data, then forgets the local
     * session.
     *
     * The server verifies the JWT before deleting anything, and the caller is
     * told whether it actually did. The earlier version swallowed the failure
     * and dropped the token anyway: the user was shown a confirm-and-be-done
     * flow, the server still held every vote and report, and the anonymous
     * identity that owned them was gone — unreachable, undeletable, and never
     * mentioned. A request that fails must fail visibly and keep the identity
     * so the delete can be retried.
     */
    suspend fun deleteAccount(): Result<Unit> {
        val jwt = cached ?: store.savedToken()
        if (jwt.isNullOrBlank() || anonKey.isBlank()) {
            // Nothing exists server-side to delete.
            cached = null
            deleted = true
            store.saveSession(null, null)
            return Result.success(Unit)
        }
        val result = api.deleteAccount(jwt)
        if (result.isSuccess) {
            cached = null
            deleted = true
            store.saveSession(null, null)
        }
        return result
    }

    /**
     * Ends the "just deleted" state so a brand-new anonymous identity can be
     * created. Called when the user accepts the intro again: without it the
     * process stayed unable to sign in until the app was killed, so the first
     * session after a deletion was silently read-only.
     */
    fun reopenIdentity() {
        deleted = false
    }

    // ------------------------------------------------------------- traders

    /** Email + confirmation straight from the current JWT claims; no network. */
    suspend fun traderClaims(): Pair<String?, Boolean> {
        val token = cached ?: store.savedToken()
        val claims = token?.let { parseClaims(it) } ?: return null to false
        val email = claims["email"]
        val confirmed = claims["email_confirmed_at"] != null
        return email to confirmed
    }

    /**
     * Registers a trader email account. Returns "pending" when the server
     * wants the inbox confirmation first (no session yet), "signed" when a
     * session came back and the anonymous identity was merged into it.
     */
    suspend fun registerTrader(email: String, password: String): Result<String> {
        if (anonKey.isBlank()) return Result.failure(IllegalStateException("not configured"))
        stashAnonRefresh()
        val res = api.signUpEmail(email, password)
        if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("signup failed"))
        val session = parseSession(res.getOrThrow()) ?: return Result.success("pending")
        persist(session.first, session.second)
        runCatching { api.linkDevice(store.deviceId, session.first) }
        runCatching { api.becomeTrader(session.first) }
        mergePendingAnon()
        return Result.success("signed")
    }

    /** Signs in an existing trader account and merges any stashed anon identity. */
    suspend fun loginTrader(email: String, password: String): Result<String> {
        if (anonKey.isBlank()) return Result.failure(IllegalStateException("not configured"))
        stashAnonRefresh()
        val res = api.signInEmail(email, password)
        if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("sign-in failed"))
        val session = parseSession(res.getOrThrow())
            ?: return Result.failure(IllegalStateException("malformed session"))
        persist(session.first, session.second)
        runCatching { api.linkDevice(store.deviceId, session.first) }
        runCatching { api.becomeTrader(session.first) }
        mergePendingAnon()
        return Result.success("signed")
    }

    /** Ends the current session locally; the next launch mints a fresh anon identity. */
    suspend fun signOut() {
        cached = null
        deleted = false
        store.saveSession(null, null)
        store.clearPendingAnonRefresh()
    }

    suspend fun resendTraderConfirmation(email: String): Result<Unit> =
        api.resendConfirmation(email)

    suspend fun recoverTraderPassword(email: String): Result<Unit> =
        api.recoverPassword(email)

    /**
     * Keeps the anonymous refresh token alive across the email switch. Only
     * stashes when the live session is actually anonymous (no email claim):
     * an email user's refresh must never be replayed as "the anon side".
     */
    private suspend fun stashAnonRefresh() {
        val current = cached ?: store.savedToken()
        val isAnon = current == null || parseClaims(current)["email"] == null
        if (!isAnon) return
        store.savedRefresh()?.let { runCatching { store.savePendingAnonRefresh(it) } }
    }

    /**
     * Mints a fresh anon access token from the stashed refresh and asks the
     * server to fold that identity into the email account. Best effort: on
     * failure the stash stays for the next login attempt.
     */
    private suspend fun mergePendingAnon() {
        val pending = store.pendingAnonRefresh() ?: return
        val emailJwt = cached ?: return
        val refreshed = api.refresh(pending).getOrNull() ?: return
        val anonSession = parseSession(refreshed) ?: return
        if (anonSession.first == emailJwt) return
        if (api.mergeEmail(anonSession.first, emailJwt).isSuccess) {
            runCatching { store.clearPendingAnonRefresh() }
        }
    }

    private fun parseClaims(token: String): Map<String, String?> {
        val parts = token.split(".")
        if (parts.size != 3) return emptyMap()
        val payload = runCatching {
            java.util.Base64.getUrlDecoder().decode(parts[1])
        }.getOrNull() ?: return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(String(payload, Charsets.UTF_8)) }
            .getOrNull()?.jsonObject ?: return emptyMap()
        // Real Supabase JWTs nest objects (app_metadata, user_metadata):
        // jsonPrimitive throws on those. Only primitives become claims.
        return obj.entries.associate { (k, v) ->
            k to (v as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.takeIf { it != "null" }
        }
    }

    private suspend fun persist(token: String, refresh: String?) {
        cached = token
        store.saveSession(token, refresh)
    }

    /** True when the JWT's `exp` is within a minute of now (or already past). */
    private fun isExpired(token: String): Boolean {
        val parts = token.split(".")
        if (parts.size != 3) return false
        val payload = runCatching {
            java.util.Base64.getUrlDecoder().decode(parts[1])
        }.getOrNull() ?: return false
        val exp = runCatching {
            Json.parseToJsonElement(String(payload, Charsets.UTF_8))
                .jsonObject["exp"]?.jsonPrimitive?.content?.toLongOrNull()
        }.getOrNull() ?: return false
        return exp * 1000L <= System.currentTimeMillis() + 60_000L
    }

    private fun parseSession(body: String): Pair<String, String?>? {
        val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        fun field(name: String): String? =
            obj[name]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" }
        val token = field("access_token") ?: return null
        return token to field("refresh_token")
    }
}
