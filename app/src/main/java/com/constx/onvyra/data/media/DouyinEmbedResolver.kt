package com.constx.onvyra.data.media

import com.constx.onvyra.data.ai.tools.PublicWebNetwork
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup

private const val DOUYIN_IFRAME_ENDPOINT =
    "https://open.douyin.com/api/douyin/v1/video/get_iframe_by_video?video_id="
private const val DOUYIN_EMBED_RESPONSE_LIMIT = 16_384

internal class DouyinPublicVideoUnavailableException : IOException("抖音未开放此视频的嵌入播放")

/** Resolves public videos through Douyin's published, credential-free iframe endpoint. */
internal class DouyinEmbedResolver(private val network: PublicWebNetwork) {
    suspend fun resolve(link: VideoLink): VideoPlaybackSource {
        val video = parseVideoLink(link.url)?.takeIf {
            it.platform == VideoPlatform.DOUYIN && it.videoId != null && it.embedUrl != null
        } ?: throw IOException("抖音分享链接没有返回有效视频编号")
        val endpoint = DOUYIN_IFRAME_ENDPOINT + video.videoId
        val response = withTimeoutOrNull(8_000) { network.read(endpoint) }
            ?: throw IOException("抖音官方播放器查询超时")
        if (response.finalUrl != endpoint || response.status !in 200..299 ||
            response.contentType?.subtype != "json" || response.sourceTruncated ||
            response.bytes.size > DOUYIN_EMBED_RESPONSE_LIMIT
        ) {
            throw IOException("抖音官方播放器暂时无法查询")
        }
        return parseDouyinOfficialEmbed(response.bytes.toString(Charsets.UTF_8), video.embedUrl!!)
    }
}

internal fun parseDouyinOfficialEmbed(response: String, expectedUrl: String): VideoPlaybackSource {
    val root = Json.parseToJsonElement(response) as? JsonObject
        ?: throw IOException("抖音播放器返回了无效数据")
    when ((root["err_no"] as? JsonPrimitive)?.intOrNull) {
        0 -> Unit
        28003004 -> throw DouyinPublicVideoUnavailableException()
        else -> throw IOException("抖音官方播放器暂时无法查询")
    }
    val data = root["data"] as? JsonObject ?: throw IOException("抖音未返回官方播放器")
    val iframe = (data["iframe_code"] as? JsonPrimitive)?.contentOrNull
        ?: throw IOException("抖音未返回官方播放器")
    val player = Jsoup.parseBodyFragment(iframe).select("iframe[src]").singleOrNull()
        ?.takeIf { it.attr("src") == expectedUrl } ?: throw IOException("抖音播放器地址与请求视频不匹配")
    val aspectRatio = douyinAspectRatio(
        (data["video_width"] as? JsonPrimitive)?.longOrNull,
        (data["video_height"] as? JsonPrimitive)?.longOrNull,
    ) ?: douyinAspectRatio(player.attr("width").toLongOrNull(), player.attr("height").toLongOrNull())
    val title = (data["video_title"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(512)
    return VideoPlaybackSource(
        url = expectedUrl, kind = VideoPlaybackKind.EMBEDDED,
        title = title?.takeIf(String::isNotBlank) ?: VideoPlatform.DOUYIN.displayName,
        aspectRatio = aspectRatio,
    )
}

private fun douyinAspectRatio(width: Long?, height: Long?): Float? {
    if (width == null || height == null || width <= 0 || height <= 0) return null
    return (width.toDouble() / height).toFloat()
}

internal fun isOfficialDouyinEmbed(originalUrl: String, source: VideoPlaybackSource): Boolean {
    if (source.kind != VideoPlaybackKind.EMBEDDED || source.audioUrl != null || source.headers.isNotEmpty()) return false
    val original = parseVideoLink(originalUrl)?.takeIf { it.platform == VideoPlatform.DOUYIN } ?: return false
    val embed = parseVideoLink(source.url)?.takeIf { it.platform == VideoPlatform.DOUYIN } ?: return false
    return embed.embedUrl == source.url && (original.videoId == null || original.videoId == embed.videoId)
}
