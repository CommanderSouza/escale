package local.escale.theme

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val themeContractModule = module {
    single { ThemePublisher(androidContext(), get(), get()) }
}
