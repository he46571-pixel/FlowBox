# 更新日誌 / Changelog

本文件記錄 **FlowBox** 各版本的主要功能演進、效能調校與錯誤修復。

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
