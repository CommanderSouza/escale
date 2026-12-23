package local.escale.shares

import de.mm20.launcher2.backup.Backupable
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

val sharesModule = module {
    single { SharesRepository(androidContext(), get(), get()) }
    factory<Backupable>(named<SharesRepository>()) { get<SharesRepository>() }
}
