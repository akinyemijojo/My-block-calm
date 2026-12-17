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
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class SubscriptionPlan(
    val id: String,
    val label: String,
    val priceNaira: Int,
    val priceUsdCents: Int,
    val priceUsdLabel: String,
    val durationDays: Int,
    val badgeText: String
) {
    WEEKLY("weekly", "Weekly Pro", 500, 100, "$1.00", 7, "7 Days"),
    MONTHLY("monthly", "Monthly Pro", 1500, 200, "$2.00", 30, "Popular"),
    YEARLY("yearly", "Yearly Pro", 15000, 1500, "$15.00", 365, "Best Value");

    companion object {
        fun fromId(id: String): SubscriptionPlan {
            return entries.firstOrNull { it.id == id.lowercase() } ?: MONTHLY
        }
    }
}

data class PaystackCheckoutInitResult(
    val authorizationUrl: String,
    val reference: String,
    val amountDisplay: String,
    val fallbackNote: String = ""
)

data class PaystackVerifyResult(
    val verified: Boolean,
    val status: String,
    val message: String,
    val planId: String = ""
)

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
        const val DEFAULT_PAYSTACK_BACKEND_URL = "https://my-block-calm.vercel.app"
        private const val DAY_MILLIS = 86_400_000L
        private const val PAYSTACK_PREFS = "bm_paystack_prefs"
        private const val KEY_BACKEND_URL = "paystack_backend_url"
        private const val KEY_PENDING_REF = "pending_paystack_ref"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val PRIVATE_HOST_REGEX = Regex(
            "^(127\\.|10\\.|192\\.168\\.|169\\.254\\.|0\\.|172\\.(1[6-9]|2\\d|3[0-1])\\.)"
        )

        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        fun normalizeBackendUrl(rawUrl: String): String {
            return rawUrl.trim().trimEnd('/')
        }

        fun isValidHttpsBackendUrl(rawUrl: String): Boolean {
            val clean = normalizeBackendUrl(rawUrl)
            if (clean.isBlank() || clean == "configure_in_secrets" || clean.length > 300) return false
            return try {
                val uri = URI(clean)
                if (!uri.scheme.equals("https", ignoreCase = true)) return false
                val host = uri.host?.lowercase(Locale.US)?.trim().orEmpty()
                if (host.isBlank() || host == "localhost" || host.endsWith(".local")) return false
                if (host == "::1" || host == "[::1]") return false
                if (PRIVATE_HOST_REGEX.containsMatchIn(host)) return false
                host.contains('.')
            } catch (_: Exception) {
                false
            }
        }

        fun isValidPaystackReference(reference: String): Boolean {
            return reference.trim().matches(Regex("^[a-zA-Z0-9._-]{6,100}$"))
        }

        fun buildDefaultPaystackBackendFromBuildConfig(): String {
            val raw = normalizeBackendUrl(BuildConfig.PAYSTACK_BACKEND_URL)
            return if (isValidHttpsBackendUrl(raw)) raw else DEFAULT_PAYSTACK_BACKEND_URL
        }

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

    private fun getRealtimeDatabase(): FirebaseDatabase {
        return try {
            FirebaseDatabase.getInstance()
        } catch (_: Exception) {
            try {
                FirebaseDatabase.getInstance("https://block-60f36-default-rtdb.firebaseio.com")
            } catch (_: Exception) {
                FirebaseDatabase.getInstance("https://block-60f36.firebaseio.com")
            }
        }
    }

    fun loadPendingPaystackRef(userId: String): String {
        val prefs = db.app.applicationContext.getSharedPreferences(PAYSTACK_PREFS, Context.MODE_PRIVATE)
        return prefs.getString("${KEY_PENDING_REF}_$userId", "").orEmpty().trim()
    }

    fun savePendingPaystackRef(userId: String, reference: String) {
        val prefs = db.app.applicationContext.getSharedPreferences(PAYSTACK_PREFS, Context.MODE_PRIVATE)
        val clean = reference.trim()
        if (clean.isBlank()) {
            prefs.edit().remove("${KEY_PENDING_REF}_$userId").apply()
        } else {
            prefs.edit().putString("${KEY_PENDING_REF}_$userId", clean).apply()
        }
    }

    fun observePaystackBackendUrl(): Flow<String> = callbackFlow {
        val appContext = db.app.applicationContext
        val prefs = appContext.getSharedPreferences(PAYSTACK_PREFS, Context.MODE_PRIVATE)
        val cached = normalizeBackendUrl(prefs.getString(KEY_BACKEND_URL, "").orEmpty())
        val initial = when {
            isValidHttpsBackendUrl(cached) -> cached
            else -> buildDefaultPaystackBackendFromBuildConfig()
        }
        trySend(initial)

        val ref = getRealtimeDatabase().getReference("app_meta").child("paystack_api_base")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val remote = normalizeBackendUrl(snapshot.getValue(String::class.java).orEmpty())
                if (isValidHttpsBackendUrl(remote)) {
                    prefs.edit().putString(KEY_BACKEND_URL, remote).apply()
                    trySend(remote)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                // Keep cached or BuildConfig fallback URL when RTDB is offline
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    suspend fun savePaystackBackendUrl(rawUrl: String): Result<String> {
        return try {
            check(isCurrentUserVerifiedAdmin()) { "Only the verified admin can configure Paystack backend URL." }
            val clean = normalizeBackendUrl(rawUrl)
            require(isValidHttpsBackendUrl(clean)) {
                "Enter a valid public https:// Vercel backend URL (e.g. https://your-project.vercel.app)."
            }
            getRealtimeDatabase().getReference("app_meta").child("paystack_api_base")
                .setValue(clean)
                .await()
            val prefs = db.app.applicationContext.getSharedPreferences(PAYSTACK_PREFS, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_BACKEND_URL, clean).apply()
            Result.success(clean)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun initializePaystackUsd(
        plan: SubscriptionPlan,
        backendBaseUrl: String
    ): Result<PaystackCheckoutInitResult> {
        return try {
            val user = auth.currentUser
                ?: return Result.failure(IllegalStateException("Please sign in first."))
            val cleanBase = normalizeBackendUrl(backendBaseUrl)
            require(isValidHttpsBackendUrl(cleanBase)) {
                "Paystack USD backend URL is not configured yet. Open the Vercel Web App once as Admin or save it in Admin Manager."
            }
            val idToken = user.getIdToken(false).await()?.token.orEmpty()
            require(idToken.length >= 20) { "Could not verify Firebase session token." }

            val reqJson = JSONObject().apply {
                put("planId", plan.id)
                put("source", "android")
            }
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url("$cleanBase/api/paystack?action=initialize")
                    .addHeader("Authorization", "Bearer $idToken")
                    .post(reqJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                sharedHttpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    val json = runCatching { JSONObject(rawBody) }.getOrNull() ?: JSONObject()
                    if (!response.isSuccessful) {
                        val errMsg = json.optString("message")
                            .ifBlank { json.optString("error") }
                            .ifBlank { "Paystack checkout could not start (${response.code})." }
                        return@withContext Result.failure(IllegalStateException(errMsg))
                    }
                    val authUrl = json.optString("authorizationUrl").trim()
                    val ref = json.optString("reference").trim()
                    if (!authUrl.startsWith("https://") || !isValidPaystackReference(ref)) {
                        return@withContext Result.failure(IllegalStateException("Invalid Paystack response received from server."))
                    }
                    savePendingPaystackRef(user.uid, ref)
                    Result.success(
                        PaystackCheckoutInitResult(
                            authorizationUrl = authUrl,
                            reference = ref,
                            amountDisplay = json.optString("amountDisplay").ifBlank { "${plan.priceUsdLabel} USD" },
                            fallbackNote = json.optString("fallbackNote").trim()
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun verifyPaystackUsd(
        reference: String,
        backendBaseUrl: String
    ): Result<PaystackVerifyResult> {
        return try {
            val user = auth.currentUser
                ?: return Result.failure(IllegalStateException("Please sign in first."))
            val cleanRef = reference.trim()
            require(isValidPaystackReference(cleanRef)) { "Enter a valid Paystack transaction reference." }
            val cleanBase = normalizeBackendUrl(backendBaseUrl)
            require(isValidHttpsBackendUrl(cleanBase)) { "Paystack backend URL is not configured yet." }
            val idToken = user.getIdToken(false).await()?.token.orEmpty()
            require(idToken.length >= 20) { "Could not verify Firebase session token." }

            val reqJson = JSONObject().apply { put("reference", cleanRef) }
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url("$cleanBase/api/paystack?action=verify")
                    .addHeader("Authorization", "Bearer $idToken")
                    .post(reqJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                sharedHttpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    val json = runCatching { JSONObject(rawBody) }.getOrNull() ?: JSONObject()
                    if (!response.isSuccessful) {
                        val errMsg = json.optString("message")
                            .ifBlank { json.optString("error") }
                            .ifBlank { "Payment verification failed (${response.code})." }
                        return@withContext Result.failure(IllegalStateException(errMsg))
                    }
                    val verified = json.optBoolean("verified", false)
                    val status = json.optString("status", if (verified) "success" else "pending")
                    val message = json.optString("message")
                        .ifBlank { if (verified) "Payment verified! Block Master Pro is now active." else "Payment status is $status." }
                    val planId = json.optString("planId", "")
                    if (verified) {
                        savePendingPaystackRef(user.uid, "")
                    }
                    Result.success(PaystackVerifyResult(verified = verified, status = status, message = message, planId = planId))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun claimPendingPaystackPayments(backendBaseUrl: String): Result<Int> {
        return try {
            val user = auth.currentUser ?: return Result.success(0)
            if (!user.isEmailVerified) return Result.success(0)
            val cleanBase = normalizeBackendUrl(backendBaseUrl)
            if (!isValidHttpsBackendUrl(cleanBase)) return Result.success(0)
            val idToken = user.getIdToken(false).await()?.token.orEmpty()
            if (idToken.length < 20) return Result.success(0)

            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url("$cleanBase/api/paystack?action=claim")
                    .addHeader("Authorization", "Bearer $idToken")
                    .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                sharedHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext Result.success(0)
                    val rawBody = response.body?.string().orEmpty()
                    val json = runCatching { JSONObject(rawBody) }.getOrNull() ?: JSONObject()
                    Result.success(json.optInt("claimedCount", 0))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success(0)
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
