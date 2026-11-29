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
}
