package com.constx.onvyra.data.netdisk

import android.util.AtomicFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest

/** The stored records are provider IDs and write state. Account credentials and signed URLs stay out. */
class NetDiskTransferReceipts(private val directory: File) {
    private val locks = NetDiskPlatform.entries.associateWith { Mutex() }

    internal fun mutex(platform: NetDiskPlatform): Mutex = locks.getValue(platform)

    internal fun <T : Any> cache(platform: NetDiskPlatform, serializer: KSerializer<T>): NetDiskTransferCache<T> =
        NetDiskTransferCache(File(directory, platform.name.lowercase()), serializer)
}

internal class NetDiskTransferCache<T : Any>(
    private val directory: File?,
    private val serializer: KSerializer<T>,
) {
    private val memory = HashMap<String, T>()

    operator fun get(key: String): T? {
        val file = receiptFile(key) ?: return memory[key]
        val bytes = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            if (file.baseFile.exists()) throw unreadableReceipt()
            return null
        } catch (_: IOException) {
            throw unreadableReceipt()
        }
        val value = try {
            Json.decodeFromString(serializer, bytes.decodeToString())
        } catch (_: IllegalArgumentException) {
            throw unreadableReceipt()
        }
        return value
    }

    operator fun set(key: String, value: T) {
        val file = receiptFile(key)
        if (file == null) {
            memory[key] = value
        } else {
            try {
                val stream = file.startWrite()
                try {
                    stream.write(Json.encodeToString(serializer, value).encodeToByteArray())
                    file.finishWrite(stream)
                } catch (error: Exception) {
                    file.failWrite(stream)
                    throw error
                }
            } catch (_: Exception) {
                throw unreadableReceipt()
            }
        }
    }

    private fun receiptFile(key: String): AtomicFile? {
        val root = directory ?: return null
        val id = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(root, "$id.json"))
    }

    private fun unreadableReceipt() =
        NetDiskException("transfer_receipt_unavailable", "暂时无法读取或保存转存记录，已停止本次操作，请检查应用存储后重试。")
}
