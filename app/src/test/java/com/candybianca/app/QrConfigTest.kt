package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrConfigTest {

    private val cottons = Programs.byKey("cottons")!!
    private val wool = Programs.byKey("wool")!!

    private val settings = Backup.Settings(
        ip = "192.168.10.20",
        port = 8080,
        key = "abcdefghijklmnop",
        remtimeUnit = "minutes",
        monitorEnabled = false,
        quietEnabled = false,
        quietStartMinutes = 1380,
        quietEndMinutes = 390,
        cyclesSinceMaintenance = 7,
    )

    @Test
    fun roundTripKeepsSettingsAndFavorites() {
        val favorites = listOf(
            Favorites.make(cottons, 40, 1000),
            Favorites.make(wool, 30, 0),
            Favorites.make(cottons, null, null),
        )
        val payload = QrConfig.encode(settings, favorites)
        assertTrue(payload.startsWith(QrConfig.PREFIX))
        val decoded = QrConfig.decode(payload)!!
        assertEquals(settings.copy(favoritesJson = null), decoded.copy(favoritesJson = null))
        assertEquals(favorites, Favorites.parse(decoded.favoritesJson!!))
        assertNull(decoded.lastLaunch)
        assertNull(decoded.lastFinishedFields)
    }

    @Test
    fun keyIsOmittedWhenAbsent() {
        val payload = QrConfig.encode(Backup.Settings(ip = "10.0.0.2"), emptyList())
        assertTrue(!payload.contains("\"k\""))
        // Un réglage sans IP ne doit jamais être appliqué via QR.
        assertNull(QrConfig.decode(QrConfig.encode(Backup.Settings(ip = ""), emptyList())))
        val decoded = QrConfig.decode(payload)!!
        assertNull(decoded.key)
        assertEquals("seconds", decoded.remtimeUnit)
        assertTrue(decoded.monitorEnabled)
        assertTrue(decoded.quietEnabled)
        assertEquals(emptyList<Favorite>(), Favorites.parse(decoded.favoritesJson!!))
    }

    @Test
    fun compactPayloadStaysShort() {
        val favorites = listOf(Favorites.make(cottons, 40, 1000), Favorites.make(wool, 20, 600))
        val payload = QrConfig.encode(settings, favorites)
        assertTrue("Taille du QR : ${payload.length}", payload.length < 350)
    }

    @Test
    fun qrImageRoundTripViaZxing() {
        val favorites = listOf(Favorites.make(cottons, 40, 1000), Favorites.make(wool, 20, 0))
        val payload = QrConfig.encode(settings.copy(key = null), favorites)
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
            payload, com.google.zxing.BarcodeFormat.QR_CODE, 600, 600,
            mapOf(
                com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8",
                com.google.zxing.EncodeHintType.MARGIN to 2,
                com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
            ),
        )
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h) { if (matrix.get(it % w, it / w)) 0xFF000000.toInt() else -1 }
        val decodedText = com.google.zxing.MultiFormatReader().decode(
            com.google.zxing.BinaryBitmap(
                com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(w, h, pixels)),
            ),
        ).text
        assertEquals(payload, decodedText)
        val decoded = QrConfig.decode(decodedText)!!
        assertEquals(settings.copy(key = null, favoritesJson = null), decoded.copy(favoritesJson = null))
        assertEquals(favorites, Favorites.parse(decoded.favoritesJson!!))
    }

    @Test
    fun rejectsOtherOrInvalidQrCodes() {
        assertNull(QrConfig.decode("https://example.com"))
        assertNull(QrConfig.decode(QrConfig.PREFIX + "pas du json"))
        assertNull(QrConfig.decode(QrConfig.PREFIX + """{"v":99,"ip":"10.0.0.2"}"""))
    }

    @Test
    fun rejectsEmptyOrMissingIp() {
        assertNull(QrConfig.decode(QrConfig.PREFIX + """{"v":1,"ip":"","port":80}"""))
        assertNull(QrConfig.decode(QrConfig.PREFIX + """{"v":1,"ip":"   ","key":"abcdefghijklmnop"}"""))
        assertNull(QrConfig.decode(QrConfig.PREFIX + """{"v":1,"port":80,"mon":1}"""))
    }

    @Test
    fun decodeSanitizesBadValuesAndFavorites() {
        val payload = QrConfig.PREFIX + """{"v":1,"ip":" 10.0.0.5 ","port":99999,"k":"court","u":"x",
            "mon":0,"q":0,"qs":-10,"qe":5000,"m":-2,
            "fav":[["inconnu",40,1000],["cottons",33,999],["coton",40,1000],["cottons",40,1000],["wool",20,0]]}"""
        val decoded = QrConfig.decode(payload)!!
        assertEquals("10.0.0.5", decoded.ip)
        assertEquals(80, decoded.port)
        assertNull(decoded.key)
        assertEquals("seconds", decoded.remtimeUnit)
        assertTrue(!decoded.monitorEnabled)
        assertTrue(!decoded.quietEnabled)
        assertEquals(0, decoded.quietStartMinutes)
        assertEquals(1439, decoded.quietEndMinutes)
        assertEquals(0, decoded.cyclesSinceMaintenance)
        val favs = Favorites.parse(decoded.favoritesJson!!)!!
        // "cottons" avec temp/spin invalides -> auto, doublon ignoré, "cottons" 40° et "wool" valides.
        assertEquals(3, favs.size)
        assertEquals("Coton", favs[0].label)
        assertEquals("Coton 40°", favs[1].label)
        assertEquals("Laine 20° sans essorage", favs[2].label)
    }
}
