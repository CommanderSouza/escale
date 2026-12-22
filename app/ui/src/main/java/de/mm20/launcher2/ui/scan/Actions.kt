package de.mm20.launcher2.ui.scan

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import local.escale.scan.Code
import local.escale.scan.Content

internal class ScanAction(@param:DrawableRes val icon: Int, @param:StringRes val label: Int, val run: (Context) -> Unit)

/** What can be done with a code, the most useful first. */
internal fun actions(code: Code): List<ScanAction> = buildList {
    val content = code.content
    fun add(icon: Int, label: Int, intent: Intent) = add(ScanAction(icon, label) { it.open(intent) })
    fun view(uri: String) = Intent(Intent.ACTION_VIEW, Uri.parse(uri).normalizeScheme())
    when (content) {
        is Content.Web -> {
            add(R.drawable.open_in_browser_24px, R.string.scan_open, view(content.clean ?: content.url))
            if (content.clean != null) add(R.drawable.link_24px, R.string.scan_open_tracked, view(content.url))
        }
        is Content.Link -> add(R.drawable.link_24px, R.string.scan_open, view(content.raw.trim()))
        is Content.Email -> add(
            R.drawable.mail_24px, R.string.scan_write_email,
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, arrayOf(content.to))
                .putExtra(Intent.EXTRA_SUBJECT, content.subject).putExtra(Intent.EXTRA_TEXT, content.body),
        )
        is Content.Phone -> add(R.drawable.call_24px, R.string.scan_dial, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", content.number, null)))
        is Content.Message -> add(
            R.drawable.sms_24px, R.string.scan_write_message,
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", content.number, null)).putExtra("sms_body", content.body),
        )
        is Content.Place -> add(R.drawable.location_on_24px, R.string.scan_map, view(content.uri))
        is Content.Wifi -> {
            add(ScanAction(R.drawable.wifi_24px, R.string.scan_connect) { it.connect(content) })
            content.password?.let { password -> add(ScanAction(R.drawable.key_24px, R.string.scan_copy_password) { it.copy(password, true) }) }
        }
        is Content.Contact -> {
            add(R.drawable.person_add_24px, R.string.scan_add_contact, content.insert())
            content.phones.firstOrNull()?.let {
                add(R.drawable.call_24px, R.string.scan_dial, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null)))
            }
        }
        is Content.Event -> add(R.drawable.event_24px, R.string.scan_add_event, content.insert())
        is Content.OneTimeCode -> add(R.drawable.key_24px, R.string.scan_open_otp, view(content.raw.trim()))
        is Content.Payment -> content.iban?.let { iban ->
            add(ScanAction(R.drawable.payments_24px, R.string.scan_copy_iban) { it.copy(iban, false) })
        }
        is Content.Product -> {
            if (content.isBook) add(R.drawable.open_in_browser_24px, R.string.scan_find_book, view("https://openlibrary.org/isbn/${content.raw.trim()}"))
            add(R.drawable.travel_explore_24px, R.string.scan_search, search(content.raw))
        }
        is Content.Text -> add(R.drawable.travel_explore_24px, R.string.scan_search, search(content.raw))
    }
    add(ScanAction(R.drawable.content_copy_24px, if (content is Content.Payment && content.iban == null) R.string.scan_copy_pix else R.string.scan_copy) {
        it.copy(content.raw, content.isSecret)
    })
    add(ScanAction(R.drawable.share_24px, R.string.menu_share) {
        it.open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content.raw), null))
    })
}

private fun search(text: String) = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, text)

internal fun Context.open(intent: Intent) {
    if (!tryStartActivity(intent)) Toast.makeText(this, R.string.scan_no_app, Toast.LENGTH_SHORT).show()
}

private fun Context.copy(text: String, secret: Boolean) {
    val clip = ClipData.newPlainText(getString(R.string.scan_text), text)
    if (secret) clip.description.extras = PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    // Newer versions of Android show it themselves.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.scan_copied, Toast.LENGTH_SHORT).show()
}

/** Android asks before it saves the network. Where that is not possible, the password is copied and the Wi-Fi settings open. */
private fun Context.connect(wifi: Content.Wifi) {
    if (Build.VERSION.SDK_INT >= 30) {
        val network = try {
            WifiNetworkSuggestion.Builder().setSsid(wifi.ssid).setIsHiddenSsid(wifi.hidden).run {
                when (wifi.security) {
                    Content.Wifi.Security.Open -> this
                    Content.Wifi.Security.Wpa -> wifi.password?.let(::setWpa2Passphrase)
                    Content.Wifi.Security.Wpa3 -> wifi.password?.let(::setWpa3Passphrase)
                    // Android leaves WEP out here, and wants certificates the code does not have for the other.
                    Content.Wifi.Security.Wep, Content.Wifi.Security.Enterprise -> null
                }?.build()
            }
        } catch (_: IllegalArgumentException) { // a name or password of a length that cannot be
            null
        }
        if (network != null && tryStartActivity(
                Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network)),
            )
        ) return
    }
    wifi.password?.let { copy(it, true) }
    open(Intent(Settings.ACTION_WIFI_SETTINGS))
}

private fun Content.Contact.insert() = Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
    type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
    putExtra(ContactsContract.Intents.Insert.NAME, name)
    putExtra(ContactsContract.Intents.Insert.COMPANY, company)
    putExtra(ContactsContract.Intents.Insert.JOB_TITLE, title)
    putExtra(ContactsContract.Intents.Insert.POSTAL, address)
    putExtra(ContactsContract.Intents.Insert.NOTES, note)
    fun row(type: String, column: String, value: String) = ContentValues().apply {
        put(ContactsContract.Data.MIMETYPE, type)
        put(column, value)
    }
    val rows = ArrayList<ContentValues>()
    phones.mapTo(rows) { row(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Phone.NUMBER, it) }
    emails.mapTo(rows) { row(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Email.ADDRESS, it) }
    website?.let { rows += row(ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Website.URL, it) }
    birthday?.let {
        rows += row(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Event.START_DATE, it).apply {
            put(ContactsContract.CommonDataKinds.Event.TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)
        }
    }
    putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, rows)
}

private fun Content.Event.insert() = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
    putExtra(CalendarContract.Events.TITLE, title)
    putExtra(CalendarContract.Events.EVENT_LOCATION, place)
    putExtra(CalendarContract.Events.DESCRIPTION, description)
    start?.let {
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it.time)
        putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, it.allDay)
    }
    end?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it.time) }
}
