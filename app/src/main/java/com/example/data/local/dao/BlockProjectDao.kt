package com.example.data.local.dao

import androidx.room.*
import com.example.data.local.entity.BlockProject
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockProjectDao {
    @Query("SELECT * FROM block_projects ORDER BY timestamp DESC")
    fun getAllProjects(): Flow<List<BlockProject>>

    @Query("SELECT * FROM block_projects WHERE userId = :userId ORDER BY timestamp DESC")
    fun getAllProjectsForUser(userId: String): Flow<List<BlockProject>>

    @Query("SELECT * FROM block_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: Int): BlockProject?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: BlockProject): Long

    @Update
    suspend fun updateProject(project: BlockProject)

    @Delete
    suspend fun deleteProject(project: BlockProject)

    @Query("DELETE FROM block_projects WHERE id = :id")
    suspend fun deleteProjectById(id: Int)
}
