package com.constx.onvyra.data.netdisk.download

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NetDiskDownloadDeletionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun completed(uri: String) = NetDiskDownloadTask(
        id = "f55499be-e746-438a-9e34-039823fb5424",
        fileName = "download.bin",
        status = NetDiskDownloadStatus.COMPLETED,
        outputUri = uri,
    )

    @Test
    fun deletesOnlyTheSelectedFileBeforeRemovingItsRecord() = runBlocking {
        val output = temporary.newFile("download.bin").apply { writeText("download") }
        val other = temporary.newFile("other.bin").apply { writeText("keep") }
        var removed = false

        deleteCompletedNetDiskDownload(completed(output.toURI().toString()), {
            assertFalse(removed)
            deleteNetDiskPublishedFile(output)
        }) {
            assertFalse(output.exists())
            removed = true
        }

        assertTrue(removed)
        assertEquals("keep", other.readText())
    }

    @Test
    fun aFailedFileDeletionKeepsTheRecordAndFile() = runBlocking {
        val output = temporary.newFile("download.bin")
        var removed = false
        val failure = runCatching {
            deleteCompletedNetDiskDownload(completed(output.toURI().toString()), {
                throw IOException("Synthetic permission denial")
            }) { removed = true }
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(output.exists())
        assertFalse(removed)
    }

    @Test
    fun aLedgerFailureCanRetryAfterTheFileWasAlreadyDeleted() = runBlocking {
        val output = temporary.newFile("download.bin")
        val task = completed(output.toURI().toString())
        val failure = runCatching {
            deleteCompletedNetDiskDownload(task, { deleteNetDiskPublishedFile(output) }) {
                throw IOException("Synthetic ledger failure")
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertFalse(output.exists())

        var removed = false
        deleteCompletedNetDiskDownload(task, { deleteNetDiskPublishedFile(output) }) { removed = true }
        assertTrue(removed)
    }

    @Test
    fun unfinishedOrUnlocatedDownloadsNeverReachTheDeletionCallback() = runBlocking {
        val finished = completed("content://fixture/completed")
        val tasks = NetDiskDownloadStatus.entries
            .filter { it != NetDiskDownloadStatus.COMPLETED }
            .map { finished.copy(status = it) } +
            listOf(finished.copy(publicationPending = true), finished.copy(outputUri = null))
        var deletions = 0
        var removals = 0

        for (task in tasks) {
            val failure = runCatching {
                deleteCompletedNetDiskDownload(task, { deletions++ }) { removals++ }
            }.exceptionOrNull()
            assertTrue(failure is IOException)
        }
        assertEquals(0, deletions)
        assertEquals(0, removals)
    }

    @Test
    fun directoriesAndTheirContentsArePreserved() {
        val directory = temporary.newFolder("download.bin")
        val child = directory.resolve("keep.txt").apply { writeText("keep") }

        val failure = runCatching { deleteNetDiskPublishedFile(directory) }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals("keep", child.readText())
    }
}
