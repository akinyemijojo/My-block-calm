package com.example.utils

import java.text.NumberFormat
import java.util.Locale

/**
 * Robust parsing helper to handle numbers in different locales (e.g., using comma or period as decimal separators).
 */
fun String.safeToDoubleOrNull(): Double? {
    if (this.isBlank()) return null
    // Try standard English parsing first
    val cleaned = this.trim().replace(" ", "")
    val parsedWithDot = cleaned.toDoubleOrNull()
    if (parsedWithDot != null) return parsedWithDot

    // Replace commas with dots and try again
    val replacedComma = cleaned.replace(',', '.')
    val parsedWithReplaced = replacedComma.toDoubleOrNull()
    if (parsedWithReplaced != null) return parsedWithReplaced

    // Fallback to java NumberFormat parsing under different common locales
    return try {
        // Try comma separator locale
        val nfComma = NumberFormat.getInstance(Locale.FRANCE)
        nfComma.parse(cleaned)?.toDouble()
    } catch (e: Exception) {
        try {
            // Try dot separator locale
            val nfDot = NumberFormat.getInstance(Locale.US)
            nfDot.parse(cleaned)?.toDouble()
        } catch (e2: Exception) {
            null
        }
    }
}

/**
 * Parse Int safely, ignoring any accidental spacing or suffix
 */
fun String.safeToIntOrNull(): Int? {
    if (this.isBlank()) return null
    val cleaned = this.trim().replace(" ", "")
    val parsedDirect = cleaned.toIntOrNull()
    if (parsedDirect != null) return parsedDirect

    // If it has decimal parts, parse as double then cast to Int
    val parsedDouble = cleaned.safeToDoubleOrNull()
    return parsedDouble?.toInt()
}
