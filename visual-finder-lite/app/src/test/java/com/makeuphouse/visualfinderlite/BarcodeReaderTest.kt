package com.makeuphouse.visualfinderlite

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.*
import org.junit.Test

class BarcodeReaderTest {
    @Test
    fun readsEan13FromLandscapeAndRotatedPhoto() {
        val ean = "4006381333931"
        val (width, height) = 540 to 230
        val px = image(ean, BarcodeFormat.EAN_13, width, height)
        assertEquals(ean, BarcodeReader.decodeArgb(px, width, height)?.text)
        val rotated = IntArray(px.size) { i ->
            val x = i % height
            val y = i / height
            px[(height - 1 - x) * width + y]
        }
        assertEquals(ean, BarcodeReader.decodeArgb(rotated, height, width)?.text)
    }

    @Test
    fun readsInvertedCode128WithoutDroppingZeros() {
        val code = "0001527A"
        val (width, height) = 420 to 160
        val pixels = image(code, BarcodeFormat.CODE_128, width, height).apply {
            for (i in indices) this[i] = this[i] xor 0x00ffffff
        }
        val decoded = requireNotNull(BarcodeReader.decodeArgb(pixels, width, height))
        assertEquals(code, decoded.text)
        assertTrue(BarcodeReader.matchesCode(decoded, code))
        assertFalse(BarcodeReader.matchesCode(decoded, "1527A"))
    }

    @Test
    fun recognizesUpcEquivalentCatalogCodesButRejectsDifferentProducts() {
        val upc = "036000291452"
        val decoded = requireNotNull(BarcodeReader.decodeArgb(image(upc, BarcodeFormat.UPC_A, 480, 220), 480, 220))
        assertTrue(BarcodeReader.matchesCode(decoded, upc))
        assertTrue(BarcodeReader.matchesCode(decoded, "0$upc"))
        assertTrue(BarcodeReader.matchesCode(decoded, "00$upc"))
        assertTrue(BarcodeReader.matchesCode(decoded, "٠٣٦٠٠٠٢٩١٤٥٢"))
        assertFalse(BarcodeReader.matchesCode(decoded, "136000291452"))
        assertFalse(BarcodeReader.matchesCode(decoded, "36000291452"))
    }

    @Test
    fun blankImageReturnsNoMatch() {
        assertNull(BarcodeReader.decodeArgb(IntArray(100 * 160) { -1 }, 100, 160))
    }

    private fun image(code: String, format: BarcodeFormat, w: Int, h: Int): IntArray {
        val matrix = MultiFormatWriter().encode(code, format, w, h / 3)
        val top = (h - matrix.height) / 2
        return IntArray(w * h) { i ->
            val y = i / w - top
            if (y in 0 until matrix.height && matrix[i % w, y]) 0xff000000.toInt() else -1
        }
    }
}
