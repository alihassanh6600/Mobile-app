package com.example

import com.example.data.BillCategory
import com.example.scanner.utility.BillExtractionMethod
import com.example.scanner.utility.UtilityBillParser
import com.example.scanner.utility.UtilityProviderRegistry
import com.example.scanner.utility.UtilityScanStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** OCR/PDF-only utility bill parsing tests for all Pakistani electricity & gas providers. */
class UtilityBillParserTest {

    private val discoCodes = listOf(
        "LESCO", "FESCO", "MEPCO", "IESCO", "GEPCO",
        "PESCO", "HESCO", "SEPCO", "QESCO", "TESCO", "HAZECO",
    )

    @Test
    fun allElevenDiscos_acceptFourteenDigitReferenceWithLeadingZeroAndSuffix() {
        for (code in discoCodes) {
            val rule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, code)
            assertEquals("$code should expect Reference Number", "Reference Number", rule.identifierLabel)
            assertEquals("$code minDigits", 14, rule.minDigits)
            assertEquals("$code maxDigits", 14, rule.maxDigits)
            assertTrue("$code should allow U/R suffix", rule.allowsUrSuffix)

            assertNull("$code plain 14 digits should be valid", UtilityProviderRegistry.validateIdentifier("09123456789012", rule))
            assertNull("$code spaced with U suffix should be valid", UtilityProviderRegistry.validateIdentifier("09 12345 6789012 U", rule))
            assertNull("$code hyphenated with r suffix should be valid", UtilityProviderRegistry.validateIdentifier("00-12345-6789012-r", rule))
        }
    }

    @Test
    fun allElevenDiscos_rejectInvalidLengths() {
        for (code in discoCodes) {
            val rule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, code)
            val tooShort = UtilityProviderRegistry.validateIdentifier("091234567890", rule)
            val tooLong = UtilityProviderRegistry.validateIdentifier("091234567890123", rule)
            assertNotNull("$code should reject 12-digit value", tooShort)
            assertNotNull("$code should reject 15-digit value", tooLong)
            assertTrue("$code error should mention 14 digits", tooShort!!.contains("14"))
        }
    }

    @Test
    fun allElevenDiscos_detectProviderByNameInOcr() {
        for (code in discoCodes) {
            val sampleOcr = """
                $code
                Reference No: 09 12345 6789012 U
                Payable Within Due Date: Rs. 5,430
                Due Date: 28-DEC-2026
            """.trimIndent()
            val result = UtilityBillParser.parseOcrText(sampleOcr, BillCategory.ELECTRICITY, code)
            assertEquals("$code detectedProviderCode", code, result.detectedProviderCode)
            assertEquals("$code identifier", "09123456789012U", result.identifier)
            assertEquals("$code amount", 5430L, result.amount)
            assertEquals("$code dueDate", "2026-12-28", result.dueDateKey)
            assertEquals(UtilityScanStage.OCR, result.stage)
            assertEquals(BillExtractionMethod.OCR, result.extractionMethod)
            assertTrue("$code should be complete", result.isComplete)
        }
    }

    @Test
    fun kElectric_acceptsThirteenDigitAccountNumberAndRejectsDiscoFourteenDigit() {
        val rule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, "K-Electric")
        assertEquals("Account Number", rule.identifierLabel)
        assertEquals(13, rule.minDigits)
        assertEquals(13, rule.maxDigits)
        assertFalse(rule.allowsUrSuffix)

        assertNull(UtilityProviderRegistry.validateIdentifier("0400012345678", rule))
        assertNotNull(UtilityProviderRegistry.validateIdentifier("09123456789012", rule))

        val ocr = """
            K-ELECTRIC
            Account No: 0400012345678
            Total Amount Due: PKR 12,890
            Due Date: 15 Jan 2027
        """.trimIndent()
        val ocrResult = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "K-Electric")
        assertEquals("K-Electric", ocrResult.detectedProviderCode)
        assertEquals("0400012345678", ocrResult.identifier)
        assertEquals(12890L, ocrResult.amount)
        assertEquals("2027-01-15", ocrResult.dueDateKey)
    }

    @Test
    fun ajked_acceptsEighteenDigitReferenceNumber() {
        val rule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, "AJKED")
        assertEquals(14, rule.minDigits)
        assertEquals(18, rule.maxDigits)
        assertTrue(rule.allowsUrSuffix)

        val ref18 = "012345678901234567"
        assertNull(UtilityProviderRegistry.validateIdentifier(ref18, rule))

        val ocr = """
            AJK Electricity Department
            Ref No: 012345678901234567 U
            Amount Payable: 3,200
            Due Date: 2026-12-30
        """.trimIndent()
        val ocrRes = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "AJKED")
        assertEquals("AJKED", ocrRes.detectedProviderCode)
        assertEquals("012345678901234567U", ocrRes.identifier)
        assertEquals(3200L, ocrRes.amount)
        assertEquals("2026-12-30", ocrRes.dueDateKey)
    }

    @Test
    fun wpdgb_acceptsValidReferenceNumberAndParsesBillViaOcr() {
        val rule = UtilityProviderRegistry.ruleFor(BillCategory.ELECTRICITY, "WPDGB")
        assertEquals("Reference Number", rule.identifierLabel)
        assertTrue(rule.allowsUrSuffix)

        val ref14 = "02123456789012"
        assertNull(UtilityProviderRegistry.validateIdentifier(ref14, rule))
        val ocr = """
            Water & Power Department Gilgit-Baltistan
            Ref No: $ref14
            Payable Within Due Date: Rs. 4,150
            Due Date: 2026-12-29
        """.trimIndent()
        val parsed = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "WPDGB", "2026-12-20")
        assertEquals(ref14, parsed.identifier)
        assertEquals(4150L, parsed.amount)
        assertEquals("2026-12-29", parsed.dueDateKey)
        assertTrue(parsed.isComplete)
    }

    @Test
    fun sngpl_acceptsElevenDigitConsumerNumberAndRejectsDiscoLength() {
        val rule = UtilityProviderRegistry.ruleFor(BillCategory.GAS, "SNGPL")
        assertEquals("Consumer Number", rule.identifierLabel)
        assertEquals(11, rule.minDigits)
        assertEquals(11, rule.maxDigits)
        assertFalse(rule.allowsUrSuffix)

        assertNull(UtilityProviderRegistry.validateIdentifier("01234567890", rule))
        assertNotNull(UtilityProviderRegistry.validateIdentifier("0123456789", rule))
        assertNotNull(UtilityProviderRegistry.validateIdentifier("09123456789012", rule))

        val ocr = """
            Sui Northern Gas Pipelines Limited (SNGPL)
            Consumer No: 01234567890
            Payable Within Due Date: Rs. 2,750
            Due Date: 05/01/2027
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(ocr, BillCategory.GAS, "SNGPL")
        assertEquals("SNGPL", res.detectedProviderCode)
        assertEquals("01234567890", res.identifier)
        assertEquals(2750L, res.amount)
        assertEquals("2027-01-05", res.dueDateKey)
    }

    @Test
    fun ssgc_acceptsTenDigitConsumerNumberAndRejectsSngplLength() {
        val rule = UtilityProviderRegistry.ruleFor(BillCategory.GAS, "SSGC")
        assertEquals("Consumer Number", rule.identifierLabel)
        assertEquals(10, rule.minDigits)
        assertEquals(10, rule.maxDigits)
        assertFalse(rule.allowsUrSuffix)

        assertNull(UtilityProviderRegistry.validateIdentifier("0123456789", rule))
        assertNotNull(UtilityProviderRegistry.validateIdentifier("01234567890", rule))

        val ocr = """
            Sui Southern Gas Company
            Consumer Number
            0123456789
            Amount Payable: 1,980
            Date Due: 12-JAN-27
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(ocr, BillCategory.GAS, "SSGC")
        assertEquals("SSGC", res.detectedProviderCode)
        assertEquals("0123456789", res.identifier)
        assertEquals(1980L, res.amount)
        assertEquals("2027-01-12", res.dueDateKey)
    }

    @Test
    fun ocr_excludesMeterNumberConsumerIdAndAfterDueDateAmount() {
        val ocr = """
            IESCO
            Meter No: 00001234567890
            Consumer ID: 09999999999999
            Reference No: 08 54321 1234567 R
            Issue Date: 01-DEC-2026
            Payable Within Due Date: Rs. 4,210
            Payable After Due Date: Rs. 4,630
            Due Date: 18-DEC-2026
        """.trimIndent()
        val beforeDue = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "IESCO", "2026-12-18")
        assertEquals("08543211234567R", beforeDue.identifier)
        assertEquals(4210L, beforeDue.selectedPayableAmount)
        assertEquals("2026-12-18", beforeDue.originalDueDate)

        val afterDue = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "IESCO", "2026-12-20")
        assertEquals("08543211234567R", afterDue.identifier)
        assertEquals(4630L, afterDue.selectedPayableAmount)
        assertEquals("Original Due Date MUST stay 18 Dec", "2026-12-18", afterDue.originalDueDate)
    }

    @Test
    fun ocr_neverMistakesMeterNumberForReferenceWhenReferenceMissing() {
        val ocr = """
            GEPCO
            Meter No: 09123456789012
            Consumer ID: 08123456789012
            Payable Within Due Date: Rs. 3,100
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "GEPCO", "2026-12-20")
        assertNull("Should not extract Meter No or Consumer ID as Reference Number", res.identifier)
        assertEquals(3100L, res.schedule.payableWithinDueDate)
        assertTrue(res.needsManualVerification)
        assertTrue(res.hasAnyField)
    }

    @Test
    fun mergeOcrResults_protectsPrimaryIdAndFillsMissingFieldsFromSecondaryPass() {
        val pass1 = UtilityBillParser.parseOcrText(
            """
                PESCO
                Reference No: 09 12345 6789012 U
            """.trimIndent(),
            BillCategory.ELECTRICITY,
            "PESCO",
            "2026-12-20",
        )
        val pass2 = UtilityBillParser.parseOcrText(
            """
                PESCO
                Reference No: 01 99999 8888888 R
                Payable Within Due Date: Rs. 9,450
                Due Date: 22-DEC-2026
            """.trimIndent(),
            BillCategory.ELECTRICITY,
            "PESCO",
            "2026-12-20",
        )
        val merged = UtilityBillParser.mergeOcrResults(pass1, pass2, BillCategory.ELECTRICITY, "PESCO", "2026-12-20")
        assertEquals("Primary identifier must win", "09123456789012U", merged.identifier)
        assertNotNull("Reference disagreement must warn user", merged.referenceConflictWarning)
        assertEquals("Secondary OCR pass fills missing amount", 9450L, merged.amount)
        assertEquals("Secondary OCR pass fills missing due date", "2026-12-22", merged.dueDateKey)
        assertEquals(UtilityScanStage.OCR, merged.stage)
        assertTrue(merged.needsManualVerification)
    }

    @Test
    fun ocr_providerMismatchAddsWarningWithoutDiscardingData() {
        val ocr = """
            HESCO
            Reference No: 07 12345 6789012 U
            Amount Payable: 2,500
            Due Date: 30-DEC-2026
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "SEPCO")
        assertEquals("07123456789012U", res.identifier)
        assertEquals("HESCO", res.detectedProviderCode)
        assertTrue(res.warnings.any { it.contains("HESCO") && it.contains("SEPCO") })
    }

    @Test
    fun ocr_fixesCommonMisreadCharactersInReferenceNumber() {
        val ocr = """
            QESCO
            Ref No: O9 12345 6789Ol2 U
            Total Amount Due: 1,450
            Due Date: 29/12/2026
        """.trimIndent()
        val res = UtilityBillParser.parseOcrText(ocr, BillCategory.ELECTRICITY, "QESCO")
        assertEquals("09123456789012U", res.identifier)
        assertEquals(1450L, res.amount)
        assertEquals("2026-12-29", res.dueDateKey)
    }
}
