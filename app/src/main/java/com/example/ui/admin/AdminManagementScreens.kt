package com.example.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ADMIN_EMAILS
import com.example.data.AuthorizedStaff
import com.example.data.CustomerRecord
import com.example.data.SaleFinancial
import com.example.data.UiState
import com.example.data.formatMoney
import com.example.data.formatShortDate
import com.example.data.formatShortTime
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ErrorView
import com.example.ui.components.LoadingView
import com.example.ui.components.MonoTag
import com.example.ui.components.SearchInputBar
import com.example.ui.components.StatusPill
import com.example.ui.theme.AdminContainer
import com.example.ui.theme.AdminPrimary
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBg
import java.util.concurrent.TimeUnit

@Composable
fun AdminSalesHistoryScreen(viewModel: AdminViewModel) {
    val finState by viewModel.saleFinancialsState.collectAsStateWithLifecycle()
    val search by viewModel.salesSearch.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        SearchInputBar(
            query = search,
            onQueryChange = viewModel::setSalesSearch,
            placeholder = "Search customer, model, IMEI or staff...",
            testTag = "admin_sales_search",
        )
        Spacer(Modifier.height(10.dp))

        when (val state = finState) {
            is UiState.Loading -> LoadingView("Loading sales ledger...")
            is UiState.Error -> ErrorView(state.message)
            is UiState.Success -> {
                val q = search.trim().lowercase()
                val filtered = state.data.filter { s ->
                    q.isEmpty() ||
                        s.customerName.lowercase().contains(q) ||
                        s.brand.lowercase().contains(q) ||
                        s.model.lowercase().contains(q) ||
                        s.imei.contains(q) ||
                        s.soldByEmail.lowercase().contains(q) ||
                        s.soldByName.lowercase().contains(q)
                }
                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Outlined.ReceiptLong,
                        title = "No matching sales",
                        subtitle = "Completed Admin and Staff sales appear here with full profit breakdown.",
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(filtered, key = { it.id }) { sale ->
                            AdminSalesHistoryCard(sale = sale, currency = settings.currency)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminSalesHistoryCard(sale: SaleFinancial, currency: String) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${sale.brand} ${sale.model}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Customer: ${sale.customerName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    color = if (sale.grossProfit >= 0) ProfitGreenBg else Color(0xFFFEF2F2),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "Profit ${formatMoney(sale.grossProfit, currency)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (sale.grossProfit >= 0) ProfitGreen else ErrorCrimson,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            MonoTag("IMEI ${sale.imei}")

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Purchase Cost", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatMoney(sale.purchaseCost, currency), style = MonoDataStyle)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Sale Price", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatMoney(sale.salePrice, currency), style = MonoDataStyle.copy(fontWeight = FontWeight.Bold))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Sold by ${sale.soldByName} (${sale.soldByRole.uppercase()})" +
                        if (sale.soldByRole == "staff") "\n${sale.soldByEmail}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${formatShortDate(sale.saleDate)} • ${formatShortTime(sale.saleDate)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun AdminStaffScreen(viewModel: AdminViewModel) {
    val staffState by viewModel.staffState.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var revokeTarget by remember { mutableStateOf<AuthorizedStaff?>(null) }
    var deleteTarget by remember { mutableStateOf<AuthorizedStaff?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("add_staff_fab"),
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = "Authorize staff Gmail")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Text("Authorized Staff Gmail List", style = MaterialTheme.typography.titleMedium)
            Text(
                "Only Gmail addresses listed here can register and access the Staff Panel. Deactivating blocks access immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            when (val state = staffState) {
                is UiState.Loading -> LoadingView("Loading staff list...")
                is UiState.Error -> ErrorView(state.message)
                is UiState.Success -> {
                    if (state.data.isEmpty()) {
                        EmptyStateView(
                            icon = Icons.Outlined.Badge,
                            title = "No staff authorized yet",
                            subtitle = "Tap + to authorize a staff member's Gmail address.",
                            actionLabel = "Add Staff",
                            onAction = { showAddDialog = true },
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 88.dp),
                        ) {
                            items(state.data, key = { it.id }) { staff ->
                                AuthorizedStaffCard(
                                    staff = staff,
                                    onActivate = {
                                        val targetStatus = if (staff.linkedUid.isBlank()) "pending" else "active"
                                        viewModel.setStaffAccess(staff, targetStatus, true)
                                    },
                                    onDeactivate = {
                                        viewModel.setStaffAccess(staff, "deactivated", false)
                                    },
                                    onRevoke = { revokeTarget = staff },
                                    onDelete = { deleteTarget = staff },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddStaffDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, email ->
                viewModel.addAuthorizedStaff(name, email) {
                    showAddDialog = false
                }
            },
        )
    }

    revokeTarget?.let { staff ->
        ConfirmationDialog(
            title = "Revoke Staff Access?",
            message = "Revoking ${staff.fullName} (${staff.email}) immediately blocks them from viewing inventory or recording sales.",
            confirmLabel = "Revoke",
            isDestructive = true,
            onConfirm = {
                viewModel.setStaffAccess(staff, "revoked", false)
                revokeTarget = null
            },
            onDismiss = { revokeTarget = null },
        )
    }

    deleteTarget?.let { staff ->
        ConfirmationDialog(
            title = "Remove Staff Entry?",
            message = "Remove ${staff.email} from authorized staff permanently?",
            confirmLabel = "Remove",
            isDestructive = true,
            onConfirm = {
                viewModel.removeStaff(staff)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun AuthorizedStaffCard(
    staff: AuthorizedStaff,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onRevoke: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(AdminContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = staff.fullName.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AdminPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(staff.fullName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(staff.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                StatusPill(status = staff.status)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (staff.active) {
                    OutlinedButton(onClick = onDeactivate, modifier = Modifier.height(48.dp)) {
                        Text("Deactivate")
                    }
                    OutlinedButton(onClick = onRevoke, modifier = Modifier.height(48.dp)) {
                        Text("Revoke", color = ErrorCrimson)
                    }
                } else {
                    Button(onClick = onActivate, modifier = Modifier.height(48.dp)) {
                        Text("Activate")
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove staff", tint = ErrorCrimson)
                }
            }
        }
    }
}

@Composable
private fun AddStaffDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit,
) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Authorize Staff Gmail") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Only this Gmail address will be permitted to register and sign in as Staff.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text("Staff Full Name") },
                    singleLine = true,
                    modifier = Modifier.testTag("add_staff_name_input"),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Staff Gmail Address") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.testTag("add_staff_email_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(fullName, email) },
                enabled = fullName.trim().length >= 2 && email.contains("@"),
                modifier = Modifier.testTag("confirm_add_staff_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Add Staff")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun AdminCustomersScreen(viewModel: AdminViewModel) {
    val custState by viewModel.customersState.collectAsStateWithLifecycle()
    val search by viewModel.customerSearch.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        SearchInputBar(
            query = search,
            onQueryChange = viewModel::setCustomerSearch,
            placeholder = "Search customer, model or IMEI...",
        )
        Spacer(Modifier.height(10.dp))

        when (val state = custState) {
            is UiState.Loading -> LoadingView("Loading customers...")
            is UiState.Error -> ErrorView(state.message)
            is UiState.Success -> {
                val q = search.trim().lowercase()
                val filtered = state.data.filter { c ->
                    q.isEmpty() ||
                        c.customerName.lowercase().contains(q) ||
                        c.brand.lowercase().contains(q) ||
                        c.model.lowercase().contains(q) ||
                        c.imei.contains(q) ||
                        c.soldByName.lowercase().contains(q)
                }
                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Outlined.Group,
                        title = "No customer records yet",
                        subtitle = "Customers are saved automatically whenever a mobile is sold.",
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(filtered, key = { it.id }) { customer ->
                            CustomerCard(customer = customer, currency = settings.currency)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerCard(customer: CustomerRecord, currency: String) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(customer.customerName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatMoney(customer.salePrice, currency), style = MonoDataStyle.copy(fontWeight = FontWeight.Bold))
            }
            Text("${customer.brand} ${customer.model}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoTag("IMEI ${customer.imei}")
                Text(formatShortDate(customer.saleDate), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Sold by ${customer.soldByName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AdminReportsScreen(viewModel: AdminViewModel) {
    val finState by viewModel.saleFinancialsState.collectAsStateWithLifecycle()
    val period by viewModel.reportPeriod.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    when (val state = finState) {
        is UiState.Loading -> LoadingView("Building financial reports...")
        is UiState.Error -> ErrorView(state.message)
        is UiState.Success -> {
            val nowMs = System.currentTimeMillis()
            val cutoffMs = nowMs - TimeUnit.DAYS.toMillis(period.days.toLong())
            val periodSales = state.data.filter { (it.saleDate?.toDate()?.time ?: nowMs) >= cutoffMs }

            val revenue = periodSales.sumOf { it.salePrice }
            val cost = periodSales.sumOf { it.purchaseCost }
            val profit = periodSales.sumOf { it.grossProfit }

            val staffSummaries = periodSales
                .groupBy { it.soldByUid }
                .values
                .map { group ->
                    val first = group.first()
                    StaffPerformanceSummary(
                        email = first.soldByEmail,
                        name = first.soldByName,
                        role = first.soldByRole,
                        unitsSold = group.size,
                        revenue = group.sumOf { it.salePrice },
                        profit = group.sumOf { it.grossProfit },
                    )
                }
                .sortedByDescending { it.revenue }

            val chartBuckets = periodSales
                .groupBy { it.saleDateKey.takeLast(5) }
                .entries
                .sortedBy { it.key }
                .takeLast(7)
                .map { it.key to it.value.sumOf { s -> s.grossProfit } }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ReportPeriod.entries.forEach { p ->
                            FilterChip(
                                selected = period == p,
                                onClick = { viewModel.setReportPeriod(p) },
                                label = { Text(p.label) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("report_period_${p.name.lowercase()}"),
                            )
                        }
                    }
                }
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${period.label} Financial Summary", style = MaterialTheme.typography.titleMedium)
                            ReportMetricLine("Units Sold", "${periodSales.size}")
                            ReportMetricLine("Sales Revenue", formatMoney(revenue, settings.currency))
                            ReportMetricLine("Purchase Cost", formatMoney(cost, settings.currency))
                            ReportMetricLine(
                                "Gross Profit",
                                formatMoney(profit, settings.currency),
                                valueColor = if (profit >= 0) ProfitGreen else ErrorCrimson,
                            )
                        }
                    }
                }
                if (chartBuckets.isNotEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Profit Trend by Date", style = MaterialTheme.typography.titleMedium)
                                ProfitBarChart(buckets = chartBuckets)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    chartBuckets.forEach { (dateLabel, _) ->
                                        Text(dateLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Text("Sales Performance by Member", style = MaterialTheme.typography.titleLarge)
                }
                if (staffSummaries.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Outlined.ReceiptLong,
                            title = "No sales in this period",
                            subtitle = "Switch period filter or complete new mobile sales.",
                        )
                    }
                } else {
                    items(staffSummaries, key = { it.email }) { summary ->
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${summary.name} (${summary.role.uppercase()})", style = MaterialTheme.typography.titleMedium)
                                    Text(summary.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${summary.unitsSold} unit(s) sold", style = MaterialTheme.typography.labelSmall, color = AdminPrimary)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(formatMoney(summary.revenue, settings.currency), style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold))
                                    Text(
                                        "Profit ${formatMoney(summary.profit, settings.currency)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (summary.profit >= 0) ProfitGreen else ErrorCrimson,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportMetricLine(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoDataStyle.copy(fontWeight = FontWeight.Bold), color = valueColor)
    }
}

@Composable
private fun ProfitBarChart(buckets: List<Pair<String, Long>>) {
    val maxAbs = buckets.maxOfOrNull { kotlin.math.abs(it.second) }?.coerceAtLeast(1L) ?: 1L
    val posColor = ProfitGreen
    val negColor = ErrorCrimson
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp),
    ) {
        val count = buckets.size
        if (count == 0) return@Canvas
        val slotW = size.width / count
        val barW = (slotW * 0.56f).coerceAtMost(48.dp.toPx())
        buckets.forEachIndexed { idx, (_, profit) ->
            val ratio = (kotlin.math.abs(profit).toFloat() / maxAbs.toFloat()).coerceIn(0.08f, 1f)
            val barH = size.height * ratio
            val x = idx * slotW + (slotW - barW) / 2f
            val y = size.height - barH
            drawRoundRect(
                color = if (profit >= 0) posColor else negColor,
                topLeft = Offset(x, y),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
            )
        }
    }
}

@Composable
fun AdminSettingsScreen(viewModel: AdminViewModel) {
    val current by viewModel.settingsState.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var shopName by remember(current.shopName) { mutableStateOf(current.shopName) }
    var currency by remember(current.currency) { mutableStateOf(current.currency) }
    var ownerContact by remember(current.ownerContact) { mutableStateOf(current.ownerContact) }
    var threshold by remember(current.lowStockThreshold) { mutableStateOf(current.lowStockThreshold.toString()) }

    Box(modifier = Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Shop Configuration", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = shopName,
                        onValueChange = { shopName = it },
                        label = { Text("Shop Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_shop_name_input"),
                    )
                    OutlinedTextField(
                        value = currency,
                        onValueChange = { currency = it.take(10) },
                        label = { Text("Currency Code (e.g. PKR)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_currency_input"),
                    )
                    OutlinedTextField(
                        value = ownerContact,
                        onValueChange = { ownerContact = it.take(60) },
                        label = { Text("Owner Contact (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = threshold,
                        onValueChange = { threshold = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Low Stock Alert Threshold") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Shared Staff Bill Access",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = "All active staff automatically see every shop bill (UNPAID & PAID) in real time and can add new UNPAID bills. Only Admin can pay, edit, or delete bills.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = { viewModel.saveShopSettings(shopName, currency, ownerContact, threshold, "all") },
                        enabled = !isBusy && shopName.trim().length >= 2 && currency.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_settings_button"),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text("Save Settings")
                        }
                    }
                }
            }
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Authorized Admin Accounts", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Both Google accounts below hold identical full Admin access enforced by Cloud Firestore Security Rules.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ADMIN_EMAILS.sorted().forEachIndexed { idx, email ->
                        Surface(
                            color = AdminContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = email,
                                    style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                                    color = AdminPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "ADMIN ${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = AdminPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
