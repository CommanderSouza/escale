package local.escale.scan

import java.math.BigDecimal

/** What a code says, sorted into the kinds Escale can do something with. */
sealed interface Content {
    val raw: String

    data class Text(override val raw: String) : Content

    /** [clean] is the address without tracking parameters, null when there were none. */
    data class Web(override val raw: String, val url: String, val clean: String?, val check: UrlCheck) : Content

    /** Any other address an app may open. */
    data class Link(override val raw: String) : Content
    data class Email(override val raw: String, val to: String, val subject: String?, val body: String?) : Content
    data class Phone(override val raw: String, val number: String) : Content
    data class Message(override val raw: String, val number: String, val body: String?) : Content
    data class Place(override val raw: String, val latitude: Double, val longitude: Double, val uri: String) : Content
    data class Wifi(
        override val raw: String,
        val ssid: String,
        val security: Security,
        val password: String?,
        val hidden: Boolean,
    ) : Content {
        enum class Security { Open, Wep, Wpa, Wpa3, Enterprise }
    }

    data class Contact(
        override val raw: String,
        val name: String?,
        val phones: List<String>,
        val emails: List<String>,
        val company: String?,
        val title: String?,
        val address: String?,
        val website: String?,
        val birthday: String?,
        val note: String?,
    ) : Content

    data class Event(
        override val raw: String,
        val title: String?,
        val start: Moment?,
        val end: Moment?,
        val place: String?,
        val description: String?,
    ) : Content

    /** The secret of a one-time code. */
    data class OneTimeCode(override val raw: String, val account: String) : Content

    /** A Pix code, or a SEPA transfer when [iban] is set. */
    data class Payment(
        override val raw: String,
        val name: String?,
        val amount: BigDecimal?,
        val currency: String,
        val iban: String?,
        val reference: String?,
        val damaged: Boolean,
    ) : Content

    /** The number under the bars of something sold. */
    data class Product(override val raw: String, val isBook: Boolean) : Content

    /** Things that should not be kept in the history. */
    val isSecret: Boolean
        get() = this is OneTimeCode || this is Wifi && password != null || privateKey.containsMatchIn(raw)

    companion object {
        /** @param isProduct whether the bars were of a kind used in shops */
        fun of(raw: String, isProduct: Boolean = false): Content {
            val text = raw.trim()
            if (isProduct) return Product(raw, isBook = text.length == 13 && (text.startsWith("978") || text.startsWith("979")))
            return wifi(raw, text)
                ?: oneTimeCode(raw, text)
                ?: email(raw, text)
                ?: phone(raw, text)
                ?: place(raw, text)
                ?: card(raw, text)
                ?: event(raw, text)
                ?: pix(raw, text)
                ?: sepa(raw, text)
                ?: web(raw, text)
                ?: link(raw, text)
                ?: Text(raw)
        }
    }
}

/** The line of a WireGuard configuration that nobody else may see. */
private val privateKey = """^\s*PrivateKey\s*=""".toRegex(setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

private fun web(raw: String, text: String): Content? {
    val check = checkUrl(text) ?: return null
    val bare = if (text.startsWith("URL:", true)) text.drop(4).trim() else text
    val url = when {
        bare.startsWith("https://", true) || bare.startsWith("http://", true) -> bare
        else -> "https://$bare"
    }
    return Content.Web(raw, url, withoutTracking(url).takeIf { it != url }, check)
}

/** Schemes that could run something or read files are left as plain text. */
private val refused = setOf("javascript", "data", "file", "content", "intent", "android-app", "about", "blob")
private val anyLink = """^([a-zA-Z][a-zA-Z0-9+.-]+):\S+$""".toRegex()

private fun link(raw: String, text: String): Content? {
    val scheme = anyLink.matchEntire(text)?.groupValues?.get(1)?.lowercase() ?: return null
    return if (scheme in refused || scheme == "url") null else Content.Link(raw)
}

private val mail = """^mail(?:to)?:([^?&\s]*)(?:[?&]([\s\S]*))?$""".toRegex(RegexOption.IGNORE_CASE)

private fun email(raw: String, text: String): Content? {
    if (text.startsWith("MATMSG:", true)) {
        val fields = fields(text.drop(7))
        val to = fields["TO"] ?: return null
        return Content.Email(raw, to, fields["SUB"], fields["BODY"])
    }
    val match = mail.matchEntire(text) ?: return null
    val query = match.groupValues[2].split('&').associate {
        it.substringBefore('=').lowercase() to decode(it.substringAfter('=', ""))
    }
    val to = decode(match.groupValues[1])
    if ('@' !in to) return null
    return Content.Email(raw, to, query["subject"]?.takeIf(String::isNotEmpty), query["body"]?.takeIf(String::isNotEmpty))
}

private val tel = """^tel:(\+?[0-9()\s.*#-]+)$""".toRegex(RegexOption.IGNORE_CASE)
private val sms = """^(?:sms|mms)(?:to)?:(\+?[0-9()\s.-]+)(?:(?::|\?body=)([\s\S]*))?$""".toRegex(RegexOption.IGNORE_CASE)

private fun phone(raw: String, text: String): Content? {
    tel.matchEntire(text)?.let { return Content.Phone(raw, it.groupValues[1].trim()) }
    val match = sms.matchEntire(text) ?: return null
    val body = match.groupValues[2].let { if (text.contains("?body=", true)) decode(it) else it }
    return Content.Message(raw, match.groupValues[1].trim(), body.takeIf(String::isNotEmpty))
}

// RFC 5870, with an optional query the way Android uses it.
private val geo =
    """^geo:([+-]?\d+(?:\.\d+)?),([+-]?\d+(?:\.\d+)?)(?:,[+-]?\d+(?:\.\d+)?)?(?:;[^?]*)?(\?.*)?$""".toRegex(RegexOption.IGNORE_CASE)

private fun place(raw: String, text: String): Content? {
    val (lat, lon, query) = geo.matchEntire(text)?.destructured ?: return null
    if (lat.toDouble() !in -90.0..90.0 || lon.toDouble() !in -180.0..180.0) return null
    // Most map apps show no marker for a bare position.
    return Content.Place(raw, lat.toDouble(), lon.toDouble(), if (query.isEmpty()) "$text?q=$lat,$lon" else text)
}

private fun wifi(raw: String, text: String): Content? {
    if (!text.startsWith("WIFI:", true)) return null
    val fields = fields(text.drop(5))
    val ssid = fields["S"]?.takeIf(String::isNotEmpty) ?: return null
    val password = fields["P"]?.takeIf(String::isNotEmpty)
    val security = when (val type = fields["T"].orEmpty().uppercase()) {
        "", "NOPASS" -> Content.Wifi.Security.Open
        "WEP" -> Content.Wifi.Security.Wep
        "SAE", "WPA3" -> Content.Wifi.Security.Wpa3
        else -> if (type.endsWith("EAP")) Content.Wifi.Security.Enterprise else Content.Wifi.Security.Wpa
    }
    return Content.Wifi(raw, ssid, security, password, fields["H"].equals("true", true))
}

private fun oneTimeCode(raw: String, text: String): Content? {
    if (!text.startsWith("otpauth://", true) && !text.startsWith("otpauth-migration://", true)) return null
    val account = decode(text.substringAfter("://").substringAfter('/', "").substringBefore('?'))
    return Content.OneTimeCode(raw, account)
}

/**
 * The KEY:value;KEY:value;; notation of Wi-Fi, MECARD and MATMSG codes. Many generators forget the last
 * semicolon or to escape a colon, so both are allowed. The first value of a key counts.
 */
internal fun fields(text: String): Map<String, String> = buildMap {
    for ((key, value) in fieldList(text)) putIfAbsent(key, value)
}

internal fun fieldList(text: String): List<Pair<String, String>> {
    val found = mutableListOf<Pair<String, String>>()
    val part = StringBuilder()
    var key: String? = null
    fun end() {
        key?.let { found += it.trim().uppercase() to part.toString() }
        key = null
        part.clear()
    }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            // Some generators do not escape a backslash, so it only counts before a special character.
            c == '\\' && i + 1 < text.length && text[i + 1] in "\\;,\":" -> part.append(text[++i])
            c == ';' -> end()
            c == ':' && key == null -> {
                key = part.toString()
                part.clear()
            }
            else -> part.append(c)
        }
        i++
    }
    end()
    return found
}

/** Percent-decoding that leaves anything malformed, and plus signs, as they are. */
internal fun decode(text: String): String {
    if ('%' !in text) return text
    val bytes = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < text.length) {
        val hex = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null && text[i + 1] != '-' && text[i + 1] != '+') {
            bytes.write(hex)
            i += 3
        } else {
            val end = if (text[i].isHighSurrogate() && i + 1 < text.length) i + 2 else i + 1
            bytes.write(text.substring(i, end).toByteArray())
            i = end
        }
    }
    return bytes.toString("UTF-8")
}
