package local.escale.scan

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val scanModule = module {
    single { CodeReader() }
    single { ScanHistory(androidContext()) }
}
