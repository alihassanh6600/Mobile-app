package com.example.scanner.utility

import com.example.data.isValidDateKeyFormat
import java.util.Locale

/**
 * Label-driven extractor that builds a full [BillPaymentSchedule] from OCR text or
 * delimited bill payloads. Distinguishes issue/reading dates from original due date,
 * arrears/current bill/grand total from payable stage amounts, and parses Pakistani
 * TILL / AFTER / 1st / Final late-payment ranges across year boundaries.
 */
object BillScheduleExtractor {

    private val monthMap = mapOf(
        "JAN" to 1, "JANUARY" to 1,
        "FEB" to 2, "FEBRUARY" to 2,
        "MAR" to 3, "MARCH" to 3,
        "APR" to 4, "APRIL" to 4,
        "MAY" to 5,
        "JUN" to 6, "JUNE" to 6,
        "JUL" to 7, "JULY" to 7,
        "AUG" to 8, "AUGUST" to 8,
        "SEP" to 9, "SEPT" to 9, "SEPTEMBER" to 9,
        "OCT" to 10, "OCTOBER" to 10,
        "NOV" to 11, "NOVEMBER" to 11,
        "DEC" to 12, "DECEMBER" to 12,
    )

    private const val MONTH_NAME_PATTERN =
        """(?:JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUN(?:E)?|JUL(?:Y)?|AUG(?:UST)?|SEP(?:T(?:EMBER)?)?|OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?)"""

    internal const val DATE_WITH_YEAR_PATTERN =
        """(?i)([0-9]{4}[\-/][0-9]{1,2}[\-/][0-9]{1,2}|[0-9]{1,2}[\s\-/.]?$MONTH_NAME_PATTERN[\s\-/.,']{0,2}[0-9]{2,4}|$MONTH_NAME_PATTERN\s+[0-9]{1,2},?\s+[0-9]{4}|[0-9]{1,2}[\-/.][0-9]{1,2}[\-/.][0-9]{2,4})"""

    private const val DATE_OPTIONAL_YEAR_PATTERN =
        """(?i)([0-9]{4}[\-/][0-9]{1,2}[\-/][0-9]{1,2}|[0-9]{1,2}[\s\-/.]?$MONTH_NAME_PATTERN(?:[\s\-/.,']{0,2}[0-9]{2,4})?|$MONTH_NAME_PATTERN\s+[0-9]{1,2}(?:,?\s+[0-9]{4})?|[0-9]{1,2}[\-/.][0-9]{1,2}[\-/.][0-9]{2,4})"""

    private const val MONEY_PATTERN =
        """(?:PKR|RS\.?|RS)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?"""

    private val issueDateRegex = Regex("""(?i)\b(?:BILL\s*)?ISSUE\s*DATE\b""")
    private val readingDateRegex = Regex("""(?i)\b(?:READING\s*DATE|METER\s*READING\s*DATE)\b""")
    private val billMonthRegex = Regex("""(?i)\bBILL(?:ING)?\s*MONTH\s*[:\-]?\s*([A-Za-z]{3,9}[\s\-/][0-9]{2,4}|[0-9]{1,2}[\-/][0-9]{2,4})""")

    private val arrearsRegex = Regex("""(?i)\bARREARS\b[^\d\n]{0,18}$MONEY_PATTERN""")
    private val previousBalanceRegex = Regex("""(?i)\b(?:PREV(?:IOUS)?\s*BAL(?:ANCE)?|PREV(?:IOUS)?\s*BILL)\b[^\d\n]{0,18}$MONEY_PATTERN""")
    private val currentBillRegex = Regex("""(?i)\bCURRENT\s*BILL\b[^\d\n]{0,18}$MONEY_PATTERN""")
    private val grandTotalRegex = Regex("""(?i)\bGRAND\s*TOTAL\b[^\d\n]{0,18}$MONEY_PATTERN""")
    private val lpSurchargeRegex = Regex("""(?i)\b(?:L\.?\s*P\.?\s*SURCHARGE|LATE\s*PAYMENT\s*SURCHARGE|SURCHARGE)\b[^\d\n]{0,18}$MONEY_PATTERN""")

    private val forbiddenOriginalDueLineRegex = Regex(
        """(?i)\b(?:ISSUE\s*DATE|READING\s*DATE|BILL(?:ING)?\s*MONTH|PREVIOUS\s*READING|PRESENT\s*READING|CONNECTION\s*DATE|PAID\s*DATE|PAYMENT\s*DATE|FIRST\s*LATE|1ST\s*LATE|SECOND\s*LATE|2ND\s*LATE|FINAL\s*LATE|FINAL\s*DATE|AFTER\s*DUE\s*DATE|LATE\s*PAYMENT)\b""",
    )

    private val nonPayableAmountLabelRegex = Regex(
        """(?i)\b(?:ARREARS|PREV(?:IOUS)?\s*BAL(?:ANCE)?|PREV(?:IOUS)?\s*BILL|GST|SALES\s*TAX|METER\s*RENT|FPA|FUEL\s*PRICE|GRAND\s*TOTAL|CURRENT\s*BILL|INCOME\s*TAX|FURTHER\s*TAX|EXTRA\s*TAX|TV\s*FEE|ELECTRICITY\s*DUTY)\b""",
    )

    private val originalDueLabelRegex = Regex(
        """(?i)\b(?:ORIGINAL\s*DUE\s*DATE|PAYMENT\s*DUE\s*DATE|DUE\s*DATE|DATE\s*DUE|PAY\s*BY(?:\s*DATE)?|LAST\s*DATE(?:\s*OF\s*PAYMENT)?)\b""",
    )

    private val firstLateLabelRegex = Regex(
        """(?i)\b(?:FIRST\s*LATE(?:\s*PAYMENT)?(?:\s*(?:STAGE|DATE|DEADLINE|AMOUNT))?|1ST\s*LATE(?:\s*PAYMENT)?(?:\s*(?:STAGE|DATE|DEADLINE|AMOUNT))?|LATE\s*PAYMENT\s*(?:DATE|DEADLINE|STAGE\s*1))\b""",
    )

    private val finalLateLabelRegex = Regex(
        """(?i)\b(?:FINAL\s*LATE(?:\s*PAYMENT)?(?:\s*(?:STAGE|DATE|DEADLINE|AMOUNT))?|SECOND\s*LATE(?:\s*PAYMENT)?(?:\s*(?:STAGE|DATE|DEADLINE|AMOUNT))?|2ND\s*LATE(?:\s*PAYMENT)?(?:\s*(?:STAGE|DATE|DEADLINE|AMOUNT))?|FINAL\s*DEADLINE|FINAL\s*PAYMENT\s*DATE|FINAL\s*DATE)\b""",
    )

    private val payableWithinRegex = Regex(
        """(?i)(?:AMOUNT\s+)?PAYABLE\s+WITHIN\s+DUE\s+DATE|PAY\s+WITHIN\s+DUE\s+DATE|WITHIN\s+DUE\s+DATE""",
    )

    private val genericPayableLabelRegex = Regex(
        """(?i)\b(?:TOTAL\s+AMOUNT\s+DUE|AMOUNT\s+PAYABLE|TOTAL\s+PAYABLE|NET\s+PAYABLE|PAYABLE\s+AMOUNT|BILL\s+PAYABLE|TOTAL\s+CHARGES)\b""",
    )

    private val payableAfterRegex = Regex(
        """(?i)(?:AMOUNT\s+)?PAYABLE\s+AFTER\s+(?:DUE\s+DATE(?:\s*/\s*TILL)?|FINAL\s+(?:DATE|DEADLINE))|PAY\s+AFTER\s+DUE\s+DATE|AFTER\s+DUE\s+DATE""",
    )

    private val tillRangeRegex = Regex(
        """(?i)\b(?:(?:FROM\s+$DATE_OPTIONAL_YEAR_PATTERN\s+)?(?:TILL|UP\s*TO|UPTO|TO)\s+|)$DATE_OPTIONAL_YEAR_PATTERN\s*(?:[:\-—–]|\s)+\s*(?:PKR|RS\.?|RS)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?""",
    )

    private val explicitTillRegex = Regex(
        """(?i)\b(?:TILL|UP\s*TO|UPTO)\s+(?:DATE\s*[:\-]?\s*)(?:$DATE_WITH_YEAR_PATTERN|${DATE_OPTIONAL_YEAR_PATTERN}(?![\-/.][0-9]{2,4}))(?:\s*[:—–|,]\s*|\s+(?:-\s+)?)(?:(?:PKR|RS\.?|RS)\s*)?([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?(?![\-/][0-9])""",
    )

    private val explicitAfterDateRegex = Regex(
        """(?i)\bAFTER\s+(?:DUE\s+DATE\s*)?(?:$DATE_WITH_YEAR_PATTERN|${DATE_OPTIONAL_YEAR_PATTERN}(?![\-/.][0-9]{2,4}))(?:\s*[:—–|,]\s*|\s+(?:-\s+)?)(?:(?:PKR|RS\.?|RS)\s*)?([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?(?![\-/][0-9])""",
    )

    private val explicitAfterFinalRegex = Regex(
        """(?i)\b(?:AFTER\s+FINAL\s+(?:DATE|DEADLINE)|PAYABLE\s+AFTER\s+FINAL\s+(?:DATE|DEADLINE)|POST\s+FINAL\s+DEADLINE)\s*[:\-—–]?\s*$MONEY_PATTERN""",
    )

    private data class StageObservation(
        val endDate: String?,
        val amount: Long?,
        val kind: ObservationKind,
        val isOpenEndedAfter: Boolean = false,
    )

    private enum class ObservationKind {
        ORIGINAL,
        FIRST_LATE,
        FINAL_LATE,
        TILL_RANGE,
        AFTER_DATE,
        OPEN_AFTER_DUE,
    }

    fun extractScheduleFromOcr(
        rawLines: List<String>,
        rule: UtilityProviderRule,
        fallbackYearHint: Int? = null,
    ): BillPaymentSchedule {
        val lines = rawLines.map { it.replace(Regex("""\s+"""), " ").trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return BillPaymentSchedule()

        val issueDate = findLabeledDate(lines, issueDateRegex, fallbackYearHint, null)
        val readingDate = findLabeledDate(lines, readingDateRegex, fallbackYearHint, null)
        val billMonth = findBillMonth(lines)
        val yearHint = extractYear(issueDate)
            ?: extractYearFromBillMonth(billMonth)
            ?: findAnyFullYear(lines)
            ?: fallbackYearHint
        val monthHint = extractMonth(issueDate)
            ?: extractMonthFromBillMonth(billMonth)

        val arrears = findLabeledAmount(lines, arrearsRegex)
        val previousBalance = findLabeledAmount(lines, previousBalanceRegex)
        val currentBill = findLabeledAmount(lines, currentBillRegex)
        val grandTotal = findLabeledAmount(lines, grandTotalRegex)
        val lpSurcharge = findLabeledAmount(lines, lpSurchargeRegex)

        var originalDueDate: String? = null
        var payableWithinDueDate: Long? = null
        var firstLateDate: String? = null
        var firstLateAmount: Long? = null
        var finalLateDate: String? = null
        var finalLateAmount: Long? = null
        var afterFinalAmount: Long? = null
        var hasOpenEndedAfterDueDate = false
        val ambiguityNotes = mutableListOf<String>()

        val observations = mutableListOf<StageObservation>()

        // Pass 1: Extract explicit Original Due Date and Payable Within Due Date
        for (i in lines.indices) {
            val line = lines[i]

            // Original Due Date (strictly skip issue/reading/late lines)
            if (originalDueDate == null && originalDueLabelRegex.containsMatchIn(line) &&
                !forbiddenOriginalDueLineRegex.containsMatchIn(line)
            ) {
                val match = originalDueLabelRegex.find(line)!!
                val tail = line.substring(match.range.last + 1)
                val sameLineDate = parseFirstDateInText(tail, yearHint, monthHint)
                val sameLineAmt = if (payableWithinRegex.containsMatchIn(line)) {
                    extractMoneyAfterLabel(tail, stopAtAfter = true)
                } else {
                    extractStageLineAmount(tail, line)
                }
                if (sameLineDate != null) {
                    originalDueDate = sameLineDate
                    if (sameLineAmt != null && payableWithinDueDate == null) {
                        payableWithinDueDate = sameLineAmt
                    }
                } else {
                    // Tabular bill: label above date
                    val lookAheadDate = lookAheadForDate(lines, i, yearHint, monthHint, forbiddenOriginalDueLineRegex)
                    if (lookAheadDate != null) {
                        originalDueDate = lookAheadDate
                    }
                }
            }

            // Explicit First Late Payment Stage line
            if (firstLateLabelRegex.containsMatchIn(line)) {
                val d = parseFirstDateInText(line, extractYear(originalDueDate) ?: yearHint, extractMonth(originalDueDate) ?: monthHint)
                    ?: lookAheadForDate(lines, i, extractYear(originalDueDate) ?: yearHint, extractMonth(originalDueDate) ?: monthHint, originalDueLabelRegex)
                val amt = extractStageLineAmount(line.substring(firstLateLabelRegex.find(line)!!.range.last + 1), line)
                    ?: lookAheadForStandaloneAmount(lines, i)
                observations.add(StageObservation(d, amt, ObservationKind.FIRST_LATE))
            }

            // Explicit Final Late Payment Stage line
            if (finalLateLabelRegex.containsMatchIn(line)) {
                val d = parseFirstDateInText(line, extractYear(originalDueDate) ?: yearHint, extractMonth(originalDueDate) ?: monthHint)
                    ?: lookAheadForDate(lines, i, extractYear(originalDueDate) ?: yearHint, extractMonth(originalDueDate) ?: monthHint, originalDueLabelRegex)
                val amt = extractStageLineAmount(line.substring(finalLateLabelRegex.find(line)!!.range.last + 1), line)
                    ?: lookAheadForStandaloneAmount(lines, i)
                observations.add(StageObservation(d, amt, ObservationKind.FINAL_LATE))
            }

            // Explicit "Payable Within Due Date" (even on same line with "Payable After Due Date"!)
            if (payableWithinRegex.containsMatchIn(line)) {
                val m = payableWithinRegex.find(line)!!
                val segment = line.substring(m.range.last + 1)
                val amt = extractMoneyAfterLabel(segment, stopAtAfter = true)
                    ?: lookAheadForStandaloneAmount(lines, i)
                if (amt != null && payableWithinDueDate == null) {
                    payableWithinDueDate = amt
                }
                if (originalDueDate == null && !forbiddenOriginalDueLineRegex.containsMatchIn(line)) {
                    val inlineDate = parseFirstDateInText(segment.substringBefore("AFTER", segment), yearHint, monthHint)
                    if (inlineDate != null) originalDueDate = inlineDate
                }
            } else if (payableWithinDueDate == null &&
                genericPayableLabelRegex.containsMatchIn(line) &&
                !payableAfterRegex.containsMatchIn(line) &&
                !firstLateLabelRegex.containsMatchIn(line) &&
                !finalLateLabelRegex.containsMatchIn(line) &&
                !nonPayableAmountLabelRegex.containsMatchIn(line)
            ) {
                val m = genericPayableLabelRegex.find(line)!!
                val segment = line.substring(m.range.last + 1)
                val amt = extractMoneyAfterLabel(segment, stopAtAfter = true)
                    ?: lookAheadForStandaloneAmount(lines, i)
                if (amt != null) {
                    payableWithinDueDate = amt
                }
            }

            // Explicit "Payable After Final Date"
            explicitAfterFinalRegex.find(line)?.let { m ->
                val amt = parseAmountToken(m.groupValues[1])
                if (amt != null && amt >= 10L) {
                    afterFinalAmount = amt
                }
            }

            // Explicit "AFTER <date> <amount>" (distinct from generic "PAYABLE AFTER DUE DATE")
            explicitAfterDateRegex.find(line)?.let { m ->
                val dateRaw = m.groupValues[1].ifEmpty { m.groupValues[2] }
                val afterDate = parseDateToken(
                    dateRaw,
                    extractYear(originalDueDate) ?: yearHint,
                    extractMonth(originalDueDate) ?: monthHint,
                )
                val amt = parseAmountToken(m.groupValues[3])
                if (amt != null && amt >= 10L) {
                    observations.add(StageObservation(afterDate, amt, ObservationKind.AFTER_DATE, isOpenEndedAfter = true))
                }
            }

            // Explicit "TILL <date> <amount>" / "UPTO <date> <amount>"
            explicitTillRegex.findAll(line).forEach { m ->
                val refYear = extractYear(originalDueDate) ?: yearHint
                val refMonth = extractMonth(originalDueDate) ?: monthHint
                val dateRaw = m.groupValues[1].ifEmpty { m.groupValues[2] }
                val tillDate = parseDateToken(dateRaw, refYear, refMonth)
                val amt = parseAmountToken(m.groupValues[3])
                if (tillDate != null && amt != null && amt >= 10L) {
                    observations.add(StageObservation(tillDate, amt, ObservationKind.TILL_RANGE))
                }
            }

            // Date-amount pair with "FROM X TILL/TO Y" or "<date> Rs. <amt>" if no explicit keyword matched above
            if (!firstLateLabelRegex.containsMatchIn(line) &&
                !finalLateLabelRegex.containsMatchIn(line) &&
                !explicitTillRegex.containsMatchIn(line) &&
                !explicitAfterDateRegex.containsMatchIn(line) &&
                line.contains(Regex("""(?i)\b(?:FROM|TO|UP\s*TO|TILL)\b"""))
            ) {
                tillRangeRegex.findAll(line).forEach { m ->
                    val refYear = extractYear(originalDueDate) ?: yearHint
                    val refMonth = extractMonth(originalDueDate) ?: monthHint
                    val endDate = parseDateToken(m.groupValues[2], refYear, refMonth)
                    val amt = parseAmountToken(m.groupValues[3])
                    if (endDate != null && amt != null && amt >= 10L) {
                        observations.add(StageObservation(endDate, amt, ObservationKind.TILL_RANGE))
                    }
                }
            }

            // Generic "Payable After Due Date" (open-ended or paired with a printed late date)
            if (payableAfterRegex.containsMatchIn(line) && !explicitAfterFinalRegex.containsMatchIn(line)) {
                val m = payableAfterRegex.find(line)!!
                val tail = line.substring(m.range.last + 1)
                val amt = extractMoneyAfterLabel(tail, stopAtAfter = false)
                    ?: lookAheadForStandaloneAmount(lines, i)
                val inlineDate = parseFirstDateInText(tail, extractYear(originalDueDate) ?: yearHint, extractMonth(originalDueDate) ?: monthHint)
                if (amt != null && amt >= 10L && !explicitAfterDateRegex.containsMatchIn(line)) {
                    observations.add(
                        StageObservation(
                            endDate = inlineDate,
                            amount = amt,
                            kind = ObservationKind.OPEN_AFTER_DUE,
                            isOpenEndedAfter = (inlineDate == null && !line.contains(Regex("""(?i)\b(?:TILL|UPTO|UP\s*TO)\b"""))),
                        ),
                    )
                }
            }
        }

        // Pass 2: Classic 2-column & 3-column stacked PITC/MEPCO/WAPDA slips (even without Rs./PKR on value row):
        // 3-col: "PAYABLE WITHIN DUE DATE   TILL 28-DEC-26   AFTER 28-DEC-26" / "10,000  10,500  10,700"
        // 2-col: "PAYABLE WITHIN DUE DATE   PAYABLE AFTER DUE DATE" / "300  350"
        extractThreeColumnWithinTillAfter(lines, extractYear(originalDueDate) ?: yearHint, extractMonth(originalDueDate) ?: monthHint)?.let { triple ->
            if (payableWithinDueDate == null) payableWithinDueDate = triple.withinAmt
            if (triple.tillDate != null && observations.none { it.kind == ObservationKind.TILL_RANGE && it.endDate == triple.tillDate }) {
                observations.add(StageObservation(triple.tillDate, triple.tillAmt, ObservationKind.TILL_RANGE))
            }
            if (triple.afterAmt != null && observations.none { it.kind == ObservationKind.AFTER_DATE }) {
                observations.add(StageObservation(triple.tillDate, triple.afterAmt, ObservationKind.AFTER_DATE, isOpenEndedAfter = true))
            }
        }
        if (payableWithinDueDate == null || observations.none { it.kind == ObservationKind.OPEN_AFTER_DUE || it.kind == ObservationKind.FIRST_LATE }) {
            extractTwoColumnWithinAfter(lines)?.let { (withinAmt, afterAmt) ->
                if (payableWithinDueDate == null) payableWithinDueDate = withinAmt
                if (observations.none { it.kind == ObservationKind.OPEN_AFTER_DUE && it.amount != null }) {
                    observations.add(StageObservation(null, afterAmt, ObservationKind.OPEN_AFTER_DUE, isOpenEndedAfter = true))
                }
            }
        }

        // Pass 3: Consolidate explicit FIRST_LATE and FINAL_LATE observations first (highest trust)
        val explicitFirst = observations.firstOrNull { it.kind == ObservationKind.FIRST_LATE }
        if (explicitFirst != null) {
            firstLateDate = explicitFirst.endDate
            firstLateAmount = explicitFirst.amount
        }
        val explicitFinal = observations.firstOrNull { it.kind == ObservationKind.FINAL_LATE }
        if (explicitFinal != null) {
            finalLateDate = explicitFinal.endDate
            finalLateAmount = explicitFinal.amount
        }

        // Pass 4: Consolidate TILL/UPTO ranges chronologically against Original Due Date
        val tillRanges = observations
            .filter { it.kind == ObservationKind.TILL_RANGE && it.endDate != null && it.amount != null }
            .distinctBy { it.endDate to it.amount }
            .sortedBy { it.endDate }

        if (tillRanges.isNotEmpty()) {
            // If Original Due Date wasn't labeled separately, the earliest explicit TILL date may be Original Due Date
            // ONLY if no conflicting date was already captured and the bill has multiple TILL ranges.
            if (originalDueDate == null && tillRanges.size >= 2) {
                originalDueDate = tillRanges.first().endDate
                if (payableWithinDueDate == null) payableWithinDueDate = tillRanges.first().amount
                ambiguityNotes.add("Original Due Date inferred from the earliest 'TILL' range (${originalDueDate}); please confirm.")
            }
            val orig = originalDueDate
            val lateTills = if (orig != null) {
                tillRanges.filter { it.endDate!! > orig }
            } else {
                tillRanges
            }
            if (orig != null) {
                tillRanges.firstOrNull { it.endDate == orig }?.let { origMatch ->
                    if (payableWithinDueDate == null) payableWithinDueDate = origMatch.amount
                }
            }
            lateTills.forEach { range ->
                when {
                    firstLateDate == null && range.endDate != finalLateDate -> {
                        firstLateDate = range.endDate
                        if (firstLateAmount == null) firstLateAmount = range.amount
                    }
                    firstLateDate == range.endDate -> {
                        if (firstLateAmount == null) firstLateAmount = range.amount
                    }
                    finalLateDate == null -> {
                        finalLateDate = range.endDate
                        if (finalLateAmount == null) finalLateAmount = range.amount
                    }
                    finalLateDate == range.endDate -> {
                        if (finalLateAmount == null) finalLateAmount = range.amount
                    }
                }
            }
        }

        // Pass 5: Consolidate AFTER <date> amounts
        observations.filter { it.kind == ObservationKind.AFTER_DATE && it.amount != null }.forEach { obs ->
            val currentFinal = finalLateDate
            val currentFirst = firstLateDate
            when {
                currentFinal != null && obs.endDate != null && obs.endDate >= currentFinal -> {
                    if (afterFinalAmount == null) afterFinalAmount = obs.amount
                }
                currentFirst != null && currentFinal == null && obs.endDate != null && obs.endDate >= currentFirst -> {
                    if (afterFinalAmount == null) afterFinalAmount = obs.amount
                }
                originalDueDate != null && obs.endDate == originalDueDate -> {
                    if (currentFirst == null && currentFinal == null) {
                        afterFinalAmount = obs.amount
                        hasOpenEndedAfterDueDate = true
                    } else if (firstLateAmount == null) {
                        firstLateAmount = obs.amount
                    }
                }
                afterFinalAmount == null -> {
                    afterFinalAmount = obs.amount
                }
            }
        }

        // Pass 6: Consolidate generic "PAYABLE AFTER DUE DATE"
        val openAfter = observations.firstOrNull { it.kind == ObservationKind.OPEN_AFTER_DUE && it.amount != null }
        if (openAfter != null) {
            val currentFirst = firstLateDate
            if (openAfter.endDate != null) {
                if (currentFirst == null) {
                    firstLateDate = openAfter.endDate
                    if (firstLateAmount == null) firstLateAmount = openAfter.amount
                } else if (finalLateDate == null && openAfter.endDate > currentFirst) {
                    finalLateDate = openAfter.endDate
                    if (finalLateAmount == null) finalLateAmount = openAfter.amount
                }
            } else if (currentFirst == null && finalLateDate == null && afterFinalAmount == null) {
                afterFinalAmount = openAfter.amount
                hasOpenEndedAfterDueDate = openAfter.isOpenEndedAfter
            }
        }

        // Pass 7: Explicit L.P. Surcharge computation ONLY if explicitly labeled & no after-due amount was printed
        if (rule.parsingProfile.hasLpSurchargeLine &&
            payableWithinDueDate != null &&
            lpSurcharge != null &&
            lpSurcharge > 0L &&
            firstLateAmount == null &&
            finalLateAmount == null &&
            afterFinalAmount == null &&
            firstLateDate == null &&
            finalLateDate == null
        ) {
            afterFinalAmount = payableWithinDueDate + lpSurcharge
            hasOpenEndedAfterDueDate = true
        }

        // Guard against swapping late dates with original due date
        if (firstLateDate != null && finalLateDate != null && finalLateDate < firstLateDate) {
            ambiguityNotes.add("Printed late-payment dates appeared out of order ($firstLateDate vs $finalLateDate). Please verify.")
        }

        // Never confuse non-payable amounts with payable stage amounts; keep them stored separately!
        return BillPaymentSchedule(
            originalDueDate = originalDueDate,
            firstLatePaymentDate = firstLateDate,
            finalLatePaymentDate = finalLateDate,
            payableWithinDueDate = payableWithinDueDate,
            firstLatePaymentAmount = firstLateAmount,
            finalLatePaymentAmount = finalLateAmount,
            afterFinalDeadlineAmount = afterFinalAmount,
            hasOpenEndedAfterDueDate = hasOpenEndedAfterDueDate,
            billIssueDate = issueDate,
            readingDate = readingDate,
            billMonth = billMonth,
            arrears = arrears,
            previousBalance = previousBalance,
            currentBill = currentBill,
            grandTotal = grandTotal,
            latePaymentSurcharge = lpSurcharge,
            ambiguityNotes = ambiguityNotes.distinct(),
        )
    }

    private data class ThreeColumnSchedule(
        val withinAmt: Long,
        val tillDate: String?,
        val tillAmt: Long?,
        val afterAmt: Long?,
    )

    private fun extractThreeColumnWithinTillAfter(
        lines: List<String>,
        yearHint: Int?,
        monthHint: Int?,
    ): ThreeColumnSchedule? {
        val moneyToken = Regex("""(?:PKR|RS\.?)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?""", RegexOption.IGNORE_CASE)
        val tillDateHeader = Regex("""(?i)\b(?:TILL|UP\s*TO|UPTO)\s+$DATE_OPTIONAL_YEAR_PATTERN""")
        for (i in lines.indices) {
            val line = lines[i]
            val hasWithin = payableWithinRegex.containsMatchIn(line)
            val tillMatch = tillDateHeader.find(line)
            val hasAfter = Regex("""(?i)\bAFTER\s+(?:$DATE_OPTIONAL_YEAR_PATTERN|DUE\s+DATE)""").containsMatchIn(line)
            if (hasWithin && tillMatch != null && hasAfter) {
                val nextLine = lines.getOrNull(i + 1) ?: continue
                if (nonPayableAmountLabelRegex.containsMatchIn(nextLine)) continue
                val amounts = moneyToken.findAll(nextLine)
                    .mapNotNull { parseAmountToken(it.groupValues[1]) }
                    .filter { it >= 10L }
                    .toList()
                if (amounts.size == 3) {
                    val tillDate = parseDateToken(tillMatch.groupValues[1], yearHint, monthHint)
                    return ThreeColumnSchedule(amounts[0], tillDate, amounts[1], amounts[2])
                }
            }
        }
        return null
    }

    private fun extractTwoColumnWithinAfter(lines: List<String>): Pair<Long, Long>? {
        val moneyToken = Regex("""(?:PKR|RS\.?)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?""", RegexOption.IGNORE_CASE)
        for (i in lines.indices) {
            val line = lines[i]
            if (payableWithinRegex.containsMatchIn(line) && payableAfterRegex.containsMatchIn(line)) {
                val nextLine = lines.getOrNull(i + 1) ?: continue
                if (nonPayableAmountLabelRegex.containsMatchIn(nextLine)) continue
                val amounts = moneyToken.findAll(nextLine)
                    .mapNotNull { parseAmountToken(it.groupValues[1]) }
                    .filter { it >= 10L }
                    .toList()
                if (amounts.size == 2) {
                    return amounts[0] to amounts[1]
                }
            }
        }
        return null
    }

    private fun extractStageLineAmount(tail: String, fullLine: String): Long? {
        if (nonPayableAmountLabelRegex.containsMatchIn(fullLine) &&
            !fullLine.contains("PAYABLE", ignoreCase = true) &&
            !fullLine.contains("LATE", ignoreCase = true)
        ) {
            return null
        }
        return extractMoneyAfterLabel(tail, stopAtAfter = false)
    }

    private fun extractMoneyAfterLabel(text: String, stopAtAfter: Boolean): Long? {
        val scoped = if (stopAtAfter) {
            val cut = Regex("""(?i)\b(?:AFTER|LATE\s*PAYMENT|L\.?\s*P\.?\s*SURCHARGE)\b""").find(text)
            if (cut != null) text.substring(0, cut.range.first) else text
        } else {
            text
        }
        // Remove date tokens so day/month/year numbers are NEVER mistaken for PKR amounts!
        val withoutDates = scoped.replace(Regex(DATE_OPTIONAL_YEAR_PATTERN), " ")
        val currencyMatch = Regex("""(?i)(?:PKR|RS\.?|RS)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""").find(withoutDates)
        if (currencyMatch != null) {
            return parseAmountToken(currencyMatch.groupValues[1])?.takeIf { it in 10L..50_000_000L }
        }
        val plainMatch = Regex("""(?:[:\-—–=]\s*|\s+)([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?(?:\s|$)""").find(withoutDates)
        return plainMatch?.groupValues?.get(1)?.let(::parseAmountToken)?.takeIf { it in 10L..50_000_000L }
    }

    private fun lookAheadForStandaloneAmount(lines: List<String>, startIndex: Int): Long? {
        val standalone = Regex("""^\s*(?:PKR|RS\.?|RS)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/\-)?\s*$""", RegexOption.IGNORE_CASE)
        for (offset in 1..2) {
            val next = lines.getOrNull(startIndex + offset) ?: break
            if (nonPayableAmountLabelRegex.containsMatchIn(next)) continue
            if (originalDueLabelRegex.containsMatchIn(next) || firstLateLabelRegex.containsMatchIn(next) || finalLateLabelRegex.containsMatchIn(next)) break
            val m = standalone.find(next) ?: continue
            val amt = parseAmountToken(m.groupValues[1])
            if (amt != null && amt in 10L..50_000_000L) return amt
        }
        return null
    }

    private fun lookAheadForDate(
        lines: List<String>,
        startIndex: Int,
        yearHint: Int?,
        monthHint: Int?,
        stopRegex: Regex,
    ): String? {
        for (offset in 1..2) {
            val next = lines.getOrNull(startIndex + offset) ?: break
            if (stopRegex.containsMatchIn(next)) continue
            val d = parseFirstDateInText(next, yearHint, monthHint)
            if (d != null) return d
        }
        return null
    }

    private fun findLabeledDate(lines: List<String>, label: Regex, yearHint: Int?, monthHint: Int?): String? {
        for (i in lines.indices) {
            val m = label.find(lines[i]) ?: continue
            val tail = lines[i].substring(m.range.last + 1)
            val d = parseFirstDateInText(tail, yearHint, monthHint)
                ?: lines.getOrNull(i + 1)?.let { parseFirstDateInText(it, yearHint, monthHint) }
            if (d != null) return d
        }
        return null
    }

    private fun findLabeledAmount(lines: List<String>, regex: Regex): Long? {
        for (line in lines) {
            val m = regex.find(line) ?: continue
            val amt = parseAmountToken(m.groupValues[1])
            if (amt != null) return amt
        }
        return null
    }

    private fun findBillMonth(lines: List<String>): String? {
        for (line in lines) {
            val m = billMonthRegex.find(line) ?: continue
            return m.groupValues[1].trim().uppercase(Locale.US)
        }
        return null
    }

    internal fun parseFirstDateInText(text: String, yearHint: Int? = null, monthHint: Int? = null): String? {
        Regex(DATE_WITH_YEAR_PATTERN).find(text)?.let { m ->
            parseDateToken(m.groupValues[1], yearHint, monthHint)?.let { return it }
        }
        Regex(DATE_OPTIONAL_YEAR_PATTERN).find(text)?.let { m ->
            parseDateToken(m.groupValues[1], yearHint, monthHint)?.let { return it }
        }
        return null
    }

    internal fun parseAmountToken(raw: String): Long? {
        val cleaned = raw
            .replace(Regex("""(?i)(PKR|RS\.?|RS|/\-)"""), "")
            .replace(",", "")
            .trim()
        val beforeDecimal = cleaned.substringBefore('.')
        val parsed = beforeDecimal.toLongOrNull() ?: return null
        return parsed.takeIf { it in 1L..100_000_000L }
    }

    internal fun parseDateToken(raw: String, yearHint: Int? = null, monthHint: Int? = null): String? {
        val text = raw.trim().replace(",", "").replace("'", " ")
            .replace(Regex("""\s+"""), " ")

        if (isValidDateKeyFormat(text)) {
            val parts = text.split("-").map { it.toIntOrNull() ?: return null }
            return formatValidatedDate(parts[0], parts[1], parts[2])
        }

        // yyyy/MM/dd or yyyy-MM-dd
        Regex("""^([0-9]{4})[\-/]([0-9]{1,2})[\-/]([0-9]{1,2})$""").find(text)?.let { m ->
            return formatValidatedDate(
                m.groupValues[1].toIntOrNull() ?: return null,
                m.groupValues[2].toIntOrNull() ?: return null,
                m.groupValues[3].toIntOrNull() ?: return null,
            )
        }

        // dd MMM yyyy / dd-DEC-26 / dd.Dec.2026 / 25NOV24
        Regex("""^([0-9]{1,2})[\s\-/.]?([A-Za-z]{3,9})[\s\-/.]?([0-9]{2,4})$""").find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return null
            val month = monthMap[m.groupValues[2].uppercase(Locale.US)] ?: return null
            val rawYear = m.groupValues[3].toIntOrNull() ?: return null
            val year = if (rawYear < 100) 2000 + rawYear else rawYear
            return formatValidatedDate(year, month, day)
        }

        // MMM dd yyyy
        Regex("""^([A-Za-z]{3,9})\s+([0-9]{1,2})\s+([0-9]{4})$""").find(text)?.let { m ->
            val month = monthMap[m.groupValues[1].uppercase(Locale.US)] ?: return null
            val day = m.groupValues[2].toIntOrNull() ?: return null
            val year = m.groupValues[3].toIntOrNull() ?: return null
            return formatValidatedDate(year, month, day)
        }

        // dd/MM/yyyy or dd-MM-yy (Pakistan standard day-first)
        Regex("""^([0-9]{1,2})[\-/.]([0-9]{1,2})[\-/.]([0-9]{2,4})$""").find(text)?.let { m ->
            val first = m.groupValues[1].toIntOrNull() ?: return null
            val second = m.groupValues[2].toIntOrNull() ?: return null
            val rawYear = m.groupValues[3].toIntOrNull() ?: return null
            val year = if (rawYear < 100) 2000 + rawYear else rawYear
            val (day, month) = if (first <= 12 && second > 12) second to first else first to second
            return formatValidatedDate(year, month, day)
        }

        // dd MMM (no year) — cross-year aware using yearHint & monthHint!
        Regex("""^([0-9]{1,2})[\s\-/.]([A-Za-z]{3,9})$""").find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return null
            val month = monthMap[m.groupValues[2].uppercase(Locale.US)] ?: return null
            val baseYear = yearHint ?: return null
            val year = if (monthHint != null && monthHint >= 11 && month <= 2) {
                baseYear + 1
            } else {
                baseYear
            }
            return formatValidatedDate(year, month, day)
        }

        return null
    }

    private fun extractYear(dateKey: String?): Int? =
        dateKey?.takeIf { isValidDateKeyFormat(it) }?.substring(0, 4)?.toIntOrNull()

    private fun extractMonth(dateKey: String?): Int? =
        dateKey?.takeIf { isValidDateKeyFormat(it) }?.substring(5, 7)?.toIntOrNull()

    private fun extractYearFromBillMonth(billMonth: String?): Int? {
        if (billMonth.isNullOrBlank()) return null
        val y = Regex("""([0-9]{2,4})$""").find(billMonth)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return if (y < 100) 2000 + y else y
    }

    private fun extractMonthFromBillMonth(billMonth: String?): Int? {
        if (billMonth.isNullOrBlank()) return null
        Regex("""([A-Za-z]{3,9})""").find(billMonth)?.let {
            return monthMap[it.groupValues[1].uppercase(Locale.US)]
        }
        return Regex("""^([0-9]{1,2})""").find(billMonth)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun findAnyFullYear(lines: List<String>): Int? {
        for (line in lines) {
            Regex("""\b(202[0-9]|203[0-5])\b""").find(line)?.let {
                return it.groupValues[1].toIntOrNull()
            }
        }
        return null
    }

    private fun formatValidatedDate(year: Int, month: Int, day: Int): String? {
        if (year !in 2020..2035 || month !in 1..12) return null
        val maxDay = when (month) {
            2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        if (day !in 1..maxDay) return null
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }
}
