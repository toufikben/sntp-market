package dz.sntp.market.data.auth

import dz.sntp.market.data.local.Prefs

/**
 * Adapts [Prefs] to [IdentityStore]. Kept out of [Prefs] itself so the DataStore
 * class stays free of the auth interfaces and the test double stays trivial.
 */
class PrefsIdentityStore(private val prefs: Prefs) : IdentityStore {
    override val deviceId: String get() = prefs.deviceId

    override suspend fun savedToken(): String? =
        prefs.authToken()?.let(TokenCipher::decrypt)

    override suspend fun savedRefresh(): String? =
        prefs.authRefresh()?.let(TokenCipher::decrypt)

    override suspend fun saveSession(token: String?, refreshToken: String?) {
        prefs.saveSession(
            token?.let(TokenCipher::encrypt),
            refreshToken?.let(TokenCipher::encrypt),
        )
    }

    override suspend fun pendingAnonRefresh(): String? =
        prefs.pendingAnonRefresh()?.let(TokenCipher::decrypt)

    override suspend fun savePendingAnonRefresh(refreshToken: String) {
        // Encryption failure stores nothing: a plaintext stash would leak
        // the anon refresh token in the clear, against the fail-closed rule.
        TokenCipher.encrypt(refreshToken)?.let { prefs.setPendingAnonRefresh(it) }
    }

    override suspend fun clearPendingAnonRefresh() {
        prefs.clearPendingAnonRefresh()
    }
}
