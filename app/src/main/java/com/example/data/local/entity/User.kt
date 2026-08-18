package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class User(
    @PrimaryKey val email: String,
    val name: String,
    val phoneNumber: String = "",
    val passwordHash: String, // Stored securely
    val isGoogleUser: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
