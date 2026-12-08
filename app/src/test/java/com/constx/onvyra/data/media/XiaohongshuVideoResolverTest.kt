package com.constx.onvyra.data.media

import com.constx.onvyra.data.ai.tools.RawWebPage
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class XiaohongshuVideoResolverTest {
    private val noteId = "674051740000000007027a15"

    @Test fun `signed note addresses and share links stay on platform`() {
        listOf(
            "https://www.xiaohongshu.com/explore/$noteId",
            "https://www.xiaohongshu.com/discovery/item/$noteId",
            "https://www.xiaohongshu.com/user/profile/63439913000000001901f49a/$noteId",
            "https://www.rednote.com/explore/$noteId",
        ).forEach { address ->
            val note = requireNotNull(parseVideoLink("$address?xsec_token=signed%2Bvalue%3D"))
            assertEquals(VideoPlatform.XIAOHONGSHU, note.platform)
            assertEquals(noteId, note.videoId)
            assertEquals("signed+value=", note.url.toHttpUrl().queryParameter("xsec_token"))
            assertNull(note.embedUrl)
        }
        val share = requireNotNull(parseVideoLink("http://xhslink.com/a/ABcd123456"))
        assertEquals(VideoPlatform.XIAOHONGSHU, share.platform)
        assertNull(share.videoId)
        assertEquals(VideoPlatform.XIAOHONGSHU, parseVideoLink("https://xhslink.cn/o/ABcd-123_4")?.platform)
        assertNull(parseVideoLink("https://www.xiaohongshu.com.evil.test/explore/$noteId"))
        assertNull(parseVideoLink("https://www.xiaohongshu.com/user/profile/63439913000000001901f49a"))
    }

    @Test fun `public original key resolves even when other state is JavaScript undefined`() {
        val video = parseXiaohongshuVideoCandidates(page("spectrum/0123abcdefgh"), noteId).single()
        assertEquals("https://sns-video-bd.xhscdn.com/spectrum/0123abcdefgh", video.url)
        assertEquals("This undefined {title} stays intact", video.title)
    }

    @Test fun `mobile share state provides the original stream for the exact note`() {
        val body = """
            <script>window.__INITIAL_STATE__ = {
              "noteData": {"data": {"noteData": {
                "noteId": "$noteId",
                "type": "video",
                "title": "移动分享笔记",
                "video": {
                  "consumer": {"originVideoKey":"video123"},
                  "media":{"stream":{
                    "h264":[{"masterUrl":"https://sns-video-v4.xhscdn.com/stream/110/259/video_259.mp4"}],
                    "h265":[{"masterUrl":"https://sns-video-v4.xhscdn.com/stream/110/537/video_537.mp4"}]
                  }}
                }
              }}}
            }</script>
        """.trimIndent()
        val video = parseXiaohongshuVideoCandidates(body, noteId).single()
        assertEquals("https://sns-video-bd.xhscdn.com/video123", video.url)
        assertEquals("移动分享笔记", video.title)
        assertNull(video.playbackHeaders("https://www.rednote.com/")["Referer"])
        assertThrows(XiaohongshuVideoUnavailableException::class.java) {
            parseXiaohongshuVideoCandidates(body, "000000000000000000000000")
        }
    }

    @Test fun `other transcodes and unsafe keys do not stand in for the original`() {
        listOf(null, "../private", "a//b", "https://example.test/video.mp4", "a/watermark.mp4").forEach { key ->
            assertThrows(XiaohongshuVideoUnavailableException::class.java) {
                parseXiaohongshuVideoCandidates(page(key), noteId)
            }
        }
        assertThrows(XiaohongshuVideoUnavailableException::class.java) {
            parseXiaohongshuVideoCandidates(page("spectrum/0123abcdefgh"), "000000000000000000000000")
        }
    }

    @Test fun `recognized playback fallback preserves signed master and backup and excludes share tier`() {
        val streams = """
            {"h264":[
                {"videoCodec":"h264","width":720,"height":1280,
                    "masterUrl":"http://sns-video-v6.xhscdn.com/stream/79/110/258/video_258.mp4?sign=A%2BB&t=456",
                    "backupUrls":["https://sns-video-hw.xhscdn.com/stream/110/258/video_258.mp4?sign=F&t=456"]},
                {"hasWatermark":true,"masterUrl":"https://sns-video-v6.xhscdn.com/stream/110/258/water_258.mp4"},
                {"hasWatermark":false,"masterUrl":"https://sns-video-v6.xhscdn.com/stream/110/259/video_259.mp4"}
            ]}
        """.trimIndent()
        val sources = parseXiaohongshuVideoCandidates(page(null, streams), noteId)
        assertEquals(2, sources.size)
        assertEquals("https://sns-video-v6.xhscdn.com/stream/79/110/258/video_258.mp4?sign=A%2BB&t=456", sources[0].url)
        assertEquals("https://sns-video-hw.xhscdn.com/stream/110/258/video_258.mp4?sign=F&t=456", sources[1].url)
        assertEquals(720f / 1280f, requireNotNull(sources[0].aspectRatio), 0.001f)
        assertEquals("https://www.rednote.com/", sources[0].playbackHeaders("https://www.rednote.com/")["Referer"])
    }

    @Test fun `HTML share pointer preserves the note token and refuses ambiguous targets`() {
        val target = "https://www.xiaohongshu.com/discovery/item/$noteId?xsec_token=ABC%2Bdef%3D&amp;xsec_source=app_share"
        fun sharePage(html: String) = RawWebPage(
            status = 200, contentType = null, location = null, bytes = html.toByteArray(),
            finalUrl = "https://xhslink.cn/o/ABCDE1234",
        )
        val valid = sharePage("""<a href="$target">Found</a>""")
        assertEquals("ABC+def=", xiaohongshuShareDestination(valid)?.queryParameter("xsec_token"))
        val other = "https://www.rednote.com/explore/000000000000000000000000"
        assertNull(xiaohongshuShareDestination(sharePage("""<a href="$target">A</a><a href="$other">B</a>""")))
        assertNull(xiaohongshuShareDestination(valid.copy(finalUrl = "https://www.xiaohongshu.com/explore/$noteId")))
    }

    private fun page(originalKey: String?, streams: String = """
        {"h264":[{"masterUrl":"https://sns-video-bd.xhscdn.com/spectrum/transcoded"}]}
    """.trimIndent()): String {
        val consumer = if (originalKey == null) "{}" else """{"originVideoKey":"$originalKey"}"""
        return """
            <script>window.__INITIAL_STATE__ = {
              "badges": undefined,
              "note": {"noteDetailMap": {"$noteId": {"note": {
                "title": "This undefined {title} stays intact",
                "video": {
                  "consumer": $consumer,
                  "media": {"stream": $streams}
                }
              }}}}
            }; console.log("assigned")</script>
        """.trimIndent()
    }
}
