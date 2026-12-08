package com.constx.onvyra.ui.components.message

import org.json.JSONObject

/** Runs in each video frame. Messages only control HTML media; there is no native bridge. */
internal fun videoControlScript(token: String, fitDouyin: Boolean = false): String {
    val key = JSONObject.quote(token)
    return """
        (() => {
          const key = $key;
          if (window.__rikVideo && window.__rikVideo.key === key) return;
          const state = {key, rate: 1, count: 0, confirmed: false, paused: false, playback: null};
          if ($fitDouyin && window === window.top && location.origin === 'https://open.douyin.com' &&
              location.pathname === '/player/video') {
            const fitPlayer = () => {
              if (!document.head || document.getElementById('onvyra-video-fit')) return;
              const style = document.createElement('style');
              style.id = 'onvyra-video-fit';
              style.textContent = `
                html, body, #root { width:100%; height:100%; margin:0; }
                #root .container-mobile, #root .container-pc, #root #mse {
                  width:100% !important; height:100% !important;
                }
                #mse video { object-fit:contain !important; object-position:center !important; }
              `;
              document.head.appendChild(style);
            };
            fitPlayer();
            document.addEventListener('DOMContentLoaded', fitPlayer, {once: true});
          }
          const children = new Map();
          const visibleArea = media => media.clientWidth * media.clientHeight;
          const hasSize = media => media.videoWidth > 0 && media.videoHeight > 0;
          const primary = () => Array.from(document.querySelectorAll('video, audio')).sort((a, b) =>
            Number(visibleArea(b) > 0 && hasSize(b)) - Number(visibleArea(a) > 0 && hasSize(a)) ||
            Number(b.tagName === 'VIDEO') - Number(a.tagName === 'VIDEO') ||
            visibleArea(b) - visibleArea(a))[0];
          const localPlayback = () => {
            const media = primary();
            if (!media) return null;
            const duration = Number.isFinite(media.duration) && media.duration > 0 ? media.duration : 0;
            let buffered = 0;
            try { if (media.buffered.length) buffered = media.buffered.end(media.buffered.length - 1); } catch (_) {}
            return {hasMedia: true, width: media.videoWidth || 0, height: media.videoHeight || 0,
              position: Number.isFinite(media.currentTime) ? media.currentTime : 0,
              duration, buffered, playing: !media.paused && !media.ended,
              seekable: duration > 0 && media.seekable.length > 0,
              area: visibleArea(media), updated: Date.now()};
          };
          const compare = (a, b) =>
            Number(b.area > 0 && b.width > 0 && b.height > 0) - Number(a.area > 0 && a.width > 0 && a.height > 0) ||
            (b.area || 0) - (a.area || 0) || (b.duration || 0) - (a.duration || 0);
          const target = () => {
            let choice = {frame: null, playback: localPlayback()};
            for (const [frame, playback] of children.entries()) {
              if (!Array.prototype.includes.call(window.frames, frame) || playback.updated < Date.now() - 10000) {
                children.delete(frame);
              } else if (!choice.playback || compare(playback, choice.playback) < 0) {
                choice = {frame, playback};
              }
            }
            return choice;
          };
          state.snapshot = () => target().playback;
          const publish = () => {
            state.playback = state.snapshot();
            if (window.parent !== window) {
              try { window.parent.postMessage({__rikVideo: key, command: 'playback', playback: state.playback}, '*'); } catch (_) {}
            }
          };
          const send = (command) => {
            for (let i = 0; i < window.frames.length; i++) {
              try { window.frames[i].postMessage({__rikVideo: key, command, rate: state.rate}, '*'); } catch (_) {}
            }
          };
          const apply = (command) => {
            let count = 0;
            for (const video of document.querySelectorAll('video, audio')) {
              try {
                video.defaultPlaybackRate = state.rate;
                video.playbackRate = state.rate;
                if (Math.abs(video.playbackRate - state.rate) < 0.01) count++;
                if (state.paused) video.pause();
              } catch (_) {}
            }
            state.count = count;
            state.confirmed = count > 0;
            if (window.parent !== window) {
              try { window.parent.postMessage({__rikVideo: key, command: 'status', count, rate: state.rate, paused: state.paused}, '*'); } catch (_) {}
            }
            return count;
          };
          state.command = (command, rate) => {
            if (typeof rate === 'number' && rate >= 0.25 && rate <= 4) state.rate = rate;
            if (command === 'pause') state.paused = true;
            if (command === 'activate') state.paused = false;
            if (command === 'play') state.paused = false;
            apply(command);
            if (command === 'play') {
              const chosen = target();
              if (chosen.frame) {
                try { chosen.frame.postMessage({__rikVideo: key, command, rate: state.rate}, '*'); } catch (_) {}
              } else {
                const media = primary();
                if (media) { try { const promise = media.play(); if (promise) promise.catch(() => {}); } catch (_) {} }
              }
            } else send(command);
            publish();
          };
          state.seek = (position) => {
            if (!Number.isFinite(position) || position < 0) return;
            const chosen = target();
            if (chosen.frame) {
              try { chosen.frame.postMessage({__rikVideo: key, command: 'seek', position}, '*'); } catch (_) {}
            } else {
              const media = primary();
              if (media && Number.isFinite(media.duration) && media.duration > 0) {
                try { media.currentTime = Math.min(position, media.duration); } catch (_) {}
              }
            }
            publish();
          };
          window.__rikVideo = state;
          window.addEventListener('message', event => {
            const data = event.data;
            if (!data || data.__rikVideo !== key) return;
            if (data.command === 'playback') {
              if (data.playback && data.playback.hasMedia) children.set(event.source, data.playback);
              else children.delete(event.source);
              publish();
              return;
            }
            if (data.command === 'hello') {
              try { event.source.postMessage({__rikVideo: key, command: state.paused ? 'pause' : 'activate', rate: state.rate}, '*'); } catch (_) {}
              return;
            }
            if (data.command === 'status') {
              if (data.count > 0 && Math.abs(data.rate - state.rate) < 0.01) state.confirmed = true;
              if (window.parent !== window) {
                try { window.parent.postMessage(data, '*'); } catch (_) {}
              }
              return;
            }
            if (data.command === 'seek') { state.seek(data.position); return; }
            if (data.command === 'rate' || data.command === 'pause' || data.command === 'activate' || data.command === 'play') state.command(data.command, data.rate);
          });
          document.addEventListener('loadedmetadata', () => apply('rate'), true);
          document.addEventListener('play', () => apply('rate'), true);
          for (const event of ['loadedmetadata', 'resize', 'emptied', 'durationchange', 'timeupdate', 'progress', 'play', 'playing', 'pause', 'ended', 'seeked']) {
            document.addEventListener(event, publish, true);
          }
          document.addEventListener('DOMContentLoaded', () => state.command('rate', state.rate), {once: true});
          window.addEventListener('load', () => state.command('rate', state.rate), {once: true});
          if (window.parent !== window) {
            try { window.parent.postMessage({__rikVideo: key, command: 'hello'}, '*'); } catch (_) {}
          }
        })();
    """.trimIndent()
}

internal fun videoCommandScript(command: String, speed: Float): String =
    "window.__rikVideo && window.__rikVideo.command(${JSONObject.quote(command)}, $speed);"

internal fun videoSeekScript(positionSeconds: Double): String =
    "window.__rikVideo && window.__rikVideo.seek(${positionSeconds.takeIf { it.isFinite() && it >= 0 } ?: 0.0});"
