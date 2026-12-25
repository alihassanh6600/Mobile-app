package com.example.ui.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SupervisedUserCircle
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SupervisedUserCircle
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
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.bills.BillsManagementScreen
import com.example.ui.components.PanelBadgeChip
import com.example.ui.components.SidebarBrandHeader
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LocalPanelChrome
import com.example.ui.theme.ProfitGreen
import kotlinx.coroutines.launch

private data class AdminNavMeta(
    val route: AdminRoute,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val adminNavItems = listOf(
    AdminNavMeta(AdminRoute.DASHBOARD, Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    AdminNavMeta(AdminRoute.INVENTORY, Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
    AdminNavMeta(AdminRoute.ADD_MOBILE, Icons.Filled.AddCircle, Icons.Outlined.AddCircleOutline),
    AdminNavMeta(AdminRoute.SALES, Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale),
    AdminNavMeta(AdminRoute.SALES_HISTORY, Icons.Filled.ReceiptLong, Icons.Outlined.ReceiptLong),
    AdminNavMeta(AdminRoute.BILLS, Icons.Filled.Receipt, Icons.Outlined.Receipt),
    AdminNavMeta(AdminRoute.STAFF, Icons.Filled.SupervisedUserCircle, Icons.Outlined.SupervisedUserCircle),
    AdminNavMeta(AdminRoute.CUSTOMERS, Icons.Filled.Group, Icons.Outlined.Group),
    AdminNavMeta(AdminRoute.REPORTS, Icons.Filled.Assessment, Icons.Outlined.Assessment),
    AdminNavMeta(AdminRoute.SETTINGS, Icons.Filled.Settings, Icons.Outlined.Settings),
)

private val adminBottomRoutes = setOf(
    AdminRoute.DASHBOARD,
    AdminRoute.INVENTORY,
    AdminRoute.SALES,
    AdminRoute.BILLS,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    viewModel: AdminViewModel,
    onSignOut: () -> Unit,
) {
    val route by viewModel.currentRoute.collectAsStateWithLifecycle()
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

    BackHandler(enabled = route != AdminRoute.DASHBOARD) {
        viewModel.navigate(AdminRoute.DASHBOARD)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 720.dp

        val drawerBody: @Composable () -> Unit = {
            SidebarBrandHeader(
                shopName = settings.shopName,
                userName = viewModel.adminProfile.fullName,
                userEmail = viewModel.adminProfile.email,
                icon = Icons.Filled.AdminPanelSettings,
            )
            Spacer(Modifier.height(10.dp))
            adminNavItems.forEach { item ->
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
                        .testTag("admin_nav_${item.route.name.lowercase()}"),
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
                    .testTag("admin_logout_button"),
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
                                    modifier = Modifier.testTag("admin_menu_button"),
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
                            adminNavItems.filter { it.route in adminBottomRoutes }.forEach { item ->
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
                                    modifier = Modifier.testTag("admin_tab_${item.route.name.lowercase()}"),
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
                        AdminRoute.DASHBOARD -> AdminDashboardScreen(viewModel)
                        AdminRoute.INVENTORY -> AdminInventoryScreen(viewModel)
                        AdminRoute.ADD_MOBILE -> AdminAddMobileScreen(viewModel)
                        AdminRoute.SALES -> AdminSellMobileScreen(viewModel)
                        AdminRoute.SALES_HISTORY -> AdminSalesHistoryScreen(viewModel)
                        AdminRoute.BILLS -> {
                            val billsState by viewModel.billsState.collectAsStateWithLifecycle()
                            val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
                            BillsManagementScreen(
                                billsState = billsState,
                                isAdmin = true,
                                staffViewPolicy = "all",
                                currency = settings.currency,
                                isBusy = isBusy,
                                onAddBill = viewModel::addBill,
                                onUpdateBill = viewModel::updateBill,
                                onDeleteBill = viewModel::deleteBill,
                            )
                        }
                        AdminRoute.STAFF -> AdminStaffScreen(viewModel)
                        AdminRoute.CUSTOMERS -> AdminCustomersScreen(viewModel)
                        AdminRoute.REPORTS -> AdminReportsScreen(viewModel)
                        AdminRoute.SETTINGS -> AdminSettingsScreen(viewModel)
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
                    ) {
                        drawerBody()
                    }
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
                    ) {
                        drawerBody()
                    }
                },
                content = scaffoldContent,
            )
        }
    }
}
