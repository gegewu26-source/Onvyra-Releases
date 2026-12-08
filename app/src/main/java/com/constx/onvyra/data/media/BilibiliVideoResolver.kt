package com.constx.onvyra.data.media

import com.constx.onvyra.data.ai.tools.PublicWebNetwork
import com.constx.onvyra.security.PrivateMediaAccessDeniedException
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup

private const val BILIBILI_ORIGIN = "https://www.bilibili.com"
private val bilibiliPlayerApi = "https://api.bilibili.com/x/player/".toHttpUrl()
private const val BILIBILI_WEB_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
private val playInfoAssignment = Regex("""^\s*window\.__playinfo__\s*=\s*""")
private val publicVideoId = Regex("""(?:BV[A-Za-z0-9]{10}|av[0-9]{1,20})""")

/** Reads the public web player's own streams, then checks CDN availability before native playback. */
internal class BilibiliVideoResolver(client: OkHttpClient) {
    private val web = PublicWebNetwork(client.newBuilder().addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder()
            .header("User-Agent", BILIBILI_WEB_USER_AGENT)
            .header("Referer", "$BILIBILI_ORIGIN/")
            .build())
    }.build())
    private val links = VideoLinkResolver(client)

    suspend fun resolve(link: VideoLink): VideoPlaybackSource {
        val page = bilibiliPublicVideoPage(link)
            ?: throw IOException("需要包含视频编号的 B 站链接。")
        val headers = mapOf(
            "User-Agent" to BILIBILI_WEB_USER_AGENT,
            "Referer" to page.toString(),
            "Origin" to BILIBILI_ORIGIN,
        )
        // A complete progressive MP4 uses a single Android data source and avoids a
        // second CDN startup and synchronizing separate media periods on the phone.
        val progressive = withTimeoutOrNull(8_000) {
            try {
                resolveProgressive(page, headers)
            } catch (denied: PrivateMediaAccessDeniedException) {
                throw denied
            } catch (_: IOException) {
                null
            }
        }
        if (progressive != null) return progressive
        return withTimeoutOrNull(17_000) {
            val response = web.read(page.toString()) { destination ->
                destination.isHttps && destination.port == 443 && destination.host in setOf("www.bilibili.com", "bilibili.com")
            }
            if (response.status !in 200..299) throw IOException("B 站视频页面暂时不可用（HTTP ${response.status}）。")
            val finalPage = response.finalUrl.toHttpUrlOrNull()?.takeIf { url ->
                bilibiliPublicVideoPage(parseVideoLink(url.toString()) ?: return@takeIf false)?.encodedPath == page.encodedPath &&
                    (url.queryParameter("p") ?: "1") == page.queryParameter("p")
            } ?: throw IOException("B 站未返回所选视频分 P。")
            val playback = parseBilibiliPublicPlayback(response.bytes.toString(Charsets.UTF_8))
            val playbackHeaders = headers + ("Referer" to finalPage.toString())
            val tracks = coroutineScope {
                val video = async { findBilibiliTrack(playback.video, playbackHeaders) }
                val audio = async { findBilibiliTrack(playback.audio, playbackHeaders, audio = true) }
                video.await() to audio.await()
            }
            val (video, audio) = tracks
            if (video != null && (playback.audio.isEmpty() || audio != null)) {
                return@withTimeoutOrNull video.first.copy(
                    audioUrl = audio?.first?.url,
                    title = playback.title,
                    durationSeconds = playback.durationSeconds,
                    aspectRatio = video.second.aspectRatio,
                )
            }
            val combined = findBilibiliTrack(playback.combined, playbackHeaders)?.first
                ?: throw IOException("B 站未返回可用的画面和音轨。")
            combined.copy(title = playback.title, durationSeconds = playback.durationSeconds)
        } ?: throw IOException("B 站原始视频流验证超时。")
    }

    private suspend fun resolveProgressive(page: HttpUrl, headers: Map<String, String>): VideoPlaybackSource? {
        val id = page.pathSegments.last()
        val selector = if (id.startsWith("av")) "aid" to id.substring(2) else "bvid" to id
        val partNumber = page.queryParameter("p")?.toIntOrNull() ?: return null
        val listUrl = bilibiliPlayerApi.newBuilder().addPathSegment("pagelist")
            .addQueryParameter(selector.first, selector.second).build()
        val part = readPlayerJson(listUrl)?.objects("data")
            ?.singleOrNull { it.text("page")?.toIntOrNull() == partNumber } ?: return null
        val cid = part.text("cid")?.takeIf { it.length in 1..20 && it.all(Char::isDigit) } ?: return null
        val streamUrl = bilibiliPlayerApi.newBuilder().addPathSegment("playurl")
            .addQueryParameter(selector.first, selector.second)
            .addQueryParameter("cid", cid)
            .addQueryParameter("fnval", "1")
            .addQueryParameter("qn", "64")
            .build()
        val data = readPlayerJson(streamUrl)?.objectValue("data") ?: return null
        val segment = data.objects("durl").singleOrNull() ?: return null
        val durationMs = data.number("timelength")
        val segmentMs = segment.number("length")
        val partMs = part.number("duration") * 1000
        if (!data.isCompletePlayback() || data.text("format")?.startsWith("mp4") != true ||
            !durationMs.isFinite() || durationMs <= 0 || segmentMs < durationMs - 1000 ||
            partMs > 0 && durationMs < partMs - 2000
        ) return null
        val track = segment.bilibiliTrack(includeAspectRatio = false) ?: return null
        val media = findBilibiliTrack(listOf(track), headers)?.first ?: return null
        if (media.mimeType != "video/mp4") return null
        return media.copy(
            title = part.text("part")?.trim()?.take(512)?.takeIf(String::isNotEmpty),
            durationSeconds = durationMs / 1000,
        )
    }

    private suspend fun readPlayerJson(url: HttpUrl): JsonObject? {
        val response = web.read(url.toString()) { it == url }
        if (response.status !in 200..299 || response.sourceTruncated) return null
        return runCatching { Json.parseToJsonElement(response.bytes.toString(Charsets.UTF_8)) as? JsonObject }
            .getOrNull()?.takeIf { it.text("code") == "0" }
    }

    suspend fun verifyExtracted(source: VideoPlaybackSource): VideoPlaybackSource = coroutineScope {
        val video = async {
            links.verifyDirectMediaUrl(source.url, source.headers, allowedUrl = ::isBilibiliPlaybackCdn)
        }
        val audio = source.audioUrl?.let { url ->
            async {
                links.verifyDirectMediaUrl(url, source.headers, allowAudio = true, allowedUrl = ::isBilibiliPlaybackCdn)
            }
        }
        val verified = video.await()
        source.copy(url = verified.url, mimeType = verified.mimeType, audioUrl = audio?.await()?.url)
    }

    private suspend fun findBilibiliTrack(
        candidates: List<BilibiliTrack>,
        headers: Map<String, String>,
        audio: Boolean = false,
    ): Pair<VideoPlaybackSource, BilibiliTrack>? {
        val attempted = mutableSetOf<String>()
        for (track in candidates.take(4)) {
            for (candidate in track.urls.take(3)) {
                if (!attempted.add(candidate)) continue
                val verified = try {
                    withTimeoutOrNull(3_500) {
                        links.verifyDirectMediaUrl(candidate, headers, allowAudio = audio, allowedUrl = ::isBilibiliPlaybackCdn)
                    }
                } catch (denied: PrivateMediaAccessDeniedException) {
                    throw denied
                } catch (_: IOException) {
                    null
                }
                if (verified != null) return verified to track
            }
        }
        return null
    }
}

internal fun bilibiliPublicVideoPage(link: VideoLink): HttpUrl? {
    val parsed = parseVideoLink(link.url)?.takeIf { it.platform == VideoPlatform.BILIBILI } ?: return null
    val id = parsed.videoId?.takeIf(publicVideoId::matches) ?: return null
    val selectedPart = parsed.url.toHttpUrlOrNull()?.queryParameter("p")
        ?.toIntOrNull()?.takeIf { it > 0 } ?: 1
    return BILIBILI_ORIGIN.toHttpUrl().newBuilder().addPathSegments("video/$id")
        .addQueryParameter("p", selectedPart.toString()).build()
}

internal data class BilibiliTrack(val urls: List<String>, val aspectRatio: Float? = null)

internal data class BilibiliPublicPlayback(
    val title: String?,
    val durationSeconds: Double?,
    val video: List<BilibiliTrack>,
    val audio: List<BilibiliTrack>,
    val combined: List<BilibiliTrack>,
)

internal fun parseBilibiliPublicPlayback(html: String): BilibiliPublicPlayback {
    val document = Jsoup.parse(html)
    val response = document.getElementsByTag("script").firstNotNullOfOrNull { script ->
        val scriptText = script.data()
        val assignment = playInfoAssignment.find(scriptText) ?: return@firstNotNullOfOrNull null
        val playInfo = scriptText.substring(assignment.range.last + 1).trim().trimEnd(';')
        runCatching { Json.parseToJsonElement(playInfo) as? JsonObject }.getOrNull()
    }
    val data = response?.objectValue("data")
    if (response?.text("code") != "0" || data == null || !data.isCompletePlayback()) {
        throw IOException("B 站页面未公开完整视频流。")
    }

    val dash = data.objectValue("dash")
    val video = dash?.objects("video").orEmpty()
        .filter { it.text("mimeType") == "video/mp4" || it.text("mime_type") == "video/mp4" }
        .sortedWith(compareBy<JsonObject> {
            when (it.text("codecs")?.substringBefore('.')) {
                "avc1", "avc3" -> 0
                "hev1", "hvc1" -> 1
                "av01" -> 2
                else -> 3
            }
        }.thenByDescending { it.number("height") }.thenByDescending { it.number("bandwidth") })
        .mapNotNull { it.bilibiliTrack(includeAspectRatio = true) }
    val audioEntries = dash?.objects("audio").orEmpty()
    val audio = audioEntries.filter { it.text("codecs")?.startsWith("mp4a.", ignoreCase = true) == true }
        .sortedByDescending { it.number("bandwidth") }
        .mapNotNull { it.bilibiliTrack(includeAspectRatio = false) }
    val combined = data.objects("durl").singleOrNull()?.takeIf {
        data.text("format")?.startsWith("mp4") == true || it.text("url")?.toHttpUrlOrNull()
            ?.encodedPath?.endsWith(".mp4", ignoreCase = true) == true
    }?.bilibiliTrack(includeAspectRatio = false)
    val title = document.selectFirst("meta[property=og:title]")?.attr("content")
        ?.trim()?.takeIf(String::isNotEmpty)?.take(512)
    val duration = (data.number("timelength") / 1000).takeIf { it.isFinite() && it > 0 }
        ?: dash?.number("duration")?.takeIf { it.isFinite() && it > 0 }
    return BilibiliPublicPlayback(
        title, duration,
        // Do not report a video-only success when the page advertises a separate audio track.
        video.takeUnless { audioEntries.isNotEmpty() && audio.isEmpty() }.orEmpty(),
        audio, listOfNotNull(combined),
    )
}

private fun JsonObject.bilibiliTrack(includeAspectRatio: Boolean): BilibiliTrack? {
    val urls = (listOfNotNull(text("baseUrl"), text("base_url"), text("url")) +
        listOf("backupUrl", "backup_url").flatMap { key ->
            (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }).mapNotNull { it.toHttpUrlOrNull()?.takeIf(::isBilibiliPlaybackCdn)?.toString() }.distinct()
    if (urls.isEmpty()) return null
    val width = number("width")
    val height = number("height")
    val ratio = (width / height).toFloat().takeIf { includeAspectRatio && it.isFinite() && it > 0f }
    return BilibiliTrack(urls, ratio)
}

private fun JsonObject.isCompletePlayback(): Boolean =
    listOf("is_preview", "isPreview", "has_drm", "hasDrm").none { text(it) in setOf("1", "true") }

private fun JsonObject.objectValue(key: String): JsonObject? = get(key) as? JsonObject
private fun JsonObject.objects(key: String): List<JsonObject> = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.number(key: String): Double = (get(key) as? JsonPrimitive)?.doubleOrNull ?: 0.0

private fun isBilibiliPlaybackCdn(url: HttpUrl): Boolean {
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
    if (url.queryParameterNames.any { name ->
        name.equals("watermark", ignoreCase = true) && url.queryParameterValues(name).any {
            it != null && it.lowercase() !in setOf("", "0", "false", "none")
        }
    }) return false
    return url.host.isDomain("bilivideo.com") || url.host.isDomain("bilivideo.cn") ||
        url.host.isDomain("bilivideo.net") || url.host.isDomain("bilivideo.com.cn") ||
        (url.host.startsWith("upos-") && url.host.isDomain("akamaized.net"))
}
