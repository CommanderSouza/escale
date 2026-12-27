// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import de.mm20.launcher2.backup.Backupable
import de.mm20.launcher2.notifications.NotificationRepository
import local.escale.ntfy.Ntfy
import local.escale.theme.ThemePublisher
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

val automationsModule = module {
    single { Needs(androidContext(), get()) }
    single { Notices(androidContext()) { get<ThemePublisher>().accent } }
    single { Phone(androidContext(), get<Needs>()::has) }
    single { Actions(androidContext(), get(), get(), get(), get(), get(), get(), get()) }
    // At start, so that automations work whenever Escale does.
    single(createdAtStart = true) { Automations(androidContext(), get(), get<Actions>(), get<NotificationRepository>().posted, get<Ntfy>().arrived) }
    factory<Backupable>(named<Automations>()) { get<Automations>() }
}
