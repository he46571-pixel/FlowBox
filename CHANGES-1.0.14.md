# FlowBox 1.0.14 更新實作說明（CHANGES-1.0.14）

- 基礎版本：`1.0.13`（`versionCode = 13`, `versionName = "1.0.13"`）
- 目標版本：`1.0.14`（`versionCode = 14`, `versionName = "1.0.14"`）
- 實作範圍：僅修改程式碼與單元測試；未異動簽署金鑰／簽署設定，未執行 commit／push，未執行 APK 編譯（由使用者於 Windows 環境編譯與簽署）。

---

## 版本號升級

- `app/build.gradle.kts`
  - 將 `defaultConfig.versionCode` 由 `13` 改為 `14`，`versionName` 由 `"1.0.13"` 改為 `"1.0.14"`。
  - 保留原有 `signingConfigs` 與 `release` 簽署條件設定不變。

---

## 項目 1：YouTube ⋮ 選單整合進懸浮選單

### 做法說明
1. 在 `YouTubeRoute.kt` 定義公開且 `@Stable` 的 `YouTubeMenuActions` 與 `YouTubeMenuState`，透過 `onMenuStateChanged` 回呼將 YouTube 分頁的即時狀態（`canGoBack`、`isAdBlockEnabled`、`blockedAdCount`、`backgroundPlayEnabled`、`playlistModeLabel` / `playlistModeKey`、`isDesktopMode`、`detectedStreamsCount`、`isCurrentDomainSynced`）與對應操作回報給主畫面 `MainActivity`。
2. 移除 `YouTubeDedicatedBottomBar` 右下角的 `⋮` (`Icons.Rounded.MoreVert`) 按鈕與其 `DropdownMenu`；底部專屬列僅保留「首頁／Shorts／訂閱／個人」四個導覽分頁與「下載」按鈕。
3. 在 `MainActivity.kt` 的 `FloatingQuickMenu` 新增條件式分區：
   - 僅當 `currentTab == FlowBoxTab.YOUTUBE` 且 `youtubeMenuState != null` 時，於「功能頁面」與「附加功能」之間顯示「YT影音（專屬功能）」分區，以兩欄圓角膠囊收納原 `⋮` 選單全部 12 項功能（上一頁、通知中心、重新整理、強效去廣告含已擋計數、背景保活開關、清單模式循環、跳至下一首、電腦版網頁切換、嗅探／解析網頁、Cookie 同步、手動匯入 Cookie、外觀與系統設定）。
   - 下方分區包在可捲動容器（`verticalScroll` + `heightIn(max = maxMenuHeight)`）中，避免小螢幕或大字體下內容溢位；非 YouTube 分頁完全不顯示 YT 專區，且 `FloatingMenuCatalog.extraUtilities` 維持原狀。
   - 沿用 `LocalFlowBoxColors`（`surfaceElevated`、`glassBorder`、`primary`、`success`、`onBackground`、`onSurfaceMuted`）確保 Obsidian／Porcelain／Milk Tea／Matcha 四種配色皆清晰。

### 修改檔案
- `feature/browser/src/main/java/com/flowbox/feature/browser/YouTubeRoute.kt`
- `app/src/main/java/com/flowbox/app/MainActivity.kt`

---

## 項目 2：yt-dlp 自動更新（開啟即用）

### 做法說明
1. **設定欄位與備份**：
   - `core/model/src/main/java/com/flowbox/core/model/SettingsModels.kt` 的 `AppSettings` 新增 `val autoUpdateYtDlp: Boolean = true`（預設開啟）。
   - `app/src/main/java/com/flowbox/app/SettingsScreen.kt` 在「核心引擎與 COOKIE」區塊新增「自動更新 yt-dlp 核心」開關（`SettingsSwitchRow`），並更新 `SettingsBackupCodec` 匯出／匯入 `autoUpdateYtDlp`。
2. **單飛更新與失敗重試協調器（`YtDlpAutoUpdateCoordinator`）**：
   - 於 `feature/downloads/src/main/java/com/flowbox/feature/downloads/YtDlpEngine.kt` 實作 `YtDlpAutoUpdateCoordinator`：
     - 使用單飛（single-flight）`CompletableDeferred` 管理更新流程，避免啟動背景更新、手動一鍵更新與失敗自動更新互相併發衝突。
     - 更新前先透過 `NetworkGuard.isNetworkAvailable` 檢查網路連線；離線時立即返回 `"offline"`，不發起阻塞網路請求，讓下載與解析流程直接以內建版繼續執行。
     - 附帶逾時保護（啟動檢查 20 秒、失敗重試更新 15 秒、手動更新 45 秒）與短時間冷卻（5 分鐘）機制，避免網路異常時卡死或重複檢查。
     - `runWithAutoUpdateRetry` 於 `analyzeUrl`、`resolvePlayableStream`、`download` 解析或下載失敗時（排除 `CancellationException`、`WifiOnlyPausedException` 與明確的 `HTTP 429` 限流錯誤），若開關啟用且有網路且更新取得新版（或背景剛完成新版安裝），自動重試一次。
3. **啟動時背景檢查**：
   - `core/data/src/main/java/com/flowbox/core/data/FeatureBridges.kt` 的 `DownloadEngineBridge` 與 `FlowBoxDownloadEngineBridge` 新增 `autoUpdateYtDlpIfEnabled()`。
   - `app/src/main/java/com/flowbox/app/FlowBoxApplication.kt` 於 `onCreate()` 在 `Dispatchers.IO` 背景協程呼叫 `container.downloadEngineBridge.autoUpdateYtDlpIfEnabled()`，不阻塞 App 啟動與主執行緒。

### 修改檔案
- `core/model/src/main/java/com/flowbox/core/model/SettingsModels.kt`
- `core/data/src/main/java/com/flowbox/core/data/FeatureBridges.kt`
- `feature/downloads/src/main/java/com/flowbox/feature/downloads/YtDlpEngine.kt`
- `feature/downloads/src/main/java/com/flowbox/feature/downloads/FlowBoxDownloadEngineBridge.kt`
- `app/src/main/java/com/flowbox/app/FlowBoxApplication.kt`
- `app/src/main/java/com/flowbox/app/SettingsScreen.kt`
- `feature/downloads/src/test/java/com/flowbox/feature/downloads/DownloadEngineAndUiTest.kt`

---

## 項目 3：下載頁移除右上角設定齒輪＋大字體顯示優化

### 做法說明
1. **移除設定齒輪**：從 `DownloadsRoute.kt` 的 `DownloadsHeaderBar` 移除右上角 `Icons.Rounded.Settings` 按鈕（設定仍可由懸浮選單「系統設定」進入）。
2. **頂列晶片大字體適配**：在 `DownloadsHeaderBar` 讓右側晶片區（`↓ 0 B/s`、`16線·3首`、`不限`／`僅Wi-Fi`）置於可橫向捲動容器（`BoxWithConstraints` + `horizontalScroll` + `widthIn(min = maxWidth)`）中，並依 `LocalDensity.current.fontScale` 適度微調內距與字級，避免任何晶片文字被截斷。
3. **分頁切換列大字體適配**：在 `QueueSegmentedControl` 以 `BoxWithConstraints` + `horizontalScroll` + `widthIn(min = minTabWidth)` 取代固定 `Modifier.weight(1f)` 與 `TextOverflow.Ellipsis`；一般字體時四個分頁等寬滿版，大字體時每個標籤依內容自動撐開並可橫向滑動，「進行中／排程中／已完成／傳輸紀錄」完整不截字；`ViewModeCycleButton` 亦補上 `softWrap = false`。
4. **嗅探／剪貼簿偵測列排版優化**：`DownloadsRoute.kt` 的 `ClipboardDetectBanner`（以及 `MainActivity.kt` 的 `ClipboardSmartPill`）允許標題與網址最多換行 2 行（`maxLines = 2`），並在 `fontScale >= 1.2f`（`ClipboardSmartPill` 為 `>= 1.25f`）時自動切換為兩列結構，將「解析」／操作膠囊獨立置於下方右側並保留左側文字縮排，避免長網域（如 `share.google`）標題被按鈕擠壓。

### 修改檔案
- `feature/downloads/src/main/java/com/flowbox/feature/downloads/DownloadsRoute.kt`
- `app/src/main/java/com/flowbox/app/MainActivity.kt`

---

## 項目 4：雲端掛載檔案排序

### 做法說明
1. **模型與持久化**：
   - `core/model/src/main/java/com/flowbox/core/model/SettingsModels.kt` 新增 `CloudSortField`（`NAME` 名稱、`MODIFIED_DATE` 修改日期、`SIZE` 檔案大小、`CREATED_DATE` 新增日期、`TYPE` 類型）與 `SortDirection`（`ASCENDING` 由上到下／遞增、`DESCENDING` 由下到上／遞減），並於 `AppSettings` 新增 `cloudSortField` 與 `cloudSortDirection`（預設名稱遞增，經由既有 Room `AppSettingsEntity` 全域記住）。
   - `app/src/main/java/com/flowbox/app/SettingsScreen.kt` 的 `SettingsBackupCodec` 同步支援備份／還原排序設定。
2. **新增日期欄位補齊**：
   - `core/model/src/main/java/com/flowbox/core/model/CloudModels.kt` 的 `RemoteFileItem` 新增 `createdAtMillis: Long = 0L`。
   - `WebDavProvider`（`resource.creation?.time`）、`SmbProvider`（`creationTime?.toEpochMillis()`）、`GoogleDriveProvider`（請求與解析 `createdTime`）均填入 `createdAtMillis`；若遠端協定未提供建立時間（`0L`），排序時自動回退使用 `lastModifiedMillis`。
3. **排序邏輯與 UI**：
   - 於 `feature/cloud/src/main/java/com/flowbox/feature/cloud/provider/RemoteStorageProvider.kt` 新增 `CloudFileSorter`，維持資料夾優先於檔案，並複用 `RemoteEpisodeHelper.naturalCompare` 進行自然排序，支援五種依據與雙向排序。
   - `CloudViewModel.kt` 在 `uiState` 的 `combine(...)` 階段即時套用 `CloudFileSorter.sort`，切換資料夾、切換帳號或重新啟動 App 皆維持相同排序；並提供 `setCloudSort` 與 `resetCloudSort`。
   - `CloudRoute.kt` 於 `BreadcrumbAndActionsBar` 新增「排序 · <依據> ↑/↓」膠囊按鈕與 `DropdownMenu`（使用 `colors.surfaceElevated` 適配四種配色），可選五種排序依據、由上到下／由下到上方向、以及「重設預設排序」。

### 修改檔案
- `core/model/src/main/java/com/flowbox/core/model/SettingsModels.kt`
- `core/model/src/main/java/com/flowbox/core/model/CloudModels.kt`
- `app/src/main/java/com/flowbox/app/SettingsScreen.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/provider/WebDavProvider.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/provider/SmbProvider.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/provider/GoogleDriveProvider.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/provider/RemoteStorageProvider.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/CloudViewModel.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/CloudRoute.kt`
- `feature/cloud/src/test/java/com/flowbox/feature/cloud/CloudPathAndProviderTest.kt`

---

## 項目 5：雲端傳輸佇列進度條加即時下載速度

### 做法說明
1. **模型與速度計算**：
   - `core/model/src/main/java/com/flowbox/core/model/CloudModels.kt` 的 `CloudTransferTask` 新增 `val speedBytesPerSec: Long = 0L`。
   - `feature/cloud/src/main/java/com/flowbox/feature/cloud/transfer/CloudTransferEngine.kt` 新增 `TransferSpeedTracker`（每 >= 400ms 取樣一次並以 EMA 平滑計算 bytes/sec），於 `executeUpload` 與 `executeDownload` 每約 500ms 更新並持久化 `speedBytesPerSec`；任務完成、失敗、取消或排隊／等待 Wi-Fi 時（含 `CloudServiceLocator`、`RoomCloudTransferRepository`、`InMemoryCloudTransferRepository`）皆將速度歸零。
2. **進度條即時速度元件（四種配色適配）**：
   - `core/designsystem/src/main/java/com/flowbox/core/designsystem/FlowBoxProgressBars.kt` 為 `FlowBoxDynamicProgressBar` 新增可選 `barHeight` 參數，並新增共用元件 `FlowBoxTransferProgressBarWithTelemetry` 與格式化函式 `formatTransferSpeed`、`formatTransferSize`。
   - 進度條內側左端疊加半透明主題膠囊顯示「百分比 · 已傳輸量」（例如 `25% · 452.0 MB`），右端疊加膠囊顯示即時速度（例如 `1.2 MB/s`，暫停／排隊／完成時隱藏）；當寬度受限或大字體下，優先保留「百分比」與「即時速度」於進度條上，並將已傳輸量自動移至第二行。
   - 疊加膠囊底色採用 `colors.surfaceElevated.copy(alpha = ...)` 搭配 `colors.glassBorder`／`colors.primary` 邊框與 `colors.onBackground`／`colors.primary` 文字，在 Obsidian／Porcelain／Milk Tea／Matcha 四種配色及三種進度條動畫樣式下皆保持高對比可讀。
3. **佇列總速度與各視圖套用**：
   - `CloudRoute.kt`：於頂部「同步中 (N)」膠囊及「雙向傳輸佇列」標題旁顯示進行中任務的加總速度（例如 `同步中 (1) · 1.2 MB/s`），收合後的背景傳輸膠囊亦顯示總速度；每個進行中任務進度條套用 `FlowBoxTransferProgressBarWithTelemetry`。
   - `FlowBoxTransferModal.kt`（上傳彈窗）與 `DownloadsRoute.kt`（`CloudTransferHistoryCard` 傳輸紀錄頁）同步套用 `FlowBoxTransferProgressBarWithTelemetry` 與總速度顯示。

### 修改檔案
- `core/model/src/main/java/com/flowbox/core/model/CloudModels.kt`
- `core/data/src/main/java/com/flowbox/core/data/repository/RoomRepositories.kt`
- `core/data/src/main/java/com/flowbox/core/data/repository/InMemoryRepositories.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/transfer/CloudTransferEngine.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/CloudServiceLocator.kt`
- `core/designsystem/src/main/java/com/flowbox/core/designsystem/FlowBoxProgressBars.kt`
- `core/designsystem/src/main/java/com/flowbox/core/designsystem/FlowBoxTransferModal.kt`
- `feature/cloud/src/main/java/com/flowbox/feature/cloud/CloudRoute.kt`
- `feature/downloads/src/main/java/com/flowbox/feature/downloads/DownloadsRoute.kt`
- `core/model/src/test/java/com/flowbox/core/model/DomainModelsContractTest.kt`
- `core/designsystem/src/test/java/com/flowbox/core/designsystem/FlowBoxDesignSystemTest.kt`
- `feature/cloud/src/test/java/com/flowbox/feature/cloud/CloudTransferEngineTest.kt`

---

## 測試與驗證備註

- 已針對新增核心邏輯補充單元測試：
  - `DomainModelsContractTest.kt`（`AppSettings` 新欄位預設值與 JSON 往返、`CloudTransferTask.speedBytesPerSec`）
  - `FlowBoxDesignSystemTest.kt`（`formatTransferSpeed`／`formatTransferSize`）
  - `DownloadEngineAndUiTest.kt`（`YtDlpAutoUpdateCoordinator` 啟動檢查、離線略過、開關控制、失敗更新重試一次、429 不重試）
  - `CloudPathAndProviderTest.kt`（`CloudFileSorter` 5 種排序依據 × 升降冪與資料夾優先）
  - `CloudTransferEngineTest.kt`（`TransferSpeedTracker` 平滑速度取樣）
- 本機無 Android SDK，依指示未執行 Gradle／APK 編譯與實機測試；實際編譯與四種配色實機驗證請於 Windows 環境進行。
