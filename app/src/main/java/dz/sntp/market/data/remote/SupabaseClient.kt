package dz.sntp.market.data.remote

import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Thin PostgREST client. No SDK: one small surface we fully control, which keeps
 * the release APK tiny and the failure modes obvious.
 *
 * All calls return [Result]; nothing throws into the UI.
 */
class SupabaseClient(
    private val baseUrl: String,
    private val anonKey: String,
) {
    private val json = "application/json".toMediaType()

    private val http: OkHttpClient = OkHttpClient.Builder()
        // Market 4G at opening time is the worst network this app serves:
        // the ads embed (join + window filter) plus five parallel reads all
        // queue behind one radio. 18s call timeouts turned that into a
        // permanently unreachable Ads tab while single-table reads squeaked
        // through. 30s lets a slow-but-working network answer; the UI keeps
        // its previous state meanwhile, and failures still surface honestly.
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val isConfigured: Boolean get() = baseUrl.isNotBlank() && anonKey.isNotBlank()

    private fun restUrl(path: String) = "${baseUrl.trimEnd('/')}/rest/v1/$path"

    fun get(path: String, bearer: String? = null): Result<String> = runCatching {
        val req = Request.Builder()
            .url(restUrl(path))
            .get()
            .header("apikey", anonKey)
            .header("Authorization", "Bearer ${bearer ?: anonKey}")
            .header("Accept", "application/json")
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body)
            body
        }
    }

    fun post(
        path: String,
        bodyJson: String,
        bearer: String? = null,
        /**
         * `return=representation` asks Postgres for the inserted row back, which
         * under RLS means the row must also pass the table's SELECT policy.
         * `reports` deliberately has no SELECT policy — an insert-only table is
         * what stops anyone listing other traders' votes with the anon key — so
         * asking for the representation requests something the caller is not
         * allowed to read. `return=minimal` is what an insert-only table wants.
         */
        prefer: String = "return=representation",
    ): Result<String> = runCatching {
        val req = Request.Builder()
            .url(restUrl(path))
            .post(bodyJson.toRequestBody(json))
            .header("apikey", anonKey)
            .header("Authorization", "Bearer ${bearer ?: anonKey}")
            .header("Content-Type", "application/json")
            .header("Prefer", prefer)
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body)
            body
        }
    }

    /** Exchanges the anon key for a short-lived anonymous JWT so RLS can see auth.uid(). */
    fun signInAnonymously(): Result<String> = authPost(
        url = "${baseUrl.trimEnd('/')}/auth/v1/signup",
        body = """{"data":{},"gotrue_meta_security":{}}""",
    )

    /**
     * Trades a refresh token for a fresh access token. Without this the stored
     * session dies after an hour and the next launch creates a new anonymous
     * user, which is the same data loss as not storing it at all.
     */
    fun refreshToken(refreshToken: String): Result<String> = authPost(
        url = "${baseUrl.trimEnd('/')}/auth/v1/token?grant_type=refresh_token",
        body = """{"refresh_token":${jsonString(refreshToken)}}""",
    )

    /**
     * Sign-up; the body carries a session only when confirmation is disabled.
     *
     * The confirmation link needs the same deep-link redirect the recovery mail
     * uses. GoTrue takes it as the `redirect_to` QUERY parameter on /signup (a
     * `redirect_to` body field is ignored), and the target must be on the
     * project's redirect allowlist. Without it Supabase sends the trader to the
     * project's Site URL (a dead dashboard page) while the manifest declares
     * `sntp://confirm-email` — so a new trader could register but never
     * confirm, and every trader write stayed refused for an unconfirmed address.
     */
    fun signUpEmail(email: String, password: String): Result<String> = authPost(
        url = signUpUrl(),
        body = """{"email":${jsonString(email)},"password":${jsonString(password)},"data":{}}""",
    )

    /** The signup URL, exposed so a unit test can hold the redirect in place. */
    fun signUpUrl(): String =
        "${baseUrl.trimEnd('/')}/auth/v1/signup?redirect_to=" + enc(CONFIRM_REDIRECT)

    fun signInEmail(email: String, password: String): Result<String> = authPost(
        url = "${baseUrl.trimEnd('/')}/auth/v1/token?grant_type=password",
        body = """{"email":${jsonString(email)},"password":${jsonString(password)}}""",
    )

    /**
     * Resend for a signup confirmation. GoTrue's /resend takes no redirect
     * parameter at all, so the confirmation URL is built from the project Site
     * URL (or the redirect stored at signup time) — the reason the dashboard
     * must list `sntp://confirm-email` as the Site URL / allowed redirect.
     */
    fun resendConfirmation(email: String): Result<Unit> = authPost(
        url = "${baseUrl.trimEnd('/')}/auth/v1/resend",
        body = """{"email":${jsonString(email)},"type":"signup"}""",
    ).map { }

    /**
     * Recovery request WITH a deep-link redirect: without redirect_to the
     * emailed link lands on the project's Site URL (a dead dashboard page),
     * so the reset flow could never be completed in-app. The redirect must
     * match the app's intent filter (see AndroidManifest).
     */
    fun recoverPassword(email: String): Result<Unit> = authPost(
        url = "${baseUrl.trimEnd('/')}/auth/v1/recover",
        body = """{"email":${jsonString(email)},"redirect_to":"sntp://reset-password"}""",
    ).map { }

    /** GET /auth/v1/user with [bearer]: the server's own word that this token is a live session. */
    fun verifyUser(bearer: String): Result<String> {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/auth/v1/user")
            .get()
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $bearer")
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, body)
                body
            }
        }
    }

    /** Completes a recovery: sets a new password for the recovery session. */
    fun updatePassword(bearer: String, newPassword: String): Result<Unit> {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/auth/v1/user")
            .put("""{"password":${jsonString(newPassword)}}""".toRequestBody(json))
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $bearer")
            .header("Content-Type", "application/json")
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, body)
            }
        }
    }

    fun becomeTrader(bearer: String): Result<Unit> =
        post(
            path = "rpc/become_trader",
            bodyJson = "{}",
            bearer = bearer,
            prefer = "return=minimal",
        ).map { }

    fun mergeEmail(anonToken: String, bearer: String): Result<String> =
        postFunction(
            "link-email",
            """{"anon_token":${jsonString(anonToken)}}""",
            bearer,
        )

    /** Posts to an Edge function. Functions live outside /rest/v1. */
    fun postFunction(name: String, bodyJson: String, bearer: String? = null): Result<String> =
        runCatching {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/functions/v1/$name")
                .post(bodyJson.toRequestBody(json))
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${bearer ?: anonKey}")
                .header("Content-Type", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, text)
                text
            }
        }

    /** Calls the `link_device` RPC so the anonymous user owns this device label. */
    fun linkDevice(deviceId: String, bearer: String): Result<Unit> =
        post(
            path = "rpc/link_device",
            bodyJson = """{"p_device":${jsonString(deviceId)}}""",
            bearer = bearer,
            prefer = "return=minimal",
        ).map { }

    private fun authPost(url: String, body: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url(url)
            .post(body.toRequestBody(json))
            .header("apikey", anonKey)
            .header("Content-Type", "application/json")
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            // The body is the only place GoTrue says WHY: `email_provider_disabled`,
            // `email_address_not_authorized`, `over_email_send_rate_limit`. The
            // caller turned every one of them into «تعذّرت العملية. تحقق من
            // الاتصال» because this line replaced the body with a fixed string.
            if (!resp.isSuccessful) throw ApiException(resp.code, text)
            text
        }
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    /** Percent-encodes a query value; `sntp://x` must not arrive with a raw colon. */
    private fun enc(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        /** Must match the `confirm-email` host in AndroidManifest and the auth allowlist. */
        const val CONFIRM_REDIRECT = "sntp://confirm-email"
    }
}
