# Onvyra

<p align="center"><img src="app/src/main/res/drawable-nodpi/mascot_art.webp" width="120" alt="Onvyra"></p>

**Read from Biquge sources, resolve cloud-drive shares, watch movies and TV, analyze Android apps, and delegate AI tasks in one native Android app.**

[Downloads and source](https://github.com/gegewu26-source/Onvyra-Releases/releases) · [Changelog](CHANGELOG.md) · [AGPL-3.0](LICENSE) · [简体中文](README_ZH_CN.md)

`2.7.5-reader.75` is the first public source release for this repository. Onvyra requires no Onvyra account and stores chat history on the device by default. AI features use the model services or gateways you configure.

## Novels, comics and audiobooks

- **Biquge and other sources.** Search by title or author across New Biquge, Piquge, Biquge BZ, and other sources. Check chapter availability and switch sources for the same title. Pause or resume a search. The app ships 489 source rules for 442 text, 41 comic, and 6 audio sources. Listings and availability depend on the source.
- **Bookshelf and discovery.** Browse novels, comics, and audiobooks separately. Discover novels by category, recommendations, or the male and female audience channels. Switch between list and grid views, sort by recent activity, title, or chapter, and resume where you left off.
- **Novel reader.** Use horizontal pagination, continuous vertical reading, or auto-scroll. Adjust text size, line spacing, brightness, and background. Save position bookmarks and jump to matches from full-text search. Cache a text novel's chapter list and contents for offline reading.
- **Comic and audiobook players.** Comics support horizontal paging, vertical scrolling, and adjustable image spacing. Audiobooks support chapter selection, seeking, skip controls, playback speed, and retry.

## Cloud-drive links, saving and downloads

- **Share support for 11 providers.** Lanzou, Lanzou Premium, 123 Cloud Drive, Aliyun Drive, Quark, UC, Baidu Netdisk, Xunlei, 115, China Mobile Cloud Drive, and Guangya.
- **Resolve shares and browse folders.** Extract links and access codes from share text, browse nested files and folders, and copy a direct link when available. Sign-in and personal-drive browsing depend on provider support and permissions.
- **Save to a drive or download.** Save selected files or folders to supported accounts, or start a download directly. When a provider requires saving first, the download continues once the saved file is ready. Submit and track transfers from chat.
- **Transfer manager.** Choose a destination, view progress, size, speed and connection count, then pause, resume, cancel, retry, or open completed files. Transfers support parallel ranges, resuming interrupted downloads, and backoff when a server rate-limits requests.

## Movies, TV and shared videos

- **Find titles and switch sources.** Search for movies, TV shows, variety shows, or animation by title, year, type, or episode. Open available streams and select episodes, sources, or quality levels from the player.
- **Resolve shared links.** Onvyra can look for original streams from Douyin, Bilibili, and Xiaohongshu shares. When a playable stream is available, the native player appears in the assistant response and the sent message keeps its text and URL. Supported share formats can be resolved locally without using model tokens.
- **Douyin collections and short dramas.** When a source exposes the episode list, choose an episode, skip backward or forward, or enable autoplay. The app can prepare the next episode while the current one plays and retry an unavailable episode list.
- **Native inline and full-screen playback.** The player adapts to portrait or landscape video and supports speed, seeking, track selection, zoom, and pan. Full-screen gestures adjust position, brightness, and volume. Scrolling out of view pauses playback and briefly retains the buffer. Switching conversations releases the player.

Original streams, watermark-free variants, quality levels, and episode lists depend on available public resources, access permissions, and network conditions. The public build leaves addresses blank for four optional video-site adapters. [Playback](docs/inline-video-preview.md) · [Media sources](docs/movie-source-discovery.md) · [Site configuration](docs/local-configuration.md)

## Android reverse engineering, web reading and workspaces

- **APK analysis and verification.** Built-in Skills provide workflows for app integrity checks, APK and manifest inspection, static analysis of DEX and native libraries, dependency tracing, behavior observation in authorized environments, evidence collection, and reporting. Decompilers and other analysis tools can be connected or set up as needed.
- **Read web pages and public API documentation.** Use built-in web search without a search API key, filter by site, inspect citations, extract page text, and read online PDFs by page. Onvyra can try JavaScript rendering for some pages. Configurable search services include Tavily, Exa, SearXNG, Brave, Metaso, Bocha, Zhipu, and Doubao.
- **Manage Skills.** Choose from 48 bundled skill entries for Android development, builds, debugging, app analysis, and other tasks. Create skills or import them from local files or GitHub, select them per assistant or conversation, and load their instructions on demand.
- **Files and terminal.** Create multiple workspaces for browsing, importing, editing, previewing, sharing, and exporting files. Grant a model access to read, write, precisely edit, or run shell commands in the selected workspace. A configurable PRoot Linux environment and multi-tab terminal are available on the phone.
- **MCP and local tools.** Use Streamable HTTP, SSE, OAuth, JSON import, and per-tool controls for availability, arguments, and confirmation. Local tools include JavaScript evaluation, time, clipboard, questions, charts, text-to-speech, and authorized access to screen time and the calendar.

[Extensions and Skills](docs/builtin-skills.md) · [Web search](docs/builtin-web-search.md) · [Page extraction](docs/builtin-web-fetch.md)

## AI subagents, goals, plans and schedules

- **Delegate work.** The main assistant can delegate tasks on its own or on request through chat or the slash menu. It presents the work assignments, runs up to two subagents in parallel, queues additional jobs, and passes results to the parent agent for review and synthesis.
- **Independent models and progress.** Configure a different model for each worker slot or let it follow the main assistant. Tap a character for assignments, progress, tool summaries, and results. The overview shows up to five characters with an option to see more. Characters animate when idle, working, or interacting in pairs.
- **Goals, plans and slash shortcuts.** Goal mode can keep working toward verifiable completion and pause if blocked. Plan mode proposes a plan and waits for confirmation before execution. Enter `/` for the menu or use `/1`, `/2`, or `/3` for goals, subagents, or plans. Add follow-up instructions while a task is running.
- **Scheduled tasks.** Create one-off, daily, and weekly tasks by explaining what you want or using a form. Choose the assistant and prompt, edit or toggle tasks, and review status and result chats. Execution timing depends on Android background scheduling and network availability.

## Android device control and browser access

- **Optional Android control.** Onvyra can detect controls, tap, swipe, type, wait, and take screenshots on an authorized virtual display. Move, resize, or expand the live preview and take over for sign-in and required confirmations. Choose confirmation before changes, autonomous mode, or full access. The virtual display requires Android 14 or later, a supported debugging or root environment, and relevant system permissions.
- **Desktop browser.** Start the phone's built-in web server with a configurable port, access scope, and password. Manage chats and folders, send or edit messages, follow streaming replies, handle tool approvals, and preview HTML, SVG, XML, Markdown, and Mermaid in a side panel. Locked and temporary conversations are excluded from browser access.

[Android control](docs/android-control.md) · [Web frontend](web-ui/)

## AI images, video, GIFs, voice and translation

- **Dedicated media creation.** Generate images from text, use image references, or edit images. Supported models can generate video or GIFs and may accept reference videos, starting and ending frames, continuations, or audio. Adjust supported options such as aspect ratio, quality, duration, and format. Keep drafts, reuse assets, manage versions, retry, save, or share outputs.
- **Media providers.** Configure OpenAI, Alibaba Cloud, Volcengine, MiniMax, or OpenRouter for media generation. Capabilities vary by model.
- **Dictation and voice conversations.** Use microphone dictation or continuous voice chat. Continuous chat requires a configured speech recognition service with voice activity detection. Android system speech and configurable online voices support previews, playback speed, voice selection, and reading replies aloud automatically.
- **Translation and documents.** Translate messages inline or use the dedicated translator with language selection and history. Attach images, drawings, audio, video, or documents. Extract text from PDF, DOCX, PPTX, and EPUB, and use direct image input or configure an OCR model.
- **Rich messages and interactive previews.** Render Markdown, syntax-highlighted code, LaTeX, and Mermaid, preview SVG, and open a runnable HTML preview directly in assistant replies with source available. [Inline HTML preview](docs/inline-html-preview.md)

## Models, assistants and chat management

- **Model setup.** Connect OpenAI-compatible, Gemini, and Claude services with configurable endpoints, keys, and headers. Fetch model lists or add models manually. Select models and reasoning levels per conversation. Set dedicated models for translation, OCR, context compression, media generation, and the two subagent slots.
- **Custom assistants.** Configure avatars, system prompts, generation parameters, permissions, tools, and regular expressions. Import compatible SillyTavern character cards and manage quick messages, modes, and lorebooks. Bundled modes include Learning Mode and the editable Lin Xia (female) and Lin An (male) character prompts.
- **Chats and history.** Stream or stop replies, queue follow-ups, edit and regenerate, switch branches, bookmark, search, pin, archive, organize with folders, lock chats, or use either temporary chat mode. Export chats to Markdown or PNG. Context compression keeps long chats usable and original messages browsable. Long-term memory, recall of recent chats, and automatic titles are optional.
- **Backup and data import.** Back up and restore using local ZIP, WebDAV, or S3-compatible storage. Import supported Chatbox chats and settings or Cherry Studio provider settings. Manage files and review backup reminders, conversation statistics, token usage, and optional request logs.
- **Appearance and notifications.** Configure light and dark modes, dynamic colors, custom themes and fonts, eight interface languages, completion notifications, live generation status, home-screen shortcuts, and an optional floating shortcut. Network options include HTTP and SOCKS5 proxies and request retries.

## Download and installation

Choose a package from [GitHub Releases](https://github.com/gegewu26-source/Onvyra-Releases/releases). Onvyra requires **Android 8.0 (API 26) or later**.

| File type | Use |
| --- | --- |
| `arm64-v8a.apk` | Most 64-bit ARM Android phones and tablets |
| `x86_64.apk` | x86_64 devices or emulators |
| `universal.apk` | Both architectures, when provided for the release |
| `source.zip` | Complete corresponding source for that APK release |

An in-place upgrade requires matching package names and signing certificates and a version accepted by Android. The app can verify a signed update manifest and open the download for the current device architecture.

## Build from source

Use JDK 24, Android SDK Platform 37.2, NDK 29.0.14206865, CMake 3.22.1, Node.js 24, and pnpm 12. Set the SDK through `ANDROID_HOME` or a local `local.properties`. If Material Color Utilities is absent from a Git checkout, run `git submodule update --init --recursive` first.

Install the web frontend dependencies, then run the build command for your operating system.

```sh
pnpm --dir web-ui install --frozen-lockfile
./gradlew :app:assembleDebug
```

On Windows, build with `.\gradlew.bat :app:assembleDebug`. The debug APKs are in `app/build/outputs/apk/debug/`. See [local build configuration](docs/local-configuration.md) for release signing, optional sites, and update manifests.

| Directory | Contents |
| --- | --- |
| `app/`, `ui/` | Android application, UI, and main application logic |
| `ai/`, `search/`, `speech/`, `mediagen/` | Models, search, speech, and media generation |
| `document/`, `highlight/`, `material3/` | Document extraction, syntax highlighting, and color tools |
| `workspace/`, `android-control/`, `netdisk-download-engine/` | Workspaces, device control, and cloud-drive transfers |
| `web/`, `web-ui/` | Embedded Ktor server and React interface |
| `common/`, `oauth/` | Shared components and OAuth |

## License

Onvyra is distributed under the **GNU Affero General Public License v3.0 (AGPL-3.0)**. The APKs and corresponding source for each version are provided together on GitHub Releases. If a modified version supports remote network interaction, Section 13 explains how to offer the corresponding source to those users. [Full license](LICENSE)

Third-party licenses and attribution are retained in the corresponding notices. [Application](app/src/main/assets/licenses/NOTICE.txt) · [Android control](android-control/NOTICE.md) · [Skills](app/src/main/assets/builtin_skills/NOTICE.md) · [Analysis skill attribution](app/src/main/assets/builtin_skills/NOTICE-Pentest-Skills.md) · [Cloud drives](THIRD_PARTY_NETDISK_NOTICES.txt) · [Video components](app/src/main/assets/video_extractor/NOTICE.txt) · [Media catalog](app/src/main/assets/movie_catalog/NOTICE.txt)

Maintained by [gegewu26-source](https://github.com/gegewu26-source).
