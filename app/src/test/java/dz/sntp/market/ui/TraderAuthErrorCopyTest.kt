package dz.sntp.market.ui

import dz.sntp.market.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Every sign-in failure names its own cause.
 *
 * The dialog used to print one sentence for all of them — «تعذّرت العملية.
 * تحقق من الاتصال وحاول مجدداً» — which sent a trader whose password was wrong
 * to check his Wi-Fi, and told a man whose address was never confirmed to try
 * the same password again. The mapping lives in one function so this test can
 * hold it: a new code that falls through to the generic server sentence fails
 * here instead of shipping.
 */
class TraderAuthErrorCopyTest {

    private val codes = listOf(
        "auth_offline",
        "auth_bad_credentials",
        "auth_unconfirmed",
        "auth_exists",
        "auth_weak_password",
        "auth_bad_email",
        "auth_rate",
        "auth_disabled",
        "auth_server",
    )

    @Test
    fun everyCodeHasItsOwnSentence() {
        val mapped = codes.map { it to authErrorRes(it) }
        // Distinct resources: two causes sharing one sentence is the bug this
        // file exists to prevent.
        assertEquals(
            "two codes share one sentence: $mapped",
            codes.size,
            mapped.map { it.second }.distinct().size,
        )
    }

    @Test
    fun noCodeLandsOnTheGenericConnectionSentence() {
        codes.forEach { code ->
            assertNotEquals(
                "$code still reads as a connection failure",
                R.string.trader_failed,
                authErrorRes(code),
            )
        }
    }

    @Test
    fun anUnknownCodeFallsBackToTheServerSentence() {
        // Never the connection sentence: an unclassified refusal is a refusal.
        assertEquals(R.string.auth_server, authErrorRes("auth_something_new"))
    }

    @Test
    fun theRateLimitIsNamedOnBothPaths() {
        // sign-in and resend report the hourly mail cap differently; both must
        // say "too many messages", not "check your connection".
        assertEquals(R.string.auth_rate, authErrorRes("auth_rate"))
        assertEquals(R.string.auth_rate, authErrorResForLegacy("failed_rate"))
        assertEquals(R.string.auth_server, authErrorResForLegacy("failed_server"))
    }
}
