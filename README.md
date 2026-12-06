# FlowBox

**極簡毛玻璃 Android 全能影音下載、瀏覽與雲端／NAS 串流管理器**

[![Version](https://img.shields.io/badge/Version-v1.0.13-38BDF8?style=flat-square)](CHANGELOG.md)
[![Android](https://img.shields.io/badge/Android-9.0%2B%20(API%2028%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202024.12-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](gradle/libs.versions.toml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg?style=flat-square)](LICENSE)

FlowBox 是以 **Kotlin + Jetpack Compose** 打造的原生 Android 應用程式，結合 **Glassmorphism（即時毛玻璃）** 單手操控體驗、**`yt-dlp` + `aria2c` 16 線程分片加速**、**`libtorrent4j` 邊下邊播**、**靜音去擾嗅探瀏覽器**、**三區手勢播放器**，以及 **Google Drive / WebDAV / SMB 雲端與 NAS 串流歸檔**。

> [!IMPORTANT]
> **法律聲明與使用規範（必讀）**
> 本專案僅供技術研究、個人媒體管理及**合法授權／自有版權內容之離線備份**使用，不包含任何 DRM 解密或技術保護措施規避機制。使用者必須自行遵守所在地著作權法與第三方平台服務條款，所有使用責任由使用者自負。完整雙語條款請參閱 [DISCLAIMER.md](DISCLAIMER.md)。

---

## 目錄

- [核心亮點總覽](#核心亮點總覽)
- [介面與功能頁面逐一詳解](#介面與功能頁面逐一詳解)
  - [1. 懸浮快捷選單（全域導覽核心）](#1-懸浮快捷選單全域導覽核心)
  - [2. YT影音分頁（YT影音）](#2-yt影音分頁yt影音)
  - [3. 下載管理分頁（下載）](#3-下載管理分頁下載)
  - [4. 嗅探瀏覽器分頁（瀏覽器）](#4-嗅探瀏覽器分頁瀏覽器)
  - [5. 內建手勢與全螢幕播放器](#5-內建手勢與全螢幕播放器)
  - [6. 檔案管理分頁（檔案）](#6-檔案管理分頁檔案)
  - [7. 雲端與 NAS 串流分頁（雲端）](#7-雲端與-nas-串流分頁雲端)
  - [8. 設定與外觀中心（Theme Studio）](#8-設定與外觀中心theme-studio)
- [v1.0.13 更新重點](#v1013-更新重點)
- [下載與安裝指南](#下載與安裝指南)
- [本機編譯與 GitHub Actions 自動發版](#本機編譯與-github-actions-自動發版)
- [Google Drive 自訂 OAuth 設定](#google-drive-自訂-oauth-設定)
- [專案架構與安全性](#專案架構與安全性)
- [開源授權與免責聲明](#開源授權與免責聲明)

---

## 核心亮點總覽

- **真・多執行緒加速引擎**：整合 `yt-dlp` 與原生 `aria2c`（`libaria2c.so`），支援最高 **16 線程分片並行下載**；若遇特殊站點不相容則自動無縫回退至 `yt-dlp` 原生引擎。
- **2026 相容性與線上熱更新**：內建適配最新串流策略的多層回退解析順序，並可於設定頁一鍵線上熱更新 `yt-dlp` Nightly 核心，無需頻繁重裝 APK。
- **不擾人的手動串流解析**：移除強制彈出的底部偵測列，改為整合在懸浮快捷選單的「**解析影片**」膠囊，想存時再手動一鍵列出 `m3u8` / `mpd` / `mp4` 串流。
- **跨框架手勢與全螢幕播放器**：統一驅動本機檔案、BT 邊下邊播、NAS 串流與網頁跨框架／Shadow DOM 影片，支援左亮／中下滑退出／右音量三區手勢及橫直向自動切換。
- **4 套毛玻璃主題 × 3 款動態進度條**：支援 Android 12+ 原生即時模糊渲染，兼顧冷色旗艦、極簡白與溫潤日系質感。
- **單機與模擬器雙環境就緒**：正式 Release 版專注 `arm64-v8a` 輕量體積與 R8 最佳化；Debug 版額外封裝 `x86_64` 原生函式庫並延遲載入 BT 引擎，電腦模擬器亦可穩定啟動。

---

## 介面與功能頁面逐一詳解

> 以下介面預覽已依 **FlowBox v1.0.13** 實際介面架構同步更新（包含右下角懸浮球、5 大分頁懸浮快捷選單、16 線程 `aria2c`、無干擾手動嗅探與三區手勢播放器）。

### 4 套毛玻璃主題一覽

| 深色 Obsidian | 淺色 Porcelain | 奶茶色 Milk Tea | 抹茶色 Matcha |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/style-a-obsidian.png" width="190" alt="Obsidian Theme" /> | <img src="docs/screenshots/style-b-porcelain.png" width="190" alt="Porcelain Theme" /> | <img src="docs/screenshots/style-c-milktea.png" width="190" alt="Milk Tea Theme" /> | <img src="docs/screenshots/style-d-matcha.png" width="190" alt="Matcha Theme" /> |

### 1. 懸浮快捷選單（全域導覽核心）

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/floating-menu.png" width="230" alt="Floating Quick Menu" />
</td>
<td valign="top">

FlowBox 捨棄佔據螢幕空間的傳統底部固定工具列，改以**單手可拖曳的毛玻璃懸浮球＋兩段式分類快捷選單**作為全 App 的中樞神經：

- **上層「功能頁面」**：五欄橫向內凹卡片，直覺切換五大核心分頁——**YT影音**、**下載**、**瀏覽器**、**檔案**、**雲端**，並以主題強調色標記目前分頁。
- **下層「附加功能」**：五顆圓角膠囊（Pill）快捷鍵，提供全域即時操作：
  - **我的書籤**：快速開啟與管理常用網頁書籤。
  - **網頁工具**：調整頁面縮放、使用者代理（UA）與輔助動作。
  - **無痕瀏覽**：獨立會話隔離，不保留歷史紀錄與快取。
  - **系統設定**：開啟 `Theme Studio` 外觀、下載執行緒與引擎更新頁。
  - **解析影片**：於瀏覽分頁手動觸發當前頁面的影音串流偵測與下載抽屜。
- **左右滑動切頁**：在空白區塊左右滑動即可順暢切換主分頁，單手操作無死角。

</td>
</tr>
</table>

---

### 2. YT影音分頁（`YT影音`）

<!-- 截圖槽位：docs/screenshots/02-youtube-tab.png -->

專為行動端串流觀看與個人備份整合設計的獨立入口：

- **清爽觀看體驗**：自動過濾頁面干擾性橫幅與影片前／中段廣告元素，並於跳過段落後自動恢復使用者原本的靜音狀態與播放倍速。
- **直覺橫屏全螢幕連動**：
  - 影片播放中將手機轉為橫向，自動進入沈浸式全螢幕播放。
  - 轉回直立方向並穩定後，自動退出全螢幕回到內嵌頁面，不需手動反覆點選角落按鈕。
- **一鍵串流解析下載**：可透過懸浮選單或分享選單直接傳入下載抽屜選擇解析度與音訊格式。

---

### 3. 下載管理分頁（`下載`）

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/format-sheet.png" width="230" alt="Download Format BottomSheet" />
</td>
<td valign="top">

整合 **`yt-dlp` + `FFmpeg` + `aria2c` + `libtorrent4j`** 的雙引擎任務中心：

- **兩段式 iOS 半屏格式抽屜（BottomSheet）**：
  - 上半部提供 `1080p MP4`、`純音訊 MP3`、`最高畫質` 快捷卡，一秒開抓。
  - 展開進階選項後可細選解析度／幀率（`4K` / `2K` / `1080p60` / `720p`）、封裝格式（`MP4` / `MKV` / `WEBM` / `MP3` / `M4A` / `FLAC` / `OPUS`）與外掛／內嵌字幕。
- **`aria2c` 16 線程分片加速**：
  - 支援在下載設定中調整並行執行緒數（最高 **16 線程**），透過 `libaria2c.so` 進行分段並行下載並即時回報速度與進度。
  - 若目標伺服器不支援多連線分段或發生協定異常，系統會自動觸發**安全回退機制**改以原廠單流／內建分段器完成續傳，確保任務成功率。
- **BT / 磁力連結邊下邊播**：
  - 支援 `magnet:` 連結與 `.torrent` 檔案匯入，支援開抓前挑選子檔案。
  - 採用頭尾分片優先的順序下載策略，緩衝達門檻即顯示「**立即播放**」，下載完成後可設定自動停止做種以節省電量與流量。
- **多種觸發入口**：支援系統 Share Sheet 一鍵分享直達、剪貼簿連結偵測、播放清單批次勾選，以及即時顯示「已更新進度／總容量／當前速率」。

</td>
</tr>
</table>

---

### 4. 嗅探瀏覽器分頁（`瀏覽器`）

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/browser-sniffer.png" width="230" alt="Sniffer Browser" />
</td>
<td valign="top">

強調乾淨版面、隱私保護與低干擾操控的內建行動瀏覽器：

- **無干擾手動嗅探設計**：在幕後靜默記錄網頁載入過的 `m3u8`（HLS）、`mpd`（DASH）與 `mp4` 媒體請求，**不主動彈出底部條或懸浮雷達按鈕打斷閱讀**；需要時只需打開懸浮快捷選單點擊「**解析影片**」即可呼叫串流列表。
- **網頁淨化與懸浮橫幅過濾**：
  - 結合網域級阻擋規則與 DOM 觀察器，自動攔截彈跳視窗並清理底部懸浮橫幅、假關閉鈕與干擾覆蓋層，同時精準避開主播放器與正常導覽列。
- **大字體與高顯示比例自動補償**：
  - 針對設定了較大系統字級或顯示縮放的手機，自動套用 `textZoom` 補償與可視寬度溢出檢查（`scrollWidth > clientWidth` 自動等比縮放），保留手動雙指縮放自由度的同時防止網頁破版與右側裁切。
- **加密 Cookie 連動**：登入會員站點後，可選擇將目前工作階段 Cookie 經由 Android Keystore / `EncryptedSharedPreferences` 加密保存，供授權站點的高畫質串流解析使用。

</td>
</tr>
</table>

---

### 5. 內建手勢與全螢幕播放器

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/player.png" width="230" alt="Gesture Fullscreen Player" />
</td>
<td valign="top">

無論是本機影片、BT 邊下邊播、雲端／NAS 串流，或是網頁內的 HTML5 `<video>`（包含跨網域 `iframe` 與 **Shadow DOM** 內的播放器），皆可套用統一手勢體驗：

- **三區不重疊垂直手勢系統**：
  - **左側區域（0% – 30% 螢幕寬度）**：上下滑動調節螢幕亮度。
  - **中央區域（30% – 70% 螢幕寬度）**：向下滑動（`≥ 72dp`）直接退出全螢幕，附帶頂部即時提示膠囊。
  - **右側區域（70% – 100% 螢幕寬度）**：上下滑動調節媒體音量。
- **獨立快捷控制**：
  - 右上角提供獨立 **`X` 退出全螢幕**按鈕（跟隨控制列 HUD 顯示／隱藏，螢幕鎖定時自動隱藏防誤觸）。
  - 支援橫滑精準快轉／倒退、長按畫面 **2.0x** 倍速播放、**`0.5x – 3.0x`** 調速、音軌與字幕切換、記憶上次播放進度。
- **背景與外部連動**：內建 `MediaSessionService` 支援背景音訊播放與鎖屏控制，亦可一鍵外開 **VLC** 或 **MX Player**。

</td>
</tr>
</table>

---

### 6. 檔案管理分頁（`檔案`）

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/files-manager.png" width="230" alt="Files Manager" />
</td>
<td valign="top">

一站式整理已下載媒體與本機資料夾：

- **儲存空間視覺化**：頂部分段色彩條即時統計影片、音訊、圖片、文件與壓縮檔占比，搭配分類快捷格與完整資料夾樹狀瀏覽。
- **完整檔案操作**：支援搜尋、多種排序、多選複製／移動／重新命名／刪除／系統分享。
- **安全壓縮檔檢視（`zip4j`）**：支援在不解壓狀態下預覽 ZIP 內容，解壓縮過程強制驗證路徑邊界以防禦 Zip Slip 路徑遍歷攻擊。
- **影音輕處理工具箱（Media3 Transformer + FFmpeg）**：免開電腦即可一鍵提取 `MP3` / `M4A` 純音訊、進行快速片段裁剪，或轉碼壓縮為 `720p` / `1080p` 方便即時通訊軟體分享。

</td>
</tr>
</table>

---

### 7. 雲端與 NAS 串流分頁（`雲端`）

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/cloud-streaming.png" width="230" alt="Cloud & NAS Streaming" />
</td>
<td valign="top">

專為擁有個人雲端或 Home Lab NAS 的使用者打造：

- **多協定連線支援**：
  - **Google Drive**：透過 REST API 與「自訂 OAuth Client ID」機制直連個人雲端硬碟。
  - **WebDAV（`sardine-android`）**：支援 HTTPS 與區網 NAS 掛載（如 Synology、fnOS、OpenList / Alist 等）。
  - **SMB2 / SMB3（`smbj`）**：支援區網探索與分享資料夾快速掛載。
- **安全本地串流代理（`NanoHTTPD`）**：建立僅綁定 `127.0.0.1` 且每次會話要求隨機 Token 驗證的 HTTP Range 代理伺服器，讓 NAS 或 Google Drive 上的大型影片能直接交由播放器流暢拖曳播放。
- **智慧排程與雙重校驗自動歸檔**：支援「僅在充電＋Wi-Fi 時執行（`WorkManager`）」背景排程，並可設定下載完成後自動上傳歸檔至指定雲端／NAS 資料夾；僅在遠端檔案大小與 `stat` 雙重校驗成功後，才依設定清理本機複本。

</td>
</tr>
</table>

---

### 8. 設定與外觀中心（`Theme Studio`）

<table>
<tr>
<td width="250" valign="top">
<img src="docs/screenshots/theme-settings.png" width="230" alt="Theme Studio Settings" />
</td>
<td valign="top">

於懸浮快捷選單點擊「**系統設定**」進入個人化與核心維護中心：

- **即時預覽切換 4 套毛玻璃主題 × 3 款 Canvas 動態進度條**：

| 主題名稱 | 視覺風格 | 主背景 / 主強調色 | 預設動態進度條 |
| --- | --- | --- | --- |
| **深色 Obsidian** | 液態暗黑毛玻璃（旗艦影院風） | `#0B0D12` / 電光藍 `#38BDF8` ＋ 冰紫 `#818CF8` | 流光漸層條 (`SHIMMER_FLOW`) |
| **淺色 Porcelain** | iOS 經典清透磨砂（極簡原生風） | `#F2F4F8` / 蘋果藍 `#007AFF` ＋ 晴空青 `#34C7F9` | 液態水波膠囊 (`LIQUID_WAVE`) |
| **奶茶色 Milk Tea** | 溫潤奶油柔霧（日系療癒風） | `#F5EFE6` / 焦糖拿鐵 `#B67B52` ＋ 暖杏 `#E3B792` | 脈衝呼吸光條 (`SOFT_PULSE`) |
| **抹茶色 Matcha** | 清新京都晶透（自然舒壓風） | `#EFF4EE` / 抹茶綠 `#5E8B64` ＋ 嫩芽綠 `#95C09A` | 液態水波膠囊 (`LIQUID_WAVE`) |

- **下載與系統維護**：可設定毛玻璃模糊強度、下載並行執行緒數（1–16）、下載完成後行為，並提供「**一鍵更新 `yt-dlp` 核心（Nightly 通道）**」按鈕。

</td>
</tr>
</table>

---

## v1.0.13 更新重點

- **YouTube 解析與熱更新修復**：重構 `yt-dlp` 策略回退順序（優先無 Cookie `android_vr` 與新版相容設定）、移除已失效用戶端參數，並將線上熱更新切換為 `_NIGHTLY` 通道。
- **16 線程 `aria2c` 加速**：正式啟用 `Aria2c` 與 `--downloader libaria2c.so`，支援最高 16 線程並行加速，遇異常時自動回退原生下載器。
- **電腦模擬器啟動修復**：`debug` 建置補齊 `arm64-v8a` + `x86_64` 原生函式庫（包含 `libtorrent4j-android-x86_64`），並改為延遲初始化 BT Session 與 Keystore 損毀容錯恢復。
- **全螢幕與瀏覽器體驗大幅升級**：新增三區不重疊垂直手勢、右上角 `X` 退出鍵、YouTube 橫直向自動全螢幕／退出、跨框架 Shadow DOM 控制、懸浮選單「解析影片」手動觸發，以及大字體排版與懸浮橫幅過濾優化。

完整版本紀錄請參閱 [CHANGELOG.md](CHANGELOG.md)。

---

## 下載與安裝指南

前往本專案的 **Releases** 頁面下載對應環境的 APK：

| 版本檔案 | 適用裝置與架構 | 簽名與最佳化說明 |
| --- | --- | --- |
| `FlowBox-<版本>-release-signed.apk` | **實體 Android 手機／平板**（`arm64-v8a`，Android 9.0+） | 建議日常使用：已啟用 R8 程式碼壓縮與資源最佳化，體積輕巧並使用 Release 金鑰簽名。 |
| `FlowBox-<版本>-debug.apk` | **電腦 Android 模擬器**（`x86_64`）或雙架構測試 | 同時封裝 `arm64-v8a` 與 `x86_64` 原生 `.so` 函式庫，供模擬器或開發除錯使用。 |

> **系統相容性**：需 Android 9.0（API 28）以上；Android 12（API 31）以上系統會自動啟用原生即時模糊毛玻璃效果。

---

## 本機編譯與 GitHub Actions 自動發版

### 系統需求

- **JDK**: OpenJDK 21（編譯相容 Java 17 bytecode）
- **Android SDK**: `compileSdk = 35`、`build-tools;35.0.0`、`platform-tools`
- **Gradle**: 專案內附 Gradle Wrapper `8.11.1`（`./gradlew`）

### 本機指令

```bash
# 執行全模組單元測試
./gradlew testDebugUnitTest

# 編譯 Debug（arm64-v8a + x86_64）與 R8 最佳化 Release APK（arm64-v8a）
./gradlew assembleDebug assembleRelease
```

> **Windows 開發者提示**：若本機路徑包含中文字元，[gradle.properties](gradle.properties) 已啟用 `android.overridePathCheck=true`；若執行單元測試遇到 JVM ClassLoader 路徑問題，可使用 `subst` 掛載純英文虛擬磁碟機後執行。

### GitHub Actions 自動簽名與 Release 發版

[.github/workflows/build-apk.yml](.github/workflows/build-apk.yml) 會在推送至 `main` / `master`、發起 PR 或推送 `v*` 標籤時自動執行單元測試與雙版本建置：

- 一般推送與 PR 會將測試結果與 APK 上傳為 **Actions Artifacts**。
- 推送 `v*` 版本標籤（例如 `v1.0.13`）時，若設定完成簽名 Secrets，Workflow 會自動建立 **GitHub Release** 並附掛已簽名的 `FlowBox-<tag>-release-signed.apk` 與 `FlowBox-<tag>-debug.apk`。

請於 GitHub Repository 的 **Settings → Secrets and variables → Actions** 新增以下 4 個 Secrets：

| Secret 名稱 | 說明 |
| --- | --- |
| `KEYSTORE_BASE64` | 將 `.jks` / `.keystore` 檔轉為無換行 Base64 字串（例如 Linux `base64 -w 0 release.jks`） |
| `KEYSTORE_PASSWORD` | Keystore 密碼 |
| `KEY_ALIAS` | 簽名金鑰別名 |
| `KEY_PASSWORD` | 簽名金鑰密碼 |

> ⚠️ 切勿將 `.jks` 金鑰檔或任何密碼寫入原始碼或提交至 Git 儲存庫。

---

## Google Drive 自訂 OAuth 設定

由於 FlowBox 為獨立發布之開源 Android 專案，未使用統一集中式商業憑證配額，「雲端」分頁支援輸入您自己的 Google Cloud OAuth Client ID：

1. 前往 [Google Cloud Console](https://console.cloud.google.com/) 建立專案並啟用 **Google Drive API**。
2. 於 **APIs & Services → OAuth consent screen** 選擇 `External`，將自己的 Google 帳號加入 **Test users**。
3. 於 **Credentials → Create Credentials → OAuth client ID** 建立憑證（類型可選 Desktop / Installed App 或 Android），取得 `Client ID`（與選填之 `Client Secret`）。
4. 開啟 FlowBox → 切換至 **「雲端」** 分頁 → 新增 **Google Drive**，填入您的 `Client ID`（與選填的 `Client Secret`）完成授權流程。
5. 取得的 Token 會自動透過 Android Keystore 加密儲存於 `EncryptedSharedPreferences`，並支援到期自動更新。

---

## 專案架構與安全性

專案採多模組潔淨架構與手動建構子依賴注入（`FlowBoxAppContainer`），完整架構與威脅模型請參閱 [ARCHITECTURE.md](ARCHITECTURE.md) 與 [SECURITY.md](SECURITY.md)。

```text
:app (com.flowbox.app)          主框架、懸浮快捷選單、5 分頁容器、ShareReceiverActivity、Theme Studio
 ├── :core:model                不可變 Domain Models（Kotlinx Serialization）
 ├── :core:data                 Room DB、EncryptedSharedPreferences 加密憑證庫、Repositories、跨模組 Bridges
 ├── :core:designsystem         4 套毛玻璃 Design Tokens、Haze 渲染元件、3 款 Canvas 動態進度條
 ├── :feature:downloads         yt-dlp / aria2c / Direct HTTP / libtorrent4j 引擎、前景服務、WorkManager 排程
 ├── :feature:browser           安全強化 WebView、m3u8/mpd/mp4 靜默嗅探、元素過濾、Cookie 加密同步
 ├── :feature:player            Media3 ExoPlayer 三區手勢播放器、MediaSession 背景音訊、外開播放器路由
 ├── :feature:files             儲存空間統計、資料夾管理、SafeZipExtractor、Media3/FFmpeg 輕處理
 └── :feature:cloud             Google Drive / WebDAV / SMB2-3、NanoHTTPD 本地串流代理、雙重校驗自動歸檔
```

---

## 開源授權與免責聲明

- **專案授權**：本專案採用 **GNU General Public License v3.0（GPL-3.0）** 開源授權，詳見 [LICENSE](LICENSE)。
- **第三方元件授權**：各上游函式庫歸屬與授權清單請參閱 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- **免責聲明與法律保護**：使用前請詳閱 [DISCLAIMER.md](DISCLAIMER.md)；如有任何權利相關通知或技術疑問，請聯繫 `he46571@gmail.com` 或透過 GitHub Issues 回報。
