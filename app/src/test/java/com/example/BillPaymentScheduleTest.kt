package com.example

import com.example.data.BillCategory
import com.example.scanner.utility.BillPaymentSchedule
import com.example.scanner.utility.BillPaymentScheduleSelector
import com.example.scanner.utility.PakistanClock
import com.example.scanner.utility.PaymentStage
import com.example.scanner.utility.UtilityBillParser
import com.example.scanner.utility.UtilityScanStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class BillPaymentScheduleTest {

    // -------------------------------------------------------------------------
    // 1. Exact 3-stage schedule from specification:
    //    Original Due Date: 20 Dec 2026 -> Rs. 300
    //    First Late Payment: 25 Dec 2026 -> Rs. 350
    //    Final Late Payment: 30 Dec 2026 -> Rs. 390
    //    After 30 Dec 2026: Rs. 420 (explicitly printed)
    // -------------------------------------------------------------------------

    private val threeStageBillText = """
        LESCO
        Bill Month: DEC 2026
        Issue Date: 05-12-26
        Reading Date: 03/12/2026
        Reference No: 09 12345 6789012 U
        Arrears: Rs. 150
        Previous Balance: Rs. 120
        Current Bill: Rs. 180
        Grand Total: Rs. 500
        Original Due Date: 20 Dec 26 — Rs. 300
        First Late Payment Date: 25 Dec 26 — Rs. 350
        Final Late Payment Date: 30 Dec 26 — Rs. 390
        After 30 Dec 26: Rs. 420
    """.trimIndent()

    @Test
    fun threeStageBill_beforeAndOnOriginalDueDate_selectsOriginalAmountAndKeepsOriginalDueDate() {
        for (today in listOf("2026-12-10", "2026-12-19", "2026-12-20")) {
            val res = UtilityBillParser.parseOcrText(
                fullText = threeStageBillText,
                category = BillCategory.ELECTRICITY,
                companyCode = "LESCO",
                evaluationDateKeyPkt = today,
            )
            assertEquals("[$today] identifier", "09123456789012U", res.identifier)
            assertEquals("[$today] billMonth", "DEC 2026", res.billMonth)
            assertEquals("[$today] originalDueDate MUST remain 20 Dec", "2026-12-20", res.originalDueDate)
            assertEquals("[$today] dueDateKey MUST remain 20 Dec", "2026-12-20", res.dueDateKey)
            assertEquals("[$today] firstLatePaymentDate", "2026-12-25", res.schedule.firstLatePaymentDate)
            assertEquals("[$today] finalLatePaymentDate", "2026-12-30", res.schedule.finalLatePaymentDate)
            assertEquals("[$today] payableWithinDueDate", 300L, res.schedule.payableWithinDueDate)
            assertEquals("[$today] firstLatePaymentAmount", 350L, res.schedule.firstLatePaymentAmount)
            assertEquals("[$today] finalLatePaymentAmount", 390L, res.schedule.finalLatePaymentAmount)
            assertEquals("[$today] selectedPayableAmount", 300L, res.selectedPayableAmount)
            assertEquals("[$today] paymentStage", PaymentStage.WITHIN_DUE_DATE, res.paymentStage)
            assertFalse("[$today] should not require manual verification", res.needsManualVerification)
            // Non-payable metadata separated cleanly
            assertEquals("2026-12-05", res.schedule.billIssueDate)
            assertEquals("2026-12-03", res.schedule.readingDate)
            assertEquals(150L, res.schedule.arrears)
            assertEquals(120L, res.schedule.previousBalance)
            assertEquals(180L, res.schedule.currentBill)
            assertEquals(500L, res.schedule.grandTotal)
        }
    }

    @Test
    fun threeStageBill_afterOriginalDueDate_selectsFirstLateAmountWithoutChangingDueDate() {
        for (today in listOf("2026-12-21", "2026-12-24", "2026-12-25")) {
            val res = UtilityBillParser.parseOcrText(
                fullText = threeStageBillText,
                category = BillCategory.ELECTRICITY,
                companyCode = "LESCO",
                evaluationDateKeyPkt = today,
            )
            assertEquals("[$today] originalDueDate MUST remain 20 Dec", "2026-12-20", res.originalDueDate)
            assertEquals("[$today] selectedPayableAmount", 350L, res.selectedPayableAmount)
            assertEquals("[$today] paymentStage", PaymentStage.FIRST_LATE_STAGE, res.paymentStage)
        }
    }

    @Test
    fun threeStageBill_afterFirstLateDeadline_selectsFinalLateAmountWithoutChangingDueDate() {
        for (today in listOf("2026-12-26", "2026-12-27", "2026-12-30")) {
            val res = UtilityBillParser.parseOcrText(
                fullText = threeStageBillText,
                category = BillCategory.ELECTRICITY,
                companyCode = "LESCO",
                evaluationDateKeyPkt = today,
            )
            assertEquals("[$today] originalDueDate MUST remain 20 Dec", "2026-12-20", res.originalDueDate)
            assertEquals("[$today] selectedPayableAmount", 390L, res.selectedPayableAmount)
            assertEquals("[$today] paymentStage", PaymentStage.FINAL_LATE_STAGE, res.paymentStage)
        }
    }

    @Test
    fun threeStageBill_afterFinalDeadline_selectsExplicitAfterDeadlineAmount() {
        val res = UtilityBillParser.parseOcrText(
            fullText = threeStageBillText,
            category = BillCategory.ELECTRICITY,
            companyCode = "LESCO",
            evaluationDateKeyPkt = "2026-12-31",
        )
        assertEquals("2026-12-20", res.originalDueDate)
        assertEquals(420L, res.selectedPayableAmount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, res.paymentStage)
    }

    @Test
    fun threeStageBill_afterFinalDeadlineWithoutExplicitAfterAmount_requiresManualVerification() {
        val noAfterPrinted = """
            FESCO
            Reference No: 08 12345 6789012 U
            Due Date: 20 Dec 2026
            Payable Within Due Date: Rs. 300
            Till 25 Dec 2026: Rs. 350
            Till 30 Dec 2026: Rs. 390
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(noAfterPrinted, BillCategory.ELECTRICITY, "FESCO", "2027-01-02")
        assertEquals("2026-12-20", res.originalDueDate)
        assertEquals(300L, res.schedule.payableWithinDueDate)
        assertEquals(350L, res.schedule.firstLatePaymentAmount)
        assertEquals(390L, res.schedule.finalLatePaymentAmount)
        assertNull("Must NOT silently guess an amount after 30 Dec", res.selectedPayableAmount)
        assertEquals(PaymentStage.MANUAL_REVIEW_REQUIRED, res.paymentStage)
        assertTrue(res.needsManualVerification)
    }

    // -------------------------------------------------------------------------
    // 2. Two-stage bill (one original due date + one late payment date / open-ended)
    // -------------------------------------------------------------------------

    @Test
    fun twoStageOpenEndedDisco_twoColumnSlip_switchesOnDueDate() {
        val pitcSlip = """
            MEPCO
            Issue Date: 05/12/2026
            Reference No: 15 12345 6789012 R
            Due Date: 20/12/2026
            PAYABLE WITHIN DUE DATE    PAYABLE AFTER DUE DATE
            Rs. 4,500                  Rs. 4,950
        """.trimIndent()

        val before = UtilityBillParser.parseOcrText(pitcSlip, BillCategory.ELECTRICITY, "MEPCO", "2026-12-20")
        assertEquals("2026-12-20", before.originalDueDate)
        assertEquals(4500L, before.selectedPayableAmount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, before.paymentStage)

        val after = UtilityBillParser.parseOcrText(pitcSlip, BillCategory.ELECTRICITY, "MEPCO", "2026-12-22")
        assertEquals("2026-12-20", after.originalDueDate)
        assertEquals(4950L, after.selectedPayableAmount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, after.paymentStage)
    }

    @Test
    fun twoStageBillWithSingleLateDeadline_selectsFirstLateThenFlagsAfterExpiry() {
        val bill = """
            IESCO
            Ref No: 01 23456 7890123 U
            Due Date: 20-12-26
            Payable Within Due Date: Rs. 1,000
            1st Late Payment Date: 27-12-26 — Rs. 1,150
        """.trimIndent()

        val onDue = UtilityBillParser.parseOcrText(bill, BillCategory.ELECTRICITY, "IESCO", "2026-12-20")
        assertEquals(1000L, onDue.selectedPayableAmount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, onDue.paymentStage)

        val late = UtilityBillParser.parseOcrText(bill, BillCategory.ELECTRICITY, "IESCO", "2026-12-24")
        assertEquals("2026-12-20", late.originalDueDate)
        assertEquals(1150L, late.selectedPayableAmount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, late.paymentStage)

        val expired = UtilityBillParser.parseOcrText(bill, BillCategory.ELECTRICITY, "IESCO", "2026-12-28")
        assertEquals("2026-12-20", expired.originalDueDate)
        assertNull(expired.selectedPayableAmount)
        assertEquals(PaymentStage.MANUAL_REVIEW_REQUIRED, expired.paymentStage)
        assertTrue(expired.needsManualVerification)
    }

    // -------------------------------------------------------------------------
    // 3. Cross-year date ranges (DEC 2026 -> JAN 2027) & TILL / AFTER keywords
    // -------------------------------------------------------------------------

    @Test
    fun tillAndAfterRangesAcrossYearBoundary_parseCorrectYear() {
        val slip = """
            GEPCO
            Bill Month: DEC 2026
            Reference No: 04 98765 4321098 U
            Due Date: 28 DEC
            Till 28 Dec: Rs. 2,000
            From 29 Dec Till 05 Jan: Rs. 2,200
            Till 12 Jan: Rs. 2,400
            After 12 Jan: Rs. 2,600
        """.trimIndent()

        val onOrig = UtilityBillParser.parseOcrText(slip, BillCategory.ELECTRICITY, "GEPCO", "2026-12-28")
        assertEquals("2026-12-28", onOrig.originalDueDate)
        assertEquals("2027-01-05", onOrig.schedule.firstLatePaymentDate)
        assertEquals("2027-01-12", onOrig.schedule.finalLatePaymentDate)
        assertEquals(2000L, onOrig.selectedPayableAmount)

        val jan2 = UtilityBillParser.parseOcrText(slip, BillCategory.ELECTRICITY, "GEPCO", "2027-01-02")
        assertEquals("2026-12-28", jan2.originalDueDate)
        assertEquals(2200L, jan2.selectedPayableAmount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, jan2.paymentStage)

        val jan10 = UtilityBillParser.parseOcrText(slip, BillCategory.ELECTRICITY, "GEPCO", "2027-01-10")
        assertEquals("2026-12-28", jan10.originalDueDate)
        assertEquals(2400L, jan10.selectedPayableAmount)
        assertEquals(PaymentStage.FINAL_LATE_STAGE, jan10.paymentStage)

        val jan15 = UtilityBillParser.parseOcrText(slip, BillCategory.ELECTRICITY, "GEPCO", "2027-01-15")
        assertEquals("2026-12-28", jan15.originalDueDate)
        assertEquals(2600L, jan15.selectedPayableAmount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, jan15.paymentStage)
    }

    // -------------------------------------------------------------------------
    // 4. K-Electric with L.P. Surcharge + SNGPL & SSGC Gas Bills
    // -------------------------------------------------------------------------

    @Test
    fun kElectric_computesAfterDueWithExplicitLpSurchargeWhenAfterLineMissing() {
        val keBill = """
            K-ELECTRIC
            Account No: 0400012345678
            Due Date: 20-DEC-26
            Payable Within Due Date: Rs. 6,000
            L.P. Surcharge: Rs. 450
        """.trimIndent()

        val before = UtilityBillParser.parseOcrText(keBill, BillCategory.ELECTRICITY, "K-Electric", "2026-12-18")
        assertEquals("0400012345678", before.identifier)
        assertEquals("2026-12-20", before.originalDueDate)
        assertEquals(6000L, before.selectedPayableAmount)

        val after = UtilityBillParser.parseOcrText(keBill, BillCategory.ELECTRICITY, "K-Electric", "2026-12-24")
        assertEquals("2026-12-20", after.originalDueDate)
        assertEquals(6450L, after.selectedPayableAmount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, after.paymentStage)
    }

    @Test
    fun sngplAndSsgc_gasBillsSelectCorrectStageAndPreserveOriginalDueDate() {
        val sngplBill = """
            Sui Northern Gas Pipelines Limited (SNGPL)
            Bill Month: DEC 2026
            Consumer No: 01234567890
            Due Date: 15-12-26
            Payable Within Due Date: Rs. 1,800
            Payable After Due Date: Rs. 1,980
        """.trimIndent()
        val sngplLate = UtilityBillParser.parseOcrText(sngplBill, BillCategory.GAS, "SNGPL", "2026-12-22")
        assertEquals("01234567890", sngplLate.identifier)
        assertEquals("2026-12-15", sngplLate.originalDueDate)
        assertEquals(1980L, sngplLate.selectedPayableAmount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, sngplLate.paymentStage)

        val ssgcBill = """
            Sui Southern Gas Company (SSGC)
            Consumer Number: 0123456789
            Due Date: 20 Dec 2026
            Payable Within Due Date: Rs. 2,500
            First Late Payment Date: 28 Dec 2026 — Rs. 2,750
        """.trimIndent()
        val ssgcWithin = UtilityBillParser.parseOcrText(ssgcBill, BillCategory.GAS, "SSGC", "2026-12-20")
        assertEquals("0123456789", ssgcWithin.identifier)
        assertEquals("2026-12-20", ssgcWithin.originalDueDate)
        assertEquals(2500L, ssgcWithin.selectedPayableAmount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, ssgcWithin.paymentStage)

        val ssgcLate = UtilityBillParser.parseOcrText(ssgcBill, BillCategory.GAS, "SSGC", "2026-12-25")
        assertEquals("2026-12-20", ssgcLate.originalDueDate)
        assertEquals(2750L, ssgcLate.selectedPayableAmount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, ssgcLate.paymentStage)
    }

    // -------------------------------------------------------------------------
    // 5. OCR merge conflict protection & date-order validation
    // -------------------------------------------------------------------------

    @Test
    fun mergeOcrResults_referenceConflict_keepsHigherConfidenceAndFlagsWarning() {
        val pass1 = UtilityBillParser.parseOcrText(
            fullText = """
                PESCO
                Reference No: 09 12345 6789012 U
            """.trimIndent(),
            category = BillCategory.ELECTRICITY,
            companyCode = "PESCO",
            evaluationDateKeyPkt = "2026-12-24",
        )
        val pass2 = UtilityBillParser.parseOcrText(
            fullText = """
                PESCO
                Reference No: 09 99999 8888888 R
                Due Date: 20 Dec 2026
                Payable Within Due Date: Rs. 300
                First Late Payment Date: 25 Dec 2026 — Rs. 350
            """.trimIndent(),
            category = BillCategory.ELECTRICITY,
            companyCode = "PESCO",
            evaluationDateKeyPkt = "2026-12-24",
        )

        val merged = UtilityBillParser.mergeOcrResults(pass1, pass2, BillCategory.ELECTRICITY, "PESCO", "2026-12-24")
        assertEquals("Primary Ref must NOT be silently overwritten", "09123456789012U", merged.identifier)
        assertNotNull("Conflict warning must be raised", merged.referenceConflictWarning)
        assertTrue(merged.needsManualVerification)
        assertEquals("2026-12-20", merged.originalDueDate)
        assertEquals(350L, merged.selectedPayableAmount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, merged.paymentStage)
        assertEquals(UtilityScanStage.OCR, merged.stage)
    }

    @Test
    fun reversedPaymentDates_flagManualVerificationWithoutSwappingOriginalDueDate() {
        val schedule = BillPaymentSchedule(
            originalDueDate = "2026-12-25",
            firstLatePaymentDate = "2026-12-20",
            payableWithinDueDate = 300L,
            firstLatePaymentAmount = 350L,
        )
        val result = BillPaymentScheduleSelector.selectApplicablePayment(schedule, "2026-12-22")
        assertEquals("2026-12-25", result.originalDueDate)
        assertNull(result.selectedPayableAmount)
        assertEquals(PaymentStage.MANUAL_REVIEW_REQUIRED, result.paymentStage)
        assertTrue(result.needsManualVerification)
    }

    @Test
    fun pakistanClock_usesAsiaKarachiTimeZone() {
        // 2026-12-20 20:30 UTC is already 2026-12-21 01:30 PKT (UTC+5)!
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val utcInstant = sdf.parse("2026-12-20 20:30")!!
        assertEquals("2026-12-21", PakistanClock.todayDateKey(utcInstant))
    }

    @Test
    fun nonPayableAmountsAreIgnoredWhenSelectingMissingWithinAmount() {
        val noisyBill = """
            QESCO
            Reference No: 07 12345 6789012 U
            Issue Date: 01-12-2026
            Reading Date: 29-11-2026
            Arrears: Rs. 999
            Previous Balance: Rs. 888
            Current Bill: Rs. 777
            Grand Total: Rs. 1,776
            Due Date: 20-12-2026
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(noisyBill, BillCategory.ELECTRICITY, "QESCO", "2026-12-18")
        assertEquals("2026-12-20", res.originalDueDate)
        assertNull("Must NOT guess Arrears/Current Bill/Grand Total as payable amount", res.selectedPayableAmount)
        assertEquals(PaymentStage.MANUAL_REVIEW_REQUIRED, res.paymentStage)
        assertTrue(res.needsManualVerification)
    }

    @Test
    fun multiStageScheduleSelector_selectsCorrectAmountByPktDate() {
        val schedule = BillPaymentSchedule(
            originalDueDate = "2026-12-20",
            firstLatePaymentDate = "2026-12-25",
            finalLatePaymentDate = "2026-12-30",
            payableWithinDueDate = 300L,
            firstLatePaymentAmount = 350L,
            finalLatePaymentAmount = 390L,
            afterFinalDeadlineAmount = 420L,
            billMonth = "DEC 2026",
        )

        val r1 = BillPaymentScheduleSelector.selectApplicablePayment(schedule, "2026-12-20")
        assertEquals("2026-12-20", r1.originalDueDate)
        assertEquals(300L, r1.selectedPayableAmount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, r1.paymentStage)

        val r2 = BillPaymentScheduleSelector.selectApplicablePayment(schedule, "2026-12-23")
        assertEquals("2026-12-20", r2.originalDueDate)
        assertEquals(350L, r2.selectedPayableAmount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, r2.paymentStage)

        val r3 = BillPaymentScheduleSelector.selectApplicablePayment(schedule, "2026-12-27")
        assertEquals("2026-12-20", r3.originalDueDate)
        assertEquals(390L, r3.selectedPayableAmount)
        assertEquals(PaymentStage.FINAL_LATE_STAGE, r3.paymentStage)

        val r4 = BillPaymentScheduleSelector.selectApplicablePayment(schedule, "2026-12-31")
        assertEquals("2026-12-20", r4.originalDueDate)
        assertEquals(420L, r4.selectedPayableAmount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, r4.paymentStage)
    }
}
