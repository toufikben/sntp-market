package dz.sntp.market

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import dz.sntp.market.data.auth.DeepLinkSessions
import dz.sntp.market.ui.AdminPinGate
import dz.sntp.market.ui.MainScreen
import dz.sntp.market.ui.rememberMainViewModel
import java.util.Locale

/**
 * The notification permission is requested by [MainScreen], not here. Asking from
 * the activity on every onCreate bypassed the persisted "already asked" flag,
 * repeated a request Android answers silently, and discarded the answer so the
 * settings switch never learned that the user had refused.
 */
class MainActivity : ComponentActivity() {

    /**
     * The deep link waiting to be handed to the ViewModel.
     *
     * A recovery email is very often opened while this app is already running
     * (the trader asked for the link from inside it), and a `singleTop` activity
     * receives that in [onNewIntent] — not in `onCreate`. Reading only
     * `intent` at first composition meant the reset dialog never opened for
     * exactly the users who were already in the app, and there is no second
     * chance: the token is single-use.
     */
    private val pendingLink = mutableStateOf<String?>(null)

    /**
     * Pins the app to the language its strings actually resolve to.
     *
     * The app ships two sets: `values/` (Arabic, the default) and `values-fr/`.
     * On a phone set to English — which is what most of the test devices run —
     * Android picked the Arabic strings but kept the layout left-to-right, so
     * every screen was Arabic text inside an LTR frame: the back arrow pointed
     * into the title, icons sat on the wrong edge, and a right-to-left sentence
     * was laid out as if it were Latin. Resource resolution and text direction
     * have to agree, and only the locale can make them.
     *
     * French stays French and LTR; everything else gets Arabic and RTL, which
     * is exactly the pair of languages the app can display.
     */
    override fun attachBaseContext(newBase: Context) {
        // `locales` can be empty when a configuration was built without one;
        // indexing it unchecked would crash the app on launch, which is the one
        // failure nobody could work around.
        val locales = newBase.resources.configuration.locales
        val device = if (locales.isEmpty) null else locales[0]
        val locale = if (device?.language == "fr") {
            Locale.FRENCH
        } else {
            Locale.forLanguageTag("ar-DZ")
        }
        // Date and number formatting read the process default, not the activity
        // configuration; leaving it at "en" printed Latin digits in Arabic dates.
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        pendingLink.value = intent?.dataString
        // Consume-once: drop it from the activity intent immediately, so a
        // process-death recreation from Recents cannot replay the same (now
        // stale/rotated) session pair over whatever signed in since.
        intent = intent?.apply { data = null }

        setContent {
            // Flavor seam: passthrough in the public build, the owner's PIN
            // lock in the admin build. See src/admin/AdminPinGate.kt.
            AdminPinGate {
                val vm = rememberMainViewModel()
                // Recovery/confirmation deep links (sntp://reset-password,
                // sntp://confirm-email): adopt the emailed session, then let
                // the ViewModel drive the reset dialog or the trader block.
                LaunchedEffect(pendingLink.value) {
                    val link = pendingLink.value ?: return@LaunchedEffect
                    pendingLink.value = null
                    DeepLinkSessions.consume(link) { t, r, type ->
                        vm.onAdoptedEmailSession(t, r, type)
                    }
                }
                MainScreen(vm)
            }
        }
    }

    /**
     * A link delivered to the already-running instance (`singleTop`).
     *
     * Without this override the new intent was simply dropped: the reset dialog
     * never opened, and Supabase had already invalidated the token for the next
     * attempt, so the user was told to request a fresh email with nothing
     * explaining why.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingLink.value = intent.dataString
        intent.data = null
    }
}
