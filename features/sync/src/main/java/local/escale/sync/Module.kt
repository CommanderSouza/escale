// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val syncModule = module {
    // At start, so that the service runs whenever there is something to watch.
    single(createdAtStart = true) { FolderSync(androidContext(), get(), get()) }
    single { CloudUpload(androidContext(), get(), get()) }
}
