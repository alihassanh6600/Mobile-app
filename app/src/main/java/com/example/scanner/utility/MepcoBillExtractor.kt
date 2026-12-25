package com.example.scanner.utility

import com.example.data.BillCategory

data class MepcoExtractionOutput(
    val referenceNumber: String? = null,
    val referenceConfidence: ScanConfidence = ScanConfidence.LOW,
    val consumerId: String? = null,
    val billNo: String? = null,
    val schedule: BillPaymentSchedule = BillPaymentSchedule(),
    val identifiedLabels: List<String> = emptyList(),
    val validationResults: Map<String, String> = emptyMap(),
    val parsingErrors: List<String> = emptyList(),
    val rejectedReasons: List<String> = emptyList(),
)

/**
 * Dedicated MEPCO / WAPDA PITC Electricity Bill OCR & PDF extractor.
 *
 * Strictly separates:
 * - REFERENCE NO (14 digits + optional U/R suffix) -> required primary field
 * - CONSUMER ID (commonly 10 digits) -> separate, never replaces Reference Number
 * - BILL NO -> separate, never replaces Reference Number
 * - THREE INDEPENDENT PAYABLE AMOUNTS:
 *   1. payableWithinDueDate
 *   2. firstLatePaymentAmount (Till Date)
 *   3. afterFinalDeadlineAmount (After Till Date)
 */
object MepcoBillExtractor {

    private val mepcoRule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, "MEPCO")

    private val referenceLabelRegex = Regex(
        """(?i)\b(?:REFERENCE\s*(?:NO\.?|NUM|NUMBER|#)|REF\.?\s*(?:NO\.?|NUM|NUMBER|#|:))\b""",
    )
    private val consumerIdLabelRegex = Regex(
        """(?i)\b(?:CONSUMER\s*(?:ID|NO\.?|NUM|NUMBER|#)|CUSTOMER\s*(?:ID|CODE))\b""",
    )
    private val billNoLabelRegex = Regex(
        """(?i)\b(?:BILL\s*(?:NO\.?|NUM|NUMBER|#)|INVOICE\s*(?:NO\.?|#))\b""",
    )
    private val forbiddenRefLineRegex = Regex(
        """(?i)\b(?:CONSUMER\s*(?:ID|NO\.?|NUM|NUMBER|#)|CUSTOMER\s*(?:ID|CODE)|METER\s*(?:NO\.?|NUM|NUMBER|#)|BILL\s*(?:NO\.?|NUM|NUMBER|#)|CNIC|PHONE|MOBILE|TEL|FEEDER|BATCH)\b""",
    )

    /**
     * Dedicated MEPCO OCR / Digital PDF extractor supporting both line text and
     * position-aware bounding boxes. Strictly separates Reference No, Consumer ID, and Bill No.
     */
    fun extractMepcoDocument(
        rawLines: List<String>,
        positionedLines: List<OcrPositionedLine> = emptyList(),
        evaluationDateKeyPkt: String = PakistanClock.todayDateKey(),
    ): MepcoExtractionOutput {
        val longBarcodeRegex = Regex("""[0-9]{16,}""")
        val lines = rawLines
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.isNotEmpty() && !longBarcodeRegex.containsMatchIn(it.replace(" ", "")) }
        val filteredPositioned = positionedLines.filter {
            it.text.isNotBlank() && !longBarcodeRegex.containsMatchIn(it.text.replace(" ", ""))
        }
        val labels = mutableListOf<String>()
        val validations = linkedMapOf<String, String>()
        val errors = mutableListOf<String>()
        val rejected = mutableListOf<String>()

        // 1. Extract separate Consumer ID & Bill No first so they can NEVER be confused with Reference No
        val consumerId = extractLabeledDigits(lines, consumerIdLabelRegex, 6..12)
        if (consumerId != null) {
            labels.add("CONSUMER_ID")
            validations["consumerId"] = if (consumerId.length == 10) "VALID_10_DIGIT" else "LEN_${consumerId.length}"
        }

        val billNo = extractLabeledDigits(lines, billNoLabelRegex, 4..16)
        if (billNo != null) {
            labels.add("BILL_NO")
            validations["billNo"] = "SEPARATED"
        }

        // 2. Extract Reference Number strictly anchored to REFERENCE NO / REF NO
        var refNo: String? = null
        var refConf = ScanConfidence.LOW
        for (i in lines.indices) {
            val line = lines[i]
            val match = referenceLabelRegex.find(line) ?: continue
            labels.add("REFERENCE_NO")
            val sameLineAfter = line.substring(match.range.last + 1)
            val candidate = findFourteenDigitRef(sameLineAfter)
                ?: lines.getOrNull(i + 1)?.takeIf { !forbiddenRefLineRegex.containsMatchIn(it) }?.let(::findFourteenDigitRef)
                ?: lines.getOrNull(i + 2)?.takeIf { !forbiddenRefLineRegex.containsMatchIn(it) }?.let(::findFourteenDigitRef)
            if (candidate != null) {
                refNo = candidate
                refConf = ScanConfidence.HIGH
                validations["referenceNumber"] = "VALID_14_DIGIT"
                break
            } else {
                rejected.add("REFERENCE NO label found, but adjacent value did not match 14-digit MEPCO format.")
            }
        }

        // Position-aware fallback if REFERENCE NO value sits directly below label in a different column block
        if (refNo == null && filteredPositioned.isNotEmpty()) {
            val refLabelLine = filteredPositioned.firstOrNull { referenceLabelRegex.containsMatchIn(it.text) }
            if (refLabelLine != null) {
                val below = filteredPositioned
                    .filter { it.top >= refLabelLine.top - 8 && it.top <= refLabelLine.bottom + refLabelLine.height * 5 }
                    .filter { kotlin.math.abs(it.centerX - refLabelLine.centerX) < 380 }
                    .filterNot { forbiddenRefLineRegex.containsMatchIn(it.text) }
                    .sortedBy { it.top }
                for (candLine in below) {
                    val found = findFourteenDigitRef(candLine.text)
                    if (found != null) {
                        refNo = found
                        refConf = ScanConfidence.HIGH
                        validations["referenceNumber"] = "VALID_14_DIGIT_POSITIONED"
                        break
                    }
                }
            }
        }

        // Strict guard: never accept Consumer ID or Bill No as Reference Number!
        if (refNo != null && (refNo == consumerId || refNo == billNo)) {
            errors.add("Rejected Reference Number because it matched Consumer ID or Bill No.")
            refNo = null
            refConf = ScanConfidence.LOW
        }

        // 3. Extract structured payment schedule using BillScheduleExtractor (never fabricates from L.P. surcharge!)
        val fallbackYear = evaluationDateKeyPkt.take(4).toIntOrNull()
        val baseSchedule = BillScheduleExtractor.extractScheduleFromOcr(lines, mepcoRule, fallbackYear)

        // 3b. Dedicated MEPCO green-box spatial/line extractor (handles cropped "THIN DUE DATE  3,826"
        //     above "DUE DATE  Till 28-DEC-26  3,887  After 28-DEC-26  3,947").
        val greenBoxWithin = extractMepcoWithinDueBoxAmount(lines, filteredPositioned)
        val schedule = if (greenBoxWithin != null && (baseSchedule.payableWithinDueDate == null || baseSchedule.payableWithinDueDate != greenBoxWithin)) {
            // Prefer the explicit green-box top-row WITHIN DUE DATE amount over generic/late fallback
            val shouldReplace = baseSchedule.payableWithinDueDate == null ||
                greenBoxWithin == baseSchedule.firstLatePaymentAmount ||
                baseSchedule.payableWithinDueDate == baseSchedule.firstLatePaymentAmount ||
                baseSchedule.payableWithinDueDate == baseSchedule.afterFinalDeadlineAmount ||
                greenBoxWithin < baseSchedule.payableWithinDueDate
            if (shouldReplace) {
                labels.add("MEPCO_WITHIN_DUE_BOX")
                baseSchedule.copy(payableWithinDueDate = greenBoxWithin)
            } else {
                baseSchedule
            }
        } else {
            baseSchedule
        }

        if (schedule.originalDueDate != null) {
            labels.add("ORIGINAL_DUE_DATE")
            validations["originalDueDate"] = "VALID_DATE"
        }
        if (schedule.payableWithinDueDate != null) {
            labels.add("PAYABLE_WITHIN_DUE_DATE")
            validations["withinDueDateAmount"] = "VALID_AMOUNT"
        }
        if (schedule.firstLatePaymentDate != null) {
            labels.add("TILL_DATE")
            validations["tillDate"] = "VALID_DATE"
        }
        if (schedule.firstLatePaymentAmount != null) {
            labels.add("PAYABLE_TILL_DATE")
            validations["tillDateAmount"] = "VALID_AMOUNT"
        }
        if (schedule.finalLatePaymentDate != null) {
            labels.add("FINAL_LATE_DATE")
            validations["finalLateDate"] = "VALID_DATE"
        }
        if (schedule.afterFinalDeadlineAmount != null) {
            labels.add("PAYABLE_AFTER_TILL_DATE")
            validations["afterTillDateAmount"] = "VALID_AMOUNT"
        }
        if (schedule.currentBill != null) {
            labels.add("CURRENT_BILL_SEPARATED")
        }
        if (schedule.arrears != null) {
            labels.add("ARREARS_SEPARATED")
        }
        if (schedule.latePaymentSurcharge != null) {
            labels.add("LP_SURCHARGE_SEPARATED")
        }

        if (refNo == null && consumerId != null) {
            rejected.add("Found 10-digit Consumer ID ($consumerId), but 14-digit Reference No was not detected.")
        }

        return MepcoExtractionOutput(
            referenceNumber = refNo,
            referenceConfidence = refConf,
            consumerId = consumerId,
            billNo = billNo,
            schedule = schedule,
            identifiedLabels = labels.distinct(),
            validationResults = validations,
            parsingErrors = errors,
            rejectedReasons = rejected,
        )
    }

    /**
     * Locates the MEPCO green payment box "PAYABLE WITHIN DUE DATE" amount (even when the
     * left border clips "PAYABLE WI" leaving "THIN DUE DATE" or "IN DUE DATE").
     * Strictly ignores amounts located on TILL / AFTER rows or consumer/reference identifiers.
     */
    private fun extractMepcoWithinDueBoxAmount(
        lines: List<String>,
        positionedLines: List<OcrPositionedLine>,
    ): Long? {
        val withinHeaderRegex = Regex("""(?i)\b(?:PAYABLE\s+)?(?:WITHIN|THIN|IN)\s+DUE\s+DATE\b""")
        val lateMarkerRegex = Regex("""(?i)\b(?:TILL|UP\s*TO|UPTO|AFTER|LATE\s*PAYMENT|SURCHARGE)\b""")
        val amountTokenRegex = Regex("""(?:PKR|RS\.?)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\b""", RegexOption.IGNORE_CASE)

        fun parseSafeBillAmount(text: String): Long? {
            val cleaned = text.replace(Regex("""(?i)\b(?:TILL|AFTER|DUE\s+DATE)\b.*"""), " ")
            return amountTokenRegex.findAll(cleaned)
                .map { it.groupValues[1] }
                .filter { raw -> raw.replace(",", "").length in 2..7 } // Reject 10-digit Consumer ID & 14-digit Ref No
                .mapNotNull { BillScheduleExtractor.parseAmountToken(it) }
                .firstOrNull { it in 10L..5_000_000L }
        }

        // Spatial pass first: handles split two-column boxes where label and "3,826" are separate text blocks
        if (positionedLines.isNotEmpty()) {
            val labelLine = positionedLines.firstOrNull {
                withinHeaderRegex.containsMatchIn(it.text) && !lateMarkerRegex.containsMatchIn(it.text)
            }
            if (labelLine != null) {
                val tailSameLine = labelLine.text.substring(withinHeaderRegex.find(labelLine.text)!!.range.last + 1)
                parseSafeBillAmount(tailSameLine)?.let { return it }

                val rowBandTolerance = maxOf(labelLine.height * 0.9f, 18f)
                val rightCandidates = positionedLines
                    .filter { it !== labelLine }
                    .filter { it.left >= labelLine.right - 20 }
                    .filter { kotlin.math.abs(it.centerY - labelLine.centerY) <= rowBandTolerance }
                    .filterNot { lateMarkerRegex.containsMatchIn(it.text) }
                    .sortedBy { it.left }

                for (cand in rightCandidates) {
                    parseSafeBillAmount(cand.text)?.let { return it }
                }

                // Fallback: value printed directly below the label box before any TILL / AFTER row
                val belowCandidates = positionedLines
                    .filter { it !== labelLine }
                    .filter { it.top >= labelLine.bottom - 4 && it.top <= labelLine.bottom + labelLine.height * 3.0f }
                    .filter { kotlin.math.abs(it.centerX - labelLine.centerX) <= maxOf((labelLine.right - labelLine.left).coerceAtLeast(0) * 1.1f, 220f) }
                    .filterNot { lateMarkerRegex.containsMatchIn(it.text) }
                    .sortedBy { it.top }
                for (cand in belowCandidates) {
                    parseSafeBillAmount(cand.text)?.let { return it }
                }
            }
        }

        // Sequential line pass: handles "THIN DUE DATE 3,826" or "PAYABLE WITHIN DUE DATE" followed by "3,826"
        for (i in lines.indices) {
            val line = lines[i]
            val match = withinHeaderRegex.find(line) ?: continue
            val before = line.substring(0, match.range.first)
            if (before.contains("AFTER", ignoreCase = true) || before.contains("TILL", ignoreCase = true)) continue

            val after = line.substring(match.range.last + 1)
            parseSafeBillAmount(after)?.let { return it }

            val next = lines.getOrNull(i + 1) ?: continue
            if (lateMarkerRegex.containsMatchIn(next)) continue
            if (next.matches(Regex("""^\s*(?:PKR|RS\.?)?\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?\s*(?:/\-)?\s*$""", RegexOption.IGNORE_CASE))) {
                parseSafeBillAmount(next)?.let { return it }
            }
        }

        return null
    }

    private fun findFourteenDigitRef(text: String): String? {
        val tokenRegex = Regex("""([0-9OoIl][0-9OoIl\s\-]{12,22}[0-9OoIl](?:\s*[URur])?)""")
        tokenRegex.findAll(text).forEach { m ->
            val raw = m.groupValues[1].trim()
            val tail = if (raw.isNotEmpty() && (raw.last().uppercaseChar() == 'U' || raw.last().uppercaseChar() == 'R')) {
                raw.last().uppercaseChar().toString()
            } else {
                ""
            }
            val body = if (tail.isNotEmpty()) raw.dropLast(1) else raw
            val fixed = buildString {
                body.forEach { ch ->
                    when (ch) {
                        'O', 'o' -> append('0')
                        'I', 'l' -> append('1')
                        else -> append(ch)
                    }
                }
            }
            val normalized = UtilityProviderRegistry.normalizeIdentifier(fixed + tail, allowsUrSuffix = true)
            val digits = UtilityProviderRegistry.digitsOnlyOf(normalized)
            if (digits.length == 14) return normalized
        }
        return null
    }

    private fun extractLabeledDigits(lines: List<String>, label: Regex, lenRange: IntRange): String? {
        for (i in lines.indices) {
            val m = label.find(lines[i]) ?: continue
            val sameLine = lines[i].substring(m.range.last + 1)
            Regex("""([0-9]{${lenRange.first},${lenRange.last}})""").find(sameLine)?.let { return it.groupValues[1] }
            lines.getOrNull(i + 1)?.let { next ->
                Regex("""^\s*([0-9]{${lenRange.first},${lenRange.last}})\b""").find(next)?.let { return it.groupValues[1] }
            }
        }
        return null
    }
}
