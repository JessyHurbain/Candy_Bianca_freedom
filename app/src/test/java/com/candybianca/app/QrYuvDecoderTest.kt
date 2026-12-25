package com.candybianca.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrYuvDecoderTest {

    private fun payload(): String {
        val cottons = Programs.byKey("cottons")!!
        val wool = Programs.byKey("wool")!!
        val settings = Backup.Settings(
            ip = "192.168.10.20",
            key = "abcdefghijklmnop",
            remtimeUnit = "minutes",
            monitorEnabled = false,
            quietEnabled = true,
            cyclesSinceMaintenance = 3,
        )
        return QrConfig.encode(settings, listOf(Favorites.make(cottons, 40, 1000), Favorites.make(wool, 20, 0)))
    }

    /** Plan de luminance (Y) : 0 = noir, 255 = blanc, comme une image caméra YUV. */
    private fun luminance(matrix: BitMatrix, width: Int, height: Int, rotate: Boolean = false): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val mx = if (rotate) y.coerceIn(0, matrix.width - 1) else x
                val my = if (rotate) (height - 1 - x).coerceIn(0, matrix.height - 1) else y
                out[y * width + x] = if (matrix.get(mx, my)) 0 else 255.toByte()
            }
        }
        return out
    }

    @Test
    fun decodesQrFromCameraLuminancePlane() {
        val text = payload()
        val size = 640
        val matrix = QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, size, size,
            mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 4,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            ),
        )
        val y = luminance(matrix, size, size)
        val decoded = QrYuvDecoder.decode(y, size, size)
        assertEquals(text, decoded)
        assertEquals(text, QrConfig.decode(decoded!!)?.let { QrConfig.encode(it, Favorites.parse(it.favoritesJson!!)!!) })
    }

    @Test
    fun decodesQrAtSensorRotation() {
        val text = payload()
        val size = 640
        val matrix = QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, size, size,
            mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 4,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            ),
        )
        // Plateau tourné d'un quart de tour (capteur portrait / paysage).
        val y = luminance(matrix, size, size, rotate = true)
        assertEquals(text, QrYuvDecoder.decode(y, size, size))
    }

    @Test
    fun returnsNullWithoutQrCode() {
        assertNull(QrYuvDecoder.decode(ByteArray(320 * 240) { 128.toByte() }, 320, 240))
        assertNull(QrYuvDecoder.decode(ByteArray(10), 320, 240))
        assertNull(QrYuvDecoder.decode(ByteArray(0), 0, 0))
    }
}
