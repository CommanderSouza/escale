package local.escale.dav

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.koin.androidContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.core.qualifier.named
import org.koin.dsl.module

val davModule = module {
    single { DavRepository(androidContext(), get()) }
    factory<de.mm20.launcher2.backup.Backupable>(named<DavRepository>()) { get<DavRepository>() }
}

/** The regular sync. */
internal class DavWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters), KoinComponent {
    private val dav: DavRepository by inject()

    override suspend fun doWork(): Result = when {
        dav.syncAll() -> Result.success()
        runAttemptCount < 5 -> Result.retry()
        else -> Result.failure()
    }
}

/** Android calls this when a calendar or contact of ours was edited, so the change goes up soon. */
abstract class DavSyncAdapterService : Service(), KoinComponent {
    private val dav: DavRepository by inject()

    private val adapter by lazy {
        object : AbstractThreadedSyncAdapter(applicationContext, true, true) {
            override fun onPerformSync(account: Account, extras: Bundle, authority: String, provider: ContentProviderClient, result: SyncResult) {
                try {
                    // Stopped by Android with an interrupt, which cancels the sync.
                    runBlocking { dav.syncFor(account, authority) }
                } catch (_: InterruptedException) {
                } finally {
                    // From Android 14 on a sync can stay "pending" forever otherwise (issue 320542002; found by DAVx5).
                    if (Build.VERSION.SDK_INT >= 34) ContentResolver.cancelSync(account, authority)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = adapter.syncAdapterBinder
}

class CalendarSyncAdapterService : DavSyncAdapterService()
class ContactsSyncAdapterService : DavSyncAdapterService()
class SubscriptionsSyncAdapterService : DavSyncAdapterService()

/** Accounts are added in Escale, so "Add account" in Android's settings opens it. */
abstract class DavAuthenticatorService : Service() {
    private val authenticator by lazy {
        object : AbstractAccountAuthenticator(this) {
            override fun addAccount(response: AccountAuthenticatorResponse?, type: String?, token: String?, features: Array<out String>?, options: Bundle?) =
                Bundle().apply {
                    putParcelable(AccountManager.KEY_INTENT, Intent(ACTION_SETTINGS).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }

            override fun editProperties(response: AccountAuthenticatorResponse?, type: String?) = null
            override fun getAuthTokenLabel(token: String?) = null
            override fun confirmCredentials(response: AccountAuthenticatorResponse?, account: Account?, options: Bundle?) = null
            override fun updateCredentials(response: AccountAuthenticatorResponse?, account: Account?, token: String?, options: Bundle?) = null
            override fun getAuthToken(response: AccountAuthenticatorResponse?, account: Account?, token: String?, options: Bundle?) = null
            override fun hasFeatures(response: AccountAuthenticatorResponse?, account: Account?, features: Array<out String>?) =
                Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = authenticator.iBinder

    companion object {
        /** Opens the accounts in Escale's settings. */
        const val ACTION_SETTINGS = "local.escale.action.DAV_SETTINGS"
    }
}

class DavAccountService : DavAuthenticatorService()
class AddressBookAccountService : DavAuthenticatorService()
class SubscriptionsAccountService : DavAuthenticatorService()
