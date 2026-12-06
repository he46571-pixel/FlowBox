# FlowBox 1.0 — Android Native Architecture & Ownership Guide

FlowBox 1.0 is a multi-module **Kotlin + Jetpack Compose** native Android APK (`compileSdk = 35`, `minSdk = 28`, `targetSdk = 35`, `arm64-v8a`, package `com.flowbox.app`) built with **manual constructor DI** (`FlowBoxAppContainer`) and zero Dagger/Hilt annotation-processor friction.

---

## 1. Environment & Build Verification

- **Java**: OpenJDK 21 (`/usr/local/bin/java`)
- **Android SDK**: `/home/he00737716/Android/Sdk` (`platform-tools`, `platforms;android-35`, `build-tools;35.0.0`) configured via `local.properties`
- **Gradle Wrapper**: Gradle `8.11.1` (`./gradlew`)
- **Standard Verification Command**:
  ```bash
  ./gradlew assembleDebug testDebugUnitTest
  ```
- **Output APK**: `app/build/outputs/apk/debug/app-debug.apk`

---

## 2. Module Graph & Dependency Rules

```text
:app (com.flowbox.app)
 ├── :core:model          [LOCKED Wave-1 domain contracts]
 ├── :core:data           [LOCKED Wave-1 repositories, Room DB, SecureCredentialStore, bridges, DI container]
 ├── :core:designsystem   [4-theme iOS glass design system + Haze + 3 Canvas dynamic progress bars]
 ├── :feature:downloads   [yt-dlp + libtorrent4j + ForegroundService + WorkManager scheduler + Format BottomSheet]
 ├── :feature:browser     [Sniffing WebView + Cookie sync + Bookmarks]
 ├── :feature:player      [Media3 ExoPlayer + gestures + MediaSession audio + NanoHTTPD proxy + VLC handoff]
 ├── :feature:files       [Storage analytics + local file manager + Zip4j + Media3 Transformer / FFmpeg light-tools]
 └── :feature:cloud       [Google Drive REST/OAuth + WebDAV Sardine + SMB2/3 smbj + Auto-Archive + remote stream proxy]
```

### Strict Dependency Hygiene
- **NEVER** add retired `com.arthenica:ffmpeg-kit-*` artifacts.
- Media merging & light-processing use **`io.github.junkfood02.youtubedl-android:ffmpeg`** and **`androidx.media3:media3-transformer`**.
- All dependencies are declared in `gradle/libs.versions.toml`. Do **NOT** modify `settings.gradle.kts`, root `build.gradle.kts`, `gradle/libs.versions.toml`, `:core:model`, or `:core:data` without `@coordinator` approval.
- Do **NOT** touch `.stitch/` (owned by Stitch UI workers).

---

## 3. Non-Overlapping Wave-2 Developer Ownership Matrix

Each Wave-2 developer owns completely disjoint directories so all 5 can work in parallel with **zero file conflicts**:

| Wave-2 Dev | Exclusively Owned Paths | Responsibilities |
| --- | --- | --- |
| **`ui-theme-dev`** | `core/designsystem/**`<br>`app/src/main/java/com/flowbox/app/**`<br>`app/src/main/res/**` | 4-theme iOS Glass Design System (`OBSIDIAN`, `PORCELAIN`, `MILK_TEA`, `MATCHA` matching `.stitch/metadata.json`), Haze glass cards/sheets, 3 Canvas dynamic progress bars (`SHIMMER_FLOW`, `LIQUID_WAVE`, `SOFT_PULSE`), 4-tab floating glass bottom bar, Settings & Theme Studio screen, `MainActivity`, `ShareReceiverActivity`, and registering feature bridges in `FlowBoxApplication`. |
| **`downloader-dev`** | `feature/downloads/**` | `DownloadsRoute`, `DownloadFormatBottomSheet`, `yt-dlp` analyzer & hot-updater (`youtubedl-android`), direct HTTP multi-part downloader, `libtorrent4j` magnet/torrent engine (file picker, sequential streaming, auto-stop seeding), ForegroundService (`dataSync`) with progress notification, WorkManager smart scheduler (charging + Wi-Fi window), clipboard banner, and concrete `DownloadEngineBridge` implementation. |
| **`browser-player-dev`** | `feature/browser/**`<br>`feature/player/**` | `BrowserRoute` (single-hand WebView, bookmarks, `m3u8`/`mpd`/`mp4` request sniffer pill, Cookie sync to `CookieRepository`) and `PlayerRoute` (Media3 ExoPlayer with HLS/DASH, brightness/volume/seek/2x-long-press gestures, speed `0.5x–3.0x`, subtitles, audio track switching, resume position, MediaSession background audio service, local HTTP proxy for BT/external VLC handoff). |
| **`files-tools-dev`** | `feature/files/**` | `FilesRoute` (iOS segmented storage analytics card, quick category grid, full local directory tree + search/sort/grid-list toggle, copy/move/rename/delete/share, Zip4j viewer & extractor, media light-processing via `Media3 Transformer` / `youtubedl-android:ffmpeg`: extract MP3/M4A, lossless trim, 720p/1080p compress & share, batch upload trigger via `CloudSyncBridge`). |
| **`cloud-sync-dev`** | `feature/cloud/**` | `CloudRoute` (Google Drive REST + OAuth/custom Client ID, WebDAV via `sardine-android`, SMB2/3 via `smbj` + LAN mDNS/NetBIOS discovery, remote directory browsing/CRUD, bidirectional background transfer via WorkManager, auto-archive + optional delete-local worker, NanoHTTPD seekable `RemoteStreamBridge`, and `CloudSyncBridge` implementation). |

> **Locked Shared Files (Read-Only for Wave-2 Devs):**
> - `core/model/**`
> - `core/data/**`
> - `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `local.properties`
> - `.stitch/**`

---

## 4. Locked Cross-Module Contracts

### 4.1 Locked Feature Composable Entrypoints
`ui-theme-dev` wires these in `:app`, and feature devs implement them inside their own modules without breaking signatures:

- `com.flowbox.feature.downloads.DownloadsRoute(appContainer, onOpenPlayer, onOpenFormatSheet, onOpenSettings, modifier)`
- `com.flowbox.feature.downloads.DownloadFormatBottomSheet(initialUrl, appContainer, onDismiss, onStarted, modifier)`
- `com.flowbox.feature.browser.BrowserRoute(appContainer, onOpenFormatSheet, onOpenSettings, modifier)`
- `com.flowbox.feature.player.PlayerRoute(item, appContainer, onBack, modifier)`
- `com.flowbox.feature.files.FilesRoute(appContainer, onOpenPlayer, onOpenSettings, modifier)`
- `com.flowbox.feature.cloud.CloudRoute(appContainer, onOpenPlayer, onOpenSettings, modifier)`

### 4.2 Locked Design System Primitives (`:core:designsystem`)
Feature modules may rely on these stable symbols (which `ui-theme-dev` enhances visually without breaking signatures):

- `FlowBoxColors`, `FlowBoxPalettes`, `LocalFlowBoxColors`
- `FlowBoxTheme(preset: AppThemePreset, content)`
- `FlowBoxGlassCard(modifier, cornerRadius, content)`
- `FlowBoxDynamicProgressBar(progress, style, modifier, isActive)`

### 4.3 Runtime Bridges (`:core:data`)
To avoid circular dependencies between feature modules:
1. `downloader-dev` exposes a concrete class implementing `DownloadEngineBridge`.
2. `cloud-sync-dev` exposes concrete classes implementing `RemoteStreamBridge` and `CloudSyncBridge`.
3. `ui-theme-dev` (in `FlowBoxApplication.onCreate()`) assigns those concrete instances onto `appContainer.downloadEngineBridge`, `appContainer.remoteStreamBridge`, and `appContainer.cloudSyncBridge`.
4. All repositories are accessed via `appContainer.repositories.*` (`downloads`, `settings`, `remoteAccounts`, `autoArchive`, `cookies`, `bookmarks`, `playbackHistory`, `cloudTransfers`).
5. For unit tests and Compose previews, use `InMemoryFlowBoxRepositories()` and `InMemoryCredentialStore()`.
