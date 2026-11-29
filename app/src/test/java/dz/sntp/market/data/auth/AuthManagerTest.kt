package dz.sntp.market.data.auth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The identity has to survive a relaunch, a failed refresh, and a dead network.
 * Losing it means losing reputation, entitlement and forecasts, so every one of
 * those paths is pinned here rather than discovered in production.
 */
class AuthManagerTest {

    private class FakeApi(
        var signIn: () -> Result<String> = { Result.failure(IllegalStateException("offline")) },
        var refresh: (String) -> Result<String> = { Result.failure(IllegalStateException("no refresh")) },
        var link: (String, String) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    ) : AuthApi {
        var signInCalls = 0
        var refreshCalls = 0
        var linkCalls = 0
        var lastRefreshToken: String? = null
        var lastBearerForLink: String? = null

        override fun signInAnonymously(): Result<String> {
            signInCalls++
            return signIn()
        }

        override fun refresh(refreshToken: String): Result<String> {
            refreshCalls++
            lastRefreshToken = refreshToken
            return refresh(refreshToken)
        }

        override fun linkDevice(deviceId: String, bearer: String): Result<Unit> {
            linkCalls++
            lastBearerForLink = bearer
            return link(deviceId, bearer)
        }
    }

    private class FakeStore(
        override val deviceId: String = "device123",
        var token: String? = null,
        var refresh: String? = null,
    ) : IdentityStore {
        override suspend fun savedToken(): String? = token
        override suspend fun savedRefresh(): String? = refresh
        override suspend fun saveSession(token: String?, refreshToken: String?) {
            this.token = token
            this.refresh = refreshToken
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

    @Test
    fun `rejected stored token is refreshed instead of creating a new identity`() = runBlocking {
        val api = FakeApi(refresh = { Result.success(session("fresh-jwt", "r2")) })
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
    fun `failed refresh falls back to a new anonymous identity`() = runBlocking {
        val api = FakeApi(
            signIn = { Result.success(session("new-jwt", "r9")) },
            refresh = { Result.failure(IllegalStateException("expired")) },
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
        val api = FakeApi(signIn = { Result.success(session("new-jwt", "r9")) })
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
            signIn = { Result.success(session("new-jwt", "r9")) },
            link = { _, _ -> Result.failure(IllegalStateException("rpc down")) },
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
        val api = FakeApi(signIn = { Result.success(session("new-jwt", "r9")) })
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
        assertEquals("", mgr.bearer())
    }

    @Test
    fun `session without a refresh token is still stored`() = runBlocking {
        val api = FakeApi(signIn = { Result.success(session("only-jwt", null)) })
        val store = FakeStore(token = null, refresh = null)
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        mgr.ensureIdentity()

        assertEquals("only-jwt", store.token)
        assertNull(store.refresh)
        assertNotNull(mgr.bearer())
    }

    @Test
    fun `malformed session body does not crash or persist a bogus token`() = runBlocking {
        val api = FakeApi(signIn = { Result.success("<html>502</html>") })
        val store = FakeStore(token = null, refresh = null)
        val mgr = AuthManager(api, store, anonKey = "anon-key")

        val result = mgr.ensureIdentity()

        assertTrue(result.isFailure)
        assertNull(store.token)
        assertEquals("anon-key", mgr.bearer())
    }
}
