package dz.sntp.market.data.integrity

import android.content.Context
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityException
import com.google.android.play.core.integrity.StandardIntegrityManager
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenRequest
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Real Play Integrity signer.
 *
 * The standard (not classic) API is used because Google is retiring the classic
 * request flow. Preparation is cached: `prepareIntegrityToken` is the expensive
 * call, and doing it per vote added seconds to a button the user presses inside
 * a market with poor signal.
 */
class PlayIntegritySigner(
    context: Context,
    private val cloudProjectNumber: Long,
) : IntegritySigner {

    private val appContext = context.applicationContext

    @Volatile
    private var prepared: StandardIntegrityManager.StandardIntegrityTokenProvider? = null

    override fun requestToken(requestHash: String, onResult: (String?) -> Unit) {
        val provider = prepared
        if (provider != null) {
            request(provider, requestHash, onResult)
            return
        }
        IntegrityManagerFactory.createStandard(appContext)
            .prepareIntegrityToken(
                StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
                    .setCloudProjectNumber(cloudProjectNumber)
                    .build(),
            )
            .addOnSuccessListener { tokenProvider ->
                prepared = tokenProvider
                request(tokenProvider, requestHash, onResult)
            }
            .addOnFailureListener { onResult(null) }
    }

    private fun request(
        provider: StandardIntegrityManager.StandardIntegrityTokenProvider,
        requestHash: String,
        onResult: (String?) -> Unit,
    ) {
        provider.request(
            StandardIntegrityTokenRequest.builder().setRequestHash(requestHash).build(),
        )
            .addOnSuccessListener { onResult(it.token()) }
            .addOnFailureListener { error ->
                // A dead provider must not be reused: every later vote would fail
                // with the same error until the process restarted.
                // StandardIntegrityException has no stable public constant for a
                // dead provider across library versions. Clear on every failure:
                // re-preparing once is cheap, reusing a dead provider is not.
                if (error is StandardIntegrityException) {
                    prepared = null
                }
                onResult(null)
            }
    }
}

/** Bridges the callback API to a suspend call for callers that prefer one. */
suspend fun IntegritySigner.awaitToken(requestHash: String): String? =
    suspendCoroutine { cont -> requestToken(requestHash) { cont.resume(it) } }
