package dz.sntp.market.data.auth

import dz.sntp.market.data.remote.SupabaseClient

/** [AuthApi] over the real [SupabaseClient]. */
class SupabaseAuthApi(private val client: SupabaseClient) : AuthApi {
    override fun signInAnonymously(): Result<String> = client.signInAnonymously()

    override fun refresh(refreshToken: String): Result<String> = client.refreshToken(refreshToken)

    override fun linkDevice(deviceId: String, bearer: String): Result<Unit> =
        client.linkDevice(deviceId, bearer)

    override fun deleteAccount(bearer: String): Result<Unit> =
        client.postFunction("delete-account", "{}", bearer).map { }

    override fun signUpEmail(email: String, password: String): Result<String> =
        client.signUpEmail(email, password)

    override fun signInEmail(email: String, password: String): Result<String> =
        client.signInEmail(email, password)

    override fun resendConfirmation(email: String): Result<Unit> =
        client.resendConfirmation(email)

    override fun recoverPassword(email: String): Result<Unit> =
        client.recoverPassword(email)

    override fun becomeTrader(bearer: String): Result<Unit> =
        client.becomeTrader(bearer)

    override fun mergeEmail(anonToken: String, bearer: String): Result<String> =
        client.mergeEmail(anonToken, bearer)

    override fun updatePassword(bearer: String, newPassword: String): Result<Unit> =
        client.updatePassword(bearer, newPassword)

    override fun verifyUser(bearer: String): Result<String> =
        client.verifyUser(bearer)
}
