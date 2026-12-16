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
        // Encryption failure stores NOTHING and clears any previous stash:
        // leaving the old value meant a later login could merge a stale
        // (possibly pre-fix plaintext) anon identity into the wrong account.
        val encrypted = TokenCipher.encrypt(refreshToken)
        if (encrypted != null) {
            prefs.setPendingAnonRefresh(encrypted)
        } else {
            prefs.clearPendingAnonRefresh()
        }
    }

    override suspend fun clearPendingAnonRefresh() {
        prefs.clearPendingAnonRefresh()
    }
}
