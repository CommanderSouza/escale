package local.escale.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.camera.core.ImageProxy
import kotlinx.serialization.Serializable
import zxingcpp.BarcodeReader
import zxingcpp.BarcodeReader.Format

/** A code that was read. [format] is the name zxing-cpp has for it. */
@Serializable
data class Code(val text: String, val format: String) {
    val content by lazy { Content.of(text, isProduct = format in products) }

    /** The name as printed: "QR code", "EAN 13". */
    val formatName: String
        get() = names[format] ?: format.replace('_', ' ').lowercase().replaceFirstChar(Char::uppercase)

    /** The name apps that ask for a scan expect, from the ZXing "Barcode Scanner". */
    val legacyFormat: String
        get() = when (format) {
            Format.QR_CODE_MODEL_1.name, Format.QR_CODE_MODEL_2.name -> "QR_CODE"
            Format.AZTEC_CODE.name, Format.AZTEC_RUNE.name -> "AZTEC"
            Format.CODE_39_STD.name, Format.CODE_39_EXT.name -> "CODE_39"
            Format.ITF_14.name -> "ITF"
            Format.ISBN.name -> "EAN_13"
            Format.MAXI_CODE.name -> "MAXICODE"
            Format.DATA_BAR.name, Format.DATA_BAR_OMNI.name, Format.DATA_BAR_STK.name, Format.DATA_BAR_STK_OMNI.name,
            Format.DATA_BAR_LTD.name -> "RSS_14"
            Format.DATA_BAR_EXP.name, Format.DATA_BAR_EXP_STK.name -> "RSS_EXPANDED"
            else -> format
        }

    private companion object {
        val products = setOf(Format.EAN_13, Format.EAN_8, Format.UPC_A, Format.UPC_E, Format.ISBN, Format.EAN_UPC).map { it.name }.toSet()
        val names = mapOf(
            Format.QR_CODE.name to "QR Code", Format.QR_CODE_MODEL_1.name to "QR Code", Format.QR_CODE_MODEL_2.name to "QR Code",
            Format.MICRO_QR_CODE.name to "Micro QR Code", Format.RMQR_CODE.name to "rMQR Code",
            Format.AZTEC_CODE.name to "Aztec", Format.AZTEC_RUNE.name to "Aztec Rune", Format.DATA_MATRIX.name to "Data Matrix",
            Format.PDF_417.name to "PDF417", Format.EAN_13.name to "EAN-13", Format.EAN_8.name to "EAN-8",
            Format.UPC_A.name to "UPC-A", Format.UPC_E.name to "UPC-E", Format.ISBN.name to "ISBN", Format.ITF.name to "ITF",
            Format.ITF_14.name to "ITF-14", Format.MAXI_CODE.name to "MaxiCode",
        )
    }
}

class CodeReader {
    // Loading the native library waits until the first code is wanted.
    private val live by lazy {
        BarcodeReader(BarcodeReader.Options(tryHarder = true, tryRotate = true, tryInvert = true, tryDownscale = true, maxNumberOfSymbols = 8))
    }
    private val still by lazy {
        BarcodeReader(BarcodeReader.Options(tryHarder = true, tryRotate = true, tryInvert = true, tryDownscale = true, tryDenoise = true))
    }

    /** What the last camera frame said, for bars, which are easily misread: they count when two frames agree. */
    private var last: Code? = null

    /** The code closest to the middle of a camera frame. */
    fun read(frame: ImageProxy): Code? {
        val centerX = frame.cropRect.width() / 2
        val centerY = frame.cropRect.height() / 2
        val nearest = live.read(frame).filter { it.error == null }.minByOrNull {
            val p = it.position
            val dx = (p.topLeft.x + p.bottomRight.x) / 2L - centerX
            val dy = (p.topLeft.y + p.bottomRight.y) / 2L - centerY
            dx * dx + dy * dy
        }
        val code = nearest?.toCode()
        val sure = code != null && (nearest.lineCount == 0 || code == last)
        last = code
        return code.takeIf { sure }
    }

    fun read(bitmap: Bitmap): List<Code> = still.read(bitmap).filter { it.error == null }.mapNotNull { it.toCode() }.distinct()

    /** The codes in an image. Throws when it cannot be opened. */
    fun read(context: Context, image: Uri): List<Code> {
        val bitmap = load(context, image)
        return try {
            read(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun load(context: Context, image: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, image)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height))
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(image).use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        return context.contentResolver.openInputStream(image).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw java.io.IOException("Not an image")
    }

    private fun BarcodeReader.Result.toCode(): Code? {
        val text = text?.takeIf(String::isNotEmpty)
            ?: bytes?.takeIf { it.isNotEmpty() }?.joinToString(" ") { "%02x".format(java.util.Locale.ROOT, it) }
            ?: return null
        return Code(text, format.name)
    }
}

/** Halves a picture until it fits in about 16 megapixels, which is plenty for any code. */
internal fun sampleSize(width: Int, height: Int): Int {
    var size = 1
    while (width.toLong() / size * (height / size) > 16_000_000) size *= 2
    return size
}
