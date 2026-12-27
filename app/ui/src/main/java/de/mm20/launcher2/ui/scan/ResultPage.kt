package de.mm20.launcher2.ui.scan

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import local.escale.scan.Code
import local.escale.scan.Content
import local.escale.scan.UrlWarning
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Currency
import java.util.Date
import java.util.TimeZone

/** The name and icon of what a code holds. */
internal fun Content.kind(): Pair<Int, Int> = when (this) {
    is Content.Web -> R.string.scan_web to R.drawable.language_24px
    is Content.Link -> R.string.scan_link to R.drawable.link_24px
    is Content.Email -> R.string.scan_email to R.drawable.mail_24px
    is Content.Phone -> R.string.scan_phone to R.drawable.call_24px
    is Content.Message -> R.string.scan_message to R.drawable.sms_24px
    is Content.Place -> R.string.scan_place to R.drawable.location_on_24px
    is Content.Wifi -> R.string.scan_wifi to R.drawable.wifi_24px
    is Content.Contact -> R.string.scan_contact to R.drawable.person_add_24px
    is Content.Event -> R.string.scan_event to R.drawable.event_24px
    is Content.OneTimeCode -> R.string.scan_otp to R.drawable.key_24px
    is Content.Payment -> (if (iban == null) R.string.scan_pix else R.string.scan_transfer) to R.drawable.payments_24px
    is Content.Product -> (if (isBook) R.string.scan_book else R.string.scan_product) to R.drawable.shopping_bag_24px
    is Content.Text -> R.string.scan_text to R.drawable.qr_code_2_24px
}

/** The line that tells one code from another. */
internal fun Content.title(): String = when (this) {
    is Content.Web -> url
    is Content.Email -> to
    is Content.Phone -> number
    is Content.Message -> number
    is Content.Place -> "$latitude, $longitude"
    is Content.Wifi -> ssid
    is Content.Contact -> name ?: phones.firstOrNull() ?: emails.firstOrNull() ?: company.orEmpty()
    is Content.Event -> title.orEmpty()
    is Content.OneTimeCode -> account
    is Content.Payment -> name ?: iban ?: raw
    is Content.Link, is Content.Product, is Content.Text -> raw
}

@Composable
internal fun ResultPage(code: Code, onBack: () -> Unit, onShow: () -> Unit) {
    val context = LocalContext.current
    val content = code.content
    val (kind, icon) = content.kind()
    ColumnPage(stringResource(kind), onBack) {
        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        ) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val title = content.title()
                        if (title.isNotEmpty()) Text(
                            title,
                            style = if (title.length < 60) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                        )
                        for ((label, value) in details(content)) Column {
                            Text(
                                stringResource(label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(value, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(
                            code.formatName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val warnings = warnings(content)
        if (warnings.isNotEmpty()) Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
        ) {
            Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.warning_24px), null)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (warning in warnings) Text(warning, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        PreferenceCategory {
            for (action in actions(code)) Action(action.icon, action.label) { action.run(context) }
            Action(R.drawable.qr_code_2_24px, R.string.scan_show, onShow)
        }
    }
}

@Composable
private fun Action(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) =
    Preference(title = stringResource(label), icon = icon, onClick = onClick)

/** A page with a title and a way back, with the colours of Escale's settings. */
@Composable
internal fun Bar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrolling = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrolling.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onBack) { Icon(painterResource(R.drawable.arrow_back_24px), stringResource(R.string.menu_back)) }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                scrollBehavior = scrolling,
            )
        },
        content = content,
    )
}

/** A [Bar] over a column that scrolls. */
@Composable
internal fun ColumnPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) = Bar(title, onBack) { padding ->
    Column(
        Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun details(content: Content): List<Pair<Int, String>> = buildList {
    fun add(label: Int, value: String?) {
        if (!value.isNullOrBlank()) add(label to value)
    }
    when (content) {
        is Content.Web -> if (content.check.host !in content.url) add(R.string.scan_host, content.check.host)
        is Content.Email -> {
            add(R.string.scan_subject, content.subject)
            add(R.string.scan_body, content.body)
        }
        is Content.Message -> add(R.string.scan_body, content.body)
        is Content.Wifi -> {
            add(
                R.string.scan_security,
                when (content.security) {
                    Content.Wifi.Security.Open -> stringResource(R.string.scan_wifi_open)
                    Content.Wifi.Security.Wep -> "WEP"
                    Content.Wifi.Security.Wpa -> "WPA/WPA2"
                    Content.Wifi.Security.Wpa3 -> "WPA3"
                    Content.Wifi.Security.Enterprise -> "WPA Enterprise"
                },
            )
            add(R.string.scan_password, content.password)
        }
        is Content.Contact -> {
            add(R.string.scan_phone, content.phones.joinToString("\n"))
            add(R.string.scan_email, content.emails.joinToString("\n"))
            add(R.string.scan_company, listOfNotNull(content.title, content.company).joinToString(", "))
            add(R.string.scan_address, content.address)
            add(R.string.scan_web, content.website)
            add(R.string.scan_birthday, content.birthday)
            add(R.string.scan_note, content.note)
        }
        is Content.Event -> {
            fun local.escale.scan.Moment.text() =
                if (allDay) DateFormat.getDateInstance().apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(time))
                else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))
            add(R.string.scan_starts, content.start?.text())
            add(R.string.scan_ends, content.end?.text())
            add(R.string.scan_place, content.place)
            add(R.string.scan_note, content.description)
        }
        is Content.Payment -> {
            add(R.string.scan_amount, content.amount?.let { amount ->
                runCatching {
                    NumberFormat.getCurrencyInstance().apply { currency = Currency.getInstance(content.currency) }.format(amount)
                }.getOrElse { "${content.currency} $amount" }
            })
            if (content.name != null) add(R.string.scan_iban, content.iban)
            add(R.string.scan_note, content.reference)
        }
        else -> {}
    }
}

@Composable
private fun warnings(content: Content): List<String> = when (content) {
    is Content.Web -> content.check.warnings.map {
        stringResource(
            when (it) {
                UrlWarning.INTERNATIONAL_DOMAIN -> R.string.scan_warn_international
                UrlWarning.USER_INFO -> R.string.scan_warn_user_info
                UrlWarning.BACKSLASH -> R.string.scan_warn_backslash
                UrlWarning.IP_ADDRESS -> R.string.scan_warn_ip
                UrlWarning.SHORTENER -> R.string.scan_warn_shortener
                UrlWarning.INSECURE -> R.string.scan_warn_insecure
            },
            content.check.host,
        )
    }
    is Content.Payment -> if (content.damaged) listOf(stringResource(R.string.scan_warn_damaged)) else emptyList()
    else -> emptyList()
}
