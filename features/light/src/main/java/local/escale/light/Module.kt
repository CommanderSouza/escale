package local.escale.light

import de.mm20.launcher2.backup.Backupable
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

val lightModule = module {
    single { LightRepository(androidContext(), get()) }
    single { LightNotifications(androidContext(), get()) }
    factory<Backupable>(named<LightRepository>()) { get<LightRepository>() }
}
