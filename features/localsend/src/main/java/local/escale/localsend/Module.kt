package local.escale.localsend

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val localSendModule = module {
    single { LocalSend(androidContext(), get(), get()) }
}
