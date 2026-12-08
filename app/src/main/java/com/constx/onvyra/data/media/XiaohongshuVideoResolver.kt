package com.constx.onvyra.data.media

import com.constx.onvyra.data.ai.tools.PublicWebNetwork
import com.constx.onvyra.data.ai.tools.RawWebPage
import com.constx.onvyra.security.PrivateMediaAccessDeniedException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.io.IOException

private const val NOTE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
private val originalVideoCdn = "https://sns-video-bd.xhscdn.com/".toHttpUrl()
private val initialStateAssignment = Regex("""\bwindow\.__INITIAL_STATE__\s*=\s*(?=\{)""")
private val originalVideoKey = Regex("[A-Za-z0-9_./-]{1,512}")

internal class XiaohongshuVideoUnavailableException(message: String) : IOException(message)

internal class XiaohongshuVideoResolver(client: OkHttpClient) {
    private val network = PublicWebNetwork(client.newBuilder().addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", NOTE_USER_AGENT).build())
    }.build())
    private val videoLinks = VideoLinkResolver(client)

    suspend fun resolve(link: VideoLink): VideoPlaybackSource {
        val parsed = parseVideoLink(link.url)?.takeIf { it.platform == VideoPlatform.XIAOHONGSHU }
            ?: throw XiaohongshuVideoUnavailableException("这不是可识别的小红书笔记链接")
        val url = parsed.url.toHttpUrl().newBuilder().scheme("https").build()
        val page = try {
            withTimeoutOrNull(15_000) {
                val first = network.read(url.toString(), allowedUrl = ::isPublicNoteAddress)
                val noteUrl = if (parsed.videoId == null && first.status in 200..299) {
                    xiaohongshuShareDestination(first)
                } else null
                if (noteUrl == null) first else network.read(noteUrl.toString(), allowedUrl = ::isPublicNoteAddress)
            }
        } catch (denied: PrivateMediaAccessDeniedException) {
            throw denied
        } catch (_: IOException) {
            null
        } ?: throw XiaohongshuVideoUnavailableException("无法读取小红书公开视频，请检查完整的分享链接")

        val noteId = parseVideoLink(page.finalUrl)?.takeIf { it.platform == VideoPlatform.XIAOHONGSHU }?.videoId
        if (page.status !in 200..299 || noteId == null || parsed.videoId?.equals(noteId, ignoreCase = true) == false) {
            throw XiaohongshuVideoUnavailableException("小红书未返回这条公开笔记，请检查原链接是否仍可访问")
        }
        val notePage = page.finalUrl.toHttpUrl()
        val referer = notePage.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
        val videos = parseXiaohongshuVideoCandidates(page.bytes.toString(Charsets.UTF_8), noteId)
        for (video in videos.take(4)) {
            try {
                val source = withTimeoutOrNull(4_500) {
                    videoLinks.verifyDirectMediaUrl(
                        video.url,
                        headers = video.playbackHeaders(referer),
                        allowedUrl = ::isOriginalVideoAddress,
                    )
                }
                if (source != null) return source.copy(title = video.title, aspectRatio = video.aspectRatio)
            } catch (denied: PrivateMediaAccessDeniedException) {
                throw denied
            } catch (_: IOException) {
                // The note can publish multiple renditions/CDN mirrors with independent expiry.
            }
        }
        throw XiaohongshuVideoUnavailableException("小红书公开的无水印视频流已失效或暂时不可用")
    }
}

internal data class XiaohongshuVideoCandidate(
    val url: String,
    val title: String,
    val aspectRatio: Float? = null,
    val originalFile: Boolean = false,
) {
    fun playbackHeaders(noteOrigin: String): Map<String, String> = buildMap {
        put("User-Agent", NOTE_USER_AGENT)
        // The origin key identifies a public CDN file, independently of the note's regional domain.
        // Page-signed playback renditions keep the origin of the page that published them.
        if (!originalFile) put("Referer", noteOrigin)
    }
}

/** Some short links return a single HTML "Found" link instead of an HTTP redirect. */
internal fun xiaohongshuShareDestination(page: RawWebPage): HttpUrl? {
    if (page.sourceTruncated || page.bytes.size > 4_096) return null
    val shareUrl = page.finalUrl.toHttpUrlOrNull()?.takeIf { it.host in XIAOHONGSHU_SHARE_HOSTS } ?: return null
    return Jsoup.parse(page.bytes.toString(Charsets.UTF_8)).select("a[href]").mapNotNull { anchor ->
        shareUrl.resolve(anchor.attr("href"))?.takeIf { target ->
            isPublicNoteAddress(target) && target.host in XIAOHONGSHU_NOTE_HOSTS &&
                parseVideoLink(target.toString())?.videoId != null
        }
    }.distinct().singleOrNull()
}

/** Bind candidate streams to this exact note; the watermark-bearing social preview is excluded. */
internal fun parseXiaohongshuVideoCandidates(html: String, noteId: String): List<XiaohongshuVideoCandidate> {
    val note = Jsoup.parse(html).getElementsByTag("script").firstNotNullOfOrNull { script ->
        val data = script.data()
        val assignment = initialStateAssignment.find(data) ?: return@firstNotNullOfOrNull null
        val json = readInitialStateObject(data, assignment.range.last + 1) ?: return@firstNotNullOfOrNull null
        val state = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()
        val desktopNote = state?.objectField("note")?.objectField("noteDetailMap")
            ?.objectField(noteId.lowercase())?.objectField("note")
        desktopNote ?: state?.objectField("noteData")?.objectField("data")?.objectField("noteData")
            ?.takeIf { it.stringField("noteId")?.equals(noteId, ignoreCase = true) == true }
    } ?: throw XiaohongshuVideoUnavailableException("小红书页面没有公开这条笔记的播放数据")
    val video = note.objectField("video") ?: throw XiaohongshuVideoUnavailableException("这条小红书笔记没有公开的视频")
    val title = note.stringField("title")?.trim()?.take(512)?.takeIf { it.isNotEmpty() } ?: VideoPlatform.XIAOHONGSHU.displayName
    val key = video.objectField("consumer")?.stringField("originVideoKey")
    val original = key?.takeIf(originalVideoKey::matches)
        ?.takeUnless { it.split('/').any { segment -> segment.isEmpty() || segment == "." || segment == ".." } }
        ?.let { originalVideoCdn.newBuilder().addPathSegments(it).build() }
        ?.takeIf(::isOriginalVideoAddress)
        ?.let { XiaohongshuVideoCandidate(it.toString(), title, originalFile = true) }
    val cleanStreams = video.objectField("media")?.objectField("stream")?.values.orEmpty()
        .asSequence().flatMap { (it as? JsonArray).orEmpty().asSequence() }
        .filterIsInstance<JsonObject>()
        .sortedWith(compareByDescending<JsonObject> { it.stringField("videoCodec") in setOf("h264", "avc1") }
            .thenByDescending { it.intField("height") ?: 0 })
        .flatMap { stream ->
            val hasWatermark = stream.hasWatermark()
            if (hasWatermark == true) return@flatMap emptySequence()
            val width = stream.intField("width") ?: 0
            val height = stream.intField("height") ?: 0
            val ratio = if (width > 0 && height > 0) width.toFloat() / height else null
            val addresses = sequenceOf(stream.stringField("masterUrl")) +
                (stream["backupUrls"] as? JsonArray).orEmpty().asSequence().map { (it as? JsonPrimitive)?.content }
            addresses.filterNotNull().mapNotNull(::mediaAddress)
                .filter { address ->
                    hasWatermark == false || address.isCleanPlaybackRendition()
                }.map { XiaohongshuVideoCandidate(it.toString(), title, ratio) }
        }
    val candidates = (sequenceOf(original).filterNotNull() + cleanStreams).distinctBy { it.url }.take(8).toList()
    if (candidates.isEmpty()) {
        throw XiaohongshuVideoUnavailableException("这条小红书笔记未提供可验证的无水印视频流")
    }
    return candidates
}

private fun JsonObject.objectField(key: String): JsonObject? = get(key) as? JsonObject

private fun JsonObject.stringField(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.intField(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

private val watermarkFields = listOf("hasWatermark", "watermark", "isWatermarked", "watermarkEnabled")

private fun JsonObject.hasWatermark(): Boolean? {
    val flags = watermarkFields.mapNotNull { key ->
        (get(key) as? JsonPrimitive)?.let { it.booleanOrNull ?: it.intOrNull?.let { value -> value != 0 } }
    }
    return when {
        true in flags -> true
        false in flags -> false
        else -> null
    }
}

private fun mediaAddress(raw: String): HttpUrl? {
    val url = (if (raw.startsWith("//")) "https:$raw" else raw).toHttpUrlOrNull() ?: return null
    return url.newBuilder().scheme("https").build().takeIf(::isOriginalVideoAddress)
}

/** Platform-delivered 258 is playback; 259 is a watermarked share rendition. Keep all URL bytes and signatures. */
private fun HttpUrl.isCleanPlaybackRendition(): Boolean =
    pathSegments.firstOrNull() == "stream" && pathSegments.getOrNull(pathSegments.size - 2) == "258" &&
        pathSegments.last().endsWith("_258.mp4", ignoreCase = true)

private fun isPublicNoteAddress(url: HttpUrl): Boolean =
    url.isHttps && url.port == 443 &&
        (url.host in XIAOHONGSHU_NOTE_HOSTS || url.host in XIAOHONGSHU_SHARE_HOSTS)

private fun isOriginalVideoAddress(url: HttpUrl): Boolean =
    url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        (url.host.isDomain("xhscdn.com") || url.host.isDomain("rednotecdn.com")) &&
        url.pathSegments.none { it.contains("watermark", ignoreCase = true) || it.equals("download", ignoreCase = true) ||
            it.endsWith("_259.mp4", ignoreCase = true) } &&
        !url.queryParameterNames.any { it.contains("watermark", ignoreCase = true) || it.equals("download", ignoreCase = true) } &&
        !(url.pathSegments.firstOrNull() == "stream" && url.pathSegments.getOrNull(url.pathSegments.size - 2) == "259")

/** The public page serializes missing state as JavaScript undefined. Parse it as data without executing scripts. */
private fun readInitialStateObject(source: String, start: Int): String? {
    val result = StringBuilder()
    var depth = 0
    var inString = false
    var index = start
    while (index < source.length) {
        val ch = source[index++]
        if (inString) {
            result.append(ch)
            if (ch == '\\' && index < source.length) result.append(source[index++])
            else if (ch == '"') inString = false
            continue
        }
        when (ch) {
            '"' -> inString = true
            '{' -> depth++
            '}' -> if (--depth == 0) return result.append(ch).toString()
            'u' -> if (source.startsWith("ndefined", index)) {
                result.append("null")
                index += "ndefined".length
                continue
            }
        }
        result.append(ch)
    }
    return null
}
