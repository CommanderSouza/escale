// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.search.data.Calculator
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.search.calculator.CalculationItem
import de.mm20.launcher2.ui.launcher.search.calculator.CalculatorItem
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import local.escale.integrations.Calculation
import local.escale.integrations.Companions
import local.escale.integrations.Integrations
import org.junit.Test
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Calculator's answers, with Escale's own last. */
class CalculationScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    override val modules = listOf(module { single { Integrations(Companions(androidContext())) } })

    @Test
    fun answers() = shoot("calculation") {
        LazyColumn(contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (it in listOf(
                Calculation("1234.5*2", "1,234.5×2", "2,469", "2469", null),
                Calculation("sin(30)/3", "sin(30)÷3", "0.166666666666666666…", "0.16666666666666666666", true),
                Calculation("1+2", List(30) { "12,345" }.joinToString("+"), "370,350", "370350", false),
            )) item { ListItemSurface(isFirst = true, isLast = true) { CalculationItem(it) } }
            item { ListItemSurface(isFirst = true, isLast = true) { CalculatorItem(Calculator("255", 255.0)) } }
        }
    }
}
