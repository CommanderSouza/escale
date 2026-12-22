package de.mm20.launcher2.ui.settings.feed

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.preferences.feed.FeedCard
import de.mm20.launcher2.preferences.feed.FeedOptions
import de.mm20.launcher2.preferences.feed.FeedSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import kotlinx.serialization.Serializable
import local.escale.feed.FeedRepository
import local.escale.feed.core.Learning
import org.koin.compose.koinInject

@Serializable
data object FeedSettingsRoute : NavKey

@Composable
fun FeedSettingsScreen() {
    val backStack = LocalBackStack.current
    val settings: FeedSettings = koinInject()
    val feeds: FeedRepository = koinInject()
    val enabled by settings.enabled.collectAsStateWithLifecycle(true)
    val options by settings.options.collectAsStateWithLifecycle(FeedOptions())
    val library by feeds.library.collectAsStateWithLifecycle()

    PreferenceScreen(
        title = stringResource(R.string.preference_feed_integration),
        helpUrl = "https://git.disroot.org/souzaricardo/escale/src/branch/main/docs/user-guide/integrations/feed.md",
    ) {
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.preference_feed_integration),
                    summary = stringResource(R.string.preference_feed_enable_summary),
                    icon = R.drawable.news_24px,
                    value = enabled,
                    onValueChanged = settings::setEnabled,
                )
                val count = library?.feeds?.size ?: 0
                Preference(
                    title = stringResource(R.string.preference_feeds),
                    summary = pluralStringResource(R.plurals.preference_feeds_summary, count, count),
                    icon = R.drawable.newspaper_24px,
                    onClick = { backStack.add(SubscriptionsRoute) },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.preference_feed_category_reading)) {
                Option(R.string.preference_feed_taste, R.string.preference_feed_taste_summary, options.byTaste) { on -> settings.update { it.copy(byTaste = on) } }
                Option(R.string.preference_feed_group, R.string.preference_feed_group_summary, options.group) { on -> settings.update { it.copy(group = on) } }
                Option(R.string.preference_feed_reader, R.string.preference_feed_reader_summary, options.reader) { on -> settings.update { it.copy(reader = on) } }
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.preference_feed_category_updates)) {
                Option(R.string.preference_feed_background, R.string.preference_feed_background_summary, options.background) { on -> settings.update { it.copy(background = on) } }
                Option(R.string.preference_feed_unmetered, R.string.preference_feed_unmetered_summary, options.unmeteredOnly) { on -> settings.update { it.copy(unmeteredOnly = on) } }
                Option(R.string.preference_feed_offline, R.string.preference_feed_offline_summary, options.offline) { on -> settings.update { it.copy(offline = on) } }
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.preference_feed_category_cards)) {
                for (card in FeedCard.entries) Option(
                    when (card) {
                        FeedCard.Calendar -> R.string.widget_name_calendar
                        FeedCard.Month -> R.string.widget_name_month
                        FeedCard.Sync -> R.string.widget_name_sync
                    }, null, card in options.cards,
                ) { on -> settings.update { it.copy(cards = if (on) it.cards + card else it.cards - card) } }
            }
        }
        item {
            var asking by remember { mutableStateOf(false) }
            val taste = (library?.learning ?: Learning())
            PreferenceCategory(stringResource(R.string.preference_feed_learning)) {
                Preference(
                    title = stringResource(R.string.preference_feed_forget),
                    summary = if (taste.ready) stringResource(R.string.preference_feed_learning_ready, taste.current.likes, taste.current.dislikes)
                    else stringResource(R.string.preference_feed_learning_progress, taste.current.likes + taste.current.dislikes, Learning.ENOUGH),
                    onClick = { asking = true },
                )
            }
            if (asking) Confirm(stringResource(R.string.preference_feed_forget), stringResource(R.string.preference_feed_forget_confirm), onDismiss = { asking = false }) {
                feeds.forgetLearning()
            }
        }
    }
}

@Composable
private fun Option(title: Int, summary: Int?, value: Boolean, onChange: (Boolean) -> Unit) =
    SwitchPreference(title = stringResource(title), summary = summary?.let { stringResource(it) }, value = value, onValueChanged = onChange)

@Composable
internal fun Confirm(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton(onClick = {
            onDismiss()
            onConfirm()
        }) { Text(stringResource(android.R.string.ok)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
)
