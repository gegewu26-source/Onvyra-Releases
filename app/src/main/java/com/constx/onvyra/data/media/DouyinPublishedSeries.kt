package com.constx.onvyra.data.media

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val douyinItemId = Regex("[0-9]{1,32}")

internal data class DouyinPublishedItem(
    val id: String,
    val seriesId: String?,
    val seriesTitle: String?,
    val number: Int?,
    val shareUrl: String?,
    val seriesPage: String?,
    val episodeTitle: String?,
    val available: Boolean,
)

internal data class DouyinPublishedData(
    val current: DouyinPublishedItem?,
    val listed: List<DouyinPublishedItem>,
    val directoryEndObserved: Boolean = false,
    val latestPublishedEpisode: Int? = null,
) {
    fun hasCompleteDirectory(id: String, episodes: List<VideoSeriesEpisode>): Boolean {
        if (!directoryEndObserved || listed.any { it.seriesId == id && it.available && it.number == null }) return false
        val lastEpisode = episodes.lastOrNull()?.number ?: return false
        // A single entry can be the first visible episode of a larger directory.
        return latestPublishedEpisode?.let { lastEpisode >= it } ?: (episodes.size > 1)
    }

    fun toSeries(currentItem: DouyinPublishedItem, directoryUrl: String?): VideoSeries? {
        val id = currentItem.seriesId ?: return null
        val number = currentItem.number ?: return null
        val episodes = toEpisodes(id, listOf(currentItem) + listed)
        if (episodes.isEmpty()) return null
        return VideoSeries(id, currentItem.seriesTitle, number, episodes, directoryUrl)
    }

    fun toEpisodes(id: String, items: List<DouyinPublishedItem> = listed): List<VideoSeriesEpisode> =
        items.mapNotNull { item ->
            if (item.seriesId != id || !item.available) return@mapNotNull null
            val index = item.number ?: return@mapNotNull null
            val url = item.shareUrl ?: return@mapNotNull null
            VideoSeriesEpisode(index, url, item.episodeTitle)
        }.distinctBy { it.number }.sortedBy { it.number }
}

internal fun isDouyinSeriesPage(seriesId: String, url: HttpUrl): Boolean =
    douyinPlayletId(url) == seriesId

internal fun validatedDouyinSeriesPage(seriesId: String, raw: String): String? =
    raw.toHttpUrlOrNull()?.takeIf { isDouyinSeriesPage(seriesId, it) }
        ?.newBuilder()?.query(null)?.fragment(null)?.build()?.toString()

internal fun parseDouyinPublishedData(snapshot: JsonObject?, currentId: String): DouyinPublishedData {
    fun JsonObject.readItem(): DouyinPublishedItem? {
        val id = text("id")?.takeIf(douyinItemId::matches) ?: return null
        // The ID came from the matched public player or this directory's first-party response.
        // Canonical episode URLs retain the ID even when the share URL uses modal_id or a short code.
        val publishedUrl = "https://www.douyin.com/video/$id"
        val seriesId = text("seriesId")?.takeIf(douyinItemId::matches)
        val seriesPage = seriesId?.let { playletId ->
            text("seriesPage")?.let { validatedDouyinSeriesPage(playletId, it) }
                ?: "https://www.iesdouyin.com/share/playlet/detail/$playletId"
        }
        return DouyinPublishedItem(
            id = id,
            seriesId = seriesId,
            seriesTitle = text("seriesTitle")?.trim()?.take(160)?.takeIf(String::isNotEmpty),
            number = integer("number")?.takeIf { it > 0 },
            shareUrl = publishedUrl,
            seriesPage = seriesPage,
            episodeTitle = text("episodeTitle")?.trim()?.take(160)?.takeIf(String::isNotEmpty),
            available = (get("unavailable") as? JsonPrimitive)?.booleanOrNull != true,
        )
    }
    return DouyinPublishedData(
        (snapshot?.get("current") as? JsonObject)?.readItem()?.takeIf { it.id == currentId },
        (snapshot?.get("listed") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.readItem() },
        directoryEndObserved = (snapshot?.get("directoryEndObserved") as? JsonPrimitive)?.booleanOrNull == true,
        latestPublishedEpisode = snapshot?.integer("latestPublishedEpisode")?.takeIf { it > 0 },
    )
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.integer(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

/** Observe data loaded by the first-party page itself. No requests, credentials, or response rewriting. */
internal fun douyinObservationScript(videoId: String, seriesId: String?): String = """
    (() => {
      if (window !== window.top) return;
      const id = ${JsonPrimitive(videoId)};
      const seriesId = ${seriesId?.let { JsonPrimitive(it).toString() } ?: "null"};
      const currentPage = new URL(location.href);
      const isPlayer = currentPage.origin === 'https://open.douyin.com' &&
        currentPage.pathname === '/player/video' && currentPage.searchParams.get('vid') === id;
      const seriesOrigins = ['https://www.iesdouyin.com', 'https://www.douyin.com'];
      const isSeries = seriesOrigins.includes(currentPage.origin) && seriesId &&
        currentPage.pathname.replace(/\/$/, '') === '/share/playlet/detail/' + seriesId;
      if ((!isSeries && !isPlayer) || window.__onvyraDouyin) return;
      const state = {
        current: null, mediaUrls: [], listed: [], directoryEndObserved: false, latestPublishedEpisode: null,
        authorizationHttp: null, authorization: 'not_observed', detailHttp: null, detail: 'not_observed'
      };
      window.__onvyraDouyin = state;
      const authorizationPath = '/api/douyin/v1/open/auth/embed_video/';
      const detailPath = '/aweme/v1/web/aweme/detail/';
      let playbackAuthorized = false;
      const asId = value => {
        if (typeof value === 'string' && /^[0-9]{1,32}$/.test(value)) return value;
        return Number.isSafeInteger(value) && value > 0 ? String(value) : null;
      };
      const episodeNumber = value => {
        if (typeof value === 'string' && !/^[0-9]{1,9}$/.test(value)) return null;
        if (typeof value !== 'number' && typeof value !== 'string') return null;
        const number = Number(value);
        return Number.isInteger(number) && number > 0 && number <= 2147483647 ? number : null;
      };
      const flagged = value => [true, 1, '1', 'true'].includes(value);
      const project = (item, directoryId = null) => {
        const itemId = asId(item?.aweme_id);
        if (!itemId) return null;
        const playlet = item.playlet_info;
        const series = item.series_info;
        const play = item.series_play_info;
        const playletId = asId(playlet?.playlet_id) || asId(playlet?.series_id) || asId(series?.playlet_id);
        const relatedSeriesId = asId(series?.series_id);
        const declaredId = playletId || relatedSeriesId;
        if (directoryId && declaredId && declaredId !== directoryId) return null;
        const listedEpisode = episodeNumber(playlet?.statis?.current_episode);
        const playedEpisode = episodeNumber(play?.series_aweme_index) ?? episodeNumber(series?.statis?.current_episode);
        const status = item.status;
        return {
          id: itemId,
          seriesId: declaredId || directoryId,
          seriesTitle: playlet?.playlet_name || series?.real_name || series?.series_name || series?.playlet_name,
          number: directoryId ? listedEpisode ?? playedEpisode : playedEpisode ?? listedEpisode,
          episodeTitle: play?.item_title_prefix?.text || item.item_title,
          seriesPage: playlet?.share_info?.share_url || series?.share_info?.share_url,
          unavailable: flagged(status?.is_delete) || flagged(status?.is_private) ||
            flagged(status?.is_prohibited) || flagged(status?.self_see)
        };
      };
      const authorizationBodyMatches = body => {
        try { return typeof body === 'string' && asId(JSON.parse(body)?.item_id) === id; }
        catch (_) { return false; }
      };
      const publicDataUrl = value => {
        try {
          const url = new URL(value, location.href);
          if (isPlayer && url.origin === currentPage.origin && url.pathname === authorizationPath) {
            return authorizationPath;
          }
          if (isPlayer && url.origin === 'https://www.douyin.com' &&
              url.pathname === detailPath &&
              url.searchParams.get('aweme_id') === id) return url.pathname;
          if (isSeries && seriesOrigins.includes(url.origin) && url.searchParams.get('playlet_id') === seriesId) {
            const path = url.pathname.replace(/\/$/, '');
            if (path === '/web/api/playlet/item/list' || path === '/web/api/playlet/detail') return path;
          }
          return null;
        } catch (_) { return null; }
      };
      const markResponse = (path, code, authorizedRequest, phase) => {
        const status = Number.isInteger(code) && code >= 100 && code <= 599 ? code : null;
        if (path === authorizationPath && authorizedRequest) {
          state.authorizationHttp = status;
          state.authorization = phase;
        } else if (path === detailPath) {
          state.detailHttp = status;
          state.detail = phase;
        }
      };
      const save = (path, data, authorizedRequest) => {
        if (path === authorizationPath) {
          if (authorizedRequest) {
            playbackAuthorized = flagged(data?.auth_result);
            state.mediaUrls = [];
            state.authorization = playbackAuthorized ? 'approved' :
              [false, 0, '0', 'false'].includes(data?.auth_result) ? 'denied' : 'unreadable';
          }
          return;
        }
        if (path === detailPath) {
          const item = data?.aweme_detail;
          const idMatches = asId(item?.aweme_id) === id;
          if (data?.filter_detail?.filter_reason) state.detail = 'filtered';
          else if (data?.status_code == null) state.detail = 'unreadable';
          else if (data.status_code !== 0 && data.status_code !== '0') state.detail = 'rejected';
          else if (!idMatches) state.detail = 'unmatched';
          else if (project(item)?.unavailable || flagged(item.status?.friend_see)) state.detail = 'unavailable';
          else state.detail = 'matched';
        }
        if (data?.status_code !== 0 && data?.status_code !== '0') return;
        if (path === detailPath && asId(data.aweme_detail?.aweme_id) === id) {
          state.current = project(data.aweme_detail);
          // The official player requests detail only after authorization. Keep original
          // play_addr alternatives in case the first stream never initializes the player.
          const originals = data.aweme_detail?.video?.play_addr?.url_list;
          state.mediaUrls = playbackAuthorized && !data.filter_detail?.filter_reason &&
            !state.current.unavailable && !flagged(data.aweme_detail.status?.friend_see) && Array.isArray(originals)
            ? originals.filter(url => typeof url === 'string' && url.length <= 4096).slice(0, 8)
            : [];
        } else if (path === '/web/api/playlet/detail') {
          // This is the current episode count displayed on the official directory.
          state.latestPublishedEpisode = episodeNumber(data.playlet_info?.statis?.updated_to_episode);
        } else if (path === '/web/api/playlet/item/list' && Array.isArray(data.aweme_list)) {
          const distinct = new Map(state.listed.map(item => [item.id, item]));
          for (const item of data.aweme_list) {
            const projected = project(item, seriesId);
            if (projected?.seriesId !== seriesId) continue;
            const prior = distinct.get(projected.id);
            distinct.set(projected.id, {
              ...projected,
              number: projected.number ?? prior?.number,
              unavailable: projected.unavailable || prior?.unavailable === true
            });
          }
          state.listed = [...distinct.values()].slice(0, 300);
          state.directoryEndObserved = distinct.size <= 300 && [false, 0, '0', 'false'].includes(data.has_more);
        }
      };
      const originalFetch = window.fetch;
      if (typeof originalFetch === 'function') {
        window.fetch = async function(...args) {
          const requestedPath = publicDataUrl(args[0]?.url || args[0]);
          const authorizedRequest = String(args[1]?.method || args[0]?.method || '').toUpperCase() === 'POST' &&
            authorizationBodyMatches(args[1]?.body);
          let response;
          try {
            response = await originalFetch.apply(this, args);
          } catch (error) {
            markResponse(requestedPath, null, authorizedRequest, 'network_error');
            throw error;
          }
          const path = publicDataUrl(response.url);
          if (path && path === requestedPath) {
            markResponse(path, response.status, authorizedRequest, response.ok ? 'unreadable' : 'http_error');
          }
          if (path && response.ok) {
            response.clone().json().then(data => save(path, data, authorizedRequest)).catch(() => {});
          }
          return response;
        };
      }
      const pendingAuthorizations = new WeakMap();
      const originalOpen = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function(...args) {
        const result = originalOpen.apply(this, args);
        const path = publicDataUrl(args[1]);
        pendingAuthorizations.delete(this);
        if (path) {
          if (path === authorizationPath && String(args[0]).toUpperCase() === 'POST') {
            pendingAuthorizations.set(this, false);
          }
          this.addEventListener('load', () => {
            if (publicDataUrl(this.responseURL) !== path) return;
            const authorizedRequest = pendingAuthorizations.get(this) === true;
            markResponse(path, this.status, authorizedRequest, this.status === 200 ? 'unreadable' : 'http_error');
            if (this.status !== 200) return;
            try {
              const data = this.responseType === 'json' ? this.response : JSON.parse(this.responseText);
              save(path, data, authorizedRequest);
            } catch (_) {}
          }, {once: true});
          if (path === authorizationPath || path === detailPath) {
            this.addEventListener('loadend', () => {
              if (this.status === 0) markResponse(path, null, pendingAuthorizations.get(this) === true, 'network_error');
            }, {once: true});
          }
        }
        return result;
      };
      const originalSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.send = function(body) {
        if (pendingAuthorizations.has(this)) pendingAuthorizations.set(this, authorizationBodyMatches(body));
        return originalSend.apply(this, arguments);
      };
    })();
""".trimIndent()
