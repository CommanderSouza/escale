// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.feed.Confirm
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.Sym
import kotlinx.serialization.Serializable
import local.escale.automations.Automations
import local.escale.automations.core.Template
import org.koin.compose.koinInject

@Serializable
data object VariablesRoute : NavKey

@Composable
fun VariablesScreen() {
    val automations: Automations = koinInject()
    val saved by automations.saved.collectAsStateWithLifecycle()
    VariablesPage(saved?.variables ?: return, automations::setVariable, automations::removeVariable)
}

@Composable
internal fun VariablesPage(variables: Map<String, String>, onSet: (String, String) -> Unit, onRemove: (String) -> Unit) {
    // An empty name is a new one.
    var editing by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    PreferenceScreen(title = stringResource(R.string.auto_variables), helpUrl = HELP) {
        item {
            PreferenceCategory {
                for ((name, value) in variables.toSortedMap()) Preference(
                    title = { Text(name) }, summary = { Text(value.ifEmpty { stringResource(R.string.auto_variable_none) }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    icon = { Sym(R.drawable.data_object_24px, tint = MaterialTheme.colorScheme.primary) }, onClick = { editing = name },
                    controls = { IconButton(onClick = { removing = name }) { Sym(R.drawable.delete_24px, stringResource(R.string.auto_delete)) } },
                )
                Preference(title = stringResource(R.string.auto_variable_new), icon = R.drawable.add_24px, onClick = { editing = "" })
            }
        }
        item { Explanation(stringResource(R.string.auto_variables_empty)) }
    }
    editing?.let { old ->
        var name by remember { mutableStateOf(old) }
        var value by remember { mutableStateOf(variables[old].orEmpty()) }
        val wrong = !Template.NAME.matches(name.trim())
        AskDialog(old.ifEmpty { stringResource(R.string.auto_variable_new) }, !wrong, { editing = null }, {
            onSet(name.trim(), value)
            true
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (old.isEmpty()) OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.auto_variable_name)) }, isError = name.isNotEmpty() && wrong,
                    supportingText = { Text(stringResource(R.string.auto_variable_wrong)) },
                )
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.auto_value)) }, maxLines = 6)
            }
        }
    }
    removing?.let { name -> Confirm(stringResource(R.string.auto_delete), stringResource(R.string.auto_variable_delete, name), { removing = null }) { onRemove(name) } }
}
