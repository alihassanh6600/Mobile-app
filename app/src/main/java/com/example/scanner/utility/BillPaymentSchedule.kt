package com.example.scanner.utility

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Payment stages for Pakistani Electricity and Gas bills.
 * Always keeps [BillPaymentSchedule.originalDueDate] unchanged;
 * only [SelectedPaymentResult.selectedPayableAmount] and [paymentStage] change by date.
 */
enum class PaymentStage(val storageKey: String, val displayLabel: String) {
    WITHIN_DUE_DATE("WITHIN_DUE_DATE", "Within Due Date"),
    FIRST_LATE_STAGE("FIRST_LATE_STAGE", "First Late Payment Stage"),
    FINAL_LATE_STAGE("FINAL_LATE_STAGE", "Final Late Payment Stage"),
    AFTER_FINAL_DEADLINE("AFTER_FINAL_DEADLINE", "After Final Deadline"),
    MANUAL_REVIEW_REQUIRED("MANUAL_REVIEW_REQUIRED", "Manual Verification Required"),
    ;

    companion object {
        fun fromStorageKey(raw: String): PaymentStage =
            entries.firstOrNull { it.storageKey.equals(raw.trim(), ignoreCase = true) }
                ?: MANUAL_REVIEW_REQUIRED
    }
}

enum class ScanConfidence(val storageKey: String) {
    HIGH("HIGH"),
    MEDIUM("MEDIUM"),
    LOW("LOW"),
    MANUAL("MANUAL"),
}

/** Provides current calendar date in Pakistan Standard Time (Asia/Karachi, UTC+5). */
object PakistanClock {
    private const val PKT_ZONE_ID = "Asia/Karachi"

    fun todayDateKey(now: Date = Date()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone(PKT_ZONE_ID)
        return sdf.format(now)
    }
}

/**
 * Structured representation of a utility bill's full payment schedule and non-payable metadata.
 * Non-payable dates/amounts (issue date, reading date, arrears, previous balance, etc.) are
 * stored separately so they can never be confused with the original due date or payable amount.
 */
data class BillPaymentSchedule(
    val originalDueDate: String? = null,
    val firstLatePaymentDate: String? = null,
    val finalLatePaymentDate: String? = null,
    val payableWithinDueDate: Long? = null,
    val firstLatePaymentAmount: Long? = null,
    val finalLatePaymentAmount: Long? = null,
    val afterFinalDeadlineAmount: Long? = null,
    /**
     * True when the bill explicitly prints an open-ended "Payable After Due Date" amount
     * without specifying a closing "TILL <date>" expiry for that late amount.
     */
    val hasOpenEndedAfterDueDate: Boolean = false,
    val billIssueDate: String? = null,
    val readingDate: String? = null,
    val billMonth: String? = null,
    val arrears: Long? = null,
    val previousBalance: Long? = null,
    val currentBill: Long? = null,
    val grandTotal: Long? = null,
    val latePaymentSurcharge: Long? = null,
    /** Set when an OCR or barcode ambiguity requires explicit user verification. */
    val ambiguityNotes: List<String> = emptyList(),
) {
    val hasAnyDate: Boolean
        get() = !originalDueDate.isNullOrBlank() ||
            !firstLatePaymentDate.isNullOrBlank() ||
            !finalLatePaymentDate.isNullOrBlank()

    val hasAnyPayableAmount: Boolean
        get() = payableWithinDueDate != null ||
            firstLatePaymentAmount != null ||
            finalLatePaymentAmount != null ||
            afterFinalDeadlineAmount != null

    val hasMultipleStages: Boolean
        get() = !firstLatePaymentDate.isNullOrBlank() ||
            !finalLatePaymentDate.isNullOrBlank() ||
            firstLatePaymentAmount != null ||
            finalLatePaymentAmount != null ||
            afterFinalDeadlineAmount != null

    /** Merges two schedules preferring explicit non-null values from [primary], filling gaps from [secondary]. */
    fun mergeWith(secondary: BillPaymentSchedule): BillPaymentSchedule = BillPaymentSchedule(
        originalDueDate = originalDueDate?.takeIf { it.isNotBlank() } ?: secondary.originalDueDate?.takeIf { it.isNotBlank() },
        firstLatePaymentDate = firstLatePaymentDate?.takeIf { it.isNotBlank() } ?: secondary.firstLatePaymentDate?.takeIf { it.isNotBlank() },
        finalLatePaymentDate = finalLatePaymentDate?.takeIf { it.isNotBlank() } ?: secondary.finalLatePaymentDate?.takeIf { it.isNotBlank() },
        payableWithinDueDate = payableWithinDueDate ?: secondary.payableWithinDueDate,
        firstLatePaymentAmount = firstLatePaymentAmount ?: secondary.firstLatePaymentAmount,
        finalLatePaymentAmount = finalLatePaymentAmount ?: secondary.finalLatePaymentAmount,
        afterFinalDeadlineAmount = afterFinalDeadlineAmount ?: secondary.afterFinalDeadlineAmount,
        hasOpenEndedAfterDueDate = hasOpenEndedAfterDueDate || secondary.hasOpenEndedAfterDueDate,
        billIssueDate = billIssueDate?.takeIf { it.isNotBlank() } ?: secondary.billIssueDate?.takeIf { it.isNotBlank() },
        readingDate = readingDate?.takeIf { it.isNotBlank() } ?: secondary.readingDate?.takeIf { it.isNotBlank() },
        billMonth = billMonth?.takeIf { it.isNotBlank() } ?: secondary.billMonth?.takeIf { it.isNotBlank() },
        arrears = arrears ?: secondary.arrears,
        previousBalance = previousBalance ?: secondary.previousBalance,
        currentBill = currentBill ?: secondary.currentBill,
        grandTotal = grandTotal ?: secondary.grandTotal,
        latePaymentSurcharge = latePaymentSurcharge ?: secondary.latePaymentSurcharge,
        ambiguityNotes = (ambiguityNotes + secondary.ambiguityNotes).distinct(),
    )
}

data class SelectedPaymentResult(
    val originalDueDate: String?,
    val selectedPayableAmount: Long?,
    val paymentStage: PaymentStage,
    val needsManualVerification: Boolean,
    val reason: String,
    val warnings: List<String> = emptyList(),
)

/**
 * Deterministic date-based payment selector evaluated against Pakistan Standard Time (Asia/Karachi).
 *
 * Guarantees:
 * - Never changes or replaces [BillPaymentSchedule.originalDueDate].
 * - Never chooses the largest or smallest amount by assumption.
 * - Never guesses a missing or expired stage amount; flags [PaymentStage.MANUAL_REVIEW_REQUIRED].
 */
object BillPaymentScheduleSelector {

    fun selectApplicablePayment(
        schedule: BillPaymentSchedule,
        evaluationDateKeyPkt: String = PakistanClock.todayDateKey(),
    ): SelectedPaymentResult {
        val warnings = mutableListOf<String>()
        warnings.addAll(schedule.ambiguityNotes)

        val origDate = schedule.originalDueDate?.takeIf { it.isNotBlank() }
        val firstDate = schedule.firstLatePaymentDate?.takeIf { it.isNotBlank() }
        val finalDate = schedule.finalLatePaymentDate?.takeIf { it.isNotBlank() }

        // Check chronological integrity without silently reordering originalDueDate!
        if (origDate != null && firstDate != null && firstDate < origDate) {
            warnings.add("First late payment date ($firstDate) is earlier than Original Due Date ($origDate). Please verify.")
        }
        if (origDate != null && finalDate != null && finalDate < origDate) {
            warnings.add("Final late payment date ($finalDate) is earlier than Original Due Date ($origDate). Please verify.")
        }
        if (firstDate != null && finalDate != null && finalDate < firstDate) {
            warnings.add("Final late payment date ($finalDate) is earlier than First late payment date ($firstDate). Please verify.")
        }

        val hasChronologyError =
            (origDate != null && firstDate != null && firstDate < origDate) ||
                (origDate != null && finalDate != null && finalDate < origDate) ||
                (firstDate != null && finalDate != null && finalDate < firstDate)

        if (hasChronologyError) {
            return SelectedPaymentResult(
                originalDueDate = origDate,
                selectedPayableAmount = null,
                paymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
                needsManualVerification = true,
                reason = "Conflicting payment dates detected. Please verify the printed payment schedule manually.",
                warnings = warnings.distinct(),
            )
        }

        // Cannot safely evaluate payment stage without the Original Due Date
        if (origDate == null) {
            return SelectedPaymentResult(
                originalDueDate = null,
                selectedPayableAmount = null,
                paymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
                needsManualVerification = true,
                reason = if (schedule.hasAnyPayableAmount) {
                    "Original Due Date was not verified. Please confirm the Original Due Date and applicable Amount manually."
                } else {
                    "Payment schedule not found. Please enter Original Due Date and Amount manually."
                },
                warnings = warnings.distinct(),
            )
        }

        // Stage 0: Before or on Original Due Date
        if (evaluationDateKeyPkt <= origDate) {
            val amt = schedule.payableWithinDueDate
            return if (amt != null && amt > 0L) {
                SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = amt,
                    paymentStage = PaymentStage.WITHIN_DUE_DATE,
                    needsManualVerification = warnings.isNotEmpty(),
                    reason = "Today ($evaluationDateKeyPkt PKT) is on or before Original Due Date ($origDate): Payable Within Due Date applies.",
                    warnings = warnings.distinct(),
                )
            } else {
                SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = null,
                    paymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
                    needsManualVerification = true,
                    reason = "Original Due Date ($origDate) detected, but Payable Within Due Date amount is missing. Please verify manually.",
                    warnings = warnings.distinct(),
                )
            }
        }

        // Stage 1: After Original Due Date, up to First Late Payment Date (inclusive)
        if (firstDate != null && evaluationDateKeyPkt <= firstDate) {
            val amt = schedule.firstLatePaymentAmount
            return if (amt != null && amt > 0L) {
                SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = amt,
                    paymentStage = PaymentStage.FIRST_LATE_STAGE,
                    needsManualVerification = warnings.isNotEmpty(),
                    reason = "Original Due Date ($origDate) passed. Today ($evaluationDateKeyPkt PKT) is within First Late Payment deadline ($firstDate).",
                    warnings = warnings.distinct(),
                )
            } else {
                SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = null,
                    paymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
                    needsManualVerification = true,
                    reason = "Bill is in First Late Payment Stage ($origDate → $firstDate), but that stage's amount was not detected.",
                    warnings = warnings.distinct(),
                )
            }
        }

        // Stage 2: After First Late Payment Date (or Original Due Date if no first date), up to Final Late Payment Date (inclusive)
        if (finalDate != null && evaluationDateKeyPkt <= finalDate) {
            val amt = schedule.finalLatePaymentAmount
            return if (amt != null && amt > 0L) {
                SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = amt,
                    paymentStage = PaymentStage.FINAL_LATE_STAGE,
                    needsManualVerification = warnings.isNotEmpty(),
                    reason = "Today ($evaluationDateKeyPkt PKT) is within Final Late Payment deadline ($finalDate). Original Due Date remains $origDate.",
                    warnings = warnings.distinct(),
                )
            } else {
                SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = null,
                    paymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
                    needsManualVerification = true,
                    reason = "Bill is in Final Late Payment Stage (till $finalDate), but that stage's amount was not detected.",
                    warnings = warnings.distinct(),
                )
            }
        }

        // Stage 3: Strictly AFTER all printed late-payment deadlines (or after Original Due Date for 2-stage bills)
        if (schedule.afterFinalDeadlineAmount != null && schedule.afterFinalDeadlineAmount > 0L) {
            val refDeadline = finalDate ?: firstDate ?: origDate
            return SelectedPaymentResult(
                originalDueDate = origDate,
                selectedPayableAmount = schedule.afterFinalDeadlineAmount,
                paymentStage = PaymentStage.AFTER_FINAL_DEADLINE,
                needsManualVerification = warnings.isNotEmpty(),
                reason = "Final deadline ($refDeadline) passed. Applying explicitly printed After-Deadline amount (Original Due Date: $origDate).",
                warnings = warnings.distinct(),
            )
        }

        // Standard 2-stage Pakistani bill with open-ended "Payable After Due Date" (no closing "TILL" expiry!)
        if (firstDate == null && finalDate == null && schedule.hasOpenEndedAfterDueDate) {
            val openAfter = schedule.firstLatePaymentAmount ?: schedule.finalLatePaymentAmount
            if (openAfter != null && openAfter > 0L) {
                return SelectedPaymentResult(
                    originalDueDate = origDate,
                    selectedPayableAmount = openAfter,
                    paymentStage = PaymentStage.AFTER_FINAL_DEADLINE,
                    needsManualVerification = warnings.isNotEmpty(),
                    reason = "Original Due Date ($origDate) passed. Applying printed Payable After Due Date amount.",
                    warnings = warnings.distinct(),
                )
            }
        }

        // If a bill had a closing TILL deadline (e.g., Till 30 Dec: Rs. 390) and today is AFTER 30 Dec
        // with NO explicit "After 30 Dec" amount printed -> NEVER silently assume Rs. 390!
        val lastDeadline = finalDate ?: firstDate ?: origDate
        return SelectedPaymentResult(
            originalDueDate = origDate,
            selectedPayableAmount = null,
            paymentStage = PaymentStage.MANUAL_REVIEW_REQUIRED,
            needsManualVerification = true,
            reason = "Bill deadline ($lastDeadline) has passed and no explicit amount after $lastDeadline is printed. Please verify manually (Original Due Date: $origDate).",
            warnings = warnings.distinct(),
        )
    }
}
