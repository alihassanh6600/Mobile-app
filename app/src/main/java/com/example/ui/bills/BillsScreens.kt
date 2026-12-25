package com.example.ui.bills

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BillCategory
import com.example.data.BillRecord
import com.example.data.BillScheduleMetadata
import com.example.data.ELECTRICITY_COMPANIES
import com.example.data.GAS_COMPANIES
import com.example.data.LOAN_COMPANIES
import com.example.data.PAYMENT_STATUS_PAID
import com.example.data.PAYMENT_STATUS_UNPAID
import com.example.data.UiState
import com.example.data.UtilityCompany
import com.example.data.companiesForCategory
import com.example.data.currentDateKeyUtc
import com.example.data.formatDateTime
import com.example.data.formatMoney
import com.example.scanner.utility.BillPaymentSchedule
import com.example.scanner.utility.PaymentStage
import com.example.scanner.utility.UtilityBillDiagnosticsDialog
import com.example.scanner.utility.UtilityBillParser
import com.example.scanner.utility.UtilityBillScanResult
import com.example.scanner.utility.UtilityBillScannerDialog
import com.example.scanner.utility.UtilityProviderRegistry
import com.example.scanner.utility.UtilityScanDiagnosticReport
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ErrorView
import com.example.ui.components.LoadingView
import com.example.ui.components.MonoTag
import com.example.ui.components.SearchInputBar
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ErrorCrimsonBg
import com.example.ui.theme.InfoSky
import com.example.ui.theme.InfoSkyBg
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBg
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun categoryAccent(category: BillCategory): Triple<ImageVector, Color, Color> = when (category) {
    BillCategory.ELECTRICITY -> Triple(Icons.Filled.Bolt, WarningAmber, WarningAmberBg)
    BillCategory.GAS -> Triple(Icons.Filled.LocalFireDepartment, InfoSky, InfoSkyBg)
    BillCategory.LOAN -> Triple(Icons.Filled.AccountBalance, ProfitGreen, ProfitGreenBg)
}

private fun millisToDateKey(millis: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("UTC")
    return sdf.format(Date(millis))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillsManagementScreen(
    billsState: UiState<List<BillRecord>>,
    isAdmin: Boolean,
    staffViewPolicy: String,
    currency: String,
    isBusy: Boolean,
    onAddBill: (
        category: BillCategory,
        company: String,
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        schedule: BillScheduleMetadata,
        onSuccess: () -> Unit,
    ) -> Unit,
    onUpdateBill: (
        billId: String,
        category: BillCategory,
        company: String,
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        paymentStatus: String,
        transactionId: String,
        paymentDate: String,
        onSuccess: () -> Unit,
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onDeleteBill: (BillRecord) -> Unit = {},
) {
    var activeCategory by remember { mutableStateOf<BillCategory?>(null) }
    var selectedCompany by remember { mutableStateOf<UtilityCompany?>(null) }
    var selectedPaymentTab by remember { mutableStateOf(PAYMENT_STATUS_UNPAID) }
    var listCategoryFilter by remember { mutableStateOf<BillCategory?>(null) }
    var companyFilter by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var viewingBill by remember { mutableStateOf<BillRecord?>(null) }
    var editingBill by remember { mutableStateOf<BillRecord?>(null) }
    var deletingBill by remember { mutableStateOf<BillRecord?>(null) }

    val canViewList = isAdmin || staffViewPolicy != "none"
    val billsList = (billsState as? UiState.Success)?.data.orEmpty()
    val unpaidBills = billsList.filter { !it.isPaid }
    val paidBills = billsList.filter { it.isPaid }

    when {
        // Step 3: Add Bill form for selected category & company
        activeCategory != null && selectedCompany != null -> {
            val category = activeCategory!!
            val company = selectedCompany!!
            AddBillFormView(
                category = category,
                company = company,
                currency = currency,
                isBusy = isBusy,
                onBack = { selectedCompany = null },
                onSubmit = { consumerNumber, consumerId, name, amount, date, schedule, resetForm ->
                    onAddBill(category, company.code, consumerNumber, consumerId, name, amount, date, schedule) {
                        resetForm()
                    }
                },
            )
        }

        // Step 2: Searchable company selector inside category
        activeCategory != null -> {
            val category = activeCategory!!
            CompanyPickerView(
                category = category,
                onBack = { activeCategory = null },
                onSelectCompany = { selectedCompany = it },
            )
        }

        // Step 1: Main Bills Hub (3 Category Cards + UNPAID/PAID tabs + Bills List)
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = "Select a Bill Category",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                // 3 Distinct Category Cards
                item {
                    val elecBills = billsList.filter { it.category == BillCategory.ELECTRICITY.id }
                    BillCategoryCard(
                        category = BillCategory.ELECTRICITY,
                        companyCountLabel = "${ELECTRICITY_COMPANIES.size} official companies",
                        countText = if (canViewList) "${elecBills.size} bill(s)" else "Add bills",
                        totalText = if (canViewList) formatMoney(elecBills.sumOf { it.amount }, currency) else null,
                        onClick = { activeCategory = BillCategory.ELECTRICITY },
                        testTag = "bills_category_electricity",
                    )
                }
                item {
                    val gasBills = billsList.filter { it.category == BillCategory.GAS.id }
                    BillCategoryCard(
                        category = BillCategory.GAS,
                        companyCountLabel = "${GAS_COMPANIES.size} companies (SNGPL, SSGC)",
                        countText = if (canViewList) "${gasBills.size} bill(s)" else "Add bills",
                        totalText = if (canViewList) formatMoney(gasBills.sumOf { it.amount }, currency) else null,
                        onClick = { activeCategory = BillCategory.GAS },
                        testTag = "bills_category_gas",
                    )
                }
                item {
                    val loanBills = billsList.filter { it.category == BillCategory.LOAN.id }
                    BillCategoryCard(
                        category = BillCategory.LOAN,
                        companyCountLabel = "${LOAN_COMPANIES.size} companies (KASHF, DAMEEM, RDCP...)",
                        countText = if (canViewList) "${loanBills.size} entry(ies)" else "Add entry",
                        totalText = if (canViewList) formatMoney(loanBills.sumOf { it.amount }, currency) else null,
                        onClick = { activeCategory = BillCategory.LOAN },
                        testTag = "bills_category_loan",
                    )
                }

                // Saved Bills Section Header
                item {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when {
                            isAdmin -> "Bill Payment Management"
                            staffViewPolicy == "all" -> "Shop Bills (View Only)"
                            staffViewPolicy == "own" -> "Bills I Added (View Only)"
                            else -> "Submitted Bills"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                // Prominent UNPAID (Red Box) & PAID (Green Box) filter tabs (read-only for Staff)
                if (canViewList) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PaymentTabBox(
                                label = PAYMENT_STATUS_UNPAID,
                                count = unpaidBills.size,
                                total = formatMoney(unpaidBills.sumOf { it.amount }, currency),
                                selected = selectedPaymentTab == PAYMENT_STATUS_UNPAID,
                                accentColor = ErrorCrimson,
                                bgColor = ErrorCrimsonBg,
                                onClick = { selectedPaymentTab = PAYMENT_STATUS_UNPAID },
                                testTag = "bills_tab_unpaid",
                                modifier = Modifier.weight(1f),
                            )
                            PaymentTabBox(
                                label = PAYMENT_STATUS_PAID,
                                count = paidBills.size,
                                total = formatMoney(paidBills.sumOf { it.amount }, currency),
                                selected = selectedPaymentTab == PAYMENT_STATUS_PAID,
                                accentColor = ProfitGreen,
                                bgColor = ProfitGreenBg,
                                onClick = { selectedPaymentTab = PAYMENT_STATUS_PAID },
                                testTag = "bills_tab_paid",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (!canViewList) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "Bill viewing is restricted by Admin policy. You can still select a category above to submit new bills.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    item {
                        SearchInputBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            placeholder = "Search consumer no., ID, name or txn ID...",
                            testTag = "bills_search_input",
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = listCategoryFilter == null,
                                onClick = {
                                    listCategoryFilter = null
                                    companyFilter = ""
                                },
                                label = { Text("All") },
                                modifier = Modifier.height(48.dp),
                            )
                            BillCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = listCategoryFilter == cat,
                                    onClick = {
                                        listCategoryFilter = cat
                                        companyFilter = ""
                                    },
                                    label = { Text(cat.label) },
                                    modifier = Modifier.height(48.dp),
                                )
                            }
                        }
                    }

                    val activeCatFilter = listCategoryFilter
                    if (activeCatFilter != null) {
                        val companies = billsList
                            .filter { it.category == activeCatFilter.id }
                            .map { it.company }
                            .distinct()
                            .sorted()
                        if (companies.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = companyFilter.isEmpty(),
                                        onClick = { companyFilter = "" },
                                        label = { Text("All Companies") },
                                        modifier = Modifier.height(48.dp),
                                    )
                                    companies.forEach { comp ->
                                        FilterChip(
                                            selected = companyFilter == comp,
                                            onClick = { companyFilter = comp },
                                            label = { Text(comp) },
                                            modifier = Modifier.height(48.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    when (billsState) {
                        is UiState.Loading -> item { LoadingView("Loading bills...") }
                        is UiState.Error -> item { ErrorView(billsState.message) }
                        is UiState.Success -> {
                            val q = searchQuery.trim().lowercase()
                            val basePool = if (selectedPaymentTab == PAYMENT_STATUS_PAID) paidBills else unpaidBills
                            val filtered = basePool.filter { bill ->
                                val catOk = listCategoryFilter == null || bill.category == listCategoryFilter?.id
                                val compOk = companyFilter.isEmpty() || bill.company.equals(companyFilter, ignoreCase = true)
                                val searchOk = q.isEmpty() ||
                                    bill.consumerNumber.lowercase().contains(q) ||
                                    bill.consumerId.lowercase().contains(q) ||
                                    bill.name.lowercase().contains(q) ||
                                    bill.company.lowercase().contains(q) ||
                                    bill.transactionId.lowercase().contains(q) ||
                                    bill.createdByName.lowercase().contains(q)
                                catOk && compOk && searchOk
                            }

                            if (filtered.isEmpty()) {
                                item {
                                    EmptyStateView(
                                        icon = Icons.Filled.ReceiptLong,
                                        title = "No $selectedPaymentTab bills found",
                                        subtitle = if (isAdmin && selectedPaymentTab == PAYMENT_STATUS_PAID) {
                                            "Open any UNPAID bill and mark it PAID to see it here."
                                        } else if (selectedPaymentTab == PAYMENT_STATUS_PAID) {
                                            "Paid bills appear here once marked PAID by Admin."
                                        } else {
                                            "Select Electricity, Gas, or Loan Repayments above to add a bill."
                                        },
                                    )
                                }
                            } else {
                                items(filtered, key = { it.id }) { bill ->
                                    BillItemCard(
                                        bill = bill,
                                        currency = currency,
                                        isAdmin = isAdmin,
                                        onClick = { viewingBill = bill },
                                        onEdit = { editingBill = bill },
                                        onDelete = { deletingBill = bill },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    viewingBill?.let { stale ->
        val bill = billsList.firstOrNull { it.id == stale.id } ?: stale
        val cat = BillCategory.fromId(bill.category)
        AlertDialog(
            onDismissRequest = { viewingBill = null },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${bill.company} • ${cat.label}", modifier = Modifier.weight(1f))
                    PaymentStatusBox(isPaid = bill.isPaid)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BillDetailLine("Bill ID", bill.id)
                    BillDetailLine("Category", cat.label)
                    BillDetailLine("Company", bill.company)
                    if (cat == BillCategory.LOAN) {
                        BillDetailLine("Customer Name", bill.name)
                        BillDetailLine("Consumer ID", bill.consumerId)
                    } else {
                        BillDetailLine(
                            if (cat == BillCategory.ELECTRICITY) "Reference Number" else "Consumer Number",
                            bill.referenceNumber.ifBlank { bill.consumerNumber },
                        )
                    }
                    if (bill.billMonth.isNotBlank()) {
                        BillDetailLine("Bill Month", bill.billMonth)
                    }
                    BillDetailLine("Amount", formatMoney(bill.effectiveSelectedAmount, currency))
                    BillDetailLine(
                        if (cat == BillCategory.LOAN) cat.dateLabel else "Original Due Date",
                        bill.effectiveOriginalDueDate,
                    )
                    if (bill.hasPaymentSchedule) {
                        if (bill.payableWithinDueDate > 0L) {
                            BillDetailLine("Within Due Date", formatMoney(bill.payableWithinDueDate, currency))
                        }
                        if (bill.firstLatePaymentDate.isNotBlank() || bill.firstLatePaymentAmount > 0L) {
                            val stage1 = listOfNotNull(
                                bill.firstLatePaymentDate.takeIf { it.isNotBlank() },
                                bill.firstLatePaymentAmount.takeIf { it > 0L }?.let { formatMoney(it, currency) },
                            ).joinToString(" • ")
                            BillDetailLine("1st Late Stage", stage1)
                        }
                        if (bill.finalLatePaymentDate.isNotBlank() || bill.finalLatePaymentAmount > 0L) {
                            val stage2 = listOfNotNull(
                                bill.finalLatePaymentDate.takeIf { it.isNotBlank() },
                                bill.finalLatePaymentAmount.takeIf { it > 0L }?.let { formatMoney(it, currency) },
                            ).joinToString(" • ")
                            BillDetailLine("Final Late Stage", stage2)
                        }
                        if (bill.paymentStage.isNotBlank()) {
                            BillDetailLine("Payment Stage", PaymentStage.fromStorageKey(bill.paymentStage).displayLabel)
                        }
                        if (bill.scanConfidence.isNotBlank()) {
                            BillDetailLine("Scan Confidence", bill.scanConfidence)
                        }
                    }
                    if (bill.isPaid) {
                        if (bill.transactionId.isNotBlank()) {
                            BillDetailLine("Transaction ID", bill.transactionId)
                        }
                        if (bill.paymentDate.isNotBlank()) {
                            BillDetailLine("Payment Date", bill.paymentDate)
                        }
                        if (isAdmin && (bill.paidByName.isNotBlank() || bill.paidBy.isNotBlank())) {
                            BillDetailLine("Paid By", bill.paidByName.ifBlank { bill.paidBy })
                        }
                    }
                    BillDetailLine("Added By", "${bill.createdByName} (${bill.createdByRole.uppercase()})")
                    if (isAdmin) {
                        BillDetailLine("Staff Email", bill.createdByEmail)
                    }
                    BillDetailLine("Created At", formatDateTime(bill.createdAt))
                }
            },
            confirmButton = {
                if (isAdmin) {
                    Button(
                        onClick = {
                            viewingBill = null
                            editingBill = bill
                        },
                    ) { Text("Edit / Payment") }
                } else {
                    TextButton(onClick = { viewingBill = null }) { Text("Close") }
                }
            },
            dismissButton = if (isAdmin) {
                { TextButton(onClick = { viewingBill = null }) { Text("Close") } }
            } else null,
        )
    }

    if (isAdmin) {
        editingBill?.let { bill ->
            EditBillDialog(
                bill = bill,
                currency = currency,
                onDismiss = { editingBill = null },
                onSave = { company, consumerNumber, consumerId, name, amount, date, paymentStatus, transactionId, paymentDate ->
                    onUpdateBill(
                        bill.id,
                        BillCategory.fromId(bill.category),
                        company,
                        consumerNumber,
                        consumerId,
                        name,
                        amount,
                        date,
                        paymentStatus,
                        transactionId,
                        paymentDate,
                    ) {
                        editingBill = null
                    }
                },
            )
        }

        deletingBill?.let { bill ->
            ConfirmationDialog(
                title = "Delete Bill?",
                message = "Permanently delete ${bill.company} bill (${formatMoney(bill.amount, currency)})?",
                confirmLabel = "Delete",
                isDestructive = true,
                onConfirm = {
                    onDeleteBill(bill)
                    deletingBill = null
                },
                onDismiss = { deletingBill = null },
            )
        }
    }
}

@Composable
private fun PaymentTabBox(
    label: String,
    count: Int,
    total: String,
    selected: Boolean,
    accentColor: Color,
    bgColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accentColor else bgColor,
        border = BorderStroke(if (selected) 2.dp else 1.5.dp, accentColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (selected) Color.White else accentColor,
                )
                Surface(
                    color = if (selected) Color.White.copy(alpha = 0.25f) else accentColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = count.toString(),
                        style = MonoDataStyle.copy(fontWeight = FontWeight.Bold),
                        color = if (selected) Color.White else accentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = total,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) Color.White.copy(alpha = 0.9f) else accentColor.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun PaymentStatusBox(isPaid: Boolean) {
    val fg = if (isPaid) ProfitGreen else ErrorCrimson
    val bg = if (isPaid) ProfitGreenBg else ErrorCrimsonBg
    val text = if (isPaid) PAYMENT_STATUS_PAID else PAYMENT_STATUS_UNPAID
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, fg),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun BillCategoryCard(
    category: BillCategory,
    companyCountLabel: String,
    countText: String,
    totalText: String?,
    onClick: () -> Unit,
    testTag: String,
) {
    val (icon, fg, bg) = categoryAccent(category)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = category.label, tint = fg, modifier = Modifier.size(28.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(category.label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                Text(companyCountLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(countText, style = MaterialTheme.typography.labelLarge, color = fg)
                if (!totalText.isNullOrBlank()) {
                    Text(totalText, style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CompanyPickerView(
    category: BillCategory,
    onBack: () -> Unit,
    onSelectCompany: (UtilityCompany) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val allCompanies = companiesForCategory(category)
    val (_, fg, bg) = categoryAccent(category)
    val q = search.trim().lowercase()
    val filtered = allCompanies.filter {
        q.isEmpty() || it.code.lowercase().contains(q) || it.fullName.lowercase().contains(q) || it.region.lowercase().contains(q)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("bills_company_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to categories")
            }
            Text("Select ${category.label} Company", style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(8.dp))
        SearchInputBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = "Search company or region...",
            testTag = "bills_company_search",
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(filtered, key = { it.code }) { company ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectCompany(company) }
                        .testTag("bill_company_${company.code.lowercase()}"),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(color = bg, shape = RoundedCornerShape(10.dp)) {
                            Text(
                                text = company.code.take(4).uppercase(),
                                style = MonoDataStyle.copy(fontWeight = FontWeight.Bold),
                                color = fg,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(company.code, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Text(company.fullName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(company.region, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddBillFormView(
    category: BillCategory,
    company: UtilityCompany,
    currency: String,
    isBusy: Boolean,
    onBack: () -> Unit,
    onSubmit: (
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        schedule: BillScheduleMetadata,
        onReset: () -> Unit,
    ) -> Unit,
) {
    val (icon, fg, bg) = categoryAccent(category)
    var consumerNumber by remember { mutableStateOf("") }
    var consumerId by remember { mutableStateOf("") }
    var borrowerName by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showBillScanner by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var lastScanBanner by remember { mutableStateOf<String?>(null) }
    var lastScanWasPartial by remember { mutableStateOf(false) }
    var idScanState by remember { mutableStateOf<String?>(null) } // "detected" | "missing" | null
    var amountScanState by remember { mutableStateOf<String?>(null) }
    var dateScanState by remember { mutableStateOf<String?>(null) }
    var scannedSchedule by remember { mutableStateOf<BillPaymentSchedule?>(null) }
    var scannedStage by remember { mutableStateOf<PaymentStage?>(null) }
    var scannedConfidence by remember { mutableStateOf("") }
    var lastDiagnosticReport by remember { mutableStateOf<UtilityScanDiagnosticReport?>(null) }

    val datePickerState = rememberDatePickerState()
    val supportsScanner = category == BillCategory.ELECTRICITY || category == BillCategory.GAS
    val providerRule = remember(category, company.code) {
        UtilityProviderRegistry.ruleFor(category, company.code)
    }

    val applyScanResult: (UtilityBillScanResult) -> Unit = { result ->
        validationError = null
        scannedSchedule = result.schedule
        scannedStage = PaymentStage.WITHIN_DUE_DATE
        scannedConfidence = result.scanConfidence
        lastDiagnosticReport = result.diagnosticReport
        val foundId = result.identifier
        if (!foundId.isNullOrBlank()) {
            consumerNumber = foundId
            idScanState = "detected"
        } else {
            consumerNumber = ""
            idScanState = "missing"
        }
        // Strictly prioritize PAYABLE WITHIN DUE DATE amount — never populate a late amount!
        val withinDueAmount = result.schedule.payableWithinDueDate
        if (withinDueAmount != null) {
            amountText = withinDueAmount.toString()
            amountScanState = "detected"
        } else {
            amountText = ""
            amountScanState = "missing"
        }
        // CRITICAL: Due Date ALWAYS remains empty after OCR scan until manually selected via calendar picker.
        dateText = ""
        dateScanState = "manual"
        lastScanWasPartial = foundId.isNullOrBlank() || withinDueAmount == null
        lastScanBanner = result.statusMessage.ifBlank {
            "OCR complete. Verify extracted values and select Due Date manually."
        }
    }
    val idValidationError = remember(consumerNumber, providerRule, supportsScanner) {
        if (supportsScanner && consumerNumber.isNotBlank()) {
            UtilityProviderRegistry.validateIdentifier(consumerNumber, providerRule)
        } else {
            null
        }
    }
    val idValid = supportsScanner && consumerNumber.isNotBlank() && idValidationError == null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("bill_form_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Change company")
                }
                Text("Add ${category.label} Bill", style = MaterialTheme.typography.titleLarge)
            }

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, contentDescription = category.label, tint = fg, modifier = Modifier.size(22.dp))
                        }
                        Column {
                            Text(company.code, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Text(company.fullName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    if (category == BillCategory.LOAN) {
                        OutlinedTextField(
                            value = borrowerName,
                            onValueChange = {
                                borrowerName = it
                                validationError = null
                            },
                            label = { Text("Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("bill_name_input"),
                        )
                        OutlinedTextField(
                            value = consumerId,
                            onValueChange = {
                                consumerId = it
                                validationError = null
                            },
                            label = { Text("Consumer ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("bill_consumer_id_input"),
                        )
                    } else {
                        // Side-by-side manual input + OCR Scan Bill button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            OutlinedTextField(
                                value = consumerNumber,
                                onValueChange = { raw ->
                                    val filtered = raw.filter { ch ->
                                        ch.isDigit() || ch == ' ' || ch == '-' ||
                                            (providerRule.allowsUrSuffix && (ch.uppercaseChar() == 'U' || ch.uppercaseChar() == 'R'))
                                    }.take(24)
                                    consumerNumber = filtered
                                    validationError = null
                                    if (idScanState == "missing" && filtered.isNotBlank()) idScanState = null
                                },
                                label = { Text(providerRule.identifierLabel) },
                                placeholder = { Text(providerRule.exampleFormat) },
                                supportingText = {
                                    Text(
                                        text = when {
                                            idScanState == "detected" && idValid -> "Detected via OCR • Valid ${company.code} format"
                                            idValidationError != null -> idValidationError
                                            idScanState == "missing" -> "Not detected by OCR — enter manually"
                                            idValid -> "Valid ${providerRule.formatHint()}"
                                            else -> "${providerRule.formatHint()} • Enter manually or tap Scan Bill"
                                        },
                                        color = when {
                                            idValidationError != null -> ErrorCrimson
                                            idValid || idScanState == "detected" -> ProfitGreen
                                            idScanState == "missing" -> WarningAmber
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                },
                                isError = idValidationError != null,
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bill_consumer_number_input"),
                            )
                            OutlinedButton(
                                onClick = { showBillScanner = true },
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .height(56.dp)
                                    .testTag("scan_bill_ocr_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DocumentScanner,
                                    contentDescription = "Scan Bill with OCR",
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.size(4.dp))
                                Text("Scan\nBill", maxLines = 2, style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        // Compact OCR Diagnostics button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = { showDiagnosticsDialog = true },
                                modifier = Modifier.testTag("bill_diagnostics_button"),
                            ) {
                                Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("OCR Diagnostics", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    if (!lastScanBanner.isNullOrBlank()) {
                        val bannerFg = if (lastScanWasPartial) WarningAmber else ProfitGreen
                        val bannerBg = if (lastScanWasPartial) WarningAmberBg else ProfitGreenBg
                        Surface(
                            color = bannerBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, bannerFg.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = bannerFg, modifier = Modifier.size(18.dp))
                                Text(
                                    text = lastScanBanner.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = bannerFg,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it.filter { ch -> ch.isDigit() }
                            validationError = null
                            if (amountScanState == "missing" && amountText.isNotBlank()) amountScanState = null
                        },
                        label = { Text("Amount ($currency)") },
                        supportingText = if (amountScanState != null) {
                            {
                                Text(
                                    text = if (amountScanState == "detected") {
                                        "Detected from scan — verify before saving"
                                    } else {
                                        "Missing from scan — enter Amount manually"
                                    },
                                    color = if (amountScanState == "detected") ProfitGreen else WarningAmber,
                                )
                            }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("bill_amount_input"),
                    )

                    // Calendar Date Picker Field (always manual selection after OCR)
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        border = when {
                            dateText.isNotBlank() -> BorderStroke(1.5.dp, ProfitGreen)
                            dateScanState == "manual" || dateScanState == "missing" -> BorderStroke(1.5.dp, WarningAmber)
                            else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("bill_date_picker_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            Icons.Filled.CalendarMonth,
                            contentDescription = category.dateLabel,
                            tint = when {
                                dateText.isNotBlank() -> ProfitGreen
                                dateScanState == "manual" || dateScanState == "missing" -> WarningAmber
                                else -> MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = when {
                                dateText.isBlank() && (dateScanState == "manual" || dateScanState == "missing") ->
                                    "Select ${category.dateLabel} (required manually)"
                                dateText.isBlank() -> "Select ${category.dateLabel}"
                                else -> "${category.dateLabel}: $dateText"
                            },
                            color = when {
                                dateText.isBlank() && (dateScanState == "manual" || dateScanState == "missing") -> WarningAmber
                                dateText.isNotBlank() -> ProfitGreen
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    scannedSchedule?.takeIf { it.hasMultipleStages || !it.billMonth.isNullOrBlank() || scannedStage != null || it.currentBill != null || it.arrears != null }?.let { sched ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (category == BillCategory.GAS) "Gas Bill Summary" else "Detected Payment Schedule (3 Independent Amounts)",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                )
                                if (!sched.billMonth.isNullOrBlank()) {
                                    BillDetailLine("Bill Month", sched.billMonth)
                                }
                                // 3 independent payable amounts — never invent or copy missing values!
                                BillDetailLine(
                                    "1. Within Due Date (${dateText.ifBlank { "—" }})",
                                    sched.payableWithinDueDate?.let { formatMoney(it, currency) } ?: "Unavailable",
                                )
                                if (category == BillCategory.ELECTRICITY) {
                                    val tillLabel = sched.firstLatePaymentDate?.let { "2. Till Date ($it)" } ?: "2. Till Date"
                                    BillDetailLine(
                                        tillLabel,
                                        sched.firstLatePaymentAmount?.let { formatMoney(it, currency) } ?: "Unavailable",
                                    )
                                    val afterLabel = sched.firstLatePaymentDate?.let { "3. After Till ($it)" } ?: "3. After Due Date"
                                    BillDetailLine(
                                        afterLabel,
                                        sched.afterFinalDeadlineAmount?.let { formatMoney(it, currency) } ?: "Unavailable",
                                    )
                                } else {
                                    // Gas (SNGPL/SSGC): separate gas summary metadata
                                    sched.currentBill?.let { BillDetailLine("Current Bill", formatMoney(it, currency)) }
                                    sched.arrears?.let { BillDetailLine("Arrears", formatMoney(it, currency)) }
                                    sched.latePaymentSurcharge?.let { BillDetailLine("L.P. Surcharge", formatMoney(it, currency)) }
                                    BillDetailLine(
                                        "After Due Date",
                                        sched.afterFinalDeadlineAmount?.let { formatMoney(it, currency) } ?: "Unavailable",
                                    )
                                }
                                // Cashier manual selector chips for verified extracted amounts
                                val stageOptions = buildList {
                                    sched.payableWithinDueDate?.let { add(Triple("Within Due", it, PaymentStage.WITHIN_DUE_DATE)) }
                                    sched.firstLatePaymentAmount?.let { add(Triple("Till Date", it, PaymentStage.FIRST_LATE_STAGE)) }
                                    sched.afterFinalDeadlineAmount?.let { add(Triple("After Till", it, PaymentStage.AFTER_FINAL_DEADLINE)) }
                                }
                                if (stageOptions.size >= 2) {
                                    Text(
                                        text = "Tap to manually select amount:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        stageOptions.forEach { (label, amt, st) ->
                                            val isSelected = amountText == amt.toString()
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    amountText = amt.toString()
                                                    scannedStage = st
                                                    amountScanState = "detected"
                                                    validationError = null
                                                },
                                                label = { Text("$label: ${formatMoney(amt, currency)}") },
                                                modifier = Modifier.height(48.dp),
                                            )
                                        }
                                    }
                                }
                                scannedStage?.let { st ->
                                    BillDetailLine("Selected Stage", st.displayLabel)
                                }
                                if (scannedConfidence.isNotBlank()) {
                                    BillDetailLine("Confidence", scannedConfidence)
                                }
                            }
                        }
                    }

                    if (!validationError.isNullOrBlank()) {
                        Text(
                            text = validationError.orEmpty(),
                            color = ErrorCrimson,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Button(
                        onClick = {
                            val amount = amountText.trim().toLongOrNull() ?: 0L
                            val normalizedId = if (supportsScanner) {
                                UtilityProviderRegistry.normalizeIdentifier(consumerNumber, providerRule.allowsUrSuffix)
                            } else {
                                consumerNumber.trim()
                            }
                            val err = when {
                                category == BillCategory.LOAN && borrowerName.trim().length < 2 ->
                                    "Please enter a valid Name (minimum 2 characters)."
                                category == BillCategory.LOAN && consumerId.trim().length < 2 ->
                                    "Please enter a valid Consumer ID."
                                supportsScanner && idValidationError != null ->
                                    idValidationError
                                supportsScanner && normalizedId.isEmpty() ->
                                    "Please enter the ${company.code} ${providerRule.identifierLabel}."
                                amount <= 0L ->
                                    "Please enter a valid Amount in $currency."
                                dateText.isBlank() ->
                                    "Please pick a ${category.dateLabel} from the calendar."
                                else -> null
                            }
                            if (err != null) {
                                validationError = err
                            } else {
                                val scheduleMeta = BillScheduleMetadata(
                                    referenceNumber = if (category == BillCategory.ELECTRICITY) normalizedId else "",
                                    originalDueDate = dateText,
                                    firstLatePaymentDate = scannedSchedule?.firstLatePaymentDate.orEmpty(),
                                    finalLatePaymentDate = scannedSchedule?.finalLatePaymentDate.orEmpty(),
                                    payableWithinDueDate = scannedSchedule?.payableWithinDueDate ?: 0L,
                                    firstLatePaymentAmount = scannedSchedule?.firstLatePaymentAmount ?: 0L,
                                    finalLatePaymentAmount = scannedSchedule?.finalLatePaymentAmount ?: 0L,
                                    selectedPayableAmount = amount,
                                    paymentStage = scannedStage?.storageKey.orEmpty(),
                                    billMonth = scannedSchedule?.billMonth.orEmpty(),
                                    scanConfidence = scannedConfidence.ifBlank { "MANUAL" },
                                )
                                onSubmit(normalizedId, consumerId, borrowerName, amount, dateText, scheduleMeta) {
                                    consumerNumber = ""
                                    consumerId = ""
                                    borrowerName = ""
                                    amountText = ""
                                    dateText = ""
                                    lastScanBanner = null
                                    lastScanWasPartial = false
                                    idScanState = null
                                    amountScanState = null
                                    dateScanState = null
                                    scannedSchedule = null
                                    scannedStage = null
                                    scannedConfidence = ""
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("add_bill_submit_button"),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text("Add Bill")
                        }
                    }
                }
            }
        }
    }

    if (showBillScanner && supportsScanner) {
        UtilityBillScannerDialog(
            category = category,
            companyCode = company.code,
            onDismiss = { showBillScanner = false },
            onApplyResult = { result: UtilityBillScanResult ->
                showBillScanner = false
                applyScanResult(result)
            },
        )
    }

    if (showDiagnosticsDialog) {
        UtilityBillDiagnosticsDialog(
            report = lastDiagnosticReport,
            onDismiss = { showDiagnosticsDialog = false },
        )
    }

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let {
                            dateText = millisToDateKey(it)
                            validationError = null
                        }
                        showDatePicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun BillItemCard(
    bill: BillRecord,
    currency: String,
    isAdmin: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val cat = BillCategory.fromId(bill.category)
    val (icon, fg, bg) = categoryAccent(cat)
    val statusBorderColor = if (bill.isPaid) ProfitGreen.copy(alpha = 0.45f) else ErrorCrimson.copy(alpha = 0.35f)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, statusBorderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = cat.label, tint = fg, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${bill.company} • ${cat.label}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when (cat) {
                            BillCategory.LOAN -> bill.name
                            BillCategory.ELECTRICITY -> "Ref #${bill.referenceNumber.ifBlank { bill.consumerNumber }}"
                            BillCategory.GAS -> "Consumer #${bill.consumerNumber}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PaymentStatusBox(isPaid = bill.isPaid)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoTag(
                    when {
                        cat == BillCategory.LOAN -> "ID ${bill.consumerId}"
                        bill.isPaid && bill.transactionId.isNotBlank() -> "TXN ${bill.transactionId}"
                        else -> "${cat.dateLabel} ${bill.date}"
                    },
                )
                Text(
                    text = formatMoney(bill.effectiveSelectedAmount, currency),
                    style = MonoDataStyle.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (bill.isPaid) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (bill.transactionId.isNotBlank()) "Txn: ${bill.transactionId}" else "Paid (no txn ID)",
                        style = MaterialTheme.typography.labelSmall,
                        color = ProfitGreen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Paid Date: ${bill.paymentDate.ifBlank { bill.date }}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ProfitGreen,
                    )
                }
            } else if (cat == BillCategory.LOAN) {
                Text(
                    text = "Date: ${bill.date}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Added by ${bill.createdByName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isAdmin) {
                    IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_bill_${bill.id}")) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit bill or payment status", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_bill_${bill.id}")) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete bill", tint = ErrorCrimson, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun BillDetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoDataStyle.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditBillDialog(
    bill: BillRecord,
    currency: String,
    onDismiss: () -> Unit,
    onSave: (
        company: String,
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        paymentStatus: String,
        transactionId: String,
        paymentDate: String,
    ) -> Unit,
) {
    val category = BillCategory.fromId(bill.category)
    var company by remember { mutableStateOf(bill.company) }
    var consumerNumber by remember { mutableStateOf(bill.consumerNumber) }
    var consumerId by remember { mutableStateOf(bill.consumerId) }
    var name by remember { mutableStateOf(bill.name) }
    var amountText by remember { mutableStateOf(bill.amount.toString()) }
    var dateText by remember { mutableStateOf(bill.date) }
    var paymentStatus by remember { mutableStateOf(if (bill.isPaid) PAYMENT_STATUS_PAID else PAYMENT_STATUS_UNPAID) }
    var transactionId by remember { mutableStateOf(bill.transactionId) }
    var paymentDate by remember { mutableStateOf(bill.paymentDate.ifBlank { currentDateKeyUtc() }) }
    var formError by remember { mutableStateOf<String?>(null) }
    var showBillDatePicker by remember { mutableStateOf(false) }
    var showPaymentDatePicker by remember { mutableStateOf(false) }
    val billDatePickerState = rememberDatePickerState()
    val paymentDatePickerState = rememberDatePickerState()
    val isPaidSelected = paymentStatus == PAYMENT_STATUS_PAID

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${category.label} Bill") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Payment Status Toggle Boxes (Admin only)
                Text(
                    text = "Payment Status",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clickable {
                                paymentStatus = PAYMENT_STATUS_UNPAID
                                formError = null
                            }
                            .testTag("bill_status_unpaid_option"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (!isPaidSelected) ErrorCrimson else ErrorCrimsonBg,
                        border = BorderStroke(1.5.dp, ErrorCrimson),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = PAYMENT_STATUS_UNPAID,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (!isPaidSelected) Color.White else ErrorCrimson,
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clickable {
                                paymentStatus = PAYMENT_STATUS_PAID
                                if (paymentDate.isBlank()) paymentDate = currentDateKeyUtc()
                                formError = null
                            }
                            .testTag("bill_status_paid_option"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isPaidSelected) ProfitGreen else ProfitGreenBg,
                        border = BorderStroke(1.5.dp, ProfitGreen),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = PAYMENT_STATUS_PAID,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (isPaidSelected) Color.White else ProfitGreen,
                            )
                        }
                    }
                }

                // Conditional PAID fields: optional Transaction ID + calendar Payment Date
                if (isPaidSelected) {
                    OutlinedTextField(
                        value = transactionId,
                        onValueChange = { transactionId = it.take(80) },
                        label = { Text("Transaction ID (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("bill_transaction_id_input"),
                    )
                    OutlinedButton(
                        onClick = { showPaymentDatePicker = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("bill_payment_date_button"),
                    ) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Payment Date: ${paymentDate.ifBlank { "Select date" }}")
                    }
                }

                OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Company") }, singleLine = true)
                if (category == BillCategory.LOAN) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = consumerId, onValueChange = { consumerId = it }, label = { Text("Consumer ID") }, singleLine = true)
                } else {
                    OutlinedTextField(value = consumerNumber, onValueChange = { consumerNumber = it }, label = { Text("Consumer Number") }, singleLine = true)
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Amount ($currency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                OutlinedButton(
                    onClick = { showBillDatePicker = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("${category.dateLabel}: $dateText")
                }

                if (!formError.isNullOrBlank()) {
                    Text(formError.orEmpty(), color = ErrorCrimson, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toLongOrNull() ?: 0L
                    when {
                        amt <= 0L -> formError = "Amount must be greater than zero."
                        isPaidSelected && paymentDate.isBlank() -> formError = "Select a Payment Date."
                        else -> onSave(
                            company,
                            consumerNumber,
                            consumerId,
                            name,
                            amt,
                            dateText,
                            paymentStatus,
                            if (isPaidSelected) transactionId else "",
                            if (isPaidSelected) paymentDate else "",
                        )
                    }
                },
                colors = if (isPaidSelected) {
                    ButtonDefaults.buttonColors(containerColor = ProfitGreen, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.testTag("bill_edit_save_button"),
            ) { Text("SAVE") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )

    if (showBillDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showBillDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        billDatePickerState.selectedDateMillis?.let { dateText = millisToDateKey(it) }
                        showBillDatePicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showBillDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = billDatePickerState)
        }
    }

    if (showPaymentDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showPaymentDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        paymentDatePickerState.selectedDateMillis?.let { paymentDate = millisToDateKey(it) }
                        showPaymentDatePicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showPaymentDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = paymentDatePickerState)
        }
    }
}
