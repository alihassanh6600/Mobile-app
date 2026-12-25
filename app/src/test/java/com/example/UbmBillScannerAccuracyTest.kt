package com.example

import com.example.data.BillCategory
import com.example.scanner.utility.BillExtractionMethod
import com.example.scanner.utility.PaymentStage
import com.example.scanner.utility.UtilityBillParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** OCR/PDF accuracy tests for MEPCO & SNGPL date-based payable amount selection. */
class UbmBillScannerAccuracyTest {

    @Test
    fun ocrExactDateBasedSelection_dec24ToDec29_matchesEverySingleDay() {
        val printedBillOcr = """
            MEPCO ELECTRICITY BILL
            REFERENCE NO: 08 15118 0617909
            DUE DATE: 24-DEC-26
            PAYABLE WITHIN DUE DATE   TILL 28-DEC-26   AFTER 28-DEC-26
            10,000                    10,500           10,700
            ARREARS: 1,200
            CURRENT BILL: 8,400
            L.P. SURCHARGE: 500
        """.trimIndent()

        val expectedByDate = listOf(
            "2026-12-24" to (10000L to PaymentStage.WITHIN_DUE_DATE),
            "2026-12-25" to (10500L to PaymentStage.FIRST_LATE_STAGE),
            "2026-12-26" to (10500L to PaymentStage.FIRST_LATE_STAGE),
            "2026-12-27" to (10500L to PaymentStage.FIRST_LATE_STAGE),
            "2026-12-28" to (10500L to PaymentStage.FIRST_LATE_STAGE),
            "2026-12-29" to (10700L to PaymentStage.AFTER_FINAL_DEADLINE),
        )

        for ((dateKey, expected) in expectedByDate) {
            val (expectedAmt, expectedStage) = expected
            val res = UtilityBillParser.parseOcrText(
                fullText = printedBillOcr,
                category = BillCategory.ELECTRICITY,
                companyCode = "MEPCO",
                evaluationDateKeyPkt = dateKey,
                method = BillExtractionMethod.OCR,
            )
            assertEquals("Original due date must stay 2026-12-24 on $dateKey", "2026-12-24", res.originalDueDate)
            assertEquals("Till date must stay 2026-12-28 on $dateKey", "2026-12-28", res.schedule.firstLatePaymentDate)
            assertEquals("Within-due must stay 10000 on $dateKey", 10000L, res.schedule.payableWithinDueDate)
            assertEquals("Till-date must stay 10500 on $dateKey", 10500L, res.schedule.firstLatePaymentAmount)
            assertEquals("After-till must stay 10700 on $dateKey", 10700L, res.schedule.afterFinalDeadlineAmount)
            assertEquals("Selected amount wrong on $dateKey", expectedAmt, res.amount)
            assertEquals("Selected stage wrong on $dateKey", expectedStage, res.paymentStage)
            assertEquals(BillExtractionMethod.OCR, res.extractionMethod)
            assertFalse("Valid bill on $dateKey should not require manual review", res.needsManualVerification)
        }
    }

    @Test
    fun mepcoNeverInventsAfterTillFromLpSurcharge() {
        val ocrWithSurchargeOnly = """
            MEPCO
            REFERENCE NO: 08 15118 0617909
            DUE DATE: 24-DEC-26
            PAYABLE WITHIN DUE DATE: Rs. 10,000
            ARREARS: Rs. 1,500
            CURRENT BILL: Rs. 8,500
            L.P. SURCHARGE: Rs. 500
        """.trimIndent()
        val surchargeRes = UtilityBillParser.parseOcrText(
            fullText = ocrWithSurchargeOnly,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-12-29",
        )
        assertEquals(10000L, surchargeRes.schedule.payableWithinDueDate)
        assertEquals(500L, surchargeRes.schedule.latePaymentSurcharge)
        assertEquals(1500L, surchargeRes.schedule.arrears)
        assertEquals(8500L, surchargeRes.schedule.currentBill)
        assertNull("MEPCO must NOT invent payable-after amount from L.P. Surcharge", surchargeRes.schedule.afterFinalDeadlineAmount)
        assertNull(surchargeRes.amount)
        assertTrue(surchargeRes.needsManualVerification)
    }

    @Test
    fun sngplIndependentModule_extractsAllGasFieldsWithoutForcingMepcoThreeStages() {
        val sngplBill = """
            SUI NORTHERN GAS PIPELINES LIMITED (SNGPL)
            CONSUMER NO: 04567891234
            BILLING MONTH: DEC 2026
            DUE DATE: 24-DEC-26
            CURRENT BILL: Rs. 5,400
            ARREARS: Rs. 1,100
            LATE PAYMENT SURCHARGE: Rs. 540
            TOTAL PAYABLE AMOUNT: Rs. 6,500
            AMOUNT AFTER DUE DATE: Rs. 7,040
        """.trimIndent()

        val onDue = UtilityBillParser.parseOcrText(
            fullText = sngplBill,
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2026-12-24",
        )
        assertEquals("04567891234", onDue.identifier)
        assertEquals("DEC 2026", onDue.billMonth)
        assertEquals("2026-12-24", onDue.originalDueDate)
        assertEquals(5400L, onDue.schedule.currentBill)
        assertEquals(1100L, onDue.schedule.arrears)
        assertEquals(540L, onDue.schedule.latePaymentSurcharge)
        assertEquals(6500L, onDue.schedule.payableWithinDueDate)
        assertEquals(7040L, onDue.schedule.afterFinalDeadlineAmount)
        assertNull("SNGPL should not invent a MEPCO Till Date", onDue.schedule.firstLatePaymentDate)
        assertEquals(6500L, onDue.amount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, onDue.paymentStage)

        val afterDue = UtilityBillParser.parseOcrText(
            fullText = sngplBill,
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2026-12-25",
        )
        assertEquals(7040L, afterDue.amount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, afterDue.paymentStage)
    }

    @Test
    fun mergeOcrPasses_recoversFieldsWhenFirstPassIsIncomplete() {
        val emptyPass = UtilityBillParser.parseOcrText(
            fullText = "### blurry ###",
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2024-11-26",
        )
        assertNull(emptyPass.identifier)
        assertTrue(emptyPass.needsOcrFallback)

        val ocr = UtilityBillParser.parseOcrText(
            fullText = """
                MEPCO
                REFERENCE NO: 01 15712 0008301
                DUE DATE: 25-NOV-24
                PAYABLE WITHIN DUE DATE: Rs. 7,063
                PAYABLE AFTER DUE DATE / TILL 28-NOV-24: Rs. 7,320
            """.trimIndent(),
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2024-11-26",
        )
        val recovered = UtilityBillParser.mergeOcrResults(emptyPass, ocr, BillCategory.ELECTRICITY, "MEPCO", "2024-11-26")
        assertEquals("01157120008301", recovered.identifier)
        assertEquals("2024-11-25", recovered.originalDueDate)
        assertEquals("2024-11-28", recovered.schedule.firstLatePaymentDate)
        assertEquals(7320L, recovered.amount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, recovered.paymentStage)
    }
}
