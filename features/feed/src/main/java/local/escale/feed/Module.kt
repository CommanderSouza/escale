package local.escale.feed

import de.mm20.launcher2.backup.Backupable
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

val feedModule = module {
    single { FeedRepository(androidContext(), get()) }
    factory<Backupable>(named<FeedRepository>()) { get<FeedRepository>() }
}
