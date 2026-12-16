package com.example.data

import android.content.Context
import android.util.Log
import com.google.firebase.database.FirebaseDatabase
import org.json.JSONArray
import org.json.JSONObject

object FirebaseBroadcastManager {
    private const val PREFS_NAME = "block_broadcast_prefs"
    private const val KEY_LOCAL_NOTIFS = "local_notifications_json"
    private const val KEY_CACHED_VERSION = "cached_app_version"
    private const val TAG = "BroadcastManager"

    private fun getDatabase(): FirebaseDatabase {
        return try {
            FirebaseDatabase.getInstance()
        } catch (e: Exception) {
            try {
                FirebaseDatabase.getInstance("https://block-60f36-default-rtdb.firebaseio.com")
            } catch (e2: Exception) {
                FirebaseDatabase.getInstance("https://block-60f36.firebaseio.com")
            }
        }
    }

    fun getLocalNotifications(context: Context): List<Map<String, String>> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_LOCAL_NOTIFS, null) ?: return emptyList()
        val list = mutableListOf<Map<String, String>>()
        try {
            val jsonArray = JSONArray(jsonStr)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    mapOf(
                        "id" to obj.optString("id", "notif_$i"),
                        "title" to obj.optString("title", ""),
                        "content" to obj.optString("content", ""),
                        "date" to obj.optString("date", ""),
                        "timestamp" to obj.optString("timestamp", "0"),
                        "localOnly" to obj.optString("localOnly", "false")
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing local notifications", e)
        }
        return list
    }

    private fun saveAllLocalNotifications(context: Context, items: List<Map<String, String>>) {
        val jsonArray = JSONArray()
        for (item in items.take(30)) {
            val obj = JSONObject()
            obj.put("id", item["id"] ?: "")
            obj.put("title", item["title"] ?: "")
            obj.put("content", item["content"] ?: "")
            obj.put("date", item["date"] ?: "")
            obj.put("timestamp", item["timestamp"] ?: "0")
            obj.put("localOnly", item["localOnly"] ?: "false")
            jsonArray.put(obj)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LOCAL_NOTIFS, jsonArray.toString()).apply()
    }

    fun saveLocalNotification(
        context: Context,
        title: String,
        content: String,
        date: String,
        id: String = "local_${System.currentTimeMillis()}",
        localOnly: Boolean = true,
        timestamp: Long = System.currentTimeMillis()
    ) {
        val existing = getLocalNotifications(context).filterNot { it["id"] == id }.toMutableList()
        val newEntry = mapOf(
            "id" to id,
            "title" to title.trim(),
            "content" to content.trim(),
            "date" to date.trim(),
            "timestamp" to timestamp.toString(),
            "localOnly" to if (localOnly) "true" else "false"
        )
        existing.add(0, newEntry)
        saveAllLocalNotifications(context, existing)
    }

    private fun markLocalNotificationSynced(context: Context, id: String) {
        val updated = getLocalNotifications(context).map { item ->
            if (item["id"] == id) item.toMutableMap().apply { put("localOnly", "false") } else item
        }
        saveAllLocalNotifications(context, updated)
    }

    private fun updateLocalNotification(
        context: Context,
        id: String,
        oldTitle: String,
        oldContent: String,
        newTitle: String,
        newContent: String,
        newDate: String
    ) {
        val updated = getLocalNotifications(context).map { item ->
            val matches = (id.isNotBlank() && item["id"] == id) ||
                (item["title"] == oldTitle && item["content"] == oldContent)
            if (matches) {
                item.toMutableMap().apply {
                    put("title", newTitle.trim())
                    put("content", newContent.trim())
                    put("date", newDate.trim())
                }
            } else {
                item
            }
        }
        saveAllLocalNotifications(context, updated)
    }

    private fun deleteLocalNotification(
        context: Context,
        id: String,
        title: String,
        content: String
    ) {
        val filtered = getLocalNotifications(context).filterNot { item ->
            (id.isNotBlank() && item["id"] == id) ||
                (item["title"] == title && item["content"] == content)
        }
        saveAllLocalNotifications(context, filtered)
    }

    fun fetchNotifications(
        context: Context,
        onResult: (List<Map<String, String>>) -> Unit
    ) {
        val localList = getLocalNotifications(context)
        try {
            val db = getDatabase()
            db.getReference("notifications").get()
                .addOnSuccessListener { snapshot ->
                    val rawCloud = mutableListOf<Pair<Int, Map<String, String>>>()
                    var idx = 0
                    snapshot.children.forEach { child ->
                        val title = child.child("title").getValue(String::class.java) ?: ""
                        val content = child.child("content").getValue(String::class.java) ?: ""
                        val date = child.child("date").getValue(String::class.java) ?: ""
                        val ts = child.child("timestamp").value?.toString()?.toLongOrNull() ?: 0L
                        val id = child.key ?: ""
                        if (title.isNotEmpty()) {
                            rawCloud.add(
                                idx to mapOf(
                                    "id" to id,
                                    "title" to title,
                                    "content" to content,
                                    "date" to date,
                                    "timestamp" to ts.toString(),
                                    "localOnly" to "false"
                                )
                            )
                            idx++
                        }
                    }

                    val cloudList = rawCloud
                        .sortedWith(
                            compareByDescending<Pair<Int, Map<String, String>>> {
                                it.second["timestamp"]?.toLongOrNull() ?: 0L
                            }.thenByDescending { it.first }
                        )
                        .map { it.second }

                    val unsyncedLocal = localList.filter { loc ->
                        loc["localOnly"] == "true" &&
                            cloudList.none { c ->
                                (c["id"] == loc["id"]) ||
                                    (c["title"] == loc["title"] && c["content"] == loc["content"])
                            }
                    }

                    val merged = unsyncedLocal + cloudList
                    saveAllLocalNotifications(context, merged)

                    if (merged.isNotEmpty()) {
                        onResult(merged)
                    } else {
                        onResult(getDefaultWelcomeBulletin())
                    }
                }
                .addOnFailureListener {
                    if (localList.isNotEmpty()) {
                        onResult(localList)
                    } else {
                        onResult(getDefaultWelcomeBulletin())
                    }
                }
        } catch (e: Exception) {
            if (localList.isNotEmpty()) {
                onResult(localList)
            } else {
                onResult(getDefaultWelcomeBulletin())
            }
        }
    }

    fun fetchAppVersion(
        context: Context,
        onResult: (String) -> Unit
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cached = prefs.getString(KEY_CACHED_VERSION, "v2.1.2026 Pro") ?: "v2.1.2026 Pro"

        try {
            val db = getDatabase()
            db.getReference("app_meta").child("latest_version").get()
                .addOnSuccessListener { snapshot ->
                    val version = snapshot.getValue(String::class.java)
                    if (!version.isNullOrBlank()) {
                        prefs.edit().putString(KEY_CACHED_VERSION, version).apply()
                        onResult(version)
                    } else {
                        onResult(cached)
                    }
                }
                .addOnFailureListener {
                    onResult(cached)
                }
        } catch (e: Exception) {
            onResult(cached)
        }
    }

    fun publishNotification(
        context: Context,
        title: String,
        content: String,
        date: String,
        onComplete: (success: Boolean, message: String) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val entryId = "notif_$now"
        saveLocalNotification(
            context = context,
            title = title,
            content = content,
            date = date,
            id = entryId,
            localOnly = true,
            timestamp = now
        )

        try {
            val db = getDatabase()
            val data = mapOf(
                "title" to title.trim(),
                "content" to content.trim(),
                "date" to date.trim(),
                "timestamp" to now
            )

            db.getReference("notifications").child(entryId).setValue(data)
                .addOnSuccessListener {
                    markLocalNotificationSynced(context, entryId)
                    onComplete(true, "Broadcast published to Cloud & Local Feed successfully!")
                }
                .addOnFailureListener { exception ->
                    val errorReason = exception.localizedMessage ?: "Unknown Firebase error"
                    Log.w(TAG, "Firebase write error: $errorReason", exception)
                    if (errorReason.contains("Permission denied", ignoreCase = true)) {
                        onComplete(
                            false,
                            "Saved locally! Cloud sync blocked: update Firebase Realtime Database Rules using the Rules Helper below."
                        )
                    } else {
                        onComplete(false, "Saved locally! Cloud sync notice: $errorReason")
                    }
                }
        } catch (e: Exception) {
            onComplete(false, "Saved locally! Cloud initialization note: ${e.localizedMessage}")
        }
    }

    fun updateNotification(
        context: Context,
        id: String,
        oldTitle: String,
        oldContent: String,
        newTitle: String,
        newContent: String,
        newDate: String,
        onComplete: (success: Boolean, message: String) -> Unit
    ) {
        val cleanTitle = newTitle.trim()
        val cleanContent = newContent.trim()
        val cleanDate = newDate.trim()
        if (cleanTitle.isEmpty() || cleanContent.isEmpty()) {
            onComplete(false, "Title and description cannot be empty.")
            return
        }

        updateLocalNotification(context, id, oldTitle, oldContent, cleanTitle, cleanContent, cleanDate)

        if (id.isBlank() || id == "welcome_1" || id.startsWith("local_")) {
            onComplete(true, "Local broadcast updated!")
            return
        }

        try {
            val db = getDatabase()
            val updates = mapOf<String, Any>(
                "title" to cleanTitle,
                "content" to cleanContent,
                "date" to cleanDate,
                "updatedAt" to System.currentTimeMillis()
            )
            db.getReference("notifications").child(id).updateChildren(updates)
                .addOnSuccessListener {
                    markLocalNotificationSynced(context, id)
                    onComplete(true, "Broadcast updated for all users!")
                }
                .addOnFailureListener { exception ->
                    val errorReason = exception.localizedMessage ?: "Unknown Firebase error"
                    Log.w(TAG, "Firebase update error: $errorReason", exception)
                    onComplete(
                        false,
                        if (errorReason.contains("Permission denied", ignoreCase = true)) {
                            "Updated locally only — Firebase Database Rules blocked cloud edit."
                        } else {
                            "Updated locally only — Cloud error: $errorReason"
                        }
                    )
                }
        } catch (e: Exception) {
            onComplete(false, "Updated locally only — ${e.localizedMessage}")
        }
    }

    fun deleteNotification(
        context: Context,
        id: String,
        title: String,
        content: String,
        onComplete: (success: Boolean, message: String) -> Unit
    ) {
        deleteLocalNotification(context, id, title, content)

        if (id.isBlank() || id == "welcome_1" || id.startsWith("local_")) {
            onComplete(true, "Broadcast removed.")
            return
        }

        try {
            val db = getDatabase()
            db.getReference("notifications").child(id).removeValue()
                .addOnSuccessListener {
                    onComplete(true, "Broadcast deleted for all users!")
                }
                .addOnFailureListener { exception ->
                    val errorReason = exception.localizedMessage ?: "Unknown Firebase error"
                    Log.w(TAG, "Firebase delete error: $errorReason", exception)
                    onComplete(
                        false,
                        if (errorReason.contains("Permission denied", ignoreCase = true)) {
                            "Removed locally only — Firebase Database Rules blocked cloud delete."
                        } else {
                            "Removed locally only — Cloud error: $errorReason"
                        }
                    )
                }
        } catch (e: Exception) {
            onComplete(false, "Removed locally only — ${e.localizedMessage}")
        }
    }

    fun updateAppVersion(
        context: Context,
        newVersion: String,
        onComplete: (success: Boolean, message: String) -> Unit
    ) {
        val trimmed = newVersion.trim()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CACHED_VERSION, trimmed).apply()

        try {
            val db = getDatabase()
            db.getReference("app_meta").child("latest_version").setValue(trimmed)
                .addOnSuccessListener {
                    onComplete(true, "App version successfully updated to $trimmed in Firebase Cloud!")
                }
                .addOnFailureListener { exception ->
                    val errorReason = exception.localizedMessage ?: "Unknown Firebase error"
                    if (errorReason.contains("Permission denied", ignoreCase = true)) {
                        onComplete(
                            false,
                            "Updated locally to $trimmed! Cloud update blocked by Firebase Database Rules. Update rules using the Rules Helper."
                        )
                    } else {
                        onComplete(false, "Updated locally to $trimmed! Cloud note: $errorReason")
                    }
                }
        } catch (e: Exception) {
            onComplete(false, "Updated locally to $trimmed! Firebase error: ${e.localizedMessage}")
        }
    }

    private fun getDefaultWelcomeBulletin(): List<Map<String, String>> {
        return listOf(
            mapOf(
                "id" to "welcome_1",
                "title" to "Welcome to Block Master Pro!",
                "content" to "Civil engineering estimation workspace ready. Broadcast announcements and live updates will appear here automatically.",
                "date" to "June 2026"
            )
        )
    }
}
