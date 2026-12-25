package com.example

import com.example.data.computeImeiCheckDigit
import com.example.data.isValidImeiLuhn
import com.example.data.stripImeiLabel
import com.example.data.validateImeiInput
import com.example.scanner.ScanParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests dedicated strictly to Inventory IMEI barcode scanning and unified Luhn validation. */
class ScanParsersTest {

    @Test
    fun imeiLuhnValidation_acceptsValidAndRejectsBadCheckDigit() {
        assertTrue(isValidImeiLuhn("490154203237518"))
        assertTrue(isValidImeiLuhn("356938035643809"))
        assertTrue(isValidImeiLuhn("352099001761481"))
        assertTrue(isValidImeiLuhn("01357200000000${computeImeiCheckDigit("01357200000000")}"))
        assertFalse(isValidImeiLuhn("490154203237519")) // wrong check digit
        assertFalse(isValidImeiLuhn("356938035643800")) // wrong check digit
        assertFalse(isValidImeiLuhn("4901542032375"))   // 13 digits
        assertFalse(isValidImeiLuhn("49015420323751A")) // non-numeric
    }

    @Test
    fun manualAndScannedImeis_shareExactUnifiedValidationLogic() {
        val validManual = validateImeiInput(stripImeiLabel("IMEI 1:\u00A0356938.035643.809"))
        assertTrue(validManual.isValid)
        assertEquals("356938035643809", validManual.normalizedDigits)
        assertNull(validManual.errorMessage)

        val validScanned = ScanParsers.extractImeis("356938\u00A0035643\u00A0809")
        assertEquals(listOf(validManual.normalizedDigits), validScanned.validImeis)
        assertEquals(validManual, validateImeiInput(validScanned.validImeis.first()))

        // Multi-line box/clipboard paste picks the first IMEI cleanly instead of merging both into 30 digits
        val multiLine = stripImeiLabel("IMEI 1: 490154203237518\nIMEI 2: 356938035643809")
        val multiRes = validateImeiInput(multiLine)
        assertTrue(multiRes.isValid)
        assertEquals("490154203237518", multiRes.normalizedDigits)

        // Unicode digits from scanned barcode normalize to pure ASCII '0'..'9'
        val persianScanned = ScanParsers.extractImeis("۴۹۰۱۵۴۲۰۳۲۳۷۵۱۸")
        assertEquals(listOf("490154203237518"), persianScanned.validImeis)
        assertTrue(persianScanned.validImeis.first().all { it in '0'..'9' })

        // 16-digit input is rejected as too long (NOT silently truncated!)
        val tooLong = validateImeiInput("3569380356438091")
        assertFalse(tooLong.isValid)
        assertTrue(tooLong.isTooLong)
        assertTrue(tooLong.errorMessage!!.contains("Too many digits"))

        // 14-digit input reports exact progress
        val tooShort = validateImeiInput("35693803564380")
        assertFalse(tooShort.isValid)
        assertTrue(tooShort.errorMessage!!.contains("14/15"))

        // Invalid check digit includes expected check digit hint
        val badCheck = validateImeiInput("356938035643800")
        assertFalse(badCheck.isValid)
        assertTrue(badCheck.isExactLength)
        assertEquals(9, badCheck.expectedCheckDigit)
        assertTrue(badCheck.errorMessage!!.contains("expected 9"))
    }

    @Test
    fun extractImeis_supportsSingleBarcodeAndDualQrDataMatrix() {
        val single = ScanParsers.extractImeis("490154203237518")
        assertEquals(listOf("490154203237518"), single.validImeis)

        val dual = ScanParsers.extractImeis("MODEL:A55;IMEI1:490154203237518;IMEI2:356938035643809;SN:XYZ")
        assertEquals(listOf("490154203237518", "356938035643809"), dual.validImeis)

        val hyphenated = ScanParsers.extractImeis("35-693803-564380-9")
        assertEquals(listOf("356938035643809"), hyphenated.validImeis)

        val dotsAndUnderscore = ScanParsers.extractImeis("35.693803_564380.9")
        assertEquals(listOf("356938035643809"), dotsAndUnderscore.validImeis)

        val invalid = ScanParsers.extractImeis("490154203237519")
        assertTrue(invalid.validImeis.isEmpty())
        assertEquals("490154203237519", invalid.invalidCandidate)

        val unrelated = ScanParsers.extractImeis("HELLO WORLD 12345")
        assertTrue(unrelated.validImeis.isEmpty())
        assertNull(unrelated.invalidCandidate)
    }
}
