package de.mm20.launcher2.ui.component

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A dialog whose OK takes a while and may fail: [work] answers with the problem, or null when it went well.
 * With an [address] in the local network it asks first for access to that, which Android 17 guards.
 */
@Composable
internal fun WorkDialog(title: String, ready: Boolean, address: String? = null, onDismiss: () -> Unit, work: suspend () -> String?, fields: @Composable (enabled: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun start() {
        working = true
        problem = null
        scope.launch {
            try {
                problem = work()
            } finally {
                working = false
            }
        }
    }
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields(!working)
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = ready && !working, onClick = {
                if (Build.VERSION.SDK_INT >= 37 && address != null && isLocal(address) && context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED)
                    ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                else start()
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
internal fun WorkField(value: String, onChange: (String) -> Unit, label: Int, enabled: Boolean, type: KeyboardType, placeholder: Int? = null, hint: Int? = null) =
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(stringResource(label)) }, enabled = enabled, singleLine = true,
        placeholder = placeholder?.let { { Text(stringResource(it)) } },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = type, imeAction = ImeAction.Next, autoCorrectEnabled = type == KeyboardType.Text,
            capitalization = if (type == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
        ),
    )

/** Whether an address is an IP address or a name that only a home network knows. */
internal fun isLocal(address: String): Boolean {
    val host = address.replace('\\', '/').substringAfter("://").trimStart('/').substringBefore('/').substringAfterLast('@').lowercase()
    val name = host.substringBefore(':')
    return host.startsWith('[') || '.' !in name || name.all { it.isDigit() || it == '.' } || listOf(".local", ".lan", ".home", ".internal", ".home.arpa").any { name.endsWith(it) }
}
