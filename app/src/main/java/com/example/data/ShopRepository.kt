package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

class ShopRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private fun requireUserId(): String = auth.currentUser?.uid
        ?: throw IllegalStateException("User must be signed in before accessing Mobile Shop data.")

    private fun requireUserEmail(): String = auth.currentUser?.email?.let { normalizeEmail(it) }
        ?: throw IllegalStateException("Verified Gmail address is missing.")

    private fun <T> Flow<T>.logFirestoreErrors(op: OperationType, path: String, expectedUid: String? = null): Flow<T> =
        catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val stillValid = expectedUid == null || auth.currentUser?.uid == expectedUid
            if (stillValid) {
                handleFirestoreError(fsError ?: error, op, path)
            }
            throw error
        }

    // --- INVENTORY ---

    /** Admin-only full inventory stream (available + sold). */
    fun observeAllInventory(adminUid: String): Flow<List<InventoryItem>> =
        db.collection("inventory")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(InventoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "inventory", adminUid)

    /** Staff-safe query matching firestore.rules allow list predicate (status == "available"). */
    fun observeAvailableInventory(staffUid: String): Flow<List<InventoryItem>> =
        db.collection("inventory")
            .whereEqualTo("status", "available")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(InventoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "inventory", staffUid)

    /** Atomically locks IMEI in /imeiIndex and adds the mobile handset to /inventory. */
    suspend fun addMobile(
        brand: String,
        model: String,
        imei: String,
        purchaseCost: Long,
    ): Result<String> {
        val cleanBrand = brand.trim()
        val cleanModel = model.trim()
        val imeiCheck = validateImeiInput(imei)
        val cleanImei = imeiCheck.normalizedDigits

        if (cleanBrand.isEmpty() || cleanBrand.length > 60) {
            return Result.failure(IllegalArgumentException("Brand must be 1 to 60 characters."))
        }
        if (cleanModel.isEmpty() || cleanModel.length > 80) {
            return Result.failure(IllegalArgumentException("Model must be 1 to 80 characters."))
        }
        if (!imeiCheck.isValid) {
            return Result.failure(
                IllegalArgumentException(imeiCheck.errorMessage ?: "Please enter a valid 15-digit IMEI number."),
            )
        }
        if (purchaseCost < 0L || purchaseCost > 100_000_000L) {
            return Result.failure(IllegalArgumentException("Enter a valid purchase cost."))
        }

        val inventoryId = "MOB-${UUID.randomUUID().toString().replace("-", "").take(8).uppercase()}"
        return try {
            val uid = requireUserId()
            val imeiRef = db.collection("imeiIndex").document(cleanImei)
            val invRef = db.collection("inventory").document(inventoryId)

            db.runTransaction { tx ->
                val existingImei = tx.get(imeiRef)
                if (existingImei.exists()) {
                    throw IllegalStateException("Duplicate IMEI: a mobile with IMEI $cleanImei already exists.")
                }
                tx.set(
                    imeiRef,
                    mapOf(
                        "imei" to cleanImei,
                        "inventoryId" to inventoryId,
                        "createdByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                    ),
                )
                tx.set(
                    invRef,
                    mapOf(
                        "brand" to cleanBrand,
                        "model" to cleanModel,
                        "imei" to cleanImei,
                        "purchaseCost" to purchaseCost,
                        "status" to "available",
                        "createdByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
            }.await()
            Result.success(inventoryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) return Result.failure(e)
            handleFirestoreError(e, OperationType.CREATE, "inventory/$inventoryId")
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to add mobile to inventory.")))
        }
    }

    /** Admin-only edit of an available mobile handset (brand, model, purchaseCost). */
    suspend fun updateMobile(
        inventoryId: String,
        brand: String,
        model: String,
        purchaseCost: Long,
    ): Result<Unit> {
        val cleanBrand = brand.trim()
        val cleanModel = model.trim()
        if (cleanBrand.isEmpty() || cleanBrand.length > 60) {
            return Result.failure(IllegalArgumentException("Brand must be 1 to 60 characters."))
        }
        if (cleanModel.isEmpty() || cleanModel.length > 80) {
            return Result.failure(IllegalArgumentException("Model must be 1 to 80 characters."))
        }
        if (purchaseCost < 0L || purchaseCost > 100_000_000L) {
            return Result.failure(IllegalArgumentException("Enter a valid purchase cost."))
        }
        val path = "inventory/$inventoryId"
        return try {
            requireUserId()
            db.collection("inventory").document(inventoryId).update(
                mapOf(
                    "brand" to cleanBrand,
                    "model" to cleanModel,
                    "purchaseCost" to purchaseCost,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to update mobile details.")))
        }
    }

    /** Admin-only deletion of an available handset along with its IMEI index lock. */
    suspend fun deleteAvailableMobile(item: InventoryItem): Result<Unit> {
        if (item.status != "available") {
            return Result.failure(IllegalStateException("Sold mobiles cannot be deleted."))
        }
        val path = "inventory/${item.id}"
        return try {
            requireUserId()
            val invRef = db.collection("inventory").document(item.id)
            val imeiRef = db.collection("imeiIndex").document(item.imei)
            db.runTransaction { tx ->
                val snap = tx.get(invRef)
                if (!snap.exists()) return@runTransaction
                if (snap.getString("status") != "available") {
                    throw IllegalStateException("This handset has already been sold and cannot be deleted.")
                }
                tx.delete(invRef)
                tx.delete(imeiRef)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) return Result.failure(e)
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to delete handset.")))
        }
    }

    /**
     * Admin-only atomic deletion of a sold mobile and its linked sale, financial profit,
     * customer, and IMEI lock records, writing an immutable /deletedSalesAudit/{invId} record.
     * Returns the exact deleted gross profit amount removed from active reports.
     */
    suspend fun deleteSoldMobile(item: InventoryItem): Result<Long> {
        if (item.status != "sold") {
            return Result.failure(IllegalStateException("Use standard delete for available inventory items."))
        }
        val path = "inventory/${item.id}"
        return try {
            val adminUid = requireUserId()
            val adminEmail = requireUserEmail()
            val invRef = db.collection("inventory").document(item.id)
            val saleId = item.soldSaleId.ifBlank { item.id }
            val saleRef = db.collection("sales").document(saleId)
            val finRef = db.collection("saleFinancials").document(saleId)
            val custRef = db.collection("customers").document(saleId)
            val auditRef = db.collection("deletedSalesAudit").document(item.id)
            val imeiKey = normalizeImeiInput(item.imei)
            val imeiRef = imeiKey.takeIf { it.isNotBlank() }?.let { db.collection("imeiIndex").document(it) }

            val removedProfit = db.runTransaction { tx ->
                // All reads MUST execute before any writes in Firestore transactions
                val invSnap = tx.get(invRef)
                if (!invSnap.exists()) {
                    throw IllegalStateException("This sold mobile has already been deleted.")
                }
                if (invSnap.getString("status") != "sold") {
                    throw IllegalStateException("This mobile is no longer marked as sold.")
                }
                val saleSnap = tx.get(saleRef)
                val finSnap = tx.get(finRef)
                val custSnap = tx.get(custRef)
                val imeiSnap = imeiRef?.let { tx.get(it) }

                val brand = invSnap.getString("brand").orEmpty().ifBlank { item.brand }
                val model = invSnap.getString("model").orEmpty().ifBlank { item.model }
                val imei = invSnap.getString("imei").orEmpty().ifBlank { item.imei }
                val purchaseCost = finSnap.getLong("purchaseCost")
                    ?: invSnap.getLong("purchaseCost")
                    ?: item.purchaseCost
                val salePrice = finSnap.getLong("salePrice")
                    ?: saleSnap.getLong("salePrice")
                    ?: 0L
                val deletedProfitAmount = finSnap.getLong("grossProfit")
                    ?: (if (saleSnap.exists() || finSnap.exists()) salePrice - purchaseCost else 0L)
                val customerName = finSnap.getString("customerName")
                    ?: saleSnap.getString("customerName")
                    ?: custSnap.getString("customerName")
                    ?: ""

                // Write immutable Admin-only audit record FIRST (verifies rules existsAfter)
                tx.set(
                    auditRef,
                    mapOf(
                        "inventoryId" to item.id,
                        "brand" to brand,
                        "model" to model,
                        "imei" to imei,
                        "saleId" to saleId,
                        "customerName" to customerName,
                        "purchaseCost" to purchaseCost,
                        "salePrice" to salePrice,
                        "deletedProfitAmount" to deletedProfitAmount,
                        "deletedByUid" to adminUid,
                        "deletedByEmail" to adminEmail,
                        "deletedAt" to FieldValue.serverTimestamp(),
                    ),
                )

                // Delete inventory + linked records atomically (never touch unrelated documents)
                tx.delete(invRef)
                if (imeiRef != null && imeiSnap != null && imeiSnap.exists() &&
                    imeiSnap.getString("inventoryId") == item.id
                ) {
                    tx.delete(imeiRef)
                }
                if (saleSnap.exists() && saleSnap.getString("inventoryId") == item.id) {
                    tx.delete(saleRef)
                }
                if (finSnap.exists() && finSnap.getString("inventoryId") == item.id) {
                    tx.delete(finRef)
                }
                if (custSnap.exists() && custSnap.getString("inventoryId") == item.id) {
                    tx.delete(custRef)
                }
                deletedProfitAmount
            }.await()
            Result.success(removedProfit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) return Result.failure(e)
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to delete sold mobile.")))
        }
    }

    // --- SALES (ATOMIC TRANSACTION ACROSS 4 COLLECTIONS) ---

    /**
     * Atomically completes a sale for both Admin and Staff:
     * 1. Marks /inventory/{invId} as 'sold' (blocks double-sell via transaction + rule terminal lock).
     * 2. Creates staff-safe /sales/{invId} (NO purchaseCost, NO grossProfit).
     * 3. Creates admin-only /saleFinancials/{invId} (rule verifies purchaseCost & grossProfit = salePrice - purchaseCost).
     * 4. Creates /customers/{invId}.
     */
    suspend fun sellMobile(
        inventoryId: String,
        customerName: String,
        salePrice: Long,
        sellerName: String,
        sellerRole: String,
    ): Result<String> {
        val cleanCustomer = customerName.trim()
        val cleanSellerName = sellerName.trim().ifBlank { "Team Member" }.take(80)
        if (cleanCustomer.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Customer name must be 2 to 80 characters."))
        }
        if (salePrice <= 0L || salePrice > 100_000_000L) {
            return Result.failure(IllegalArgumentException("Sale price must be greater than zero."))
        }

        val saleId = inventoryId // Deterministic 1:1 ID makes double-selling mathematically impossible
        val invRef = db.collection("inventory").document(inventoryId)
        val saleRef = db.collection("sales").document(saleId)
        val finRef = db.collection("saleFinancials").document(saleId)
        val custRef = db.collection("customers").document(saleId)
        val dateKey = currentDateKeyUtc()

        return try {
            val uid = requireUserId()
            val email = requireUserEmail()

            db.runTransaction { tx ->
                val invSnap = tx.get(invRef)
                if (!invSnap.exists()) {
                    throw IllegalStateException("This mobile is no longer in inventory.")
                }
                val currentStatus = invSnap.getString("status") ?: ""
                if (currentStatus != "available") {
                    throw IllegalStateException("This mobile has already been sold!")
                }
                val brand = invSnap.getString("brand").orEmpty()
                val model = invSnap.getString("model").orEmpty()
                val imei = invSnap.getString("imei").orEmpty()
                val purchaseCost = invSnap.getLong("purchaseCost") ?: 0L
                val grossProfit = salePrice - purchaseCost

                tx.update(
                    invRef,
                    mapOf(
                        "status" to "sold",
                        "soldSaleId" to saleId,
                        "soldByUid" to uid,
                        "soldByEmail" to email,
                        "soldAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
                // Staff-safe sale record (ZERO purchaseCost, ZERO grossProfit)
                tx.set(
                    saleRef,
                    mapOf(
                        "inventoryId" to inventoryId,
                        "brand" to brand,
                        "model" to model,
                        "imei" to imei,
                        "customerName" to cleanCustomer,
                        "salePrice" to salePrice,
                        "soldByUid" to uid,
                        "soldByEmail" to email,
                        "soldByName" to cleanSellerName,
                        "soldByRole" to sellerRole,
                        "saleDateKey" to dateKey,
                        "saleDate" to FieldValue.serverTimestamp(),
                    ),
                )
                // Admin-only financial ledger (write-only for staff, verified by Firestore rules)
                tx.set(
                    finRef,
                    mapOf(
                        "saleId" to saleId,
                        "inventoryId" to inventoryId,
                        "brand" to brand,
                        "model" to model,
                        "imei" to imei,
                        "customerName" to cleanCustomer,
                        "purchaseCost" to purchaseCost,
                        "salePrice" to salePrice,
                        "grossProfit" to grossProfit,
                        "soldByUid" to uid,
                        "soldByEmail" to email,
                        "soldByName" to cleanSellerName,
                        "soldByRole" to sellerRole,
                        "saleDateKey" to dateKey,
                        "saleDate" to FieldValue.serverTimestamp(),
                    ),
                )
                // Customer purchase record
                tx.set(
                    custRef,
                    mapOf(
                        "customerName" to cleanCustomer,
                        "brand" to brand,
                        "model" to model,
                        "imei" to imei,
                        "salePrice" to salePrice,
                        "saleId" to saleId,
                        "inventoryId" to inventoryId,
                        "soldByUid" to uid,
                        "soldByEmail" to email,
                        "soldByName" to cleanSellerName,
                        "soldByRole" to sellerRole,
                        "saleDate" to FieldValue.serverTimestamp(),
                    ),
                )
            }.await()
            Result.success(saleId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) return Result.failure(e)
            handleFirestoreError(e, OperationType.WRITE, "sales/$saleId")
            Result.failure(Exception(friendlyErrorMessage(e, "Sale could not be completed. Please retry.")))
        }
    }

    /** Admin-only financial sales ledger stream. Never called by Staff. */
    fun observeSaleFinancials(adminUid: String): Flow<List<SaleFinancial>> =
        db.collection("saleFinancials")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(SaleFinancial::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.saleDate?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "saleFinancials", adminUid)

    /** Admin-only customers query (Staff cannot read sold mobile / price records). */
    fun observeAllCustomers(adminUid: String): Flow<List<CustomerRecord>> =
        db.collection("customers")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(CustomerRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.saleDate?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "customers", adminUid)

    // --- BILLS MANAGEMENT ---

    /** Admin-only stream of all Electricity, Gas, and Loan Repayment bills. */
    fun observeAllBills(adminUid: String): Flow<List<BillRecord>> =
        db.collection("bills")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(BillRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "bills", adminUid)

    /** Shared real-time bills stream for all active Staff (matches firestore.rules allow list). */
    fun observeStaffBills(staffUid: String, @Suppress("UNUSED_PARAMETER") policy: String = "all"): Flow<List<BillRecord>> =
        db.collection("bills")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(BillRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "bills", staffUid)

    suspend fun addBill(
        category: BillCategory,
        company: String,
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        creatorName: String,
        creatorRole: String,
        schedule: BillScheduleMetadata = BillScheduleMetadata(),
    ): Result<String> {
        val cleanCompany = company.trim()
        val cleanConsumerNumber = if (category == BillCategory.LOAN) "" else consumerNumber.trim()
        val cleanConsumerId = if (category == BillCategory.LOAN) consumerId.trim() else ""
        val cleanName = if (category == BillCategory.LOAN) name.trim() else ""
        val cleanDate = date.trim()
        val cleanOriginalDueDate = schedule.originalDueDate.trim().takeIf { isValidDateKeyFormat(it) } ?: cleanDate
        val cleanFirstLateDate = schedule.firstLatePaymentDate.trim().takeIf { isValidDateKeyFormat(it) }.orEmpty()
        val cleanFinalLateDate = schedule.finalLatePaymentDate.trim().takeIf { isValidDateKeyFormat(it) }.orEmpty()
        val cleanRefNumber = if (category == BillCategory.ELECTRICITY) {
            schedule.referenceNumber.trim().ifBlank { cleanConsumerNumber }.take(60)
        } else {
            ""
        }
        val cleanCreatorName = creatorName.trim().ifBlank { "Team Member" }.take(80)

        if (cleanCompany.length !in 2..40) {
            return Result.failure(IllegalArgumentException("Please select a valid company."))
        }
        if (category == BillCategory.LOAN) {
            if (cleanName.length !in 2..80) {
                return Result.failure(IllegalArgumentException("Please enter a valid borrower name (2–80 characters)."))
            }
            if (cleanConsumerId.length !in 2..60) {
                return Result.failure(IllegalArgumentException("Please enter a valid Consumer ID."))
            }
        } else {
            if (cleanConsumerNumber.length !in 3..60) {
                return Result.failure(IllegalArgumentException("Please enter a valid Consumer Number."))
            }
        }
        if (amount <= 0L || amount > 100_000_000L) {
            return Result.failure(IllegalArgumentException("Amount must be greater than 0 PKR."))
        }
        if (!isValidDateKeyFormat(cleanDate)) {
            return Result.failure(IllegalArgumentException("Please select a valid ${category.dateLabel}."))
        }

        val billId = "BILL-${UUID.randomUUID().toString().replace("-", "").take(10).uppercase()}"
        val docRef = db.collection("bills").document(billId)
        return try {
            val uid = requireUserId()
            val email = requireUserEmail()
            val payload = hashMapOf<String, Any>(
                "category" to category.id,
                "company" to cleanCompany,
                "provider" to cleanCompany,
                "consumerNumber" to cleanConsumerNumber,
                "referenceNumber" to cleanRefNumber,
                "consumerId" to cleanConsumerId,
                "name" to cleanName,
                "amount" to amount,
                "date" to cleanOriginalDueDate,
                "originalDueDate" to cleanOriginalDueDate,
                "firstLatePaymentDate" to cleanFirstLateDate,
                "finalLatePaymentDate" to cleanFinalLateDate,
                "payableWithinDueDate" to schedule.payableWithinDueDate.coerceIn(0L, 100_000_000L),
                "firstLatePaymentAmount" to schedule.firstLatePaymentAmount.coerceIn(0L, 100_000_000L),
                "finalLatePaymentAmount" to schedule.finalLatePaymentAmount.coerceIn(0L, 100_000_000L),
                "selectedPayableAmount" to amount,
                "paymentStage" to schedule.paymentStage.trim().take(40),
                "billMonth" to schedule.billMonth.trim().take(30),
                "scanConfidence" to schedule.scanConfidence.trim().ifBlank { "MANUAL" }.take(20),
                "paymentStatus" to PAYMENT_STATUS_UNPAID,
                "transactionId" to "",
                "paymentDate" to "",
                "paidBy" to "",
                "paidByName" to "",
                "createdBy" to uid,
                "createdByName" to cleanCreatorName,
                "createdByEmail" to email,
                "createdByRole" to creatorRole,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(billId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to save bill.")))
        }
    }

    /** Admin-only bill update including payment status transitions (Staff cannot edit bills). */
    suspend fun updateBill(
        billId: String,
        category: BillCategory,
        company: String,
        consumerNumber: String,
        consumerId: String,
        name: String,
        amount: Long,
        date: String,
        paymentStatus: String = PAYMENT_STATUS_UNPAID,
        transactionId: String = "",
        paymentDate: String = "",
        adminName: String = "Admin",
    ): Result<Unit> {
        val cleanCompany = company.trim()
        val cleanConsumerNumber = if (category == BillCategory.LOAN) "" else consumerNumber.trim()
        val cleanConsumerId = if (category == BillCategory.LOAN) consumerId.trim() else ""
        val cleanName = if (category == BillCategory.LOAN) name.trim() else ""
        val cleanDate = date.trim()
        val isPaid = paymentStatus.equals(PAYMENT_STATUS_PAID, ignoreCase = true)
        val normalizedStatus = if (isPaid) PAYMENT_STATUS_PAID else PAYMENT_STATUS_UNPAID
        val cleanTxnId = if (isPaid) transactionId.trim().take(80) else ""
        val cleanPaymentDate = if (isPaid) paymentDate.trim() else ""
        val cleanAdminName = if (isPaid) adminName.trim().ifBlank { "Admin" }.take(80) else ""

        if (cleanCompany.length !in 2..40) {
            return Result.failure(IllegalArgumentException("Please select a valid company."))
        }
        if (category == BillCategory.LOAN) {
            if (cleanName.length !in 2..80) return Result.failure(IllegalArgumentException("Enter a valid name."))
            if (cleanConsumerId.length !in 2..60) return Result.failure(IllegalArgumentException("Enter a valid Consumer ID."))
        } else {
            if (cleanConsumerNumber.length !in 3..60) return Result.failure(IllegalArgumentException("Enter a valid Consumer Number."))
        }
        if (amount <= 0L || amount > 100_000_000L) {
            return Result.failure(IllegalArgumentException("Amount must be greater than 0 PKR."))
        }
        if (!isValidDateKeyFormat(cleanDate)) {
            return Result.failure(IllegalArgumentException("Select a valid ${category.dateLabel}."))
        }
        if (isPaid && !isValidDateKeyFormat(cleanPaymentDate)) {
            return Result.failure(IllegalArgumentException("Please select a Payment Date from the calendar."))
        }

        val path = "bills/$billId"
        return try {
            val uid = requireUserId()
            val updates = mutableMapOf<String, Any>(
                "category" to category.id,
                "company" to cleanCompany,
                "provider" to cleanCompany,
                "consumerNumber" to cleanConsumerNumber,
                "consumerId" to cleanConsumerId,
                "name" to cleanName,
                "amount" to amount,
                "selectedPayableAmount" to amount,
                "date" to cleanDate,
                "paymentStatus" to normalizedStatus,
                "transactionId" to cleanTxnId,
                "paymentDate" to cleanPaymentDate,
                "paidBy" to if (isPaid) uid else "",
                "paidByName" to cleanAdminName,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (category == BillCategory.ELECTRICITY) {
                updates["referenceNumber"] = cleanConsumerNumber
            }
            db.collection("bills").document(billId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to update bill.")))
        }
    }

    /** Admin-only bill delete (Staff cannot delete bills). */
    suspend fun deleteBill(billId: String): Result<Unit> {
        val path = "bills/$billId"
        return try {
            requireUserId()
            db.collection("bills").document(billId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to delete bill.")))
        }
    }

    // --- STAFF MANAGEMENT (ADMIN ONLY) ---

    fun observeAuthorizedStaff(adminUid: String): Flow<List<AuthorizedStaff>> =
        db.collection("authorizedStaff")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(AuthorizedStaff::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .logFirestoreErrors(OperationType.LIST, "authorizedStaff", adminUid)

    suspend fun addAuthorizedStaff(fullName: String, email: String): Result<Unit> {
        val cleanName = fullName.trim()
        val cleanEmail = normalizeEmail(email)
        if (cleanName.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Full name must be 2 to 80 characters."))
        }
        if (!isValidEmailFormat(cleanEmail)) {
            return Result.failure(IllegalArgumentException("Enter a valid Gmail address."))
        }
        val key = emailToDocId(cleanEmail)
        val docRef = db.collection("authorizedStaff").document(key)
        return try {
            val adminUid = requireUserId()
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val existingStatus = existingSnap.getString("status").orEmpty().ifBlank { "existing" }
                return Result.failure(
                    IllegalStateException(
                        "This Gmail is already listed (status: $existingStatus). Use Activate or Deactivate in the Staff list.",
                    ),
                )
            }
            docRef.set(
                mapOf(
                    "email" to cleanEmail,
                    "fullName" to cleanName,
                    "status" to "pending",
                    "active" to true,
                    "linkedUid" to "",
                    "addedByUid" to adminUid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to authorize staff Gmail.")))
        }
    }

    suspend fun updateStaffStatus(staff: AuthorizedStaff, newStatus: String, active: Boolean): Result<Unit> {
        val docPath = "authorizedStaff/${staff.id}"
        return try {
            requireUserId()
            val staffRef = db.collection("authorizedStaff").document(staff.id)
            val userRef = staff.linkedUid.takeIf { it.isNotBlank() }?.let { db.collection("users").document(it) }
            db.runTransaction { tx ->
                val staffSnap = tx.get(staffRef)
                if (!staffSnap.exists()) {
                    throw IllegalStateException("This staff record no longer exists.")
                }
                // Check /users/{linkedUid} existence FIRST so a missing profile doc NEVER aborts the whole update!
                val userSnap = userRef?.let { tx.get(it) }
                tx.update(
                    staffRef,
                    mapOf(
                        "status" to newStatus,
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
                if (userRef != null && userSnap != null && userSnap.exists()) {
                    tx.update(
                        userRef,
                        mapOf(
                            "active" to active,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) return Result.failure(e)
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to update staff status.")))
        }
    }

    suspend fun removeAuthorizedStaff(staff: AuthorizedStaff): Result<Unit> {
        val docPath = "authorizedStaff/${staff.id}"
        return try {
            requireUserId()
            db.collection("authorizedStaff").document(staff.id).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to remove staff record.")))
        }
    }

    // --- SETTINGS ---

    fun observeSettings(uid: String): Flow<ShopSettings> =
        db.collection("settings")
            .document(SETTINGS_DOC_ID)
            .snapshots()
            .map { snapshot ->
                snapshot.toObject(ShopSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: ShopSettings()
            }
            .logFirestoreErrors(OperationType.GET, "settings/$SETTINGS_DOC_ID", uid)

    suspend fun saveSettings(
        shopName: String,
        currency: String,
        ownerContact: String,
        lowStockThreshold: Long,
        staffBillViewPolicy: String = "all",
    ): Result<Unit> {
        val cleanName = shopName.trim()
        val cleanCurrency = currency.trim().uppercase().take(10)
        val cleanContact = ownerContact.trim().take(60)
        val cleanPolicy = staffBillViewPolicy.takeIf { it in listOf("own", "all", "none") } ?: "all"
        if (cleanName.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Shop name must be 2 to 80 characters."))
        }
        if (cleanCurrency.isEmpty()) {
            return Result.failure(IllegalArgumentException("Currency code is required (e.g. PKR)."))
        }
        if (lowStockThreshold !in 0..1000) {
            return Result.failure(IllegalArgumentException("Threshold must be between 0 and 1000."))
        }
        val path = "settings/$SETTINGS_DOC_ID"
        return try {
            requireUserId()
            val payload = mutableMapOf<String, Any>(
                "shopName" to cleanName,
                "currency" to cleanCurrency,
                "lowStockThreshold" to lowStockThreshold,
                "staffBillViewPolicy" to cleanPolicy,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (cleanContact.isNotEmpty()) {
                payload["ownerContact"] = cleanContact
            }
            db.collection("settings").document(SETTINGS_DOC_ID).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(Exception(friendlyErrorMessage(e, "Failed to save shop settings.")))
        }
    }
}
