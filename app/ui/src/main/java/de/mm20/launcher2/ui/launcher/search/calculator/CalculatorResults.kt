package de.mm20.launcher2.ui.launcher.search.calculator

import androidx.compose.foundation.lazy.LazyListScope
import de.mm20.launcher2.search.data.Calculator
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import local.escale.integrations.Calculation

/** Escale's own answer, or that of the app Calculator where it has one. */
fun LazyListScope.CalculatorResults(
    calculator: List<Calculator>,
    calculation: Calculation?,
    reverse: Boolean,
) {
    if (calculation != null || calculator.isNotEmpty()) {
        item(key = "calculator") {
            ListItemSurface(
                isFirst = true,
                isLast = true,
                reverse = reverse,
            ) {
                if (calculation != null) CalculationItem(calculation)
                else CalculatorItem(calculator = calculator.first())
            }
        }
    }
}
