package com.example

import com.example.data.BillCategory
import com.example.data.computeImeiCheckDigit
import com.example.data.hasInvalidImeiChars
import com.example.data.isValidImei
import com.example.data.isValidImeiLuhn
import com.example.data.normalizeImeiInput
import com.example.scanner.utility.BillExtractionMethod
import com.example.scanner.utility.OcrPositionedLine
import com.example.scanner.utility.UtilityBillParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterFixVerificationTest {

    @Test
    fun mepcoRealLayout_extractsRefNoWithLeadingZeroAndWithinDueAmount_ignoresConsumerIdAndLateAmounts() {
        val raw = """
            MEPCO
            CONSUMER ID
            1153888451
            REFERENCE NO
            02 15535 0290600
            THIN DUE DATE
            3,826
            DUE DATE
            Till 28-DEC-26 3,887
            After 28-DEC-26 3,947
        """.trimIndent()

        val positioned = listOf(
            OcrPositionedLine("CONSUMER ID", left = 40, top = 80, right = 240, bottom = 110),
            OcrPositionedLine("1153888451", left = 40, top = 115, right = 230, bottom = 145),
            OcrPositionedLine("REFERENCE NO", left = 320, top = 80, right = 540, bottom = 110),
            OcrPositionedLine("02 15535 0290600", left = 320, top = 115, right = 600, bottom = 145),
            OcrPositionedLine("THIN DUE DATE", left = 60, top = 500, right = 340, bottom = 535),
            OcrPositionedLine("3,826", left = 110, top = 550, right = 260, bottom = 605),
            OcrPositionedLine("DUE DATE", left = 400, top = 500, right = 560, bottom = 535),
            OcrPositionedLine("Till 28-DEC-26 3,887", left = 400, top = 545, right = 720, bottom = 580),
            OcrPositionedLine("After 28-DEC-26 3,947", left = 400, top = 585, right = 720, bottom = 620),
        )

        val result = UtilityBillParser.parseOcrText(
            fullText = raw,
            category = BillCategory.ELECTRICITY,
            companyCode = "MEPCO",
            evaluationDateKeyPkt = "2026-12-30", // Even after due date, payableWithinDueDate MUST stay 3826
            positionedLines = positioned,
            method = BillExtractionMethod.OCR,
        )

        assertEquals("02155350290600", result.identifier)
        assertEquals("1153888451", result.consumerIdSeparated)
        assertEquals(3826L, result.schedule.payableWithinDueDate)
    }

    @Test
    fun sngplRealScreenshotLayout_extractsAccountIdAndRedBox1580_ignoresBarcodeAnd1740() {
        val raw = """
            03000994999575140112600000050127000000158000016003
            Sui Northern Gas
            Account ID 99499957514
            Billing Month Nov 2026
            Payable within
            Due Date (Rs.)
            1,580
            Amount After
            Due Date (Rs.)
            1,740
            Due Date
            05-01-2027
        """.trimIndent()

        val positioned = listOf(
            OcrPositionedLine(
                "03000994999575140112600000050127000000158000016003",
                left = 400, top = 40, right = 960, bottom = 75,
            ),
            OcrPositionedLine("Account ID", left = 430, top = 120, right = 540, bottom = 148),
            OcrPositionedLine("99499957514", left = 610, top = 120, right = 740, bottom = 148),
            // Box 1 (RED) - Payable within / Due Date (Rs.) / 1,580
            OcrPositionedLine("Payable within", left = 430, top = 190, right = 590, bottom = 220),
            OcrPositionedLine("Due Date (Rs.)", left = 435, top = 222, right = 588, bottom = 252),
            OcrPositionedLine("1,580", left = 432, top = 240, right = 500, bottom = 268),
            // Box 2 (WHITE) - Amount After / Due Date (Rs.) / 1,740
            OcrPositionedLine("Amount After", left = 620, top = 190, right = 775, bottom = 220),
            OcrPositionedLine("Due Date (Rs.)", left = 622, top = 222, right = 778, bottom = 252),
            OcrPositionedLine("1,740", left = 620, top = 240, right = 688, bottom = 268),
            // Box 3 (RED) - Due Date / 05-01-2027
            OcrPositionedLine("Due Date", left = 810, top = 195, right = 930, bottom = 225),
            OcrPositionedLine("05-01-2027", left = 805, top = 232, right = 915, bottom = 260),
        )

        val result = UtilityBillParser.parseOcrText(
            fullText = raw,
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2027-01-10",
            positionedLines = positioned,
            method = BillExtractionMethod.OCR,
        )

        assertEquals("99499957514", result.identifier)
        assertEquals(1580L, result.schedule.payableWithinDueDate)
    }

    @Test
    fun sngplOverlappingPrintedText_stillExtracts1580AndIgnoresBarcode() {
        val raw = """
            03000994999575140112600000050127000000158000016003
            Account ID: 99499957514
            Payable within
            1,580 Due Date (Rs.)
            Amount After
            1,740 Due Date (Rs.)
            Due Date
            05-01-2027
        """.trimIndent()

        val result = UtilityBillParser.parseOcrText(
            fullText = raw,
            category = BillCategory.GAS,
            companyCode = "SNGPL",
            evaluationDateKeyPkt = "2026-12-25",
            positionedLines = emptyList(),
            method = BillExtractionMethod.OCR,
        )

        assertEquals("99499957514", result.identifier)
        assertEquals(1580L, result.schedule.payableWithinDueDate)
    }

    @Test
    fun imeiNormalizationAndStrictLuhn_handlesUnicodeSpacesLeadingZerosAndRejectsBadInput() {
        // Valid standard IMEIs
        assertTrue(isValidImei("356938035643809"))
        assertTrue(isValidImeiLuhn("490154203237518"))

        // Spaces, hyphens, and invisible direction/BOM marks
        val messy = "\uFEFF\u200E 356938-03-564380-9 \u200F"
        assertFalse(hasInvalidImeiChars(messy))
        assertEquals("356938035643809", normalizeImeiInput(messy))
        assertTrue(isValidImei(messy))

        // Arabic-Indic digits (٠١٢٣٤٥٦٧٨٩)
        val arabicIndic = "٣٥٦٩٣٨٠٣٥٦٤٣٨٠٩"
        assertFalse(hasInvalidImeiChars(arabicIndic))
        assertEquals("356938035643809", normalizeImeiInput(arabicIndic))
        assertTrue(isValidImeiLuhn(arabicIndic))

        // Urdu / Persian digits (۰۱۲۳۴۵۶۷۸۹)
        val persian = "۴۹۰۱۵۴۲۰۳۲۳۷۵۱۸"
        assertFalse(hasInvalidImeiChars(persian))
        assertEquals("490154203237518", normalizeImeiInput(persian))
        assertTrue(isValidImei(persian))

        // Fullwidth digits
        val fullwidth = "３５６９３８０３５６４３８０９"
        assertFalse(hasInvalidImeiChars(fullwidth))
        assertEquals("356938035643809", normalizeImeiInput(fullwidth))
        assertTrue(isValidImei(fullwidth))

        // Leading zeros preserved + check digit helper accurate
        val prefixWithZero = "01234567890123"
        val check = computeImeiCheckDigit(prefixWithZero)
        val validLeadingZero = "$prefixWithZero$check"
        assertEquals(15, validLeadingZero.length)
        assertTrue(validLeadingZero.startsWith("0"))
        assertTrue(isValidImeiLuhn(validLeadingZero))
        assertNull(computeImeiCheckDigit("123"))

        // Pasted label prefix stripping (matches AdminAddMobileScreen / ShopRepository)
        val pastedLabeled = "IMEI 1: 356938-035643-809"
        val stripped = pastedLabeled.replace(Regex("""(?i)^\s*IMEI\s*[12]?\s*[:#\-]?\s*"""), "")
        assertFalse(hasInvalidImeiChars(stripped))
        assertEquals("356938035643809", normalizeImeiInput(stripped))
        assertTrue(isValidImeiLuhn(stripped))

        // Additional known real-world IMEIs
        assertTrue(isValidImeiLuhn("352099001761481"))
        assertTrue(isValidImeiLuhn("86012345678901${computeImeiCheckDigit("86012345678901")}"))

        // Strict rejections
        assertTrue(hasInvalidImeiChars("35693803564380A"))
        assertFalse(isValidImei("35693803564380A"))
        assertFalse(isValidImeiLuhn("356938035643800")) // wrong Luhn check digit
        assertFalse(isValidImei("35693803564380")) // only 14 digits
    }
}
