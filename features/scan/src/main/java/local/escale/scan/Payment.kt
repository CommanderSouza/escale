package local.escale.scan

import java.math.BigDecimal
import java.text.Normalizer

/** The tag, length, value list of EMV payment codes. Null when the lengths do not add up. */
internal fun tags(text: String): Map<String, String>? = buildMap {
    var i = 0
    while (i < text.length) {
        val length = text.takeIf { i + 4 <= it.length }?.substring(i + 2, i + 4)?.toIntOrNull() ?: return null
        if (length < 0 || i + 4 + length > text.length) return null
        put(text.substring(i, i + 2), text.substring(i + 4, i + 4 + length))
        i += 4 + length
    }
}

/** CRC-16/CCITT-FALSE, as payment codes end with. */
internal fun checksum(text: String): String {
    var crc = 0xFFFF
    for (byte in text.toByteArray()) {
        crc = crc xor ((byte.toInt() and 0xFF) shl 8)
        repeat(8) { crc = (if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1) and 0xFFFF }
    }
    return "%04X".format(java.util.Locale.ROOT, crc)
}

internal fun pix(raw: String, text: String): Content? {
    if (!text.startsWith("000201")) return null
    val tags = tags(text) ?: return null
    if ((26..51).none { tags["$it"]?.contains("br.gov.bcb.pix", true) == true }) return null
    return Content.Payment(
        raw = raw,
        name = tags["59"]?.trim()?.takeIf(String::isNotEmpty),
        amount = tags["54"]?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 },
        currency = "BRL",
        iban = null,
        reference = null,
        damaged = !checksum(text.dropLast(4)).equals(tags["63"], true),
    )
}

/** The European Payments Council's code for a transfer. */
internal fun sepa(raw: String, text: String): Content? {
    val lines = text.lines().map(String::trim)
    if (lines.size < 7 || lines[0] != "BCD" || lines[3] != "SCT") return null
    val amount = lines.getOrNull(7)?.takeIf { it.length > 3 }
    return Content.Payment(
        raw = raw,
        name = lines[5].takeIf(String::isNotEmpty),
        amount = amount?.drop(3)?.toBigDecimalOrNull(),
        currency = amount?.take(3) ?: "EUR",
        iban = lines[6],
        reference = lines.drop(9).take(2).firstOrNull(String::isNotEmpty),
        damaged = false,
    )
}

/** A Pix code that can be paid any number of times. Without [amount] the payer types it. */
fun pixCode(key: String, name: String, city: String, amount: BigDecimal?): String {
    fun tag(id: String, value: String) = id + "%02d".format(java.util.Locale.ROOT, value.length) + value
    fun plain(text: String, length: Int) = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        .filter { it in ' '..'~' }.uppercase(java.util.Locale.ROOT).take(length).trim()

    val code = tag("00", "01") +
        tag("26", tag("00", "br.gov.bcb.pix") + tag("01", key.trim())) +
        tag("52", "0000") +
        tag("53", "986") +
        (amount?.takeIf { it.signum() > 0 }?.let { tag("54", it.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()) } ?: "") +
        tag("58", "BR") +
        tag("59", plain(name, 25)) +
        tag("60", plain(city, 15)) +
        tag("62", tag("05", "***")) +
        "6304"
    return code + checksum(code)
}
