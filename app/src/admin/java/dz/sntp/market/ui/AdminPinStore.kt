package dz.sntp.market.ui

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The admin flavor's local PIN lock. Storage is a salted SHA-256 hash in a
 * private preferences file - enough for a possession lock on the owner's own
 * phone. It is NOT the security boundary: the server re-checks the admin role
 * on every call, so a forged client still cannot activate anything.
 */
object AdminPinStore {

    private const val FILE = "admin_gate"
    private const val KEY_SALT = "salt"
    private const val KEY_HASH = "hash"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun hasPin(context: Context): Boolean =
        prefs(context).getString(KEY_HASH, null) != null

    fun setPin(context: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = digest(salt, pin)
        prefs(context).edit()
            .putString(KEY_SALT, Base64.getEncoder().encodeToString(salt))
            .putString(KEY_HASH, Base64.getEncoder().encodeToString(hash))
            .apply()
    }

    fun verify(context: Context, pin: String): Boolean {
        val p = prefs(context)
        val saltB64 = p.getString(KEY_SALT, null) ?: return false
        val expected = p.getString(KEY_HASH, null) ?: return false
        val salt = runCatching { Base64.getDecoder().decode(saltB64) }.getOrNull() ?: return false
        val actual = Base64.getEncoder().encodeToString(digest(salt, pin))
        // Constant-time compare: the stored hash is not secret, but there is no
        // reason to hand a guessing oracle a timing signal either.
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8),
        )
    }

    private fun digest(salt: ByteArray, pin: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        md.update(pin.toByteArray(Charsets.UTF_8))
        return md.digest()
    }
}
