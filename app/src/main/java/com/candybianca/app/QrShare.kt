package com.candybianca.app

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Génération et lecture d'un QR code (ZXing core, sans dépendance Android hors Bitmap). */
object QrShare {

    private val decodeHints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )

    /** Image carrée du QR code, ou null si le texte est trop long. */
    fun bitmap(text: String, sizePx: Int = 720): Bitmap? = try {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 2,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) {
        null
    }

    /**
     * Texte du premier QR code lisible dans l'image ; null si aucun.
     * Réessaie à mi-taille puis au quart : un QR code petit dans une grande photo
     * (photo prise de loin) se détecte mieux une fois réduit.
     */
    fun decode(bitmap: Bitmap): String? {
        decodeBitmap(bitmap)?.let { return it }
        if (bitmap.width < 900 || bitmap.height < 900) return null
        val half = try {
            Bitmap.createScaledBitmap(bitmap, bitmap.width / 2, bitmap.height / 2, true)
        } catch (_: Exception) {
            return null
        }
        try {
            decodeBitmap(half)?.let { return it }
            if (half.width >= 900 && half.height >= 900) {
                val quarter = try {
                    Bitmap.createScaledBitmap(half, half.width / 2, half.height / 2, true)
                } catch (_: Exception) {
                    null
                }
                if (quarter != null) {
                    try {
                        return decodeBitmap(quarter)
                    } finally {
                        if (quarter !== half) quarter.recycle()
                    }
                }
            }
            return null
        } finally {
            if (half !== bitmap) half.recycle()
        }
    }

    private fun decodeBitmap(bitmap: Bitmap): String? = try {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        MultiFormatReader().apply { setHints(decodeHints) }
            .decode(BinaryBitmap(HybridBinarizer(source)))
            .text
    } catch (_: Exception) {
        null
    }
}
