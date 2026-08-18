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

    // Primary project database URL and fallbacks
    private val DB_URLS = listOf(
        null, // Default instance
        "https://block-60f36-default-rtdb.firebaseio.com",
        "https://block-60f36.firebaseio.com"
    )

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
                        "date" to obj.optString("date", "")
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing local notifications", e)
        }
        return list
    }

    fun saveLocalNotification(context: Context, title: String, content: String, date: String) {
        val existing = getLocalNotifications(context).toMutableList()
        val newEntry = mapOf(
            "id" to "local_${System.currentTimeMillis()}",
            "title" to title,
            "content" to content,
            "date" to date
        )
        // Add to top of list
        existing.add(0, newEntry)
        
        val jsonArray = JSONArray()
        for (item in existing.take(20)) {
            val obj = JSONObject()
            obj.put("id", item["id"])
            obj.put("title", item["title"])
            obj.put("content", item["content"])
            obj.put("date", item["date"])
            jsonArray.put(obj)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LOCAL_NOTIFS, jsonArray.toString()).apply()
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
                    val cloudList = mutableListOf<Map<String, String>>()
                    snapshot.children.forEach { child ->
                        val title = child.child("title").getValue(String::class.java) ?: ""
                        val content = child.child("content").getValue(String::class.java) ?: ""
                        val date = child.child("date").getValue(String::class.java) ?: ""
                        val id = child.key ?: ""
                        if (title.isNotEmpty()) {
                            cloudList.add(mapOf("id" to id, "title" to title, "content" to content, "date" to date))
                        }
                    }
                    if (cloudList.isNotEmpty()) {
                        cloudList.reverse()
                        // Merge unique local items with cloud items
                        val combined = mutableListOf<Map<String, String>>()
                        combined.addAll(cloudList)
                        for (loc in localList) {
                            if (combined.none { it["title"] == loc["title"] && it["content"] == loc["content"] }) {
                                combined.add(0, loc)
                            }
                        }
                        onResult(combined)
                    } else if (localList.isNotEmpty()) {
                        onResult(localList)
                    } else {
                        onResult(getDefaultWelcomeBulletin())
                    }
                }
                .addOnFailureListener {
                    // If cloud fetch fails (e.g. offline or rules locked), fallback to local cache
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
        // 1. Immediately cache locally so feed works on this device without delay
        saveLocalNotification(context, title, content, date)

        // 2. Attempt cloud write
        try {
            val db = getDatabase()
            val entryId = "notif_${System.currentTimeMillis()}"
            val data = mapOf(
                "title" to title.trim(),
                "content" to content.trim(),
                "date" to date.trim(),
                "timestamp" to System.currentTimeMillis()
            )
            
            db.getReference("notifications").child(entryId).setValue(data)
                .addOnSuccessListener {
                    onComplete(true, "Broadcast published to Cloud & Local Feed successfully!")
                }
                .addOnFailureListener { exception ->
                    val errorReason = exception.localizedMessage ?: "Unknown Firebase error"
                    Log.w(TAG, "Firebase write error: $errorReason", exception)
                    
                    if (errorReason.contains("Permission denied", ignoreCase = true)) {
                        onComplete(
                            false,
                            "Saved locally! Cloud sync blocked: Firebase Database Rules are set to false in Firebase Console. Go to Firebase -> Realtime Database -> Rules and set .read & .write to true."
                        )
                    } else {
                        onComplete(
                            false,
                            "Saved locally! Cloud sync notice: $errorReason"
                        )
                    }
                }
        } catch (e: Exception) {
            onComplete(false, "Saved locally! Cloud initialization note: ${e.localizedMessage}")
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
                            "Updated locally to $trimmed! Cloud update blocked by Firebase Database Rules. Set .read and .write to true in Firebase Console Rules."
                        )
                    } else {
                        onComplete(
                            false,
                            "Updated locally to $trimmed! Cloud note: $errorReason"
                        )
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
