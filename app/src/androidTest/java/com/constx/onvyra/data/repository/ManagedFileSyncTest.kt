package com.constx.onvyra.data.repository

import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.constx.onvyra.AppScope
import com.constx.onvyra.data.db.AppDatabase
import com.constx.onvyra.data.db.dao.ManagedFileDAO
import com.constx.onvyra.data.db.dao.ManagedFilePath
import com.constx.onvyra.data.db.entity.ManagedFileEntity
import com.constx.onvyra.data.files.FilesManager
import com.constx.onvyra.data.files.SyncResult
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ManagedFileSyncTest {
    @Test
    fun snapshotSyncPreservesConcurrentRegistrationAndTouchesOnlyMissingPaths() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "managed-file-test-${UUID.randomUUID()}")
        val folder = File(root, "upload")
        check(folder.mkdirs())
        val isolated = object : ContextWrapper(context) {
            override fun getFilesDir(): File = root
        }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory()).build()
        val scope = AppScope()
        try {
            val dao = db.managedFileDao()
            fun record(name: String) = ManagedFileEntity(folder = "upload", relativePath = "upload/$name",
                displayName = "Original $name", mimeType = "text/plain", sizeBytes = 1, createdAt = 1, updatedAt = 1)
            val known = record("known.txt")
            val knownId = dao.insert(known)
            dao.insert(record("gone.txt"))
            val moved = record("old-name.txt")
            val movedId = dao.insert(moved)
            for (name in listOf("known.txt", "racing.txt", "new.txt")) File(folder, name).writeText("x")
            val racing = record("racing.txt")
            var racingId = 0L
            var snapshots = 0
            val interleaved = object : ManagedFileDAO by dao {
                override suspend fun listPaths(folder: String): List<ManagedFilePath> {
                    val before = dao.listPaths(folder)
                    if (snapshots++ == 0) {
                        racingId = dao.insert(racing)
                        File(root, "upload/new-name.txt").writeText("y")
                        dao.update(moved.copy(id = movedId, relativePath = "upload/new-name.txt", updatedAt = 2))
                    }
                    return before
                }

                override suspend fun getByPath(relativePath: String): ManagedFileEntity? =
                    error("Folder reconciliation must use its path snapshot")
            }
            val manager = FilesManager(isolated, FilesRepository(interleaved), scope)
            assertEquals(SyncResult(1, 1), manager.syncFolder())
            assertEquals(known.copy(id = knownId), dao.getByPath(known.relativePath))
            assertEquals(racing.copy(id = racingId), dao.getByPath(racing.relativePath))
            assertNotNull(dao.getByPath("upload/new.txt"))
            assertEquals(movedId, dao.getByPath("upload/new-name.txt")?.id)
            assertNull(dao.getByPath("upload/gone.txt"))
            assertEquals(SyncResult(0, 0), manager.syncFolder())
            assertEquals(2, snapshots)
        } finally {
            scope.cancel()
            db.close()
            root.deleteRecursively()
        }
    }
}
