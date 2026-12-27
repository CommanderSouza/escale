// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.syncthing.Sym
import kotlinx.serialization.Serializable
import local.escale.network.Domains
import local.escale.network.Network
import org.koin.compose.koinInject

@Serializable
data object NetworkDomainsRoute : NavKey

@Composable
fun NetworkDomainsScreen() {
    val network: Network = koinInject()
    val config by network.config.collectAsStateWithLifecycle()
    DomainRules(config.domains) { edit -> network.change { it.copy(domains = edit(it.domains)) } }
}

@Composable
internal fun DomainRules(rules: Map<String, Boolean>, onChange: ((Map<String, Boolean>) -> Map<String, Boolean>) -> Unit) {
    // An empty name is a new rule.
    var editing by remember { mutableStateOf<String?>(null) }
    PreferenceScreen(title = stringResource(R.string.network_domains)) {
        if (rules.isNotEmpty()) item {
            PreferenceCategory {
                for ((name, through) in rules.toSortedMap()) Preference(
                    title = { Text(name) }, summary = { Text(stringResource(if (through) R.string.network_domain_allowed else R.string.network_domain_blocked)) },
                    icon = {
                        if (through) Sym(R.drawable.check_circle_24px, tint = MaterialTheme.colorScheme.primary)
                        else Sym(R.drawable.do_not_disturb_on_24px, tint = MaterialTheme.colorScheme.error)
                    },
                    onClick = { editing = name },
                )
            }
        }
        item {
            PreferenceCategory {
                Preference(title = stringResource(R.string.network_domain_add), icon = R.drawable.add_24px, onClick = { editing = "" })
            }
        }
    }
    editing?.let { old ->
        DomainDialog(old, rules[old], { editing = null }) { name, through -> onChange { all -> (all - old).let { if (through == null) it else it + (name to through) } } }
    }
}

/** A domain's rule. [onRule] gets null for the rule when it is to go. */
@Composable
internal fun DomainDialog(name: String, now: Boolean?, onDismiss: () -> Unit, onRule: (String, Boolean?) -> Unit) {
    var text by remember { mutableStateOf(name) }
    var wrong by remember { mutableStateOf(false) }
    val set = { through: Boolean ->
        val clean = Domains.clean(text)
        wrong = clean == null
        if (clean != null) {
            onRule(clean, through)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (now == null && name.isEmpty()) R.string.network_domain_add else R.string.network_domain_rule)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it; wrong = false }, Modifier.fillMaxWidth(), singleLine = true, isError = wrong, placeholder = { Text("example.com") },
                    supportingText = { Text(stringResource(if (wrong) R.string.network_domain_invalid else R.string.network_domain_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { set(true) }) { Text(stringResource(R.string.network_domain_allow)) }
            TextButton(enabled = text.isNotBlank(), onClick = { set(false) }) { Text(stringResource(R.string.network_domain_block)) }
        },
        dismissButton = {
            if (now != null) TextButton(onClick = {
                onRule(name, null)
                onDismiss()
            }) { Text(stringResource(R.string.network_domain_remove)) }
        },
    )
}
