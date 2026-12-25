package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

val ADMIN_EMAILS: Set<String> = setOf(
    "ahgaming0011@gmail.com",
    "karmawalamobile@gmail.com",
)
const val PAYMENT_STATUS_UNPAID = "UNPAID"
const val PAYMENT_STATUS_PAID = "PAID"
const val UNAUTHORIZED_GMAIL_MESSAGE = "Your Gmail is not authorized by Admin. Please contact your Admin."
const val DEACTIVATED_STAFF_MESSAGE = "Your staff account has been deactivated by Admin. Please contact your Admin."
const val SETTINGS_DOC_ID = "shop_config"

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val fullName: String = "",
    val role: String = "staff",
    val staffDocId: String = "",
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AuthorizedStaff(
    @DocumentId val id: String = "",
    val email: String = "",
    val fullName: String = "",
    val status: String = "pending",
    val active: Boolean = true,
    val linkedUid: String = "",
    val addedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class InventoryItem(
    @DocumentId val id: String = "",
    val brand: String = "",
    val model: String = "",
    val imei: String = "",
    val purchaseCost: Long = 0L,
    val status: String = "available",
    val createdByUid: String = "",
    val soldSaleId: String = "",
    val soldByUid: String = "",
    val soldByEmail: String = "",
    val soldAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

/** Staff-safe sale record: intentionally contains ZERO purchaseCost and ZERO grossProfit fields. */
@Keep
@IgnoreExtraProperties
data class SaleRecord(
    @DocumentId val id: String = "",
    val inventoryId: String = "",
    val brand: String = "",
    val model: String = "",
    val imei: String = "",
    val customerName: String = "",
    val salePrice: Long = 0L,
    val soldByUid: String = "",
    val soldByEmail: String = "",
    val soldByName: String = "",
    val soldByRole: String = "staff",
    val saleDateKey: String = "",
    @ServerTimestamp val saleDate: Timestamp? = null,
)

/** Admin-only financial sale ledger with exact purchaseCost and grossProfit. */
@Keep
@IgnoreExtraProperties
data class SaleFinancial(
    @DocumentId val id: String = "",
    val saleId: String = "",
    val inventoryId: String = "",
    val brand: String = "",
    val model: String = "",
    val imei: String = "",
    val customerName: String = "",
    val purchaseCost: Long = 0L,
    val salePrice: Long = 0L,
    val grossProfit: Long = 0L,
    val soldByUid: String = "",
    val soldByEmail: String = "",
    val soldByName: String = "",
    val soldByRole: String = "staff",
    val saleDateKey: String = "",
    @ServerTimestamp val saleDate: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CustomerRecord(
    @DocumentId val id: String = "",
    val customerName: String = "",
    val brand: String = "",
    val model: String = "",
    val imei: String = "",
    val salePrice: Long = 0L,
    val saleId: String = "",
    val inventoryId: String = "",
    val soldByUid: String = "",
    val soldByEmail: String = "",
    val soldByName: String = "",
    val soldByRole: String = "staff",
    @ServerTimestamp val saleDate: Timestamp? = null,
)

/** Immutable Admin-only audit record created atomically when a sold mobile is deleted. */
@Keep
@IgnoreExtraProperties
data class DeletedSaleAudit(
    @DocumentId val id: String = "",
    val inventoryId: String = "",
    val brand: String = "",
    val model: String = "",
    val imei: String = "",
    val saleId: String = "",
    val customerName: String = "",
    val purchaseCost: Long = 0L,
    val salePrice: Long = 0L,
    val deletedProfitAmount: Long = 0L,
    val deletedByUid: String = "",
    val deletedByEmail: String = "",
    @ServerTimestamp val deletedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ShopSettings(
    @DocumentId val id: String = "",
    val shopName: String = "Mobile Shop",
    val currency: String = "PKR",
    val ownerContact: String = "",
    val lowStockThreshold: Long = 5L,
    val staffBillViewPolicy: String = "all",
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

enum class BillCategory(val id: String, val label: String, val dateLabel: String) {
    ELECTRICITY("electricity", "Electricity", "Due Date"),
    GAS("gas", "Gas", "Due Date"),
    LOAN("loan", "Loan Repayments", "Date");

    companion object {
        fun fromId(id: String): BillCategory =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ELECTRICITY
    }
}

data class UtilityCompany(
    val code: String,
    val fullName: String,
    val region: String,
)

val ELECTRICITY_COMPANIES: List<UtilityCompany> = listOf(
    UtilityCompany("LESCO", "Lahore Electric Supply Company", "Lahore, Kasur, Sheikhupura, Okara"),
    UtilityCompany("MEPCO", "Multan Electric Power Company", "Multan, Bahawalpur, D.G. Khan, Sahiwal"),
    UtilityCompany("FESCO", "Faisalabad Electric Supply Company", "Faisalabad, Sargodha, Jhang, Mianwali"),
    UtilityCompany("IESCO", "Islamabad Electric Supply Company", "Islamabad, Rawalpindi, Attock, Jhelum"),
    UtilityCompany("GEPCO", "Gujranwala Electric Power Company", "Gujranwala, Sialkot, Gujrat, Narowal"),
    UtilityCompany("PESCO", "Peshawar Electric Supply Company", "Khyber Pakhtunkhwa districts"),
    UtilityCompany("HESCO", "Hyderabad Electric Supply Company", "Hyderabad & lower Sindh"),
    UtilityCompany("SEPCO", "Sukkur Electric Power Company", "Sukkur, Larkana & upper Sindh"),
    UtilityCompany("QESCO", "Quetta Electric Supply Company", "Quetta & Balochistan"),
    UtilityCompany("TESCO", "Tribal Electric Supply Company", "Merged tribal districts (KP)"),
    UtilityCompany("K-Electric", "Karachi Electric", "Karachi & adjoining areas"),
    UtilityCompany("HAZECO", "Hazara Electric Supply Company", "Abbottabad, Mansehra, Haripur"),
    UtilityCompany("AJKED", "AJK Electricity Department", "Azad Jammu & Kashmir"),
    UtilityCompany("WPDGB", "Water & Power Dept. Gilgit-Baltistan", "Gilgit-Baltistan region"),
)

val GAS_COMPANIES: List<UtilityCompany> = listOf(
    UtilityCompany("SNGPL", "Sui Northern Gas Pipelines Limited", "Punjab, KP & Islamabad"),
    UtilityCompany("SSGC", "Sui Southern Gas Company", "Sindh & Balochistan"),
)

val LOAN_COMPANIES: List<UtilityCompany> = listOf(
    UtilityCompany("KASHF", "Kashf Foundation", "Microfinance repayment"),
    UtilityCompany("DAMEEM", "Dameem Finance", "Loan repayment"),
    UtilityCompany("RDCP", "RDCP", "Rural development loan repayment"),
    UtilityCompany("AGAHEE", "Agahee", "Community microfinance repayment"),
    UtilityCompany("FINCA", "FINCA Microfinance", "Loan repayment"),
)

fun companiesForCategory(category: BillCategory): List<UtilityCompany> = when (category) {
    BillCategory.ELECTRICITY -> ELECTRICITY_COMPANIES
    BillCategory.GAS -> GAS_COMPANIES
    BillCategory.LOAN -> LOAN_COMPANIES
}

/** Optional multi-stage payment schedule metadata saved separately from legacy bill fields. */
data class BillScheduleMetadata(
    val referenceNumber: String = "",
    val originalDueDate: String = "",
    val firstLatePaymentDate: String = "",
    val finalLatePaymentDate: String = "",
    val payableWithinDueDate: Long = 0L,
    val firstLatePaymentAmount: Long = 0L,
    val finalLatePaymentAmount: Long = 0L,
    val selectedPayableAmount: Long = 0L,
    val paymentStage: String = "",
    val billMonth: String = "",
    val scanConfidence: String = "",
)

@Keep
@IgnoreExtraProperties
data class BillRecord(
    @DocumentId val id: String = "",
    val category: String = "electricity",
    val company: String = "",
    val provider: String = "",
    val consumerNumber: String = "",
    val referenceNumber: String = "",
    val consumerId: String = "",
    val name: String = "",
    val amount: Long = 0L,
    val date: String = "",
    val originalDueDate: String = "",
    val firstLatePaymentDate: String = "",
    val finalLatePaymentDate: String = "",
    val payableWithinDueDate: Long = 0L,
    val firstLatePaymentAmount: Long = 0L,
    val finalLatePaymentAmount: Long = 0L,
    val selectedPayableAmount: Long = 0L,
    val paymentStage: String = "",
    val billMonth: String = "",
    val scanConfidence: String = "",
    val paymentStatus: String = PAYMENT_STATUS_UNPAID,
    val transactionId: String = "",
    val paymentDate: String = "",
    val paidBy: String = "",
    val paidByName: String = "",
    val createdBy: String = "",
    val createdByName: String = "",
    val createdByEmail: String = "",
    val createdByRole: String = "staff",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val isPaid: Boolean get() = paymentStatus.equals(PAYMENT_STATUS_PAID, ignoreCase = true)
    val effectiveOriginalDueDate: String get() = originalDueDate.ifBlank { date }
    val effectiveSelectedAmount: Long get() = if (selectedPayableAmount > 0L) selectedPayableAmount else amount
    val hasPaymentSchedule: Boolean
        get() = firstLatePaymentDate.isNotBlank() ||
            finalLatePaymentDate.isNotBlank() ||
            firstLatePaymentAmount > 0L ||
            finalLatePaymentAmount > 0L ||
            payableWithinDueDate > 0L
}

fun isValidDateKeyFormat(dateKey: String): Boolean =
    Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").matches(dateKey.trim())

fun normalizeEmail(email: String): String = email.trim().lowercase(Locale.ROOT)

/** Matches emailToDocId() in firestore.rules identically. */
fun emailToDocId(email: String): String = normalizeEmail(email)
    .replace("@", "_at_")
    .replace(".", "_dot_")
    .replace("+", "_plus_")

fun isValidEmailFormat(email: String): Boolean {
    val clean = normalizeEmail(email)
    return clean.length in 5..120 &&
        Regex("^[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}$").matches(clean)
}

private val IMEI_LEADING_LABEL_REGEX = Regex(
    """(?i)^\s*(?:IMEI\s*(?:/\s*MEID)?\s*(?:NO\.?|NUM|NUMBER)?\s*[12]?\s*[:#\-=.]?\s*)""",
)
private val IMEI_FIRST_TOKEN_REGEX = Regex(
    """(?i)IMEI\s*[1]?\s*[:#\-=.]?\s*([0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19][0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19\s\-\u2013\u2014/._\u00A0\u202F\u2009]{13,24}[0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19])""",
)

private fun isAllowedImeiSeparator(ch: Char): Boolean =
    ch == ' ' || ch == '-' || ch == '\u2013' || ch == '\u2014' || ch == '/' ||
        ch == '.' || ch == '_' || ch == '\t' || ch == '\n' || ch == '\r' ||
        ch == '\u00A0' || ch == '\u202F' || ch == '\u2009' || ch == '\u2060' ||
        ch == '\u200B' || ch == '\u200C' || ch == '\u200D' ||
        ch == '\u200E' || ch == '\u200F' || ch in '\u202A'..'\u202E' || ch == '\uFEFF'

private fun unicodeDigitToAscii(ch: Char): Char? = when (ch) {
    in '0'..'9' -> ch
    in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
    in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
    in '\uFF10'..'\uFF19' -> ('0'.code + (ch.code - '\uFF10'.code)).toChar()
    else -> null
}

/**
 * Strips common pasted IMEI prefixes (e.g. "IMEI:", "IMEI 1:", "IMEI No.:", "IMEI/MEID:")
 * and extracts the first labeled IMEI when multi-line label text (e.g. "IMEI 1: ...\nIMEI 2: ...") is pasted.
 */
fun stripImeiLabel(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.contains('\n') || trimmed.contains("IMEI", ignoreCase = true)) {
        val labeled = IMEI_FIRST_TOKEN_REGEX.find(trimmed)?.groupValues?.get(1)
        if (!labeled.isNullOrBlank()) return labeled.trim()
    }
    return trimmed.replace(IMEI_LEADING_LABEL_REGEX, "").trim()
}

/**
 * Converts Unicode decimal digits (Arabic-Indic ٠-٩, Extended Arabic-Indic/Urdu/Persian ۰-۹,
 * fullwidth ０-９) to ASCII '0'..'9' and strips formatting separators (spaces, hyphens, dots,
 * underscores, slashes, NBSP, invisible direction/BOM marks) while preserving leading zeros.
 */
fun normalizeImeiInput(raw: String): String = buildString {
    for (ch in raw) {
        val digit = unicodeDigitToAscii(ch)
        if (digit != null) {
            append(digit)
        }
    }
}

/** Returns true if [raw] contains letters or unsupported symbols outside digits and separators. */
fun hasInvalidImeiChars(raw: String): Boolean = raw.any { ch ->
    unicodeDigitToAscii(ch) == null && !isAllowedImeiSeparator(ch)
}

/** Computes the standard GSMA/Luhn check digit (0..9) for the first 14 ASCII digits of an IMEI. */
fun computeImeiCheckDigit(first14: String): Int? {
    val clean = normalizeImeiInput(first14)
    if (clean.length != 14 || !clean.all { it in '0'..'9' }) return null
    var sum = 0
    for (i in 0 until 14) {
        var digit = clean[i] - '0'
        if (i % 2 == 1) {
            digit *= 2
            if (digit > 9) digit -= 9
        }
        sum += digit
    }
    return (10 - (sum % 10)) % 10
}

fun isValidImei(imei: String): Boolean = Regex("^[0-9]{15}$").matches(normalizeImeiInput(imei))

/** Validates a 15-digit IMEI using the standard GSMA/Luhn check-digit algorithm (Unicode-safe). */
fun isValidImeiLuhn(imei: String): Boolean {
    val stripped = stripImeiLabel(imei)
    if (hasInvalidImeiChars(stripped)) return false
    val clean = normalizeImeiInput(stripped)
    if (clean.length != 15 || !clean.all { it in '0'..'9' }) return false
    val expected = computeImeiCheckDigit(clean.take(14)) ?: return false
    return (clean[14] - '0') == expected
}

/** Shared validation result used identically by manual entry, repository writes, and barcode scanning. */
data class ImeiValidationResult(
    val normalizedDigits: String,
    val hasInvalidChars: Boolean,
    val isValid: Boolean,
    val expectedCheckDigit: Int? = null,
    val errorMessage: String? = null,
) {
    val isExactLength: Boolean get() = normalizedDigits.length == 15
    val isTooLong: Boolean get() = normalizedDigits.length > 15
}

fun validateImeiInput(raw: String): ImeiValidationResult {
    val stripped = stripImeiLabel(raw)
    val invalidChars = hasInvalidImeiChars(stripped)
    val digits = normalizeImeiInput(stripped)
    if (invalidChars) {
        return ImeiValidationResult(
            normalizedDigits = digits,
            hasInvalidChars = true,
            isValid = false,
            errorMessage = "Only digits allowed (spaces, hyphens, and dots are ignored).",
        )
    }
    if (digits.length > 15) {
        return ImeiValidationResult(
            normalizedDigits = digits,
            hasInvalidChars = false,
            isValid = false,
            errorMessage = "Too many digits (${digits.length}/15). IMEI must be exactly 15 digits.",
        )
    }
    if (digits.length < 15) {
        return ImeiValidationResult(
            normalizedDigits = digits,
            hasInvalidChars = false,
            isValid = false,
            errorMessage = if (digits.isEmpty()) null else "IMEI must be exactly 15 digits (${digits.length}/15).",
        )
    }
    val expected = computeImeiCheckDigit(digits.take(14))
    val actual = digits[14] - '0'
    if (expected == null || actual != expected) {
        val hint = if (expected != null) " (expected $expected as last digit)" else ""
        return ImeiValidationResult(
            normalizedDigits = digits,
            hasInvalidChars = false,
            isValid = false,
            expectedCheckDigit = expected,
            errorMessage = "Invalid IMEI check digit: Luhn check failed$hint.",
        )
    }
    return ImeiValidationResult(
        normalizedDigits = digits,
        hasInvalidChars = false,
        isValid = true,
        expectedCheckDigit = expected,
        errorMessage = null,
    )
}

fun currentDateKeyUtc(date: Date = Date()): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("UTC")
    return sdf.format(date)
}

fun formatMoney(amount: Long, currency: String = "PKR"): String {
    val formatter = NumberFormat.getNumberInstance(Locale.US)
    return "${formatter.format(amount)} $currency"
}

fun formatShortDate(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "Just now"
    return SimpleDateFormat("dd MMM yyyy", Locale.US).format(date)
}

fun formatShortTime(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "--:--"
    return SimpleDateFormat("hh:mm a", Locale.US).format(date)
}

fun formatDateTime(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "Just now"
    return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(date)
}
