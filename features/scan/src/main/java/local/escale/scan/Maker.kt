package local.escale.scan

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** The kinds of code Escale can make. */
enum class Kind(val label: String, internal val format: BarcodeFormat, val isMatrix: Boolean) {
    Qr("QR Code", BarcodeFormat.QR_CODE, true),
    Aztec("Aztec", BarcodeFormat.AZTEC, true),
    DataMatrix("Data Matrix", BarcodeFormat.DATA_MATRIX, true),
    Pdf417("PDF417", BarcodeFormat.PDF_417, false),
    Code128("Code 128", BarcodeFormat.CODE_128, false),
    Code39("Code 39", BarcodeFormat.CODE_39, false),
    Code93("Code 93", BarcodeFormat.CODE_93, false),
    Codabar("Codabar", BarcodeFormat.CODABAR, false),
    Itf("ITF", BarcodeFormat.ITF, false),
    Ean13("EAN-13", BarcodeFormat.EAN_13, false),
    Ean8("EAN-8", BarcodeFormat.EAN_8, false),
    UpcA("UPC-A", BarcodeFormat.UPC_A, false),
    UpcE("UPC-E", BarcodeFormat.UPC_E, false),
}

/** Dark and light modules, without a border. Bars are one row high; [ratio] is width to height as drawn. */
class Modules internal constructor(private val matrix: BitMatrix, val ratio: Float) {
    val width get() = matrix.width
    val height get() = matrix.height
    fun isDark(x: Int, y: Int) = matrix[x, y]
}

/** Null when [text] cannot be written as [kind], such as letters in an EAN. */
fun make(text: String, kind: Kind): Modules? {
    if (text.isEmpty()) return null
    val hints = buildMap<EncodeHintType, Any> {
        put(EncodeHintType.MARGIN, 0)
        when (kind) {
            Kind.Qr -> {
                put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
                if (text.any { it.code > 127 }) put(EncodeHintType.CHARACTER_SET, "UTF-8")
            }
            Kind.Aztec, Kind.Pdf417 -> if (text.any { it.code > 127 }) put(EncodeHintType.CHARACTER_SET, "UTF-8")
            Kind.DataMatrix -> put(EncodeHintType.DATA_MATRIX_COMPACT, true)
            else -> {}
        }
    }
    val matrix = try {
        // A size of nothing gives one pixel for each module.
        MultiFormatWriter().encode(text, kind.format, 0, if (kind.isMatrix || kind == Kind.Pdf417) 0 else 1, hints)
    } catch (_: Exception) { // the writers throw several kinds for text they cannot take
        return null
    }
    val trimmed = trim(matrix) ?: return null
    return Modules(trimmed, if (kind.isMatrix || kind == Kind.Pdf417) trimmed.width.toFloat() / trimmed.height else 2.5f)
}

private fun trim(matrix: BitMatrix): BitMatrix? {
    val (left, top, width, height) = matrix.enclosingRectangle ?: return null
    if (width == matrix.width && height == matrix.height) return matrix
    val trimmed = BitMatrix(width, height)
    for (y in 0 until height) for (x in 0 until width) if (matrix[left + x, top + y]) trimmed.set(x, y)
    return trimmed
}

/** The text codes carry for the forms Escale offers. */
object Compose {
    private fun escape(text: String) = """([\\;,":])""".toRegex().replace(text) { "\\" + it.value }

    fun wifi(ssid: String, password: String, hidden: Boolean): String =
        if (ssid.isEmpty()) "" else buildString {
            append("WIFI:S:").append(escape(ssid)).append(";T:").append(if (password.isEmpty()) "nopass" else "WPA").append(';')
            if (password.isNotEmpty()) append("P:").append(escape(password)).append(';')
            if (hidden) append("H:true;")
            append(';')
        }

    fun contact(name: String, phone: String, email: String, company: String, website: String): String {
        val lines = listOf("TEL" to phone, "EMAIL" to email, "ORG" to company, "URL" to website).filter { it.second.isNotBlank() }
        if (name.isBlank() && lines.isEmpty()) return ""
        fun value(text: String) = """([\\;,])""".toRegex().replace(text.trim()) { "\\" + it.value }
        return buildString {
            append("BEGIN:VCARD\nVERSION:3.0\nN:").append(value(name)).append("\nFN:").append(value(name)).append('\n')
            for ((key, text) in lines) append(key).append(':').append(value(text)).append('\n')
            append("END:VCARD")
        }
    }

    fun email(to: String, subject: String, body: String): String {
        if (to.isBlank()) return ""
        val query = listOf("subject" to subject, "body" to body).filter { it.second.isNotEmpty() }
            .joinToString("&") { it.first + "=" + percent(it.second) }
        return "mailto:" + to.trim() + if (query.isEmpty()) "" else "?$query"
    }

    fun phone(number: String) = if (number.isBlank()) "" else "tel:" + number.filterNot(Char::isWhitespace)

    fun message(number: String, body: String) =
        if (number.isBlank()) "" else "SMSTO:" + number.filterNot(Char::isWhitespace) + if (body.isEmpty()) "" else ":$body"

    fun place(latitude: String, longitude: String): String {
        val lat = latitude.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return ""
        val lon = longitude.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return ""
        return "geo:${lat.toBigDecimal().toPlainString()},${lon.toBigDecimal().toPlainString()}"
    }

    private fun percent(text: String) = java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
