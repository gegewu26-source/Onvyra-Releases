/*
 * Share protocol adapted from YunX, Copyright (C) 2026 CYQawa and contributors.
 * Source: CYQawa/YunX commit cc9afe24c9409b239c361263b976f7aad77d1d9e,
 * QuarkApi.kt / UcApi.kt. Licensed under GNU AGPL-3.0-or-later.
 * Save and task response fields checked against YunGet, commit
 * 845932c48a04e5092bc6795e4dcb0fd67d202f10, QuarkApi.kt / UCApi.kt.
 */
package com.constx.onvyra.data.netdisk.providers

import com.constx.onvyra.data.netdisk.*
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

class QuarkNetDiskProvider(http: NetDiskHttp, transferReceipts: NetDiskTransferReceipts? = null) :
    QuarkUcShareProvider(http, NetDiskPlatform.QUARK, transferReceipts)
class UcNetDiskProvider(http: NetDiskHttp, transferReceipts: NetDiskTransferReceipts? = null) :
    QuarkUcShareProvider(http, NetDiskPlatform.UC, transferReceipts)

open class QuarkUcShareProvider(
    private val http: NetDiskHttp,
    final override val platform: NetDiskPlatform,
    transferReceipts: NetDiskTransferReceipts? = null,
) : NetDiskProvider {
    private val uc = platform == NetDiskPlatform.UC
    private val base = if (uc) "https://pc-api.uc.cn/1/clouddrive" else "https://drive-pc.quark.cn/1/clouddrive"
    private val origin = if (uc) "https://drive.uc.cn" else "https://pan.quark.cn"
    private val guestCookies = ConcurrentHashMap<String, String>()
    private val transferLock = transferReceipts?.mutex(platform) ?: Mutex()
    private val transfers = transferReceipts?.cache(platform, QuarkUcTransferReceipt.serializer())
        ?: NetDiskTransferCache(null, QuarkUcTransferReceipt.serializer())
    private val apiAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        (if (uc) "uc-cloud-drive/2.5.20" else "quark-cloud-drive/2.5.20") +
        " Chrome/100.0.4896.160 Electron/18.3.5.12 Safari/537.36"

    private fun endpoint(path: String, extra: Map<String, String> = emptyMap()): String =
        "$base/$path".toHttpUrl().newBuilder().apply {
            addQueryParameter("pr", if (uc) "UCBrowser" else "ucpro")
            addQueryParameter("fr", "pc")
            extra.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build().toString()

    private fun headers(cookie: String, transfer: Boolean = false): Map<String, String> = mapOf(
        // An explicit empty Cookie also prevents a prior account cookie from
        // being inherited by an anonymous request in the host transport.
        "Cookie" to cookie,
        "User-Agent" to apiAgent,
        "Origin" to if (uc && transfer) "https://fast.uc.cn" else origin,
        "Referer" to if (uc && transfer) "https://fast.uc.cn/" else "$origin/",
        "Accept" to "application/json, text/plain, */*",
    )

    override suspend fun open(share: NetDiskShare, credential: String): NetDiskSession {
        require(share.platform == platform)
        val response = http.postJson(endpoint("share/sharepage/token"), buildJsonObject {
            put("pwd_id", share.shareId); put("passcode", share.password)
            if (uc) put("share_for_transfer", true) else put("support_visit_limit_private_share", true)
        }, headers(credential))
        val data = ndCloudResult(response, "获取分享访问凭证失败").ndObject("data")
            ?: throw NetDiskException("invalid_response", "网盘没有返回分享访问凭证。")
        val token = data.ndText("stoken").takeIf(String::isNotBlank)
            ?: throw NetDiskException("invalid_response", "分享访问凭证为空，请检查提取码。")
        if (credential.isBlank()) rememberGuestCookie(token, response)
        return NetDiskSession(share, data.ndText("title").ifBlank { "${platform.label}分享" }, token)
    }

    override suspend fun list(session: NetDiskSession, directoryId: String, cursor: String?, credential: String): NetDiskListing {
        val page = ndPage(cursor)
        val pageSize = if (uc) 50 else 100
        val path = if (uc) "transfer_share/detail" else "share/sharepage/detail"
        val params = linkedMapOf("pwd_id" to session.share.shareId, "stoken" to session.token,
            "pdir_fid" to directoryId.ifBlank { "0" }, "_page" to page.toString(), "_size" to pageSize.toString(),
            "_fetch_total" to "1", "_sort" to "file_type:asc,file_name:asc")
        if (uc) params.putAll(mapOf("entry" to "ft", "fetch_file_list" to "1", "passcode" to session.share.password,
            "_fetch_task" to "1", "_fetch_share" to "1"))
        else params.putAll(mapOf("ver" to "2", "force" to "0", "_fetch_banner" to "0", "_fetch_share" to "0"))
        val response = http.get(endpoint(path, params), headers(cookieFor(session, credential), transfer = uc))
        if (credential.isBlank()) rememberGuestCookie(session.token, response)
        val data = ndCloudResult(response, "读取分享目录失败").ndObject("data")
            ?: throw NetDiskException("invalid_response", "网盘没有返回目录数据。")
        val list = data.ndArray("list") ?: data.ndObject("detail_info")?.ndArray("list")
            ?: throw NetDiskException("invalid_response", "网盘没有返回文件列表。")
        val files = list.mapNotNull { it as? JsonObject }.map { file ->
            val id = file.ndText("fid").takeIf(String::isNotBlank)
                ?: throw NetDiskException("invalid_response", "文件列表缺少文件编号。")
            NetDiskFile(id, file.ndText("file_name").ifBlank { file.ndText("fname", "未命名文件") },
                file.ndFlag("dir") || file.ndFlag("isdir"), file.ndLong("size", file.ndLong("fsize")),
                file.ndText("mime_type", "application/octet-stream"), buildJsonObject {
                    put("fid_token", file.ndText("share_fid_token").ifBlank { file.ndText("fid_token") })
                    put("parent_fid", directoryId.ifBlank { "0" })
                })
        }
        return NetDiskListing(files, if (list.size >= pageSize && page < 100) (page + 1).toString() else null,
            data.ndObject("share")?.ndText("title")?.takeIf(String::isNotBlank))
    }

    override suspend fun resolve(session: NetDiskSession, file: NetDiskFile, credential: String): NetDiskDownload {
        if (file.isDirectory) throw NetDiskException("is_directory", "请先打开文件夹，再选择文件。")
        return try {
            directDownload(session, file, credential)
        } catch (error: NetDiskException) {
            if (error.reason != "transfer_required") throw error
            requireAccount(credential)
            val key = transferKey(session, file, credential)
            val savedFid = transferLock.withLock {
                transfers[key]?.savedFid?.takeIf(String::isNotBlank) ?: run {
                    if (!session.extra.ndFlag("allow_transfer")) throw error
                    saveFile(session, file, credential, key).savedFid
                }
            }
            val body = buildJsonObject { put("fids", ndStrings(savedFid)) }
            val extra = if (uc) mapOf("entry" to "ft") else mapOf("sys" to "win32", "ve" to "3.23.2")
            val response = http.postJson(endpoint("file/download", extra), body, headers(credential))
            readDownload(response, file, credential, accountResult(response, "获取转存文件下载地址失败"))
        }
    }

    override suspend fun save(session: NetDiskSession, file: NetDiskFile, credential: String): NetDiskSave {
        if (file.isDirectory) throw NetDiskException("is_directory", "请先打开文件夹，再选择文件。")
        requireAccount(credential)
        val key = transferKey(session, file, credential)
        return transferLock.withLock {
            val alreadySaved = transfers[key]?.savedFid?.isNotBlank() == true
            if (!alreadySaved) saveFile(session, file, credential, key)
            NetDiskSave(alreadySaved)
        }
    }

    private suspend fun directDownload(session: NetDiskSession, file: NetDiskFile, credential: String): NetDiskDownload {
        val body = buildJsonObject {
            put("fids", ndStrings(file.id)); put("fids_token", ndStrings(shareFileToken(file)))
            put("pwd_id", session.share.shareId); put("stoken", session.token)
            if (!uc) { put("speedup_session", ""); put("token", "") }
        }
        val requestCookie = cookieFor(session, credential)
        val response = http.postJson(endpoint("file/download", if (uc) mapOf("entry" to "ft") else emptyMap()),
            body, headers(requestCookie))
        if (credential.isBlank()) rememberGuestCookie(session.token, response)
        val root = try {
            accountResult(response, "获取文件下载地址失败")
        } catch (error: NetDiskException) {
            if (error.reason == "provider_error" && response.status in DIRECT_DOWNLOAD_BUSINESS_STATUSES &&
                transferIsRequired(ndMessage(response.json(), ""))) {
                throw NetDiskException("transfer_required", "${platform.label}要求先转存此文件。")
            }
            throw error
        }
        return readDownload(response, file, credential, root, session.token)
    }

    private fun readDownload(
        response: NetDiskResponse, file: NetDiskFile, credential: String, root: JsonObject, guestToken: String = "",
    ): NetDiskDownload {
        val item = root.ndArray("data")?.firstOrNull() as? JsonObject
            ?: throw NetDiskException("invalid_response", "网盘未返回文件下载信息。")
        val url = ndDownloadUrl(item.ndText("download_url"))
        val downloadHeaders = linkedMapOf("User-Agent" to apiAgent, "Referer" to "$origin/")
        val host = url.toHttpUrl().host
        // Guest cookies are narrow, response-bound download credentials. Never
        // attach an entire account cookie to a CDN supplied by a share response.
        val cookie = if (credential.isBlank()) guestCookies[guestToken].orEmpty()
        else if (host == (if (uc) "uc.cn" else "quark.cn") || host.endsWith(if (uc) ".uc.cn" else ".quark.cn"))
            accountDownloadCookie(credential, response) else ""
        if (cookie.isNotBlank()) downloadHeaders["Cookie"] = cookie
        return NetDiskDownload(url, item.ndText("file_name").ifBlank { item.ndText("filename").ifBlank { file.name } },
            file.mimeType, downloadHeaders,
            if (credential.isBlank()) "游客下载可能受网盘大小或频率限制；链接具有时效，请及时下载。" else "链接具有时效，请及时下载。")
    }

    private suspend fun saveFile(
        session: NetDiskSession, file: NetDiskFile, credential: String, key: String,
    ): QuarkUcTransferReceipt {
        val fidToken = shareFileToken(file)
        var receipt = transfers[key] ?: QuarkUcTransferReceipt(directoryName = "Onvyra转存-${UUID.randomUUID()}")
        if (receipt.directoryId.isBlank()) {
            receipt = obtainSaveDirectory(receipt, key, credential)
        }
        if (receipt.taskId.isBlank() && !receipt.copySubmitted) {
            val body = buildJsonObject {
                put("pwd_id", session.share.shareId)
                put("stoken", session.token)
                put("pdir_fid", file.extra.ndText("parent_fid").ifBlank { "0" })
                put("to_pdir_fid", receipt.directoryId)
                put("fid_list", ndStrings(file.id))
                put("fid_token_list", ndStrings(fidToken))
                put("scene", "link")
            }
            receipt = receipt.copy(copySubmitted = true)
            transfers[key] = receipt
            val response = http.postJson(endpoint("share/sharepage/save"), body, headers(credential), followRedirects = false)
            val result = verifySaveResponse(response, "转存分享文件失败") {
                transfers[key] = receipt.copy(copySubmitted = false)
            }
            receipt = receipt.copy(taskId = result.ndObject("data")?.ndText("task_id").orEmpty())
            transfers[key] = receipt
        }
        val savedFid = if (receipt.taskId.isBlank()) {
            findSavedFile(receipt.directoryId, file, credential)
        } else {
            awaitSavedFile(receipt.taskId, credential) ?: findSavedFile(receipt.directoryId, file, credential)
        }
        if (savedFid.isNullOrBlank()) throw NetDiskException("transfer_pending", "${platform.label}还未确认转存结果。")
        return receipt.copy(savedFid = savedFid).also { transfers[key] = it }
    }

    private suspend fun obtainSaveDirectory(
        receipt: QuarkUcTransferReceipt, key: String, credential: String,
    ): QuarkUcTransferReceipt {
        val folderId = if (receipt.directorySubmitted) {
            ownEntries("0", credential).singleOrNull {
                it.isCloudDirectory() && it.cloudName() == receipt.directoryName
            }?.ndText("fid")
        } else {
            transfers[key] = receipt.copy(directorySubmitted = true)
            val response = http.postJson(endpoint("file"), buildJsonObject {
                put("pdir_fid", "0")
                put("file_name", receipt.directoryName)
                put("dir_path", "")
                put("dir_init_lock", false)
            }, headers(credential), followRedirects = false)
            verifySaveResponse(response, "创建 Onvyra 转存目录失败") { transfers[key] = receipt }
                .ndObject("data")?.ndText("fid")
        }
        if (folderId.isNullOrBlank()) throw NetDiskException("transfer_pending", "${platform.label}还未确认转存目录。")
        return receipt.copy(directorySubmitted = true, directoryId = folderId).also { transfers[key] = it }
    }

    private suspend fun awaitSavedFile(taskId: String, credential: String): String? {
        repeat(4) { attempt ->
            if (attempt > 0) delay(800)
            val response = http.get(endpoint("task", mapOf("task_id" to taskId, "retry_index" to "0")), headers(credential))
            val data = accountResult(response, "查询转存任务失败").ndObject("data")
                ?: throw NetDiskException("invalid_response", "${platform.label}未返回转存任务状态。")
            val completed = data.ndLong("finished_at") > 0 ||
                data.ndLong("status") == 2L || data.ndLong("task_status") == 2L
            if (completed) {
                return data.ndObject("save_as")?.ndArray("save_as_top_fids")?.singleOrNull()
                    ?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf(String::isNotBlank)
            }
        }
        return null
    }

    private suspend fun findSavedFile(directoryId: String, file: NetDiskFile, credential: String): String? =
        ownEntries(directoryId, credential).singleOrNull {
            !it.isCloudDirectory() && it.cloudName() == file.name &&
                (file.size <= 0 || it.ndLong("size", it.ndLong("fsize", -1)) == file.size)
        }?.ndText("fid")

    private suspend fun ownEntries(directoryId: String, credential: String): List<JsonObject> {
        val response = http.get(endpoint("file/sort", mapOf(
            "pdir_fid" to directoryId, "_page" to "1", "_size" to "100",
            "_sort" to "updated_at:desc", "_fetch_total" to "1",
        )), headers(credential))
        return accountResult(response, "核对已转存的文件失败").ndObject("data")
            ?.ndArray("list")?.filterIsInstance<JsonObject>()
            ?: throw NetDiskException("invalid_response", "${platform.label}未返回网盘目录。")
    }

    private fun verifySaveResponse(response: NetDiskResponse, fallback: String, onRejected: () -> Unit): JsonObject =
        try {
            accountResult(response, fallback)
        } catch (error: NetDiskException) {
            if (error.reason in DEFINITE_SAVE_REJECTIONS) onRejected()
            throw error
        }

    private fun accountResult(response: NetDiskResponse, fallback: String): JsonObject {
        if (response.status == 401) requireAccount("")
        val root = response.json()
        if (root.ndText("code") in ACCOUNT_ERROR_CODES) requireAccount("")
        return ndCloudResult(response, fallback)
    }

    private fun requireAccount(credential: String) {
        if (credential.isBlank()) throw NetDiskException("auth_required", "请在网盘设置中登录${platform.label}。")
    }

    private fun transferKey(session: NetDiskSession, file: NetDiskFile, credential: String): String {
        val account = MessageDigest.getInstance("SHA-256").digest(credential.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "$account\u0000${session.share.shareId}\u0000${file.id}"
    }

    private fun shareFileToken(file: NetDiskFile): String =
        file.extra.ndText("fid_token").takeIf(String::isNotBlank)
            ?: throw NetDiskException("share_token_expired", "文件分享凭证缺失，请重新读取所在目录。")

    private fun cookieFor(session: NetDiskSession, credential: String): String =
        credential.ifBlank { guestCookies[session.token].orEmpty() }

    private fun rememberGuestCookie(token: String, response: NetDiskResponse) {
        response.headers.values("Set-Cookie").map { it.substringBefore(';').trim() }
            .firstOrNull { it.startsWith("__pugs=") && it.length > 7 }?.let {
                if (guestCookies.size >= 32) guestCookies.clear()
                guestCookies[token] = it
            }
    }

    private fun accountDownloadCookie(current: String, response: NetDiskResponse): String {
        val values = current.split(';').map(String::trim).filter(String::isNotEmpty).associate {
            it.substringBefore('=') to it.substringAfter('=', "")
        }.toMutableMap()
        response.headers.values("Set-Cookie").forEach { value ->
            val entry = value.substringBefore(';').trim()
            values[entry.substringBefore('=')] = entry.substringAfter('=', "")
        }
        return listOf("__pus", "__puus").mapNotNull { name -> values[name]?.let { "$name=$it" } }.joinToString("; ")
    }
}

@Serializable
private data class QuarkUcTransferReceipt(
    val directoryName: String,
    val directorySubmitted: Boolean = false,
    val directoryId: String = "",
    val copySubmitted: Boolean = false,
    val taskId: String = "",
    val savedFid: String = "",
)

private fun JsonObject.isCloudDirectory() = ndFlag("dir") || ndFlag("isdir") || ndLong("file_type") == 0L && ndFlag("is_dir")
private fun JsonObject.cloudName() = ndText("file_name").ifBlank { ndText("fname") }

private val ACCOUNT_ERROR_CODES = setOf("401", "31001", "32001", "41017")
private val DEFINITE_SAVE_REJECTIONS = setOf("auth_required", "rate_limited", "password_required", "share_expired",
    "share_token_expired", "verification_required")
private val DIRECT_DOWNLOAD_BUSINESS_STATUSES = setOf(200, 400, 409, 422)

private fun transferIsRequired(message: String): Boolean {
    val normalized = message.lowercase()
    return listOf("转存后下载", "转存后再下载", "转存后才能下载", "先转存再下载", "先转存再取链",
        "先转存到网盘", "transfer required", "save before downloading").any(normalized::contains)
}
