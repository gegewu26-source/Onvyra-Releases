package com.constx.onvyra.data.media

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.constx.onvyra.data.ai.tools.PublicWebNetwork
import com.constx.onvyra.security.PrivateMediaAccess
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

private const val DOUYIN_PLAYER_ORIGIN = "https://open.douyin.com/"
private const val DOUYIN_WEB_PROFILE = "onvyra_douyin_public"
private const val DOUYIN_DIAGNOSTICS = "OnvyraDouyin"
private val douyinPlayerLookup = Semaphore(1)
private val douyinSeriesLookup = Semaphore(1)
private val douyinWatermarkParameters = setOf("watermark", "logo_name", "watermark_type", "has_watermark")
private val disabledDouyinWatermarkValues = setOf("", "0", "false", "none")

private data class DouyinPageObservation(
    val urls: List<String>,
    val data: DouyinPublishedData,
    val userAgent: String,
    val authorization: String,
    val detail: String,
)

private data class DouyinSeriesDirectory(
    val episodes: List<VideoSeriesEpisode>,
    val title: String?,
    val complete: Boolean,
)

internal class DouyinStreamException(message: String, val series: VideoSeries?) : IOException(message)
internal class DouyinSeriesUnavailableException : IOException("暂时未取得抖音公开剧集目录。")

/** Lets Douyin initialize an approved public player privately, then verifies its original media URL. */
internal class DouyinDirectResolver(context: Context, httpClient: OkHttpClient) {
    private val appContext = context.applicationContext
    private val approvedEmbed = DouyinEmbedResolver(PublicWebNetwork(httpClient))
    private val linkResolver = VideoLinkResolver(httpClient)
    private val seriesPages = LinkedHashMap<String, Pair<Long, DouyinSeriesDirectory>>()

    suspend fun resolve(canonical: VideoLink, includeSeries: Boolean = true): VideoPlaybackSource {
        val official = approvedEmbed.resolve(canonical)
        val videoId = canonical.videoId ?: throw IOException("抖音分享链接没有返回有效视频编号。")
        val source = douyinPlayerLookup.withPermit {
            readOfficialPage(official.url, videoId, observeSeries = includeSeries)
                ?: throw DouyinStreamException("未取得抖音原始视频流。", null)
        }
        val series = source.data.current?.takeIf { includeSeries }?.let { current ->
            source.data.toSeries(current, directoryUrl = current.seriesPage)
        }
        val headers = mapOf("User-Agent" to source.userAgent, "Referer" to DOUYIN_PLAYER_ORIGIN)
        for ((index, candidate) in source.urls.withIndex()) {
            try {
                val media = linkResolver.verifyDirectMediaUrl(candidate, headers, allowedUrl = ::isDouyinOriginalMediaUrl)
                return media.copy(
                    title = official.title,
                    aspectRatio = official.aspectRatio,
                    series = series,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (denied: com.constx.onvyra.security.PrivateMediaAccessDeniedException) {
                throw denied
            } catch (error: IOException) {
                Log.w(DOUYIN_DIAGNOSTICS, "media_probe_failed candidate=${index + 1} error=${error.javaClass.simpleName}")
            }
        }
        throw DouyinStreamException("抖音未提供可直接播放的原始视频流。", series)
    }

    suspend fun resolveSharedSeries(link: VideoLink): VideoSeries {
        val url = link.url.toHttpUrlOrNull()
        val id = url?.let(::douyinPlayletId) ?: throw IOException("抖音合集链接无效。")
        val page = checkNotNull(validatedDouyinSeriesPage(id, url.toString()))
        val directory = readSeries(id, page) ?: throw DouyinSeriesUnavailableException()
        val first = directory.episodes.first()
        return VideoSeries(id, directory.title, first.number, directory.episodes, page.takeUnless { directory.complete })
    }

    suspend fun refreshSeries(series: VideoSeries): VideoSeries? {
        val page = series.directoryUrl?.let { validatedDouyinSeriesPage(series.id, it) } ?: return null
        val directory = readSeries(series.id, page) ?: return null
        return series.copy(
            title = series.title ?: directory.title,
            episodes = (directory.episodes + series.episodes).associateBy { it.number }.values.sortedBy { it.number },
            directoryUrl = page.takeUnless { directory.complete },
        )
    }

    private suspend fun readSeries(id: String, url: String): DouyinSeriesDirectory? {
        PrivateMediaAccess.requireAllowed(url = url)
        return try {
            douyinSeriesLookup.withPermit {
                val now = android.os.SystemClock.elapsedRealtime()
                seriesPages[id]?.takeIf { now < it.first }?.let { return@withPermit it.second }
                val result = readOfficialPage(url, videoId = "", seriesId = id) ?: return@withPermit null
                PrivateMediaAccess.requireAllowed(url = url)
                val episodes = result.data.toEpisodes(id)
                if (episodes.isEmpty()) return@withPermit null
                val directory = DouyinSeriesDirectory(
                    episodes,
                    result.data.listed.firstNotNullOfOrNull { it.seriesTitle },
                    result.data.hasCompleteDirectory(id, episodes),
                )
                if (directory.complete) {
                    seriesPages[id] = now + 300_000L to directory
                    while (seriesPages.size > 12) seriesPages.remove(seriesPages.keys.first())
                }
                directory
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun readOfficialPage(
        pageUrl: String,
        videoId: String,
        seriesId: String? = null,
        observeSeries: Boolean = true,
    ): DouyinPageObservation? =
        withTimeoutOrNull(if (seriesId == null) 14_000 else 19_000) {
            withContext(Dispatchers.Main.immediate) {
                val failed = AtomicBoolean()
                val destroyed = AtomicBoolean()
                val view = WebView(appContext)
                var isolated = false
                var pageFinished = false
                var documentObserver = false
                var observed: DouyinPageObservation? = null
                fun matchesPage(url: HttpUrl): Boolean =
                    if (seriesId == null) url.toString() == pageUrl else isDouyinSeriesPage(seriesId, url)
                try {
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        // This resolver loads public video pages. Give it its own web storage,
                        // leaving existing app sessions, cookies and settings untouched.
                        WebViewCompat.setProfile(view, DOUYIN_WEB_PROFILE)
                        isolated = true
                    }
                    view.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        setGeolocationEnabled(false)
                        mediaPlaybackRequiresUserGesture = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        if (seriesId != null) blockNetworkImage = true
                    }
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        val origins = if (seriesId == null) setOf("https://open.douyin.com")
                            else setOf("https://www.iesdouyin.com", "https://www.douyin.com")
                        WebViewCompat.addDocumentStartJavaScript(view, douyinObservationScript(videoId, seriesId), origins)
                        documentObserver = true
                    } else if (seriesId != null) return@withContext null
                    view.webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                    }
                    view.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            if (url.toHttpUrlOrNull()?.let(::matchesPage) == true) pageFinished = true
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            !request.isForMainFrame || request.method != "GET" ||
                                request.url.toString().toHttpUrlOrNull()?.let(::matchesPage) != true

                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val url = request.url.toString().toHttpUrlOrNull() ?: return blockedDouyinResource()
                            val allowed = if (request.isForMainFrame) {
                                matchesPage(url) && request.method == "GET"
                            } else {
                                if (seriesId == null) isDouyinPlayerResource(url, request.method)
                                else isDouyinSeriesResource(url, request.method)
                            }
                            return if (allowed) null else blockedDouyinResource()
                        }

                        override fun onReceivedHttpError(
                            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse,
                        ) {
                            if (request.isForMainFrame) {
                                Log.w(DOUYIN_DIAGNOSTICS, "main_http_error code=${errorResponse.statusCode}")
                                failed.set(true)
                            }
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) {
                                Log.w(DOUYIN_DIAGNOSTICS, "main_web_error code=${error.errorCode}")
                                failed.set(true)
                            }
                        }

                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            failed.set(true)
                            view.destroy()
                            destroyed.set(true)
                            return true
                        }
                    }
                    val width = android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.EXACTLY)
                    val height = android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY)
                    view.measure(width, height)
                    view.layout(0, 0, 640, 720)
                    view.loadUrl(pageUrl)
                    val deadline = android.os.SystemClock.elapsedRealtime() + if (seriesId == null) 13_000 else 17_000
                    var latest: DouyinPageObservation? = null
                    var firstStreamAt: Long? = null
                    while (!failed.get() && android.os.SystemClock.elapsedRealtime() < deadline) {
                        delay(if (seriesId == null) 300 else 420)
                        if (failed.get()) break
                        if (view.url?.toHttpUrlOrNull()?.let(::matchesPage) != true) continue
                        val snapshot = view.readDouyinPageObservation(videoId)
                        observed = snapshot
                        if (seriesId == null) {
                            if (snapshot.urls.isNotEmpty()) {
                                if (!observeSeries || snapshot.data.current != null) return@withContext snapshot
                                latest = snapshot
                                val observedAt = android.os.SystemClock.elapsedRealtime()
                                val first = firstStreamAt ?: observedAt.also { firstStreamAt = it }
                                if (observedAt - first >= 900) return@withContext snapshot
                            } else if (snapshot.data.current != null) {
                                latest = latest?.copy(data = snapshot.data) ?: snapshot
                            }
                        } else {
                            if (snapshot.data.listed.isNotEmpty()) latest = snapshot
                            if (snapshot.data.directoryEndObserved || snapshot.data.listed.size >= 300) {
                                return@withContext latest
                            }
                            // The official page advances its own cursor when the list scrolls.
                            view.evaluateJavascript(DOUYIN_SERIES_SCROLL, null)
                        }
                    }
                    latest
                } finally {
                    val stage = "page_result series=${seriesId != null} isolated=$isolated finished=$pageFinished observer=$documentObserver " +
                        "auth=${observed?.authorization ?: "no_snapshot"} detail=${observed?.detail ?: "no_snapshot"} " +
                        "candidates=${observed?.urls?.size ?: 0} episodes=${observed?.data?.listed?.size ?: 0}"
                    val hasResult = if (seriesId == null) observed?.urls?.isNotEmpty() == true
                        else observed?.data?.listed?.isNotEmpty() == true
                    if (!hasResult) Log.w(DOUYIN_DIAGNOSTICS, stage)
                    if (me.rerere.common.android.Logging.isRequestLoggingEnabled()) {
                        me.rerere.common.android.Logging.log(DOUYIN_DIAGNOSTICS, stage)
                    }
                    if (!destroyed.get()) {
                        view.stopLoading()
                        view.webChromeClient = null
                        view.removeAllViews()
                        view.destroy()
                    }
                }
            }
        }
}

private val douyinSecurityScriptHosts = setOf(
    "lf-c-flwb.bytetos.com", "lf3-sec.bytetos.com", "lf-security.bytegoofy.com",
)

private fun isDouyinPlayerResource(url: HttpUrl, method: String): Boolean {
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
    if (url.host == "open.douyin.com" && url.encodedPath == "/api/douyin/v1/open/auth/embed_video/") return method == "POST"
    if (method != "GET" && method != "OPTIONS") return false
    // Permit the official player client and its first-party playback request only.
    return when (url.host) {
        "open.douyin.com" -> url.encodedPath == "/player/video" || url.encodedPath.startsWith("/api/douyin/v1/")
        "www.douyin.com" -> url.encodedPath == "/aweme/v1/web/aweme/detail/"
        "lf-developer-cdn.open-douyin.com" -> url.encodedPath.startsWith("/obj/")
        in douyinSecurityScriptHosts -> url.encodedPath.startsWith("/obj/")
        "mssdk.bytedance.com" -> true
        else -> isDouyinOriginalMediaUrl(url)
    }
}

private fun isDouyinSeriesResource(url: HttpUrl, method: String): Boolean {
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
    return when (url.host) {
        "www.iesdouyin.com", "www.douyin.com" -> method == "GET" &&
            url.encodedPath.removeSuffix("/") in setOf("/web/api/playlet/detail", "/web/api/playlet/item/list")
        "lf-douyin-mobile.bytecdn.com", "lf3-cdn-tos.bytescm.com",
        in douyinSecurityScriptHosts -> method in setOf("GET", "OPTIONS") && url.encodedPath.startsWith("/obj/")
        "mssdk.bytedance.com", "security.zijieapi.com" -> method in setOf("GET", "POST", "OPTIONS")
        else -> false
    }
}

internal fun isDouyinOriginalMediaUrl(url: HttpUrl): Boolean {
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
    if (url.host != "douyinvod.com" && !url.host.endsWith(".douyinvod.com")) return false
    if (url.pathSegments.any {
        val route = it.substringBefore('.')
        route.equals("playwm", true) || route.equals("download", true)
    }) return false
    return url.queryParameterNames.none { name ->
        name.lowercase() in douyinWatermarkParameters &&
            url.queryParameterValues(name).any { it == null || it.lowercase() !in disabledDouyinWatermarkValues }
    }
}

private fun blockedDouyinResource() =
    WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))

private const val DOUYIN_SERIES_SCROLL = """
    (() => {
      const list = document.querySelector('.container');
      if (!list || list.clientHeight === 0) return;
      const end = Math.max(0, list.scrollHeight - list.clientHeight);
      if (list.scrollTop < end - 1) {
        list.scrollTo(0, end);
      } else {
        // The official listener waits for a scroll event even when a page still fits in the viewport.
        list.dispatchEvent(new Event('scroll'));
      }
    })();
"""
private const val DOUYIN_PLAYER_SNAPSHOT = """
    (() => {
      const urls = [];
      if (location.origin === 'https://open.douyin.com' && location.pathname === '/player/video') {
        const video = document.querySelector('#mse video');
        const configured = window.globalDyPlayerInstance?.config?.url;
        const append = value => {
          if (typeof value === 'string' && value.length <= 4096) urls.push(value);
        };
        append(video?.currentSrc);
        append(video?.src);
        append(configured);
        if (Array.isArray(configured)) {
          for (const source of configured.slice(0, 8)) append(typeof source === 'string' ? source : source?.src);
        }
        const originals = window.__onvyraDouyin?.mediaUrls;
        if (Array.isArray(originals)) {
          for (const source of originals.slice(0, 8)) append(source);
        }
      }
      return {urls, data: window.__onvyraDouyin || null};
    })();
"""

private suspend fun WebView.readDouyinPageObservation(videoId: String): DouyinPageObservation =
    suspendCancellableCoroutine { continuation ->
    val userAgent = settings.userAgentString
    evaluateJavascript(DOUYIN_PLAYER_SNAPSHOT) { value ->
        if (continuation.isActive) {
            val json = runCatching { Json.parseToJsonElement(value) as? JsonObject }.getOrNull()
            val urls = (json?.get("urls") as? JsonArray).orEmpty().mapNotNull { entry ->
                (entry as? JsonPrimitive)?.contentOrNull?.let { if (it.startsWith("//")) "https:$it" else it }
                    ?.toHttpUrlOrNull()?.takeIf(::isDouyinOriginalMediaUrl)?.toString()
            }.distinct()
            val data = json?.get("data") as? JsonObject
            continuation.resume(DouyinPageObservation(
                urls = urls,
                data = parseDouyinPublishedData(data, videoId),
                userAgent = userAgent,
                authorization = data.phase("authorization", "authorizationHttp"),
                detail = data.phase("detail", "detailHttp"),
            ))
        }
    }
}

private fun JsonObject?.phase(name: String, httpName: String): String {
    val state = (this?.get(name) as? JsonPrimitive)?.contentOrNull
        ?.takeIf { it in setOf("not_observed", "approved", "denied", "matched", "filtered",
            "unavailable", "unmatched", "rejected", "http_error", "network_error", "unreadable") }
        ?: "not_observed"
    val http = (this?.get(httpName) as? JsonPrimitive)?.intOrNull?.takeIf { it in 100..599 }
    return if (http == null) state else "$state/$http"
}
