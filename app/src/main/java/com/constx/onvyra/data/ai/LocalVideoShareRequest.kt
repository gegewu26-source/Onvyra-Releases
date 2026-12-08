package com.constx.onvyra.data.ai

import com.constx.onvyra.data.media.VideoLink
import com.constx.onvyra.data.media.VideoPlatform
import com.constx.onvyra.data.media.douyinPlayletId
import com.constx.onvyra.data.media.extractVideoLinks
import com.constx.onvyra.data.media.parseVideoLink
import com.constx.onvyra.data.media.parseVideoPreviewPayload
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val LOCAL_VIDEO_REPLY = "onvyra_local_video_reply"
private const val LEGACY_LOCAL_XIAOHONGSHU_REPLY = "onvyra_local_xiaohongshu_reply"
private val sharedWebAddress = Regex("""https?(?:\\)?://[^\s<>"'\x60，。！？；、【】《》「」『』]+""", RegexOption.IGNORE_CASE)
private val xiaohongshuShareFooter = Regex(
    """(?:复制这段文字[，,]\s*打开|复制后打开)\s*[【〖]小红书[】〗]\s*(?:一键直达|查看)笔记[。！!]?""",
)
private const val DOUYIN_SHARE_TOKEN = """(?:[A-Za-z0-9]{1,12}:/|[A-Za-z0-9._-]{1,24}@[A-Za-z0-9._-]{1,24}|:[0-9]{1,2}(?:am|pm)|[0-9]{1,2}/[0-9]{1,2})"""
private val douyinShareIntroduction = Regex(
    """(?:\d{1,2}\.\d{1,2}\s+)?(?:$DOUYIN_SHARE_TOKEN\s+){0,4}复制打开抖音[，,]\s*看看(?:[【〖][^\r\n]+[】〗][^\r\n]*|这条视频[！!。]?)""",
)
private val douyinShareSignature = Regex("""$DOUYIN_SHARE_TOKEN(?:\s+$DOUYIN_SHARE_TOKEN){0,3}""")
private val douyinShareFooter = Regex("""复制此链接[，,]\s*打开抖音搜索[，,]\s*直接观看视频[！!。]?""")
private val douyinSeriesCue = Regex("短剧|合集")
private val douyinSeriesShareCue = Regex("短剧|合集|[红紅]果")
private val playbackCommand = Regex(
    """(?:请(?:帮我)?|帮我)?\s*(本地|直接)?\s*(?:解析|播放|打开|观看)\s*(?:(?:一下|下)\s*)?(?:这(?:个|条|部)\s*)?(抖音|小红书)?的?\s*(?:(?:短剧|视频)?合集|短剧|视频)?\s*(?:链接)?\s*[：:]?""",
)
private val playbackCommandEnding = Regex("""[。！!]?""")

/** Recognize explicit playback and the platforms' original share formats without claiming other chat requests. */
internal fun localVideoShareRequest(message: UIMessage?): VideoLink? {
    if (message == null || message.role != MessageRole.USER || message.isSynthetic || message.subagentRequested == true) return null
    val text = (message.parts.singleOrNull() as? UIMessagePart.Text)?.text?.trim() ?: return null
    if (text.length !in 1..4_096) return null
    val match = sharedWebAddress.findAll(text).singleOrNull() ?: return null
    val link = extractVideoLinks(text).singleOrNull() ?: return null
    if (link.platform !in setOf(VideoPlatform.XIAOHONGSHU, VideoPlatform.DOUYIN)) return null
    if (parseVideoLink(match.value.replace("\\:", ":"))?.url != link.url) return null

    val introduction = text.substring(0, match.range.first).trim()
    val ending = text.substring(match.range.last + 1).trim()
    val douyinDirectory = link.platform == VideoPlatform.DOUYIN &&
        link.url.toHttpUrlOrNull()?.let(::douyinPlayletId) != null
    if (introduction.isEmpty() && ending.isEmpty()) {
        return link.takeIf { it.platform == VideoPlatform.XIAOHONGSHU || douyinDirectory }
    }
    val command = playbackCommand.matchEntire(introduction)
    val requestedPlatform = command?.groupValues?.get(2)
    if ((requestedPlatform == "" || requestedPlatform == link.platform.displayName) &&
        playbackCommandEnding.matches(ending)
    ) {
        val explicitLocal = command?.groupValues?.get(1)?.isNotEmpty() == true
        return link.takeIf {
            if (it.platform == VideoPlatform.DOUYIN) {
                douyinDirectory || explicitLocal || douyinSeriesCue.containsMatchIn(introduction)
            } else !explicitLocal
        }
    }

    val nativeShare = when (link.platform) {
        VideoPlatform.XIAOHONGSHU -> introduction.none { it == '\n' || it == '\r' } &&
            xiaohongshuShareFooter.matches(ending)
        VideoPlatform.DOUYIN -> (
            (douyinDirectory || douyinSeriesShareCue.containsMatchIn(introduction)) &&
                douyinShareIntroduction.matches(introduction) && (ending.isEmpty() || douyinShareSignature.matches(ending))
        ) || (douyinDirectory && introduction.isEmpty() && douyinShareFooter.matches(ending))
        else -> false
    }
    return link.takeIf { nativeShare }
}

/** Store the playback card locally, keeping future provider history ordinary assistant text. */
internal suspend fun resolveLocalVideoShare(tool: Tool, arguments: JsonObject, platform: VideoPlatform): UIMessagePart.Text {
    val output = try {
        (tool.execute(arguments).singleOrNull() as? UIMessagePart.Text)?.text
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    val ready = output?.takeIf { parseVideoPreviewPayload(it) != null }
    val text = if (ready != null) "已解析${platform.displayName}视频。" else {
        val publicErrorCodes = when (platform) {
            VideoPlatform.DOUYIN -> setOf("douyin_video_unavailable", "douyin_series_unavailable", "douyin_stream_unavailable")
            VideoPlatform.XIAOHONGSHU -> setOf("xiaohongshu_video_unavailable")
            else -> emptySet()
        }
        val error = output?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        val message = error?.takeIf { (it["error_code"] as? JsonPrimitive)?.contentOrNull in publicErrorCodes }
            ?.get("error") as? JsonPrimitive
        message?.contentOrNull?.takeIf { it.length in 1..120 } ?: "暂时没能解析这条${platform.displayName}视频。"
    }
    return UIMessagePart.Text(text, buildJsonObject { put(LOCAL_VIDEO_REPLY, ready.orEmpty()) })
}

internal fun UIMessagePart.Text.localVideoPreview(): String? =
    ((metadata?.get(LOCAL_VIDEO_REPLY) ?: metadata?.get(LEGACY_LOCAL_XIAOHONGSHU_REPLY)) as? JsonPrimitive)
        ?.contentOrNull?.takeIf(String::isNotEmpty)

internal fun UIMessage.isLocalVideoReply(): Boolean =
    role == MessageRole.ASSISTANT && parts.singleOrNull()?.metadata?.let {
        LOCAL_VIDEO_REPLY in it || LEGACY_LOCAL_XIAOHONGSHU_REPLY in it
    } == true
