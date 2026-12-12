package com.example.data.remote

import android.content.Context
import androidx.annotation.Keep
import com.example.R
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
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Keep
@IgnoreExtraProperties
data class AiConversationDoc(
    @DocumentId val id: String = "",
    val title: String = "",
    val previewText: String = "",
    val seqTimeMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AiMessageDoc(
    @DocumentId val id: String = "",
    val role: String = "user",
    val text: String = "",
    val seqTimeMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AiQuotaDoc(
    @DocumentId val id: String = "",
    val dateKey: String = "",
    val requestCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class ReserveUserMessageResult(
    val conversationId: String,
    val updatedQuotaCount: Int
)

class DailyQuotaExceededException(val dailyLimit: Int) : Exception(
    "Daily limit of $dailyLimit BlockMaster AI requests reached. Your quota resets tomorrow."
)

class AiChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val ADMIN_EMAIL = "akinyemijoseph2947080@gmail.com"
        const val DAILY_USER_REQUEST_LIMIT = 3
        private const val MAX_MESSAGE_LENGTH = 32000
        private const val MAX_TITLE_LENGTH = 100
        private const val MAX_PREVIEW_LENGTH = 140

        fun isAdminEmail(email: String?): Boolean {
            return email?.trim()?.lowercase(Locale.US) == ADMIN_EMAIL
        }

        fun currentUtcDateKey(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date())
        }

        private fun sanitizeSnippet(raw: String, maxLen: Int): String {
            val singleLine = raw.trim().replace(Regex("\\s+"), " ")
            if (singleLine.isEmpty()) return "New chat"
            return if (singleLine.length <= maxLen) {
                singleLine
            } else {
                singleLine.take((maxLen - 3).coerceAtLeast(1)).trimEnd() + "..."
            }
        }
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in to save and use BlockMaster AI.")
    }

    fun isCurrentUserVerifiedAdmin(): Boolean {
        val user = auth.currentUser ?: return false
        return user.isEmailVerified && isAdminEmail(user.email)
    }

    fun observeConversations(userId: String): Flow<List<AiConversationDoc>> = flow {
        val signedInUid = auth.currentUser?.uid
        if (signedInUid.isNullOrBlank() || signedInUid != userId) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/ai_conversations"
        emitAll(
            db.collection("users").document(userId)
                .collection("ai_conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AiConversationDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<AiConversationDoc> { it.updatedAt ?: Timestamp(0, 0) }
                            .thenByDescending { it.seqTimeMs }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeConversationMessages(
        userId: String,
        conversationId: String
    ): Flow<List<AiMessageDoc>> = flow {
        val signedInUid = auth.currentUser?.uid
        if (signedInUid.isNullOrBlank() || signedInUid != userId || conversationId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/ai_conversations/$conversationId/messages"
        emitAll(
            db.collection("users").document(userId)
                .collection("ai_conversations").document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AiMessageDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareBy<AiMessageDoc> { it.createdAt ?: Timestamp(0, 0) }
                            .thenBy { it.seqTimeMs }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTodayQuota(userId: String, dateKey: String = currentUtcDateKey()): Flow<Int> = flow {
        val signedInUid = auth.currentUser?.uid
        if (signedInUid.isNullOrBlank() || signedInUid != userId) {
            emit(0)
            return@flow
        }
        val path = "users/$userId/ai_quota/$dateKey"
        emitAll(
            db.collection("users").document(userId)
                .collection("ai_quota").document(dateKey)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) 0 else (snapshot.getLong("requestCount") ?: 0L).toInt()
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
                    throw error
                }
        )
    }

    suspend fun reserveRequestAndSaveUserMessage(
        userId: String,
        conversationId: String?,
        text: String,
        seqTimeMs: Long
    ): Result<ReserveUserMessageResult> {
        val dateKey = currentUtcDateKey()
        val quotaPath = "users/$userId/ai_quota/$dateKey"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in account changed; please reopen chat." }

            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "Message cannot be empty." }
            val boundedText = if (trimmed.length > MAX_MESSAGE_LENGTH) {
                trimmed.take(MAX_MESSAGE_LENGTH)
            } else {
                trimmed
            }
            val titleSnippet = sanitizeSnippet(boundedText, MAX_TITLE_LENGTH)
            val previewSnippet = sanitizeSnippet(boundedText, MAX_PREVIEW_LENGTH)

            val isAdmin = isCurrentUserVerifiedAdmin()
            val quotaRef = db.collection("users").document(uid)
                .collection("ai_quota").document(dateKey)
            val entitlementRef = db.collection("users").document(uid)
                .collection("entitlement").document("current")
            val conversationsCollection = db.collection("users").document(uid)
                .collection("ai_conversations")
            val isNewConversation = conversationId.isNullOrBlank()
            val convRef = if (isNewConversation) {
                conversationsCollection.document()
            } else {
                conversationsCollection.document(conversationId!!)
            }
            val userMsgRef = convRef.collection("messages").document()

            val updatedCount = db.runTransaction { transaction ->
                val quotaSnapshot = transaction.get(quotaRef)
                val entitlementSnapshot = transaction.get(entitlementRef)
                val hasPro = entitlementSnapshot.exists() &&
                    (entitlementSnapshot.getLong("expiresAtMs") ?: 0L) > System.currentTimeMillis()
                val currentCount = if (quotaSnapshot.exists()) {
                    (quotaSnapshot.getLong("requestCount") ?: 0L).toInt()
                } else {
                    0
                }
                if (!isAdmin && !hasPro && currentCount >= DAILY_USER_REQUEST_LIMIT) {
                    throw DailyQuotaExceededException(DAILY_USER_REQUEST_LIMIT)
                }

                val nextCount = currentCount + 1
                if (quotaSnapshot.exists()) {
                    transaction.update(
                        quotaRef,
                        mapOf(
                            "requestCount" to nextCount.toLong(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    transaction.set(
                        quotaRef,
                        mapOf(
                            "dateKey" to dateKey,
                            "requestCount" to nextCount.toLong(),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                if (isNewConversation) {
                    transaction.set(
                        convRef,
                        mapOf(
                            "title" to titleSnippet,
                            "previewText" to previewSnippet,
                            "seqTimeMs" to seqTimeMs,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    transaction.update(
                        convRef,
                        mapOf(
                            "previewText" to previewSnippet,
                            "seqTimeMs" to seqTimeMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                transaction.set(
                    userMsgRef,
                    mapOf(
                        "role" to "user",
                        "text" to boundedText,
                        "seqTimeMs" to seqTimeMs,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )

                nextCount
            }.await()

            Result.success(
                ReserveUserMessageResult(
                    conversationId = convRef.id,
                    updatedQuotaCount = updatedCount
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: DailyQuotaExceededException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, quotaPath)
            Result.failure(e)
        }
    }

    suspend fun reserveQuotaOnly(userId: String): Result<Int> {
        val dateKey = currentUtcDateKey()
        val quotaPath = "users/$userId/ai_quota/$dateKey"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in account changed; please reopen chat." }
            val isAdmin = isCurrentUserVerifiedAdmin()
            val quotaRef = db.collection("users").document(uid)
                .collection("ai_quota").document(dateKey)
            val entitlementRef = db.collection("users").document(uid)
                .collection("entitlement").document("current")

            val updatedCount = db.runTransaction { transaction ->
                val quotaSnapshot = transaction.get(quotaRef)
                val entitlementSnapshot = transaction.get(entitlementRef)
                val hasPro = entitlementSnapshot.exists() &&
                    (entitlementSnapshot.getLong("expiresAtMs") ?: 0L) > System.currentTimeMillis()
                val currentCount = if (quotaSnapshot.exists()) {
                    (quotaSnapshot.getLong("requestCount") ?: 0L).toInt()
                } else {
                    0
                }
                if (!isAdmin && !hasPro && currentCount >= DAILY_USER_REQUEST_LIMIT) {
                    throw DailyQuotaExceededException(DAILY_USER_REQUEST_LIMIT)
                }

                val nextCount = currentCount + 1
                if (quotaSnapshot.exists()) {
                    transaction.update(
                        quotaRef,
                        mapOf(
                            "requestCount" to nextCount.toLong(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    transaction.set(
                        quotaRef,
                        mapOf(
                            "dateKey" to dateKey,
                            "requestCount" to nextCount.toLong(),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                nextCount
            }.await()

            Result.success(updatedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DailyQuotaExceededException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, quotaPath)
            Result.failure(e)
        }
    }

    suspend fun saveModelMessage(
        userId: String,
        conversationId: String,
        text: String,
        seqTimeMs: Long
    ): Result<Unit> {
        var docPath = "users/$userId/ai_conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in account changed; cannot save response." }
            require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }

            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "Response cannot be empty." }
            val boundedText = if (trimmed.length > MAX_MESSAGE_LENGTH) {
                trimmed.take(MAX_MESSAGE_LENGTH)
            } else {
                trimmed
            }
            val previewSnippet = sanitizeSnippet(boundedText, MAX_PREVIEW_LENGTH)

            val convRef = db.collection("users").document(uid)
                .collection("ai_conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()
            docPath = msgRef.path

            val batch = db.batch()
            batch.set(
                msgRef,
                mapOf(
                    "role" to "model",
                    "text" to boundedText,
                    "seqTimeMs" to seqTimeMs,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                convRef,
                mapOf(
                    "previewText" to previewSnippet,
                    "seqTimeMs" to seqTimeMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit> {
        val convPath = "users/$userId/ai_conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in account changed; cannot delete chat." }
            require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }

            val convRef = db.collection("users").document(uid)
                .collection("ai_conversations").document(conversationId)
            val messagesSnapshot = convRef.collection("messages").get().await()

            val docs = messagesSnapshot.documents
            for (chunk in docs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, convPath)
            Result.failure(e)
        }
    }
}
