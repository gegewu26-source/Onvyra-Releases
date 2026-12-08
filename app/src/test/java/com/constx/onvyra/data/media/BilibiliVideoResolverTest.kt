package com.constx.onvyra.data.media

import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliVideoResolverTest {
    @Test
    fun `canonical page supports legacy ids and defaults to the first part`() {
        val legacy = parseVideoLink("https://m.bilibili.com/video/av8903802/?share_source=weixin")!!
        assertEquals(
            "https://www.bilibili.com/video/av8903802?p=1",
            bilibiliPublicVideoPage(legacy).toString(),
        )
    }

    @Test
    fun `public player metadata keeps both tracks and prefers compatible AVC video`() {
        val playback = parseBilibiliPublicPlayback(playerPage)

        assertEquals("B 站视频", playback.title)
        assertEquals(15.5, playback.durationSeconds!!, .001)
        assertEquals(16f / 9f, playback.video.first().aspectRatio!!, .001f)
        assertEquals(listOf(primaryVideo, backupVideo), playback.video.first().urls)
        assertEquals(listOf(primaryAudio), playback.audio.single().urls)
    }

    @Test
    fun `native source checks both tracks and uses a working backup for the selected part`() = runBlocking {
        val probes = ConcurrentLinkedQueue<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            probes.add(url)
            if (url != pageUrl && request.url.host != "api.bilibili.com") {
                assertEquals(pageUrl, request.header("Referer"))
                assertEquals("bytes=0-15", request.header("Range"))
            }
            val (status, mime, body) = when (url) {
                partListUrl -> Triple(404, "application/json", """{"code":-404}""")
                pageUrl -> Triple(200, "text/html", playerPage)
                primaryVideo -> Triple(403, "text/html", "")
                backupVideo -> Triple(206, "video/mp4", "")
                primaryAudio -> Triple(206, "audio/mp4", "")
                else -> error("Unexpected request to $url")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("fixture").header("Content-Type", mime)
                .body(body.toResponseBody(mime.toMediaType())).build()
        }.build()

        val source = BilibiliVideoResolver(client).resolve(
            parseVideoLink("$pageUrl&share_source=fixture")!!,
        )
        assertEquals(VideoPlaybackKind.DIRECT, source.kind)
        assertEquals(backupVideo, source.url)
        assertEquals(primaryAudio, source.audioUrl)
        assertTrue(probes.contains(primaryVideo))
        assertFalse(probes.any { it.endsWith("/hevc") })
    }

    @Test
    fun `uses requested partition CID for a complete progressive stream`() = runBlocking {
        val requests = ConcurrentLinkedQueue<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            requests.add(url)
            val (mime, body) = when (url) {
                partListUrl -> "application/json" to """
                    {"code":0,"data":[{"page":1,"cid":1001},{"page":2,"cid":1002,"part":"第二段","duration":16}]}
                """.trimIndent()
                "https://api.bilibili.com/x/player/playurl?bvid=BV1bK411W797&cid=1002&fnval=1&qn=64" ->
                    "application/json" to """
                        {"code":0,"data":{"format":"mp4720","timelength":16085,
                         "durl":[{"url":"$progressiveVideo","length":16085} ]}}
                    """.trimIndent()
                progressiveVideo -> "video/mp4" to ""
                else -> error("Unexpected request to $url")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (url == progressiveVideo) 206 else 200).message("fixture")
                .header("Content-Type", mime).body(body.toResponseBody(mime.toMediaType())).build()
        }.build()

        val source = BilibiliVideoResolver(client).resolve(parseVideoLink(pageUrl)!!)
        assertEquals(progressiveVideo, source.url)
        assertEquals(null, source.audioUrl)
        assertEquals("第二段", source.title)
        assertEquals(16.085, source.durationSeconds!!, .001)
        assertFalse(requests.contains(pageUrl))
    }

    @Test
    fun `protected previews are not accepted as a full video`() {
        val preview = playerPage.replace("\"timelength\":15500", "\"is_preview\":1,\"timelength\":15500")
        assertTrue(runCatching { parseBilibiliPublicPlayback(preview) }.exceptionOrNull() is IOException)
    }
}

private const val partListUrl = "https://api.bilibili.com/x/player/pagelist?bvid=BV1bK411W797"
private const val progressiveVideo = "https://u.bilivideo.com/complete.mp4"
private const val pageUrl = "https://www.bilibili.com/video/BV1bK411W797?p=2"
private const val primaryVideo = "https://u.bilivideo.com/avc"
private const val backupVideo = "https://upos-hz-mirrorakam.akamaized.net/avc"
private const val primaryAudio = "https://a.bilivideo.com/aac"
private val playerPage = """
    <meta property="og:title" content="B 站视频">
    <script>window.__playinfo__ = {
        "code":0,"data":{"timelength":15500,"dash":{
            "video":[
                {"baseUrl":"https://u.bilivideo.com/hevc","mimeType":"video/mp4","codecs":"hev1.1",
                 "height":1080,"width":1920,"bandwidth":2000000},
                {"base_url":"$primaryVideo","backup_url":["https://u.bilivideo.com.evil.test/spoof","$backupVideo"],
                 "mime_type":"video/mp4","codecs":"avc1.1","height":720,"width":1280,"bandwidth":1000000}],
            "audio":[{"baseUrl":"$primaryAudio","codecs":"mp4a.40.2","bandwidth":128000}]
        }}
    };</script>
""".trimIndent()
