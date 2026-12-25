package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        Firebase.auth.currentUser
    } catch (_: Exception) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun friendlyErrorMessage(exception: Throwable, fallback: String): String {
    val causes = generateSequence(exception) { it.cause }
    val fsError = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
    val raw = fsError?.message ?: exception.message ?: return fallback
    return when {
        raw.contains("PERMISSION_DENIED", ignoreCase = true) ->
            "Permission denied. Your account may not be authorized for this action."
        raw.contains("UNAVAILABLE", ignoreCase = true) ->
            "Network unavailable. Please check your connection and try again."
        raw.contains("ABORTED", ignoreCase = true) ->
            "Another update happened at the same time. Please retry."
        raw.contains("Quota exceeded", ignoreCase = true) ->
            "Daily database quota exceeded. Please try again tomorrow."
        else -> exception.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
    }
}
