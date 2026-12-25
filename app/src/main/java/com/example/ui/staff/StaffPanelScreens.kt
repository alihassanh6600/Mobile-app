package com.example.ui.staff

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.InventoryItem
import com.example.data.UiState
import com.example.data.formatMoney
import com.example.ui.bills.BillsManagementScreen
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ErrorView
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.LoadingView
import com.example.ui.components.MonoTag
import com.example.ui.components.PanelBadgeChip
import com.example.ui.components.SearchInputBar
import com.example.ui.components.SidebarBrandHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LocalPanelChrome
import com.example.ui.theme.MonoDataStyle
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.StaffContainer
import com.example.ui.theme.StaffPrimary
import kotlinx.coroutines.launch

private data class StaffNavMeta(
    val route: StaffRoute,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val staffNavItems = listOf(
    StaffNavMeta(StaffRoute.DASHBOARD, Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    StaffNavMeta(StaffRoute.INVENTORY, Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
    StaffNavMeta(StaffRoute.SELL, Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale),
    StaffNavMeta(StaffRoute.BILLS, Icons.Filled.Receipt, Icons.Outlined.Receipt),
    StaffNavMeta(StaffRoute.PROFILE, Icons.Filled.Person, Icons.Outlined.PersonOutline),
)

private val staffBottomRoutes = setOf(
    StaffRoute.DASHBOARD,
    StaffRoute.INVENTORY,
    StaffRoute.SELL,
    StaffRoute.BILLS,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffPanelScreen(
    viewModel: StaffViewModel,
    onSignOut: () -> Unit,
) {
    val route by viewModel.currentRoute.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val chrome = LocalPanelChrome.current

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(feedback) {
        feedback?.let {
            snackbarHostState.showSnackbar(it.message)
            viewModel.clearFeedback()
        }
    }

    BackHandler(enabled = route != StaffRoute.DASHBOARD) {
        viewModel.navigate(StaffRoute.DASHBOARD)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 720.dp

        val drawerBody: @Composable () -> Unit = {
            SidebarBrandHeader(
                shopName = settings.shopName,
                userName = profile.fullName,
                userEmail = profile.email,
                icon = Icons.Filled.Badge,
            )
            Spacer(Modifier.height(10.dp))
            staffNavItems.forEach { item ->
                val selected = item.route == route
                NavigationDrawerItem(
                    label = { Text(item.route.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    selected = selected,
                    onClick = {
                        viewModel.navigate(item.route)
                        if (!isWide) scope.launch { drawerState.close() }
                    },
                    icon = {
                        Icon(
                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = item.route.label,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("staff_nav_${item.route.name.lowercase()}"),
                )
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(8.dp))
            NavigationDrawerItem(
                label = { Text("Logout", color = ErrorCrimson) },
                selected = false,
                onClick = {
                    if (!isWide) scope.launch { drawerState.close() }
                    onSignOut()
                },
                icon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = "Logout",
                        tint = ErrorCrimson,
                        modifier = Modifier.size(20.dp),
                    )
                },
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .testTag("staff_logout_button"),
            )
            Spacer(Modifier.height(16.dp))
        }

        val scaffoldContent: @Composable () -> Unit = {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = route.label,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            if (!isWide) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("staff_menu_button"),
                                ) {
                                    Icon(Icons.Filled.Menu, contentDescription = "Open menu")
                                }
                            }
                        },
                        actions = {
                            PanelBadgeChip(
                                label = chrome.panelBadge,
                                containerColor = chrome.headerAccent.copy(alpha = 0.25f),
                                contentColor = Color.White,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = chrome.headerBg,
                            titleContentColor = Color.White,
                            navigationIconContentColor = Color.White,
                        ),
                    )
                },
                bottomBar = {
                    if (!isWide) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            staffNavItems.filter { it.route in staffBottomRoutes }.forEach { item ->
                                val selected = route == item.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.navigate(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.route.label,
                                        )
                                    },
                                    label = { Text(item.route.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.testTag("staff_tab_${item.route.name.lowercase()}"),
                                )
                            }
                        }
                    }
                },
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        val isError = feedback?.isError == true
                        Snackbar(
                            snackbarData = data,
                            containerColor = if (isError) ErrorCrimson else ProfitGreen,
                            contentColor = Color.White,
                        )
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    when (route) {
                        StaffRoute.DASHBOARD -> StaffDashboardScreen(viewModel)
                        StaffRoute.INVENTORY -> StaffInventoryScreen(viewModel)
                        StaffRoute.SELL -> StaffSellScreen(viewModel)
                        StaffRoute.BILLS -> {
                            val billsState by viewModel.billsState.collectAsStateWithLifecycle()
                            val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
                            BillsManagementScreen(
                                billsState = billsState,
                                isAdmin = false,
                                staffViewPolicy = "all",
                                currency = settings.currency,
                                isBusy = isBusy,
                                onAddBill = viewModel::addBill,
                            )
                        }
                        StaffRoute.PROFILE -> StaffProfileScreen(viewModel, onSignOut)
                    }
                }
            }
        }

        if (isWide) {
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(
                        modifier = Modifier
                            .width(268.dp)
                            .verticalScroll(rememberScrollState()),
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                    ) { drawerBody() }
                },
                content = scaffoldContent,
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier
                            .width(284.dp)
                            .verticalScroll(rememberScrollState()),
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                    ) { drawerBody() }
                },
                content = scaffoldContent,
            )
        }
    }
}

@Composable
private fun StaffDashboardScreen(viewModel: StaffViewModel) {
    val invState by viewModel.availableInventoryState.collectAsStateWithLifecycle()
    val billsState by viewModel.billsState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()

    if (invState is UiState.Loading) {
        LoadingView("Loading your workspace...")
        return
    }
    val err = (invState as? UiState.Error)?.message
    if (err != null) {
        ErrorView(err)
        return
    }

    val available = (invState as? UiState.Success)?.data.orEmpty()
    val billsCount = (billsState as? UiState.Success)?.data?.size ?: 0

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Welcome back,",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                    Text(
                        text = profile.fullName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                    )
                    Text(
                        text = "Browse available stock, record customer sales, and submit utility or loan bills.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiMetricCard(
                    title = "Available Mobiles",
                    value = available.size.toString(),
                    icon = Icons.Filled.Inventory2,
                    accentColor = StaffPrimary,
                    accentBg = StaffContainer,
                    subtitle = "Ready to sell",
                    modifier = Modifier.weight(1f),
                    onClick = { viewModel.navigate(StaffRoute.INVENTORY) },
                )
                KpiMetricCard(
                    title = "Bills",
                    value = billsCount.toString(),
                    icon = Icons.Filled.Receipt,
                    accentColor = StaffPrimary,
                    accentBg = StaffContainer,
                    subtitle = "Unpaid & Paid (View Only)",
                    modifier = Modifier.weight(1f),
                    onClick = { viewModel.navigate(StaffRoute.BILLS) },
                )
            }
        }

        item {
            Button(
                onClick = { viewModel.navigate(StaffRoute.SELL) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("staff_dashboard_sell_button"),
            ) {
                Icon(Icons.Filled.PointOfSale, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text("Sell an Available Mobile")
            }
        }

        item {
            OutlinedButton(
                onClick = { viewModel.navigate(StaffRoute.BILLS) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("staff_dashboard_bills_button"),
            ) {
                Icon(Icons.Filled.Receipt, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text("Manage Bills (Electricity, Gas, Loan)")
            }
        }
    }
}

@Composable
private fun StaffInventoryScreen(viewModel: StaffViewModel) {
    val invState by viewModel.availableInventoryState.collectAsStateWithLifecycle()
    val search by viewModel.searchQuery.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        SearchInputBar(
            query = search,
            onQueryChange = viewModel::setSearchQuery,
            placeholder = "Search brand, model or IMEI...",
            testTag = "staff_inventory_search",
        )
        Spacer(Modifier.height(10.dp))

        when (val state = invState) {
            is UiState.Loading -> LoadingView("Loading available stock...")
            is UiState.Error -> ErrorView(state.message)
            is UiState.Success -> {
                val q = search.trim().lowercase()
                val filtered = state.data.filter {
                    q.isEmpty() ||
                        it.brand.lowercase().contains(q) ||
                        it.model.lowercase().contains(q) ||
                        it.imei.contains(q)
                }
                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Outlined.PhoneAndroid,
                        title = "No available mobiles",
                        subtitle = "Ask Admin to add stock or try a different search term.",
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(filtered, key = { it.id }) { item ->
                            StaffInventoryCard(
                                item = item,
                                currency = settings.currency,
                                onSell = { viewModel.startSellFor(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StaffInventoryCard(
    item: InventoryItem,
    currency: String,
    onSell: () -> Unit,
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
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StaffContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Smartphone, contentDescription = item.model, tint = StaffPrimary, modifier = Modifier.size(22.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("${item.brand} ${item.model}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("ID: ${item.id}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(status = item.status)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoTag("IMEI ${item.imei}")
                Column(horizontalAlignment = Alignment.End) {
                    Text("Purchase Cost", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatMoney(item.purchaseCost, currency), style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold))
                }
            }
            Button(
                onClick = onSell,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("staff_sell_button_${item.id}"),
            ) {
                Text("Sell This Mobile")
            }
        }
    }
}

@Composable
private fun StaffSellScreen(viewModel: StaffViewModel) {
    val invState by viewModel.availableInventoryState.collectAsStateWithLifecycle()
    val preselected by viewModel.preselectedItem.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    var selected by remember(preselected) { mutableStateOf(preselected) }
    var search by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var salePrice by remember { mutableStateOf("") }
    var showConfirm by remember { mutableStateOf(false) }

    val available = (invState as? UiState.Success)?.data.orEmpty()

    if (selected == null) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(14.dp))
            Text("Choose an Available Mobile", style = MaterialTheme.typography.titleMedium)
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
                    subtitle = "No stock is currently available to sell.",
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(matches, key = { it.id }) { item ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selected = item },
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${item.brand} ${item.model}", style = MaterialTheme.typography.titleMedium)
                                    MonoTag("IMEI ${item.imei}")
                                }
                                Text(formatMoney(item.purchaseCost, settings.currency), style = MonoDataStyle.copy(fontWeight = FontWeight.SemiBold), color = StaffPrimary)
                            }
                        }
                    }
                }
            }
        }
    } else {
        val item = selected!!
        val parsedPrice = salePrice.replace(",", "").trim().toLongOrNull() ?: 0L

        Box(modifier = Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Complete Sale", style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = {
                                selected = null
                                viewModel.clearPreselectedItem()
                            }) { Text("Change") }
                        }
                        DetailRow("Brand", item.brand)
                        DetailRow("Model", item.model)
                        DetailRow("IMEI", item.imei)
                        DetailRow("Purchase Cost", formatMoney(item.purchaseCost, settings.currency))
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("Customer Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("staff_sale_customer_input"),
                        )
                        OutlinedTextField(
                            value = salePrice,
                            onValueChange = { salePrice = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Sale Price (${settings.currency})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("staff_sale_price_input"),
                        )
                        Button(
                            onClick = { showConfirm = true },
                            enabled = !isBusy && customerName.trim().length >= 2 && parsedPrice > 0L,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("staff_confirm_sale_button"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                            } else {
                                Text("Confirm Sale")
                            }
                        }
                    }
                }
            }
        }

        if (showConfirm) {
            ConfirmationDialog(
                title = "Confirm Sale",
                message = "Submit sale for ${item.brand} ${item.model} (${item.imei})?",
                confirmLabel = "Confirm Sale",
                onConfirm = {
                    showConfirm = false
                    viewModel.completeSale(item, customerName, salePrice) {
                        customerName = ""
                        salePrice = ""
                        selected = null
                    }
                },
                onDismiss = { showConfirm = false },
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoDataStyle.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun StaffProfileScreen(
    viewModel: StaffViewModel,
    onSignOut: () -> Unit,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    var fullName by remember(profile.fullName) { mutableStateOf(profile.fullName) }

    Box(modifier = Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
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
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Staff Profile", style = MaterialTheme.typography.titleLarge)
                    DetailRow("Role", "Authorized Staff")
                    DetailRow("Verified Gmail", profile.email)
                    DetailRow("Account Status", if (profile.active) "Active" else "Inactive")
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("staff_profile_name_input"),
                    )
                    Button(
                        onClick = { viewModel.updateDisplayName(fullName) },
                        enabled = !isBusy && fullName.trim().length >= 2 && fullName.trim() != profile.fullName,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Save Name")
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Sign Out")
                    }
                }
            }
        }
    }
}
