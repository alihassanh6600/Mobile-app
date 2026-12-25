package com.example.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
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
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ErrorCrimsonBg
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBg
import com.example.ui.theme.WarningAmber
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun ImeiScannerDialog(
    onDismiss: () -> Unit,
    onImeiSelected: (String) -> Unit,
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission && !permissionRequested) {
            permissionRequested = true
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    var detectedImeis by remember { mutableStateOf<List<String>>(emptyList()) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var detectedFormat by remember { mutableStateOf("") }
    var isScanning by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ScannerScaffold(
            title = "Scan IMEI Barcode / QR",
            subtitle = "Supports Code 128, Code 39, EAN-13/8, UPC-A/E, ITF, QR & Data Matrix",
            hasPermission = hasPermission,
            onRequestPermission = { launcher.launch(Manifest.permission.CAMERA) },
            onDismiss = onDismiss,
            cameraContent = { torchEnabled, cameraRefCallback ->
                if (isScanning) {
                    CameraBarcodeAnalyzerView(
                        includeUpcE = true,
                        onCameraReady = cameraRefCallback,
                        onBarcodeDetected = { raw, formatName ->
                            val extraction = ScanParsers.extractImeis(raw)
                            detectedFormat = formatName
                            if (extraction.validImeis.isNotEmpty()) {
                                detectedImeis = extraction.validImeis
                                scanError = null
                                isScanning = false
                            } else if (extraction.invalidCandidate != null) {
                                scanError = "Code '${extraction.invalidCandidate}' failed Luhn IMEI validation. Please rescan the 15-digit IMEI label."
                                isScanning = false
                            } else {
                                scanError = "No valid 15-digit IMEI found in this $formatName code. Try scanning the IMEI barcode again."
                                isScanning = false
                            }
                        },
                        torchEnabled = torchEnabled,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0F172A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (detectedImeis.isNotEmpty()) Icons.Filled.CheckCircle else Icons.Filled.QrCodeScanner,
                            contentDescription = null,
                            tint = if (detectedImeis.isNotEmpty()) ProfitGreen else WarningAmber,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            },
            bottomPanel = {
                when {
                    detectedImeis.size > 1 -> {
                        ResultBannerCard(
                            title = "Multiple IMEIs Detected ($detectedFormat)",
                            accent = ProfitGreen,
                            bg = ProfitGreenBg,
                        ) {
                            Text(
                                "Select which IMEI to fill into the form:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            detectedImeis.forEachIndexed { idx, imei ->
                                Button(
                                    onClick = { onImeiSelected(imei) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("pick_imei_${idx + 1}"),
                                ) {
                                    Text("Use IMEI ${idx + 1}: $imei", style = MonoDataStyle)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    detectedImeis = emptyList()
                                    scanError = null
                                    isScanning = true
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Rescan")
                            }
                        }
                    }

                    detectedImeis.size == 1 -> {
                        val imei = detectedImeis.first()
                        ResultBannerCard(
                            title = "Valid IMEI Found ($detectedFormat)",
                            accent = ProfitGreen,
                            bg = ProfitGreenBg,
                        ) {
                            Text(
                                text = imei,
                                style = MonoDataStyle.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Verified with 15-digit Luhn checksum.",
                                style = MaterialTheme.typography.labelSmall,
                                color = ProfitGreen,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        detectedImeis = emptyList()
                                        scanError = null
                                        isScanning = true
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("imei_rescan_button"),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Rescan")
                                }
                                Button(
                                    onClick = { onImeiSelected(imei) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ProfitGreen, contentColor = Color.White),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("imei_use_button"),
                                ) {
                                    Text("Use IMEI")
                                }
                            }
                        }
                    }

                    !scanError.isNullOrBlank() -> {
                        ResultBannerCard(
                            title = "Unreadable or Invalid IMEI",
                            accent = ErrorCrimson,
                            bg = ErrorCrimsonBg,
                        ) {
                            Text(
                                text = scanError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = ErrorCrimson,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) {
                                    Text("Cancel")
                                }
                                Button(
                                    onClick = {
                                        scanError = null
                                        isScanning = true
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("imei_retry_scan_button"),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Rescan")
                                }
                            }
                        }
                    }

                    else -> {
                        ScanHintCard(
                            text = "Point the rear camera steadily at the mobile box IMEI barcode, QR code, or Data Matrix.",
                            onCancel = onDismiss,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun ScannerScaffold(
    title: String,
    subtitle: String,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onDismiss: () -> Unit,
    cameraContent: @Composable (torchEnabled: Boolean, onCameraReady: (Camera?) -> Unit) -> Unit,
    bottomPanel: @Composable () -> Unit,
) {
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (hasPermission) {
            cameraContent(torchEnabled) { cam ->
                hasFlash = cam?.cameraInfo?.hasFlashUnit() == true
            }
            // Center reticle guide
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 120.dp)
                    .size(width = 270.dp, height = 170.dp)
                    .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(18.dp)),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0F172A))
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.CameraAlt,
                    contentDescription = "Camera permission required",
                    tint = Color.White,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Camera Permission Required",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Allow rear camera access to scan mobile box IMEI barcodes or QR codes. Manual entry remains available anytime.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("grant_camera_permission_button"),
                ) {
                    Text("Allow Camera Access")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text("Cancel & Enter Manually", color = Color.White)
                }
            }
        }

        // Top Bar Overlay
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("scanner_close_button"),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Cancel scanning", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.78f), maxLines = 1)
            }
            if (hasPermission && hasFlash) {
                IconButton(
                    onClick = { torchEnabled = !torchEnabled },
                    modifier = Modifier.testTag("scanner_torch_button"),
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = if (torchEnabled) "Turn off flashlight" else "Turn on flashlight",
                        tint = if (torchEnabled) WarningAmber else Color.White,
                    )
                }
            }
        }

        // Bottom Controls Overlay
        if (hasPermission) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                bottomPanel()
            }
        }
    }
}

@Composable
private fun ScanHintCard(text: String, onCancel: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("cancel_scan_button"),
            ) {
                Text("Cancel Scanning")
            }
        }
    }
}

@Composable
private fun ResultBannerCard(
    title: String,
    accent: Color,
    bg: Color,
    content: @Composable () -> Unit,
) {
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
            Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            content()
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraBarcodeAnalyzerView(
    includeUpcE: Boolean,
    torchEnabled: Boolean,
    onCameraReady: (Camera?) -> Unit,
    onBarcodeDetected: (rawValue: String, formatName: String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context) }

    val barcodeFormats = remember(includeUpcE) {
        val formats = mutableListOf(
            Barcode.FORMAT_CODE_128,
            Barcode.FORMAT_CODE_39,
            Barcode.FORMAT_EAN_13,
            Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A,
            Barcode.FORMAT_ITF,
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_DATA_MATRIX,
        )
        if (includeUpcE) formats.add(Barcode.FORMAT_UPC_E)
        formats
    }

    val barcodeScanner = remember(barcodeFormats) {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                barcodeFormats.first(),
                *barcodeFormats.drop(1).toIntArray(),
            )
            .build()
        BarcodeScanning.getClient(options)
    }

    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    val handledBarcode = remember { AtomicBoolean(false) }

    LaunchedEffect(torchEnabled, cameraInstance) {
        cameraInstance?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(torchEnabled)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val cameraProvider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetResolution(Size(1280, 720))
                    .build()

                analysis.setAnalyzer(executor) { imageProxy: ImageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)

                    if (handledBarcode.get()) {
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    barcodeScanner.process(inputImage)
                        .addOnSuccessListener { barcodes ->
                            val first = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }
                            if (first != null && handledBarcode.compareAndSet(false, true)) {
                                val raw = first.rawValue.orEmpty()
                                val fmt = barcodeFormatName(first.format)
                                ContextCompat.getMainExecutor(context).execute {
                                    onBarcodeDetected(raw, fmt)
                                }
                            }
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                        }
                }

                cameraProvider.unbindAll()
                val cam = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
                cameraInstance = cam
                onCameraReady(cam)
            } catch (_: Exception) {
                onCameraReady(null)
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            try {
                cameraInstance?.cameraControl?.enableTorch(false)
                providerFuture.get().unbindAll()
            } catch (_: Exception) {
            }
            barcodeScanner.close()
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(0.dp)),
    )
}

private fun barcodeFormatName(format: Int): String = when (format) {
    Barcode.FORMAT_CODE_128 -> "Code 128"
    Barcode.FORMAT_CODE_39 -> "Code 39"
    Barcode.FORMAT_EAN_13 -> "EAN-13"
    Barcode.FORMAT_EAN_8 -> "EAN-8"
    Barcode.FORMAT_UPC_A -> "UPC-A"
    Barcode.FORMAT_UPC_E -> "UPC-E"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_QR_CODE -> "QR Code"
    Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
    else -> "Barcode"
}
