package local.escale.shizuku

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val shizukuModule = module {
    single { ShizukuAccess(androidContext()) }
    single { PhoneApps(androidContext(), get()) }
}
