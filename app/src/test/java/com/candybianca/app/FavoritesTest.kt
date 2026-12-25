package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesTest {

    private val cottons = Programs.byKey("cottons")!!
    private val wool = Programs.byKey("wool")!!

    @Test
    fun noSavedValueGivesDefaults() {
        assertEquals(Programs.FAVORITES, Favorites.load(null))
        assertEquals(Programs.FAVORITES, Favorites.load(""))
    }

    @Test
    fun invalidJsonFallsBackToDefaults() {
        assertEquals(Programs.FAVORITES, Favorites.load("pas du json"))
    }

    @Test
    fun encodeAndParseRoundTrip() {
        val list = listOf(
            Favorites.make(cottons, 40, 1000),
            Favorites.make(wool, 30, 0),
            Favorites.make(cottons, null, null),
        )
        val restored = Favorites.parse(Favorites.encode(list))
        assertEquals(list, restored)
        assertEquals("Coton 40°", list[0].label)
        assertEquals("Laine 30° sans essorage", list[1].label)
        assertEquals("Coton", list[2].label)
    }

    @Test
    fun parseSanitizesEntries() {
        val json = """[
            {"program": "inconnu", "temp": 40},
            {"program": "cottons", "temp": 33, "spin": 999},
            {"program": "cottons", "temp": 40, "spin": 1000},
            {"program": "cottons", "temp": 40, "spin": 1000},
            {"program": "wool", "temp": 20, "spin": 0}
        ]"""
        val parsed = Favorites.parse(json)!!
        assertEquals(3, parsed.size)
        assertEquals("Coton", parsed[0].label)
        assertNull(parsed[0].temperatureC)
        assertNull(parsed[0].spinRpm)
        assertEquals("Coton 40°", parsed[1].label)
        assertEquals("Laine 20° sans essorage", parsed[2].label)
        assertEquals(0, parsed[2].spinRpm)
    }

    @Test
    fun parseCapsListAtMaximum() {
        val entries = Programs.ALL.flatMap { p ->
            p.temperatures.take(1).map { t -> Favorites.make(p, t, null) }
        }
        val many = (entries + entries + entries).take(9)
        val parsed = Favorites.parse(Favorites.encode(many))!!
        assertEquals(Favorites.MAX, parsed.size)
    }

    @Test
    fun addRejectsDuplicateAndOverflow() {
        val base = listOf(Favorites.make(cottons, 40, 1000))
        assertNull(Favorites.add(base, Favorites.make(cottons, 40, 1000)))
        assertNotNull(Favorites.add(base, Favorites.make(cottons, 60, 1000)))
        val full = (1..Favorites.MAX).map { Favorites.make(cottons, null, it * 100) }
        assertNull(Favorites.add(full, Favorites.make(wool, 20, 400)))
    }

    @Test
    fun replaceRejectsDuplicateWithOtherFavorite() {
        val list = listOf(
            Favorites.make(cottons, 40, 1000),
            Favorites.make(wool, 30, 600),
        )
        assertNull(Favorites.replaceAt(list, 0, Favorites.make(wool, 30, 600)))
        val replaced = Favorites.replaceAt(list, 0, Favorites.make(wool, 20, 400))!!
        assertEquals(Favorites.make(wool, 20, 400), replaced[0])
        assertEquals(Favorites.make(wool, 30, 600), replaced[1])
        assertNull(Favorites.replaceAt(list, 5, Favorites.make(wool, 20, 400)))
    }

    @Test
    fun removeAtDropsRightItem() {
        val list = listOf(
            Favorites.make(cottons, 40, 1000),
            Favorites.make(wool, 30, 600),
        )
        assertEquals(listOf(list[1]), Favorites.removeAt(list, 0))
        assertEquals(list, Favorites.removeAt(list, 9))
        assertTrue(Favorites.removeAt(list, 1).size == 1)
    }
}
