package dz.sntp.market.data.integrity

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import kotlin.coroutines.resume

/**
 * Play Integrity behind a one-method seam. The gateway only needs "give me a
 * token for this request hash"; everything Google-specific stays in the
 * implementation so the rest of the app is testable off-device.
 */
interface IntegritySigner {
    fun requestToken(requestHash: String, onResult: (String?) -> Unit)
}

/**
 * Produces the (token, nonce) pair the vote gateway demands.
 *
 * The nonce is generated here and sent alongside the vote. The server records it
 * in `integrity_grants` and refuses a nonce it has already seen, so a captured
 * request cannot be replayed to cast a second vote. The request hash binds the
 * token to this specific action, market and nonce — a token minted for one vote
 * does not authenticate another.
 */
class IntegrityGateway(
    private val signer: IntegritySigner,
    private val random: SecureRandom = SecureRandom(),
) {
    suspend fun tokenAndNonce(action: String, market: String): Pair<String, String> {
        val nonce = newNonce()
        val requestHash = "$action:$market:$nonce"
        // Bounded wait: a signer that never calls back used to hang the
        // caller forever (voting spinner until process death). Timeout reads
        // exactly like a null token — the caller reports a failed vote.
        val token = runCatching {
            withTimeoutOrNull(15_000L) {
                suspendCancellableCoroutine<String?> { cont ->
                    signer.requestToken(requestHash) {
                        if (cont.isActive) cont.resume(it)
                    }
                }
            }
        }.getOrNull()
        // An empty token is a normal outcome (no Play Services, debug stub off,
        // rate-limited provider). The caller reports a failed vote; it never
        // posts a vote with a token the server will reject anyway.
        return (token ?: "") to nonce
    }

    private fun newNonce(): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        return buildString(32) {
            for (b in bytes) {
                val v = b.toInt() and 0xff
                append(HEX[v ushr 4])
                append(HEX[v and 0x0f])
            }
        }
    }

    companion object {
        /**
         * What the debug signer returns. The Edge function accepts this only when
         * the project is not the production one, so an unofficial build cannot be
         * used to bypass the check in the store release.
         */
        const val DEBUG_TOKEN = "fake-integrity-token"

        private const val HEX = "0123456789abcdef"
    }
}

/** Debug signer: no Play Services call, a constant the server can recognise. */
fun stubSigner(): IntegritySigner = object : IntegritySigner {
    override fun requestToken(requestHash: String, onResult: (String?) -> Unit) {
        onResult(IntegrityGateway.DEBUG_TOKEN)
    }
}
