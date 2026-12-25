package com.example.scanner

import com.example.data.normalizeImeiInput
import com.example.data.validateImeiInput

data class ImeiExtractionResult(
    val validImeis: List<String>,
    val invalidCandidate: String? = null,
    val rawValue: String = "",
)

/**
 * Pure Kotlin parser dedicated strictly to Inventory IMEI barcodes (1D/QR/DataMatrix).
 * Shares the exact same normalization & strict 15-digit Luhn validation as manual entry.
 */
object ScanParsers {

    private const val DIGIT_CLASS = """0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19"""
    private val imeiLabeledRegex = Regex(
        pattern = """(?i)IMEI\s*(?:/\s*MEID)?\s*(?:NO\.?|NUM|NUMBER)?\s*[12]?\s*[:#\-=.]?\s*([$DIGIT_CLASS][$DIGIT_CLASS\s\-\u2013\u2014/._\u00A0]{13,22}[$DIGIT_CLASS])""",
    )
    private val fifteenDigitRegex = Regex("""(?<![$DIGIT_CLASS])([$DIGIT_CLASS]{15})(?![$DIGIT_CLASS])""")
    private val spacedFifteenRegex = Regex(
        """(?<![$DIGIT_CLASS])([$DIGIT_CLASS]{2}[\s\-._\u00A0][$DIGIT_CLASS]{6}[\s\-._\u00A0][$DIGIT_CLASS]{6}[\s\-._\u00A0][$DIGIT_CLASS])(?![$DIGIT_CLASS])""",
    )

    fun extractImeis(raw: String): ImeiExtractionResult {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) {
            return ImeiExtractionResult(emptyList(), null, raw)
        }

        val candidates = LinkedHashSet<String>()

        // 1. Direct digits-only barcode (common for Code 128, Code 39, ITF on phone boxes)
        val digitsOnly = normalizeImeiInput(cleaned)
        if (digitsOnly.length == 15) {
            candidates.add(digitsOnly)
        }

        // 2. Labeled IMEI entries inside QR / Data Matrix strings (e.g. "IMEI1: ... IMEI2: ...")
        imeiLabeledRegex.findAll(cleaned).forEach { match ->
            val digits = normalizeImeiInput(match.groupValues[1])
            if (digits.length == 15) candidates.add(digits)
        }

        // 3. Spaced/hyphenated/dotted IMEI formats (e.g. 35-693803-564380-9)
        spacedFifteenRegex.findAll(cleaned).forEach { match ->
            val digits = normalizeImeiInput(match.groupValues[1])
            if (digits.length == 15) candidates.add(digits)
        }

        // 4. Plain 15-digit tokens inside compound strings (GS1 / semicolon / slash separated)
        fifteenDigitRegex.findAll(cleaned).forEach { match ->
            val digits = normalizeImeiInput(match.groupValues[1])
            if (digits.length == 15) candidates.add(digits)
        }

        val valid = candidates.filter { validateImeiInput(it).isValid }
        val invalid = if (valid.isEmpty()) candidates.firstOrNull() else null
        return ImeiExtractionResult(
            validImeis = valid.take(2),
            invalidCandidate = invalid,
            rawValue = cleaned,
        )
    }
}
