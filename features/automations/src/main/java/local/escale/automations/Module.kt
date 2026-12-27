// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import de.mm20.launcher2.backup.Backupable
import de.mm20.launcher2.notifications.NotificationRepository
import local.escale.network.Network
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
    single { Words(androidContext(), Known(androidContext(), get(), get(), get(), get())) }
    factory<Backupable>(named<Automations>()) { get<Automations>() }
}

/** Names of what Escale and Android know by an ID. */
private class Known(private val context: Context, private val ntfy: Ntfy, private val network: Network, private val needs: Needs, private val automations: Automations) : (Field.Source, String) -> String? {
    override fun invoke(from: Field.Source, value: String): String? = when (from) {
        Field.Source.Topic -> ntfy.settings.value?.topics?.find { it.id == value }?.title ?: value.substringAfterLast('/')
        Field.Source.Tunnel -> network.config.value.tunnels.find { it.id.toString() == value }?.name
        Field.Source.Automation -> automations.saved.value?.get(value)?.let { it.name.ifBlank { context.getString(R.string.auto_unnamed) } }
        Field.Source.Bluetooth -> device(value)
        else -> null
    }

    @SuppressLint("MissingPermission")
    private fun device(address: String): String? = if (!needs.has(Need.Bluetooth)) null else try {
        context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)?.name
    } catch (_: IllegalArgumentException) { // not an address
        null
    }
}
