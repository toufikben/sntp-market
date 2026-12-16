package dz.sntp.market.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the confirmation-mail redirect.
 *
 * A signup whose mail points at the project Site URL is a registration the
 * trader can never finish: the address stays unconfirmed and every trader
 * write is refused. GoTrue reads this from the QUERY string, so the assertion
 * is on the built URL, not on a body field.
 */
class SupabaseClientRedirectTest {

    private fun client() = SupabaseClient("https://x.supabase.co", "anon")

    @Test
    fun signupUrlCarriesTheConfirmDeepLink() {
        val url = client().signUpUrl()
        assertTrue(url, url.contains("/auth/v1/signup?redirect_to="))
        assertTrue(
            url,
            url.contains("redirect_to=sntp%3A%2F%2Fconfirm-email"),
        )
    }

    @Test
    fun signupUrlDoesNotDoubleTheSlash() {
        val url = client().signUpUrl()
        assertFalse(url, url.contains("supabase.co//auth"))
    }

    @Test
    fun redirectHostMatchesTheManifestHost() {
        assertEquals("sntp://confirm-email", SupabaseClient.CONFIRM_REDIRECT)
    }
}
