package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "console_logs")
data class ConsoleLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val tag: String, // "AUTH_SIGNIN", "AUTH_SIGNUP", "SYNC_PROJECT", "RESET_PASSWORD"
    val requestUrl: String,
    val requestMethod: String,
    val requestPayload: String,
    val responseCode: Int,
    val responseBody: String,
    val statusText: String
)
