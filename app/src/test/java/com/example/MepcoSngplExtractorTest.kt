package com.example

import com.example.data.BillCategory
import com.example.scanner.utility.BillExtractionMethod
import com.example.scanner.utility.OcrPositionedLine
import com.example.scanner.utility.PaymentStage
import com.example.scanner.utility.PdfBillTextExtractor
import com.example.scanner.utility.ScanConfidence
import com.example.scanner.utility.UtilityBillParser
import com.example.scanner.utility.UtilityBillScanResult
import com.example.scanner.utility.UtilityScanDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dedicated OCR/PDF tests for MEPCO Electricity & SNGPL Gas bill extractors. */
class MepcoSngplExtractorTest {

    @Test
    fun mepcoOcr_selectsExactStageAndPreservesOriginalDueDate() {
        val printedSlip = """
            MEPCO ELECTRICITY BILL
            REFERENCE NO: 08 15118 0617909
            CONSUMER ID: 1234567890
            BILL NO: 987654
            DUE DATE: 02-09-2026
            PAYABLE WITHIN DUE DATE: Rs. 3,451
            Till 07-09-2026: Rs. 3,589
            After 07-09-2026: Rs. 3,727
        """.trimIndent()

        val afterRes = UtilityBillParser.parseOcrText(
            fullText = printedSlip,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-10",
        )
        assertEquals("08151180617909", afterRes.identifier)
        assertEquals("1234567890", afterRes.consumerIdSeparated)
        assertEquals("987654", afterRes.billNumberSeparated)
        assertEquals("2026-09-02", afterRes.originalDueDate)
        assertEquals(3727L, afterRes.amount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, afterRes.paymentStage)
        assertEquals(BillExtractionMethod.OCR, afterRes.extractionMethod)
        assertFalse(afterRes.needsManualVerification)

        val beforeRes = UtilityBillParser.parseOcrText(
            fullText = printedSlip,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-02",
        )
        assertEquals("2026-09-02", beforeRes.originalDueDate)
        assertEquals(3451L, beforeRes.amount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, beforeRes.paymentStage)

        val midRes = UtilityBillParser.parseOcrText(
            fullText = printedSlip,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-07",
        )
        assertEquals("2026-09-02", midRes.originalDueDate)
        assertEquals(3589L, midRes.amount)
        assertEquals(PaymentStage.FIRST_LATE_STAGE, midRes.paymentStage)
    }

    @Test
    fun mepcoOcr_neverReplacesMissingReferenceWithConsumerIdOrBillNo() {
        val textMissingRef = """
            MEPCO
            CONSUMER ID: 1234567890
            BILL NO: 987654321
            DUE DATE: 02-09-2026
            PAYABLE WITHIN DUE DATE: Rs. 3,451
        """.trimIndent()

        val result = UtilityBillParser.parseOcrText(
            fullText = textMissingRef,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-01",
        )
        assertNull(result.identifier)
        assertEquals("1234567890", result.consumerIdSeparated)
        assertEquals("987654321", result.billNumberSeparated)
        assertTrue(result.warnings.any { it.contains("Consumer ID", ignoreCase = true) })
    }

    @Test
    fun mepcoOcr_preservesLeadingZeroAndUrSuffixAndUsesPositionedLines() {
        val positioned = listOf(
            OcrPositionedLine(text = "REFERENCE NO", left = 40, top = 100, right = 240, bottom = 130),
            OcrPositionedLine(text = "CONSUMER ID", left = 420, top = 100, right = 620, bottom = 130),
            OcrPositionedLine(text = "1234567890", left = 420, top = 140, right = 620, bottom = 170),
            OcrPositionedLine(text = "00 15118 0617909 U", left = 40, top = 142, right = 300, bottom = 172),
            OcrPositionedLine(text = "DUE DATE: 02-09-2026", left = 40, top = 220, right = 320, bottom = 250),
            OcrPositionedLine(text = "PAYABLE WITHIN DUE DATE: Rs. 3,451", left = 40, top = 260, right = 420, bottom = 290),
        )
        val raw = "MEPCO\nREFERENCE NO\nCONSUMER ID\n1234567890\nBILL NO: 551122\n00 15118 0617909 U\nDUE DATE: 02-09-2026\nPAYABLE WITHIN DUE DATE: Rs. 3,451"

        val result = UtilityBillParser.parseOcrText(
            fullText = raw,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-01",
            positionedLines = positioned,
        )
        assertEquals("00151180617909U", result.identifier)
        assertEquals("1234567890", result.consumerIdSeparated)
        assertEquals("551122", result.billNumberSeparated)
        assertEquals(3451L, result.amount)
    }

    @Test
    fun mergeOcrConflict_prefersLabeledPrintedIdAndFlagsManualReview() {
        val unlabeledPass = UtilityBillScanResult(
            identifier = "09999998888888",
            identifierConfidence = ScanConfidence.MEDIUM,
            isLabeledPrintedId = false,
            evaluationDateKey = "2026-09-01",
        )
        val labeledPass = UtilityBillParser.parseOcrText(
            fullText = """
                MEPCO
                REFERENCE NO: 08 15118 0617909
                DUE DATE: 02-09-2026
                PAYABLE WITHIN DUE DATE: Rs. 3,451
            """.trimIndent(),
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-01",
        )
        val merged = UtilityBillParser.mergeOcrResults(
            primary = unlabeledPass,
            secondary = labeledPass,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-01",
        )
        assertEquals("08151180617909", merged.identifier)
        assertTrue(merged.needsManualVerification)
        assertNotNull(merged.referenceConflictWarning)
    }

    @Test
    fun sngplExactBill_extractsFieldsAndIgnoresGasChargesAndLongBarcodeDigits() {
        val sngplText = """
            03000994999575140112600000050127000000158000016003
            SUI NORTHERN GAS PIPELINES LIMITED (SNGPL)
            ACCOUNT ID: 26069579980
            BILL ID: 882233445
            METER NO: GM-456789
            BILLING MONTH: JUN 2025
            GAS CONSUMPTION CHARGES: Rs. 6,120
            CURRENT BILL: Rs. 6,900
            DUE DATE: 26-06-2025
            PAYABLE WITHIN DUE DATE (Rs.): 7,580
            AMOUNT AFTER DUE DATE (Rs.): 8,340
        """.trimIndent()

        val beforeDue = UtilityBillParser.parseOcrText(
            fullText = sngplText,
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2025-06-26",
        )
        assertEquals("26069579980", beforeDue.identifier)
        assertEquals("882233445", beforeDue.billNumberSeparated)
        assertEquals("GM-456789", beforeDue.meterNumberSeparated)
        assertEquals("2025-06-26", beforeDue.originalDueDate)
        assertEquals(7580L, beforeDue.amount)
        assertEquals(7580L, beforeDue.originalPayableAmount)
        assertEquals(8340L, beforeDue.schedule.afterFinalDeadlineAmount)
        assertEquals(PaymentStage.WITHIN_DUE_DATE, beforeDue.paymentStage)
        assertFalse(beforeDue.needsManualVerification)

        val afterDue = UtilityBillParser.parseOcrText(
            fullText = sngplText,
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2025-06-27",
        )
        assertEquals("2025-06-26", afterDue.originalDueDate)
        assertEquals(8340L, afterDue.amount)
        assertEquals(PaymentStage.AFTER_FINAL_DEADLINE, afterDue.paymentStage)
        assertFalse(afterDue.needsManualVerification)
    }

    @Test
    fun sngplMissingAccountGuard_neverSubstitutesBillIdOrMeterNo() {
        val missingAccount = UtilityBillParser.parseOcrText(
            fullText = """
                SNGPL
                BILL ID: 99887766551
                METER NO: 12345678901
                DUE DATE: 26-06-2025
                PAYABLE WITHIN DUE DATE: 7,580
            """.trimIndent(),
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2025-06-20",
        )
        assertNull(missingAccount.identifier)
        assertEquals("99887766551", missingAccount.billNumberSeparated)
        assertEquals("12345678901", missingAccount.meterNumberSeparated)
    }

    @Test
    fun pdfLiteralStreamExtraction_readsSimpleUncompressedPdfText() {
        val fakePdfBytes = """
            BT
            (MEPCO) Tj
            (REFERENCE NO: 08 15118 0617909) Tj
            (DUE DATE: 02-09-2026) Tj
            (PAYABLE WITHIN DUE DATE: Rs. 3,451) Tj
            ET
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val extracted = PdfBillTextExtractor.extractLiteralTextFromPdfBytes(fakePdfBytes)
        val parsed = UtilityBillParser.parseOcrText(
            fullText = extracted,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-09-01",
            method = BillExtractionMethod.PDF_TEXT,
        )
        assertEquals("08151180617909", parsed.identifier)
        assertEquals("2026-09-02", parsed.originalDueDate)
        assertEquals(3451L, parsed.amount)
        assertEquals(BillExtractionMethod.PDF_TEXT, parsed.extractionMethod)
    }

    @Test
    fun diagnostics_redactsCnicPhoneAndEmail() {
        val raw = "CNIC 36302-1234567-1 Tel 0300-1234567 Email user@example.com Ref 08151180617909"
        val redacted = UtilityScanDiagnostics.redactPii(raw)
        assertFalse(redacted.contains("36302-1234567-1"))
        assertFalse(redacted.contains("0300-1234567"))
        assertFalse(redacted.contains("user@example.com"))
        assertTrue(redacted.contains("[CNIC]"))
        assertTrue(redacted.contains("[PHONE]"))
        assertTrue(redacted.contains("[EMAIL]"))
        assertTrue(redacted.contains("08151180617909"))
    }
}
