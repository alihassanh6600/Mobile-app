package com.example.scanner.utility

import com.example.data.BillCategory

enum class UtilitySlipLayout {
    PITC_DISCO,
    K_ELECTRIC,
    AJK_ELECTRICITY,
    WPDGB_ELECTRICITY,
    SNGPL_GAS,
    SSGC_GAS,
    GENERIC,
}

data class UtilityParsingProfile(
    val layout: UtilitySlipLayout,
    val supportsMultiLateStages: Boolean = true,
    val prefersTillAfterRanges: Boolean = true,
    val hasLpSurchargeLine: Boolean = true,
    val preferredDueDateLabels: List<String> = listOf("DUE DATE", "DATE DUE", "ORIGINAL DUE DATE"),
    val preferredWithinAmountLabels: List<String> = listOf("PAYABLE WITHIN DUE DATE", "AMOUNT PAYABLE WITHIN DUE DATE", "WITHIN DUE DATE"),
    val preferredAfterAmountLabels: List<String> = listOf("PAYABLE AFTER DUE DATE", "AMOUNT PAYABLE AFTER DUE DATE", "AFTER DUE DATE"),
)

/**
 * Configurable, verified Pakistani utility provider identifier & payment-slip rules.
 * Avoids hardcoding guessed company prefixes; validates lengths, leading zeros,
 * formatting separators (spaces/hyphens), and optional U/R suffix where applicable.
 */
data class UtilityProviderRule(
    val code: String,
    val category: BillCategory,
    val identifierLabel: String,
    val minDigits: Int,
    val maxDigits: Int,
    val allowsUrSuffix: Boolean = false,
    val aliases: List<String> = emptyList(),
    val exampleFormat: String,
    val parsingProfile: UtilityParsingProfile = UtilityParsingProfile(UtilitySlipLayout.GENERIC),
) {
    fun formatHint(): String = when {
        minDigits == maxDigits && allowsUrSuffix -> "$minDigits digits (optional U/R suffix)"
        minDigits == maxDigits -> "$minDigits digits"
        allowsUrSuffix -> "$minDigits–$maxDigits digits (optional U/R suffix)"
        else -> "$minDigits–$maxDigits digits"
    }
}

object UtilityProviderRegistry {

    private val discoAliases = mapOf(
        "LESCO" to listOf("LESCO", "LAHORE ELECTRIC", "LAHORE ELECTRIC SUPPLY"),
        "FESCO" to listOf("FESCO", "FAISALABAD ELECTRIC", "FAISALABAD ELECTRIC SUPPLY"),
        "MEPCO" to listOf("MEPCO", "MULTAN ELECTRIC", "MULTAN ELECTRIC POWER"),
        "IESCO" to listOf("IESCO", "ISLAMABAD ELECTRIC", "ISLAMABAD ELECTRIC SUPPLY"),
        "GEPCO" to listOf("GEPCO", "GUJRANWALA ELECTRIC", "GUJRANWALA ELECTRIC POWER"),
        "PESCO" to listOf("PESCO", "PESHAWAR ELECTRIC", "PESHAWAR ELECTRIC SUPPLY"),
        "HESCO" to listOf("HESCO", "HYDERABAD ELECTRIC", "HYDERABAD ELECTRIC SUPPLY"),
        "SEPCO" to listOf("SEPCO", "SUKKUR ELECTRIC", "SUKKUR ELECTRIC POWER"),
        "QESCO" to listOf("QESCO", "QUETTA ELECTRIC", "QUETTA ELECTRIC SUPPLY"),
        "TESCO" to listOf("TESCO", "TRIBAL ELECTRIC", "TRIBAL AREAS ELECTRIC"),
        "HAZECO" to listOf("HAZECO", "HAZARA ELECTRIC", "HAZARA ELECTRIC SUPPLY"),
    )

    val rules: List<UtilityProviderRule> = buildList {
        // 11 WAPDA/PITC DISCOs: 14-digit Reference Number with optional U/R suffix
        val discoProfile = UtilityParsingProfile(
            layout = UtilitySlipLayout.PITC_DISCO,
            supportsMultiLateStages = true,
            prefersTillAfterRanges = true,
            hasLpSurchargeLine = false,
            preferredDueDateLabels = listOf("DUE DATE", "ORIGINAL DUE DATE", "LAST DATE"),
            preferredWithinAmountLabels = listOf("PAYABLE WITHIN DUE DATE", "AMOUNT PAYABLE WITHIN DUE DATE"),
            preferredAfterAmountLabels = listOf("PAYABLE AFTER DUE DATE", "AMOUNT PAYABLE AFTER DUE DATE"),
        )
        discoAliases.forEach { (code, names) ->
            add(
                UtilityProviderRule(
                    code = code,
                    category = BillCategory.ELECTRICITY,
                    identifierLabel = "Reference Number",
                    minDigits = 14,
                    maxDigits = 14,
                    allowsUrSuffix = true,
                    aliases = names,
                    exampleFormat = "09 12345 6789012 U",
                    parsingProfile = discoProfile,
                ),
            )
        }
        // K-Electric: 13-digit Account Number
        add(
            UtilityProviderRule(
                code = "K-Electric",
                category = BillCategory.ELECTRICITY,
                identifierLabel = "Account Number",
                minDigits = 13,
                maxDigits = 13,
                allowsUrSuffix = false,
                aliases = listOf("K-ELECTRIC", "K ELECTRIC", "KELECTRIC", "KARACHI ELECTRIC", "KE BILL"),
                exampleFormat = "0400012345678",
                parsingProfile = UtilityParsingProfile(
                    layout = UtilitySlipLayout.K_ELECTRIC,
                    supportsMultiLateStages = true,
                    prefersTillAfterRanges = true,
                    hasLpSurchargeLine = true,
                    preferredDueDateLabels = listOf("DUE DATE", "PAYMENT DUE DATE", "DATE DUE"),
                    preferredWithinAmountLabels = listOf("PAYABLE WITHIN DUE DATE", "AMOUNT PAYABLE", "TOTAL AMOUNT DUE"),
                    preferredAfterAmountLabels = listOf("PAYABLE AFTER DUE DATE", "AFTER DUE DATE"),
                ),
            ),
        )
        // AJK Electricity: commonly 18-digit reference number (supports 14–18 across regions)
        add(
            UtilityProviderRule(
                code = "AJKED",
                category = BillCategory.ELECTRICITY,
                identifierLabel = "Reference Number",
                minDigits = 14,
                maxDigits = 18,
                allowsUrSuffix = true,
                aliases = listOf("AJKED", "AJK ELECTRICITY", "AZAD JAMMU", "ELECTRICITY DEPARTMENT AJK"),
                exampleFormat = "012345678901234567",
                parsingProfile = UtilityParsingProfile(
                    layout = UtilitySlipLayout.AJK_ELECTRICITY,
                    supportsMultiLateStages = true,
                    prefersTillAfterRanges = true,
                    hasLpSurchargeLine = true,
                ),
            ),
        )
        // Gilgit-Baltistan Water & Power Department
        add(
            UtilityProviderRule(
                code = "WPDGB",
                category = BillCategory.ELECTRICITY,
                identifierLabel = "Reference Number",
                minDigits = 10,
                maxDigits = 18,
                allowsUrSuffix = true,
                aliases = listOf("WPDGB", "GILGIT", "WATER & POWER"),
                exampleFormat = "01234567890123",
                parsingProfile = UtilityParsingProfile(
                    layout = UtilitySlipLayout.WPDGB_ELECTRICITY,
                    supportsMultiLateStages = true,
                    prefersTillAfterRanges = true,
                    hasLpSurchargeLine = true,
                ),
            ),
        )
        // Gas Providers: separate Consumer Number rules & gas slip layouts
        add(
            UtilityProviderRule(
                code = "SNGPL",
                category = BillCategory.GAS,
                identifierLabel = "Consumer Number",
                minDigits = 11,
                maxDigits = 11,
                allowsUrSuffix = false,
                aliases = listOf("SNGPL", "SUI NORTHERN", "SUI NORTHERN GAS"),
                exampleFormat = "01234567890",
                parsingProfile = UtilityParsingProfile(
                    layout = UtilitySlipLayout.SNGPL_GAS,
                    supportsMultiLateStages = true,
                    prefersTillAfterRanges = true,
                    hasLpSurchargeLine = true,
                    preferredDueDateLabels = listOf("DUE DATE", "PAY BY DATE", "DATE DUE"),
                    preferredWithinAmountLabels = listOf("PAYABLE WITHIN DUE DATE", "AMOUNT PAYABLE", "WITHIN DUE DATE"),
                    preferredAfterAmountLabels = listOf("PAYABLE AFTER DUE DATE", "AFTER DUE DATE"),
                ),
            ),
        )
        add(
            UtilityProviderRule(
                code = "SSGC",
                category = BillCategory.GAS,
                identifierLabel = "Consumer Number",
                minDigits = 10,
                maxDigits = 10,
                allowsUrSuffix = false,
                aliases = listOf("SSGC", "SUI SOUTHERN", "SUI SOUTHERN GAS"),
                exampleFormat = "0123456789",
                parsingProfile = UtilityParsingProfile(
                    layout = UtilitySlipLayout.SSGC_GAS,
                    supportsMultiLateStages = true,
                    prefersTillAfterRanges = true,
                    hasLpSurchargeLine = true,
                    preferredDueDateLabels = listOf("DUE DATE", "DATE DUE", "LAST DATE"),
                    preferredWithinAmountLabels = listOf("PAYABLE WITHIN DUE DATE", "AMOUNT PAYABLE", "TOTAL AMOUNT DUE"),
                    preferredAfterAmountLabels = listOf("PAYABLE AFTER DUE DATE", "AFTER DUE DATE"),
                ),
            ),
        )
    }

    fun ruleFor(category: BillCategory, companyCode: String): UtilityProviderRule {
        val exact = rules.firstOrNull {
            it.category == category && it.code.equals(companyCode.trim(), ignoreCase = true)
        }
        if (exact != null) return exact
        return when (category) {
            BillCategory.ELECTRICITY -> UtilityProviderRule(
                code = companyCode,
                category = BillCategory.ELECTRICITY,
                identifierLabel = "Reference Number",
                minDigits = 13,
                maxDigits = 18,
                allowsUrSuffix = true,
                exampleFormat = "09 12345 6789012 U",
            )
            BillCategory.GAS -> UtilityProviderRule(
                code = companyCode,
                category = BillCategory.GAS,
                identifierLabel = "Consumer Number",
                minDigits = 10,
                maxDigits = 11,
                allowsUrSuffix = false,
                exampleFormat = "01234567890",
            )
            BillCategory.LOAN -> UtilityProviderRule(
                code = companyCode,
                category = BillCategory.LOAN,
                identifierLabel = "Consumer ID",
                minDigits = 2,
                maxDigits = 30,
                allowsUrSuffix = false,
                exampleFormat = "ID-1001",
            )
        }
    }

    /** Detects a utility provider from OCR or PDF text labels when present. */
    fun detectProvider(rawText: String, category: BillCategory): UtilityProviderRule? {
        val upper = rawText.uppercase()
        return rules
            .filter { it.category == category }
            .firstOrNull { rule ->
                rule.aliases.any { alias ->
                    Regex("""(?<![A-Z0-9])${Regex.escape(alias)}(?![A-Z0-9])""").containsMatchIn(upper)
                }
            }
    }

    /**
     * Normalizes an identifier while preserving leading zeros and optional U/R suffix.
     * Strips spaces, hyphens, dots, and slashes used on printed Pakistani utility bills.
     */
    fun normalizeIdentifier(raw: String, allowsUrSuffix: Boolean): String {
        val trimmed = raw.trim().uppercase()
        if (trimmed.isEmpty()) return ""
        val noSep = trimmed.replace(Regex("""[\s\-./]"""), "")
        if (allowsUrSuffix) {
            val match = Regex("""^([0-9]+)([UR])?$""").find(noSep)
            if (match != null) {
                return match.groupValues[1] + match.groupValues[2]
            }
        }
        return noSep.filter { it.isDigit() || (allowsUrSuffix && (it == 'U' || it == 'R')) }
    }

    /** Returns null if valid for the provider, or a clear human-readable validation error message. */
    fun validateIdentifier(raw: String, rule: UtilityProviderRule): String? {
        val normalized = normalizeIdentifier(raw, rule.allowsUrSuffix)
        if (normalized.isEmpty()) {
            return "Please enter the ${rule.code} ${rule.identifierLabel}."
        }
        val suffix = if (rule.allowsUrSuffix && (normalized.endsWith("U") || normalized.endsWith("R"))) {
            normalized.last().toString()
        } else {
            ""
        }
        val digits = if (suffix.isNotEmpty()) normalized.dropLast(1) else normalized
        if (!digits.all { it.isDigit() }) {
            return "${rule.identifierLabel} must contain only digits" +
                if (rule.allowsUrSuffix) " (and optional U/R suffix)." else "."
        }
        if (digits.length !in rule.minDigits..rule.maxDigits) {
            return if (rule.minDigits == rule.maxDigits) {
                "${rule.code} ${rule.identifierLabel} must be ${rule.minDigits} digits" +
                    (if (rule.allowsUrSuffix) " (optional U/R suffix)." else ".") +
                    " Found ${digits.length} digit(s)."
            } else {
                "${rule.code} ${rule.identifierLabel} must be ${rule.minDigits}–${rule.maxDigits} digits. Found ${digits.length} digit(s)."
            }
        }
        return null
    }

    fun isIdentifierLengthValid(raw: String, rule: UtilityProviderRule): Boolean =
        validateIdentifier(raw, rule) == null

    fun digitsOnlyOf(normalized: String): String =
        normalized.trim().uppercase().let {
            if (it.endsWith("U") || it.endsWith("R")) it.dropLast(1) else it
        }.filter { it.isDigit() }
}
