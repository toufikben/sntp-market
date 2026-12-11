package dz.sntp.market

import android.app.Application
import dz.sntp.market.data.auth.AuthManager
import dz.sntp.market.data.auth.PrefsIdentityStore
import dz.sntp.market.data.auth.SupabaseAuthApi
import dz.sntp.market.data.integrity.IntegrityGateway
import dz.sntp.market.data.integrity.PlayIntegritySigner
import dz.sntp.market.data.integrity.stubSigner
import dz.sntp.market.data.local.Prefs
import dz.sntp.market.data.remote.SupabaseClient
import dz.sntp.market.data.repo.EntitlementRepository
import dz.sntp.market.data.repo.MarketRepository
import dz.sntp.market.data.repo.RepoConfig
import dz.sntp.market.data.repo.VoteRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SntpApp : Application() {

    lateinit var prefs: Prefs
        private set
    lateinit var marketRepository: MarketRepository
        private set
    lateinit var voteRepository: VoteRepository
        private set
    lateinit var entitlements: EntitlementRepository
        private set
    lateinit var auth: AuthManager
        private set
    lateinit var integrity: IntegrityGateway
        private set

    /** Outlives any screen: identity must be established even if the user never navigates. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        // Admin-flavor builds may carry the owner's already-linked device id so
        // the separate package is recognized by the same server-side admin
        // marking. Seeding must precede the first deviceId read (auth linking).
        if (BuildConfig.IS_ADMIN_APP) prefs.seedDeviceId(BuildConfig.ADMIN_DEVICE_ID)
        val client = SupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY)
        auth = AuthManager(
            api = SupabaseAuthApi(client),
            store = PrefsIdentityStore(prefs),
            anonKey = BuildConfig.SUPABASE_ANON_KEY,
        )
        val cloudProjectNumber = BuildConfig.PLAY_INTEGRITY_PROJECT_NUMBER.toLongOrNull() ?: 0L
        integrity = IntegrityGateway(
            if (BuildConfig.DEBUG || cloudProjectNumber == 0L) {
                stubSigner()
            } else {
                PlayIntegritySigner(this, cloudProjectNumber)
            },
        )
        // Fire and forget: a failure here only means the session is created on
        // first vote instead of at launch. Blocking startup on the network would
        // delay the market card, which is the one thing the app exists to show.
        appScope.launch { auth.ensureIdentity() }
        marketRepository = MarketRepository(
            context = this,
            config = RepoConfig(
                supabaseUrl = BuildConfig.SUPABASE_URL,
                anonKey = BuildConfig.SUPABASE_ANON_KEY,
                marketSlug = BuildConfig.MARKET_SLUG,
            ),
            prefs = prefs,
        )
        voteRepository = VoteRepository(this, marketRepository, prefs, auth, integrity)
        entitlements = EntitlementRepository(prefs, marketRepository, auth)
        // Votes recorded offline drain when connectivity returns, even if the
        // app is never reopened. A no-op when the queue is empty.
        dz.sntp.market.notify.PendingFlushWorker.enqueue(this)
    }

    companion object {
        lateinit var instance: SntpApp
            private set
    }
}
