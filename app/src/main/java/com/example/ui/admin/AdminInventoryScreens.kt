package com.example.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SupervisedUserCircle
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AuthorizedStaff
import com.example.data.InventoryItem
import com.example.data.SaleFinancial
import com.example.data.UiState
import com.example.data.formatDateTime
import com.example.data.formatMoney
import com.example.data.normalizeImeiInput
import com.example.data.stripImeiLabel
import com.example.data.validateImeiInput
import com.example.scanner.ImeiScannerDialog
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ErrorView
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.LoadingView
import com.example.ui.components.MonoTag
import com.example.ui.components.SearchInputBar
import com.example.ui.components.StatusPill
import com.example.ui.theme.AdminContainer
import com.example.ui.theme.AdminPrimary
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ErrorCrimsonBg
import com.example.ui.theme.InfoSky
import com.example.ui.theme.InfoSkyBg
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBg
import com.example.ui.theme.SoldSlate
import com.example.ui.theme.SoldSlateBg
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberBg

@Composable
fun AdminDashboardScreen(viewModel: AdminViewModel) {
    val invState by viewModel.inventoryState.collectAsStateWithLifecycle()
    val finState by viewModel.saleFinancialsState.collectAsStateWithLifecycle()
    val staffState by viewModel.staffState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    if (invState is UiState.Loading || finState is UiState.Loading) {
        LoadingView("Loading shop metrics...")
        return
    }
    val invError = (invState as? UiState.Error)?.message
    val finError = (finState as? UiState.Error)?.message
    if (invError != null || finError != null) {
        ErrorView(invError ?: finError.orEmpty())
        return
    }

    val inventory = (invState as? UiState.Success)?.data.orEmpty()
    val sales = (finState as? UiState.Success)?.data.orEmpty()
    val staffList = (staffState as? UiState.Success)?.data.orEmpty()
    val currency = settings.currency

    val totalMobiles = inventory.size
    val availableCount = inventory.count { it.status == "available" }
    val soldCount = inventory.count { it.status == "sold" }
    val totalRevenue = sales.sumOf { it.salePrice }
    val totalPurchaseCost = sales.sumOf { it.purchaseCost }
    val totalGrossProfit = sales.sumOf { it.grossProfit }
    val activeStaffCount = staffList.count { it.active }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Low stock alert banner
        if (availableCount <= settings.lowStockThreshold && totalMobiles > 0) {
            item {
                Surface(
                    color = WarningAmberBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = "Low Stock", tint = WarningAmber)
                        Text(
                            text = "Low stock alert: only $availableCount available handset(s) left.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = WarningAmber,
                        )
                    }
                }
            }
        }

        // Quick Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { viewModel.navigate(AdminRoute.ADD_MOBILE) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dashboard_add_mobile_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Add Mobile", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { viewModel.navigate(AdminRoute.SALES) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dashboard_sell_mobile_button"),
                ) {
                    Icon(Icons.Filled.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Sell Mobile", maxLines = 1)
                }
            }
        }

        // Financial Highlight Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Total Gross Profit",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.78f),
                        )
                        Surface(
                            color = ProfitGreen.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Filled.TrendingUp,
                                    contentDescription = "Profit",
                                    tint = Color(0xFF6EE7B7),
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "$soldCount sold",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF6EE7B7),
                                )
                            }
                        }
                    }
                    Text(
                        text = formatMoney(totalGrossProfit, currency),
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Total Sales Revenue",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.65f),
                            )
                            Text(
                                text = formatMoney(totalRevenue, currency),
                                style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Total Purchase Cost",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.65f),
                            )
                            Text(
                                text = formatMoney(totalPurchaseCost, currency),
                                style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // 2x2 KPI Grid
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiMetricCard(
                    title = "Total Mobiles",
                    value = totalMobiles.toString(),
                    icon = Icons.Filled.PhoneAndroid,
                    accentColor = AdminPrimary,
                    accentBg = AdminContainer,
                    subtitle = "In catalog",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        viewModel.setInventoryFilter(InventoryFilter.ALL)
                        viewModel.navigate(AdminRoute.INVENTORY)
                    },
                )
                KpiMetricCard(
                    title = "Available",
                    value = availableCount.toString(),
                    icon = Icons.Filled.Inventory2,
                    accentColor = ProfitGreen,
                    accentBg = ProfitGreenBg,
                    subtitle = "Ready to sell",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        viewModel.setInventoryFilter(InventoryFilter.AVAILABLE)
                        viewModel.navigate(AdminRoute.INVENTORY)
                    },
                )
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiMetricCard(
                    title = "Sold Mobiles",
                    value = soldCount.toString(),
                    icon = Icons.Filled.CheckCircle,
                    accentColor = SoldSlate,
                    accentBg = SoldSlateBg,
                    subtitle = "Completed sales",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        viewModel.setInventoryFilter(InventoryFilter.SOLD)
                        viewModel.navigate(AdminRoute.INVENTORY)
                    },
                )
                KpiMetricCard(
                    title = "Staff Members",
                    value = staffList.size.toString(),
                    icon = Icons.Filled.SupervisedUserCircle,
                    accentColor = InfoSky,
                    accentBg = InfoSkyBg,
                    subtitle = "$activeStaffCount active",
                    modifier = Modifier.weight(1f),
                    onClick = { viewModel.navigate(AdminRoute.STAFF) },
                )
            }
        }

        // Recent Sales section
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Recent Sales",
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = { viewModel.navigate(AdminRoute.SALES_HISTORY) }) {
                    Text("View All")
                }
            }
        }

        if (sales.isEmpty()) {
            item {
                EmptyStateView(
                    icon = Icons.Outlined.Payments,
                    title = "No sales recorded yet",
                    subtitle = "Add mobiles to inventory and complete your first sale to track revenue and profit.",
                    actionLabel = "Add First Mobile",
                    onAction = { viewModel.navigate(AdminRoute.ADD_MOBILE) },
                )
            }
        } else {
            items(sales.take(5), key = { it.id }) { sale ->
                AdminSaleCompactRow(sale = sale, currency = currency)
            }
        }
    }
}

@Composable
private fun AdminSaleCompactRow(sale: SaleFinancial, currency: String) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ProfitGreenBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null, tint = ProfitGreen, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${sale.brand} ${sale.model}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${sale.customerName} • ${sale.soldByName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatMoney(sale.salePrice, currency),
                    style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = "+${formatMoney(sale.grossProfit, currency)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (sale.grossProfit >= 0) ProfitGreen else ErrorCrimson,
                )
            }
        }
    }
}

@Composable
fun AdminInventoryScreen(viewModel: AdminViewModel) {
    val invState by viewModel.inventoryState.collectAsStateWithLifecycle()
    val search by viewModel.inventorySearch.collectAsStateWithLifecycle()
    val filter by viewModel.inventoryFilter.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    var editingItem by remember { mutableStateOf<InventoryItem?>(null) }
    var deletingItem by remember { mutableStateOf<InventoryItem?>(null) }
    var detailItem by remember { mutableStateOf<InventoryItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        SearchInputBar(
            query = search,
            onQueryChange = viewModel::setInventorySearch,
            placeholder = "Search brand, model or IMEI...",
            testTag = "admin_inventory_search",
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InventoryFilter.entries.forEach { option ->
                FilterChip(
                    selected = filter == option,
                    onClick = { viewModel.setInventoryFilter(option) },
                    label = { Text(option.label) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("inventory_filter_${option.name.lowercase()}"),
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { viewModel.navigate(AdminRoute.ADD_MOBILE) },
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("inventory_add_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add", modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("Add")
            }
        }
        Spacer(Modifier.height(8.dp))

        when (val state = invState) {
            is UiState.Loading -> LoadingView("Loading inventory...")
            is UiState.Error -> ErrorView(state.message)
            is UiState.Success -> {
                val q = search.trim().lowercase()
                val filtered = state.data.filter { item ->
                    val statusMatch = when (filter) {
                        InventoryFilter.ALL -> true
                        InventoryFilter.AVAILABLE -> item.status == "available"
                        InventoryFilter.SOLD -> item.status == "sold"
                    }
                    val searchMatch = q.isEmpty() ||
                        item.brand.lowercase().contains(q) ||
                        item.model.lowercase().contains(q) ||
                        item.imei.contains(q) ||
                        item.id.lowercase().contains(q)
                    statusMatch && searchMatch
                }

                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Outlined.PhoneAndroid,
                        title = "No matching mobiles",
                        subtitle = "Try another filter or add a new mobile handset to stock.",
                        actionLabel = "Add Mobile",
                        onAction = { viewModel.navigate(AdminRoute.ADD_MOBILE) },
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(filtered, key = { it.id }) { item ->
                            InventoryItemCard(
                                item = item,
                                currency = settings.currency,
                                onViewHistory = { detailItem = item },
                                onEdit = { editingItem = item },
                                onDelete = { deletingItem = item },
                                onSell = { viewModel.startSellFor(item) },
                            )
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { item ->
        EditMobileDialog(
            item = item,
            onDismiss = { editingItem = null },
            onSave = { brand, model, cost ->
                viewModel.updateMobile(item.id, brand, model, cost) {
                    editingItem = null
                }
            },
        )
    }

    deletingItem?.let { item ->
        if (item.status == "sold") {
            ConfirmationDialog(
                title = "Delete Sold Mobile?",
                message = "Are you sure you want to delete this sold mobile? Its associated sale and profit records will also be removed from the active business reports. This action cannot be undone.",
                confirmLabel = "Confirm Delete",
                dismissLabel = "Cancel",
                isDestructive = true,
                onConfirm = {
                    viewModel.deleteSoldMobile(item)
                    deletingItem = null
                },
                onDismiss = { deletingItem = null },
            )
        } else {
            ConfirmationDialog(
                title = "Remove Handset?",
                message = "Delete ${item.brand} ${item.model} (IMEI: ${item.imei}) from inventory? Its IMEI lock will also be released.",
                confirmLabel = "Delete",
                isDestructive = true,
                onConfirm = {
                    viewModel.deleteMobile(item)
                    deletingItem = null
                },
                onDismiss = { deletingItem = null },
            )
        }
    }

    detailItem?.let { item ->
        AlertDialog(
            onDismissRequest = { detailItem = null },
            title = { Text("${item.brand} ${item.model}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HistoryRow("Inventory ID", item.id)
                    HistoryRow("IMEI", item.imei)
                    HistoryRow("Status", item.status.replaceFirstChar { it.uppercase() })
                    HistoryRow("Purchase Cost", formatMoney(item.purchaseCost, settings.currency))
                    HistoryRow("Added On", formatDateTime(item.createdAt))
                    if (item.status == "sold") {
                        HistoryRow("Sold By", item.soldByEmail.ifBlank { "Recorded" })
                        HistoryRow("Sold At", formatDateTime(item.soldAt))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailItem = null }) { Text("Close") }
            },
            dismissButton = if (item.status == "sold") {
                {
                    TextButton(
                        onClick = {
                            detailItem = null
                            deletingItem = item
                        },
                        modifier = Modifier.testTag("detail_delete_sold_${item.id}"),
                    ) {
                        Text("Delete Sold Mobile", color = ErrorCrimson)
                    }
                }
            } else null,
        )
    }
}

@Composable
private fun HistoryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoDataStyle.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun InventoryItemCard(
    item: InventoryItem,
    currency: String,
    onViewHistory: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSell: () -> Unit,
) {
    val isAvailable = item.status == "available"
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onViewHistory),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isAvailable) AdminContainer else SoldSlateBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Smartphone,
                        contentDescription = item.model,
                        tint = if (isAvailable) AdminPrimary else SoldSlate,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${item.brand} ${item.model}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.id,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(status = item.status)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoTag("IMEI ${item.imei}")
                Text(
                    text = formatMoney(item.purchaseCost, currency),
                    style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isAvailable) {
                    IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_mobile_${item.id}")) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit mobile", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_mobile_${item.id}")) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete mobile",
                            tint = ErrorCrimson,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Button(
                        onClick = onSell,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("sell_mobile_${item.id}"),
                    ) {
                        Text("Sell")
                    }
                } else {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("delete_sold_mobile_${item.id}"),
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete sold mobile",
                            tint = ErrorCrimson,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text("Delete", color = ErrorCrimson)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditMobileDialog(
    item: InventoryItem,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    var brand by remember { mutableStateOf(item.brand) }
    var model by remember { mutableStateOf(item.model) }
    var cost by remember { mutableStateOf(item.purchaseCost.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Mobile Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("IMEI: ${item.imei}", style = MonoDataStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand") }, singleLine = true)
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true)
                OutlinedTextField(
                    value = cost,
                    onValueChange = { cost = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Purchase Cost") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(brand, model, cost) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun AdminAddMobileScreen(viewModel: AdminViewModel) {
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    var brand by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var imei by remember { mutableStateOf("") }
    var imeiInvalidChars by remember { mutableStateOf(false) }
    var purchaseCost by remember { mutableStateOf("") }
    var showImeiScanner by remember { mutableStateOf(false) }
    var pendingOverwriteImei by remember { mutableStateOf<String?>(null) }

    val imeiValidation = remember(imei, imeiInvalidChars) {
        val base = validateImeiInput(imei)
        if (imeiInvalidChars && !base.hasInvalidChars) {
            base.copy(
                hasInvalidChars = true,
                isValid = false,
                errorMessage = "Only digits allowed (spaces, hyphens, and dots are ignored).",
            )
        } else {
            base
        }
    }
    val imeiOk = imeiValidation.isValid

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
                    Text("Add New Mobile to Stock", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Each handset gets a unique Inventory ID, Luhn IMEI validation, and atomic duplicate lock in Firebase.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = brand,
                        onValueChange = { brand = it },
                        label = { Text("Mobile Brand (e.g. Samsung, Apple)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_mobile_brand_input"),
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Mobile Model (e.g. Galaxy A55 256GB)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_mobile_model_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OutlinedTextField(
                            value = imei,
                            onValueChange = { raw ->
                                val stripped = stripImeiLabel(raw)
                                val checked = validateImeiInput(stripped)
                                imeiInvalidChars = checked.hasInvalidChars
                                imei = checked.normalizedDigits
                            },
                            label = { Text("IMEI Number (15 digits)") },
                            supportingText = {
                                Text(
                                    text = when {
                                        imeiValidation.hasInvalidChars -> imeiValidation.errorMessage
                                            ?: "Only digits allowed (spaces, hyphens, and dots are ignored)."
                                        imeiValidation.isValid -> "${imei.length}/15 digits • Luhn verified"
                                        imeiValidation.isTooLong -> imeiValidation.errorMessage
                                            ?: "Too many digits (${imei.length}/15). IMEI must be exactly 15 digits."
                                        imeiValidation.isExactLength -> imeiValidation.errorMessage
                                            ?: "Invalid IMEI check digit (Luhn check failed)"
                                        else -> "${imei.length}/15 digits • Enter manually or scan"
                                    },
                                    color = when {
                                        imeiValidation.hasInvalidChars || imeiValidation.isTooLong || imeiValidation.isExactLength -> ErrorCrimson
                                        imeiValidation.isValid -> ProfitGreen
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            isError = imeiValidation.hasInvalidChars || imeiValidation.isTooLong || (imeiValidation.isExactLength && !imeiValidation.isValid),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_mobile_imei_input"),
                        )
                        OutlinedButton(
                            onClick = { showImeiScanner = true },
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .height(56.dp)
                                .testTag("scan_imei_barcode_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCodeScanner,
                                contentDescription = "Scan IMEI Barcode",
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.size(4.dp))
                            Text("Scan\nBarcode", maxLines = 2, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    OutlinedTextField(
                        value = purchaseCost,
                        onValueChange = { purchaseCost = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Purchase Cost (${settings.currency})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_mobile_cost_input"),
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            viewModel.addMobile(brand, model, imei, purchaseCost) {
                                brand = ""
                                model = ""
                                imei = ""
                                imeiInvalidChars = false
                                purchaseCost = ""
                            }
                        },
                        enabled = !isBusy && brand.isNotBlank() && model.isNotBlank() && imeiOk && purchaseCost.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("save_mobile_button"),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text("Save Mobile")
                        }
                    }
                }
            }
        }
    }

    if (showImeiScanner) {
        ImeiScannerDialog(
            onDismiss = { showImeiScanner = false },
            onImeiSelected = { scannedImei ->
                showImeiScanner = false
                if (imei.isNotBlank() && imei != scannedImei) {
                    pendingOverwriteImei = scannedImei
                } else {
                    imeiInvalidChars = false
                    imei = scannedImei
                }
            },
        )
    }

    pendingOverwriteImei?.let { replacement ->
        ConfirmationDialog(
            title = "Replace Existing IMEI?",
            message = "Replace current IMEI ($imei) with scanned IMEI ($replacement)?",
            confirmLabel = "Replace",
            onConfirm = {
                imei = replacement
                pendingOverwriteImei = null
            },
            onDismiss = { pendingOverwriteImei = null },
        )
    }
}

@Composable
fun AdminSellMobileScreen(viewModel: AdminViewModel) {
    val invState by viewModel.inventoryState.collectAsStateWithLifecycle()
    val preselected by viewModel.preselectedSaleItem.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    var selectedItem by remember(preselected) { mutableStateOf(preselected) }
    var search by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var salePrice by remember { mutableStateOf("") }
    var showConfirm by remember { mutableStateOf(false) }

    val available = ((invState as? UiState.Success)?.data.orEmpty()).filter { it.status == "available" }

    if (selectedItem == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Text("Select an Available Mobile to Sell", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SearchInputBar(query = search, onQueryChange = { search = it }, placeholder = "Search brand, model or IMEI...")
            Spacer(Modifier.height(10.dp))
            val q = search.trim().lowercase()
            val matches = available.filter {
                q.isEmpty() || it.brand.lowercase().contains(q) || it.model.lowercase().contains(q) || it.imei.contains(q)
            }
            if (matches.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Outlined.PhoneAndroid,
                    title = "No available mobiles",
                    subtitle = "Add stock first before recording a sale.",
                    actionLabel = "Add Mobile",
                    onAction = { viewModel.navigate(AdminRoute.ADD_MOBILE) },
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(matches, key = { it.id }) { item ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedItem = item },
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${item.brand} ${item.model}", style = MaterialTheme.typography.titleMedium)
                                    MonoTag("IMEI ${item.imei}")
                                }
                                Text(
                                    text = formatMoney(item.purchaseCost, settings.currency),
                                    style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    } else {
        val item = selectedItem!!
        val parsedSale = salePrice.replace(",", "").trim().toLongOrNull() ?: 0L
        val profitPreview = parsedSale - item.purchaseCost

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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Sell Mobile", style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = {
                                selectedItem = null
                                viewModel.clearPreselectedSaleItem()
                            }) { Text("Change") }
                        }
                        HistoryRow("Brand", item.brand)
                        HistoryRow("Model", item.model)
                        HistoryRow("IMEI", item.imei)
                        HistoryRow("Purchase Cost", formatMoney(item.purchaseCost, settings.currency))
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("Customer Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_sale_customer_input"),
                        )
                        OutlinedTextField(
                            value = salePrice,
                            onValueChange = { salePrice = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Sale Price (${settings.currency})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_sale_price_input"),
                        )

                        if (parsedSale > 0L) {
                            Surface(
                                color = if (profitPreview >= 0) ProfitGreenBg else ErrorCrimsonBg,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Estimated Gross Profit", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        text = formatMoney(profitPreview, settings.currency),
                                        style = MonoDataStyle.copy(fontWeight = FontWeight.Bold),
                                        color = if (profitPreview >= 0) ProfitGreen else ErrorCrimson,
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { showConfirm = true },
                            enabled = !isBusy && customerName.trim().length >= 2 && parsedSale > 0L,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("admin_confirm_sale_button"),
                        ) {
                            Text("Confirm Sale")
                        }
                    }
                }
            }
        }

        if (showConfirm) {
            ConfirmationDialog(
                title = "Confirm Sale",
                message = "Sell ${item.brand} ${item.model} (${item.imei}) to $customerName for ${formatMoney(parsedSale, settings.currency)}?",
                confirmLabel = "Complete Sale",
                onConfirm = {
                    showConfirm = false
                    viewModel.completeSale(item, customerName, salePrice) {
                        customerName = ""
                        salePrice = ""
                        selectedItem = null
                    }
                },
                onDismiss = { showConfirm = false },
            )
        }
    }
}
