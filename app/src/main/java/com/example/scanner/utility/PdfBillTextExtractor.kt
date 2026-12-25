package com.example.scanner.utility

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Log
import com.example.data.BillCategory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Dedicated OCR-only digital PDF utility bill extractor using zero-permission document URIs.
 * Barcode scanning is intentionally removed from utility bills (Electricity & Gas).
 *
 * Strategy:
 * 1. Inspect uncompressed PDF text streams for crisp literal bill text (when present).
 * 2. Render up to the first 2 pages via Android's built-in [PdfRenderer] at high resolution.
 * 3. Run multi-pass position-aware ML Kit OCR on raw render, grayscale/contrast render,
 *    payment-slip crop, and (for Gas) the leftmost saturated-red SNGPL payment box crop.
 * 4. Merge OCR passes so MEPCO/SNGPL rules extract Ref No / Account ID and within-due-date amount.
 */
object PdfBillTextExtractor {

    private const val TAG = "PdfBillTextExtractor"
    private const val MAX_PDF_PAGES = 2
    private const val TARGET_RENDER_WIDTH_PX = 1800
    private const val MAX_RAW_PDF_BYTES = 1_500_000

    suspend fun extractFromPdfUri(
        context: Context,
        uri: Uri,
        category: BillCategory,
        companyCode: String,
        evaluationDateKeyPkt: String = PakistanClock.todayDateKey(),
    ): UtilityBillScanResult = withContext(Dispatchers.IO) {
        val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        var accumulatedText = UtilityBillScanResult(
            evaluationDateKey = evaluationDateKeyPkt,
            extractionMethod = BillExtractionMethod.PDF_TEXT,
        )
        var totalOcrLines = 0

        try {
            // 1. Optional digital text check for uncompressed PDF streams (zero third-party libs)
            val rawEmbeddedText = readRawPdfLiteralText(context, uri)
            if (rawEmbeddedText.isNotBlank()) {
                val parsedRaw = UtilityBillParser.parseOcrText(
                    fullText = rawEmbeddedText,
                    category = category,
                    companyCode = companyCode,
                    evaluationDateKeyPkt = evaluationDateKeyPkt,
                    method = BillExtractionMethod.PDF_TEXT,
                )
                if (parsedRaw.hasAnyField) {
                    accumulatedText = mergeOcrPass(accumulatedText, parsedRaw, category, companyCode, evaluationDateKeyPkt)
                }
            }

            // 2. Render PDF pages cleanly using Android PdfRenderer
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return@withContext UtilityBillScanResult(
                    evaluationDateKey = evaluationDateKeyPkt,
                    stage = UtilityScanStage.NONE,
                    extractionMethod = BillExtractionMethod.PDF_TEXT,
                    needsOcrFallback = true,
                    statusMessage = "Unable to open the selected PDF file. Please try another file or scan with camera.",
                )

            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val pageCount = renderer.pageCount.coerceAtMost(MAX_PDF_PAGES)
                    for (pageIndex in 0 until pageCount) {
                        renderer.openPage(pageIndex).use { page ->
                            val scale = (TARGET_RENDER_WIDTH_PX.toFloat() / page.width.coerceAtLeast(1))
                                .coerceIn(1.5f, 3.2f)
                            val bmpW = (page.width * scale).toInt().coerceAtLeast(1)
                            val bmpH = (page.height * scale).toInt().coerceAtLeast(1)
                            val rendered = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            var enhanced: Bitmap? = null
                            var slipCrop: Bitmap? = null
                            var slipSharp: Bitmap? = null
                            var redBoxCrop: Bitmap? = null
                            var redBoxSharp: Bitmap? = null

                            try {
                                val canvas = Canvas(rendered)
                                canvas.drawColor(Color.WHITE)
                                page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                // 2a. Position-aware OCR on crisp PDF render
                                val rawText = runOcrSafe(textRecognizer, rendered, pageIndex, "raw")
                                if (rawText != null && rawText.text.isNotBlank()) {
                                    val positioned = BillImagePreprocessor.toPositionedLines(rawText)
                                    totalOcrLines += positioned.size
                                    val parsedOcr = UtilityBillParser.parseOcrText(
                                        fullText = rawText.text,
                                        category = category,
                                        companyCode = companyCode,
                                        evaluationDateKeyPkt = evaluationDateKeyPkt,
                                        positionedLines = positioned,
                                        method = BillExtractionMethod.PDF_TEXT,
                                    )
                                    accumulatedText = mergeOcrPass(
                                        accumulatedText,
                                        parsedOcr,
                                        category,
                                        companyCode,
                                        evaluationDateKeyPkt,
                                    )
                                }

                                // 2b. Secondary grayscale+contrast pass if ID or within-due-date amount is missing
                                if (!hasCoreFields(accumulatedText)) {
                                    enhanced = BillImagePreprocessor.enhanceForBillOcr(rendered)
                                    val enhancedText = runOcrSafe(textRecognizer, enhanced, pageIndex, "enhanced")
                                    if (enhancedText != null && enhancedText.text.isNotBlank()) {
                                        val positioned = BillImagePreprocessor.toPositionedLines(enhancedText)
                                        totalOcrLines = maxOf(totalOcrLines, positioned.size)
                                        val parsedEnh = UtilityBillParser.parseOcrText(
                                            fullText = enhancedText.text,
                                            category = category,
                                            companyCode = companyCode,
                                            evaluationDateKeyPkt = evaluationDateKeyPkt,
                                            positionedLines = positioned,
                                            method = BillExtractionMethod.PDF_TEXT,
                                        )
                                        accumulatedText = mergeOcrPass(
                                            accumulatedText,
                                            parsedEnh,
                                            category,
                                            companyCode,
                                            evaluationDateKeyPkt,
                                        )
                                    }
                                }

                                // 2c. Focused payment-slip crop pass (lower half Electricity / middle band Gas)
                                if (!hasCoreFields(accumulatedText)) {
                                    val sourceForCrop = enhanced ?: rendered
                                    slipCrop = if (category == BillCategory.GAS) {
                                        BillImagePreprocessor.cropVerticalBand(sourceForCrop, 0.08f, 0.65f)
                                    } else {
                                        BillImagePreprocessor.cropPaymentSlipRegion(sourceForCrop)
                                    }
                                    slipSharp = BillImagePreprocessor.sharpenGrayscaleCrop(slipCrop)
                                    val slipText = runOcrSafe(textRecognizer, slipSharp, pageIndex, "slip")
                                    if (slipText != null && slipText.text.isNotBlank()) {
                                        val positioned = BillImagePreprocessor.toPositionedLines(slipText)
                                        val parsedSlip = UtilityBillParser.parseOcrText(
                                            fullText = slipText.text,
                                            category = category,
                                            companyCode = companyCode,
                                            evaluationDateKeyPkt = evaluationDateKeyPkt,
                                            positionedLines = positioned,
                                            method = BillExtractionMethod.PDF_TEXT,
                                        )
                                        accumulatedText = mergeOcrPass(
                                            accumulatedText,
                                            parsedSlip,
                                            category,
                                            companyCode,
                                            evaluationDateKeyPkt,
                                        )
                                    }
                                }

                                // 2d. Gas-specific leftmost red payment box crop for overlapping SNGPL digits
                                if (category == BillCategory.GAS && accumulatedText.schedule.payableWithinDueDate == null) {
                                    redBoxCrop = BillImagePreprocessor.cropFirstRedBoxRegion(rendered)
                                    if (redBoxCrop != null) {
                                        redBoxSharp = BillImagePreprocessor.sharpenGrayscaleCrop(redBoxCrop)
                                        val redText = runOcrSafe(textRecognizer, redBoxSharp, pageIndex, "redBox")
                                        if (redText != null && redText.text.isNotBlank()) {
                                            val positioned = BillImagePreprocessor.toPositionedLines(redText)
                                            val parsedRed = UtilityBillParser.parseOcrText(
                                                fullText = "Payable within Due Date\n${redText.text}",
                                                category = category,
                                                companyCode = companyCode,
                                                evaluationDateKeyPkt = evaluationDateKeyPkt,
                                                positionedLines = positioned,
                                                method = BillExtractionMethod.PDF_TEXT,
                                            )
                                            accumulatedText = mergeOcrPass(
                                                accumulatedText,
                                                parsedRed,
                                                category,
                                                companyCode,
                                                evaluationDateKeyPkt,
                                            )
                                        }
                                    }
                                }
                            } finally {
                                redBoxSharp?.takeIf { it !== redBoxCrop }?.recycle()
                                redBoxCrop?.recycle()
                                slipSharp?.takeIf { it !== slipCrop }?.recycle()
                                slipCrop?.recycle()
                                enhanced?.recycle()
                                rendered.recycle()
                            }
                        }
                    }
                }
            }

            val report = (accumulatedText.diagnosticReport ?: UtilityScanDiagnosticReport(
                provider = companyCode,
                method = BillExtractionMethod.PDF_TEXT,
            )).copy(
                method = BillExtractionMethod.PDF_TEXT,
                ocrLineCount = maxOf(accumulatedText.diagnosticReport?.ocrLineCount ?: 0, totalOcrLines),
            )
            UtilityScanDiagnostics.lastReport = report
            accumulatedText.copy(
                dueDateKey = null,
                amount = accumulatedText.schedule.payableWithinDueDate,
                extractionMethod = BillExtractionMethod.PDF_TEXT,
                diagnosticReport = report,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to process PDF bill: ${e.message}")
            UtilityBillScanResult(
                evaluationDateKey = evaluationDateKeyPkt,
                stage = UtilityScanStage.NONE,
                extractionMethod = BillExtractionMethod.PDF_TEXT,
                needsOcrFallback = true,
                statusMessage = "Could not read PDF (${e.localizedMessage ?: "unsupported or encrypted file"}). Scan the printed bill or enter manually.",
            )
        } finally {
            textRecognizer.close()
        }
    }

    private fun hasCoreFields(result: UtilityBillScanResult): Boolean =
        !result.identifier.isNullOrBlank() && result.schedule.payableWithinDueDate != null

    private fun mergeOcrPass(
        current: UtilityBillScanResult,
        next: UtilityBillScanResult,
        category: BillCategory,
        companyCode: String,
        evaluationDateKeyPkt: String,
    ): UtilityBillScanResult = UtilityBillParser.mergeOcrResults(
        primary = current,
        secondary = next,
        category = category,
        companyCode = companyCode,
        evaluationDateKeyPkt = evaluationDateKeyPkt,
    )

    private fun runOcrSafe(
        textRecognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap,
        pageIndex: Int,
        pass: String,
    ): com.google.mlkit.vision.text.Text? = try {
        Tasks.await(textRecognizer.process(InputImage.fromBitmap(bitmap, 0)))
    } catch (e: Exception) {
        Log.w(TAG, "PDF OCR $pass error on page $pageIndex: ${e.message}")
        null
    }

    /**
     * Best-effort extraction of literal parenthesized text strings from uncompressed PDF streams
     * (handles simple digital PDFs before falling back to high-res PdfRenderer + OCR).
     */
    internal fun extractLiteralTextFromPdfBytes(bytes: ByteArray): String {
        val ascii = String(bytes, Charsets.ISO_8859_1)
        val regex = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj""")
        val chunks = mutableListOf<String>()
        regex.findAll(ascii).forEach { match ->
            val cleaned = match.groupValues[1]
                .replace("\\(", "(")
                .replace("\\)", ")")
                .replace("\\\\", "\\")
                .trim()
            if (cleaned.length >= 2 && cleaned.any { it.isLetterOrDigit() }) {
                chunks.add(cleaned)
            }
        }
        return if (chunks.size >= 4) chunks.joinToString("\n") else ""
    }

    private fun readRawPdfLiteralText(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (total < MAX_RAW_PDF_BYTES) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                extractLiteralTextFromPdfBytes(out.toByteArray())
            }.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
