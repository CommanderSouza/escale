// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.UpdatesTile
import local.escale.integrations.AppUpdate
import local.escale.integrations.AppUpdates
import org.junit.Test

class UpdatesWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    @Test
    fun some() = shoot("widget_updates") {
        Column(Modifier.padding(8.dp)) {
            UpdatesTile(AppUpdates(listOf(AppUpdate("a", "Atlas Maps", "4.3.1"), AppUpdate("b", "Carnet", "v1.9.1-with-a-very-long-name"), AppUpdate("c", "An app whose name is longer than its row", "2")), 9), {}, {})
        }
    }

    @Test
    fun none() = shoot("widget_updates_none") { Column(Modifier.padding(8.dp)) { UpdatesTile(AppUpdates(emptyList(), 0), {}, {}) } }
}
