package com.example.scanner.utility

import com.example.data.BillCategory

enum class UtilityScanStage(val label: String) {
    OCR("OCR Text"),
    NONE("No match yet"),
}

data class UtilityBillScanResult(
    val identifier: String? = null,
    val identifierConfidence: ScanConfidence = ScanConfidence.LOW,
    /** Selected applicable payable amount for [evaluationDateKey] (Asia/Karachi). */
    val amount: Long? = null,
    /** ALWAYS the original printed Due Date (never replaced by a late-payment date). */
    val dueDateKey: String? = null,
    val schedule: BillPaymentSchedule = BillPaymentSchedule(),
    val paymentStage: PaymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
    val needsManualVerification: Boolean = false,
    val scanConfidence: String = ScanConfidence.LOW.storageKey,
    val evaluationDateKey: String = PakistanClock.todayDateKey(),
    val referenceConflictWarning: String? = null,
    val detectedProviderCode: String? = null,
    val stage: UtilityScanStage = UtilityScanStage.NONE,
    val extractionMethod: BillExtractionMethod = BillExtractionMethod.OCR,
    val consumerIdSeparated: String? = null,
    val billNumberSeparated: String? = null,
    val meterNumberSeparated: String? = null,
    val isLabeledPrintedId: Boolean = false,
    val diagnosticReport: UtilityScanDiagnosticReport? = null,
    val needsOcrFallback: Boolean = false,
    val statusMessage: String = "",
    val warnings: List<String> = emptyList(),
) {
    val selectedPayableAmount: Long? get() = amount
    val originalPayableAmount: Long? get() = schedule.payableWithinDueDate
    val originalDueDate: String? get() = schedule.originalDueDate ?: dueDateKey
    val billMonth: String? get() = schedule.billMonth

    val hasAnyField: Boolean
        get() = !identifier.isNullOrBlank() || amount != null || !originalDueDate.isNullOrBlank() || schedule.hasAnyPayableAmount

    val isComplete: Boolean
        get() = !identifier.isNullOrBlank() && amount != null && !originalDueDate.isNullOrBlank() && !needsManualVerification

    fun detectedFieldNames(identifierLabel: String): List<String> = buildList {
        if (!identifier.isNullOrBlank()) add(identifierLabel)
        if (amount != null) add("Amount")
        if (!originalDueDate.isNullOrBlank()) add("Original Due Date")
    }

    fun missingFieldNames(identifierLabel: String): List<String> = buildList {
        if (identifier.isNullOrBlank()) add(identifierLabel)
        if (amount == null) add("Amount")
        if (originalDueDate.isNullOrBlank()) add("Original Due Date")
    }
}

/**
 * Dedicated OCR & PDF parser for Pakistani Electricity & Gas bills.
 * Completely independent from IMEI barcode parsing. Builds a structured multi-stage
 * payment schedule, protects Reference Numbers from cross-pass corruption,
 * and dynamically selects the payable amount using Pakistan Standard Time (Asia/Karachi).
 */
object UtilityBillParser {

    // Lines that MUST be ignored when looking for Electricity Reference/Account Number
    private val electricityForbiddenIdLabels = Regex(
        """(?i)\b(?:METER\s*(?:NO\.?|NUM|NUMBER|#)|MTR\s*NO|CONSUMER\s*(?:NO\.?|NUM|NUMBER|ID|#)|CUSTOMER\s*(?:ID|CODE)|CUST\.?\s*ID|CNIC|NTN|STRN|PHONE|MOBILE|TEL|CELL|BILL\s*NO|INVOICE|FEEDER|TRANSFORMER|BATCH|TARIFF|SERIAL|SR\.?\s*NO)\b""",
    )

    // Lines that MUST be ignored when looking for Gas Consumer Number
    private val gasForbiddenIdLabels = Regex(
        """(?i)\b(?:METER\s*(?:NO\.?|NUM|NUMBER|#)|MTR\s*NO|CNIC|NTN|STRN|PHONE|MOBILE|TEL|CELL|BILL\s*NO|INVOICE|SERIAL|SR\.?\s*NO|CHALLAN)\b""",
    )

    private val electricityIdLabelRegex = Regex(
        """(?i)\b(?:REF(?:ERENCE)?\s*(?:NO\.?|NUM|NUMBER|#)|REF\s*#|REF\s*:|A/C\s*(?:NO\.?|#)|ACCOUNT\s*(?:NO\.?|NUM|NUMBER|#)|ACC\s*(?:NO\.?|#))\b""",
    )

    private val kElectricIdLabelRegex = Regex(
        """(?i)\b(?:ACCOUNT\s*(?:NO\.?|NUM|NUMBER|#)|A/C\s*(?:NO\.?|#)|CONTRACT\s*(?:ACCOUNT|NO\.?)|CONSUMER\s*NO\.?)\b""",
    )

    private val gasIdLabelRegex = Regex(
        """(?i)\b(?:CONSUMER\s*(?:NO\.?|NUM|NUMBER|#)|CUST(?:OMER)?\s*(?:ACCOUNT|NO\.?|NUMBER)|ACCOUNT\s*(?:NO\.?|NUM|NUMBER|#)|A/C\s*(?:NO\.?|#)|GAS\s*CONSUMER)\b""",
    )

    /**
     * Extract provider-specific identifier AND full multi-stage payment schedule
     * from OCR or digital PDF text. Accepts optional [positionedLines] for multi-column bills.
     */
    fun parseOcrText(
        fullText: String,
        category: BillCategory,
        companyCode: String,
        evaluationDateKeyPkt: String = PakistanClock.todayDateKey(),
        positionedLines: List<OcrPositionedLine> = emptyList(),
        method: BillExtractionMethod = BillExtractionMethod.OCR,
    ): UtilityBillScanResult {
        if (fullText.isBlank()) {
            return UtilityBillScanResult(
                evaluationDateKey = evaluationDateKeyPkt,
                stage = UtilityScanStage.NONE,
                extractionMethod = method,
                needsOcrFallback = true,
                statusMessage = "No readable text found. Hold the camera steady in good light and retry.",
            )
        }

        val detectedProvider = UtilityProviderRegistry.detectProvider(fullText, category)
        val rule = UtilityProviderRegistry.ruleFor(category, companyCode)
        val lines = fullText.lines()
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.isNotEmpty() }

        val warnings = mutableListOf<String>()
        if (detectedProvider != null && !detectedProvider.code.equals(companyCode, ignoreCase = true)) {
            warnings.add("Printed bill appears to be ${detectedProvider.code} (selected: $companyCode). Please verify.")
        }

        val ocrLineCount = maxOf(lines.size, positionedLines.size)

        // Dedicated MEPCO OCR/PDF pipeline
        if (category == BillCategory.ELECTRICITY &&
            (rule.code.equals("MEPCO", ignoreCase = true) ||
                detectedProvider?.code.equals("MEPCO", ignoreCase = true))
        ) {
            val mepco = MepcoBillExtractor.extractMepcoDocument(
                rawLines = lines,
                positionedLines = positionedLines,
                evaluationDateKeyPkt = evaluationDateKeyPkt,
            )
            return buildResult(
                identifier = mepco.referenceNumber,
                identifierConfidence = mepco.referenceConfidence,
                schedule = mepco.schedule,
                detectedProviderCode = detectedProvider?.code ?: "MEPCO",
                rule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, "MEPCO"),
                baseStage = UtilityScanStage.OCR,
                evaluationDateKeyPkt = evaluationDateKeyPkt,
                extraWarnings = (warnings + mepco.parsingErrors + mepco.rejectedReasons).distinct(),
                extractionMethod = method,
                consumerIdSeparated = mepco.consumerId,
                billNumberSeparated = mepco.billNo,
                isLabeledPrintedId = mepco.identifiedLabels.contains("REFERENCE_NO") && mepco.referenceNumber != null,
                diagOcrLineCount = ocrLineCount,
                diagLabels = mepco.identifiedLabels,
                diagValidations = mepco.validationResults,
                diagParsingErrors = mepco.parsingErrors,
                diagRejected = mepco.rejectedReasons,
                diagOcrValues = summarizeOcrValues(mepco.referenceNumber, mepco.schedule),
            )
        }

        // Dedicated SNGPL OCR/PDF pipeline
        if (category == BillCategory.GAS &&
            (rule.code.equals("SNGPL", ignoreCase = true) ||
                detectedProvider?.code.equals("SNGPL", ignoreCase = true))
        ) {
            val sngpl = SngplBillExtractor.extractSngplDocument(
                rawLines = lines,
                positionedLines = positionedLines,
                evaluationDateKeyPkt = evaluationDateKeyPkt,
            )
            return buildResult(
                identifier = sngpl.accountId,
                identifierConfidence = sngpl.accountConfidence,
                schedule = sngpl.schedule,
                detectedProviderCode = detectedProvider?.code ?: "SNGPL",
                rule = UtilityProviderRegistry.ruleFor(BillCategory.GAS, "SNGPL"),
                baseStage = UtilityScanStage.OCR,
                evaluationDateKeyPkt = evaluationDateKeyPkt,
                extraWarnings = (warnings + sngpl.parsingErrors + sngpl.rejectedReasons).distinct(),
                extractionMethod = method,
                billNumberSeparated = sngpl.billId,
                meterNumberSeparated = sngpl.meterNumber,
                isLabeledPrintedId = sngpl.identifiedLabels.contains("ACCOUNT_ID") && sngpl.accountId != null,
                diagOcrLineCount = ocrLineCount,
                diagLabels = sngpl.identifiedLabels,
                diagValidations = sngpl.validationResults,
                diagParsingErrors = sngpl.parsingErrors,
                diagRejected = sngpl.rejectedReasons,
                diagOcrValues = summarizeOcrValues(sngpl.accountId, sngpl.schedule),
            )
        }

        // Standard pipeline for all other Pakistani DISCOs and SSGC
        val (identifier, idConfidence) = extractIdentifierFromOcr(lines, category, rule)
        val fallbackYear = evaluationDateKeyPkt.take(4).toIntOrNull()
        val schedule = BillScheduleExtractor.extractScheduleFromOcr(lines, rule, fallbackYear)

        return buildResult(
            identifier = identifier,
            identifierConfidence = idConfidence,
            schedule = schedule,
            detectedProviderCode = detectedProvider?.code,
            rule = rule,
            baseStage = UtilityScanStage.OCR,
            evaluationDateKeyPkt = evaluationDateKeyPkt,
            extraWarnings = warnings,
            extractionMethod = method,
            isLabeledPrintedId = idConfidence == ScanConfidence.HIGH && identifier != null,
            diagOcrLineCount = ocrLineCount,
            diagLabels = buildList {
                if (identifier != null) add(rule.identifierLabel)
                if (schedule.originalDueDate != null) add("ORIGINAL_DUE_DATE")
                if (schedule.payableWithinDueDate != null) add("PAYABLE_WITHIN_DUE_DATE")
                if (schedule.firstLatePaymentDate != null) add("TILL_DATE")
                if (schedule.afterFinalDeadlineAmount != null) add("AFTER_DEADLINE_AMOUNT")
            },
            diagOcrValues = summarizeOcrValues(identifier, schedule),
        )
    }

    /**
     * Merge two OCR / PDF text extraction passes (e.g., full page render + contrast-enhanced crop).
     * Protects a high-confidence Reference Number from being overwritten by lower-confidence text,
     * flags conflicts explicitly for manual review, and re-evaluates payable amount in PKT.
     */
    fun mergeOcrResults(
        primary: UtilityBillScanResult,
        secondary: UtilityBillScanResult,
        category: BillCategory,
        companyCode: String,
        evaluationDateKeyPkt: String = PakistanClock.todayDateKey(),
    ): UtilityBillScanResult {
        val rule = UtilityProviderRegistry.ruleFor(category, companyCode)

        val pId = primary.identifier?.takeIf { it.isNotBlank() }
        val sId = secondary.identifier?.takeIf { it.isNotBlank() }
        val conflictWarning: String?
        val chosenId: String?
        val chosenIdConf: ScanConfidence

        if (pId != null && sId != null && !pId.equals(sId, ignoreCase = true)) {
            val preferSecondaryLabeled = secondary.isLabeledPrintedId &&
                secondary.identifierConfidence == ScanConfidence.HIGH &&
                primary.identifierConfidence != ScanConfidence.HIGH
            val preferPrimary = !preferSecondaryLabeled &&
                primary.identifierConfidence.ordinal <= secondary.identifierConfidence.ordinal
            if (preferPrimary) {
                chosenId = pId
                chosenIdConf = ScanConfidence.MEDIUM
            } else {
                chosenId = sId
                chosenIdConf = ScanConfidence.MEDIUM
            }
            conflictWarning = "${rule.identifierLabel} mismatch: OCR pass 1 read '$pId', pass 2 read '$sId'. Please verify manually."
        } else if (pId != null) {
            chosenId = pId
            chosenIdConf = primary.identifierConfidence
            conflictWarning = primary.referenceConflictWarning
        } else if (sId != null) {
            chosenId = sId
            chosenIdConf = secondary.identifierConfidence
            conflictWarning = secondary.referenceConflictWarning
        } else {
            chosenId = null
            chosenIdConf = ScanConfidence.LOW
            conflictWarning = null
        }

        val mergedSchedule = if (primary.schedule.hasMultipleStages) {
            primary.schedule.mergeWith(secondary.schedule)
        } else {
            secondary.schedule.mergeWith(primary.schedule)
        }

        val stage = if (primary.hasAnyField || secondary.hasAnyField) {
            UtilityScanStage.OCR
        } else {
            UtilityScanStage.NONE
        }

        val mergedMethod = if (secondary.hasAnyField) secondary.extractionMethod else primary.extractionMethod

        val combinedWarnings = buildList {
            if (conflictWarning != null) add(conflictWarning)
            addAll(primary.warnings)
            addAll(secondary.warnings)
        }.distinct()

        val mergedConsumerId = secondary.consumerIdSeparated ?: primary.consumerIdSeparated
        val mergedBillNo = secondary.billNumberSeparated ?: primary.billNumberSeparated
        val mergedMeterNo = secondary.meterNumberSeparated ?: primary.meterNumberSeparated
        val mergedOcrValues = buildMap {
            putAll(primary.diagnosticReport?.ocrExtractedValues ?: emptyMap())
            putAll(secondary.diagnosticReport?.ocrExtractedValues ?: emptyMap())
        }
        val mergedErrors = ((primary.diagnosticReport?.parsingErrors ?: emptyList()) +
            (secondary.diagnosticReport?.parsingErrors ?: emptyList())).distinct()
        val mergedLabels = ((primary.diagnosticReport?.identifiedLabels ?: emptyList()) +
            (secondary.diagnosticReport?.identifiedLabels ?: emptyList())).distinct()
        val mergedValidations = buildMap {
            putAll(primary.diagnosticReport?.validationResults ?: emptyMap())
            putAll(secondary.diagnosticReport?.validationResults ?: emptyMap())
            if (conflictWarning != null) put("conflict", "MANUAL_REVIEW_REQUIRED")
        }
        val mergedRejected = ((primary.diagnosticReport?.rejectedReasons ?: emptyList()) +
            (secondary.diagnosticReport?.rejectedReasons ?: emptyList()) +
            listOfNotNull(conflictWarning)).distinct()

        return buildResult(
            identifier = chosenId,
            identifierConfidence = chosenIdConf,
            schedule = mergedSchedule,
            detectedProviderCode = primary.detectedProviderCode ?: secondary.detectedProviderCode,
            rule = rule,
            baseStage = stage,
            evaluationDateKeyPkt = evaluationDateKeyPkt,
            extraWarnings = combinedWarnings,
            conflictWarning = conflictWarning,
            extractionMethod = mergedMethod,
            consumerIdSeparated = mergedConsumerId,
            billNumberSeparated = mergedBillNo,
            meterNumberSeparated = mergedMeterNo,
            isLabeledPrintedId = primary.isLabeledPrintedId || secondary.isLabeledPrintedId,
            diagOcrLineCount = maxOf(
                primary.diagnosticReport?.ocrLineCount ?: 0,
                secondary.diagnosticReport?.ocrLineCount ?: 0,
            ),
            diagLabels = mergedLabels,
            diagValidations = mergedValidations,
            diagParsingErrors = mergedErrors,
            diagRejected = mergedRejected,
            diagOcrValues = mergedOcrValues,
        )
    }

    private fun buildResult(
        identifier: String?,
        identifierConfidence: ScanConfidence,
        schedule: BillPaymentSchedule,
        detectedProviderCode: String?,
        rule: UtilityProviderRule,
        baseStage: UtilityScanStage,
        evaluationDateKeyPkt: String,
        extraWarnings: List<String> = emptyList(),
        conflictWarning: String? = null,
        extractionMethod: BillExtractionMethod = BillExtractionMethod.OCR,
        consumerIdSeparated: String? = null,
        billNumberSeparated: String? = null,
        meterNumberSeparated: String? = null,
        isLabeledPrintedId: Boolean = false,
        diagnosticReport: UtilityScanDiagnosticReport? = null,
        diagOcrLineCount: Int = 0,
        diagLabels: List<String> = emptyList(),
        diagValidations: Map<String, String> = emptyMap(),
        diagParsingErrors: List<String> = emptyList(),
        diagRejected: List<String> = emptyList(),
        diagOcrValues: Map<String, String> = emptyMap(),
    ): UtilityBillScanResult {
        val selection = BillPaymentScheduleSelector.selectApplicablePayment(
            schedule = schedule,
            evaluationDateKeyPkt = evaluationDateKeyPkt,
        )

        val allWarnings = (extraWarnings + selection.warnings).distinct()
        val needsVerification = selection.needsManualVerification || conflictWarning != null
        val originalDue = selection.originalDueDate ?: schedule.originalDueDate
        val selectedAmount = selection.selectedPayableAmount

        val confidence = when {
            identifier != null && identifierConfidence == ScanConfidence.HIGH &&
                originalDue != null && selectedAmount != null && !needsVerification -> ScanConfidence.HIGH
            identifier != null && (originalDue != null || selectedAmount != null || schedule.hasAnyPayableAmount) ->
                ScanConfidence.MEDIUM
            else -> ScanConfidence.LOW
        }

        val detected = buildList {
            if (!identifier.isNullOrBlank()) add(rule.identifierLabel)
            if (selectedAmount != null) add("Amount")
            if (!originalDue.isNullOrBlank()) add("Original Due Date")
        }
        val missing = buildList {
            if (identifier.isNullOrBlank()) add(rule.identifierLabel)
            if (selectedAmount == null) add("Amount")
            if (originalDue.isNullOrBlank()) add("Original Due Date")
        }

        val stage = if (detected.isEmpty() && !schedule.hasAnyPayableAmount) {
            UtilityScanStage.NONE
        } else {
            baseStage
        }

        val message = when {
            conflictWarning != null ->
                conflictWarning
            detected.size == 3 && !needsVerification ->
                "Verified via ${stage.label} (${selection.paymentStage.displayLabel}). Original Due Date: $originalDue."
            detected.size == 3 && needsVerification ->
                "${selection.reason} Please review before saving."
            detected.isNotEmpty() && selection.paymentStage == PaymentStage.MANUAL_REVIEW_REQUIRED && schedule.hasAnyPayableAmount ->
                selection.reason
            detected.isNotEmpty() ->
                "${detected.joinToString(" and ")} detected. Please enter ${missing.joinToString(" and ")} manually."
            else ->
                "Could not detect ${rule.identifierLabel}, Amount, or Original Due Date yet. Hold steady in good light or enter manually."
        }

        val report = diagnosticReport ?: buildDiagnosticReport(
            provider = detectedProviderCode ?: rule.code,
            method = extractionMethod,
            ocrLineCount = diagOcrLineCount,
            identifiedLabels = diagLabels,
            extractedId = identifier,
            separateIds = buildMap {
                consumerIdSeparated?.let { put("consumerId", it) }
                billNumberSeparated?.let { put("billNo", it) }
                meterNumberSeparated?.let { put("meterNumber", it) }
            },
            schedule = schedule,
            ocrExtractedValues = diagOcrValues,
            finalSelectedAmount = selectedAmount,
            selectedPaymentDate = evaluationDateKeyPkt,
            selectedStage = selection.paymentStage.displayLabel,
            parsingErrors = diagParsingErrors,
            validations = diagValidations,
            rejected = (diagRejected + selection.warnings).distinct(),
        )

        return UtilityBillScanResult(
            identifier = identifier,
            identifierConfidence = identifierConfidence,
            amount = selectedAmount,
            dueDateKey = originalDue,
            schedule = schedule,
            paymentStage = selection.paymentStage,
            needsManualVerification = needsVerification,
            scanConfidence = confidence.storageKey,
            evaluationDateKey = evaluationDateKeyPkt,
            referenceConflictWarning = conflictWarning,
            detectedProviderCode = detectedProviderCode,
            stage = stage,
            extractionMethod = extractionMethod,
            consumerIdSeparated = consumerIdSeparated,
            billNumberSeparated = billNumberSeparated,
            meterNumberSeparated = meterNumberSeparated,
            isLabeledPrintedId = isLabeledPrintedId,
            diagnosticReport = report,
            needsOcrFallback = missing.isNotEmpty() || needsVerification,
            statusMessage = message,
            warnings = allWarnings,
        )
    }

    private fun summarizeOcrValues(identifier: String?, schedule: BillPaymentSchedule): Map<String, String> = buildMap {
        identifier?.let { put("id", it) }
        schedule.billMonth?.let { put("billMonth", it) }
        schedule.originalDueDate?.let { put("dueDate", it) }
        schedule.firstLatePaymentDate?.let { put("tillDate", it) }
        schedule.payableWithinDueDate?.let { put("withinDue", "Rs. $it") }
        schedule.firstLatePaymentAmount?.let { put("tillAmount", "Rs. $it") }
        schedule.afterFinalDeadlineAmount?.let { put("afterTill", "Rs. $it") }
        schedule.currentBill?.let { put("currentBill", "Rs. $it") }
        schedule.arrears?.let { put("arrears", "Rs. $it") }
        schedule.latePaymentSurcharge?.let { put("lpSurcharge", "Rs. $it") }
    }

    private fun buildDiagnosticReport(
        provider: String,
        method: BillExtractionMethod,
        ocrLineCount: Int,
        identifiedLabels: List<String>,
        extractedId: String?,
        separateIds: Map<String, String>,
        schedule: BillPaymentSchedule,
        validations: Map<String, String>,
        rejected: List<String>,
        ocrExtractedValues: Map<String, String> = emptyMap(),
        finalSelectedAmount: Long? = null,
        selectedPaymentDate: String = "",
        selectedStage: String = "",
        parsingErrors: List<String> = emptyList(),
    ): UtilityScanDiagnosticReport {
        val report = UtilityScanDiagnosticReport(
            provider = provider,
            method = method,
            ocrLineCount = ocrLineCount,
            identifiedLabels = identifiedLabels,
            extractedIdentifier = extractedId,
            separateIds = separateIds,
            extractedDates = buildMap {
                schedule.originalDueDate?.let { put("dueDate", it) }
                schedule.firstLatePaymentDate?.let { put("tillDate", it) }
                schedule.finalLatePaymentDate?.let { put("finalLateDate", it) }
            },
            extractedAmounts = buildMap {
                schedule.payableWithinDueDate?.let { put("withinDueDate", it) }
                schedule.firstLatePaymentAmount?.let { put("tillDateAmount", it) }
                schedule.finalLatePaymentAmount?.let { put("finalLateAmount", it) }
                schedule.afterFinalDeadlineAmount?.let { put("afterTillDateAmount", it) }
                schedule.currentBill?.let { put("currentBill", it) }
                schedule.arrears?.let { put("arrears", it) }
                schedule.latePaymentSurcharge?.let { put("lpSurcharge", it) }
            },
            ocrExtractedValues = ocrExtractedValues,
            finalSelectedAmount = finalSelectedAmount,
            selectedPaymentDate = selectedPaymentDate,
            selectedStage = selectedStage,
            parsingErrors = parsingErrors.map(UtilityScanDiagnostics::redactPii),
            validationResults = validations,
            rejectedReasons = rejected.map(UtilityScanDiagnostics::redactPii),
        )
        UtilityScanDiagnostics.lastReport = report
        return report
    }

    private fun extractIdentifierFromOcr(
        lines: List<String>,
        category: BillCategory,
        rule: UtilityProviderRule,
    ): Pair<String?, ScanConfidence> {
        val labelRegex = when {
            category == BillCategory.GAS -> gasIdLabelRegex
            rule.code.equals("K-Electric", ignoreCase = true) -> kElectricIdLabelRegex
            else -> electricityIdLabelRegex
        }
        val forbiddenRegex = if (category == BillCategory.GAS) gasForbiddenIdLabels else electricityForbiddenIdLabels
        val tokenRegex = if (rule.allowsUrSuffix) {
            Regex("""([0-9OoIl][0-9OoIl\s\-]{7,24}[0-9OoIl]\s*[URur]?)""")
        } else {
            Regex("""([0-9OoIl][0-9OoIl\s\-]{7,18}[0-9OoIl])""")
        }

        // Pass 1: Strong label-anchored extraction (HIGH confidence)
        for (i in lines.indices) {
            val line = lines[i]
            val match = labelRegex.find(line) ?: continue
            if (forbiddenRegex.containsMatchIn(line) &&
                !line.contains("REFERENCE", ignoreCase = true) &&
                !line.contains("REF ", ignoreCase = true)
            ) {
                if (category == BillCategory.ELECTRICITY && !rule.code.equals("K-Electric", ignoreCase = true)) continue
            }

            val sameLineAfter = line.substring(match.range.last + 1)
            tokenRegex.findAll(sameLineAfter).forEach { tm ->
                val cleaned = fixOcrDigitsInToken(tm.groupValues[1], rule.allowsUrSuffix)
                val valid = sanitizeIdentifierForRule(cleaned, rule)
                if (valid != null) return valid to ScanConfidence.HIGH
            }

            for (offset in 1..2) {
                val nextLine = lines.getOrNull(i + offset) ?: break
                if (forbiddenRegex.containsMatchIn(nextLine)) continue
                tokenRegex.findAll(nextLine).forEach { tm ->
                    val cleaned = fixOcrDigitsInToken(tm.groupValues[1], rule.allowsUrSuffix)
                    val valid = sanitizeIdentifierForRule(cleaned, rule)
                    if (valid != null) return valid to ScanConfidence.HIGH
                }
            }
        }

        // Pass 2: Unlabeled strict pattern fallback ONLY for unmistakable spaced PITC/AJKED formats (MEDIUM confidence)
        val filteredText = lines.filterNot { forbiddenRegex.containsMatchIn(it) }.joinToString("\n")
        if (category == BillCategory.ELECTRICITY) {
            if (rule.code.equals("AJKED", ignoreCase = true)) {
                val ajk = Regex("""(?<!\d)([0-9]{18})(?!\d)""").find(filteredText)
                if (ajk != null) return ajk.groupValues[1] to ScanConfidence.MEDIUM
            } else if (!rule.code.equals("K-Electric", ignoreCase = true)) {
                val pitc = Regex("""(?<!\d)([0-9]{2}[\s\-][0-9]{5}[\s\-][0-9]{7}(?:[\s\-]?[URur])?)(?![\dA-Za-z])""").find(filteredText)
                if (pitc != null) {
                    return UtilityProviderRegistry.normalizeIdentifier(pitc.groupValues[1], true) to ScanConfidence.MEDIUM
                }
            }
        }
        return null to ScanConfidence.LOW
    }

    private fun sanitizeIdentifierForRule(raw: String, rule: UtilityProviderRule): String? {
        val normalized = UtilityProviderRegistry.normalizeIdentifier(raw, rule.allowsUrSuffix)
        val digits = UtilityProviderRegistry.digitsOnlyOf(normalized)
        return normalized.takeIf { digits.length in rule.minDigits..rule.maxDigits }
    }

    private fun fixOcrDigitsInToken(raw: String, allowsUrSuffix: Boolean): String {
        val trimmed = raw.trim()
        val tailChar = if (allowsUrSuffix && trimmed.isNotEmpty() &&
            (trimmed.last().uppercaseChar() == 'U' || trimmed.last().uppercaseChar() == 'R')
        ) {
            trimmed.last().uppercaseChar().toString()
        } else {
            ""
        }
        val body = if (tailChar.isNotEmpty()) trimmed.dropLast(1) else trimmed
        val fixedBody = buildString {
            body.forEach { ch ->
                when (ch) {
                    'O', 'o' -> append('0')
                    'I', 'l' -> append('1')
                    else -> append(ch)
                }
            }
        }
        return fixedBody + tailChar
    }

    internal fun parseAmountToken(raw: String): Long? = BillScheduleExtractor.parseAmountToken(raw)

    internal fun parseDateToken(raw: String): String? = BillScheduleExtractor.parseDateToken(raw)
}
