package de.mm20.launcher2.ui.settings.feed

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.feed.FeedRepository
import local.escale.feed.HttpError
import org.koin.compose.koinInject
import java.io.IOException

@Serializable
data object SubscriptionsRoute : NavKey

@Serializable
data class SubscriptionRoute(val url: String) : NavKey

@Composable
fun SubscriptionsScreen() {
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feeds: FeedRepository = koinInject()
    val library by feeds.library.collectAsStateWithLifecycle()
    val articles by feeds.articles.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }

    // Any type: few file managers know what an OPML file is.
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { importFrom(context, uri, feeds) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(feeds.export().toByteArray()) }
        }
    }

    PreferenceScreen(title = stringResource(R.string.preference_feeds)) {
        item {
            PreferenceCategory {
                Preference(title = stringResource(R.string.feeds_add), icon = R.drawable.add_24px, onClick = { adding = true })
                Preference(
                    title = stringResource(R.string.feeds_import), summary = stringResource(R.string.feeds_import_summary),
                    icon = R.drawable.file_open_24px, onClick = { import.launch(arrayOf("*/*")) },
                )
                if (!library?.feeds.isNullOrEmpty()) Preference(
                    title = stringResource(R.string.feeds_export), icon = R.drawable.file_save_24px, onClick = { export.launch("feeds.opml") },
                )
            }
        }
        val list = library?.feeds.orEmpty()
        if (list.isNotEmpty()) item {
            PreferenceCategory {
                for (feed in list) {
                    val error = articles?.fetches?.get(feed.url)?.error
                    Preference(
                        title = feed.name,
                        summary = error?.let { stringResource(R.string.feeds_error, it) } ?: feed.tags.joinToString(", ").ifEmpty { null },
                        icon = when {
                            error != null -> R.drawable.error_24px
                            !feed.enabled -> R.drawable.visibility_off_24px
                            else -> R.drawable.newspaper_24px
                        },
                        onClick = { backStack.add(SubscriptionRoute(feed.url)) },
                    )
                }
            }
        }
    }
    if (adding) AddDialog(feeds) { adding = false }
}

private suspend fun importFrom(context: Context, uri: Uri, feeds: FeedRepository) {
    val text = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
        } catch (e: IOException) {
            null
        }
    }
    val count = text?.let { feeds.import(it) }
    val message = if (count == null) context.getString(R.string.feeds_import_failed) else context.resources.getQuantityString(R.plurals.feeds_imported, count, count)
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

@Composable
private fun AddDialog(feeds: FeedRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feeds_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it; error = null },
                    label = { Text(stringResource(R.string.feeds_add_hint)) },
                    singleLine = true,
                    enabled = !searching,
                    isError = error != null,
                    supportingText = error?.let { { Text(stringResource(it)) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = address.isNotBlank() && !searching, onClick = {
                searching = true
                scope.launch {
                    try {
                        val feed = feeds.discover(address)
                        if (feed == null) error = R.string.feeds_not_found
                        else {
                            feeds.add(listOf(feed))
                            onDismiss()
                        }
                    } catch (e: HttpError) {
                        error = R.string.feeds_not_found
                    } catch (e: IOException) {
                        error = R.string.feed_offline
                    } catch (e: IllegalArgumentException) {
                        error = R.string.feeds_not_found // not an address
                    } finally {
                        searching = false
                    }
                }
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
fun SubscriptionScreen(url: String) {
    val backStack = LocalBackStack.current
    val feeds: FeedRepository = koinInject()
    val library by feeds.library.collectAsStateWithLifecycle()
    val feed = library?.feeds?.firstOrNull { it.url == url } ?: return
    var asking by remember { mutableStateOf(false) }

    PreferenceScreen(title = feed.name) {
        item {
            PreferenceCategory {
                TextPreference(title = stringResource(R.string.feed_name), value = feed.name, onValueChanged = { if (it.isNotBlank()) feeds.update(feed.copy(name = it.trim())) })
                Preference(title = stringResource(R.string.feed_address), summary = feed.url)
                TextPreference(
                    title = stringResource(R.string.feed_tags), value = feed.tags.joinToString(", "),
                    summary = feed.tags.joinToString(", ").ifEmpty { stringResource(R.string.feed_tags_summary) },
                    onValueChanged = { feeds.update(feed.copy(tags = words(it))) },
                )
                TextPreference(
                    title = stringResource(R.string.feed_hide), value = feed.hide.joinToString(", "),
                    summary = feed.hide.joinToString(", ").ifEmpty { stringResource(R.string.feed_hide_summary) },
                    onValueChanged = { feeds.update(feed.copy(hide = words(it))) },
                )
            }
        }
        item {
            PreferenceCategory {
                SwitchPreference(title = stringResource(R.string.feed_enabled), value = feed.enabled, onValueChanged = { feeds.update(feed.copy(enabled = it)) })
                SwitchPreference(title = stringResource(R.string.feed_images), value = feed.images, onValueChanged = { feeds.update(feed.copy(images = it)) })
                Preference(title = stringResource(R.string.menu_remove), icon = R.drawable.delete_24px, onClick = { asking = true })
            }
        }
    }
    if (asking) Confirm(stringResource(R.string.menu_remove), feed.name, onDismiss = { asking = false }) {
        backStack.removeLastOrNull()
        feeds.remove(feed)
    }
}

private fun words(text: String) = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
