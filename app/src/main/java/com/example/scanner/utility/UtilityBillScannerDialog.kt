package com.example.scanner.utility

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.data.BillCategory
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBg
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberBg
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

private const val LOG_TAG = "UtilityBillOcrScanner"

private enum class UtilityOcrState {
    PREVIEW,
    PROCESSING,
    REVIEW,
}

/**
 * Dedicated OCR-only scanner for Pakistani Electricity (MEPCO/WAPDA) and Gas (SNGPL/SSGC) bills.
 *
 * Completely independent from the Inventory IMEI barcode scanner.
 * - NO barcode decoding is performed here (printed barcodes on bills are ignored).
 * - Uses CameraX ImageCapture, zero-permission Photo Picker (Gallery), or PDF import.
 * - Runs multi-pass preprocessed ML Kit Text Recognition:
 *   1. Upright scaled image
 *   2. Grayscale + contrast-enhanced image (suppresses green/red bill shading)
 *   3. Targeted payment-slip crop (lower half for Electricity, middle band for Gas)
 *   4. SNGPL leftmost red-box crop (isolates "Payable within Due Date (Rs.)")
 * - Extracts ONLY Reference No / Account ID + Payable Within Due Date amount.
 * - Due Date is NEVER auto-filled (staff always selects it manually via calendar picker).
 */
@Composable
fun UtilityBillScannerDialog(
    category: BillCategory,
    companyCode: String,
    onDismiss: () -> Unit,
    onApplyResult: (UtilityBillScanResult) -> Unit,
) {
    val context = LocalContext.current
    val rule = remember(category, companyCode) {
        UtilityProviderRegistry.ruleFor(category, companyCode)
    }
    val coroutineScope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        Log.i(LOG_TAG, "Camera permission granted=$granted for $companyCode OCR")
    }

    LaunchedEffect(Unit) {
        if (!hasPermission && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var ocrState by remember { mutableStateOf(UtilityOcrState.PREVIEW) }
    var processingLabel by remember { mutableStateOf("Reading bill text...") }
    var ocrResult by remember { mutableStateOf(UtilityBillScanResult()) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var sessionNonce by remember { mutableIntStateOf(0) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var showDebugDiagnostics by remember { mutableStateOf(false) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            captureExecutor.shutdown()
        }
    }

    val runBitmapOcrPipeline: (Bitmap, String) -> Unit = { sourceBitmap, sourceLabel ->
        ocrState = UtilityOcrState.PROCESSING
        processingLabel = "Enhancing $companyCode bill & reading text..."
        cameraError = null
        coroutineScope.launch {
            val extracted = withContext(Dispatchers.Default) {
                runMultiPassBillOcr(
                    source = sourceBitmap,
                    category = category,
                    companyCode = companyCode,
                    sourceLabel = sourceLabel,
                )
            }
            if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
            ocrResult = extracted
            ocrState = UtilityOcrState.REVIEW
            if (BuildConfig.DEBUG) {
                Log.d(
                    LOG_TAG,
                    "OCR complete ($sourceLabel) $companyCode: id=${extracted.identifier}, withinDue=${extracted.schedule.payableWithinDueDate}",
                )
            }
        }
    }

    // Zero-permission Android Photo Picker for selecting an existing bill photo from Gallery
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ocrState = UtilityOcrState.PROCESSING
        processingLabel = "Loading bill photo..."
        coroutineScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                BillImagePreprocessor.loadUprightBitmapFromUri(context, uri)
            }
            if (loaded == null) {
                ocrResult = UtilityBillScanResult(
                    extractionMethod = BillExtractionMethod.OCR,
                    statusMessage = "Could not open the selected image. Try another photo or capture directly.",
                )
                ocrState = UtilityOcrState.REVIEW
            } else {
                runBitmapOcrPipeline(loaded, "Gallery Photo")
            }
        }
    }

    // Digital PDF bill import
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ocrState = UtilityOcrState.PROCESSING
        processingLabel = "Extracting $companyCode PDF Bill..."
        coroutineScope.launch {
            val pdfResult = PdfBillTextExtractor.extractFromPdfUri(
                context = context,
                uri = uri,
                category = category,
                companyCode = companyCode,
            )
            ocrResult = sanitizeForManualDueDate(pdfResult, rule)
            ocrState = UtilityOcrState.REVIEW
        }
    }

    val captureBillPhoto: () -> Unit = {
        val capture = imageCaptureRef
        if (capture == null) {
            cameraError = "Camera is still initializing. Please try again."
        } else {
            ocrState = UtilityOcrState.PROCESSING
            processingLabel = "Capturing crisp bill photo..."
            capture.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val upright = BillImagePreprocessor.toUprightBitmap(image)
                        image.close()
                        ContextCompat.getMainExecutor(context).execute {
                            if (upright == null) {
                                ocrResult = UtilityBillScanResult(
                                    extractionMethod = BillExtractionMethod.OCR,
                                    statusMessage = "Captured image could not be processed. Please retake in better light.",
                                )
                                ocrState = UtilityOcrState.REVIEW
                            } else {
                                runBitmapOcrPipeline(upright, "Camera Capture")
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.w(LOG_TAG, "Bill capture failed: ${exception.message}")
                        ContextCompat.getMainExecutor(context).execute {
                            ocrResult = UtilityBillScanResult(
                                extractionMethod = BillExtractionMethod.OCR,
                                statusMessage = "Failed to capture photo. Please hold steady and try again.",
                            )
                            ocrState = UtilityOcrState.REVIEW
                        }
                    }
                },
            )
        }
    }

    val resetToPreview: () -> Unit = {
        ocrResult = UtilityBillScanResult()
        cameraError = null
        ocrState = UtilityOcrState.PREVIEW
        sessionNonce += 1
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            when {
                ocrState == UtilityOcrState.PROCESSING || ocrState == UtilityOcrState.REVIEW -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0F172A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(bottom = 210.dp, start = 24.dp, end = 24.dp),
                        ) {
                            if (ocrState == UtilityOcrState.PROCESSING) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(48.dp))
                                Text(
                                    text = processingLabel,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    textAlign = TextAlign.Center,
                                )
                            } else {
                                val hasAnyOcr = !ocrResult.identifier.isNullOrBlank() ||
                                    ocrResult.schedule.payableWithinDueDate != null
                                Icon(
                                    imageVector = if (hasAnyOcr) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = if (!ocrResult.identifier.isNullOrBlank() && ocrResult.schedule.payableWithinDueDate != null) {
                                        ProfitGreen
                                    } else {
                                        WarningAmber
                                    },
                                    modifier = Modifier.size(64.dp),
                                )
                                Text(
                                    text = if (hasAnyOcr) "OCR Scan Complete" else "Low Confidence OCR",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                                Text(
                                    text = if (category == BillCategory.GAS) {
                                        "Reads Account ID & red Payable Within Due Date box only (barcodes ignored)."
                                    } else {
                                        "Reads Reference No & Within Due Date amount only (barcodes ignored)."
                                    },
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }

                !hasPermission -> {
                    OcrPermissionPromptOverlay(
                        companyCode = companyCode,
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onPickGallery = {
                            galleryPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onImportPdf = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                        onDismiss = onDismiss,
                    )
                }

                cameraError != null -> {
                    OcrCameraErrorOverlay(
                        message = cameraError.orEmpty(),
                        onRetry = resetToPreview,
                        onPickGallery = {
                            galleryPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onImportPdf = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                        onManual = onDismiss,
                    )
                }

                else -> {
                    OcrCameraCaptureView(
                        sessionNonce = sessionNonce,
                        torchEnabled = torchEnabled,
                        onCameraReady = { cam, capture, err ->
                            imageCaptureRef = capture
                            hasFlash = cam?.cameraInfo?.hasFlashUnit() == true
                            if (err != null) {
                                cameraError = err
                                Log.e(LOG_TAG, "OCR camera init error for $companyCode: $err")
                            }
                        },
                    )

                    // Framing guide tailored to printed bill area (NOT a barcode line)
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = 140.dp, start = 20.dp, end = 20.dp)
                            .fillMaxWidth()
                            .height(230.dp)
                            .border(
                                width = 2.dp,
                                color = Color.White.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(18.dp),
                            ),
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = if (category == BillCategory.GAS) {
                                    "Frame Account ID & the 3 payment boxes"
                                } else {
                                    "Frame Reference No & Payable Within Due Date box"
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Top Header Overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("utility_scanner_close"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close bill scanner", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "OCR Scan $companyCode Bill",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                    )
                    Text(
                        text = "${rule.identifierLabel} + Within Due Amount • OCR Only",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                    )
                }
                IconButton(
                    onClick = {
                        galleryPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    modifier = Modifier.testTag("utility_scanner_gallery"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = "Choose bill photo from gallery",
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                    modifier = Modifier.testTag("utility_scanner_import_pdf"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PictureAsPdf,
                        contentDescription = "Import bill PDF",
                        tint = Color.White,
                    )
                }
                if (hasPermission && hasFlash && cameraError == null && ocrState == UtilityOcrState.PREVIEW) {
                    IconButton(
                        onClick = { torchEnabled = !torchEnabled },
                        modifier = Modifier.testTag("utility_scanner_torch"),
                    ) {
                        Icon(
                            imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            contentDescription = if (torchEnabled) "Turn off flashlight" else "Turn on flashlight",
                            tint = if (torchEnabled) WarningAmber else Color.White,
                        )
                    }
                }
            }

            // Bottom Controls / Review Card
            if ((hasPermission && cameraError == null) || ocrState != UtilityOcrState.PREVIEW) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp),
                ) {
                    UtilityOcrBottomCard(
                        state = ocrState,
                        category = category,
                        rule = rule,
                        result = ocrResult,
                        showDebugDiagnostics = showDebugDiagnostics,
                        onToggleDebugDiagnostics = { showDebugDiagnostics = !showDebugDiagnostics },
                        onCancel = onDismiss,
                        onRetake = resetToPreview,
                        onCapture = captureBillPhoto,
                        onPickGallery = {
                            galleryPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onApply = { onApplyResult(ocrResult) },
                    )
                }
            }
        }
    }
}

@Composable
private fun UtilityOcrBottomCard(
    state: UtilityOcrState,
    category: BillCategory,
    rule: UtilityProviderRule,
    result: UtilityBillScanResult,
    showDebugDiagnostics: Boolean,
    onToggleDebugDiagnostics: () -> Unit,
    onCancel: () -> Unit,
    onRetake: () -> Unit,
    onCapture: () -> Unit,
    onPickGallery: () -> Unit,
    onApply: () -> Unit,
) {
    val withinDueAmount = result.schedule.payableWithinDueDate
    val hasId = !result.identifier.isNullOrBlank()
    val hasAmount = withinDueAmount != null
    val bothReady = hasId && hasAmount
    val hasAny = hasId || hasAmount

    val accent = when {
        state != UtilityOcrState.REVIEW -> MaterialTheme.colorScheme.primary
        bothReady -> ProfitGreen
        hasAny -> WarningAmber
        else -> WarningAmber
    }
    val badgeBg = when {
        state != UtilityOcrState.REVIEW -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        bothReady -> ProfitGreenBg
        else -> WarningAmberBg
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, accent),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = when (state) {
                            UtilityOcrState.PREVIEW -> "Ready for OCR Capture"
                            UtilityOcrState.PROCESSING -> "Running Multi-Pass OCR..."
                            UtilityOcrState.REVIEW -> when {
                                bothReady -> "OCR Fields Extracted"
                                hasAny -> "Partial OCR — Verify Manually"
                                else -> "Enter Fields Manually"
                            }
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (state == UtilityOcrState.PROCESSING) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = accent)
                }
            }

            if (state == UtilityOcrState.PREVIEW) {
                Text(
                    text = if (category == BillCategory.GAS) {
                        "Hold steady over the Account ID and the red Payable Within Due Date box. Barcodes are automatically ignored."
                    } else {
                        "Hold steady over the printed Reference No and Payable Within Due Date box. Barcodes are automatically ignored."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPickGallery,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("utility_ocr_gallery_btn"),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Gallery", maxLines = 1)
                    }
                    Button(
                        onClick = onCapture,
                        modifier = Modifier.weight(1.3f).height(48.dp).testTag("utility_ocr_capture_btn"),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Capture Bill", maxLines = 1, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (state == UtilityOcrState.REVIEW) {
                if (result.statusMessage.isNotBlank()) {
                    Text(
                        text = result.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OcrFieldStatusRow(
                    label = rule.identifierLabel,
                    value = result.identifier,
                )
                OcrFieldStatusRow(
                    label = "Within Due Amount (PKR)",
                    value = withinDueAmount?.toString(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Due Date",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Select manually on form",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = WarningAmber,
                    )
                }

                if (UtilityScanDiagnostics.lastReport != null || result.diagnosticReport != null) {
                    TextButton(
                        onClick = onToggleDebugDiagnostics,
                        modifier = Modifier.testTag("utility_debug_diagnostics_toggle"),
                    ) {
                        Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Open OCR Diagnostics", style = MaterialTheme.typography.labelSmall)
                    }
                    if (showDebugDiagnostics) {
                        UtilityBillDiagnosticsDialog(
                            report = result.diagnosticReport ?: UtilityScanDiagnostics.lastReport,
                            onDismiss = onToggleDebugDiagnostics,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onRetake,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("utility_rescan"),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Retake", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onPickGallery,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("utility_retry_gallery"),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Gallery", maxLines = 1)
                    }
                }
                if (hasAny) {
                    Button(
                        onClick = onApply,
                        colors = ButtonDefaults.buttonColors(containerColor = ProfitGreen, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("utility_apply_scan"),
                    ) {
                        Text(
                            text = if (bothReady) {
                                "Use Extracted Values & Pick Due Date"
                            } else {
                                "Use Detected Field & Complete Manually"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("utility_enter_manually"),
                    ) {
                        Text("Enter Manually")
                    }
                }
            }
        }
    }
}

@Composable
private fun OcrFieldStatusRow(label: String, value: String?) {
    val found = !value.isNullOrBlank()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            color = if (found) ProfitGreenBg else WarningAmberBg,
            shape = RoundedCornerShape(6.dp),
        ) {
            Text(
                text = if (found) value.orEmpty() else "Not detected",
                style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                color = if (found) ProfitGreen else WarningAmber,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun OcrPermissionPromptOverlay(
    companyCode: String,
    onRequestPermission: () -> Unit,
    onPickGallery: () -> Unit,
    onImportPdf: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.DocumentScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            "Camera Permission Needed",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Allow camera access to capture your $companyCode bill for OCR text extraction, or pick a bill photo from Gallery / PDF.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text("Allow Camera Access")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPickGallery, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Choose Photo from Gallery", color = Color.White)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onImportPdf, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Import PDF Bill", color = Color.White)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("Enter Manually", color = Color.White)
        }
    }
}

@Composable
private fun OcrCameraErrorOverlay(
    message: String,
    onRetry: () -> Unit,
    onPickGallery: () -> Unit,
    onImportPdf: () -> Unit,
    onManual: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.DocumentScanner, contentDescription = null, tint = ErrorCrimson, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("Camera Unavailable", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Retry Camera") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPickGallery, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Choose Photo from Gallery", color = Color.White)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onImportPdf, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Import PDF Bill", color = Color.White)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onManual, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("Enter Manually", color = Color.White)
        }
    }
}

@Composable
private fun OcrCameraCaptureView(
    sessionNonce: Int,
    torchEnabled: Boolean,
    onCameraReady: (Camera?, ImageCapture?, String?) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var cameraInstance by remember(sessionNonce) { mutableStateOf<Camera?>(null) }

    LaunchedEffect(torchEnabled, cameraInstance) {
        cameraInstance?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(torchEnabled)
            }
        }
    }

    DisposableEffect(lifecycleOwner, sessionNonce) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val cameraProvider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setTargetResolution(Size(1920, 1440))
                    .build()

                cameraProvider.unbindAll()
                val cam = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture,
                )
                cameraInstance = cam
                onCameraReady(cam, imageCapture, null)
            } catch (e: Exception) {
                onCameraReady(null, null, e.localizedMessage ?: "Failed to initialize rear camera.")
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            try {
                cameraInstance?.cameraControl?.enableTorch(false)
                providerFuture.get().unbindAll()
            } catch (_: Exception) {
            }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * Executes multi-pass ML Kit OCR on a captured/selected bill image:
 * - Pass 1: Upright scaled image (raw)
 * - Pass 2: Grayscale + high-contrast enhancement
 * - Pass 3: Cropped payment region (lower half for Electricity, top/middle band for Gas) sharpened
 * - Pass 4 (Gas/SNGPL): Automatically detected leftmost RED box ("Payable within Due Date (Rs.)")
 *
 * Strictly enforces:
 * - NO barcode reading
 * - ONLY Reference No / Account ID + Payable Within Due Date amount are surfaced for autofill
 * - Due Date is NEVER auto-filled (always remains manual)
 */
private fun runMultiPassBillOcr(
    source: Bitmap,
    category: BillCategory,
    companyCode: String,
    sourceLabel: String,
): UtilityBillScanResult {
    val rule = UtilityProviderRegistry.ruleFor(category, companyCode)
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    var bestId: String? = null
    var bestIdConfidence = ScanConfidence.LOW
    var bestWithinDue: Long? = null
    var bestSchedule = BillPaymentSchedule()
    var lastReport: UtilityScanDiagnosticReport? = null
    var combinedLineCount = 0

    fun processBitmapPass(bitmap: Bitmap) {
        val visionText = try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
        } catch (e: Exception) {
            Log.w(LOG_TAG, "OCR pass error: ${e.message}")
            return
        }
        val positioned = BillImagePreprocessor.toPositionedLines(visionText)
        val rawText = visionText.text
        if (rawText.isBlank() && positioned.isEmpty()) return

        combinedLineCount = maxOf(combinedLineCount, positioned.size)
        val parsed = UtilityBillParser.parseOcrText(
            fullText = rawText,
            category = category,
            companyCode = companyCode,
            positionedLines = positioned,
            method = BillExtractionMethod.OCR,
        )
        lastReport = parsed.diagnosticReport ?: lastReport

        if (!parsed.identifier.isNullOrBlank()) {
            val betterConfidence = bestId == null ||
                parsed.identifierConfidence.ordinal < bestIdConfidence.ordinal
            if (betterConfidence) {
                bestId = parsed.identifier
                bestIdConfidence = parsed.identifierConfidence
            }
        }
        val passWithin = parsed.schedule.payableWithinDueDate
        if (passWithin != null && bestWithinDue == null) {
            bestWithinDue = passWithin
        }
        bestSchedule = bestSchedule.mergeWith(parsed.schedule)
    }

    val scaled = BillImagePreprocessor.scaleForOcr(source, minWidth = 1100, maxDimension = 2200)
    try {
        // Pass 1: Upright scaled image (raw)
        processBitmapPass(scaled)

        // Pass 2: Grayscale + high-contrast enhancement (handles green/red shaded boxes)
        val enhanced = BillImagePreprocessor.enhanceForBillOcr(scaled, contrast = 1.54f, brightness = -26f)
        try {
            processBitmapPass(enhanced)
        } finally {
            enhanced.recycle()
        }

        // Pass 3: Dedicated cropped payment-slip / header pass when either field is still missing
        if (bestId == null || bestWithinDue == null) {
            val regionCrop = if (category == BillCategory.ELECTRICITY) {
                BillImagePreprocessor.cropPaymentSlipRegion(scaled, startFraction = 0.48f)
            } else {
                BillImagePreprocessor.cropVerticalBand(scaled, startFraction = 0.08f, endFraction = 0.65f)
            }
            val regionEnhanced = BillImagePreprocessor.enhanceForBillOcr(regionCrop, contrast = 1.62f, brightness = -28f)
            val regionSharpened = BillImagePreprocessor.sharpenGrayscaleCrop(regionEnhanced)
            try {
                processBitmapPass(regionSharpened)
            } finally {
                if (regionSharpened !== regionEnhanced) regionSharpened.recycle()
                regionEnhanced.recycle()
                if (regionCrop !== scaled) regionCrop.recycle()
            }
        }

        // Pass 4 (SNGPL / Gas): Isolate leftmost RED box ("Payable within Due Date (Rs.)")
        if (category == BillCategory.GAS && bestWithinDue == null) {
            val redBox = BillImagePreprocessor.cropFirstRedBoxRegion(scaled)
            if (redBox != null) {
                val redBoxScaled = BillImagePreprocessor.scaleForOcr(redBox, minWidth = 700, maxDimension = 1400)
                val redBoxGray = BillImagePreprocessor.enhanceForBillOcr(redBoxScaled, contrast = 1.65f, brightness = -24f)
                val redBoxSharp = BillImagePreprocessor.sharpenGrayscaleCrop(redBoxGray)
                try {
                    processBitmapPass(redBoxSharp)
                } finally {
                    if (redBoxSharp !== redBoxGray) redBoxSharp.recycle()
                    redBoxGray.recycle()
                    if (redBoxScaled !== redBox) redBoxScaled.recycle()
                    redBox.recycle()
                }
            }
        }
    } finally {
        if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        recognizer.close()
    }

    val finalSchedule = bestSchedule.copy(
        payableWithinDueDate = bestWithinDue,
    )
    val confidence = when {
        bestId != null && bestWithinDue != null -> ScanConfidence.HIGH.storageKey
        bestId != null || bestWithinDue != null -> ScanConfidence.MEDIUM.storageKey
        else -> ScanConfidence.LOW.storageKey
    }
    val statusMsg = when {
        bestId != null && bestWithinDue != null ->
            "Extracted ${rule.identifierLabel} and Payable Within Due Date ($sourceLabel). Please select Due Date manually."
        bestId != null ->
            "Extracted ${rule.identifierLabel} ($sourceLabel). Within Due Date amount was unclear — enter it and Due Date manually."
        bestWithinDue != null ->
            "Extracted Payable Within Due Date ($sourceLabel). ${rule.identifierLabel} was unclear — enter it and Due Date manually."
        else ->
            "OCR confidence was low ($sourceLabel). Fields left empty — retake in good lighting or enter manually."
    }

    val finalReport = lastReport?.copy(
        method = BillExtractionMethod.OCR,
        ocrLineCount = maxOf(lastReport?.ocrLineCount ?: 0, combinedLineCount),
        extractedIdentifier = bestId,
        finalSelectedAmount = bestWithinDue,
        selectedStage = if (bestWithinDue != null) PaymentStage.WITHIN_DUE_DATE.displayLabel else "Manual entry required",
    )
    if (finalReport != null) UtilityScanDiagnostics.lastReport = finalReport

    return UtilityBillScanResult(
        identifier = bestId,
        identifierConfidence = bestIdConfidence,
        amount = bestWithinDue, // Strictly within-due-date amount ONLY
        dueDateKey = null, // Due Date MUST remain empty until manually picked!
        schedule = finalSchedule,
        paymentStage = if (bestWithinDue != null) PaymentStage.WITHIN_DUE_DATE else PaymentStage.MANUAL_REVIEW_REQUIRED,
        needsManualVerification = bestId == null || bestWithinDue == null,
        scanConfidence = confidence,
        extractionMethod = BillExtractionMethod.OCR,
        diagnosticReport = finalReport,
        statusMessage = statusMsg,
    )
}

/** Ensures Due Date is never auto-filled from PDF imports and only within-due amount is prioritized. */
private fun sanitizeForManualDueDate(raw: UtilityBillScanResult, rule: UtilityProviderRule): UtilityBillScanResult {
    val withinDue = raw.schedule.payableWithinDueDate
    val msg = when {
        !raw.identifier.isNullOrBlank() && withinDue != null ->
            "Extracted ${rule.identifierLabel} and Payable Within Due Date from PDF. Please select Due Date manually."
        !raw.identifier.isNullOrBlank() || withinDue != null ->
            "Partial data extracted from PDF. Please complete any missing fields and select Due Date manually."
        else ->
            raw.statusMessage.ifBlank { "Could not extract fields from PDF. Please enter manually." }
    }
    return raw.copy(
        amount = withinDue,
        dueDateKey = null,
        paymentStage = if (withinDue != null) PaymentStage.WITHIN_DUE_DATE else PaymentStage.MANUAL_REVIEW_REQUIRED,
        statusMessage = msg,
    )
}
