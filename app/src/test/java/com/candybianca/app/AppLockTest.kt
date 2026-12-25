package com.candybianca.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {

    @Test
    fun validPinsAre4To6Digits() {
        assertTrue(AppLock.isValidPin("1234"))
        assertTrue(AppLock.isValidPin("123456"))
        assertFalse(AppLock.isValidPin("123"))
        assertFalse(AppLock.isValidPin("1234567"))
        assertFalse(AppLock.isValidPin("12a4"))
        assertFalse(AppLock.isValidPin(""))
    }

    @Test
    fun encodeAndVerifyPin() {
        val stored = AppLock.encodePin("2468")
        assertFalse(stored.contains("2468"))
        assertTrue(stored.contains(":"))
        assertTrue(AppLock.verifyPin("2468", stored))
        assertFalse(AppLock.verifyPin("2469", stored))
        assertFalse(AppLock.verifyPin("", stored))
    }

    @Test
    fun wrongOrMissingStoredValueRefuses() {
        assertFalse(AppLock.verifyPin("1234", null))
        assertFalse(AppLock.verifyPin("1234", ""))
        assertFalse(AppLock.verifyPin("1234", "sans-deux-points"))
    }

    @Test
    fun samePinGetsDifferentSaltEachTime() {
        val a = AppLock.encodePin("1111")
        val b = AppLock.encodePin("1111")
        assertNotEquals(a, b)
        assertTrue(AppLock.verifyPin("1111", a))
        assertTrue(AppLock.verifyPin("1111", b))
    }

    @Test
    fun saltIsHexadecimal16Bytes() {
        val salt = AppLock.newSalt()
        assertTrue(salt.length == 32)
        assertTrue(salt.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(salt, AppLock.newSalt())
    }
}
