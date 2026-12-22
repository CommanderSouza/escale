package local.escale.integrations

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val integrationsModule = module {
    single { Companions(androidContext()) }
    single { Integrations(get()) }
}
