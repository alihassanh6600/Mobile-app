package com.example.scanner.utility

import com.example.data.BillCategory

data class SngplExtractionOutput(
    val accountId: String? = null,
    val accountConfidence: ScanConfidence = ScanConfidence.LOW,
    val billId: String? = null,
    val meterNumber: String? = null,
    val schedule: BillPaymentSchedule = BillPaymentSchedule(),
    val identifiedLabels: List<String> = emptyList(),
    val validationResults: Map<String, String> = emptyMap(),
    val parsingErrors: List<String> = emptyList(),
    val rejectedReasons: List<String> = emptyList(),
)

/**
 * Dedicated SNGPL Gas Bill OCR & PDF extractor.
 *
 * Strictly separates:
 * - ACCOUNT ID / CONSUMER NUMBER (commonly 11 digits, preserving leading zeros) -> required field
 * - BILL ID -> separate, never replaces Account ID
 * - METER NUMBER -> separate, never replaces Account ID
 * - GAS CONSUMPTION CHARGES / CURRENT BILL -> ignored when payment summary payable amounts exist
 */
object SngplBillExtractor {

    private val sngplRule = UtilityProviderRegistry.ruleFor(BillCategory.GAS, "SNGPL")

    private val accountIdLabelRegex = Regex(
        """(?i)\b(?:ACCOUNT\s*(?:ID|NO\.?|NUM|NUMBER|#)|A/C\s*(?:ID|NO\.?|#)|CONSUMER\s*(?:NO\.?|NUM|NUMBER|ID|#)|GAS\s*CONSUMER)\b""",
    )
    private val billIdLabelRegex = Regex(
        """(?i)\b(?:BILL\s*(?:ID|NO\.?|NUM|NUMBER|#)|INVOICE\s*(?:ID|NO\.?|#)|CHALLAN\s*(?:NO\.?|#))\b""",
    )
    private val meterNoLabelRegex = Regex(
        """(?i)\b(?:METER\s*(?:NO\.?|NUM|NUMBER|#)|MTR\.?\s*(?:NO\.?|#))\b""",
    )
    private val forbiddenAccountLineRegex = Regex(
        """(?i)\b(?:BILL\s*(?:ID|NO\.?|NUM|NUMBER|#)|METER\s*(?:NO\.?|NUM|NUMBER|#)|CNIC|PHONE|MOBILE|TEL|CHALLAN|SERIAL|SR\.?\s*NO)\b""",
    )

    private val sngplWithinRegex = Regex(
        """(?i)\b(?:PAYABLE\s+WITHIN\s+DUE\s+DATE|WITHIN\s+DUE\s+DATE)\s*(?:\(\s*(?:RS\.?|PKR)\s*\))?""",
    )
    private val sngplTotalPayableRegex = Regex(
        """(?i)\b(?:TOTAL\s+PAYABLE\s+AMOUNT|TOTAL\s+PAYABLE|TOTAL\s+AMOUNT\s+DUE)\s*(?:\(\s*(?:RS\.?|PKR)\s*\))?""",
    )
    private val sngplAfterRegex = Regex(
        """(?i)\b(?:AMOUNT\s+AFTER\s+DUE\s+DATE|PAYABLE\s+AFTER\s+DUE\s+DATE|AFTER\s+DUE\s+DATE)\s*(?:\(\s*(?:RS\.?|PKR)\s*\))?""",
    )
    private val gasChargeExcludedRegex = Regex(
        """(?i)\b(?:GAS\s+CHARGES|GAS\s+CONSUMPTION|CONSUMPTION\s+CHARGES|CURRENT\s+BILL|METER\s+RENT|GST|SALES\s*TAX|ARREARS|GRAND\s+TOTAL)\b""",
    )

    /**
     * Dedicated SNGPL OCR / Digital PDF extractor supporting position-aware columns.
     * Strictly separates Account ID (11 digits) from Bill ID and Meter Number, and
     * ignores Gas Charges / Current Bill when payment summary amounts are present.
     */
    fun extractSngplDocument(
        rawLines: List<String>,
        positionedLines: List<OcrPositionedLine> = emptyList(),
        evaluationDateKeyPkt: String = PakistanClock.todayDateKey(),
    ): SngplExtractionOutput {
        // Strictly ignore long SNGPL barcodes (e.g. "03000994999575140112600000050127000000158000016003")
        val longBarcodeRegex = Regex("""[0-9]{16,}""")
        val lines = rawLines
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.isNotEmpty() && !longBarcodeRegex.containsMatchIn(it.replace(" ", "")) }
        val cleanPositioned = positionedLines.filter {
            it.text.isNotBlank() && !longBarcodeRegex.containsMatchIn(it.text.replace(" ", ""))
        }

        val labels = mutableListOf<String>()
        val validations = linkedMapOf<String, String>()
        val rejected = mutableListOf<String>()

        // 1. Extract separate Bill ID & Meter Number so they can NEVER replace Account ID
        val billId = extractLabeledToken(lines, billIdLabelRegex, 5..18)
        if (billId != null) {
            labels.add("BILL_ID")
            validations["billId"] = "SEPARATED"
        }

        val meterNumber = extractLabeledToken(lines, meterNoLabelRegex, 4..16)
        if (meterNumber != null) {
            labels.add("METER_NO")
            validations["meterNumber"] = "SEPARATED"
        }

        // 2. Extract Account ID (commonly 11 digits, preserving leading zeros)
        var accountId: String? = null
        var accountConf = ScanConfidence.LOW
        for (i in lines.indices) {
            val line = lines[i]
            val match = accountIdLabelRegex.find(line) ?: continue
            if (forbiddenAccountLineRegex.containsMatchIn(line) &&
                !line.contains("ACCOUNT", ignoreCase = true) &&
                !line.contains("CONSUMER", ignoreCase = true)
            ) {
                continue
            }
            labels.add("ACCOUNT_ID")
            val sameLineAfter = line.substring(match.range.last + 1)
            val candidate = findElevenDigitAccount(sameLineAfter)
                ?: lines.getOrNull(i + 1)?.takeIf { !forbiddenAccountLineRegex.containsMatchIn(it) }?.let(::findElevenDigitAccount)
                ?: lines.getOrNull(i + 2)?.takeIf { !forbiddenAccountLineRegex.containsMatchIn(it) }?.let(::findElevenDigitAccount)
            if (candidate != null) {
                if (candidate == billId || candidate == meterNumber) {
                    rejected.add("Rejected candidate Account ID because it matched Bill ID or Meter Number.")
                } else {
                    accountId = candidate
                    accountConf = ScanConfidence.HIGH
                    validations["accountId"] = "VALID_11_DIGIT"
                    break
                }
            }
        }

        // Position-aware fallback when Account ID sits directly beside or below the label block
        if (accountId == null && cleanPositioned.isNotEmpty()) {
            val labelLine = cleanPositioned.firstOrNull { accountIdLabelRegex.containsMatchIn(it.text) }
            if (labelLine != null) {
                val nearby = cleanPositioned
                    .filter { it.top >= labelLine.top - 16 && it.top <= labelLine.bottom + labelLine.height * 4 }
                    .filter {
                        kotlin.math.abs(it.centerX - labelLine.centerX) < 380 ||
                            (it.left >= labelLine.right - 20 && kotlin.math.abs(it.centerY - labelLine.centerY) <= maxOf(labelLine.height * 1.1f, 22f))
                    }
                    .filterNot { forbiddenAccountLineRegex.containsMatchIn(it.text) }
                    .sortedWith(compareBy<OcrPositionedLine> { kotlin.math.abs(it.centerY - labelLine.centerY) }.thenBy { it.left })
                for (candLine in nearby) {
                    val found = findElevenDigitAccount(candLine.text)
                    if (found != null && found != billId && found != meterNumber) {
                        accountId = found
                        accountConf = ScanConfidence.HIGH
                        validations["accountId"] = "VALID_11_DIGIT_POSITIONED"
                        break
                    }
                }
            }
        }

        // 3. Extract SNGPL-specific Payable within Due Date & Amount after Due Date (strictly skipping Gas Charges / Current Bill)
        val fallbackYear = evaluationDateKeyPkt.take(4).toIntOrNull()
        val baseSchedule = BillScheduleExtractor.extractScheduleFromOcr(lines, sngplRule, fallbackYear)

        var withinAmt = extractSngplFirstBoxAmount(lines, cleanPositioned)
        var afterAmt = baseSchedule.afterFinalDeadlineAmount
        var openAfter = baseSchedule.hasOpenEndedAfterDueDate

        if (withinAmt != null) {
            labels.add("PAYABLE_WITHIN_DUE_BOX")
            validations["payableWithinDueDate"] = "VALID_BOX_AMOUNT"
        }

        for (i in lines.indices) {
            val line = lines[i]
            if (gasChargeExcludedRegex.containsMatchIn(line) &&
                !sngplWithinRegex.containsMatchIn(line) &&
                !sngplTotalPayableRegex.containsMatchIn(line) &&
                !sngplAfterRegex.containsMatchIn(line)
            ) {
                continue
            }
            if (withinAmt == null) {
                sngplWithinRegex.find(line)?.let { m ->
                    val tail = line.substring(m.range.last + 1)
                    val amt = extractAmount(tail.substringBefore("AFTER", tail))
                        ?: lookAheadAmount(lines, i)
                    if (amt != null) {
                        withinAmt = amt
                        labels.add("PAYABLE_WITHIN_DUE_DATE")
                        validations["payableWithinDueDate"] = "VALID_AMOUNT"
                    }
                }
            }
            if (withinAmt == null) {
                sngplTotalPayableRegex.find(line)?.let { m ->
                    val tail = line.substring(m.range.last + 1)
                    val amt = extractAmount(tail.substringBefore("AFTER", tail))
                        ?: lookAheadAmount(lines, i)
                    if (amt != null) {
                        withinAmt = amt
                        labels.add("TOTAL_PAYABLE_AMOUNT")
                        validations["payableWithinDueDate"] = "VALID_AMOUNT"
                    }
                }
            }
            sngplAfterRegex.find(line)?.let { m ->
                val tail = line.substring(m.range.last + 1)
                val amt = extractAmount(tail) ?: lookAheadAmount(lines, i)
                if (amt != null) {
                    afterAmt = amt
                    openAfter = true
                    labels.add("AMOUNT_AFTER_DUE_DATE")
                    validations["afterDueDateAmount"] = "VALID_AMOUNT"
                }
            }
        }

        // Fallback to baseSchedule only when it did not accidentally pick the Amount After Due Date
        if (withinAmt == null && baseSchedule.payableWithinDueDate != null &&
            baseSchedule.payableWithinDueDate != afterAmt
        ) {
            withinAmt = baseSchedule.payableWithinDueDate
        }

        if (baseSchedule.originalDueDate != null) {
            labels.add("DUE_DATE")
            validations["originalDueDate"] = "VALID_DATE"
        }
        if (baseSchedule.billMonth != null) {
            labels.add("BILLING_MONTH")
        }
        if (baseSchedule.currentBill != null) {
            labels.add("CURRENT_BILL")
        }
        if (baseSchedule.arrears != null) {
            labels.add("ARREARS")
        }
        if (baseSchedule.latePaymentSurcharge != null) {
            labels.add("LP_SURCHARGE")
        }

        // SNGPL keeps its own gas-bill structure: never force MEPCO's 3-column Till-Date amounts onto SNGPL
        val finalSchedule = baseSchedule.copy(
            payableWithinDueDate = withinAmt,
            afterFinalDeadlineAmount = afterAmt,
            hasOpenEndedAfterDueDate = openAfter || (baseSchedule.firstLatePaymentDate == null && baseSchedule.finalLatePaymentDate == null && afterAmt != null),
        )

        if (accountId == null && (billId != null || meterNumber != null)) {
            rejected.add("Found Bill ID/Meter No, but 11-digit SNGPL Account ID was not detected.")
        }

        return SngplExtractionOutput(
            accountId = accountId,
            accountConfidence = accountConf,
            billId = billId,
            meterNumber = meterNumber,
            schedule = finalSchedule,
            identifiedLabels = labels.distinct(),
            validationResults = validations,
            parsingErrors = emptyList(),
            rejectedReasons = rejected,
        )
    }

    /**
     * Extracts the amount from SNGPL's leftmost RED box:
     *   "Payable within"
     *   "Due Date (Rs.)"
     *   "1,580" (sometimes overlapping "Due" as "1,580 Due Date (Rs.)" or "1,580ue Date (Rs.)")
     *
     * Strictly uses horizontal column boundaries when positioned boxes exist so the middle
     * WHITE box ("Amount After / 1,740") and right RED box ("Due Date / 05-01-2027") never bleed in!
     */
    private fun extractSngplFirstBoxAmount(
        lines: List<String>,
        positionedLines: List<OcrPositionedLine>,
    ): Long? {
        val payableWithinHeaderRegex = Regex("""(?i)\bPAYABLE\s*WITHIN\b""")
        val amountAfterHeaderRegex = Regex("""(?i)\b(?:AMOUNT\s*AFTER|PAYABLE\s*AFTER|AFTER\s*DUE)\b""")
        val dateTokenRegex = Regex("""\b[0-9]{1,2}[\-/][0-9]{1,2}[\-/][0-9]{2,4}\b""")
        val amountTokenRegex = Regex("""(?<![0-9])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{2,7})(?:\.[0-9]{1,2})?(?![0-9\-/])""")

        fun parseBoxAmount(text: String): Long? {
            // Strip full printed dates (e.g., 05-01-2027) and (Rs.) labels before reading the amount
            val scrubbed = dateTokenRegex.replace(text, " ")
                .replace(Regex("""(?i)\(\s*(?:RS\.?|PKR)\s*\)"""), " ")
                .replace(Regex("""(?i)\b(?:RS\.?|PKR)\b"""), " ")
            return amountTokenRegex.findAll(scrubbed)
                .mapNotNull { BillScheduleExtractor.parseAmountToken(it.groupValues[1]) }
                .firstOrNull { it in 10L..5_000_000L }
        }

        // Spatial 3-box column pass
        if (positionedLines.isNotEmpty()) {
            val withinBox = positionedLines.firstOrNull {
                payableWithinHeaderRegex.containsMatchIn(it.text) && !amountAfterHeaderRegex.containsMatchIn(it.text)
            }
            if (withinBox != null) {
                val afterBox = positionedLines.firstOrNull {
                    amountAfterHeaderRegex.containsMatchIn(it.text) && it.left >= withinBox.left
                }
                val withinWidth = (withinBox.right - withinBox.left).coerceAtLeast(0)
                val colRightLimit = if (afterBox != null) {
                    (withinBox.right + afterBox.left) / 2
                } else {
                    withinBox.right + maxOf(withinWidth / 2, 80)
                }
                val colLeftLimit = withinBox.left - maxOf(withinWidth / 2, 80)
                val maxBottom = withinBox.bottom + maxOf(withinBox.height * 5, 110)

                val insideBox = positionedLines
                    .filter { it.top >= withinBox.top - 8 && it.bottom <= maxBottom }
                    .filter { it.centerX in colLeftLimit..colRightLimit }
                    .filterNot { amountAfterHeaderRegex.containsMatchIn(it.text) }
                    .filterNot { gasChargeExcludedRegex.containsMatchIn(it.text) }
                    .sortedBy { it.top }

                for (cand in insideBox) {
                    parseBoxAmount(cand.text)?.let { return it }
                }
            }
        }

        // Line-based stacked box pass (works cleanly on cropped red box OCR & multi-line text)
        for (i in lines.indices) {
            val line = lines[i]
            if (!payableWithinHeaderRegex.containsMatchIn(line)) continue
            if (amountAfterHeaderRegex.containsMatchIn(line)) {
                val beforeAfter = line.substringBefore("Amount After", line).substringBefore("AMOUNT AFTER", line)
                parseBoxAmount(beforeAfter)?.let { return it }
                continue
            }
            parseBoxAmount(line)?.let { return it }
            for (offset in 1..3) {
                val next = lines.getOrNull(i + offset) ?: break
                if (amountAfterHeaderRegex.containsMatchIn(next) || gasChargeExcludedRegex.containsMatchIn(next)) break
                parseBoxAmount(next)?.let { return it }
            }
        }

        return null
    }

    private fun findElevenDigitAccount(text: String): String? {
        Regex("""([0-9OoIl][0-9OoIl\s\-]{9,15}[0-9OoIl])""").findAll(text).forEach { m ->
            val raw = m.groupValues[1]
            val fixed = buildString {
                raw.forEach { ch ->
                    when (ch) {
                        'O', 'o' -> append('0')
                        'I', 'l' -> append('1')
                        else -> append(ch)
                    }
                }
            }
            val normalized = UtilityProviderRegistry.normalizeIdentifier(fixed, allowsUrSuffix = false)
            if (normalized.length == 11) return normalized
        }
        return null
    }

    private fun extractLabeledToken(lines: List<String>, label: Regex, lenRange: IntRange): String? {
        for (i in lines.indices) {
            val m = label.find(lines[i]) ?: continue
            val tail = lines[i].substring(m.range.last + 1)
            Regex("""([A-Za-z0-9\-]{${lenRange.first},${lenRange.last}})""").find(tail)
                ?.groupValues?.get(1)
                ?.takeIf { token -> token.count { it.isDigit() } >= 4 }
                ?.let { return it }
            lines.getOrNull(i + 1)?.let { next ->
                Regex("""^\s*([A-Za-z0-9\-]{${lenRange.first},${lenRange.last}})\b""").find(next)
                    ?.groupValues?.get(1)
                    ?.takeIf { token -> token.count { it.isDigit() } >= 4 }
                    ?.let { return it }
            }
        }
        return null
    }

    private fun extractAmount(text: String): Long? {
        Regex("""(?i)(?:PKR|RS\.?|RS)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""").find(text)?.let {
            return BillScheduleExtractor.parseAmountToken(it.groupValues[1])?.takeIf { v -> v in 10L..50_000_000L }
        }
        Regex("""(?:[:\-—–=]\s*|\s+)([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?(?:\s|$)""").find(text)?.let {
            return BillScheduleExtractor.parseAmountToken(it.groupValues[1])?.takeIf { v -> v in 10L..50_000_000L }
        }
        return null
    }

    private fun lookAheadAmount(lines: List<String>, startIndex: Int): Long? {
        val standalone = Regex("""^\s*(?:PKR|RS\.?|RS)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?\s*$""", RegexOption.IGNORE_CASE)
        for (offset in 1..2) {
            val next = lines.getOrNull(startIndex + offset) ?: break
            if (gasChargeExcludedRegex.containsMatchIn(next)) continue
            standalone.find(next)?.groupValues?.get(1)?.let {
                return BillScheduleExtractor.parseAmountToken(it)?.takeIf { v -> v in 10L..50_000_000L }
            }
        }
        return null
    }
}
