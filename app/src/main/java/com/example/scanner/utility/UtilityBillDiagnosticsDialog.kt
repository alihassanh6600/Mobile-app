package com.example.scanner.utility

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.WarningAmber

/**
 * Diagnostic dialog displaying the OCR/PDF extraction pipeline,
 * extracted payable amounts, dates, selected PKT date, parsing errors, and warnings.
 */
@Composable
fun UtilityBillDiagnosticsDialog(
    report: UtilityScanDiagnosticReport?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val active = report ?: UtilityScanDiagnostics.lastReport

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Scanner Diagnostics")
            }
        },
        text = {
            if (active == null) {
                Text(
                    text = "No OCR scan recorded yet. Capture a bill with the camera or import a PDF bill to inspect extracted fields.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DiagnosticRow("Detected Company", active.provider)
                    DiagnosticRow("Source Method", active.method.label)
                    DiagnosticRow("OCR Lines", active.ocrLineCount.toString())
                    HorizontalDivider()
                    DiagnosticRow("Reference / Consumer #", active.extractedIdentifier ?: "UNAVAILABLE")
                    active.separateIds.forEach { (k, v) -> DiagnosticRow("Separated: $k", v) }
                    HorizontalDivider()
                    DiagnosticRow("Due Date", active.extractedDates["dueDate"] ?: "UNAVAILABLE")
                    DiagnosticRow("Till Date", active.extractedDates["tillDate"] ?: "UNAVAILABLE")
                    active.extractedDates["finalLateDate"]?.let { DiagnosticRow("Final Late Date", it) }
                    HorizontalDivider()
                    DiagnosticRow(
                        "Within Due Amount",
                        active.extractedAmounts["withinDueDate"]?.let { "Rs. $it" } ?: "UNAVAILABLE",
                    )
                    DiagnosticRow(
                        "Till Date Amount",
                        active.extractedAmounts["tillDateAmount"]?.let { "Rs. $it" } ?: "UNAVAILABLE",
                    )
                    DiagnosticRow(
                        "After Till Date Amount",
                        active.extractedAmounts["afterTillDateAmount"]?.let { "Rs. $it" } ?: "UNAVAILABLE",
                    )
                    active.extractedAmounts["currentBill"]?.let { DiagnosticRow("Current Bill (Separate)", "Rs. $it") }
                    active.extractedAmounts["arrears"]?.let { DiagnosticRow("Arrears (Separate)", "Rs. $it") }
                    active.extractedAmounts["lpSurcharge"]?.let { DiagnosticRow("L.P. Surcharge (Separate)", "Rs. $it") }
                    HorizontalDivider()
                    if (active.ocrExtractedValues.isNotEmpty()) {
                        DiagnosticBlock(
                            "OCR Extracted Values (${active.ocrLineCount} lines)",
                            active.ocrExtractedValues.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                        )
                        HorizontalDivider()
                    }
                    Surface(
                        color = if (active.finalSelectedAmount != null) ProfitGreen.copy(alpha = 0.1f) else WarningAmber.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (active.finalSelectedAmount != null) ProfitGreen else WarningAmber,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            DiagnosticRow("Selected Date (PKT)", active.selectedPaymentDate.ifBlank { "N/A" })
                            DiagnosticRow("Selected Stage", active.selectedStage.ifBlank { "N/A" })
                            DiagnosticRow(
                                "Final Selected Amount",
                                active.finalSelectedAmount?.let { "Rs. $it" } ?: "UNAVAILABLE",
                            )
                        }
                    }
                    if (active.parsingErrors.isNotEmpty()) {
                        DiagnosticBlock(
                            "Parsing Errors",
                            active.parsingErrors.joinToString("\n• ", prefix = "• "),
                            isError = true,
                        )
                    }
                    if (active.rejectedReasons.isNotEmpty()) {
                        DiagnosticBlock(
                            "Validation Warnings",
                            active.rejectedReasons.joinToString("\n• ", prefix = "• "),
                            isWarning = true,
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (active != null) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Bill Diagnostics", active.toFormattedSummary()))
                        Toast.makeText(context, "Diagnostics copied (PII redacted)", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("copy_diagnostics_button"),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Copy")
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
            color = if (value.startsWith("UNAVAILABLE")) WarningAmber else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun DiagnosticBlock(
    title: String,
    body: String,
    isError: Boolean = false,
    isWarning: Boolean = false,
) {
    val accent = when {
        isError -> ErrorCrimson
        isWarning -> WarningAmber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = accent,
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = body,
                style = MonoDataStyle,
                color = accent,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}
