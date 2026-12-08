package com.constx.onvyra.data.repository

import kotlinx.coroutines.flow.Flow
import com.constx.onvyra.data.db.dao.ManagedFileDAO
import com.constx.onvyra.data.db.dao.ManagedFilePath
import com.constx.onvyra.data.db.entity.ManagedFileEntity

class FilesRepository(
    private val dao: ManagedFileDAO,
) {
    suspend fun insert(file: ManagedFileEntity): ManagedFileEntity {
        val id = dao.insert(file)
        return file.copy(id = id)
    }

    suspend fun update(file: ManagedFileEntity) {
        dao.update(file)
    }

    suspend fun listPaths(folder: String): List<ManagedFilePath> = dao.listPaths(folder)

    suspend fun deleteUnchangedPath(folder: String, path: ManagedFilePath): Int =
        dao.deleteUnchangedPath(folder, path.id, path.relativePath, path.updatedAt)

    suspend fun insertMissing(files: List<ManagedFileEntity>): Int =
        dao.insertMissing(files).count { it != -1L }

    suspend fun getById(id: Long): ManagedFileEntity? = dao.getById(id)

    suspend fun getByPath(relativePath: String): ManagedFileEntity? = dao.getByPath(relativePath)

    fun listByFolder(folder: String): Flow<List<ManagedFileEntity>> = dao.listByFolder(folder)

    suspend fun deleteById(id: Long): Int = dao.deleteById(id)

    suspend fun deleteByPath(relativePath: String): Int = dao.deleteByPath(relativePath)

    suspend fun deleteByFolder(folder: String): Int = dao.deleteByFolder(folder)
}
