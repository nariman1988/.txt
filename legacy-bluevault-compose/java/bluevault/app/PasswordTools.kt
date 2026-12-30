package com.bluevault.app

import java.security.SecureRandom
import kotlin.math.log2

/** Password generation and strength estimation. */
object PasswordTools {

    private val secureRandom = SecureRandom()

    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"
    // No quotes/backslash to keep generated passwords easy to type anywhere.
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{};:,.<>?"

    fun generate(
        length: Int,
        useLower: Boolean = true,
        useUpper: Boolean = true,
        useDigits: Boolean = true,
        useSymbols: Boolean = true,
    ): String {
        val sets = buildList {
            if (useLower) add(LOWER)
            if (useUpper) add(UPPER)
            if (useDigits) add(DIGITS)
            if (useSymbols) add(SYMBOLS)
        }
        require(sets.isNotEmpty()) { "Select at least one character type" }
        val safeLength = length.coerceIn(sets.size, 64)
        val pool = sets.joinToString("")

        val chars = mutableListOf<Char>()
        // Guarantee at least one character from every selected set.
        sets.forEach { set ->
            chars += set[secureRandom.nextInt(set.length)]
        }
        while (chars.size < safeLength) {
            chars += pool[secureRandom.nextInt(pool.length)]
        }
        // Fisher–Yates shuffle with a secure source.
        for (i in chars.size - 1 downTo 1) {
            val j = secureRandom.nextInt(i + 1)
            val tmp = chars[i]; chars[i] = chars[j]; chars[j] = tmp
        }
        return chars.joinToString("")
    }

    enum class Strength(val label: String, val score: Int) {
        VERY_WEAK("Very weak", 0),
        WEAK("Weak", 1),
        FAIR("Fair", 2),
        STRONG("Strong", 3),
        EXCELLENT("Excellent", 4),
    }

    /** Rough entropy estimate in bits (charset-size based, capped). */
    fun entropyBits(password: String): Int {
        if (password.isEmpty()) return 0
        var pool = 0
        if (password.any { it in 'a'..'z' }) pool += 26
        if (password.any { it in 'A'..'Z' }) pool += 26
        if (password.any { it.isDigit() }) pool += 10
        if (password.any { !it.isLetterOrDigit() && !it.isWhitespace() }) pool += 33
        if (password.any { it.isWhitespace() }) pool += 1
        if (pool <= 1) return password.length
        return (password.length * log2(pool.toDouble())).toInt().coerceAtMost(256)
    }

    fun strengthOf(password: String): Strength {
        if (password.isEmpty()) return Strength.VERY_WEAK
        val entropy = entropyBits(password)
        var score = 0
        if (password.length >= 8) score++
        if (password.length >= 12) score++
        if (password.length >= 16) score++
        val variety = listOf(
            password.any { it in 'a'..'z' },
            password.any { it in 'A'..'Z' },
            password.any { it.isDigit() },
            password.any { !it.isLetterOrDigit() },
        ).count { it }
        if (variety >= 3) score++
        if (hasObviousPattern(password)) score = (score - 1).coerceAtLeast(0)
        // Entropy is the dominant signal for long passphrases.
        if (entropy >= 100) score = maxOf(score, 4)
        else if (entropy >= 75) score = maxOf(score, 3)
        else if (entropy >= 50) score = maxOf(score, 2)
        return when (score.coerceIn(0, 4)) {
            0 -> Strength.VERY_WEAK
            1 -> Strength.WEAK
            2 -> Strength.FAIR
            3 -> Strength.STRONG
            else -> Strength.EXCELLENT
        }
    }

    private fun hasObviousPattern(password: String): Boolean {
        val lower = password.lowercase()
        val obvious = listOf(
            "password", "123456", "12345678", "qwerty", "letmein",
            "admin", "welcome", "monkey", "dragon", "football",
        )
        if (obvious.any { lower.contains(it) }) return true
        // Repeated character runs, e.g. "aaaa" / "1111".
        if (Regex("(.)\\1{3,}").containsMatchIn(password)) return true
        // Simple ascending runs, e.g. "abcd" / "1234".
        for (i in 0..password.length - 4) {
            val a = password[i].code
            if (password[i + 1].code == a + 1 &&
                password[i + 2].code == a + 2 &&
                password[i + 3].code == a + 3
            ) return true
        }
        return false
    }
}
