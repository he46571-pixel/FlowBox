# 第三方開源元件與授權聲明 / Third-Party Notices

FlowBox（依 **GNU General Public License v3.0** 授權）在建置與執行期間使用下列第三方開源專案，謹此列出各元件名稱、用途與其原始授權條款並致謝：

| 元件名稱 | 版本 | 授權條款 | 主要用途 | 專案連結 |
| --- | --- | --- | --- | --- |
| **youtubedl-android** (`library` / `ffmpeg` / `aria2c`) | `0.18.1` | GPL-3.0 | Android 端執行 `yt-dlp`、`FFmpeg` 與 `aria2c` 核心 | https://github.com/yausername/youtubedl-android |
| **yt-dlp** | 內建＋Nightly 熱更新 | Unlicense | 公開影音串流資訊解析與下載 | https://github.com/yt-dlp/yt-dlp |
| **aria2** | 隨 `youtubedl-android` 封裝 | GPL-2.0+ | 多連線 HTTP/HTTPS 分片加速引擎（`libaria2c.so`） | https://github.com/aria2/aria2 |
| **FFmpeg** | 隨 `youtubedl-android` 封裝 | LGPL / GPL | 影音封裝合併、音軌提取與轉檔 | https://ffmpeg.org/ |
| **libtorrent4j** | `2.1.0-39` | MIT | BitTorrent / Magnet 協定處理與順序串流引擎 | https://github.com/aldenml/libtorrent4j |
| **AndroidX Media3** (`exoplayer` / `hls` / `dash` / `ui` / `session` / `transformer`) | `1.5.1` | Apache-2.0 | 統一媒體播放引擎、背景播放 Session 與本地轉檔 | https://github.com/androidx/media |
| **Haze** | `1.1.1` | Apache-2.0 | Jetpack Compose 即時毛玻璃（Glassmorphism）模糊渲染 | https://github.com/chrisbanes/haze |
| **Coil** (`coil-compose`) | `2.7.0` | Apache-2.0 | 非同步圖片與縮圖載入快取 | https://github.com/coil-kt/coil |
| **OkHttp** | `4.12.0` | Apache-2.0 | HTTP/HTTPS 用戶端與斷點續傳請求 | https://square.github.io/okhttp/ |
| **smbj** | `0.13.0` | Apache-2.0 | SMB2 / SMB3 區網共享檔案存取 | https://github.com/hierynomus/smbj |
| **sardine-android** | `0.9` | Apache-2.0 | WebDAV 雲端／NAS 存取用戶端 | https://github.com/thegrizzlylabs/sardine-android |
| **zip4j** | `2.11.5` | Apache-2.0 | 安全 ZIP 壓縮檢視與防 Zip Slip 解壓縮 | https://github.com/srikanth-lingala/zip4j |
| **NanoHTTPD** | `2.3.1` | BSD-3-Clause | 僅綁定 `127.0.0.1` 之本地端 HTTP Range 串流代理 | https://github.com/NanoHttpd/nanohttpd |
| **Jetpack Compose / AndroidX / Room / WorkManager / Security Crypto** | BOM `2024.12.01` | Apache-2.0 | 原生 UI、本地資料庫、背景排程與 Android Keystore 加密儲存 | https://developer.android.com/jetpack |
| **Kotlin / Kotlinx Coroutines / Serialization** | `2.0.21` / `1.9.0` / `1.7.3` | Apache-2.0 | 程式語言、非同步協程與 JSON 序列化 | https://kotlinlang.org/ |

---

## 授權相容性說明

- 由於本專案封裝使用了採 **GPL-3.0** 授權的 `youtubedl-android` 與採 **GPL-2.0+** 授權的 `aria2`，故 FlowBox 本身亦以 **GNU General Public License v3.0（[LICENSE](LICENSE)）** 釋出完整原始碼，確保完全遵守所有上游開源授權義務。
- 上述各第三方套件之著作權與專利授權均歸屬其原作者與維護團隊。
