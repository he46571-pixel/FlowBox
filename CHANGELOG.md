# 更新日誌 / Changelog

本文件記錄 **FlowBox** 各版本的主要功能演進、效能調校與錯誤修復。

---

## [v1.0.14] - 2026-12-08

### 新增與強化（Added & Improved）
- **智慧開啟路由與內建閱讀器**：雲端／本機檔案依副檔名與 MIME 類型自動分流——HTML 內建網頁預覽（支援頂部列一鍵切換「網頁預覽 ↔ 原始碼檢視」，同目錄 `.css`／`.js`／圖片／字型完整載入）、影片直達內建播放器、音樂可選內建迷你播放器（背景播放）、PDF 內建閱讀器（`PdfRenderer` 分頁渲染、雙指縮放、雙擊放大）、圖片內建檢視器、純文字／程式碼／設定檔／字幕內建等寬字型閱讀器（行號顯示、一鍵複製全文，自動辨識 UTF-8／Big5／GBK）、Office 文件（`.docx`／`.xlsx`／`.pptx`，另支援 `.odt`／`.epub`／`.csv`／`.tsv`）內建輕量閱讀器（零額外 APK 肥大依賴）。
- **記住預設開啟方式**：各類檔案選擇對話框新增「記住此類型檔案的選擇」勾選框，下次自動套用；呼叫外部軟體改用直接 `ACTION_VIEW`（無強制 chooser），讓 Android 系統提供「僅限一次／一律」固定單一外部軟體；設定頁新增「重設檔案預設開啟方式」。
- **底部音樂迷你播放器與背景播放**：點選音樂並選擇「內建迷你播放器」時，自動將同一資料夾內的音訊檔案組合成播放清單；整合 `FlowBoxPlayerHolder` 與 `FlowBoxPlaybackService`（`MediaSessionService`），支援背景持續播放與鎖屏／通知列媒體控制；迷你播放器懸浮於底部導覽膠囊上方，支援播放／暫停、上一首、下一首、向右滑動關閉與點擊展開完整播放器。
- **YT 音樂專屬分頁**：將 `YouTubeDedicatedBottomBar` 右下角原本的「下載」按鈕替換為「YT 音樂」分頁按鈕（`YouTubeNavTab.MUSIC` → `https://music.youtube.com`），完整沿用去廣告、背景播放、網頁字體縮放與懸浮選單「解析影片」下載功能；YT 音樂頂部「開啟應用程式」按鈕已隱藏。
- **YT／YT 音樂頂部浮動極簡圖示膠囊**：移除獨立頂部列，改為 28dp 半透明暗色極簡純圖示膠囊，精準浮動置中於頂部導覽列中央空白處，內含 −（縮小文字）、+（放大文字）與下載圖示；頁面向上滑動自動隱藏，向下滑動或回到頂端自動顯示，全螢幕播放時亦自動隱藏。
- **YouTube 字體縮放設定**：於 `AppSettings` 新增 `youtubeTextZoomPercent`（預設 110%，可調 75%–160%），並同步納入設定檔 JSON 匯出／匯入備份；設定頁與 YT 分頁懸浮快捷選單皆提供 −／+ 控制列，調整後即時寫入 WebView `settings.textZoom`，不需重新載入網頁。
- **YouTube 選單整合進懸浮選單**：YT影音分頁底部 `⋮` 按鈕移除，全部 12 項功能改由懸浮快捷選單「YT影音（專屬功能）」分區操作，僅在 YT影音分頁顯示，下方分區可捲動。
- **yt-dlp 自動更新（預設開啟）**：啟動時背景檢查新版，解析或下載失敗時自動更新並重試一次（排除取消、僅 Wi-Fi 暫停與 HTTP 429 限流），離線時直接以內建版繼續；設定頁可開關，也可手動一鍵更新 Nightly 核心。
- **雲端搜尋與萬用字元**：雲端路徑麵包屑列下方新增搜尋列，預設即時過濾目前資料夾；「含子資料夾」切換鈕開啟後自動遞迴掃描子資料夾、漸進顯示結果並於副標題顯示相對子資料夾路徑，支援隨時「停止」與快取免重複爬掃；跨分頁統一支援 `*.pdf`、`*.docx`、`*.mp4`、`.apk` 等副檔名萬用字元搜尋。
- **雲端檔案排序**：支援名稱／修改日期／檔案大小／新增日期／類型五種排序依據，升降冪自由切換，設定會記住；新增日期由 WebDAV／SMB／Google Drive 各協定補齊，未提供時自動回退修改日期。
- **雲端傳輸即時速度**：傳輸進度條即時疊加下載速度，「同步中 (N)」膠囊與「雙向傳輸佇列」標題同步顯示總速度；四種配色皆保持高對比可讀。
- **橫向全螢幕播放器介面精簡**：直立模式完整保留原有三排控制面板；橫向模式改為單條緊湊底部列，進階功能收納至「更多播放控制」底部選單。
- **返回鍵轉 App 內浮動小窗**：播放影片時按系統返回鍵，影片縮成 App 內右下角可拖曳的浮動小窗（背景維持在目前 FlowBox 頁面），小窗附帶「✕ 關閉」、「暫停／播放」與「點擊展開全螢幕」；關閉小窗後立即停止播放並留在目前頁面。
- **下載頁大字體顯示優化**：移除頂列右上角設定齒輪，頂列晶片與四個分頁標籤改為橫向捲動，大字體下文字完整不截斷；嗅探／剪貼簿偵測列支援換行與兩列結構。
- **下載區非影音檔案顯示**：依真實副檔名辨識非影音檔案（如 APK · HTTP、ZIP · HTTP、PDF · HTTP），不再誤顯示 `1080p MP4`；已完成項目操作按鈕依類型顯示（APK「安裝」、影音「播放」、其他檔案「開啟」）。
- **檔案分頁掃描大幅提速**：移除 MediaStore 游標迴圈內逐筆系統呼叫並改為並行掃描，分類切換改由記憶體快取篩選（秒開），冷啟／切回加入防抖避免重複掃描。
- **刪除後保留捲動位置**：刪除檔案後直接由記憶體清單移除項目並維持目前列表捲動位置，不再整頁重刷跳回頂端（本機與雲端皆適用）。
- **上傳選單放大與防誤觸**：「上傳至雲端／NAS」底部彈窗高度由 78% 提升至 94%，並改為僅限頂部拖曳條／標題列可向下滑動關閉（右上角新增 ✕ 關閉鈕）。

### 修復（Fixed）
- **修復編譯問題**：於 `RoomRepositories.kt` 補上 `import com.flowbox.core.model.CloudTransferStatus`，解決 `RoomCloudTransferRepository` 編譯失敗。
- **修復 Office 文件空白顯示**：修正 `OfficeDocumentHtmlConverter` 中 `XmlPullParser` 未啟用 `isNamespaceAware = true` 導致 `w:p`、`w:t`、`a:t` 等帶前綴標籤被全部跳過的問題，改用 `localName()` 與 `attrValue()` 完整解析；補上 Word（`.docx`）與 PowerPoint（`.pptx`）內嵌圖片（Base64 Data URI）顯示支援。
- **修復背景幽靈播放**：`PlayerRoute.handleExit()` 於非音樂迷你播放器模式下退出時強制暫停播放器；`FlowBoxPlaybackService.onTaskRemoved()` 僅在「音樂迷你播放器」作用中時保留背景播放，若將 App 從最近任務滑掉則立即停止影片播放與前景服務。
- **修復懸浮選單「解析影片」誤跳轉**：於 `FloatingQuickMenu.onParseVideo` 加入分頁判斷，位於 YT影音分頁時直接呼叫當前 YT 頁面的 `actions.onOpenStreams()` 進行解析；僅於瀏覽器或其他分頁時才開啟瀏覽器分頁的影音解析。
- **修復 APK 安裝權限**：於 `AndroidManifest.xml` 補上 `android.permission.REQUEST_INSTALL_PACKAGES` 權限；開啟 `.apk` 時檢查 `canRequestPackageInstalls()`，未授權則引導開啟系統「允許安裝未知應用程式」開關。
- **修復 Facebook 與 Bilibili 解析下載失敗**：自動展開 `b23.tv` 短網址並將 `m.bilibili.com/video/...` 標準化為 `www.bilibili.com/video/...`（保留分集 `p=` 參數），強制桌面版 User-Agent／Referer／`Accept-Language: zh-CN`，避免被官方 302 轉跳至 `https://www.bilibili.com/en` 導致 `Unsupported URL`；自動展開 `fb.watch` 與 `facebook.com/share/r/...`／`share/v/...` 分享連結並標準化為 `www.facebook.com`，補齊 Cookie 網域對應；當 yt-dlp 仍失敗時自動啟用直接串流備援解析（Facebook 解析 `browser_native_hd_url`／`playable_url_quality_hd`／`playable_url`／`og:video`；Bilibili 透過官方 `web-interface/view`＋`player/playurl` 取得直連串流）。

---

## [v1.0.13] - 2026-12-06

### 新增與強化（Added & Improved）
- **真・16 線程下載加速（`aria2c`）**：初始化並啟用 `youtubedl-android:aria2c`（`libaria2c.so`），依設定並行數最高開啟 16 線程分片加速；遇特殊站點不支援分段時自動回退至原生下載器，並即時解析進度與即時速率。
- **手動「解析影片」流程重設計**：移除會打斷瀏覽體驗的自動彈出嗅探列與懸浮雷達按鈕，改於懸浮快捷選單「附加功能」區新增「**解析影片**」膠囊，隨時手動呼叫當前頁面串流清單。
- **全螢幕手勢與橫直向自動連動**：
  - 全螢幕右上角新增獨立 **`X` 退出按鈕**（跟隨控制列顯示，螢幕鎖定時自動隱藏）。
  - 實作互不重疊的**三區垂直手勢**：左區（0–30%）調亮度、中區（30–70%）向下滑動 ≥ 72dp 退出全螢幕、右區（70–100%）調音量。
  - **YT影音分頁**支援播放中橫屏自動進入全螢幕，轉回直立穩定後自動退出全螢幕回到內嵌播放。
- **跨框架影片控制（Shadow DOM / Iframe）**：透過 `WebViewCompat.addDocumentStartJavaScript` 與跨框架訊息橋接，支援網頁內嵌與 Shadow DOM 影片之倍速、進度跳轉、滿版填滿與全螢幕同步。
- **網頁版面與大字體自動補償**：新增系統 `fontScale` 之 `textZoom` 補償與可視寬度溢出自動等比縮放，避免高字級手機瀏覽破版。
- **網頁元素過濾升級**：優化懸浮底部廣告橫幅清除規則與 YouTube 播放器狀態觀察器，並於廣告段落結束後恢復使用者原始靜音與倍速設定。
- **開源合規與自動化發版**：補齊 GNU GPL v3.0 授權、雙語法律免責聲明（`DISCLAIMER.md`）、第三方開源致謝清單，並升級 GitHub Actions 自動於 `v*` 標籤發布 Release APK。

### 修復（Fixed）
- **修復 2026 YouTube 解析失敗**：重構 `yt-dlp` 策略回退順序（優先無 Cookie `android_vr` 與新版 `default,-tv_downgraded,-tv` 組合）、移除已失效的 `android_sdkless` / `tv` 舊參數、擴充錯誤偵測條件並將設定頁線上更新切換至 `UpdateChannel._NIGHTLY`。
- **修復電腦 Android 模擬器開啟閃退**：
  - `debug` 建置開放 `arm64-v8a` 與 `x86_64` 雙架構並補齊 `libtorrent4j-android-x86_64` 原生函式庫。
  - `TorrentDownloadEngine` 的 `SessionManager` 改為 `by lazy` 延遲載入，避免在應用啟動階段因原生程式庫未就緒導致崩潰。
  - `EncryptedPrefsCredentialStore` 補齊模擬器 Keystore 異常復原與私有偏好備援機制。
- **修復全螢幕旋轉誤觸閃爍**：為 `OrientationEventListener` 加上冷卻時間、直立穩定延遲與前置橫向條件檢查。

---

## [v1.0.0] - 2026-11-29

### 初版發布（Initial Release）
- 完成多模組 Android 架構（`:app`、`:core:model`、`:core:data`、`:core:designsystem`、`:feature:downloads`、`:feature:browser`、`:feature:player`、`:feature:files`、`:feature:cloud`）。
- 提供 4 套即時毛玻璃主題（Obsidian、Porcelain、Milk Tea、Matcha）與 3 款 Canvas 動態進度條。
- 整合 `yt-dlp` + `FFmpeg` 多平台解析、兩段式格式抽屜、`libtorrent4j` 順序下載邊下邊播、`Media3 ExoPlayer` 播放器、本機檔案管理與安全 ZIP 解壓、Google Drive（自訂 OAuth Client ID）／WebDAV／SMB 串流歸檔與 `SECURITY.md` 資安防護。
