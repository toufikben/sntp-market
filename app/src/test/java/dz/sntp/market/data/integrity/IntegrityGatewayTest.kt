package dz.sntp.market.data.integrity

import java.security.SecureRandom
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrityGatewayTest {

    private class FakeSigner(private val token: String?) : IntegritySigner {
        var lastHash: String? = null
        override fun requestToken(requestHash: String, onResult: (String?) -> Unit) {
            lastHash = requestHash
            onResult(token)
        }
    }

    /** Deterministic bytes so the nonce format can be asserted exactly. */
    private class FixedRandom : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            for (i in bytes.indices) bytes[i] = (i + 1).toByte()
        }
    }

    @Test
    fun `nonce is 32 lowercase hex characters`() = runBlocking {
        val gw = IntegrityGateway(FakeSigner("tok"), FixedRandom())
        val (_, nonce) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
        assertEquals(32, nonce.length)
        assertTrue(nonce.matches(Regex("[0-9a-f]{32}")))
    }

    @Test
    fun `every call uses a fresh nonce`() = runBlocking {
        val gw = IntegrityGateway(FakeSigner("tok"))
        val (_, first) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
        val (_, second) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
        assertNotEquals(first, second)
    }

    @Test
    fun `request hash binds the action, the market and the nonce`() = runBlocking {
        val signer = FakeSigner("tok")
        val gw = IntegrityGateway(signer, FixedRandom())

        val (_, nonce) = gw.tokenAndNonce("vote", "sntp-el-hamiz")

        assertEquals("vote:sntp-el-hamiz:$nonce", signer.lastHash)
    }

    @Test
    fun `a signer that returns null yields an empty token, never a crash`() = runBlocking {
        val gw = IntegrityGateway(FakeSigner(null), FixedRandom())
        val (token, nonce) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
        assertEquals("", token)
        assertEquals(32, nonce.length)
    }

    @Test
    fun `a throwing signer yields an empty token so the caller can report a clean failure`() =
        runBlocking {
            val gw = IntegrityGateway(
                object : IntegritySigner {
                    override fun requestToken(requestHash: String, onResult: (String?) -> Unit) {
                        throw IllegalStateException("play services missing")
                    }
                },
                FixedRandom(),
            )
            val (token, _) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
            assertEquals("", token)
        }

    @Test
    fun `debug builds use the stub signer that the server recognises as unofficial`() {
        val signer = stubSigner()
        signer.requestToken("vote:x:y") { token ->
            assertEquals(IntegrityGateway.DEBUG_TOKEN, token)
        }
    }
}
