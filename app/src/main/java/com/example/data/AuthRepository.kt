package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

private const val AUTH_TAG = "Auth"

sealed interface AccessResolution {
    data object Loading : AccessResolution
    data class Admin(val profile: UserProfile) : AccessResolution
    data class Staff(val profile: UserProfile) : AccessResolution
    data class NeedsStaffRegistration(val staffRecord: AuthorizedStaff, val emailKey: String) : AccessResolution
    data class Unauthorized(val email: String, val message: String) : AccessResolution
    data class Deactivated(val email: String, val message: String) : AccessResolution
    data class Error(val message: String) : AccessResolution
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope,
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit,
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found.")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type received.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign-in failed. Please try again.")
        }
    }
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {},
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

class AuthRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    suspend fun resolveAccess(user: FirebaseUser): AccessResolution {
        val rawEmail = user.email?.let { normalizeEmail(it) }.orEmpty()
        if (rawEmail.isBlank() || !user.isEmailVerified) {
            return AccessResolution.Unauthorized(
                email = rawEmail,
                message = "A verified Gmail account is required to access Mobile Shop.",
            )
        }

        // 1. Check authorized Admin Gmail accounts or /admins/{uid} doc
        val isListedAdmin = if (rawEmail in ADMIN_EMAILS) {
            true
        } else {
            try {
                db.collection("admins").document(user.uid).get().await().exists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, "admins/${user.uid}")
                false
            }
        }

        if (isListedAdmin) {
            return ensureAdminProfile(user, rawEmail)
        }

        // 2. Verify Gmail against Admin-managed /authorizedStaff/{emailKey}
        val key = emailToDocId(rawEmail)
        val staffSnap = try {
            db.collection("authorizedStaff").document(key).get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "authorizedStaff/$key")
            return AccessResolution.Error(friendlyErrorMessage(e, "Unable to verify staff authorization."))
        }

        if (!staffSnap.exists()) {
            return AccessResolution.Unauthorized(
                email = rawEmail,
                message = UNAUTHORIZED_GMAIL_MESSAGE,
            )
        }

        val staff = staffSnap.toObject(
            AuthorizedStaff::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
        ) ?: return AccessResolution.Unauthorized(rawEmail, UNAUTHORIZED_GMAIL_MESSAGE)

        if (!staff.active || staff.status == "deactivated" || staff.status == "revoked") {
            return AccessResolution.Deactivated(rawEmail, DEACTIVATED_STAFF_MESSAGE)
        }

        // Pending/unlinked authorization: prompt Staff to confirm full name & complete one-time registration
        if (staff.linkedUid.isBlank() && (staff.status == "pending" || staff.status == "active")) {
            return AccessResolution.NeedsStaffRegistration(staffRecord = staff, emailKey = key)
        }

        // Prevent duplicate registration on a different Firebase Auth UID
        if (staff.linkedUid != user.uid) {
            return AccessResolution.Unauthorized(
                email = rawEmail,
                message = "This authorized Gmail is already registered to another account. Please contact your Admin.",
            )
        }

        // Existing active linked staff member: load profile (always enforce role = "staff")
        val loadedProfile = try {
            db.collection("users").document(user.uid).get().await()
                .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "users/${user.uid}")
            null
        }
        val profile = (loadedProfile ?: UserProfile(
            id = user.uid,
            userId = user.uid,
            email = rawEmail,
            fullName = staff.fullName,
            role = "staff",
            staffDocId = key,
            active = true,
        )).copy(
            role = "staff",
            staffDocId = key,
            active = true,
        )

        return AccessResolution.Staff(profile)
    }

    private suspend fun ensureAdminProfile(user: FirebaseUser, email: String): AccessResolution {
        val docRef = db.collection("users").document(user.uid)
        return try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                val existing = snap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                if (existing != null) {
                    return AccessResolution.Admin(existing)
                }
            }
            val displayName = user.displayName?.trim()?.takeIf { it.length >= 2 } ?: "Shop Admin"
            val payload = mapOf(
                "userId" to user.uid,
                "email" to email,
                "fullName" to displayName.take(80),
                "role" to "admin",
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            AccessResolution.Admin(
                UserProfile(
                    id = user.uid,
                    userId = user.uid,
                    email = email,
                    fullName = displayName.take(80),
                    role = "admin",
                    active = true,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            AccessResolution.Error(friendlyErrorMessage(e, "Failed to initialize Admin profile."))
        }
    }

    /** Atomically links the verified Google UID to the pending/unlinked authorizedStaff record and creates/updates /users/{uid}. */
    suspend fun completeStaffRegistration(fullName: String, emailKey: String): Result<UserProfile> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
        val email = user.email?.let { normalizeEmail(it) }.orEmpty()
        val cleanName = fullName.trim()
        if (cleanName.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Full name must be between 2 and 80 characters."))
        }
        return try {
            val staffRef = db.collection("authorizedStaff").document(emailKey)
            val userRef = db.collection("users").document(user.uid)

            db.runTransaction { tx ->
                // All reads MUST execute before any writes in Firestore transactions
                val staffSnap = tx.get(staffRef)
                val userSnap = tx.get(userRef)

                if (!staffSnap.exists()) {
                    throw IllegalStateException(UNAUTHORIZED_GMAIL_MESSAGE)
                }
                val isActive = staffSnap.getBoolean("active") == true
                val status = staffSnap.getString("status").orEmpty()
                val linkedUid = staffSnap.getString("linkedUid").orEmpty()
                if (!isActive || status == "deactivated" || status == "revoked") {
                    throw IllegalStateException(DEACTIVATED_STAFF_MESSAGE)
                }
                if (linkedUid.isNotBlank() && linkedUid != user.uid) {
                    throw IllegalStateException("This authorized Gmail is already registered to another account.")
                }

                tx.update(
                    staffRef,
                    mapOf(
                        "linkedUid" to user.uid,
                        "status" to "active",
                        "fullName" to cleanName,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )

                if (userSnap.exists()) {
                    // Safely transition pre-existing profile (e.g. former Admin) to Staff while preserving createdAt
                    tx.update(
                        userRef,
                        mapOf(
                            "fullName" to cleanName,
                            "role" to "staff",
                            "staffDocId" to emailKey,
                            "active" to true,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    )
                } else {
                    tx.set(
                        userRef,
                        mapOf(
                            "userId" to user.uid,
                            "email" to email,
                            "fullName" to cleanName,
                            "role" to "staff",
                            "staffDocId" to emailKey,
                            "active" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    )
                }
            }.await()

            Result.success(
                UserProfile(
                    id = user.uid,
                    userId = user.uid,
                    email = email,
                    fullName = cleanName,
                    role = "staff",
                    staffDocId = emailKey,
                    active = true,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) return Result.failure(e)
            handleFirestoreError(e, OperationType.WRITE, "authorizedStaff/$emailKey")
            Result.failure(Exception(friendlyErrorMessage(e, "Staff registration failed. Please try again.")))
        }
    }

    suspend fun updateOwnDisplayName(newName: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in."))
        val clean = newName.trim()
        if (clean.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Name must be 2 to 80 characters."))
        }
        val path = "users/$uid"
        return try {
            db.collection("users").document(uid).update(
                mapOf(
                    "fullName" to clean,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Could not update profile name.")))
        }
    }
}
