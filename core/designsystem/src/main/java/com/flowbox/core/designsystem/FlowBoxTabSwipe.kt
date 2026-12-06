package com.flowbox.core.designsystem

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs

/**
 * 左右滑切換分頁的手勢偵測（Compose 內容用，例如下載／檔案／雲端分頁）。
 *
 * 判定方式與瀏覽器 WebView 上的 `BrowserWebViewGestureListener` 一致：
 * 手指放開時才判定；水平位移超過 120dp 且水平位移大於垂直位移的 2 倍才視為切換分頁。
 * 垂直捲動不會觸發：`awaitHorizontalTouchSlopOrCancellation` 會在垂直方向先超過
 * 觸控門檻時直接取消手勢，事件不會被吃掉，下方的 LazyColumn 照常垂直捲動；
 * 點按（放開前未超過門檻）也不會觸發。
 *
 * 注意：這個偵測器只適合包在 Compose 內容外面；WebView 上的觸控是 View 層自己處理，
 * Compose 的 pointerInput 攔不到，所以瀏覽器／YouTube 兩個 WebView 分頁仍用
 * `BrowserWebViewGestureListener`。
 *
 * 手指移動時也會回報即時進度（onDragProgress：位移／120dp 門檻，0f..1f；
 * direction 為 1 表示正往左滑、-1 表示正往右滑），供「正在切換到 X」提示膠囊
 * 跟著手指淡入；放開後沒換頁時回報 onDragCancelled，提示膠囊再淡出。
 */
@Composable
fun Modifier.tabSwipeDetector(
    enabled: Boolean = true,
    onSwipeLeft: () -> Unit = {},
    onSwipeRight: () -> Unit = {},
    onDragProgress: (Float, Int) -> Unit = { _, _ -> },
    onDragCancelled: () -> Unit = {},
): Modifier {
    val density = LocalDensity.current
    val swipeLeftState = rememberUpdatedState(onSwipeLeft)
    val swipeRightState = rememberUpdatedState(onSwipeRight)
    val enabledState = rememberUpdatedState(enabled)
    val dragProgressState = rememberUpdatedState(onDragProgress)
    val dragCancelledState = rememberUpdatedState(onDragCancelled)
    return pointerInput(density) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var totalDrag = Offset.Zero
            var progressReported = false
            // 位移夠水平、方向又對，才回報進度；否則回報 0（提示膠囊不顯示）。
            fun reportProgress() {
                val thresholdPx = 120f * density.density
                if (!enabledState.value) return
                if (abs(totalDrag.x) > 2f * abs(totalDrag.y)) {
                    val progress = (abs(totalDrag.x) / thresholdPx).coerceIn(0f, 1f)
                    if (progress > 0f) {
                        progressReported = true
                        dragProgressState.value(progress, if (totalDrag.x < 0) 1 else -1)
                    }
                } else if (progressReported) {
                    // 手指中途轉成垂直方向：不再是左右滑，提示膠囊淡出（不是突然不見）。
                    progressReported = false
                    dragCancelledState.value()
                }
            }
            val slopChange = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                // 注意：Compose 1.7 的水平觸控門檻回呼，overSlop 是 Float（只有水平方向的超量），
                // 不是 Offset；直接加到 Offset 會型別錯誤，改成只加 x 分量。
                totalDrag += Offset(overSlop, 0f)
                change.consume()
                reportProgress()
            }
            if (slopChange == null) {
                // 點按，或垂直方向先超過門檻（垂直捲動）：不做任何事，事件交還給下方元件。
                return@awaitEachGesture
            }
            // 繼續追蹤同一根手指，直到放開。
            drag(slopChange.id) { change ->
                // 與 change.positionChange() 相同的意思（這裡 consume() 緊接在後，
                // 還沒有其他消費者先吃掉這次位移），用原始位移直接算，避免 API 差異。
                totalDrag += change.position - change.previousPosition
                change.consume()
                reportProgress()
            }
            if (!enabledState.value) {
                if (progressReported) dragCancelledState.value()
                return@awaitEachGesture
            }
            val thresholdPx = 120f * density.density
            if (abs(totalDrag.x) > thresholdPx && abs(totalDrag.x) > 2f * abs(totalDrag.y)) {
                if (totalDrag.x < 0) swipeLeftState.value() else swipeRightState.value()
            } else if (progressReported) {
                // 放開了但位移不夠換頁：提示膠囊淡出，不是突然不見。
                dragCancelledState.value()
            }
        }
    }
}
