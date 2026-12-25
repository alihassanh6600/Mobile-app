package com.example.scanner.utility

/** Extraction method used to produce a utility bill OCR scan result. */
enum class BillExtractionMethod(val label: String) {
    PDF_TEXT("Digital PDF"),
    OCR("Camera OCR"),
}

/** Position-aware OCR line carrying bounding box coordinates for multi-column matching. */
data class OcrPositionedLine(
    val text: String,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/**
 * Diagnostic snapshot for verifying MEPCO/WAPDA/SNGPL OCR & PDF extraction behavior.
 * Automatically redacts personal customer details (CNIC, phones, emails) before logging.
 */
data class UtilityScanDiagnosticReport(
    val provider: String,
    val method: BillExtractionMethod,
    val ocrLineCount: Int = 0,
    val identifiedLabels: List<String> = emptyList(),
    val extractedIdentifier: String? = null,
    val separateIds: Map<String, String> = emptyMap(),
    val extractedDates: Map<String, String> = emptyMap(),
    val extractedAmounts: Map<String, Long> = emptyMap(),
    val ocrExtractedValues: Map<String, String> = emptyMap(),
    val finalSelectedAmount: Long? = null,
    val selectedPaymentDate: String = "",
    val selectedStage: String = "",
    val parsingErrors: List<String> = emptyList(),
    val validationResults: Map<String, String> = emptyMap(),
    val rejectedReasons: List<String> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis(),
) {
    fun toFormattedSummary(): String = buildString {
        appendLine("Company: $provider | Source: ${method.label}")
        appendLine("Primary ID: ${extractedIdentifier ?: "UNAVAILABLE"}")
        if (separateIds.isNotEmpty()) {
            appendLine("Separate IDs: ${separateIds.entries.joinToString { "${it.key}=${it.value}" }}")
        }
        appendLine("OCR Lines: $ocrLineCount")
        if (identifiedLabels.isNotEmpty()) {
            appendLine("Labels: ${identifiedLabels.joinToString(", ")}")
        }
        if (extractedDates.isNotEmpty()) {
            appendLine("Dates: ${extractedDates.entries.joinToString { "${it.key}=${it.value}" }}")
        }
        if (extractedAmounts.isNotEmpty()) {
            appendLine("Amounts: ${extractedAmounts.entries.joinToString { "${it.key}=${it.value}" }}")
        }
        if (ocrExtractedValues.isNotEmpty()) {
            appendLine("OCR Values: ${ocrExtractedValues.entries.joinToString { "${it.key}=${it.value}" }}")
        }
        appendLine("Selected Date (PKT): ${selectedPaymentDate.ifBlank { "N/A" }}")
        appendLine("Selected Stage: ${selectedStage.ifBlank { "N/A" }}")
        appendLine("Final Selected Amount: ${finalSelectedAmount?.let { "Rs. $it" } ?: "UNAVAILABLE (manual review)"}")
        if (validationResults.isNotEmpty()) {
            appendLine("Validation: ${validationResults.entries.joinToString { "${it.key}=${it.value}" }}")
        }
        if (parsingErrors.isNotEmpty()) {
            appendLine("Parsing Errors: ${parsingErrors.joinToString(" | ")}")
        }
        if (rejectedReasons.isNotEmpty()) {
            appendLine("Warnings: ${rejectedReasons.joinToString(" | ")}")
        }
    }.trim()
}

object UtilityScanDiagnostics {
    private const val MAX_HISTORY = 12

    @Volatile
    var lastReport: UtilityScanDiagnosticReport? = null
        set(value) {
            field = value
            if (value != null) {
                synchronized(historyLock) {
                    historyBacking.add(0, value)
                    while (historyBacking.size > MAX_HISTORY) {
                        historyBacking.removeAt(historyBacking.lastIndex)
                    }
                }
            }
        }

    private val historyLock = Any()
    private val historyBacking = mutableListOf<UtilityScanDiagnosticReport>()

    fun recentHistory(): List<UtilityScanDiagnosticReport> = synchronized(historyLock) {
        historyBacking.toList()
    }

    /** Masks sensitive customer identifiers (CNIC, mobile numbers, emails) from diagnostic strings. */
    fun redactPii(raw: String): String = raw
        .replace(Regex("""[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}"""), "[EMAIL]")
        .replace(Regex("""\b\d{5}-\d{7}-\d\b"""), "[CNIC]")
        .replace(Regex("""\b(?:\+92|0)3\d{2}[\s\-]?\d{7}\b"""), "[PHONE]")
        .take(600)
}
