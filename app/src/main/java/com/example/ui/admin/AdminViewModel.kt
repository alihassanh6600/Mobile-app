package com.example.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AuthorizedStaff
import com.example.data.BillCategory
import com.example.data.BillRecord
import com.example.data.CustomerRecord
import com.example.data.InventoryItem
import com.example.data.SaleFinancial
import com.example.data.ShopRepository
import com.example.data.ShopSettings
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.friendlyErrorMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

enum class AdminRoute(val label: String) {
    DASHBOARD("Dashboard"),
    INVENTORY("Inventory"),
    ADD_MOBILE("Add Mobile"),
    SALES("Sell Mobile"),
    SALES_HISTORY("Sales History"),
    BILLS("Bills"),
    STAFF("Staff"),
    CUSTOMERS("Customers"),
    REPORTS("Reports"),
    SETTINGS("Settings"),
}

enum class InventoryFilter(val label: String) {
    ALL("All"),
    AVAILABLE("Available"),
    SOLD("Sold"),
}

enum class ReportPeriod(val label: String, val days: Int) {
    DAILY("Daily", 1),
    WEEKLY("Weekly", 7),
    MONTHLY("Monthly", 30),
    YEARLY("Yearly", 365),
}

data class ActionFeedback(
    val message: String,
    val isError: Boolean = false,
)

data class StaffPerformanceSummary(
    val email: String,
    val name: String,
    val role: String,
    val unitsSold: Int,
    val revenue: Long,
    val profit: Long,
)

class AdminViewModel(
    private val repository: ShopRepository,
    val adminProfile: UserProfile,
) : ViewModel() {

    private val adminUid = adminProfile.userId

    private val _currentRoute = MutableStateFlow(AdminRoute.DASHBOARD)
    val currentRoute: StateFlow<AdminRoute> = _currentRoute.asStateFlow()

    private val _inventorySearch = MutableStateFlow("")
    val inventorySearch: StateFlow<String> = _inventorySearch.asStateFlow()

    private val _inventoryFilter = MutableStateFlow(InventoryFilter.ALL)
    val inventoryFilter: StateFlow<InventoryFilter> = _inventoryFilter.asStateFlow()

    private val _salesSearch = MutableStateFlow("")
    val salesSearch: StateFlow<String> = _salesSearch.asStateFlow()

    private val _customerSearch = MutableStateFlow("")
    val customerSearch: StateFlow<String> = _customerSearch.asStateFlow()

    private val _reportPeriod = MutableStateFlow(ReportPeriod.WEEKLY)
    val reportPeriod: StateFlow<ReportPeriod> = _reportPeriod.asStateFlow()

    private val _preselectedSaleItem = MutableStateFlow<InventoryItem?>(null)
    val preselectedSaleItem: StateFlow<InventoryItem?> = _preselectedSaleItem.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _feedback = MutableStateFlow<ActionFeedback?>(null)
    val feedback: StateFlow<ActionFeedback?> = _feedback.asStateFlow()

    val inventoryState: StateFlow<UiState<List<InventoryItem>>> =
        repository.observeAllInventory(adminUid)
            .toUiState("Failed to load inventory.")

    val saleFinancialsState: StateFlow<UiState<List<SaleFinancial>>> =
        repository.observeSaleFinancials(adminUid)
            .toUiState("Failed to load financial sales history.")

    val staffState: StateFlow<UiState<List<AuthorizedStaff>>> =
        repository.observeAuthorizedStaff(adminUid)
            .toUiState("Failed to load authorized staff.")

    val customersState: StateFlow<UiState<List<CustomerRecord>>> =
        repository.observeAllCustomers(adminUid)
            .toUiState("Failed to load customers.")

    val billsState: StateFlow<UiState<List<BillRecord>>> =
        repository.observeAllBills(adminUid)
            .toUiState("Failed to load bills.")

    val settingsState: StateFlow<ShopSettings> =
        repository.observeSettings(adminUid)
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                emit(ShopSettings())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ShopSettings())

    private fun <T> kotlinx.coroutines.flow.Flow<T>.toUiState(fallback: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                emit(UiState.Error(friendlyErrorMessage(fsError ?: error, fallback)))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    fun navigate(route: AdminRoute) {
        if (route != AdminRoute.SALES) {
            _preselectedSaleItem.value = null
        }
        _currentRoute.value = route
    }

    fun startSellFor(item: InventoryItem) {
        _preselectedSaleItem.value = item
        _currentRoute.value = AdminRoute.SALES
    }

    fun clearPreselectedSaleItem() {
        _preselectedSaleItem.value = null
    }

    fun setInventorySearch(query: String) {
        _inventorySearch.value = query
    }

    fun setInventoryFilter(filter: InventoryFilter) {
        _inventoryFilter.value = filter
    }

    fun setSalesSearch(query: String) {
        _salesSearch.value = query
    }

    fun setCustomerSearch(query: String) {
        _customerSearch.value = query
    }

    fun setReportPeriod(period: ReportPeriod) {
        _reportPeriod.value = period
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun addMobile(
        brand: String,
        model: String,
        imei: String,
        purchaseCostText: String,
        onSuccess: () -> Unit,
    ) {
        val cost = purchaseCostText.replace(",", "").trim().toLongOrNull()
        if (cost == null || cost < 0L) {
            _feedback.value = ActionFeedback("Please enter a valid numeric purchase cost.", isError = true)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.addMobile(brand, model, imei, cost)
            _isBusy.value = false
            result.fold(
                onSuccess = { id ->
                    _feedback.value = ActionFeedback("Saved handset ($id) to inventory.")
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Could not save mobile.", isError = true)
                },
            )
        }
    }

    fun updateMobile(
        inventoryId: String,
        brand: String,
        model: String,
        purchaseCostText: String,
        onSuccess: () -> Unit,
    ) {
        val cost = purchaseCostText.replace(",", "").trim().toLongOrNull()
        if (cost == null || cost < 0L) {
            _feedback.value = ActionFeedback("Enter a valid numeric purchase cost.", isError = true)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.updateMobile(inventoryId, brand, model, cost)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("Mobile details updated.")
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Update failed.", isError = true)
                },
            )
        }
    }

    fun deleteMobile(item: InventoryItem) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.deleteAvailableMobile(item)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("Removed ${item.brand} ${item.model} from inventory.")
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Delete failed.", isError = true)
                },
            )
        }
    }

    fun deleteSoldMobile(item: InventoryItem) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.deleteSoldMobile(item)
            _isBusy.value = false
            result.fold(
                onSuccess = { removedProfit ->
                    val profitLabel = if (removedProfit != 0L) {
                        " Removed profit: ${removedProfit} PKR."
                    } else {
                        ""
                    }
                    _feedback.value = ActionFeedback(
                        "Deleted sold mobile ${item.brand} ${item.model} and cleaned linked sale records.$profitLabel",
                    )
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Failed to delete sold mobile.", isError = true)
                },
            )
        }
    }

    fun completeSale(
        item: InventoryItem,
        customerName: String,
        salePriceText: String,
        onSuccess: () -> Unit,
    ) {
        val price = salePriceText.replace(",", "").trim().toLongOrNull()
        if (price == null || price <= 0L) {
            _feedback.value = ActionFeedback("Enter a valid sale price greater than zero.", isError = true)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.sellMobile(
                inventoryId = item.id,
                customerName = customerName,
                salePrice = price,
                sellerName = adminProfile.fullName,
                sellerRole = "admin",
            )
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _preselectedSaleItem.value = null
                    _feedback.value = ActionFeedback("Sale recorded for $customerName.")
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Sale failed.", isError = true)
                },
            )
        }
    }

    fun addAuthorizedStaff(fullName: String, email: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.addAuthorizedStaff(fullName, email)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("Authorized $email for Staff access.")
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Failed to authorize Gmail.", isError = true)
                },
            )
        }
    }

    fun setStaffAccess(staff: AuthorizedStaff, status: String, active: Boolean) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.updateStaffStatus(staff, status, active)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("${staff.fullName} marked as ${status.replaceFirstChar { it.uppercase() }}.")
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Could not update staff status.", isError = true)
                },
            )
        }
    }

    fun removeStaff(staff: AuthorizedStaff) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.removeAuthorizedStaff(staff)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("Removed ${staff.email} from authorized staff.")
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Could not remove staff.", isError = true)
                },
            )
        }
    }

    fun saveShopSettings(
        shopName: String,
        currency: String,
        ownerContact: String,
        thresholdText: String,
        staffBillViewPolicy: String = "all",
    ) {
        val threshold = thresholdText.trim().toLongOrNull() ?: -1L
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.saveSettings(shopName, currency, ownerContact, threshold, staffBillViewPolicy)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("Shop settings saved.")
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Failed to save settings.", isError = true)
                },
            )
        }
    }

    fun addBill(
        category: BillCategory,
        company: String,
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        schedule: com.example.data.BillScheduleMetadata = com.example.data.BillScheduleMetadata(),
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.addBill(
                category = category,
                company = company,
                consumerNumber = consumerNumber,
                consumerId = consumerId,
                name = name,
                amount = amount,
                date = date,
                creatorName = adminProfile.fullName,
                creatorRole = "admin",
                schedule = schedule,
            )
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("${company} ${category.label} bill added successfully.")
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Failed to add bill.", isError = true)
                },
            )
        }
    }

    fun updateBill(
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
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.updateBill(
                billId = billId,
                category = category,
                company = company,
                consumerNumber = consumerNumber,
                consumerId = consumerId,
                name = name,
                amount = amount,
                date = date,
                paymentStatus = paymentStatus,
                transactionId = transactionId,
                paymentDate = paymentDate,
                adminName = adminProfile.fullName,
            )
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    val statusLabel = if (paymentStatus.equals("PAID", ignoreCase = true)) {
                        "Bill marked as PAID and moved to PAID tab."
                    } else {
                        "Bill updated (UNPAID)."
                    }
                    _feedback.value = ActionFeedback(statusLabel)
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Failed to update bill.", isError = true)
                },
            )
        }
    }

    fun deleteBill(bill: BillRecord) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.deleteBill(bill.id)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ActionFeedback("Deleted ${bill.company} bill.")
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Failed to delete bill.", isError = true)
                },
            )
        }
    }
}
