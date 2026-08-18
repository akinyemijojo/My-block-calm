package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.User
import com.example.data.local.entity.ConsoleLog
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun getUserByEmail(email: String): User?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: User)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ConsoleLog)

    @Query("SELECT * FROM console_logs ORDER BY timestamp DESC LIMIT 50")
    fun getAllLogs(): Flow<List<ConsoleLog>>

    @Query("DELETE FROM console_logs")
    suspend fun clearLogs()
}
