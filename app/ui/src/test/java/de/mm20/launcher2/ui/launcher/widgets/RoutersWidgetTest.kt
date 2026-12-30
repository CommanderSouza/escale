// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.RoutersTile
import local.escale.integrations.RouterState
import org.junit.Test

class RoutersWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val now = System.currentTimeMillis()
    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun some() = shoot("widget_routers") {
        Column(Modifier.padding(8.dp)) {
            RoutersTile(
                listOf(
                    RouterState("a", "Living room", true, true, 12, now - 4 * day - 1000, now),
                    RouterState("b", "Upstairs", true, false, 1, now - 5 * 60_000 - 1000, now),
                    RouterState("c", "A router whose name is longer than its row can show it", false, true, 3, now - 9 * day, now - 2 * 60 * 60_000 - 1000),
                    RouterState("d", "", false, null, null, null, 0),
                    RouterState("e", "Garden", true, null, null, null, now),
                ),
            ) {}
        }
    }
}
