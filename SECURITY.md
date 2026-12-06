# FlowBox 1.0 Security Audit & Hardening Report

This document summarizes the security architecture, audited controls, hardening fixes applied for FlowBox 1.0, and the threat model / design trade-offs.

---

## 1. Audited Controls & Hardening Fixes

### 1.1 Android Manifest, Backup & Transport Security

| Control | Status | Implementation Details |
| --- | --- | --- |
| **Disable ADB & Cloud Backup** | Hardened | Set `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `android:dataExtractionRules="@xml/data_extraction_rules"` in `app/src/main/AndroidManifest.xml` so Room databases, `EncryptedSharedPreferences` XML files, and Keystore metadata are excluded from cloud backup and device-to-device transfer. |
| **Network Security Config (HTTPS by Default)** | Hardened | Replaced blanket `android:usesCleartextTraffic="true"` with `android:networkSecurityConfig="@xml/network_security_config"`. Enforces HTTPS with system trust anchors (`cleartextTrafficPermitted="false"`) for all public internet destinations (`yt-dlp` updates, Google Drive OAuth/REST, media platforms, HTTPS WebDAV). Explicitly scopes cleartext HTTP solely to loopback (`127.0.0.1`, `localhost`) for `LocalRemoteStreamProxy` and local LAN mDNS/home domains (`.local`, `.lan`, `.home.arpa`) for user-configured local NAS HTTP WebDAV servers. |
| **Component Export Minimization** | Verified | `DownloadForegroundService` is `android:exported="false"`. `FileProvider` is `android:exported="false"` with `grantUriPermissions="true"`. `MainActivity` (`LAUNCHER`) and `ShareReceiverActivity` (`SEND`/`VIEW` for URLs, `magnet:`, and `.torrent`) are exported as required entrypoints; `ShareReceiverActivity` strictly filters URI schemes (`http`, `https`, `magnet`, and `.torrent` references only) and caps copied `.torrent` streams at 16 MiB. `FlowBoxPlaybackService` is `android:exported="true"` with `<action android:name="androidx.media3.session.MediaSessionService" />` as required by AndroidX Media3 so System UI lock-screen controls, Bluetooth headsets, and Android Auto can bind to the `MediaSession`. |
| **FileProvider Path Scoping** | Hardened | Removed `<cache-path path="." />` from `app/src/main/res/xml/file_paths.xml` so temporary Netscape cookie files (`cacheDir/ytdlp_cookies/`) and staged cloud uploads (`cacheDir/cloud_upload_*`) can never be exposed through `FileProvider`. Restricted `<files-path>` from `.` to `FlowBox/`. Removed insecure `Uri.fromFile` fallback in `ExternalPlayerRouting.launchExternalVlcOrChooser`. |

### 1.2 Secrets, Credentials & Cookie Hygiene

| Control | Status | Implementation Details |
| --- | --- | --- |
| **Encrypted Credential Storage** | Verified | `EncryptedPrefsCredentialStore` uses Android Keystore `MasterKey` (`AES256_GCM`) with `EncryptedSharedPreferences` (`AES256_SIV` key encryption, `AES256_GCM` value encryption). SMB/WebDAV passwords and Google Drive OAuth access/refresh tokens are isolated in `SecureCredentialStore` and never stored in Room `remote_accounts` columns. |
| **Encrypted WebView Cookie Persistence** | Hardened | Hardened `RoomCookieRepository` (wired with `SecureCredentialStore` in `DefaultFlowBoxRepositories`) so synced site cookies are persisted exclusively in `EncryptedSharedPreferences` (`site_cookie::<domain>`) while Room `site_cookies.cookieString` stores an empty placeholder (`""`). Deleting a cookie purges both Room and `SecureCredentialStore`. Netscape cookie export strips `\r`, `\n`, `\t`, and NUL bytes to prevent cookie file injection. Temporary Netscape cookie files created during `yt-dlp` execution are deleted in `finally` blocks. |
| **Zero Secret Logging** | Verified | Full-repository audit confirmed zero `android.util.Log.*`, `println`, or `printStackTrace` calls across all Kotlin modules; raw passwords, OAuth tokens, and cookies are never logged or displayed in UI dialogs (Settings Cookie Manager displays domain and length only). |
| **WebView Sandbox Hardening** | Hardened | `BrowserRoute` enforces `allowFileAccess = false`, `allowContentAccess = false`, `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`, `setGeolocationEnabled(false)`, and `savePassword = false`. `BrowserUrlFormatter.isAllowedWebViewUrl` and `normalizeInput` restrict WebView navigation strictly to `http://` and `https://` with valid hosts and neutralize dangerous schemes (`javascript:`, `file:`, `content:`, `data:`, `intent:`, `vbscript:`). `WebViewCookieSync` refuses non-HTTP(S) URLs. |

### 1.3 Local Proxy, Path Traversal & Command/Argument Injection Prevention

| Control | Status | Implementation Details |
| --- | --- | --- |
| **Loopback-Only Authenticated Stream Proxy** | Verified & Hardened | `LocalRemoteStreamProxy` binds strictly to `127.0.0.1` (never `0.0.0.0`) on an ephemeral port, generates a 256-bit `SecureRandom` per-session token, validates `Authorization: Bearer` or `token` query parameter with constant-time `MessageDigest.isEqual` (`verifyTokenConstantTime`), returns `403 Forbidden` on missing/invalid tokens, rejects NUL bytes and `..` path segments in remote paths, and safely parses HTTP `Range` headers (`206` / `416`). |
| **Zip Slip & Local File Path Safety** | Verified & Hardened | `SafeZipExtractor` performs a 2-pass fail-fast canonical path check (`validateEntryDestination`) rejecting NUL bytes, absolute paths, Windows drive prefixes, `..` segments, and symlink escapes before writing any bytes. `FileOperationsManager` validates single-segment names against NUL/control bytes and path separators, and verifies canonical parent containment on `createDirectory` and `renameItem`. |
| **Download Filename, URL & CLI Argument Safety** | Hardened | Added `DownloadSecuritySanitizer` and wired it into `YtDlpEngine`, `DirectHttpDownloader`, and `TorrentDownloadEngine`: validates `http://`/`https://` URLs with no leading `-` or whitespace/control chars; passes explicit `"--"` end-of-options separator before URLs in `YoutubeDLRequest(listOf("--", safeUrl))`; allowlists container formats and subtitle language tokens; strips CR/LF/NUL from headers and cookies; sanitizes download filenames and verifies canonical directory containment for direct HTTP downloads, yt-dlp output resolution, and `.torrent` relative paths; caps untrusted `.torrent` metadata reads at 16 MiB. |
| **FFmpeg Invocation Hardening** | Hardened | `MediaLightTools.runFfmpegExtractMp3` executes FFmpeg directly via `ProcessBuilder` (no shell), passes `-nostdin` and `-protocol_whitelist file`, prefixes input with `file:` after validating canonical absolute paths (`validateCanonicalLocalPath`), and passes `--` before the output path. |
| **Cloud Path & Local Download Containment** | Hardened | `CloudPathUtils.normalizeRemotePath` strips control characters and resolves `.`/`..` segments via stack normalization so remote paths cannot traverse above configured roots. `CloudViewModel` sanitizes remote item names and untrusted `ContentProvider` `DISPLAY_NAME` values via `CloudPathUtils.sanitizeLocalFileName` and verifies canonical directory containment before writing. `GoogleDriveProvider` escapes JSON payloads with `JsonPrimitive`. |
| **yt-dlp Hot-Update Provenance** | Verified | Bytecode audit of `io.github.junkfood02.youtubedl-android:library:0.13.3` confirmed `YoutubeDL.getInstance().updateYoutubeDL(context)` exclusively queries the official HTTPS GitHub Releases API (`https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest`) and replaces the internal `yt-dlp` binary atomically (with rollback on error). HTTPS enforcement in `network_security_config.xml` prevents downgrade to HTTP. |
| **Auto-Archive Delete-Local Safety** | Verified | `CloudTransferEngine.executeUpload` verifies both the upload response byte count (`uploadedItem.sizeBytes == expectedSize`) and a subsequent remote `provider.stat(...)` existence + exact byte-size check (`verifiedItem.sizeBytes == expectedSize`) before honoring `deleteLocalAfterUpload`. Any failure or size mismatch aborts deletion and preserves the local file. |

### 1.4 Release Build Hardening (R8 / ProGuard)

- Enabled `isMinifyEnabled = true` and `isShrinkResources = true` for `release` builds in `app/build.gradle.kts`.
- Authored explicit keep rules in `app/proguard-rules.pro` for Kotlinx Serialization, Room DAOs/Entities, WorkManager Workers, `youtubedl-android` (+ Jackson), `libtorrent4j` JNI native methods, `smbj` (+ BouncyCastle/MBassador), `sardine-android` (+ SimpleXML), `NanoHTTPD`, `Zip4j`, `Media3`, `OkHttp`, and `AndroidX Security Crypto`.
- Configured optional release APK signing via environment variables (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) in Gradle and `.github/workflows/build-apk.yml`, with guaranteed cleanup of temporary decoded keystores (`if: always()`).

---

## 2. Threat Model & Documented Design Trade-Offs

1. **Loopback & Local LAN Cleartext Exception**:
   - `127.0.0.1` / `localhost` cleartext HTTP is required because Media3 ExoPlayer and external players (VLC) consume seekable SMB/WebDAV/Drive streams through `LocalRemoteStreamProxy`. Risk is mitigated by strict loopback binding (`127.0.0.1`) and 256-bit per-session random bearer/query token authentication checked in constant time.
   - `.local`, `.lan`, and `.home.arpa` cleartext exceptions allow self-hosted home NAS HTTP WebDAV servers without re-enabling cleartext for the public internet. HTTPS (`useTls = true`) remains the default for WebDAV accounts.
2. **`MANAGE_EXTERNAL_STORAGE` Permission**:
   - FlowBox is distributed as a standalone APK featuring a full Android local file manager (directory tree browsing, ZIP extraction, media light-processing). Scoped MediaStore fallback is used gracefully whenever All Files Access is not granted.
3. **Exported `FlowBoxPlaybackService`**:
   - Exported solely for `androidx.media3.session.MediaSessionService` binding as mandated by AndroidX Media3 for lock-screen and Bluetooth media controls.
4. **Embedded `yt-dlp` & `FFmpeg` Native Extraction (`useLegacyPackaging = true`)**:
   - Required by `youtubedl-android` so bundled Python/FFmpeg binaries can be executed from the app's private `nativeLibraryDir` / `noBackupFilesDir`.
