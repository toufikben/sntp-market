package dz.sntp.market.data.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM encryption at rest for session tokens, keyed in the Android
 * Keystore. Tokens in DataStore were plaintext until now: anyone with the
 * app's private files (backup extraction, rooted device) owned the identity.
 *
 * Encrypted values carry an `enc:v1:` prefix; anything else is legacy
 * plaintext and reads back as-is (migrated on next save). Failures fail
 * CLOSED: an undecryptable value reads as "no token" and an encryption
 * failure stores nothing, so the auth layer refreshes or re-signs instead of
 * ever sending ciphertext (or silently downgraded plaintext) as a bearer.
 * The old fallbacks returned the ciphertext / plaintext itself: a corrupt
 * stored value has no JWT dots, so expiry checks passed it forever and every
 * write 401'd with a token that could never refresh.
 */
object TokenCipher {

    private const val ALIAS = "sntp_session_tokens_v1"
    private const val PREFIX = "enc:v1:"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        PREFIX +
            Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(data, Base64.NO_WRAP)
    }.getOrNull()

    fun decrypt(stored: String): String? {
        if (!stored.startsWith(PREFIX)) {
            // Legacy plaintext migration path — but ONLY for values that are
            // actually JWTs. Anything else (prefix-stripped ciphertext,
            // truncated writes, garbage) used to pass through as-is, and
            // being unparseable it read as "unexpired" forever: a permanent
            // 401 wedge. Shape-invalid legacy values read as no token.
            return stored.takeIf { looksLikeJwt(it) }
        }
        return runCatching {
            val parts = stored.removePrefix(PREFIX).split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val data = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
    }

    /** Three base64url segments whose payload decodes to a JSON object. */
    private fun looksLikeJwt(value: String): Boolean {
        val parts = value.split(".")
        if (parts.size != 3 || parts.any { it.isBlank() }) return false
        return runCatching {
            val payload = java.util.Base64.getUrlDecoder().decode(parts[1])
            val text = String(payload, Charsets.UTF_8).trim()
            text.startsWith("{") && text.endsWith("}")
        }.getOrDefault(false)
    }

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }
}
