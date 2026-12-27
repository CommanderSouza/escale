// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.settings.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import local.escale.network.Network
import local.escale.network.NetworkConfig
import local.escale.network.NetworkState
import local.escale.network.Summary
import org.koin.android.ext.android.inject

/** Network protection among Android's quick settings: the tunnel in use, and under it the DNS server. */
class NetworkTile : TileService() {
    private val network: Network by inject()
    private val scope: CoroutineScope = MainScope()
    private var showing: Job? = null

    override fun onStartListening() {
        network.look()
        showing?.cancel()
        showing = scope.launch {
            combine(network.enabled, network.config, network.state) { on, config, state -> networkTile(this@NetworkTile, on, config, state) }
                .distinctUntilChanged().flowOn(Dispatchers.Default).collect(::show)
        }
    }

    override fun onStopListening() {
        showing?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(text: TileText) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.security_24px)
        tile.state = if (text.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.label = text.title
            tile.subtitle = text.detail
        } else tile.label = listOf(text.title, text.detail).joinToString("\n")
        tile.updateTile()
    }

    /** Whoever finds the phone locked should not turn it off. */
    override fun onClick() = unlockAndRun {
        val on = !network.enabled.value
        if (on && network.permission() != null) open() else network.setEnabled(on)
    }

    /** Android's question for a VPN needs a screen. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        val intent = networkIntent(this)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0x4e10, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
    }
}

internal data class TileText(val on: Boolean, val title: String, val detail: String)

internal fun networkTile(context: Context, on: Boolean, config: NetworkConfig, state: NetworkState): TileText {
    if (!on) return TileText(false, context.getString(R.string.network_tile), context.getString(R.string.network_tunnel_off))
    val now = Summary(config, state)
    val dns = if (state.dnsWorks == false) context.getString(R.string.network_dns_no_answer) else now.dns ?: context.getString(R.string.network_dns_automatic)
    return TileText(true, now.tunnels.joinToString(", ") { it.name }.ifEmpty { context.getString(R.string.network_tile) }, context.getString(R.string.network_dns_short, dns))
}

/** Escale's page for network protection. */
internal fun networkIntent(context: Context): Intent = Intent(context, SettingsActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(SettingsActivity.EXTRA_ROUTE, Network.ROUTE)
