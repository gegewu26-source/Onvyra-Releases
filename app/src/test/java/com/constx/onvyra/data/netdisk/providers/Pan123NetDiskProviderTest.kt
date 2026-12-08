package com.constx.onvyra.data.netdisk.providers

import com.constx.onvyra.data.netdisk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class Pan123NetDiskProviderTest {
    @Test fun saveCloudFileWithoutTakingDownloadLinkAndReuseItForLaterDownload() = runBlocking {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            requests += path
            assertEquals("Bearer fake-account", request.header("Authorization"))
            val json = when (path) {
                "/b/api/restful/goapi/v1/file/copy/save" -> {
                    assertEquals("12345.mshare.123pan.cn", request.url.host)
                    """{"code":0,"data":{"taskID":12}}"""
                }
                "/b/api/restful/goapi/v1/file/copy/save/get" -> """{"code":0,"data":{"state":"success","newFileId":84}}"""
                "/b/api/share/download/info" -> """{"code":9,"message":"请转存后下载"}"""
                "/api/file/download_info" -> """{"code":0,"data":{"DownloadUrl":"https://cdn.example.test/file"}}"""
                else -> error("Unexpected request $path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody()).build()
        }.build()
        val provider = Pan123NetDiskProvider(NetDiskHttp(client))
        val session = NetDiskSession(NetDiskShare(NetDiskPlatform.PAN123, "https://www.123pan.cn/s/fixture-key", "fixture-key"))
        val file = NetDiskFile("42", "fixture.dat", size = 1024, extra = buildJsonObject {
            put("s3_key_flag", "12345-0"); put("etag", "fixture-hash")
        })
        assertFalse(provider.save(session, file, "fake-account").alreadySaved)
        assertTrue(provider.save(session, file, "fake-account").alreadySaved)
        assertEquals(listOf("/b/api/restful/goapi/v1/file/copy/save", "/b/api/restful/goapi/v1/file/copy/save/get"), requests)
        assertEquals("https://cdn.example.test/file", provider.resolve(session, file, "fake-account").url)
        assertEquals(listOf("/b/api/share/download/info", "/api/file/download_info"), requests.takeLast(2))
        assertEquals(4, requests.size)
    }

    @Test fun anActual5112AccessRequirementAsksForLoginWithoutBlindHostRetries() = runBlocking {
        var requests = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            assertEquals("/b/api/share/download/info", chain.request().url.encodedPath)
            assertNull(chain.request().header("Authorization"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"code":5112,"message":"您需要注册登录或付费后下载"}""".toResponseBody()).build()
        }.build()
        val provider = Pan123NetDiskProvider(NetDiskHttp(client))
        val session = NetDiskSession(NetDiskShare(NetDiskPlatform.PAN123, "https://www.123pan.cn/s/fixture-key", "fixture-key"))
        val file = NetDiskFile("42", "fixture.dat", size = 1024, extra = buildJsonObject {
            put("s3_key_flag", "fixture-node"); put("etag", "fixture-hash")
        })
        try {
            provider.resolve(session, file, "")
            fail("An account requirement is not a successful download")
        } catch (error: NetDiskException) {
            assertEquals("auth_required", error.reason)
            assertTrue(error.message.contains("登录"))
            assertTrue(error.message.contains("付费"))
        }
        assertEquals("An explicit access denial must not cause blind alternate-host retries", 1, requests)
    }
}
