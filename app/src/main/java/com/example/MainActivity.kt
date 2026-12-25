package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.AccessResolution
import com.example.data.AuthRepository
import com.example.data.ShopRepository
import com.example.data.attemptAutoSignIn
import com.example.data.authStateFlow
import com.example.data.signOutUser
import com.example.ui.admin.AdminPanelScreen
import com.example.ui.admin.AdminViewModel
import com.example.ui.auth.AccessBlockedScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.StaffRegistrationScreen
import com.example.ui.components.LoadingView
import com.example.ui.staff.StaffPanelScreen
import com.example.ui.staff.StaffViewModel
import com.example.ui.theme.MobileShopTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MobileShopApp()
        }
    }
}

@Composable
private fun MobileShopApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val db = remember(context) {
        FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))
    }
    val authRepository = remember(db) { AuthRepository(db) }
    val currentUser by Firebase.auth.authStateFlow().collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    var autoSignInChecked by remember { mutableStateOf(Firebase.auth.currentUser != null) }

    LaunchedEffect(Unit) {
        if (!autoSignInChecked) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = { autoSignInChecked = true },
                onUnauthenticated = { autoSignInChecked = true },
            )
        }
    }

    val performSignOut: () -> Unit = {
        signOutUser(credentialManager = credentialManager, scope = scope)
    }

    if (!autoSignInChecked) {
        MobileShopTheme(isStaffPanel = false) {
            LoadingView("Checking session...")
        }
        return
    }

    val user = currentUser
    if (user == null) {
        MobileShopTheme(isStaffPanel = false) {
            AuthScreen(onAuthSuccess = { /* AuthStateListener updates currentUser automatically */ })
        }
    } else {
        key(user.uid) {
            AuthenticatedGate(
                userId = user.uid,
                authRepository = authRepository,
                onSignOut = performSignOut,
            )
        }
    }
}

@Composable
private fun AuthenticatedGate(
    userId: String,
    authRepository: AuthRepository,
    onSignOut: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var resolution by remember(userId) { mutableStateOf<AccessResolution>(AccessResolution.Loading) }
    var regBusy by remember { mutableStateOf(false) }
    var regError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(userId) {
        val current = Firebase.auth.currentUser
        if (current != null && current.uid == userId) {
            resolution = authRepository.resolveAccess(current)
        }
    }

    when (val state = resolution) {
        is AccessResolution.Loading -> MobileShopTheme(isStaffPanel = false) {
            LoadingView("Verifying Gmail authorization...")
        }

        is AccessResolution.Unauthorized -> MobileShopTheme(isStaffPanel = false) {
            AccessBlockedScreen(
                title = "Access Not Authorized",
                email = state.email,
                message = state.message,
                isWarning = false,
                onSignOut = onSignOut,
            )
        }

        is AccessResolution.Deactivated -> MobileShopTheme(isStaffPanel = false) {
            AccessBlockedScreen(
                title = "Account Deactivated",
                email = state.email,
                message = state.message,
                isWarning = true,
                onSignOut = onSignOut,
            )
        }

        is AccessResolution.Error -> MobileShopTheme(isStaffPanel = false) {
            AccessBlockedScreen(
                title = "Verification Error",
                email = Firebase.auth.currentUser?.email.orEmpty(),
                message = state.message,
                isWarning = true,
                onSignOut = onSignOut,
            )
        }

        is AccessResolution.NeedsStaffRegistration -> MobileShopTheme(isStaffPanel = true) {
            StaffRegistrationScreen(
                staffRecord = state.staffRecord,
                isSubmitting = regBusy,
                errorMessage = regError,
                onCompleteRegistration = { fullName ->
                    regBusy = true
                    regError = null
                    scope.launch {
                        val result = authRepository.completeStaffRegistration(fullName, state.emailKey)
                        regBusy = false
                        result.fold(
                            onSuccess = { profile ->
                                resolution = AccessResolution.Staff(profile)
                            },
                            onFailure = { e ->
                                regError = e.message ?: "Registration failed."
                            },
                        )
                    }
                },
                onSignOut = onSignOut,
            )
        }

        is AccessResolution.Admin -> MobileShopTheme(isStaffPanel = false) {
            val adminViewModel: AdminViewModel = viewModel(
                key = "admin_$userId",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                        AdminViewModel(ShopRepository(db), state.profile)
                    }
                },
            )
            AdminPanelScreen(viewModel = adminViewModel, onSignOut = onSignOut)
        }

        is AccessResolution.Staff -> MobileShopTheme(isStaffPanel = true) {
            val staffViewModel: StaffViewModel = viewModel(
                key = "staff_$userId",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                        StaffViewModel(ShopRepository(db), AuthRepository(db), state.profile)
                    }
                },
            )
            StaffPanelScreen(viewModel = staffViewModel, onSignOut = onSignOut)
        }
    }
}
