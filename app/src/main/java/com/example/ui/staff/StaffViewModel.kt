package com.example.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AuthRepository
import com.example.data.BillCategory
import com.example.data.BillRecord
import com.example.data.InventoryItem
import com.example.data.ShopRepository
import com.example.data.ShopSettings
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.friendlyErrorMessage
import com.example.ui.admin.ActionFeedback
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

enum class StaffRoute(val label: String) {
    DASHBOARD("Dashboard"),
    INVENTORY("Inventory"),
    SELL("Sell Mobile"),
    BILLS("Bills"),
    PROFILE("Profile"),
}

/**
 * Staff-scoped ViewModel.
 * Strictly has ZERO reads on /sales, /saleFinancials, or /customers, and NO edit/delete on /bills.
 */
class StaffViewModel(
    private val shopRepository: ShopRepository,
    private val authRepository: AuthRepository,
    initialProfile: UserProfile,
) : ViewModel() {

    private val staffUid = initialProfile.userId

    private val _profile = MutableStateFlow(initialProfile)
    val profile: StateFlow<UserProfile> = _profile.asStateFlow()

    private val _currentRoute = MutableStateFlow(StaffRoute.DASHBOARD)
    val currentRoute: StateFlow<StaffRoute> = _currentRoute.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _preselectedItem = MutableStateFlow<InventoryItem?>(null)
    val preselectedItem: StateFlow<InventoryItem?> = _preselectedItem.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _feedback = MutableStateFlow<ActionFeedback?>(null)
    val feedback: StateFlow<ActionFeedback?> = _feedback.asStateFlow()

    // Strictly available mobiles only (matches firestore.rules allow list)
    val availableInventoryState: StateFlow<UiState<List<InventoryItem>>> =
        shopRepository.observeAvailableInventory(staffUid)
            .toUiState("Failed to load available inventory.")

    private val loadedSettingsState: StateFlow<ShopSettings?> =
        shopRepository.observeSettings(staffUid)
            .map<ShopSettings, ShopSettings?> { it }
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                emit(ShopSettings())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val settingsState: StateFlow<ShopSettings> =
        loadedSettingsState
            .map { it ?: ShopSettings() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ShopSettings())

    // Real-time shared bills stream: ALL active staff see Admin and Staff bills (read-only)
    val billsState: StateFlow<UiState<List<BillRecord>>> =
        shopRepository.observeStaffBills(staffUid, "all")
            .toUiState("Failed to load bills.")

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

    fun navigate(route: StaffRoute) {
        if (route != StaffRoute.SELL) {
            _preselectedItem.value = null
        }
        _currentRoute.value = route
    }

    fun startSellFor(item: InventoryItem) {
        _preselectedItem.value = item
        _currentRoute.value = StaffRoute.SELL
    }

    fun clearPreselectedItem() {
        _preselectedItem.value = null
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearFeedback() {
        _feedback.value = null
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
            val result = shopRepository.sellMobile(
                inventoryId = item.id,
                customerName = customerName,
                salePrice = price,
                sellerName = _profile.value.fullName,
                sellerRole = "staff",
            )
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _preselectedItem.value = null
                    _feedback.value = ActionFeedback("Sale submitted successfully.")
                    onSuccess()
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Sale could not be completed.", isError = true)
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
            val result = shopRepository.addBill(
                category = category,
                company = company,
                consumerNumber = consumerNumber,
                consumerId = consumerId,
                name = name,
                amount = amount,
                date = date,
                creatorName = _profile.value.fullName,
                creatorRole = "staff",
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

    fun updateDisplayName(newName: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = authRepository.updateOwnDisplayName(newName)
            _isBusy.value = false
            result.fold(
                onSuccess = {
                    _profile.value = _profile.value.copy(fullName = newName.trim())
                    _feedback.value = ActionFeedback("Profile name updated.")
                },
                onFailure = { e ->
                    _feedback.value = ActionFeedback(e.message ?: "Could not update profile.", isError = true)
                },
            )
        }
    }
}
