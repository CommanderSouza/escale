package local.escale.openpgp

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val openPgpModule = module {
    single { OpenPgp(androidContext()) }
}
