package com.constx.onvyra.data.media

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import com.constx.onvyra.security.PrivateMediaAccess
import com.constx.onvyra.security.PrivateMediaAccessDeniedException

/** Resolves extracted media and initializes the bundled extractor only when needed. */
internal class VideoPreviewResolver(context: Context, httpClient: OkHttpClient) {
    private val appContext = context.applicationContext
    private val publicResolver = VideoLinkResolver(httpClient)
    private val bilibiliResolver = BilibiliVideoResolver(httpClient)
    private val douyinResolver = DouyinDirectResolver(appContext, httpClient)
    private val xiaohongshuResolver = XiaohongshuVideoResolver(httpClient)
    private val pageReader = VideoWebPageReader(httpClient)
    private val externalSiteClient = ExternalVideoSiteClient(httpClient, appContext)
    private val enhancedExtractor by lazy { EnhancedVideoExtractor(appContext) }

    suspend fun inspectPage(url: String): MovieWebPage {
        PrivateMediaAccess.requireAllowed(url = url)
        return pageReader.read(url).page.also {
            PrivateMediaAccess.requireAllowed(url = url)
            PrivateMediaAccess.requireAllowed(url = it.url)
        }
    }

    suspend fun resolve(
        link: VideoLink,
        enhanced: Boolean = false,
    ): VideoPlaybackSource {
        PrivateMediaAccess.requireAllowed(url = link.url)
        return resolveAllowed(link, enhanced).also { source ->
            PrivateMediaAccess.requireAllowed(url = link.url)
            PrivateMediaAccess.requireAllowed(url = source.url)
            source.audioUrl?.let { PrivateMediaAccess.requireAllowed(url = it) }
        }
    }

    suspend fun resolveDirect(link: VideoLink): VideoPlaybackSource =
        resolve(link, enhanced = true).also { source ->
            if (source.kind != VideoPlaybackKind.DIRECT) throw IOException("未取得可直接播放的原始视频流。")
        }

    /** The player already holds the directory. Only resolve and verify the requested episode. */
    suspend fun resolveDouyinEpisode(episode: VideoSeriesEpisode): VideoPlaybackSource {
        val link = parseVideoLink(episode.url)?.takeIf {
            it.platform == VideoPlatform.DOUYIN && it.videoId != null
        } ?: throw IOException("该集没有可解析的抖音视频链接。")
        PrivateMediaAccess.requireAllowed(url = link.url)
        return resolveDouyinDirect(link, includeSeries = false).also { source ->
            PrivateMediaAccess.requireAllowed(url = link.url)
            requireAllowedPlaybackSource(source)
        }
    }

    suspend fun refreshDouyinSeries(series: VideoSeries): VideoSeries? = douyinResolver.refreshSeries(series)

    private suspend fun resolveAllowed(
        link: VideoLink,
        enhanced: Boolean,
    ): VideoPlaybackSource {
        val url = link.url.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
            ?: throw IOException("视频网页地址无效")
        if (identifyExternalVideoSite(url.toString()) != null) {
            return externalSiteClient.resolveVideo(url.toString())
        }
        val parsed = parseVideoLink(url.toString())
        if (parsed?.platform == VideoPlatform.DOUYIN) {
            val canonical = publicResolver.resolveLink(parsed)
            if (canonical.url.toHttpUrlOrNull()?.let(::douyinPlayletId) != null) {
                val series = douyinResolver.resolveSharedSeries(canonical)
                return resolveDouyinEpisode(series.episodes.first()).copy(series = series)
            }
            return resolveDouyinDirect(canonical)
        }
        if (parsed?.platform == VideoPlatform.XIAOHONGSHU) return xiaohongshuResolver.resolve(parsed)
        if (!enhanced) return if (parsed != null) publicResolver.resolve(parsed) else VideoPlaybackSource(
            url = url.toString(), kind = VideoPlaybackKind.EMBEDDED, title = "视频网页",
        )
        // Already-known media is verified with the actual playback network stack. Sending an
        // MP4/HLS URL through a webpage extractor adds startup cost and can trigger bot challenges.
        if (parsed?.platform == VideoPlatform.DIRECT) return publicResolver.verifyDirect(parsed)
        if (parsed == null || parsed.platform == VideoPlatform.OTHER) {
            // Read actual HTML media references first; generic pages need not initialize Python.
            try {
                val page = withTimeoutOrNull(10_000) { pageReader.read(url.toString()) }
                page?.page?.url?.let { PrivateMediaAccess.requireAllowed(url = it) }
                for (media in page?.mediaUrls.orEmpty().take(4)) {
                    PrivateMediaAccess.requireAllowed(url = media)
                    val direct = parseVideoLink(media)?.takeIf { it.platform == VideoPlatform.DIRECT } ?: continue
                    try {
                        return publicResolver.verifyDirect(direct).copy(title = page!!.page.title.takeIf { it.isNotBlank() })
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (denied: PrivateMediaAccessDeniedException) { throw denied }
                    catch (_: Exception) { /* Another actual media tag or the enhanced extractor can work. */ }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (denied: PrivateMediaAccessDeniedException) { throw denied }
            catch (_: Exception) { /* Retain the existing extractor for dynamic/video-platform pages. */ }
        }
        val canonical = try {
            if (parsed != null) publicResolver.resolveLink(parsed) else VideoLink(url.toString(), VideoPlatform.OTHER)
        } catch (denied: PrivateMediaAccessDeniedException) { throw denied }
        catch (error: IOException) {
            // The extractor may handle a platform's cookie challenge or redirect itself.
            parsed ?: throw error
        }
        if (canonical.platform == VideoPlatform.BILIBILI) {
            try {
                return bilibiliResolver.resolve(canonical)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (denied: PrivateMediaAccessDeniedException) {
                throw denied
            } catch (_: IOException) {
                return bilibiliResolver.verifyExtracted(extract(canonical))
            }
        }
        return extract(canonical)
    }

    private suspend fun resolveDouyinDirect(canonical: VideoLink, includeSeries: Boolean = true): VideoPlaybackSource {
        return try {
            douyinResolver.resolve(canonical, includeSeries)
        } catch (denied: PrivateMediaAccessDeniedException) {
            throw denied
        } catch (unavailable: DouyinPublicVideoUnavailableException) {
            throw unavailable
        } catch (error: IOException) {
            val (source, verified) = try {
                val extracted = extract(canonical)
                extracted to publicResolver.verifyDirectMediaUrl(
                    extracted.url,
                    extracted.headers,
                    allowedUrl = ::isDouyinOriginalMediaUrl,
                )
            } catch (denied: PrivateMediaAccessDeniedException) {
                throw denied
            } catch (fallback: IOException) {
                error.addSuppressed(fallback)
                throw error
            }
            source.copy(url = verified.url, mimeType = verified.mimeType,
                series = (error as? DouyinStreamException)?.series ?: source.series)
        }
    }

    private suspend fun extract(canonical: VideoLink): VideoPlaybackSource {
        val originalUrl = canonicalExtractorUrl(canonical)
        PrivateMediaAccess.requireAllowed(url = originalUrl)
        // CookieManager returns only cookies matching this URL. The extractor writes these to an
        // exact-host, short-lived cookie jar; they are never sent as headers to unrelated CDNs.
        val cookies = withContext(Dispatchers.Main) {
            runCatching { CookieManager.getInstance().getCookie(originalUrl) }.getOrNull()
        }
        return enhancedExtractor.resolve(canonical, cookies)
    }
}
