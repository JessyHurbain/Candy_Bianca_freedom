package com.candybianca.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** Lecture d'un QR code sur le plan de luminance (Y) d'une image caméra YUV_420_888. */
object QrYuvDecoder {

    fun decode(yData: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || yData.size < width * height) return null
        return try {
            val source = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
            val hints = mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            )
            MultiFormatReader().apply { setHints(hints) }
                .decode(BinaryBitmap(HybridBinarizer(source)))
                .text
        } catch (_: Exception) {
            null
        }
    }
}
