package com.constx.onvyra.data.ai

import com.constx.onvyra.data.ai.tools.createVideoResolveTool
import com.constx.onvyra.data.ai.tools.findResolvedVideoPreview
import com.constx.onvyra.data.media.VideoPlatform
import com.constx.onvyra.data.media.VideoPlaybackKind
import com.constx.onvyra.data.media.VideoPlaybackSource
import com.constx.onvyra.data.media.VideoSeries
import com.constx.onvyra.data.media.VideoSeriesEpisode
import com.constx.onvyra.data.media.XiaohongshuVideoUnavailableException
import com.constx.onvyra.data.media.parseVideoPreviewPayload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVideoShareRequestTest {
    private val xiaohongshuUrl = "https://xhslink.cn/o/7m7ELcluwpC"
    private val douyinUrl = "https://v.douyin.com/S4vF0fDrJfw/"

    @Test fun acceptsBareLinksAndCompleteXiaohongshuCopiedShareText() {
        assertEquals(xiaohongshuUrl, localVideoShareRequest(UIMessage.user(xiaohongshuUrl))?.url)
        val copied = "GPT太快了......建模速度太快了 GPT自己设计方案，设... $xiaohongshuUrl \n复制这段文字，打开【小红书】一键直达笔记。"
        assertEquals(xiaohongshuUrl, localVideoShareRequest(UIMessage.user(copied))?.url)
    }

    @Test fun acceptsDouyinDramaShareTextAndPlaybackCommands() {
        val copied = """0.53 复制打开抖音，看看【红果-悸动剧场的作品】花轿一掀，侯府天翻地覆 # 一航# 黎晟萱 # 抖... https\://v.douyin.com/S4vF0fDrJfw/ vFh:/ h@B.Ty :0pm 03/05"""
        listOf(
            copied,
            "请帮我播放这个抖音短剧：$douyinUrl",
            "播放抖音的短剧链接 $douyinUrl",
            "请帮我本地解析抖音视频 $douyinUrl",
            "直接播放 $douyinUrl",
        ).forEach { text ->
            val request = localVideoShareRequest(UIMessage.user(text))
            assertEquals(text, douyinUrl, request?.url)
            assertEquals(text, VideoPlatform.DOUYIN, request?.platform)
        }
        listOf("www.iesdouyin.com", "www.douyin.com").forEach { host ->
            val directory = "https://$host/share/playlet/detail/1234567890"
            assertEquals(directory, localVideoShareRequest(UIMessage.user(directory))?.url)
            assertEquals(directory, localVideoShareRequest(UIMessage.user("解析一下这个抖音短剧合集 $directory"))?.url)
        }
    }

    @Test fun ordinaryDouyinSharesKeepTheNormalChatRoute() {
        val video = "https://www.douyin.com/video/7645663558092508466"
        listOf(
            video,
            douyinUrl,
            "打开这个抖音视频：$video",
            "0.53 复制打开抖音，看看【周末散步的作品】傍晚的街道 $douyinUrl vFh:/ h@B.Ty :0pm 03/05",
            "$douyinUrl 复制此链接，打开抖音搜索，直接观看视频！",
        ).forEach { assertNull(it, localVideoShareRequest(UIMessage.user(it))) }
    }

    @Test fun preservesNormalChatIntent() {
        listOf(
            "总结这篇笔记 $xiaohongshuUrl",
            "$xiaohongshuUrl 请帮我分析",
            "$xiaohongshuUrl\n复制这段文字，打开【小红书】一键直达笔记。\n然后保存",
            "请先分析内容\n标题 $xiaohongshuUrl\n复制这段文字，打开【小红书】一键直达笔记。",
            "另外一个地址 https://example.com $xiaohongshuUrl",
            "https://v.douyin.com.evil.example/S4vF0fDrJfw/",
            "总结这个抖音短剧 $douyinUrl",
            "播放这个小红书视频 $douyinUrl",
            "解析 $douyinUrl 后帮我找同类短剧",
            "复制打开抖音，看看【标题】 $douyinUrl 然后保存",
            "解析 $douyinUrl https://example.com",
            "https://b23.tv/5wCwSqE",
        ).forEach { assertNull(it, localVideoShareRequest(UIMessage.user(it))) }
        assertNull(localVideoShareRequest(UIMessage.user("播放抖音短剧 $douyinUrl").copy(subagentRequested = true)))
    }

    @Test fun successfulAndFailedLocalRepliesRemainOrdinaryAssistantText() = runBlocking {
        val arguments = buildJsonObject { put("url", xiaohongshuUrl) }
        val success = resolveLocalVideoShare(createVideoResolveTool { input ->
            assertEquals(xiaohongshuUrl, input)
            VideoPlaybackSource("https://sns-video-bd.xhscdn.com/fixture", VideoPlaybackKind.DIRECT)
        }, arguments, VideoPlatform.XIAOHONGSHU)
        assertEquals(xiaohongshuUrl, parseVideoPreviewPayload(requireNotNull(success.localVideoPreview()))?.originalUrl)
        assertFalse(success.text.contains("video_preview"))
        assertTrue(UIMessage.assistant("").copy(parts = listOf(success)).isLocalVideoReply())
        val failed = resolveLocalVideoShare(createVideoResolveTool {
            throw XiaohongshuVideoUnavailableException("小红书未返回播放数据。")
        }, arguments, VideoPlatform.XIAOHONGSHU)
        assertEquals("小红书未返回播放数据。", failed.text)
        assertNull(failed.localVideoPreview())
        assertTrue(UIMessage.assistant("").copy(parts = listOf(failed)).isLocalVideoReply())
    }

    @Test fun localDouyinReplyPreservesEpisodeSelection() = runBlocking {
        val directory = "https://www.iesdouyin.com/share/playlet/detail/1234567890"
        val series = VideoSeries("1234567890", "短剧", 1, listOf(
            VideoSeriesEpisode(1, "https://www.douyin.com/video/1234567891"),
            VideoSeriesEpisode(2, "https://www.douyin.com/video/1234567892"),
        ), directory)
        val reply = resolveLocalVideoShare(createVideoResolveTool { url ->
            assertEquals(douyinUrl, url)
            VideoPlaybackSource("https://cdn.example/video.mp4", VideoPlaybackKind.DIRECT, series = series)
        }, buildJsonObject { put("url", douyinUrl) }, VideoPlatform.DOUYIN)
        val preview = parseVideoPreviewPayload(requireNotNull(reply.localVideoPreview()))
        assertEquals(series, findResolvedVideoPreview(requireNotNull(preview).playbackId)?.series)
        assertEquals("已解析抖音视频。", reply.text)
    }

    @Test fun readsPreviouslySavedXiaohongshuMetadata() {
        val part = UIMessagePart.Text("已解析小红书视频。", buildJsonObject {
            put("onvyra_local_xiaohongshu_reply", "saved")
        })
        assertEquals("saved", part.localVideoPreview())
        assertTrue(UIMessage.assistant("").copy(parts = listOf(part)).isLocalVideoReply())
    }
}
