package com.example.data.remote

import android.content.Context
import androidx.annotation.Keep
import com.example.BuildConfig
import com.example.R
import com.example.utils.BillingCrypto
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale

enum class SubscriptionPlan(
    val id: String,
    val label: String,
    val priceNaira: Int,
    val durationDays: Int,
    val badgeText: String
) {
    WEEKLY("weekly", "Weekly Pro", 500, 7, "7 Days"),
    MONTHLY("monthly", "Monthly Pro", 1500, 30, "Popular"),
    YEARLY("yearly", "Yearly Pro", 15000, 365, "Best Value");

    companion object {
        fun fromId(id: String): SubscriptionPlan {
            return entries.firstOrNull { it.id == id.lowercase() } ?: MONTHLY
        }
    }
}

@Keep
@IgnoreExtraProperties
data class BillingConfigDoc(
    @DocumentId val id: String = "",
    val bankName: String = "OPay (OPay Digital Services Ltd / Paycom)",
    val maskedAccount: String = "",
    val encryptedPayload: String = "",
    val updatedAt: Timestamp? = null
)

data class OPayBillingInfo(
    val bankName: String = "OPay (OPay Digital Services Ltd / Paycom)",
    val accountNumber: String = "",
    val accountName: String = "Akinyemi Joseph Olusegun",
    val whatsappNumber: String = ""
) {
    val isAccountConfigured: Boolean
        get() = accountNumber.matches(Regex("^[0-9]{10}$"))
}

@Keep
@IgnoreExtraProperties
data class UserEntitlementDoc(
    @DocumentId val id: String = "",
    val planId: String = "free",
    val amountNaira: Long = 0L,
    val expiresAtMs: Long = 0L,
    val paymentMethod: String = "opay_transfer",
    val paymentRef: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SubscriptionRequestDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val senderName: String = "",
    val planId: String = "",
    val amountNaira: Long = 0L,
    val paymentMethod: String = "opay_transfer",
    val paymentRef: String = "",
    val status: String = "pending",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class EntitlementStatus(
    val isAdmin: Boolean = false,
    val isProActive: Boolean = false,
    val activePlanId: String = "free",
    val expiresAtMs: Long = 0L
) {
    val hasFullAccess: Boolean
        get() = isAdmin || isProActive

    val dailyAiLimit: Int
        get() = if (hasFullAccess) Int.MAX_VALUE else AiChatRepository.DAILY_USER_REQUEST_LIMIT

    val maxSavedProjects: Int
        get() = if (hasFullAccess) Int.MAX_VALUE else SubscriptionRepository.FREE_MAX_SAVED_PROJECTS
}

class SubscriptionRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val FREE_MAX_SAVED_PROJECTS = 2
        const val SUPPORT_EMAIL = "blockmaster3dbyajo@gmail.com"
        const val ADMIN_NOTIFY_EMAIL = "akinyemijoseph2947080@gmail.com"
        private const val DAY_MILLIS = 86_400_000L

        fun buildDefaultBillingFromBuildConfig(): OPayBillingInfo {
            val accNum = BuildConfig.OPAY_ACCOUNT_NUMBER.trim()
            val accName = BuildConfig.OPAY_ACCOUNT_NAME.trim()
            val bank = BuildConfig.OPAY_BANK_NAME.trim()
            val wa = BuildConfig.OPAY_WHATSAPP_NUMBER.trim()
            return OPayBillingInfo(
                bankName = if (bank.isNotBlank() && bank != "configure_in_secrets") bank else "OPay (OPay Digital Services Ltd / Paycom)",
                accountNumber = if (accNum.matches(Regex("^[0-9]{10}$"))) accNum else "",
                accountName = if (accName.isNotBlank() && accName != "configure_in_secrets") accName else "Akinyemi Joseph Olusegun",
                whatsappNumber = if (wa.isNotBlank() && wa != "configure_in_secrets") wa else ""
            )
        }

        fun buildTransferCode(userId: String): String {
            val clean = userId.filter { it.isLetterOrDigit() }.uppercase(Locale.US)
            return if (clean.length >= 6) "BM-${clean.take(6)}" else "BM-PRO"
        }
    }

    fun isCurrentUserVerifiedAdmin(): Boolean {
        val user = auth.currentUser ?: return false
        return user.isEmailVerified && AiChatRepository.isAdminEmail(user.email)
    }

    fun observeBillingConfig(userId: String): Flow<OPayBillingInfo> = flow {
        val appContext = db.app.applicationContext
        val localCached = BillingCrypto.loadEncryptedLocalCache(appContext)
        val fallback = localCached ?: buildDefaultBillingFromBuildConfig()
        val signedInUser = auth.currentUser
        val signedInUid = signedInUser?.uid
        if (signedInUid.isNullOrBlank() || signedInUid != userId || !signedInUser.isEmailVerified) {
            emit(fallback)
            return@flow
        }
        val path = "app_config/billing"
        emitAll(
            db.collection("app_config").document("billing")
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        fallback
                    } else {
                        val doc = snapshot.toObject(
                            BillingConfigDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        val encryptedBlob = doc?.encryptedPayload?.trim().orEmpty()
                        val decrypted = BillingCrypto.decryptBillingEnvelope(appContext, encryptedBlob)
                        if (decrypted != null && decrypted.isAccountConfigured) {
                            val resolved = decrypted.copy(
                                bankName = doc?.bankName?.ifBlank { decrypted.bankName } ?: decrypted.bankName
                            )
                            BillingCrypto.saveEncryptedLocalCache(appContext, resolved)
                            resolved
                        } else {
                            fallback
                        }
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(fallback)
                }
        )
    }

    suspend fun saveBillingConfig(
        bankName: String,
        accountNumber: String,
        accountName: String,
        whatsappNumber: String
    ): Result<Unit> {
        val path = "app_config/billing"
        return try {
            check(isCurrentUserVerifiedAdmin()) { "Only the verified admin can update OPay billing details." }
            val cleanNumber = accountNumber.filter { it.isDigit() }
            require(cleanNumber.length == 10) { "Enter a valid 10-digit OPay account number." }
            val cleanBank = bankName.trim().ifBlank { "OPay (OPay Digital Services Ltd / Paycom)" }.take(80)
            val cleanName = accountName.trim().take(100)
            require(cleanName.length >= 2) { "Enter your OPay account name." }
            val cleanWa = whatsappNumber.trim().take(30)

            val plainInfo = OPayBillingInfo(
                bankName = cleanBank,
                accountNumber = cleanNumber,
                accountName = cleanName,
                whatsappNumber = cleanWa
            )
            val appContext = db.app.applicationContext
            val encryptedPayload = BillingCrypto.encryptBillingEnvelope(appContext, plainInfo)
            val maskedAccount = BillingCrypto.maskAccountNumber(cleanNumber)

            db.collection("app_config").document("billing").set(
                mapOf(
                    "bankName" to cleanBank,
                    "maskedAccount" to maskedAccount,
                    "encryptedPayload" to encryptedPayload,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            BillingCrypto.saveEncryptedLocalCache(appContext, plainInfo)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeEntitlement(userId: String): Flow<EntitlementStatus> = flow {
        val signedInUid = auth.currentUser?.uid
        val isAdmin = isCurrentUserVerifiedAdmin()
        if (signedInUid.isNullOrBlank() || signedInUid != userId) {
            emit(EntitlementStatus(isAdmin = false))
            return@flow
        }
        val path = "users/$userId/entitlement/current"
        emitAll(
            db.collection("users").document(userId)
                .collection("entitlement").document("current")
                .snapshots()
                .map { snapshot ->
                    val now = System.currentTimeMillis()
                    if (!snapshot.exists()) {
                        EntitlementStatus(isAdmin = isAdmin, isProActive = false, activePlanId = "free")
                    } else {
                        val doc = snapshot.toObject(
                            UserEntitlementDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        val expiresMs = doc?.expiresAtMs ?: 0L
                        val active = expiresMs > now
                        EntitlementStatus(
                            isAdmin = isAdmin,
                            isProActive = active,
                            activePlanId = if (active) (doc?.planId ?: "monthly") else "free",
                            expiresAtMs = expiresMs
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    emit(EntitlementStatus(isAdmin = isAdmin))
                }
        )
    }

    fun observeMySubscriptionRequests(userId: String): Flow<List<SubscriptionRequestDoc>> = flow {
        val signedInUid = auth.currentUser?.uid
        if (signedInUid.isNullOrBlank() || signedInUid != userId) {
            emit(emptyList())
            return@flow
        }
        val path = "subscription_requests"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SubscriptionRequestDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeAllRequestsForAdmin(): Flow<List<SubscriptionRequestDoc>> = flow {
        if (!isCurrentUserVerifiedAdmin()) {
            emit(emptyList())
            return@flow
        }
        val path = "subscription_requests"
        emitAll(
            db.collection(path)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SubscriptionRequestDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun submitOpayPaymentProof(
        plan: SubscriptionPlan,
        senderName: String,
        opayReference: String
    ): Result<Unit> {
        val path = "subscription_requests"
        return try {
            val user = auth.currentUser
                ?: return Result.failure(IllegalStateException("Please sign in with Google first."))
            val senderClean = senderName.trim().take(100)
            require(senderClean.length in 2..100) {
                "Enter the sender name from your bank or OPay transfer receipt."
            }
            val refClean = opayReference.trim().take(120)
            require(refClean.length in 4..120) {
                "Enter your bank / OPay transaction reference or session ID (4 to 120 characters)."
            }
            val userEmail = (user.email ?: SUPPORT_EMAIL).trim()
            val reqDoc = db.collection(path).document()
            reqDoc.set(
                mapOf(
                    "userId" to user.uid,
                    "userEmail" to userEmail,
                    "senderName" to senderClean,
                    "planId" to plan.id,
                    "amountNaira" to plan.priceNaira.toLong(),
                    "paymentMethod" to "opay_transfer",
                    "paymentRef" to refClean,
                    "status" to "pending",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun approveAndActivateRequest(request: SubscriptionRequestDoc): Result<Unit> {
        val entitlementPath = "users/${request.userId}/entitlement/current"
        return try {
            check(isCurrentUserVerifiedAdmin()) { "Only the verified admin can approve subscriptions." }
            val plan = SubscriptionPlan.fromId(request.planId)
            val newExpiryMs = System.currentTimeMillis() + plan.durationDays * DAY_MILLIS

            val reqRef = db.collection("subscription_requests").document(request.id)
            val entRef = db.collection("users").document(request.userId)
                .collection("entitlement").document("current")

            val existingEnt = entRef.get().await()
            val batch = db.batch()
            batch.update(
                reqRef,
                mapOf(
                    "status" to "approved",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (existingEnt.exists()) {
                val createdAtVal = existingEnt.getTimestamp("createdAt")
                val payload = mutableMapOf<String, Any>(
                    "planId" to plan.id,
                    "amountNaira" to plan.priceNaira.toLong(),
                    "expiresAtMs" to newExpiryMs,
                    "paymentMethod" to "opay_transfer",
                    "paymentRef" to request.paymentRef.take(120).ifBlank { "OPAY_VERIFIED" },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                payload["createdAt"] = createdAtVal ?: FieldValue.serverTimestamp()
                batch.set(entRef, payload)
            } else {
                batch.set(
                    entRef,
                    mapOf(
                        "planId" to plan.id,
                        "amountNaira" to plan.priceNaira.toLong(),
                        "expiresAtMs" to newExpiryMs,
                        "paymentMethod" to "opay_transfer",
                        "paymentRef" to request.paymentRef.take(120).ifBlank { "OPAY_VERIFIED" },
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, entitlementPath)
            Result.failure(e)
        }
    }

    suspend fun rejectRequest(requestId: String): Result<Unit> {
        val path = "subscription_requests/$requestId"
        return try {
            check(isCurrentUserVerifiedAdmin()) { "Only the verified admin can reject requests." }
            db.collection("subscription_requests").document(requestId)
                .update(
                    mapOf(
                        "status" to "rejected",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminGrantProByUid(
        targetUid: String,
        plan: SubscriptionPlan,
        referenceNote: String
    ): Result<Unit> {
        val cleanUid = targetUid.trim()
        val path = "users/$cleanUid/entitlement/current"
        return try {
            check(isCurrentUserVerifiedAdmin()) { "Only verified admin can grant Pro access." }
            require(cleanUid.isNotEmpty()) { "User UID cannot be empty." }
            val refClean = referenceNote.trim().ifBlank { "OPAY_ADMIN_DIRECT" }.take(120)
            val newExpiryMs = System.currentTimeMillis() + plan.durationDays * DAY_MILLIS

            val entRef = db.collection("users").document(cleanUid)
                .collection("entitlement").document("current")
            val existingEnt = entRef.get().await()
            val createdAtVal = if (existingEnt.exists()) existingEnt.getTimestamp("createdAt") else null

            entRef.set(
                mapOf(
                    "planId" to plan.id,
                    "amountNaira" to plan.priceNaira.toLong(),
                    "expiresAtMs" to newExpiryMs,
                    "paymentMethod" to "admin_grant",
                    "paymentRef" to refClean,
                    "createdAt" to (createdAtVal ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
