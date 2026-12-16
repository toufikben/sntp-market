package dz.sntp.market.data.auth

import dz.sntp.market.data.remote.ApiException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * The identity has to survive a relaunch, a failed refresh, and a dead network.
 * Losing it means losing reputation, entitlement and forecasts, so every one of
 * those paths is pinned here rather than discovered in production.
 */
class AuthManagerTest {

    private class FakeApi(
        private val signInResponse: () -> Result<String> = {
            Result.failure(IllegalStateException("offline"))
        },
        private val refreshResponse: (String) -> Result<String> = {
            Result.failure(IllegalStateException("no refresh"))
        },
        private val linkResponse: (String, String) -> Result<Unit> = { _, _ ->
            Result.success(Unit)
        },
        private val deleteResponse: () -> Result<Unit> = { Result.success(Unit) },
    ) : AuthApi {
        var signInCalls = 0
        var refreshCalls = 0
        var linkCalls = 0
        var lastRefreshToken: String? = null
        var lastBearerForLink: String? = null

        override fun signInAnonymously(): Result<String> {
            signInCalls++
            return signInResponse()
        }

        override fun refresh(refreshToken: String): Result<String> {
            refreshCalls++
            lastRefreshToken = refreshToken
            return refreshResponse(refreshToken)
        }

        override fun linkDevice(deviceId: String, bearer: String): Result<Unit> {
            linkCalls++
            lastBearerForLink = bearer
            return linkResponse(deviceId, bearer)
        }

        var deleteCalls = 0
        override fun deleteAccount(bearer: String): Result<Unit> {
            deleteCalls++
            return deleteResponse()
        }

        var signUpResponse: () -> Result<String> = {
            Result.failure(IllegalStateException("offline"))
        }
        var signInEmailResponse: () -> Result<String> = {
            Result.failure(IllegalStateException("offline"))
        }
        var updatePasswordResponse: () -> Result<Unit> = { Result.success(Unit) }
        var becomeTraderCalls = 0
        var updatePasswordCalls = 0
        var mergeCalls = 0
        var lastMergeAnon: String? = null

        override fun signUpEmail(email: String, password: String): Result<String> =
            signUpResponse()

        override fun signInEmail(email: String, password: String): Result<String> =
            signInEmailResponse()

        override fun resendConfirmation(email: String): Result<Unit> = Result.success(Unit)

        override fun recoverPassword(email: String): Result<Unit> = Result.success(Unit)

        override fun becomeTrader(bearer: String): Result<Unit> {
            becomeTraderCalls++
            return Result.success(Unit)
        }

        override fun mergeEmail(anonToken: String, bearer: String): Result<String> {
            mergeCalls++
            lastMergeAnon = anonToken
            return Result.success("""{"merged":true}""")
        }

        override fun updatePassword(bearer: String, newPassword: String): Result<Unit> {
            updatePasswordCalls++
            return updatePasswordResponse()
        }

        var verifyUserResponse: () -> Result<String> = { Result.success("""{"id":"u1"}""") }

        override fun verifyUser(bearer: String): Result<String> = verifyUserResponse()
    }

    private class FakeStore(
        override val deviceId: String = "device123",
        var token: String? = null,
        var refresh: String? = null,
        var pendingAnon: String? = null,
    ) : IdentityStore {
        override suspend fun savedToken(): String? = token
        override suspend fun savedRefresh(): String? = refresh
        override suspend fun saveSession(token: String?, refreshToken: String?) {
            this.token = token
            this.refresh = refreshToken
        }
        override suspend fun pendingAnonRefresh(): String? = pendingAnon
        override suspend fun savePendingAnonRefresh(refreshToken: String) {
            pendingAnon = refreshToken
        }
        override suspend fun clearPendingAnonRefresh() {
            pendingAnon = null
        }
    }

    private fun session(access: String, refresh: String? = "r1") =
        """{"access_token":"$access","refresh_token":${refresh?.let { "\"$it\"" } ?: "null"},"token_type":"bearer"}"""

    @Test
    fun `falls back to the anon key when no session exists and signup fails`() = runBlocking {
        val api = FakeApi()
        val mgr = AuthManager(api, FakeStore(), anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertTrue(result.isFailure)
        assertEquals("anon-key", mgr.bearer())
        assertEquals(1, api.signInCalls)
    }

    @Test
    fun `reuses a stored token without any network call`() = runBlocking {
        val api = FakeApi()
        val store = FakeStore(token = "saved-jwt", refresh = "saved-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertEquals("saved-jwt", result.getOrNull())
        assertEquals("saved-jwt", mgr.bearer())
        assertEquals(0, api.signInCalls)
        assertEquals(0, api.refreshCalls)
    }

    private fun jwtExpiringIn(seconds: Long): String {
        val payload = """{"exp":${System.currentTimeMillis() / 1000 + seconds}}"""
        val body = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payload.toByteArray(Charsets.UTF_8))
        return "header.$body.signature"
    }

    @Test
    fun `expired stored token is refreshed before it can fail every write`() = runBlocking {
        val api = FakeApi(refreshResponse = { Result.success(session("fresh-jwt", "r2")) })
        val store = FakeStore(token = jwtExpiringIn(-60), refresh = "saved-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        // withTimeout guards a regression of the reentrant-mutex hang: the
        // refresh path persists from inside its own withLock, and a
        // persist() that re-locks deadlocks the first ever cold start
        // instead of failing (it once hung a CI run for 80 minutes).
        val result = withTimeout(10_000) { mgr.ensureIdentity() }

        assertEquals("fresh-jwt", result.getOrNull())
        assertEquals(1, api.refreshCalls)
        assertEquals(0, api.signInCalls)
    }

    @Test
    fun `first cold start with no session completes instead of deadlocking`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("anon-jwt", "r-a")) })
        val store = FakeStore()
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = withTimeout(10_000) { mgr.ensureIdentity() }

        assertTrue(result.isSuccess)
        assertEquals(1, api.signInCalls)
        assertEquals("anon-jwt", result.getOrNull())
        assertEquals("anon-jwt", store.token)
    }

    @Test
    fun `rejected stored token is refreshed instead of creating a new identity`() = runBlocking {
        val api = FakeApi(refreshResponse = { Result.success(session("fresh-jwt", "r2")) })
        val store = FakeStore(token = null, refresh = "saved-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertEquals("fresh-jwt", result.getOrNull())
        assertEquals("saved-refresh", api.lastRefreshToken)
        assertEquals(1, api.refreshCalls)
        assertEquals(0, api.signInCalls)
        assertEquals("fresh-jwt", store.token)
        assertEquals("r2", store.refresh)
    }

    @Test
    fun `transient refresh failure keeps the identity instead of replacing it`() = runBlocking {
        // A timeout/5xx says nothing about the refresh token. The old code
        // cleared it on ANY failure and minted a new anonymous user, which
        // silently stranded a trader's reputation, role and forecasts
        // behind a brand-new identity because the signal blinked once.
        val api = FakeApi(
            signInResponse = { Result.success(session("new-jwt", "r9")) },
            refreshResponse = { Result.failure(IllegalStateException("timeout")) },
        )
        val store = FakeStore(token = null, refresh = "live-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertTrue(result.isFailure)
        assertEquals(0, api.signInCalls)
        assertEquals("live-refresh", store.refresh)
        assertNull(store.token)
    }

    @Test
    fun `permanently rejected refresh falls back to a new anonymous identity`() = runBlocking {
        val api = FakeApi(
            signInResponse = { Result.success(session("new-jwt", "r9")) },
            refreshResponse = { Result.failure(ApiException(400, "invalid refresh token")) },
        )
        val store = FakeStore(token = null, refresh = "dead-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertEquals("new-jwt", result.getOrNull())
        assertEquals(1, api.signInCalls)
        assertEquals("new-jwt", store.token)
        assertEquals("r9", store.refresh)
    }

    @Test
    fun `signup links the device and persists the session`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("new-jwt", "r9")) })
        val store = FakeStore(deviceId = "abc123", token = null, refresh = null)
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        mgr.ensureIdentity()

        assertEquals(1, api.linkCalls)
        assertEquals("new-jwt", api.lastBearerForLink)
        assertEquals("abc123", store.deviceId)
    }

    @Test
    fun `a failed device link still leaves a usable identity`() = runBlocking {
        val api = FakeApi(
            signInResponse = { Result.success(session("new-jwt", "r9")) },
            linkResponse = { _, _ -> Result.failure(IllegalStateException("rpc down")) },
        )
        val store = FakeStore(token = null, refresh = null)
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertEquals("new-jwt", result.getOrNull())
        assertEquals("new-jwt", mgr.bearer())
        assertEquals("new-jwt", store.token)
    }

    @Test
    fun `a second call does not repeat the network round trip`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("new-jwt", "r9")) })
        val mgr = AuthManager(api, FakeStore(), anonKey = "anon-key")

        mgr.ensureIdentity()
        mgr.ensureIdentity()

        assertEquals(1, api.signInCalls)
    }

    @Test
    fun `blank anon key means no identity attempt at all`() = runBlocking {
        val api = FakeApi()
        val mgr = AuthManager(api, FakeStore(), anonKey = "")

        val result = mgr.ensureIdentity()

        assertTrue(result.isFailure)
        assertEquals(0, api.signInCalls)
        // An unconfigured build still has to hand something to the HTTP layer;
        // it is the empty anon key, which the server rejects.
        assertNull(mgr.bearer())
    }

    @Test
    fun `session without a refresh token is still stored`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("only-jwt", null)) })
        val store = FakeStore(token = null, refresh = null)
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        mgr.ensureIdentity()

        assertEquals("only-jwt", store.token)
        assertNull(store.refresh)
        assertNotNull(mgr.bearer())
    }

    @Test
    fun `deleting an account clears the local session`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("jwt", "r")) })
        val store = FakeStore()
        val mgr = AuthManager(api, store, anonKey = "anon-key")
        mgr.ensureIdentity()

        assertTrue(mgr.deleteAccount().isSuccess)

        assertEquals(1, api.deleteCalls)
        assertNull(store.token)
        assertNull(store.refresh)
        assertNull(mgr.bearer())
    }

    @Test
    fun `a failed delete keeps the identity so it can be retried`() = runBlocking {
        val api = FakeApi(
            signInResponse = { Result.success(session("jwt", "r")) },
            deleteResponse = { Result.failure(IllegalStateException("offline")) },
        )
        val store = FakeStore()
        val mgr = AuthManager(api, store, anonKey = "anon-key")
        mgr.ensureIdentity()

        val result = mgr.deleteAccount()

        // The server still holds every row: dropping the token would have left
        // them ownerless and impossible to delete from the app ever again.
        assertTrue(result.isFailure)
        assertEquals("jwt", store.token)
        assertEquals(1, api.deleteCalls)
        assertNotNull(mgr.bearer())
    }

    @Test
    fun `malformed session body does not crash or persist a bogus token`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success("<html>502</html>") })
        val store = FakeStore(token = null, refresh = null)
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertTrue(result.isFailure)
        assertNull(store.token)
        assertEquals("anon-key", mgr.bearer())
    }

    // ------------------------------------------------------------ trader auth

    private fun jwtWithClaims(email: String?, confirmedAt: String?): String {
        fun enc(s: String) = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(s.toByteArray(Charsets.UTF_8))
        val claims = buildString {
            append("{")
            if (email != null) append("\"email\":\"$email\",")
            if (confirmedAt != null) append("\"email_confirmed_at\":\"$confirmedAt\",")
            append("\"exp\":9999999999}")
        }
        return enc("{\"alg\":\"none\"}") + "." + enc(claims) + ".sig"
    }

    @Test
    fun `register without session stays pending and stashes the anon refresh`() = runBlocking {
        val api = FakeApi()
        api.signUpResponse = { Result.success("""{"id":"new-user","email":"t@x.dz"}""") }
        val store = FakeStore(token = jwtWithClaims(null, null), refresh = "anonRefresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.registerTrader("t@x.dz", "secret1")

        assertEquals("pending", result.getOrNull())
        assertEquals("anonRefresh", store.pendingAnon)
        assertEquals(0, api.mergeCalls)
    }

    @Test
    fun `register with session merges the stashed anon identity`() = runBlocking {
        val emailJwt = jwtWithClaims("t@x.dz", "2026-12-01T00:00:00Z")
        val api = FakeApi(refreshResponse = { token ->
            if (token == "anonRefresh") Result.success(session("anon-access", "anon-r2"))
            else Result.failure(IllegalStateException("unexpected"))
        })
        api.signUpResponse = { Result.success(session(emailJwt, "emailRefresh")) }
        val store = FakeStore(token = jwtWithClaims(null, null), refresh = "anonRefresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.registerTrader("t@x.dz", "secret1")

        assertEquals("signed", result.getOrNull())
        assertEquals(1, api.becomeTraderCalls)
        assertEquals(1, api.mergeCalls)
        assertEquals("anon-access", api.lastMergeAnon)
        assertNull(store.pendingAnon)
    }

    @Test
    fun `login merges a previously stashed anon identity`() = runBlocking {
        val emailJwt = jwtWithClaims("t@x.dz", "2026-12-01T00:00:00Z")
        val api = FakeApi(refreshResponse = { token ->
            if (token == "stashed") Result.success(session("anon-access-2", "r"))
            else Result.failure(IllegalStateException("unexpected"))
        })
        api.signInEmailResponse = { Result.success(session(emailJwt, "emailRefresh")) }
        val store = FakeStore(token = null, refresh = null, pendingAnon = "stashed")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.loginTrader("t@x.dz", "secret1")

        assertEquals("signed", result.getOrNull())
        assertEquals(1, api.mergeCalls)
        assertEquals("anon-access-2", api.lastMergeAnon)
        assertNull(store.pendingAnon)
    }

    @Test
    fun `traderClaims survives nested JWT objects instead of crashing`() = runBlocking {
        // Real Supabase access tokens nest app_metadata/user_metadata objects;
        // reading them as primitives used to crash the app on launch.
        fun enc(s: String) = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(s.toByteArray(Charsets.UTF_8))
        val payload = """{"email":"t@x.dz","email_confirmed_at":"2026-12-01T00:00:00Z",""" +
            """"app_metadata":{"provider":"email"},"user_metadata":{"theme":"dark"},"exp":9999999999}"""
        val jwt = enc("{\"alg\":\"none\"}") + "." + enc(payload) + ".sig"
        val api = FakeApi(signInResponse = { Result.success(session(jwt, "r1")) })
        val store = FakeStore()
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        mgr.ensureIdentity()
        val (email, confirmed) = mgr.traderClaims()
        assertEquals("t@x.dz", email)
        assertEquals(true, confirmed)
    }

    @Test
    fun `promoteConfirmedEmailIfNeeded lifts a legacy confirmed account`() = runBlocking {
        // Pre-trader-era account: confirmed email, role still 'user'. Without
        // the promotion it signs in and displays as a trader while every
        // trader write is refused server-side for lack of the role.
        val emailJwt = jwtWithClaims("t@x.dz", "2026-12-01T00:00:00Z")
        val api = FakeApi(signInResponse = { Result.success(session(emailJwt, "r1")) })
        val mgr = AuthManager(api, FakeStore(), anonKey = "anon-key")
        mgr.ensureIdentity()

        mgr.promoteConfirmedEmailIfNeeded()

        assertEquals(1, api.becomeTraderCalls)
    }

    @Test
    fun `promoteConfirmedEmailIfNeeded skips guests entirely`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("anon-jwt", "r1")) })
        val mgr = AuthManager(api, FakeStore(), anonKey = "anon-key")
        mgr.ensureIdentity()

        mgr.promoteConfirmedEmailIfNeeded()

        assertEquals(0, api.becomeTraderCalls)
    }

    @Test
    fun `adoptEmailSession verifies first, then persists, links and promotes`() = runBlocking {
        val api = FakeApi()
        val store = FakeStore(token = "good-jwt", refresh = "good-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.adoptEmailSession("recovery-jwt", "recovery-refresh")

        assertTrue(result.isSuccess)
        assertEquals("recovery-jwt", store.token)
        assertEquals("recovery-refresh", store.refresh)
        assertEquals(1, api.linkCalls)
        assertEquals(1, api.becomeTraderCalls)
    }

    @Test
    fun `adoptEmailSession refuses an unverified token and keeps the good session`() = runBlocking {
        // Any app can fire the browsable deep link with a garbage bearer:
        // adopting it unverified used to overwrite the live session and
        // wedge every write behind a token that reads as unexpired.
        val api = FakeApi()
        api.verifyUserResponse = { Result.failure(ApiException(401, "bad jwt")) }
        val store = FakeStore(token = "good-jwt", refresh = "good-refresh")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.adoptEmailSession("garbage-token", null)

        assertTrue(result.isFailure)
        assertEquals("good-jwt", store.token)
        assertEquals("good-refresh", store.refresh)
        assertEquals(0, api.linkCalls)
    }

    @Test
    fun `completePasswordReset acts on the adopted token only`() = runBlocking {
        val api = FakeApi(signInResponse = { Result.success(session("current-jwt", "r1")) })
        val mgr = AuthManager(api, FakeStore(), anonKey = "anon-key")
        mgr.ensureIdentity() // cold start links the device once already

        val result = mgr.completePasswordReset("adopted-recovery-jwt", "new-secret-1")

        assertTrue(result.isSuccess)
        assertEquals(1, api.updatePasswordCalls)
        assertEquals(1, api.becomeTraderCalls)
        // The reset's own link must carry the ADOPTED token, not the current one.
        assertEquals("adopted-recovery-jwt", api.lastBearerForLink)
    }

    @Test
    fun `deep link parsing reads implicit sessions and ignores junk`() {
        val implicit = DeepLinkSessions.parse(
            "sntp://reset-password#access_token=abc.def.ghi&refresh_token=r1&type=recovery",
        )
        assertEquals("abc.def.ghi", implicit?.accessToken)
        assertEquals("r1", implicit?.refreshToken)
        assertEquals("recovery", implicit?.type)

        val confirm = DeepLinkSessions.parse(
            "sntp://confirm-email#access_token=x.y.z&type=signup",
        )
        assertEquals("signup", confirm?.type)

        // Attacker-shaped junk must parse to nothing, never crash.
        assertNull(DeepLinkSessions.parse(null))
        assertNull(DeepLinkSessions.parse(""))
        assertNull(DeepLinkSessions.parse("sntp://reset-password"))
        assertNull(DeepLinkSessions.parse("https://evil.example/#access_token="))
        assertNull(DeepLinkSessions.parse("sntp://x#%zz=%&%%%"))
    }

    @Test
    fun `signOut clears session and pending merge`() = runBlocking {
        val api = FakeApi()
        val store = FakeStore(token = "tok", refresh = "ref", pendingAnon = "stashed")
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        mgr.signOut()

        assertNull(store.token)
        assertNull(store.refresh)
        assertNull(store.pendingAnon)
    }
}
