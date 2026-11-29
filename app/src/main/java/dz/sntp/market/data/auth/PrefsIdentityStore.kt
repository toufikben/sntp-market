package dz.sntp.market.data.auth

import dz.sntp.market.data.local.Prefs

/**
 * Adapts [Prefs] to [IdentityStore]. Kept out of [Prefs] itself so the DataStore
 * class stays free of the auth interfaces and the test double stays trivial.
 */
class PrefsIdentityStore(private val prefs: Prefs) : IdentityStore {
    override val deviceId: String get() = prefs.deviceId

    override suspend fun savedToken(): String? = prefs.authToken()

    override suspend fun savedRefresh(): String? = prefs.authRefresh()

    override suspend fun saveSession(token: String?, refreshToken: String?) {
        prefs.saveSession(token, refreshToken)
    }
}
