# FlowBox

**極簡毛玻璃 Android 全能影音下載、瀏覽與雲端／NAS 串流管理器**

[![Version](https://img.shields.io/badge/Version-v1.0.14-38BDF8?style=flat-square)](CHANGELOG.md)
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
- [v1.0.14 更新重點](#v1014-更新重點)
- [v1.0.13 更新重點](#v1013-更新重點)
- [下載與安裝指南](#下載與安裝指南)
- [本機編譯與 GitHub Actions 自動發版](#本機編譯與-github-actions-自動發版)
- [Google Drive 自訂 OAuth 設定](#google-drive-自訂-oauth-設定)
- [專案架構與安全性](#專案架構與安全性)
- [開源授權與免責聲明](#開源授權與免責聲明)

---

## 核心亮點總覽

- **真・多執行緒加速引擎**：整合 `yt-dlp` 與原生 `aria2c`（`libaria2c.so`），支援最高 **16 線程分片並行下載**；若遇特殊站點不相容則自動無縫回退至 `yt-dlp` 原生引擎。
- **2026 相容性與自動熱更新**：內建適配最新串流策略的多層回退解析順序，`yt-dlp` 核心預設開啟自動更新（啟動時背景檢查、解析失敗自動更新重試一次），離線時自動以內建版繼續；也可於設定頁手動一鍵更新 Nightly 核心，無需頻繁重裝 APK。
- **智慧開啟路由與內建閱讀器**：雲端／本機檔案依類型自動分流——HTML 內建預覽、影片直達播放器、音樂可選迷你播放器、PDF／圖片／純文字／Office 文件（docx／xlsx／pptx）皆有內建閱讀器，並可記住每類檔案的預設開啟方式。
- **YT 音樂專屬分頁**：YT影音底部列右下角改為「YT 音樂」一鍵切換 YouTube Music，沿用去廣告、背景播放與解析下載；頂部另有浮動極簡圖示膠囊（字體 −／+、下載），上滑隱藏、下滑顯示。
- **不擾人的手動串流解析**：移除強制彈出的底部偵測列，改為整合在懸浮快捷選單的「**解析影片**」膠囊，想存時再手動一鍵列出 `m3u8` / `mpd` / `mp4` 串流。
- **跨框架手勢與全螢幕播放器**：統一驅動本機檔案、BT 邊下邊播、NAS 串流與網頁跨框架／Shadow DOM 影片，支援左亮／中下滑退出／右音量三區手勢及橫直向自動切換。
- **4 套毛玻璃主題 × 3 款動態進度條**：支援 Android 12+ 原生即時模糊渲染，兼顧冷色旗艦、極簡白與溫潤日系質感。
- **單機與模擬器雙環境就緒**：正式 Release 版專注 `arm64-v8a` 輕量體積與 R8 最佳化；Debug 版額外封裝 `x86_64` 原生函式庫並延遲載入 BT 引擎，電腦模擬器亦可穩定啟動。

---

## 介面與功能頁面逐一詳解

> 以下介面預覽已依 **FlowBox v1.0.14** 實際介面架構同步更新（包含右下角懸浮球、5 大分頁懸浮快捷選單、16 線程 `aria2c`、無干擾手動嗅探與三區手勢播放器）。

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
- **YT影音專屬功能區（僅 YT影音分頁）**：在 YT影音分頁時，於「功能頁面」與「附加功能」之間顯示「YT影音（專屬功能）」分區，收納原底部 `⋮` 選單全部 12 項功能（上一頁、通知中心、重新整理、強效去廣告含已擋計數、背景保活開關、清單模式循環、跳至下一首、電腦版網頁切換、嗅探／解析網頁、Cookie 同步、手動匯入 Cookie、外觀與系統設定），下方分區可捲動，大小字體皆不溢位；另附「網頁字體縮放」−／+ 控制列。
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
- **YT 音樂專屬分頁**：底部列右下角改為「YT 音樂」按鈕，一鍵切換 YouTube Music，完整沿用去廣告、背景播放、網頁字體縮放與懸浮選單「解析影片」下載功能；YT 音樂頂部「開啟應用程式」按鈕已隱藏，避免大字體下與標題列重疊。
- **頂部浮動極簡圖示膠囊**：YT影音／YT 音樂頁面頂部中央浮動 28dp 半透明暗色純圖示膠囊，內含字體 −（縮小）、+（放大）與下載圖示（解析當前影片或音樂）；頁面向上滑動時自動隱藏，向下滑動或回到頂端時自動顯示，全螢幕播放時亦自動隱藏。
- **YouTube 網頁字體縮放**：於設定頁新增「YouTube 網頁字體縮放」−／+ 控制列（預設 110%，可調 75%–160%），並同步納入設定檔 JSON 匯出／匯入備份；調整後即時生效，不需重新載入網頁。
- **功能選單收進懸浮選單**：底部專屬列不再顯示 `⋮` 按鈕，僅保留「首頁／Shorts／訂閱／個人」與「YT 音樂」；全部 12 項功能改由懸浮快捷選單的「YT影音（專屬功能）」分區操作。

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
- **大字體顯示優化**：頂列右上角設定齒輪已移除（設定改由懸浮選單「系統設定」進入），頂列晶片（速率／線程／網路）與四個分頁標籤（進行中／排程中／已完成／傳輸紀錄）改為橫向捲動，大字體下文字完整不截斷；嗅探／剪貼簿偵測列支援換行與兩列結構。
- **非影音檔案正確顯示**：已完成項目依真實副檔名顯示標籤（如 APK · HTTP、ZIP · HTTP、PDF · HTTP），不再誤顯示 `1080p MP4`；操作按鈕依類型顯示——APK 顯示「安裝」、影音顯示「播放」、其他檔案顯示「開啟」並連動內建閱讀器或外部 App；偵測到直連非影音網址時直接顯示「原始檔案（副檔名）」並隱藏影片專用畫質選項。
- **APK 安裝權限引導**：開啟 `.apk` 時會檢查安裝未知應用程式授權，未授權則引導開啟系統開關，已授權則直接呼叫系統套件安裝程式。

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
- **橫向全螢幕介面精簡**：直立模式完整保留原有三排控制面板；橫向模式改為單條緊湊底部列（緩衝進度條＋播放／暫停、上一集／下一集、時間、倍速、CC 字幕音軌、鎖定、切換直立、⋯ 更多），其餘進階功能（+85s 跳過片頭、背景聽、畫面比例、小窗／PiP、沉浸全屏、截圖、音量增強、播放模式、睡眠定時）收納至「更多播放控制」底部選單，讓橫向視訊畫面保持清晰開闊。
- **返回鍵轉 App 內浮動小窗**：播放影片時按手機系統返回鍵，影片縮成 App 內右下角可拖曳的浮動小窗（背景維持在目前 FlowBox 頁面），小窗附帶「✕ 關閉」、「暫停／播放」與「點擊展開全螢幕」；關閉小窗後立即停止播放並留在目前頁面（播放器內的「小窗／PiP」鈕仍保留系統級跨 App 子母畫面）。
- **杜絕背景幽靈播放**：退出播放器時強制暫停；將 App 從最近任務滑掉時立即停止影片播放與前景服務，僅「音樂迷你播放器」作用中時保留背景播放。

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
- **智慧開啟路由與內建閱讀器**：點擊檔案依類型自動分流——HTML 內建網頁預覽（支援頂部列一鍵切換「網頁預覽 ↔ 原始碼檢視」，同資料夾 `.css`／`.js`／圖片／字型完整載入）、影片直達內建播放器、音樂可選內建迷你播放器（背景播放）或外部播放器、PDF 內建閱讀器（分頁渲染、雙指縮放、雙擊放大）、圖片內建檢視器（雙指縮放、拖曳平移、雙擊放大）、純文字／程式碼／設定檔／字幕內建等寬字型閱讀器（行號顯示、一鍵複製全文，自動辨識 UTF-8／Big5／GBK 避免中文亂碼）、Office 文件（`.docx`／`.xlsx`／`.pptx`，另支援 `.odt`／`.epub`／`.csv`／`.tsv`）內建輕量閱讀器；壓縮檔與安裝檔直接呼叫外部對應 App 開啟。
- **記住預設開啟方式**：各類檔案選擇對話框提供「記住此類型檔案的選擇」勾選框，下次自動套用；設定頁可一鍵「重設檔案預設開啟方式」恢復每次詢問。
- **檔案分頁開啟大幅提速**：移除 MediaStore 游標迴圈內逐筆系統呼叫並改為並行掃描，分類切換改由記憶體快取篩選（秒開），冷啟／切回加入防抖避免重複掃描。
- **刪除後保留捲動位置**：刪除檔案後直接由記憶體清單移除項目並維持目前列表捲動位置，不再整頁重刷跳回頂端。
- **上傳選單放大與防誤觸**：「上傳至雲端／NAS」底部彈窗高度由 78% 提升至 94%，並改為僅限頂部拖曳條／標題列可向下滑動關閉（右上角新增 ✕ 關閉鈕），避免清單捲動時誤觸關閉。
- **萬用字元搜尋**：支援 `*.pdf`、`*.docx`、`*.mp4`、`.apk` 等副檔名萬用字元搜尋（空白分隔多組），一般關鍵字同時比對檔案名稱與副檔名。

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
- **智慧開啟路由**：雲端檔案點擊依類型自動分流，HTML 透過虛擬網域攔截即時串流同目錄資源完整預覽，PDF 自動暫存快取後以內建閱讀器開啟，音樂可選內建迷你播放器（自動將同資料夾音訊組成歌單，背景播放）。
- **雲端搜尋與萬用字元**：路徑麵包屑列下方新增搜尋列，預設即時過濾目前資料夾；旁邊「含子資料夾」切換鈕開啟後自動遞迴掃描子資料夾、漸進顯示結果並於副標題顯示相對子資料夾路徑，支援隨時「停止」與快取免重複爬掃；另支援 `*.pdf`、`*.docx`、`*.mp4`、`.apk` 等副檔名萬用字元搜尋。
- **雲端檔案排序**：支援名稱／修改日期／檔案大小／新增日期／類型五種排序依據，升降冪自由切換，設定會記住；新增日期由 WebDAV／SMB／Google Drive 各協定補齊，未提供時自動回退修改日期。
- **雲端傳輸即時速度**：傳輸進度條即時疊加下載速度，「同步中 (N)」膠囊與「雙向傳輸佇列」標題同步顯示總速度；四種配色皆保持高對比可讀。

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

- **下載與系統維護**：可設定毛玻璃模糊強度、下載並行執行緒數（1–16）、下載完成後行為，並提供「**自動更新 `yt-dlp` 核心**」開關（預設開啟：啟動時背景檢查、解析失敗自動更新重試一次，離線時以內建版繼續）與「**一鍵更新 `yt-dlp` 核心（Nightly 通道）**」按鈕。
- **YouTube 網頁字體縮放**：於設定頁新增「YouTube 網頁字體縮放」−／+ 控制列（預設 110%，可調 75%–160%），並同步納入設定檔 JSON 匯出／匯入備份。
- **重設檔案預設開啟方式**：一鍵清除各類檔案「記住的預設開啟方式」，恢復每次詢問。

</td>
</tr>
</table>

---

## v1.0.14 更新重點

- **智慧開啟路由與內建閱讀器**：雲端／本機檔案依類型自動分流——HTML 內建預覽（含同目錄資源完整載入）、影片直達播放器、音樂可選迷你播放器、PDF／圖片／純文字／Office 文件（docx／xlsx／pptx，另支援 odt／epub／csv／tsv）皆有內建閱讀器，並可記住每類檔案的預設開啟方式。
- **底部音樂迷你播放器與背景播放**：點選音樂自動把同資料夾音訊組成歌單，底部迷你列顯示曲名與序號，支援背景播放、鎖屏／通知列控制，右滑關閉、點擊展開完整播放器。
- **YT 音樂專屬分頁**：YT影音底部列右下角改為「YT 音樂」一鍵切換 YouTube Music，沿用去廣告、背景播放與解析下載；頂部另有浮動極簡圖示膠囊（字體 −／+、下載），上滑隱藏、下滑顯示。
- **YouTube 選單整合進懸浮選單**：YT影音分頁底部 `⋮` 按鈕移除，全部 12 項功能改由懸浮快捷選單「YT影音（專屬功能）」分區操作；YouTube 字體縮放新增 −／+ 設定（預設 110%，75%–160%），設定頁與懸浮選單皆可調。
- **yt-dlp 自動更新（預設開啟）**：啟動時背景檢查新版，解析或下載失敗時自動更新並重試一次（排除取消、僅 Wi-Fi 暫停與 HTTP 429 限流），離線時直接以內建版繼續；設定頁可開關。
- **雲端搜尋與萬用字元**：雲端新增搜尋列（可含子資料夾遞迴搜尋），全分頁支援 `*.pdf`、`*.mp4` 等副檔名萬用字元搜尋；雲端檔案支援名稱／修改日期／檔案大小／新增日期／類型五種排序、升降冪切換並記憶設定。
- **雲端傳輸即時速度**：進度條即時疊加下載速度，佇列標題與「同步中 (N)」膠囊同步顯示總速度，四種配色皆清晰可讀。
- **播放器體驗升級**：橫向全螢幕改為單條緊湊底部列，進階功能收進「更多播放控制」；按返回鍵縮成 App 內右下角浮動小窗，關閉即停播，杜絕背景幽靈播放。
- **下載與檔案管理優化**：下載頁大字體下晶片與分頁標籤可橫向捲動、設定齒輪移除；非影音檔案正確顯示副檔名標籤，APK 顯示「安裝」並引導開啟安裝權限；檔案分頁掃描大幅提速、分類切換秒開；刪除檔案後保留捲動位置；上傳選單放大至 94% 並防誤觸關閉。
- **修復 Facebook 與 Bilibili 解析下載失敗**：自動展開 `b23.tv`、`fb.watch` 與 `facebook.com/share/r/` 分享連結並改用桌面版請求標頭（防止 Bilibili 轉跳 `/en` 首頁），yt-dlp 失敗時自動啟用直接串流備援解析與下載。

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
