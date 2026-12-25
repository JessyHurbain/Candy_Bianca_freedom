package com.candybianca.app

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Code d'application pour verrouiller l'application quand le téléphone n'a pas de verrou d'écran. */
object AppLock {
    private const val ITERATIONS = 12_000
    private const val KEY_BITS = 256

    /** Code valable : 4 à 6 chiffres. */
    fun isValidPin(pin: String): Boolean = pin.length in 4..6 && pin.all { it.isDigit() }

    fun newSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
    }

    private fun hash(pin: String, salt: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt.toByteArray(Charsets.UTF_8), ITERATIONS, KEY_BITS)
        val secret = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
        return secret.encoded.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
    }

    /** Enregistre un code sous la forme « sel:empreinte » (le code lui-même n'est jamais stocké). */
    fun encodePin(pin: String, salt: String = newSalt()): String = "$salt:${hash(pin, salt)}"

    /** Vérifie un code saisi contre la valeur enregistrée. */
    fun verifyPin(pin: String, stored: String?): Boolean {
        if (stored.isNullOrEmpty()) return false
        val i = stored.indexOf(':')
        if (i <= 0) return false
        val salt = stored.substring(0, i)
        val expected = stored.substring(i + 1)
        val actual = hash(pin, salt)
        return MessageDigest.isEqual(actual.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
    }
}
