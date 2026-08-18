package com.example.data.repository

import com.example.data.local.dao.BlockProjectDao
import com.example.data.local.entity.BlockProject
import kotlinx.coroutines.flow.Flow

class BlockRepository(private val blockProjectDao: BlockProjectDao) {
    val allProjects: Flow<List<BlockProject>> = blockProjectDao.getAllProjects()

    fun getAllProjectsForUser(userId: String): Flow<List<BlockProject>> {
        return blockProjectDao.getAllProjectsForUser(userId)
    }

    suspend fun getProjectById(id: Int): BlockProject? {
        return blockProjectDao.getProjectById(id)
    }

    suspend fun insertProject(project: BlockProject): Long {
        return blockProjectDao.insertProject(project)
    }

    suspend fun updateProject(project: BlockProject) {
        blockProjectDao.updateProject(project)
    }

    suspend fun deleteProject(project: BlockProject) {
        blockProjectDao.deleteProject(project)
    }

    suspend fun deleteProjectById(id: Int) {
        blockProjectDao.deleteProjectById(id)
    }
}
