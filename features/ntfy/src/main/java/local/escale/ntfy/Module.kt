// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import de.mm20.launcher2.backup.Backupable
import local.escale.theme.ThemePublisher
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

val ntfyModule = module {
    single { Notifications(androidContext()) { get<ThemePublisher>().accent } }
    // At start, so that the service runs whenever there are topics.
    single(createdAtStart = true) { Ntfy(androidContext(), get()) }
    factory<Backupable>(named<Ntfy>()) { get<Ntfy>() }
}
