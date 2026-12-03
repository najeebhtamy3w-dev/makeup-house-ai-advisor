package com.makeuphouse.visualfinderlite

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.oned.UPCEReader

/** Decodes product barcodes from a still photo. No network, permissions or activity state. */
internal object BarcodeReader {
    private val hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
            BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
            BarcodeFormat.ITF, BarcodeFormat.CODABAR, BarcodeFormat.DATA_MATRIX, BarcodeFormat.QR_CODE
        )
    )

    /** The caller owns the bitmap and should supply a sampled, EXIF-oriented image. */
    fun decode(bitmap: Bitmap): Result? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return decodeArgb(pixels, bitmap.width, bitmap.height)
    }

    internal fun decodeArgb(pixels: IntArray, width: Int, height: Int): Result? {
        val source = RGBLuminanceSource(width, height, pixels)
        tryOrientations(source)?.let { return it }
        // The SDK's RGBLuminanceSource cannot rotate. Rotate the already converted luminances
        // instead of duplicating the full-resolution bitmap or allocating another ARGB buffer.
        return tryOrientations(QuarterTurn(source))
    }

    /** Fallback on sampled live Y frames when the primary model has not found a code. */
    fun decodeLuma(pixels:ByteArray,width:Int,height:Int):Result? {
        val source=PlanarYUVLuminanceSource(pixels,width,height,0,0,width,height,false)
        return tryOrientations(source)?:tryOrientations(QuarterTurn(source))
    }

    private fun tryOrientations(source: LuminanceSource): Result? {
        val reader = MultiFormatReader()
        fun pass(input: LuminanceSource): Result? = try {
            reader.decode(BinaryBitmap(HybridBinarizer(input)), hints)
        } catch (_: NotFoundException) {
            null
        } finally {
            reader.reset()
        }

        pass(source)?.let { return it }
        // A close-up middle band lets row readers ignore unrelated high-contrast edges while
        // preserving the full barcode width and its quiet zones.
        if (source.height >= 64 && source.isCropSupported) {
            val top = source.height / 5
            val middle = source.crop(0, top, source.width, source.height - 2 * top)
            pass(middle)?.let { return it }
        }
        return pass(source.invert())
    }

    /** Exact spreadsheet matching, limited to standard UPC/EAN aliases where appropriate. */
    fun matchesCode(result: Result, catalogCode: String): Boolean {
        val scanned = result.text.trim()
        val catalog = catalogCode.trim()
        if (scanned.isEmpty() || catalog.isEmpty()) return false
        if (catalog == scanned) return true

        if (result.barcodeFormat !in retailFormats) return false
        fun digits(value: String): String = buildString {
            value.forEach { char ->
                val digit = Character.digit(char, 10)
                if (digit in 0..9) append(('0'.code + digit).toChar())
                else if (!char.isWhitespace() && char != '-') return ""
            }
        }

        val decoded = digits(scanned)
        val stored = digits(catalog)
        if (decoded.isEmpty() || stored.isEmpty()) return false
        if (decoded == stored) return true
        val gtin = when (result.barcodeFormat) {
            BarcodeFormat.UPC_E -> if (decoded.length == 8) UPCEReader.convertUPCEtoUPCA(decoded) else return false
            BarcodeFormat.UPC_A, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8 -> decoded
            else -> return false
        }
        // GTIN-12 can be stored as a 13-digit EAN with a leading zero, or as
        // zero-padded GTIN-14. Never strip zeros from arbitrary codes/EAN-8.
        if (gtin.length !in 12..13 || stored.length !in 12..14) return false
        return gtin.padStart(14, '0') == stored.padStart(14, '0')
    }

    private val retailFormats = setOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E)

    private class QuarterTurn(source: LuminanceSource) : LuminanceSource(source.height, source.width) {
        private val rotated = ByteArray(width * height).also { result ->
            val input = source.matrix
            for (y in 0 until height) {
                for (x in 0 until width) {
                    result[y * width + x] = input[(source.height - 1 - x) * source.width + y]
                }
            }
        }

        override fun getRow(y: Int, row: ByteArray?): ByteArray {
            require(y in 0 until height)
            val target = if (row == null || row.size < width) ByteArray(width) else row
            rotated.copyInto(target, 0, y * width, (y + 1) * width)
            return target
        }

        override fun getMatrix(): ByteArray = rotated
    }
}
