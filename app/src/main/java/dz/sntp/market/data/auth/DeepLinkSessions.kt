package dz.sntp.market.data.auth

import java.net.URLDecoder

/**
 * Parses Supabase email deep links (recovery / confirmation) into a session.
 *
 * Two flows arrive through the same door:
 *  - implicit: `#access_token=...&refresh_token=...&type=recovery|signup`
 *  - PKCE:     `?code=...` (needs a code exchange this app does not run —
 *    the redirect flows here use implicit, Supabase's default for apps
 *    without a PKCE verifier cookie)
 *
 * Parsing is pure and total: a malformed link yields null, never a crash,
 * because the URL is attacker-controllable by construction (any app can
 * fire this intent at us).
 */
object DeepLinkSessions {

    data class Session(val accessToken: String, val refreshToken: String?, val type: String?)

    fun parse(rawUrl: String?): Session? {
        if (rawUrl.isNullOrBlank()) return null
        val fragment = rawUrl.substringAfter('#', "")
        val query = rawUrl.substringAfter('?', "").substringBefore('#')
        val params = parsePairs(fragment).ifEmpty { parsePairs(query) }
        val access = params["access_token"]?.takeIf { it.isNotBlank() } ?: return null
        return Session(
            accessToken = access,
            refreshToken = params["refresh_token"]?.takeIf { it.isNotBlank() },
            type = params["type"],
        )
    }

    /** Parses [url] and returns the session, or null when it carries none. */
    fun consume(rawUrl: String?, adopt: (String, String?, String?) -> Unit): Boolean {
        val session = parse(rawUrl) ?: return false
        adopt(session.accessToken, session.refreshToken, session.type)
        return true
    }

    private fun parsePairs(source: String): Map<String, String> {
        if (source.isBlank()) return emptyMap()
        return source.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }
                .getOrNull() ?: return@mapNotNull null
            val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }
                .getOrNull() ?: return@mapNotNull null
            key to value
        }.toMap()
    }
}
